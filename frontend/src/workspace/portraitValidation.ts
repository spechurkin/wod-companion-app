import type { CharacterDocument, PortraitIdentity } from "../types";

export function fileToBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.addEventListener("load", () => {
      const result = typeof reader.result === "string" ? reader.result : "";
      const idx = result.indexOf(",");
      resolve(result.slice(idx + 1));
    });
    reader.addEventListener("error", () => reject(reader.error ?? new DOMException()));
    reader.addEventListener("abort", () => reject(new DOMException("File reading was aborted", "AbortError")));
    reader.readAsDataURL(file);
  });
}

export function portraitIdentity(character: CharacterDocument): PortraitIdentity | null {
  if (character.portrait) {
    return { assetId: character.portrait.assetId, sha256: character.portrait.sha256 };
  }
  const legacy = character.extraFields?.portrait;
  if (typeof legacy === "object" && legacy !== null && "assetId" in legacy && "sha256" in legacy
      && typeof legacy.assetId === "string" && legacy.assetId.trim()
      && typeof legacy.sha256 === "string" && legacy.sha256.trim()) {
    return { assetId: legacy.assetId, sha256: legacy.sha256 };
  }
  const sheet = character.extraFields?.Charsheet;
  if (typeof sheet === "object" && sheet !== null && "characterImage" in sheet
      && typeof sheet.characterImage === "string" && sheet.characterImage) {
    return { legacyImage: sheet.characterImage };
  }
  return null;
}

export function portraitValidationError(file: Pick<File, "size" | "type">): string | null {
  if (file.size <= 0) return "app.messages.portraitEmpty";
  if (file.size > 10 * 1024 * 1024) return "app.messages.portraitTooLarge";
  if (!["image/png", "image/jpeg", "image/jpg", "image/webp", "image/gif", "image/svg+xml"]
  .includes(file.type.trim().toLowerCase())) return "app.messages.portraitUnsupported";
  return null;
}
