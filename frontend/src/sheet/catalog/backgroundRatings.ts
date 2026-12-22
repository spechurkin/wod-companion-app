import { normalizeChoice } from "./choiceLabels.ts";

type Choice = { value: string; label: string; aliases?: string[] };

export function backgroundEffectKey(name: string, value: number, choices: Choice[]): string | undefined {
  if (value < 1) return undefined;
  const option = choices.find((choice) => [choice.value, choice.label, ...(choice.aliases ?? [])]
  .some((candidate) => normalizeChoice(candidate) === normalizeChoice(name)));
  const keys: Record<string, string> = {
    Domain: "domain",
    "Domain Size": "domain",
    "Domain Security": "domain",
    Contacts: "contacts",
    Herd: "herd",
    Fame: "fame",
    "Anarch Information Exchange": "anarchExchange",
    Status: "status",
    "Status Camarilla": "status",
    "Status Sabbat": "status",
    "Anarch Status": "status",
    "Black Hand Membership": "blackHand",
    Rituals: "rituals"
  };
  const key = option && Object.hasOwn(keys, option.value) ? keys[option.value] : undefined;
  return key ? `sheet.backgroundEffects.${key}` : undefined;
}

export function backgroundRatingKey(name: string, value: number, choices: Choice[]): string | undefined {
  const option = choices.find((choice) => [choice.value, choice.label, ...(choice.aliases ?? [])]
  .some((candidate) => normalizeChoice(candidate) === normalizeChoice(name)));
  const hints: Record<string, string> = {
    "Domain": "domain",
    "Communal Haven": "haven",
    "Status": "status"
  };
  if (option && Object.hasOwn(hints, option.value)) return `sheet.backgroundHints.${hints[option.value]}`;
  if (!Number.isInteger(value) || value < 1 || value > 5) return undefined;
  const keys: Record<string, string> = {
    "Anarch Status": "anarch",
    "Anarch Information Exchange": "anarchExchange",
    "Armory": "armory",
    "Communal Haven Luxury": "havenLuxury",
    "Communal Haven Size": "havenSize",
    "Communal Haven Security": "havenSecurity",
    "Domain Size": "domainSize",
    "Domain Security": "domainSecurity",
    "Contacts": "contacts",
    "Cult": "cult",
    "Black Hand Membership": "blackHand",
    "Generation": "generation",
    "Herd": "herd",
    "Resources": "resources",
    "Retainers": "retainers",
    "Allies": "allies",
    "Alternate Identity": "alternateIdentity",
    "Fame": "fame",
    "Influence": "influence",
    "Mentor": "mentor",
    "Rituals": "rituals",
    "Spirit Slaves": "spiritSlaves",
    "Memento De Morte": "mementoDeMorte",
    "Blasphemous Shrine": "blasphemousShrine",
    "Status Camarilla": "camarilla",
    "Status Sabbat": "sabbat"
  };
  const key = option && Object.hasOwn(keys, option.value) ? keys[option.value] : undefined;
  return key ? `sheet.backgroundRatings.${key}.${value}` : undefined;
}
