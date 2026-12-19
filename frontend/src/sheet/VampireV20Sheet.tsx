import { useRef } from "react";
import { useI18n } from "../i18n/I18nProvider";
import { DotRating } from "./widgets/DotRating";
import type {
  AssistantReport,
  CharacterDocument,
  CostedTrait,
  HealthState,
  NamedTrait,
  SystemManifest,
  TraitPatch
} from "../types";

interface VampireV20SheetProps {
  manifest: SystemManifest;
  character: CharacterDocument;
  report: AssistantReport;
  onPatch: (patch: TraitPatch) => void;
  onUploadPortrait: (file: File) => void;
  onClearPortrait: () => void;
}

const HEALTH_LEVELS = [
  { key: "bruised", penalty: "" },
  { key: "hurt", penalty: "-1" },
  { key: "injured", penalty: "-1" },
  { key: "wounded", penalty: "-2" },
  { key: "mauled", penalty: "-2" },
  { key: "crippled", penalty: "-5" },
  { key: "incapacitated", penalty: "" }
] as const;

const HEALTH_CYCLE: HealthState[] = ["none", "bashing", "lethal", "aggravated"];
const HEALTH_SYMBOL: Record<HealthState, string> = {
  none: "",
  bashing: "/",
  lethal: "X",
  aggravated: "*"
};

function labelFromKey(raw: string): string {
  return raw
    .split("_")
    .map((part) => (part ? part[0].toUpperCase() + part.slice(1) : ""))
    .join(" ");
}

function makeId(): string {
  return typeof crypto !== "undefined" && "randomUUID" in crypto
    ? crypto.randomUUID()
    : `t-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

export function VampireV20Sheet({
  manifest,
  character,
  report,
  onPatch,
  onUploadPortrait,
  onClearPortrait
}: VampireV20SheetProps) {
  const { t } = useI18n();
  const fileRef = useRef<HTMLInputElement>(null);

  const portraitSrc = character.portrait
    ? `/media/${character.portrait.assetId}`
    : "/media/placeholder";

  const updateNamedList = (
    kind: "disciplines" | "backgrounds" | "customAbilities",
    list: NamedTrait[]
  ) => onPatch({ kind, namedList: list });

  const updateCostedList = (kind: "merits" | "flaws", list: CostedTrait[]) =>
    onPatch({ kind, costedList: list });

  const attrSection = manifest.sections.find((s) => s.id === "attributes");
  const abilSection = manifest.sections.find((s) => s.id === "abilities");
  const metaSection = manifest.sections.find((s) => s.id === "header_meta");
  const traitMax = Math.max(5, report.traitMax);

  return (
    <article className="sheet-canvas" data-sheet-skin={manifest.skinId}>
      <div className="vtm-sheet-banner">
        <div>
          <h2 className="vtm-sheet-brand">{t("systems.vtm_v20.title")}</h2>
          <div className="small text-uppercase" style={{ color: "var(--sheet-muted)" }}>
            {character.clan ? labelFromKey(character.clan) : "Vampire: The Masquerade"} · Gen{" "}
            {character.generation}
          </div>
        </div>
        <div className="d-flex flex-column align-items-center gap-1">
          <div className="vtm-portrait-frame">
            <img src={portraitSrc} alt={character.name || t("sheet.fields.portrait")} />
          </div>
          <div className="d-flex gap-1 no-print">
            <input
              ref={fileRef}
              type="file"
              accept="image/png,image/jpeg,image/webp,image/gif"
              className="d-none"
              onChange={(e) => {
                const file = e.target.files?.[0];
                if (file) onUploadPortrait(file);
                e.target.value = "";
              }}
            />
            <button
              type="button"
              className="btn btn-sm btn-outline-secondary py-0 px-2"
              onClick={() => fileRef.current?.click()}
            >
              {t("sheet.fields.uploadPortrait")}
            </button>
            {character.portrait && (
              <button
                type="button"
                className="btn btn-sm btn-outline-danger py-0 px-2"
                onClick={onClearPortrait}
              >
                {t("sheet.fields.removePortrait")}
              </button>
            )}
          </div>
        </div>
      </div>

      {/* Identity */}
      {metaSection?.fields && (
        <section className="sheet-section">
          <h3 className="sheet-section-title">{t(metaSection.titleKey)}</h3>
          <div className="sheet-grid-3">
            {metaSection.fields.map((field) => {
              const value =
                field.id === "generation"
                  ? character.generation
                  : (character[field.id as keyof CharacterDocument] as string | undefined) ?? "";

              if (field.type === "select_number") {
                const min = field.min ?? 4;
                const max = field.max ?? 15;
                const nums = Array.from({ length: max - min + 1 }, (_, i) => min + i);
                return (
                  <label key={field.id}>
                    <span className="sheet-field-label">{t(field.labelKey)}</span>
                    <select
                      className="sheet-input"
                      value={Number(value) || 13}
                      onChange={(e) =>
                        onPatch({
                          kind: "meta",
                          key: field.id,
                          intValue: Number(e.target.value)
                        })
                      }
                    >
                      {nums.map((n) => (
                        <option key={n} value={n}>
                          {n}
                        </option>
                      ))}
                    </select>
                  </label>
                );
              }

              const listId = field.dictionaryRef ? `dict-${field.id}` : undefined;
              const options = field.dictionaryRef
                ? manifest.dictionaries?.[field.dictionaryRef] ?? []
                : [];

              return (
                <label key={field.id}>
                  <span className="sheet-field-label">{t(field.labelKey)}</span>
                  <input
                    type="text"
                    className="sheet-input"
                    list={listId}
                    value={String(value)}
                    onChange={(e) =>
                      onPatch({ kind: "meta", key: field.id, stringValue: e.target.value })
                    }
                  />
                  {listId && (
                    <datalist id={listId}>
                      {options.map((opt) => (
                        <option key={opt} value={opt}>
                          {labelFromKey(opt)}
                        </option>
                      ))}
                    </datalist>
                  )}
                </label>
              );
            })}
          </div>
        </section>
      )}

      {/* Attributes */}
      {attrSection?.groups && (
        <section className="sheet-section">
          <h3 className="sheet-section-title">{t(attrSection.titleKey)}</h3>
          <div className="sheet-columns-3">
            {attrSection.groups.map((group) => (
              <div key={group.id}>
                <h4 className="sheet-group-title">{t(group.titleKey)}</h4>
                {(group.items ?? []).map((itemId) => {
                  const val = character.attributes[itemId] ?? 1;
                  const spec = character.attributeSpecialties[itemId] ?? "";
                  const label = t(`sheet.traits.${itemId}`);
                  return (
                    <div key={itemId} className="trait-row">
                      <div className="trait-main">
                        <span className="trait-name">{label}</span>
                        <DotRating
                          value={val}
                          min={1}
                          max={traitMax}
                          label={label}
                          onChange={(next) =>
                            onPatch({ kind: "attribute", key: itemId, intValue: next })
                          }
                        />
                      </div>
                      {val >= 4 && (
                        <input
                          type="text"
                          className="trait-specialty"
                          placeholder={t("sheet.fields.specialty")}
                          value={spec}
                          onChange={(e) =>
                            onPatch({
                              kind: "attributeSpecialty",
                              key: itemId,
                              stringValue: e.target.value
                            })
                          }
                        />
                      )}
                    </div>
                  );
                })}
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Abilities */}
      {abilSection?.groups && (
        <section className="sheet-section">
          <h3 className="sheet-section-title">{t(abilSection.titleKey)}</h3>
          <div className="sheet-columns-3">
            {abilSection.groups.map((group) => (
              <div key={group.id}>
                <h4 className="sheet-group-title">{t(group.titleKey)}</h4>
                {(group.items ?? []).map((itemId) => {
                  const val = character.abilities[itemId] ?? 0;
                  const spec = character.abilitySpecialties[itemId] ?? "";
                  const label = t(`sheet.traits.${itemId}`);
                  return (
                    <div key={itemId} className="trait-row">
                      <div className="trait-main">
                        <span className="trait-name">{label}</span>
                        <DotRating
                          value={val}
                          min={0}
                          max={traitMax}
                          label={label}
                          onChange={(next) =>
                            onPatch({ kind: "ability", key: itemId, intValue: next })
                          }
                        />
                      </div>
                      {val >= 4 && (
                        <input
                          type="text"
                          className="trait-specialty"
                          placeholder={t("sheet.fields.specialty")}
                          value={spec}
                          onChange={(e) =>
                            onPatch({
                              kind: "abilitySpecialty",
                              key: itemId,
                              stringValue: e.target.value
                            })
                          }
                        />
                      )}
                    </div>
                  );
                })}
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Advantages */}
      <section className="sheet-section">
        <h3 className="sheet-section-title">{t("sheet.sections.advantages")}</h3>
        <div className="sheet-columns-3">
          {/* Disciplines */}
          <div>
            <h4 className="sheet-group-title">{t("sheet.groups.disciplines")}</h4>
            <DynamicDotList
              items={character.disciplines}
              max={traitMax}
              suggestions={manifest.dictionaries?.vtm_v20_disciplines ?? []}
              listId="dict-disciplines"
              onChange={(list) => updateNamedList("disciplines", list)}
            />
          </div>

          {/* Backgrounds */}
          <div>
            <h4 className="sheet-group-title">{t("sheet.groups.backgrounds")}</h4>
            <DynamicDotList
              items={character.backgrounds}
              max={5}
              suggestions={manifest.dictionaries?.vtm_v20_backgrounds ?? []}
              listId="dict-backgrounds"
              onChange={(list) => updateNamedList("backgrounds", list)}
            />
          </div>

          {/* Virtues */}
          <div>
            <h4 className="sheet-group-title">{t("sheet.groups.virtues")}</h4>
            {(["conscience", "self_control", "courage"] as const).map((key) => {
              const label = t(`sheet.traits.${key}`);
              return (
                <div key={key} className="trait-row">
                  <div className="trait-main">
                    <span className="trait-name">{label}</span>
                    <DotRating
                      value={character.virtues[key] ?? 1}
                      min={1}
                      max={5}
                      label={label}
                      onChange={(next) =>
                        onPatch({ kind: "virtue", key, intValue: next })
                      }
                    />
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      </section>

      {/* Status & Tracks */}
      <section className="sheet-section">
        <h3 className="sheet-section-title">{t("sheet.sections.status")}</h3>
        <div className="sheet-columns-3">
          {/* Column 1: Merits & Flaws */}
          <div>
            <h4 className="sheet-group-title">{t("sheet.fields.merits_flaws")}</h4>
            <CostedTraitList
              title={t("sheet.fields.merit")}
              items={character.merits}
              onChange={(list) => updateCostedList("merits", list)}
            />
            <div className="mt-3">
              <CostedTraitList
                title={t("sheet.fields.flaw")}
                items={character.flaws}
                onChange={(list) => updateCostedList("flaws", list)}
              />
            </div>
          </div>

          {/* Column 2: Humanity / Path + Willpower + Blood Pool */}
          <div className="d-flex flex-column gap-3">
            <div>
              <h4 className="sheet-group-title">{t("sheet.fields.humanity")}</h4>
              <div className="d-flex gap-2 mb-2">
                <input
                  type="text"
                  className="sheet-input"
                  placeholder={t("sheet.fields.pathName")}
                  value={character.pathName}
                  onChange={(e) => onPatch({ kind: "pathName", stringValue: e.target.value })}
                />
                <input
                  type="text"
                  className="sheet-input"
                  style={{ maxWidth: 96 }}
                  placeholder={t("sheet.fields.bearing")}
                  value={character.pathBearing}
                  onChange={(e) => onPatch({ kind: "pathBearing", stringValue: e.target.value })}
                />
              </div>
              <div className="d-flex justify-content-center">
                <DotRating
                  value={character.humanity}
                  min={0}
                  max={10}
                  label={t("sheet.fields.humanity")}
                  onChange={(next) => onPatch({ kind: "humanity", intValue: next })}
                />
              </div>
            </div>

            <div>
              <h4 className="sheet-group-title">{t("sheet.fields.willpower")}</h4>
              <div className="small text-center" style={{ color: "var(--sheet-muted)" }}>
                {t("sheet.fields.permanent")}
              </div>
              <div className="d-flex justify-content-center mb-1">
                <DotRating
                  value={character.willpowerPermanent}
                  min={0}
                  max={10}
                  label={`${t("sheet.fields.willpower")} (${t("sheet.fields.permanent")})`}
                  onChange={(next) => onPatch({ kind: "willpowerPermanent", intValue: next })}
                />
              </div>
              <div className="small text-center" style={{ color: "var(--sheet-muted)" }}>
                {t("sheet.fields.temporary")}
              </div>
              <div className="d-flex justify-content-center gap-1 flex-wrap">
                {Array.from({ length: 10 }, (_, idx) => {
                  const box = idx + 1;
                  const filled = box <= character.willpowerTemporary;
                  return (
                    <button
                      key={box}
                      type="button"
                      className={`pool-box${filled ? " is-filled" : ""}`}
                      aria-label={`${t("sheet.fields.willpower")} ${box}`}
                      onClick={() =>
                        onPatch({
                          kind: "willpowerTemporary",
                          intValue: box === character.willpowerTemporary ? box - 1 : box
                        })
                      }
                    />
                  );
                })}
              </div>
            </div>

            <div>
              <h4 className="sheet-group-title">
                {t("sheet.fields.blood_pool")} ({character.bloodPool}/{report.bloodPoolMax})
              </h4>
              <div className="pool-grid">
                {Array.from({ length: Math.min(report.bloodPoolMax, 50) }, (_, idx) => {
                  const val = idx + 1;
                  const filled = val <= character.bloodPool;
                  return (
                    <button
                      key={val}
                      type="button"
                      className={`pool-box${filled ? " is-filled" : ""}`}
                      aria-label={`${t("sheet.fields.blood_pool")} ${val}`}
                      onClick={() =>
                        onPatch({
                          kind: "bloodPool",
                          intValue: val === character.bloodPool ? val - 1 : val
                        })
                      }
                    />
                  );
                })}
              </div>
              <div className="small text-center mt-1" style={{ color: "var(--sheet-muted)" }}>
                {t("sheet.fields.perTurn")}: {report.bloodPerTurn}
              </div>
            </div>
          </div>

          {/* Column 3: Health + Experience */}
          <div className="d-flex flex-column gap-3">
            <div>
              <h4 className="sheet-group-title">{t("sheet.fields.health")}</h4>
              {HEALTH_LEVELS.map((level, idx) => {
                const state: HealthState = character.health[idx] ?? "none";
                return (
                  <div key={level.key} className="health-row">
                    <span>{t(`sheet.healthLevels.${level.key}`)}</span>
                    <div className="d-flex align-items-center">
                      {level.penalty && <span className="health-penalty">{level.penalty}</span>}
                      <button
                        type="button"
                        className={`health-box state-${state}`}
                        title={t(`sheet.healthLevels.state_${state}`)}
                        aria-label={`${t(`sheet.healthLevels.${level.key}`)}: ${t(`sheet.healthLevels.state_${state}`)}`}
                        onClick={() => {
                          const nextIdx = (HEALTH_CYCLE.indexOf(state) + 1) % HEALTH_CYCLE.length;
                          const nextHealth = [...character.health];
                          while (nextHealth.length < 7) nextHealth.push("none");
                          nextHealth[idx] = HEALTH_CYCLE[nextIdx];
                          onPatch({ kind: "health", stringList: nextHealth });
                        }}
                      >
                        {HEALTH_SYMBOL[state]}
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>

            <div>
              <h4 className="sheet-group-title">{t("sheet.fields.experience")}</h4>
              <input
                type="number"
                min={0}
                className="sheet-input text-center fw-bold fs-5"
                value={character.experienceTotal}
                onChange={(e) =>
                  onPatch({
                    kind: "experienceTotal",
                    intValue: Math.max(0, Number(e.target.value) || 0)
                  })
                }
              />
            </div>
          </div>
        </div>
      </section>

      {/* Notes */}
      <section className="sheet-section">
        <h3 className="sheet-section-title">{t("sheet.sections.notes")}</h3>
        <textarea
          className="sheet-textarea"
          placeholder={t("sheet.fields.notesPlaceholder")}
          value={character.notes}
          onChange={(e) => onPatch({ kind: "notes", stringValue: e.target.value })}
        />
      </section>
    </article>
  );
}

function DynamicDotList({
  items,
  max,
  suggestions,
  listId,
  onChange
}: {
  items: NamedTrait[];
  max: number;
  suggestions: string[];
  listId: string;
  onChange: (next: NamedTrait[]) => void;
}) {
  const { t } = useI18n();

  return (
    <div className="d-flex flex-column gap-1">
      <datalist id={listId}>
        {suggestions.map((s) => (
          <option key={s} value={labelFromKey(s)} />
        ))}
      </datalist>
      {items.length === 0 && (
        <div className="small" style={{ color: "var(--sheet-muted)" }}>
          {t("sheet.fields.emptyList")}
        </div>
      )}
      {items.map((item, idx) => (
        <div key={item.id} className="d-flex align-items-center gap-1">
          <input
            type="text"
            className="sheet-input flex-grow-1"
            list={listId}
            placeholder={t("sheet.fields.entryName")}
            value={item.name}
            onChange={(e) => {
              const next = [...items];
              next[idx] = { ...item, name: e.target.value };
              onChange(next);
            }}
          />
          <DotRating
            value={item.value}
            min={0}
            max={max}
            label={item.name || t("sheet.fields.entryName")}
            onChange={(val) => {
              const next = [...items];
              next[idx] = { ...item, value: val };
              onChange(next);
            }}
          />
          <button
            type="button"
            className="btn btn-sm btn-link text-danger text-decoration-none p-0 px-1 no-print"
            onClick={() => onChange(items.filter((_, i) => i !== idx))}
          >
            ×
          </button>
        </div>
      ))}
      <button
        type="button"
        className="btn btn-sm btn-outline-secondary mt-1 align-self-start no-print"
        onClick={() => onChange([...items, { id: makeId(), name: "", value: 1, specialty: "" }])}
      >
        + {t("sheet.fields.addEntry")}
      </button>
    </div>
  );
}

function CostedTraitList({
  title,
  items,
  onChange
}: {
  title: string;
  items: CostedTrait[];
  onChange: (next: CostedTrait[]) => void;
}) {
  const { t } = useI18n();

  return (
    <div className="d-flex flex-column gap-1">
      <div className="small fw-semibold text-uppercase" style={{ color: "var(--sheet-muted)" }}>
        {title}
      </div>
      {items.map((item, idx) => (
        <div key={item.id} className="d-flex align-items-center gap-1">
          <input
            type="text"
            className="sheet-input flex-grow-1"
            placeholder={t("sheet.fields.entryName")}
            value={item.name}
            onChange={(e) => {
              const next = [...items];
              next[idx] = { ...item, name: e.target.value };
              onChange(next);
            }}
          />
          <input
            type="number"
            min={0}
            max={15}
            className="sheet-input text-center"
            style={{ width: 48 }}
            aria-label={t("sheet.fields.cost")}
            value={item.cost}
            onChange={(e) => {
              const next = [...items];
              next[idx] = { ...item, cost: Math.max(0, Number(e.target.value) || 0) };
              onChange(next);
            }}
          />
          <button
            type="button"
            className="btn btn-sm btn-link text-danger text-decoration-none p-0 px-1 no-print"
            onClick={() => onChange(items.filter((_, i) => i !== idx))}
          >
            ×
          </button>
        </div>
      ))}
      <button
        type="button"
        className="btn btn-sm btn-outline-secondary mt-1 align-self-start no-print"
        onClick={() => onChange([...items, { id: makeId(), name: "", cost: 1 }])}
      >
        + {t("sheet.fields.addEntry")}
      </button>
    </div>
  );
}
