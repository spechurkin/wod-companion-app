import { useI18n } from "../i18n/I18nProvider";

interface TopHeaderProps {
  systemTitle: string;
  leftOpen: boolean;
  rightOpen: boolean;
  onToggleLeft: () => void;
  onToggleRight: () => void;
}

/**
 * Strictly 3 items: left drawer toggle, centered active system title, right assistant toggle.
 */
export function TopHeader({
  systemTitle,
  leftOpen,
  rightOpen,
  onToggleLeft,
  onToggleRight
}: TopHeaderProps) {
  const { t } = useI18n();

  return (
    <header className="app-header">
      <button
        type="button"
        className="app-icon-btn"
        aria-label={t("app.header.toggleLeft")}
        title={t("app.header.toggleLeft")}
        aria-expanded={leftOpen}
        onClick={onToggleLeft}
      >
        ☰
      </button>
      <h1 className="app-header-title">{systemTitle}</h1>
      <button
        type="button"
        className="app-icon-btn"
        aria-label={t("app.header.toggleRight")}
        title={t("app.header.toggleRight")}
        aria-expanded={rightOpen}
        onClick={onToggleRight}
      >
        ✦
      </button>
    </header>
  );
}
