// Invoked only by WorkspaceChatHttpMysqlTest against disposable MySQL/Redis.
import { chromium } from "playwright";
import assert from "node:assert/strict";
import { browserOptions } from "./admin-test-utils.mjs";

const backend = process.env.VSOS_CHAT_BROWSER_BACKEND;
const frontend = process.env.VSOS_CHAT_BROWSER_URL;
const token = process.env.VSOS_CHAT_BROWSER_READER;
const sender = process.env.VSOS_CHAT_BROWSER_SENDER;
const workspace = Number(process.env.VSOS_CHAT_BROWSER_WORKSPACE);
if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(backend ?? "") || frontend !== "http://127.0.0.1:3198" || !token || !sender || !Number.isSafeInteger(workspace)) throw new Error("Disposable demo configuration required");
const browser = await chromium.launch(browserOptions());
try {
  const context = await browser.newContext({ viewport: { width: 390, height: 844 } });
  await context.addInitScript(({ api, access }) => {
    localStorage.setItem("vehicsim_access_token", access);
    const original = window.fetch.bind(window);
    window.fetch = (input, init) => {
      if (typeof input === "string" && input.includes("/api/v1/")) {
        input = api + input.slice(input.indexOf("/api/v1/"));
      }
      return original(input, init);
    };
  }, { api: backend, access: token });
  const tabs = [await context.newPage(), await context.newPage()];
  for (const tab of tabs) {
    const loaded = tab.waitForResponse((response) => response.url().includes(`/workspaces/${workspace}/messages?limit=1`) && response.status() === 200);
    await tab.goto(`${frontend}/workspace`);
    await loaded;
  }
  const post = async (text) => {
    const r = await fetch(`${backend}/api/v1/vehicsim/workspaces/${workspace}/messages`, {
      method: "POST", headers: { Authorization: `Bearer ${sender}`, "Content-Type": "application/json" }, body: JSON.stringify({ message: text }),
    });
    assert.equal(r.status, 201);
  };
  await post("First message from isolated MySQL");
  for (const tab of tabs) await tab.getByRole("button", { name: /Trao đổi workspace: có tin mới/ }).waitFor({ timeout: 25000 });
  for (const tab of tabs) {
    await tab.getByRole("button", { name: /Trao đổi workspace: có tin mới/ }).click();
    await tab.getByLabel("Chọn workspace").selectOption(String(workspace));
    await tab.getByText("First message from isolated MySQL").waitFor();
    await tab.getByLabel("Kênh chat: Trực tiếp").waitFor();
  }
  await post("Realtime message to two tabs");
  for (const tab of tabs) await tab.getByText("Realtime message to two tabs").waitFor({ timeout: 10000 });
  await context.close();
  console.log("PASS: two actual browser tabs, first-message alert and live SSE against isolated MySQL/backend");
} finally { await browser.close(); }
