"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import Link from "next/link";
import { failureAnalysisV3 as api } from "@/services/failureAnalysisV3";
import { FAError, object, matchReport, type Execution, type ReportMetadata, type HandoffMetadata, type DiagnosticReport } from "./failureAnalysisV3Data";
import { FailureAnalysisV3Report } from "./FailureAnalysisV3Report";
import { FailureAnalysisScenarioExplorer } from "./FailureAnalysisScenarioExplorer";
import styles from "./FailureAnalysisV3.module.css";

const message = (error: unknown) => error instanceof Error ? error.message : "Chưa tải được dữ liệu.";
function ErrorState({ error }: { error: unknown }) {
  return error ? <p role="alert" className={styles.error}>{message(error)}</p> : null;
}
function Pager({ offset, length, onPage }: { offset: number; length: number; onPage: (n: number) => void }) {
  if (!offset && length < 20) return null;
  return <div className={styles.toolbar}><button className="analysis-button" disabled={!offset} onClick={() => onPage(Math.max(0, offset - 20))}>Trang trước</button><span>Trang {offset / 20 + 1}</span><button className="analysis-button" disabled={length < 20 || offset >= 10000} onClick={() => onPage(offset + 20)}>Trang sau</button></div>;
}
export function FailureAnalysisV3({ project, canWrite, families }: { project: number; canWrite: boolean; families: { id: number; name: string }[] }) {
  const router = useRouter(), params = useSearchParams();
  const executionId = params.get("fa_execution"), reportId = params.get("fa_report");
  const navigation = (exec: string | null, report: string | null = null) => {
    const q = new URLSearchParams(window.location.search);
    for (const [k, v] of [["fa_execution", exec], ["fa_report", report]]) { if (v) q.set(k!, v); else q.delete(k!); }
    router.push(`/analysis/failures${q.size ? `?${q}` : ""}`, { scroll: false });
  };
  return <section className={`analysis-panel ${styles.workspace}`} aria-label="Phân tích dữ liệu">
    {executionId ? <><button className={`analysis-button ${styles.back}`} onClick={() => navigation(null)}>← Chọn kết quả khác</button><ExecutionView key={executionId} id={executionId} reportId={reportId} project={project} canWrite={canWrite} families={families} onExecution={id => navigation(id)} onReport={id => navigation(executionId, id)} /></>
      : reportId ? <ErrorState error={new FAError("EXECUTION_LINK_REQUIRED", "Không tìm thấy lần phân tích của kết quả này.")} /> : <>
        <FailureAnalysisScenarioExplorer project={project} canWrite={canWrite} families={families} onReport={(execution, report) => navigation(execution, report)} onExecution={id => navigation(id)} />
      </>}
  </section>;
}
function ExecutionView({ id, reportId, project, canWrite, families, onExecution, onReport }: { id: string; reportId: string | null; project: number; canWrite: boolean; families: { id: number; name: string }[]; onExecution: (id: string) => void; onReport: (id: string) => void }) {
  const [data, setData] = useState<Execution | null>(null), [metas, setMetas] = useState<ReportMetadata[]>([]), [offset, setOffset] = useState(0), [error, setError] = useState<unknown>(null), [refresh, setRefresh] = useState(0);
  useEffect(() => { let active = true; Promise.all([api.execution(project, id), api.reports(project, id, offset)]).then(([e, p]) => { if (p.items.some(m => m.execution_id !== e.id || m.source_id !== e.source_id)) throw new FAError("IDENTITY_MISMATCH", "Kết quả không khớp lần phân tích."); if (active) { setData(e); setMetas(p.items); setError(null); } }).catch(e => { if (active) setError(e); }); return () => { active = false; }; }, [project, id, offset, refresh]);
  // A single-run execution opens its report immediately. Collections still require
  // an explicit choice, so a report can never be mistaken for a different run.
  const singleMember = data?.members.length === 1 ? data.members[0] : undefined;
  const activeReportId = reportId ?? (singleMember?.status === "ANALYZED" ? singleMember.report_id : undefined);
  const selected = data?.members.find(m => m.report_id === activeReportId);
  return <><ErrorState error={error} />{error && <button className="analysis-button" onClick={() => setRefresh(n => n + 1)}>Thử lại</button>}{!data && !error && <p role="status">Đang tải kết quả…</p>}{data && <>
    {activeReportId && (selected ? <ReportView key={activeReportId} id={activeReportId} execution={data} project={project} canWrite={canWrite} families={families} onExecution={onExecution} /> : <ErrorState error={new FAError("REPORT_NOT_IN_EXECUTION", "Kết quả không thuộc lần phân tích này.")} />)}
    {(data.members.length > 1 || !selected) && <h2>{data.status === "COMPLETED" ? "Đã phân tích" : data.status === "PARTIAL" ? "Đã phân tích một phần" : "Chưa thể phân tích"}</h2>}
    {(data.blocked + data.failed > 0) && <p role="status">Một số lượt chưa thể phân tích. Hãy kiểm tra dữ liệu của các lượt đó.</p>}
    {(data.members.length > 1 || !selected) && <div className={styles.table} role="region" aria-label="Kết quả các lượt chạy" tabIndex={0}><table><thead><tr><th>Lượt chạy</th><th>Trạng thái</th><th>Kết quả</th></tr></thead><tbody>{data.members.map(m => <tr key={m.member_index}><td>{m.run_key ? `Lượt ${m.run_key}` : "Chưa xác định"}</td><td>{m.status === "ANALYZED" ? "Đã phân tích" : m.status === "FAILED" ? "Phân tích thất bại" : "Chưa thể phân tích"}</td><td>{m.report_id ? <button className="analysis-button" aria-pressed={reportId === m.report_id} onClick={() => onReport(m.report_id!)}>Xem kết quả {m.run_key ?? m.member_index}</button> : "Chưa có kết quả"}</td></tr>)}</tbody></table></div>}
    <Pager offset={offset} length={metas.length} onPage={setOffset} />
    <Handoff key={data.handoff_id} id={data.handoff_id} execution={data} project={project} />
  </>}</>;
}
function ReportView({ id, execution, project, canWrite, families, onExecution }: { id: string; execution: Execution; project: number; canWrite: boolean; families: { id: number; name: string }[]; onExecution: (id: string) => void }) {
  const [data, setData] = useState<DiagnosticReport | null>(null), [error, setError] = useState<unknown>(null);
  const [metadata, setMetadata] = useState<ReportMetadata | null>(null);
  const [paired, setPaired] = useState<{ key: string; value: Record<string, unknown> } | null>(null);
  const [reanalyzing, setReanalyzing] = useState(false);
  const reanalysisPending = useRef(false);
  useEffect(() => { let active = true; const load = async () => { let offset = 0, meta: ReportMetadata | undefined; do { const p = await api.reports(project, execution.id, offset); meta = p.items.find(m => m.id === id); if (meta || p.items.length < 20) break; offset += 20; } while (offset <= 10000); if (!meta) throw new FAError("REPORT_METADATA_MISSING", "Không tìm thấy kết quả của lượt chạy."); const report = await api.report(id); matchReport(report, meta, execution); if (active) { setMetadata(meta); setData(report); } }; load().catch(e => { if (active) setError(e); }); return () => { active = false; }; }, [id, execution, project]);
  const runId = data && /^\d+$/.test(data.input.run_key) ? Number(data.input.run_key) : null;
  const validRunId = runId !== null && Number.isSafeInteger(runId) && runId > 0;
  const modeEvidence = object(data?.input.mode), mode = ["OBSERVED", "DERIVED", "CONDITIONAL"].includes(String(modeEvidence.status)) ? modeEvidence.value : null;
  const pairKey = `${project}:${id}:${runId}:${String(mode)}`;
  useEffect(() => {
    if (!validRunId || runId === null || (mode !== "ON" && mode !== "OFF")) return;
    let active = true;
    api.onOffComparison(project, id, runId, mode).then(value => { if (active) setPaired({ key: pairKey, value }); }, () => { if (active) setPaired({ key: pairKey, value: { status: "UNAVAILABLE" } }); });
    return () => { active = false; };
  }, [id, project, runId, validRunId, mode, pairKey]);
  const legacy = data && (object(data.report.human_explanation).schema_version !== "vehicsim.fa-human-explanation/v1" || !Object.keys(object(data.report.physics_comparison)).length || !Object.keys(object(data.report.data_foundation)).length || object(data.report.prediction_comparison).schema_version !== "vehicsim.fa-prediction-comparison/v1");
  const reanalyze = async () => {
    if (runId === null || !validRunId || !canWrite || reanalysisPending.current) return;
    reanalysisPending.current = true; setReanalyzing(true); setError(null);
    try {
      const source = await api.databaseInspect(project, "runs", runId);
      if (!source.can_analyze || !source.source_sha256) throw new Error("Chưa có kết quả gốc hợp lệ trong cơ sở dữ liệu để phân tích lại.");
      const next = await api.databaseAnalyze(project, "runs", runId, source.source_sha256);
      onExecution(next.id);
    } catch (e) { setError(e); }
    finally { reanalysisPending.current = false; setReanalyzing(false); }
  };
  return <><ErrorState error={error} />{!data && !error && <p role="status">Đang tải kết quả…</p>}{data && <>
    <div className={styles.toolbar}>
      {validRunId && <Link className="analysis-button analysis-button--primary" href={`/analysis/failures/${runId}/playback?fa_report=${encodeURIComponent(id)}&fa_execution=${encodeURIComponent(execution.id)}`}>Xem phát lại lượt {runId} <span aria-hidden="true">→</span></Link>}
      {legacy && <button className="analysis-button analysis-button--primary" disabled={!canWrite || !validRunId || reanalyzing} onClick={() => void reanalyze()}>{reanalyzing ? "Đang phân tích lại…" : "Phân tích lại từ kết quả đã lưu"}</button>}
    </div>
    <FailureAnalysisV3Report data={data} declaredIdentity={metadata?.run_identity} project={project} families={families} pairedComparison={paired?.key === pairKey ? paired.value : { status: "UNAVAILABLE" }} />
  </>}</>;
}
function Handoff({ id, execution, project }: { id: string; execution: Execution; project: number }) {
  const params = useSearchParams();
  const query = new URLSearchParams(params.toString()); query.delete("fa_execution"); query.delete("fa_report"); query.set("view", "dataset");
  const [data, setData] = useState<HandoffMetadata | null>(null), [error, setError] = useState<unknown>(null);
  useEffect(() => { let active = true; api.handoff(project, id).then(h => { if (h.execution_id !== execution.id || h.source_id !== execution.source_id) throw new FAError("HANDOFF_IDENTITY_MISMATCH", "Kết quả bàn giao không khớp lần phân tích."); if (active) setData(h); }).catch(e => { if (active) setError(e); }); return () => { active = false; }; }, [id, project, execution]);
  const reasons: Record<string, string> = {
    APPROVED_CONTEXT_AND_COHORT_UNAVAILABLE: "Chưa có tập dữ liệu và phạm vi đã được rà soát để bàn giao.",
    CONSUMER_NOT_INTEGRATED: "Handoff này chưa có bộ tiếp nhận tối ưu phù hợp.",
    NO_V31_HANDOFF_INPUT: "Chưa có dữ liệu đầu vào bàn giao đầy đủ cho tối ưu.",
  };
  return <section aria-label="Bước tiếp theo"><h3>Bước tiếp theo</h3><ErrorState error={error} />{data ? data.dispatch_allowed && data.content_digest ? <><p>Đã có tập bàn giao và đủ điều kiện tiếp tục tối ưu.</p><Link className="analysis-link" href={`/aeb/mobo/new?handoff_id=${id}&handoff_digest=${data.content_digest}`}>Tiếp tục tối ưu →</Link></> : <><p>{data.status === "DIAGNOSTIC_ONLY" ? "Đã có kết quả phân tích; tập bàn giao hiện chỉ dùng để chẩn đoán và chưa đủ điều kiện tối ưu." : "Tập bàn giao chưa đủ điều kiện để tối ưu."} Hãy chuẩn bị và rà soát tập bàn giao.</p>{data.reason_codes.length > 0 && <><ul>{[...new Set(data.reason_codes.map(code => reasons[code] ?? "Còn điều kiện bàn giao cần kiểm tra trong chi tiết kỹ thuật."))].map(reason => <li key={reason}>{reason}</li>)}</ul><details className={styles.details}><summary>Chi tiết điều kiện bàn giao</summary><ul>{data.reason_codes.map(code => <li key={code}><code>{code}</code></li>)}</ul></details></>}<Link className="analysis-link" href={`/analysis/failures?${query}`}>Chuẩn bị tập bàn giao →</Link></> : !error && <p role="status">Đang kiểm tra điều kiện tối ưu…</p>}</section>;
}
