import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useI18n } from "../i18n/useI18n";
import type { AppSettings, AppTheme, CharacterSummary, LocaleMeta, SystemSummary } from "../types";

interface LeftDrawerProps {
  inert: boolean;
  creating?: boolean;
  systems: SystemSummary[];
  summaries: CharacterSummary[];
  activeCharacterId: string;
  canUndo: boolean;
  canRedo: boolean;
  settings: AppSettings;
  locales: LocaleMeta[];
  onSelectCharacter: (id: string) => void;
  onCreateCharacter: (systemId: string) => void;
  onDeleteCharacter: (id: string) => void;
  onUndo: () => void;
  onRedo: () => void;
  onImportJson: (file: File) => Promise<void>;
  onExportJson: (embedPortrait: boolean) => Promise<void>;
  onPrint: () => void;
  onChangeTheme: (theme: AppTheme) => void;
  onChangeLocale: (localeCode: string) => void;
}

function normalizeSearch(value: string) {
  return value.trim().normalize("NFC").toLowerCase().replaceAll("ё", "е");
}

export function LeftDrawer({
  inert,
  creating = false,
  systems,
  summaries,
  activeCharacterId,
  canUndo,
  canRedo,
  settings,
  locales,
  onSelectCharacter,
  onCreateCharacter,
  onDeleteCharacter,
  onUndo,
  onRedo,
  onImportJson,
  onExportJson,
  onPrint,
  onChangeTheme,
  onChangeLocale
}: LeftDrawerProps) {
  const { t } = useI18n();
  const [search, setSearch] = useState("");
  const [pickerOpen, setPickerOpen] = useState(false);
  const [selectedEdition, setSelectedEdition] = useState<string | null>(null);
  const [systemQuery, setSystemQuery] = useState("");
  const [embedPortrait, setEmbedPortrait] = useState(true);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const newBtnRef = useRef<HTMLButtonElement>(null);
  const pickerRef = useRef<HTMLDivElement>(null);
  const lastEditionRef = useRef<string | null>(null);
  const showSystemTags = systems.length > 1;

  const systemById = useMemo(
      () => new Map(systems.map((system) => [system.id, system])),
      [systems]
  );

  const editionLabel = useCallback((edition: string) => {
    const key = `app.drawer.editions.${edition}`;
    const label = t(key);
    return label === key ? edition : label;
  }, [t]);

  const gameLineLabel = useCallback((gameLine: string) => {
    const key = `app.drawer.gameLines.${gameLine}`;
    const label = t(key);
    return label === key ? gameLine : label;
  }, [t]);

  const filtered = useMemo(() => {
    const q = normalizeSearch(search);
    if (!q) return summaries;
    return summaries.filter((character) => {
      const sys = systemById.get(character.systemId);
      const sysTitle = sys ? t(sys.titleKey) : character.systemId;
      const edition = sys ? sys.edition : "";
      return [character.name, character.player, character.chronicle, sysTitle, edition]
      .some((value) => normalizeSearch(value).includes(q));
    });
  }, [summaries, search, systemById, t]);

  const editions = useMemo(() => {
    const counts = new Map<string, number>();
    for (const sys of systems) {
      const ed = sys.edition || "custom";
      counts.set(ed, (counts.get(ed) ?? 0) + 1);
    }
    return [...counts.entries()].map(([edition, count]) => ({ edition, count }));
  }, [systems]);

  const activeEdition = editions.length === 1 ? editions[0].edition : selectedEdition;
  const showEditionStep = editions.length > 1 && activeEdition === null;

  const editionSystems = useMemo(() => {
    if (activeEdition === null) return systems;
    return systems.filter((sys) => (sys.edition || "custom") === activeEdition);
  }, [systems, activeEdition]);

  const showSystemSearch = !showEditionStep && editionSystems.length > 5;

  const filteredSystems = useMemo(() => {
    const q = normalizeSearch(systemQuery);
    if (!q) return editionSystems;
    return editionSystems.filter((sys) =>
        [t(sys.titleKey), sys.id, sys.edition, gameLineLabel(sys.gameLine)]
        .some((value) => normalizeSearch(value).includes(q))
    );
  }, [editionSystems, systemQuery, t, gameLineLabel]);

  useEffect(() => {
    if (!pickerOpen) return;
    const container = pickerRef.current;
    if (container) {
      let focusTarget: HTMLElement | null = null;
      if (showEditionStep) {
        if (lastEditionRef.current) {
          focusTarget = container.querySelector<HTMLElement>(
              `button[data-edition="${CSS.escape(lastEditionRef.current)}"]`
          );
        }
        focusTarget ??= container.querySelector<HTMLElement>("button.system-picker-option");
      } else {
        focusTarget = container.querySelector<HTMLElement>(
            showSystemSearch ? "input[type='search']" : "button.system-picker-option"
        );
      }
      focusTarget?.focus();
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      if (pickerRef.current && !pickerRef.current.contains(document.activeElement)
          && document.activeElement !== newBtnRef.current) {
        return;
      }
      event.preventDefault();
      event.stopPropagation();
      if (!showEditionStep && editions.length > 1) {
        setSelectedEdition(null);
        setSystemQuery("");
        return;
      }
      setPickerOpen(false);
      setSelectedEdition(null);
      setSystemQuery("");
      lastEditionRef.current = null;
      newBtnRef.current?.focus();
    };
    globalThis.addEventListener("keydown", onKeyDown, true);
    return () => globalThis.removeEventListener("keydown", onKeyDown, true);
  }, [pickerOpen, showEditionStep, showSystemSearch, editions.length]);

  const closePicker = () => {
    setPickerOpen(false);
    setSelectedEdition(null);
    setSystemQuery("");
    lastEditionRef.current = null;
    newBtnRef.current?.focus();
  };

  const handleBackToEditions = () => {
    setSelectedEdition(null);
    setSystemQuery("");
  };

  const handleSelectEdition = (edition: string) => {
    lastEditionRef.current = edition;
    setSelectedEdition(edition);
    setSystemQuery("");
  };

  const handleNewClick = () => {
    if (systems.length <= 1) {
      onCreateCharacter(systems[0]?.id ?? "vtm-v20");
      return;
    }
    if (pickerOpen) {
      setPickerOpen(false);
      setSelectedEdition(null);
      setSystemQuery("");
      lastEditionRef.current = null;
    } else {
      setSelectedEdition(null);
      setSystemQuery("");
      setPickerOpen(true);
    }
  };

  const handlePickSystem = (systemId: string) => {
    setPickerOpen(false);
    setSelectedEdition(null);
    setSystemQuery("");
    lastEditionRef.current = null;
    onCreateCharacter(systemId);
  };

  const handleImportFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    e.target.value = "";
    void onImportJson(file);
  };

  return (
      <aside id="control-panel" className="left-drawer" aria-label={t("app.drawer.title")}
             inert={inert}>
        <section>
          <div className="d-flex align-items-center justify-content-between mb-2">
            <h2 className="h6 mb-0 text-uppercase fw-bold">{t("app.drawer.characters")}</h2>
            <button ref={newBtnRef}
                    type="button"
                    className="btn btn-sm btn-outline-accent"
                    disabled={creating}
                    aria-label={t("app.drawer.newCharacterLabel")}
                    aria-expanded={systems.length > 1 ? pickerOpen : undefined}
                    aria-controls={systems.length > 1 && pickerOpen ? "system-picker" : undefined}
                    onClick={handleNewClick}>
              + {t("app.drawer.newCharacter")}
            </button>
          </div>
          {pickerOpen && systems.length > 1 && (
              <div id="system-picker"
                   ref={pickerRef}
                   className="system-picker mb-2"
                   role="group"
                   aria-label={t(showEditionStep ? "app.drawer.pickEditionTitle" : "app.drawer.pickSystemTitle")}>
                <div className="system-picker-head">
                  {!showEditionStep && editions.length > 1 ? (
                      <button type="button"
                              className="system-picker-nav"
                              onClick={handleBackToEditions}>
                        <span aria-hidden="true">‹</span> {t("app.drawer.backToEditions")}
                      </button>
                  ) : null}
                  <span className="small fw-semibold system-picker-title">
                    {showEditionStep
                        ? t("app.drawer.pickEditionTitle")
                        : editionLabel(activeEdition ?? "")}
                  </span>
                  <button type="button"
                          className="system-picker-nav"
                          onClick={closePicker}>
                    {t("app.drawer.closeSystemPicker")}
                  </button>
                </div>
                {showEditionStep ? (
                    <div className="system-picker-list">
                      {editions.map(({ edition, count }) => (
                          <button key={edition}
                                  type="button"
                                  data-edition={edition}
                                  className="system-picker-option"
                                  disabled={creating}
                                  onClick={() => handleSelectEdition(edition)}>
                            <span className="system-picker-name">{editionLabel(edition)}</span>
                            <span className="system-picker-edition"
                                  aria-label={t("app.drawer.editionSystemCount", { count })}
                                  title={t("app.drawer.editionSystemCount", { count })}>
                              {count}
                            </span>
                          </button>
                      ))}
                    </div>
                ) : (
                    <>
                      {showSystemSearch && (
                          <input type="search"
                                 className="form-control form-control-sm mb-2"
                                 aria-label={t("app.drawer.systemSearchLabel")}
                                 placeholder={t("app.drawer.systemSearchPlaceholder")}
                                 value={systemQuery}
                                 onChange={(e) => setSystemQuery(e.target.value)}/>
                      )}
                      <div className="system-picker-list">
                        {filteredSystems.length === 0 ? (
                            <div className="small text-body-secondary px-2 py-1" role="status">
                              {t("app.drawer.noSystemsFound")}
                            </div>
                        ) : (
                            filteredSystems.map((sys) => (
                                <button key={sys.id}
                                        type="button"
                                        className="system-picker-option"
                                        disabled={creating}
                                        onClick={() => handlePickSystem(sys.id)}>
                                  <span className="system-swatch"
                                        data-sheet-skin={sys.skinId}
                                        aria-hidden="true"/>
                                  <span className="system-picker-name">{t(sys.titleKey)}</span>
                                </button>
                            ))
                        )}
                      </div>
                    </>
                )}
              </div>
          )}
          <input
              type="search"
              className="form-control form-control-sm mb-2"
              aria-label={t("app.drawer.searchLabel")}
              placeholder={t("app.drawer.searchPlaceholder")}
              value={search}
              onChange={(e) => setSearch(e.target.value)}
          />
          <div className="d-flex flex-column gap-1">
            {filtered.length === 0 ? (
                <div className="small text-body-secondary" role="status">
                  {t(summaries.length === 0 ? "app.drawer.noCharacters" : "app.drawer.noSearchResults")}
                </div>
            ) : (
                filtered.map((item) => {
                  const sys = systemById.get(item.systemId);
                  const sysTitle = sys ? t(sys.titleKey) : item.systemId;
                  const displayName = item.name || t("app.drawer.defaultName");
                  return (
                      <div key={item.id} className="d-flex align-items-center gap-1">
                        <button
                            type="button"
                            className={`char-list-item${item.id === activeCharacterId ? " is-active" : ""}`}
                            aria-current={item.id === activeCharacterId ? "true" : undefined}
                            title={showSystemTags ? `${displayName} — ${sysTitle}` : displayName}
                            onClick={() => onSelectCharacter(item.id)}
                        >
                          <span className="text-truncate">{displayName}</span>
                          {showSystemTags && sys?.edition && (
                              <span className="char-list-meta" aria-label={sysTitle}>
                                <span className="system-swatch system-swatch-sm"
                                      data-sheet-skin={sys.skinId}
                                      aria-hidden="true"/>
                                {editionLabel(sys.edition)}
                              </span>
                          )}
                        </button>
                        <button
                            type="button"
                            className="drawer-remove-btn"
                            aria-label={t("app.drawer.deleteCharacter", { name: displayName })}
                            title={t("app.drawer.deleteCharacter", { name: displayName })}
                            onClick={() => {
                              if (globalThis.confirm(t("app.drawer.confirmDelete", {
                                name: displayName
                              }))) {
                                onDeleteCharacter(item.id);
                              }
                            }}
                        >
                          <span aria-hidden="true">×</span>
                        </button>
                      </div>
                  );
                })
            )}
          </div>
        </section>

        <section className="border-top pt-3">
          <h2 className="h6 text-uppercase fw-bold mb-2">{t("app.drawer.history")}</h2>
          <div className="d-flex gap-2">
            <button type="button" className="btn btn-sm btn-outline-secondary flex-fill"
                    disabled={!canUndo}
                    title={t("app.drawer.undoShortcut")} aria-keyshortcuts="Control+Z Meta+Z"
                    onClick={onUndo}>{t("app.drawer.undo")}</button>
            <button type="button" className="btn btn-sm btn-outline-secondary flex-fill"
                    disabled={!canRedo}
                    title={t("app.drawer.redoShortcut")}
                    aria-keyshortcuts="Control+Shift+Z Meta+Shift+Z Control+Y"
                    onClick={onRedo}>{t("app.drawer.redo")}</button>
          </div>
          <p className="small text-body-secondary mt-2 mb-0">{t("app.drawer.historyHint")}</p>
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
            <button type="button" className="btn btn-sm btn-outline-secondary"
                    onClick={onPrint}>
              {t("app.drawer.print")}
            </button>
          </div>
        </section>

        <section className="border-top pt-3 mt-auto">
          <h2 className="h6 text-uppercase fw-bold mb-2">{t("app.drawer.settings")}</h2>
          <div className="mb-2">
            <div id="theme-label" className="form-label small mb-1">{t("app.drawer.theme")}</div>
            <div className="btn-group w-100" role="group" aria-labelledby="theme-label">
              {(["light", "dark"] as AppTheme[]).map((theme) => (
                  <button
                      key={theme}
                      type="button"
                      className={`btn btn-sm ${settings.theme === theme ? "btn-danger" : "btn-outline-secondary"}`}
                      aria-pressed={settings.theme === theme}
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
