"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { CalendarClock, Mail, Phone, UserRound } from "lucide-react";
import { VehicSimPage } from "@/components/VehicSimPage";
import { resolveAvatarUrl } from "@/services/api";
import { Card, CardTitle, EmptyState, ErrorNote, PillButton, StatCard, Tag, fmt, initials } from "@/components/VehicSimUi";
import { GENDER_LABEL, MEMBER_ROLE_LABEL, REPORT_STATUS_LABEL, TASK_PRIORITY_LABEL, TASK_STATUS_LABEL, dueDateLabel } from "@/components/workspace/memberLabels";
import { vehicsimApi } from "@/services/vehicsim";
import type { WorkspaceMemberProfile } from "@/types/vehicsim";

/** Hồ sơ một thành viên cho Manager của workspace (ADR-074): liên hệ, hoạt động, project, task và báo cáo trong workspace này. */
export default function WorkspaceMemberProfilePage() {
  const { workspaceId, userId } = useParams<{ workspaceId: string; userId: string }>();
  const [profile, setProfile] = useState<WorkspaceMemberProfile | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const ws = Number(workspaceId), uid = Number(userId);
    if (!Number.isSafeInteger(ws) || !Number.isSafeInteger(uid)) return;
    vehicsimApi.workspaceMemberProfile(ws, uid).then(setProfile)
      .catch((e) => setError(e instanceof Error ? e.message : "Không tải được hồ sơ thành viên"));
  }, [workspaceId, userId]);

  const p = profile;
  const role = p ? MEMBER_ROLE_LABEL[p.role] ?? { label: p.role, tone: "neutral" as const } : null;
  const openTasks = p ? p.task_counts.TODO + p.task_counts.IN_PROGRESS + p.task_counts.REVIEW : 0;
  const reports = p ? p.report_counts.SUBMITTED + p.report_counts.APPROVED + p.report_counts.REJECTED : 0;
  const membersHref = `/workspace/${workspaceId}/members`;

  return (
    <VehicSimPage
      showContext={false}
      crumbs={[{ label: "Workspace nhóm", href: "/workspace" }, { label: "Thành viên", href: membersHref }, { label: p?.full_name ?? "Hồ sơ" }]}
      actions={<PillButton href={membersHref}>← Danh sách thành viên</PillButton>}
    >
      <ErrorNote message={error} />
      {!p && !error && <p role="status" className="text-[13px] text-vehicsim-muted">Đang tải hồ sơ…</p>}
      {p && role && (
        <>
          <Card className="flex flex-col gap-5 p-5 md:flex-row md:items-start">
            {p.avatar_url ? (
              // eslint-disable-next-line @next/next/no-img-element -- ảnh đại diện người dùng
              <img src={resolveAvatarUrl(p.avatar_url)} alt="" className="size-20 shrink-0 rounded-full object-cover ring-1 ring-vehicsim-line" />
            ) : (
              <span aria-hidden className="grid size-20 shrink-0 place-items-center rounded-full bg-vehicsim-primary-bg text-[24px] font-black text-vehicsim-primary">{initials(p.full_name)}</span>
            )}
            <div className="flex min-w-0 flex-1 flex-col gap-3">
              <div className="flex flex-wrap items-center gap-2">
                <h1 className="text-[22px] font-black text-vehicsim-ink">{p.full_name}</h1>
                <Tag tone={role.tone}>{role.label}</Tag>
                <Tag withIcon tone={p.is_active ? "ok" : "danger"}>{p.is_active ? "Đang hoạt động" : "Đã khoá"}</Tag>
              </div>
              <dl className="grid gap-x-8 gap-y-2 text-[13px] sm:grid-cols-2">
                <div className="flex items-center gap-2"><Mail aria-hidden className="size-4 text-vehicsim-faint" /><dt className="sr-only">Email</dt><dd><a className="text-vehicsim-decision underline underline-offset-2" href={`mailto:${p.email}`}>{p.email}</a></dd></div>
                <div className="flex items-center gap-2"><Phone aria-hidden className="size-4 text-vehicsim-faint" /><dt className="sr-only">Số điện thoại</dt><dd>{p.phone_number ?? <span className="text-vehicsim-faint">Chưa có số điện thoại</span>}</dd></div>
                <div className="flex items-center gap-2"><UserRound aria-hidden className="size-4 text-vehicsim-faint" /><dt className="sr-only">Giới tính</dt><dd>{p.gender ? GENDER_LABEL[p.gender] : <span className="text-vehicsim-faint">Chưa khai báo giới tính</span>}</dd></div>
                <div className="flex items-center gap-2"><CalendarClock aria-hidden className="size-4 text-vehicsim-faint" /><dt className="sr-only">Đăng nhập lần cuối</dt><dd>Đăng nhập lần cuối: {p.last_login_at ? fmt.date(p.last_login_at) : "chưa ghi nhận"}</dd></div>
              </dl>
              {p.bio && <p className="rounded-lg bg-vehicsim-soft px-3 py-2 text-[13px] text-vehicsim-muted">{p.bio}</p>}
              <p className="text-[12px] text-vehicsim-faint">
                Vào workspace {fmt.date(p.joined_at)}{p.added_by ? ` · thêm bởi ${p.added_by.full_name}` : ""} · tài khoản tạo {fmt.date(p.account_created_at)}
              </p>
            </div>
          </Card>

          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <StatCard label="Project tham gia" value={p.projects.length} />
            <StatCard label="Task đang mở" value={openTasks} tone="info" />
            <StatCard label="Task hoàn thành" value={p.task_counts.DONE} tone="ok" />
            <StatCard label="Báo cáo đã nộp" value={reports} note={`${p.report_counts.SUBMITTED} chờ duyệt · ${p.report_counts.APPROVED} đã duyệt`} />
          </div>

          <div className="grid gap-4 lg:grid-cols-2">
            <Card className="flex flex-col gap-3 p-5">
              <CardTitle>Project trong workspace</CardTitle>
              {p.projects.length === 0 ? <EmptyState title="Chưa tham gia project nào" /> : (
                <ul className="flex flex-col divide-y divide-vehicsim-line">
                  {p.projects.map((pr) => (
                    <li key={pr.id} className="flex items-center justify-between gap-3 py-2.5 text-[13px]">
                      <span className="font-semibold text-vehicsim-ink">{pr.name}</span>
                      <span className="flex gap-2">
                        {pr.owner && <Tag tone="info">Chủ project</Tag>}
                        <Tag withIcon tone={pr.status === "ACTIVE" ? "ok" : "neutral"}>{pr.status === "ACTIVE" ? "Đang hoạt động" : "Lưu trữ"}</Tag>
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </Card>

            <Card className="flex flex-col gap-3 p-5">
              <CardTitle aside={<span className="text-[12px] text-vehicsim-faint">{(Object.keys(REPORT_STATUS_LABEL) as (keyof typeof REPORT_STATUS_LABEL)[]).map((k) => `${REPORT_STATUS_LABEL[k]} ${p.report_counts[k]}`).join(" · ")}</span>}>
                Task gần đây
              </CardTitle>
              {p.recent_tasks.length === 0 ? <EmptyState title="Chưa được giao task nào" /> : (
                <ul className="flex flex-col divide-y divide-vehicsim-line">
                  {p.recent_tasks.map((t) => (
                    <li key={t.id} className="flex flex-col gap-1.5 py-2.5 text-[13px]">
                      <span className="font-semibold text-vehicsim-ink">{t.title}</span>
                      <span className="flex flex-wrap items-center gap-2">
                        <Tag withIcon tone={TASK_STATUS_LABEL[t.status].tone}>{TASK_STATUS_LABEL[t.status].label}</Tag>
                        <Tag tone={TASK_PRIORITY_LABEL[t.priority].tone}>{TASK_PRIORITY_LABEL[t.priority].label}</Tag>
                        <span className="text-[12px] text-vehicsim-muted">{t.progress_pct}%</span>
                        {t.due_date && <span className={t.overdue ? "text-[12px] font-semibold text-vehicsim-danger" : "text-[12px] text-vehicsim-faint"}>Hạn {dueDateLabel(t.due_date)}{t.overdue ? " · quá hạn" : ""}</span>}
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </Card>
          </div>
        </>
      )}
    </VehicSimPage>
  );
}
