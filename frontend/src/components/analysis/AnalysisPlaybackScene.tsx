"use client";

import { ScenarioMap } from "@/components/ScenarioMap";
import type { Frame, MotionTelemetryPoint, Playback, SimEvent } from "@/types/vehicsim";
import { finite } from "./analysisRunData";
import { PLAYBACK_LAYERS, frameStatus, type PlaybackAebMode, type PlaybackLayer } from "./playbackPresentation";
import { formatMeasurement, speedKmh } from "./analysisMetricFormat";
import styles from "./AnalysisPlayback.module.css";

const measured = formatMeasurement;

export function PlaybackScene({ playback: pb, frame, time, path, trajectoryComplete, aebX, detectionX, events, layers, onToggle }: {
  playback: Playback; frame: Frame | null; time: number; path: { t: number; x: number; ped_y: number }[];
  trajectoryComplete: boolean;
  aebX: number | null; detectionX: number | null; events: SimEvent[]; layers: Set<PlaybackLayer>; onToggle: (layer: PlaybackLayer) => void;
}) {
  const targetOnCrossing = frame && finite(frame.ped_x) && finite(pb.crossing_x) && Math.abs(frame.ped_x - pb.crossing_x) < 1e-6;
  const canDraw = frame && finite(frame.ego_x) && finite(frame.ped_y) && targetOnCrossing
    && finite(pb.vehicle_length_m) && pb.vehicle_length_m > 0 && finite(pb.vehicle_width_m) && pb.vehicle_width_m > 0 && path.length > 0;
  return <section className={`analysis-panel ${styles.stack}`} aria-label="Cảnh playback đã ghi">
    <div className={styles.sceneHeader}><div><h2>Nhìn từ trên</h2><p className="analysis-caption">{frame ? `Khung đã ghi: ${frame.t.toFixed(2)} s` : "Chưa có khung tại mốc này"}</p></div>
      <details><summary>Tùy chọn hiển thị</summary><div className={styles.layers} aria-label="Lớp hiển thị">{PLAYBACK_LAYERS.map(layer => <button key={layer} type="button" aria-pressed={layers.has(layer)} onClick={() => onToggle(layer)}>{layer === "GT mô phỏng" ? "Vị trí người đi bộ" : layer === "Nhận thức" ? "Hệ thống phát hiện" : layer}</button>)}</div></details>
    </div>
    <div className={styles.sceneViewport}>{canDraw ? <ScenarioMap height={360} crossingX={pb.crossing_x} vehicleLengthM={pb.vehicle_length_m} vehicleWidthM={pb.vehicle_width_m}
      path={path} pedY={path.map(point => point.ped_y)} egoX={frame.ego_x} pedYNow={frame.ped_y}
      perceivedY={finite(frame.perceived_y) ? frame.perceived_y : null} aebX={aebX} detectionX={detectionX}
      collision={events.some(event => event.kind === "collision" && time >= event.t)}
      showGroundTruth={layers.has("GT mô phỏng")} showPerception={layers.has("Nhận thức")} showTrajectories={layers.has("Quỹ đạo") && trajectoryComplete}
      egoLabelAbove groundTruthColor="var(--color-vehicsim-ok)" perceptionColor="var(--color-vehicsim-perception)"
      egoLabel={`Xe đang đánh giá · ${measured(speedKmh(frame.ego_v), "km/h")}`} pedestrianLabel="Người đi bộ"
      labels={[
        ...(layers.has("Nhận thức") && frame.detected && finite(frame.confidence) ? [{ x: pb.crossing_x - 4, y: 28, text: "Hệ thống phát hiện", color: "var(--color-vehicsim-perception)" }] : []),
        ...(layers.has("GT mô phỏng") && finite(frame.ped_vy) ? [{ x: pb.crossing_x + 1, y: 196, text: `Người đi bộ · ${formatMeasurement(frame.ped_vy, "", 2)} m/s`, color: "var(--color-vehicsim-ok)" }] : []),
      ]} /> : <div className="analysis-state">{frame ? "Không đủ dữ liệu vị trí để dựng cảnh lúc này." : "Chưa có khung hình ở thời điểm đang xem."}</div>}</div>
    <div className={styles.legend}><span><i style={{ background: "var(--color-vehicsim-ok)" }} />Vị trí người đi bộ</span><span><i style={{ background: "var(--color-vehicsim-perception)" }} />Hệ thống phát hiện</span><span><i style={{ background: "var(--color-vehicsim-decision)" }} />Quỹ đạo xe</span></div>
    {!trajectoryComplete && <p className="analysis-caption" data-playback-path-quality>Không hiển thị quỹ đạo vì dữ liệu vị trí chưa liên tục.</p>}
  </section>;
}

export function PlaybackFacts({ frame, time, motion, events, mode }: { frame: Frame | null; time: number; motion?: MotionTelemetryPoint; events: SimEvent[]; mode?: PlaybackAebMode }) {
  const status = frame ? frameStatus(frame, time, events, mode) : null;
  return <section className="analysis-panel" aria-label="Số đo khung playback">
    <div className={styles.factHeading}><h2>Tại thời điểm này</h2>{status && <span className={status.cls}>{status.label}</span>}</div>
    <p className="analysis-caption mt-2">{frame ? `Khung ${frame.t.toFixed(2)} s · Thời gian đang xem ${time.toFixed(2)} s` : "Chưa có khung để đọc số đo."}</p>
    <div className={styles.facts}>
      <Stat label="Tốc độ xe" value={measured(speedKmh(frame?.ego_v), "km/h")} />
      <Stat label="Khoảng cách tới vạch băng qua" value={measured(motion?.crossing_distance_m, "m", 2, true)} />
      <Stat label="Vận tốc người đi bộ" value={measured(frame?.ped_vy, "m/s")} />
    </div>
  </section>;
}
function Stat({ label, value }: { label: string; value: string }) {
  return <div className={styles.fact}><span>{label}</span><strong>{value}</strong></div>;
}
