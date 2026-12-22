import { useMemo } from "react";
import compendium from "../../../../backend/src/main/resources/systems/vtm-compendium.json";
import costedTraits from "../../../../backend/src/main/resources/systems/vtm-costed-traits.json";
import { backgroundEffectKey, backgroundRatingKey } from "../catalog/backgroundRatings";
import { type Choice, choiceLabel, disciplineLabel, normalizeChoice } from "../catalog/choiceLabels";
import { buildCostedChoices } from "../catalog/costedChoices";
import choiceGroups from "../../../../backend/src/main/resources/systems/vtm-choice-groups.json";
import vtmclChoices from "../../../../backend/src/main/resources/systems/vtm-choices.json";
import { useI18n } from "../../i18n/useI18n";
import { DotRating } from "../widgets/DotRating";
import { ChoiceInput, DynamicDotList, SpecialtyInput } from "../widgets/sheetPrimitives";
import { VampireV20BackPage } from "./VampireV20BackPage";
import type {
  AssistantReport, CharacterDocument, HealthState, NamedTrait, SystemManifest, TraitPatch
} from "../../types";

interface VampireV20SheetProps {
  inert: boolean;
  manifest: SystemManifest;
  character: CharacterDocument;
  portraitVersion: string;
  portraitBusy: boolean;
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

export function VampireV20Sheet({
  inert,
  manifest,
  character,
  portraitVersion,
  portraitBusy,
  report,
  onPatch,
  onUploadPortrait,
  onClearPortrait
}: VampireV20SheetProps) {
  const { t, localeCode } = useI18n();
  const customAbilities = useMemo(() => character.customAbilities ?? [], [character.customAbilities]);
  const virtueKeys = ["conscience", "self_control"] as const;
  const pathVirtues = report.virtuePath === character.pathName ? report.pathVirtues ?? {} : {};
  const pathVirtuesDiffer = virtueKeys.some((key) => pathVirtues[key]
      && pathVirtues[key] !== (character.virtueKinds?.[key] ?? key));
  const importedAbilities = customAbilities.filter((item) =>
      !/^(?:talent|skill|knowledge)[12]$/.test(item.id));
  const health = character.health;

  const updateNamedList = (
      kind: "disciplines" | "backgrounds" | "customAbilities",
      list: NamedTrait[], previous: NamedTrait[]
  ) => onPatch({ kind, namedList: list, baseNamedList: previous });

  const updateCustomAbility = (id: string, changes: Partial<NamedTrait>) => {
    const existing = customAbilities.find((trait) => trait.id === id);
    const updated = { id, name: "", value: 0, specialty: "", ...existing, ...changes };
    const next = existing
        ? customAbilities.map((trait) => trait.id === id ? updated : trait)
        : [...customAbilities, updated];
    updateNamedList("customAbilities", next, customAbilities);
  };

  const attrSection = manifest.sections.find((s) => s.id === "attributes");
  const abilSection = manifest.sections.find((s) => s.id === "abilities");
  const metaSection = manifest.sections.find((s) => s.id === "header_meta");
  const advSection = manifest.sections.find((s) => s.id === "advantages");
  const clanDictionary = metaSection?.fields?.find((f) => f.id === "clan")?.dictionaryRef ?? "vtm_v20_clans";
  const disciplineDictionary = advSection?.groups?.find((g) => g.id === "disciplines")?.dictionaryRef ?? "vtm_v20_disciplines";
  const backgroundDictionary = advSection?.groups?.find((g) => g.id === "backgrounds")?.dictionaryRef ?? "vtm_v20_backgrounds";
  const traitMax = Math.max(5, report.traitMax);
  const choices = (dictionary: string, named = false): Choice[] =>
      (manifest.dictionaries?.[dictionary] ?? []).map((id) => {
        const key = `sheet.dictionaries.${dictionary}.${id}`;
        const label = t(key);
        const name = id.split("_")
        .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
        .join(" ");
        return { value: named ? name : id, label: label === key ? name : label };
      });
  const originalChoices = (category: keyof typeof vtmclChoices): Choice[] =>
      vtmclChoices[category].map((item) => ({
        value: item.en,
        label: localeCode.startsWith("ru") ? item.ru : item.en,
        aliases: "aliases" in item ? item.aliases : []
      }));
  const combinedChoices = (base: Choice[], extra: Choice[]): Choice[] => {
    const seen = new Set(base.flatMap(({
      value,
      label
    }) => [normalizeChoice(value), normalizeChoice(label)]));
    return [...base, ...extra.filter(({ value, label }) => {
      if (seen.has(normalizeChoice(value)) || seen.has(normalizeChoice(label))) return false;
      seen.add(normalizeChoice(value));
      seen.add(normalizeChoice(label));
      return true;
    })];
  };
  const localizedGroup = (group: {
    en: string;
    ru: string
  }) => localeCode.startsWith("ru") ? group.ru : group.en;
  const disciplineChoices = () => {
    const original = choiceGroups.disciplines.map((item) => ({
      value: item.en,
      label: localeCode.startsWith("ru") ? item.ru : item.en
    }));
    const all = combinedChoices(choices(disciplineDictionary, true), original);
    return all.map((choice) => {
      const source = choiceGroups.disciplines.find((item) =>
          [item.en, item.ru].some((name) => [choice.value, choice.label].some(
              (text) => normalizeChoice(text) === normalizeChoice(name)
          ))
      );
      return {
        ...choice, aliases: source ? [source.en, source.ru] : [],
        group: source?.group ? localizedGroup(source.group) : undefined
      };
    });
  };
  const backgroundChoices = () => {
    const anarchs = new Set(["Anarch Information Exchange", "Anarch Status", "Armory", "Communal Haven",
      "Communal Haven Luxury", "Communal Haven Size", "Communal Haven Security"]);
    const sabbat = ["Black Hand Membership", "Rituals", "Status Sabbat", "Членство в Чёрной Руке", "Обряды"];
    return choices(backgroundDictionary, true).map((choice) => {
      const source = choiceGroups.backgrounds.find((item) => normalizeChoice(item.en) === normalizeChoice(choice.value));
      return {
        ...choice,
        aliases: source ? [source.en, source.ru] : [],
        group: anarchs.has(choice.value) ? t("sheet.fields.anarchOptions")
            : choice.value === "Status Camarilla" ? t("sheet.fields.camarillaOptions")
                : ["Memento De Morte", "Spirit Slaves"].includes(choice.value) ? t("sheet.fields.giovanniOptions")
                    : choice.value === "Blasphemous Shrine" ? t("sheet.fields.setiteOptions")
                        : choice.value === "Cult" ? t("sheet.fields.trueBlackHandOptions")
                            : sabbat.some((name) => [choice.value, choice.label].includes(name))
                                ? t("sheet.fields.sabbatOptions") : undefined
      };
    });
  };
  const backgroundRating = (item: NamedTrait) => {
    const key = backgroundRatingKey(item.name, item.value, backgroundChoices());
    return key ? t(key) : "";
  };
  const backgroundEffect = (item: NamedTrait) => {
    const key = backgroundEffectKey(item.name, item.value, backgroundChoices());
    return key ? t(key) : "";
  };
  const meritChoices = useMemo(() =>
      buildCostedChoices(compendium.merits, choiceGroups.merits, costedTraits.merits, localeCode), [localeCode]);
  const flawChoices = useMemo(() =>
      buildCostedChoices(compendium.flaws, choiceGroups.flaws, costedTraits.flaws, localeCode), [localeCode]);
  const canonicalChoices = (dictionary: string | undefined, category: keyof typeof vtmclChoices): Choice[] => {
    const original = originalChoices(category);
    const base = (dictionary ? manifest.dictionaries?.[dictionary] ?? [] : []).map((id) => {
      const key = `sheet.dictionaries.${dictionary}.${id}`;
      const translated = t(key);
      const fallbackName = id.split("_")
      .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
      .join(" ");
      const match = original.find((item) =>
          [item.value, item.label, ...(item.aliases ?? [])]
          .some((name) => normalizeChoice(name) === normalizeChoice(fallbackName)));
      return {
        value: match ? match.value : fallbackName,
        label: translated === key ? (match ? match.label : fallbackName) : translated,
        aliases: match ? [id, match.value, match.label, ...(match.aliases ?? [])] : [id]
      };
    });
    return combinedChoices(base, original);
  };
  const fieldChoices = (fieldId: string, dictionary?: string) => {
    if (fieldId === "nature" || fieldId === "demeanor") {
      return canonicalChoices(dictionary, "archetypes")
      .toSorted((a, b) => a.label.localeCompare(b.label, localeCode));
    }
    if (fieldId === "clan") {
      const groupOrder = [
        "Camarilla",
        "Sabbat",
        "Independent",
        "Camarilla bloodlines",
        "Sabbat bloodlines",
        "Independent bloodlines",
        "Exterminated bloodlines"
      ];
      const aliasesOf = (item: (typeof vtmclChoices.clans)[number]) =>
          "aliases" in item && item.aliases ? item.aliases : [];
      return canonicalChoices(dictionary, "clans").map((choice) => {
        const source = vtmclChoices.clans.find((item) =>
            [item.en, item.ru, ...aliasesOf(item)].some((name) =>
                [choice.value, choice.label].some(
                    (text) => normalizeChoice(text) === normalizeChoice(name)
                )
            )
        );
        return {
          choice: {
            ...choice,
            aliases: source
                ? [...(choice.aliases ?? []), source.en, source.ru, ...aliasesOf(source)]
                : choice.aliases,
            group: source ? localizedGroup(source.group) : undefined
          },
          rank: source ? groupOrder.indexOf(source.group.en) : groupOrder.length
        };
      }).toSorted((a, b) =>
          (a.rank === -1 ? groupOrder.length : a.rank) - (b.rank === -1 ? groupOrder.length : b.rank)
          || a.choice.label.localeCompare(b.choice.label, localeCode)
      ).map(({ choice }) => choice);
    }
    if (fieldId === "concept") return originalChoices("concepts");
    return dictionary ? choices(dictionary, true) : [];
  };
  const pathChoices = () => originalChoices("paths").toSorted((a, b) => {
    if (a.value === "Humanity") return -1;
    if (b.value === "Humanity") return 1;
    return a.label.localeCompare(b.label, localeCode);
  });
  const clan = choiceLabel(fieldChoices("clan", clanDictionary), character.clan);

  const specialtySummary = useMemo(() => {
    const entries: Array<{ id: string; trait: string; specialty: string }> = [];
    const traitLabel = (id: string) => {
      const key = `sheet.traits.${id}`;
      const label = t(key);
      return label === key ? id : label;
    };
    for (const [id, spec] of Object.entries(character.attributeSpecialties ?? {})) {
      if (spec.trim()) entries.push({
        id: `attr-${id}`,
        trait: traitLabel(id),
        specialty: spec
      });
    }
    for (const [id, spec] of Object.entries(character.abilitySpecialties ?? {})) {
      if (spec.trim()) entries.push({
        id: `abil-${id}`,
        trait: traitLabel(id),
        specialty: spec
      });
    }
    for (const item of customAbilities) {
      if (item.specialty?.trim()) {
        entries.push({
          id: `cust-${item.id}`,
          trait: item.name || item.id,
          specialty: item.specialty
        });
      }
    }
    for (const item of character.disciplines ?? []) {
      if (item.specialty?.trim()) {
        entries.push({
          id: `disc-${item.id}`,
          trait: disciplineLabel(item.name, localeCode) || item.id,
          specialty: item.specialty
        });
      }
    }
    return entries;
  }, [character.abilitySpecialties, character.attributeSpecialties, character.disciplines, customAbilities, localeCode, t]);

  return (
      <div className="sheet-pages">
        <article
            className="sheet-canvas sheet-page"
            data-sheet-skin={manifest.skinId}
            data-sheet-page="1"
            inert={inert}
        >
          <div className="vtm-sheet-banner">
            <div>
              <h2 className="vtm-sheet-brand">{t(manifest.titleKey)}</h2>
              <div className="small text-uppercase no-print"
                   style={{ color: "var(--sheet-muted)" }}>
                {clan
                    ? t("sheet.fields.clanGeneration", { clan, generation: character.generation })
                    : t("sheet.fields.generationOnly", { generation: character.generation })}
              </div>
            </div>
          </div>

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
                          <div key={field.id}>
                            <label className="sheet-field-label" htmlFor={`field-${field.id}`}>
                              {t(field.labelKey)}
                            </label>
                            <select
                                id={`field-${field.id}`}
                                className="sheet-input no-print"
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
                            <span
                                className="print-choice-value sheet-input">{Number(value) || 13}</span>
                          </div>
                      );
                    }

                    const options = fieldChoices(field.id, field.dictionaryRef);

                    return (
                        <div key={field.id}>
                          <label className="sheet-field-label" htmlFor={`field-${field.id}`}>
                            {t(field.labelKey)}
                          </label>
                          <ChoiceInput
                              key={character.id}
                              id={`field-${field.id}`}
                              choiceContext={t(field.labelKey)}
                              options={options}
                              className="sheet-input"
                              value={String(value)}
                              onChange={(stringValue) => onPatch({
                                kind: "meta",
                                key: field.id,
                                stringValue
                              })}
                          />
                        </div>
                    );
                  })}
                </div>
              </section>
          )}

          {attrSection?.groups && (
              <section className="sheet-section">
                <h3 className="sheet-section-title">{t(attrSection.titleKey)}</h3>
                <div className="sheet-columns-3 sheet-trait-columns">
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
                                      min={report.attributeMinimums?.[itemId] ?? 1}
                                      max={traitMax}
                                      label={label}
                                      onChange={(next) =>
                                          onPatch({
                                            kind: "attribute",
                                            key: itemId,
                                            intValue: next
                                          })
                                      }
                                  />
                                </div>
                                <SpecialtyInput
                                    visible={val >= 4 || spec.length > 0}
                                    label={label}
                                    value={spec}
                                    printHidden
                                    onChange={(stringValue) =>
                                        onPatch({
                                          kind: "attributeSpecialty",
                                          key: itemId,
                                          stringValue
                                        })
                                    }
                                />
                              </div>
                          );
                        })}
                      </div>
                  ))}
                </div>
              </section>
          )}

          {abilSection?.groups && (
              <section className="sheet-section">
                <h3 className="sheet-section-title">{t(abilSection.titleKey)}</h3>
                <div className="sheet-columns-3 sheet-trait-columns">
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
                                <SpecialtyInput
                                    visible={val >= 4 || spec.length > 0
                                        || Boolean(val > 0 && report.earlySpecialtyAbilities?.includes(itemId))}
                                    label={label}
                                    value={spec}
                                    printHidden
                                    onChange={(stringValue) =>
                                        onPatch({
                                          kind: "abilitySpecialty",
                                          key: itemId,
                                          stringValue
                                        })
                                    }
                                />
                              </div>
                          );
                        })}
                        {group.allowCustomEntries && ([1, 2] as const).map((slot) => {
                          const prefixes: Record<string, string> = {
                            talents: "talent", skills: "skill", knowledges: "knowledge"
                          };
                          const prefix = prefixes[group.id];
                          if (!prefix) return null;
                          const id = `${prefix}${slot}`;
                          const trait = customAbilities.find((item) => item.id === id);
                          const label = t("sheet.fields.customAbility", {
                            group: t(group.titleKey), number: slot
                          });
                          return (
                              <div key={id} className="trait-row">
                                <div className="trait-main">
                                  <ChoiceInput options={[]} className="sheet-input"
                                               aria-label={label}
                                               placeholder={t("sheet.fields.customAbilityPlaceholder")}
                                               value={trait?.name ?? ""}
                                               onChange={(name) => updateCustomAbility(id, { name })}/>
                                  <DotRating value={trait?.value ?? 0} max={traitMax}
                                             label={trait?.name || label}
                                             onChange={(value) => updateCustomAbility(id, { value })}/>
                                </div>
                                <SpecialtyInput
                                    visible={(trait?.value ?? 0) >= 4 || (trait?.specialty?.length ?? 0) > 0}
                                    label={trait?.name || label}
                                    value={trait?.specialty ?? ""}
                                    printHidden
                                    onChange={(specialty) => updateCustomAbility(id, { specialty })}/>
                              </div>
                          );
                        })}
                      </div>
                  ))}
                </div>
              </section>
          )}

          {importedAbilities.length > 0 && (
              <section className="sheet-section">
                <h3 className="sheet-section-title">{t("sheet.fields.unassignedAbilities")}</h3>
                <p className="small no-print" style={{ color: "var(--sheet-muted)" }}>
                  {t("sheet.fields.unassignedAbilitiesHint")}
                </p>
                <DynamicDotList title={t("sheet.fields.unassignedAbilities")}
                                items={importedAbilities}
                                max={traitMax} suggestions={[]} allowAdd={false} selectAbilityGroup
                                onChange={(list) => {
                                  const edited = new Map(list.map((item) => [item.id, item]));
                                  const next = customAbilities.flatMap((item) =>
                                      /^(?:talent|skill|knowledge)[12]$/.test(item.id)
                                          ? [item] : edited.has(item.id) ? [edited.get(item.id)!] : []);
                                  updateNamedList("customAbilities", next, customAbilities);
                                }}/>
              </section>
          )}

          <section className="sheet-section">
            <h3 className="sheet-section-title">{t("sheet.sections.advantages")}</h3>
            <div className="sheet-columns-3 sheet-trait-columns">
              <div>
                <h4 className="sheet-group-title">{t("sheet.groups.disciplines")}</h4>
                <p className="small no-print" style={{ color: "var(--sheet-muted)" }}>
                  {t("sheet.fields.disciplineAffiliationHint")}
                </p>
                <DynamicDotList
                    title={t("sheet.groups.disciplines")}
                    items={character.disciplines}
                    max={traitMax}
                    suggestions={disciplineChoices()}
                    disciplineClassifications={report.disciplineClassifications}
                    onChange={(list, previous) => updateNamedList("disciplines", list, previous)}
                />
              </div>

              <div>
                <h4 className="sheet-group-title">{t("sheet.groups.backgrounds")}</h4>
                <DynamicDotList
                    title={t("sheet.groups.backgrounds")}
                    items={character.backgrounds}
                    max={5}
                    suggestions={backgroundChoices()}
                    description={backgroundRating}
                    effect={backgroundEffect}
                    onChange={(list, previous) => updateNamedList("backgrounds", list, previous)}
                />
              </div>

              <div>
                <h4 className="sheet-group-title">{t("sheet.groups.virtues")}</h4>
                <p className="small sheet-hint no-print">{t("sheet.virtueChoiceHint")}</p>
                {pathVirtuesDiffer &&
                    <button type="button" className="btn btn-sm btn-outline-secondary no-print mb-1"
                            onClick={() => onPatch({
                              kind: "applyPathVirtues",
                              stringValue: character.pathName,
                              pathVirtues
                            })}>
                      {t("sheet.usePathVirtues")}</button>}
                {(["conscience", "self_control", "courage"] as const).map((key) => {
                  const alternate = key === "conscience" ? "conviction" : key === "self_control" ? "instinct" : null;
                  const selected = alternate && character.virtueKinds?.[key] === alternate ? alternate : key;
                  const label = t(`sheet.virtueNames.${selected}`);
                  return (
                      <div key={key} className="trait-row">
                        <div className="trait-main">
                          {alternate ? <>
                            <select className="trait-name virtue-select no-print"
                                    aria-label={t(`sheet.traits.${key}`)}
                                    value={selected} onChange={(event) => onPatch({
                              kind: "virtueKind", key,
                              stringValue: event.target.value
                            })}>
                              <option value={key}>{t(`sheet.virtueNames.${key}`)}</option>
                              <option
                                  value={alternate}>{t(`sheet.virtueNames.${alternate}`)}</option>
                            </select>
                            <span className="trait-name print-choice-value">{label}</span>
                          </> : <span className="trait-name">{label}</span>}
                          <DotRating
                              value={character.virtues[key] ?? 1}
                              min={selected === alternate ? 0 : 1}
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

          <section className="sheet-section">
            <h3 className="sheet-section-title">{t("sheet.sections.status")}</h3>
            <div className="sheet-columns-3">
              <div className="vtm-specialties-summary">
                <h4 className="sheet-group-title">{t("sheet.sections.specialties")}</h4>
                <div className="vtm-specialties-head">
                  <span>{t("sheet.fields.specialtyTrait")}</span>
                  <span>{t("sheet.fields.specialtyValue")}</span>
                </div>
                {specialtySummary.length === 0 ? (
                    <>
                      <p className="small sheet-hint mb-0 no-print">
                        {t("sheet.fields.specialtiesAutoHint")}
                      </p>
                      <div className="print-ruled-lines" aria-hidden="true">
                        {Array.from({ length: 6 }, (_, idx) => (
                            <div key={idx} className="print-ruled-line"/>
                        ))}
                      </div>
                    </>
                ) : (
                    <ul className="vtm-specialties-list">
                      {specialtySummary.map((entry) => (
                          <li key={entry.id}>
                            <span>{entry.trait}</span>
                            <span>{entry.specialty}</span>
                          </li>
                      ))}
                    </ul>
                )}
              </div>

              <div className="d-flex flex-column gap-3">
                <div>
                  <h4 className="sheet-group-title">{t("sheet.fields.humanity")}</h4>
                  <div className="d-flex gap-2 mb-2">
                    <ChoiceInput
                        options={pathChoices()}
                        className="sheet-input"
                        aria-label={t("sheet.fields.pathName")}
                        choiceContext={t("sheet.fields.pathName")}
                        placeholder={t("sheet.fields.pathName")}
                        value={character.pathName}
                        onChange={(stringValue) => onPatch({ kind: "pathName", stringValue })}
                    />
                    <ChoiceInput
                        options={[]}
                        className="sheet-input"
                        style={{ maxWidth: 96 }}
                        aria-label={t("sheet.fields.bearing")}
                        placeholder={t("sheet.fields.bearing")}
                        value={character.pathBearing}
                        onChange={(stringValue) => onPatch({
                          kind: "pathBearing",
                          stringValue
                        })}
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
                    {t("sheet.fields.temporary")} ({character.willpowerTemporary}/{character.willpowerPermanent})
                  </div>
                  <div className="pool-grid" role="group"
                       aria-label={`${t("sheet.fields.willpower")} (${t("sheet.fields.temporary")})`}>
                    {Array.from({ length: 10 }, (_, idx) => {
                      const box = idx + 1;
                      const filled = box <= character.willpowerTemporary;
                      return (
                          <button
                              key={box}
                              type="button"
                              className={`pool-box${filled ? " is-filled" : ""}`}
                              aria-label={`${t("sheet.fields.willpower")} (${t("sheet.fields.temporary")}) ${box}`}
                              aria-pressed={filled}
                              disabled={box > character.willpowerPermanent && !filled}
                              onClick={() =>
                                  onPatch({
                                    kind: "willpowerTemporary",
                                    intValue: Math.min(character.willpowerPermanent,
                                        box === character.willpowerTemporary ? box - 1 : box)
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
                  <div className="pool-grid" role="group" aria-label={t("sheet.fields.blood_pool")}>
                    {Array.from({ length: Math.min(report.bloodPoolMax, 50) }, (_, idx) => {
                      const val = idx + 1;
                      const filled = val <= character.bloodPool;
                      return (
                          <button
                              key={val}
                              type="button"
                              className={`pool-box${filled ? " is-filled" : ""}`}
                              aria-label={`${t("sheet.fields.blood_pool")} ${val}`}
                              aria-pressed={filled}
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

              <div className="d-flex flex-column gap-3">
                <div>
                  <h4 className="sheet-group-title">{t("sheet.fields.health")}</h4>
                  {HEALTH_LEVELS.flatMap((level, idx) => idx === 0
                  && (report.extraBruisedHealth || (health[7] != null && health[7] !== "none"))
                      ? [{ ...level, index: idx }, { key: "extraBruised", penalty: "", index: 7 }]
                      : [{ ...level, index: idx }]).map((level) => {
                    const state: HealthState = health[level.index] ?? "none";
                    return (
                        <div key={level.key} className="health-row">
                          <span>{t(`sheet.healthLevels.${level.key}`)}</span>
                          <div className="d-flex align-items-center">
                            {level.penalty &&
                                <span className="health-penalty">{level.penalty}</span>}
                            <button
                                type="button"
                                className={`health-box state-${state}`}
                                title={t(`sheet.healthLevels.state_${state}`)}
                                aria-label={`${t(`sheet.healthLevels.${level.key}`)}: ${t(`sheet.healthLevels.state_${state}`)}`}
                                onClick={() => {
                                  const nextIdx = (HEALTH_CYCLE.indexOf(state) + 1) % HEALTH_CYCLE.length;
                                  onPatch({
                                    kind: "healthSlot", intValue: level.index,
                                    stringValue: HEALTH_CYCLE[nextIdx]
                                  });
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
                  <ChoiceInput
                      options={[]}
                      className="sheet-input text-center fw-bold fs-5"
                      aria-label={t("sheet.fields.experience")}
                      value={character.experienceText}
                      onChange={(value) =>
                          onPatch({
                            kind: "experienceText",
                            stringValue: value
                          })
                      }
                  />
                </div>
              </div>
            </div>
          </section>
        </article>

        <VampireV20BackPage
            inert={inert}
            skinId={manifest.skinId}
            character={character}
            portraitVersion={portraitVersion}
            portraitBusy={portraitBusy}
            meritChoices={meritChoices}
            flawChoices={flawChoices}
            onPatch={onPatch}
            onUploadPortrait={onUploadPortrait}
            onClearPortrait={onClearPortrait}
        />
      </div>
  );
}
