import assert from "node:assert/strict";
import fs from "node:fs/promises";
import test from "node:test";
import ts from "typescript";

const source = await fs.readFile(new URL("../src/services/api.ts", import.meta.url), "utf8");
const javascript = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 } }).outputText;
const storage = () => {
  const map = new Map();
  return { getItem: (key) => map.get(key) ?? null, setItem: (key, value) => map.set(key, value), removeItem: (key) => map.delete(key) };
};
globalThis.window = new EventTarget();
globalThis.localStorage = storage();
globalThis.sessionStorage = storage();
const api = await import(`data:text/javascript;base64,${Buffer.from(javascript).toString("base64")}`);

test("empty 202, Excel validation payload and activation-specific 403", async () => {
  api.storeToken("current");
  globalThis.fetch = async () => new Response(null, { status: 202 });
  assert.equal(await api.apiRequest("/vehicsim/admin/account-requests/items/1/resend-email", { method: "POST" }), undefined);

  globalThis.fetch = async () => new Response(JSON.stringify({ detail: "Không hợp lệ", errors: [{ rowNumber: 2, column: "role", message: "Sai" }] }), { status: 400 });
  await assert.rejects(api.apiRequest("/vehicsim/account-requests/preview", { method: "POST" }), (error) => {
    assert.equal(error.message, "Không hợp lệ");
    assert.equal(error.payload.errors[0].rowNumber, 2);
    return true;
  });

  let activation = 0;
  const unsubscribe = api.onActivationRequired(() => activation++);
  globalThis.fetch = async () => new Response(JSON.stringify({ code: "FORBIDDEN" }), { status: 403 });
  await assert.rejects(api.apiRequest("/vehicsim/projects"));
  assert.equal(activation, 0);
  globalThis.fetch = async () => new Response(JSON.stringify({ code: "ACCOUNT_ACTIVATION_REQUIRED" }), { status: 403 });
  await assert.rejects(api.apiRequest("/vehicsim/projects"));
  assert.equal(activation, 1);
  unsubscribe();
});

test("a stale 401 cannot clear a replaced token", async () => {
  api.storeToken("old");
  globalThis.fetch = async () => { api.storeToken("new"); return new Response("{}", { status: 401 }); };
  await assert.rejects(api.apiRequest("/vehicsim/projects"));
  assert.equal(api.getStoredToken(), "new");
});
