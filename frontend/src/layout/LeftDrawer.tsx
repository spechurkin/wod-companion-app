import { useMemo, useRef, useState } from "react";
import { useI18n } from "../i18n/I18nProvider";
import type { AppSettings, AppTheme, CharacterSummary, LocaleMeta } from "../types";

interface LeftDrawerProps {
  summaries: CharacterSummary[];
  activeCharacterId: string;
  settings: AppSettings;
  locales: LocaleMeta[];
  onSelectCharacter: (id: string) => void;
  onCreateCharacter: () => void;
  onDeleteCharacter: (id: string) => void;
  onImportJson: (rawJson: string) => Promise<void>;
  onExportJson: (embedPortrait: boolean) => Promise<void>;
  onChangeTheme: (theme: AppTheme) => void;
  onChangeLocale: (localeCode: string) => void;
}

export function LeftDrawer({
  summaries,
  activeCharacterId,
  settings,
  locales,
  onSelectCharacter,
  onCreateCharacter,
  onDeleteCharacter,
  onImportJson,
  onExportJson,
  onChangeTheme,
  onChangeLocale
}: LeftDrawerProps) {
  const { t } = useI18n();
  const [search, setSearch] = useState("");
  const [embedPortrait, setEmbedPortrait] = useState(true);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return summaries;
    return summaries.filter(
      (c) =>
        c.name.toLowerCase().includes(q) ||
        c.player.toLowerCase().includes(q) ||
        c.chronicle.toLowerCase().includes(q)
    );
  }, [summaries, search]);

  const handleImportFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const text = await file.text();
    await onImportJson(text);
    e.target.value = "";
  };

  return (
    <aside className="left-drawer" aria-label={t("app.drawer.title")}>
      <section>
        <div className="d-flex align-items-center justify-content-between mb-2">
          <h2 className="h6 mb-0 text-uppercase fw-bold">{t("app.drawer.characters")}</h2>
          <button type="button" className="btn btn-sm btn-outline-danger" onClick={onCreateCharacter}>
            + {t("app.drawer.newCharacter")}
          </button>
        </div>
        <input
          type="search"
          className="form-control form-control-sm mb-2"
          placeholder={t("app.drawer.searchPlaceholder")}
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
        <div className="d-flex flex-column gap-1">
          {filtered.length === 0 ? (
            <div className="small text-body-secondary">{t("app.drawer.noCharacters")}</div>
          ) : (
            filtered.map((item) => (
              <div key={item.id} className="d-flex align-items-center gap-1">
                <button
                  type="button"
                  className={`char-list-item${item.id === activeCharacterId ? " is-active" : ""}`}
                  onClick={() => onSelectCharacter(item.id)}
                >
                  <span className="text-truncate">{item.name || t("app.drawer.defaultName")}</span>
                </button>
                <button
                  type="button"
                  className="btn btn-sm btn-link text-danger text-decoration-none px-1"
                  aria-label={t("app.drawer.delete")}
                  title={t("app.drawer.delete")}
                  onClick={() => {
                    if (window.confirm(t("app.drawer.confirmDelete"))) {
                      onDeleteCharacter(item.id);
                    }
                  }}
                >
                  ×
                </button>
              </div>
            ))
          )}
        </div>
      </section>

      <section className="border-top pt-3">
        <h2 className="h6 text-uppercase fw-bold mb-2">{t("app.drawer.interop")}</h2>
        <div className="d-grid gap-2">
          <input
            ref={fileInputRef}
            type="file"
            accept=".json,application/json"
            className="d-none"
            onChange={handleImportFile}
          />
          <button
            type="button"
            className="btn btn-sm btn-outline-secondary"
            onClick={() => fileInputRef.current?.click()}
          >
            {t("app.drawer.importJson")}
          </button>
          <button
            type="button"
            className="btn btn-sm btn-outline-secondary"
            onClick={() => void onExportJson(embedPortrait)}
          >
            {t("app.drawer.exportJson")}
          </button>
          <label className="form-check small mb-0">
            <input
              type="checkbox"
              className="form-check-input"
              checked={embedPortrait}
              onChange={(e) => setEmbedPortrait(e.target.checked)}
            />
            <span className="form-check-label">{t("app.drawer.exportWithPortrait")}</span>
          </label>
          <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => window.print()}>
            {t("app.drawer.print")}
          </button>
        </div>
      </section>

      <section className="border-top pt-3 mt-auto">
        <h2 className="h6 text-uppercase fw-bold mb-2">{t("app.drawer.settings")}</h2>
        <div className="mb-2">
          <label className="form-label small mb-1">{t("app.drawer.theme")}</label>
          <div className="btn-group w-100" role="group">
            {(["light", "dark"] as AppTheme[]).map((theme) => (
              <button
                key={theme}
                type="button"
                className={`btn btn-sm ${settings.theme === theme ? "btn-danger" : "btn-outline-secondary"}`}
                onClick={() => onChangeTheme(theme)}
              >
                {t(`app.themes.${theme}`)}
              </button>
            ))}
          </div>
        </div>
        <div>
          <label className="form-label small mb-1" htmlFor="locale-select">
            {t("app.drawer.language")}
          </label>
          <select
            id="locale-select"
            className="form-select form-select-sm"
            value={settings.localeCode}
            onChange={(e) => onChangeLocale(e.target.value)}
          >
            {locales.map((loc) => (
              <option key={loc.code} value={loc.code}>
                {loc.nativeName} ({loc.code})
              </option>
            ))}
          </select>
        </div>
      </section>
    </aside>
  );
}
