/** Regression for the engineer overview when no workspace project exists. */
import assert from "node:assert/strict";
import { chromium } from "playwright";

const base = process.env.HOME_UI_URL || "http://localhost:3000";
const missingProject = "Không tìm thấy: project trong workspace của bạn — hãy kiểm tra workspace và chọn hoặc tạo project phù hợp";
const browser = await chromium.launch({
  headless: true,
  executablePath: process.env.BROWSER_EXECUTABLE || "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
});

try {
  for (const scenario of ["no-project", "available-project", "load-error", "project-ok"]) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "home-no-project-fixture"));
    const requests = [];
    await context.route("**/api/v1/**", async (route) => {
      const request = route.request();
      const path = new URL(request.url()).pathname.replace("/api/v1", "");
      const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body) });
      if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type,x-vehicsim-project", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
      if (request.method() !== "GET") return reply({ detail: "Fixture is read-only" }, 405);
      requests.push(path);
      if (path === "/auth/me") return reply({ id: 21, email: "engineer@example.test", full_name: "Kỹ sư kiểm thử", role: "ENGINEER" });
      if (path === "/vehicsim/context") {
        if (scenario === "no-project" || scenario === "available-project") return reply({ detail: missingProject }, 404);
        return reply({ project: { id: 4, name: "Project kiểm thử" }, workspace: { id: 9, name: "Workspace" }, vehicle: null, system: { id: 1, name: "AEB", baseline: null }, simulator: "carla-0.9.16-xosc16", versions: [], parameters: [], families: [], reviewer_projects: [], reviewer_can_decide: false });
      }
      if (path === "/vehicsim/reviewer/projects") return reply(scenario === "available-project" ? [{ id: 4, name: "Project kiểm thử", workspace_name: "Workspace", can_decide: false }] : []);
      if (path === "/vehicsim/families") return scenario === "no-project" ? reply({ detail: missingProject }, 404) : scenario === "load-error" ? reply({ detail: "Không tải được dữ liệu kiểm thử" }, 500) : reply([]);
      if (path === "/vehicsim/regression") return scenario === "no-project" ? reply({ detail: missingProject }, 404) : reply({ items: [], kpis: { total: 0, passed: 0, failed: 0, running: 0 } });
      if (path === "/vehicsim/recommendations") return scenario === "no-project" ? reply({ detail: missingProject }, 404) : reply([]);
      if (path === "/vehicsim/aeb/versions") return reply({ detail: missingProject }, 404);
      if (path === "/vehicsim/carla/status") return reply({ detail: "Không kết nối được CARLA kiểm thử" }, 503);
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      return reply({ detail: "Outside home fixture" }, 404);
    });
    const page = await context.newPage();
    page.setDefaultTimeout(15000);
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.goto(base);

    if (scenario === "no-project") {
      await page.getByText("Chưa có project trong workspace.").waitFor();
      assert.ok((await page.getByRole("alert").allInnerTexts()).every((message) => !message.trim()), "No error alert on the overview");
      assert.equal(await page.getByText(/Không tìm thấy: project trong workspace/).count(), 0);
      assert.ok(!requests.some((path) => ["/vehicsim/families", "/vehicsim/regression", "/vehicsim/recommendations"].includes(path)), "No project-specific requests without a project");
      assert.ok(await page.getByRole("link", { name: /workspace/i }).count() > 0);
      if (process.env.HOME_UI_SCREENSHOT) await page.screenshot({ path: process.env.HOME_UI_SCREENSHOT, fullPage: true });
      await page.setViewportSize({ width: 375, height: 800 });
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1));
      for (const path of ["/scenarios", "/aeb", "/aeb/versions", "/aeb/compare", "/validation/regression", "/analysis/failures"]) {
        await page.goto(`${base}${path}`);
        await page.locator("main").waitFor();
        await page.waitForTimeout(500);
        assert.equal(await page.getByText(missingProject, { exact: true }).count(), 0, `${path} hides the missing-project message`);
      }
      await page.goto(`${base}/analysis/carla`);
      await page.getByText("Không kết nối được CARLA kiểm thử").waitFor();
      assert.equal(await page.getByText(missingProject, { exact: true }).count(), 0, "CARLA page hides the missing-project message");
      assert.equal(await page.getByRole("option", { name: "Chưa có project trong workspace" }).count(), 1);
    } else if (scenario === "available-project") {
      await page.getByText(/Không tìm thấy: project trong workspace/).waitFor();
      assert.equal(await page.getByRole("button", { name: "Chọn lại project" }).count(), 1);
    } else if (scenario === "load-error") {
      await page.getByText("Không tải được dữ liệu kiểm thử").waitFor();
      assert.ok(requests.includes("/vehicsim/families"));
    } else {
      await page.getByText("Dự án chưa có cấu hình AEB làm bản cơ sở.").waitFor();
      assert.ok(["/vehicsim/families", "/vehicsim/regression", "/vehicsim/recommendations"].every((path) => requests.includes(path)));
    }
    assert.deepEqual(errors, []);
    await context.close();
  }
  console.log("Engineer overview missing-project and error cases passed.");
} finally {
  await browser.close();
}
