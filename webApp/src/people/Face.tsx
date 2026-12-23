import { useImage } from "../images";

/** 圆形的人物照。没有照片时写名字的第一个字，细框、不垫灰底。 */
export function Face({ name, imageUrl, className = "" }: { name: string; imageUrl: string | null; className?: string }) {
  const { src, onError } = useImage(imageUrl);
  return (
    <span className={`face ${className}`.trim()} aria-hidden="true">
      {src != null ? (
        <img src={src} alt="" loading="lazy" referrerPolicy="no-referrer" onError={onError} />
      ) : (
        <span>{[...name.trim()][0] ?? ""}</span>
      )}
    </span>
  );
}
