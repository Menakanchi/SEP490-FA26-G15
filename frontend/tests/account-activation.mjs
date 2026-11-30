// Browser fixture: tests the UI contract, not a live email, database or server.
import { chromium } from "playwright";
import assert from "node:assert/strict";

const base = process.env.ACCOUNT_UI_URL || "http://localhost:3118";
const browser = await chromium.launch({ headless: true, ...(process.env.BROWSER_EXECUTABLE ? { executablePath: process.env.BROWSER_EXECUTABLE } : {}) });
const context = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const page = await context.newPage();
const user = { id: 4, email: "test@vehicsim.com", full_name: "Người dùng thử", role: "ENGINEER" };
const restricted = { ...user, must_change_password: true };
const active = { ...user, must_change_password: false };
let post;
try {
  await context.route("**/api/v1/**", async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const headers = { "access-control-allow-origin": "*", "access-control-allow-headers": "*", "access-control-allow-methods": "*" };
    if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    if (path.endsWith("/auth/login")) return route.fulfill({ status: 200, headers, json: { access_token: "limited", user: restricted } });
    if (path.endsWith("/auth/me")) {
      if (request.headers().authorization === "Bearer expired") return route.fulfill({ status: 401, headers, json: { detail: "Phiên hết hạn" } });
      return route.fulfill({ status: 200, headers, json: request.headers().authorization === "Bearer limited" ? restricted : active });
    }
    if (path.endsWith("/auth/activation/request")) return route.fulfill({ status: 202, headers, json: { message_vi: "Nếu đủ điều kiện, mã sẽ được gửi." } });
    if (path.endsWith("/auth/activation/complete")) {
      post = request.postDataJSON();
      return route.fulfill({ status: 200, headers, json: { access_token: "activated", user: active } });
    }
    if (path.endsWith("/auth/logout")) return route.fulfill({ status: 204, headers });
    return route.fulfill({ status: 200, headers, json: [] });
  });
  await page.goto(`${base}/login`);
  await page.locator("#login-email").fill(user.email);
  await page.locator("#login-password").fill("temporary-password");
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await page.waitForURL("**/activate-account");
  await page.reload();
  await page.getByRole("heading", { name: "Kích hoạt tài khoản VehicSim" }).waitFor();
  if (process.env.ACCOUNT_ACTIVATION_SCREENSHOT) await page.screenshot({ path: process.env.ACCOUNT_ACTIVATION_SCREENSHOT, fullPage: true });
  await page.goto(`${base}/projects`);
  await page.waitForURL("**/activate-account");
  const secondTab = await context.newPage();
  await secondTab.goto(`${base}/activate-account`);
  await secondTab.getByRole("heading", { name: "Kích hoạt tài khoản VehicSim" }).waitFor();
  await page.getByRole("button", { name: "Gửi mã xác minh", exact: true }).click();
  await page.locator("#otp-code").fill("123456");
  await page.locator("#activation-password").fill("new-password");
  await page.locator("#activation-confirm").fill("new-password");
  await page.getByRole("button", { name: "Xác nhận và kích hoạt" }).click();
  await page.waitForURL((url) => url.pathname !== "/activate-account");
  assert.deepEqual(post, { code: "123456", new_password: "new-password" });
  assert.equal(await page.evaluate(() => localStorage.getItem("vehicsim_access_token")), "activated");
  await secondTab.waitForURL((url) => url.pathname !== "/activate-account");
  await secondTab.close();
  await page.evaluate(() => localStorage.setItem("vehicsim_access_token", "expired"));
  await page.goto(`${base}/activate-account`);
  await page.waitForURL("**/login");
  assert.equal(await page.evaluate(() => localStorage.getItem("vehicsim_access_token")), null);
  console.log("Account activation browser fixture: PASS (no live backend)");
} catch (error) {
  console.error("Activation fixture location:", page.url(), "alert:", await page.getByRole("alert").allTextContents());
  throw error;
} finally { await browser.close(); }
