import assert from "node:assert/strict";
import test from "node:test";
import { unsupportedPreset } from "../../src/workspace/originalPreset.ts";

test("detects a foreign sheet without flagging the supported preset", () => {
  assert.equal(unsupportedPreset({ Charsheet: { preset: "mage_v20" } }, "vampire_v20"), "mage_v20");
  assert.equal(unsupportedPreset({ Charsheet: { preset: " Vampire_V20 " } }, "vampire_v20"), null);
  assert.equal(unsupportedPreset({}, "vampire_v20"), null);
  assert.equal(unsupportedPreset({ Charsheet: [] }, "vampire_v20"), null);
});
