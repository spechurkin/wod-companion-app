import { useI18n } from "../i18n/I18nProvider";
import type { AssistantReport, TraitPatch } from "../types";

interface RightAssistantProps {
  report: AssistantReport;
  onPatch: (patch: TraitPatch) => void;
}

export function RightAssistant({ report, onPatch }: RightAssistantProps) {
  const { t } = useI18n();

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
    <aside className="right-assistant" aria-label={t("assistant.title")}>
      <div className="d-flex align-items-center justify-content-between gap-2">
        <h2 className="h6 mb-0 text-uppercase fw-bold">{t("assistant.title")}</h2>
      </div>

      <div className="btn-group w-100" role="group">
        <button
          type="button"
          className={`btn btn-sm ${report.mode === "creation" ? "btn-danger" : "btn-outline-secondary"}`}
          onClick={() => onPatch({ kind: "mode", stringValue: "creation" })}
        >
          {t("assistant.modeCreation")}
        </button>
        <button
          type="button"
          className={`btn btn-sm ${report.mode === "experience" ? "btn-danger" : "btn-outline-secondary"}`}
          onClick={() => onPatch({ kind: "mode", stringValue: "experience" })}
        >
          {t("assistant.modeExperience")}
        </button>
      </div>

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
        <div className="assistant-metric">
          <span>{t("assistant.baselineHumanity")}</span>
          <strong>{report.baselineHumanity}</strong>
        </div>
        <div className="assistant-metric">
          <span>{t("assistant.baselineWillpower")}</span>
          <strong>{report.baselineWillpower}</strong>
        </div>
      </section>

      {report.mode === "creation" ? (
        <>
          <section>
            <div className="small fw-bold text-uppercase mb-1">{t("assistant.attributesTitle")}</div>
            {report.attributePriorities.map((a) => (
              <div key={a.groupId} className="assistant-metric">
                <span>
                  {t(`sheet.groups.${a.groupId}`)} ({rankLabel(a.rank)})
                </span>
                <strong className={a.spent > a.target ? "text-danger" : ""}>
                  {a.spent} / {a.target}
                </strong>
              </div>
            ))}
          </section>

          <section>
            <div className="small fw-bold text-uppercase mb-1">{t("assistant.abilitiesTitle")}</div>
            {report.abilityPriorities.map((a) => (
              <div key={a.groupId} className="assistant-metric">
                <span>
                  {t(`sheet.groups.${a.groupId}`)} ({rankLabel(a.rank)})
                </span>
                <strong className={a.spent > a.target ? "text-danger" : ""}>
                  {a.spent} / {a.target}
                </strong>
              </div>
            ))}
          </section>

          <section>
            <div className="small fw-bold text-uppercase mb-1">{t("assistant.advantagesTitle")}</div>
            <div className="assistant-metric">
              <span>{t("assistant.disciplines")}</span>
              <strong className={report.disciplines.overage > 0 ? "text-danger" : ""}>
                {report.disciplines.spent} / {report.disciplines.allowed}
              </strong>
            </div>
            <div className="assistant-metric">
              <span>{t("assistant.backgrounds")}</span>
              <strong className={report.backgrounds.overage > 0 ? "text-danger" : ""}>
                {report.backgrounds.spent} / {report.backgrounds.allowed}
              </strong>
            </div>
            <div className="assistant-metric">
              <span>{t("assistant.virtues")}</span>
              <strong className={report.virtues.overage > 0 ? "text-danger" : ""}>
                {report.virtues.spent} / {report.virtues.allowed}
              </strong>
            </div>
          </section>

          <section>
            <div className="small fw-bold text-uppercase mb-1">{t("assistant.freebies")}</div>
            <div className="small mb-1 fw-semibold">
              {t("assistant.freebieRemaining", { count: report.freebies.remaining })}
            </div>
            <div className="assistant-metric">
              <span>{t("assistant.flawBonus")}</span>
              <strong>
                +{report.freebies.flawBonus}
                {report.freebies.flawBonusRaw > report.freebies.flawBonus
                  ? ` (${report.freebies.flawBonusRaw})`
                  : ""}
              </strong>
            </div>
            <div className="assistant-metric">
              <span>{t("assistant.meritCost")}</span>
              <strong>-{report.freebies.meritCost}</strong>
            </div>
          </section>
        </>
      ) : (
        <section>
          <div className="small fw-bold text-uppercase mb-1">{t("assistant.xpTitle")}</div>
          <div className="assistant-metric">
            <span>{t("assistant.xpTotal")}</span>
            <strong>{report.totalXp}</strong>
          </div>
        </section>
      )}

      <section>
        <div className="small fw-bold text-uppercase mb-1">{t("assistant.warningsTitle")}</div>
        {report.issues.length === 0 ? (
          <div className="small text-body-secondary">{t("assistant.noWarnings")}</div>
        ) : (
          <div className="d-flex flex-column gap-1">
            {report.issues.map((issue, idx) => (
              <div
                key={`${issue.code}-${idx}`}
                className={`assistant-issue severity-${issue.severity}`}
              >
                {t(issue.messageKey, issue.params)}
              </div>
            ))}
          </div>
        )}
      </section>
    </aside>
  );
}
