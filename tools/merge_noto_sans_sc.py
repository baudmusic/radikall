"""
把界面文案里用到、Noto Sans JP 没有、Noto Sans SC 有的字（主要是简体字），补进 App 自带的三个 Noto Sans JP 字重。

为什么：界面字体是 Noto Sans JP，它没有「记、忆、启、动、认、载」这些简体字。缺的字会退回系统字体
（Windows 上是微软雅黑），同一行里字形和粗细忽大忽小。Noto Sans SC 和 Noto Sans JP 是同一套设计
（同一个 1000 单位的字身、同样的字重），把缺的字从 SC 里按同样的字重取出来补进去，整行就是一种字。

补两部分，每个字重只多几百 KB：
- 界面文案：Kotlin / TypeScript 源码里出现的字，三个字重都补；
- 字幕译文：什么字都可能出现，补 GB2312 的 6763 个简体字，只补字幕用到的 Regular 和 Medium。
以后文案里加了新字，重新跑一遍就行（已经补过的字会跳过）。韩文（Hangul）Google Fonts 版的 Noto Sans SC 里没有，照旧用系统字体。

用法：
    python tools/merge_noto_sans_sc.py <NotoSansSC[wght].ttf 的路径>

字体来源：https://github.com/google/fonts/tree/main/ofl/notosanssc ，Windows 11 自带的 C:/Windows/Fonts/NotoSansSC-VF.ttf 也是它（SIL Open Font License 1.1，见 licenses/OFL-Noto-Sans.txt）。
需要 fontTools（pip install fonttools）。改的是 shared/src/commonMain/composeResources/font/ 下的三个文件，
并把结果复制到 webApp/public/fonts/。
"""

import argparse
import copy
import glob
import os
import shutil
import sys

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
COMPOSE_FONT_DIR = os.path.join(ROOT, 'shared', 'src', 'commonMain', 'composeResources', 'font')
WEB_FONT_DIR = os.path.join(ROOT, 'webApp', 'public', 'fonts')
WEIGHTS = {'regular': 400, 'medium': 500, 'bold': 700}
SUBTITLE_WEIGHTS = {'regular', 'medium'}
# 搜索用的简繁、日中对照表，不是界面文案，里面有两千多个冷僻字。
NOT_UI_TEXT = {'SearchLexiconData.kt', 'lexiconData.ts'}
SOURCE_GLOBS = [
    ('shared', 'src', '**', '*.kt'),
    ('desktopApp', 'src', '**', '*.kt'),
    ('androidApp', 'src', '**', '*.kt'),
    ('webApp', 'src', '**', '*.ts'),
    ('webApp', 'src', '**', '*.tsx'),
    ('webApp', 'worker', 'src', '**', '*.ts'),
]


def ui_codepoints() -> set[int]:
    """源码里出现过的所有 CJK 及以上的字符（界面文案都写在源码里）。"""
    codepoints = set()
    for parts in SOURCE_GLOBS:
        for path in glob.glob(os.path.join(ROOT, *parts), recursive=True):
            if os.path.basename(path) in NOT_UI_TEXT:
                continue
            with open(path, encoding='utf-8') as handle:
                codepoints.update(ord(ch) for ch in handle.read() if ord(ch) >= 0x2E80)
    return codepoints


def subtitle_codepoints() -> set[int]:
    """GB2312 的 6763 个汉字。只收最常用的一级字不够：「嗯」「啥」「咦」这些口语字在二级里。"""
    codepoints = set()
    for high in range(0xB0, 0xF8):
        for low in range(0xA1, 0xFF):
            try:
                codepoints.add(ord(bytes([high, low]).decode('gb2312')))
            except UnicodeDecodeError:
                pass  # 0xD7FA–0xD7FE 没有字
    return codepoints


def merge_glyphs(jp: TTFont, sc: TTFont, codepoints: list[int]) -> int:
    """把 sc 里这些字的字形（连同组合字形用到的部件）复制进 jp，并加进 jp 的 cmap。"""
    order = list(jp.getGlyphOrder())
    existing = set(order)
    sc_cmap = sc.getBestCmap()
    sc_glyf = sc['glyf']
    jp_glyf = jp['glyf']
    has_vmtx = 'vmtx' in jp
    sc_vmtx = sc['vmtx'].metrics if 'vmtx' in sc else {}
    upm = jp['head'].unitsPerEm
    renamed: dict[str, str] = {}

    def take(sc_name: str) -> str:
        if sc_name in renamed:
            return renamed[sc_name]
        new_name = f'{sc_name}.sc'
        while new_name in existing:
            new_name += '_'
        source = sc_glyf[sc_name]
        source.expand(sc_glyf)
        glyph = copy.deepcopy(source)
        if glyph.isComposite():
            for component in glyph.components:
                component.glyphName = take(component.glyphName)
        glyph.removeHinting()
        existing.add(new_name)
        order.append(new_name)
        jp_glyf.glyphs[new_name] = glyph
        jp['hmtx'].metrics[new_name] = sc['hmtx'].metrics[sc_name]
        if has_vmtx:
            jp['vmtx'].metrics[new_name] = sc_vmtx.get(sc_name, (upm, 0))
        renamed[sc_name] = new_name
        return new_name

    added = {cp: take(sc_cmap[cp]) for cp in codepoints}
    jp.setGlyphOrder(order)
    jp_glyf.glyphOrder = order
    for table in jp['cmap'].tables:
        if not table.isUnicode():
            continue
        for cp, name in added.items():
            if table.format == 4 and cp > 0xFFFF:
                continue
            if table.format in (4, 12):
                table.cmap[cp] = name
    # 按字形存的设备表跟不上新加的字形，删掉（可选表，渲染不需要）。
    for tag in ('hdmx', 'LTSH'):
        if tag in jp:
            del jp[tag]
    return len(added)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('noto_sans_sc', help='NotoSansSC[wght].ttf（Google Fonts 的可变字体）')
    args = parser.parse_args()

    ui = ui_codepoints()
    for name, weight in WEIGHTS.items():
        wanted = ui | subtitle_codepoints() if name in SUBTITLE_WEIGHTS else ui
        file_name = f'noto_sans_jp_{name}.ttf'
        jp_path = os.path.join(COMPOSE_FONT_DIR, file_name)
        jp = TTFont(jp_path)
        sc_variable = TTFont(args.noto_sans_sc)
        jp_cmap = jp.getBestCmap()
        sc_cmap = sc_variable.getBestCmap()
        needed = sorted(cp for cp in wanted if cp not in jp_cmap and cp in sc_cmap)
        if not needed:
            print(f'{file_name}: 不缺字')
            continue
        # 先按这个字重取出静态字形，再只留下要补的字，复制起来快。
        sc = instancer.instantiateVariableFont(sc_variable, {'wght': weight})
        options = subset.Options()
        options.layout_features = []
        options.hinting = False
        options.notdef_outline = False
        options.glyph_names = True
        options.drop_tables += ['GSUB', 'GPOS', 'GDEF', 'BASE', 'STAT']
        subsetter = subset.Subsetter(options)
        subsetter.populate(unicodes=needed)
        subsetter.subset(sc)
        count = merge_glyphs(jp, sc, needed)
        temp_path = jp_path + '.tmp'
        jp.save(temp_path)
        os.replace(temp_path, jp_path)
        shutil.copyfile(jp_path, os.path.join(WEB_FONT_DIR, file_name))
        print(f'{file_name}: 补了 {count} 个字，{os.path.getsize(jp_path) // 1024} KB')


if __name__ == '__main__':
    sys.exit(main())
