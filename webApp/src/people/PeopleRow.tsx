import { useMoments } from "../moments";
import { Face } from "./Face";
import type { Person } from "./people";

/** 一栏人：「主持」「嘉宾」。 */
export interface PeopleGroup {
  label: string;
  people: readonly Person[];
  /** 一个都没认出来时照写的名字。 */
  written: string;
}

/** 一排人：有照片的放照片，点了看这个人。几栏接着排，放不下就换行。空的栏不写。 */
export function PeopleRow({ groups, className = "" }: { groups: readonly PeopleGroup[]; className?: string }) {
  const moments = useMoments();
  return (
    <div className={`show-hosts ${className}`.trim()}>
      {groups.filter((group) => group.people.length > 0 || group.written !== "").map((group) => (
        <div key={group.label} className="show-hosts-group">
          <span className="show-hosts-label">{group.label}</span>
          {group.people.length === 0 ? <span className="show-hosts-text">{group.written}</span> : group.people.map((person) => (
            <button key={person.id ?? person.name} type="button" className="show-host" data-press="pill" onClick={() => moments?.openPerson({ id: person.id, name: person.name, imageUrl: person.imageUrl })}>
              {person.imageUrl != null ? <Face name={person.name} imageUrl={person.imageUrl} /> : null}
              {person.name}
            </button>
          ))}
        </div>
      ))}
    </div>
  );
}
