"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import { useParams } from "next/navigation";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Modal } from "@/components/project/ProjectUi";
import { EmptyState, ErrorNote, FilterSelect, PillButton, StatCard, Tag, cx, fmt } from "@/components/VehicSimUi";
import { WORKSPACE_ROLES, WORKSPACE_MANAGER_ROLES } from "@/components/workspaceAccess";
import { ReportFileDownload, ReportFileInput, REPORT_ATTACHMENT_MAX_BYTES } from "@/components/workspace/ReportAttachment";
import { useAuth } from "@/context/AuthContext";
import { vehicsimApi } from "@/services/vehicsim";
import type { ReportStatus, WorkspaceDetail, WorkspaceReport, WorkspaceTask } from "@/types/vehicsim";

const STATUS: Record<ReportStatus, { label: string; tone: "warn" | "ok" | "danger" }> = {
  SUBMITTED: { label: "Chờ duyệt", tone: "warn" },
  APPROVED: { label: "Đã duyệt", tone: "ok" },
  REJECTED: { label: "Từ chối", tone: "danger" },
};
const STATUSES = Object.keys(STATUS) as ReportStatus[];

/** Chỉ hiện đường dẫn đính kèm dạng http(s); giá trị khác (vd. javascript:) hiện như chữ thường, không bấm được. */
function safeUrl(url: string | null): string | null {
  return url && /^https?:\/\//i.test(url.trim()) ? url.trim() : null;
}

function reportDateTime(value: string | null | undefined) {
  if (!value) return "—";
  const date = new Date(/(?:[zZ]|[+-]\d{2}:?\d{2})$/.test(value) ? value : `${value}Z`);
  if (Number.isNaN(date.getTime())) return "—";
  return date.toLocaleString("vi-VN", { day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

/** M8 — xem báo cáo công việc theo project; M9 — duyệt / từ chối có nhận xét. */
export default function WorkspaceReportsPage() {
  const { workspaceId } = useParams<{ workspaceId: string }>();
  const id = Number(workspaceId);
  const { user } = useAuth();
  const userId = user?.id;
  const allowed = WORKSPACE_ROLES.includes(user?.roleCode ?? "");
  const isManagerOrAdmin = WORKSPACE_MANAGER_ROLES.includes(user?.roleCode ?? "");

  const [onlyMine, setOnlyMine] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [repTitle, setRepTitle] = useState("");
  const [repContent, setRepContent] = useState("");
  const [repTaskId, setRepTaskId] = useState<number | null>(null);
  const [repProjectId, setRepProjectId] = useState<number | null>(null);
  const [repAttachment, setRepAttachment] = useState("");
  const [repFile, setRepFile] = useState<File | null>(null);
  const [tasks, setTasks] = useState<WorkspaceTask[]>([]);
  const [submittingLoading, setSubmittingLoading] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);

  const [detail, setDetail] = useState<WorkspaceDetail | null>(null);
  const [reports, setReports] = useState<WorkspaceReport[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState<number | null>(null);
  const [status, setStatus] = useState<ReportStatus | "" | null>(null);
  const [project, setProject] = useState<string>("");
  const [open, setOpen] = useState<Set<number>>(() => new Set());
  const [notes, setNotes] = useState<Record<number, string>>({});
  const selectedStatus = status ?? (isManagerOrAdmin ? "" : "SUBMITTED");

  const load = useCallback(async () => {
    setLoadError(null);
    try {
      const [rList, tList] = await Promise.all([
        vehicsimApi.workspaceReports(id),
        vehicsimApi.workspaceTasks(id).catch(() => [] as WorkspaceTask[]),
      ]);
      setReports(rList);
      setTasks(tList);
    } catch (err) {
      setLoadError(err instanceof Error ? err.message : "Không tải được báo cáo");
    }
  }, [id]);

  useEffect(() => {
    if (!allowed) return;
    vehicsimApi.workspace(id)
      .then(setDetail)
      .catch((err) => setError(err instanceof Error ? err.message : "Không tải được workspace"));
    // eslint-disable-next-line react-hooks/set-state-in-effect -- tải báo cáo khi mở trang
    void load();
  }, [allowed, id, load]);

  const ws = detail?.workspace;
  const active = ws?.status === "ACTIVE";
  const activeProjects = (detail?.projects ?? []).filter((p) => p.status === "ACTIVE");
  const reportTasks = tasks.filter((t) => t.status !== "DONE" && t.project && activeProjects.some((p) => p.id === t.project?.id));
  const visible = useMemo(
    () => (reports ?? []).filter((r) => (!selectedStatus || r.status === selectedStatus) && (!project || String(r.project.id) === project)
      && (!onlyMine || (userId != null && String(r.submitted_by.id) === String(userId)))),
    [reports, selectedStatus, project, onlyMine, userId],
  );
  const count = (s: ReportStatus) => (reports ?? []).filter((r) => r.status === s).length;

  const handleSubmitReport = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!repTitle.trim() || !repContent.trim() || !repProjectId || submittingLoading) return;
    if (repTaskId && !reportTasks.some((t) => t.id === repTaskId && t.project?.id === repProjectId)) {
      setSubmitError("Task đã hoàn thành hoặc thay đổi; hãy chọn lại task.");
      return;
    }
    if (repFile && (repFile.size === 0 || repFile.size > REPORT_ATTACHMENT_MAX_BYTES)) {
      setSubmitError("Tệp phải có nội dung và không vượt quá 5 MiB.");
      return;
    }
    setSubmittingLoading(true);
    setSubmitError(null);
    try {
      await vehicsimApi.submitMyReport({
        project_id: repProjectId,
        task_id: repTaskId,
        title: repTitle.trim(),
        content: repContent.trim(),
        attachment_url: repAttachment.trim() || null,
      }, repFile);
      setNotice(`Đã nộp báo cáo “${repTitle.trim()}” thành công.`);
      setSubmitting(false);
      setRepTitle("");
      setRepContent("");
      setRepTaskId(null);
      setRepProjectId(null);
      setRepAttachment("");
      setRepFile(null);
      await load();
    } catch (err) {
      setSubmitError(err instanceof Error ? err.message : "Không nộp được báo cáo");
    } finally {
      setSubmittingLoading(false);
    }
  };

  const decide = async (r: WorkspaceReport, decision: "APPROVED" | "REJECTED") => {
    const note = (notes[r.id] ?? "").trim();
    if (decision === "REJECTED" && !note) {
      setError("Từ chối báo cáo phải ghi nhận xét để người nộp biết cần sửa gì.");
      setOpen((previous) => new Set(previous).add(r.id));
      return;
    }
    const verb = decision === "APPROVED" ? "Duyệt" : "Từ chối";
    if (!window.confirm(`${verb} báo cáo “${r.title}” của ${r.submitted_by.full_name}? Quyết định không sửa lại được.`)) return;
    setBusy(r.id);
    setError(null);
    setNotice(null);
    try {
      await vehicsimApi.decideWorkspaceReport(id, r.id, decision, note || null);
      setNotice(`Đã ${decision === "APPROVED" ? "duyệt" : "từ chối"} báo cáo “${r.title}”.`);
      setNotes((n) => ({ ...n, [r.id]: "" }));
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không lưu được quyết định");
      await load();
    } finally {
      setBusy(null);
    }
  };

  return (
    <VehicSimPage
      crumbs={[
        { label: "Workspace", href: "/workspace" },
        { label: ws?.name ?? "…", href: `/workspace/${id}` },
        { label: "Báo cáo" },
      ]}
      title="Báo cáo công việc"
      badges={ws && !active && <Tag tone="neutral">Workspace đã lưu trữ — chỉ xem</Tag>}
      actions={
        allowed && active && !isManagerOrAdmin ? (
          <PillButton variant="dark" onClick={() => { setSubmitError(null); setSubmitting(true); }}>
            + Nộp báo cáo
          </PillButton>
        ) : undefined
      }
    >
      {!allowed ? (
        <EmptyState title="Chỉ Quản lý, Kỹ sư và Người duyệt trong workspace được vào màn này. Quản trị viên sử dụng mục Quản trị → Workspace." />
      ) : (
        <>
          <ErrorNote message={error} />
          <ErrorNote message={loadError} />
          {loadError && (
            <div className="flex flex-wrap items-center gap-3">
              <PillButton onClick={() => void load()}>Thử tải lại báo cáo</PillButton>
              {reports && <p className="text-[13px] text-vehicsim-muted">Danh sách bên dưới có thể chưa được cập nhật.</p>}
            </div>
          )}
          {!reports && !loadError && <p role="status" className="text-sm text-vehicsim-muted">Đang tải báo cáo…</p>}
          {notice && (
            <div role="status" className="rounded-[16px] border border-solid border-vehicsim-ok/30 bg-vehicsim-ok-bg px-4 py-3 text-[13px] text-vehicsim-ok">
              {notice}
            </div>
          )}
          <div className="grid w-full grid-cols-2 gap-3 xl:grid-cols-3">
            <StatCard
              label="Chờ duyệt"
              value={reports ? count("SUBMITTED") : "…"}
              tone="warn"
              valueClass={count("SUBMITTED") ? "text-vehicsim-warn" : undefined}
              note="cần quyết định"
            />
            <StatCard label="Đã duyệt" value={reports ? count("APPROVED") : "…"} tone="ok" />
            <StatCard label="Từ chối" value={reports ? count("REJECTED") : "…"} tone="danger" />
          </div>

          <section className="overflow-hidden rounded-xl border border-solid border-vehicsim-line bg-vehicsim-surface">
            <div className="flex flex-wrap items-center gap-2 border-b border-solid border-vehicsim-line px-5 py-4">
              <span className="mr-2 whitespace-nowrap text-[15px] font-bold text-vehicsim-ink">{reports ? `${visible.length} báo cáo` : "…"}</span>
              <div className="w-full sm:w-[220px]"><FilterSelect<ReportStatus>
                label="Trạng thái"
                value={selectedStatus}
                options={STATUSES.map((s) => ({ value: s, label: STATUS[s].label }))}
                onChange={setStatus}
              /></div>
              <div className="w-full sm:w-[220px]"><FilterSelect<string>
                label="Project"
                value={project}
                options={(detail?.projects ?? []).map((p) => ({ value: String(p.id), label: p.name }))}
                onChange={setProject}
              /></div>
              {!isManagerOrAdmin && <button
                type="button"
                aria-pressed={onlyMine}
                onClick={() => setOnlyMine((v) => !v)}
                className={cx(
                  "min-h-10 rounded-full px-3 py-[5px] text-[12px] font-semibold border border-solid transition-colors",
                  onlyMine
                    ? "bg-vehicsim-primary text-white border-vehicsim-primary"
                    : "bg-vehicsim-surface text-vehicsim-ink border-vehicsim-line hover:bg-vehicsim-soft"
                )}
              >
                {onlyMine ? "✓ Báo cáo của tôi" : "Báo cáo của tôi"}
              </button>}
            </div>
            {reports && visible.length === 0 && (
              <EmptyState title={reports.length ? "Không có báo cáo nào khớp bộ lọc" : "Chưa có báo cáo"}>
                {!reports.length ? "Báo cáo xuất hiện khi thành viên gửi báo cáo cho project trong workspace." : undefined}
              </EmptyState>
            )}
            {visible.map((r) => {
              const expanded = open.has(r.id);
              const link = safeUrl(r.attachment_url);
              const pending = r.status === "SUBMITTED";
              return (
                <article key={r.id} className={cx("border-b border-solid border-vehicsim-line px-5 py-4 last:border-b-0", expanded && "bg-vehicsim-row")}>
                  <button type="button" aria-expanded={expanded} aria-controls={`report-details-${r.id}`} onClick={() => setOpen((previous) => {
                    const next = new Set(previous);
                    if (next.has(r.id)) next.delete(r.id);
                    else next.add(r.id);
                    return next;
                  })} className="flex w-full items-start gap-4 text-left">
                    <span className="flex min-w-0 flex-1 flex-col gap-[3px]">
                      <span className="flex min-w-0 flex-wrap items-center gap-2 text-[14px] font-bold text-vehicsim-ink">
                        <span className="min-w-0 break-words">{r.title}</span>
                        <Tag withIcon tone={STATUS[r.status].tone}>{STATUS[r.status].label}</Tag>
                      </span>
                      <span className="break-words text-[12px] text-vehicsim-faint">
                        {r.submitted_by.full_name} · {r.project.name}
                        {r.task ? ` · task: ${r.task.title}` : ""} · gửi {fmt.date(r.created_date)}
                      </span>
                    </span>
                    <span className="shrink-0 rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-1.5 text-[12px] font-semibold text-vehicsim-ink">{expanded ? "Thu gọn ▴" : "Xem ▾"}</span>
                  </button>

                  {expanded && (
                    <div id={`report-details-${r.id}`} className="mt-3 flex flex-col gap-3">
                      <dl className="grid grid-cols-1 gap-x-6 gap-y-3 rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-surface p-4 text-[13px] sm:grid-cols-2">
                        <div><dt className="font-semibold text-vehicsim-muted">Mã báo cáo</dt><dd className="break-words text-vehicsim-ink">#{r.id}</dd></div>
                        <div><dt className="font-semibold text-vehicsim-muted">Người gửi</dt><dd className="break-words text-vehicsim-ink">{r.submitted_by.full_name}{r.submitted_by.email ? ` · ${r.submitted_by.email}` : ""}</dd></div>
                        <div><dt className="font-semibold text-vehicsim-muted">Project</dt><dd className="break-words text-vehicsim-ink">{r.project.name}</dd></div>
                        <div><dt className="font-semibold text-vehicsim-muted">Task liên quan</dt><dd className="break-words text-vehicsim-ink">{r.task ? `#${r.task.id} · ${r.task.title}` : "Không gắn task"}</dd></div>
                        <div><dt className="font-semibold text-vehicsim-muted">Thời gian gửi</dt><dd className="text-vehicsim-ink">{reportDateTime(r.created_date)}</dd></div>
                        <div><dt className="font-semibold text-vehicsim-muted">Trạng thái</dt><dd className="text-vehicsim-ink">{STATUS[r.status].label}</dd></div>
                      </dl>
                      <h3 className="text-[13px] font-semibold text-vehicsim-ink">Nội dung báo cáo</h3>
                      <p className="whitespace-pre-wrap break-words rounded-[14px] border border-solid border-vehicsim-line bg-vehicsim-surface p-4 text-[13px] leading-[1.6] text-vehicsim-ink">
                        {r.content}
                      </p>
                      {r.attachment_url && (
                        <p className="text-[12px] text-vehicsim-muted">
                          Đính kèm:{" "}
                          {link ? (
                            <a href={link} target="_blank" rel="noopener noreferrer" className="break-all font-semibold text-vehicsim-decision hover:underline">
                              {link}
                            </a>
                          ) : (
                            <span className="break-all">{r.attachment_url} (không phải http/https, không mở)</span>
                          )}
                        </p>
                      )}
                      {(user?.roleCode === "MANAGER" || String(r.submitted_by.id) === String(userId)) && <ReportFileDownload report={r} />}
                      {!pending && (
                        <div className="break-words text-[12px] text-vehicsim-muted">
                          <p>{STATUS[r.status].label} bởi {r.reviewed_by?.full_name ?? "—"}{r.reviewed_by?.email ? ` · ${r.reviewed_by.email}` : ""} lúc {reportDateTime(r.reviewed_at)}</p>
                          {r.review_note && <p className="mt-1 whitespace-pre-wrap">Nhận xét: {r.review_note}</p>}
                        </div>
                      )}
                      {pending && active && (
                        isManagerOrAdmin ? (
                          <div className="flex flex-col gap-2">
                            <textarea
                              value={notes[r.id] ?? ""}
                              onChange={(e) => setNotes((n) => ({ ...n, [r.id]: e.target.value }))}
                              maxLength={4000}
                              rows={2}
                              aria-label={`Nhận xét cho báo cáo ${r.title}`}
                              placeholder="Nhận xét (bắt buộc khi từ chối)"
                              className="w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                            />
                            <div className="flex items-center gap-2">
                              <PillButton variant="dark" disabled={busy !== null} onClick={() => decide(r, "APPROVED")}>
                                {busy === r.id ? "Đang lưu…" : "Duyệt"}
                              </PillButton>
                              <PillButton disabled={busy !== null} onClick={() => decide(r, "REJECTED")} className="text-vehicsim-danger">
                                Từ chối
                              </PillButton>
                            </div>
                          </div>
                        ) : (
                          <p className="text-[12px] text-vehicsim-faint">Đang chờ Quản lý workspace xem xét và duyệt.</p>
                        )
                      )}
                    </div>
                  )}
                </article>
              );
            })}
          </section>
          <p className="text-[12px] text-vehicsim-faint">Kỹ sư và Người duyệt có thể gửi báo cáo công việc gắn với task / project tại màn này.</p>

          {submitting && (
            <Modal title="Nộp báo cáo công việc" onClose={() => { setSubmitting(false); setRepFile(null); }} busy={submittingLoading}>
                <form onSubmit={handleSubmitReport} className="flex flex-col gap-4">
                  {submitError && <p role="alert" className="break-words text-[13px] text-vehicsim-danger">{submitError}</p>}
                  
                  <label className="flex flex-col gap-1">
                    <span className="text-[12px] font-semibold text-vehicsim-muted">Tiêu đề báo cáo *</span>
                    <input
                      value={repTitle}
                      onChange={(e) => setRepTitle(e.target.value)}
                      maxLength={255}
                      required
                      placeholder="VD: Kết quả chạy baseline và phân tích va chạm họ PX2"
                      className="w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                    />
                  </label>

                  <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                    <label className="flex flex-col gap-1">
                      <span className="text-[12px] font-semibold text-vehicsim-muted">Task liên quan (tuỳ chọn)</span>
                      <select
                        value={repTaskId ?? ""}
                        onChange={(e) => {
                          const tid = e.target.value ? Number(e.target.value) : null;
                          setRepTaskId(tid);
                          if (tid) {
                            const matched = tasks.find((t) => t.id === tid);
                            if (matched?.project?.id) setRepProjectId(matched.project.id);
                          }
                        }}
                        className="w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                      >
                        <option value="">— Không gắn task —</option>
                        {reportTasks.map((t) => (
                          <option key={t.id} value={t.id}>
                            #{t.id}: {t.title}
                          </option>
                        ))}
                      </select>
                    </label>

                    <label className="flex flex-col gap-1">
                      <span className="text-[12px] font-semibold text-vehicsim-muted">Project *</span>
                      <select
                        value={repProjectId ?? ""}
                        onChange={(e) => {
                          const nextId = e.target.value ? Number(e.target.value) : null;
                          setRepProjectId(nextId);
                          if (repTaskId && tasks.find((t) => t.id === repTaskId)?.project?.id !== nextId) setRepTaskId(null);
                        }}
                        required
                        className="w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                      >
                        <option value="" disabled>— Chọn project —</option>
                        {activeProjects.map((p) => (
                          <option key={p.id} value={p.id}>
                            {p.name}
                          </option>
                        ))}
                      </select>
                    </label>
                  </div>

                  <label className="flex flex-col gap-1">
                    <span className="text-[12px] font-semibold text-vehicsim-muted">Nội dung báo cáo *</span>
                    <textarea
                      value={repContent}
                      onChange={(e) => setRepContent(e.target.value)}
                      maxLength={10000}
                      required
                      rows={5}
                      placeholder="Mô tả công việc đã hoàn thành, bằng chứng số liệu, nguyên nhân thất bại..."
                      className="w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                    />
                  </label>

                  <label className="flex flex-col gap-1">
                    <span className="text-[12px] font-semibold text-vehicsim-muted">Đường dẫn đính kèm / Artifact URL (tuỳ chọn)</span>
                    <input
                      value={repAttachment}
                      onChange={(e) => setRepAttachment(e.target.value)}
                      maxLength={1024}
                      placeholder="https://..."
                      className="w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:outline-none focus:ring-2 focus:ring-vehicsim-line-strong"
                    />
                  </label>
                  <ReportFileInput onChange={setRepFile} disabled={submittingLoading} />

                  <div className="flex items-center justify-end gap-3 pt-3 border-t border-solid border-vehicsim-line">
                    <PillButton type="button" variant="light" onClick={() => { setSubmitting(false); setRepFile(null); }} disabled={submittingLoading}>
                      Huỷ
                    </PillButton>
                    <PillButton type="submit" variant="dark" disabled={submittingLoading || !repTitle.trim() || !repContent.trim() || !repProjectId}>
                      {submittingLoading ? "Đang gửi…" : "Nộp báo cáo"}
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
