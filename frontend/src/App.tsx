import { useCallback, useEffect, useRef, useState } from "react";
import { bridgeApi, newOperationId } from "./api/client";
import { I18nProvider } from "./i18n/I18nProvider";
import { LeftDrawer } from "./layout/LeftDrawer";
import { RightAssistant } from "./layout/RightAssistant";
import { TopHeader } from "./layout/TopHeader";
import { VampireV20Sheet } from "./sheet/vampire/VampireV20Sheet";
import { applyPendingEdits, projectAssistantLimits, withScalarBase } from "./workspace/pendingEdits";
import { fileToBase64, portraitIdentity, portraitValidationError } from "./workspace/portraitValidation";
import { deleteWithRecovery } from "./workspace/deleteWithRecovery";
import { type SaveDecision, savePatchWithRecovery } from "./workspace/savePatchWithRecovery";
import { waitForPendingWork, waitForSaves } from "./workspace/waitForSaves";
import { unsupportedPreset } from "./workspace/originalPreset";
import type {
  AppSettings, AppTheme, CharacterState, CharacterSummary, LocaleBundle, LocaleMeta, SystemManifest, SystemSummary,
  TraitPatch
} from "./types";

function addCreatedSummary(current: CharacterSummary[], summaries: CharacterSummary[], id: string) {
  const created = summaries.find((summary) => summary.id === id);
  return created ? [created, ...current.filter((summary) => summary.id !== id)] : current;
}

const importErrorKeys: Record<string, string> = {
  JSON_EMPTY: "app.messages.importEmpty",
  JSON_INVALID: "app.messages.importInvalid",
  JSON_ROOT_INVALID: "app.messages.importRootInvalid",
  JSON_SHEET_INVALID: "app.messages.importSheetInvalid",
  JSON_PORTRAIT_INVALID: "app.messages.importPortraitInvalid"
};

export function App() {
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [bootstrapAttempt, setBootstrapAttempt] = useState(0);
  const [settings, setSettings] = useState<AppSettings>({ theme: "light", localeCode: "ru" });
  const [locales, setLocales] = useState<LocaleMeta[]>([]);
  const [bundle, setBundle] = useState<LocaleBundle | null>(null);
  const [systems, setSystems] = useState<SystemSummary[]>([]);
  const [manifest, setManifest] = useState<SystemManifest | null>(null);
  const manifestCacheRef = useRef(new Map<string, SystemManifest>());
  const [summaries, setSummaries] = useState<CharacterSummary[]>([]);
  const [activeState, setActiveState] = useState<CharacterState | null>(null);
  const [leftOpen, setLeftOpen] = useState(false);
  const [rightOpen, setRightOpen] = useState(false);
  const leftBtnRef = useRef<HTMLButtonElement>(null);
  const rightBtnRef = useRef<HTMLButtonElement>(null);
  const sheetViewportRef = useRef<HTMLElement>(null);
  const lastOpenedPanel = useRef<"left" | "right">("right");
  const [toast, setToast] = useState<string | null>(null);
  const toastVersion = useRef(0);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [sheetVersion, setSheetVersion] = useState(0);
  const [portraitVersion, setPortraitVersion] = useState(() => Date.now());
  const [portraitBusy, setPortraitBusy] = useState(false);
  const portraitBusyRef = useRef(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [creating, setCreating] = useState(false);
  const [historyBusy, setHistoryBusy] = useState(false);
  const [closeRequested, setCloseRequested] = useState(false);
  const [deletedCharacterIds, setDeletedCharacterIds] = useState<Set<string>>(() => new Set());
  const deletingRef = useRef(false);
  const creatingRef = useRef(false);
  const historyBusyRef = useRef(false);
  const patchQueue = useRef<Promise<void>>(Promise.resolve());
  const pendingDelete = useRef<Promise<void>>(Promise.resolve());
  const pendingOperations = useRef(new Set<Promise<void>>());
  const closeVersion = useRef(0);
  const closingRef = useRef(false);
  const settingsQueue = useRef<Promise<void>>(Promise.resolve());
  const pendingSettings = useRef(0);
  const navigationVersion = useRef(0);
  const retrySave = useRef<((acceptRemote?: boolean) => void) | null>(null);
  const discardDeletedChanges = useRef<(() => void) | null>(null);
  const discardPortraitChange = useRef<(() => void) | null>(null);
  const restoreSavedChange = useRef<(() => void) | null>(null);
  const discardedCharacterIds = useRef(new Set<string>());
  const retryDelete = useRef<((action: "retry" | "check") => void) | null>(null);
  const pendingPatches = useRef(0);
  const [pendingCount, setPendingCount] = useState(0);
  const pendingEdits = useRef<Array<{ characterId: string; patch: TraitPatch }>>([]);
  const editVersion = useRef(0);
  const refreshSheetAfterSave = useRef(false);

  const activeCharacterId = activeState?.character.id ?? null;
  useEffect(() => {
    if (activeCharacterId && sheetViewportRef.current) {
      sheetViewportRef.current.scrollTop = 0;
    }
  }, [activeCharacterId]);

  useEffect(() => {
    const narrow = globalThis.matchMedia("(max-width: 900px)");
    const onResize = (event: MediaQueryListEvent) => {
      if (!event.matches || !leftOpen || !rightOpen) return;
      const focused = document.activeElement;
      const keep = focused instanceof Element && focused.closest("#control-panel") ? "left"
          : focused instanceof Element && focused.closest("#creation-assistant") ? "right"
              : lastOpenedPanel.current;
      if (keep === "left") setRightOpen(false);
      else setLeftOpen(false);
    };
    narrow.addEventListener("change", onResize);
    return () => narrow.removeEventListener("change", onResize);
  }, [leftOpen, rightOpen]);

  const beginPending = useCallback(() => {
    pendingPatches.current += 1;
    setPendingCount(pendingPatches.current);
  }, []);

  const finishPending = useCallback(() => {
    pendingPatches.current -= 1;
    setPendingCount(pendingPatches.current);
    if (pendingPatches.current === 0 && refreshSheetAfterSave.current) {
      refreshSheetAfterSave.current = false;
      setSheetVersion((version) => version + 1);
    }
  }, []);

  const showToast = useCallback((message: string, duration = 2600) => {
    const version = ++toastVersion.current;
    setToast(message);
    globalThis.setTimeout(() => {
      if (toastVersion.current === version) setToast(null);
    }, duration);
  }, []);

  const trackOperation = (operation: Promise<void>) => {
    pendingOperations.current.add(operation);
    void operation.then(() => pendingOperations.current.delete(operation),
        () => pendingOperations.current.delete(operation));
    return operation;
  };

  const applySettings = useCallback((data: Awaited<ReturnType<typeof bridgeApi.getSettings>>) => {
    setSettings(data.settings);
    setLocales(data.locales);
    setBundle(data.activeBundle);
  }, []);

  const refreshSettings = useCallback(() => {
    settingsQueue.current = settingsQueue.current.then(async () => {
      try {
        applySettings(await bridgeApi.getSettings());
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      }
    });
  }, [applySettings, showToast]);

  useEffect(() => {
    if (loading) return;
    globalThis.addEventListener("focus", refreshSettings);
    return () => globalThis.removeEventListener("focus", refreshSettings);
  }, [loading, refreshSettings]);

  useEffect(() => {
    document.documentElement.dataset.appTheme = settings.theme;
  }, [settings.theme]);

  useEffect(() => {
    if (bundle) {
      document.documentElement.lang = bundle.meta.code;
      document.documentElement.dir = bundle.meta.direction;
    }
  }, [bundle]);

  useEffect(() => {
    if (!bundle || !manifest) return;
    const title = bundle.messages[manifest.titleKey] ?? "Vampire: The Masquerade V20";
    const name = activeState?.character.name.trim();
    document.title = name ? `${name} | ${title}` : `WoD V20 Desktop: ${title}`;
  }, [activeState?.character.name, bundle, manifest]);

  useEffect(() => {
    if (!leftOpen && !rightOpen) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== "Escape" || event.defaultPrevented) return;
      const focused = document.activeElement;
      if (focused instanceof Element && focused.closest("#control-panel") && leftOpen) {
        event.preventDefault();
        setLeftOpen(false);
        leftBtnRef.current?.focus();
      } else if (focused instanceof Element && focused.closest("#creation-assistant") && rightOpen) {
        event.preventDefault();
        setRightOpen(false);
        rightBtnRef.current?.focus();
      } else if (globalThis.matchMedia("(max-width: 900px)").matches) {
        event.preventDefault();
        if (leftOpen) {
          setLeftOpen(false);
          leftBtnRef.current?.focus();
        } else if (rightOpen) {
          setRightOpen(false);
          rightBtnRef.current?.focus();
        }
      }
    };
    globalThis.addEventListener("keydown", onKeyDown);
    return () => globalThis.removeEventListener("keydown", onKeyDown);
  }, [leftOpen, rightOpen]);

  useEffect(() => {
    const warnUnsaved = (event: BeforeUnloadEvent) => {
      if (pendingPatches.current > 0 || pendingSettings.current > 0 || pendingOperations.current.size > 0) {
        event.preventDefault();
      }
    };
    globalThis.addEventListener("beforeunload", warnUnsaved);
    return () => globalThis.removeEventListener("beforeunload", warnUnsaved);
  }, []);

  useEffect(() => {
    if (loading || error) return;
    let active = true;
    const requestClose = () => {
      if (closingRef.current) return;
      closingRef.current = true;
      const version = ++closeVersion.current;
      setCloseRequested(true);
      void (async () => {
        await waitForPendingWork(() => [patchQueue.current, pendingDelete.current,
          settingsQueue.current, ...pendingOperations.current]);
        if (active && version === closeVersion.current) await bridgeApi.confirmNativeClose();
      })().catch((err: unknown) => {
        if (active && version === closeVersion.current) {
          closingRef.current = false;
          setCloseRequested(false);
          void bridgeApi.cancelNativeClose().catch((failure: unknown) =>
              showToast(failure instanceof Error ? failure.message : String(failure)));
          showToast(err instanceof Error ? err.message : String(err));
        }
      });
    };
    globalThis.addEventListener("wod-native-close", requestClose);
    void bridgeApi.activateNativeCloseGuard().catch((err: unknown) => {
      showToast(err instanceof Error ? err.message : String(err));
    });
    return () => {
      active = false;
      globalThis.removeEventListener("wod-native-close", requestClose);
    };
  }, [loading, error, showToast]);

  useEffect(() => {
    let active = true;
    const bootstrap = bridgeApi.bootstrap();
    bootstrap
    .then((data) => {
      if (!active) return;
      setError(null);
      setSettings(data.settings);
      setLocales(data.locales);
      setBundle(data.activeBundle);
      setSystems(data.systems);
      manifestCacheRef.current.set(data.activeManifest.id, data.activeManifest);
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
        void bootstrap.then(() => {
          if (active) refreshSettings();
        }, () => {
        });
      }
    });

    return () => {
      active = false;
      unsubscribe();
    };
  }, [bootstrapAttempt, refreshSettings]);

  useEffect(() => {
    if (!activeState || deletedCharacterIds.has(activeState.character.id)) return;
    let active = true;
    let refreshing = false;
    const refreshCharacter = () => {
      if (document.visibilityState !== "visible" || pendingPatches.current > 0 || refreshing) return;
      const characterId = activeState.character.id;
      const observedNavigation = navigationVersion.current;
      const observedEdit = editVersion.current;
      refreshing = true;
      const stillCurrent = () => active && observedNavigation === navigationVersion.current
          && observedEdit === editVersion.current && pendingPatches.current === 0;
      void bridgeApi.loadCharacter(characterId).then((loaded) => {
        if (!stillCurrent() || loaded.revision <= activeState.revision) return;
        if ((activeState.canUndo || activeState.canRedo) && !loaded.canUndo && !loaded.canRedo) {
          showToast(bundle?.messages["app.messages.historyConflict"] ?? "History conflict", 8000);
        }
        setActiveState(loaded);
        setSheetVersion((version) => version + 1);
        setSummaries((current) => current.map((summary) => summary.id === characterId
            ? {
              ...summary,
              name: loaded.character.name,
              player: loaded.character.player,
              chronicle: loaded.character.chronicle,
              portraitId: loaded.character.portrait?.assetId ?? null,
              revision: loaded.revision,
              updatedAt: loaded.updatedAt
            }
            : summary));
      }).catch((err: unknown) => {
        if (stillCurrent() && err instanceof Error && err.message === `Character not found: ${characterId}`) {
          setDeletedCharacterIds((current) => new Set(current).add(characterId));
          setSummaries((current) => current.filter((summary) => summary.id !== characterId));
        }
      }).finally(() => {
        refreshing = false;
      });
    };
    globalThis.addEventListener("focus", refreshCharacter);
    document.addEventListener("visibilitychange", refreshCharacter);
    return () => {
      active = false;
      globalThis.removeEventListener("focus", refreshCharacter);
      document.removeEventListener("visibilitychange", refreshCharacter);
    };
  }, [activeState, bundle, deletedCharacterIds, showToast]);

  useEffect(() => {
    if (!leftOpen) return;
    let active = true;
    let refreshing = false;
    const refreshSummaries = () => {
      if (document.visibilityState !== "visible" || refreshing) return;
      refreshing = true;
      void (async () => {
        try {
          await patchQueue.current;
          if (!active || pendingPatches.current > 0) return;
          const observedNavigation = navigationVersion.current;
          const observedEdit = editVersion.current;
          const latest = await bridgeApi.listCharacters();
          if (active && observedNavigation === navigationVersion.current
              && observedEdit === editVersion.current && pendingPatches.current === 0) {
            setSummaries(latest);
          }
        } catch {
          // Keep the existing list if a background refresh fails.
        } finally {
          refreshing = false;
        }
      })();
    };
    refreshSummaries();
    globalThis.addEventListener("focus", refreshSummaries);
    document.addEventListener("visibilitychange", refreshSummaries);
    return () => {
      active = false;
      globalThis.removeEventListener("focus", refreshSummaries);
      document.removeEventListener("visibilitychange", refreshSummaries);
    };
  }, [leftOpen]);

  const handlePatch = useCallback(
      (patch: TraitPatch) => {
        if (!activeState || deletingRef.current || closingRef.current || historyBusyRef.current
            || deletedCharacterIds.has(activeState.character.id)) return;
        const characterId = activeState.character.id;
        const characterEdits = pendingEdits.current.filter((item) => item.characterId === characterId)
        .map((item) => item.patch);
        const projected = applyPendingEdits(activeState, characterEdits);
        const guardedPatch = withScalarBase(projected.character,
            patch.kind === "meta" && patch.key === "generation"
                ? { ...patch, generationFlawId: `generation-flaw-${newOperationId()}` } : patch);
        const pending = { characterId, patch: guardedPatch };
        pendingEdits.current.push(pending);
        setActiveState((current) => current?.character.id === characterId
            ? applyPendingEdits(current, [guardedPatch]) : current);
        editVersion.current += 1;
        beginPending();
        patchQueue.current = patchQueue.current.then(async () => {
          const restored: { value: CharacterState | null } = { value: null };
          const result = await savePatchWithRecovery(
              (forceListConflict, acceptRemoteListConflict) => bridgeApi.applyPatches(characterId,
                  [{ ...guardedPatch, forceListConflict, acceptRemoteListConflict }]),
              async (err) => {
                const decision = await new Promise<SaveDecision>((resolve) => {
                  const message = (err instanceof Error ? err.message : String(err)) || "Error";
                  let settled = false;
                  let restoring = false;
                  retrySave.current = (acceptRemote = false) => {
                    if (settled) return;
                    settled = true;
                    if (message === "TRAIT_CONFLICT") resolve(acceptRemote ? "acceptRemote" : "force");
                    else resolve("retry");
                  };
                  if (message === `Character not found: ${characterId}`) {
                    discardDeletedChanges.current = () => {
                      if (settled) return;
                      settled = true;
                      discardedCharacterIds.current.add(characterId);
                      setDeletedCharacterIds((current) => new Set(current).add(characterId));
                      setSummaries((current) => current.filter((summary) => summary.id !== characterId));
                      resolve("discard");
                    };
                    setSaveError("CHARACTER_DELETED");
                  } else {
                    if (message !== "TRAIT_CONFLICT") {
                      restoreSavedChange.current = () => {
                        if (settled || restoring) return;
                        restoring = true;
                        void bridgeApi.loadCharacter(characterId).then((state) => {
                          if (settled) return;
                          settled = true;
                          restored.value = state;
                          resolve("discard");
                        }, (error: unknown) => {
                          restoring = false;
                          if (!settled) setSaveError(error instanceof Error ? error.message : String(error));
                        });
                      };
                    }
                    setSaveError(message);
                  }
                });
                retrySave.current = null;
                restoreSavedChange.current = null;
                discardDeletedChanges.current = null;
                setSaveError(null);
                return decision;
              },
              () => discardedCharacterIds.current.has(characterId));
          pendingEdits.current = pendingEdits.current.filter((item) => item !== pending);
          if (!result) {
            if (restored.value) {
              const saved = restored.value;
              const remaining = pendingEdits.current.filter((item) => item.characterId === characterId)
              .map((item) => item.patch);
              setActiveState((current) => current?.character.id === characterId
                  ? applyPendingEdits(saved, remaining) : current);
              setSummaries((current) => current.map((summary) => summary.id === characterId
                  ? {
                    ...summary,
                    name: saved.character.name,
                    player: saved.character.player,
                    chronicle: saved.character.chronicle,
                    portraitId: saved.character.portrait?.assetId ?? null,
                    revision: saved.revision,
                    updatedAt: saved.updatedAt
                  }
                  : summary));
              refreshSheetAfterSave.current = true;
            }
            finishPending();
            return;
          }
          const updated = result.state;
          if (result.acceptedRemote) refreshSheetAfterSave.current = true;
          const remaining = pendingEdits.current.filter((item) => item.characterId === characterId)
          .map((item) => item.patch);
          setActiveState((current) => current?.character.id === characterId
              ? applyPendingEdits(current.revision <= updated.revision ? updated : current, remaining)
              : current);
          setSummaries((prev) =>
              prev.map((s) =>
                  s.id === updated.character.id
                      ? {
                        ...s,
                        name: updated.character.name,
                        player: updated.character.player,
                        chronicle: updated.character.chronicle,
                        portraitId: updated.character.portrait?.assetId ?? null,
                        revision: updated.revision,
                        updatedAt: updated.updatedAt
                      }
                      : s
              )
          );
          finishPending();
        });
      },
      [activeState, beginPending, deletedCharacterIds, finishPending]
  );

  const handleHistory = useCallback((redo: boolean) => {
    if (!activeState || deletingRef.current || closingRef.current || historyBusyRef.current
        || pendingPatches.current > 0 || deletedCharacterIds.has(activeState.character.id)
        || !(redo ? activeState.canRedo : activeState.canUndo)) return;
    const characterId = activeState.character.id;
    const operationId = newOperationId();
    historyBusyRef.current = true;
    setHistoryBusy(true);
    editVersion.current += 1;
    beginPending();
    patchQueue.current = patchQueue.current.then(async () => {
      let conflict = false;
      const restored: { value: CharacterState | null } = { value: null };
      try {
        const result = await savePatchWithRecovery(
            () => bridgeApi.changeHistory(characterId, operationId, redo),
            async (err) => {
              const message = (err instanceof Error ? err.message : String(err)) || "Error";
              if (message === "HISTORY_CONFLICT") {
                conflict = true;
                return "discard";
              }
              const decision = await new Promise<SaveDecision>((resolve) => {
                let settled = false;
                let restoring = false;
                retrySave.current = () => {
                  if (settled) return;
                  settled = true;
                  resolve("retry");
                };
                if (message === `Character not found: ${characterId}`) {
                  discardDeletedChanges.current = () => {
                    if (settled) return;
                    settled = true;
                    discardedCharacterIds.current.add(characterId);
                    setDeletedCharacterIds((current) => new Set(current).add(characterId));
                    setSummaries((current) => current.filter((summary) => summary.id !== characterId));
                    resolve("discard");
                  };
                  setSaveError("CHARACTER_DELETED");
                } else {
                  restoreSavedChange.current = () => {
                    if (settled || restoring) return;
                    restoring = true;
                    void bridgeApi.loadCharacter(characterId).then((state) => {
                      if (settled) return;
                      settled = true;
                      restored.value = state;
                      resolve("discard");
                    }, (error: unknown) => {
                      restoring = false;
                      if (!settled) setSaveError(error instanceof Error ? error.message : String(error));
                    });
                  };
                  setSaveError(message);
                }
              });
              retrySave.current = null;
              restoreSavedChange.current = null;
              discardDeletedChanges.current = null;
              setSaveError(null);
              return decision;
            },
            () => discardedCharacterIds.current.has(characterId));
        if (conflict) showToast(bundle?.messages["app.messages.historyConflict"] ?? "History conflict", 8000);
        const updated = result?.state ?? restored.value ?? (conflict ? await bridgeApi.loadCharacter(characterId) : null);
        if (!updated) return;
        setActiveState((current) => current?.character.id === characterId ? updated : current);
        setSummaries((current) => current.map((summary) => summary.id === characterId
            ? {
              ...summary,
              name: updated.character.name,
              player: updated.character.player,
              chronicle: updated.character.chronicle,
              portraitId: updated.character.portrait?.assetId ?? null,
              revision: updated.revision,
              updatedAt: updated.updatedAt
            }
            : summary));
        setPortraitVersion((version) => version + 1);
        setSheetVersion((version) => version + 1);
      } catch (err: unknown) {
        showToast(err instanceof Error ? err.message : String(err));
      } finally {
        finishPending();
        historyBusyRef.current = false;
        setHistoryBusy(false);
      }
    });
  }, [activeState, beginPending, bundle, deletedCharacterIds, finishPending, showToast]);

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.defaultPrevented || event.isComposing || event.altKey || !(event.ctrlKey || event.metaKey)) return;
      const target = event.target;
      if (target instanceof Element && target.closest("input, textarea, [contenteditable]:not([contenteditable='false'])")) return;
      const key = event.key.toLowerCase();
      const undo = key === "z" && !event.shiftKey;
      const redo = (key === "z" && event.shiftKey) || (key === "y" && !event.shiftKey);
      if ((!undo && !redo) || !activeState || deletingRef.current || closingRef.current || historyBusyRef.current
          || pendingPatches.current > 0 || deletedCharacterIds.has(activeState.character.id)
          || !(redo ? activeState.canRedo : activeState.canUndo)) return;
      event.preventDefault();
      handleHistory(redo);
    };
    globalThis.addEventListener("keydown", handleKeyDown);
    return () => globalThis.removeEventListener("keydown", handleKeyDown);
  }, [activeState, deletedCharacterIds, handleHistory]);

  const resolveManifest = useCallback(async (systemId: string): Promise<SystemManifest> => {
    const cached = manifestCacheRef.current.get(systemId);
    if (cached) return cached;
    const loaded = await bridgeApi.getSystemManifest(systemId);
    manifestCacheRef.current.set(loaded.id, loaded);
    return loaded;
  }, []);

  const handleSelectCharacter = useCallback(
      async (id: string) => {
        if (historyBusyRef.current) return;
        const version = ++navigationVersion.current;
        try {
          for (; ;) {
            await patchQueue.current;
            if (version !== navigationVersion.current || deletingRef.current) return;
            if (pendingPatches.current > 0) continue;
            const observedEdit = editVersion.current;
            const loaded = await bridgeApi.loadCharacter(id);
            const nextManifest = await resolveManifest(loaded.character.systemId);
            if (version !== navigationVersion.current || deletingRef.current) return;
            if (observedEdit !== editVersion.current || pendingPatches.current > 0) continue;
            setManifest(nextManifest);
            setActiveState(loaded);
            setSheetVersion((current) => current + 1);
            setSummaries((current) => current.map((summary) => summary.id === id
                ? {
                  ...summary,
                  name: loaded.character.name,
                  player: loaded.character.player,
                  chronicle: loaded.character.chronicle,
                  portraitId: loaded.character.portrait?.assetId ?? null,
                  revision: loaded.revision,
                  updatedAt: loaded.updatedAt
                }
                : summary));
            return;
          }
        } catch (err: unknown) {
          showToast(err instanceof Error ? err.message : String(err));
        }
      },
      [resolveManifest, showToast]
  );

  const handleCreateCharacter = useCallback(async (systemId: string) => {
    if (historyBusyRef.current || creatingRef.current) return;
    creatingRef.current = true;
    setCreating(true);
    const version = ++navigationVersion.current;
    try {
      await waitForSaves(() => patchQueue.current);
      const res = await bridgeApi.createCharacter(systemId, "");
      const nextManifest = await resolveManifest(res.activeCharacter.character.systemId);
      setSummaries((current) => addCreatedSummary(current, res.characterSummaries,
          res.activeCharacter.character.id));
      if (version === navigationVersion.current) {
        await waitForSaves(() => patchQueue.current);
        if (version === navigationVersion.current && !deletingRef.current) {
          setManifest(nextManifest);
          setActiveState(res.activeCharacter);
        }
      }
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : String(err));
    } finally {
      creatingRef.current = false;
      setCreating(false);
    }
  }, [resolveManifest, showToast]);

  const handleDeleteCharacter = useCallback(
      async (id: string) => {
        if (deletingRef.current || historyBusyRef.current) return;
        deletingRef.current = true;
        editVersion.current += 1;
        setDeleting(true);
        beginPending();
        const version = ++navigationVersion.current;
        try {
          await patchQueue.current;
          const res = await deleteWithRecovery(id, () => bridgeApi.deleteCharacter(id),
              () => bridgeApi.listCharacters(), async (err) => {
                setDeleteError((err instanceof Error ? err.message : String(err)) || "Error");
                const action = await new Promise<"retry" | "check">((resolve) => {
                  retryDelete.current = resolve;
                });
                retryDelete.current = null;
                setDeleteError(null);
                return action;
              });
          if (res.cancelled) {
            setSummaries(res.characterSummaries);
            return;
          }
          setDeletedCharacterIds((current) => new Set(current).add(id));
          setSummaries((current) => current.filter((summary) => summary.id !== id));
          if (version === navigationVersion.current && activeState?.character.id === id) {
            if (res.characterSummaries.length > 0) {
              const loaded = await bridgeApi.loadCharacter(res.characterSummaries[0].id);
              const nextManifest = await resolveManifest(loaded.character.systemId);
              if (version === navigationVersion.current) {
                setManifest(nextManifest);
                setActiveState(loaded);
              }
            } else {
              const fallbackSystem = activeState?.character.systemId ?? manifest?.id ?? "vtm-v20";
              const created = await bridgeApi.createCharacter(fallbackSystem, "");
              const nextManifest = await resolveManifest(created.activeCharacter.character.systemId);
              if (version === navigationVersion.current) {
                setManifest(nextManifest);
                setActiveState(created.activeCharacter);
              }
              setSummaries((current) => addCreatedSummary(current, created.characterSummaries,
                  created.activeCharacter.character.id));
            }
          }
        } catch (err: unknown) {
          showToast(err instanceof Error ? err.message : String(err));
        } finally {
          finishPending();
          deletingRef.current = false;
          setDeleting(false);
        }
      },
      [activeState, beginPending, finishPending, manifest?.id, resolveManifest, showToast]
  );

  const handleImportJson = useCallback(
      async (file: File) => {
        if (historyBusyRef.current) return;
        const version = ++navigationVersion.current;
        try {
          await waitForSaves(() => patchQueue.current);
          const res = await bridgeApi.importJson(await file.text());
          const nextManifest = await resolveManifest(res.activeCharacter.character.systemId);
          setSummaries((current) => addCreatedSummary(current, res.characterSummaries,
              res.activeCharacter.character.id));
          if (version === navigationVersion.current) {
            await waitForSaves(() => patchQueue.current);
            if (version === navigationVersion.current && !deletingRef.current) {
              setManifest(nextManifest);
              setActiveState(res.activeCharacter);
            }
          }
          if (bundle) showToast(bundle.messages["app.messages.imported"] ?? "Imported");
        } catch (err: unknown) {
          const errorCode = err instanceof Error ? err.message : "";
          const messageKey = importErrorKeys[errorCode] ?? "app.messages.importError";
          showToast(bundle?.messages[messageKey] ?? "Could not import JSON.", 8000);
        }
      },
      [bundle, resolveManifest, showToast]
  );

  const handleExportJson = useCallback(
      async (embedPortrait: boolean) => {
        if (!activeState) return;
        try {
          await waitForSaves(() => patchQueue.current);
          const res = await bridgeApi.exportJson(activeState.character.id, embedPortrait);
          const blob = new Blob([res.json], { type: "application/json;charset=utf-8" });
          const url = URL.createObjectURL(blob);
          const a = document.createElement("a");
          a.href = url;
          a.download = res.fileName;
          a.click();
          globalThis.setTimeout(() => URL.revokeObjectURL(url), 1000);
          if (bundle) showToast(bundle.messages["app.messages.exported"] ?? "Exported");
        } catch (err: unknown) {
          const message = err instanceof Error ? err.message : String(err);
          const missingPortrait = message === "PORTRAIT_MISSING" && bundle;
          showToast(missingPortrait ? bundle.messages["app.messages.portraitMissing"] : message,
              missingPortrait ? 8000 : 2600);
        }
      },
      [activeState, bundle, showToast]
  );

  const handlePrint = useCallback(async () => {
    await waitForSaves(() => patchQueue.current);
    await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
    globalThis.print();
  }, []);

  const updatePortrait = useCallback((file: File | null) => {
    if (!activeState || portraitBusyRef.current || deletingRef.current || closingRef.current || historyBusyRef.current
        || deletedCharacterIds.has(activeState.character.id)) return;
    const validationError = file ? portraitValidationError(file) : null;
    if (validationError) {
      showToast(bundle?.messages[validationError] ?? validationError, 8000);
      return;
    }
    const characterId = activeState.character.id;
    const basePortrait = portraitIdentity(activeState.character);
    portraitBusyRef.current = true;
    setPortraitBusy(true);
    editVersion.current += 1;
    beginPending();
    patchQueue.current = patchQueue.current.then(async () => {
      const restored: { value: CharacterState | null } = { value: null };
      try {
        if (discardedCharacterIds.current.has(characterId)) return;
        const result = await savePatchWithRecovery(
            async (force, acceptRemote) => file
                ? bridgeApi.setPortrait(characterId, file.type, await fileToBase64(file), basePortrait,
                    force, acceptRemote)
                : bridgeApi.clearPortrait(characterId, basePortrait, force, acceptRemote),
            async (error) => {
              const message = error instanceof Error ? error.message : "";
              const conflict = message === "TRAIT_CONFLICT";
              const deleted = message === `Character not found: ${characterId}`;
              const decision = await new Promise<SaveDecision>((resolve) => {
                let settled = false;
                let restoring = false;
                retrySave.current = (acceptRemote = false) => {
                  if (settled) return;
                  settled = true;
                  resolve(conflict ? acceptRemote ? "acceptRemote" : "force" : "retry");
                };
                if (deleted) {
                  discardDeletedChanges.current = () => {
                    if (settled) return;
                    settled = true;
                    discardedCharacterIds.current.add(characterId);
                    setDeletedCharacterIds((current) => new Set(current).add(characterId));
                    setSummaries((current) => current.filter((summary) => summary.id !== characterId));
                    resolve("discard");
                  };
                } else if (!conflict) {
                  discardPortraitChange.current = () => {
                    if (settled || restoring) return;
                    restoring = true;
                    void bridgeApi.loadCharacter(characterId).then((state) => {
                      if (settled) return;
                      settled = true;
                      restored.value = state;
                      resolve("discard");
                    }, (error: unknown) => {
                      restoring = false;
                      if (!settled) showToast(error instanceof Error ? error.message : String(error), 8000);
                    });
                  };
                }
                setSaveError(deleted ? "CHARACTER_DELETED" : conflict ? "TRAIT_CONFLICT" : "PORTRAIT_SAVE_ERROR");
              });
              retrySave.current = null;
              discardPortraitChange.current = null;
              discardDeletedChanges.current = null;
              setSaveError(null);
              return decision;
            },
            () => discardedCharacterIds.current.has(characterId));
        const updated = result?.state ?? restored.value;
        if (!updated) return;
        if (restored.value) refreshSheetAfterSave.current = true;
        const remaining = pendingEdits.current.filter((item) => item.characterId === characterId)
        .map((item) => item.patch);
        setActiveState((current) => current?.character.id === updated.character.id
            ? applyPendingEdits(current.revision <= updated.revision ? updated : current, remaining)
            : current);
        setSummaries((current) => current.map((summary) =>
            summary.id === characterId && summary.revision <= updated.revision
                ? {
                  ...summary,
                  name: updated.character.name,
                  player: updated.character.player,
                  chronicle: updated.character.chronicle,
                  portraitId: updated.character.portrait?.assetId ?? null,
                  revision: updated.revision,
                  updatedAt: updated.updatedAt
                }
                : summary));
        setPortraitVersion((version) => version + 1);
        if (file && result && !result.acceptedRemote && bundle) {
          showToast(bundle.messages["app.messages.portraitUpdated"] ?? "Updated");
        }
      } finally {
        finishPending();
        portraitBusyRef.current = false;
        setPortraitBusy(false);
      }
    });
  }, [activeState, beginPending, bundle, deletedCharacterIds, finishPending, showToast]);

  const updateSettings = useCallback(
      (settings: Partial<AppSettings>) => {
        pendingSettings.current += 1;
        settingsQueue.current = settingsQueue.current.then(async () => {
          try {
            const res = await bridgeApi.updateSettings(settings);
            applySettings(res);
          } catch (err: unknown) {
            showToast(err instanceof Error ? err.message : String(err));
          } finally {
            pendingSettings.current -= 1;
          }
        });
      },
      [applySettings, showToast]
  );

  const handleChangeTheme = (theme: AppTheme) => updateSettings({ theme });
  const handleChangeLocale = (localeCode: string) => updateSettings({ localeCode });

  if (loading) {
    const isRu = navigator.language.toLowerCase().startsWith("ru");
    return (
        <div className="app-shell" data-app-theme={settings.theme} data-bs-theme={settings.theme}
             data-sheet-skin="vtm-v20">
          <main className="app-status-screen" role="status">
            <div className="spinner-border spinner-border-sm" aria-hidden="true"/>
            <p className="mb-0">{isRu ? "Загрузка листа персонажа…" : "Loading character sheet…"}</p>
          </main>
        </div>
    );
  }

  if (error || !bundle || !manifest || !activeState) {
    const isRu = navigator.language.toLowerCase().startsWith("ru");
    return (
        <div className="app-shell" data-app-theme={settings.theme} data-bs-theme={settings.theme}
             data-sheet-skin="vtm-v20">
          <main className="app-status-screen">
            <div className="alert alert-danger mb-0" role="alert">
              <p className="mb-2">{error ?? (isRu ? "Сервер приложения недоступен." : "Backend unavailable.")}</p>
              <button
                  type="button"
                  className="btn btn-sm btn-outline-danger"
                  onClick={() => {
                    setError(null);
                    setLoading(true);
                    setBootstrapAttempt((attempt) => attempt + 1);
                  }}
              >
                {isRu ? "Повторить загрузку" : "Retry"}
              </button>
            </div>
          </main>
        </div>
    );
  }

  const systemTitle = bundle.messages[manifest.titleKey] ?? "Vampire: The Masquerade V20";
  const displayReport = projectAssistantLimits(activeState.report, activeState.character.generation);
  const originalPreset = unsupportedPreset(activeState.character.extraFields ?? {},
      manifest.interopProfile?.vtmclSystemKey);

  return (
      <I18nProvider bundle={bundle}>
        <div className="app-shell" data-app-theme={settings.theme} data-bs-theme={settings.theme}
             data-sheet-skin={manifest.skinId}>
          <TopHeader
              systemTitle={systemTitle}
              leftOpen={leftOpen}
              rightOpen={rightOpen}
              leftBtnRef={leftBtnRef}
              rightBtnRef={rightBtnRef}
              onToggleLeft={() => {
                if (!leftOpen) lastOpenedPanel.current = "left";
                if (!leftOpen && globalThis.matchMedia("(max-width: 900px)").matches) {
                  setRightOpen(false);
                }
                setLeftOpen((v) => !v);
              }}
              onToggleRight={() => {
                if (!rightOpen) lastOpenedPanel.current = "right";
                if (!rightOpen && globalThis.matchMedia("(max-width: 900px)").matches) {
                  setLeftOpen(false);
                }
                setRightOpen((v) => !v);
              }}
          />

          <div className="app-body">
            {(leftOpen || rightOpen) && (
                <button
                    type="button"
                    className="drawer-backdrop no-print"
                    tabIndex={-1}
                    aria-hidden="true"
                    onClick={() => {
                      if (leftOpen) {
                        setLeftOpen(false);
                        leftBtnRef.current?.focus();
                      }
                      if (rightOpen) {
                        setRightOpen(false);
                        rightBtnRef.current?.focus();
                      }
                    }}
                />
            )}
            {leftOpen && (
                <LeftDrawer
                    inert={deleting || closeRequested || historyBusy}
                    creating={creating}
                    systems={systems}
                    summaries={summaries}
                    activeCharacterId={activeState.character.id}
                    canUndo={activeState.canUndo && pendingCount === 0
                        && !deletedCharacterIds.has(activeState.character.id)}
                    canRedo={activeState.canRedo && pendingCount === 0
                        && !deletedCharacterIds.has(activeState.character.id)}
                    settings={settings}
                    locales={locales}
                    onSelectCharacter={(id) => void handleSelectCharacter(id)}
                    onCreateCharacter={(systemId) => void trackOperation(handleCreateCharacter(systemId))}
                    onDeleteCharacter={(id) => {
                      if (!deletingRef.current) pendingDelete.current = handleDeleteCharacter(id);
                    }}
                    onUndo={() => handleHistory(false)}
                    onRedo={() => handleHistory(true)}
                    onImportJson={(file) => trackOperation(handleImportJson(file))}
                    onExportJson={(embed) => trackOperation(handleExportJson(embed))}
                    onPrint={() => void handlePrint()}
                    onChangeTheme={(theme) => void handleChangeTheme(theme)}
                    onChangeLocale={(code) => void handleChangeLocale(code)}
                />
            )}

            <main ref={sheetViewportRef} className="sheet-viewport">
              {closeRequested && (
                  <div
                      className="alert alert-info position-fixed top-0 start-50 translate-middle-x mt-3 no-print"
                      style={{ zIndex: 52, width: "min(90vw, 32rem)" }} role="status">
                    <p className="mb-2">{bundle.messages["app.messages.closingSaving"]}</p>
                    <button type="button" className="btn btn-sm btn-outline-secondary"
                            onClick={() => {
                              closeVersion.current += 1;
                              closingRef.current = false;
                              setCloseRequested(false);
                              void bridgeApi.cancelNativeClose().catch((err: unknown) =>
                                  showToast(err instanceof Error ? err.message : String(err)));
                            }}>{bundle.messages["app.messages.cancelClosing"]}</button>
                    {(saveError || deleteError) && (
                        <button type="button" className="btn btn-sm btn-outline-danger ms-2"
                                onClick={() => {
                                  if (globalThis.confirm(bundle.messages["app.messages.confirmExitWithoutSaving"])) {
                                    void bridgeApi.confirmNativeClose().catch((err: unknown) =>
                                        showToast(err instanceof Error ? err.message : String(err)));
                                  }
                                }}>{bundle.messages["app.messages.exitWithoutSaving"]}</button>
                    )}
                  </div>
              )}
              {originalPreset && (
                  <div className="alert alert-warning no-print" role="alert">
                    {bundle.messages["app.messages.foreignSystem"]} <code>{originalPreset}</code>
                  </div>
              )}
              {(deleting || deletedCharacterIds.has(activeState.character.id)) && (
                  <div className="alert alert-info character-status no-print" role="status">
                    {bundle.messages[deleting ? "app.messages.deleting" : "app.messages.deletedSelectAnother"]}
                  </div>
              )}
              {saveError && (
                  <div
                      className="alert alert-danger position-fixed bottom-0 start-50 translate-middle-x mb-3 no-print"
                      style={{ zIndex: 51, width: "min(90vw, 32rem)" }} role="alert">
                    <p className="mb-2">{bundle.messages[saveError.startsWith("XP_PURCHASE_")
                        ? "app.messages.xpPurchaseError" : saveError === "PORTRAIT_SAVE_ERROR"
                            ? "app.messages.portraitSaveError" : saveError === "TRAIT_CONFLICT"
                                ? "app.messages.traitConflict" : saveError === "CHARACTER_DELETED"
                                    ? "app.messages.saveDeleted" : "app.messages.saveError"]}</p>
                    {saveError !== "TRAIT_CONFLICT" && saveError !== "CHARACTER_DELETED"
                        && saveError !== "PORTRAIT_SAVE_ERROR" && !saveError.startsWith("XP_PURCHASE_")
                        && <p className="small mb-2">{saveError}</p>}
                    {!saveError.startsWith("XP_PURCHASE_") && (
                        <button type="button" className="btn btn-sm btn-outline-danger"
                                onClick={() => retrySave.current?.()}>
                          {bundle.messages[saveError === "TRAIT_CONFLICT"
                              ? "app.messages.applyConflictingEdit" : "app.messages.retrySave"]}
                        </button>
                    )}
                    {saveError === "TRAIT_CONFLICT" && (
                        <button type="button" className="btn btn-sm btn-outline-secondary ms-2"
                                onClick={() => retrySave.current?.(true)}>
                          {bundle.messages["app.messages.keepRemoteEdit"]}
                        </button>
                    )}
                    {restoreSavedChange.current && (
                        <button type="button"
                                className={`btn btn-sm btn-outline-secondary${saveError.startsWith("XP_PURCHASE_") ? "" : " ms-2"}`}
                                onClick={() => restoreSavedChange.current?.()}>
                          {bundle.messages["app.messages.restoreSavedChange"]}
                        </button>
                    )}
                    {saveError === "CHARACTER_DELETED" && (
                        <button type="button" className="btn btn-sm btn-outline-secondary ms-2"
                                onClick={() => discardDeletedChanges.current?.()}>
                          {bundle.messages["app.messages.discardDeletedChanges"]}
                        </button>
                    )}
                    {saveError === "PORTRAIT_SAVE_ERROR" && (
                        <button type="button" className="btn btn-sm btn-outline-secondary ms-2"
                                onClick={() => discardPortraitChange.current?.()}>
                          {bundle.messages["app.messages.discardPortraitChange"]}
                        </button>
                    )}
                  </div>
              )}
              {deleteError && (
                  <div
                      className="alert alert-danger position-fixed bottom-0 start-50 translate-middle-x mb-3 no-print"
                      style={{ zIndex: 51, width: "min(90vw, 32rem)" }} role="alert">
                    <p className="mb-2">{bundle.messages["app.messages.deleteError"]}</p>
                    <p className="small mb-2">{deleteError}</p>
                    <button type="button" className="btn btn-sm btn-outline-danger"
                            onClick={() => retryDelete.current?.("retry")}>
                      {bundle.messages["app.messages.retryDelete"]}
                    </button>
                    <button type="button" className="btn btn-sm btn-outline-secondary ms-2"
                            onClick={() => retryDelete.current?.("check")}>
                      {bundle.messages["app.messages.checkDelete"]}
                    </button>
                    <p className="small mt-2 mb-0">{bundle.messages["app.messages.checkDeleteHint"]}</p>
                  </div>
              )}
              <VampireV20Sheet
                  inert={deleting || closeRequested || historyBusy || deletedCharacterIds.has(activeState.character.id)}
                  key={`${activeState.character.id}:${sheetVersion}`}
                  manifest={manifest}
                  character={activeState.character}
                  portraitVersion={`${portraitVersion}-${sheetVersion}`}
                  portraitBusy={portraitBusy}
                  report={displayReport}
                  onPatch={(patch) => void handlePatch(patch)}
                  onUploadPortrait={updatePortrait}
                  onClearPortrait={() => updatePortrait(null)}
              />

              {toast && (
                  <div
                      className="app-toast position-fixed bottom-0 start-50 translate-middle-x mb-3 px-3 py-2 rounded small no-print"
                      role="status"
                  >
                    {toast}
                  </div>
              )}
            </main>

            {rightOpen && (
                <RightAssistant
                    inert={deleting || closeRequested || historyBusy || deletedCharacterIds.has(activeState.character.id)}
                    pending={pendingCount > 0}
                    report={displayReport}
                    manifest={manifest}
                    mode={activeState.character.mode ?? activeState.report.mode}
                    character={activeState.character}
                    experienceText={activeState.character.experienceText}
                    onPatch={(patch) => void handlePatch(patch)}
                />
            )}
          </div>
        </div>
      </I18nProvider>
  );
}
