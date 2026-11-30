/** Kiểm tra menu chung theo năm role bằng HTTP fixture; không gọi backend thật. */
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.NAV_UI_URL || "http://127.0.0.1:3158";
const roles = ["ADMIN", "MANAGER", "ENGINEER", "REVIEWER", "EXPERIENCER"];
const browser = await chromium.launch(browserOptions());

async function assertLinks(nav, role) {
  const links = nav.locator("a:visible");
  assert((await links.count()) > 0, `${role}: navigation must contain links`);
  for (const link of await links.all()) {
    const visibleCue = await link.evaluate(element => {
      if (element.querySelector("[data-nav-indicator]")) return true;
      return [element, ...element.querySelectorAll("span")].some(child =>
        child.textContent?.trim() && getComputedStyle(child).textDecorationLine.includes("underline"));
    });
    assert(visibleCue, `${role}: navigation link lacks underline or arrow: ${await link.getAttribute("href")}`);
  }
}

async function assertManagementBeforeFlow(nav, role) {
  if (!["ENGINEER", "REVIEWER", "EXPERIENCER"].includes(role)) return;
  const management = nav.getByText("Quản lý", { exact: true });
  const flow = nav.getByText("Quy trình 5 bước", { exact: true });
  await management.waitFor();
  assert(await management.evaluate((element, flowElement) => Boolean(element.compareDocumentPosition(flowElement) & Node.DOCUMENT_POSITION_FOLLOWING), await flow.elementHandle()), `${role}: Quản lý phải đứng trước quy trình`);
}

try {
  for (const role of roles) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: "reduce" });
    await context.addInitScript(() => {
      localStorage.setItem("vehicsim_access_token", "navigation-fixture-only");
      localStorage.setItem("vehicsim_project", "1");
      sessionStorage.setItem("vehicsim_project", "1");
      localStorage.removeItem("vehicsim.sidebar.collapsed");
    });
    await context.route("**/api/v1/**", async route => {
      const req = route.request(), p = new URL(req.url()).pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,OPTIONS" };
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      if (req.method() !== "GET") return route.abort();
      const reply = json => route.fulfill({ status: 200, headers, json });
      if (/^\/avatars\/\d+$/.test(p)) return route.fulfill({ status: 404, headers });
      if (p === "/auth/me") return reply({ id: 1, email: "nav@example.invalid", full_name: "Kiểm thử", role, is_active: true });
      if (p === "/auth/mfa/status") return reply({ enabled: false });
      if (p === "/vehicsim/context") return reply({ project: { id: 1, name: "Fixture" }, workspace: role === "EXPERIENCER" ? null : { id: 1, name: "Fixture" }, vehicle: { id: 1, name: "Fixture" }, system: { id: 1, name: "AEB", baseline: null }, versions: [], families: [], parameters: [], reviewer_projects: [], reviewer_can_decide: true, project_writable: true });
      if (p === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (p === "/vehicsim/projects") return reply({ items: [], total: 0, page: 1, page_size: 9, active_count: 0, archived_count: 0 });
      return reply([]);
    });
    const page = await context.newPage();
    await page.goto(`${base}/profile`);
    const nav = page.getByRole("navigation", { name: "Điều hướng VehicSim" });
    await nav.waitFor();
    await assertLinks(nav, role);
    await assertManagementBeforeFlow(nav, role);
    assert(await page.getByRole("button", { name: "Tài khoản của tôi", exact: true }).isVisible());
    assert.equal(await nav.getByRole("button", { name: "Đăng xuất", exact: true }).count(), 0);
    if (role === "ENGINEER") {
      await page.getByRole("button", { name: "Tài khoản của tôi" }).click();
      const menu = page.getByRole("menu");
      await menu.getByRole("menuitem", { name: "Hồ sơ cá nhân" }).waitFor();
      await menu.getByRole("menuitemradio", { name: "English" }).click();
      assert.equal(await page.evaluate(() => document.documentElement.lang), "en");
      await menu.getByRole("menuitem", { name: "Profile", exact: true }).waitFor();
      await menu.getByRole("menuitem", { name: "Sign out", exact: true }).waitFor();
      await menu.getByRole("menuitemradio", { name: "Tiếng Việt" }).click();
      await menu.getByRole("menuitemradio", { name: "Tối" }).click();
      assert.equal(await page.evaluate(() => document.documentElement.dataset.theme), "dark");
      await menu.getByRole("menuitemradio", { name: "Sáng" }).click();
      await page.keyboard.press("Escape");
    }
    if (process.env.NAV_UI_SHOTS && role === "ENGINEER") {
      await fs.mkdir(process.env.NAV_UI_SHOTS, { recursive: true });
      await page.screenshot({ path: path.join(process.env.NAV_UI_SHOTS, "navigation-desktop.png") });
    }
    for (const toggle of await nav.locator("button[aria-expanded]:visible").all()) {
      const outlined = await toggle.evaluate(element => {
        const s = getComputedStyle(element); return parseFloat(s.borderTopWidth) > 0 && s.borderTopStyle !== "none";
      });
      assert(outlined, `${role}: menu expansion needs button outline`);
    }
    const collapse = page.getByRole("button", { name: "Thu gọn thanh bên" });
    await collapse.click();
    await page.getByRole("button", { name: "Mở rộng thanh bên" }).waitFor();
    await assertLinks(nav, `${role} compact`);
    await page.getByRole("button", { name: "Mở rộng thanh bên" }).click();
    await page.setViewportSize({ width: 320, height: 800 });
    await page.getByRole("button", { name: "Menu", exact: true }).click();
    await assertLinks(nav, `${role} mobile`);
    await assertManagementBeforeFlow(nav, role);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true, `${role}: 320px overflow`);
    if (process.env.NAV_UI_SHOTS && role === "ENGINEER") await page.screenshot({ path: path.join(process.env.NAV_UI_SHOTS, "navigation-mobile.png") });
    await context.close();
    console.log(`PASS navigation ${role} desktop, compact and mobile; HTTP fixtures only`);
  }
} finally {
  await browser.close();
}
