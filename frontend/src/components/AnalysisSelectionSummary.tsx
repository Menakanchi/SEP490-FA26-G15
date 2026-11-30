"use client";
import { useState } from "react";
import Link from "next/link";
import { AnalysisBadge, AnalysisTableRegion, analysisLabel } from "@/components/analysisUi";
import { Pagination } from "@/components/VehicSimUi";
import { matchesVersionFilter, VersionColumnFilter, type VersionFilter } from "@/components/aeb/VersionColumnFilter";
import type { ObjectiveAggregate } from "@/types/vehicsim";
import type { SavedSelection } from "./analysis/analysisSnapshotData";
import { formatObjective, objectiveState } from "./analysis/analysisMetricFormat";
export function ObjectiveSummary({value}: {value: ObjectiveAggregate}) {
  return <div className="grid gap-4 text-[12px] sm:grid-cols-3">
    {(["rms_jerk_mps3","impact_speed_mps","stopping_distance_m"] as const).map(key=>{
      const objective=value[key];
      const unit=key==="rms_jerk_mps3"?"m/s³":key==="impact_speed_mps"?"m/s":"m";
      const state=objectiveState(objective,unit);
      return <div key={key}><span className="block text-vehicsim-muted">{key==="rms_jerk_mps3"?"RMS jerk":key==="impact_speed_mps"?"Tốc độ va chạm":"Quãng phanh"}</span>
        <strong className="block mt-1 text-[18px] tabular-nums">{state.valid?formatObjective(objective.value):"—"} <span className="text-[11px] font-medium">{unit}</span></strong>
        <span className="block mt-1 text-vehicsim-muted">{state.label} · {state.samples ?? "—"} mẫu · {state.missing ?? "—"} thiếu · {state.notApplicable ?? "—"} không áp dụng</span>
      </div>;
    })}
  </div>;
}
export function AnalysisSelectionSummary({dataset,returnTo}: {dataset: SavedSelection;returnTo?:string}) {
 const [requestedPage,setPage]=useState(1);
 const [filters, setFilters] = useState<Record<string, VersionFilter>>({});
 const columns = ["STT", "Run / biến thể", "Seed", "Tập", "Kết quả"];
 const rows = dataset.runs.map((run, index) => ({ run, cells: [String(index + 1), `#${run.run_id} · ${run.variant}`, String(run.seed ?? "—"), dataset.optimization_run_ids.includes(run.run_id) ? "Tối ưu" : "Xác minh", analysisLabel(run.outcome)] }));
 const filtered = rows.filter(row => columns.every((label, index) => !filters[label] || matchesVersionFilter(row.cells[index], filters[label])));
 const pages=Math.max(1,Math.ceil(filtered.length/20)),page=Math.min(requestedPage,pages);
 return <section className="rounded-xl border border-vehicsim-line bg-vehicsim-surface p-5 space-y-4">
   <h2 className="font-bold">Tập đã chốt #{dataset.id} · {dataset.scenario.name}</h2>
   <p className="text-[12px] text-vehicsim-muted">Baseline {dataset.baseline.label} · xe #{dataset.reference.vehicle_id} · {dataset.reference.simulator} · dt {dataset.reference.dt} s</p>
   <p className="text-[12px]">Hợp đồng {dataset.evaluation.version} · {dataset.optimization_run_ids.length} run tối ưu · {dataset.validation_run_ids.length} run xác minh</p>
   {dataset.baseline_current===false&&<p role="status" className="text-[12px] text-vehicsim-warn">Baseline đã thay đổi. Đây là bằng chứng đã lưu; cần kiểm tra lại trước khi bàn giao.</p>}
   {dataset.evaluation.carla_observational_only && <p className="text-vehicsim-warn text-[12px]">CARLA chỉ phục vụ quan sát/đối chiếu; hiệu chuẩn phụ thuộc xe/profile, snapshot chưa xác nhận calibration từng run và không phải kiểm chứng thực địa.</p>}
   <div className="rounded-xl bg-vehicsim-soft p-4 space-y-3"><h3 className="text-[13px] font-bold">Mục tiêu của tập tối ưu</h3><ObjectiveSummary value={dataset.optimization_objectives} /></div>
   <details className="rounded-xl border border-vehicsim-line p-4"><summary className="text-[13px] font-semibold cursor-pointer">Chỉ số của tập xác minh</summary><div className="mt-4"><ObjectiveSummary value={dataset.validation_objectives} /></div></details>
   <AnalysisTableRegion label="Bảng run và seed trong snapshot, cuộn ngang"><table className="w-full min-w-[640px] text-left text-[12px]">
     <caption className="sr-only">Bằng chứng run và seed trong snapshot đã chốt</caption>
     <thead className="bg-slate-800 text-[12px] font-black uppercase tracking-wider text-white"><tr>{columns.map((label, index)=><th scope="col" className={label==="STT"?"p-3.5 text-center w-12":"p-3.5"} key={label}><span className="flex items-center gap-1.5">{label}<VersionColumnFilter
       label={label} choices={[...new Set(rows.map(row => row.cells[index]))].sort((a, b) => a.localeCompare(b, "vi", { numeric: true }))} filter={filters[label]}
       onChange={filter => { setFilters(previous => { const next = { ...previous }; if (filter) next[label] = filter; else delete next[label]; return next; }); setPage(1); }}
     /></span></th>)}</tr></thead>
     <tbody>{filtered.length === 0 && <tr><td colSpan={columns.length} className="p-5 text-center text-vehicsim-muted">Không có run phù hợp với bộ lọc.</td></tr>}{filtered.slice((page-1)*20,page*20).map(({run,cells})=><tr key={run.run_id} className="border-t border-vehicsim-line">
       <td className="p-3 font-mono font-bold text-vehicsim-faint tabular-nums text-center">{cells[0]}</td>
       <td className="p-3"><Link className="text-vehicsim-decision hover:underline" href={`/analysis/failures/${run.run_id}${returnTo?`?returnTo=${encodeURIComponent(returnTo)}`:""}`}>#{run.run_id} · {run.variant}</Link></td>
       <td className="p-3 tabular-nums">{run.seed}</td><td className="p-3">{dataset.optimization_run_ids.includes(run.run_id)?"Tối ưu":"Xác minh"}</td><td className="p-3"><AnalysisBadge value={run.outcome}/></td>
     </tr>)}</tbody>
   </table></AnalysisTableRegion>
   {pages>1&&<nav aria-label="Phân trang snapshot" className="flex flex-wrap items-center justify-between gap-3 text-[12px]"><span>Trang {page} / {pages} · {filtered.length} run trong snapshot</span><Pagination page={page} pages={pages} onPage={setPage} /></nav>}
 </section>;
}
