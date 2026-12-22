import type {
  AssistantReport, CharacterDocument, CharacterState, CombatEntry, CostedTrait, NamedTrait, RitualEntry, TraitPatch
} from "../types";
import { isDetailTextField, resolveDetails } from "./characterDetails.ts";
import { normalizeChoice } from "../sheet/catalog/choiceLabels.ts";

function projectGenerationFlaws(flaws: CostedTrait[], previous: number, generation: number,
    definitions: AssistantReport["generationFlaws"], generatedId?: string): CostedTrait[] {
  const target = definitions[generation];
  const prior = definitions[previous];
  const matches = (flaw: CostedTrait, definition: typeof target) => definition?.aliases
  .some((alias) => normalizeChoice(alias) === normalizeChoice(flaw.name));
  let found = false;
  let removedPrevious = false;
  const result = flaws.flatMap((flaw) => {
    if (!removedPrevious && prior && prior !== target && matches(flaw, prior)) {
      removedPrevious = true;
      return [];
    }
    if (target && !found && matches(flaw, target)) {
      found = true;
      return [{ ...flaw, cost: target.cost }];
    }
    return [flaw];
  });
  if (target && !found) {
    let id = generatedId ?? target.id;
    while (flaws.some((flaw) => flaw.id === id)) id += ":";
    result.push({ id, name: target.name, cost: target.cost });
  }
  return result;
}

export function projectAssistantLimits(report: AssistantReport, generation: number): AssistantReport {
  const traitMax = report.traitLimits?.[generation] ?? report.traitMax;
  return {
    ...report, generation,
    traitMax,
    xpQuotes: traitMax > report.traitMax ? report.maximumXpQuotes ?? report.xpQuotes : report.xpQuotes,
    bloodPoolMax: report.bloodPoolLimits?.[generation] ?? report.bloodPoolMax,
    bloodPerTurn: report.bloodPerTurnLimits?.[generation] ?? report.bloodPerTurn
  };
}

export function withScalarBase(character: CharacterDocument, patch: TraitPatch): TraitPatch {
  const key = patch.key ?? "";
  let text: string | undefined;
  let number: number | undefined;
  switch (patch.kind) {
    case "applyPathVirtues":
      return {
        ...patch, baseVirtueKinds: {
          conscience: character.virtueKinds?.conscience ?? "conscience",
          self_control: character.virtueKinds?.self_control ?? "self_control"
        }
      };
    case "meta":
      if (key === "generation") number = character.generation;
      else if (["name", "player", "chronicle", "nature", "demeanor", "concept", "clan", "sire"].includes(key)) {
        text = character[key as "name" | "player" | "chronicle" | "nature" | "demeanor" | "concept" | "clan" | "sire"];
      }
      break;
    case "attributeSpecialty":
      text = character.attributeSpecialties[key] ?? "";
      break;
    case "abilitySpecialty":
      text = character.abilitySpecialties[key] ?? "";
      break;
    case "virtueKind":
      text = character.virtueKinds?.[key] ?? key;
      break;
    case "pathName":
      text = character.pathName;
      break;
    case "pathBearing":
      text = character.pathBearing;
      break;
    case "experienceText":
      text = character.experienceText;
      break;
    case "notes":
      text = character.notes;
      break;
    case "detail":
      if (isDetailTextField(key)) text = resolveDetails(character.details)[key];
      break;
    case "mode":
      text = character.mode;
      break;
    case "healthSlot":
      if (patch.intValue !== undefined && patch.intValue >= 0 && patch.intValue <= 7) {
        text = character.health[patch.intValue] ?? "none";
      }
      break;
    case "attribute":
      number = character.attributes[key] ?? 1;
      break;
    case "ability":
      number = character.abilities[key] ?? 0;
      break;
    case "virtue":
      number = character.virtues[key] ?? 1;
      break;
    case "initialVirtue":
      number = character.initialVirtues?.[key] ?? -1;
      break;
    case "humanity":
      number = character.humanity;
      break;
    case "willpowerPermanent":
      number = character.willpowerPermanent;
      break;
    case "willpowerTemporary":
      number = character.willpowerTemporary;
      break;
    case "bloodPool":
      number = character.bloodPool;
      break;
    default:
      break;
  }
  return {
    ...patch, ...(text === undefined ? {} : { baseStringValue: text }),
    ...(number === undefined ? {} : { baseIntValue: number })
  };
}

function mergePendingTraits<T extends { id: string }>(current: T[], base: T[] | undefined,
    edited: T[], blank: (item: T) => T, fields: Array<keyof T>, atomic = false,
    coupledFields: Array<keyof T> = [], nameField?: keyof T): T[] {
  if (!base) return edited;
  const same = (left: T[keyof T], right: T[keyof T]) =>
      left === right || (left == null && right == null);
  const result = new Map(current.map((item) => [item.id, item]));
  const before = new Map(base.map((item) => [item.id, item]));
  const after = new Map(edited.map((item) => [item.id, item]));
  for (const id of before.keys()) {
    if (!after.has(id)) result.delete(id);
  }
  for (const item of edited) {
    const old = before.get(item.id);
    if (old && fields.every((field) => same(old[field], item[field]))) continue;
    if (atomic) {
      result.set(item.id, item);
      continue;
    }
    const latest = result.get(item.id);
    if (!latest) {
      result.set(item.id, item);
      continue;
    }
    const baseline = old ?? blank(item);
    const merged = { ...latest };
    if (nameField) {
      const localDetails = fields.some((field) => field !== nameField && !same(baseline[field], item[field]));
      const remoteDetails = fields.some((field) => field !== nameField && !same(baseline[field], latest[field]));
      if (!same(item[nameField], latest[nameField])
          && ((!same(baseline[nameField], item[nameField]) && remoteDetails)
              || (!same(baseline[nameField], latest[nameField]) && localDetails))) {
        for (const field of fields) merged[field] = item[field];
        result.set(item.id, merged);
        continue;
      }
    }
    for (const field of fields) {
      if (!same(baseline[field], item[field])) merged[field] = item[field];
    }
    if (coupledFields.some((field) => !same(baseline[field], item[field]))) {
      for (const field of coupledFields) merged[field] = item[field];
    }
    result.set(item.id, merged);
  }
  return [...result.values()];
}

export function applyPendingEdits(state: CharacterState, patches: TraitPatch[]): CharacterState {
  let character = state.character;
  for (const patch of patches) {
    switch (patch.kind) {
      case "customAbilities":
      case "disciplines":
      case "backgrounds":
        if (patch.namedList) {
          const key = patch.kind;
          character = {
            ...character, [key]: mergePendingTraits<NamedTrait>(
                character[key] ?? [], patch.baseNamedList, patch.namedList,
                (item) => ({
                  id: item.id, name: "", value: 0, specialty: "", abilityGroup: null,
                  clanDiscipline: null
                }),
                ["name", "value", "specialty", "abilityGroup", "clanDiscipline"], false,
                key === "disciplines" ? ["name", "clanDiscipline"] : [], "name"
            )
          };
        }
        break;
      case "merits":
      case "flaws":
        if (patch.costedList) {
          const key = patch.kind;
          character = {
            ...character, [key]: mergePendingTraits<CostedTrait>(
                character[key] ?? [], patch.baseCostedList, patch.costedList,
                (item) => ({
                  id: item.id,
                  name: "",
                  cost: 0,
                  detail: ""
                }), ["name", "cost", "detail"], true
            )
          };
        }
        break;
      case "otherTraits":
        if (patch.namedList) {
          const details = resolveDetails(character.details);
          character = {
            ...character,
            details: {
              ...details,
              otherTraits: mergePendingTraits<NamedTrait>(
                  details.otherTraits, patch.baseNamedList, patch.namedList,
                  (item) => ({
                    id: item.id, name: "", value: 0, specialty: "", abilityGroup: null,
                    clanDiscipline: null
                  }),
                  ["name", "value", "specialty", "abilityGroup", "clanDiscipline"], false, [], "name"
              )
            }
          };
        }
        break;
      case "rituals":
        if (patch.ritualList) {
          const details = resolveDetails(character.details);
          character = {
            ...character,
            details: {
              ...details,
              rituals: mergePendingTraits<RitualEntry>(
                  details.rituals, patch.baseRitualList, patch.ritualList,
                  (item) => ({ id: item.id, name: "", level: "" }), ["name", "level"], true
              )
            }
          };
        }
        break;
      case "combat":
        if (patch.combatList) {
          const details = resolveDetails(character.details);
          character = {
            ...character,
            details: {
              ...details,
              combat: mergePendingTraits<CombatEntry>(
                  details.combat, patch.baseCombatList, patch.combatList,
                  (item) => ({
                    id: item.id,
                    name: "",
                    difficulty: "",
                    damage: "",
                    range: "",
                    rate: "",
                    clip: "",
                    size: ""
                  }),
                  ["name", "difficulty", "damage", "range", "rate", "clip", "size"],
                  true
              )
            }
          };
        }
        break;
      case "healthSlot":
        if (patch.intValue !== undefined && patch.intValue >= 0 && patch.intValue <= 7
            && (patch.stringValue === "none" || patch.stringValue === "bashing"
                || patch.stringValue === "lethal" || patch.stringValue === "aggravated")) {
          const health = [...(character.health ?? [])];
          while (health.length <= patch.intValue) health.push("none");
          health[patch.intValue] = patch.stringValue;
          character = { ...character, health };
        }
        break;
      default:
        break;
    }
    const text = patch.stringValue;
    if (text !== undefined) {
      switch (patch.kind) {
        case "meta":
          if (patch.key && ["name", "player", "chronicle", "nature", "demeanor", "concept", "clan", "sire"]
          .includes(patch.key)) character = { ...character, [patch.key]: text };
          break;
        case "attributeSpecialty":
          if (patch.key) character = {
            ...character,
            attributeSpecialties: { ...character.attributeSpecialties, [patch.key]: text }
          };
          break;
        case "abilitySpecialty":
          if (patch.key) character = {
            ...character,
            abilitySpecialties: { ...character.abilitySpecialties, [patch.key]: text }
          };
          break;
        case "virtueKind":
          if (patch.key) character = {
            ...character,
            virtueKinds: { ...character.virtueKinds, [patch.key]: text }
          };
          break;
        case "applyPathVirtues":
          if (patch.pathVirtues) character = {
            ...character, pathName: text,
            virtueKinds: { ...character.virtueKinds, ...patch.pathVirtues }
          };
          break;
        case "pathName":
          character = { ...character, pathName: text };
          break;
        case "pathBearing":
          character = { ...character, pathBearing: text };
          break;
        case "experienceText":
          character = { ...character, experienceText: text };
          break;
        case "notes":
          character = { ...character, notes: text };
          break;
        case "detail":
          if (patch.key && isDetailTextField(patch.key)) {
            character = {
              ...character,
              details: { ...resolveDetails(character.details), [patch.key]: text }
            };
          }
          break;
        case "mode":
          if (text === "creation" || text === "freebie" || text === "experience") {
            character = { ...character, mode: text };
          }
          break;
        default:
          break;
      }
    }
    const value = patch.intValue;
    if (value === undefined) continue;
    switch (patch.kind) {
      case "meta":
        if (patch.key === "generation") {
          const limit = state.report?.bloodPoolLimits?.[value];
          character = {
            ...character, generation: value,
            flaws: value !== character.generation && state.report?.generationFlaws
                ? projectGenerationFlaws(character.flaws ?? [], character.generation, value,
                    state.report.generationFlaws, patch.generationFlawId)
                : character.flaws,
            bloodPool: value !== character.generation && limit !== undefined
                ? Math.min(character.bloodPool, limit) : character.bloodPool
          };
        }
        break;
      case "attribute":
        if (patch.key) character = {
          ...character,
          attributes: { ...character.attributes, [patch.key]: value }
        };
        break;
      case "ability":
        if (patch.key) character = {
          ...character,
          abilities: { ...character.abilities, [patch.key]: value }
        };
        break;
      case "virtue":
        if (patch.key) character = {
          ...character,
          virtues: { ...character.virtues, [patch.key]: value }
        };
        break;
      case "initialVirtue":
        if (patch.key) {
          const initialVirtues = { ...character.initialVirtues };
          if (value < 0) delete initialVirtues[patch.key];
          else initialVirtues[patch.key] = value;
          character = { ...character, initialVirtues };
        }
        break;
      case "humanity":
        character = { ...character, humanity: value };
        break;
      case "willpowerPermanent":
        character = {
          ...character, willpowerPermanent: value,
          willpowerTemporary: Math.min(character.willpowerTemporary, value)
        };
        break;
      case "willpowerTemporary":
        character = {
          ...character,
          willpowerTemporary: Math.min(value, character.willpowerPermanent)
        };
        break;
      case "bloodPool":
        character = {
          ...character, bloodPool: Math.max(0, Math.min(value,
              state.report?.bloodPoolLimits?.[character.generation] ?? value))
        };
        break;
      default:
        break;
    }
  }
  return character === state.character ? state : { ...state, character };
}
