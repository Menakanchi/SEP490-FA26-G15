"use client";

import { useCallback, useEffect, useState } from "react";
import { apiRequest } from "@/services/api";
import styles from "./AdminTable.module.css";

type Request = {
  id: number; workspace_name: string; user_name: string; user_email: string;
  manager_email: string; requested_role: "ENGINEER" | "REVIEWER"; created_date: string;
};

export function WorkspaceRoleRequests() {
  const [items, setItems] = useState<Request[] | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState<number | null>(null);
  const [notice, setNotice] = useState("");
  const load = useCallback(async () => {
    try {
      setItems(await apiRequest<Request[]>("/vehicsim/admin/workspace-role-requests"));
      setError("");
    } catch (e) { setError(e instanceof Error ? e.message : "Không tải được yêu cầu."); }
  }, []);
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- tải yêu cầu khi mở trang quản trị
    void load();
  }, [load]);
  async function decide(item: Request, approve: boolean) {
    const action = approve ? "duyệt" : "từ chối";
    if (!window.confirm(`Bạn muốn ${action} yêu cầu cho ${item.user_email} tại ${item.workspace_name}?`)) return;
    setBusy(item.id); setError(""); setNotice("");
    try {
      await apiRequest(`/vehicsim/admin/workspace-role-requests/${item.id}/decision`, {
        method: "POST", body: JSON.stringify({ approve }),
      });
      setNotice(approve ? "Đã duyệt và thêm thành viên." : "Đã từ chối yêu cầu.");
      await load();
    } catch (e) { setError(e instanceof Error ? e.message : "Không xử lý được yêu cầu."); }
    finally { setBusy(null); }
  }
  return <section className={styles.filters} aria-labelledby="role-requests-title">
    <div className={styles.listHeader}>
      <div><h2 id="role-requests-title">Yêu cầu cấp vai trò</h2><p>Manager đề nghị thêm Experiencer; Admin duyệt trước khi cấp vai trò và thêm thành viên. Hiển thị tối đa 100 yêu cầu chờ lâu nhất.</p></div>
      <button className={styles.button} onClick={() => void load()}>Tải lại</button>
    </div>
    {error && <p className={styles.error} role="alert">{error}</p>}
    {notice && <p className={styles.success} role="status">{notice}</p>}
    {items === null ? <p role="status">Đang tải yêu cầu…</p> : items.length === 0 ? <p>Không có yêu cầu đang chờ.</p> :
      <ul className="mt-4 flex flex-col gap-3">
        {items.map(item => <li key={item.id} className="flex flex-wrap items-center gap-3 rounded-lg border border-solid border-vehicsim-line p-3">
          <div className="min-w-0 flex-1 basis-full sm:basis-auto">
            <strong className="block break-words">{item.user_name}</strong>
            <span className="block break-all text-sm">{item.user_email}</span>
            <span className="block break-words text-sm">{item.workspace_name} · {item.requested_role === "ENGINEER" ? "Kỹ sư" : "Người duyệt"}</span>
            <span className="block break-all text-sm">Manager: {item.manager_email}</span>
          </div>
          <button className={styles.primary} disabled={busy !== null} onClick={() => void decide(item, true)}>Duyệt</button>
          <button className={styles.button} disabled={busy !== null} onClick={() => void decide(item, false)}>Từ chối</button>
        </li>)}
      </ul>}
  </section>;
}
