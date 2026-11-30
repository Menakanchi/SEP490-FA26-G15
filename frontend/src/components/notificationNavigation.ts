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
