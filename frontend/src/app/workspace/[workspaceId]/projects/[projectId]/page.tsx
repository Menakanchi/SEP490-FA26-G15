"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Modal } from "@/components/project/ProjectUi";
import { Card, CardTitle, EmptyState, ErrorNote, PillButton, StatCard, TableScroll, Tag, fmt } from "@/components/VehicSimUi";
import { MEMBER_ROLE_LABEL, TASK_PRIORITY_LABEL, TASK_STATUS_LABEL, dueDateLabel } from "@/components/workspace/memberLabels";
import { EMPTY_TASK, TaskForm } from "@/components/workspace/TaskForm";
import { WorkspaceProjectManagement } from "@/components/workspace/WorkspaceProjectManagement";
import { WORKSPACE_MANAGER_ROLES, WORKSPACE_ROLES } from "@/components/workspaceAccess";
import { useAuth } from "@/context/AuthContext";
import { vehicsimApi } from "@/services/vehicsim";
import type { ProjectItem, ProjectMembers, ProjectOpenTask, WorkspaceMember, WorkspaceTask, WorkspaceTaskRequest } from "@/types/vehicsim";

/**
 * Chi tiết một project của workspace (ADR-079, ADR-082). Manager: thông tin, sửa / lưu trữ / xóa và thêm / gỡ thành viên.
 * Kỹ sư, Người duyệt của workspace: chỉ xem (người được thêm vào project bấm thông báo để tới đây).
 * Mọi thành viên workspace vẫn truy cập mọi project; danh sách thành viên chỉ là người được Manager phân công vào project.
 * Task gắn project hiện ở đây (ADR-083): Manager thấy mọi task và giao task ngay trong project (không phải chọn project); thành viên chỉ thấy
 * task giao cho mình. Giao task cho người chưa thuộc project thì người đó tự được thêm vào project.
 */
export default function WorkspaceProjectDetailPage() {
  const { workspaceId, projectId } = useParams<{ workspaceId: string; projectId: string }>();
  const ws = Number(workspaceId);
  const pid = Number(projectId);
  const router = useRouter();
  const { user } = useAuth();
  const allowed = WORKSPACE_ROLES.includes(user?.roleCode ?? "");
  const isManager = WORKSPACE_MANAGER_ROLES.includes(user?.roleCode ?? "");

  const [project, setProject] = useState<ProjectItem | null>(null);
  const [roster, setRoster] = useState<ProjectMembers | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [panel, setPanel] = useState<{ deleting: boolean } | null>(null);
  const [adding, setAdding] = useState(false);
  const [picked, setPicked] = useState<number[]>([]);
  const [saving, setSaving] = useState(false);
  const [removing, setRemoving] = useState<number | null>(null);
  // Người sắp bị gỡ còn task chưa xong: Manager xem tiến độ rồi mới xác nhận (ADR-084).
  const [removal, setRemoval] = useState<{ userId: number; name: string; tasks: ProjectOpenTask[] } | null>(null);
  const [removalBusy, setRemovalBusy] = useState(false);
  const [removalError, setRemovalError] = useState<string | null>(null);
  const [tasks, setTasks] = useState<WorkspaceTask[] | null>(null);
  const [wsMembers, setWsMembers] = useState<WorkspaceMember[]>([]);
  const [assigning, setAssigning] = useState(false);
  const [taskForm, setTaskForm] = useState<WorkspaceTaskRequest>(EMPTY_TASK);
  const [taskBusy, setTaskBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      const [p, r, t, m] = await Promise.all([
        vehicsimApi.workspaceProject(ws, pid),
        vehicsimApi.workspaceProjectMembers(ws, pid),
        vehicsimApi.workspaceTasks(ws, { project_id: pid }),
        isManager ? vehicsimApi.workspaceMembers(ws) : Promise.resolve([] as WorkspaceMember[]),
      ]);
      setProject(p);
      setRoster(r);
      setTasks(t);
      setWsMembers(m);
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không tải được project");
    }
  }, [ws, pid, isManager]);

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- tải dữ liệu project khi mở trang
    if (allowed && Number.isSafeInteger(ws) && Number.isSafeInteger(pid)) void load();
  }, [allowed, ws, pid, load]);

  const archived = project?.status === "ARCHIVED";
  const workspaceHref = `/workspace/${workspaceId}`;
  const members = roster?.members ?? [];
  const candidates = roster?.candidates ?? [];

  const togglePick = (userId: number) =>
    setPicked((cur) => (cur.includes(userId) ? cur.filter((id) => id !== userId) : [...cur, userId]));

  const addPicked = async () => {
    if (saving || picked.length === 0) return;
    setSaving(true);
    setError(null);
    setNotice(null);
    try {
      setRoster(await vehicsimApi.addWorkspaceProjectMembers(ws, pid, picked));
      setNotice(`Đã thêm ${picked.length} thành viên vào project.`);
      setPicked([]);
      setAdding(false);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không thêm được thành viên");
    } finally {
      setSaving(false);
    }
  };

  const startAssign = () => {
    setTaskForm({ ...EMPTY_TASK, project_id: pid });
    setAssigning(true);
    setNotice(null);
    setError(null);
  };

  const submitTask = async (e: React.FormEvent) => {
    e.preventDefault();
    if (taskBusy) return;
    setTaskBusy(true);
    setError(null);
    try {
      const wasMember = taskForm.assignee_id === null || members.some((m) => m.user_id === taskForm.assignee_id);
      const body = { ...taskForm, project_id: pid, title: taskForm.title.trim(), description: taskForm.description?.trim() || null };
      const t = await vehicsimApi.createWorkspaceTask(ws, body);
      setNotice(
        `Đã giao task “${t.title}”${t.assignee ? ` cho ${t.assignee.full_name}` : " (chưa giao ai)"}${t.assignee && !wasMember ? " và thêm người này vào project" : ""}.`,
      );
      setAssigning(false);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không giao được task");
    } finally {
      setTaskBusy(false);
    }
  };

  /** Gỡ xong: cập nhật danh sách; task chưa xong của người đó đã về chưa giao nên tải lại bảng task. */
  const finishRemove = async (userId: number, name: string, confirmedTasks: number) => {
    setRoster(await vehicsimApi.removeWorkspaceProjectMember(ws, pid, userId, confirmedTasks));
    setNotice(
      confirmedTasks > 0
        ? `Đã gỡ ${name} khỏi project; ${confirmedTasks} task chưa xong của họ đã chuyển về chưa giao ai.`
        : `Đã gỡ ${name} khỏi project.`,
    );
    if (confirmedTasks > 0) await load();
  };

  const removeMember = async (userId: number, name: string) => {
    if (removing !== null) return;
    setRemoving(userId);
    setError(null);
    setNotice(null);
    try {
      const open = await vehicsimApi.workspaceProjectMemberOpenTasks(ws, pid, userId);
      if (open.length > 0) {
        setRemovalError(null);
        setRemoval({ userId, name, tasks: open });
        return;
      }
      if (!window.confirm(`Gỡ ${name} khỏi project “${project?.name ?? ""}”? Người này vẫn ở trong workspace.`)) return;
      await finishRemove(userId, name, 0);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không gỡ được thành viên");
    } finally {
      setRemoving(null);
    }
  };

  const confirmRemoval = async () => {
    if (!removal || removalBusy) return;
    setRemovalBusy(true);
    setRemovalError(null);
    try {
      await finishRemove(removal.userId, removal.name, removal.tasks.length);
      setRemoval(null);
    } catch (err) {
      setRemovalError(err instanceof Error ? err.message : "Không gỡ được thành viên");
      try {
        // Task có thể đã đổi từ lúc xem (vừa được giao thêm / xong): hiện lại danh sách mới để xác nhận lại.
        setRemoval({ ...removal, tasks: await vehicsimApi.workspaceProjectMemberOpenTasks(ws, pid, removal.userId) });
      } catch {
        /* giữ danh sách cũ cùng thông báo lỗi */
      }
    } finally {
      setRemovalBusy(false);
    }
  };

  return (
    <VehicSimPage
      showContext={false}
      crumbs={[{ label: "Workspace nhóm", href: "/workspace" }, { label: "Workspace", href: workspaceHref }, { label: project?.name ?? "Project" }]}
      actions={<PillButton href={workspaceHref}>← Danh sách project</PillButton>}
    >
      {!allowed && <EmptyState title="Không có quyền xem">Chỉ Quản lý, Kỹ sư và Người duyệt của workspace xem được project.</EmptyState>}
      {allowed && (
        <>
          <ErrorNote message={error} />
          {notice && <p role="status" className="rounded-lg bg-vehicsim-soft px-3 py-2 text-[13px] text-vehicsim-ink">{notice}</p>}
          {!project && !error && <p role="status" className="text-[13px] text-vehicsim-muted">Đang tải project…</p>}
          {project && (
            <>
              <Card className="flex flex-col gap-4 p-5">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="flex min-w-0 flex-col gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="text-[22px] font-black text-vehicsim-ink">{project.name}</h2>
                      <Tag withIcon tone={archived ? "neutral" : "ok"}>{archived ? "Đã lưu trữ" : "Hoạt động"}</Tag>
                    </div>
                    <p className="text-[13px] text-vehicsim-muted">{project.description?.trim() || "Chưa có mô tả."}</p>
                    <p className="text-[12px] text-vehicsim-faint">
                      Xe: {project.vehicle_name ?? "chưa chọn"} · Baseline AEB: {project.baseline_label ?? "chưa có"} · Tạo {fmt.date(project.created_date)} · Cập nhật {fmt.date(project.updated_at)}
                    </p>
                  </div>
                  {isManager && (
                    <div className="flex flex-wrap gap-2">
                      <PillButton aria-expanded={panel !== null && !panel.deleting} onClick={() => setPanel(panel && !panel.deleting ? null : { deleting: false })}>Sửa project</PillButton>
                      <PillButton aria-expanded={panel?.deleting === true} onClick={() => setPanel(panel?.deleting ? null : { deleting: true })}>Xóa project</PillButton>
                    </div>
                  )}
                </div>
                {isManager && panel && (
                  <WorkspaceProjectManagement
                    key={String(panel.deleting)}
                    workspaceId={ws}
                    projectId={pid}
                    startDeleting={panel.deleting}
                    onClose={() => setPanel(null)}
                    onChanged={(message) => { setNotice(message); setPanel(null); void load(); }}
                    onDeleted={() => router.push(workspaceHref)}
                  />
                )}
              </Card>

              <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
                <StatCard label="Thành viên project" value={members.length} tone="info" />
                <StatCard label="Họ kịch bản" value={project.family_count} />
                <StatCard label="Lượt chạy" value={project.run_count} />
                <StatCard label="Lần kiểm thử" value={project.regression_count} />
              </div>

              <Card className="flex flex-col gap-4 p-5">
                <CardTitle
                  aside={isManager ? (
                    <PillButton variant={adding ? "light" : "dark"} className="px-4 py-2" aria-expanded={adding} disabled={archived}
                      onClick={() => { setAdding(!adding); setPicked([]); }}>
                      {adding ? "Đóng" : "+ Thêm thành viên"}
                    </PillButton>
                  ) : undefined}
                >
                  Thành viên project
                </CardTitle>
                <p className="text-[12px] text-vehicsim-faint">
                  Đây là danh sách người được phân công vào project. Mọi thành viên workspace vẫn xem được project này, và thêm người vào workspace không làm đổi danh sách này.
                  {isManager && archived && " Project đã lưu trữ nên không thêm hoặc gỡ thành viên được; mở lại project để thay đổi."}
                </p>

                {isManager && adding && !archived && (
                  <section aria-label="Chọn thành viên workspace" className="flex flex-col gap-3 rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-soft p-4">
                    {candidates.length === 0 ? (
                      <p className="text-[13px] text-vehicsim-muted">
                        {members.length > 0
                          ? "Mọi thành viên của workspace đã ở trong project."
                          : <>Workspace chưa có thành viên nào để thêm. Hãy <Link className="text-vehicsim-decision underline" href={`${workspaceHref}/members`}>thêm người vào workspace</Link> trước.</>}
                      </p>
                    ) : (
                      <>
                        <p className="text-[12px] font-semibold text-vehicsim-muted">Chọn từ thành viên của workspace:</p>
                        <ul className="flex flex-col divide-y divide-vehicsim-line">
                          {candidates.map((c) => {
                            const role = MEMBER_ROLE_LABEL[c.role] ?? { label: c.role, tone: "neutral" as const };
                            return (
                              <li key={c.user_id}>
                                <label className="flex cursor-pointer items-center gap-3 py-2 text-[13px]">
                                  <input type="checkbox" checked={picked.includes(c.user_id)} onChange={() => togglePick(c.user_id)} aria-label={`Chọn ${c.full_name}`} />
                                  <span className="min-w-0 flex-1 truncate font-semibold text-vehicsim-ink">{c.full_name}</span>
                                  <span className="hidden truncate text-vehicsim-muted sm:inline">{c.email}</span>
                                  <Tag tone={role.tone}>{role.label}</Tag>
                                </label>
                              </li>
                            );
                          })}
                        </ul>
                        <div className="flex items-center gap-2">
                          <PillButton variant="dark" disabled={saving || picked.length === 0} onClick={() => void addPicked()}>
                            {saving ? "Đang thêm…" : picked.length ? `Thêm ${picked.length} người đã chọn` : "Thêm người đã chọn"}
                          </PillButton>
                          <PillButton disabled={saving} onClick={() => { setAdding(false); setPicked([]); }}>Huỷ</PillButton>
                        </div>
                      </>
                    )}
                  </section>
                )}

                <div className="overflow-hidden rounded-[14px] border border-solid border-vehicsim-line">
                  <TableScroll label="Bảng thành viên project" minWidth={isManager ? 860 : 740}>
                    <div className="flex h-11 items-center border-b border-solid border-slate-700 bg-slate-800 px-4 text-[12.5px] font-black uppercase tracking-wider text-white">
                      <span className="w-[45px] shrink-0 pr-2 text-center font-bold">STT</span>
                      <span className="w-[200px] shrink-0 pr-3">Họ tên</span>
                      <span className="w-[230px] shrink-0 pr-3">Email</span>
                      <span className="w-[110px] shrink-0">Vai trò</span>
                      <span className="w-[100px] shrink-0">Ngày thêm</span>
                      {isManager && <span className="w-[100px] shrink-0">Thao tác</span>}
                    </div>
                    {roster && members.length === 0 && (
                      <EmptyState title="Chưa có thành viên nào trong project">{isManager ? "Bấm “Thêm thành viên” để chọn từ thành viên của workspace." : "Quản lý của workspace chưa phân công ai vào project này."}</EmptyState>
                    )}
                    {members.map((m, idx) => {
                      const role = MEMBER_ROLE_LABEL[m.role] ?? { label: m.role, tone: "neutral" as const };
                      return (
                        <div key={m.user_id} className="flex min-h-[52px] items-center border-b border-solid border-vehicsim-line px-4 py-2 last:border-b-0">
                          <span className="w-[45px] shrink-0 pr-2 text-center text-[12px] font-bold text-vehicsim-faint tabular-nums">{idx + 1}</span>
                          <span className="w-[200px] shrink-0 truncate pr-3 text-[13px] font-bold text-vehicsim-ink">
                            {isManager
                              ? <Link className="text-vehicsim-decision underline-offset-2 hover:underline" href={`/workspace/${workspaceId}/members/${m.user_id}`}>{m.full_name}</Link>
                              : m.full_name}
                          </span>
                          <span className="w-[230px] shrink-0 truncate pr-3 text-[13px] text-vehicsim-muted">{m.email}</span>
                          <span className="w-[110px] shrink-0"><Tag tone={role.tone}>{role.label}</Tag></span>
                          <span className="w-[100px] shrink-0 text-[13px] text-vehicsim-faint">{fmt.date(m.joined_at)}</span>
                          {isManager && (
                            <span className="w-[100px] shrink-0">
                              <PillButton className="min-h-9 px-3 py-1.5" disabled={archived || removing !== null} aria-label={`Gỡ ${m.full_name} khỏi project`}
                                onClick={() => void removeMember(m.user_id, m.full_name)}>Gỡ</PillButton>
                            </span>
                          )}
                        </div>
                      );
                    })}
                  </TableScroll>
                </div>
              </Card>

              <Card className="flex flex-col gap-4 p-5">
                <CardTitle
                  aside={isManager ? (
                    <PillButton variant={assigning ? "light" : "dark"} className="px-4 py-2" aria-expanded={assigning} disabled={archived}
                      onClick={() => (assigning ? setAssigning(false) : startAssign())}>
                      {assigning ? "Đóng" : "+ Giao task"}
                    </PillButton>
                  ) : undefined}
                >
                  {isManager ? "Task của project" : "Task của tôi trong project"}
                </CardTitle>
                <p className="text-[12px] text-vehicsim-faint">
                  Task gắn với project này, giao ở đây hoặc ở màn Task của workspace đều hiện ở đây. Giao task cho người chưa thuộc project thì người đó tự được thêm vào thành viên project.
                  {isManager && archived && " Project đã lưu trữ nên không giao task mới được."}
                </p>
                {isManager && assigning && !archived && (
                  <TaskForm
                    editing="new"
                    form={taskForm}
                    onChange={(key, value) => setTaskForm((f) => ({ ...f, [key]: value }))}
                    members={wsMembers}
                    fixedProject={{ id: pid, name: project.name }}
                    projectMemberIds={members.map((m) => m.user_id)}
                    busy={taskBusy}
                    onSubmit={submitTask}
                    onCancel={() => setAssigning(false)}
                  />
                )}
                <div className="overflow-hidden rounded-[14px] border border-solid border-vehicsim-line">
                  <TableScroll label="Bảng task của project" minWidth={isManager ? 1000 : 860}>
                    <div className="flex h-11 items-center border-b border-solid border-slate-700 bg-slate-800 px-4 text-[12.5px] font-black uppercase tracking-wider text-white">
                      <span className="w-[45px] shrink-0 pr-2 text-center font-bold">STT</span>
                      <span className="w-[260px] shrink-0 pr-3">Task</span>
                      {isManager && <span className="w-[170px] shrink-0 pr-3">Người nhận</span>}
                      <span className="w-[110px] shrink-0">Ưu tiên</span>
                      <span className="w-[130px] shrink-0">Trạng thái</span>
                      <span className="w-[80px] shrink-0">Tiến độ</span>
                      <span className="w-[100px] shrink-0">Bắt đầu</span>
                      <span className="w-[100px] shrink-0">Hạn</span>
                    </div>
                    {tasks && tasks.length === 0 && (
                      <EmptyState title="Chưa có task nào trong project">{isManager ? "Bấm “Giao task” để giao việc ngay trong project." : "Chưa có task nào được giao cho bạn trong project này."}</EmptyState>
                    )}
                    {(tasks ?? []).map((t, idx) => (
                      <div key={t.id} className="flex min-h-[52px] items-center border-b border-solid border-vehicsim-line px-4 py-2 last:border-b-0">
                        <span className="w-[45px] shrink-0 pr-2 text-center text-[12px] font-bold text-vehicsim-faint tabular-nums">{idx + 1}</span>
                        <span className="w-[260px] shrink-0 truncate pr-3 text-[13px] font-bold text-vehicsim-ink" title={t.title}>{t.title}</span>
                        {isManager && <span className="w-[170px] shrink-0 truncate pr-3 text-[13px] text-vehicsim-muted">{t.assignee?.full_name ?? "Chưa giao"}</span>}
                        <span className="w-[110px] shrink-0"><Tag tone={TASK_PRIORITY_LABEL[t.priority].tone}>{TASK_PRIORITY_LABEL[t.priority].label}</Tag></span>
                        <span className="w-[130px] shrink-0"><Tag tone={TASK_STATUS_LABEL[t.status].tone}>{TASK_STATUS_LABEL[t.status].label}</Tag></span>
                        <span className="w-[80px] shrink-0 text-[13px] text-vehicsim-ink tabular-nums">{t.progress_pct}%</span>
                        <span className="w-[100px] shrink-0 text-[12px] text-vehicsim-faint" title={t.started_at ? undefined : "Chưa có người phụ trách"}>
                          {t.started_at ? fmt.date(t.started_at) : "—"}
                        </span>
                        <span className={t.overdue ? "w-[100px] shrink-0 text-[12px] font-semibold text-vehicsim-danger" : "w-[100px] shrink-0 text-[12px] text-vehicsim-faint"}>
                          {t.due_date ? dueDateLabel(t.due_date) : "—"}
                        </span>
                      </div>
                    ))}
                  </TableScroll>
                </div>
                <div>
                  <PillButton href={`/workspace/${workspaceId}/tasks`}>Mở màn Task của workspace</PillButton>
                </div>
              </Card>

              {removal && (
                <Modal title={`Gỡ ${removal.name} khỏi project?`} onClose={() => { if (!removalBusy) setRemoval(null); }} busy={removalBusy}>
                  <div className="flex flex-col gap-3">
                    <p className="text-[13px] text-vehicsim-ink">
                      <strong>{removal.name}</strong> còn <strong>{removal.tasks.length} task chưa xong</strong> trong project này. Xem tiến độ rồi quyết định:
                    </p>
                    <ul aria-label="Task chưa xong của người sắp gỡ" className="flex max-h-[280px] flex-col divide-y divide-vehicsim-line overflow-y-auto rounded-[12px] border border-solid border-vehicsim-line">
                      {removal.tasks.map((t) => (
                        <li key={t.id} className="flex flex-col gap-1 px-3 py-2.5 text-[13px]">
                          <span className="font-semibold text-vehicsim-ink">{t.title}</span>
                          <span className="flex flex-wrap items-center gap-2 text-[12px] text-vehicsim-muted">
                            <Tag tone={TASK_STATUS_LABEL[t.status].tone}>{TASK_STATUS_LABEL[t.status].label}</Tag>
                            <span>Tiến độ {t.progress_pct}%</span>
                            <span>Bắt đầu {t.started_at ? fmt.date(t.started_at) : "—"}</span>
                            <span className={t.overdue ? "font-semibold text-vehicsim-danger" : undefined}>Hạn {t.due_date ? dueDateLabel(t.due_date) : "—"}{t.overdue ? " · quá hạn" : ""}</span>
                          </span>
                        </li>
                      ))}
                    </ul>
                    <p className="text-[12px] text-vehicsim-faint">
                      Nếu gỡ, các task này trở về “chưa giao ai” (tiến độ giữ nguyên) và ngày bắt đầu sẽ tính lại từ lúc bạn giao cho người khác. Task đã hoàn thành
                      giữ nguyên người làm. {removal.name} vẫn ở trong workspace và được báo về việc này.
                    </p>
                    <ErrorNote message={removalError} />
                    <div className="flex flex-wrap items-center gap-2">
                      <PillButton variant="dark" disabled={removalBusy} onClick={() => void confirmRemoval()}>
                        {removalBusy ? "Đang gỡ…" : `Gỡ và bỏ giao ${removal.tasks.length} task`}
                      </PillButton>
                      <PillButton disabled={removalBusy} onClick={() => setRemoval(null)}>Giữ lại trong project</PillButton>
                    </div>
                  </div>
                </Modal>
              )}
            </>
          )}
        </>
      )}
    </VehicSimPage>
  );
}
