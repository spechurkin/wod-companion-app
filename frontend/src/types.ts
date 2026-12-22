export type AppTheme = "light" | "dark";
export type HealthState = "none" | "bashing" | "lethal" | "aggravated";

export interface AppSettings {
  theme: AppTheme;
  localeCode: string;
}

export interface LocaleMeta {
  code: string;
  nativeName: string;
  englishName: string;
  direction: string;
}

export interface LocaleBundle {
  meta: LocaleMeta;
  messages: Record<string, string>;
}

export interface SystemSummary {
  id: string;
  titleKey: string;
  skinId: string;
  edition: string;
  gameLine: string;
}

export interface FieldDef {
  id: string;
  type: string;
  labelKey: string;
  dictionaryRef?: string;
  min?: number;
  max?: number;
  defaultValue?: number;
  bearingSupport?: boolean;
  permanentMax?: number;
  temporaryMax?: number;
  maxFromRule?: string;
  perTurnFromRule?: string;
  states?: string[];
  vtmclPath?: string;
}

export interface GroupDef {
  id: string;
  titleKey: string;
  itemType: string;
  min: number;
  max: number;
  supportsSpecialty: boolean;
  allowCustomEntries: boolean;
  allowAlternateNames: boolean;
  dictionaryRef?: string;
  items?: string[];
}

export interface SectionDef {
  id: string;
  layout: string;
  titleKey: string;
  fields?: FieldDef[];
  groups?: GroupDef[];
}

export interface SystemManifest {
  manifestVersion: number;
  id: string;
  edition: string;
  gameLine: string;
  titleKey: string;
  skinId: string;
  rulesCalculatorId: string;
  interopProfile?: { vtmclSystemKey?: string };
  creationRules?: { freebieCosts?: Record<string, number> };
  dictionaries: Record<string, string[]>;
  sections: SectionDef[];
}

export interface MediaRef {
  assetId: string;
  sha256: string;
  mimeType: string;
  remoteUrl: string | null;
}

export interface PortraitIdentity {
  assetId?: string | null;
  sha256?: string | null;
  legacyImage?: string | null;
}

export interface NamedTrait {
  id: string;
  name: string;
  value: number;
  specialty: string;
  abilityGroup?: "talents" | "skills" | "knowledges" | null;
  clanDiscipline?: boolean | null;
}

export interface CostedTrait {
  id: string;
  name: string;
  cost: number;
  detail?: string;
}

export type DetailTextField =
    | "history"
    | "goals"
    | "appearanceDescription"
    | "dateOfBirth"
    | "apparentAge"
    | "dateOfDeath"
    | "sex"
    | "race"
    | "hair"
    | "eyes"
    | "heightWeight"
    | "build"
    | "nationality"
    | "alliesAndContacts"
    | "possessions";

export interface RitualEntry {
  id: string;
  name: string;
  level: string;
}

export interface CombatEntry {
  id: string;
  name: string;
  difficulty: string;
  damage: string;
  range: string;
  rate: string;
  clip: string;
  size: string;
}

export type CharacterDetails = Record<DetailTextField, string> & {
  otherTraits: NamedTrait[];
  rituals: RitualEntry[];
  combat: CombatEntry[];
};

export interface CharacterDocument {
  id: string;
  systemId: string;
  schemaVersion: number;
  mode: "creation" | "freebie" | "experience";
  name: string;
  player: string;
  chronicle: string;
  nature: string;
  demeanor: string;
  concept: string;
  clan: string;
  generation: number;
  sire: string;
  portrait: MediaRef | null;
  attributes: Record<string, number>;
  attributeSpecialties: Record<string, string>;
  abilities: Record<string, number>;
  abilitySpecialties: Record<string, string>;
  customAbilities: NamedTrait[];
  disciplines: NamedTrait[];
  backgrounds: NamedTrait[];
  virtues: Record<string, number>;
  virtueKinds?: Record<string, string>;
  initialVirtues?: Record<string, number>;
  merits: CostedTrait[];
  flaws: CostedTrait[];
  pathName: string;
  pathBearing: string;
  humanity: number;
  willpowerPermanent: number;
  willpowerTemporary: number;
  bloodPool: number;
  health: HealthState[];
  experienceTotal: number;
  experienceText: string;
  notes: string;
  details?: CharacterDetails;
  extraFields: Record<string, unknown>;
}

export interface PriorityAllocation {
  groupId: string;
  spent: number;
  target: number;
  rank: string;
}

export interface PoolStatus {
  spent: number;
  allowed: number;
  overage: number;
}

export interface FreebieBreakdown {
  started: boolean;
  traitCosts: Record<string, number>;
  baseBudget: number;
  flawBonus: number;
  flawBonusRaw: number;
  meritCost: number;
  spentOnTraits: number;
  totalSpent: number;
  totalBudget: number;
  remaining: number;
}

export interface ValidationIssue {
  severity: "info" | "warning" | "error";
  code: string;
  messageKey: string;
  params: Record<string, string | number>;
}

export interface AssistantReport {
  mode: "creation" | "freebie" | "experience";
  generation: number;
  generationFlaws: Record<number, { id: string; name: string; cost: number; aliases: string[] }>;
  traitMax: number;
  attributeMinimums: Record<string, number>;
  traitLimits: Record<number, number>;
  bloodPoolMax: number;
  bloodPoolLimits: Record<number, number>;
  bloodPerTurn: number;
  bloodPerTurnLimits: Record<number, number>;
  baselineHumanity: number;
  baselineWillpower: number;
  virtuePath: string;
  pathVirtues: Record<string, string>;
  extraBruisedHealth: boolean;
  earlySpecialtyAbilities: string[];
  attributePriorities: PriorityAllocation[];
  abilityPriorities: PriorityAllocation[];
  disciplineClassifications: Record<string, "clan" | "other" | "unknown">;
  disciplines: PoolStatus;
  backgrounds: PoolStatus;
  virtues: PoolStatus;
  freebies: FreebieBreakdown;
  totalXp: number;
  xpQuotes: Record<string, Array<{ current: number; cost: number }>>;
  maximumXpQuotes: Record<string, Array<{ current: number; cost: number }>>;
  issues: ValidationIssue[];
}

export interface CharacterState {
  character: CharacterDocument;
  report: AssistantReport;
  revision: number;
  updatedAt: string;
  canUndo: boolean;
  canRedo: boolean;
}

export interface CharacterSummary {
  id: string;
  systemId: string;
  name: string;
  player: string;
  chronicle: string;
  portraitId: string | null;
  revision: number;
  updatedAt: string;
}

export interface BootstrapResponse {
  settings: AppSettings;
  locales: LocaleMeta[];
  activeBundle: LocaleBundle;
  systems: SystemSummary[];
  activeManifest: SystemManifest;
  characterSummaries: CharacterSummary[];
  activeCharacter: CharacterState;
}

export interface TraitPatch {
  kind: string;
  key?: string;
  stringValue?: string;
  intValue?: number;
  namedList?: NamedTrait[];
  costedList?: CostedTrait[];
  stringList?: string[];
  baseNamedList?: NamedTrait[];
  baseCostedList?: CostedTrait[];
  forceListConflict?: boolean;
  acceptRemoteListConflict?: boolean;
  baseStringValue?: string;
  baseIntValue?: number;
  generationFlawId?: string;
  baseVirtueKinds?: Record<string, string>;
  pathVirtues?: Record<string, string>;
  ritualList?: RitualEntry[];
  baseRitualList?: RitualEntry[];
  combatList?: CombatEntry[];
  baseCombatList?: CombatEntry[];
}
