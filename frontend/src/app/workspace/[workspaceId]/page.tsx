"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Card, CardTitle, EmptyState, ErrorNote, Pagination, PillButton, StatCard, TableScroll, Tag, fmt, initials } from "@/components/VehicSimUi";
import { UserAvatar } from "@/components/UserAvatar";
import { WORKSPACE_ROLES, WORKSPACE_MANAGER_ROLES } from "@/components/workspaceAccess";
import { useAuth } from "@/context/AuthContext";
import { WorkspaceProjectManagement } from "@/components/workspace/WorkspaceProjectManagement";
import { vehicsimApi } from "@/services/vehicsim";
import type { VehicleOption, WorkspaceDetail, WorkspaceMember, WorkspaceMemberCandidate, WorkspaceMemberRole } from "@/types/vehicsim";

const MEMBER_ROLE: Record<WorkspaceMemberRole, { label: string; tone: "info" | "warn" }> = {
  ENGINEER: { label: "Kỹ sư", tone: "info" },
  REVIEWER: { label: "Người duyệt", tone: "warn" },
};

function RoleTag({ role }: { role: WorkspaceMemberRole }) {
  const r = MEMBER_ROLE[role] ?? { label: role, tone: "info" as const };
  return <Tag tone={r.tone}>{r.label}</Tag>;
}

/**
 * M2 — chi tiết workspace và project; M3 — thành viên; M4 — thêm người đã có role hoặc đề nghị Admin duyệt;
 * M5 — bớt; Chat — kênh trao đổi của Manager và thành viên.
 */
export default function WorkspaceDetailPage() {
  const { workspaceId } = useParams<{ workspaceId: string }>();
  const id = Number(workspaceId);
  const { user } = useAuth();
  const allowed = WORKSPACE_ROLES.includes(user?.roleCode ?? "");
  const isManagerOrAdmin = WORKSPACE_MANAGER_ROLES.includes(user?.roleCode ?? "");


  const [editing, setEditing] = useState(false);
  const [editName, setEditName] = useState("");
  const [editDescription, setEditDescription] = useState("");
  const [savingInfo, setSavingInfo] = useState(false);

  const [detail, setDetail] = useState<WorkspaceDetail | null>(null);
  const [members, setMembers] = useState<WorkspaceMember[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState<number | null>(null);

  const [managedProject, setManagedProject] = useState<{ id: number; deleting: boolean } | null>(null);
  const [creatingProject, setCreatingProject] = useState(false);
  const [projectName, setProjectName] = useState("");
  const [projectDescription, setProjectDescription] = useState("");
  const [vehicles, setVehicles] = useState<VehicleOption[] | null>(null);
  const [projectVehicle, setProjectVehicle] = useState<number | "">("");
  const [savingProject, setSavingProject] = useState(false);

  const [memberPage, setMemberPage] = useState(1);
  const MEMBER_PAGE_SIZE = 8;
  const memberTotal = members?.length ?? 0;
  const memberPages = Math.max(1, Math.ceil(memberTotal / MEMBER_PAGE_SIZE));
  const pagedMembers = (members ?? []).slice((memberPage - 1) * MEMBER_PAGE_SIZE, memberPage * MEMBER_PAGE_SIZE);

  const [projectPage, setProjectPage] = useState(1);
  const PROJECT_PAGE_SIZE = 6;
  const projectList = detail?.projects ?? [];
  const projectTotal = projectList.length;
  const projectPages = Math.max(1, Math.ceil(projectTotal / PROJECT_PAGE_SIZE));
  const pagedProjects = projectList.slice((projectPage - 1) * PROJECT_PAGE_SIZE, projectPage * PROJECT_PAGE_SIZE);

  const [adding, setAdding] = useState(false);
  const [query, setQuery] = useState("");
  const [candidates, setCandidates] = useState<WorkspaceMemberCandidate[] | null>(null);
  const [picked, setPicked] = useState<Record<number, WorkspaceMemberRole>>({});
  const [searching, setSearching] = useState(false);
  const searchRequest = useRef(0);

  const load = useCallback(async () => {
    try {
      const [d, m] = await Promise.all([vehicsimApi.workspace(id), vehicsimApi.workspaceMembers(id)]);
      setDetail(d);
      setMembers(m);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không tải được workspace");
    }
  }, [id]);

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- tải dữ liệu workspace khi mở trang
    if (allowed) void load();
  }, [allowed, load]);

  const search = async (e?: React.FormEvent, q = query) => {
    e?.preventDefault();
    const request = ++searchRequest.current;
    setCandidates(null);
    setPicked({});
    // Server chỉ trả người có email trùng khớp hoàn toàn; ô trống thì không gọi.
    if (!q.trim()) {
      setSearching(false);
      return;
    }
    setSearching(true);
    setError(null);
    try {
      const found = await vehicsimApi.workspaceMemberCandidates(id, q.trim());
      if (request === searchRequest.current) setCandidates(found);
    } catch (err) {
      if (request === searchRequest.current) setError(err instanceof Error ? err.message : "Không tìm được người dùng");
    } finally {
      if (request === searchRequest.current) setSearching(false);
    }
  };

  const add = async (c: WorkspaceMemberCandidate) => {
    const role = c.role === "EXPERIENCER" ? picked[c.user_id] : c.role;
    if (!role) return;
    setBusy(c.user_id);
    setError(null);
    setNotice(null);
    try {
      if (c.role === "EXPERIENCER") {
        await vehicsimApi.requestWorkspaceMemberRole(id, c.user_id, role);
        setNotice(`Đã gửi yêu cầu cấp vai trò ${MEMBER_ROLE[role].label} cho ${c.full_name}. Thành viên được thêm sau khi Admin duyệt.`);
      } else {
        await vehicsimApi.addWorkspaceMember(id, c.user_id, role);
        setNotice(`Đã thêm ${c.full_name} vào workspace với vai trò ${MEMBER_ROLE[role].label}.`);
      }
      // Xong một người thì trả khung tìm về trạng thái ban đầu, để khỏi còn email cũ kèm dòng "không có tài khoản nào".
      setQuery("");
      setCandidates(null);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không thêm được thành viên");
    } finally {
      setBusy(null);
    }
  };

  /** Mở khung thêm ngay trên bảng thành viên; không liệt kê ai, Manager phải nhập đúng email người cần thêm. */
  const toggleAdding = () => {
    searchRequest.current++;
    setSearching(false);
    if (adding) {
      setAdding(false);
      return;
    }
    setAdding(true);
    setQuery("");
    setCandidates(null);
  };


  const startEdit = () => {
    setEditName(detail?.workspace.name ?? "");
    setEditDescription(detail?.workspace.description ?? "");
    setEditing(true);
    setError(null);
    setNotice(null);
  };

  const saveInfo = async (e: React.FormEvent) => {
    e.preventDefault();
    const name = editName.trim();
    if (!name || savingInfo) return;
    setSavingInfo(true);
    setError(null);
    setNotice(null);
    try {
      await vehicsimApi.updateWorkspaceInfo(id, { name, description: editDescription.trim() || null });
      setEditing(false);
      setNotice("Đã lưu thông tin workspace.");
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không lưu được thông tin workspace");
    } finally {
      setSavingInfo(false);
    }
  };


  const remove = async (m: WorkspaceMember) => {
    const ok = window.confirm(
      `Bớt ${m.full_name} khỏi workspace?` +
        (m.project_count ? `\nNgười này sẽ tự rời ${m.project_count} project của workspace.` : "") +
        (m.open_task_count ? `\n${m.open_task_count} task chưa xong của họ sẽ chuyển về “chưa giao”.` : ""),
    );
    if (!ok) return;
    setBusy(m.user_id);
    setError(null);
    setNotice(null);
    try {
      const r = await vehicsimApi.removeWorkspaceMember(id, m.user_id);
      const parts = [
        r.removed_project_memberships ? `rời ${r.removed_project_memberships} project` : "",
        r.unassigned_tasks ? `${r.unassigned_tasks} task chưa xong chuyển về “chưa giao”` : "",
        r.role_reverted ? "tài khoản trở lại Experiencer" : "",
      ].filter(Boolean);
      setNotice(`Đã bớt ${m.full_name} khỏi workspace${parts.length ? `; ${parts.join(", ")}` : ""}.`);
      setCandidates(null);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không bớt được thành viên");
    } finally {
      setBusy(null);
    }
  };

  const ws = detail?.workspace;
  const active = ws?.status === "ACTIVE";
  const count = (role: WorkspaceMemberRole) => (members ?? []).filter((m) => m.role === role).length;
  const canCreateProject = user?.roleCode === "MANAGER" && active && String(ws?.manager.id) === user.id;

  const toggleCreatingProject = async () => {
    if (creatingProject) {
      setCreatingProject(false);
      return;
    }
    setCreatingProject(true);
    setError(null);
    if (vehicles === null) {
      try {
        const list = await vehicsimApi.workspaceProjectVehicles(id);
        setVehicles(list);
        setProjectVehicle(list.find((v) => v.is_default)?.id ?? list[0]?.id ?? "");
      } catch (err) {
        setError(err instanceof Error ? err.message : "Không tải được danh sách xe");
      }
    }
  };

  const createProject = async (e: React.FormEvent) => {
    e.preventDefault();
    const name = projectName.trim();
    if (!name || savingProject) return;
    setSavingProject(true);
    setError(null);
    setNotice(null);
    try {
      const created = await vehicsimApi.createWorkspaceProject(id, {
        name,
        description: projectDescription.trim() || undefined,
        carla_vehicle_model_id: projectVehicle === "" ? undefined : projectVehicle,
        workspace_id: id,
      });
      setCreatingProject(false);
      setProjectName("");
      setProjectDescription("");
      setNotice(`Đã tạo project “${created.name}” trong workspace.`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không tạo được project");
    } finally {
      setSavingProject(false);
    }
  };

  return (
    <VehicSimPage
      crumbs={[{ label: "Workspace", href: "/workspace" }, { label: ws?.name ?? "…" }]}
      title={ws ? `Không gian làm việc: ${ws.name}` : "Chi tiết Workspace"}
      badges={ws && <Tag tone={active ? "ok" : "neutral"}>{active ? "Hoạt động" : "Đã lưu trữ"}</Tag>}
      subtitle={ws ? `${(ws.description || "Chưa có mô tả").replace(/[.\s]+$/, "")}. Quản lý: ${ws.manager.full_name}.` : undefined}
      actions={
        allowed && ws ? (
          <>
            {isManagerOrAdmin && active && !editing && <PillButton onClick={startEdit}>Sửa thông tin</PillButton>}
            <PillButton href={`/workspace/${id}/reports`}>
              Báo cáo{ws.pending_report_count ? ` (${ws.pending_report_count} chờ duyệt)` : ""}
            </PillButton>
            <PillButton href={`/workspace/${id}/tasks`}>Task của workspace</PillButton>
          </>
        ) : undefined
      }
    >
      {!allowed ? (
        <EmptyState title="Chỉ Quản lý, Kỹ sư và Người duyệt của workspace được vào màn này. Quản trị viên sử dụng mục Quản trị → Workspace." />
      ) : (
        <>
          <ErrorNote message={error} />
          {!detail && !error && <p role="status" className="text-sm text-vehicsim-muted">Đang tải workspace…</p>}
          {notice && (
            <div role="status" className="rounded-[16px] border border-solid border-vehicsim-ok/30 bg-vehicsim-ok-bg px-4 py-3 text-[13px] text-vehicsim-ok">
              {notice}
            </div>
          )}
          {editing && (
            <Card className="flex flex-col gap-4 p-5">
              <CardTitle>Sửa thông tin workspace</CardTitle>
              <form onSubmit={saveInfo} className="flex flex-col gap-3">
                <label className="flex flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                  Tên workspace
                  <input
                    value={editName}
                    onChange={(e) => setEditName(e.target.value)}
                    maxLength={150}
                    required
                    autoFocus
                    className="rounded-full border border-solid border-vehicsim-line bg-vehicsim-surface px-4 py-2 text-[13px] font-normal text-vehicsim-ink focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                  />
                </label>
                <label className="flex flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                  Mô tả
                  <textarea
                    value={editDescription}
                    onChange={(e) => setEditDescription(e.target.value)}
                    maxLength={10000}
                    rows={3}
                    placeholder="Mục tiêu, phạm vi kiểm thử của workspace…"
                    className="rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-surface px-4 py-2 text-[13px] font-normal text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                  />
                </label>
                <p className="text-[12px] text-vehicsim-faint">
                  Tên không được trùng workspace khác. Đổi Quản lý hoặc lưu trữ workspace do Quản trị viên thực hiện.
                </p>
                <div className="flex items-center gap-2">
                  <PillButton type="submit" variant="dark" disabled={savingInfo || !editName.trim()}>
                    {savingInfo ? "Đang lưu…" : "Lưu"}
                  </PillButton>
                  <PillButton type="button" disabled={savingInfo} onClick={() => setEditing(false)}>
                    Huỷ
                  </PillButton>
                </div>
              </form>
            </Card>
          )}
          <div className="rounded-[16px] border border-solid border-vehicsim-line bg-vehicsim-soft px-4 py-3 text-[12px] text-vehicsim-muted">
            Kỹ sư và Người duyệt chỉ làm việc trong project của các workspace mình thuộc về: thêm hoặc bớt thành viên đổi ngay những
            project mà người đó chọn được.
          </div>

          <div className="grid w-full grid-cols-2 gap-3 xl:grid-cols-4">
            <StatCard label="Thành viên" value={members ? members.length : "…"} />
            <StatCard label="Kỹ sư" value={members ? count("ENGINEER") : "…"} tone="info" />
            <StatCard label="Người duyệt" value={members ? count("REVIEWER") : "…"} tone="warn" />
            <StatCard label="Project" value={detail ? detail.projects.length : "…"} />
          </div>

          <Card className="flex flex-col gap-4 p-5">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <CardTitle>Thành viên</CardTitle>
                <span className="flex flex-wrap items-center gap-2">
                  <span className="text-[12px] text-vehicsim-faint">{members ? `${members.length} người` : "…"}</span>
                  {isManagerOrAdmin && <PillButton href={`/workspace/${workspaceId}/members`} className="px-4 py-2">Quản lý thành viên</PillButton>}
                  {isManagerOrAdmin && (
                    <PillButton
                      variant={adding ? "light" : "dark"}
                      className="px-4 py-2"
                      disabled={!active}
                      title={!active ? "Workspace đã lưu trữ, không thêm được thành viên" : undefined}
                      aria-expanded={adding}
                      onClick={toggleAdding}
                    >
                      {adding ? "Đóng" : "+ Thêm thành viên"}
                    </PillButton>
                  )}
                </span>
            </div>
            {active && adding && (
              <div className="flex flex-col gap-3 rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-soft p-4">
                <p className="text-[13px] text-vehicsim-muted">
                  Nhập đúng email đầy đủ của người cần thêm; hệ thống không liệt kê người dùng. Với Experiencer, chọn vai trò để gửi
                  yêu cầu Admin duyệt. Kỹ sư hoặc Người duyệt đã có sẵn được thêm trực tiếp và giữ nguyên vai trò.
                </p>
                <form onSubmit={search} className="flex items-center gap-2">
                  <input
                    value={query}
                    onChange={(e) => {
                      searchRequest.current++;
                      setSearching(false);
                      setCandidates(null);
                      setPicked({});
                      setQuery(e.target.value);
                    }}
                    maxLength={254}
                    autoFocus
                    autoComplete="off"
                    inputMode="email"
                    placeholder="Nhập đúng email đầy đủ, ví dụ ten@example.com"
                    aria-label="Email của người dùng cần thêm"
                    className="min-w-0 flex-1 rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3.5 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                  />
                  <PillButton type="submit" disabled={searching}>
                    {searching ? "Đang tìm…" : "Tìm"}
                  </PillButton>
                </form>
                {searching && <p role="status" className="text-[13px] text-vehicsim-muted">Đang tìm tài khoản…</p>}
                {!searching && candidates === null && (
                  <p className="text-[13px] text-vehicsim-faint">Nhập email rồi bấm “Tìm”.</p>
                )}
                {candidates && candidates.length === 0 && (
                  <p className="text-[13px] text-vehicsim-faint">
                    Không tìm thấy tài khoản phù hợp đang hoạt động và chưa là thành viên workspace này.
                  </p>
                )}
                {candidates && candidates.length > 0 && (
                  <div className="overflow-hidden rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-surface">
                    {candidates.map((c) => (
                      <div key={c.user_id} className="flex flex-wrap items-center gap-3 border-b border-solid border-vehicsim-line px-4 py-3 last:border-b-0">
                        <span className="flex min-w-0 basis-full flex-col gap-[2px] sm:basis-auto sm:flex-1">
                          <span className="break-words text-[13px] font-bold text-vehicsim-ink">{c.full_name}</span>
                          <span className="break-all text-[12px] text-vehicsim-faint">{c.email}</span>
                        </span>
                        <Tag tone="neutral">{c.role === "EXPERIENCER" ? "Experiencer" : MEMBER_ROLE[c.role].label}</Tag>
                        {c.role === "EXPERIENCER" && (
                        <select
                          value={picked[c.user_id] ?? ""}
                          onChange={(e) => setPicked((p) => ({ ...p, [c.user_id]: e.target.value as WorkspaceMemberRole }))}
                          aria-label={`Vai trò đề nghị cho ${c.full_name}`}
                          className="min-w-0 flex-1 rounded-full border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong sm:w-[150px] sm:flex-none"
                        >
                          <option value="" disabled>
                            Chọn vai trò…
                          </option>
                          {(Object.keys(MEMBER_ROLE) as WorkspaceMemberRole[]).map((r) => (
                            <option key={r} value={r}>
                              {MEMBER_ROLE[r].label}
                            </option>
                          ))}
                        </select>
                        )}
                        <PillButton
                          variant="dark"
                          className="px-4 py-2"
                          disabled={busy !== null || (c.role === "EXPERIENCER" && !picked[c.user_id])}
                          title={c.role === "EXPERIENCER" && !picked[c.user_id] ? "Chọn vai trò trước khi thêm" : undefined}
                          onClick={() => add(c)}
                        >
                          {busy === c.user_id ? "Đang xử lý…" : c.role === "EXPERIENCER" ? "Gửi yêu cầu" : "Thêm"}
                        </PillButton>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            )}
            <div className="overflow-hidden rounded-[14px] border border-solid border-vehicsim-line">
              <TableScroll label="Bảng thành viên workspace" minWidth={997}>
                <div className="flex h-11 items-center border-b border-solid border-slate-700 bg-slate-800 px-4 text-[12.5px] font-black uppercase tracking-wider text-white">
                  <span className="w-[45px] shrink-0 pr-2 text-center font-bold">STT</span>
                  <span className="w-[220px] shrink-0 pr-4">Người dùng</span>
                  <span className="w-[130px] shrink-0">Vai trò</span>
                  <span className="w-[100px] shrink-0">Project</span>
                  <span className="w-[90px] shrink-0">Task mở</span>
                  <span className="w-[180px] shrink-0 pr-3">Thêm bởi</span>
                  <span className="w-[110px] shrink-0">Ngày vào</span>
                  <span className="w-[90px] shrink-0 text-right" />
                </div>
                {members && members.length === 0 && (
                  <EmptyState title="Workspace chưa có thành viên">Bấm “+ Thêm thành viên” để tìm tài khoản hoặc gửi yêu cầu cấp vai trò.</EmptyState>
                )}
                {pagedMembers.map((m, idx) => {
                  const owner = m.owned_project_count > 0;
                  const isSelf = String(m.user_id) === String(user?.id);
                  return (
                    <div key={m.user_id} className="flex min-h-[58px] items-center border-b border-solid border-vehicsim-line px-4 py-2 last:border-b-0">
                      <span className="w-[45px] shrink-0 pr-2 text-center text-[12px] font-bold text-vehicsim-faint tabular-nums">
                        {(memberPage - 1) * MEMBER_PAGE_SIZE + idx + 1}
                      </span>
                      <span className="flex w-[220px] shrink-0 items-center gap-2.5 pr-4">
                        <UserAvatar
                          userId={m.user_id}
                          src={isSelf ? user?.avatar_url : undefined}
                          className="size-8 shrink-0 rounded-full object-cover ring-1 ring-vehicsim-line"
                          fallback={<span className="grid size-8 shrink-0 place-items-center rounded-full bg-vehicsim-primary-bg text-[11px] font-bold text-vehicsim-primary">{initials(m.full_name)}</span>}
                        />
                        <span className="flex min-w-0 flex-1 flex-col gap-[2px]">
                          <span className="flex items-center gap-2 truncate text-[13px] font-bold text-vehicsim-ink">
                            {isManagerOrAdmin ? <Link href={`/workspace/${workspaceId}/members/${m.user_id}`} className="truncate text-vehicsim-decision underline-offset-2 hover:underline" title="Xem hồ sơ thành viên">{m.full_name}</Link> : m.full_name}
                            {isSelf && <span className="rounded bg-vehicsim-primary-bg px-1.5 py-0.5 text-[10px] font-bold text-vehicsim-primary">Bạn</span>}
                            {!m.is_active && <Tag tone="danger">Đã khoá</Tag>}
                          </span>
                          <span className="truncate text-[12px] text-vehicsim-faint">{m.email}</span>
                        </span>
                      </span>
                      <span className="w-[130px] shrink-0">
                        <RoleTag role={m.role} />
                      </span>
                      <span className="w-[100px] shrink-0 text-[13px] text-vehicsim-ink">
                        {m.project_count}
                        {owner && <span className="text-vehicsim-faint"> · chủ {m.owned_project_count}</span>}
                      </span>
                      <span className="w-[90px] shrink-0 text-[13px] text-vehicsim-ink">{m.open_task_count}</span>
                      <span className="w-[180px] shrink-0 truncate pr-3 text-[13px] text-vehicsim-muted">{m.added_by?.full_name ?? "—"}</span>
                      <span className="w-[110px] shrink-0 text-[13px] text-vehicsim-faint">{fmt.date(m.joined_at)}</span>
                      <span className="flex w-[90px] shrink-0 justify-end">
                        {isManagerOrAdmin ? (
                          <button
                            type="button"
                            disabled={!active || owner || busy !== null}
                            title={owner ? "Đang là chủ project trong workspace, chưa bớt được" : !active ? "Workspace đã lưu trữ" : undefined}
                            onClick={() => remove(m)}
                            className="rounded-full border border-vehicsim-danger/40 bg-vehicsim-surface px-3 py-[6px] text-[12px] font-semibold text-vehicsim-danger hover:bg-vehicsim-danger-bg disabled:cursor-not-allowed disabled:opacity-40"
                          >
                            {busy === m.user_id ? "…" : "Bớt"}
                          </button>
                        ) : (
                          <span className="text-[12px] text-vehicsim-faint">Thành viên</span>
                        )}
                      </span>
                    </div>
                  );
                })}
              </TableScroll>
              {memberPages > 1 && (
                <div className="flex flex-wrap items-center justify-between gap-3 border-t border-solid border-vehicsim-line px-4 py-3">
                  <span className="text-[12px] font-medium text-vehicsim-muted">
                    Hiển thị {(memberPage - 1) * MEMBER_PAGE_SIZE + 1}–{Math.min(memberPage * MEMBER_PAGE_SIZE, memberTotal)} trên {memberTotal} thành viên
                  </span>
                  <Pagination page={memberPage} pages={memberPages} onPage={setMemberPage} />
                </div>
              )}
            </div>
          </Card>

          <Card className="flex flex-col gap-4 p-5">
            <CardTitle
              aside={
                canCreateProject ? (
                  <PillButton variant={creatingProject ? "light" : "dark"} className="px-4 py-2" aria-expanded={creatingProject} onClick={toggleCreatingProject}>
                    {creatingProject ? "Đóng" : "+ Tạo project"}
                  </PillButton>
                ) : undefined
              }
            >
              Project trong workspace
            </CardTitle>
            {canCreateProject && creatingProject && (
              <form onSubmit={createProject} className="flex flex-col gap-3 rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-soft p-4">
                <label className="flex flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                  Tên project
                  <input
                    value={projectName}
                    onChange={(e) => setProjectName(e.target.value)}
                    maxLength={150}
                    required
                    autoFocus
                    placeholder="vd. Thử AEB ban đêm"
                    className="rounded-full border border-solid border-vehicsim-line bg-vehicsim-surface px-4 py-2 text-[13px] font-normal text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                  />
                </label>
                <label className="flex flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                  Mô tả (không bắt buộc)
                  <textarea
                    value={projectDescription}
                    onChange={(e) => setProjectDescription(e.target.value)}
                    maxLength={2000}
                    rows={3}
                    placeholder="Câu hỏi project này cần trả lời…"
                    className="rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-surface px-4 py-2 text-[13px] font-normal text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                  />
                </label>
                <label className="flex flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                  Phương tiện
                  <select
                    value={projectVehicle}
                    onChange={(e) => setProjectVehicle(e.target.value === "" ? "" : Number(e.target.value))}
                    disabled={!vehicles}
                    className="rounded-full border border-solid border-vehicsim-line bg-vehicsim-surface px-4 py-2 text-[13px] font-normal text-vehicsim-ink focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                  >
                    {(vehicles ?? []).map((v) => (
                      <option key={v.id} value={v.id}>
                        {v.name}
                      </option>
                    ))}
                  </select>
                </label>
                <p className="text-[12px] text-vehicsim-faint">
                  Tên không được trùng project khác trong workspace. Project mới có baseline AEB v1.0; xe chỉ đổi được khi chưa có lượt chạy.
                </p>
                <div className="flex items-center gap-2">
                  <PillButton type="submit" variant="dark" disabled={savingProject || !projectName.trim() || !vehicles}>
                    {savingProject ? "Đang tạo…" : "Tạo project"}
                  </PillButton>
                  <PillButton type="button" disabled={savingProject} onClick={() => setCreatingProject(false)}>
                    Huỷ
                  </PillButton>
                </div>
              </form>
            )}
            {canCreateProject && managedProject !== null && (
              <WorkspaceProjectManagement key={`${managedProject.id}-${managedProject.deleting}`} workspaceId={id} projectId={managedProject.id}
                startDeleting={managedProject.deleting} onClose={() => setManagedProject(null)}
                onChanged={(message) => { setNotice(message); setManagedProject(null); void load(); }} />
            )}
            <div className="overflow-hidden rounded-[14px] border border-solid border-vehicsim-line">
              <TableScroll label="Bảng project trong workspace" minWidth={canCreateProject ? 1040 : 800}>
                <div className="flex h-11 items-center border-b border-solid border-slate-700 bg-slate-800 px-4 text-[12.5px] font-black uppercase tracking-wider text-white">
                  <span className="w-[45px] shrink-0 pr-2 text-center font-bold">STT</span>
                  <span className="w-[200px] shrink-0 pr-4">Project</span>
                  <span className="w-[160px] shrink-0 pr-3">Chủ project</span>
                  <span className="w-[110px] shrink-0">Thành viên</span>
                  <span className="w-[120px] shrink-0">Trạng thái</span>
                  <span className="w-[100px] shrink-0">Ngày tạo</span>
                  {canCreateProject && <span className="w-[250px] shrink-0">Thao tác</span>}
                </div>
                {detail && detail.projects.length === 0 && (
                  <EmptyState title="Chưa có project">Quản lý tạo project cho workspace.</EmptyState>
                )}
                {pagedProjects.map((p, idx) => (
                  <div key={p.id} className="flex min-h-[52px] items-center border-b border-solid border-vehicsim-line px-4 py-2 last:border-b-0">
                    <span className="w-[45px] shrink-0 pr-2 text-center text-[12px] font-bold text-vehicsim-faint tabular-nums">
                      {(projectPage - 1) * PROJECT_PAGE_SIZE + idx + 1}
                    </span>
                    <span className="w-[200px] shrink-0 truncate pr-4 text-[13px] font-bold text-vehicsim-ink">
                      {canCreateProject ? <Link className="text-vehicsim-decision underline-offset-2 hover:underline" href={`/workspace/${id}/projects/${p.id}`}>{p.name}</Link> : p.name}
                    </span>
                    <span className="w-[160px] shrink-0 truncate pr-3 text-[13px] text-vehicsim-muted">{p.owner.full_name}</span>
                    <span className="w-[110px] shrink-0 text-[13px] text-vehicsim-ink">{p.member_count}</span>
                    <span className="w-[120px] shrink-0">
                      <Tag tone={p.status === "ACTIVE" ? "ok" : "neutral"}>{p.status === "ACTIVE" ? "Hoạt động" : "Đã lưu trữ"}</Tag>
                    </span>
                    <span className="w-[100px] shrink-0 text-[13px] text-vehicsim-faint">{fmt.date(p.created_date)}</span>
                    {canCreateProject && (
                      <span className="flex w-[250px] shrink-0 items-center gap-2">
                        <PillButton href={`/workspace/${id}/projects/${p.id}`} className="min-h-9 whitespace-nowrap px-3 py-1.5" icon={null} aria-label={`Xem chi tiết project ${p.name}`}>Chi tiết</PillButton>
                        <PillButton className="min-h-9 whitespace-nowrap px-3 py-1.5" icon={null} aria-label={`Sửa project ${p.name}`} onClick={() => setManagedProject({ id: p.id, deleting: false })}>Sửa</PillButton>
                        <PillButton className="min-h-9 whitespace-nowrap px-3 py-1.5" icon={null} aria-label={`Xóa project ${p.name}`} onClick={() => setManagedProject({ id: p.id, deleting: true })}>Xóa</PillButton>
                      </span>
                    )}
                  </div>
                ))}
              </TableScroll>
              {projectPages > 1 && (
                <div className="flex flex-wrap items-center justify-between gap-3 border-t border-solid border-vehicsim-line px-4 py-3">
                  <span className="text-[12px] font-medium text-vehicsim-muted">
                    Hiển thị {(projectPage - 1) * PROJECT_PAGE_SIZE + 1}–{Math.min(projectPage * PROJECT_PAGE_SIZE, projectTotal)} trên {projectTotal} project
                  </span>
                  <Pagination page={projectPage} pages={projectPages} onPage={setProjectPage} />
                </div>
              )}
            </div>
          </Card>

        </>
      )}
    </VehicSimPage>
  );
}
