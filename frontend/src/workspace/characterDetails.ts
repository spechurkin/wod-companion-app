import type { CharacterDetails, DetailTextField } from "../types";

export const DETAIL_TEXT_FIELDS = [
  "history",
  "goals",
  "appearanceDescription",
  "dateOfBirth",
  "apparentAge",
  "dateOfDeath",
  "sex",
  "race",
  "hair",
  "eyes",
  "heightWeight",
  "build",
  "nationality",
  "alliesAndContacts",
  "possessions"
] as const satisfies readonly DetailTextField[];

const DETAIL_TEXT_FIELD_SET: ReadonlySet<string> = new Set(DETAIL_TEXT_FIELDS);

export function isDetailTextField(key: string): key is DetailTextField {
  return DETAIL_TEXT_FIELD_SET.has(key);
}

export const EMPTY_CHARACTER_DETAILS: CharacterDetails = {
  history: "",
  goals: "",
  appearanceDescription: "",
  dateOfBirth: "",
  apparentAge: "",
  dateOfDeath: "",
  sex: "",
  race: "",
  hair: "",
  eyes: "",
  heightWeight: "",
  build: "",
  nationality: "",
  alliesAndContacts: "",
  possessions: "",
  otherTraits: [],
  rituals: [],
  combat: []
};

export function resolveDetails(details: CharacterDetails | undefined): CharacterDetails {
  return details ? { ...EMPTY_CHARACTER_DETAILS, ...details } : EMPTY_CHARACTER_DETAILS;
}

export function makeId(): string {
  return typeof crypto !== "undefined" && "randomUUID" in crypto
      ? crypto.randomUUID()
      : `t-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}
