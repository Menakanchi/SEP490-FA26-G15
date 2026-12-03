"use client";

import React from "react";
import { Card, CardTitle, PillButton, cx } from "@/components/VehicSimUi";
import type { TaskPriority, WorkspaceMember, WorkspaceTask, WorkspaceTaskRequest } from "@/types/vehicsim";

/** Nhãn và màu độ ưu tiên, dùng chung cho form giao task, danh sách task và trang project. */
export const PRIORITY: Record<TaskPriority, { label: string; tone: "neutral" | "info" | "warn" | "danger" }> = {
  LOW: { label: "Thấp", tone: "neutral" },
  MEDIUM: { label: "Trung bình", tone: "info" },
  HIGH: { label: "Cao", tone: "warn" },
  URGENT: { label: "Khẩn", tone: "danger" },
};
export const PRIORITIES = Object.keys(PRIORITY) as TaskPriority[];

/** Ngày hôm nay theo giờ máy, dạng yyyy-MM-dd cho ô chọn ngày. */
export function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

export const EMPTY_TASK: WorkspaceTaskRequest = {
  title: "",
  description: null,
  priority: "MEDIUM",
  status: "TODO",
  progress_pct: 0,
  assignee_id: null,
  project_id: null,
  due_date: null,
};

export function taskToRequest(t: WorkspaceTask): WorkspaceTaskRequest {
  return {
    title: t.title,
    description: t.description,
    priority: t.priority,
    status: t.status,
    progress_pct: t.progress_pct,
    assignee_id: t.assignee?.id ?? null,
    project_id: t.project?.id ?? null,
    due_date: t.due_date,
  };
}

export const inputCls =
  "w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong disabled:bg-vehicsim-soft";

export function Field({ label, children, className }: { label: string; children: React.ReactNode; className?: string }) {
  return (
    <label className={cx("flex flex-col gap-1", className)}>
      <span className="text-[12px] font-semibold text-vehicsim-muted">{label}</span>
      {children}
    </label>
  );
}

export interface TaskFormProps {
  /** "new" = giao task mới; số = id task đang sửa. */
  editing: "new" | number;
  form: WorkspaceTaskRequest;
  onChange: <K extends keyof WorkspaceTaskRequest>(key: K, value: WorkspaceTaskRequest[K]) => void;
  members: WorkspaceMember[];
  /** Task đang sửa (để giữ người nhận đã rời workspace và khóa project khi đã có báo cáo). */
  editingTask?: WorkspaceTask;
  /** Project chọn được ở màn Task; bỏ qua khi có {@link fixedProject}. */
  projects?: { id: number; name: string; status: string }[];
  /**
   * Giao ngay trong project (ADR-083): không có ô chọn project, task gắn thẳng vào project này. Cha phải đặt {@code form.project_id}
   * bằng đúng id này. {@code projectMemberIds} dùng để ghi chú người nhận nào sẽ được thêm vào project.
   */
  fixedProject?: { id: number; name: string };
  projectMemberIds?: number[];
  busy: boolean;
  onSubmit: (e: React.FormEvent) => void;
  onCancel: () => void;
}

/** Form giao / sửa task của Manager (M6, M7), dùng ở màn Task của workspace và trong trang project. */
export function TaskForm({ editing, form, onChange, members, editingTask, projects = [], fixedProject, projectMemberIds, busy, onSubmit, onCancel }: TaskFormProps) {
  const set = onChange;
  // Người nhận đang chọn có thể đã rời workspace (task cũ đã DONE): vẫn giữ trong danh sách chọn để không mất giá trị.
  const assigneeOptions = members.filter((m) => m.is_active || m.user_id === form.assignee_id);
  const keepAssignee = editingTask?.assignee && !members.some((m) => m.user_id === editingTask.assignee?.id) ? editingTask.assignee : null;
  const projectOptions = projects.filter((p) => p.status === "ACTIVE" || p.id === form.project_id);
  const projectName = fixedProject?.name ?? projects.find((p) => p.id === form.project_id)?.name;
  const addsToProject = (userId: number) => !!fixedProject && !!projectMemberIds && !projectMemberIds.includes(userId);

  return (
    <Card className="p-5">
      <form onSubmit={onSubmit} className="flex flex-col gap-4">
        <CardTitle>{editing === "new" ? "Giao task mới" : `Sửa task #${editing}`}</CardTitle>
        {fixedProject && (
          <p className="rounded-lg bg-vehicsim-soft px-3 py-2 text-[12.5px] text-vehicsim-muted">
            Task này thuộc project <strong className="text-vehicsim-ink">{fixedProject.name}</strong>; không cần chọn project.
          </p>
        )}
        <Field label="Tên task *">
          <input
            value={form.title}
            onChange={(e) => set("title", e.target.value)}
            maxLength={255}
            required
            placeholder="VD: Chạy lại baseline họ PX2 trên CARLA"
            className={inputCls}
          />
        </Field>
        <Field label="Mô tả">
          <textarea
            value={form.description ?? ""}
            onChange={(e) => set("description", e.target.value)}
            maxLength={5000}
            rows={3}
            className={inputCls}
          />
        </Field>
        <div className="grid grid-cols-3 gap-4">
          <Field label="Người nhận">
            <select
              value={form.assignee_id ?? ""}
              onChange={(e) => set("assignee_id", e.target.value ? Number(e.target.value) : null)}
              className={inputCls}
            >
              <option value="">— Chưa giao —</option>
              {assigneeOptions.map((m) => (
                <option key={m.user_id} value={m.user_id}>
                  {m.full_name} ({m.role === "ENGINEER" ? "Kỹ sư" : "Người duyệt"}){addsToProject(m.user_id) ? " · sẽ được thêm vào project" : ""}
                </option>
              ))}
              {keepAssignee && <option value={keepAssignee.id}>{keepAssignee.full_name} (đã rời workspace)</option>}
            </select>
          </Field>
          {!fixedProject && (
            <Field label="Project">
              <select
                value={form.project_id ?? ""}
                onChange={(e) => set("project_id", e.target.value ? Number(e.target.value) : null)}
                disabled={!!editingTask && editingTask.report_count > 0}
                className={inputCls}
              >
                <option value="">— Không gắn project —</option>
                {projectOptions.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name}
                    {p.status !== "ACTIVE" ? " (đã lưu trữ)" : ""}
                  </option>
                ))}
              </select>
            </Field>
          )}
          <Field label="Hạn hoàn thành">
            <input
              type="date"
              value={form.due_date ?? ""}
              min={editing === "new" ? today() : undefined}
              onChange={(e) => set("due_date", e.target.value || null)}
              className={inputCls}
            />
          </Field>
          <Field label="Độ ưu tiên">
            <select value={form.priority} onChange={(e) => set("priority", e.target.value as TaskPriority)} className={inputCls}>
              {PRIORITIES.map((p) => (
                <option key={p} value={p}>
                  {PRIORITY[p].label}
                </option>
              ))}
            </select>
          </Field>
        </div>
        {!fixedProject && form.project_id !== null && form.assignee_id !== null && projectName && (
          <p className="text-[12px] text-vehicsim-faint">
            Người nhận sẽ được thêm vào thành viên project “{projectName}” nếu chưa thuộc project, và task hiện trong project đó.
          </p>
        )}
        {editingTask && editingTask.report_count > 0 && (
          <p className="text-[12px] text-vehicsim-faint">Task đã có báo cáo nên không đổi project được.</p>
        )}
        <div className="flex items-center gap-2">
          <PillButton type="submit" variant="dark" disabled={busy || !form.title.trim()}>
            {busy ? "Đang lưu…" : editing === "new" ? "Giao task" : "Lưu thay đổi"}
          </PillButton>
          <PillButton onClick={onCancel} disabled={busy}>
            Huỷ
          </PillButton>
        </div>
      </form>
    </Card>
  );
}
