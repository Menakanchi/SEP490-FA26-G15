"use client";

import { useEffect, useMemo, useState } from "react";
import { Car, Plus, RefreshCw, Search, X } from "lucide-react";
import { adminApi, type AdminRow } from "@/services/admin";
import { useAdminDialog } from "./useAdminDialog";
import { AdminDetailDialog, detailValue } from "./AdminDetailDialog";
import styles from "./AdminTable.module.css";
import editor from "./AdminEditor.module.css";

const message = (error: unknown) => error instanceof Error ? error.message : "Không thực hiện được thao tác. Hãy thử lại.";
const num = (value: unknown, unit = "") => value == null || value === "" ? "—" : `${String(value)}${unit ? " " + unit : ""}`;
/** ADR-080: "Ẩn" là is_hidden; is_supported = false nghĩa là chỉ để xem (vẫn hiện trong danh mục, không cho project chọn). */
const visible = (row: AdminRow) => !(row.is_hidden === true || row.is_hidden === 1);
const selectable = (row: AdminRow) => row.is_supported === true || row.is_supported === 1;
const nameOf = (row: AdminRow) => String(row.display_name || row.name || row.carla_blueprint_id || `Xe #${row.id}`);

/** Trường của form thêm mẫu xe; thông số chỉ nhập lúc tạo, không sửa được sau đó (ADR-077). */
const SPEC_FIELDS: { key: string; label: string; unit?: string; required?: boolean; step?: string }[] = [
  { key: "length_m", label: "Dài", unit: "m", required: true, step: "0.001" },
  { key: "width_m", label: "Rộng", unit: "m", required: true, step: "0.001" },
  { key: "height_m", label: "Cao", unit: "m", required: true, step: "0.001" },
  { key: "mass_kg", label: "Khối lượng", unit: "kg", required: true, step: "0.01" },
  { key: "max_brake_decel_mps2", label: "Giảm tốc phanh tối đa", unit: "m/s²", required: true, step: "0.01" },
  { key: "carla_full_brake_decel_mps2", label: "Giảm tốc phanh 100% đo trên CARLA", unit: "m/s²", step: "0.01" },
  { key: "max_speed_mps", label: "Tốc độ tối đa", unit: "m/s", step: "0.01" },
  { key: "wheelbase_m", label: "Chiều dài cơ sở", unit: "m", step: "0.001" },
  { key: "drag_coefficient", label: "Hệ số cản", step: "0.001" },
  { key: "tire_friction", label: "Ma sát lốp", step: "0.01" },
  { key: "max_brake_torque_nm", label: "Mô-men phanh tối đa", unit: "N·m", step: "0.01" },
  { key: "center_of_mass_x", label: "Trọng tâm x", unit: "m", step: "0.001" },
  { key: "center_of_mass_y", label: "Trọng tâm y", unit: "m", step: "0.001" },
  { key: "center_of_mass_z", label: "Trọng tâm z", unit: "m", step: "0.001" },
];

function VehicleForm({ row, returnFocusTo, onCancel, onSaved }: { row: AdminRow | null; returnFocusTo?: HTMLElement | null; onCancel: () => void; onSaved: (name: string) => void }) {
  const dialog = useAdminDialog({ returnFocusTo, onEscape: onCancel });
  const [values, setValues] = useState<Record<string, string>>(() => ({ carla_blueprint_id: "", display_name: row ? String(row.display_name ?? "") : "", num_wheels: "4" }));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const set = (key: string, value: string) => setValues(current => ({ ...current, [key]: value }));

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true); setError("");
    try {
      if (row) {
        await adminApi.vehicleRename(row.id, values.display_name.trim() || null);
        onSaved(values.display_name.trim() || nameOf(row));
      } else {
        const body: Record<string, unknown> = { carla_blueprint_id: values.carla_blueprint_id.trim(), display_name: values.display_name.trim() || null, num_wheels: Number(values.num_wheels) };
        for (const field of SPEC_FIELDS) body[field.key] = values[field.key]?.trim() ? Number(values[field.key]) : null;
        const saved = await adminApi.vehicleCreate(body);
        onSaved(nameOf(saved));
      }
    } catch (err) { setError(message(err)); }
    finally { setBusy(false); }
  }

  return <dialog {...dialog} className={editor.dialog} aria-modal="true" aria-busy={busy} aria-labelledby="admin-vehicle-form-title">
    <div className={editor.shell}>
      <header className={editor.header}>
        <div><p className={editor.eyebrow}>QUẢN LÝ MODEL XE</p><h2 id="admin-vehicle-form-title">{row ? "Đổi tên hiển thị" : "Thêm mới"} · Model xe</h2><p>{row ? `${String(row.carla_blueprint_id)} · ID #${row.id}. Thông số vật lý không sửa được để các lượt chạy cũ tái lập đúng.` : "Nhập đủ thông số; sau khi tạo chỉ đổi được tên hiển thị."}</p></div>
        <button type="button" className={editor.close} aria-label="Đóng biểu mẫu" disabled={busy} onClick={onCancel}><X size={19} aria-hidden="true" /></button>
      </header>
      <div className={editor.body}>
        {error && <p role="alert" className={editor.error}>{error}</p>}
        <form id="admin-vehicle-form" onSubmit={event => void submit(event)} noValidate={false}>
          <fieldset disabled={busy} className={editor.fieldset}>
            <legend><Car size={16} aria-hidden="true" />Thông tin model</legend>
            <div className={editor.fields}>
              {!row && <div className={editor.wide}><label htmlFor="vehicle-blueprint">Blueprint CARLA *</label><input id="vehicle-blueprint" required maxLength={100} pattern="vehicle\.[a-z0-9_]+\.[a-z0-9_]+" placeholder="vehicle.tesla.model3" value={values.carla_blueprint_id} onChange={event => set("carla_blueprint_id", event.target.value)} autoComplete="off" /></div>}
              <div className={editor.wide}><label htmlFor="vehicle-name">Tên hiển thị</label><input id="vehicle-name" maxLength={150} placeholder="Để trống thì dùng blueprint" value={values.display_name} onChange={event => set("display_name", event.target.value)} autoComplete="off" /></div>
              {!row && <div><label htmlFor="vehicle-wheels">Số bánh *</label><select id="vehicle-wheels" value={values.num_wheels} onChange={event => set("num_wheels", event.target.value)}>{["2", "4", "6"].map(value => <option key={value} value={value}>{value}</option>)}</select></div>}
            </div>
          </fieldset>
          {!row && <fieldset disabled={busy} className={editor.fieldset}>
            <legend>Thông số vật lý</legend>
            <p className={editor.hint}>Các trường có dấu * là bắt buộc. Trọng tâm nhập đủ x, y, z hoặc để trống cả ba.</p>
            <div className={editor.fields}>
              {SPEC_FIELDS.map(field => <div key={field.key}>
                <label htmlFor={"vehicle-" + field.key}>{field.label}{field.unit ? ` (${field.unit})` : ""}{field.required ? " *" : ""}</label>
                <input id={"vehicle-" + field.key} type="number" inputMode="decimal" step={field.step} required={field.required} value={values[field.key] ?? ""} onChange={event => set(field.key, event.target.value)} />
              </div>)}
            </div>
          </fieldset>}
        </form>
      </div>
      <footer className={editor.footer}>
        <button type="button" className={editor.button} disabled={busy} onClick={onCancel}>Hủy</button>
        <button type="submit" form="admin-vehicle-form" className={editor.primary} disabled={busy}>{busy ? "Đang lưu…" : row ? "Lưu tên" : "Tạo model"}</button>
      </footer>
    </div>
  </dialog>;
}

/** ADR-077: ADMIN quản lý model xe — thêm, đổi tên, ẩn / hiện; không xoá, không sửa thông số. */
export function AdminVehiclesTable() {
  const [rows, setRows] = useState<AdminRow[] | null>(null);
  const [loadError, setLoadError] = useState("");
  const [revision, setRevision] = useState(0);
  const [query, setQuery] = useState({ draft: "", applied: "" });
  const [status, setStatus] = useState("");
  const [detail, setDetail] = useState<AdminRow | undefined>(undefined);
  const [form, setForm] = useState<AdminRow | null | undefined>(undefined);
  const [returnFocusTo, setReturnFocusTo] = useState<HTMLElement | null>(null);
  const [opening, setOpening] = useState<number | null>(null);
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    let live = true;
    adminApi.vehicles()
      .then(list => { if (live) { setRows(list); setLoadError(""); } })
      .catch(error => { if (live) setLoadError(message(error)); });
    return () => { live = false; };
  }, [revision]);

  const shown = useMemo(() => (rows ?? []).filter(row => {
    const q = query.applied.toLowerCase();
    return (!q || `${row.display_name ?? ""} ${row.carla_blueprint_id ?? ""}`.toLowerCase().includes(q))
      && (!status || (status === "VISIBLE") === visible(row));
  }), [rows, query.applied, status]);

  async function open(row: AdminRow, target: HTMLElement) {
    if (opening !== null) return;
    setReturnFocusTo(target); setOpening(row.id); setActionError(""); setNotice("");
    try { setDetail(await adminApi.vehicleDetail(row.id)); }
    catch (error) { setActionError(message(error)); }
    finally { setOpening(null); }
  }
  async function toggle(row: AdminRow) {
    const hide = visible(row);
    if (!window.confirm(hide
      ? `Ẩn model “${nameOf(row)}”? Model sẽ biến khỏi danh mục phương tiện và lựa chọn xe của mọi role khác; project / lượt chạy đang dùng giữ nguyên.`
      : `Hiện lại model “${nameOf(row)}” cho mọi role?`)) return;
    setDetail(undefined); setActionError(""); setNotice("");
    try { await adminApi.vehicleVisibility(row.id, hide); setNotice(`${hide ? "Đã ẩn" : "Đã hiện lại"} model ${nameOf(row)}.`); setRevision(value => value + 1); }
    catch (error) { setActionError(message(error)); }
  }
  function saved(name: string) { setForm(undefined); setNotice(`Đã lưu model ${name}.`); setRevision(value => value + 1); }

  return <div className={styles.list}>
    <section aria-labelledby="admin-vehicles-list-title" className={styles.filters}>
      <div className={styles.listHeader}>
        <div><h2 id="admin-vehicles-list-title">Danh sách model xe</h2><p>Thêm, đổi tên hoặc ẩn model xe. Model đã ẩn không hiện với các role khác; không xoá và không sửa thông số.</p></div>
        <button className={styles.primary} onClick={event => { setReturnFocusTo(event.currentTarget); setForm(null); setNotice(""); setActionError(""); }}><Plus size={16} aria-hidden="true" />Thêm mới</button>
      </div>
      <div className={styles.toolbar}>
        <form className={styles.search} onSubmit={event => { event.preventDefault(); setQuery(current => ({ ...current, applied: current.draft.trim() })); }}>
          <label htmlFor="admin-vehicles-search">Tìm kiếm</label>
          <div><span className={styles.searchInput}><Search size={16} aria-hidden="true" /><input id="admin-vehicles-search" type="search" maxLength={100} value={query.draft} onChange={event => setQuery(current => ({ ...current, draft: event.target.value }))} placeholder="Tên hoặc blueprint" /></span><button type="submit" className={styles.button}>Tìm</button></div>
        </form>
        <label><span id="admin-vehicles-status-label">Trạng thái</span><select aria-labelledby="admin-vehicles-status-label" value={status} onChange={event => setStatus(event.target.value)}><option value="">Tất cả trạng thái</option><option value="VISIBLE">Đang hiện</option><option value="HIDDEN">Đã ẩn</option></select></label>
      </div>
    </section>
    {actionError && <p role="alert" className={styles.error}>{actionError}</p>}
    {notice && <p role="status" className={styles.success}>{notice}</p>}
    <section aria-labelledby="admin-vehicles-results-title" className={styles.results}>
      <div className={styles.resultsHeader}><h2 id="admin-vehicles-results-title">Kết quả tra cứu</h2><button className={styles.button} disabled={!rows && !loadError} onClick={() => { setRows(null); setRevision(value => value + 1); }}><RefreshCw size={14} aria-hidden="true" />Làm mới danh sách</button></div>
      {loadError ? <div role="alert" className={styles.error}><p>{loadError}</p><button className={styles.button} onClick={() => setRevision(value => value + 1)}>Thử lại</button></div>
        : !rows ? <p role="status" className={styles.state}>Đang tải danh sách model xe…</p>
          : shown.length === 0 ? <div className={styles.empty}><Car size={28} aria-hidden="true" /><h3>{rows.length ? "Không có model phù hợp." : "Chưa có model xe"}</h3></div>
            : <div className={styles.tableRegion} role="region" aria-label="Bảng model xe, cuộn ngang" tabIndex={0}>
              <table><caption className={styles.srOnly}>Danh sách model xe</caption>
                <thead><tr><th scope="col">Model</th><th scope="col">Kích thước (D × R × C)</th><th scope="col">Khối lượng</th><th scope="col">Đang dùng</th><th scope="col">Trạng thái</th></tr></thead>
                <tbody>{shown.map(row => <tr key={row.id}>
                  <th scope="row"><button type="button" className={styles.name} aria-label={`Xem chi tiết model ${nameOf(row)}`} aria-busy={opening === row.id} disabled={opening !== null} onClick={event => void open(row, event.currentTarget)}>{nameOf(row)}</button><span className={styles.email}>{String(row.carla_blueprint_id)} · ID #{row.id}</span></th>
                  <td>{num(row.length_m)} × {num(row.width_m)} × {num(row.height_m)} m</td>
                  <td>{num(row.mass_kg, "kg")}</td>
                  <td>{String(row.project_count ?? 0)} project · {String(row.total_run_count ?? 0)} lượt chạy</td>
                  <td><span className={`${styles.status} ${visible(row) ? styles.active : styles.inactive}`}>{visible(row) ? "Đang hiện" : "Đã ẩn"}</span>{!selectable(row) && <small className={styles.email}>Chỉ xem, project không chọn được</small>}</td>
                </tr>)}</tbody>
              </table>
            </div>}
    </section>
    {detail && <AdminDetailDialog
      labelId="admin-vehicle-detail-title"
      eyebrow="CHI TIẾT MODEL XE"
      title={nameOf(detail)}
      subtitle={`${String(detail.carla_blueprint_id)} · ID #${detail.id} · ${visible(detail) ? "Đang hiện" : "Đã ẩn"}${selectable(detail) ? "" : " · Chỉ xem"}`}
      returnFocusTo={returnFocusTo}
      onClose={() => setDetail(undefined)}
      sections={[
        { title: "Kích thước và khối lượng", items: [
          { label: "Dài × rộng × cao", value: `${num(detail.length_m)} × ${num(detail.width_m)} × ${num(detail.height_m)} m` },
          { label: "Số bánh", value: detailValue(detail.num_wheels) },
          { label: "Khối lượng", value: num(detail.mass_kg, "kg") },
          { label: "Đang dùng", value: `${String(detail.project_count ?? 0)} project · ${String(detail.total_run_count ?? 0)} lượt chạy` },
        ] },
        { title: "Phanh và động lực học", items: [
          { label: "Giảm tốc phanh tối đa", value: num(detail.max_brake_decel_mps2, "m/s²") },
          { label: "Giảm tốc phanh 100% (CARLA)", value: num(detail.carla_full_brake_decel_mps2, "m/s²") },
          ...physicsItems(detail.physics),
        ] },
      ]}
      actions={<>
        <button type="button" className={editor.button} onClick={() => void toggle(detail)}>{visible(detail) ? "Ẩn model" : "Hiện lại"}</button>
        <button type="button" className={editor.primary} onClick={() => { const row = detail; setDetail(undefined); setForm(row); }}>Đổi tên</button>
      </>}
    />}
    {form !== undefined && <VehicleForm row={form} returnFocusTo={returnFocusTo} onCancel={() => setForm(undefined)} onSaved={saved} />}
  </div>;
}

function physicsItems(physics: unknown) {
  const p = (physics && typeof physics === "object" ? physics : {}) as Record<string, unknown>;
  const com = p.center_of_mass_m as { x: number; y: number; z: number } | null | undefined;
  return [
    { label: "Tốc độ tối đa", value: num(p.max_speed_mps, "m/s") },
    { label: "Chiều dài cơ sở", value: num(p.wheelbase_m, "m") },
    { label: "Hệ số cản", value: num(p.drag_coefficient) },
    { label: "Ma sát lốp", value: num(p.tire_friction) },
    { label: "Mô-men phanh tối đa", value: num(p.max_brake_torque_nm, "N·m") },
    { label: "Trọng tâm (x, y, z)", value: com ? `${com.x}, ${com.y}, ${com.z} m` : "—" },
  ];
}
