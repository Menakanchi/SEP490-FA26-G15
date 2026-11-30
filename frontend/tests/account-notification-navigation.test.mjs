import test from "node:test";
import assert from "node:assert/strict";
import { loadProduction } from "./helpers/load-production.mjs";

const { accountRequestNotificationHref } = await loadProduction("components/notificationNavigation.ts");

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
