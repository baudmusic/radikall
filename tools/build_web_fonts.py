"""
把 App 自带的三个 Noto Sans JP 字重切成网页用的 WOFF2 小片。

为什么：三个 TTF 一共 18 MB（压缩传输也有 10 MB），第一次打开网页要全部下完字才稳定，电台列表和第一次播放也得等它们。
切片以后每个 @font-face 带 unicode-range，浏览器只下载页面上真的用到的那几片（首页约 0.6 MB）。
字形、字重、排版特性（字距、假名合字、日文 locl、标点挤压）都和 App 用的字体一样，字一个不少。

切法：
- tools/web-font-slices.txt 是切片名单，一行一片：字母、假名和标点 → 界面和节目名常用字 → 中文字幕常用字 → 其余日文常用字；
- 名单里没有的字（冷僻字）按固定的码位区间切。以后给字体补了字，只有那个区间的一片会变，别的片不用重新下载。
要调整切法就改名单再跑一遍；字距只在同一片里有效，所以拉丁字母不要拆开。

产物（都要提交）：
- webApp/public/fonts/*.woff2，文件名带内容的哈希，可以让浏览器永久缓存（webApp/public/_headers）；
- webApp/src/fonts.css，由 styles.css 引入；
- webApp/index.html 里两行 fonts:preload 注释之间的预加载。

用法（需要 pip install fonttools brotli）：
    python tools/build_web_fonts.py            生成
    python tools/build_web_fonts.py --check    只检查：产物的字符表和原字体逐字相同
"""

import argparse
import concurrent.futures
import hashlib
import io
import os
import re
import sys

from fontTools import subset
from fontTools.ttLib import TTFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT_DIR = os.path.join(ROOT, 'shared', 'src', 'commonMain', 'composeResources', 'font')
SLICE_LIST = os.path.join(ROOT, 'tools', 'web-font-slices.txt')
WEB_FONT_DIR = os.path.join(ROOT, 'webApp', 'public', 'fonts')
CSS_PATH = os.path.join(ROOT, 'webApp', 'src', 'fonts.css')
INDEX_HTML = os.path.join(ROOT, 'webApp', 'index.html')
FAMILY = 'Noto Sans JP Web'
WEIGHTS = {400: 'noto_sans_jp_regular.ttf', 500: 'noto_sans_jp_medium.ttf', 700: 'noto_sans_jp_bold.ttf'}
# 和 JS 一起开始下载，第一次画字时就已经在了。只放字母假名：它们退回系统字体再换回来时宽度会变，最显眼；
# 汉字都是一样宽的，换字体时版面不动。多放几片会和 JS 抢带宽，首次出画反而更晚（1.6 Mbps 下晚 0.6 秒）。
PRELOAD_SLICES = ('core',)
# 浏览器默认会用、或者标点挤压（text-spacing-trim）要用的特性。网页没有竖排，竖排的不带。
LAYOUT_FEATURES = ['ccmp', 'halt', 'kern', 'liga', 'locl', 'mark', 'mkmk', 'palt']
# 名单以外的字：符号类按这些边界分，汉字每 512 个码位一片，扩展 B 区以后每 4096 个一片。
SYMBOL_EDGES = [0x0000, 0x0370, 0x0530, 0x2000, 0x2E80, 0x3000, 0x3200, 0x3300, 0x3400]
HAN_STEP = 0x200
SUPPLEMENT_STEP = 0x1000


def read_slice_list() -> list[tuple[str, set[int]]]:
    """名单的一行是「名字: 内容」，内容是字，或者 U+3040-30FF 这样的码位区间。"""
    slices, seen = [], {}
    with open(SLICE_LIST, encoding='utf-8') as handle:
        for line in handle:
            line = line.strip()
            if not line or line.startswith('#'):
                continue
            name, body = line.split(': ', 1)
            codepoints = set()
            for token in body.split(' '):
                match = re.fullmatch(r'U\+([0-9A-F]+)(?:-([0-9A-F]+))?', token)
                if match:
                    codepoints.update(range(int(match[1], 16), int(match[2] or match[1], 16) + 1))
                else:
                    codepoints.update(map(ord, token))
            for cp in codepoints:
                if cp in seen:
                    sys.exit(f'web-font-slices.txt: U+{cp:04X} 同时在 {seen[cp]} 和 {name} 里')
                seen[cp] = name
            slices.append((name, codepoints))
    return slices


def rare_slice(cp: int) -> str:
    if cp < SYMBOL_EDGES[-1]:
        return f'rare-{max(edge for edge in SYMBOL_EDGES if edge <= cp):04x}'
    step = HAN_STEP if cp < 0x10000 else SUPPLEMENT_STEP
    return f'rare-{cp // step * step:04x}'


def plan(cmap: dict[int, str]) -> list[tuple[str, list[int]]]:
    """一个字重的切法：字体里的每个字正好在一片里。"""
    left = set(cmap)
    slices = []
    for name, wanted in read_slice_list():
        hit = sorted(wanted & left)
        left.difference_update(hit)
        if hit:
            slices.append((name, hit))
    rare: dict[str, list[int]] = {}
    for cp in sorted(left):
        rare.setdefault(rare_slice(cp), []).append(cp)
    return slices + list(rare.items())


def variation_sequences(font: TTFont) -> set[tuple[int, int]]:
    return {
        (selector, base)
        for table in font['cmap'].tables if table.format == 14
        for selector, entries in table.uvsDict.items() for base, _ in entries
    }


def build_slice(job: tuple[int, str, list[int]]) -> tuple[int, str, list[int], bytes]:
    weight, name, codepoints = job
    options = subset.Options()
    options.layout_features = LAYOUT_FEATURES
    options.name_IDs = [0, 1, 2, 14]  # 版权和 OFL 链接留着
    options.notdef_outline = True
    options.recalc_timestamp = False
    options.drop_tables += ['BASE', 'STAT', 'vhea', 'vmtx']
    font = TTFont(os.path.join(FONT_DIR, WEIGHTS[weight]), recalcTimestamp=False)
    subsetter = subset.Subsetter(options)
    # 选择符（U+FE00、U+E0100…）不列进来，「葛󠄀」这类异体字序列会被丢掉。
    selectors = {selector for selector, _ in variation_sequences(font)}
    subsetter.populate(unicodes=[*codepoints, *selectors])
    subsetter.subset(font)
    # 补一次字整个文件的修改时间就变了，不固定下来，没改到的片也会换名字、让人重新下载。
    font['head'].modified = font['head'].created
    font.flavor = 'woff2'
    buffer = io.BytesIO()
    font.save(buffer)
    return weight, name, codepoints, buffer.getvalue()


def unicode_range(codepoints: list[int]) -> str:
    parts, start, previous = [], codepoints[0], codepoints[0]
    for cp in codepoints[1:] + [None]:
        if cp is not None and cp == previous + 1:
            previous = cp
            continue
        parts.append(f'U+{start:X}' if start == previous else f'U+{start:X}-{previous:X}')
        start = previous = cp
    return ','.join(parts)


# font-display 用 swap：先用系统字体显示，那一片到了再换。汉字等宽、行高写死，换的时候版面不动。
# block 会让整段文字先空着再冒出来；fallback / optional 等不及就一直用系统字体，同一行里又会忽粗忽细。
def css_text(built: list[tuple[int, str, list[int], str]], display: str) -> str:
    rules = [
        f'@font-face{{font-family:"{FAMILY}";font-style:normal;font-weight:{weight};font-display:{display};'
        f'src:url("/fonts/{file_name}") format("woff2");unicode-range:{unicode_range(codepoints)}}}'
        for weight, _, codepoints, file_name in built
    ]
    return '/* tools/build_web_fonts.py 生成，不要手改。字体：Noto Sans JP + Noto Sans SC，SIL Open Font License 1.1（licenses/OFL-Noto-Sans.txt）。 */\n' + '\n'.join(rules) + '\n'


def write_preloads(built: list[tuple[int, str, list[int], str]]) -> None:
    with open(INDEX_HTML, encoding='utf-8', newline='') as handle:
        html = handle.read()
    newline = '\r\n' if '\r\n' in html else '\n'
    links = [
        f'    <link rel="preload" href="/fonts/{file_name}" as="font" type="font/woff2" crossorigin />{newline}'
        for _, name, _, file_name in built if name in PRELOAD_SLICES
    ]
    html, count = re.subn(
        r'(<!-- fonts:preload[^>]*-->\r?\n)(?:.*?)([ \t]*<!-- /fonts:preload -->)',
        lambda match: match[1] + ''.join(links) + match[2], html, flags=re.S)
    if count != 1:
        sys.exit('webApp/index.html 里要有一对 fonts:preload 注释')
    with open(INDEX_HTML, 'w', encoding='utf-8', newline='') as handle:
        handle.write(html)


def generate(display: str) -> None:
    jobs = []
    for weight, file_name in WEIGHTS.items():
        with TTFont(os.path.join(FONT_DIR, file_name)) as font:
            jobs += [(weight, name, codepoints) for name, codepoints in plan(font.getBestCmap())]
    with concurrent.futures.ProcessPoolExecutor(max_workers=max(1, (os.cpu_count() or 2) - 2)) as pool:
        results = list(pool.map(build_slice, jobs, chunksize=4))

    os.makedirs(WEB_FONT_DIR, exist_ok=True)
    built, written = [], set()
    for weight, name, codepoints, data in results:
        file_name = f'{weight}-{name}.{hashlib.sha256(data).hexdigest()[:8]}.woff2'
        with open(os.path.join(WEB_FONT_DIR, file_name), 'wb') as handle:
            handle.write(data)
        written.add(file_name)
        built.append((weight, name, codepoints, file_name))
    for stale in set(os.listdir(WEB_FONT_DIR)) - written:
        if re.fullmatch(r'\d{3}-[a-z]+-?[0-9a-z]*\.[0-9a-f]{8}\.woff2', stale):
            os.remove(os.path.join(WEB_FONT_DIR, stale))
    # 同一片的三个字重挨在一起：unicode-range 重复，压缩后几乎不占地方。
    position = {name: index for index, name in reversed(list(enumerate(name for _, name, _, _ in built)))}
    built.sort(key=lambda item: (position[item[1]], item[0]))
    with open(CSS_PATH, 'w', encoding='utf-8', newline='\n') as handle:
        handle.write(css_text(built, display))
    write_preloads(built)
    for weight in WEIGHTS:
        sizes = [len(data) for w, _, _, data in results if w == weight]
        print(f'{weight}: {len(sizes)} 片，共 {sum(sizes) // 1024} KB')


def check() -> int:
    """按 fonts.css 把每片打开：声明的范围 = 文件里的字，三个字重拼起来 = 原字体，不多不少不重复。"""
    with open(CSS_PATH, encoding='utf-8') as handle:
        rules = re.findall(r'font-weight:(\d+);.*?url\("/fonts/([^"]+)"\).*?unicode-range:([^}]+)\}', handle.read())
    problems = 0
    used = set()
    for weight, file_name in WEIGHTS.items():
        source = TTFont(os.path.join(FONT_DIR, file_name))
        found: set[int] = set()
        sequences: set[tuple[int, int]] = set()
        for rule_weight, slice_name, ranges in rules:
            if int(rule_weight) != weight:
                continue
            used.add(slice_name)
            declared = set()
            for part in ranges.split(','):
                first, _, last = part[2:].partition('-')
                declared.update(range(int(first, 16), int(last or first, 16) + 1))
            font = TTFont(os.path.join(WEB_FONT_DIR, slice_name))
            if declared != set(font.getBestCmap()):
                problems += 1
                print(f'{slice_name}: unicode-range 和文件里的字对不上')
            if declared & found:
                problems += 1
                print(f'{slice_name}: 有字已经在别的片里')
            found |= declared
            sequences |= variation_sequences(font)
        expected = set(source.getBestCmap())
        problems += len(expected ^ found) + len(variation_sequences(source) ^ sequences)
        print(f'{weight}: 原字体 {len(expected)} 个字，切片 {len(found)} 个，少 {len(expected - found)}，多 {len(found - expected)}；'
              f'异体字序列 {len(variation_sequences(source))} / {len(sequences)}')
    unused = {name for name in os.listdir(WEB_FONT_DIR)} - used
    if unused:
        problems += len(unused)
        print('fonts.css 没有用到的文件：', sorted(unused)[:5])
    return 1 if problems else 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--check', action='store_true', help='只检查现有产物')
    parser.add_argument('--display', default='swap', choices=['auto', 'block', 'swap', 'fallback', 'optional'], help='font-display')
    args = parser.parse_args()
    if not args.check:
        generate(args.display)
    return check()


if __name__ == '__main__':
    sys.exit(main())
