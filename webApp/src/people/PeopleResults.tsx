import { useEffect, useState } from "react";
import type { SavedCopy } from "../savedCopy";
import { ChevronRightIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { translateCopy } from "../translate/copy";
import type { LanguageCode } from "../types";
import { nameKey } from "../chapters/radikoContent";
import { Face } from "./Face";
import { searchPeople, type Person } from "./people";

/** 收起时露出这么多位，正好多出半个，看得出能往右滑。 */
const SHOWN = 12;

/**
 * 搜索结果最上面的「人物」：打一个姓、片假名读音、罗马字，列出名字里带这几个字的人，点了看上了哪些节目。
 * 只有一位时是一行。一个字的只认一字不差的（「嵐」），不然太多。
 */
export function PeopleResults({ language, copy, keys, onOpen }: { language: LanguageCode; copy: SavedCopy; keys: readonly string[]; onOpen: (person: { id: string | null; name: string; imageUrl?: string | null }) => void }) {
  const wanted = keys.join("\n");
  const [found, setFound] = useState<{ wanted: string; people: Person[] }>({ wanted: "", people: [] });
  const [open, setOpen] = useState(false);
  useEffect(() => {
    let cancelled = false;
    setOpen(false);
    void (async () => {
      let people: Person[] = [];
      for (const key of wanted.split("\n").filter((value) => value.trim() !== "")) {
        const matches = await searchPeople(key).catch(() => []);
        people = [...key.trim()].length === 1 ? matches.filter((person) => nameKey(person.name) === nameKey(key)) : matches;
        if (people.length > 0 || cancelled) break;
      }
      if (!cancelled) setFound({ wanted, people });
    })();
    return () => {
      cancelled = true;
    };
  }, [wanted]);
  const { people } = found;
  if (found.wanted !== wanted || people.length === 0) return null;
  if (people.length === 1) {
    const [person] = people;
    return (
      <button type="button" className="person-match appear" data-press="row" onClick={() => onOpen({ id: person.id, name: person.name, imageUrl: person.imageUrl })}>
        <Face name={person.name} imageUrl={person.imageUrl} />
        <span className="person-match-x">
          <span className="person-match-t clip1">{person.name}</span>
          <span className="person-match-m clip1">{copy.personRow}</span>
        </span>
        <ChevronRightIcon size={18} />
      </button>
    );
  }
  return (
    <section className="people-results appear">
      <SectionHead title={translateCopy(language).peopleTitle}>
        {people.length > SHOWN ? <button type="button" className="text-button" aria-expanded={open} onClick={() => setOpen((value) => !value)}>{open ? copy.less : copy.all(people.length)}</button> : null}
      </SectionHead>
      <div className={`people-row ${open ? "open" : ""}`}>
        {(open ? people : people.slice(0, SHOWN)).map((person) => (
          <button key={person.id ?? person.name} type="button" className="cast-member" data-press="card" onClick={() => onOpen({ id: person.id, name: person.name, imageUrl: person.imageUrl })}>
            <Face name={person.name} imageUrl={person.imageUrl} />
            <span className="cast-name clip1">{person.name}</span>
          </button>
        ))}
      </div>
    </section>
  );
}
