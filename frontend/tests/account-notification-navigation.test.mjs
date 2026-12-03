import test from "node:test";
import assert from "node:assert/strict";
import { loadProduction } from "./helpers/load-production.mjs";

const { accountRequestNotificationHref, projectNotificationHref, notificationLink } = await loadProduction("components/notificationNavigation.ts");

test("notification account request goes to the recipient's ticket", () => {
  const notification = { reference_type: "ACCOUNT_REQUEST", reference_id: 42 };
  assert.equal(accountRequestNotificationHref(notification, "ADMIN"), "/admin/users?tab=requests&request_id=42");
  assert.equal(accountRequestNotificationHref(notification, "MANAGER"), "/account-requests?request_id=42");
  assert.equal(accountRequestNotificationHref(notification, "ENGINEER"), null);
});

test("other references and invalid IDs keep the existing notification behavior", () => {
  for (const id of [null, 0, -1, 1.5, Number.MAX_SAFE_INTEGER + 1]) {
    assert.equal(accountRequestNotificationHref({ reference_type: "ACCOUNT_REQUEST", reference_id: id }, "ADMIN"), null);
  }
  assert.equal(accountRequestNotificationHref({ reference_type: "TASK", reference_id: 42 }, "MANAGER"), null);
});

test("project notification goes to the project page inside its workspace", () => {
  const n = { reference_type: "PROJECT", reference_id: 9, workspace_id: 2 };
  assert.equal(projectNotificationHref(n), "/workspace/2/projects/9");
  assert.deepEqual(notificationLink(n, "ENGINEER"), { href: "/workspace/2/projects/9", label: "Xem project" });
  assert.deepEqual(notificationLink({ reference_type: "ACCOUNT_REQUEST", reference_id: 42, workspace_id: null }, "ADMIN"),
    { href: "/admin/users?tab=requests&request_id=42", label: "Xem yêu cầu" });
});

test("project notification without a valid workspace or project id does not navigate", () => {
  for (const bad of [null, 0, -3, 2.5]) {
    assert.equal(projectNotificationHref({ reference_type: "PROJECT", reference_id: bad, workspace_id: 2 }), null);
    assert.equal(projectNotificationHref({ reference_type: "PROJECT", reference_id: 9, workspace_id: bad }), null);
  }
  assert.equal(projectNotificationHref({ reference_type: "WORKSPACE", reference_id: 9, workspace_id: 2 }), null);
  assert.equal(notificationLink({ reference_type: "TASK", reference_id: 5, workspace_id: 2 }, "MANAGER"), null);
});
