import assert from "node:assert/strict";
import test from "node:test";
import { savePatchWithRecovery } from "../../src/workspace/savePatchWithRecovery.ts";

test("keeps deleted-character edits pending until the user discards them", async () => {
  let discarded = false;
  let decide;
  let attempts = 0;
  const saving = savePatchWithRecovery(async () => {
    attempts += 1;
    throw new Error("Character not found: test-id");
  }, () => new Promise((resolve) => {
    decide = resolve;
  }), () => discarded);

  await Promise.resolve();
  assert.equal(attempts, 1);
  discarded = true;
  decide("discard");
  assert.equal(await saving, undefined);
  assert.equal(await savePatchWithRecovery(async () => {
    attempts += 1;
  }, async () => "retry", () => discarded), undefined);
  assert.equal(attempts, 1);
});

test("retries a transient save failure without changing conflict options", async () => {
  const attempts = [];
  const result = await savePatchWithRecovery(async (force, acceptRemote) => {
    attempts.push([force, acceptRemote]);
    if (attempts.length === 1) throw new Error("offline");
    return "saved";
  }, async () => "retry", () => false);

  assert.deepEqual(attempts, [[false, false], [false, false]]);
  assert.deepEqual(result, { state: "saved", acceptedRemote: false });
});

test("does not repeat a failed operation when the saved state is restored", async () => {
  let attempts = 0;
  const result = await savePatchWithRecovery(async () => {
    attempts += 1;
    throw new Error("offline");
  }, async () => "discard", () => false);

  assert.equal(result, undefined);
  assert.equal(attempts, 1);
});

for (const [decision, expected] of [["force", [true, false]], ["acceptRemote", [false, true]]]) {
  test(`applies the user's ${decision} conflict decision on retry`, async () => {
    const attempts = [];
    const result = await savePatchWithRecovery(async (force, acceptRemote) => {
      attempts.push([force, acceptRemote]);
      if (attempts.length === 1) throw new Error("TRAIT_CONFLICT");
      return "saved";
    }, async () => decision, () => false);

    assert.deepEqual(attempts, [[false, false], expected]);
    assert.equal(result.acceptedRemote, decision === "acceptRemote");
  });
}
