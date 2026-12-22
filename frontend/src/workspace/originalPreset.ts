export function unsupportedPreset(extraFields: Record<string, unknown>, supported?: string): string | null {
  const sheet = extraFields.Charsheet;
  if (!supported || !sheet || typeof sheet !== "object" || Array.isArray(sheet)) return null;
  const preset = (sheet as Record<string, unknown>).preset;
  if (typeof preset !== "string" || !preset.trim()) return null;
  return preset.trim().toLowerCase() === supported.trim().toLowerCase() ? null : preset;
}
