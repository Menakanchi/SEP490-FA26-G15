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
const positiveInt = (v: unknown) => typeof v === "number" && Number.isSafeInteger(v) && v > 0 ? v : null;

/** Lý do chưa có bảng AEB bật/tắt, theo `reason_code` của API on-off-comparison; câu kết thúc bằng việc người dùng có thể làm. */
function pairUnavailableMessage(paired: Record<string, unknown>, selectedMode: unknown): string {
  if (paired.status === "LOADING") return "Đang tìm lượt đối chứng AEB bật/tắt…";
  const oppositeMode = paired.opposite_mode ?? (selectedMode === "ON" ? "OFF" : selectedMode === "OFF" ? "ON" : null);
  const opposite = oppositeMode === "ON" ? "AEB bật" : oppositeMode === "OFF" ? "AEB tắt" : "AEB đối chứng";
  const rerun = "Chạy lại họ kịch bản có chọn “Chạy thêm lượt AEB tắt” để có cặp mới.";
  switch (String(paired.reason_code ?? "")) {
    case "REPETITION_MISMATCH": {
      const selected = positiveInt(paired.selected_repetition);
      const others = (Array.isArray(paired.other_repetitions) ? paired.other_repetitions.map(object) : [])
        .map(o => ({ run: positiveInt(o.run_id), repetition: positiveInt(o.repetition) }))
        .filter(o => o.run !== null && o.repetition !== null);
      if (selected === null || others.length === 0) return `Lượt ${opposite} cùng cấu hình có số lần lặp khác lượt này, nên chưa ghép được cặp. ${rerun}`;
      const list = others.map(o => `lượt ${o.run} (lần lặp ${o.repetition})`).join(", ");
      return `Chưa ghép được cặp: lượt ${opposite} cùng biến thể, seed, xe và phiên bản AEB là ${list}, còn lượt này là lần lặp ${selected}. `
        + `Hệ thống chỉ ghép hai lượt cùng lần lặp; lệch số thường do lượt được tạo trước bản sửa ngày 01/12/2026. ${rerun}`;
    }
    case "NO_COMPATIBLE_PAIR":
      return `Chưa có lượt ${opposite} đã hoàn tất khớp với lượt này (cùng biến thể, seed, xe, phiên bản AEB, lần lặp và điều kiện ghi nhận). ${rerun}`;
    case "AMBIGUOUS_PAIR":
      return `Có nhiều hơn một lượt ${opposite} khớp với lượt này, nên hệ thống không tự chọn lượt đối chứng.`;
    case "TOO_MANY_CANDIDATES":
      return `Có hơn 16 lượt ${opposite} cùng cấu hình, nên hệ thống không tự chọn lượt đối chứng.`;
    case "CANDIDATE_SOURCE_UNAVAILABLE":
    case "CANDIDATE_SOURCE_INVALID":
      return `Có lượt ${opposite} cùng cấu hình nhưng kết quả gốc của lượt đó bị thiếu hoặc không hợp lệ, nên chưa so sánh được.`;
    case "REPORT_IDENTITY_CHANGED":
    case "REPORT_PRODUCER_SOURCE_MISMATCH":
      return "Thông tin hoặc kết quả gốc của lượt này đã đổi sau lần phân tích đang xem. Phân tích lại lượt này rồi xem lại phần đối chứng.";
    case "REPORT_IDENTITY_MISSING":
    case "REPORT_IDENTITY_INVALID":
      return "Kết quả phân tích này không ghi mã lượt chạy, nên không tìm được lượt đối chứng AEB bật/tắt.";
    case "CURRENT_RUN_UNAVAILABLE":
      return "Chỉ ghép cặp cho lượt CARLA đã hoàn tất trong project đang mở; không tìm thấy lượt này theo điều kiện đó.";
    case "MODE_UNKNOWN":
      return "Lượt này không ghi rõ AEB bật hay tắt, nên không ghép được cặp đối chứng.";
    case "SOURCE_INVALID":
      return "Kết quả gốc của lượt này chưa đầy đủ, nên không ghép được cặp đối chứng.";
    case "PAIR_CHANGED_RECHECK":
      return "Dữ liệu lượt chạy vừa thay đổi trong lúc ghép cặp. Tải lại trang để thử lại.";
    case "LOAD_FAILED":
      return "Không tải được dữ liệu đối chứng AEB bật/tắt. Tải lại trang để thử lại.";
    case "":  // không có prop / API không ghi lý do: chưa có cặp, không phải lỗi tải
      return "Chưa có dữ liệu đối chứng AEB bật/tắt phù hợp.";
    default:
      return `Chưa ghép được cặp đối chứng AEB bật/tắt (mã ${String(paired.reason_code)}).`;
  }
}

/** Present the claims already made by the report; calculations and diagnosis remain on the server. */
export function FailureAnalysisV3Report({ data, declaredIdentity, project, families = [], pairedComparison }: {
  data: DiagnosticReport; declaredIdentity?: Record<string, unknown>; project?: number; families?: { id: number; name: string }[]; pairedComparison?: Record<string, unknown>;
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
  const prediction = object(report.prediction_comparison);
  const oldPrediction = prediction.schema_version !== "vehicsim.fa-prediction-comparison/v1";
  const oldOutcome = object(report.physical_outcome);
  const oldContact = impact.admissible_recorded_contact === true;
  const recordedOutcome = oldContact && oldOutcome.value === "COLLISION" && ["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(oldOutcome.status))
    ? { value: true, status: oldOutcome.status } : {};
  const paired = object(pairedComparison), pairRows = object(paired.rows);
  const usePaired = paired.status === "MATCHED";
  const reasonCodes = (entry: Record<string, unknown>) => Array.isArray(entry.reason_codes) ? entry.reason_codes.map(String) : [];
  const predictionValue = (row: Record<string, unknown>, side: "predicted" | "observed", unit?: string) => {
    const entry = object(row[side]);
    const reasons = reasonCodes(entry);
    if (entry.status === "NOT_APPLICABLE") {
      if (reasons.includes("NO_COLLISION_PREDICTED_IN_HORIZON")) return "Không áp dụng (không dự đoán va chạm)";
      if (reasons.includes("RUN_ENDED_BY_CONTACT")) return "Không áp dụng (va chạm trước khi dừng)";
      if (reasons.includes("AEB_OFF_NO_BRAKING")) return "Không áp dụng (AEB tắt)";
      if (reasons.includes("NO_AEB_BRAKING_COMMAND")) return "Không áp dụng (AEB không phanh)";
      // Cảm biến va chạm có ghi nhận nhưng không thấy va chạm: thời điểm / tốc độ va chạm không tồn tại.
      return "Không có va chạm được ghi nhận";
    }
    if (entry.status === "UNKNOWN" && reasons.includes("OBSERVED_STOP_NOT_REACHED_IN_RECORDED_FRAMES")) {
      return "Chưa dừng hẳn trong dữ liệu đã ghi";
    }
    if (!["PREDICTED", "OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(entry.status))) return "Chưa thể xác định";
    if (typeof entry.value === "boolean") return (entry.value ? "Có va chạm" : side === "predicted" ? "Không dự đoán va chạm trong khoảng xét" : "Không ghi nhận va chạm trong khoảng xét") + (entry.status === "CONDITIONAL" ? " (cần xác minh)" : "");
    return typeof entry.value === "number" && Number.isFinite(entry.value) && entry.value >= 0 && unit && entry.unit === unit ? `${fmt(entry.value)} ${unit}${entry.status === "CONDITIONAL" ? " (cần xác minh)" : ""}` : "Chưa thể xác định";
  };
  const pairValue = (row: Record<string, unknown>, side: "on" | "off", kind: "outcome" | "command" | "number", unit?: string) => {
    const entry = object(row[side]);
    const reasons = reasonCodes(entry);
    if (entry.status === "NOT_APPLICABLE") {
      if (reasons.includes("NO_CONTACT_RECORDED")) return "Không áp dụng (không có va chạm)";
      if (reasons.includes("RUN_ENDED_BY_CONTACT")) return "Không áp dụng (va chạm trước khi dừng)";
      if (reasons.includes("NO_AEB_BRAKING_COMMAND")) return "Không áp dụng (AEB không phanh)";
      return "Không áp dụng";
    }
    if (entry.status === "UNKNOWN" && reasons.includes("OBSERVED_STOP_NOT_REACHED_IN_RECORDED_FRAMES")) {
      return "Chưa dừng hẳn trong dữ liệu đã ghi";
    }
    if (!["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(entry.status))) return "Chưa xác định";
    if (kind === "number") return typeof entry.value === "number" && Number.isFinite(entry.value) && entry.value >= 0 && unit && entry.unit === unit ? `${fmt(entry.value)} ${unit}${entry.status === "CONDITIONAL" ? " (cần xác minh)" : ""}` : "Chưa xác định";
    const suffix = entry.status === "CONDITIONAL" ? " (cần xác minh)" : "";
    if (kind === "outcome") return entry.value === true || entry.value === "COLLISION" ? `Có va chạm${suffix}` : entry.value === false || entry.value === "NO_COLLISION" ? `Không ghi nhận va chạm${suffix}` : "Chưa xác định";
    if (entry.value === false && reasons.includes("AEB_DECISION_PENDING")) return `Đã quyết định, chưa kịp ghi nhận lệnh${suffix}`;
    return entry.value === true || entry.value === "RECORDED" ? `Đã ghi nhận${suffix}` : entry.value === false || entry.value === "NOT_RECORDED" ? `Chưa ghi nhận${suffix}` : "Chưa xác định";
  };
  const predictionRows = [
    { label: "Va chạm", row: oldPrediction ? { observed: recordedOutcome } : object(prediction.collision) },
    { label: "Thời điểm va chạm", row: oldPrediction ? { observed: oldContact ? impact.contact_time : null } : object(prediction.collision_time_s), unit: "s" },
    { label: "Tốc độ tương đối", row: oldPrediction ? { observed: oldContact ? impact.recorded_relative_speed : null } : object(prediction.impact_speed_mps), unit: "m/s" },
    { label: "Quãng đường dừng", row: object(prediction.stopping_distance_m), unit: "m" },
  ];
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
      )}</tbody></table></div> : <p>Chưa có mốc thời gian để hiển thị.</p>}
      {times.length > 1 && (clocks.size > 1 || clocks.has(null)) && <p className="analysis-caption">Các mốc có thể dùng đồng hồ khác nhau; không lấy hiệu thời gian giữa chúng.</p>}
    </section>

    <section aria-label="So sánh dự đoán và kết quả mô phỏng"><h3>So sánh dự đoán và kết quả mô phỏng</h3>
      {typeof prediction.reference_time_s === "number" && Number.isFinite(prediction.reference_time_s) && <p>Mốc tính {fmt(prediction.reference_time_s)} s{prediction.reference_basis === "ACTUAL_CORE_DETECTION_NOT_DECISION" ? " (tại phát hiện mục tiêu)" : off ? " (giả lập khi AEB tắt)" : ""}; chưa xác minh nằm trước va chạm.</p>}
      {typeof prediction.horizon_s === "number" && Number.isFinite(prediction.horizon_s) && prediction.horizon_s > 0 && <p>Khoảng dự đoán va chạm: {fmt(prediction.horizon_s)} s sau mốc tính.</p>}
      {text(prediction.assumptions_vi) && <p className="analysis-caption">{text(prediction.assumptions_vi)}</p>}
      <div className={styles.table}><table><thead><tr><th scope="col">Nội dung</th><th scope="col">Tính toán</th><th scope="col">{simulatorName} ghi nhận</th></tr></thead><tbody>
        {predictionRows.map(item => <tr key={item.label}><th scope="row">{item.label}</th><td>{predictionValue(item.row, "predicted", item.unit)}</td><td>{predictionValue(item.row, "observed", item.unit)}</td></tr>)}
      </tbody></table></div>
      <p className="analysis-caption">Thời gian giữa các nguồn chưa được đối chiếu. Tốc độ tính theo 2 chiều; tốc độ ghi trước va chạm có thể gồm 3 chiều, nên chưa tính sai số. Quãng dừng dùng giả định phanh riêng; quãng dừng ghi nhận là quãng xe đi trong dữ liệu từng khung từ cùng mốc tính tới khi dừng hẳn.</p>
      {text(prediction.source_url)?.startsWith("https://") && <p className="analysis-caption"><a href={String(prediction.source_url)} target="_blank" rel="noreferrer">Nguồn dự đoán va chạm</a>{text(prediction.stopping_source_url)?.startsWith("https://") && <> · <a href={String(prediction.stopping_source_url)} target="_blank" rel="noreferrer">Nguồn tính quãng dừng</a></>}</p>}
      {comparable ? <>
        <p>Tại {referenceName}{reference ? ` (${display(reference, "s")})` : ""}: khoảng cách còn lại {display(available, "m")}; quãng dừng tính theo giả định {display(required, "m")} — {margin.value < 0 ? `thiếu ${fmt(-margin.value)} m` : margin.value > 0 ? `dư ${fmt(margin.value)} m` : "vừa đủ"}.</p>
        <p className="analysis-caption">Khoảng cách suy ra từ vị trí, chưa phải khoảng hở đo giữa hai vật. Phép tính không tự xác nhận tránh được va chạm hoặc nguyên nhân lỗi.</p>
      </> : <p>Chưa có đủ số liệu cùng thời điểm để so sánh khoảng cách dừng.</p>}
    </section>

    {(usePaired || (pairedComparison === undefined && onSpeed && offSpeed && reduction)) ? <section aria-label="So sánh AEB bật và tắt"><h3>So sánh AEB bật và tắt</h3>
      <div className={styles.table}><table><thead><tr><th scope="col">Nội dung</th><th scope="col">AEB bật{usePaired && paired.on_run_id ? ` · lượt ${String(paired.on_run_id)}` : ""}</th><th scope="col">AEB tắt{usePaired && paired.off_run_id ? ` · lượt ${String(paired.off_run_id)}` : offRun ? ` · lượt ${offRun}` : ""}</th></tr></thead><tbody>
        {usePaired ? <>
          <tr><th scope="row">Kết quả</th><td>{pairValue(object(pairRows.outcome), "on", "outcome")}</td><td>{pairValue(object(pairRows.outcome), "off", "outcome")}</td></tr>
          <tr><th scope="row">Tốc độ tương đối trước va chạm</th><td>{pairValue(object(pairRows.impact_speed), "on", "number", "m/s")}</td><td>{pairValue(object(pairRows.impact_speed), "off", "number", "m/s")}</td></tr>
          <tr><th scope="row">Lệnh phanh AEB</th><td>{pairValue(object(pairRows.brake_command), "on", "command")}</td><td>{pairValue(object(pairRows.brake_command), "off", "command")}</td></tr>
          <tr><th scope="row">Quãng đường dừng</th><td>{pairValue(object(pairRows.stopping_distance), "on", "number", "m")}</td><td>{pairValue(object(pairRows.stopping_distance), "off", "number", "m")}</td></tr>
          <tr><th scope="row">Quãng đường từ đầu lượt đến trước va chạm</th><td>{pairValue(object(pairRows.distance_to_contact), "on", "number", "m")}</td><td>{pairValue(object(pairRows.distance_to_contact), "off", "number", "m")}</td></tr>
        </> : <>
          <tr><th scope="row">Kết quả</th><td>Chưa xác định</td><td>Chưa xác định</td></tr>
          <tr><th scope="row">Tốc độ tương đối trước va chạm</th><td>{display(onSpeed, "m/s")}{onSpeed?.conditional ? " (cần xác minh)" : ""}</td><td>{display(offSpeed, "m/s")}{offSpeed?.conditional ? " (cần xác minh)" : ""}</td></tr>
          <tr><th scope="row">Lệnh phanh AEB</th><td>Chưa xác định</td><td>Không áp dụng</td></tr>
          <tr><th scope="row">Quãng đường dừng</th><td>Chưa xác định</td><td>Chưa xác định</td></tr>
        </>}
      </tbody></table></div>
      {!usePaired && reduction && <p>Chênh lệch tốc độ (tắt − bật): {display(reduction, "m/s")}.</p>}
      <p className="analysis-caption">Hai lượt có điều kiện khớp theo thông tin đã ghi; chênh lệch chưa chứng minh toàn bộ là do AEB.</p>
      {usePaired && <p className="analysis-caption">Quãng đường dừng tính từ lúc ghi nhận lệnh phanh tới khi dừng hẳn trong dữ liệu từng khung (không ngoại suy). Quãng đường đến va chạm kết thúc tại mốc riêng của mỗi lượt.</p>}
    </section> : <p role="status">{pairUnavailableMessage(paired, modeKnown ? mode.value : null)}</p>}
  </article>;
}
