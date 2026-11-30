/** Browser fixture: file upload for both member roles and authenticated manager download. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.WORKSPACE_UI_URL || "http://localhost:3000";
const workspace = { id: 8, name: "Workspace thử", status: "ACTIVE" };
const project = { id: 3, name: "Project thử", status: "ACTIVE", workspace };
const report = { id: 5, project, task: null, submitted_by: { id: 101, full_name: "Kỹ sư" }, title: "Báo cáo thử", content: "Nội dung", status: "SUBMITTED", attachment_url: null, attachment: { file_name: "ket-qua.txt", size_bytes: 12 }, reviewed_by: null, review_note: null, created_date: "2026-12-01" };
const errors = [];
const uploads = [];
const downloads = [];
const browser = await chromium.launch(browserOptions());
try {
  async function makePage(role) {
    const context = await browser.newContext({ acceptDownloads: true });
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-only"));
    await context.route("**/api/v1/**", async (route) => {
      const request = route.request();
      const path = new URL(request.url()).pathname.replace("/api/v1", "");
      const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", headers: { "Access-Control-Allow-Origin": "*" }, body: JSON.stringify(body) });
      if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
      if (path === "/auth/me") return reply({ id: role === "MANAGER" ? 103 : 101, email: "fixture@example.invalid", full_name: role, role, is_active: true });
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (path === "/vehicsim/my-workspaces") return reply([]);
      if (path.startsWith("/avatars/")) return route.fulfill({ status: 404, headers: { "Access-Control-Allow-Origin": "*" } });
      if (path === "/vehicsim/projects") return reply({ items: [], total: 0, page: 1, page_size: 20 });
      if (path === "/vehicsim/context") return reply({ project: null, workspace: null, vehicle: null, system: null, versions: [], families: [], parameters: [], reviewer_projects: [], reviewer_can_decide: false });
      if (path === "/vehicsim/my/work") return reply({ tasks: [], reports: [], projects: [project] });
      if (path === "/vehicsim/workspaces/8") return reply({ workspace, projects: [project] });
      if (path === "/vehicsim/workspaces/8/tasks") return reply([]);
      if (path === "/vehicsim/workspaces/8/reports") return reply([report]);
      if (path === "/vehicsim/my/reports" && request.method() === "POST") {
        uploads.push({ role, body: request.postData(), type: request.headers()["content-type"], auth: request.headers().authorization });
        return reply(report);
      }
      if (path === "/vehicsim/reports/5/attachment") {
        downloads.push(request.headers().authorization);
        return route.fulfill({ status: 200, contentType: "application/octet-stream", headers: { "Access-Control-Allow-Origin": "*" }, body: "file-content" });
      }
      errors.push(`${request.method()} ${path}`);
      return reply({ detail: "Unhandled fixture" }, 404);
    });
    const page = await context.newPage();
    page.on("pageerror", error => errors.push(error.message));
    return page;
  }
  for (const role of ["ENGINEER", "REVIEWER"]) {
    const page = await makePage(role);
    await page.goto(`${base}/my-work`);
    await page.getByRole("button", { name: "Nộp báo cáo", exact: true }).first().click();
    await page.getByLabel("Project *").selectOption("3");
    await page.getByLabel("Tiêu đề *").fill("Báo cáo thử");
    await page.getByLabel("Nội dung *").fill("Nội dung thử");
    if (role === "ENGINEER") {
      await page.getByLabel(/Tệp đính kèm/).setInputFiles({ name: "rong.txt", mimeType: "text/plain", buffer: Buffer.alloc(0) });
      await page.getByRole("button", { name: "Nộp báo cáo", exact: true }).last().click();
      await page.getByText("Tệp phải có nội dung và không vượt quá 5 MiB.").waitFor();
      assert.equal(uploads.length, 0);
    }
    await page.getByLabel(/Tệp đính kèm/).setInputFiles({ name: "ket-qua.txt", mimeType: "text/plain", buffer: Buffer.from("file-content") });
    await page.getByRole("button", { name: "Nộp báo cáo", exact: true }).last().click();
    await page.getByText(/Đã nộp báo cáo/).waitFor();
    await page.context().close();
  }
  const workspacePage = await makePage("ENGINEER");
  await workspacePage.goto(`${base}/workspace/8/reports`);
  await workspacePage.getByRole("button", { name: "+ Nộp báo cáo" }).click();
  const dialog = workspacePage.getByRole("dialog", { name: "Nộp báo cáo công việc" });
  await dialog.getByLabel("Tiêu đề báo cáo *").fill("Báo cáo thử");
  await dialog.getByLabel("Project *").selectOption("3");
  await dialog.getByLabel("Nội dung báo cáo *").fill("Nội dung thử");
  await dialog.getByLabel(/Tệp đính kèm/).setInputFiles({ name: "ket-qua.txt", mimeType: "text/plain", buffer: Buffer.from("file-content") });
  await dialog.getByRole("button", { name: "Nộp báo cáo", exact: true }).click();
  await workspacePage.getByText(/Đã nộp báo cáo/).waitFor();
  await workspacePage.context().close();
  assert.equal(uploads.length, 3);
  for (const upload of uploads) {
    assert.match(upload.type, /^multipart\/form-data; boundary=/);
    assert.match(upload.body, /name="file"; filename="ket-qua.txt"/);
    assert.match(upload.body, /file-content/);
    assert.equal(upload.auth, "Bearer fixture-only");
  }
  const page = await makePage("MANAGER");
  await page.goto(`${base}/workspace/8/reports`);
  await page.getByRole("button", { name: /Báo cáo thử/ }).click();
  const downloaded = page.waitForEvent("download");
  await page.getByRole("button", { name: "Tải tệp: ket-qua.txt" }).click();
  assert.equal((await downloaded).suggestedFilename(), "ket-qua.txt");
  assert.deepEqual(downloads, ["Bearer fixture-only"]);
  assert.deepEqual(errors, []);
  console.log("Report attachment browser fixture passed for Engineer, Reviewer, Manager.");
} finally {
  await browser.close();
}
