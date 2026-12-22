import { type Choice, normalizeChoice } from "./choiceLabels.ts";

interface CostedChoiceSource {
  name: string;
  en?: string;
  group: { en: string; ru: string };
}

export type CostedChoice = Choice & { cost: number; rank: number };

export function buildCostedChoices(names: string[], sources: CostedChoiceSource[],
    costs: Record<string, number[]>, localeCode: string): CostedChoice[] {
  const coreGroups = ["Physical", "Mental", "Social", "Supernatural"];
  const bloodlines = new Set([
    "Baali", "Daughters of Cacophony", "Gargoyles", "Harbingers of Skulls", "Kiasyd",
    "Nagaraja", "Salubri", "Samedi", "True Brujah"
  ]);
  const collator = new Intl.Collator(localeCode, { sensitivity: "base" });
  return names.flatMap((name) => {
    const source = sources.find((item) => item.name === name);
    const group = source ? (localeCode.startsWith("ru") ? source.group.ru : source.group.en) : "";
    const coreIndex = coreGroups.indexOf(source?.group.en ?? "");
    const rank = coreIndex === -1 ? (bloodlines.has(source?.group.en ?? "") ? 4 : group ? 5 : 6) : coreIndex;
    const label = localeCode.startsWith("ru") ? name : source?.en ?? name;
    return (costs[name] ?? []).map((cost) =>
        ({ value: name, label, group, rank, cost, aliases: source?.en ? [source.en] : [] }));
  }).toSorted((a, b) => a.rank - b.rank || collator.compare(a.group ?? "", b.group ?? "")
      || collator.compare(a.label, b.label) || a.cost - b.cost);
}

export const costedChoiceKey = (choice: Pick<CostedChoice, "value" | "cost">) =>
    JSON.stringify([choice.value, choice.cost]);

export function findCostedChoice(choices: CostedChoice[], name: string, cost: number) {
  const normalized = normalizeChoice(name);
  return choices.find((choice) => choice.cost === cost
      && [choice.value, ...(choice.aliases ?? [])].some((alias) => normalizeChoice(alias) === normalized));
}

export function costedChoiceIssue(choices: CostedChoice[], name: string, cost: number) {
  if (!name.trim() || findCostedChoice(choices, name, cost)) return;
  if (cost === 0) return "missingCost";
  const normalized = normalizeChoice(name);
  return choices.some((choice) => [choice.value, ...(choice.aliases ?? [])]
  .some((alias) => normalizeChoice(alias) === normalized)) ? "invalidCost" : undefined;
}
