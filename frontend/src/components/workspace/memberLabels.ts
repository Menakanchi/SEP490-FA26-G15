import type { TaskPriority, TaskStatus } from "@/types/vehicsim";

type Tone = "neutral" | "info" | "warn" | "ok" | "danger";

/** Nhãn dùng chung cho trang thành viên và hồ sơ thành viên của workspace. */
export const MEMBER_ROLE_LABEL: Record<string, { label: string; tone: Tone }> = {
  ENGINEER: { label: "Kỹ sư", tone: "info" },
  REVIEWER: { label: "Người duyệt", tone: "warn" },
  MANAGER: { label: "Quản lý", tone: "ok" },
  EXPERIENCER: { label: "Người trải nghiệm", tone: "neutral" },
};

export const TASK_STATUS_LABEL: Record<TaskStatus, { label: string; tone: Tone }> = {
  TODO: { label: "Chưa làm", tone: "neutral" },
  IN_PROGRESS: { label: "Đang làm", tone: "info" },
  REVIEW: { label: "Chờ kiểm tra", tone: "warn" },
  DONE: { label: "Hoàn thành", tone: "ok" },
};

export const TASK_PRIORITY_LABEL: Record<TaskPriority, { label: string; tone: Tone }> = {
  LOW: { label: "Thấp", tone: "neutral" },
  MEDIUM: { label: "Trung bình", tone: "info" },
  HIGH: { label: "Cao", tone: "warn" },
  URGENT: { label: "Khẩn", tone: "danger" },
};

export const REPORT_STATUS_LABEL: Record<"SUBMITTED" | "APPROVED" | "REJECTED", string> = {
  SUBMITTED: "Chờ duyệt",
  APPROVED: "Đã duyệt",
  REJECTED: "Bị trả lại",
};

export const GENDER_LABEL: Record<string, string> = { MALE: "Nam", FEMALE: "Nữ", OTHER: "Khác" };

/** Ngày dạng yyyy-mm-dd (hạn task, không có giờ) → dd/mm/yyyy, không qua múi giờ. */
export function dueDateLabel(iso: string | null): string {
  if (!iso) return "—";
  const [y, m, d] = iso.split("-");
  return `${d}/${m}/${y}`;
}
