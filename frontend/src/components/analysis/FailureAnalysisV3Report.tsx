"use client";

import { diagnosticPresentation, hypothesisPresentation, objectivePresentation, object, type DiagnosticReport } from "./failureAnalysisV3Data";
import styles from "./FailureAnalysisV3.module.css";

type Measure = { value: number; clock: string | null; frame: string | null; conditional: boolean };
const list = (value: unknown) => Array.isArray(value) ? value.map(object) : [];
const text = (value: unknown) => typeof value === "string" && value.trim() ? value : null;
const fmt = (n: number) => n.toLocaleString("vi-VN", { maximumFractionDigits: 3 });
function measure(value: unknown, unit: string, allowNegative = false): Measure | null {
  const e = object(value);
  if (!["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(e.status)) || e.unit !== unit ||
      typeof e.value !== "number" || !Number.isFinite(e.value) || (!allowNegative && e.value < 0)) return null;
  return { value: e.value, clock: text(e.clock_id), frame: text(e.frame_id), conditional: e.status === "CONDITIONAL" };
}
const display = (m: Measure | null, unit: string) => m ? `${fmt(m.value)} ${unit}` : "Chưa có";

/** Present the claims already made by the report; calculations and diagnosis remain on the server. */
export function FailureAnalysisV3Report({ data, declaredIdentity, project, families = [] }: {
  data: DiagnosticReport; declaredIdentity?: Record<string, unknown>; project?: number; families?: { id: number; name: string }[];
}) {
  const report = data.report, result = diagnosticPresentation(report);
  const mode = object(data.input.mode);
  const modeKnown = ["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(mode.status));
  const off = modeKnown && mode.value === "OFF";
  const modeText = modeKnown && (mode.value === "ON" || mode.value === "OFF")
    ? `AEB ${mode.value === "ON" ? "bật" : "tắt"}${mode.status === "CONDITIONAL" ? " (cần xác minh)" : ""}`
    : "Chưa xác định chế độ AEB";
  const declared = object(declaredIdentity), declaredProject = object(declared.project_id);
  const declaredInProject = project !== undefined && ["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(declaredProject.status)) && String(declaredProject.value) === String(project);
  const identity = (key: string) => {
    const usable = (v: Record<string, unknown>) => ["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(v.status)) && (typeof v.value === "number" || typeof v.value === "string");
    const direct = object(data.input[key]), fallback = object(declared[key]);
    const value = usable(direct) ? direct : declaredInProject && usable(fallback) ? fallback : null;
    return value ? { id: String(value.value), conditional: value.status === "CONDITIONAL" || value === fallback } : null;
  };
  const variant = identity("variant_id"), scenario = identity("scenario_id");
  const familyName = scenario ? families.find(f => String(f.id) === scenario.id)?.name : undefined;
  const physics = object(report.physics_comparison), simulator = object(physics.simulator);
  const simValue = ["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(simulator.status)) ? text(simulator.value)?.toLowerCase() : null;
  const simulatorName = simValue?.includes("carla") ? "CARLA" : simValue?.includes("kinematic") ? "Kinematic" : "Mô phỏng";

  const timeline = object(report.aeb_timeline), impact = object(report.impact_analysis);
  const actualTimeline = timeline.hypothetical !== true && !off && object(report.observed_behavior).value !== "OFF_HYPOTHETICAL_ONLY";
  const times = [
    { label: "Phát hiện mục tiêu", value: actualTimeline ? measure(timeline.detection, "s") : null },
    { label: "Quyết định phanh", value: actualTimeline ? measure(timeline.decision, "s") : null },
    { label: "Ghi nhận lệnh phanh", value: actualTimeline ? measure(timeline.command_onset, "s") : null },
    { label: "Va chạm ghi nhận", value: impact.admissible_recorded_contact === true ? measure(impact.contact_time, "s") : null },
  ].filter((item): item is { label: string; value: Measure } => item.value !== null);
  const clocks = new Set(times.map(item => item.value.clock));

  const screen = list(report.feasibility_results).find(item => item.id === "CONDITIONAL_BRAKE_ONLY_STOPPING_SCREEN");
  const physicsScreen = list(physics.items).find(item => item.id === "STOPPING_SCREEN");
  const detectionScreen = list(screen?.pointwise_screens).find(item => item.event === "DETECTION" &&
    measure(item.available_distance, "m") && measure(item.stopping_distance, "m") && measure(item.unbuffered_stopping_margin, "m", true));
  const useDetection = !measure(physicsScreen?.modeled ?? screen?.stopping_distance, "m") && !!detectionScreen;
  const available = measure(useDetection ? detectionScreen?.available_distance : physicsScreen?.observed ?? screen?.available_distance, "m");
  const required = measure(useDetection ? detectionScreen?.stopping_distance : physicsScreen?.modeled ?? screen?.stopping_distance, "m");
  const margin = measure(useDetection ? detectionScreen?.unbuffered_stopping_margin : physicsScreen?.difference ?? screen?.unbuffered_stopping_margin, "m", true);
  const reference = measure(useDetection ? detectionScreen?.reference_time : physicsScreen?.reference_time ?? screen?.reference_time, "s");
  const comparable = available && required && margin && available.clock && available.clock === required.clock &&
    available.clock === margin.clock && available.frame && available.frame === required.frame && available.frame === margin.frame;
  const referenceBasis = String(screen?.reference_basis ?? "");
  const referenceName = useDetection ? "phát hiện mục tiêu" : referenceBasis.startsWith("HYPOTHETICAL_GT_")
    ? "quyết định giả định" : off ? "quyết định giả lập" : "quyết định phanh";

  const pair = object(report.paired_mitigation), validPair = ["MATCHED_RECORDED_CONTEXT", "MATCHED_DECLARED_CONTEXT"].includes(String(pair.pairing_status));
  const reduction = validPair ? measure(pair.observed_speed_reduction, "m/s", true) : null;
  const onSpeed = validPair ? measure(pair.on_relative_speed, "m/s") : null;
  const offSpeed = validPair ? measure(pair.off_relative_speed, "m/s") : null;
  const offRun = text(pair.off_run_key);
  const hypotheses = hypothesisPresentation(report);
  const headline = result.candidates.length === 1 && result.candidates[0].supported
    ? `Có dấu hiệu ${result.candidates[0].label.toLocaleLowerCase("vi")}`
    : result.conclusion.replace("Chưa đủ dữ liệu kết luận", "Chưa xác định được loại lỗi");
  const confirmed = object(report.confirmed_root_cause);
  const causeNames: Record<string, string> = {
    TARGET_DETECTION: "phát hiện mục tiêu", TRIGGER_CONDITION: "điều kiện kích hoạt", INTERVENTION_TIMING: "thời điểm can thiệp",
    BRAKING_DELAY: "độ trễ phanh", DECELERATION: "mức giảm tốc", BRAKE_BUILDUP: "tốc độ tăng lực phanh",
    RISK_PREDICTION: "dự đoán nguy cơ", PHYSICAL_LIMIT: "giới hạn vật lý", EXTERNAL: "điều kiện bên ngoài AEB",
  };
  const confirmedCause = ["OBSERVED", "DERIVED"].includes(String(confirmed.status)) ? causeNames[String(confirmed.value)] : null;
  const objectiveFoundation = object(object(report.data_foundation).objectives);
  const impactBasis = object(objectiveFoundation.impact_speed_mps).basis;
  const impactNote = impactBasis === "RELATIVE_SPEED_AT_CORE_COLLISION_TICK" ? "Tốc độ tương đối tại va chạm."
    : impactBasis === "EGO_SPEED_AT_CORE_COLLISION_TICK" ? "Tốc độ của xe tại va chạm."
    : "Định nghĩa tốc độ chưa được xác định.";
  const objectiveNames: Record<string, string> = { rms_jerk_mps3: "Độ giật của xe", impact_speed_mps: "Tốc độ va chạm", stopping_distance_m: "Quãng đường dừng" };
  const objectiveNotes: Record<string, string> = { rms_jerk_mps3: "Mức thay đổi gia tốc.", impact_speed_mps: impactNote, stopping_distance_m: "Có thể gồm phần ước tính sau khi lượt chạy kết thúc." };

  return <article className={styles.report} aria-label="Kết quả phân tích">
    <header>
      <p>{scenario ? `Họ kịch bản ${familyName ?? `#${scenario.id}`}${scenario.conditional ? " (theo khai báo)" : ""}` : "Chưa xác định họ kịch bản"} · {variant ? `Biến thể #${variant.id}${variant.conditional ? " (theo khai báo)" : ""}` : "Chưa xác định biến thể"} · Lượt chạy {data.input.run_key} · {simulatorName} · {modeText}</p>
      <h2>{off ? "AEB tắt — lượt đối chứng" : headline}</h2>
      <p>{result.outcomeText}. {off ? "Không đánh giá lỗi AEB ở lượt này" : result.behaviorText}.</p>
      {!off && confirmedCause && <p>Nguyên nhân đã xác nhận: {confirmedCause}.</p>}
      {!off && !confirmedCause && result.candidates.length > 0 && hypotheses.length > 0 && <p>Hướng cần kiểm tra: {hypotheses[0].label.toLocaleLowerCase("vi")}. Nguyên nhân chưa được xác nhận.</p>}
    </header>

    <section aria-label="Ba chỉ số chính"><h3>Ba chỉ số chính</h3><dl className={styles.metrics}>
      {objectivePresentation(report).map(metric => <div key={metric.key} className={styles.metric}>
        <dt>{objectiveNames[metric.key]}</dt><dd><strong>{metric.text.replace("N/A — ", "").replace(" · có điều kiện", " (cần xác minh)")}</strong></dd><small>{objectiveNotes[metric.key]}</small>
      </div>)}
    </dl></section>

    <section><h3>{simulatorName} ghi nhận</h3>
      {times.length ? <div className={styles.table}><table><tbody>{times.map(item =>
        <tr key={item.label}><th scope="row">{item.label}</th><td>{display(item.value, "s")}{item.value.conditional ? " (cần xác minh)" : ""}</td></tr>
      )}{times.some(item => item.label === "Va chạm ghi nhận") && list(physics.items).some(item => item.id === "COLLISION_TIME" && item.comparability === "NOT_COMPARABLE") && <tr><th scope="row">Thời điểm va chạm dự đoán</th><td>Chưa có dự đoán phù hợp</td></tr>}</tbody></table></div> : <p>Chưa có mốc thời gian để hiển thị.</p>}
      {times.length > 1 && (clocks.size > 1 || clocks.has(null)) && <p className="analysis-caption">Các mốc có thể dùng đồng hồ khác nhau; không lấy hiệu thời gian giữa chúng.</p>}
    </section>

    <section><h3>So sánh khoảng cách dừng</h3>
      {comparable ? <>
        <p>Tại lúc {referenceName}{reference ? ` (${display(reference, "s")})` : ""}:</p>
        <div className={styles.table}><table><tbody>
          <tr><th scope="row">Khoảng cách còn lại, suy ra từ vị trí trong {simulatorName}</th><td>{display(available, "m")}</td></tr>
          <tr><th scope="row">Quãng đường cần dừng theo tính toán</th><td>{display(required, "m")}</td></tr>
          <tr><th scope="row">Chênh lệch</th><td>{margin.value < 0 ? `Thiếu ${fmt(-margin.value)} m` : margin.value > 0 ? `Dư ${fmt(margin.value)} m` : "Vừa đủ"}</td></tr>
        </tbody></table></div>
        <p className="analysis-caption">Phép tính theo đường thẳng và điều kiện phanh giả định; khoảng cách suy ra từ vị trí, chưa phải khoảng hở đo giữa hai vật. Kết quả này không tự xác nhận tránh được va chạm hoặc nguyên nhân lỗi.</p>
      </> : <p>Chưa có đủ số liệu cùng thời điểm để so sánh.</p>}
    </section>

    {onSpeed && offSpeed && reduction && <section><h3>So sánh lượt bật và tắt AEB</h3>
      <div className={styles.table}><table><tbody>
        <tr><th scope="row">AEB bật — tốc độ tương đối trước va chạm</th><td>{display(onSpeed, "m/s")}{onSpeed.conditional ? " (cần xác minh)" : ""}</td></tr>
        <tr><th scope="row">AEB tắt{offRun ? ` · lượt ${offRun}` : ""} — tốc độ tương đối trước va chạm</th><td>{display(offSpeed, "m/s")}{offSpeed.conditional ? " (cần xác minh)" : ""}</td></tr>
        <tr><th scope="row">Chênh lệch (tắt − bật)</th><td>{display(reduction, "m/s")}</td></tr>
      </tbody></table></div>
      <p className="analysis-caption">Hai lượt có điều kiện khớp theo thông tin đã ghi; chênh lệch chưa chứng minh toàn bộ là do AEB.</p>
    </section>}
  </article>;
}
