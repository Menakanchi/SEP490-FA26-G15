"use client";

import { useEffect, useState } from "react";
import { ErrorNote, PillButton } from "@/components/VehicSimUi";
import { vehicsimApi } from "@/services/vehicsim";
import type { ProjectItem, VehicleOption } from "@/types/vehicsim";

/**
 * Sửa / lưu trữ / xóa một project của workspace (Manager, ADR-079). `startDeleting` mở sẵn bước xác nhận xóa;
 * `onDeleted` (nếu có) được gọi thay cho `onChanged` sau khi xóa, vì project không còn để tải lại.
 */
export function WorkspaceProjectManagement({ workspaceId, projectId, onClose, onChanged, onDeleted, startDeleting = false }: {
  workspaceId: number; projectId: number; onClose: () => void; onChanged: (message: string) => void;
  onDeleted?: (message: string) => void; startDeleting?: boolean;
}) {
  const [project, setProject] = useState<ProjectItem | null>(null);
  const [vehicles, setVehicles] = useState<VehicleOption[]>([]);
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [vehicle, setVehicle] = useState<number | "">("");
  const [confirmation, setConfirmation] = useState("");
  const [deleting, setDeleting] = useState(startDeleting);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let current = true;
    Promise.all([vehicsimApi.workspaceProject(workspaceId, projectId), vehicsimApi.workspaceProjectVehicles(workspaceId)])
      .then(([item, options]) => {
        if (!current) return;
        setProject(item); setVehicles(options); setName(item.name); setDescription(item.description ?? "");
        setVehicle(item.vehicle_id ?? "");
      })
      .catch(err => { if (current) setError(err instanceof Error ? err.message : "Không tải được project"); });
    return () => { current = false; };
  }, [workspaceId, projectId]);

  async function save(e: React.FormEvent) {
    e.preventDefault();
    if (!project || busy) return;
    setBusy(true); setError(null);
    try {
      await vehicsimApi.updateWorkspaceProject(workspaceId, projectId, {
        name: name.trim(), description, carla_vehicle_model_id: vehicle === "" ? undefined : vehicle,
      });
      onChanged("Đã cập nhật project.");
    } catch (e) { setError(e instanceof Error ? e.message : "Không cập nhật được project"); }
    finally { setBusy(false); }
  }
  async function changeStatus() {
    if (!project || busy) return;
    const archive = project.status === "ACTIVE";
    if (!window.confirm(`Bạn muốn ${archive ? "lưu trữ" : "mở lại"} project “${project.name}”?`)) return;
    setBusy(true); setError(null);
    try {
      await vehicsimApi.setWorkspaceProjectArchived(workspaceId, projectId, archive);
      onChanged(archive ? "Đã lưu trữ project." : "Đã mở lại project.");
    } catch (e) { setError(e instanceof Error ? e.message : "Không đổi được trạng thái project"); }
    finally { setBusy(false); }
  }
  async function remove() {
    if (!project || busy || confirmation !== project.name) return;
    setBusy(true); setError(null);
    try {
      const result = await vehicsimApi.deleteWorkspaceProject(workspaceId, projectId, confirmation);
      const failed = result?.cleanup_failed_run_ids ?? [];
      (onDeleted ?? onChanged)(failed.length ? `Đã xóa project; còn ${failed.length} lượt chờ dọn file.` : "Đã xóa project.");
    } catch (e) { setError(e instanceof Error ? e.message : "Không xóa được project"); }
    finally { setBusy(false); }
  }
  return <section aria-label="Quản lý project" className="flex flex-col gap-3 rounded-xl border border-vehicsim-line bg-vehicsim-soft p-4">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h3 className="font-bold">Quản lý project{project ? `: ${project.name}` : ""}</h3>
      <PillButton onClick={onClose} disabled={busy}>Đóng</PillButton>
    </div>
    <ErrorNote message={error} />
    {!project && !error && <p role="status">Đang tải project…</p>}
    {project && <>
      {project.status === "ACTIVE" && <form onSubmit={save} className="flex flex-col gap-3">
        <label className="flex flex-col gap-1 text-sm">Tên project
          <input className="rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-2" maxLength={150} required value={name} onChange={e => setName(e.target.value)} />
        </label>
        <label className="flex flex-col gap-1 text-sm">Mô tả
          <textarea className="rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-2" maxLength={2000} value={description} onChange={e => setDescription(e.target.value)} />
        </label>
        <label className="flex flex-col gap-1 text-sm">Phương tiện
          <select className="rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-2" value={vehicle} onChange={e => setVehicle(e.target.value ? Number(e.target.value) : "")} disabled={project.run_count > 0}>
            {vehicle === "" && <option value="">Chưa chọn xe</option>}
            {vehicles.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
          </select>
        </label>
        {project.run_count > 0 && <p className="text-sm">Không thể đổi xe vì project đã có lượt chạy.</p>}
        <div><PillButton type="submit" variant="dark" disabled={busy || !name.trim()}>Lưu thay đổi</PillButton></div>
      </form>}
      <div className="flex flex-wrap gap-2">
        <PillButton onClick={() => void changeStatus()} disabled={busy}>{project.status === "ACTIVE" ? "Lưu trữ" : "Mở lại"}</PillButton>
        <PillButton onClick={() => setDeleting(!deleting)} disabled={busy}>{deleting ? "Hủy xóa" : "Xóa project"}</PillButton>
      </div>
      {deleting && <div className="flex flex-col gap-2">
        <p className="text-sm">Xóa project và dữ liệu liên quan; task vẫn được giữ nhưng không còn gắn project. Project có báo cáo công việc không thể xóa. Nhập chính xác tên “{project.name}” để xác nhận.</p>
        <label className="flex flex-col gap-1 text-sm">Tên project xác nhận
          <input className="rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface px-3 py-2" value={confirmation} onChange={e => setConfirmation(e.target.value)} />
        </label>
        <div><PillButton disabled={busy || confirmation !== project.name} onClick={() => void remove()}>Xác nhận xóa</PillButton></div>
      </div>}
    </>}
  </section>;
}
