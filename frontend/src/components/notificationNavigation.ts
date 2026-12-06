import type { NotificationItem } from "@/types/vehicsim";

/** Only account-request notifications have a new destination; other types retain their existing behavior. */
export function accountRequestNotificationHref(
  notification: Pick<NotificationItem, "reference_type" | "reference_id">,
  role: string | undefined,
): string | null {
  const id = notification.reference_id;
  if (notification.reference_type !== "ACCOUNT_REQUEST" || !Number.isSafeInteger(id) || id === null || id <= 0) return null;
  if (role === "ADMIN") return `/admin/users?tab=requests&request_id=${id}`;
  if (role === "MANAGER") return `/account-requests?request_id=${id}`;
  return null;
}

function positiveId(value: number | null | undefined): number | null {
  return typeof value === "number" && Number.isSafeInteger(value) && value > 0 ? value : null;
}

/** Thông báo về một project (thêm / gỡ thành viên, ADR-082) dẫn tới trang project trong workspace; thiếu workspace hoặc project thì không dẫn đi đâu. */
export function projectNotificationHref(
  notification: Pick<NotificationItem, "reference_type" | "reference_id" | "workspace_id">,
): string | null {
  const projectId = positiveId(notification.reference_id);
  const workspaceId = positiveId(notification.workspace_id);
  if (notification.reference_type !== "PROJECT" || projectId === null || workspaceId === null) return null;
  return `/workspace/${workspaceId}/projects/${projectId}`;
}

/** Đích bấm của một thông báo và nhãn gợi ý; null nếu loại này chưa có trang đích (chỉ đánh dấu đã đọc). */
export function notificationLink(
  notification: Pick<NotificationItem, "reference_type" | "reference_id" | "workspace_id">,
  role: string | undefined,
): { href: string; label: string } | null {
  const account = accountRequestNotificationHref(notification, role);
  if (account) return { href: account, label: "Xem yêu cầu" };
  const project = projectNotificationHref(notification);
  if (project) return { href: project, label: "Xem project" };
  return null;
}
