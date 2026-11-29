"use client";

import { diagnosticPresentation, hypothesisPresentation, missingEvidencePresentation, objectivePresentation, object, type DiagnosticReport } from "./failureAnalysisV3Data";
import styles from "./FailureAnalysisV3.module.css";

type Measure = { value: number; clock: string | null; frame: string | null; conditional: boolean };
const list = (value: unknown) => Array.isArray(value) ? value.map(object) : [];
const strings = (value: unknown) => Array.isArray(value) ? value.filter((v): v is string => typeof v === "string") : [];
const text = (value: unknown) => typeof value === "string" && value.trim() ? value : null;
function measure(value: unknown, unit: string, allowNegative = false): Measure | null {
  const e = object(value);
  if (!["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(e.status)) || e.unit !== unit || typeof e.value !== "number" || !Number.isFinite(e.value) || (!allowNegative && e.value < 0)) return null;
  return { value: e.value, clock: typeof e.clock_id === "string" ? e.clock_id : null, frame: typeof e.frame_id === "string" ? e.frame_id : null, conditional: e.status === "CONDITIONAL" };
}
const fmt = (n: number) => n.toLocaleString("vi-VN", { maximumFractionDigits: 3 });
const display = (m: Measure, unit: string) => `${fmt(m.value)} ${unit}${m.conditional ? " · có điều kiện" : ""}`;
function valueText(value: unknown): string {
  const e = object(value);
  if (e.status === "NOT_APPLICABLE") return "Không áp dụng";
  if (e.status === "INVALID" || e.status === "CONFLICTING") return "Dữ liệu không hợp lệ hoặc mâu thuẫn";
  if (["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(e.status)) && typeof e.value === "number" && Number.isFinite(e.value)) return `${fmt(e.value)}${typeof e.unit === "string" ? ` ${e.unit}` : ""}${e.status === "CONDITIONAL" ? " · có điều kiện" : ""}`;
  return "Chưa có dữ liệu hợp lệ";
}

/** Display pointers supplied by the backend as provenance, never as a new diagnosis. */
function References({ refs }: { refs: string[] }) {
  return refs.length ? <details className={styles.details}><summary>Xem vị trí bằng chứng trong báo cáo</summary><ul>{refs.map((ref, i) => <li key={`${ref}-${i}`}><code>{ref}</code></li>)}</ul></details> : null;
}
function EvidenceSource({ label, value }: { label: string; value: unknown }) {
  const evidence = object(value), refs = list(evidence.source_refs);
  if (!refs.length) return null;
  return <details className={styles.details}><summary>Nguồn: {label}</summary><p>{valueText(value)} · Trạng thái: {String(evidence.status ?? "UNKNOWN")}{text(evidence.formula_id) && ` · Công thức: ${text(evidence.formula_id)}`}</p><ul>{refs.map((ref, i) => <li key={i}><code>{text(ref.artifact_id) ?? "Nguồn chưa xác định"}{text(ref.locator) && ` · ${text(ref.locator)}`}</code></li>)}</ul></details>;
}

export function FailureAnalysisV3Report({ data, declaredIdentity, project, families = [] }: { data: DiagnosticReport; declaredIdentity?: Record<string, unknown>; project?: number; families?: { id: number; name: string }[] }) {
  const report = data.report, result = diagnosticPresentation(report);
  const explanation = object(report.human_explanation);
  const hasExplanation = explanation.schema_version === "vehicsim.fa-human-explanation/v1";
  const sections = hasExplanation ? list(explanation.sections) : [];
  const section = (id: string) => sections.find(item => item.id === id);
  const sectionText = (id: string) => text(section(id)?.text_vi);
  const mode = object(data.input.mode), modeKnown = ["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(mode.status));
  const modeText = modeKnown && (mode.value === "ON" || mode.value === "OFF") ? `AEB ${mode.value === "ON" ? "bật" : "tắt"}${mode.status === "CONDITIONAL" ? " (cần xác minh)" : ""}` : "Chưa xác định chế độ AEB";
  const timeline = object(report.aeb_timeline), impact = object(report.impact_analysis);
  const actualTimeline = timeline.hypothetical !== true && mode.value !== "OFF" && object(report.observed_behavior).value !== "OFF_HYPOTHETICAL_ONLY";
  const timelineItems = [
    { label: "Phát hiện mục tiêu", value: actualTimeline ? measure(timeline.detection, "s") : null },
    { label: "Quyết định phanh", value: actualTimeline ? measure(timeline.decision, "s") : null },
    { label: "Phát lệnh phanh tại lõi", value: actualTimeline ? measure(timeline.command_onset, "s") : null },
    { label: "Xe bắt đầu giảm tốc", value: actualTimeline ? measure(timeline.physical_onset, "s") : null },
    { label: "Va chạm được ghi nhận", value: impact.admissible_recorded_contact === true ? measure(impact.contact_time, "s") : null },
  ].filter((item): item is { label: string; value: Measure } => item.value !== null);
  const clocks = new Set(timelineItems.map(item => item.value.clock));
  const decisionLatency = actualTimeline ? measure(timeline.decision_latency, "s") : null;
  const commandLatency = actualTimeline ? measure(timeline.command_latency, "s") : null;
  const physicalLatency = actualTimeline ? measure(timeline.command_to_physical_delay, "s") : null;
  const screens = list(report.feasibility_results), screen = screens.find(item => item.id === "CONDITIONAL_BRAKE_ONLY_STOPPING_SCREEN");
  const physics = object(report.physics_comparison), physicsItems = list(physics.items);
  const physicsScreen = physicsItems.find(item => item.id === "STOPPING_SCREEN");
  const detectionScreen = list(screen?.pointwise_screens).find(item => item.event === "DETECTION" && measure(item.available_distance, "m") && measure(item.stopping_distance, "m") && measure(item.unbuffered_stopping_margin, "m", true));
  const useDetectionScreen = !measure(physicsScreen?.modeled ?? screen?.stopping_distance, "m") && !!detectionScreen;
  const available = measure(useDetectionScreen ? detectionScreen?.available_distance : physicsScreen?.observed ?? screen?.available_distance, "m"), required = measure(useDetectionScreen ? detectionScreen?.stopping_distance : physicsScreen?.modeled ?? screen?.stopping_distance, "m"), margin = measure(useDetectionScreen ? detectionScreen?.unbuffered_stopping_margin : physicsScreen?.difference ?? screen?.unbuffered_stopping_margin, "m", true);
  const decel = measure(screen?.available_deceleration, "m/s²");
  const comparable = available && required && margin && available.clock && available.clock === required.clock && available.clock === margin.clock && available.frame && available.frame === required.frame && available.frame === margin.frame;
  const components = useDetectionScreen ? {} : object(physics.stopping_components ?? screen?.stopping_distance_components);
  const hypotheses = hypothesisPresentation(report), missing = missingEvidencePresentation(report);
  const confirmed = object(report.confirmed_root_cause);
  const hasConfirmedCause = ["OBSERVED", "DERIVED"].includes(String(confirmed.status)) && typeof confirmed.value === "string" && confirmed.value.trim() !== "";
  const causeLabels: Record<string, string> = { TARGET_DETECTION: "Phát hiện mục tiêu", TRIGGER_CONDITION: "Điều kiện kích hoạt", INTERVENTION_TIMING: "Thời điểm can thiệp", BRAKING_DELAY: "Độ trễ phanh", DECELERATION: "Khả năng giảm tốc", BRAKE_BUILDUP: "Tốc độ tăng lực phanh", RISK_PREDICTION: "Dự đoán nguy cơ", PHYSICAL_LIMIT: "Giới hạn vật lý", EXTERNAL: "Điều kiện bên ngoài AEB" };
  const pair = object(report.paired_mitigation), validPair = ["MATCHED_RECORDED_CONTEXT", "MATCHED_DECLARED_CONTEXT"].includes(String(pair.pairing_status));
  const reduction = validPair ? measure(pair.observed_speed_reduction, "m/s", true) : null;
  const onSpeed = validPair ? measure(pair.on_relative_speed, "m/s") : null, offSpeed = validPair ? measure(pair.off_relative_speed, "m/s") : null;
  const reasoning = hasExplanation ? list(explanation.reasoning) : [];
  const dossiers = [...list(report.root_cause_hypotheses), object(report.unresolved_command_investigation)];
  const parameters = dossiers.flatMap(d => list(d.parameter_investigations)).filter((p, i, all) => typeof p.parameter_code === "string" && all.findIndex(other => other.parameter_code === p.parameter_code) === i);
  const objectives = list(explanation.objectives);
  const foundation = object(report.data_foundation), objectiveFoundation = object(foundation.objectives);
  const missingModernMetadata = !hasExplanation || !Object.keys(physics).length || !Object.keys(foundation).length;
  const impactBasis = object(objectiveFoundation.impact_speed_mps);
  const impactMeaning = impactBasis.basis === "RELATIVE_SPEED_AT_CORE_COLLISION_TICK" ? "Theo profile được khai báo: tốc độ tương đối ở tick va chạm của lõi; chưa xác minh binary của lượt chạy." : impactBasis.basis === "EGO_SPEED_AT_CORE_COLLISION_TICK" ? "Theo profile được khai báo: tốc độ riêng của xe ở tick va chạm của lõi; chưa xác minh binary của lượt chạy." : "Chưa xác định được định nghĩa tốc độ theo profile của lượt chạy.";
  const objectiveNotes: Record<string, string> = {
    rms_jerk_mps3: "Mức thay đổi gia tốc trong cửa sổ đo của lượt chạy; riêng con số này không xác nhận tốt hay xấu.",
    impact_speed_mps: "Chỉ số gốc theo profile của lượt chạy; có thể là tốc độ tương đối, không mặc định là tốc độ riêng của xe.",
    stopping_distance_m: "Chỉ số gốc của lượt chạy; có thể gồm phần ngoại suy, không nhất thiết là quãng đường đã đo tới khi xe dừng hẳn.",
  };
  const objectiveNames: Record<string, string> = { rms_jerk_mps3: "RMS Jerk — Độ giật của xe", impact_speed_mps: "Impact Speed — Chỉ số tốc độ va chạm", stopping_distance_m: "Stopping Distance — Chỉ số quãng đường dừng" };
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
  return <article className={styles.report} aria-label="Kết quả phân tích">
    <header>
      <p>{scenario ? `Họ kịch bản ${familyName ?? `#${scenario.id}`}${scenario.conditional ? " (theo khai báo)" : ""}` : "Chưa xác định họ kịch bản"} · {variant ? `Biến thể #${variant.id}${variant.conditional ? " (theo khai báo)" : ""}` : "Chưa xác định biến thể"} · Lượt chạy {data.input.run_key} · {modeText}</p>
      <h2>Kết luận: {hasExplanation ? text(explanation.conclusion_vi) ?? result.conclusion : result.conclusion}</h2>
      <p>{result.outcomeText}. {result.behaviorText}.</p>
      <p className="analysis-caption">Kết quả va chạm và đánh giá trách nhiệm AEB là hai thông tin riêng.</p>
      {missingModernMetadata && <p role="status">Báo cáo chưa có đầy đủ thông tin giải thích và đối chiếu mới. Bạn có thể phân tích lại lượt chạy để cập nhật; các giá trị đã lưu vẫn xem được bên dưới.</p>}
    </header>
    {result.candidates.length > 0 && <section><h3>Dấu hiệu AEB</h3><ul className={styles.findings}>
      {result.candidates.map((candidate, i) => <li key={i}><strong>{candidate.label}</strong><span>{candidate.supported ? "Có bằng chứng hỗ trợ" : "Nghi ngờ — chưa xác nhận"}</span></li>)}
    </ul></section>}
    {result.hasUnknownCandidates && <p role="status">Một dấu hiệu chưa thể diễn giải; cần kiểm tra thêm.</p>}
    <section aria-label="Ba chỉ số chính"><h3>Ba chỉ số chính</h3><dl className={styles.metrics}>
      {objectivePresentation(report).map(metric => { const note = objectives.find(item => item.objective_key === metric.key); return <div key={metric.key} className={styles.metric}><dt>{objectiveNames[metric.key]}</dt><dd><strong>{metric.text}</strong></dd><small>{text(note?.text_vi) ?? objectiveNotes[metric.key]} {metric.key === "impact_speed_mps" && impactMeaning}</small></div>; })}
    </dl></section>
    <section><h3>Chuyện gì đã xảy ra?</h3>
      {sectionText("SIMULATION") && <p>{sectionText("SIMULATION")}</p>}
      {sectionText("AEB_BEHAVIOR") && <p>{sectionText("AEB_BEHAVIOR")}</p>}
      {timelineItems.length ? <ul className={styles.findings}>{timelineItems.map(item => <li key={item.label}><strong>{item.label}</strong><span>{display(item.value, "s")}{clocks.size > 1 || !item.value.clock ? ` · ${item.value.clock === "core" ? "đồng hồ lõi" : item.value.clock === "recorder" ? "đồng hồ ghi nhận" : "chưa rõ đồng hồ"}` : ""}</span></li>)}</ul> : <p>Chưa có mốc diễn biến được ghi nhận đủ điều kiện.</p>}
      {(clocks.size > 1 || clocks.has(null)) && timelineItems.length > 1 && <p className="analysis-caption">Các mốc khác đồng hồ hoặc chưa rõ đồng hồ chưa thể so sánh trực tiếp.</p>}
      {(decisionLatency || commandLatency || physicalLatency) && <dl className={styles.summaryGrid}>
        {decisionLatency && <div className={styles.summaryCard}><dt>Phát hiện → quyết định</dt><dd>{display(decisionLatency, "s")}</dd></div>}
        {commandLatency && <div className={styles.summaryCard}><dt>Quyết định → lệnh phanh</dt><dd>{display(commandLatency, "s")}</dd></div>}
        {physicalLatency && <div className={styles.summaryCard}><dt>Lệnh → phanh vật lý</dt><dd>{display(physicalLatency, "s")}</dd></div>}
      </dl>}
      <p className="analysis-caption">Mốc lệnh theo lõi chưa chứng minh lệnh đã được áp dụng hoặc phanh vật lý đã bắt đầu.</p>
    </section>
    <section><h3>Công thức tính toán cho thấy điều gì?</h3>
      <p>{text(physicsScreen?.question_vi) ?? "Tại mốc tham chiếu, khoảng cách hiện có so với khoảng cách dừng tính theo mô hình như thế nào?"}</p>
      {useDetectionScreen && <p>Phép tính dưới đây tại mốc phát hiện; chưa xác minh thứ tự mốc này với va chạm.</p>}
      {sectionText("PHYSICS") && <p>{sectionText("PHYSICS")}</p>}
      {(available || required || margin) ? <dl className={styles.summaryGrid}>
        {available && <div className={styles.summaryCard}><dt>Khoảng cách dọc suy ra từ hình học</dt><dd>{display(available, "m")}</dd>{comparable && <progress aria-label="Khoảng cách dọc theo hình học" value={available.value} max={Math.max(available.value, required.value, 0.001)} />}</div>}
        {required && <div className={styles.summaryCard}><dt>Khoảng cách cần dừng theo mô hình</dt><dd>{display(required, "m")}</dd>{comparable && <progress aria-label="Khoảng cách cần dừng theo mô hình" value={required.value} max={Math.max(available.value, required.value, 0.001)} />}</div>}
        {margin && <div className={styles.summaryCard}><dt>Chênh lệch chưa tính khoảng an toàn</dt><dd>{display(margin, "m")}</dd></div>}
        {decel && <div className={styles.summaryCard}><dt>Giới hạn giảm tốc theo mô hình</dt><dd>{display(decel, "m/s²")}</dd></div>}
      </dl> : <p>Chưa đủ dữ liệu hợp lệ cho phép tính tại mốc này; các kết quả khác vẫn xem được.</p>}
      {comparable && <p>Chênh lệch theo báo cáo = khoảng cách hiện có − khoảng cách dừng theo mô hình = {fmt(available.value)} − {fmt(required.value)} = {fmt(margin.value)} m.</p>}
      <p className="analysis-caption">Khoảng cách dọc là giá trị suy ra theo hình học, chưa phải khoảng hở giữa hai bề mặt đã xác thực. Đây là phép sàng lọc dừng một chiều có điều kiện, chưa chứng minh khả năng tránh va chạm hai chiều hay xác nhận nguyên nhân lỗi.</p>
    </section>
    <section><h3>Đối chiếu với lượt tắt AEB</h3>
      {sectionText("PAIRED_COMPARISON") ? <p>{sectionText("PAIRED_COMPARISON")}</p> : <p>{reduction ? `Chênh lệch tốc độ va chạm được báo cáo: ${display(reduction, "m/s")}. Đây là quan sát đối chiếu, không tự chứng minh quan hệ nhân quả.` : "Chưa đủ điều kiện để so sánh tốc độ va chạm giữa hai lượt."}</p>}
      {onSpeed && offSpeed && reduction && <dl className={styles.summaryGrid}><div className={styles.summaryCard}><dt>Bật AEB — tốc độ tương đối trước tiếp xúc</dt><dd>{display(onSpeed, "m/s")}</dd></div><div className={styles.summaryCard}><dt>Tắt AEB — tốc độ tương đối trước tiếp xúc</dt><dd>{display(offSpeed, "m/s")}</dd></div><div className={styles.summaryCard}><dt>Chênh lệch ghi nhận</dt><dd>{display(reduction, "m/s")}</dd></div></dl>}
      {onSpeed && offSpeed && reduction && <p className="analysis-caption">Đây là số recorder, riêng với chỉ số canonical; điều kiện khớp theo thông tin đã ghi không chứng minh toàn bộ chênh lệch do AEB.</p>}
    </section>
    <section><h3>Hệ thống có thể sai ở đâu?</h3>
      {sectionText("CAUSES") && <p>{sectionText("CAUSES")}</p>}
      {hasConfirmedCause ? <p>Nguyên nhân đã xác nhận theo báo cáo: {causeLabels[String(confirmed.value)] ?? "chưa hỗ trợ hiển thị tên nguyên nhân"}.</p> : <p>Chưa có nguyên nhân được xác nhận trong báo cáo.</p>}
      {reasoning.length > 0 ? reasoning.map((item, i) => <div key={i} className={styles.metric}>
        {text(item.finding_vi) && <h4>{text(item.finding_vi)}</h4>}
        {text(item.why_vi) && <p>{text(item.why_vi)}</p>}
        {strings(item.possible_causes_vi).length > 0 && <><p>Các hướng cần điều tra:</p><ul>{strings(item.possible_causes_vi).map((cause, n) => <li key={n}>{cause}</li>)}</ul></>}
        {text(item.next_step_vi) && <p><strong>Cần kiểm tra:</strong> {text(item.next_step_vi)}</p>}
        <References refs={[...strings(item.observation_refs), ...strings(item.calculation_refs), ...strings(item.supporting_evidence_refs), ...strings(item.counterevidence_refs), ...strings(item.missing_evidence_refs), ...strings(item.investigation_refs)]} />
      </div>) : hypotheses.length > 0 && <ul className={styles.findings}>{hypotheses.map((item, i) => <li key={i}><strong>{item.label}</strong><span>{item.status}</span></li>)}</ul>}
    </section>
    <section><h3>Cần kiểm tra điều gì tiếp theo?</h3>
      {sectionText("NEXT_STEPS") && <p>{sectionText("NEXT_STEPS")}</p>}
      {hasExplanation && list(explanation.missing_information).length > 0 ? <details className={styles.details}><summary>Dữ liệu cần bổ sung và ảnh hưởng</summary><ul>{list(explanation.missing_information).map((item, i) => <li key={i}><strong>{text(item.what_is_missing_vi)}</strong> {text(item.effect_vi)} {text(item.still_usable_vi)} {text(item.report_ref) && <code>{text(item.report_ref)}</code>}</li>)}</ul></details> : missing.length > 0 && <details className={styles.details}><summary>Dữ liệu cần xác minh thêm</summary><ul>{missing.map(item => <li key={item}>{item}</li>)}</ul></details>}
    </section>
    {parameters.length > 0 && <section><h3>Tham số AEB cần điều tra</h3><p>Giá trị được ghi trong cấu hình lượt chạy, chưa xác nhận là baseline đã phê duyệt. Đây là hướng kiểm tra, không phải đề xuất giá trị tối ưu.</p>
      {parameters.map((item, i) => <details className={styles.details} key={i}><summary>{text(item.display_name_vi) ?? "Tham số AEB"} ({text(item.parameter_code)}) — {valueText(item.baseline_value)}</summary>
        {text(item.role_vi) && <p><strong>Vai trò:</strong> {text(item.role_vi)}</p>}{text(item.why_investigate_vi) && <p><strong>Vì sao cần kiểm tra:</strong> {text(item.why_investigate_vi)}</p>}{text(item.investigation_vi) && <p><strong>Phép kiểm:</strong> {text(item.investigation_vi)}</p>}{strings(item.missing_evidence_vi).length > 0 && <><p><strong>Còn thiếu:</strong></p><ul>{strings(item.missing_evidence_vi).map((v, n) => <li key={n}>{v}</li>)}</ul></>}<p>Trạng thái: giả thuyết, chưa xác nhận.</p><References refs={strings(item.formula_refs)} />
      </details>)}
    </section>}
    <details className={styles.details}><summary>Công thức và bằng chứng kỹ thuật</summary>
      <p>Các phép dưới đây chỉ được trình bày khi báo cáo có nguồn tương ứng. Mô hình là phép tính có điều kiện, không phải chứng nhận đáp ứng vật lý hoặc an toàn.</p>
      {screen ? <>
        <h4>P02 — Quãng dừng có trễ và tăng lực phanh</h4>
        <p>Ước tính quãng dừng theo mô hình một chiều, tại mốc và giả định ghi trong báo cáo. Đây là phép suy diễn động học của project, không phải phương trình trích nguyên từ Yang.</p>
        <p><code>s = s_trễ + s_tăng lực + s_giảm tốc</code>; <code>s_trễ = vτ</code>. Khi tới giới hạn giảm tốc: <code>T = a/j</code>, <code>s_tăng lực = vT − jT³/6</code>, <code>v₁ = v − a²/(2j)</code>, <code>s_giảm tốc = v₁²/(2a)</code>. Nếu dừng trong pha tăng lực: <code>u = √(2v/j)</code>, <code>s = vτ + 2vu/3</code>.</p>
        <p>v: tốc độ tại mốc (m/s); τ: thời gian trễ trong mô hình (s); a: giới hạn giảm tốc (m/s²); j: tốc độ tăng giảm tốc (m/s³). Giả định gia tốc ban đầu bằng 0, đường phẳng, đáp ứng đạt envelope; chưa xác nhận hiệu chuẩn.</p>
        <dl className={styles.summaryGrid}>{[["Tốc độ đầu v", useDetectionScreen ? detectionScreen?.speed : components.initial_speed], ["Trễ τ", components.delay_duration], ["Giới hạn giảm tốc a", screen.available_deceleration], ["Tăng giảm tốc j", object(screen.model_parameter_sources).brake_buildup_rate], ["Quãng trong thời gian trễ", components.delay_distance], ["Quãng khi tăng lực phanh", components.buildup_distance], ["Quãng giảm tốc đều", components.constant_deceleration_distance], ["Tổng quãng dừng", useDetectionScreen ? detectionScreen?.stopping_distance : screen.stopping_distance]].map(([label, value]) => <div className={styles.summaryCard} key={String(label)}><dt>{String(label)}</dt><dd>{valueText(value)}</dd></div>)}</dl>
        {measure(components.delay_distance, "m") && measure(components.buildup_distance, "m") && measure(components.constant_deceleration_distance, "m") && required && <p>Thay số theo các thành phần đã tính: {valueText(components.delay_distance)} + {valueText(components.buildup_distance)} + {valueText(components.constant_deceleration_distance)} = {display(required, "m")}.</p>}
        <p><a href="https://publikationen.bibliothek.kit.edu/1000165289/151813535" target="_blank" rel="noreferrer">REF-10: Brosowsky (2023), luận án KIT, §4.3, (4.31)/(4.34)</a> hỗ trợ tích phân pha jerk; các nhánh dừng và giới hạn là suy diễn của project. <a href="https://doi.org/10.3390/s19214671" target="_blank" rel="noreferrer">REF-01: Yang và cộng sự (2019), §3.3.3 (9)</a> chỉ dùng đối chiếu cấu trúc khoảng phản ứng và phanh.</p>
        <h4>P04 — Chênh lệch khoảng cách</h4><p><code>Chênh lệch chưa đệm = khoảng cách dọc − quãng dừng P02</code>. {comparable ? `${fmt(available.value)} − ${fmt(required.value)} = ${fmt(margin.value)} m.` : "Chưa đủ dữ liệu cùng mốc và hệ quy chiếu để thay số."} Không phải biên an toàn đã phê duyệt, không xác định hạn chót tránh va chạm 2D.</p>
        <p><a href="https://cdn.euroncap.com/cars/assets/euro_ncap_aeb_lss_vru_test_protocol_v451_cb0d5dfd0a.pdf" target="_blank" rel="noreferrer">REF-08: Euro NCAP VRU v4.5.1, PDF tr. 8–9</a> dùng để phân biệt các định nghĩa mốc; không chứng nhận CARLA.</p>
        <EvidenceSource label="Khoảng cách dọc" value={useDetectionScreen ? detectionScreen?.available_distance : screen.available_distance} /><EvidenceSource label="Quãng dừng mô hình" value={useDetectionScreen ? detectionScreen?.stopping_distance : screen.stopping_distance} /><EvidenceSource label="Tốc độ tại mốc" value={useDetectionScreen ? detectionScreen?.speed : components.initial_speed} />
      </> : <p>Báo cáo này chưa có dữ liệu phép tính quãng dừng để thay số. Có thể phân tích lại để lấy metadata mới nếu nguồn hợp lệ.</p>}
      {physicsItems.length > 0 && <details className={styles.details}><summary>Giới hạn từng phép đối chiếu</summary>{physicsItems.map((item, i) => <div key={i}><strong>{text(item.question_vi)}</strong><p>{text(item.investigation_meaning_vi)} {text(item.definition_and_limit_vi)}</p>{text(item.formula_reference) && <p>Mã công thức: {text(item.formula_reference)}</p>}</div>)}</details>}
      {Object.keys(foundation).length > 0 && <details className={styles.details}><summary>Nguồn dữ liệu và giới hạn</summary><p>Thông tin kiểm kê dựa trên dữ liệu trong báo cáo; checksum không chứng nhận phiên bản hay hiệu chuẩn vật lý.</p><p>Phạm vi checksum: {text(object(foundation.source_integrity).scope) ?? "chưa xác định"}.</p><p>Định nghĩa impact: {impactMeaning}</p><References refs={["/report/data_foundation/source_integrity", "/report/data_foundation/groups", "/report/data_foundation/objectives", "/report/aeb_timeline/event_evidence", "/report/aeb_timeline/clock_comparison"]} /></details>}
      <References refs={[...strings(section("PHYSICS")?.report_refs), ...strings(section("SIMULATION")?.report_refs), ...strings(section("AEB_BEHAVIOR")?.report_refs)]} />
    </details>
  </article>;
}
