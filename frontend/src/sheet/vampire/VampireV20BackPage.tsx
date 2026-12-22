import { useRef, useState } from "react";
import { makeId, resolveDetails } from "../../workspace/characterDetails";
import type { CostedChoice } from "../catalog/costedChoices";
import { portraitIdentity } from "../../workspace/portraitValidation";
import { CostedTraitList, DynamicDotList, NotesInput } from "../widgets/sheetPrimitives";
import { useI18n } from "../../i18n/useI18n";
import type {
  CharacterDocument, CombatEntry, CostedTrait, DetailTextField, NamedTrait, RitualEntry, TraitPatch
} from "../../types";

interface VampireV20BackPageProps {
  inert: boolean;
  skinId: string;
  character: CharacterDocument;
  portraitVersion: string;
  portraitBusy: boolean;
  meritChoices: CostedChoice[];
  flawChoices: CostedChoice[];
  onPatch: (patch: TraitPatch) => void;
  onUploadPortrait: (file: File) => void;
  onClearPortrait: () => void;
}

const DESCRIPTION_FIELDS_LEFT = [
  "dateOfBirth",
  "apparentAge",
  "dateOfDeath",
  "sex",
  "race"
] as const satisfies readonly DetailTextField[];

const DESCRIPTION_FIELDS_RIGHT = [
  "hair",
  "eyes",
  "heightWeight",
  "build",
  "nationality"
] as const satisfies readonly DetailTextField[];

const COMBAT_COLUMNS = [
  { key: "name", labelKey: "sheet.fields.combatWeapon" },
  { key: "difficulty", labelKey: "sheet.fields.combatDifficulty" },
  { key: "damage", labelKey: "sheet.fields.combatDamage" },
  { key: "range", labelKey: "sheet.fields.combatRange" },
  { key: "rate", labelKey: "sheet.fields.combatRate" },
  { key: "clip", labelKey: "sheet.fields.combatClip" },
  { key: "size", labelKey: "sheet.fields.combatSize" }
] as const satisfies ReadonlyArray<{ key: Exclude<keyof CombatEntry, "id">; labelKey: string }>;

function printBlankLines(count: number) {
  return (
      <div className="print-ruled-lines" aria-hidden="true">
        {Array.from({ length: count }, (_, idx) => (
            <div key={idx} className="print-ruled-line"/>
        ))}
      </div>
  );
}

export function VampireV20BackPage({
  inert,
  skinId,
  character,
  portraitVersion,
  portraitBusy,
  meritChoices,
  flawChoices,
  onPatch,
  onUploadPortrait,
  onClearPortrait
}: VampireV20BackPageProps) {
  const { t } = useI18n();
  const fileRef = useRef<HTMLInputElement>(null);
  const details = resolveDetails(character.details);
  const [failedPortraitSrc, setFailedPortraitSrc] = useState<string | null>(null);
  const unresolvedPortrait = !character.portrait && portraitIdentity(character) !== null;

  const hasPortrait = Boolean(character.portrait);
  const portraitSrc = character.portrait
      ? `/media/${character.portrait.assetId}?v=${portraitVersion}`
      : "/media/placeholder";
  const portraitError = hasPortrait && failedPortraitSrc === portraitSrc;
  const displayedPortraitSrc = portraitError ? "/media/placeholder" : portraitSrc;
  const showingPlaceholder = displayedPortraitSrc === "/media/placeholder";

  const patchDetail = (key: DetailTextField, stringValue: string) =>
      onPatch({ kind: "detail", key, stringValue });

  const updateCostedList = (kind: "merits" | "flaws", list: CostedTrait[], previous: CostedTrait[]) =>
      onPatch({ kind, costedList: list, baseCostedList: previous });

  const updateOtherTraits = (list: NamedTrait[], previous: NamedTrait[]) =>
      onPatch({ kind: "otherTraits", namedList: list, baseNamedList: previous });

  const updateRituals = (next: RitualEntry[]) =>
      onPatch({ kind: "rituals", ritualList: next, baseRitualList: details.rituals });

  const updateCombat = (next: CombatEntry[]) =>
      onPatch({ kind: "combat", combatList: next, baseCombatList: details.combat });

  const renderDescriptionColumn = (fields: readonly DetailTextField[]) => (
      <div className="d-flex flex-column gap-1">
        {fields.map((fieldKey) => {
          const inputId = `detail-${fieldKey}`;
          return (
              <div key={fieldKey} className="vtm-detail-field-row">
                <label className="sheet-field-label mb-0" htmlFor={inputId}>
                  {t(`sheet.fields.${fieldKey}`)}
                </label>
                <input
                    id={inputId}
                    type="text"
                    className="sheet-input"
                    value={details[fieldKey]}
                    onChange={(event) => patchDetail(fieldKey, event.target.value)}
                />
              </div>
          );
        })}
      </div>
  );

  return (
      <article
          className="sheet-canvas sheet-page sheet-page-2"
          data-sheet-skin={skinId}
          data-sheet-page="2"
          inert={inert}
      >
        <div className="vtm-page2-grid">
          <div className="vtm-page2-left">
            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.fields.merits_flaws")}</h3>
              <div className="d-flex flex-column gap-2">
                <CostedTraitList
                    title={t("sheet.fields.merit")}
                    items={character.merits}
                    suggestions={meritChoices}
                    onChange={(list, previous) => updateCostedList("merits", list, previous)}
                />
                {character.merits.length === 0 && printBlankLines(6)}
                <CostedTraitList
                    title={t("sheet.fields.flaw")}
                    items={character.flaws}
                    suggestions={flawChoices}
                    onChange={(list, previous) => updateCostedList("flaws", list, previous)}
                />
                {character.flaws.length === 0 && printBlankLines(6)}
              </div>
            </section>

            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.sections.otherTraits")}</h3>
              <DynamicDotList
                  title={t("sheet.sections.otherTraits")}
                  items={details.otherTraits}
                  max={5}
                  suggestions={[]}
                  showSpecialty={false}
                  onChange={updateOtherTraits}
              />
              {details.otherTraits.length === 0 && printBlankLines(8)}
            </section>

            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.sections.rituals")}</h3>
              <div className="vtm-rituals-header">
                <span>{t("sheet.fields.ritualName")}</span>
                <span>{t("sheet.fields.ritualLevel")}</span>
                <span className="no-print" aria-hidden="true"/>
              </div>
              <div className="d-flex flex-column gap-1">
                {details.rituals.length === 0 && (
                    <div className="small no-print" style={{ color: "var(--sheet-muted)" }}>
                      {t("sheet.fields.emptyList")}
                    </div>
                )}
                {details.rituals.map((ritual, idx) => (
                    <div key={ritual.id} className="vtm-ritual-row">
                      <input
                          type="text"
                          className="sheet-input"
                          aria-label={t("sheet.fields.ritualRowLabel", {
                            number: idx + 1,
                            field: t("sheet.fields.ritualName")
                          })}
                          placeholder={t("sheet.fields.ritualName")}
                          value={ritual.name}
                          onChange={(event) => {
                            const next = [...details.rituals];
                            next[idx] = { ...ritual, name: event.target.value };
                            updateRituals(next);
                          }}
                      />
                      <input
                          type="text"
                          className="sheet-input text-center"
                          aria-label={t("sheet.fields.ritualRowLabel", {
                            number: idx + 1,
                            field: t("sheet.fields.ritualLevel")
                          })}
                          placeholder={t("sheet.fields.ritualLevel")}
                          value={ritual.level}
                          onChange={(event) => {
                            const next = [...details.rituals];
                            next[idx] = { ...ritual, level: event.target.value };
                            updateRituals(next);
                          }}
                      />
                      <button
                          type="button"
                          className="sheet-remove-btn no-print"
                          aria-label={t("sheet.fields.ritualRemoveLabel", {
                            name: ritual.name || `${idx + 1}`
                          })}
                          onClick={() => updateRituals(details.rituals.filter((_, i) => i !== idx))}
                      >
                        <span aria-hidden="true">×</span>
                      </button>
                    </div>
                ))}
                {details.rituals.length === 0 && printBlankLines(8)}
                <button
                    type="button"
                    className="btn btn-sm btn-outline-secondary mt-1 align-self-start no-print"
                    onClick={() => updateRituals([...details.rituals, {
                      id: makeId(),
                      name: "",
                      level: ""
                    }])}
                >
                  + {t("sheet.fields.addRitual")}
                </button>
              </div>
            </section>
          </div>

          <div className="vtm-page2-right">
            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.sections.history")}</h3>
              <NotesInput
                  key={`${character.id}-history`}
                  className="vtm-textarea-history"
                  placeholder={t("sheet.fields.historyPlaceholder")}
                  label={t("sheet.sections.history")}
                  value={details.history}
                  onChange={(value) => patchDetail("history", value)}
              />
              <div
                  className={`print-notes${details.history ? "" : " is-empty"}`}>{details.history}</div>
              {!details.history && printBlankLines(5)}

              <h4 className="sheet-group-title mt-2">{t("sheet.sections.goals")}</h4>
              <NotesInput
                  key={`${character.id}-goals`}
                  className="vtm-textarea-compact"
                  placeholder={t("sheet.fields.goalsPlaceholder")}
                  label={t("sheet.sections.goals")}
                  value={details.goals}
                  onChange={(value) => patchDetail("goals", value)}
              />
              <div
                  className={`print-notes${details.goals ? "" : " is-empty"}`}>{details.goals}</div>
              {!details.goals && printBlankLines(2)}
            </section>

            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.sections.description")}</h3>
              <div className="vtm-description-top">
                <div className="vtm-portrait-block">
                  <div className="vtm-portrait-frame">
                    <img
                        src={displayedPortraitSrc}
                        alt={character.name || t("sheet.fields.portrait")}
                        className={showingPlaceholder ? "no-print" : undefined}
                        width={144}
                        height={180}
                        onLoad={() => {
                          if (!portraitError && failedPortraitSrc !== null) setFailedPortraitSrc(null);
                        }}
                        onError={() => {
                          if (hasPortrait) setFailedPortraitSrc(portraitSrc);
                        }}
                    />
                  </div>
                  {(portraitError || unresolvedPortrait) && (
                      <p className="small text-danger text-center mb-0 vtm-portrait-status no-print"
                         role="status">
                        {t("sheet.fields.portraitUnreadable")}
                      </p>
                  )}
                  {portraitBusy && (
                      <p className="small text-center mb-0 no-print" role="status">
                        {t("sheet.fields.portraitSaving")}
                      </p>
                  )}
                  <div className="d-flex flex-wrap justify-content-center gap-1 no-print">
                    <input
                        ref={fileRef}
                        type="file"
                        accept="image/png,image/jpeg,image/webp,image/gif,image/svg+xml"
                        className="d-none"
                        onChange={(event) => {
                          const file = event.target.files?.[0];
                          if (file) onUploadPortrait(file);
                          event.target.value = "";
                        }}
                    />
                    <button
                        type="button"
                        className="btn btn-sm btn-outline-secondary py-0 px-2"
                        disabled={portraitBusy}
                        onClick={() => fileRef.current?.click()}
                    >
                      {t("sheet.fields.uploadPortrait")}
                    </button>
                    {(character.portrait || unresolvedPortrait) && (
                        <button
                            type="button"
                            className="btn btn-sm btn-outline-danger py-0 px-2"
                            disabled={portraitBusy}
                            onClick={onClearPortrait}
                        >
                          {t("sheet.fields.removePortrait")}
                        </button>
                    )}
                  </div>
                </div>

                <div className="vtm-description-text">
                  <NotesInput
                      key={`${character.id}-appearance`}
                      className="vtm-textarea-description"
                      placeholder={t("sheet.fields.descriptionPlaceholder")}
                      label={t("sheet.sections.description")}
                      value={details.appearanceDescription}
                      onChange={(value) => patchDetail("appearanceDescription", value)}
                  />
                  <div className={`print-notes${details.appearanceDescription ? "" : " is-empty"}`}>
                    {details.appearanceDescription}
                  </div>
                  {!details.appearanceDescription && printBlankLines(9)}
                </div>
              </div>

              <div className="sheet-columns-2 vtm-detail-grid mt-2">
                {renderDescriptionColumn(DESCRIPTION_FIELDS_LEFT)}
                {renderDescriptionColumn(DESCRIPTION_FIELDS_RIGHT)}
              </div>
            </section>

            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.sections.alliesAndContacts")}</h3>
              <NotesInput
                  key={`${character.id}-allies`}
                  className="vtm-textarea-medium"
                  placeholder={t("sheet.fields.alliesPlaceholder")}
                  label={t("sheet.sections.alliesAndContacts")}
                  value={details.alliesAndContacts}
                  onChange={(value) => patchDetail("alliesAndContacts", value)}
              />
              <div className={`print-notes${details.alliesAndContacts ? "" : " is-empty"}`}>
                {details.alliesAndContacts}
              </div>
              {!details.alliesAndContacts && printBlankLines(4)}
            </section>

            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.sections.possessions")}</h3>
              <NotesInput
                  key={`${character.id}-possessions`}
                  className="vtm-textarea-medium"
                  placeholder={t("sheet.fields.possessionsPlaceholder")}
                  label={t("sheet.sections.possessions")}
                  value={details.possessions}
                  onChange={(value) => patchDetail("possessions", value)}
              />
              <div className={`print-notes${details.possessions ? "" : " is-empty"}`}>
                {details.possessions}
              </div>
              {!details.possessions && printBlankLines(4)}
            </section>

            <section className="sheet-section vtm-page2-block">
              <h3 className="sheet-section-title">{t("sheet.sections.combat")}</h3>
              <div className="vtm-combat-table-wrap">
                <div className="vtm-combat-header">
                  {COMBAT_COLUMNS.map((col) => (
                      <span key={col.key}>{t(col.labelKey)}</span>
                  ))}
                  <span className="no-print" aria-hidden="true"/>
                </div>
                {details.combat.length === 0 && (
                    <div className="small no-print" style={{ color: "var(--sheet-muted)" }}>
                      {t("sheet.fields.emptyList")}
                    </div>
                )}
                {details.combat.map((row, idx) => (
                    <div key={row.id} className="vtm-combat-row">
                      {COMBAT_COLUMNS.map((col) => (
                          <input
                              key={col.key}
                              type="text"
                              className={`sheet-input${col.key === "name" ? "" : " text-center"}`}
                              aria-label={t("sheet.fields.combatRowLabel", {
                                number: idx + 1,
                                field: t(col.labelKey)
                              })}
                              value={row[col.key]}
                              onChange={(event) => {
                                const next = [...details.combat];
                                next[idx] = { ...row, [col.key]: event.target.value };
                                updateCombat(next);
                              }}
                          />
                      ))}
                      <button
                          type="button"
                          className="sheet-remove-btn no-print"
                          aria-label={t("sheet.fields.combatRemoveLabel", {
                            name: row.name || `${idx + 1}`
                          })}
                          onClick={() => updateCombat(details.combat.filter((_, i) => i !== idx))}
                      >
                        <span aria-hidden="true">×</span>
                      </button>
                    </div>
                ))}
                {details.combat.length === 0 && printBlankLines(3)}
              </div>
              <button
                  type="button"
                  className="btn btn-sm btn-outline-secondary mt-1 no-print"
                  onClick={() => updateCombat([...details.combat, {
                    id: makeId(),
                    name: "",
                    difficulty: "",
                    damage: "",
                    range: "",
                    rate: "",
                    clip: "",
                    size: ""
                  }])}
              >
                + {t("sheet.fields.addCombat")}
              </button>
            </section>

            <section className="sheet-section vtm-page2-block sheet-notes">
              <h3 className="sheet-section-title">{t("sheet.sections.notes")}</h3>
              <NotesInput
                  key={`${character.id}-notes`}
                  className="vtm-textarea-compact"
                  placeholder={t("sheet.fields.notesPlaceholder")}
                  label={t("sheet.sections.notes")}
                  value={character.notes}
                  onChange={(stringValue) => onPatch({ kind: "notes", stringValue })}
              />
              <div
                  className={`print-notes${character.notes ? "" : " is-empty"}`}>{character.notes}</div>
              {!character.notes && printBlankLines(3)}
            </section>
          </div>
        </div>
      </article>
  );
}
