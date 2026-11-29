"use client";

import { useCallback, useEffect, useMemo, useReducer, useState } from "react";
import Link from "next/link";
import { useParams, useSearchParams } from "next/navigation";
import { VehicSimPage } from "@/components/VehicSimPage";
import { MotionTelemetryChart, MOTION_SIGNALS, type MotionSignal } from "@/components/MotionTelemetryChart";
import { ErrorNote, PillButton, runCode } from "@/components/VehicSimUi";
import { AnalysisScope, AnalysisBadge, AnalysisLoading, analysisError, analysisOrigin, analysisReturn, analysisRunId } from "@/components/analysisUi";
import { PlaybackScene, PlaybackFacts } from "@/components/analysis/AnalysisPlaybackScene";
import { PlaybackTimeline, PlaybackEvents } from "@/components/analysis/AnalysisPlaybackTimeline";
import { PLAYBACK_LAYERS, playbackPresentation, verifiedMappings, verifiedPlaybackIdentity, type PlaybackLayer, type PlaybackLink, type ReportFrameMapping } from "@/components/analysis/playbackPresentation";
import { finite } from "@/components/analysis/analysisRunData";
import { classificationPresentation } from "@/components/analysis/analysisClassificationData";
import { initialPlaybackClock, playbackClockReducer, playbackIndexAt } from "@/components/analysis/playbackClockData";
import styles from "@/components/analysis/AnalysisPlayback.module.css";
import { vehicsimApi } from "@/services/vehicsim";
import { failureAnalysisV3 } from "@/services/failureAnalysisV3";
import { useVehicSimContext } from "@/components/VehicSimContext";
import type { Frame, MotionTelemetryPoint, Playback, SimEvent } from "@/types/vehicsim";

const NO_FRAMES: Frame[] = [], NO_EVENTS: SimEvent[] = [];

/** Run để mở so sánh: đúng run cùng cặp khi trang kiểm chứng truyền `compare`, nếu không thì run khác cấu hình cùng biến thể. */
function relatedRun(pb: Playback | null, compareId: number | null): { related: Playback["related_runs"][number] | undefined; paired: boolean } {
  if (!pb) return { related: undefined, paired: false };
  if (compareId === null) return { related: pb.related_runs?.find(run => run.config !== pb.config), paired: false };
  const run = pb.related_runs?.find(item => item.run_id === compareId);
  return { related: run, paired: Boolean(run) };
}
const compareQuery = (compareId: number | null) => (compareId === null ? "" : `&compare=${compareId}`);
type Result = { key: string; data: Playback | null; view: ReturnType<typeof playbackPresentation> | null; error: string | null };

export default function PlaybackPage() {
  const { runId } = useParams<{ runId: string }>();
  return <AnalysisScope><PlaybackContent key={runId} /></AnalysisScope>;
}

function PlaybackContent() {
  const { runId } = useParams<{ runId: string }>();
  const validId = analysisRunId(runId);
  const params = useSearchParams();
  const { ctx } = useVehicSimContext();
  const reportId = params.get("fa_report"), executionId = params.get("fa_execution");
  const projectId = ctx?.project.id;
  const returnTo = analysisReturn(params.get("returnTo"));
  const returnQuery = `returnTo=${encodeURIComponent(returnTo)}`;
  const origin = analysisOrigin(returnTo);
  /** Run cùng cặp kiểm chứng (cùng biến thể, seed, xe, simulator) do trang kiểm chứng truyền sang. */
  const compareId = analysisRunId(params.get("compare") ?? "");
  const signal = (MOTION_SIGNALS.some(item => item.key === params.get("signal")) ? params.get("signal") : "ego_accel_mps2") as MotionSignal;
  const [refresh, setRefresh] = useState(0);
  const requestKey = `${runId}:${refresh}`;
  const [result, setResult] = useState<Result | null>(null);
  const current = result?.key === requestKey ? result : null;
  const pb = current?.data ?? null;
  const view = current?.view;
  const error = validId === null ? "Mã lượt chạy không hợp lệ." : current?.error ?? null;
  const loading = validId !== null && result?.key !== requestKey;
  const [actionError, setActionError] = useState<{ id: string; message: string } | null>(null);
  const [linkResult, setLinkResult] = useState<{ key: string; data: PlaybackLink | null; error: string | null } | null>(null);
  const linkKey = `${projectId}:${runId}:${reportId}:${executionId}:${refresh}`;
  const link = linkResult?.key === linkKey ? linkResult.data : null;
  const [clock, dispatch] = useReducer(playbackClockReducer, initialPlaybackClock);
  const t = clock.key === requestKey ? clock.time : 0;
  const playing = clock.key === requestKey && clock.playing;
  const speed = clock.key === requestKey ? clock.speed : 0.5;
  const [layers, setLayers] = useState<Set<PlaybackLayer>>(new Set(PLAYBACK_LAYERS));
  const frames = view?.frames ?? NO_FRAMES, events = view?.events ?? NO_EVENTS;
  const duration = view?.duration ?? 0;
  const frameIndex = useMemo(() => playbackIndexAt(frames, t), [frames, t]);
  const frame = frames[frameIndex] ?? null;
  const mappings = verifiedMappings(link, pb);

  const replaceQuery = useCallback((values: Record<string, string | number>) => {
    const next = new URLSearchParams(window.location.search);
    for (const [key, value] of Object.entries(values)) next.set(key, String(value));
    window.history.replaceState(null, "", `/analysis/failures/${runId}/playback?${next}`);
  }, [runId]);

  useEffect(() => {
    if (validId === null) return;
    let active = true;
    vehicsimApi.playback(validId).then(data => {
      if (!active) return;
      if (data?.run_id !== validId) throw new Error("Dữ liệu trả về không khớp lượt chạy đang mở.");
      const prepared = playbackPresentation(data);
      const query = new URLSearchParams(window.location.search);
      const rawTime = query.get("t"), requested = rawTime === null ? Number.NaN : Number(rawTime);
      const focus = finite(requested) ? requested : prepared.frames[0]?.t ?? 0;
      const rate = Number(query.get("rate"));
      setResult({ key: requestKey, data, view: prepared, error: null });
      dispatch({ type: "load", key: requestKey, time: focus, start: prepared.frames[0]?.t ?? 0,
        end: prepared.duration, canPlay: prepared.canPlay, speed: rate });
    }).catch(err => { if (active) setResult({ key: requestKey, data: null, view: null, error: analysisError(err) }); });
    return () => { active = false; };
  }, [runId, validId, requestKey]);

  useEffect(() => {
    if (!reportId || !executionId || !projectId || validId === null || !pb) return;
    let active = true;
    vehicsimApi.playback(validId).then(latest => {
      if (latest.run_id !== pb.run_id || latest.scenario_id !== pb.scenario_id || latest.variant_id !== pb.variant_id || latest.seed !== pb.seed || latest.aeb_mode !== pb.aeb_mode
        || JSON.stringify(latest.frames) !== JSON.stringify(pb.frames) || JSON.stringify(latest.events) !== JSON.stringify(pb.events))
        throw new Error("Dữ liệu lượt chạy đã thay đổi. Hãy tải lại phát lại.");
      return failureAnalysisV3.playbackLink(projectId, reportId, executionId, validId);
    })
      .then(data => { if (active) setLinkResult({ key: linkKey, data, error: null }); })
      .catch(err => { if (active) setLinkResult({ key: linkKey, data: null, error: analysisError(err) }); });
    return () => { active = false; };
  }, [projectId, reportId, executionId, validId, pb, linkKey]);

  useEffect(() => {
    if (!playing || !pb) return;
    let raf = 0, previous: number | null = null;
    const step = (now: number) => {
      if (document.hidden) { dispatch({ type: "pause", key: requestKey, background: true }); return; }
      const elapsed = previous === null ? 0 : (now - previous) / 1000;
      previous = now;
      dispatch({ type: "tick", key: requestKey, elapsed });
      raf = requestAnimationFrame(step);
    };
    raf = requestAnimationFrame(step);
    return () => { cancelAnimationFrame(raf); };
  }, [playing, speed, pb, requestKey]);

  // Stop the animation before a same-tab navigation starts. Continuous frame updates
  // can otherwise keep a large trace rendering while Next is transitioning away.
  useEffect(() => {
    if (!playing) return;
    const leave = (event: MouseEvent) => {
      if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      const link = event.target instanceof Element ? event.target.closest("a[href]") : null;
      if (link instanceof HTMLAnchorElement && (!link.target || link.target === "_self") && !link.hasAttribute("download"))
        dispatch({ type: "pause", key: requestKey });
    };
    document.addEventListener("click", leave, true);
    return () => document.removeEventListener("click", leave, true);
  }, [playing, requestKey]);

  useEffect(() => {
    if (!pb) return;
    const hidden = () => { if (document.hidden) dispatch({ type: "pause", key: requestKey, background: true }); };
    document.addEventListener("visibilitychange", hidden);
    hidden();
    return () => document.removeEventListener("visibilitychange", hidden);
  }, [pb, requestKey]);

  // Store only paused positions; the animation clock never writes history every frame.
  useEffect(() => {
    if (pb && view?.durationValid && clock.key === requestKey && !playing) replaceQuery({ t });
  }, [pb, view, t, playing, replaceQuery, clock.key, requestKey]);

  const seek = useCallback((time: number) => {
    if (!finite(time)) return;
    dispatch({ type: "seek", key: requestKey, time });
  }, [requestKey, dispatch]);
  const stepFrame = useCallback((dir: 1 | -1) => {
    const target = dir > 0 ? frames.find(frame => frame.t > t) : [...frames].reverse().find(frame => frame.t < t);
    if (target) seek(target.t);
  }, [frames, t, seek]);
  const seekMapped = async (item: ReportFrameMapping) => {
    if (!projectId || !reportId || !executionId || validId === null || !pb) return;
    try {
      // Playback-link is a snapshot. Refresh the projection and recheck before each
      // report-event jump; a changed run must be reloaded, never silently matched.
      const latest = await vehicsimApi.playback(validId);
      const checked = await failureAnalysisV3.playbackLink(projectId, reportId, executionId, validId);
      if (JSON.stringify(latest.frames) !== JSON.stringify(pb.frames) || JSON.stringify(latest.events) !== JSON.stringify(pb.events)
        || !verifiedMappings(checked, latest).some(m => m.report_pointer === item.report_pointer && m.frame_index === item.frame_index && m.time_s === item.time_s))
        throw new Error("Dữ liệu đã thay đổi hoặc chưa thể xác minh khung này. Hãy tải lại phát lại.");
      setLinkResult({ key: linkKey, data: checked, error: null });
      seek(item.time_s);
    } catch (err) { setLinkResult({ key: linkKey, data: null, error: analysisError(err) }); }
  };
  const toggle = (layer: PlaybackLayer) => setLayers(previous => {
    const next = new Set(previous); if (next.has(layer)) next.delete(layer); else next.add(layer); return next;
  });
  const recordedPath = useMemo(() => frames.map(point => finite(point.ego_x) && finite(point.ped_y)
    ? { t: point.t, x: point.ego_x, ped_y: point.ped_y } : null), [frames]);
  const path = useMemo(() => recordedPath.slice(0, frameIndex + 1)
    .filter((point): point is NonNullable<typeof point> => point !== null), [recordedPath, frameIndex]);
  const trajectoryComplete = useMemo(() => recordedPath.every(point => point !== null) && view?.invalidFrames === 0
    && view.duplicateFrames === 0 && view.backwardFrames === 0 && finite(pb?.crossing_x)
    && frames.every(point => finite(point.ped_x) && Math.abs(point.ped_x - pb.crossing_x) < 1e-6), [recordedPath, view, pb, frames]);
  const motionIndex = useMemo(() => {
    const index = new Map<number, MotionTelemetryPoint | null>();
    for (const point of pb?.motion_telemetry ?? []) {
      if (!finite(point.t) || point.t < 0 || point.t > duration) continue;
      index.set(point.t, index.has(point.t) || view?.ambiguousTimes.has(point.t) ? null : point);
    }
    return index;
  }, [pb, view, duration]);
  // Ambiguous duplicate timestamps cannot establish an exact frame/projection join.
  const motion = frame ? motionIndex.get(frame.t) ?? undefined : undefined;
  const { related, paired } = relatedRun(pb, compareId);
  const v3Href = reportId && executionId ? `/analysis/failures?${new URLSearchParams({ fa_execution: executionId, fa_report: reportId })}` : null;
  const detailHref = v3Href ?? `/analysis/failures/${runId}?section=telemetry&t=${t}&signal=${signal}&${returnQuery}${compareQuery(compareId)}`;
  const enabled = Boolean(view?.durationValid && frames.length);
  const evaluated = pb ? classificationPresentation(pb).trusted : false;
  const referenceCollision = pb?.aeb_mode === "OFF" && events.some(event => event.kind === "collision");
  return <VehicSimPage step={origin.testId !== null ? 5 : 3} title={validId === null ? "Lượt chạy không hợp lệ" : `Mô phỏng phát lại ${runCode(validId)}`}
    crumbs={[...origin.crumbs, { label: validId === null ? "Mã không hợp lệ" : `Lượt chạy ${runCode(validId)}`, href: detailHref }, { label: "Phát lại" }]}
    badges={pb && <><AnalysisBadge value={pb.status} />{(referenceCollision || (evaluated && (pb.aeb_mode !== "OFF" || ["COLLISION", "NEAR_MISS", "SAFE"].includes(pb.outcome)))) && <AnalysisBadge value={referenceCollision ? "COLLISION" : pb.outcome} />}{evaluated && pb.aeb_mode !== "OFF" && pb.failure_class && <AnalysisBadge value={pb.failure_class} />}</>}
    subtitle={pb ? `Xem lại diễn biến động học va chạm và phản ứng phanh trên ${pb.simulator ?? "bộ mô phỏng"}.` : "Đang đọc dữ liệu phát lại từ API."}
    actions={<>
      <PillButton disabled={!pb} title="Xuất OpenSCENARIO cùng cấu hình và seed của lượt này" onClick={() => {
        setActionError(null); void vehicsimApi.downloadRunXosc(Number(runId)).catch(err => setActionError({ id: runId, message: analysisError(err) }));
      }}>Tải .xosc</PillButton>
      {pb && <PillButton variant="dark" href={detailHref}>{v3Href ? "Về báo cáo phân tích V3" : "Xem phân tích run"}</PillButton>}
    </>}>
    <div><Link className="text-[13px] font-semibold text-vehicsim-decision" href={returnTo}>{origin.back}</Link></div>
    <ErrorNote message={error ?? (actionError?.id === runId ? actionError.message : null)} />
    {error && <div><button className="analysis-button" onClick={() => setRefresh(value => value + 1)}>Thử tải lại</button></div>}
    {loading && <AnalysisLoading />}
    {pb && view && <>
      <section className={`analysis-panel ${styles.stack}`} aria-label="Nguồn dữ liệu playback">
        <dl className={styles.meta}><div><dt>Biến thể / seed</dt><dd>{pb.variant} · seed {pb.seed}</dd></div><div><dt>Chế độ AEB</dt><dd>{pb.aeb_mode === "OFF" ? "AEB TẮT" : pb.aeb_mode === "ON" ? "AEB BẬT" : "CHƯA RÕ CHẾ ĐỘ AEB"}</dd></div><div><dt>Cấu hình AEB</dt><dd>{pb.config}</dd></div><div><dt>Phương tiện</dt><dd>{pb.vehicle}</dd></div><div><dt>Khung / sự kiện hợp lệ</dt><dd>{frames.length} khung · {events.length} sự kiện</dd></div></dl>
        {pb.aeb_mode === "OFF" && <p className="analysis-caption">AEB tắt: các mốc AEB/FCW là kết quả tính toán shadow; không áp dụng phanh AEB.</p>}
        {!reportId && <p className="analysis-caption">Chưa chọn báo cáo phân tích V3 cho lượt phát lại này. Có thể xem dữ liệu phát lại thông thường.</p>}
        {Boolean(reportId) !== Boolean(executionId) && <p role="alert">Liên kết báo cáo chưa đầy đủ. Mở lại từ kết quả phân tích V3 để đối chiếu.</p>}
        {reportId && executionId && linkResult?.key !== linkKey && <p role="status">Đang kiểm tra liên kết báo cáo và dữ liệu phát lại…</p>}
        {reportId && executionId && linkResult?.key === linkKey && linkResult.error && <p role="alert">Chưa thể liên kết báo cáo với lượt phát lại: {linkResult.error}</p>}
        {link && <p className="analysis-caption">{verifiedPlaybackIdentity(link, pb) ? `Đã đối chiếu báo cáo với lượt ${runId}, lần thử ${link.report_attempt}.` : "Chưa xác minh được báo cáo và dữ liệu phát lại cùng nguồn."} {link.reason_details.map(item => item?.explanation_vi).filter(Boolean).join(" ")}</p>}
        <p className={styles.source} data-carla={pb.simulator?.startsWith("carla")}>Cảnh dựng từ tọa độ API, không phải video cảm biến. Sự kiện và số đo dùng kết quả đã ghi; gia tốc/jerk có thể do lõi xử lý, không mặc định là IMU thô.
          {pb.simulator?.startsWith("carla") && " Hiệu chuẩn CARLA phụ thuộc xe/profile; API chưa xác nhận calibration từng run; số liệu phục vụ quan sát/đối chiếu."}</p>
        {!evaluated && <p role="status" className="analysis-caption">Dữ liệu run chưa đủ điều kiện để kết luận AEB. Playback chỉ hiển thị dữ liệu đã ghi.</p>}
        {!view.durationValid && <p role="status">Thời lượng từ API không hợp lệ. Chưa thể phát lại.</p>}
        {view.durationValid && !frames.length && <p role="status">Không có frame telemetry hợp lệ để phát lại.</p>}
        {view.invalidFrames > 0 && <p className="analysis-caption">{view.invalidFrames} khung có timestamp không hợp lệ hoặc nằm ngoài khoảng phát.</p>}
        {(view.duplicateFrames > 0 || view.backwardFrames > 0) && <p className="analysis-caption" data-playback-quality>
          Chất lượng timestamp: {view.duplicateFrames} khung trùng, {view.backwardFrames} mốc lùi. Lookup sắp theo thời gian, giữ nguyên giá trị gốc;
          cùng timestamp chọn bản ghi sau cùng. Projection trùng timestamp không được gắn như số đo duy nhất.
        </p>}
        {related && (paired
          ? <div><PillButton href={`/analysis/failures/${related.run_id}/playback?${returnQuery}&compare=${runId}`}>Mở run cùng cặp · AEB {related.config}</PillButton><p className="analysis-caption mt-2">Cặp của lần kiểm chứng: cùng biến thể, seed, xe và simulator.</p></div>
          : <div><PillButton href={`/analysis/failures/${related.run_id}/playback?${returnQuery}`}>Mở run liên quan · AEB {related.config}</PillButton><p className="analysis-caption mt-2">API xác nhận cùng biến thể. Cần đối chiếu seed, xe và simulator trước khi so sánh.</p></div>)}
      </section>
      <div className={styles.layout}>
        <div className={styles.stack}>
          <PlaybackScene playback={pb} frame={frame} time={t} path={path} trajectoryComplete={trajectoryComplete} aebX={null} detectionX={null} events={NO_EVENTS} layers={layers} onToggle={toggle} />
          <PlaybackTimeline duration={duration} time={t} frameTime={frame?.t} playing={playing} speed={speed} enabled={enabled} canPlay={view.canPlay} start={frames[0]?.t ?? 0} backgroundPaused={clock.backgroundPaused} hasPreviousFrame={frames.some(item => item.t < t)} hasNextFrame={frames.some(item => item.t > t)}
            onSeek={seek} onFrame={stepFrame} onSpeed={rate => { dispatch({ type: "rate", key: requestKey, speed: rate }); replaceQuery({ rate }); }} onPlayPause={() => {
              if (!document.hidden) dispatch({ type: "toggle", key: requestKey });
            }} />
        </div>
        <div className={styles.stack}>
          <PlaybackFacts frame={frame} time={t} motion={motion} events={NO_EVENTS} mode={pb.aeb_mode} />
          <PlaybackEvents entries={view.entries} mappings={mappings} enabled={enabled} ignored={view.invalidEvents} mode={pb.aeb_mode} onMappedSeek={item => void seekMapped(item)} />
        </div>
      </div>
      <details><summary>Biểu đồ số liệu kỹ thuật</summary><MotionTelemetryChart key={pb.run_id} timeEnd={duration} points={pb.motion_telemetry ?? []} markers={[]} cursor={t}
        selectedField={signal} onFieldChange={signal => replaceQuery({ signal })} /></details>
    </>}
  </VehicSimPage>;
}
