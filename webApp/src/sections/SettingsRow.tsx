import type { ReactNode } from "react";

/** 设置页的一行：左边标题和说明，右边控件；stack 时控件放到下面。 */
export function SettingsRow({
  title,
  subtitle,
  stack = false,
  children,
}: {
  title: string;
  subtitle?: string;
  stack?: boolean;
  children: ReactNode;
}) {
  return (
    <div className={`settings-row ${stack ? "stack" : ""}`}>
      <div className="settings-row-copy">
        <strong>{title}</strong>
        {subtitle ? <span>{subtitle}</span> : null}
      </div>
      <div className="settings-row-control">{children}</div>
    </div>
  );
}
