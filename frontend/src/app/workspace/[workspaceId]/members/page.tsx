"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { Search } from "lucide-react";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Card, EmptyState, ErrorNote, PillButton, StatCard, TableScroll, Tag, fmt, initials } from "@/components/VehicSimUi";
import { MEMBER_ROLE_LABEL } from "@/components/workspace/memberLabels";
import { useAuth } from "@/context/AuthContext";
import { vehicsimApi } from "@/services/vehicsim";
import type { WorkspaceDetail, WorkspaceMember } from "@/types/vehicsim";
import { matchesVersionFilter, VersionColumnFilter, type VersionFilter } from "@/components/aeb/VersionColumnFilter";

/** Quản lý thành viên workspace (ADR-074): Manager được gán / ADMIN tìm, lọc và mở hồ sơ từng người. */
export default function WorkspaceMembersPage() {
  const { workspaceId } = useParams<{ workspaceId: string }>();
  const id = Number(workspaceId);
  const { user } = useAuth();
  const manager = user?.roleCode === "MANAGER" || user?.roleCode === "ADMIN";
  const [detail, setDetail] = useState<WorkspaceDetail | null>(null);
  const [members, setMembers] = useState<WorkspaceMember[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [q, setQ] = useState("");
  const [role, setRole] = useState("");
  const [status, setStatus] = useState("");
  const [columnFilters, setColumnFilters] = useState<Record<string, VersionFilter>>({});

  const columns = [
    { key: "user", label: "Người dùng", value: (m: WorkspaceMember) => `${m.full_name} ${m.email}` },
    { key: "role", label: "Vai trò", value: (m: WorkspaceMember) => MEMBER_ROLE_LABEL[m.role]?.label ?? m.role },
    { key: "status", label: "Trạng thái", value: (m: WorkspaceMember) => m.is_active ? "Đang hoạt động" : "Đã khoá" },
    { key: "projects", label: "Project", value: (m: WorkspaceMember) => `${m.project_count}${m.owned_project_count > 0 ? ` · chủ ${m.owned_project_count}` : ""}` },
    { key: "tasks", label: "Task mở", value: (m: WorkspaceMember) => String(m.open_task_count) },
    { key: "date", label: "Ngày vào", value: (m: WorkspaceMember) => fmt.date(m.joined_at) },
    { key: "action", label: "Thao tác", value: () => "Xem hồ sơ" },
  ];

  useEffect(() => {
    if (!Number.isSafeInteger(id) || id <= 0) return;
    Promise.all([vehicsimApi.workspace(id), vehicsimApi.workspaceMembers(id)])
      .then(([d, m]) => { setDetail(d); setMembers(m); })
      .catch((e) => setError(e instanceof Error ? e.message : "Không tải được thành viên"));
  }, [id]);

  const filtered = useMemo(() => {
    const text = q.trim().toLowerCase();
    return (members ?? []).filter((m) =>
      (!text || m.full_name.toLowerCase().includes(text) || m.email.toLowerCase().includes(text))
      && (!role || m.role === role)
      && (!status || (status === "ACTIVE" ? m.is_active : !m.is_active)));
  }, [members, q, role, status]);
  const displayedMembers = filtered.filter(member => columns.every(column => !columnFilters[column.key] || matchesVersionFilter(column.value(member), columnFilters[column.key])));

  const name = detail?.workspace.name ?? `Workspace #${workspaceId}`;
  const count = (r: string) => (members ?? []).filter((m) => m.role === r).length;
  const openTasks = (members ?? []).reduce((n, m) => n + m.open_task_count, 0);

  return (
    <VehicSimPage
      showContext={false}
      crumbs={[{ label: "Workspace nhóm", href: "/workspace" }, { label: name, href: `/workspace/${workspaceId}` }, { label: "Thành viên" }]}
      actions={<PillButton href={`/workspace/${workspaceId}`}>Về workspace</PillButton>}
    >
      <ErrorNote message={error} />
      {!manager ? (
        <Card className="p-5"><EmptyState title="Chỉ Quản lý workspace xem được trang này">Danh sách thành viên vẫn hiện trong trang workspace.</EmptyState></Card>
      ) : (
        <>
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <StatCard label="Thành viên" value={members ? members.length : "…"} />
            <StatCard label="Kỹ sư" value={members ? count("ENGINEER") : "…"} tone="info" />
            <StatCard label="Người duyệt" value={members ? count("REVIEWER") : "…"} tone="warn" />
            <StatCard label="Task đang mở" value={members ? openTasks : "…"} />
          </div>

          <Card className="flex flex-col gap-4 p-5">
            <div className="flex flex-wrap items-end gap-3">
              <label className="flex min-w-[240px] flex-1 flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                Tìm theo tên hoặc email
                <span className="relative">
                  <Search aria-hidden className="absolute left-3 top-1/2 size-4 -translate-y-1/2 text-vehicsim-faint" />
                  <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="vd. nguyen@…"
                    className="w-full rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface py-2 pl-9 pr-3 text-[13px] font-normal text-vehicsim-ink" />
                </span>
              </label>
              <label className="flex flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                Vai trò
                <select value={role} onChange={(e) => setRole(e.target.value)} className="rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink">
                  <option value="">Tất cả</option>
                  <option value="ENGINEER">Kỹ sư</option>
                  <option value="REVIEWER">Người duyệt</option>
                </select>
              </label>
              <label className="flex flex-col gap-1 text-[12px] font-semibold text-vehicsim-muted">
                Trạng thái
                <select value={status} onChange={(e) => setStatus(e.target.value)} className="rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink">
                  <option value="">Tất cả</option>
                  <option value="ACTIVE">Đang hoạt động</option>
                  <option value="LOCKED">Đã khoá</option>
                </select>
              </label>
            </div>

            <TableScroll label="Bảng thành viên workspace" minWidth={860}>
              <table className="w-full text-left text-[13px]">
                <thead className="bg-slate-800 text-[12px] font-black uppercase tracking-wider text-white">
                  <tr>
                    {columns.map(column => <th key={column.key} scope="col" className="px-4 py-3"><span className="flex items-center gap-1.5">{column.label}<VersionColumnFilter
                      label={column.label}
                      choices={[...new Set(filtered.map(column.value))].sort((a, b) => a.localeCompare(b, "vi", { numeric: true }))}
                      filter={columnFilters[column.key]}
                      onChange={filter => setColumnFilters(previous => {
                        const next = { ...previous };
                        if (filter) next[column.key] = filter;
                        else delete next[column.key];
                        return next;
                      })}
                    /></span></th>)}
                  </tr>
                </thead>
                <tbody className="divide-y divide-vehicsim-line">
                  {members === null && !error && <tr><td colSpan={7} className="p-5 text-vehicsim-muted" role="status">Đang tải thành viên…</td></tr>}
                  {displayedMembers.map((m) => {
                    const href = `/workspace/${workspaceId}/members/${m.user_id}`;
                    const r = MEMBER_ROLE_LABEL[m.role] ?? { label: m.role, tone: "neutral" as const };
                    return (
                      <tr key={m.user_id} className="transition-colors hover:bg-vehicsim-row">
                        <td className="px-4 py-3">
                          <span className="flex items-center gap-2.5">
                            <span aria-hidden className="grid size-8 shrink-0 place-items-center rounded-full bg-vehicsim-primary-bg text-[11px] font-bold text-vehicsim-primary">{initials(m.full_name)}</span>
                            <span className="flex min-w-0 flex-col">
                              <Link href={href} className="truncate font-bold text-vehicsim-decision underline-offset-2 hover:underline">{m.full_name}</Link>
                              <span className="truncate text-[12px] text-vehicsim-faint">{m.email}</span>
                            </span>
                          </span>
                        </td>
                        <td className="px-4 py-3"><Tag tone={r.tone}>{r.label}</Tag></td>
                        <td className="px-4 py-3"><Tag withIcon tone={m.is_active ? "ok" : "danger"}>{m.is_active ? "Đang hoạt động" : "Đã khoá"}</Tag></td>
                        <td className="px-4 py-3 tabular-nums">{m.project_count}{m.owned_project_count > 0 && <span className="text-vehicsim-faint"> · chủ {m.owned_project_count}</span>}</td>
                        <td className="px-4 py-3 tabular-nums">{m.open_task_count}</td>
                        <td className="px-4 py-3 text-vehicsim-faint">{fmt.date(m.joined_at)}</td>
                        <td className="px-4 py-3 text-right">
                          <Link href={href} className="inline-flex min-h-10 items-center gap-1 text-[12px] font-semibold text-vehicsim-primary underline-offset-2 hover:underline">
                            Xem hồ sơ <span aria-hidden="true">→</span>
                          </Link>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
              {members && displayedMembers.length === 0 && (
                <EmptyState title={members.length === 0 ? "Workspace chưa có thành viên" : "Không có thành viên phù hợp"}>
                  {members.length === 0 ? "Thêm thành viên ở trang workspace." : "Thử bỏ bớt bộ lọc."}
                </EmptyState>
              )}
            </TableScroll>
          </Card>
        </>
      )}
    </VehicSimPage>
  );
}
