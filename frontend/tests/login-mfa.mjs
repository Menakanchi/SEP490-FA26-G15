import { chromium } from "playwright";
import assert from "node:assert/strict";
import path from "node:path";

const base = process.env.MFA_UI_URL || "http://127.0.0.1:3118";
const browser = await chromium.launch({ headless: true, ...(process.env.BROWSER_EXECUTABLE ? { executablePath: process.env.BROWSER_EXECUTABLE } : {}) });
const session = { access_token: "fixture-token", token_type: "bearer", expires_in: 900,
  user: { id: 1, email: "fixture@example.invalid", full_name: "Fixture", role: "EXPERIENCER" } };
const requests = [];
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
try {
  await page.route("**/api/v1/**", async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const headers = { "access-control-allow-origin": "*", "access-control-allow-headers": "*", "access-control-allow-methods": "*" };
    if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    if (url.pathname === "/api/v1/auth/login") {
      const body = request.postDataJSON();
      requests.push(body);
      if (body.password === "wrong") return route.fulfill({ status: 401, headers, json: { detail: "Email hoặc mật khẩu không đúng" } });
      if (body.email === "mfa@example.invalid" && body.mfa_code !== "123456") {
        return route.fulfill({ status: 401, headers, json: { code: "MFA_REQUIRED", detail: "Cần mã xác thực hoặc mã khôi phục hợp lệ." } });
      }
      return route.fulfill({ status: 200, headers, json: session });
    }
    return route.fulfill({ status: 200, headers, json: url.pathname.endsWith("/auth/me") ? session.user : [] });
  });

  const fill = async (email, password) => {
    await page.goto(`${base}/login`);
    await page.locator("#login-email").fill(email);
    await page.locator("#login-password").fill(password);
    await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  };
  await fill("mfa@example.invalid", "wrong");
  await page.getByRole("alert").getByText("Email hoặc mật khẩu không đúng").waitFor();
  assert.equal(await page.locator("dialog[open]").count(), 0);

  await fill("mfa@example.invalid", "fixture-password");
  const dialog = page.getByRole("dialog", { name: "Xác thực hai bước" });
  await dialog.waitFor();
  assert.equal(await page.evaluate(() => localStorage.getItem("vehicsim_access_token")), null);
  if (process.env.MFA_UI_SCREENSHOT_DIR) await page.screenshot({ path: path.join(process.env.MFA_UI_SCREENSHOT_DIR, "mfa-login-dialog.png") });
  await dialog.locator("#login-mfa").fill("000000");
  await dialog.getByRole("button", { name: "Xác nhận và đăng nhập" }).click();
  await dialog.getByRole("alert").waitFor();
  assert.equal(await page.evaluate(() => localStorage.getItem("vehicsim_access_token")), null);
  await dialog.getByRole("button", { name: "Quay lại" }).click();
  assert.equal(await page.locator("dialog[open]").count(), 0);
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await dialog.waitFor();
  await dialog.locator("#login-mfa").fill("123456");
  await dialog.getByRole("button", { name: "Xác nhận và đăng nhập" }).click();
  await page.waitForURL("**/projects");
  assert.equal(await page.evaluate(() => localStorage.getItem("vehicsim_access_token")), "fixture-token");
  assert.equal(requests.at(-1).mfa_code, "123456");

  await page.evaluate(() => localStorage.clear());
  await fill("plain@example.invalid", "fixture-password");
  await page.waitForURL("**/projects");
  assert.equal(await page.locator("dialog[open]").count(), 0);
  assert.equal(requests.at(-1).mfa_code, undefined);
  console.log("Login MFA browser fixture: PASS");
} finally {
  await browser.close();
}
