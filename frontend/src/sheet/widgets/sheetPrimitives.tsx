import { type CSSProperties, useId, useMemo, useState } from "react";
import { makeId } from "../../workspace/characterDetails";
import { type Choice, choiceLabel, normalizeChoice, sameChoice } from "../catalog/choiceLabels";
import { type CostedChoice, costedChoiceIssue, costedChoiceKey, findCostedChoice } from "../catalog/costedChoices";
import { useI18n } from "../../i18n/useI18n";
import { DotRating } from "./DotRating";
import type { CostedTrait, NamedTrait } from "../../types";

export function ChoiceInput({ options, value, onChange, choiceContext, ...props }: {
  options: Choice[];
  value: string;
  onChange: (value: string) => void;
  className: string;
  id?: string;
  "aria-label"?: string;
  choiceContext?: string;
  placeholder?: string;
  style?: CSSProperties;
}) {
  const { t } = useI18n();
  const [editing, setEditing] = useState<{ text: string; value: string } | null>(null);
  const displayValue = options.length > 0 && editing !== null && editing.value === value
      ? editing.text
      : choiceLabel(options, value);
  const input = (
      <input
          {...props}
          className={`${props.className} no-print`}
          type="text"
          value={displayValue}
          onFocus={() => {
            if (options.length > 0) setEditing({ text: choiceLabel(options, value), value });
          }}
          onBlur={() => setEditing(null)}
          onChange={(event) => {
            const text = event.target.value;
            const nextValue = options.find((option) => option.label === text)?.value ?? text;
            if (options.length > 0 && event.currentTarget === document.activeElement) {
              setEditing({ text, value: nextValue });
            }
            onChange(nextValue);
          }}
      />
  );
  const printed = <span
      className={`print-choice-value ${props.className}${props.className.includes("trait-specialty")
          ? " print-choice-specialty" : ""}`}>{choiceLabel(options, value)}</span>;
  if (options.length === 0) return <>{input}{printed}</>;
  const groups = new Map<string, Choice[]>();
  for (const option of options) {
    const group = option.group ?? "";
    groups.set(group, [...(groups.get(group) ?? []), option]);
  }
  return (
      <span className="sheet-choice">
        {input}
        {printed}
        <select
            className="sheet-choice-select"
            aria-label={choiceContext
                ? `${t("sheet.fields.chooseOption")}: ${choiceContext}`
                : t("sheet.fields.chooseOption")}
            value=""
            onChange={(event) => {
              if (event.target.value) {
                onChange(event.target.value);
              }
            }}
        >
          <option value="">{t("sheet.fields.chooseOption")}</option>
          {groups.size === 1 && groups.has("")
              ? options.map((option) => <option key={option.value}
                                                value={option.value}>{option.label}</option>)
              : [...groups].map(([group, entries]) => (
                  <optgroup key={group} label={group || t("sheet.fields.otherOptions")}>
                    {entries.map((option) => <option key={option.value}
                                                     value={option.value}>{option.label}</option>)}
                  </optgroup>
              ))}
        </select>
      </span>
  );
}

export function SpecialtyInput({ visible, label, value, printHidden = false, onChange }: {
  visible: boolean;
  label: string;
  value: string;
  printHidden?: boolean;
  onChange: (value: string) => void;
}) {
  const { t } = useI18n();
  const [focused, setFocused] = useState(false);
  if (!visible && !focused) return null;
  return <div className={printHidden ? "no-print" : undefined} onFocus={() => setFocused(true)}
              onBlur={() => setFocused(false)}>
    <ChoiceInput options={[]} className="trait-specialty"
                 aria-label={t("sheet.fields.specialtyFor", { trait: label })}
                 placeholder={t("sheet.fields.specialty")} value={value} onChange={onChange}/>
  </div>;
}

export function NotesInput({ value, placeholder, label, className = "", onChange }: {
  value: string;
  placeholder: string;
  label: string;
  className?: string;
  onChange: (value: string) => void;
}) {
  return (
      <textarea
          className={`sheet-textarea screen-notes${className ? ` ${className}` : ""}`}
          aria-label={label}
          placeholder={placeholder}
          value={value}
          onChange={(event) => {
            onChange(event.target.value);
          }}
      />
  );
}

export function DynamicDotList({
  title,
  items,
  max,
  suggestions,
  description,
  effect,
  allowAdd = true,
  showSpecialty = true,
  selectAbilityGroup = false,
  disciplineClassifications,
  onChange
}: {
  title: string;
  items: NamedTrait[];
  max: number;
  suggestions: Choice[];
  description?: (item: NamedTrait) => string;
  effect?: (item: NamedTrait) => string;
  allowAdd?: boolean;
  showSpecialty?: boolean;
  selectAbilityGroup?: boolean;
  disciplineClassifications?: Record<string, "clan" | "other" | "unknown">;
  onChange: (next: NamedTrait[], previous: NamedTrait[]) => void;
}) {
  const { t } = useI18n();
  const updateItems = (next: NamedTrait[]) => {
    onChange(next, items);
  };

  return (
      <div className="d-flex flex-column gap-1">
        {items.length === 0 && (
            <div className="small no-print" style={{ color: "var(--sheet-muted)" }}>
              {t("sheet.fields.emptyList")}
            </div>
        )}
        {items.map((item, idx) => (
            <div key={item.id} className={selectAbilityGroup ? "trait-row" : undefined}>
              <div className="dynamic-trait-main">
                <ChoiceInput
                    options={suggestions}
                    choiceContext={`${title}: ${choiceLabel(suggestions, item.name) || idx + 1}`}
                    aria-label={t("sheet.fields.entryLabel", {
                      group: title, entry: choiceLabel(suggestions, item.name) || idx + 1
                    })}
                    className="sheet-input flex-grow-1"
                    placeholder={t("sheet.fields.entryName")}
                    value={item.name}
                    onChange={(name) => {
                      const next = [...items];
                      next[idx] = {
                        ...item, name,
                        ...(disciplineClassifications && !sameChoice(suggestions, name, item.name)
                            ? { clanDiscipline: null } : {})
                      };
                      updateItems(next);
                    }}
                />
                <DotRating
                    value={item.value}
                    min={0}
                    max={max}
                    label={choiceLabel(suggestions, item.name) || t("sheet.fields.entryName")}
                    onChange={(val) => {
                      const next = [...items];
                      next[idx] = { ...item, value: val };
                      updateItems(next);
                    }}
                />
                <button
                    type="button"
                    className="sheet-remove-btn no-print"
                    aria-label={t("sheet.fields.removeEntry", { name: choiceLabel(suggestions, item.name) || `${title} ${idx + 1}` })}
                    onClick={() => updateItems(items.filter((_, i) => i !== idx))}
                >
                  <span aria-hidden="true">×</span>
                </button>
              </div>
              {disciplineClassifications && (
                  <select className="form-select form-select-sm my-1 no-print"
                          aria-label={t("sheet.fields.disciplineKindFor", { name: choiceLabel(suggestions, item.name) || title })}
                          value={item.clanDiscipline == null ? "auto" : item.clanDiscipline ? "clan" : "other"}
                          onChange={(event) => {
                            const next = [...items];
                            next[idx] = {
                              ...item, clanDiscipline: event.target.value === "auto"
                                  ? null : event.target.value === "clan"
                            };
                            updateItems(next);
                          }}>
                    <option value="auto">{t(`sheet.fields.disciplineAuto.${
                        disciplineClassifications[item.id] ?? "unknown"}`)}</option>
                    <option value="clan">{t("sheet.fields.disciplineClan")}</option>
                    <option value="other">{t("sheet.fields.disciplineOther")}</option>
                  </select>
              )}
              {selectAbilityGroup && (
                  <>
                    <select className="form-select form-select-sm my-1 no-print"
                            aria-label={t("sheet.fields.abilityGroupFor", { name: choiceLabel(suggestions, item.name) || title })}
                            value={item.abilityGroup ?? ""}
                            onChange={(event) => {
                              const next = [...items];
                              const abilityGroup = event.target.value as NamedTrait["abilityGroup"];
                              next[idx] = { ...item, abilityGroup: abilityGroup || null };
                              updateItems(next);
                            }}>
                      <option value="">{t("sheet.fields.abilityGroupUnset")}</option>
                      <option value="talents">{t("sheet.groups.talents")}</option>
                      <option value="skills">{t("sheet.groups.skills")}</option>
                      <option value="knowledges">{t("sheet.groups.knowledges")}</option>
                    </select>
                    <span className="d-none d-print-block small">
                      {item.abilityGroup ? t(`sheet.groups.${item.abilityGroup}`) : t("sheet.fields.abilityGroupUnset")}
                    </span>
                  </>
              )}
              {showSpecialty && (
                  <SpecialtyInput
                      visible={(item.specialty?.length ?? 0) > 0
                          || (selectAbilityGroup || Boolean(disciplineClassifications)) && item.value >= 4}
                      label={choiceLabel(suggestions, item.name) || title}
                      value={item.specialty ?? ""}
                      printHidden={selectAbilityGroup || Boolean(disciplineClassifications)}
                      onChange={(specialty) => {
                        const next = [...items];
                        next[idx] = { ...item, specialty };
                        updateItems(next);
                      }}/>
              )}
              {description &&
                  <TraitRatingDescriptions item={item} max={max} description={description}
                                           effect={effect?.(item)}
                                           name={choiceLabel(suggestions, item.name) || t("sheet.fields.entryName")}/>}
            </div>
        ))}
        {allowAdd && <button
            type="button"
            className="btn btn-sm btn-outline-secondary mt-1 align-self-start no-print"
            onClick={() => updateItems([...items, {
              id: makeId(),
              name: "",
              value: 0,
              specialty: ""
            }])}
        >
          + {t("sheet.fields.addEntry")}
        </button>}
      </div>
  );
}

function TraitRatingDescriptions({ item, max, description, effect, name }: {
  item: NamedTrait;
  max: number;
  description: (item: NamedTrait) => string;
  effect?: string;
  name: string;
}) {
  const { t } = useI18n();
  const current = description(item);
  const levels = Array.from({ length: max }, (_, index) => description({
    ...item,
    value: index + 1
  }));
  const hasLevels = levels.every(Boolean) && new Set(levels).size > 1;
  if (!current && !hasLevels) return null;
  return (
      <div className="small no-print" style={{ color: "var(--sheet-muted)" }}>
        {current && <div>{current}</div>}
        {effect && <div>{effect}</div>}
        {hasLevels && (
            <details>
              <summary aria-label={t("sheet.fields.allLevelsFor", { name })}>
                {t("sheet.fields.allLevels")}
              </summary>
              <ol className="mb-1 ps-4">
                {levels.map((text, index) => (
                    <li key={index}
                        aria-current={item.value === index + 1 ? "true" : undefined}>{text}</li>
                ))}
              </ol>
            </details>
        )}
      </div>
  );
}

export function CostedTraitList({
  title,
  items,
  suggestions,
  onChange
}: {
  title: string;
  items: CostedTrait[];
  suggestions: CostedChoice[];
  onChange: (next: CostedTrait[], previous: CostedTrait[]) => void;
}) {
  const { t } = useI18n();
  const listId = useId();
  const groups = useMemo(() => {
    const result = new Map<string, Array<{ choice: CostedChoice; label: string }>>();
    for (const choice of suggestions) {
      const group = choice.group ?? "";
      const label = t("sheet.fields.costedOption", { name: choice.label, cost: choice.cost });
      result.set(group, [...(result.get(group) ?? []), { choice, label }]);
    }
    return result;
  }, [suggestions, t]);
  const updateItems = (next: CostedTrait[]) => {
    onChange(next, items);
  };

  return (
      <div className="d-flex flex-column gap-1">
        <div className="small fw-semibold text-uppercase" style={{ color: "var(--sheet-muted)" }}>
          {title}
        </div>
        {items.length === 0 && (
            <div className="small no-print" style={{ color: "var(--sheet-muted)" }}>
              {t("sheet.fields.emptyList")}
            </div>
        )}
        {items.map((item, idx) => {
          const selected = findCostedChoice(suggestions, item.name, item.cost);
          const entryName = selected?.label ?? item.name;
          const issue = costedChoiceIssue(suggestions, item.name, item.cost);
          const issueId = `${listId}-${idx}`;
          const fullLabel = entryName ? t("sheet.fields.costedOption", {
            name: entryName,
            cost: item.cost
          }) : "";
          return <div key={item.id} className="costed-trait-row">
            <div className="d-flex align-items-center gap-1">
              <select className="form-select form-select-sm flex-grow-1 no-print"
                      style={{ minWidth: 0 }}
                      aria-label={t("sheet.fields.entryLabel", {
                        group: title,
                        entry: entryName || idx + 1
                      })}
                      aria-describedby={issue ? issueId : undefined}
                      title={fullLabel || undefined}
                      value={selected ? costedChoiceKey(selected) : item.name ? "imported" : ""}
                      onChange={(event) => {
                        const choice = suggestions.find((option) => costedChoiceKey(option) === event.target.value);
                        if (!choice) return;
                        const next = [...items];
                        const sameTrait = [choice.value, ...(choice.aliases ?? [])]
                        .some((alias) => normalizeChoice(alias) === normalizeChoice(item.name));
                        next[idx] = {
                          ...item, name: choice.value, cost: choice.cost,
                          detail: sameTrait ? item.detail : ""
                        };
                        updateItems(next);
                      }}>
                <option value="" disabled>{t("sheet.fields.chooseOption")}</option>
                {!selected && item.name && <option value="imported" disabled>
                  {t("sheet.fields.costedOption", { name: item.name, cost: item.cost })}
                </option>}
                {[...groups].map(([group, entries]) => (
                    <optgroup key={group} label={group || t("sheet.fields.otherOptions")}>
                      {entries.map(({ choice, label }) => <option key={costedChoiceKey(choice)}
                                                                  value={costedChoiceKey(choice)}>
                        {label}
                      </option>)}
                    </optgroup>
                ))}
              </select>
              {entryName && <span className="small flex-shrink-0 no-print" title={fullLabel}>
                {t("sheet.fields.costedPointsShort", { count: item.cost })}
              </span>}
              {entryName && <span
                  className="d-none d-print-flex justify-content-between gap-2 w-100 costed-print-row">
                <span>{entryName}</span>
                <span className="costed-print-cost">{item.cost}</span>
              </span>}
              <button
                  type="button"
                  className="sheet-remove-btn no-print"
                  aria-label={t("sheet.fields.removeEntry", { name: entryName || `${title} ${idx + 1}` })}
                  onClick={() => updateItems(items.filter((_, i) => i !== idx))}
              >
                <span aria-hidden="true">×</span>
              </button>
            </div>
            {entryName && <>
              <input className="form-control form-control-sm mt-1 no-print" type="text"
                     aria-label={t("sheet.fields.costedDetailLabel", { name: entryName })}
                     placeholder={t("sheet.fields.costedDetailPlaceholder")}
                     value={item.detail ?? ""}
                     onChange={(event) => {
                       const next = [...items];
                       next[idx] = { ...item, detail: event.target.value };
                       updateItems(next);
                     }}/>
              {item.detail && <div
                  className="d-none d-print-block small costed-print-detail">{item.detail}</div>}
            </>}
            {issue && <p id={issueId} className="small text-body-secondary mb-0 no-print">
              {t(`sheet.fields.costedIssues.${issue}`)}
            </p>}
          </div>;
        })}
        <button
            type="button"
            className="btn btn-sm btn-outline-secondary mt-1 align-self-start no-print"
            onClick={() => updateItems([...items, { id: makeId(), name: "", cost: 0 }])}
        >
          + {t("sheet.fields.addEntry")}
        </button>
      </div>
  );
}
