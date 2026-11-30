"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Card, EmptyState, ErrorNote, Pagination, PillButton, StatCard, TableScroll, fmt } from "@/components/VehicSimUi";
import { useAdminDialog } from "@/components/admin/useAdminDialog";
import { apiDownload, apiRequest } from "@/services/api";

const base = "/vehicsim/account-requests";
const pageSize = 10;
const statusNames: Record<string, string> = { PENDING: "Chờ duyệt", APPROVED: "Đã duyệt", REJECTED: "Từ chối" };
const emailNames: Record<string, string> = { PENDING: "Chờ gửi", SENT: "Đã gửi", FAILED: "Gửi thất bại" };
const inputClass = "w-full rounded-md border border-solid border-vehicsim-line-strong bg-vehicsim-surface px-3 py-2 text-sm";
const cellClass = "border-b border-vehicsim-line px-3 py-3 text-left align-top text-sm";

type Ticket = {
  id: number; title: string; description: string; file_name: string; status: string;
  created_date: string; decided_at: string | null; decided_by_user_id: number | null; rejection_reason: string | null;
};
type Person = { id?: number; row_number: number; last_name: string; middle_name: string; first_name: string; personal_email: string; requested_role: string; generated_email: string | null; email_status: string };
type PreviewPerson = { rowNumber: number; lastName: string; middleName: string; firstName: string; personalEmail: string; requestedRole: string };
type Detail = Ticket & { items: Person[]; created_count: number; email_counts: { sent: number; failed: number; pending: number } };
type List = { items: Ticket[]; page: number; size: number; total: number };
type RowError = { rowNumber: number; column: string; message: string };
type Issue = { message: string; errors: RowError[] };

function issue(error: unknown, fallback: string): Issue {
  const value = error as { message?: unknown; status?: number; payload?: { errors?: unknown } } | null;
  const errors = Array.isArray(value?.payload?.errors) ? value.payload.errors.filter((e): e is RowError =>
    !!e && typeof e.rowNumber === "number" && typeof e.column === "string" && typeof e.message === "string") : [];
  return { message: typeof value?.message === "string" && (value.status == null || value.status < 500) ? value.message : fallback, errors };
}
function name(last: string, middle: string, first: string) { return [last, middle, first].filter(Boolean).join(" "); }
function roleLabel(role: string) { return role === "ENGINEER" ? "Kỹ sư" : role === "REVIEWER" ? "Người duyệt" : role; }
function ticketList(page: number, search = "", status = "") {
  const params = new URLSearchParams({ page: String(page), size: String(pageSize) });
  if (search) params.set("search", search);
  if (status) params.set("status", status);
  return apiRequest<List>(`${base}?${params}`);
}
function getDetail(id: number) { return apiRequest<Detail>(`${base}/${id}`); }
function upload(file: File, extra?: { title: string; description: string }) {
  const form = new FormData();
  form.set("file", file);
  if (extra) { form.set("title", extra.title); form.set("description", extra.description); }
  return form;
}

function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: React.ReactNode }) {
  const modal = useAdminDialog({ onEscape: onClose });
  return <dialog {...modal} aria-label={title} className="m-auto max-h-[90dvh] w-[min(960px,calc(100%-24px))] overflow-y-auto rounded-xl border border-vehicsim-line bg-vehicsim-surface p-0 text-vehicsim-ink shadow-xl backdrop:bg-black/40">
    <div className="flex items-center justify-between border-b border-vehicsim-line p-5"><h2 className="text-lg font-bold">{title}</h2><button type="button" className="text-sm underline" onClick={onClose}>Đóng</button></div>
    <div className="space-y-4 p-5">{children}</div>
  </dialog>;
}

function CreateRequest({ onClose, onCreated }: { onClose: () => void; onCreated: () => void }) {
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [people, setPeople] = useState<PreviewPerson[] | null>(null);
  const [problem, setProblem] = useState<Issue | null>(null);
  const [checking, setChecking] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const previewVersion = useRef(0);
  const submitLock = useRef(false);

  async function selectFile(chosen: File | undefined) {
    const version = ++previewVersion.current;
    setFile(null); setPeople(null); setProblem(null); setChecking(false);
    if (!chosen) return;
    if (!chosen.name.toLowerCase().endsWith(".xlsx") || chosen.size === 0 || chosen.size > 5 * 1024 * 1024) {
      setProblem({ message: "Chọn file .xlsx có dữ liệu, tối đa 5 MiB.", errors: [] }); return;
    }
    setFile(chosen); setChecking(true);
    try {
      const result = await apiRequest<{ items: PreviewPerson[] }>(`${base}/preview`, { method: "POST", body: upload(chosen) });
      if (version === previewVersion.current) setPeople(result.items);
    } catch (error) {
      if (version === previewVersion.current) setProblem(issue(error, "Không kiểm tra được file."));
    } finally { if (version === previewVersion.current) setChecking(false); }
  }
  async function submit(event: React.FormEvent) {
    event.preventDefault();
    if (submitLock.current || !file || !people || !title.trim() || !description.trim()) return;
    submitLock.current = true; setSubmitting(true); setProblem(null);
    try { await apiRequest(base, { method: "POST", body: upload(file, { title: title.trim(), description: description.trim() }) }); onCreated(); }
    catch (error) { const next = issue(error, "Không gửi được yêu cầu."); setProblem(next); if (next.errors.length) setPeople(null); }
    finally { submitLock.current = false; setSubmitting(false); }
  }
  function close() { if (!submitting) { previewVersion.current++; onClose(); } }
  return <Modal title="Tạo yêu cầu cấp tài khoản" onClose={close}>
    <form onSubmit={(e) => void submit(e)} className="space-y-4">
      <label className="block text-sm font-semibold">Tiêu đề<input className={`${inputClass} mt-1`} value={title} maxLength={255} onChange={e => setTitle(e.target.value)} required /></label>
      <label className="block text-sm font-semibold">Mô tả<textarea className={`${inputClass} mt-1`} value={description} maxLength={10000} onChange={e => setDescription(e.target.value)} required rows={3} /></label>
      <div className="flex flex-wrap items-center justify-between gap-2"><span className="text-sm font-semibold">File Excel</span><PillButton type="button" onClick={() => void apiDownload(`${base}/template`, "mau-yeu-cau-tai-khoan.xlsx").catch(e => setProblem(issue(e, "Không tải được file mẫu.")))}>Tải file mẫu</PillButton></div>
      <div className="rounded-lg border border-dashed border-vehicsim-line-strong p-4 text-sm" onDragOver={e => e.preventDefault()} onDrop={e => { e.preventDefault(); void selectFile(e.dataTransfer.files[0]); }}>
        <label htmlFor="account-request-file">Chọn hoặc kéo thả file .xlsx, tối đa 5 MiB</label>
        <input id="account-request-file" type="file" accept=".xlsx" className="mt-2 block w-full" onChange={e => { void selectFile(e.target.files?.[0]); e.target.value = ""; }} />
        {file && <p className="mt-2">{file.name}</p>}
      </div>
      {checking && <p role="status">Đang kiểm tra file…</p>}
      {problem && <div role="alert" className="rounded-md bg-vehicsim-danger-bg p-3 text-sm text-vehicsim-danger"><p>{problem.message}</p>{problem.errors.length > 0 && <ul className="mt-2 list-disc pl-5">{problem.errors.map((e, i) => <li key={`${e.rowNumber}-${e.column}-${i}`}>{e.rowNumber ? `Dòng ${e.rowNumber}` : "Toàn file"} · {e.column}: {e.message}</li>)}</ul>}</div>}
      {people && <><p className="text-sm font-semibold">{people.length} dòng hợp lệ</p><TableScroll label="Xem trước nhân sự" minWidth={600}><table className="w-full"><thead><tr>{["Dòng", "Họ tên", "Email cá nhân", "Vai trò"].map(x => <th className={cellClass} key={x}>{x}</th>)}</tr></thead><tbody>{people.map(p => <tr key={p.rowNumber}><td className={cellClass}>{p.rowNumber}</td><td className={cellClass}>{name(p.lastName, p.middleName, p.firstName)}</td><td className={cellClass}>{p.personalEmail}</td><td className={cellClass}>{roleLabel(p.requestedRole)}</td></tr>)}</tbody></table></TableScroll></>}
      <div className="flex justify-end gap-2"><PillButton type="button" disabled={submitting} onClick={close}>Hủy</PillButton><PillButton type="submit" variant="dark" disabled={submitting || checking || !people || !file || !title.trim() || !description.trim()}>{submitting ? "Đang gửi…" : "Gửi yêu cầu"}</PillButton></div>
    </form>
  </Modal>;
}

function TicketDetails({ id, onClose }: { id: number; onClose: () => void }) {
  const [detail, setDetail] = useState<Detail | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const load = useCallback(() => getDetail(id).then(data => { setDetail(data); setProblem(null); }).catch(e => setProblem(issue(e, "Không tải được yêu cầu.").message)), [id]);
  useEffect(() => { let active = true; getDetail(id).then(data => { if (active) setDetail(data); }).catch(e => { if (active) setProblem(issue(e, "Không tải được yêu cầu.").message); }); return () => { active = false; }; }, [id]);
  useEffect(() => {
    if (detail?.status !== "APPROVED" || !detail.email_counts.pending) return;
    const timer = window.setInterval(() => { if (document.visibilityState === "visible") void load(); }, 5000);
    return () => window.clearInterval(timer);
  }, [detail?.status, detail?.email_counts.pending, load]);
  return <Modal title={`Yêu cầu #${id}`} onClose={onClose}>
    <ErrorNote message={problem} />
    {!detail && !problem && <p role="status">Đang tải yêu cầu…</p>}
    {detail && <>
      <dl className="grid gap-3 text-sm sm:grid-cols-2"><div><dt className="text-vehicsim-muted">Tiêu đề</dt><dd className="font-semibold">{detail.title}</dd></div><div><dt className="text-vehicsim-muted">Trạng thái</dt><dd>{statusNames[detail.status] ?? detail.status}</dd></div><div><dt className="text-vehicsim-muted">Ngày gửi</dt><dd>{fmt.date(detail.created_date)}</dd></div><div><dt className="text-vehicsim-muted">Admin xử lý</dt><dd>{detail.decided_by_user_id ? `#${detail.decided_by_user_id}` : "—"}</dd></div><div><dt className="text-vehicsim-muted">Ngày xử lý</dt><dd>{fmt.date(detail.decided_at)}</dd></div><div><dt className="text-vehicsim-muted">Đã tạo tài khoản</dt><dd>{detail.created_count}/{detail.items.length}</dd></div></dl>
      <div className="whitespace-pre-line text-sm"><strong>Mô tả: </strong>{detail.description}</div>
      {detail.rejection_reason && <div className="whitespace-pre-line text-sm"><strong>Lý do từ chối: </strong>{detail.rejection_reason}</div>}
      <PillButton type="button" onClick={() => void apiDownload(`${base}/${id}/attachment`, detail.file_name).catch(e => setProblem(issue(e, "Không tải được file.").message))}>Tải file {detail.file_name}</PillButton>
      {detail.status === "APPROVED" && <p className="text-sm">Email: đã gửi {detail.email_counts.sent}, thất bại {detail.email_counts.failed}, chờ gửi {detail.email_counts.pending}. Tài khoản đã được cấp. Quản lý có thể thêm thành viên vào workspace khi cần.</p>}
      <TableScroll label="Danh sách nhân sự" minWidth={700}><table className="w-full"><thead><tr>{["Họ tên", "Email cá nhân", "Email công ty", "Vai trò", "Gửi email"].map(x => <th className={cellClass} key={x}>{x}</th>)}</tr></thead><tbody>{detail.items.map(p => <tr key={p.id ?? p.row_number}><td className={cellClass}>{name(p.last_name, p.middle_name, p.first_name)}</td><td className={cellClass}>{p.personal_email}</td><td className={cellClass}>{detail.status === "APPROVED" ? p.generated_email ?? "—" : "—"}</td><td className={cellClass}>{roleLabel(p.requested_role)}</td><td className={cellClass}>{detail.status === "APPROVED" ? emailNames[p.email_status] ?? p.email_status : "—"}</td></tr>)}</tbody></table></TableScroll>
      <div className="flex justify-end"><PillButton type="button" onClick={() => void load()}>Làm mới</PillButton></div>
    </>}
  </Modal>;
}

export function ManagerAccountRequests() {
  const router = useRouter();
  const params = useSearchParams();
  const rawId = params.get("request_id");
  const id = rawId && /^\d+$/.test(rawId) && Number.isSafeInteger(Number(rawId)) && Number(rawId) > 0 ? Number(rawId) : null;
  const [page, setPage] = useState(0);
  const [search, setSearch] = useState("");
  const [query, setQuery] = useState("");
  const [status, setStatus] = useState("");
  const [list, setList] = useState<List | null>(null);
  const [details, setDetails] = useState<Record<number, Detail>>({});
  const [stats, setStats] = useState<number[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);
  const [refresh, setRefresh] = useState(0);
  useEffect(() => {
    let active = true;
    void Promise.all([ticketList(page, query, status), ...["", "PENDING", "APPROVED", "REJECTED"].map(s => ticketList(0, "", s))])
      .then(async ([result, ...counts]) => {
        const rows = await Promise.allSettled(result.items.map(row => getDetail(row.id)));
        if (!active) return;
        setList(result); setStats(counts.map(x => x.total));
        setDetails(Object.fromEntries(rows.flatMap(r => r.status === "fulfilled" ? [[r.value.id, r.value]] : [])));
        setError(rows.some(r => r.status === "rejected") ? "Một số chi tiết chưa tải được. Hãy mở lại yêu cầu hoặc làm mới trang." : null);
      }).catch(e => { if (active) { setList(null); setStats(null); setError(issue(e, "Không tải được danh sách.").message); } });
    return () => { active = false; };
  }, [page, query, status, refresh]);
  function show(idValue: number | null) {
    const next = new URLSearchParams(params.toString());
    if (idValue) next.set("request_id", String(idValue)); else next.delete("request_id");
    router.replace(`/account-requests${next.size ? `?${next}` : ""}`, { scroll: false });
  }
  return <VehicSimPage crumbs={[{ label: "Yêu cầu cấp tài khoản" }]} showContext={false} hideMissingProjectError subtitle="Gửi và theo dõi yêu cầu cấp tài khoản nhân sự." actions={<PillButton type="button" variant="dark" onClick={() => setCreating(true)}>Tạo yêu cầu</PillButton>}>
    <ErrorNote message={error} />{message && <p role="status" className="text-sm text-vehicsim-primary">{message}</p>}
    <div className="grid grid-cols-2 gap-3 xl:grid-cols-4">{["Tổng yêu cầu", "Chờ duyệt", "Đã duyệt", "Từ chối"].map((label, i) => <StatCard key={label} label={label} value={stats?.[i] ?? "…"} />)}</div>
    <Card className="space-y-4 p-4"><form className="flex flex-wrap items-end gap-3" onSubmit={e => { e.preventDefault(); setPage(0); setQuery(search.trim()); }}><label className="text-sm font-semibold">Tìm kiếm<input className={`${inputClass} mt-1`} value={search} onChange={e => setSearch(e.target.value)} placeholder="Tiêu đề hoặc mô tả" /></label><label className="text-sm font-semibold">Trạng thái<select className={`${inputClass} mt-1`} value={status} onChange={e => { setPage(0); setStatus(e.target.value); }}><option value="">Tất cả</option><option value="PENDING">Chờ duyệt</option><option value="APPROVED">Đã duyệt</option><option value="REJECTED">Từ chối</option></select></label><PillButton type="submit">Tìm kiếm</PillButton></form>
      {!list && !error && <p role="status">Đang tải danh sách…</p>}{list?.items.length === 0 && <EmptyState title="Không có yêu cầu phù hợp" />}
      {!!list?.items.length && <TableScroll label="Danh sách yêu cầu cấp tài khoản" minWidth={900}><table className="w-full"><thead><tr>{["Mã yêu cầu", "Tiêu đề", "Số tài khoản", "Đã tạo", "Tiến độ email", "Ngày gửi", "Trạng thái", ""].map((x, i) => <th className={cellClass} key={i}>{x}</th>)}</tr></thead><tbody>{list.items.map(row => { const d = details[row.id]; return <tr key={row.id}><td className={cellClass}>#{row.id}</td><td className={cellClass}>{row.title}</td><td className={cellClass}>{d?.items.length ?? "—"}</td><td className={cellClass}>{d?.created_count ?? "—"}</td><td className={cellClass}>{d && row.status === "APPROVED" ? `${d.email_counts.sent} đã gửi · ${d.email_counts.failed} lỗi · ${d.email_counts.pending} chờ` : "—"}</td><td className={cellClass}>{fmt.date(row.created_date)}</td><td className={cellClass}>{statusNames[row.status] ?? row.status}</td><td className={cellClass}><PillButton type="button" onClick={() => show(row.id)}>Xem chi tiết</PillButton></td></tr>; })}</tbody></table></TableScroll>}
      {list && list.total > pageSize && <Pagination page={page + 1} pages={Math.ceil(list.total / pageSize)} onPage={p => setPage(p - 1)} />}
    </Card>
    {creating && <CreateRequest onClose={() => setCreating(false)} onCreated={() => { setCreating(false); setMessage("Đã gửi yêu cầu cấp tài khoản."); setPage(0); setRefresh(x => x + 1); }} />}
    {id && <TicketDetails key={id} id={id} onClose={() => show(null)} />}
  </VehicSimPage>;
}
