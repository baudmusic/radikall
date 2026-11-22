import { localizeText } from "../i18n";
import { ALL_AREAS_ID, catalogCopy } from "../stationCatalog";
import type { BootstrapResponse, LanguageCode } from "../types";
import type { PlayerCopy } from "./copy";

/**
 * 地图下面的地区按钮，按地方分组；点了切到那个地区浏览电台。
 * 全国台只有一个「全国」按钮，点了打开全国电台总表。
 */
export function RegionAreaButtons({
  copy,
  language,
  bootstrap,
  areaIds,
  currentAreaId,
  nationwide,
  onSelect,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  bootstrap: BootstrapResponse;
  areaIds: ReadonlySet<string>;
  currentAreaId: string | null;
  nationwide: boolean;
  onSelect: (areaId: string) => void;
}) {
  if (nationwide) {
    return (
      <div className="area-groups">
        <div className="area-group">
          <div className="area-group-name">{copy.nationwideHint}</div>
          <div className="area-group-buttons">
            <button type="button" className="area-button" onClick={() => onSelect(ALL_AREAS_ID)}>
              {catalogCopy(language).allAreas}
            </button>
          </div>
        </div>
      </div>
    );
  }

  const groups = bootstrap.regions
    .map((region) => ({
      id: region.id,
      name: localizeText(region.names, language),
      prefectures: bootstrap.prefectures.filter((prefecture) => prefecture.regionId === region.id && areaIds.has(prefecture.id)),
    }))
    .filter((group) => group.prefectures.length > 0);

  return (
    <div className="area-groups">
      {groups.map((group) => (
        <div key={group.id} className="area-group">
          <div className="area-group-name">{group.name}</div>
          <div className="area-group-buttons">
            {group.prefectures.map((prefecture) => {
              const current = prefecture.id === currentAreaId;
              return (
                <button
                  key={prefecture.id}
                  type="button"
                  className={`area-button ${current ? "current" : ""}`}
                  aria-current={current ? "true" : undefined}
                  onClick={() => onSelect(prefecture.id)}
                >
                  {localizeText(prefecture.names, language)}
                </button>
              );
            })}
          </div>
        </div>
      ))}
    </div>
  );
}
