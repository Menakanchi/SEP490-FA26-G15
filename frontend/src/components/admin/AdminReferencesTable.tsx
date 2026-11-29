"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { useSearchParams } from "next/navigation";
import { Plus, RefreshCw, Search, BookOpen, X } from "lucide-react";
import { displayUnit } from "@/components/VehicSimUi";
import { adminApi, type AdminPageData, type AdminRow } from "@/services/admin";
import { readReferenceQuery, referenceErrorMessage, referenceListUrl, referenceQueryParams, REFERENCE_PAGE_SIZES, REFERENCE_KINDS, REFERENCE_SORTS, REFERENCE_STATUSES, type ReferenceListQuery } from "./adminReferences";
import styles from "./AdminTable.module.css";
import { AdminReferenceEditor } from "./AdminReferenceEditor";
import { workspaceDate } from "./adminWorkspacesQuery";
import reference from "./AdminReferences.module.css";
import { AdminDetailDialog, detailLink, detailValue } from "./AdminDetailDialog";

type Result = { key: string; data?: AdminPageData; error?: string };
const displayNumber = (value: unknown) => value == null ? "—" : String(value).replace(/(\.\d*?[1-9])0+$|\.0+$/, "$1");

function SearchForm({ value, onSearch }: { value: string; onSearch: (q: string) => void }) {
  const [search, setSearch] = useState({ applied: value, draft: value });
  // URL/history changes replace the applied query; refreshing it preserves the local draft and input.
  if (search.applied !== value) setSearch({ applied: value, draft: value });
  return <form className={styles.search} onSubmit={event => { event.preventDefault(); onSearch(search.draft.trim()); }}>
    <label htmlFor="admin-references-search">Tìm kiếm</label>
    <div><span className={styles.searchInput}><Search size={16} aria-hidden="true" /><input id="admin-references-search" aria-label="Từ khóa tìm kiếm" type="search" maxLength={100} value={search.draft} onChange={event => setSearch({ applied: value, draft: event.target.value })} placeholder="Tên hoặc mã" /></span><button type="submit" className={styles.button}>Tìm</button></div>
  </form>;
}

export function AdminReferencesTable() {
  const searchParams = useSearchParams(), raw = searchParams.toString();
  const query = useMemo(() => readReferenceQuery(new URLSearchParams(raw)), [raw]);
  const canonical = referenceQueryParams(query).toString(), request = referenceQueryParams(query, true).toString();
  const [result, setResult] = useState<Result>({ key: "" });
  const [revision, setRevision] = useState(0);
  const [editor, setEditor] = useState<AdminRow | null | undefined>(undefined);
  const [detail, setDetail] = useState<AdminRow | undefined>(undefined);
  const detailSequence = useRef(0);
  const [returnFocusTo, setReturnFocusTo] = useState<HTMLElement | null>(null);
  useEffect(() => () => { detailSequence.current++; }, []);
  const [openingId, setOpeningId] = useState<number | null>(null);
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");
  const noticeRef = useRef<HTMLParagraphElement>(null), noticeFocusPending = useRef(false);
  const key = `${request}|${revision}`;
  const current = result.key === key ? result : null;
  const loading = !current, data = current?.data;
  const totalPages = Math.max(1, Math.ceil((data?.total ?? 0) / query.page_size));
  const filtered = !!(query.q || query.role || query.status);

  useEffect(() => {
    if (notice && !loading && noticeFocusPending.current) {
      noticeFocusPending.current = false;
      noticeRef.current?.focus({ preventScroll: true });
      noticeRef.current?.scrollIntoView({ block: "center", behavior: "instant" });
    }
  }, [notice, loading]);

  useEffect(() => {
    if (window.location.pathname === "/admin/tech-references" && raw !== canonical && new URLSearchParams(window.location.search).toString() === raw) {
      window.history.replaceState(null, "", `/admin/tech-references${canonical ? `?${canonical}` : ""}`);
    }
  }, [raw, canonical]);

  useEffect(() => {
    let live = true;
    const params = new URLSearchParams(request), requested = readReferenceQuery(params);
    const isCurrent = () => live && window.location.pathname === "/admin/tech-references" && referenceQueryParams(readReferenceQuery(new URLSearchParams(window.location.search)), true).toString() === request;
    adminApi.list("tech-references", params).then(response => {
      if (!isCurrent()) return;
      if (!response || !Array.isArray(response.items) || !Number.isSafeInteger(response.total) || response.total < 0 || response.page !== requested.page || response.page_size !== requested.page_size || response.items.length > requested.page_size || response.items.length > response.total || response.items.some(row => !row || !Number.isSafeInteger(row.id) || row.id <= 0)) throw new Error("Dữ liệu danh sách không hợp lệ. Hãy thử tải lại.");
      const lastPage = Math.min(100000, Math.max(1, Math.ceil(response.total / requested.page_size)));
      if (requested.page > lastPage) {
        window.history.replaceState(null, "", referenceListUrl({ ...requested, page: lastPage }));
        return;
      }
      setResult({ key, data: response });
    }).catch(error => { if (isCurrent()) setResult({ key, error: referenceErrorMessage(error, "load") }); });
    return () => { live = false; };
  }, [request, key]);

  function change(patch: Partial<ReferenceListQuery>) {
    const next = { ...readReferenceQuery(new URLSearchParams(window.location.search)), ...patch };
    const url = referenceListUrl(next);
    if (url !== window.location.pathname + window.location.search) window.history.pushState(null, "", url);
    setActionError(""); setNotice("");
  }
  function reset() { change({ q: "", role: "", status: "", page: 1 }); }
  function search(q: string) {
    if (q !== readReferenceQuery(new URLSearchParams(window.location.search)).q) change({ q, page: 1 });
  }
  async function edit(id: number) {
    setOpeningId(id); setActionError(""); setNotice("");
    const sequence = ++detailSequence.current, scope = request;
    const current = () => sequence === detailSequence.current && window.location.pathname === "/admin/tech-references" && referenceQueryParams(readReferenceQuery(new URLSearchParams(window.location.search)), true).toString() === scope;
    try {
      const detail = await adminApi.detail("tech-references", id);
      if (!current()) return;
      if (!detail || detail.id !== id || typeof detail.ref_code !== "string" || typeof detail.ref_name !== "string" || !Object.hasOwn(REFERENCE_KINDS, String(detail.ref_type)) || (detail.ref_value != null && typeof detail.ref_value !== "string") || ![true, false, 0, 1].includes(detail.is_active as boolean | number)) throw new Error("Thông tin tài liệu kỹ thuật không khớp hoặc không đầy đủ. Hãy tải lại danh sách.");
      setDetail(detail);
    }
    catch (error) { if (current()) setActionError(referenceErrorMessage(error, "load")); }
    finally { if (sequence === detailSequence.current) setOpeningId(null); }
  }
  function saved(label: string) { noticeFocusPending.current = true; setEditor(undefined); setNotice(label); setRevision(value => value + 1); }

  return <div className={styles.list}>
    <section aria-labelledby="admin-references-list-title" className={styles.filters}>
      <div className={styles.listHeader}><div><h2 id="admin-references-list-title">Danh sách tài liệu kỹ thuật</h2><p>Tra cứu mã, tên, loại và trạng thái của tài liệu tham khảo.</p></div><button className={styles.primary} disabled={openingId !== null} onClick={event => { setReturnFocusTo(event.currentTarget); setEditor(null); setNotice(""); setActionError(""); }}><Plus size={16} aria-hidden="true" />Thêm mới</button></div>
      <div className={styles.toolbar}>
        <SearchForm value={query.q} onSearch={search} />
        <label><span id="admin-references-status-label">Trạng thái</span><select aria-labelledby="admin-references-status-label" value={query.status} onChange={event => change({ status: event.target.value, page: 1 })}><option value="">Tất cả trạng thái</option>{Object.entries(REFERENCE_STATUSES).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
        <label><span id="admin-references-role-label">Loại</span><select aria-labelledby="admin-references-role-label" value={query.role} onChange={event => change({ role: event.target.value, page: 1 })}><option value="">Tất cả loại</option>{Object.entries(REFERENCE_KINDS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
        <label><span id="admin-references-sort-label">Sắp xếp</span><select aria-labelledby="admin-references-sort-label" value={query.sort} onChange={event => change({ sort: event.target.value, page: 1 })}>{Object.entries(REFERENCE_SORTS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
      </div>
      {filtered && <div className={styles.chips} aria-label="Bộ lọc đang áp dụng">
        {query.q && <button onClick={() => change({ q: "", page: 1 })} aria-label={`Bỏ tìm kiếm: ${query.q}`}>Tìm: {query.q}<X size={13} aria-hidden="true" /></button>}
        {query.role && <button onClick={() => change({ role: "", page: 1 })} aria-label={"Bỏ lọc loại: " + REFERENCE_KINDS[query.role]}>{REFERENCE_KINDS[query.role]}<X size={13} aria-hidden="true" /></button>}
        {query.status && <button onClick={() => change({ status: "", page: 1 })} aria-label={"Bỏ lọc trạng thái: " + REFERENCE_STATUSES[query.status]}>{REFERENCE_STATUSES[query.status]}<X size={13} aria-hidden="true" /></button>}
        <button onClick={reset} className={styles.reset}>Xóa bộ lọc</button>
      </div>}
    </section>
    {actionError && <p role="alert" className={styles.error}>{actionError}</p>}
    {notice && <p id="admin-reference-notice" ref={noticeRef} tabIndex={-1} role="status" className={styles.success + " " + reference.feedback}><strong>Đã lưu tài liệu thành công.</strong><span>Tài liệu: {notice}</span>{loading ? <span>Đang tải lại danh sách…</span> : current?.error ? <span>Đã lưu dữ liệu nhưng chưa tải lại được danh sách. Hãy dùng nút Thử lại bên dưới.</span> : filtered && <span>Bộ lọc được giữ nguyên; tài liệu không còn khớp sẽ không xuất hiện trong kết quả.</span>}</p>}
    <section aria-labelledby="admin-references-results-title" className={styles.results}>
      <div className={styles.resultsHeader}><h2 id="admin-references-results-title">Kết quả tra cứu</h2><button className={styles.button} disabled={loading} onClick={() => { setActionError(""); setRevision(value => value + 1); }}><RefreshCw size={14} aria-hidden="true" />Làm mới danh sách</button></div>
      {loading ? <p role="status" className={styles.state}>Đang tải dữ liệu tài liệu kỹ thuật…</p> : current?.error ? <div role="alert" className={styles.error}><p>{current.error}</p><button className={styles.button} onClick={() => setRevision(value => value + 1)}>Thử lại</button></div> : data && <>
        <p className={styles.scrollHint}>Cuộn ngang khi cần để xem đầy đủ các cột.</p>
        <div className={styles.tableRegion} role="region" aria-label="Bảng tài liệu kỹ thuật, cuộn ngang" tabIndex={0}>
          <table><caption className={styles.srOnly}>Danh sách tài liệu kỹ thuật theo bộ lọc hiện tại</caption><thead><tr><th scope="col">Tài liệu</th><th scope="col">Loại</th><th scope="col">Giá trị / Đơn vị</th><th scope="col">Trạng thái</th><th scope="col">Cập nhật</th></tr></thead><tbody>
            {data.items.map(row => {
              const enabled = row.is_active === true || row.is_active === 1, disabled = row.is_active === false || row.is_active === 0;
              const openRow = (target: HTMLElement) => { if (openingId !== null) return; setReturnFocusTo(target); void edit(row.id); };
              return <tr key={row.id} className={styles.clickable} tabIndex={0} aria-label={"Xem chi tiết tài liệu " + row.ref_code} aria-busy={openingId === row.id} onClick={event => openRow(event.currentTarget)} onKeyDown={event => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); openRow(event.currentTarget); } }}>
                <th scope="row"><span className={styles.name}>{String(row.ref_name || "Tài liệu #" + row.id)}</span><span className={styles.email}>{String(row.ref_code ?? "—")} · ID #{row.id}</span></th>
                <td>{REFERENCE_KINDS[String(row.ref_type)] ?? "Chưa rõ"}</td>
                <td><span className={styles.name}>{displayNumber(row.ref_value)}</span><small className={styles.email}>{row.unit === "ratio" ? "không thứ nguyên" : displayUnit(row.unit == null ? null : String(row.unit)) || "—"}</small></td>
                <td><span className={styles.status + " " + (enabled ? styles.active : styles.inactive)}>{enabled ? "Đang bật" : disabled ? "Đã tắt" : "Chưa rõ"}</span></td>
                <td>{workspaceDate(row.updated_at)}</td>
              </tr>;
            })}
          </tbody></table>
        </div>
        {data.items.length === 0 && <div className={styles.empty}><BookOpen size={28} aria-hidden="true" /><h3>{data.total > 0 ? "Trang này chưa có tài liệu kỹ thuật" : filtered ? "Không có dữ liệu phù hợp." : "Chưa có tài liệu kỹ thuật"}</h3><p>{data.total > 0 ? "Danh sách có thể vừa thay đổi. Hãy làm mới để kiểm tra lại." : filtered ? "Thử từ khóa khác hoặc xóa bộ lọc để mở rộng kết quả." : "Tạo tài liệu kỹ thuật mới bằng nút Thêm mới."}</p>{filtered && <button className={styles.button} onClick={reset}>Xóa bộ lọc</button>}</div>}
        <div className={styles.pagination}>
          <span role="status"><span>{data.total.toLocaleString("vi-VN")} kết quả · Trang {query.page}/{totalPages}</span>{data.items.length > 0 && <small>Hiển thị {(query.page - 1) * query.page_size + 1}–{(query.page - 1) * query.page_size + data.items.length}</small>}</span>
          <div><label><span id="admin-references-page-size-label">Số dòng mỗi trang</span><select aria-labelledby="admin-references-page-size-label" value={query.page_size} onChange={event => change({ page_size: Number(event.target.value), page: 1 })}>{REFERENCE_PAGE_SIZES.map(size => <option key={size} value={size}>{size}</option>)}</select></label><nav aria-label="Phân trang tài liệu kỹ thuật"><button className={styles.button} disabled={query.page <= 1} onClick={() => change({ page: query.page - 1 })}>Trước</button><button className={styles.button} disabled={query.page >= totalPages || query.page >= 100000} onClick={() => change({ page: query.page + 1 })}>Sau</button></nav></div>
        </div>
      </>}
    </section>
    {detail && <AdminDetailDialog
      labelId="admin-reference-detail-title"
      eyebrow="CHI TIẾT TÀI LIỆU KỸ THUẬT"
      title={String(detail.ref_name || "Tài liệu #" + detail.id)}
      subtitle={String(detail.ref_code ?? "—") + " · ID #" + detail.id}
      returnFocusTo={returnFocusTo}
      onClose={() => setDetail(undefined)}
      sections={[
        { title: "Thông tin tài liệu", items: [
          { label: "Mã", value: detailValue(detail.ref_code) },
          { label: "Loại", value: REFERENCE_KINDS[String(detail.ref_type)] ?? detailValue(detail.ref_type) },
          { label: "Giá trị", value: displayNumber(detail.ref_value) },
          { label: "Đơn vị", value: detail.unit === "ratio" ? "không thứ nguyên" : displayUnit(detail.unit == null ? null : String(detail.unit)) || "—" },
          { label: "Trạng thái", value: detail.is_active === true || detail.is_active === 1 ? "Đang bật" : "Đã tắt" },
          { label: "Cập nhật", value: workspaceDate(detail.updated_at) },
          { label: "Mô tả", value: detailValue(detail.description), wide: true },
        ] },
        { title: "Nguồn tham khảo", items: [
          { label: "Loại nguồn", value: detailValue(detail.source_type) },
          { label: "Tiêu đề nguồn", value: detailValue(detail.source_title) },
          { label: "Tác giả", value: detailValue(detail.author) },
          { label: "Tổ chức", value: detailValue(detail.organization) },
          { label: "Năm xuất bản", value: detailValue(detail.publication_year) },
          { label: "Trang", value: detailValue(detail.page) },
          { label: "URL", value: detailLink(detail.url), wide: true },
          { label: "DOI", value: typeof detail.doi === "string" && detail.doi.trim() ? detailLink(/^https?:/i.test(detail.doi.trim()) ? detail.doi.trim() : "https://doi.org/" + detail.doi.trim(), detail.doi.trim()) : "—", wide: true },
        ] },
      ]}
      actions={<button type="button" className={styles.primary} onClick={() => { const row = detail; setDetail(undefined); setEditor(row); }}>Chỉnh sửa</button>}
    />}
    {editor !== undefined && <AdminReferenceEditor row={editor} returnFocusTo={returnFocusTo} onCancel={() => setEditor(undefined)} onSaved={saved} />}
  </div>;
}
