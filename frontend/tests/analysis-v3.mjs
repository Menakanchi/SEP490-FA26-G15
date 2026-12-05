import assert from "node:assert/strict";
import test from "node:test";
import fs from "node:fs/promises";
import path from "node:path";
import {createRequire} from "node:module";
import {pathToFileURL} from "node:url";
import React from "react";
import {renderToStaticMarkup} from "react-dom/server";
import ts from "typescript";
import {loadProduction} from "./helpers/load-production.mjs";
const d=await loadProduction("components/analysis/failureAnalysisV3Data.ts");
const api=(await loadProduction("services/failureAnalysisV3.ts")).failureAnalysisV3;
const shared=await loadProduction("services/api.ts");
const read=async name=>JSON.parse(await fs.readFile(new URL(`./fixtures/fa-v3/http-${name}.json`,import.meta.url),"utf8"));
const [s,e,p,r,h]=await Promise.all(["source","execution","reports","report","handoff-status"].map(read));
test("canonical objectives and real diagnostic hypotheses remain visible with their own status",async()=>{
 const base=new URL("../../docs/failure-analysis-v3/json-input-integration/evidence/accepted/",import.meta.url);
 const load=async path=>JSON.parse(await fs.readFile(new URL(path,base),"utf8"));
 const [a,b,c]=await Promise.all([
  load("input-2-vehicsim-variant-1032-collection/diagnostics/2498.json"),
  load("input-3-vehicsim-variant-1033-collection/diagnostics/2499.json"),
  load("input-4-vehicsim-variant-1034-collection/diagnostics/2500.json"),
 ]);
 const first=d.objectivePresentation(a.report);assert.equal(first.length,3);assert(first.every(x=>x.text.includes("Không áp dụng")));
 const second=d.objectivePresentation(b.report);assert.deepEqual(second.map(x=>x.text),["17,68 m/s³","6,067 m/s","17,518 m"]);
 const third=d.objectivePresentation(c.report);assert(third[0].text.includes("21,621"));assert.match(third[1].text,/Không áp dụng/);assert(third[2].text.includes("16,627"));
 assert.deepEqual(d.hypothesisPresentation(a.report),[]);
 assert.match(d.hypothesisPresentation(b.report)[0].label,/Thời điểm can thiệp/);assert.equal(d.hypothesisPresentation(b.report)[0].status,"Cần điều tra");
 assert.match(d.hypothesisPresentation(c.report)[0].label,/Dự đoán nguy cơ/);
 assert(d.missingEvidencePresentation(b.report).some(x=>x.includes("phê duyệt")));
 const report=structuredClone(b.report), value=report.objectives.rms_jerk_mps3.canonical_value;
 for(const [status,text] of [["INVALID","Dữ liệu không hợp lệ"],["CONFLICTING","Dữ liệu mâu thuẫn"],["UNKNOWN","Chưa xác định"],["NOT_APPLICABLE","Không áp dụng"]]) {value.status=status;assert.match(d.objectivePresentation(report)[0].text,new RegExp(text));}
 value.status="CONDITIONAL";assert.match(d.objectivePresentation(report)[0].text,/17,68.*có điều kiện/);
 value.value=null;assert.equal(d.objectivePresentation(report)[0].text,"Chưa xác định");
 value.value=0;value.status="OBSERVED";assert.match(d.objectivePresentation(report)[0].text,/^0 m\/s³/);
});
test("real report renders objective states, measured timeline, model screen and non-confirmed hypothesis",async()=>{
 const source=await fs.readFile(new URL("../src/components/analysis/FailureAnalysisV3Report.tsx",import.meta.url),"utf8");
 const dataSource=await fs.readFile(new URL("../src/components/analysis/failureAnalysisV3Data.ts",import.meta.url),"utf8");
 const compile=(code,jsx)=>ts.transpileModule(code,{compilerOptions:{module:ts.ModuleKind.ESNext,target:ts.ScriptTarget.ES2022,jsx}}).outputText;
 const url=code=>"data:text/javascript;base64,"+Buffer.from(code).toString("base64");
 const runtime=pathToFileURL(createRequire(import.meta.url).resolve("react/jsx-runtime")).href;
 const css=url("export default new Proxy({}, {get: (_, k) => k})");
 const reportModule=compile(source,ts.JsxEmit.ReactJSX)
  .replace('"react/jsx-runtime"',JSON.stringify(runtime))
  .replace('"./failureAnalysisV3Data"',JSON.stringify(url(compile(dataSource))))
  .replace('"./FailureAnalysisV3.module.css"',JSON.stringify(css));
 const {FailureAnalysisV3Report}=await import(url(reportModule));
 const fixture=async path=>JSON.parse(await fs.readFile(new URL(`../../docs/failure-analysis-v3/json-input-integration/evidence/accepted/${path}/diagnostics/${path.includes("1033")?2499:2500}.json`,import.meta.url),"utf8"));
 const content=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:await fixture("input-3-vehicsim-variant-1033-collection")}));
 for(const expected of ["17,68 m/s³","6,067 m/s","17,518 m","2,35 s","2,6 s","17,964 m","22,335 m","thiếu 4,371 m","Nghi ngờ"]) assert(content.includes(expected),expected);
 assert.match(content,/không tự xác nhận tránh được va chạm/);
 assert.match(content,/có thể dùng đồng hồ khác nhau/);
 assert.doesNotMatch(content,/Nguyên nhân đã xác nhận/);
 const other=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:await fixture("input-4-vehicsim-variant-1034-collection")}));
 assert.match(other,/Không áp dụng/);assert.match(other,/dự đoán nguy cơ và quyết định phanh/);
 const unknown=structuredClone(await fixture("input-3-vehicsim-variant-1033-collection"));
 unknown.input.scenario_id={value:null,status:"UNKNOWN"};unknown.input.variant_id={value:null,status:"UNKNOWN"};
 const declaredIdentity={project_id:{value:1,status:"CONDITIONAL"},scenario_id:{value:42,status:"CONDITIONAL"},variant_id:{value:1033,status:"CONDITIONAL"}};
 const withIdentity=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:unknown,declaredIdentity,project:1,families:[{id:42,name:"Người đi bộ"}]}));
 assert.match(withIdentity,/Họ kịch bản Người đi bộ \(theo khai báo\)/);assert.match(withIdentity,/Biến thể #1033 \(theo khai báo\)/);
 const wrongProject=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:unknown,declaredIdentity,project:2,families:[{id:42,name:"Người đi bộ"}]}));
 assert.match(wrongProject,/Chưa xác định họ kịch bản/);assert.doesNotMatch(wrongProject,/Người đi bộ/);
 // Synthetic presentation contract layered onto a historical fixture; not evidence of a new simulator run.
 const modern=await fixture("input-3-vehicsim-variant-1033-collection");
 modern.report.human_explanation={schema_version:"vehicsim.fa-human-explanation/v1",conclusion_vi:"Nghi ngờ phanh nhưng không đủ hiệu quả. Chưa xác nhận nguyên nhân.",sections:[{id:"SIMULATION",text_vi:"Có tiếp xúc ghi nhận."},{id:"PHYSICS",text_vi:"Đây là phép tính có điều kiện."},{id:"NEXT_STEPS",text_vi:"Kiểm tra đáp ứng giảm tốc."}],reasoning:[{finding_vi:"Nghi ngờ phanh không hiệu quả",why_vi:"Có lệnh tại core và tiếp xúc.",possible_causes_vi:["Kiểm tra lệnh được áp dụng."],next_step_vi:"Đối chiếu dấu vết lệnh.",supporting_evidence_refs:["/report/aeb_timeline"]}],missing_information:[{what_is_missing_vi:"Chưa xác minh đồng hồ.",effect_vi:"Chưa so sánh được thời gian.",report_ref:"/report/inconclusive_reasons/0"}],objectives:[]};
 modern.report.root_cause_hypotheses[0].parameter_investigations=[{parameter_code:"TTC_THRESHOLD",display_name_vi:"Ngưỡng TTC",baseline_value:{value:1.5,status:"OBSERVED",unit:"s"},role_vi:"Điều kiện quyết định.",why_investigate_vi:"Đối chiếu thời điểm quyết định.",missing_evidence_vi:["Thiếu TTC nhận thức."],investigation_vi:"Kiểm tra tín hiệu.",formula_refs:["G02"]}];
 modern.report.data_foundation={objectives:{impact_speed_mps:{basis:"EGO_SPEED_AT_CORE_COLLISION_TICK"}},source_integrity:{scope:"STANDALONE_RESULT_BYTES"}};
 const rendered=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:modern}));
 assert.match(rendered,/Nguyên nhân chưa được xác nhận/);
 assert.match(rendered,/Tốc độ của xe tại va chạm/);
 for(const hidden of ["Ngưỡng TTC","Thiếu TTC nhận thức","Chưa xác minh đồng hồ","Công thức và bằng chứng kỹ thuật","Xem vị trí bằng chứng","REF-10","/report/"]) assert(!rendered.includes(hidden),hidden);
 const historical=structuredClone(modern);historical.report.impact_analysis.admissible_recorded_contact=true;
 historical.report.physical_outcome={value:"COLLISION",status:"CONDITIONAL"};
 historical.report.impact_analysis.contact_time={value:3.92,status:"CONDITIONAL",unit:"s"};
 historical.report.impact_analysis.recorded_relative_speed={value:6.084,status:"OBSERVED",unit:"m/s"};
 const historicalView=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:historical}));
 assert.match(historicalView,/Có va chạm \(cần xác minh\)/);assert.match(historicalView,/3,92 s \(cần xác minh\)/);assert.match(historicalView,/6,084 m\/s/);
 historical.report.impact_analysis.admissible_recorded_contact=false;
 const unboundView=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:historical}));assert.doesNotMatch(unboundView,/6,084 m\/s/);
 // Comparison rows show only values supplied by the backend, including unknown and not-applicable states.
 const comparison=structuredClone(modern);
 comparison.report.prediction_comparison={schema_version:"vehicsim.fa-prediction-comparison/v1",reference_time_s:2.35, assumptions_vi:"Giả định tốc độ giữ nguyên.",
  collision:{predicted:{status:"PREDICTED",value:true},observed:{status:"CONDITIONAL",value:true}},
  collision_time_s:{predicted:{status:"PREDICTED",value:3.7,unit:"s"},observed:{status:"CONDITIONAL",value:3.92,unit:"s"},comparison_status:"NOT_COMPARABLE"},
  impact_speed_mps:{predicted:{status:"UNKNOWN",value:999,unit:"m/s"},observed:{status:"OBSERVED",value:6.084,unit:"m/s"}},
  stopping_distance_m:{predicted:{status:"PREDICTED",value:22.335,unit:"m"},observed:{status:"UNKNOWN",value:0,unit:"m"}}};
 const pairedComparison={status:"MATCHED",on_run_id:2499,off_run_id:2511,rows:{
  outcome:{on:{value:true,status:"OBSERVED"},off:{value:true,status:"OBSERVED"}},
  impact_speed:{on:{value:6.084,status:"OBSERVED",unit:"m/s"},off:{value:13.999,status:"OBSERVED",unit:"m/s"}},
  brake_command:{on:{value:true,status:"OBSERVED"},off:{value:false,status:"NOT_APPLICABLE"}},
  distance_to_contact:{on:{value:37,status:"DERIVED",unit:"m"},off:{value:39,status:"DERIVED",unit:"m"}},
  stopping_distance:{on:{value:null,status:"UNKNOWN"},off:{value:null,status:"UNKNOWN"}}}};
 const compared=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:comparison,pairedComparison}));
 for(const expected of ["So sánh dự đoán và kết quả mô phỏng","So sánh AEB bật và tắt","Lệnh phanh AEB","Quãng đường dừng","Quãng đường từ đầu lượt đến trước va chạm","37 m","39 m","6,084 m/s","13,999 m/s","Không áp dụng","3,7 s","3,92 s"]) assert(compared.includes(expected),expected);
 assert.doesNotMatch(compared,/>999 m\/s|>0 m<|0,22 s/);
 assert.match(compared,/Có va chạm \(cần xác minh\)/);assert.match(compared,/3,92 s \(cần xác minh\)/);
 const noPair=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:comparison,pairedComparison:{status:"UNAVAILABLE"}}));
 assert.doesNotMatch(noPair,/So sánh AEB bật và tắt/);assert.match(noPair,/Chưa có dữ liệu đối chứng AEB bật\/tắt phù hợp/);
 const repetitionMismatch=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:comparison,pairedComparison:{status:"UNAVAILABLE",reason_code:"REPETITION_MISMATCH",selected_repetition:2,opposite_mode:"OFF",other_repetitions:[{run_id:244,repetition:1}]}}));
 assert.doesNotMatch(repetitionMismatch,/So sánh AEB bật và tắt/);assert.match(repetitionMismatch,/lượt 244 \(lần lặp 1\)/);assert.match(repetitionMismatch,/lần lặp 2/);
 const loadFailed=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:comparison,pairedComparison:{status:"UNAVAILABLE",reason_code:"LOAD_FAILED"}}));
 assert.match(loadFailed,/Không tải được dữ liệu đối chứng AEB bật\/tắt/);assert.doesNotMatch(loadFailed,/phù hợp/);
 const conditionalPair=structuredClone(pairedComparison);
 conditionalPair.rows.outcome.on.status="CONDITIONAL";conditionalPair.rows.brake_command.on.status="CONDITIONAL";
 const conditionalView=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:comparison,pairedComparison:conditionalPair}));
 assert.match(conditionalView,/Có va chạm \(cần xác minh\)/);assert.match(conditionalView,/Đã ghi nhận \(cần xác minh\)/);
 // Non-collision ON/OFF pairs and detection-reference prediction states render explicit reason-coded labels without extrapolating.
 const noContactPred=structuredClone(modern);
 noContactPred.report.prediction_comparison={schema_version:"vehicsim.fa-prediction-comparison/v1",reference_time_s:2.05,reference_basis:"ACTUAL_CORE_DETECTION_NOT_DECISION",
  collision:{predicted:{status:"CONDITIONAL",value:false},observed:{status:"CONDITIONAL",value:false,reason_codes:["NO_CONTACT_RECORDED_COVERAGE_UNVERIFIED"]}},
  collision_time_s:{predicted:{status:"NOT_APPLICABLE",value:null,unit:"s",reason_codes:["NO_COLLISION_PREDICTED_IN_HORIZON"]},observed:{status:"NOT_APPLICABLE",value:null,unit:"s",reason_codes:["NO_CONTACT_RECORDED"]}},
  impact_speed_mps:{predicted:{status:"NOT_APPLICABLE",value:null,unit:"m/s",reason_codes:["NO_COLLISION_PREDICTED_IN_HORIZON"]},observed:{status:"NOT_APPLICABLE",value:null,unit:"m/s",reason_codes:["NO_CONTACT_RECORDED"]}},
  stopping_distance_m:{predicted:{status:"CONDITIONAL",value:14.966,unit:"m"},observed:{status:"NOT_APPLICABLE",value:null,unit:"m",reason_codes:["NO_AEB_BRAKING_COMMAND"]}}};
 const savedPair={status:"MATCHED",on_run_id:2648,off_run_id:2656,rows:{
  outcome:{on:{value:false,status:"CONDITIONAL",reason_codes:["NO_CONTACT_RECORDED_COVERAGE_UNVERIFIED"]},off:{value:true,status:"OBSERVED"}},
  impact_speed:{on:{value:null,status:"NOT_APPLICABLE",unit:"m/s",reason_codes:["NO_CONTACT_RECORDED"]},off:{value:8.193,status:"OBSERVED",unit:"m/s"}},
  brake_command:{on:{value:true,status:"OBSERVED"},off:{value:false,status:"NOT_APPLICABLE",reason_codes:["AEB_OFF_NO_BRAKING"]}},
  stopping_distance:{on:{value:4.565,status:"DERIVED",unit:"m"},off:{value:null,status:"NOT_APPLICABLE",unit:"m",reason_codes:["AEB_OFF_NO_BRAKING"]}},
  distance_to_contact:{on:{value:null,status:"NOT_APPLICABLE",unit:"m",reason_codes:["NO_CONTACT_RECORDED"]},off:{value:32.4,status:"DERIVED",unit:"m"}}}};
 const savedView=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:noContactPred,pairedComparison:savedPair}));
 for(const expected of ["tại phát hiện mục tiêu","Không áp dụng (không dự đoán va chạm)","Không áp dụng (AEB không phanh)","Không ghi nhận va chạm (cần xác minh)","Không áp dụng (không có va chạm)","4,565 m","8,193 m/s","32,4 m"]) assert(savedView.includes(expected),expected);
 const rollingPair=structuredClone(savedPair);
 rollingPair.rows.stopping_distance.on={value:null,status:"UNKNOWN",unit:"m",reason_codes:["OBSERVED_STOP_NOT_REACHED_IN_RECORDED_FRAMES"]};
 rollingPair.rows.brake_command.on={value:false,status:"CONDITIONAL",reason_codes:["AEB_DECISION_PENDING"]};
 const rollingView=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:noContactPred,pairedComparison:rollingPair}));
 assert(rollingView.includes("Chưa dừng hẳn trong dữ liệu đã ghi"));
 assert(rollingView.includes("Đã quyết định, chưa kịp ghi nhận lệnh (cần xác minh)"));
 // The simulator label comes only from usable evidence, never from a guessed run type.
 const kinematic=structuredClone(modern);
 kinematic.report.physics_comparison={...(kinematic.report.physics_comparison ?? {}),simulator:{value:"vehicsim-kinematic-1.4",status:"OBSERVED"}};
 assert.match(renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:kinematic})),/Kinematic/);
 kinematic.report.physics_comparison.simulator.status="UNKNOWN";
 assert.doesNotMatch(renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:kinematic})),/Kinematic/);
 const off=structuredClone(modern);off.input.mode.value="OFF";off.report.observed_behavior.value="OFF_HYPOTHETICAL_ONLY";off.report.human_explanation.conclusion_vi="Không đánh giá lỗi AEB vì AEB đang tắt.";
 const offView=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:off}));assert.match(offView,/Không đánh giá lỗi AEB/);assert.doesNotMatch(offView,/Ghi nhận lệnh phanh|Nghi ngờ phanh/);
 const mismatch=structuredClone(modern);
 mismatch.report.feasibility_results[0].stopping_distance.frame_id="different";
 if(mismatch.report.physics_comparison?.items) mismatch.report.physics_comparison.items.find(x=>x.id==="STOPPING_SCREEN").modeled.frame_id="different";
 const mismatchView=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data:mismatch}));
 assert.match(mismatchView,/Chưa có đủ số liệu cùng thời điểm/);assert.doesNotMatch(mismatchView,/thiếu 4,371 m/);
 // Optional local verification of freshly generated core output from the historical collections.
 // These are offline sample reports, never evidence of a new CARLA run or live DB.
 if(process.env.FA_PHASE05_REPORTS) {
  const samples={};
  for(const [variant,run] of [[1032,2498],[1032,2510],[1033,2499],[1033,2511],[1034,2500],[1034,2512]]) {
   const data=JSON.parse(await fs.readFile(path.join(process.env.FA_PHASE05_REPORTS,`report-${variant}`,`${run}.json`),"utf8"));
   assert.equal(data.input.run_key,String(run));
   const html=renderToStaticMarkup(React.createElement(FailureAnalysisV3Report,{data}));
   assert.match(html,/Ba chỉ số chính/);assert.match(html,/CARLA/);assert.doesNotMatch(html,/NaN|Infinity/);
   samples[run]=html;
  }
  for(const expected of ["17,68 m/s³","6,067 m/s","17,518 m","2,35 s","2,6 s","17,964 m","22,335 m","thiếu 4,371 m","6,084 m/s","13,999 m/s","7,915 m/s"]) assert(samples[2499].includes(expected),expected);
  assert.match(samples[2499],/So sánh dự đoán và kết quả mô phỏng/);
  assert.match(samples[2498],/Chưa phát hiện lỗi/);assert.doesNotMatch(samples[2498],/Nghi ngờ không phanh/);
  assert.match(samples[2500],/Nghi ngờ phanh không cần thiết/i);
  for(const run of [2510,2511,2512]) {assert.match(samples[run],/AEB tắt/);assert.doesNotMatch(samples[run],/Ghi nhận lệnh phanh/);}
 }
});
test("presentation giữ riêng va chạm, dấu hiệu AEB và mức chắc chắn",()=>{
 const base=structuredClone(r.report), evidence=(value,status="OBSERVED",unit=null)=>({value,status,unit});
 const view=(patch)=>d.diagnosticPresentation({...base,...patch});
 const candidate=(type,status="SUSPECTED")=>({type,status});
 const noFailure=view({failure_candidates:[],functional_assessment:evidence("NO_SUPPORTED_FAILURE","DERIVED")});
 assert.match(noFailure.conclusion,/Chưa phát hiện lỗi/);
 for(const [type,label] of [["NO_BRAKING","không phanh"],["INEFFECTIVE_BRAKING","phanh không hiệu quả"],["FALSE_BRAKING","phanh không cần thiết"]]) {
  assert.match(view({failure_candidates:[candidate(type)]}).conclusion,new RegExp(`Nghi ngờ ${label}`));
  assert(!view({failure_candidates:[candidate(type,"SUPPORTED")]}).conclusion.startsWith("Nghi ngờ"));
 }
 assert.match(view({failure_candidates:[],functional_assessment:evidence("INCONCLUSIVE","CONDITIONAL")}).conclusion,/Chưa đủ/);
 const crash=view({failure_candidates:[],functional_assessment:evidence("INCONCLUSIVE"),physical_outcome:evidence("COLLISION")});
 assert.match(crash.outcomeText,/Có va chạm/);assert.match(crash.conclusion,/Chưa đủ/);
 const noCrash=view({physical_outcome:evidence("SAFE"),failure_candidates:[candidate("FALSE_BRAKING")]});
 assert.match(noCrash.outcomeText,/Không ghi nhận/);assert.match(noCrash.conclusion,/Nghi ngờ phanh không cần thiết/);
 const many=view({failure_candidates:[candidate("NO_BRAKING"),candidate("INEFFECTIVE_BRAKING")]});
 assert.equal(many.candidates.length,2);assert.match(many.conclusion,/nhiều dấu hiệu/);
 assert.match(view({failure_candidates:[candidate("UNKNOWN_NEW_TYPE")]}).conclusion,/Chưa đủ/);
 assert.match(view({physical_outcome:evidence("COLLISION","UNKNOWN")}).outcomeText,/Chưa xác định/);
});
test("presentation không bịa dự đoán hoặc biến null và dữ liệu không hợp lệ thành số",()=>{
 const base=structuredClone(r.report), ev=(value,status="OBSERVED",unit="s")=>({value,status,unit});
 const actual={...base,physical_outcome:ev("COLLISION","OBSERVED",null),impact_analysis:{contact_time:ev(3.92)},aeb_timeline:{detection:ev(2.35),command_onset:ev(null,"UNKNOWN")}};
 let view=d.diagnosticPresentation(actual);
 assert(view.metrics.some(x=>x.label==="Va chạm thực tế"));assert(!view.metrics.some(x=>/dự kiến/i.test(x.label)));assert(!view.metrics.some(x=>x.label==="Lệnh phanh AEB"));
 const future={...actual,physical_outcome:ev(null,"UNKNOWN",null),impact_analysis:{contact_time:ev(null,"UNKNOWN")},prediction:{time:ev(4)}};
 view=d.diagnosticPresentation(future);assert(!view.metrics.some(x=>/va chạm/i.test(x.label)));
 const objectives=structuredClone(base.objectives);objectives.stopping_distance_m.canonical_value=ev(0,"INVALID","m");
 view=d.diagnosticPresentation({...actual,objectives,aeb_timeline:{detection:ev(0,"OBSERVED"),command_onset:ev(0,"UNKNOWN")}});
 assert(view.metrics.some(x=>x.label==="Phát hiện mục tiêu"&&x.data.value===0));
 assert(!view.metrics.some(x=>x.label==="Lệnh phanh AEB"||x.label==="Quãng đường dừng"));
 view=d.diagnosticPresentation({...actual,observed_behavior:ev("OFF_HYPOTHETICAL_ONLY","OBSERVED",null),aeb_timeline:{hypothetical:true,detection:ev(1),command_onset:ev(2)}});
 assert(!view.metrics.some(x=>["Phát hiện mục tiêu","Lệnh phanh AEB"].includes(x.label)),"hypothetical AEB OFF events are not actual events");
 objectives.stopping_distance_m.canonical_applicability="NOT_APPLICABLE";objectives.stopping_distance_m.canonical_value=ev(10,"OBSERVED","m");
 assert(!d.diagnosticPresentation({...actual,objectives}).metrics.some(x=>x.label==="Quãng đường dừng"));
});
test("actual BE-R1 resource pages, IDs, scope and accounting round trip unchanged",()=>{
 assert.equal(d.source(s,1),s);assert.equal(d.execution(e,1),e);assert.equal(d.page(p,v=>d.reportMetadata(v,1)).items[0],p.items[0]);assert.equal(d.handoff(h,1),h);
 assert.throws(()=>d.source(s,2));assert.throws(()=>d.resource({...s,id:"2499"},"SOURCE",1));
 for(const bad of [{...p,limit:0},{...p,offset:-1},{...p,items:{}},{...p,limit:21}])assert.throws(()=>d.page(bad,v=>v));
 assert.throws(()=>d.execution({...e,expected:e.expected+1},1));assert.throws(()=>d.execution({...e,missing:e.blocked+1},1));assert.throws(()=>d.execution({...e,members:[e.members[0],e.members[0]]},1));
 assert.throws(()=>d.source({...s,declared_member_identities:[null]},1),{code:"MALFORMED_RESOURCE"});assert.throws(()=>d.execution({...e,members:[null,...e.members.slice(1)]},1),{code:"MALFORMED_RESOURCE"});
});
test("actual core schema, canonical provenance and run linkage preserved",()=>{
 assert.equal(d.diagnostic(r),r);d.matchReport(r,p.items[0],e);
 assert.throws(()=>d.matchReport({...r,input:{...r.input,run_key:"other"}},p.items[0],e));
 assert.throws(()=>d.diagnostic({...r,schema_version:"vehicsim.failure-analysis/v2"}),{code:"UNSUPPORTED_REPORT_SCHEMA"});
 assert.throws(()=>d.diagnostic({run:2499,detail:{}}),{code:"MALFORMED_RESOURCE"});
 assert.throws(()=>d.diagnostic({...r,input:{...r.input,metric_aggregation_version:"new"}}));
});
test("null, zero and every evidence status survive without fallback calculations",()=>{
 for(const status of ["OBSERVED","DERIVED","CONDITIONAL","UNKNOWN","INVALID","CONFLICTING","NOT_APPLICABLE"]) for(const value of [null,0,1.234567]) {
  const ev={value,status,unit:"m/s"};assert.equal(d.evidence(ev),ev);assert.match(d.evidenceText(ev),new RegExp(status));
  const copy=structuredClone(r);copy.report.objectives.impact_speed_mps.canonical_value=ev;
  assert.equal(d.diagnostic(copy).report.objectives.impact_speed_mps.canonical_value.value,value);
 }
 assert.match(d.evidenceText({value:0,status:"OBSERVED",unit:"m"}),/^0 m/);
 assert.match(d.evidenceText({value:null,status:"UNKNOWN",unit:"m"}),/^Chưa có giá trị/);
 for(const value of [NaN,Infinity])assert.throws(()=>d.evidence({value,status:"OBSERVED",unit:"m"}));
});
test("only READY with approved context, digest and no blockers can acquire a dispatch action",()=>{
 assert.equal(d.handoff(h,1).dispatch_allowed,false);
 assert.throws(()=>d.handoff({...h,dispatch_allowed:true},1));
 const ready={...h,status:"READY",dispatch_allowed:true,context_id:s.id,content_digest:"a".repeat(64),reason_codes:[]};
 assert.equal(d.handoff(ready,1),ready);
 for(const patch of [{status:"DIAGNOSTIC_ONLY"},{dispatch_allowed:false},{context_id:null},{content_digest:null},{content_digest:"bad"},{reason_codes:["QUALITY_MISSING"]}])
  assert.throws(()=>d.handoff({...ready,...patch},1));
});

const campaign={schema:"vehicsim.fa-v3-campaign/v1",project_id:1,handoff_id:h.id,handoff_digest:"b".repeat(64),
 scenario:{id:42,name:"Explicit V3 fixture"},baseline:{id:7,label:"v7"},reference:{vehicle_id:2,simulator:"carla-0.9.16-xosc16",dt:0.01},
 optimization_run_ids:[2499,2500],validation_run_ids:[2511,2512],search_space:{TTC_THRESHOLD:[0.5,3],BRAKE_ACTIVATION_DELAY:[0,0.5],MAX_DECELERATION:[3,10],BRAKE_BUILDUP_RATE:[5,20]}};
test("V3 campaign projection pins server source, checksum, disjoint partitions and approved domain",()=>{
 assert.equal(d.campaignInput(campaign,1,h.id,campaign.handoff_digest),campaign);
 assert.throws(()=>d.campaignInput(campaign,2,h.id,campaign.handoff_digest));
 assert.throws(()=>d.campaignInput(campaign,1,s.id,campaign.handoff_digest));
 assert.throws(()=>d.campaignInput(campaign,1,h.id,"c".repeat(64)));
 for(const patch of [{schema:"vehicsim.analysis-dataset/v2"},{validation_run_ids:[2499]},{optimization_run_ids:[2499,2499]},{validation_run_ids:[]},{optimization_run_ids:[0]},
  {reference:{...campaign.reference,simulator:"unknown"}},{search_space:{}},{search_space:{...campaign.search_space,TTC_THRESHOLD:[2,1]}},
  {search_space:{...campaign.search_space,EXTRA:[0,1]}},{search_space:{...campaign.search_space,TTC_THRESHOLD:[0,Infinity]}}])
  assert.throws(()=>d.campaignInput({...campaign,...patch},1,h.id,campaign.handoff_digest));
});

test("context confirmation and bodyless execution use authenticated V3 APIs, no V2 optimizer substitution",async()=>{
 const original=globalThis.fetch,calls=[];
 const context={context_id:p.items[0].id,context_digest:"d".repeat(64),source_id:s.id};
 const body={dataset_id:91,dataset_digest:"e".repeat(64),confirmed:true,reason:"Reviewed recorded canonical targets",canonical_targets_only:true,calibration_not_applicable:true,nonhazard_run_ids:[2500,2512]};
 try{
  globalThis.fetch=async(url,options={})=>{
   calls.push({url:String(url),options});
   return new Response(JSON.stringify(String(url).endsWith("/contexts")?context:String(url).includes("/campaign?")?campaign:{...e,context_id:context.context_id}));
  };
  assert.deepEqual(await api.createContext(body),context);assert.deepEqual(JSON.parse(calls.at(-1).options.body),body);
  await api.analyzeContext(1,context.context_id);assert.equal(calls.at(-1).options.body,undefined);assert.equal(calls.at(-1).options.method,"POST");
  await api.campaign(1,h.id,campaign.handoff_digest);assert(calls.at(-1).url.endsWith(`/handoffs/${h.id}/campaign?digest=${campaign.handoff_digest}`));
  const count=calls.length;assert.throws(()=>api.campaign(1,h.id,"invalid"));assert.equal(calls.length,count,"Missing checksum never performs a request or falls back");
  globalThis.fetch=async()=>new Response(JSON.stringify({...e,context_id:s.id}));await assert.rejects(()=>api.analyzeContext(1,context.context_id),{code:"CONTEXT_IDENTITY_MISMATCH"});
  globalThis.fetch=async()=>new Response(JSON.stringify({...context,context_digest:null}));await assert.rejects(()=>api.createContext(body),{code:"MALFORMED_RESOURCE"});
 }finally{globalThis.fetch=original}
});
test("all real service fixture paths preserve members, mode, repetition and report identities",async()=>{
 for(const name of ["collection","standalone","partial","blocked"]){
  const f=JSON.parse(await fs.readFile(new URL(`./fixtures/fa-v3/${name}.json`,import.meta.url),"utf8"));
  d.source(f.source,1);d.execution(f.execution,1);d.handoff(f.handoff,1);
  for(const m of f.reportsPage.items){d.reportMetadata(m,1);const report=JSON.parse(Buffer.from(f.reportBytesBase64[m.id],"base64"));d.matchReport(d.diagnostic(report),m,f.execution);assert(m.run_identity.aeb_mode);assert(m.run_identity.repetition)}
  assert.equal(f.execution.members.length,f.execution.expected);
 }
 const bad=structuredClone(e);bad.members[0].status="BLOCKED";assert.throws(()=>d.execution(bad,1));
});
test("authenticated original-byte upload, bodyless analyze and safe downloads use real shared transport",async()=>{
 const originalFetch=globalThis.fetch; const calls=[];
 const storage=()=>{const values=new Map();return {getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v),removeItem:k=>values.delete(k)}};
 globalThis.window={};globalThis.localStorage=storage();globalThis.sessionStorage=storage();
 shared.storeToken("fe-r4-unit-token");shared.setSelectedProjectId(1);
 globalThis.fetch=async(url,options={})=>{calls.push({url,options});const suffix=String(url).split("/v3")[1];return new Response(suffix.endsWith("/download")?' {"exact": true}\n':JSON.stringify(suffix.endsWith("/executions")?e:s),{headers:{"Content-Type":"application/json"}})};
 try {
  const file=new File([' {"source": true}\n'],"input.json",{type:"application/json"});await api.upload(1,file);assert.equal(calls.at(-1).options.body,file);
  await api.analyze(1,s.id);assert.equal(calls.at(-1).options.body,undefined);
  const bytes=await api.download("sources",s.id);assert.equal(await bytes.text(),' {"exact": true}\n');
  assert.equal(new Headers(calls.at(-1).options.headers).get("Authorization"),"Bearer fe-r4-unit-token");
  assert.equal(new Headers(calls.at(-1).options.headers).get("X-VehicSim-Project"),"1");
  await assert.rejects(()=>api.download("sources","../../evil"));
  globalThis.fetch=async()=>new Response("<html>not JSON</html>",{headers:{"Content-Type":"text/html"}});await assert.rejects(()=>api.download("reports",p.items[0].id),{code:"INVALID_DOWNLOAD"});
  await assert.rejects(()=>api.source(1,s.id),{code:"MALFORMED_RESOURCE"});
  globalThis.fetch=async()=>new Response(JSON.stringify({...s,id:p.items[0].id}));await assert.rejects(()=>api.source(1,s.id),{code:"IDENTITY_MISMATCH"});
 } finally {globalThis.fetch=originalFetch;shared.storeToken(null);shared.setSelectedProjectId(null);delete globalThis.window;delete globalThis.localStorage;delete globalThis.sessionStorage}
});
test("each actual HTTP status retained; missing nested FA codes explicitly unknown",async()=>{
 const original=globalThis.fetch;
 try {for(const status of [400,401,403,404,409,413,422,429,500,503]){
  globalThis.fetch=async()=>new Response(JSON.stringify({error:{code:"FIXTURE_CODE",module:"FAILURE_ANALYSIS",retryable:false}}),{status});
  await assert.rejects(()=>api.source(1,s.id),err=>err.status===status&&err.code==="HTTP_REASON_UNAVAILABLE"&&err.message===d.errorMessage(status));
 }} finally {globalThis.fetch=original}
});
