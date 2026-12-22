import assert from "node:assert/strict";
import test from "node:test";
import { fileToBase64, portraitIdentity, portraitValidationError } from "../../src/workspace/portraitValidation.ts";

test("aborted portrait reads reject so saving can recover", async () => {
  const previousReader = globalThis.FileReader;
  try {
    globalThis.FileReader = class {
      listeners = new Map();

      addEventListener(type, listener) {
        this.listeners.set(type, listener);
      }

      readAsDataURL() {
        this.listeners.get("abort")();
      }
    };
    await assert.rejects(fileToBase64({}), { name: "AbortError" });
  } finally {
    if (previousReader === undefined) delete globalThis.FileReader;
    else globalThis.FileReader = previousReader;
  }
});

test("identifies local and imported portrait references for conflict checks", () => {
  assert.deepEqual(portraitIdentity({ portrait: { assetId: "a", sha256: "s" }, extraFields: {} }),
      { assetId: "a", sha256: "s" });
  assert.deepEqual(portraitIdentity({
        portrait: null,
        extraFields: { portrait: { assetId: "b", sha256: "t" } }
      }),
      { assetId: "b", sha256: "t" });
  assert.deepEqual(portraitIdentity({
        portrait: null,
        extraFields: { Charsheet: { characterImage: "old-url" } }
      }),
      { legacyImage: "old-url" });
  assert.equal(portraitIdentity({ portrait: null, extraFields: {} }), null);
});

test("accepts supported portraits up to the size limit", () => {
  assert.equal(portraitValidationError({ size: 10 * 1024 * 1024, type: "image/png" }), null);
  assert.equal(portraitValidationError({ size: 1, type: "image/jpeg" }), null);
  assert.equal(portraitValidationError({ size: 1, type: "IMAGE/WEBP" }), null);
  assert.equal(portraitValidationError({ size: 1, type: "image/svg+xml" }), null);
});

test("distinguishes empty, oversized and unsupported files", () => {
  assert.equal(portraitValidationError({ size: 0, type: "image/png" }), "app.messages.portraitEmpty");
  assert.equal(portraitValidationError({ size: 10 * 1024 * 1024 + 1, type: "image/png" }),
      "app.messages.portraitTooLarge");
  assert.equal(portraitValidationError({ size: 1, type: "application/pdf" }),
      "app.messages.portraitUnsupported");
});
