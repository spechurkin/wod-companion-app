import type {
  AppSettings, BootstrapResponse, CharacterState, CharacterSummary, LocaleBundle, LocaleMeta, PortraitIdentity,
  SystemManifest, TraitPatch
} from "../types";

interface ApiEnvelope<T> {
  ok: boolean;
  data?: T;
  error?: string;
}

export function newOperationId(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

const editorSessionId = newOperationId();

async function sendCommand<T>(command: string, payload: Record<string, unknown> = {}): Promise<T> {
  const res = await fetch("/api/command", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ command, payload: { ...payload, editorSessionId } })
  });
  const body = (await res.json()) as ApiEnvelope<T>;
  if (!res.ok || !body.ok || body.data === undefined) {
    throw new Error(body.error ?? `IPC command ${command} failed (${res.status})`);
  }
  return body.data;
}

export const bridgeApi = {
  bootstrap: () => sendCommand<BootstrapResponse>("BootstrapApp"),

  activateNativeCloseGuard: () => sendCommand<{ supported: boolean }>("ActivateNativeCloseGuard"),
  cancelNativeClose: () => sendCommand<{ ok: boolean }>("CancelNativeClose"),
  confirmNativeClose: () => sendCommand<{ ok: boolean }>("ConfirmNativeClose"),

  listCharacters: () => sendCommand<CharacterSummary[]>("ListCharacters"),

  getSystemManifest: (systemId: string) =>
      sendCommand<SystemManifest>("GetSystemManifest", { systemId }),

  createCharacter: (systemId: string, initialName: string) =>
      sendCommand<{ activeCharacter: CharacterState; characterSummaries: CharacterSummary[] }>(
          "CreateCharacter",
          { systemId, initialName }
      ),

  loadCharacter: (characterId: string) =>
      sendCommand<CharacterState>("LoadCharacter", { characterId }),

  applyPatches: (characterId: string, patches: TraitPatch[]) =>
      sendCommand<CharacterState>("ApplyCharacterPatch", { characterId, patches }),

  changeHistory: (characterId: string, operationId: string, redo: boolean) =>
      sendCommand<CharacterState>(redo ? "RedoCharacterEdit" : "UndoCharacterEdit", {
        characterId,
        operationId
      }),

  deleteCharacter: (characterId: string) =>
      sendCommand<{ deleted: boolean; characterSummaries: CharacterSummary[] }>(
          "DeleteCharacter",
          { characterId }
      ),

  importJson: (rawJson: string) =>
      sendCommand<{ activeCharacter: CharacterState; characterSummaries: CharacterSummary[] }>(
          "ImportCharacterJson",
          { rawJson }
      ),

  exportJson: (characterId: string, embedPortrait: boolean) =>
      sendCommand<{ json: string; fileName: string }>("ExportCharacterJson", {
        characterId,
        embedPortrait
      }),

  setPortrait: (characterId: string, mimeType: string, base64: string,
      basePortrait: PortraitIdentity | null, forceListConflict: boolean, acceptRemoteListConflict: boolean) =>
      sendCommand<CharacterState>("SetCharacterPortrait", {
        characterId, mimeType, base64,
        basePortrait, forceListConflict, acceptRemoteListConflict
      }),

  clearPortrait: (characterId: string, basePortrait: PortraitIdentity | null,
      forceListConflict: boolean, acceptRemoteListConflict: boolean) =>
      sendCommand<CharacterState>("ClearCharacterPortrait", {
        characterId, basePortrait,
        forceListConflict, acceptRemoteListConflict
      }),

  updateSettings: (settings: Partial<AppSettings>) =>
      sendCommand<{ settings: AppSettings; locales: LocaleMeta[]; activeBundle: LocaleBundle }>(
          "UpdateAppSettings",
          settings
      ),

  getSettings: () =>
      sendCommand<{ settings: AppSettings; locales: LocaleMeta[]; activeBundle: LocaleBundle }>(
          "GetAppSettings"
      ),

  subscribeEvents: (onEvent: (event: { type: string; payload: unknown }) => void) => {
    const source = new EventSource("/api/events");
    source.addEventListener("message", (msg: MessageEvent<string>) => {
      try {
        const parsed = JSON.parse(msg.data) as { type: string; payload: unknown };
        onEvent(parsed);
      } catch {
        // Ignore malformed SSE frames.
      }
    });
    return () => source.close();
  }
};
