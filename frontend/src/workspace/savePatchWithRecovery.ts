export type SaveDecision = "retry" | "force" | "acceptRemote" | "discard";

export async function savePatchWithRecovery<T>(
    save: (force: boolean, acceptRemote: boolean) => Promise<T>,
    decide: (error: unknown) => Promise<SaveDecision>,
    isDiscarded: () => boolean
): Promise<{ state: T; acceptedRemote: boolean } | undefined> {
  let force = false;
  let acceptRemote = false;
  while (!isDiscarded()) {
    try {
      return { state: await save(force, acceptRemote), acceptedRemote: acceptRemote };
    } catch (error: unknown) {
      const decision = await decide(error);
      if (decision === "discard") return undefined;
      if (decision === "force" || decision === "acceptRemote") {
        force = decision === "force";
        acceptRemote = decision === "acceptRemote";
      }
    }
  }
  return undefined;
}
