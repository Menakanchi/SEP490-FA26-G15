"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import { useParams } from "next/navigation";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Modal } from "@/components/project/ProjectUi";
import { Card, CardTitle, EmptyState, ErrorNote, FilterSelect, Pagination, PillButton, StatCard, Tag, cx, TableScroll } from "@/components/VehicSimUi";
import { WORKSPACE_ROLES, WORKSPACE_MANAGER_ROLES } from "@/components/workspaceAccess";
import { useAuth } from "@/context/AuthContext";
import { vehicsimApi } from "@/services/vehicsim";
import type {
  TaskPriority,
  MemberTaskStatus,
  TaskStatus,
  WorkspaceDetail,
  WorkspaceMember,
  WorkspaceTask,
  WorkspaceTaskRequest,
} from "@/types/vehicsim";

const STATUS: Record<TaskStatus, { label: string; tone: "neutral" | "info" | "warn" | "ok" }> = {
  TODO: { label: "Chưa làm", tone: "neutral" },
  IN_PROGRESS: { label: "Đang làm", tone: "info" },
  REVIEW: { label: "Chờ kiểm tra", tone: "warn" },
  DONE: { label: "Hoàn thành", tone: "ok" },
};
const PRIORITY: Record<TaskPriority, { label: string; tone: "neutral" | "info" | "warn" | "danger" }> = {
  LOW: { label: "Thấp", tone: "neutral" },
  MEDIUM: { label: "Trung bình", tone: "info" },
  HIGH: { label: "Cao", tone: "warn" },
  URGENT: { label: "Khẩn", tone: "danger" },
};
const STATUSES = Object.keys(STATUS) as TaskStatus[];
/** Người được giao tự đặt các trạng thái này; DONE do Manager xác nhận. */
const MEMBER_STATUSES = STATUSES.filter((s): s is MemberTaskStatus => s !== "DONE");
const PRIORITIES = Object.keys(PRIORITY) as TaskPriority[];

/** Ngày hôm nay theo giờ máy, dạng yyyy-MM-dd cho ô chọn ngày. */
function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

/** "2026-10-30" → "30/10/2026" (cột DATE, không đổi múi giờ). */
function dateLabel(iso: string | null): string {
  if (!iso) return "—";
  const [y, m, d] = iso.split("-");
  return `${d}/${m}/${y}`;
}

const EMPTY: WorkspaceTaskRequest = {
  title: "",
  description: null,
  priority: "MEDIUM",
  status: "TODO",
  progress_pct: 0,
  assignee_id: null,
  project_id: null,
  due_date: null,
};

function toRequest(t: WorkspaceTask): WorkspaceTaskRequest {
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

const inputCls =
  "w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong disabled:bg-vehicsim-soft";

function Field({ label, children, className }: { label: string; children: React.ReactNode; className?: string }) {
  return (
    <label className={cx("flex flex-col gap-1", className)}>
      <span className="text-[12px] font-semibold text-vehicsim-muted">{label}</span>
      {children}
    </label>
  );
}

/** M6 — giao task; M7 — theo dõi và sửa task trong workspace. */
export default function WorkspaceTasksPage() {
  const { workspaceId } = useParams<{ workspaceId: string }>();
  const id = Number(workspaceId);
  const { user } = useAuth();
  const userId = user?.id;
  const allowed = WORKSPACE_ROLES.includes(user?.roleCode ?? "");
  const isManagerOrAdmin = WORKSPACE_MANAGER_ROLES.includes(user?.roleCode ?? "");

  const [onlyMine, setOnlyMine] = useState(false);
  const [statusModalTask, setStatusModalTask] = useState<WorkspaceTask | null>(null);
  // Tiêu đề hoặc nút chi tiết mở thông tin task cho người có quyền xem.
  const [viewTask, setViewTask] = useState<WorkspaceTask | null>(null);
  const [modalStatus, setModalStatus] = useState<TaskStatus>("IN_PROGRESS");
  const [modalProgress, setModalProgress] = useState<number>(0);
  const [modalSaving, setModalSaving] = useState(false);

  const [detail, setDetail] = useState<WorkspaceDetail | null>(null);
  const [members, setMembers] = useState<WorkspaceMember[]>([]);
  const [tasks, setTasks] = useState<WorkspaceTask[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [status, setStatus] = useState<TaskStatus | "">("");
  const [assignee, setAssignee] = useState<string>("");

  // null = đóng form; "new" = giao task mới; số = id task đang sửa.
  const [editing, setEditing] = useState<"new" | number | null>(null);
  /** Quản lý / Admin: tab "Quản lý task" (danh sách, lọc, sửa) và "Giao task" (form tạo mới); thành viên chỉ có danh sách. */
  const [tab, setTab] = useState<"manage" | "assign">("manage");
  const [form, setForm] = useState<WorkspaceTaskRequest>(EMPTY);

  const loadTasks = useCallback(async () => {
    try {
      setTasks(await vehicsimApi.workspaceTasks(id));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không tải được danh sách task");
    }
  }, [id]);

  useEffect(() => {
    if (!allowed) return;
    Promise.all([vehicsimApi.workspace(id), vehicsimApi.workspaceMembers(id)])
      .then(([d, m]) => {
        setDetail(d);
        setMembers(m);
      })
      .catch((err) => setError(err instanceof Error ? err.message : "Không tải được workspace"));
    // eslint-disable-next-line react-hooks/set-state-in-effect -- tải danh sách task khi mở trang
    void loadTasks();
  }, [allowed, id, loadTasks]);

  const ws = detail?.workspace;
  const active = ws?.status === "ACTIVE";
  const visible = useMemo(
    () =>
      (tasks ?? []).filter(
        (t) =>
          (!status || t.status === status) &&
          (!onlyMine || (t.assignee != null && userId != null && String(t.assignee.id) === String(userId))) &&
          (!assignee || (assignee === "0" ? t.assignee === null : String(t.assignee?.id) === assignee)),
      ),
    [tasks, status, assignee, onlyMine, userId],
  );
  const [page, setPage] = useState(1);
  const PAGE_SIZE = 8;
  const totalPages = Math.max(1, Math.ceil(visible.length / PAGE_SIZE));
  const pagedTasks = visible.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);
  const open = (tasks ?? []).filter((t) => t.status !== "DONE");
  const editingTask = typeof editing === "number" ? (tasks ?? []).find((t) => t.id === editing) : undefined;

  const startNew = () => {
    setForm(EMPTY);
    setEditing("new");
    setTab("assign");
    setNotice(null);
    setError(null);
  };
  const startEdit = (t: WorkspaceTask) => {
    if (t.status === "DONE") return;
    setForm(toRequest(t));
    setEditing(t.id);
    setTab("manage");
    setNotice(null);
    setError(null);
  };
  const set = <K extends keyof WorkspaceTaskRequest>(key: K, value: WorkspaceTaskRequest[K]) => setForm((f) => ({ ...f, [key]: value }));

  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const body = { ...form, title: form.title.trim(), description: form.description?.trim() || null };
      if (editing === "new") {
        const t = await vehicsimApi.createWorkspaceTask(id, body);
        setNotice(`Đã giao task “${t.title}”${t.assignee ? ` cho ${t.assignee.full_name}` : " (chưa giao ai)"}.`);
      } else if (typeof editing === "number") {
        const t = await vehicsimApi.updateWorkspaceTask(id, editing, body);
        setNotice(`Đã cập nhật task “${t.title}”.`);
      }
      setEditing(null);
      setTab("manage");
      await loadTasks();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không lưu được task");
    } finally {
      setBusy(false);
    }
  };

  const quickStatus = async (t: WorkspaceTask, next: TaskStatus) => {
    if (t.status === "DONE" || t.status === next) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const nextProgress = next === "DONE" ? 100 : t.progress_pct;
      if (isManagerOrAdmin) {
        const body = { ...toRequest(t), status: next, progress_pct: nextProgress };
        await vehicsimApi.updateWorkspaceTask(id, t.id, body);
      } else {
        await vehicsimApi.updateMyTaskProgress(t.id, next as MemberTaskStatus, nextProgress);
      }
      setNotice(`Đã đổi trạng thái task #${t.id} thành “${STATUS[next].label}”.`);
      await loadTasks();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không đổi được trạng thái");
    } finally {
      setBusy(false);
    }
  };

  const handleOpenStatusModal = (t: WorkspaceTask) => {
    if (t.status === "DONE") return;
    setStatusModalTask(t);
    setModalStatus(t.status);
    setModalProgress(t.progress_pct);
  };

  const saveProgressModal = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!statusModalTask) return;
    setModalSaving(true);
    setError(null);
    try {
      const p = modalStatus === "DONE" ? 100 : modalProgress;
      if (isManagerOrAdmin) {
        await vehicsimApi.updateWorkspaceTask(id, statusModalTask.id, {
          ...toRequest(statusModalTask),
          status: modalStatus,
          progress_pct: p,
        });
      } else {
        await vehicsimApi.updateMyTaskProgress(statusModalTask.id, modalStatus as MemberTaskStatus, p);
      }
      setNotice(`Đã cập nhật tiến độ task #${statusModalTask.id} (${p}%, ${STATUS[modalStatus].label}).`);
      setStatusModalTask(null);
      await loadTasks();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không cập nhật được tiến độ");
    } finally {
      setModalSaving(false);
    }
  };

  const remove = async (t: WorkspaceTask) => {
    if (!window.confirm(`Xoá task “${t.title}”?`)) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await vehicsimApi.deleteWorkspaceTask(id, t.id);
      setNotice(`Đã xoá task “${t.title}”.`);
      if (editing === t.id) setEditing(null);
      await loadTasks();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không xoá được task");
    } finally {
      setBusy(false);
    }
  };

  // Người nhận đang chọn có thể đã rời workspace (task cũ đã DONE): vẫn giữ trong danh sách chọn để không mất giá trị.
  const assigneeOptions = members.filter((m) => m.is_active || m.user_id === form.assignee_id);
  const keepAssignee = editingTask?.assignee && !members.some((m) => m.user_id === editingTask.assignee?.id) ? editingTask.assignee : null;
  const projectOptions = (detail?.projects ?? []).filter((p) => p.status === "ACTIVE" || p.id === form.project_id);

  return (
    <VehicSimPage
      crumbs={[
        { label: "Workspace", href: "/workspace" },
        { label: ws?.name ?? "…", href: `/workspace/${id}` },
        { label: "Task" },
      ]}
      title="Task"
      badges={ws && !active && <Tag tone="neutral">Workspace đã lưu trữ — chỉ xem</Tag>}
      actions={undefined}
    >
      {!allowed ? (
        <EmptyState title="Chỉ Quản lý, Kỹ sư và Người duyệt trong workspace được vào màn này. Quản trị viên sử dụng mục Quản trị → Workspace." />
      ) : (
        <>
          <ErrorNote message={error} />
          {!tasks && !error && <p role="status" className="text-sm text-vehicsim-muted">Đang tải danh sách task…</p>}
          {notice && (
            <div role="status" className="rounded-[16px] border border-solid border-vehicsim-ok/30 bg-vehicsim-ok-bg px-4 py-3 text-[13px] text-vehicsim-ok">
              {notice}
            </div>
          )}

          {isManagerOrAdmin && active && (
            <div role="tablist" aria-label="Task của workspace" className="flex gap-1 border-b border-vehicsim-line">
              {([["manage", "Quản lý task"], ["assign", "Giao task"]] as const).map(([key, label]) => (
                <button
                  key={key}
                  type="button"
                  role="tab"
                  aria-selected={tab === key}
                  onClick={() => {
                    if (key === tab) return;
                    if (key === "assign") startNew();
                    else { setEditing(null); setTab("manage"); }
                  }}
                  className={cx(
                    "-mb-px border-b-2 px-4 py-2.5 text-[14px] font-bold transition-colors",
                    tab === key ? "border-vehicsim-primary text-vehicsim-primary" : "border-transparent text-vehicsim-muted hover:text-vehicsim-ink",
                  )}
                >
                  {label}
                </button>
              ))}
            </div>
          )}

          {tab === "manage" && <div className="grid w-full grid-cols-2 gap-3 xl:grid-cols-5">
            <StatCard label="Đang mở" value={tasks ? open.length : "…"} note="chưa hoàn thành" />
            <StatCard
              label="Quá hạn"
              value={tasks ? open.filter((t) => t.overdue).length : "…"}
              tone="danger"
              valueClass={open.some((t) => t.overdue) ? "text-vehicsim-danger" : undefined}
              note="cần xử lý"
            />
            <StatCard label="Chờ kiểm tra" value={tasks ? open.filter((t) => t.status === "REVIEW").length : "…"} tone="warn" />
            <StatCard label="Chưa giao ai" value={tasks ? open.filter((t) => !t.assignee).length : "…"} tone="info" />
            <StatCard label="Hoàn thành" value={tasks ? tasks.length - open.length : "…"} tone="ok" />
          </div>}

          {editing !== null && (
            <Card className="p-5">
              <form onSubmit={save} className="flex flex-col gap-4">
                <CardTitle>{editing === "new" ? "Giao task mới" : `Sửa task #${editing}`}</CardTitle>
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
                          {m.full_name} ({m.role === "ENGINEER" ? "Kỹ sư" : "Người duyệt"})
                        </option>
                      ))}
                      {keepAssignee && <option value={keepAssignee.id}>{keepAssignee.full_name} (đã rời workspace)</option>}
                    </select>
                  </Field>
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
                {editingTask && editingTask.report_count > 0 && (
                  <p className="text-[12px] text-vehicsim-faint">Task đã có báo cáo nên không đổi project được.</p>
                )}
                <div className="flex items-center gap-2">
                  <PillButton type="submit" variant="dark" disabled={busy || !form.title.trim()}>
                    {busy ? "Đang lưu…" : editing === "new" ? "Giao task" : "Lưu thay đổi"}
                  </PillButton>
                  <PillButton onClick={() => { setEditing(null); setTab("manage"); }} disabled={busy}>
                    Huỷ
                  </PillButton>
                </div>
              </form>
            </Card>
          )}

          {tab === "manage" && <>
          <section className="overflow-hidden rounded-xl border border-solid border-vehicsim-line bg-vehicsim-surface">
            <div className="flex flex-wrap items-center gap-2 px-5 py-4">
              <span className="mr-2 whitespace-nowrap text-[15px] font-bold text-vehicsim-ink">{tasks ? `${visible.length} task` : "…"}</span>
              <div className="w-full sm:w-[220px]"><FilterSelect<TaskStatus>
                label="Trạng thái"
                value={status}
                options={STATUSES.map((s) => ({ value: s, label: STATUS[s].label }))}
                onChange={(s) => { setStatus(s); setPage(1); }}
              /></div>
              <div className="w-full sm:w-[220px]"><FilterSelect<string>
                label="Người nhận"
                value={assignee}
                options={[{ value: "0", label: "Chưa giao" }, ...members.map((m) => ({ value: String(m.user_id), label: m.full_name }))]}
                onChange={(a) => { setAssignee(a); setPage(1); }}
              /></div>
              {!isManagerOrAdmin && <button
                type="button"
                aria-pressed={onlyMine}
                onClick={() => { setOnlyMine((v) => !v); setPage(1); }}
                className={cx(
                  "min-h-10 rounded-full px-3 py-[5px] text-[12px] font-semibold border border-solid transition-colors",
                  onlyMine
                    ? "bg-vehicsim-primary text-white border-vehicsim-primary"
                    : "bg-vehicsim-surface text-vehicsim-ink border-vehicsim-line hover:bg-vehicsim-soft"
                )}
              >
                {onlyMine ? "✓ Task của tôi" : "Task của tôi"}
              </button>}
            </div>
            {tasks && visible.length === 0 && (
              <EmptyState title={tasks.length ? "Không có task nào khớp bộ lọc" : "Chưa có task"}>
                {active && !tasks.length ? (isManagerOrAdmin ? "Mở tab “Giao task” để giao việc đầu tiên cho thành viên." : "Chưa có task nào được giao cho bạn.") : undefined}
              </EmptyState>
            )}
            {visible.length > 0 && (
              <TableScroll label="Bảng nhiệm vụ" minWidth={1260}>
                <div className="flex h-11 items-center border-y border-solid border-slate-700 bg-slate-800 px-5 text-[12.5px] font-black uppercase tracking-wider text-white">
                  <span className="w-[45px] shrink-0 pr-2 text-center font-bold">STT</span>
                  <span className="w-[265px] shrink-0 pr-4">Task</span>
                  <span className="w-[160px] shrink-0 pr-3">Người nhận</span>
                  <span className="w-[95px] shrink-0">Ưu tiên</span>
                  <span className="w-[145px] shrink-0 pr-3">Trạng thái</span>
                  <span className="w-[125px] shrink-0 pr-3">Tiến độ</span>
                  <span className="w-[95px] shrink-0">Hạn</span>
                  <span className="w-[180px] shrink-0 text-right">Thao tác</span>
                </div>
                {pagedTasks.map((t, idx) => (
                  <div
                    key={t.id}
                    className={cx(
                      "flex min-h-[64px] items-center border-b border-solid border-vehicsim-line px-5 py-2 last:border-b-0",
                      editing === t.id && "bg-vehicsim-row",
                    )}
                  >
                    <span className="w-[45px] shrink-0 pr-2 text-center text-[12px] font-bold text-vehicsim-faint tabular-nums">
                      {(page - 1) * PAGE_SIZE + idx + 1}
                    </span>
                    <span className="flex w-[265px] shrink-0 flex-col gap-[2px] pr-4">
                      <button type="button" onClick={() => setViewTask(t)} aria-label={`Xem chi tiết task ${t.title}`} className={cx("truncate text-left text-[13px] font-bold underline-offset-4 hover:underline", t.status === "DONE" ? "text-vehicsim-faint" : "text-vehicsim-decision")}>
                        {t.title}
                      </button>
                      <span className="truncate text-[12px] text-vehicsim-faint">
                        {t.project ? `${t.project.name} · ` : ""}
                        {t.description || "Không có mô tả"}
                        {t.report_count ? ` · ${t.report_count} báo cáo` : ""}
                      </span>
                    </span>
                    <span className="w-[160px] shrink-0 truncate pr-3 text-[13px] text-vehicsim-muted">
                      {t.assignee?.full_name ?? <span className="italic text-vehicsim-faint">Chưa giao</span>}
                    </span>
                    <span className="w-[95px] shrink-0">
                      <Tag tone={PRIORITY[t.priority].tone}>{PRIORITY[t.priority].label}</Tag>
                    </span>
                    <span className="w-[145px] shrink-0 pr-3">
                      {active && t.status !== "DONE" ? (
                        <select
                          aria-label={`Trạng thái của ${t.title}`}
                          value={t.status}
                          disabled={busy}
                          onClick={(e) => e.stopPropagation()}
                          onKeyDown={(e) => e.stopPropagation()}
                          onChange={(e) => quickStatus(t, e.target.value as TaskStatus)}
                          className="w-full cursor-pointer rounded-full border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-[5px] text-[12px] font-semibold text-vehicsim-ink disabled:opacity-50"
                        >
                          {(isManagerOrAdmin ? STATUSES : MEMBER_STATUSES).map((s) => (
                            <option key={s} value={s}>
                              {STATUS[s].label}
                            </option>
                          ))}
                        </select>
                      ) : (
                        <Tag tone={STATUS[t.status].tone}>{STATUS[t.status].label}</Tag>
                      )}
                    </span>
                    <span className="flex w-[125px] shrink-0 items-center gap-2 pr-3">
                      <span className="h-[6px] flex-1 overflow-hidden rounded-full bg-vehicsim-line">
                        <span
                          className={cx("block h-full rounded-full", t.status === "DONE" ? "bg-vehicsim-ok" : "bg-vehicsim-primary")}
                          style={{ width: `${t.progress_pct}%` }}
                        />
                      </span>
                      <span className="w-[34px] text-right text-[12px] font-semibold text-vehicsim-ink">{t.progress_pct}%</span>
                    </span>
                    <span className={cx("w-[95px] shrink-0 text-[13px]", t.overdue ? "font-semibold text-vehicsim-danger" : "text-vehicsim-faint")}>
                      {dateLabel(t.due_date)}
                      {t.overdue && <span className="block text-[11px]">quá hạn</span>}
                    </span>
                    <span className="flex w-[180px] shrink-0 justify-end gap-1">
                      <button type="button" onClick={() => setViewTask(t)} aria-label={`Chi tiết task ${t.title}`}
                        className="rounded-full border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-[6px] text-[12px] font-semibold text-vehicsim-ink hover:bg-vehicsim-soft">
                        Chi tiết
                      </button>
                      {active && (
                        isManagerOrAdmin ? (
                          <>
                            <button
                              type="button"
                              disabled={busy || t.status === "DONE"}
                              onClick={() => startEdit(t)}
                              className="rounded-full border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-[6px] text-[12px] font-semibold text-vehicsim-ink hover:bg-vehicsim-soft disabled:opacity-40"
                            >
                              Sửa
                            </button>
                            <button
                              type="button"
                              disabled={busy || t.report_count > 0}
                              title={t.report_count > 0 ? "Task đã có báo cáo, không xoá được" : undefined}
                              onClick={() => remove(t)}
                              className="rounded-full border border-vehicsim-danger/40 bg-vehicsim-surface px-3 py-[6px] text-[12px] font-semibold text-vehicsim-danger hover:bg-vehicsim-danger-bg disabled:cursor-not-allowed disabled:opacity-40"
                            >
                              Xoá
                            </button>
                          </>
                        ) : t.assignee != null && userId != null && String(t.assignee.id) === String(userId) ? (
                          <button
                            type="button"
                            disabled={busy || t.status === "DONE"}
                            onClick={() => handleOpenStatusModal(t)}
                            className="rounded-full border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-[6px] text-[12px] font-semibold text-vehicsim-ink hover:bg-vehicsim-soft disabled:opacity-40"
                          >
                            Tiến độ
                          </button>
                        ) : null
                      )}
                    </span>
                  </div>
                ))}
              </TableScroll>
            )}
            {totalPages > 1 && (
              <div className="flex flex-wrap items-center justify-between gap-3 border-t border-solid border-vehicsim-line px-5 py-3.5">
                <span className="text-[12px] font-medium text-vehicsim-muted">
                  Hiển thị {(page - 1) * PAGE_SIZE + 1}–{Math.min(page * PAGE_SIZE, visible.length)} trên {visible.length} nhiệm vụ
                </span>
                <Pagination page={page} pages={totalPages} onPage={setPage} />
              </div>
            )}
          </section>
          <p className="text-[12px] text-vehicsim-faint">
            Kỹ sư và người được giao có thể chọn trạng thái và cập nhật tiến độ task của mình.
          </p>
          </>}

          {viewTask && (
            <Modal title={`Task #${viewTask.id}`} onClose={() => setViewTask(null)} busy={busy}>
              <div className="flex flex-col gap-4">
                <div className="flex flex-col gap-1">
                  <strong className="text-[16px] text-vehicsim-ink">{viewTask.title}</strong>
                  <p className="whitespace-pre-line text-[13px] leading-[1.6] text-vehicsim-muted">{viewTask.description || "Không có mô tả"}</p>
                </div>
                <dl className="grid grid-cols-2 gap-x-6 gap-y-3 rounded-xl border border-solid border-vehicsim-line bg-vehicsim-soft p-4 text-[13px]">
                  {([
                    ["Người nhận", viewTask.assignee?.full_name ?? "Chưa giao"],
                    ["Project", viewTask.project?.name ?? "—"],
                    ["Ưu tiên", PRIORITY[viewTask.priority].label],
                    ["Trạng thái", STATUS[viewTask.status].label],
                    ["Tiến độ", `${viewTask.progress_pct}%`],
                    ["Hạn", `${dateLabel(viewTask.due_date)}${viewTask.overdue ? " (quá hạn)" : ""}`],
                    ["Người giao", viewTask.created_by?.full_name ?? "—"],
                    ["Báo cáo", String(viewTask.report_count)],
                  ] as const).map(([label, value]) => (
                    <div key={label} className="flex flex-col gap-[2px]">
                      <dt className="text-[12px] text-vehicsim-muted">{label}</dt>
                      <dd className="font-semibold text-vehicsim-ink">{value}</dd>
                    </div>
                  ))}
                </dl>
                <div className="flex flex-wrap justify-end gap-2">
                  <PillButton type="button" variant="light" onClick={() => setViewTask(null)}>Đóng</PillButton>
                  {active && isManagerOrAdmin && (
                    <>
                      <PillButton
                        type="button"
                        variant="light"
                        disabled={busy || viewTask.report_count > 0}
                        title={viewTask.report_count > 0 ? "Task đã có báo cáo, không xoá được" : undefined}
                        onClick={() => { const t = viewTask; setViewTask(null); void remove(t); }}
                      >
                        Xoá
                      </PillButton>
                      <PillButton type="button" variant="dark" disabled={busy || viewTask.status === "DONE"} onClick={() => { const t = viewTask; setViewTask(null); startEdit(t); }}>
                        Sửa
                      </PillButton>
                    </>
                  )}
                  {active && viewTask.status !== "DONE" && !isManagerOrAdmin && viewTask.assignee != null && userId != null && String(viewTask.assignee.id) === String(userId) && (
                    <PillButton type="button" variant="dark" disabled={busy} onClick={() => { const t = viewTask; setViewTask(null); handleOpenStatusModal(t); }}>
                      Cập nhật tiến độ
                    </PillButton>
                  )}
                </div>
              </div>
            </Modal>
          )}
          {statusModalTask && (
            <Modal title={`Cập nhật tiến độ task #${statusModalTask.id}`} onClose={() => setStatusModalTask(null)} busy={modalSaving}>
                <form onSubmit={saveProgressModal} className="flex flex-col gap-4">
                  <p className="text-[13px] text-vehicsim-muted font-medium">{statusModalTask.title}</p>
                  
                  <Field label="Trạng thái">
                    <select
                      value={modalStatus}
                      onChange={(e) => {
                        const s = e.target.value as TaskStatus;
                        setModalStatus(s);
                        if (s === "DONE") setModalProgress(100);
                      }}
                      className={inputCls}
                    >
                      {(isManagerOrAdmin ? STATUSES : MEMBER_STATUSES).map((s) => (
                        <option key={s} value={s}>{STATUS[s].label}</option>
                      ))}
                    </select>
                  </Field>

                  <Field label={`Tiến độ hoàn thành: ${modalProgress}%`}>
                    <input
                      type="range"
                      min={0}
                      max={100}
                      value={modalProgress}
                      disabled={modalStatus === "DONE"}
                      onChange={(e) => setModalProgress(Number(e.target.value))}
                      className="w-full cursor-pointer accent-vehicsim-primary"
                    />
                  </Field>

                  <div className="flex items-center justify-end gap-3 pt-3 border-t border-solid border-vehicsim-line">
                    <PillButton type="button" variant="light" onClick={() => setStatusModalTask(null)} disabled={modalSaving}>
                      Huỷ
                    </PillButton>
                    <PillButton type="submit" variant="dark" disabled={modalSaving}>
                      {modalSaving ? "Đang lưu…" : "Cập nhật"}
                    </PillButton>
                  </div>
                </form>
            </Modal>
          )}
        </>
      )}
    </VehicSimPage>
  );
}
