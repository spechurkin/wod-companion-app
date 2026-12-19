import type {
  AppSettings,
  BootstrapResponse,
  CharacterState,
  CharacterSummary,
  LocaleBundle,
  LocaleMeta,
  TraitPatch
} from "../types";

interface ApiEnvelope<T> {
  ok: boolean;
  data?: T;
  error?: string;
}

async function sendCommand<T>(command: string, payload: Record<string, unknown> = {}): Promise<T> {
  const res = await fetch("/api/command", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ command, payload })
  });
  const body = (await res.json()) as ApiEnvelope<T>;
  if (!res.ok || !body.ok || body.data === undefined) {
    throw new Error(body.error ?? `IPC command ${command} failed (${res.status})`);
  }
  return body.data;
}

export const bridgeApi = {
  bootstrap: () => sendCommand<BootstrapResponse>("BootstrapApp"),

  createCharacter: (systemId: string, initialName: string) =>
    sendCommand<{ activeCharacter: CharacterState; characterSummaries: CharacterSummary[] }>(
      "CreateCharacter",
      { systemId, initialName }
    ),

  loadCharacter: (characterId: string) =>
    sendCommand<CharacterState>("LoadCharacter", { characterId }),

  applyPatches: (characterId: string, patches: TraitPatch[]) =>
    sendCommand<CharacterState>("ApplyCharacterPatch", { characterId, patches }),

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

  setPortrait: (characterId: string, mimeType: string, base64: string) =>
    sendCommand<CharacterState>("SetCharacterPortrait", { characterId, mimeType, base64 }),

  clearPortrait: (characterId: string) =>
    sendCommand<CharacterState>("ClearCharacterPortrait", { characterId }),

  updateSettings: (settings: Partial<AppSettings>) =>
    sendCommand<{ settings: AppSettings; locales: LocaleMeta[]; activeBundle: LocaleBundle }>(
      "UpdateAppSettings",
      settings
    ),

  subscribeEvents: (onEvent: (event: { type: string; payload: unknown }) => void) => {
    const source = new EventSource("/api/events");
    source.onmessage = (msg) => {
      try {
        const parsed = JSON.parse(msg.data) as { type: string; payload: unknown };
        onEvent(parsed);
      } catch {
        // Ignore malformed SSE frames.
      }
    };
    return () => source.close();
  }
};
