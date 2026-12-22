import assert from "node:assert/strict";
import test from "node:test";
import { waitForPendingWork, waitForSaves } from "../../src/workspace/waitForSaves.ts";

test("waits for edits queued while an earlier save is in flight", async () => {
  let finishFirst;
  let finishSecond;
  const first = new Promise((resolve) => {
    finishFirst = resolve;
  });
  const second = new Promise((resolve) => {
    finishSecond = resolve;
  });
  let queue = first;
  let finished = false;
  const waiting = waitForSaves(() => queue).then(() => {
    finished = true;
  });

  queue = first.then(() => second);
  finishFirst();
  await first;
  await Promise.resolve();
  assert.equal(finished, false);

  finishSecond();
  await waiting;
  assert.equal(finished, true);
});

test("waits for a third save queued while the second save is in flight", async () => {
  let finishFirst;
  let finishSecond;
  let finishThird;
  const first = new Promise((resolve) => {
    finishFirst = resolve;
  });
  const second = new Promise((resolve) => {
    finishSecond = resolve;
  });
  const third = new Promise((resolve) => {
    finishThird = resolve;
  });
  let queue = first;
  let finished = false;
  const waiting = waitForSaves(() => queue).then(() => {
    finished = true;
  });

  queue = first.then(() => second);
  finishFirst();
  await first;
  await Promise.resolve();
  assert.equal(finished, false);

  queue = queue.then(() => third);
  finishSecond();
  await second;
  await Promise.resolve();
  await Promise.resolve();
  assert.equal(finished, false);

  finishThird();
  await waiting;
  assert.equal(finished, true);
});

test("does not hide a failed save", async () => {
  const queue = Promise.reject(new Error("save failed"));
  await assert.rejects(waitForSaves(() => queue), /save failed/);
});

test("waits for new work started while closing is waiting", async () => {
  let finishSave;
  let finishImport;
  const save = new Promise((resolve) => {
    finishSave = resolve;
  });
  const imported = new Promise((resolve) => {
    finishImport = resolve;
  });
  let work = [save];
  let closed = false;
  const waiting = waitForPendingWork(() => work).then(() => {
    closed = true;
  });

  work = [save, imported];
  finishSave();
  await save;
  await Promise.resolve();
  assert.equal(closed, false);
  finishImport();
  await waiting;
  assert.equal(closed, true);
});

test("propagates failure when waiting for pending work", async () => {
  await assert.rejects(waitForPendingWork(() => [Promise.reject(new Error("failed"))]), /failed/);
});
