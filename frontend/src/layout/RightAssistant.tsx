import { useState } from "react";
import { useI18n } from "../i18n/useI18n";
import { backgroundLabel, disciplineLabel } from "../sheet/catalog/choiceLabels";
import type { AssistantReport, CharacterDocument, SystemManifest, TraitPatch } from "../types";

const generationScaledKinds = new Set(["attribute", "ability", "clanDiscipline", "otherDiscipline", "caitiffDiscipline", "secondaryPath"]);

interface RightAssistantProps {
  inert: boolean;
  pending: boolean;
  report: AssistantReport;
  manifest: SystemManifest;
  mode: AssistantReport["mode"];
  character: CharacterDocument;
  experienceText: string;
  onPatch: (patch: TraitPatch) => void;
}

export function RightAssistant({
  report,
  manifest,
  mode,
  character,
  experienceText,
  onPatch,
  inert,
  pending
}: RightAssistantProps) {
  const { t, localeCode } = useI18n();
  const [xpKind, setXpKind] = useState("attribute");
  const [xpCurrent, setXpCurrent] = useState(1);
  const [purchaseKind, setPurchaseKind] = useState("attribute");
  const [purchaseId, setPurchaseId] = useState("");
  const xpKinds = Object.keys(report.xpQuotes);
  const selectedKind = xpKinds.includes(xpKind) ? xpKind
      : xpKind.endsWith("Discipline") ? xpKinds.find((kind) => kind.endsWith("Discipline")) ?? xpKinds[0]
          : xpKinds[0];
  const availableQuotes = selectedKind ? report.xpQuotes[selectedKind].filter((quote) =>
      !generationScaledKinds.has(selectedKind) || quote.current < report.traitMax) : [];
  const selectedQuote = availableQuotes.find((quote) => quote.current === xpCurrent) ?? availableQuotes[0];
  const sectionItems = (sectionId: string) => manifest.sections.find((section) => section.id === sectionId)
  ?.groups?.flatMap((group) => group.items ?? []) ?? [];
  const purchaseTargets = (() => {
    switch (purchaseKind) {
      case "attribute":
      case "ability":
        return sectionItems(purchaseKind === "attribute" ? "attributes" : "abilities").map((id) => ({
          id,
          name: t(`sheet.traits.${id}`),
          value: (purchaseKind === "attribute" ? character.attributes : character.abilities)[id]
              ?? (purchaseKind === "attribute" ? 1 : 0),
          quoteKind: purchaseKind
        }));
      case "customAbility":
      case "discipline":
        return (purchaseKind === "discipline" ? character.disciplines : character.customAbilities)
        .filter((trait) => trait.name.trim()).map((trait) => {
          const classification = trait.clanDiscipline == null ? report.disciplineClassifications[trait.id]
              : trait.clanDiscipline ? "clan" : "other";
          return {
            id: trait.id,
            name: purchaseKind === "discipline" ? disciplineLabel(trait.name, localeCode)
                : trait.name,
            value: trait.value,
            quoteKind: purchaseKind === "customAbility" ? "ability"
                : report.xpQuotes.caitiffDiscipline ? "caitiffDiscipline"
                    : classification === "clan" ? "clanDiscipline"
                        : classification === "other" ? "otherDiscipline" : ""
          };
        });
      case "virtue":
        return ["conscience", "self_control", "courage"].map((id) => ({
          id, name: t(`sheet.virtueNames.${character.virtueKinds?.[id] ?? id}`),
          value: character.virtues[id] ?? 1, quoteKind: "virtue"
        }));
      case "humanity":
        return [{
          id: "humanity",
          name: t("sheet.fields.humanity"),
          value: character.humanity,
          quoteKind: "humanity"
        }];
      default:
        return [{
          id: "willpower", name: t("sheet.fields.willpower"), value: character.willpowerPermanent,
          quoteKind: "willpower"
        }];
    }
  })();
  const purchaseTarget = purchaseTargets.find((target) => target.id === purchaseId) ?? purchaseTargets[0];
  const purchaseQuote = purchaseTarget && report.xpQuotes[purchaseTarget.quoteKind]
  ?.find((quote) => quote.current === purchaseTarget.value);
  const numericExperience = /^\d+$/.test(experienceText.trim()) ? Number(experienceText.trim()) : Number.NaN;

  const rankLabel = (rank: string) => {
    switch (rank) {
      case "primary":
        return t("assistant.priorityPrimary");
      case "secondary":
        return t("assistant.prioritySecondary");
      default:
        return t("assistant.priorityTertiary");
    }
  };

  return (
      <aside id="creation-assistant" className="right-assistant" aria-label={t("assistant.title")}
             inert={inert}>
        <div className="d-flex align-items-center justify-content-between gap-2">
          <h2 className="h6 mb-0 text-uppercase fw-bold">{t("assistant.title")}</h2>
        </div>

        <div className="btn-group assistant-mode-group" role="group"
             aria-label={t("assistant.modeLabel")}>
          <button
              type="button"
              className={`btn btn-sm ${mode === "creation" ? "btn-danger" : "btn-outline-secondary"}`}
              aria-pressed={mode === "creation"}
              onClick={() => onPatch({ kind: "mode", stringValue: "creation" })}
          >
            {t("assistant.modeCreation")}
          </button>
          <button
              type="button"
              className={`btn btn-sm ${mode === "freebie" ? "btn-danger" : "btn-outline-secondary"}`}
              aria-pressed={mode === "freebie"}
              onClick={() => onPatch({ kind: "mode", stringValue: "freebie" })}
          >
            {t("assistant.modeFreebie")}
          </button>
          <button
              type="button"
              className={`btn btn-sm ${mode === "experience" ? "btn-danger" : "btn-outline-secondary"}`}
              aria-pressed={mode === "experience"}
              disabled={report.freebies?.started && mode !== "experience"}
              title={report.freebies?.started && mode !== "experience" ? t("assistant.freebieFinish") : undefined}
              onClick={() => {
                if (mode === "experience" || globalThis.confirm(t("assistant.freebieFinishConfirm"))) {
                  onPatch({ kind: "mode", stringValue: "experience" });
                }
              }}
          >
            {t("assistant.modeExperience")}
          </button>
        </div>

        {pending && <p className="small mb-0" role="status">{t("assistant.updating")}</p>}

        <section>
          <div className="assistant-metric">
            <span>{t("assistant.bloodLimits")}</span>
            <strong>
              {report.bloodPoolMax} / {report.bloodPerTurn}
            </strong>
          </div>
          <div className="assistant-metric">
            <span>{t("assistant.traitCap")}</span>
            <strong>{report.traitMax}</strong>
          </div>
          {mode !== "experience" && <>
            <div className="assistant-metric">
              <span>{t("assistant.baselineHumanity")}</span>
              <strong>{report.baselineHumanity}</strong>
            </div>
            <div className="assistant-metric">
              <span>{t("assistant.baselineWillpower")}</span>
              <strong>{report.baselineWillpower}</strong>
            </div>
            {(report.virtues.overage > 0 || Object.keys(character.initialVirtues ?? {}).length > 0) &&
                <div className="mt-2">
                  <div className="small fw-semibold">{t("assistant.initialVirtuesTitle")}</div>
                  <p className="small text-body-secondary mb-1">{t("assistant.initialVirtuesHint")}</p>
                  {(["conscience", "self_control", "courage"] as const).map((key) => {
                    const name = t(`sheet.virtueNames.${character.virtueKinds?.[key] ?? key}`);
                    const initial = character.initialVirtues?.[key];
                    return <label key={key} className="assistant-metric">
                      <span>{name}</span>
                      <select className="form-select form-select-sm w-auto"
                              value={initial ?? -1}
                              aria-label={t("assistant.initialVirtueLabel", { virtue: name })}
                              onChange={(event) => onPatch({
                                kind: "initialVirtue", key,
                                intValue: Number(event.target.value)
                              })}>
                        <option value={-1}>{t("assistant.initialVirtueUnspecified")}</option>
                        {initial !== undefined && initial !== -1 && (initial < 1 || initial > 5) &&
                            <option value={initial} disabled>{initial}</option>}
                        {[1, 2, 3, 4, 5].map((value) => <option key={value} value={value}
                                                                disabled={value > (character.virtues[key] ?? 0)}>{value}</option>)}
                      </select>
                    </label>;
                  })}
                </div>}
          </>}
        </section>

        {mode === "creation" ? (
            <>
              <section>
                <div
                    className="small fw-bold text-uppercase mb-1">{t("assistant.attributesTitle")}</div>
                {report.attributePriorities.map((a) => (
                    <div key={a.groupId} className="assistant-metric">
                <span>
                  {t(`sheet.groups.${a.groupId}`)} ({rankLabel(a.rank)})
                </span>
                      <strong className={a.spent > a.target ? "assistant-over" : ""}>
                        {a.spent} / {a.target}
                      </strong>
                    </div>
                ))}
              </section>

              <section>
                <div
                    className="small fw-bold text-uppercase mb-1">{t("assistant.abilitiesTitle")}</div>
                {report.abilityPriorities.map((a) => (
                    <div key={a.groupId} className="assistant-metric">
                <span>
                  {t(`sheet.groups.${a.groupId}`)} ({rankLabel(a.rank)})
                </span>
                      <strong className={a.spent > a.target ? "assistant-over" : ""}>
                        {a.spent} / {a.target}
                      </strong>
                    </div>
                ))}
              </section>

              <section>
                <div
                    className="small fw-bold text-uppercase mb-1">{t("assistant.advantagesTitle")}</div>
                <div className="assistant-metric">
                  <span>{t("assistant.disciplines")}</span>
                  <strong className={report.disciplines.overage > 0 ? "assistant-over" : ""}>
                    {report.disciplines.spent} / {report.disciplines.allowed}
                  </strong>
                </div>
                <div className="assistant-metric">
                  <span>{t("assistant.backgrounds")}</span>
                  <strong className={report.backgrounds.overage > 0 ? "assistant-over" : ""}>
                    {report.backgrounds.spent} / {report.backgrounds.allowed}
                  </strong>
                </div>
                <div className="assistant-metric">
                  <span>{t("assistant.virtues")}</span>
                  <strong className={report.virtues.overage > 0 ? "assistant-over" : ""}>
                    {report.virtues.spent} / {report.virtues.allowed}
                  </strong>
                </div>
              </section>

              {!report.freebies?.started && <section>
                <p className="small text-body-secondary">{t("assistant.freebieStartHint")}</p>
                <button type="button" className="btn btn-sm btn-outline-secondary w-100"
                        disabled={pending}
                        onClick={() => onPatch({ kind: "beginFreebies" })}>
                  {t("assistant.freebieStart")}
                </button>
              </section>}
            </>
        ) : mode === "freebie" ? (
            <section>
              <div className="small fw-bold text-uppercase mb-1">{t("assistant.freebies")}</div>
              {report.freebies.started ? <>
                    <div
                        className={`small mb-1 fw-semibold${report.freebies.remaining < 0 ? " assistant-over" : ""}`}>
                      {report.freebies.remaining < 0
                          ? t("assistant.freebieOverBudget", { count: Math.abs(report.freebies.remaining) })
                          : t("assistant.freebieRemaining", { count: report.freebies.remaining })}
                    </div>
                    <div className="assistant-metric">
                      <span>{t("assistant.flawBonus")}</span>
                      <strong>
                        {report.freebies.flawBonus > 0 ? "+" : ""}{report.freebies.flawBonus}
                        {report.freebies.flawBonusRaw > report.freebies.flawBonus
                            ? ` (${report.freebies.flawBonusRaw})`
                            : ""}
                      </strong>
                    </div>
                    <div className="assistant-metric">
                      <span>{t("assistant.meritCost")}</span>
                      <strong>{report.freebies.meritCost > 0 ? "-" : ""}{report.freebies.meritCost}</strong>
                    </div>
                    {Object.entries(report.freebies.traitCosts ?? {}).map(([key, cost]) => {
                      const rate = manifest.creationRules?.freebieCosts?.[key];
                      const traitNameKey = `assistant.freebieTraitNames.${key}`;
                      const traitName = t(traitNameKey);
                      const label = rate !== undefined && traitName !== traitNameKey
                          ? t("assistant.freebieTraitRate", { name: traitName, cost: rate })
                          : t(`assistant.freebieTraits.${key}`);
                      return (
                          <div key={key} className="assistant-metric">
                            <span>{label}</span>
                            <strong>{cost > 0 ? "-" : cost < 0 ? "+" : ""}{Math.abs(cost)}</strong>
                          </div>
                      );
                    })}
                    <button type="button" className="btn btn-sm btn-outline-secondary w-100 mt-2"
                            disabled={pending}
                            onClick={() => onPatch({ kind: "resetFreebies" })}>
                      {t("assistant.freebieReset")}
                    </button>
                    <p className="small text-body-secondary mt-1 mb-0">{t("assistant.freebieResetHint")}</p>
                    <button type="button" className="btn btn-sm btn-danger w-100 mt-2"
                            disabled={pending}
                            onClick={() => {
                              if (globalThis.confirm(t("assistant.freebieFinishConfirm"))) {
                                onPatch({ kind: "finishFreebies" });
                              }
                            }}>
                      {t("assistant.freebieFinish")}
                    </button>
                  </> :
                  <p className="small text-body-secondary">{t("assistant.freebieStartOnCreation")}</p>}
            </section>
        ) : (
            <section>
              <div className="small fw-bold text-uppercase mb-1">{t("assistant.xpTitle")}</div>
              <div className="assistant-metric">
                <span>{t("assistant.xpTotal")}</span>
                <strong>{experienceText.trim() || "0"}</strong>
              </div>
              {!pending && <>
                <label className="form-label small mt-2 mb-1"
                       htmlFor="xp-purchase-kind">{t("assistant.xpPurchaseKind")}</label>
                <select id="xp-purchase-kind" className="form-select form-select-sm"
                        value={purchaseKind}
                        onChange={(event) => {
                          setPurchaseKind(event.target.value);
                          setPurchaseId("");
                        }}>
                  {["attribute", "ability", "customAbility", "discipline", "virtue", "humanity", "willpower"]
                  .map((kind) => <option key={kind}
                                         value={kind}>{t(`assistant.xpPurchaseKinds.${kind}`)}</option>)}
                </select>
                <label className="form-label small mt-2 mb-1"
                       htmlFor="xp-purchase-target">{t("assistant.xpPurchaseTarget")}</label>
                <select id="xp-purchase-target" className="form-select form-select-sm"
                        value={purchaseTarget?.id ?? ""}
                        onChange={(event) => setPurchaseId(event.target.value)}
                        disabled={!purchaseTarget}>
                  {!purchaseTarget && <option value="">{t("assistant.xpNoTargets")}</option>}
                  {purchaseTargets.map((target) => <option key={target.id} value={target.id}>
                    {target.name} ({target.value})
                  </option>)}
                </select>
                {purchaseTarget && !purchaseQuote &&
                    <p className="small text-body-secondary mt-1 mb-0">
                      {t("assistant.xpPurchaseUnavailable")}
                    </p>}
                {purchaseQuote && <div className="assistant-metric mt-2">
                  <span>{t("assistant.xpNextCost", { next: purchaseTarget.value + 1 })}</span>
                  <strong>{t("assistant.xpCost", { cost: purchaseQuote.cost })}</strong>
                </div>}
                {purchaseQuote && (!Number.isSafeInteger(numericExperience)
                        || numericExperience !== character.experienceTotal) &&
                    <p className="small text-body-secondary mt-1 mb-0">{t("assistant.xpNumericRequired")}</p>}
                {purchaseQuote && Number.isSafeInteger(numericExperience)
                    && numericExperience === character.experienceTotal && numericExperience < purchaseQuote.cost &&
                    <p className="small text-body-secondary mt-1 mb-0">{t("assistant.xpInsufficient")}</p>}
                <button type="button" className="btn btn-sm btn-danger w-100 mt-2"
                        disabled={!purchaseQuote || !Number.isSafeInteger(numericExperience)
                            || numericExperience !== character.experienceTotal
                            || numericExperience < purchaseQuote.cost}
                        onClick={() => {
                          if (!purchaseTarget || !purchaseQuote) return;
                          const named = purchaseKind === "discipline" ? character.disciplines
                              : purchaseKind === "customAbility" ? character.customAbilities : [];
                          const selected = named.find((trait) => trait.id === purchaseTarget.id);
                          onPatch({
                            kind: "spendExperience",
                            key: purchaseKind,
                            stringValue: purchaseTarget.id,
                            intValue: purchaseTarget.value,
                            baseIntValue: purchaseQuote.cost,
                            baseStringValue: experienceText, ...(selected ? { baseNamedList: [selected] } : {})
                          });
                        }}>
                  {t("assistant.xpPurchase")}
                </button>
              </>}
              {!pending && selectedQuote && (
                  <details className="mt-3">
                    <summary className="small fw-semibold">{t("assistant.xpCalculator")}</summary>
                    <label className="form-label small mt-2 mb-1"
                           htmlFor="xp-kind">{t("assistant.xpKind")}</label>
                    <select id="xp-kind" className="form-select form-select-sm" value={selectedKind}
                            onChange={(event) => setXpKind(event.target.value)}>
                      {xpKinds.map((kind) => <option key={kind}
                                                     value={kind}>{t(`assistant.xpKinds.${kind}`)}</option>)}
                    </select>
                    <label className="form-label small mt-2 mb-1"
                           htmlFor="xp-current">{t("assistant.xpCurrent")}</label>
                    <select id="xp-current" className="form-select form-select-sm"
                            value={selectedQuote.current}
                            onChange={(event) => setXpCurrent(Number(event.target.value))}>
                      {availableQuotes.map((quote) => <option key={quote.current}
                                                              value={quote.current}>{quote.current}</option>)}
                    </select>
                    <div className="assistant-metric mt-2">
                      <span>{t("assistant.xpNextCost", { next: selectedQuote.current + 1 })}</span>
                      <strong>{t("assistant.xpCost", { cost: selectedQuote.cost })}</strong>
                    </div>
                    <p className="small text-body-secondary mb-0">{t("assistant.xpManualHint")}</p>
                    {selectedKind === "secondaryPath" &&
                        <p className="small text-body-secondary mb-0">{t("assistant.xpSecondaryPathHint")}</p>}
                  </details>
              )}
            </section>
        )}

        <section>
          <div className="small fw-bold text-uppercase mb-1">{t("assistant.warningsTitle")}</div>
          {pending ? null : report.issues.length === 0 ? (
              <div className="small text-body-secondary">{t("assistant.noWarnings")}</div>
          ) : (
              <div className="d-flex flex-column gap-1">
                {report.issues.map((issue, idx) => {
                  const params = { ...issue.params };
                  if (issue.code === "PATH_VIRTUES_MISMATCH") {
                    params.first = t(`sheet.virtueNames.${params.first}`);
                    params.second = t(`sheet.virtueNames.${params.second}`);
                  }
                  if (params.trait) {
                    const raw = String(params.trait);
                    const key = `sheet.traits.${raw}`;
                    const label = t(key);
                    if (label !== key) {
                      params.trait = label;
                    } else if (issue.code === "BACKGROUND_CAP") {
                      params.trait = backgroundLabel(raw, localeCode);
                    } else {
                      const disc = disciplineLabel(raw, localeCode);
                      params.trait = disc === raw ? backgroundLabel(raw, localeCode) : disc;
                    }
                  }
                  return (
                      <div
                          key={`${issue.code}-${idx}`}
                          className={`assistant-issue severity-${issue.severity}`}
                      >
                      <span className="assistant-issue-tag">
                        {t(`assistant.severity.${issue.severity}`)}:
                      </span>
                        {t(issue.messageKey, params)}
                      </div>
                  );
                })}
              </div>
          )}
        </section>
      </aside>
  );
}
