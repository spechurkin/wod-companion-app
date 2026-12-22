import type { RefObject } from "react";
import { useI18n } from "../i18n/useI18n";

interface TopHeaderProps {
  systemTitle: string;
  leftOpen: boolean;
  rightOpen: boolean;
  leftBtnRef?: RefObject<HTMLButtonElement | null>;
  rightBtnRef?: RefObject<HTMLButtonElement | null>;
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
  leftBtnRef,
  rightBtnRef,
  onToggleLeft,
  onToggleRight
}: TopHeaderProps) {
  const { t } = useI18n();

  return (
      <header className="app-header">
        <button
            ref={leftBtnRef}
            type="button"
            className="app-icon-btn"
            aria-label={t(leftOpen ? "app.header.closeLeft" : "app.header.toggleLeft")}
            title={t(leftOpen ? "app.header.closeLeft" : "app.header.toggleLeft")}
            aria-expanded={leftOpen}
            aria-controls={leftOpen ? "control-panel" : undefined}
            onClick={onToggleLeft}
        >
          <svg width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true"
               focusable="false">
            <rect x="2.25" y="3.25" width="15.5" height="13.5" rx="2" stroke="currentColor"
                  strokeWidth="1.6"/>
            <line x1="7.5" y1="3.5" x2="7.5" y2="16.5" stroke="currentColor" strokeWidth="1.6"/>
            <line x1="4.4" y1="7" x2="5.6" y2="7" stroke="currentColor" strokeWidth="1.5"
                  strokeLinecap="round"/>
            <line x1="4.4" y1="10" x2="5.6" y2="10" stroke="currentColor" strokeWidth="1.5"
                  strokeLinecap="round"/>
            <line x1="4.4" y1="13" x2="5.6" y2="13" stroke="currentColor" strokeWidth="1.5"
                  strokeLinecap="round"/>
          </svg>
        </button>
        <h1 className="app-header-title">{systemTitle}</h1>
        <button
            ref={rightBtnRef}
            type="button"
            className="app-icon-btn"
            aria-label={t(rightOpen ? "app.header.closeRight" : "app.header.toggleRight")}
            title={t(rightOpen ? "app.header.closeRight" : "app.header.toggleRight")}
            aria-expanded={rightOpen}
            aria-controls={rightOpen ? "creation-assistant" : undefined}
            onClick={onToggleRight}
        >
          <svg width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true"
               focusable="false">
            <rect x="2.25" y="3.25" width="15.5" height="13.5" rx="2" stroke="currentColor"
                  strokeWidth="1.6"/>
            <line x1="12.5" y1="3.5" x2="12.5" y2="16.5" stroke="currentColor" strokeWidth="1.6"/>
            <circle cx="15" cy="7.2" r="1.1" fill="currentColor"/>
            <circle cx="15" cy="10.2" r="1.1" fill="currentColor"/>
            <circle cx="15" cy="13.2" r="1.1" fill="currentColor"/>
          </svg>
        </button>
      </header>
  );
}
