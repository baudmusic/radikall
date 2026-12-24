import { useLayoutEffect, useRef, useState } from "react";
import type { CSSProperties, ReactNode } from "react";
import { haptic } from "../touchMotion";
import type { LibraryCopy } from "../libraryCopy";
import { RadioIcon, PersonIcon, SearchTabIcon, TableTabIcon } from "./icons";

/** 主页的四个分区（canvas「第五轮 · 分区导航」「Radikall 节目表」）。手机在底部；桌面在顶栏里；「发现」（search）是搜索框加今日话题、飙升榜。 */
export type MainTab = "radio" | "table" | "search" | "mine";

const TABS: MainTab[] = ["radio", "table", "search", "mine"];

/**
 * 手机底部的分区导航：页面底色，顶上一根细线；当前一格墨色加粗，下面一个韓紅花小点 320ms 滑过去。
 * 分区是平级的，内容交叉淡入、不左右滑（见 App 的 .tab-view）。
 */
export function TabBar({ tab, copy, onSelect }: { tab: MainTab; copy: LibraryCopy; onSelect: (tab: MainTab) => void }) {
  const index = TABS.indexOf(tab);
  const labels: Record<MainTab, string> = { radio: copy.tabRadio, table: copy.tabTable, search: copy.tabSearch, mine: copy.tabMine };
  const icons: Record<MainTab, ReactNode> = { radio: <RadioIcon />, table: <TableTabIcon />, search: <SearchTabIcon />, mine: <PersonIcon /> };
  return (
    <nav className="tab-bar" aria-label={copy.mainTabsLabel}>
      <div className="tab-bar-row" style={{ "--tabs": TABS.length } as CSSProperties}>
        {TABS.map((item) => (
          <button
            key={item}
            type="button"
            className="tab-bar-item"
            data-press="tab"
            aria-current={item === tab ? "page" : undefined}
            onClick={() => {
              if (item !== tab) haptic();
              onSelect(item);
            }}
          >
            {icons[item]}
            <span>{labels[item]}</span>
          </button>
        ))}
        <span className="tab-bar-dot" aria-hidden="true" style={{ transform: `translateX(${index * 100}%)` }} />
      </div>
    </nav>
  );
}

/** 桌面顶栏里的分区：文字按钮，当前一项墨色加粗；左边的韓紅花小点 320ms 滑到当前项。 */
export function HeaderNav({ tab, copy, onSelect }: { tab: MainTab; copy: LibraryCopy; onSelect: (tab: MainTab) => void }) {
  const items: Array<[MainTab, string]> = [
    ["radio", copy.tabRadio],
    ["table", copy.tabTable],
    ["search", copy.tabSearch],
    ["mine", copy.tabMine],
  ];
  const refs = useRef<Partial<Record<MainTab, HTMLButtonElement | null>>>({});
  const [dotX, setDotX] = useState<number | null>(null);
  const lastX = useRef(0);
  useLayoutEffect(() => {
    const button = refs.current[tab];
    if (button) {
      lastX.current = button.offsetLeft + 10;
      setDotX(lastX.current);
    } else {
      setDotX(null);
    }
  }, [tab, copy.tabRadio, copy.tabTable, copy.tabSearch, copy.tabMine]);
  return (
    <nav className="header-nav" aria-label={copy.mainTabsLabel}>
      {items.map(([item, label]) => (
        <button
          key={item}
          ref={(element) => {
            refs.current[item] = element;
          }}
          type="button"
          className="header-nav-item"
          aria-current={item === tab ? "page" : undefined}
          onClick={() => onSelect(item)}
        >
          {label}
        </button>
      ))}
      <span
        className="header-nav-dot"
        aria-hidden="true"
        style={{ transform: `translateX(${dotX ?? lastX.current}px)`, opacity: dotX == null ? 0 : 1 }}
      />
    </nav>
  );
}

/** 小节标题：和设置页一样，标题下一根墨色实线，左端一小段韓紅花；右边可以放小字或文字按钮。 */
export function SectionHead({ title, children, className }: { title: string; children?: ReactNode; className?: string }) {
  return (
    <div className={`section-head ${className ?? ""}`.trim()}>
      <h2>{title}</h2>
      {children}
    </div>
  );
}
