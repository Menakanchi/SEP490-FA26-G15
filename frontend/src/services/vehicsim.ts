/**
 * Client cho `/api/v1/vehicsim/*` — vòng MVP VehicSim (FE-12/14 + thiết lập tối thiểu FE-07/11).
 * Mọi request đi qua `apiRequest`, nên tự mang `Authorization: Bearer`.
 */

import { apiBlob, apiDownload, apiEventStream, apiRequest } from "@/services/api";
import type {
  AebVersion,
  AnalysisDataset,
  CarlaStatus,
  CarlaRun,
  CarlaRunProject,
  CarlaData,
  DecisionHistory,
  DescribeResult,
  FailureDetail,
  FailureFilters,
  FailureList,
  FamilyItem,
  ScenarioCategoryInfo,
  FamilyRequest,
  FamilyVariantList,
  FamilyVersion,
  MemberTaskStatus,
  MyTask,
  MyWork,
  NotificationList,
  OptimizationRun,
  RiskLabel,
  OptimizationSelectionResult,
  OptimizationTrial,
  Playback,
  ProjectItem,
  ProjectMembers,
  ProjectOpenTask,
  ProjectJourney,
  ProjectList,
  ProjectRequest,
  ProjectStatus,
  RecommendationDetail,
  RecommendationItem,
  RegressionDetail,
  RegressionList,
  RegressionPreview,
  RegressionRequest,
  ReportSubmitRequest,
  ReviewDecision,
  TelemetrySummary,
  VehicSimContextData,
  VehicleDetail,
  VehicleOption,
  VehicleSummary,
  WorkspaceDetail,
  WorkspaceMember,
  WorkspaceMemberProfile,
  WorkspaceMemberCandidate,
  WorkspaceMemberRole,
  WorkspaceReport,
  WorkspaceSummary,
  WorkspaceTask,
  WorkspaceTaskRequest,
  SendChatMessageRequest,
  UpdateWorkspaceRequest,
  WorkspaceChatMessage,
  WorkspaceChatAttachmentItem,
} from "@/types/vehicsim";

/** Backend gửi `:ping` mỗi 10 s (WorkspaceChatHub.HEARTBEAT_SECONDS); im lặng quá ba nhịp coi là mất mạng ngầm và nối lại. */
export const CHAT_STREAM_IDLE_MS = 35_000;

function query(params: object): string {
  const q = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== "") q.set(key, String(value));
  }
  const s = q.toString();
  return s ? `?${s}` : "";
}

export const vehicsimApi = {
  analysisRuns: (filters: import("@/types/vehicsim").AnalysisFilters, page = 1, pageSize = 30) =>
    apiRequest<import("@/types/vehicsim").AnalysisDashboardData>(`/vehicsim/analysis/runs${query({...filters,page,page_size:pageSize})}`),
  analysisInspection: (id: number) => apiRequest<{run: import("@/types/vehicsim").AnalysisRun; detail: FailureDetail | null}>(`/vehicsim/analysis/runs/${id}`),
  createAnalysisSelection: (body: {scenario_id: number; baseline_id: number; optimization_run_ids: number[]; validation_run_ids: number[]; run_revisions: Record<string,string>}) =>
    apiRequest<import("@/types/vehicsim").AnalysisSelection>("/vehicsim/analysis/selections",{method:"POST",body:JSON.stringify(body)}),
  analysisHandoff: (id: number) => apiRequest<import("@/types/vehicsim").AnalysisSelection>(`/vehicsim/analysis/datasets/${id}/handoff`),
  context: () => apiRequest<VehicSimContextData>("/vehicsim/context"),
  reviewerProjects: () => apiRequest<VehicSimContextData["reviewer_projects"]>("/vehicsim/reviewer/projects"),

  projects: (params: { status?: ProjectStatus; q?: string; page?: number; pageSize?: number } = {}) =>
    apiRequest<ProjectList>(`/vehicsim/projects${query({ status: params.status, q: params.q || undefined, page: params.page, page_size: params.pageSize })}`),
  project: (id: number) => apiRequest<ProjectItem>(`/vehicsim/projects/${id}`),
  projectJourney: (id: number) => apiRequest<ProjectJourney>(`/vehicsim/projects/${id}/journey`),
  projectVehicles: () => apiRequest<VehicleOption[]>("/vehicsim/projects/vehicle-options"),
  createProject: (body: ProjectRequest) =>
    apiRequest<ProjectItem>("/vehicsim/projects", { method: "POST", body: JSON.stringify(body) }),
  updateProject: (id: number, body: ProjectRequest) =>
    apiRequest<ProjectItem>(`/vehicsim/projects/${id}`, { method: "PATCH", body: JSON.stringify(body) }),
  archiveProject: (id: number) => apiRequest<ProjectItem>(`/vehicsim/projects/${id}/archive`, { method: "POST" }),
  unarchiveProject: (id: number) => apiRequest<ProjectItem>(`/vehicsim/projects/${id}/unarchive`, { method: "POST" }),
  deleteProject: (id: number, confirmName: string) =>
    apiRequest<{ deleted: true; cleanup_failed_run_ids: number[] } | undefined>(`/vehicsim/projects/${id}`, { method: "DELETE", body: JSON.stringify({ confirm_name: confirmName }) }),
  adoptCandidate: (id: number, testId: number, reason: string) =>
    apiRequest<ProjectJourney>(`/vehicsim/projects/${id}/regressions/${testId}/adopt`, {
      method: "POST",
      body: JSON.stringify({ reason, confirmed: true }),
    }),

  // Phương tiện: danh mục mẫu xe CARLA, chỉ đọc
  vehicles: () => apiRequest<VehicleSummary[]>("/vehicsim/vehicles"),
  vehicle: (id: number) => apiRequest<VehicleDetail>(`/vehicsim/vehicles/${id}`),

  describe: (text: string) =>
    apiRequest<DescribeResult>("/vehicsim/scenarios/describe", { method: "POST", body: JSON.stringify({ text }) }),

  families: () => apiRequest<FamilyItem[]>("/vehicsim/families"),
  /** Chỉ xóa họ chưa có dữ liệu nghiệp vụ liên quan; backend kiểm tra lại trong transaction. */
  deleteFamily: (scenarioId: number) => apiRequest<void>(`/vehicsim/families/${scenarioId}`, { method: "DELETE" }),
  /** Danh mục category và category nào đã chạy được (ADR-050). */
  scenarioCategories: () => apiRequest<ScenarioCategoryInfo[]>("/vehicsim/scenario-categories"),
  createFamily: (body: FamilyRequest) =>
    apiRequest<{ scenario_id: number; code: string; variants: number; queued_runs?: number }>("/vehicsim/families", {
      method: "POST",
      body: JSON.stringify(body),
    }),
  /** Sửa họ: tạo bản gốc mới (v2, v3…) với không gian tham số mới; bản cũ và run của nó giữ nguyên. */
  createFamilyVersion: (scenarioId: number, body: FamilyRequest) =>
    apiRequest<{ scenario_id: number; code: string; version: number; variants: number; queued_runs?: number }>(
      `/vehicsim/families/${scenarioId}/versions`,
      { method: "POST", body: JSON.stringify(body) },
    ),
  familyVersions: (scenarioId: number) => apiRequest<FamilyVersion[]>(`/vehicsim/families/${scenarioId}/versions`),
  /** Biến thể của một bản (bỏ trống = bản hiện hành) kèm nhãn tập thử. */
  familyVariants: (scenarioId: number, baseVersionId?: number) =>
    apiRequest<FamilyVariantList>(`/vehicsim/families/${scenarioId}/variants${query({ base_version_id: baseVersionId })}`),
  /** Sửa tay nhãn tập thử; "AUTO" quay về nhãn tự suy. */
  setRiskLabel: (scenarioId: number, variantId: number, label: RiskLabel | "AUTO") =>
    apiRequest<{ scenario_version_id: number; risk_label: RiskLabel; auto_label: RiskLabel; manual: boolean }>(
      `/vehicsim/families/${scenarioId}/variants/${variantId}/risk-label`,
      { method: "PUT", body: JSON.stringify({ label }) },
    ),
  /** Run đang chờ/đang chạy của họ để hủy từng run (run của regression/tối ưu có cancellable = false). */
  activeFamilyRuns: (scenarioId: number) =>
    apiRequest<import("@/types/vehicsim").ActiveFamilyRun[]>(`/vehicsim/families/${scenarioId}/runs/active`),
  /** Hủy mọi run đang chờ/đang chạy của họ (run của regression/tối ưu không bị đụng). */
  cancelFamily: (scenarioId: number, simulatorType?: "CARLA" | "KINEMATIC") =>
    apiRequest<{ scenario_id: number; stopped: number; stopping: number }>(`/vehicsim/families/${scenarioId}/cancel${simulatorType ? `?simulator_type=${simulatorType}` : ""}`, { method: "POST" }),
  /** Thiết lập chạy của họ: ``run_aeb_off`` = mỗi lần chạy baseline thêm một lượt AEB tắt cho mỗi biến thể (cặp đối chứng). */
  setFamilyRunAebOff: (scenarioId: number, runAebOff: boolean) =>
    apiRequest<{ scenario_id: number; run_aeb_off: boolean }>(`/vehicsim/families/${scenarioId}/run-settings`, {
      method: "PUT",
      body: JSON.stringify({ run_aeb_off: runAebOff }),
    }),
  /** ``withAebOff``: thêm một lượt AEB tắt cho mỗi biến thể — mốc tham chiếu "không có AEB" của baseline, không bao giờ làm baseline regression/tối ưu. */
  runFamily: (scenarioId: number, aebVersionId?: number, withAebOff = false, variantIds?: number[] | null) =>
    apiRequest<{ queued_runs: number }>(`/vehicsim/families/${scenarioId}/run`, {
      method: "POST",
      body: JSON.stringify({ aeb_version_id: aebVersionId ?? null, with_aeb_off: withAebOff, variant_ids: variantIds ?? null }),
    }),

  aebVersions: () => apiRequest<AebVersion[]>("/vehicsim/aeb/versions"),
  createCandidate: (body: { parent_version_id: number; label?: string; notes?: string; values: Record<string, number> }) =>
    apiRequest<{ id: number }>("/vehicsim/aeb/versions", { method: "POST", body: JSON.stringify(body) }),

  failures: (filters: FailureFilters, page = 1, pageSize = 20) =>
    apiRequest<FailureList>(`/vehicsim/failures${query({ ...filters, page, page_size: pageSize })}`),
  /** `baseVersionId`: bản gốc của họ cần xem (bỏ trống = bản hiện hành). */
  analysisDataset: (scenarioId: number, baseVersionId?: number) =>
    apiRequest<AnalysisDataset>(`/vehicsim/analysis/dataset${query({ scenario_id: scenarioId, base_version_id: baseVersionId })}`),
  freezeAnalysisDataset: (scenarioId: number, previewToken: string) =>
    apiRequest<AnalysisDataset>("/vehicsim/analysis/datasets", {
      method: "POST", body: JSON.stringify({ scenario_id: scenarioId, preview_token: previewToken }),
    }),
  savedAnalysisDataset: (datasetId: number) =>
    apiRequest<AnalysisDataset>(`/vehicsim/analysis/datasets/${datasetId}`),
  exportFailures: (filters: FailureFilters) => apiDownload(`/vehicsim/failures.csv${query(filters)}`, "failure_cases.csv"),
  run: (runId: number) => apiRequest<FailureDetail>(`/vehicsim/runs/${runId}`),
  playback: (runId: number) => apiRequest<Playback>(`/vehicsim/runs/${runId}/playback`),
  /** Bundle nội bộ/đường tương thích cũ; giao diện CARLA tải .xosc qua downloadRunXosc. */
  downloadRunBundle: (runId: number) =>
    apiDownload(`/vehicsim/runs/${runId}/bundle`, `vehicsim-run-${runId}.json`),
  downloadRunXosc: (runId: number) => apiDownload(`/vehicsim/runs/${runId}/xosc`, `vehicsim-run-${runId}.xosc`),
  /** .zip chứa một .xosc cho mỗi run baseline của họ (bỏ run của regression/tối ưu). */
  downloadFamilyXosc: (scenarioId: number) =>
    apiDownload(`/vehicsim/families/${scenarioId}/xosc.zip`, `vehicsim-family-${scenarioId}-xosc.zip`),
  downloadScenarioXosc: (ir: unknown) => apiDownload("/vehicsim/scenarios/xosc", "scenario.xosc", { method: "POST", body: JSON.stringify(ir) }),
  runOnCarla: (runId: number) => apiRequest<{ run_id: number }>(`/vehicsim/runs/${runId}/carla`, { method: "POST" }),
  /** Hủy run PENDING (STOPPED ngay) hoặc RUNNING (STOPPING: worker đang dọn CARLA). */
  cancelRun: (runId: number) =>
    apiRequest<{ run_id: number; status: "STOPPED" | "STOPPING" }>(`/vehicsim/runs/${runId}/cancel`, { method: "POST" }),
  /** Xoá kết quả một run baseline đã kết thúc (DB + file). Run đang chạy, run của regression/tối ưu hoặc mốc của regression bị từ chối. */
  deleteRun: (runId: number) => apiRequest<{ run_id: number; deleted: boolean }>(`/vehicsim/runs/${runId}`, { method: "DELETE" }),
  deletableCarlaBaselines: (scenarioId: number) =>
    apiRequest<{ scenario_id: number; deletable_count: number }>(`/vehicsim/families/${scenarioId}/carla-baselines/deletable`),
  /** Xoá mọi kết quả baseline đã kết thúc của họ; giữ lại run đang chờ/chạy và run đang là mốc của regression. */
  deleteFamilyBaseline: (scenarioId: number, simulatorType?: "CARLA" | "KINEMATIC") =>
    apiRequest<{ scenario_id: number; deleted: number; skipped_in_use: number; skipped_active: number; skipped_completed: number; skipped_not_owner: number; skipped_optimization?: number; skipped_regression?: number }>(
      `/vehicsim/families/${scenarioId}/baseline-runs${simulatorType ? `?simulator_type=${simulatorType}` : ""}`,
      { method: "DELETE" }),
  carlaStatus: () => apiRequest<CarlaStatus>("/vehicsim/carla/status"),
  /** `projectId` chỉ có tác dụng với ADMIN (xem lượt của một project); role khác bị backend bỏ qua. */
  carlaRuns: (projectId?: number | null, scenarioId?: number | null) =>
    apiRequest<CarlaRun[]>(`/vehicsim/carla/runs${query({ project_id: projectId, scenario_id: scenarioId })}`),
  carlaRunProjects: () => apiRequest<CarlaRunProject[]>("/vehicsim/carla/run-projects"),
  carlaData: (runId: number) => apiRequest<CarlaData>(`/vehicsim/runs/${runId}/carla-data`),
  carlaImage: (runId: number, frame: string) => apiBlob(`/vehicsim/runs/${runId}/carla-files/${frame}`),
  /** Video mp4 xem lại của run CARLA (404 khi run không có video). */
  carlaVideo: (runId: number) => apiBlob(`/vehicsim/runs/${runId}/carla-video`),
  carlaVideoUrl: (runId: number, download = false) => apiRequest<{ url: string | null }>(`/vehicsim/runs/${runId}/carla-video-url${download ? "?download=true" : ""}`),
  downloadCarlaVideo: (runId: number) => apiDownload(`/vehicsim/runs/${runId}/carla-video`, `vehicsim-run-${runId}.mp4`),
  downloadCarlaFile: (runId: number, name: "frames.csv" | "collisions.json" | "ground_truth.csv") =>
    apiDownload(`/vehicsim/runs/${runId}/carla-files/${name}`, `${runId}-${name}`),
  /** Nộp ``result.json`` của run CARLA chạy ngoài backend (run CARLA đang PENDING/FAILED, regression chưa chốt). */
  submitCarlaResult: (runId: number, result: unknown) =>
    apiRequest<{ ok: boolean; run_id: number; status: string }>(`/vehicsim/runs/${runId}/carla-result`, {
      method: "POST",
      body: JSON.stringify(result),
    }),
  /** Số đo + 3 mục tiêu MOBO từ ``frames.csv`` / ``collisions.json`` của ``worker/sensor_recorder.py``. */
  evaluateTelemetry: (body: { csv: string; collisions?: unknown[]; decel_available?: number }) =>
    apiRequest<TelemetrySummary>("/vehicsim/telemetry/evaluate", { method: "POST", body: JSON.stringify(body) }),

  regressions: (status?: string) => apiRequest<RegressionList>(`/vehicsim/regression${query({ status })}`),
  regressionPreview: (scenarioId: number, includeVariants = false) =>
    apiRequest<RegressionPreview>(
      `/vehicsim/regression/preview${query({ scenario_id: scenarioId, include_variants: includeVariants ? "true" : undefined })}`,
    ),
  createRegression: (body: RegressionRequest) =>
    apiRequest<{ id: number; code: string }>("/vehicsim/regression", { method: "POST", body: JSON.stringify(body) }),
  regression: (id: number) => apiRequest<RegressionDetail>(`/vehicsim/regression/${id}`),
  /** Gói kết quả của test đã chạy xong: JSON (manifest + cặp run + quyết định) hoặc CSV (mỗi dòng một cặp). */
  exportRegression: (id: number, format: "json" | "csv") =>
    apiDownload(`/vehicsim/regression/${id}/export.${format}`, `RT-${String(id).padStart(3, "0")}.${format}`),
  decisionHistory: () => apiRequest<DecisionHistory>("/vehicsim/decisions"),

  recommendations: () => apiRequest<RecommendationItem[]>("/vehicsim/recommendations"),
  recommendation: (id: number) => apiRequest<RecommendationDetail>(`/vehicsim/recommendations/${id}`),
  decide: (id: number, body: { decision: Exclude<ReviewDecision, "PENDING">; reason: string; conditions?: string; confirmed: boolean }) =>
    apiRequest<RecommendationDetail>(`/vehicsim/recommendations/${id}/decision`, {
      method: "POST",
      body: JSON.stringify(body),
    }),

  // Tối ưu hoá AEB đa mục tiêu (MOBO) - FE-13
  optimizationRuns: () => apiRequest<OptimizationRun[]>("/vehicsim/optimizations"),
  optimizationRun: (id: number) => apiRequest<OptimizationRun>(`/vehicsim/optimizations/${id}`),
  optimizationTrials: (id: number) => apiRequest<OptimizationTrial[]>(`/vehicsim/optimizations/${id}/trials`),
  optimizationPareto: (id: number) => apiRequest<OptimizationTrial[]>(`/vehicsim/optimizations/${id}/pareto`),
  createOptimization: (body: {
    scenario_id: number;
    handoff_id?: string;
    handoff_digest?: string;
    dataset_id?: number;
    dataset_digest?: string;
    base_aeb_version_id?: number;
    max_trials?: number;
    n_initial_points?: number;
    name?: string;
    simulator_type?: "KINEMATIC" | "CARLA";
    search_space?: Record<string, [number, number]>;
    objective_config?: Record<string, unknown>;
  }) => apiRequest<{ id: number; status: string }>("/vehicsim/optimizations", { method: "POST", body: JSON.stringify(body) }),
  /** Hủy cả regression test đang chạy: test sang "Đã hủy" (không kết luận, không Accept), dừng các run ứng viên của test. */
  cancelRegression: (testId: number) =>
    apiRequest<{ test_id: number; status: "CANCELLED"; stopped: number; stopping: number }>(`/vehicsim/regression/${testId}/cancel`, { method: "POST" }),
  cancelOptimization: (id: number) =>
    apiRequest<{ id: number; status: string }>(`/vehicsim/optimizations/${id}/cancel`, { method: "POST" }),
  selectOptimizationCandidate: (runId: number, trialId: number) =>
    apiRequest<OptimizationSelectionResult>(`/vehicsim/optimizations/${runId}/select/${trialId}`, { method: "POST" }),

  // Quản lý workspace (Manager / Admin) — M1…M5
  workspaces: () => apiRequest<WorkspaceSummary[]>("/vehicsim/workspaces"),
  workspace: (id: number) => apiRequest<WorkspaceDetail>(`/vehicsim/workspaces/${id}`),
  workspaceMembers: (id: number) => apiRequest<WorkspaceMember[]>(`/vehicsim/workspaces/${id}/members`),
  workspaceProjectVehicles: (id: number) => apiRequest<VehicleOption[]>(`/vehicsim/workspaces/${id}/projects/vehicle-options`),
  createWorkspaceProject: (id: number, body: ProjectRequest) =>
    apiRequest<ProjectItem>(`/vehicsim/workspaces/${id}/projects`, { method: "POST", body: JSON.stringify(body) }),
  workspaceProject: (id: number, projectId: number) => apiRequest<ProjectItem>(`/vehicsim/workspaces/${id}/projects/${projectId}`),
  updateWorkspaceProject: (id: number, projectId: number, body: ProjectRequest) =>
    apiRequest<ProjectItem>(`/vehicsim/workspaces/${id}/projects/${projectId}`, { method: "PATCH", body: JSON.stringify(body) }),
  setWorkspaceProjectArchived: (id: number, projectId: number, archive: boolean) =>
    apiRequest<ProjectItem>(`/vehicsim/workspaces/${id}/projects/${projectId}/${archive ? "archive" : "unarchive"}`, { method: "POST" }),
  deleteWorkspaceProject: (id: number, projectId: number, name: string) =>
    apiRequest<{ deleted: true; cleanup_failed_run_ids: number[] } | undefined>(`/vehicsim/workspaces/${id}/projects/${projectId}`, { method: "DELETE", body: JSON.stringify({ confirm_name: name }) }),
  workspaceProjectMembers: (id: number, projectId: number) =>
    apiRequest<ProjectMembers>(`/vehicsim/workspaces/${id}/projects/${projectId}/members`),
  addWorkspaceProjectMembers: (id: number, projectId: number, userIds: number[]) =>
    apiRequest<ProjectMembers>(`/vehicsim/workspaces/${id}/projects/${projectId}/members`, { method: "POST", body: JSON.stringify({ user_ids: userIds }) }),
  /** Task chưa xong của một thành viên trong project: xem trước khi gỡ (ADR-084). */
  workspaceProjectMemberOpenTasks: (id: number, projectId: number, userId: number) =>
    apiRequest<ProjectOpenTask[]>(`/vehicsim/workspaces/${id}/projects/${projectId}/members/${userId}/open-tasks`),
  /** `confirmOpenTasks`: số task chưa xong đã xem; các task đó trở về chưa giao ai khi gỡ. */
  removeWorkspaceProjectMember: (id: number, projectId: number, userId: number, confirmOpenTasks = 0) =>
    apiRequest<ProjectMembers>(`/vehicsim/workspaces/${id}/projects/${projectId}/members/${userId}${query({ confirm_open_tasks: confirmOpenTasks })}`, { method: "DELETE" }),
  /** Hồ sơ một thành viên: chỉ Manager được gán của workspace / ADMIN (ADR-074). */
  workspaceMemberProfile: (id: number, userId: number) => apiRequest<WorkspaceMemberProfile>(`/vehicsim/workspaces/${id}/members/${userId}`),
  workspaceMemberCandidates: (id: number, q: string) =>
    apiRequest<WorkspaceMemberCandidate[]>(`/vehicsim/workspaces/${id}/member-candidates${query({ q })}`),
  /** Thêm ENGINEER / REVIEWER có sẵn; EXPERIENCER cần gửi yêu cầu Admin duyệt. */
  addWorkspaceMember: (id: number, userId: number, role: WorkspaceMemberRole) =>
    apiRequest<WorkspaceMember>(`/vehicsim/workspaces/${id}/members`, {
      method: "POST",
      body: JSON.stringify({ user_id: userId, role }),
    }),
  requestWorkspaceMemberRole: (id: number, userId: number, role: WorkspaceMemberRole) =>
    apiRequest<{ id: number }>(`/vehicsim/workspaces/${id}/role-requests`, {
      method: "POST", body: JSON.stringify({ user_id: userId, role }),
    }),
  /** Bớt thành viên; người đó tự rời mọi project của workspace, role đã cấp về EXPERIENCER nếu không còn workspace nào. */
  removeWorkspaceMember: (id: number, userId: number) =>
    apiRequest<{ user_id: number; removed_project_memberships: number; unassigned_tasks: number; role_reverted: boolean }>(
      `/vehicsim/workspaces/${id}/members/${userId}`,
      { method: "DELETE" },
    ),
  /** Manager được gán sửa tên và mô tả workspace; đổi Manager / lưu trữ ở Quản trị. */
  updateWorkspaceInfo: (id: number, body: UpdateWorkspaceRequest) =>
    apiRequest<WorkspaceSummary>(`/vehicsim/workspaces/${id}`, { method: "PUT", body: JSON.stringify(body) }),
  /** Task của workspace; `assignee_id = 0` là chưa giao ai; `project_id` lọc theo project (trang project). */
  workspaceTasks: (id: number, filters: { status?: string; assignee_id?: number; project_id?: number } = {}) =>
    apiRequest<WorkspaceTask[]>(`/vehicsim/workspaces/${id}/tasks${query(filters)}`),
  createWorkspaceTask: (id: number, body: WorkspaceTaskRequest) =>
    apiRequest<WorkspaceTask>(`/vehicsim/workspaces/${id}/tasks`, { method: "POST", body: JSON.stringify(body) }),
  updateWorkspaceTask: (id: number, taskId: number, body: WorkspaceTaskRequest) =>
    apiRequest<WorkspaceTask>(`/vehicsim/workspaces/${id}/tasks/${taskId}`, { method: "PUT", body: JSON.stringify(body) }),
  deleteWorkspaceTask: (id: number, taskId: number) =>
    apiRequest<{ task_id: number }>(`/vehicsim/workspaces/${id}/tasks/${taskId}`, { method: "DELETE" }),
  workspaceReports: (id: number, filters: { status?: string; project_id?: number } = {}) =>
    apiRequest<WorkspaceReport[]>(`/vehicsim/workspaces/${id}/reports${query(filters)}`),
  /** Duyệt / từ chối báo cáo đang chờ; từ chối phải có nhận xét. */
  decideWorkspaceReport: (id: number, reportId: number, decision: "APPROVED" | "REJECTED", note: string | null) =>
    apiRequest<WorkspaceReport>(`/vehicsim/workspaces/${id}/reports/${reportId}/decision`, {
      method: "POST",
      body: JSON.stringify({ decision, note }),
    }),

  // Kỹ sư: task, báo cáo, trao đổi kỹ thuật (FE-03, FE-14)
  myWorkspaces: () => apiRequest<WorkspaceSummary[]>("/vehicsim/my-workspaces"),
  myTasks: (filters: { status?: string; project_id?: number } = {}) =>
    apiRequest<WorkspaceTask[]>(`/vehicsim/my-tasks${query(filters)}`),
  getTask: (taskId: number) => apiRequest<WorkspaceTask>(`/vehicsim/tasks/${taskId}`),
  myReports: (filters: { status?: string; project_id?: number } = {}) =>
    apiRequest<WorkspaceReport[]>(`/vehicsim/my-reports${query(filters)}`),
  getReport: (reportId: number) => apiRequest<WorkspaceReport>(`/vehicsim/reports/${reportId}`),
  /** Không mốc: `limit` tin mới nhất; `after`: tin gửi sau tin đó (tải bù khi nối lại); `before`: tin ngay trước tin đó (xem tin cũ). */
  workspaceMessages: (workspaceId: number, limit = 50, after?: number, before?: number) =>
    apiRequest<WorkspaceChatMessage[]>(`/vehicsim/workspaces/${workspaceId}/messages${query({ limit, after, before })}`),
  /**
   * Kênh chat realtime (SSE): `onReady` khi đã nối (lúc này nên tải bù tin bị lỡ), `onMessage` cho mỗi tin mới.
   * Promise kết thúc khi server đóng kênh (hết hạn 10 phút) — nơi gọi tự nối lại.
   */
  streamWorkspaceMessages: (
    workspaceId: number,
    handlers: { onReady: () => void; onMessage: (message: WorkspaceChatMessage) => void },
    signal: AbortSignal,
  ) =>
    apiEventStream(
      `/vehicsim/workspaces/${workspaceId}/messages/stream`,
      (event, data) => {
        if (event === "ready") handlers.onReady();
        else if (event === "message") handlers.onMessage(JSON.parse(data) as WorkspaceChatMessage);
      },
      signal,
      { idleTimeoutMs: CHAT_STREAM_IDLE_MS },
    ),
  /** Gửi một ảnh / file (≤ 5 MB) kèm chú thích tuỳ chọn vào chat workspace. */
  sendWorkspaceAttachment: (workspaceId: number, file: File, message: string, clientMessageId: string) => {
    const form = new FormData();
    form.append("file", file);
    if (message) form.append("message", message);
    form.append("client_message_id", clientMessageId);
    return apiRequest<WorkspaceChatMessage>(`/vehicsim/workspaces/${workspaceId}/messages/attachments`, { method: "POST", body: form });
  },
  /** "File & ảnh đã gửi" của workspace, mới nhất trước. */
  workspaceAttachments: (workspaceId: number, limit = 100) =>
    apiRequest<WorkspaceChatAttachmentItem[]>(`/vehicsim/workspaces/${workspaceId}/attachments${query({ limit })}`),
  workspaceAttachmentBlob: (workspaceId: number, attachmentId: number) =>
    apiBlob(`/vehicsim/workspaces/${workspaceId}/attachments/${attachmentId}`),
  downloadWorkspaceAttachment: (workspaceId: number, attachmentId: number, fileName: string) =>
    apiDownload(`/vehicsim/workspaces/${workspaceId}/attachments/${attachmentId}`, fileName),
  sendWorkspaceMessage: (workspaceId: number, body: SendChatMessageRequest) =>
    apiRequest<WorkspaceChatMessage>(`/vehicsim/workspaces/${workspaceId}/messages`, {
      method: "POST",
      body: JSON.stringify(body),
    }),
  // Nhiệm vụ & báo cáo của thành viên (Engineer / Reviewer)
  myWork: () => apiRequest<MyWork>("/vehicsim/my/work"),
  updateMyTaskProgress: (taskId: number, status: MemberTaskStatus, progressPct: number) =>
    apiRequest<MyTask>(`/vehicsim/my/tasks/${taskId}/progress`, {
      method: "PUT",
      body: JSON.stringify({ status, progress_pct: progressPct }),
    }),
  submitMyReport: (body: ReportSubmitRequest, file?: File | null) => {
    if (!file) return apiRequest<WorkspaceReport>("/vehicsim/my/reports", { method: "POST", body: JSON.stringify(body) });
    const form = new FormData();
    form.append("project_id", String(body.project_id));
    if (body.task_id !== null) form.append("task_id", String(body.task_id));
    form.append("title", body.title);
    form.append("content", body.content);
    if (body.attachment_url) form.append("attachment_url", body.attachment_url);
    form.append("file", file);
    return apiRequest<WorkspaceReport>("/vehicsim/my/reports", { method: "POST", body: form });
  },
  downloadReportAttachment: (reportId: number, fileName: string) =>
    apiDownload(`/vehicsim/reports/${reportId}/attachment`, fileName),

  // Thông báo của người đang đăng nhập (M10)
  notifications: (unreadOnly = false, limit = 20) =>
    apiRequest<NotificationList>(`/vehicsim/notifications${query({ unread_only: unreadOnly ? "true" : undefined, limit })}`),
  markNotificationRead: (id: number) =>
    apiRequest<{ unread_count: number }>(`/vehicsim/notifications/${id}/read`, { method: "POST" }),
  markAllNotificationsRead: () => apiRequest<{ unread_count: number }>("/vehicsim/notifications/read-all", { method: "POST" }),
};
