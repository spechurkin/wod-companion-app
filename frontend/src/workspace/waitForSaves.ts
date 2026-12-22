export async function waitForSaves(currentQueue: () => Promise<void>): Promise<void> {
  let pending: Promise<void>;
  do {
    pending = currentQueue();
    await pending;
  } while (pending !== currentQueue());
}

export async function waitForPendingWork(current: () => Promise<unknown>[]): Promise<void> {
  let pending: Promise<unknown>[];
  do {
    pending = current();
    await Promise.all(pending);
  } while (current().some((operation) => !pending.includes(operation)));
}
