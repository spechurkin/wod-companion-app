import assert from "node:assert/strict";
import test from "node:test";
import { deleteWithRecovery } from "../../src/workspace/deleteWithRecovery.ts";

test("stops retrying only after confirming the character still exists", async () => {
  let attempts = 0;
  const result = await deleteWithRecovery("a", async () => {
    attempts += 1;
    throw new Error("connection lost");
  }, async () => [{ id: "a" }, { id: "b" }], async () => "check");
  assert.equal(attempts, 1);
  assert.deepEqual(result, { cancelled: true, characterSummaries: [{ id: "a" }, { id: "b" }] });
});

test("recognizes a deletion that succeeded before its response was lost", async () => {
  const result = await deleteWithRecovery("a", async () => {
        throw new Error("connection lost");
      },
      async () => [{ id: "b" }], async () => "check");
  assert.deepEqual(result, { cancelled: false, characterSummaries: [{ id: "b" }] });
});

test("keeps recovery pending if the status check also fails", async () => {
  let attempts = 0;
  const errors = [];
  const result = await deleteWithRecovery("a", async () => {
    if (++attempts === 1) throw new Error("delete failed");
    return { deleted: true, characterSummaries: [] };
  }, async () => {
    throw new Error("check failed");
  }, async (error) => {
    errors.push(error.message);
    return errors.length === 1 ? "check" : "retry";
  });
  assert.deepEqual(errors, ["delete failed", "check failed"]);
  assert.equal(attempts, 2);
  assert.deepEqual(result, { cancelled: false, characterSummaries: [] });
});
