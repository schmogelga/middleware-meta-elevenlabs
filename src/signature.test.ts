import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import { describe, it } from "node:test";
import { isValidMetaSignature } from "./signature.js";

describe("isValidMetaSignature", () => {
  const secret = "test-app-secret";
  const body = Buffer.from('{"object":"whatsapp_business_account"}', "utf8");

  it("accepts a valid sha256 HMAC header", () => {
    const digest = createHmac("sha256", secret).update(body).digest("hex");
    assert.equal(isValidMetaSignature(body, `sha256=${digest}`, secret), true);
  });

  it("rejects missing or malformed headers", () => {
    assert.equal(isValidMetaSignature(body, undefined, secret), false);
    assert.equal(isValidMetaSignature(body, "md5=abc", secret), false);
    assert.equal(isValidMetaSignature(body, "sha256=deadbeef", secret), false);
  });
});
