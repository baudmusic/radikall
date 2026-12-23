import { useState } from "react";

/** 圆形的人物照。没有照片时写名字的第一个字，细框、不垫灰底。 */
export function Face({ name, imageUrl, className = "" }: { name: string; imageUrl: string | null; className?: string }) {
  const [failed, setFailed] = useState<string | null>(null);
  return (
    <span className={`face ${className}`.trim()} aria-hidden="true">
      {imageUrl != null && failed !== imageUrl ? (
        <img src={imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" onError={() => setFailed(imageUrl)} />
      ) : (
        <span>{[...name.trim()][0] ?? ""}</span>
      )}
    </span>
  );
}
