import { apiRequest } from "@/services/api";

export type AdminResource = "users" | "workspaces" | "tech-references";
export type AdminRow = { id: number; [key: string]: string | number | boolean | null };
export type AdminPageData = { items: AdminRow[]; total: number; page: number; page_size: number };
const base = "/vehicsim/admin";
export const adminApi = {
  list(resource: AdminResource, query: URLSearchParams) {
    return apiRequest<AdminPageData>(`${base}/${resource}?${query}`);
  },
  detail(resource: AdminResource, id: number) {
    return apiRequest<AdminRow>(`${base}/${resource}/${id}`);
  },
  save(resource: AdminResource, id: number | null, body: Record<string, unknown>) {
    return apiRequest<AdminRow>(`${base}/${resource}${id === null ? "" : `/${id}`}`, {
      method: id === null ? "POST" : "PUT", body: JSON.stringify(body),
    });
  },
  workspaceMembers(id: number) {
    return apiRequest<AdminRow[]>(`${base}/workspaces/${id}/members`);
  },
  /** ADR-077: model xe — danh sách gồm cả model đã ẩn; chỉ thêm, đổi tên, ẩn / hiện. */
  vehicles() {
    return apiRequest<AdminRow[]>(`${base}/vehicles`);
  },
  vehicleDetail(id: number) {
    return apiRequest<AdminRow & { physics?: Record<string, unknown> }>(`${base}/vehicles/${id}`);
  },
  vehicleCreate(body: Record<string, unknown>) {
    return apiRequest<AdminRow>(`${base}/vehicles`, { method: "POST", body: JSON.stringify(body) });
  },
  vehicleRename(id: number, displayName: string | null) {
    return apiRequest<AdminRow>(`${base}/vehicles/${id}`, { method: "PUT", body: JSON.stringify({ display_name: displayName }) });
  },
  vehicleVisibility(id: number, hidden: boolean) {
    return apiRequest<AdminRow>(`${base}/vehicles/${id}/${hidden ? "hide" : "show"}`, { method: "POST" });
  },
  workspaceStatus(id: number, archived: boolean) {
    return apiRequest<AdminRow>(`${base}/workspaces/${id}/${archived ? "archive" : "restore"}`, { method: "POST" });
  },
};
