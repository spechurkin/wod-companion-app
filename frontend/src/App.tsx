import { useCallback, useEffect, useState } from "react";
import { bridgeApi } from "./api/client";
import { I18nProvider } from "./i18n/I18nProvider";
import { LeftDrawer } from "./layout/LeftDrawer";
import { RightAssistant } from "./layout/RightAssistant";
import { TopHeader } from "./layout/TopHeader";
import { VampireV20Sheet } from "./sheet/VampireV20Sheet";
import type {
  AppSettings,
  AppTheme,
  CharacterState,
  CharacterSummary,
  LocaleBundle,
  LocaleMeta,
  SystemManifest,
  TraitPatch
} from "./types";

function fileToBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => {
      const result = String(reader.result ?? "");
      const idx = result.indexOf(",");
      resolve(idx >= 0 ? result.slice(idx + 1) : result);
    };
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });
}

export function App() {
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [settings, setSettings] = useState<AppSettings>({ theme: "light", localeCode: "ru" });
  const [locales, setLocales] = useState<LocaleMeta[]>([]);
  const [bundle, setBundle] = useState<LocaleBundle | null>(null);
  const [manifest, setManifest] = useState<SystemManifest | null>(null);
  const [summaries, setSummaries] = useState<CharacterSummary[]>([]);
  const [activeState, setActiveState] = useState<CharacterState | null>(null);
  const [leftOpen, setLeftOpen] = useState(false);
  const [rightOpen, setRightOpen] = useState(false);
  const [toast, setToast] = useState<string | null>(null);

  const showToast = useCallback((message: string) => {
    setToast(message);
    window.setTimeout(() => setToast((prev) => (prev === message ? null : prev)), 2600);
  }, []);

  useEffect(() => {
    document.documentElement.setAttribute("data-app-theme", settings.theme);
  }, [settings.theme]);

  useEffect(() => {
    let active = true;
    bridgeApi
      .bootstrap()
      .then((data) => {
        if (!active) return;
        setSettings(data.settings);
        setLocales(data.locales);
        setBundle(data.activeBundle);
        setManifest(data.activeManifest);
        setSummaries(data.characterSummaries);
        setActiveState(data.activeCharacter);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : String(err));
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    const unsubscribe = bridgeApi.subscribeEvents((event) => {
      if (event.type === "LocalesReloaded" && event.payload && typeof event.payload === "object") {
        const payload = event.payload as { available: LocaleMeta[]; activeBundle: LocaleBundle };
        setLocales(payload.available);
        setBundle(payload.activeBundle);
      }
    });

    return () => {
      active = false;
      unsubscribe();
    };
  }, []);

  const handlePatch = useCallback(
    async (patch: TraitPatch) => {
      if (!activeState) return;
      try {
        const updated = await bridgeApi.applyPatches(activeState.character.id, [patch]);
        setActiveState(updated);
        setSummaries((prev) =>
          prev.map((s) =>
            s.id === updated.character.id
              ? {
                  ...s,
                  name: updated.character.name,
                  player: updated.character.player,
                  chronicle: updated.character.chronicle,
                  revision: updated.revision,
                  updatedAt: updated.updatedAt
                }
              : s
          )
        );
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      }
    },
    [activeState, showToast]
  );

  const handleSelectCharacter = useCallback(
    async (id: string) => {
      try {
        const loaded = await bridgeApi.loadCharacter(id);
        setActiveState(loaded);
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      }
    },
    [showToast]
  );

  const handleCreateCharacter = useCallback(async () => {
    try {
      const res = await bridgeApi.createCharacter("vtm-v20", "");
      setActiveState(res.activeCharacter);
      setSummaries(res.characterSummaries);
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : String(err));
    }
  }, [showToast]);

  const handleDeleteCharacter = useCallback(
    async (id: string) => {
      try {
        const res = await bridgeApi.deleteCharacter(id);
        setSummaries(res.characterSummaries);
        if (activeState?.character.id === id) {
          if (res.characterSummaries.length > 0) {
            const loaded = await bridgeApi.loadCharacter(res.characterSummaries[0].id);
            setActiveState(loaded);
          } else {
            const created = await bridgeApi.createCharacter("vtm-v20", "");
            setActiveState(created.activeCharacter);
            setSummaries(created.characterSummaries);
          }
        }
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      }
    },
    [activeState, showToast]
  );

  const handleImportJson = useCallback(
    async (rawJson: string) => {
      try {
        const res = await bridgeApi.importJson(rawJson);
        setActiveState(res.activeCharacter);
        setSummaries(res.characterSummaries);
        if (bundle) showToast(bundle.messages["app.messages.imported"] ?? "Imported");
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      }
    },
    [bundle, showToast]
  );

  const handleExportJson = useCallback(
    async (embedPortrait: boolean) => {
      if (!activeState) return;
      try {
        const res = await bridgeApi.exportJson(activeState.character.id, embedPortrait);
        const blob = new Blob([res.json], { type: "application/json;charset=utf-8" });
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        a.href = url;
        a.download = res.fileName;
        a.click();
        URL.revokeObjectURL(url);
        if (bundle) showToast(bundle.messages["app.messages.exported"] ?? "Exported");
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      }
    },
    [activeState, bundle, showToast]
  );

  const handleUploadPortrait = useCallback(
    async (file: File) => {
      if (!activeState) return;
      try {
        const base64 = await fileToBase64(file);
        const updated = await bridgeApi.setPortrait(activeState.character.id, file.type, base64);
        setActiveState(updated);
        if (bundle) showToast(bundle.messages["app.messages.portraitUpdated"] ?? "Updated");
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      }
    },
    [activeState, bundle, showToast]
  );

  const handleClearPortrait = useCallback(async () => {
    if (!activeState) return;
    try {
      const updated = await bridgeApi.clearPortrait(activeState.character.id);
      setActiveState(updated);
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : String(err));
    }
  }, [activeState, showToast]);

  const handleChangeTheme = useCallback(
    async (theme: AppTheme) => {
      const res = await bridgeApi.updateSettings({ theme });
      setSettings(res.settings);
      setLocales(res.locales);
      setBundle(res.activeBundle);
    },
    []
  );

  const handleChangeLocale = useCallback(
    async (localeCode: string) => {
      const res = await bridgeApi.updateSettings({ localeCode });
      setSettings(res.settings);
      setLocales(res.locales);
      setBundle(res.activeBundle);
    },
    []
  );

  if (loading) {
    return (
      <div className="d-flex h-100 align-items-center justify-content-center">
        Loading...
      </div>
    );
  }

  if (error || !bundle || !manifest || !activeState) {
    return (
      <div className="d-flex h-100 align-items-center justify-content-center p-4">
        <div className="alert alert-danger mb-0">{error ?? "Backend unavailable"}</div>
      </div>
    );
  }

  const systemTitle = bundle.messages[manifest.titleKey] ?? "Vampire: The Masquerade V20";

  return (
    <I18nProvider bundle={bundle}>
      <div className="app-shell" data-app-theme={settings.theme}>
        <TopHeader
          systemTitle={systemTitle}
          leftOpen={leftOpen}
          rightOpen={rightOpen}
          onToggleLeft={() => setLeftOpen((v) => !v)}
          onToggleRight={() => setRightOpen((v) => !v)}
        />

        <div className="app-body">
          {leftOpen && (
            <LeftDrawer
              summaries={summaries}
              activeCharacterId={activeState.character.id}
              settings={settings}
              locales={locales}
              onSelectCharacter={(id) => void handleSelectCharacter(id)}
              onCreateCharacter={() => void handleCreateCharacter()}
              onDeleteCharacter={(id) => void handleDeleteCharacter(id)}
              onImportJson={handleImportJson}
              onExportJson={handleExportJson}
              onChangeTheme={(theme) => void handleChangeTheme(theme)}
              onChangeLocale={(code) => void handleChangeLocale(code)}
            />
          )}

          <main className="sheet-viewport">
            <VampireV20Sheet
              manifest={manifest}
              character={activeState.character}
              report={activeState.report}
              onPatch={(patch) => void handlePatch(patch)}
              onUploadPortrait={(file) => void handleUploadPortrait(file)}
              onClearPortrait={() => void handleClearPortrait()}
            />

            {rightOpen && (
              <RightAssistant
                report={activeState.report}
                onPatch={(patch) => void handlePatch(patch)}
              />
            )}

            {toast && (
              <div
                className="position-fixed bottom-0 start-50 translate-middle-x mb-3 px-3 py-2 rounded shadow-sm bg-dark text-white small no-print"
                style={{ zIndex: 50 }}
                role="status"
              >
                {toast}
              </div>
            )}
          </main>
        </div>
      </div>
    </I18nProvider>
  );
}
