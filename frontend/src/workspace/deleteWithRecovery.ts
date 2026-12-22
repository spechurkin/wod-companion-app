export async function deleteWithRecovery<T extends { id: string }>(
    id: string,
    remove: () => Promise<{ deleted: boolean; characterSummaries: T[] }>,
    list: () => Promise<T[]>,
    decide: (error: unknown) => Promise<"retry" | "check">
): Promise<{ cancelled: boolean; characterSummaries: T[] }> {
  for (; ;) {
    try {
      const result = await remove();
      return { cancelled: false, characterSummaries: result.characterSummaries };
    } catch (error: unknown) {
      let failure = error;
      for (; ;) {
        if (await decide(failure) === "retry") break;
        try {
          const characterSummaries = await list();
          return {
            cancelled: characterSummaries.some((summary) => summary.id === id),
            characterSummaries
          };
        } catch (checkError: unknown) {
          failure = checkError;
        }
      }
    }
  }
}
