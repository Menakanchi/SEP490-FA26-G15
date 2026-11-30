"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { apiDownload, apiRequest } from "@/services/api";
import { useAdminDialog } from "./useAdminDialog";
import styles from "./AdminTable.module.css";
import editor from "./AdminEditor.module.css";
import requestStyles from "./AdminAccountRequests.module.css";

type Status = "PENDING" | "APPROVED" | "REJECTED";
type Counts = { sent: number; failed: number; pending: number };
type Item = {
  id: number; row_number: number; last_name: string; middle_name: string | null; first_name: string;
  personal_email: string; requested_role: string; generated_email: string | null;
  email_status: string; email_sent_at: string | null;
};
type Ticket = {
  id: number; title: string; description: string; requested_by_user_id: number; file_name: string;
  status: Status; decided_by_user_id: number | null; rejection_reason: string | null;
  created_date: string; decided_at: string | null; items: Item[]; created_count: number; email_counts: Counts;
};
type List = { items: Omit<Ticket, "items" | "created_count" | "email_counts">[]; total: number; page: number; size: number };
type Summary = { total: number; pending: number; approved: number; rejected: number };
const base = "/vehicsim/admin/account-requests";
const statusLabel: Record<Status, string> = { PENDING: "Chờ duyệt", APPROVED: "Đã duyệt", REJECTED: "Từ chối" };
const emailLabel: Record<string, string> = { PENDING: "Chờ gửi", SENT: "Đã gửi", FAILED: "Gửi thất bại" };
const roleLabel = (role: string) => role === "ENGINEER" ? "Kỹ sư" : role === "REVIEWER" ? "Người duyệt" : role;
const person = (item: Item) => [item.last_name, item.middle_name, item.first_name].filter(Boolean).join(" ");
const date = (value: string | null) => value ? new Date(value).toLocaleString("vi-VN") : "—";
const progress = (ticket: Ticket) => `${ticket.email_counts.sent} đã gửi · ${ticket.email_counts.pending} chờ · ${ticket.email_counts.failed} thất bại`;

/** An isolated list: the existing account table owns its own canonical URL and query parameters. */
export function AdminAccountRequests({ initialRequestId, onPendingCountChange, onApproved, onCloseRequest }: {
  initialRequestId?: number | null; onPendingCountChange?: (count: number) => void; onApproved?: () => void; onCloseRequest?: () => void;
}) {
  const [page, setPage] = useState(0), [status, setStatus] = useState(""), [draft, setDraft] = useState(""), [search, setSearch] = useState("");
  const [rows, setRows] = useState<Ticket[]>([]), [total, setTotal] = useState(0), [summary, setSummary] = useState<Summary | null>(null);
  const [loading, setLoading] = useState(true), [error, setError] = useState(""), [revision, setRevision] = useState(0);
  const [selected, setSelected] = useState<number | null>(initialRequestId ?? null);
  // eslint-disable-next-line react-hooks/set-state-in-effect -- open a notification target when its URL changes
  useEffect(() => { if (initialRequestId) setSelected(initialRequestId); }, [initialRequestId]);
  useEffect(() => {
    let live = true;
    const query = new URLSearchParams({ page: String(page), size: "20" });
    if (status) query.set("status", status);
    if (search) query.set("search", search);
    const count = (s?: string) => apiRequest<List>(`${base}?${new URLSearchParams({ page: "0", size: "1", ...(s ? { status: s } : {}) })}`);
    // eslint-disable-next-line react-hooks/set-state-in-effect -- load current filters from server
    setLoading(true); setError("");
    Promise.all([apiRequest<List>(`${base}?${query}`), count(), count("PENDING"), count("APPROVED"), count("REJECTED")])
      .then(async ([list, all, pending, approved, rejected]) => {
        const details = await Promise.all(list.items.map(item => apiRequest<Ticket>(`${base}/${item.id}`)));
        if (!live) return;
        setRows(details); setTotal(list.total);
        setSummary({ total: all.total, pending: pending.total, approved: approved.total, rejected: rejected.total });
        onPendingCountChange?.(pending.total);
      }).catch(() => { if (live) { setRows([]); setTotal(0); setSummary(null); setError("Không tải được yêu cầu. Vui lòng thử lại."); } })
      .finally(() => { if (live) setLoading(false); });
    return () => { live = false; };
  }, [page, status, search, revision, onPendingCountChange]);
  const refresh = () => setRevision(n => n + 1);
  return <div className={styles.list}>
    <section className={styles.filters}>
      <div className={styles.listHeader}><div><h2>Yêu cầu cấp tài khoản</h2><p>Kiểm tra và xử lý yêu cầu của quản lý.</p></div><button className={styles.button} onClick={refresh}>Làm mới</button></div>
      {summary && <p className="mt-4">Tổng yêu cầu: <strong>{summary.total}</strong> · Chờ duyệt: <strong>{summary.pending}</strong> · Đã duyệt: <strong>{summary.approved}</strong> · Từ chối: <strong>{summary.rejected}</strong></p>}
      <div className={styles.toolbar}>
        <form className={styles.search} onSubmit={e => { e.preventDefault(); setSearch(draft.trim()); setPage(0); }}><label htmlFor="account-request-admin-search">Tìm kiếm</label><div><span className={styles.searchInput}><input id="account-request-admin-search" value={draft} maxLength={255} onChange={e => setDraft(e.target.value)} placeholder="Tiêu đề hoặc mô tả" /></span><button className={styles.button}>Tìm</button></div></form>
        <label>Trạng thái<select value={status} onChange={e => { setStatus(e.target.value); setPage(0); }}><option value="">Tất cả trạng thái</option>{Object.entries(statusLabel).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
      </div>
    </section>
    {error && <p className={styles.error} role="alert">{error}</p>}
    <section className={styles.results}>
      {loading ? <p className={styles.state} role="status">Đang tải yêu cầu…</p> : !error && <>
        <div className={styles.tableRegion} role="region" aria-label="Danh sách yêu cầu cấp tài khoản" tabIndex={0}><table>
          <thead><tr><th>Mã yêu cầu</th><th>Tiêu đề</th><th>Manager gửi</th><th>Số tài khoản</th><th>Ngày gửi</th><th>Trạng thái</th><th>Kết quả gửi email</th><th className={styles.actions}>Chi tiết</th></tr></thead>
          <tbody>{rows.map(ticket => <tr key={ticket.id}><td>#{ticket.id}</td><td>{ticket.title}</td><td>Manager #{ticket.requested_by_user_id}</td><td>{ticket.items.length}</td><td>{date(ticket.created_date)}</td><td>{statusLabel[ticket.status]}</td><td>{ticket.status === "APPROVED" ? progress(ticket) : "—"}</td><td className={styles.actions}><button className={styles.button} onClick={() => setSelected(ticket.id)}>Xem chi tiết</button></td></tr>)}</tbody>
        </table></div>
        {!rows.length && !error && <p className={styles.empty}>Không có yêu cầu phù hợp.</p>}
        <div className={styles.pagination}><span>{total} yêu cầu · Trang {page + 1}/{Math.max(1, Math.ceil(total / 20))}</span><nav aria-label="Phân trang yêu cầu"><button className={styles.button} disabled={page === 0} onClick={() => setPage(p => p - 1)}>Trước</button><button className={styles.button} disabled={(page + 1) * 20 >= total} onClick={() => setPage(p => p + 1)}>Sau</button></nav></div>
      </>}
    </section>
    {selected !== null && <RequestDialog key={selected} id={selected} onClose={() => { setSelected(null); onCloseRequest?.(); refresh(); }} onChanged={() => { refresh(); onApproved?.(); }} />}
  </div>;
}

function RequestDialog({ id, onClose, onChanged }: { id: number; onClose: () => void; onChanged: () => void }) {
  const [ticket, setTicket] = useState<Ticket | null>(null), [error, setError] = useState(""), [notice, setNotice] = useState("");
  const [action, setAction] = useState<"approve" | "reject" | null>(null), [reason, setReason] = useState(""), [busy, setBusy] = useState(false);
  const mounted = useRef(true), inFlight = useRef(false);
  const modal = useAdminDialog({ onEscape: () => { if (!busy) onClose(); } });
  const load = useCallback(async (silent = false) => {
    try { const result = await apiRequest<Ticket>(`${base}/${id}`); if (mounted.current) { setTicket(result); if (!silent) setError(""); } }
    catch { if (mounted.current && !silent) setError("Không tải được chi tiết yêu cầu. Vui lòng thử lại."); }
  }, [id]);
  // eslint-disable-next-line react-hooks/set-state-in-effect -- load the selected ticket from the server
  useEffect(() => { mounted.current = true; void load(); return () => { mounted.current = false; }; }, [load]);
  useEffect(() => {
    if (ticket?.status !== "APPROVED" || !ticket.email_counts.pending) return;
    const timer = window.setInterval(() => { if (document.visibilityState === "visible") void load(true); }, 4000);
    return () => window.clearInterval(timer);
  }, [ticket?.status, ticket?.email_counts.pending, load]);
  async function decide() {
    if (!ticket || !action || inFlight.current || (action === "reject" && !reason.trim())) return;
    inFlight.current = true; setBusy(true); setError(""); setNotice("");
    try {
      await apiRequest(`${base}/${id}/${action}`, { method: "POST", ...(action === "reject" ? { body: JSON.stringify({ reason: reason.trim() }) } : {}) });
      setNotice(action === "approve" ? "Đã tạo tài khoản. Email đang được xử lý; vui lòng theo dõi trạng thái bên dưới." : "Đã từ chối yêu cầu.");
      setAction(null); await load(); onChanged();
    } catch {
      setError("Không xử lý được yêu cầu. Yêu cầu có thể đã được quản trị viên khác xử lý; dữ liệu đã được tải lại.");
      setAction(null); await load(true); onChanged();
    } finally { inFlight.current = false; if (mounted.current) setBusy(false); }
  }
  async function retry(itemId: number) {
    if (inFlight.current) return;
    inFlight.current = true; setBusy(true); setError(""); setNotice("");
    try { await apiRequest(`${base}/items/${itemId}/resend-email`, { method: "POST" }); setNotice("Email đã được xếp lại để gửi. Hãy theo dõi trạng thái."); await load(); onChanged(); }
    catch { setError("Không xếp lại được email. Vui lòng làm mới và thử lại."); await load(true); }
    finally { inFlight.current = false; if (mounted.current) setBusy(false); }
  }
  async function download() {
    try { await apiDownload(`${base}/${id}/attachment`, ticket?.file_name || `yeu-cau-${id}.xlsx`); }
    catch { setError("Không tải được file đính kèm."); }
  }
  return <dialog {...modal} className={`${editor.dialog} ${requestStyles.requestDialog}`} aria-modal="true" aria-labelledby="account-request-detail-title"><div className={editor.shell}>
    <header className={editor.header}><div><p className={editor.eyebrow}>YÊU CẦU CẤP TÀI KHOẢN</p><h2 id="account-request-detail-title">Yêu cầu #{id}</h2></div><button className={editor.close} disabled={busy} onClick={onClose} aria-label="Đóng">×</button></header>
    <div className={editor.body}>
      {error && <p className={styles.error} role="alert">{error}</p>}{notice && <p className={styles.success} role="status">{notice}</p>}
      {!ticket ? <p>Đang tải chi tiết…</p> : <>
        <h3>{ticket.title}</h3><p>{ticket.description}</p><p>Manager #{ticket.requested_by_user_id} · {date(ticket.created_date)} · {statusLabel[ticket.status]}</p>
        {ticket.decided_by_user_id && <p>Người xử lý: Admin #{ticket.decided_by_user_id} · {date(ticket.decided_at)}</p>}
        {ticket.rejection_reason && <p>Lý do từ chối: {ticket.rejection_reason}</p>}
        <p><button className={styles.button} onClick={() => void download()}>Tải file Excel gốc</button> <button className={styles.button} onClick={() => void load()}>Làm mới</button></p>
        {ticket.status === "PENDING" ? <p>Email công ty là dự kiến và có thể đổi nếu phát sinh trùng khi duyệt.</p> : ticket.status === "APPROVED" && <p>Đã tạo {ticket.created_count} tài khoản · {progress(ticket)}. “Đã gửi” nghĩa là máy chủ email đã tiếp nhận.</p>}
        <div className={styles.tableRegion} role="region" aria-label="Danh sách nhân sự" tabIndex={0}><table><thead><tr><th>STT</th><th>Họ tên</th><th>Email cá nhân</th><th>Email công ty {ticket.status === "PENDING" ? "dự kiến" : ""}</th><th>Vai trò</th><th>Trạng thái email</th></tr></thead><tbody>
          {ticket.items.map(item => <tr key={item.id}><td>{item.row_number}</td><td>{person(item)}</td><td>{item.personal_email}</td><td>{item.generated_email || "—"}</td><td>{roleLabel(item.requested_role)}</td><td>{ticket.status !== "APPROVED" ? "—" : <>{emailLabel[item.email_status] || "Chưa rõ"}{item.email_status === "SENT" && item.email_sent_at && <> · {date(item.email_sent_at)}</>}{item.email_status === "FAILED" && <> <button className={styles.button} disabled={busy} onClick={() => void retry(item.id)}>Gửi lại</button></>}</>}</td></tr>)}
        </tbody></table></div>
        {action === "approve" && <div role="alertdialog" aria-labelledby="approve-account-title" className={styles.filters}><h3 id="approve-account-title">Xác nhận duyệt</h3><p>Hệ thống sẽ tự động tạo {ticket.items.length} tài khoản và gửi thông tin đăng nhập tới email cá nhân tương ứng. Không thêm thành viên vào workspace.</p><button className={styles.primary} disabled={busy} onClick={() => void decide()}>Xác nhận duyệt</button> <button className={styles.button} disabled={busy} onClick={() => setAction(null)}>Hủy</button></div>}
        {action === "reject" && <div role="alertdialog" aria-labelledby="reject-account-title" className={styles.filters}><h3 id="reject-account-title">Từ chối yêu cầu</h3><label htmlFor="account-request-reason">Lý do từ chối</label><textarea id="account-request-reason" className="block w-full rounded border p-2" maxLength={10000} value={reason} onChange={e => setReason(e.target.value)} /><button className={styles.primary} disabled={busy || !reason.trim()} onClick={() => void decide()}>Xác nhận từ chối</button> <button className={styles.button} disabled={busy} onClick={() => setAction(null)}>Hủy</button></div>}
      </>}
    </div>
    <footer className={editor.footer}><button className={styles.button} disabled={busy} onClick={onClose}>Đóng</button>{ticket?.status === "PENDING" && !action && <><button className={styles.button} disabled={busy} onClick={() => setAction("reject")}>Từ chối</button><button className={styles.primary} disabled={busy} onClick={() => setAction("approve")}>Duyệt và tạo tài khoản</button></>}</footer>
  </div></dialog>;
}
