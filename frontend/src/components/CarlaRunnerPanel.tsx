"use client";

import { VariantPicker } from "@/components/VariantPicker";
import React, { useCallback, useEffect, useRef, useState } from "react";
import Image from "next/image";
import Link from "next/link";
import { CarlaRunVideo } from "@/components/CarlaRunVideo";
import { useVehicSimContext } from "@/components/VehicSimContext";
import { AebSwitch, Card, ErrorNote, PillButton, StatCard, Tag, compactActionClass, cx, runCode, simulatorLabel } from "@/components/VehicSimUi";
import { vi } from "@/components/vehicsimI18n";
import { useAuth } from "@/context/AuthContext";
import { vehicsimApi } from "@/services/vehicsim";
import type { CarlaData, CarlaRun, CarlaRunProject, CarlaStatus } from "@/types/vehicsim";

import { formatObjective } from "./analysis/analysisMetricFormat";

const statusLabel = { PENDING: "Đang chờ", RUNNING: "Đang chạy", COMPLETED: "Hoàn thành", FAILED: "Lỗi thực thi", STOPPED: "Đã hủy" };

export function CarlaRunnerPanel({ tab, onViewRuns }: { tab: "run" | "history" | "result" | "telemetry"; onViewRuns: () => void }) {
  const { ctx, canWrite, noProjectInScope } = useVehicSimContext();
  const { user } = useAuth();
  const archivedWorkspace = ctx !== null && ctx.project_writable === false;
  const canEditRuns = ctx !== null && canWrite;
  const [connection, setConnection] = useState<CarlaStatus | null>(null);
  const [runResult, setRunResult] = useState<{ key: string; rows: CarlaRun[] } | null>(null);
  const runRequest = useRef(0);
  const [family, setFamily] = useState("");
  const [showAllFamilies, setShowAllFamilies] = useState(false);
  // Được bàn giao từ màn thiết kế (/analysis/carla?family=<id>): chọn sẵn đúng họ.
  useEffect(() => {
    const id = new URLSearchParams(window.location.search).get("family");
    // eslint-disable-next-line react-hooks/set-state-in-effect -- đọc query một lần sau khi mount
    if (id && /^\d+$/.test(id)) setFamily(id);
  }, []);
  const [selected, setSelected] = useState<number | null>(null);
  const [data, setData] = useState<CarlaData | null>(null);
  const [frame, setFrame] = useState(0);
  const [image, setImage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  // null = chạy cả họ; mảng = chỉ các biến thể đã chọn.
  const [variantIds, setVariantIds] = useState<number[] | null>(null);
  // Thiết lập "chạy kèm lượt AEB tắt" lưu trên họ (dùng chung với trang Chạy baseline); giá trị vừa lưu ở đây đè lên context cũ.
  const [savedAebOff, setSavedAebOff] = useState<Record<string, boolean>>({});
  const [savingAebOff, setSavingAebOff] = useState(false);
  const [cancelling, setCancelling] = useState<Set<number>>(new Set());
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [sensorError, setSensorError] = useState<string | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [sensorAttempt, setSensorAttempt] = useState(0);
  const dialogRef = useRef<HTMLDialogElement>(null);
  // ADMIN xem lượt của từng project theo ý mình ("" = mọi project); role khác bỏ qua, backend giữ phạm vi của họ.
  const isAdmin = user?.roleCode === "ADMIN";
  const [projectFilter, setProjectFilter] = useState("");
  const [runProjects, setRunProjects] = useState<CarlaRunProject[]>([]);
  const familyId = ctx?.families.some(f => String(f.id) === family) ? family : String(ctx?.families[0]?.id ?? "");
  const familyName = ctx?.families.find(f => f.id === Number(familyId))?.name ?? `#${familyId}`;
  const withAebOff = savedAebOff[familyId] ?? ctx?.families.find(f => f.id === Number(familyId))?.run_aeb_off ?? true;
  const changeAebOff = async (value: boolean) => {
    if (!familyId) return;
    const id = familyId, previous = withAebOff;
    setSavingAebOff(true); setError(null);
    setSavedAebOff(prev => ({ ...prev, [id]: value }));
    try { await vehicsimApi.setFamilyRunAebOff(Number(id), value); }
    catch (e) {
      setSavedAebOff(prev => ({ ...prev, [id]: previous }));
      setError(e instanceof Error ? vi(e.message) : "Không lưu được thiết lập AEB tắt của họ");
    } finally { setSavingAebOff(false); }
  };
  const currentProjectId = ctx?.project.id;
  const runsKey = `${currentProjectId ?? ""}:${isAdmin ? projectFilter : ""}:${showAllFamilies ? "all" : familyId}`;
  const activeRunsKey = useRef(runsKey);
  useEffect(() => { activeRunsKey.current = runsKey; }, [runsKey]);
  const runs = runResult?.key === runsKey ? runResult.rows : null;
  const [deletePreview, setDeletePreview] = useState<{ familyId: string; projectId: number; count: number | null } | null>(null);
  const [previewAttempt, setPreviewAttempt] = useState(0);
  useEffect(() => {
    if (isAdmin) void vehicsimApi.carlaRunProjects().then(setRunProjects).catch(() => setRunProjects([]));
  }, [isAdmin]);
  const projectName = (id?: number) => runProjects.find(p => p.id === id)?.name;
  const loadRuns = useCallback(async () => {
    if (activeRunsKey.current !== runsKey) return [];
    const request = ++runRequest.current;
    try {
      const rows = await (noProjectInScope || (!showAllFamilies && !familyId) ? Promise.resolve([]) : vehicsimApi.carlaRuns(
        isAdmin && projectFilter ? Number(projectFilter) : null,
        showAllFamilies ? null : Number(familyId),
      ));
      if (request === runRequest.current && activeRunsKey.current === runsKey) setRunResult({ key: runsKey, rows });
      return rows;
    } catch (error) {
      if (request === runRequest.current && activeRunsKey.current === runsKey) throw error;
      return [];
    }
  }, [familyId, isAdmin, noProjectInScope, projectFilter, runsKey, showAllFamilies]);
  const checkConnection = useCallback(() => vehicsimApi.carlaStatus().then(setConnection), []);
  useEffect(() => {
    const run = Number(new URLSearchParams(window.location.search).get("run"));
    let current = true;
    queueMicrotask(() => {
      if (!current) return;
      void Promise.all([loadRuns(), checkConnection()]).then(() => {
        if (current && Number.isSafeInteger(run) && run > 0) setSelected(run);
      }).catch(e => { if (current) setError(e.message); });
    });
    return () => { current = false; };
  }, [loadRuns, checkConnection]);
  const active = runs?.some(r => r.status === "PENDING" || r.status === "RUNNING") ?? false;
  useEffect(() => {
    if (!active) return;
    const timer = setInterval(() => void loadRuns().catch(e => setError(e.message)), 3000);
    return () => clearInterval(timer);
  }, [active, loadRuns]);
  const selectedRun = runs?.find(r => r.id === selected);
  useEffect(() => {
    if (selected === null || selectedRun?.status !== "COMPLETED") return;
    let current = true;
    void vehicsimApi.carlaData(selected).then(result => {
      if (current) { setData(result); setFrame(0); }
    }).catch(e => { if (current) setSensorError(e instanceof Error ? e.message : "Không tải được cảm biến"); });
    return () => { current = false; };
  }, [selected, selectedRun?.status, sensorAttempt]);
  // Backend ghép video sau khi trả khóa CARLA: hỏi lại cho tới khi xong, giữ nguyên khung ảnh đang xem.
  const videoPending = data?.video_pending === true && data.run_id === selected;
  useEffect(() => {
    if (!videoPending || selected === null) return;
    let current = true;
    const timer = setTimeout(() => {
      void vehicsimApi.carlaData(selected).then(result => { if (current) setData(result); })
        .catch(() => { if (current) setData(previous => previous ? { ...previous } : previous); });  // lỗi tạm: hỏi lại lượt sau
    }, 4000);
    return () => { current = false; clearTimeout(timer); };
  }, [videoPending, selected, data]);
  const cameraFrame = data?.camera_frames[frame];
  const dataRunId = data?.run_id;
  useEffect(() => {
    if (dataRunId === undefined || !cameraFrame) return;
    let current = true;
    let url: string | undefined;
    void vehicsimApi.carlaImage(dataRunId, cameraFrame).then(blob => {
      if (current) { url = URL.createObjectURL(blob); setImage(url); }
    }).catch(e => { if (current) setSensorError(e instanceof Error ? e.message : "Không tải được ảnh camera"); });
    return () => { current = false; if (url) URL.revokeObjectURL(url); };
  }, [dataRunId, cameraFrame]);
  const ready = connection?.connected && connection.compatible && connection.scenario_runner;
  // Không gắn cứng số phiên bản profile .xosc để đổi profile không khoá nút.
  const xoscProfile = /-xosc\d+$/.test(connection?.simulator ?? "");
  useEffect(() => {
    if (tab !== "history" || !canEditRuns || !familyId || currentProjectId == null) return;
    let current = true;
    const projectId = currentProjectId;
    queueMicrotask(() => {
      if (!current) return;
      setDeletePreview(null);
      void vehicsimApi.deletableCarlaBaselines(Number(familyId)).then(result => {
        if (current) setDeletePreview({ familyId, projectId, count: result.scenario_id === Number(familyId) && Number.isSafeInteger(result.deletable_count) && result.deletable_count >= 0 ? result.deletable_count : null });
      }).catch(() => {
        if (current) setDeletePreview({ familyId, projectId, count: null });
      });
    });
    return () => { current = false; };
  }, [tab, canEditRuns, familyId, currentProjectId, runs, previewAttempt]);

  const currentPreview = deletePreview?.familyId === familyId && deletePreview.projectId === currentProjectId ? deletePreview : null;

  const start = async () => {
    if (!familyId) return;
    setBusy(true); setError(null);
    try {
      await vehicsimApi.runFamily(Number(familyId), undefined, withAebOff, variantIds);
      const latest = await loadRuns();
      const queued = latest.find(run => run.scenario_id === Number(familyId));
      if (queued) { setSelected(queued.id); setData(null); setImage(null); }
      onViewRuns();
    } catch (e) { setError(e instanceof Error ? e.message : "Không chạy được CARLA"); }
    finally { setBusy(false); }
  };

  const familyRuns = runs?.filter(run => run.scenario_id === Number(familyId)) ?? [];
  const visibleRuns = showAllFamilies ? runs : familyRuns;
  const familyDone = familyRuns.some(run => run.status === "COMPLETED");

  const cancelFamily = async () => {
    if (!window.confirm(`Hủy tất cả lượt CARLA độc lập đang chờ hoặc đang chạy của họ “${familyName}”, kể cả lượt chạy lại? Các lượt thuộc hồi quy hoặc tối ưu sẽ không bị hủy.`)) return;
    setBusy(true); setError(null); setNotice(null);
    try {
      const result = await vehicsimApi.cancelFamily(Number(familyId), "CARLA");
      setNotice(`Đã hủy ${result.stopped} lượt đang chờ; ${result.stopping} lượt đang chạy đã nhận yêu cầu dừng.`);
      try { await loadRuns(); }
      catch { setError("Đã gửi yêu cầu hủy nhưng không tải lại được danh sách. Vui lòng tải lại trang để xem trạng thái mới nhất."); }
    } catch (e) { setError(e instanceof Error ? vi(e.message) : "Không hủy được lượt chạy"); }
    finally { setBusy(false); }
  };

  // Chỉ kết quả baseline lỗi / đã hủy, do chính mình tạo (ADMIN: của mọi người) mới xoá được; lượt hoàn thành là số liệu thật nên luôn giữ.
  // Backend kiểm lại toàn bộ; mốc của regression bị từ chối ở đó.
  const inCurrentProject = (run: CarlaRun) => !isAdmin || run.project_id === ctx?.project.id;
  const deletionCandidate = (run: CarlaRun) => canEditRuns && inCurrentProject(run) && run.purpose === "BASELINE" && !run.regression_test_id && !run.optimization_trial_id
    && (run.status === "FAILED" || run.status === "STOPPED")
    && (isAdmin || (user != null && String(run.created_by_user_id) === user.id));
  const deletable = (run: CarlaRun) => deletionCandidate(run) && run.has_references === false;

  const removeRun = async (run: CarlaRun) => {
    if (!window.confirm(`Xóa kết quả lượt ${runCode(run.id)} (${statusLabel[run.status]})? Log, ảnh và file cảm biến của lượt này bị xóa vĩnh viễn, không khôi phục được.`)) return;
    setBusy(true); setError(null); setNotice(null);
    try {
      await vehicsimApi.deleteRun(run.id);
      if (selected === run.id) { setSelected(null); setData(null); setImage(null); }
      setNotice(`Đã xóa kết quả lượt ${runCode(run.id)}.`);
      await loadRuns();
    } catch (e) { setError(e instanceof Error ? vi(e.message) : "Không xóa được kết quả"); }
    finally { setBusy(false); }
  };

  const removeFamilyResults = async () => {
    if (!window.confirm(`Xóa các lượt baseline CARLA bị lỗi hoặc đã hủy ${isAdmin ? "" : "do bạn tạo "}của họ “${familyName}”, kể cả các lượt không hiển thị trong danh sách? Log, ảnh và file cảm biến bị xóa vĩnh viễn. `
      + `Lượt hoàn thành, lượt đang chờ/chạy, lượt thuộc hồi quy hoặc tối ưu, lượt đang được tham chiếu${isAdmin ? "" : " và lượt của người khác"} được giữ lại.`)) return;
    setBusy(true); setError(null); setNotice(null);
    try {
      const r = await vehicsimApi.deleteFamilyBaseline(Number(familyId), "CARLA");
      const kept = [r.skipped_completed ? `${r.skipped_completed} lượt hoàn thành` : "", r.skipped_active ? `${r.skipped_active} lượt đang chờ/chạy` : "",
        r.skipped_in_use ? `${r.skipped_in_use} lượt đang được tham chiếu` : "", r.skipped_not_owner ? `${r.skipped_not_owner} lượt của người khác` : "",
        r.skipped_optimization ? `${r.skipped_optimization} lượt tối ưu lỗi/đã hủy` : "",
        r.skipped_regression ? `${r.skipped_regression} lượt hồi quy lỗi/đã hủy` : ""].filter(Boolean);
      setNotice(`Đã xóa ${r.deleted} lượt baseline.${kept.length ? ` Giữ lại ${kept.join(", ")}.` : ""} Lượt tối ưu và hồi quy không thuộc phạm vi xóa.`);
      try { await loadRuns(); }
      catch { setError("Đã xử lý yêu cầu xóa nhưng không tải lại được danh sách. Vui lòng tải lại trang để xem kết quả mới nhất."); }
    } catch (e) { setError(e instanceof Error ? vi(e.message) : "Không xóa được kết quả"); }
    finally { setBusy(false); }
  };

  const cancel = async (runId: number) => {
    setCancelling(prev => new Set(prev).add(runId)); setError(null);
    try {
      await vehicsimApi.cancelRun(runId);
      await loadRuns();
    } catch (e) { setError(e instanceof Error ? vi(e.message) : "Không hủy được lượt chạy"); }
    finally { setCancelling(prev => { const next = new Set(prev); next.delete(runId); return next; }); }
  };

  return (
    <div hidden={tab !== "run" && tab !== "history"}>
    <Card className="flex flex-col gap-6 p-5 sm:p-6">
      <div id="carla-panel-run" role="tabpanel" aria-labelledby="carla-tab-run" tabIndex={0} hidden={tab !== "run"}>
      <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <h2 className="text-[17px] font-bold text-vehicsim-ink">Chạy mô phỏng CARLA</h2>
          <p className="mt-1 max-w-[70ch] text-[13px] leading-relaxed text-vehicsim-muted">
            Chọn một họ kịch bản để chạy các biến thể với cấu hình AEB cơ sở. Dữ liệu cảm biến và hình ảnh được lưu theo từng lượt.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Tag tone={ready ? "ok" : "neutral"}>{connection === null ? "Đang kiểm tra CARLA…" : ready ? `CARLA ${connection?.version} đã kết nối` : "CARLA chưa sẵn sàng"}</Tag>
          <button type="button" className={compactActionClass}
            onClick={() => void Promise.all([checkConnection(), loadRuns()]).catch(e => setError(e.message))}>Kiểm tra lại</button>
        </div>
      </div>
      <div className="flex flex-wrap items-end gap-3">
        <label className="flex min-w-0 flex-1 basis-[260px] flex-col gap-1.5 text-[13px] font-semibold text-vehicsim-ink">
          Họ kịch bản
          <select aria-label="Họ kịch bản chạy CARLA" value={familyId} onChange={e => { setFamily(e.target.value); setShowAllFamilies(false); setNotice(null); }}
            className="min-h-11 w-full min-w-0 rounded-lg border border-vehicsim-line bg-vehicsim-surface px-3 text-[13px] font-normal focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-vehicsim-primary">
            {!ctx?.families.length && <option value="">{noProjectInScope ? "Chưa có project trong workspace" : ctx === null ? "Đang tải họ kịch bản…" : "Chưa có họ kịch bản"}</option>}
            {ctx?.families.map(f => <option key={f.id} value={f.id}>{f.code} · {f.name}</option>)}
          </select>
        </label>
        <PillButton variant="dark" disabled={!canEditRuns || !ready || !xoscProfile || !familyId || busy || variantIds?.length === 0} onClick={() => void start()}>
          {busy ? "Đang xử lý…" : `${variantIds ? `Chạy ${variantIds.length} biến thể trên CARLA` : "Chạy trên CARLA"}${withAebOff ? " (kèm AEB tắt)" : ""}`}
        </PillButton>
      </div>
      {familyId && <VariantPicker scenarioId={Number(familyId)} onChange={setVariantIds} disabled={!canEditRuns || busy} />}
      {familyId && (
        <label className="flex items-start gap-2.5 text-[13px] text-vehicsim-ink">
          <input type="checkbox" checked={withAebOff} onChange={e => void changeAebOff(e.target.checked)} disabled={!canEditRuns || busy || savingAebOff}
            className="mt-1 size-4 shrink-0 accent-vehicsim-primary" />
          <span><span className="font-semibold">Chạy thêm lượt AEB tắt</span><span className="mt-0.5 block text-vehicsim-muted">Thiết lập của họ, lưu ngay cho mọi lần chạy sau. Thêm một lượt cho mỗi biến thể để đối chiếu AEB bật/tắt; không dùng làm cơ sở kiểm chứng.{savingAebOff ? " Đang lưu…" : ""}</span></span>
        </label>
      )}
      {connection?.simulator && (
        <p className="text-[12px] text-vehicsim-muted">
          Lượt mới chạy bằng <b className="text-vehicsim-ink">{simulatorLabel(connection.simulator)}</b>
          {ctx?.vehicle && <> · xe <b className="text-vehicsim-ink">{ctx.vehicle.name}</b></>}
          {ctx?.system.baseline && <> · AEB <b className="text-vehicsim-ink">{ctx.system.baseline.label}</b></>}
        </p>
      )}
      {connection && !connection.configured && <p className="text-[12px] text-vehicsim-warn">Máy chủ chưa cấu hình CARLA local. Dùng cấu hình khởi động CARLA của dự án.</p>}
      {connection?.configured && !xoscProfile && <p className="text-[12px] text-vehicsim-warn">Hệ thống chưa chọn chế độ OpenSCENARIO cho các lượt chạy mới.</p>}
      {connection?.connected && connection.compatible === false && <ErrorNote message="Phiên bản Python client và CARLA server chưa khớp." />}
      {archivedWorkspace && <p className="text-[12px] text-vehicsim-muted">Project hoặc workspace đã lưu trữ. Bạn chỉ có thể xem lịch sử CARLA.</p>}
      {ctx && !canWrite && <p className="text-[12px] text-vehicsim-muted">Tài khoản của bạn chỉ xem được lượt chạy CARLA; thao tác chạy, hủy và xóa cần quyền phù hợp.</p>}
      <div><PillButton onClick={onViewRuns}>Xem lượt chạy</PillButton></div>
      </div>
      </div>
      <ErrorNote message={error} />
      {notice && <p role="status" className="text-[13px] text-vehicsim-ink">{notice}</p>}
      <div id="carla-panel-history" role="tabpanel" aria-labelledby="carla-tab-history" tabIndex={0} hidden={tab !== "history"}>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h3 className="text-[15px] font-bold text-vehicsim-ink">Lượt chạy gần đây</h3>
            <p className="mt-1 text-[12px] text-vehicsim-muted">
              {showAllFamilies ? "Tối đa 30 lượt CARLA gần nhất của phạm vi đang xem." : "Tối đa 30 lượt CARLA gần nhất của họ đang chọn."}
            </p>
          </div>
          {familyDone && <PillButton href={`/analysis/failures?scenario_id=${familyId}`}>Phân tích kết quả</PillButton>}
        </div>
        {isAdmin && (
          <label className="mt-4 flex max-w-lg flex-col gap-1.5 text-[13px] font-semibold text-vehicsim-ink">
            Xem lượt chạy của project
            <select aria-label="Xem lượt chạy của project" value={projectFilter} onChange={e => setProjectFilter(e.target.value)}
              className="min-h-11 w-full min-w-0 rounded-lg border border-vehicsim-line bg-vehicsim-surface px-3 text-[13px] font-normal focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-vehicsim-primary">
              <option value="">Tất cả project</option>
              {runProjects.map(p => <option key={p.id} value={p.id}>{p.name} ({p.run_count} lượt)</option>)}
            </select>
          </label>
        )}
        {isAdmin && ctx && (
          <p className="mt-3 text-[12px] leading-relaxed text-vehicsim-muted">
            Bộ lọc trên chỉ thay đổi danh sách. Các thao tác quản lý họ và hủy/xóa lượt chỉ áp dụng cho project đang mở: <b className="text-vehicsim-ink">{ctx.project.name}</b>.
          </p>
        )}
        <label className="mt-4 flex max-w-lg flex-col gap-1.5 text-[13px] font-semibold text-vehicsim-ink">
          Họ kịch bản để quản lý
            <select aria-label="Họ kịch bản để quản lý" value={familyId} onChange={e => { setFamily(e.target.value); setShowAllFamilies(false); setNotice(null); }}
            className="min-h-11 w-full min-w-0 rounded-lg border border-vehicsim-line bg-vehicsim-surface px-3 text-[13px] font-normal focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-vehicsim-primary">
            {!ctx?.families.length && <option value="">{noProjectInScope ? "Chưa có project trong workspace" : ctx === null ? "Đang tải họ kịch bản…" : "Chưa có họ kịch bản"}</option>}
            {ctx?.families.map(f => <option key={f.id} value={f.id}>{f.code} · {f.name}</option>)}
          </select>
        </label>
        {(familyId && canEditRuns || familyRuns.length > 0) && (
          <details className="mt-4 rounded-lg bg-vehicsim-soft px-4 py-3 text-[13px]">
            <summary className="cursor-pointer font-semibold text-vehicsim-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-vehicsim-primary">Quản lý họ kịch bản</summary>
            <p className="mt-2 max-w-[75ch] text-[12px] leading-relaxed text-vehicsim-muted">Hủy áp dụng cho lượt CARLA độc lập đang chờ hoặc chạy. Xóa chỉ áp dụng cho lượt baseline CARLA lỗi hoặc đã hủy {isAdmin ? "" : "do bạn tạo "}của họ {familyName}, kể cả lượt không hiển thị bên dưới. Lượt hoàn thành, hồi quy, tối ưu và lượt đang được tham chiếu được giữ lại.</p>
            <div className="mt-3 flex flex-wrap gap-2">
              {familyRuns.length > 0 && <PillButton onClick={() => { setError(null); void vehicsimApi.downloadFamilyXosc(Number(familyId)).catch(e => setError(vi(e.message))); }} title="Tải .zip cho các lượt độc lập của họ này, gồm cả động học và CARLA">Tải .xosc lượt độc lập</PillButton>}
              {familyId && canEditRuns && <>
                <PillButton className="text-vehicsim-danger" disabled={busy} onClick={() => void cancelFamily()} title="Hủy các lượt CARLA độc lập đang chờ hoặc đang chạy của họ này">Hủy lượt đang chạy</PillButton>
                <PillButton className="text-vehicsim-danger" disabled={busy || !currentPreview || currentPreview.count === null || currentPreview.count === 0} onClick={() => void removeFamilyResults()} title="Xóa các lượt baseline CARLA đủ điều kiện của họ này, kể cả các lượt không hiển thị">Xóa lượt baseline lỗi / đã hủy</PillButton>
              </>}
            </div>
            {familyId && canEditRuns && <p role="status" className="mt-2 text-[12px] text-vehicsim-muted">
              {!currentPreview ? "Đang kiểm tra các lượt có thể xóa…" : currentPreview.count === null ? <>Không kiểm tra được lượt có thể xóa. <button type="button" className="underline underline-offset-2" onClick={() => setPreviewAttempt(n => n + 1)}>Thử lại</button></> : currentPreview.count === 0 ? "Không có lượt baseline nào đủ điều kiện xóa trong họ này." : `Có ${currentPreview.count} lượt baseline đủ điều kiện xóa; trạng thái sẽ được kiểm tra lại khi xóa.`}
            </p>}
          </details>
        )}
      <div className="mt-4 flex flex-wrap items-center justify-between gap-2 text-[12px] text-vehicsim-muted">
        <p>{showAllFamilies ? "Đang xem tất cả họ trong danh sách gần đây." : familyId ? <>Đang xem họ <b className="text-vehicsim-ink">{familyName}</b> trong danh sách gần đây.</> : "Chọn họ kịch bản để xem lượt chạy."}</p>
        <label className="flex min-h-11 items-center gap-2 font-semibold text-vehicsim-ink">
          <input type="checkbox" checked={showAllFamilies} onChange={e => setShowAllFamilies(e.target.checked)} /> Hiển thị tất cả họ
        </label>
        <p className="basis-full">Danh sách có thể chưa hiển thị các lượt cũ hơn. {showAllFamilies && familyId && <>Hủy và xóa theo họ vẫn chỉ áp dụng cho <b className="text-vehicsim-ink">{familyName}</b>.</>}</p>
      </div>
      <div className="mt-2 max-h-[420px] divide-y divide-vehicsim-line overflow-y-auto rounded-lg border border-vehicsim-line">
        {runs === null && <p role="status" className="p-4 text-[13px] text-vehicsim-muted">Đang tải lượt chạy…</p>}
        {runs?.length === 0 && <p className="p-4 text-[13px] text-vehicsim-muted">{showAllFamilies ? "Chưa có lượt CARLA trong phạm vi đang xem." : familyId ? "Không có lượt của họ này trong phạm vi đang xem." : "Chọn họ kịch bản hoặc hiển thị tất cả họ để xem lượt chạy."}</p>}
        {runs && runs.length > 0 && visibleRuns?.length === 0 && <p className="p-4 text-[13px] text-vehicsim-muted">{familyId ? "Không có lượt của họ này trong danh sách gần đây. Hãy xem tất cả họ hoặc kiểm tra số lượt có thể xóa ở trên." : "Chọn họ kịch bản hoặc hiển thị tất cả họ để xem lượt chạy."}</p>}
        {runs && visibleRuns?.map(run => (
          <div key={run.id} className={cx("flex flex-wrap items-center justify-between gap-x-5 gap-y-2 px-4 py-3.5 text-[13px]", selected === run.id && "bg-vehicsim-soft")}>
            <div className="flex min-w-0 flex-wrap items-center gap-2">
              <span className="mr-1 font-bold tabular-nums text-vehicsim-ink">{runCode(run.id)}</span>
              <Tag withIcon tone={run.status === "FAILED" ? "danger" : run.status === "COMPLETED" ? "ok" : "neutral"}>{statusLabel[run.status]}</Tag>
              <Tag tone="neutral">{ctx?.families.find(f => f.id === run.scenario_id)?.name ?? `Họ #${run.scenario_id}`}</Tag>
              {isAdmin && projectName(run.project_id) && <Tag tone="neutral">{projectName(run.project_id)}</Tag>}
              {run.aeb_mode === "OFF" && <AebSwitch on={false} />}
              {run.regression_test_id != null && <Tag tone="neutral">Hồi quy</Tag>}
              {run.optimization_trial_id != null && <Tag tone="neutral">Tối ưu</Tag>}
            </div>
            <span className="flex flex-wrap items-center gap-x-4 gap-y-2">
              <button className={compactActionClass} onClick={() => void vehicsimApi.downloadRunXosc(run.id).catch(e => setError(e.message))}>Tải .xosc</button>
              <button className={compactActionClass} disabled={run.status !== "COMPLETED"} aria-haspopup="dialog"
                onClick={() => {
                  setSelected(run.id); setData(null); setImage(null); setSensorError(null);
                  setSensorAttempt(n => n + 1); setModalOpen(true); dialogRef.current?.showModal();
                }}>Xem cảm biến</button>
              {run.status === "COMPLETED" && <Link href={`/analysis/failures/${run.id}/playback`}>Phát lại</Link>}
              {deletable(run) && (
                <button className={cx(compactActionClass, "!border-vehicsim-danger/40 !text-vehicsim-danger")} disabled={busy} aria-label={`Xóa kết quả lượt ${runCode(run.id)}`}
                  onClick={() => void removeRun(run)}>Xóa</button>
              )}
              {deletionCandidate(run) && run.has_references !== false && <span className="text-[12px] text-vehicsim-muted">{run.has_references ? "Đang được tham chiếu, không thể xóa" : "Chưa xác định được điều kiện xóa"}</span>}
              {(run.status === "PENDING" || run.status === "RUNNING") && run.regression_test_id == null && run.optimization_trial_id == null && (
                <button className={cx(compactActionClass, "!border-vehicsim-danger/40 !text-vehicsim-danger")} disabled={!canEditRuns || !inCurrentProject(run) || cancelling.has(run.id)}
                  title={!inCurrentProject(run) ? "Chỉ hủy được lượt thuộc project đang mở" : undefined}
                  aria-label={`Hủy lượt chạy ${runCode(run.id)}`} onClick={() => void cancel(run.id)}>
                  {cancelling.has(run.id) ? "Đang hủy…" : "Hủy"}
                </button>
              )}
            </span>
            {run.error_message && <p className="w-full break-words text-vehicsim-danger">{vi(run.error_message)}</p>}
          </div>
        ))}
      </div>
      <dialog ref={dialogRef} aria-labelledby="carla-sensor-title" onClose={() => setModalOpen(false)}
        className="m-auto max-h-[90dvh] w-[min(960px,calc(100%-2rem))] overflow-y-auto rounded-xl border-0 bg-vehicsim-surface p-0 text-vehicsim-ink shadow-xl backdrop:bg-black/55">
        {modalOpen && <div className="flex flex-col gap-5 p-5 sm:p-6">
        <div className="flex items-start justify-between gap-4">
          <div><h3 id="carla-sensor-title" className="text-lg font-bold">Cảm biến lượt {selected === null ? "" : runCode(selected)}</h3>
            <p className="mt-1 text-[13px] text-vehicsim-muted">Xem video và tải dữ liệu đã ghi của lượt chạy này.</p></div>
          <button autoFocus type="button" onClick={() => dialogRef.current?.close()} aria-label="Đóng cửa sổ cảm biến" className="min-h-11 min-w-11 rounded-lg border border-vehicsim-line text-sm font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-vehicsim-primary">Đóng</button>
        </div>
        <ErrorNote message={sensorError} />
      {!data && !sensorError && <p role="status" className="text-[13px] text-vehicsim-muted">Đang đọc dữ liệu cảm biến…</p>}
      {selected !== null && (data?.has_video || (!data && sensorError)) &&
        <CarlaRunVideo key={selected} runId={selected} onError={setSensorError} />}
      {data && data.run_id === selected && <>
        {data.video_pending && <p role="status" className="text-[13px] text-vehicsim-muted">Đang ghép video từ ảnh camera; video sẽ hiện ở đây khi xong. Trong lúc chờ vẫn xem được từng ảnh.</p>}
        {/* Ghép xong, ảnh PNG được dọn: ẩn ảnh đã tải thay vì hiện ảnh hỏng. */}
        {image && cameraFrame && <Image src={image} alt={`Ảnh camera CARLA ${runCode(data.run_id)}`} width={1280} height={720} unoptimized className="w-full rounded-xl" />}
        {data.camera_frames.length > 1 && <label className="text-[12px] text-vehicsim-muted">Ảnh {frame + 1} / {data.camera_frames.length}
          <input aria-label="Khung camera CARLA" type="range" min={0} max={data.camera_frames.length - 1} value={frame}
            onChange={e => setFrame(Number(e.target.value))} className="w-full" />
        </label>}
        {!data.camera_frames.length && !data.has_video && !data.video_pending && <p className="text-[13px] text-vehicsim-muted">{data.camera_skipped
          ? "Lượt tối ưu MOBO không ghi camera để chạy nhanh hơn; số đo cảm biến bên dưới vẫn đầy đủ."
          : "Lượt này không ghi camera (không có video và không có ảnh RGB). Lượt kiểm thử hồi quy chạy trước khi bật lại camera cho hồi quy cũng không có video."}</p>}
        {data.camera_frames.length > 0 && !data.has_video && !data.video_pending && <p className="text-[13px] text-vehicsim-muted">Chưa ghép được video cho lượt này (chỉ có ảnh từng khung). Lý do nằm trong <code>video.log</code> của thư mục lượt chạy; máy chạy CARLA cần ffmpeg (<code>pip install imageio-ffmpeg</code>).</p>}
        <h4 className="text-[14px] font-semibold text-vehicsim-ink">Số đo cảm biến</h4>
        <div className="grid gap-3 md:grid-cols-3">
          <StatCard label="RMS jerk lúc phanh" value={formatObjective(data.summary.rms_jerk_mps3)} note="m/s³ · tính lại từ cảm biến; không thay số đã lưu" tone="info" />
          <StatCard label="Vận tốc va chạm tương đối" value={data.summary.collisions > 0 ? formatObjective(data.summary.impact_speed_mps) : "—"}
            note={data.summary.collisions ? "m/s" : "Không có sự kiện va chạm trong dữ liệu cảm biến"} tone={data.summary.collisions ? "danger" : "info"} />
          <StatCard label="Quãng phanh ước tính" value={formatObjective(data.summary.stopping_distance_m)} note="m · có thể gồm ngoại suy; hiệu chuẩn phụ thuộc xe/profile" tone="info" />
        </div>
        <div className="flex flex-wrap gap-3">
          <PillButton onClick={() => void vehicsimApi.downloadRunXosc(data.run_id).catch(e => setSensorError(e.message))}>Tải .xosc</PillButton>
          <PillButton onClick={() => void vehicsimApi.downloadCarlaFile(data.run_id, "frames.csv").catch(e => setSensorError(e.message))}>Tải frames.csv</PillButton>
          <PillButton onClick={() => void vehicsimApi.downloadCarlaFile(data.run_id, "collisions.json").catch(e => setSensorError(e.message))}>Tải va chạm</PillButton>
          <PillButton onClick={() => void vehicsimApi.downloadCarlaFile(data.run_id, "ground_truth.csv").catch(e => setSensorError(e.message))}>Tải ground truth</PillButton>
        </div>
      </>}
      </div>}
      </dialog>
      </div>
    </Card>
    </div>
  );
}
