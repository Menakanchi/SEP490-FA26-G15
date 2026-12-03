/** Browser-only fixture: mọi request API bị chặn và giả lập; không đổi dữ liệu thật. Cần server frontend ở http://localhost:3000. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = "http://localhost:3000";
const browser = await chromium.launch(browserOptions());
const candidatesAll = [
  { user_id: 8, full_name: "Kỹ sư Một", email: "engineer1@example.invalid", role: "ENGINEER" },
  { user_id: 9, full_name: "Người duyệt Hai", email: "reviewer2@example.invalid", role: "REVIEWER" },
];
try {
  for (const width of [320, 1440]) {
    let role = "MANAGER";
    let members = [];
    let workspaceMembers = 2;
    const writes = [];
    const memberCalls = [];
    const roster = () => ({
      members: members.map((m) => ({ ...m, joined_at: "2026-12-03T08:00:00", added_by_name: "Quản lý" })),
      candidates: candidatesAll.filter((c) => !members.some((m) => m.user_id === c.user_id)),
    });
    const context = await browser.newContext({ viewport: { width, height: 844 } });
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-only"));
    await context.route("**/*", async (route) => {
      const req = route.request(), url = new URL(req.url());
      if (!url.pathname.startsWith("/api/v1/")) return url.origin === base ? route.continue() : route.abort();
      const path = url.pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,PATCH,DELETE,OPTIONS" };
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      const reply = (body, status = 200) => route.fulfill({ status, headers, json: body });
      const vehicle = { id: 1, name: "Xe demo", is_default: true };
      if (path === "/auth/me") return reply({ id: role === "MANAGER" ? 7 : 8, email: "fixture@example.invalid", full_name: "Demo", role, is_active: true });
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (path === "/vehicsim/my-workspaces") return reply([]);
      if (path === "/vehicsim/context") return reply({ project: { id: 10, name: "Project demo" }, workspace: { id: 1, name: "Demo" }, vehicle, system: { id: 1, baseline: null }, versions: [], families: [], parameters: [], reviewer_projects: [], project_writable: true });
      if (path === "/vehicsim/workspaces/1") {
        return reply({
          workspace: { id: 1, name: "Demo", status: "ACTIVE", manager: { id: 7, full_name: "Quản lý", email: "manager@example.invalid" }, member_count: workspaceMembers, project_count: 1 },
          // member_count của project chỉ đếm người được phân công, không đổi theo số thành viên workspace.
          projects: [{ id: 10, name: "Project demo", status: "ACTIVE", owner: { id: 7, full_name: "Quản lý", email: "manager@example.invalid" }, member_count: members.length, created_date: "2026-12-01T00:00:00" }],
        });
      }
      if (path === "/vehicsim/workspaces/1/members") return reply([]);
      if (path === "/vehicsim/workspaces/1/projects/10" && req.method() === "GET") {
        return reply({ id: 10, name: "Project demo", status: "ACTIVE", description: "Mô tả project", vehicle_id: 1, vehicle_name: "Xe demo", baseline_label: "v1.0", family_count: 2, run_count: 0, regression_count: 0, created_date: "2026-12-01T00:00:00", updated_at: "2026-12-02T00:00:00" });
      }
      if (path === "/vehicsim/workspaces/1/projects/vehicle-options") return reply([vehicle]);
      if (path === "/vehicsim/workspaces/1/projects/10/members") {
        memberCalls.push(req.method());
        if (req.method() === "GET") return reply(roster());
        if (req.method() === "POST") {
          const ids = req.postDataJSON().user_ids;
          writes.push({ method: "POST", ids });
          for (const id of ids) if (!members.some((m) => m.user_id === id)) {
            const c = candidatesAll.find((x) => x.user_id === id);
            members.push({ user_id: c.user_id, full_name: c.full_name, email: c.email, role: c.role });
          }
          return reply(roster());
        }
      }
      const del = path.match(/^\/vehicsim\/workspaces\/1\/projects\/10\/members\/(\d+)$/);
      if (del && req.method() === "DELETE") {
        writes.push({ method: "DELETE", id: Number(del[1]) });
        members = members.filter((m) => m.user_id !== Number(del[1]));
        return reply(roster());
      }
      return reply([], req.method() === "GET" ? 200 : 405);
    });
    const page = await context.newPage(), errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    page.on("dialog", (dialog) => dialog.accept());
    const projectCount = async () => {
      const row = page.getByRole("region", { name: "Bảng project trong workspace" }).locator("div.flex.min-h-\\[52px\\]").filter({ hasText: "Project demo" });
      return (await row.locator("span").nth(3).innerText()).trim();
    };

    // Danh sách: nhãn cột, số thành viên project = 0 và có nút Chi tiết / Sửa / Xóa.
    await page.goto(base + "/workspace/1");
    await page.getByRole("link", { name: "Xem chi tiết project Project demo" }).waitFor();
    await page.getByRole("button", { name: "Sửa project Project demo" }).waitFor();
    await page.getByRole("button", { name: "Xóa project Project demo" }).waitFor();
    assert.equal(await page.getByText("Thành viên workspace", { exact: true }).count(), 0, "cột không còn mang nhãn 'Thành viên workspace'");
    assert.equal(await projectCount(), "0");

    // Thêm người vào workspace không làm đổi số thành viên project.
    workspaceMembers = 5;
    await page.reload();
    await page.getByRole("link", { name: "Xem chi tiết project Project demo" }).waitFor();
    assert.equal(await projectCount(), "0", "thêm người vào workspace không đổi số thành viên project");

    // Chi tiết → chọn thành viên từ workspace → thêm.
    await page.getByRole("link", { name: "Xem chi tiết project Project demo" }).click();
    await page.waitForURL("**/workspace/1/projects/10");
    await page.getByRole("heading", { name: "Project demo", level: 2 }).waitFor();
    await page.getByText("Chưa có thành viên nào trong project").waitFor();
    await page.getByRole("button", { name: "+ Thêm thành viên" }).click();
    const picker = page.getByRole("region", { name: "Chọn thành viên workspace" });
    assert.equal(await picker.getByRole("checkbox").count(), 2);
    assert.ok(await page.getByRole("button", { name: "Thêm người đã chọn" }).isDisabled(), "chưa chọn ai thì nút thêm bị khóa");
    await picker.getByRole("checkbox", { name: "Chọn Kỹ sư Một" }).check();
    await picker.getByRole("checkbox", { name: "Chọn Người duyệt Hai" }).check();
    await page.getByRole("button", { name: "Thêm 2 người đã chọn" }).click();
    await page.getByText("Đã thêm 2 thành viên vào project.").waitFor();
    assert.deepEqual(writes[0], { method: "POST", ids: [8, 9] });
    const table = page.getByRole("region", { name: "Bảng thành viên project" });
    assert.equal(await table.locator("div.flex.min-h-\\[52px\\]").count(), 2);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1), "trang chi tiết tràn ngang");

    // Danh sách phản ánh 2 thành viên; workspace vẫn 5.
    await page.goto(base + "/workspace/1");
    await page.getByRole("link", { name: "Xem chi tiết project Project demo" }).waitFor();
    assert.equal(await projectCount(), "2");

    // Gỡ một người.
    await page.goto(base + "/workspace/1/projects/10");
    await page.getByRole("button", { name: "Gỡ Kỹ sư Một khỏi project" }).click();
    await page.getByText("Đã gỡ Kỹ sư Một khỏi project.").waitFor();
    assert.deepEqual(writes[1], { method: "DELETE", id: 8 });
    assert.equal(await table.locator("div.flex.min-h-\\[52px\\]").count(), 1);

    // Không phải Manager: không thấy nút quản lý, trang chi tiết không gọi API thành viên.
    role = "ENGINEER";
    memberCalls.length = 0;
    await page.goto(base + "/workspace/1");
    await page.getByText("Project demo", { exact: true }).filter({ visible: true }).first().waitFor();
    assert.equal(await page.getByRole("link", { name: /^Xem chi tiết project/ }).count(), 0);
    assert.equal(await page.getByRole("button", { name: /^(Sửa|Xóa) project/ }).count(), 0);
    await page.goto(base + "/workspace/1/projects/10");
    await page.getByText("Không có quyền xem", { exact: true }).waitFor();
    assert.deepEqual(memberCalls, [], "Kỹ sư không được gọi API thành viên project");
    assert.deepEqual(errors, []);
    await page.screenshot();
    await context.close();
    console.log(`PASS ${width}px: danh sách, chi tiết, thêm / gỡ thành viên project; Kỹ sư bị chặn`);
  }
} finally { await browser.close(); }
