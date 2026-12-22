export type Choice = { value: string; label: string; group?: string; aliases?: string[] };

export const normalizeChoice = (text: string) => text.normalize("NFC").toLowerCase()
.replaceAll("ё", "е").replaceAll(/[^\p{L}\p{N}]/gu, "");

export function choiceLabel(options: Choice[], value: string): string {
  if (!value) return value;
  const normalized = normalizeChoice(value);
  return options.find((option) => [option.value, ...(option.aliases ?? [])]
  .some((name) => normalizeChoice(name) === normalized))?.label ?? value;
}

export function disciplineLabel(value: string, localeCode: string): string {
  const normalized = normalizeChoice(value);
  const match = choiceGroups.disciplines.find((item) =>
      [item.en, item.ru].some((name) => normalizeChoice(name) === normalized));
  return match ? localeCode.startsWith("ru") ? match.ru : match.en : value;
}

export function backgroundLabel(value: string, localeCode: string): string {
  const normalized = normalizeChoice(value);
  const match = choiceGroups.backgrounds.find((item) =>
      [item.en, item.ru].some((name) => normalizeChoice(name) === normalized));
  return match ? localeCode.startsWith("ru") ? match.ru : match.en : value;
}

export function sameChoice(options: Choice[], first: string, second: string): boolean {
  const left = normalizeChoice(first);
  const right = normalizeChoice(second);
  return left === right || options.some((option) => {
    const names = new Set([option.value, option.label, ...(option.aliases ?? [])].map(normalizeChoice));
    return names.has(left) && names.has(right);
  });
}

import choiceGroups from "../../../../backend/src/main/resources/systems/vtm-choice-groups.json" with { type: "json" };
