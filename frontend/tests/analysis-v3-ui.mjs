/** Real browser/production UI, real service/core outputs, HTTP/storage fixtures only. */
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import {chromium} from "playwright";
import {prepareAnalysisArtifacts,repoRoot} from "./helpers/analysis-artifacts.mjs";
import {resultFixture} from "./helpers/analysis-result-fixture.mjs";
const output=await prepareAnalysisArtifacts(path.join(repoRoot,"data/analysis-fe-r4/v3"));
const base=process.env.ANALYSIS_UI_URL||"http://127.0.0.1:3143";
const fixtures=await Promise.all(["collection","standalone","partial","blocked"].map(async name=>{const f=JSON.parse(await fs.readFile(new URL(`./fixtures/fa-v3/${name}.json`,import.meta.url),"utf8"));f.reports=Object.fromEntries(Object.entries(f.reportBytesBase64).map(([id,value])=>[id,JSON.parse(Buffer.from(value,"base64"))]));return [name,f]}));
const cases=Object.fromEntries(fixtures),c=cases.collection,legacy=resultFixture();
// Optional rendering of freshly generated offline backend reports. The HTTP/storage
// envelope below is still a fixture and does not establish live DB provenance.
if(process.env.FA_PHASE05_REPORTS) for(const member of c.execution.members) {
 let name=path.join(process.env.FA_PHASE05_REPORTS,"report-1033",`${member.run_key}.json`);
 try { await fs.access(name); } catch { name=path.join(process.env.FA_PHASE05_REPORTS,"sample-1033-final",`${member.run_key}.json`); }
 const bytes=await fs.readFile(name);
 c.reportBytesBase64[member.report_id]=bytes.toString("base64");c.reports[member.report_id]=JSON.parse(bytes);
}
const actor={id:7,email:"fe-r4@example.invalid",full_name:"FE-R4 browser fixture",role:"ENGINEER"};
const checks=[],screenshots=[],errors=[],requests=[];let nextStatus=null,hold=null,uploadCase=cases.standalone,explorerSummary=null,explorerSimulator="CARLA",linkMode="verified",run2499Unanalyzed=false,pairMode="matched";
const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_EXECUTABLE||"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"});
let release, page;
try {
 const ctx=await browser.newContext({viewport:{width:1440,height:1000},reducedMotion:"reduce",acceptDownloads:true});
 await ctx.addInitScript(()=>{localStorage.setItem("vehicsim_access_token","fe-r4-browser-fixture-only");if(!sessionStorage.getItem("vehicsim_project"))sessionStorage.setItem("vehicsim_project","1")});
 await ctx.route("**/api/v1/**",async route=>{
  const req=route.request(),url=new URL(req.url()),p=url.pathname.replace("/api/v1",""),project=Number(req.headers()["x-vehicsim-project"])||1;
  const reply=(body,status=200)=>route.fulfill({status,contentType:"application/json",body:JSON.stringify(body)});
  if(req.method()==="OPTIONS")return route.fulfill({status:204,headers:{"Access-Control-Allow-Origin":"*","Access-Control-Allow-Headers":"authorization,content-type,x-vehicsim-project","Access-Control-Allow-Methods":"GET,POST,OPTIONS"}});
  requests.push({path:p,query:url.search,method:req.method(),project,body:req.postData()});
  if(p==="/auth/me")return reply(actor);
  if(p==="/vehicsim/context")return reply({project:{id:project,name:`Project ${project}`},workspace:{id:1,name:"FE-R4 fixture"},vehicle:{id:2,name:"Fixture car"},system:{id:1,name:"AEB",baseline:{id:7,label:"v7"}},versions:[{id:7,label:"v7",status:"BASELINE"}],families:[{id:42,name:"Legacy fixture",code:"CP"}],parameters:[],reviewer_can_decide:true,project_writable:true,reviewer_projects:[1,2].map(id=>({id,name:`Project ${id}`,workspace_name:"Fixture",can_decide:true}))});
    if (/^\/vehicsim\/analysis\/v3\/database\/(runs|collections)$/.test(p)) return reply({schema_version:"vehicsim.fa-db-input/v1",selection_kind:p.endsWith("collections")?"COLLECTION":"RUN",project_id:Number(route.request().headers()["x-vehicsim-project"]),items:[],limit:20,offset:0}); // Independent database source fixture.
  if(p==="/vehicsim/notifications")return reply({items:[],unread_count:0});
  if(p==="/vehicsim/regression")return reply({items:[],kpis:{total:0,passed:0,failed:0,running:0}});
  if(p==="/vehicsim/analysis/runs")return reply({total:1,page:1,page_size:10,counts:{COLLISION:1},items:[legacy.run],objective_groups:[],evaluation_version:"adr040-stored-aggregation/1"});
  if(p===`/vehicsim/analysis/runs/${legacy.run.run_id}`)return reply({run:legacy.run,detail:legacy.detail});
  if(/^\/vehicsim\/runs\/(2499|2500)\/playback$/.test(p)) {
   const runId=Number(p.split("/")[3]);
   return reply({...legacy.detail,run_id:runId,aeb_mode:runId===2499?"ON":"OFF",frames:legacy.frames,duration_s:0.5,related_runs:[]});
  }
  if(p==="/vehicsim/analysis/v3/explorer/scenarios") {
   const rows=project===1?[{scenario_id:42,code:"CP",name:"Họ kiểm thử",category:"CP_CROSSING",variant_count:2,analyzed_count:1,confirmed_count:0,suspected_count:1,no_failure_count:null,unknown_count:0}]:[];
   const q=url.searchParams.get("q")||"",items=rows.filter(row=>!q||["2499","1033",String(row.scenario_id),row.code,row.name].some(v=>v.toLocaleLowerCase("vi").includes(q.toLocaleLowerCase("vi"))));
   return reply({project_id:project,items,total:items.length,limit:20,offset:Number(url.searchParams.get("offset")||0),summary:explorerSummary??{scenario_count:items.length,variant_count:items.length*2,analyzed_count:items.length,confirmed_count:0,suspected_count:items.length,unknown_count:0}});
  }
  if(p==="/vehicsim/analysis/v3/explorer/scenarios/42/runs") {
   const member=c.execution.members.find(item=>item.run_key==="2499"),report=c.reports[member.report_id];
   const objectives=Object.fromEntries(Object.entries(report.report.objectives).map(([key,value])=>[key,{value:value.canonical_value.value,status:value.canonical_value.status,unit:value.canonical_value.unit,applicability:value.canonical_applicability}]));
   const rows=project===1?[{project_id:project,scenario_id:42,scenario_version_id:1033,version_no:3,run_id:2499,random_seed:49033,repetition:1,attempt:1,simulator_type:"CARLA",simulator_version:"carla-test",aeb_mode:"ON",status:"COMPLETED",report_id:member.report_id,execution_id:c.execution.id,analysis_status:"ANALYZED",classification:"SUSPECTED",physical_outcome:"COLLISION",failure_candidates:[{type:"INEFFECTIVE_BRAKING",status:"SUSPECTED"}],root_cause_hypotheses:[{type:"INEFFECTIVE_BRAKING_MECHANISM_INVESTIGATION",status:"SUSPECTED"}],objectives}]:[];
   if(rows.length && explorerSimulator==="CARLA") rows.push({...rows[0],run_id:2500,aeb_mode:"OFF",report_id:null,execution_id:null,analysis_status:"NOT_ANALYZED",classification:"NOT_APPLICABLE",failure_candidates:[],root_cause_hypotheses:[]});
   if(run2499Unanalyzed && rows.length) Object.assign(rows[0],{report_id:null,execution_id:null,analysis_status:"NOT_ANALYZED",classification:"NOT_ANALYZED"});
   if(explorerSimulator!=="CARLA") for(const row of rows) {row.simulator_type=explorerSimulator;row.report_id=null;row.execution_id=null;row.analysis_status="NOT_ANALYZED";row.classification="NOT_ANALYZED";}
   const q=url.searchParams.get("q")||"",mode=url.searchParams.get("aeb_mode"),state=url.searchParams.get("classification"),type=url.searchParams.get("failure_type"),cause=url.searchParams.get("root_cause"),hypStatus=url.searchParams.get("hypothesis_status");
   const items=rows.filter(row=>(!q||["2499","1033","42","CP","Họ kiểm thử"].some(v=>v.toLocaleLowerCase("vi").includes(q.toLocaleLowerCase("vi"))))&&(!mode||mode===row.aeb_mode)&&(!state||state===row.classification)&&(!type||row.failure_candidates.some(x=>x.type===type))&&(!(cause||hypStatus)||row.root_cause_hypotheses.some(x=>(!cause||x.type===cause)&&(!hypStatus||x.status===hypStatus))));
   return reply({project_id:project,items,total:items.length,limit:20,offset:Number(url.searchParams.get("offset")||0)});
  }
  if(p==="/vehicsim/analysis/v3/explorer/scenarios/42/variants") {const q=url.searchParams.get("q")||"",found=project===1&&["","CP","42","1034","4"].includes(q);return reply({project_id:project,items:found?[{scenario_id:42,scenario_version_id:1034,version_no:4,run_count:0}]:[],total:found?1:0,limit:20,offset:0});}
  const root="/vehicsim/analysis/v3";
  if(!p.startsWith(root))return reply({detail:"Outside fixture scope"},404);
  const tail=p.slice(root.length);
  if(tail==="/database/runs/2499" && req.method()==="GET") return reply({schema_version:"vehicsim.fa-db-input/v1",project_id:project,selection_kind:"RUN",selection_id:2499,can_analyze:true,source_sha256:"a".repeat(64),members:[],availability:"READY"});
  if(tail==="/database/runs/2499/executions" && req.method()==="POST") return reply(cases.standalone.execution,201);
  if(tail==="/sources") {
   if(req.method()==="POST")return reply(uploadCase.source,201);
   const offset=Number(url.searchParams.get("offset")||0);return reply({items:project===1&&offset===0?fixtures.map(([,f])=>f.source):[],offset,limit:20});
  }
  const f=fixtures.map(([,v])=>v).find(f=>tail.includes(f.source.id)||tail.includes(f.execution.id)||tail.includes(f.handoff.id)||Object.keys(f.reports).some(id=>tail.includes(id)));
  if(tail==="/executions"){const sourceId=url.searchParams.get("source_id"),found=fixtures.find(([,f])=>f.source.id===sourceId)?.[1];return reply({items:found?[found.execution]:[],limit:20,offset:0})}
  if(!f||project!==1)return reply({error:{code:"RESOURCE_NOT_FOUND"}},404);
  if(req.method()==="POST"&&tail.endsWith("/executions")) {
   assert.equal(req.postData(),null,"Default execution POST must have no body");
   if(nextStatus){const status=nextStatus;nextStatus=null;return reply({error:{code:"FIXTURE_BACKEND_BLOCKER",module:"FAILURE_ANALYSIS",retryable:status===429||status===503}},status)}
   if(hold){const pending=hold;hold=null;pending.seen();await pending.promise}
   return reply(f.execution,201);
  }
  if(tail===`/sources/${f.source.id}`)return reply(f.source);
  if(tail===`/sources/${f.source.id}/download`)return route.fulfill({contentType:"application/json",body:Buffer.from(f.sourceBase64,"base64")});
  if(tail===`/executions/${f.execution.id}`)return reply(f.execution);
  if(tail===`/executions/${f.execution.id}/reports`)return reply(f.reportsPage);
  if(tail===`/handoffs/${f.handoff.id}`)return reply(f.handoff);
  if(tail===`/handoffs/${f.handoff.id}/download`)return f.handoffBase64?route.fulfill({contentType:"application/json",body:Buffer.from(f.handoffBase64,"base64")}):reply({error:{code:"HANDOFF_NOT_GENERATED"}},409);
  const playbackReport=Object.keys(f.reports).find(id=>tail===`/reports/${id}/playback-link`);
  if(playbackReport) return reply({schema_version:"vehicsim.fa-playback-link/v1",project_id:project,report_id:playbackReport,execution_id:f.execution.id,run_id:2499,scenario_id:legacy.detail.scenario_id,variant_id:legacy.detail.variant_id,seed:legacy.detail.seed,aeb_mode:"ON",report_attempt:1,playback_attempt:linkMode==="wrong-attempt"?2:1,identity_status:linkMode==="unverified"?"UNVERIFIED":"VERIFIED_CURRENT_PRODUCER",projection_status:"VERIFIED_FRAMES_AND_EVENTS",event_frame_mapping:[{event:"detection",report_pointer:"/report/aeb_timeline/event_evidence/detection",frame_index:1,time_s:.25,status:"VERIFIED_EXACT_CORE_SAMPLE",clock_id:"core",scope:"OUTCOME_CORE_ONLY_NOT_RECORDER_OR_PHYSICAL_ONSET"}],reason_details:[]});
  const pairReport=Object.keys(f.reports).find(id=>tail===`/reports/${id}/on-off-comparison`);
  if(pairReport) {
   const selected=Number(f.execution.members.find(member=>member.report_id===pairReport)?.run_key);
   if(pairMode==="error") return reply({error:{code:"CAPACITY_REACHED"}},503);
   const base={schema_version:"vehicsim.fa-on-off-comparison/v1",project_id:project,report_id:pairReport,selected_run_id:selected,selected_mode:selected===2499?"ON":"OFF"};
   if(f!==c || ![2499,2511].includes(selected)) return reply({...base,status:"UNAVAILABLE"});
   return reply({...base,status:"MATCHED",pairing_status:"MATCHED_DECLARED_CONTEXT",project_id:pairMode==="wrong-project"?project+1:project,report_id:pairMode==="wrong-report"?"11111111-1111-4111-8111-111111111111":pairReport,selected_run_id:pairMode==="wrong-run"?1234:selected,on_run_id:pairMode==="wrong-mode"?2511:2499,off_run_id:pairMode==="wrong-mode"?2499:2511,rows:{outcome:{on:{value:true,status:"OBSERVED"},off:{value:true,status:"OBSERVED"}},impact_speed:{on:{value:6.084,status:"OBSERVED",unit:"m/s"},off:{value:13.999,status:"OBSERVED",unit:"m/s"}},brake_command:{on:{value:true,status:"OBSERVED"},off:{value:false,status:"NOT_APPLICABLE"}},stopping_distance:{on:{value:null,status:"UNKNOWN"},off:{value:null,status:"UNKNOWN"}},distance_to_contact:{on:{value:37,status:"DERIVED",unit:"m"},off:{value:39,status:"DERIVED",unit:"m"}}}});
  }
  const id=Object.keys(f.reports).find(id=>tail===`/reports/${id}`||tail===`/reports/${id}/download`);if(id)return route.fulfill({contentType:"application/json",body:Buffer.from(f.reportBytesBase64[id],"base64")});
  return reply({detail:"Unexpected fixture request"},404);
 });
 page=await ctx.newPage();page.setDefaultTimeout(15000);page.on("pageerror",e=>errors.push(e.message));
 const workspace=()=>page.getByRole("region",{name:"Phân tích dữ liệu",exact:true});
 const shot=async name=>{await page.screenshot({path:path.join(output,name+".png"),fullPage:true});screenshots.push(name+".png")};
 const openExecution=async f=>{await page.goto(base+`/analysis/failures?view=runs&scenario_id=42&q=kept&fa_execution=${f.execution.id}`);await page.getByRole("region",{name:"Kết quả các lượt chạy",exact:true}).waitFor()};
 const report=()=>page.getByRole("article",{name:"Kết quả phân tích",exact:true});
 // A completed single-run analysis opens its report without an intermediate
 // selection, while the handoff remains accessible for the next workflow.
 const standalone=cases.standalone;
 const beforeHandoffs=requests.filter(r=>r.path.includes("/handoffs/")).length;
 await page.goto(base+`/analysis/failures?view=dataset&scenario_id=42&fa_execution=${standalone.execution.id}`);
 await report().waitFor();
 assert.match(await report().innerText(),/2499/);
 assert.equal(await page.getByRole("region",{name:"Kết quả các lượt chạy",exact:true}).count(),0);
 assert.equal(await page.getByText("Kết quả đã lưu và chuẩn bị tập bàn giao",{exact:true}).isVisible(),false);
 await page.getByRole("region",{name:"Bước tiếp theo",exact:true}).waitFor();
 await page.getByRole("region",{name:"Bước tiếp theo",exact:true}).locator("a").first().waitFor();
 assert(requests.filter(r=>r.path.includes("/handoffs/")).length>beforeHandoffs);
 checks.push("single-run report opens directly and handoff remains accessible");
 run2499Unanalyzed=true;
 await page.goto(base+"/analysis/failures?fa_scenario=42");
 await page.getByRole("button",{name:/Biến thể 3 · ID 1033/}).click();
 await page.getByRole("row").filter({hasText:"Lượt 2499"}).getByRole("button",{name:"Phân tích",exact:true}).click();
 await report().waitFor();
 assert.match(await report().innerText(),/Lượt chạy 2499/);
 assert.equal(new URL(page.url()).searchParams.get("fa_report"),standalone.execution.members[0].report_id);
 assert.equal(requests.filter(r=>r.path.endsWith("/database/runs/2499/executions")&&r.method==="POST").length,1);
 run2499Unanalyzed=false;
 checks.push("one click analyzes the selected database run and opens its own report");
 for(const [analyzed,variants,visible] of [[0,2,true],[null,2,false],[1,2,false],[0,0,false]]) {
  explorerSummary={scenario_count:1,variant_count:variants,analyzed_count:analyzed,confirmed_count:null,suspected_count:0,unknown_count:0};
  await page.goto(base+"/analysis/failures");await page.getByRole("link",{name:/Họ kiểm thử · CP/}).waitFor();
  assert.equal(await page.locator("[data-fa-empty-note]").count(),visible?1:0,`empty note for analyzed=${analyzed}, variants=${variants}`);
  if(visible)assert.match(await page.locator("[data-fa-empty-note]").innerText(),/AEB bật khớp nguồn/);
 }
 explorerSummary=null;explorerSimulator="KINEMATIC";
 await page.goto(base+"/analysis/failures?scenario_id=42");
 await page.getByRole("heading",{name:"Biến thể và lượt chạy",exact:true}).waitFor();
 assert(requests.some(r=>r.path==="/vehicsim/analysis/v3/explorer/scenarios/42/runs"),"scenario_id entry point must load the selected family's runs");
 await page.getByRole("link",{name:"← Các họ kịch bản",exact:true}).click();
 await page.getByRole("heading",{name:"Họ kịch bản",exact:true}).waitFor();
 assert.equal(new URL(page.url()).searchParams.has("scenario_id"),false,"back must clear the entry-point family");
 await page.goto(base+"/analysis/failures");await page.getByRole("link",{name:/Họ kiểm thử · CP/}).click();
 await page.getByRole("button",{name:/Biến thể 3 · ID 1033/}).click();
 assert.equal(await page.getByRole("button",{name:"Phân tích",exact:true}).count(),0);
 await page.getByText("Nguồn này chưa hỗ trợ phân tích tại đây",{exact:true}).waitFor();
 await page.getByText("Tìm kiếm nâng cao",{exact:true}).click();
 const offRequest=page.waitForResponse(response=>response.url().includes("/explorer/scenarios/42/runs")&&new URL(response.url()).searchParams.get("aeb_mode")==="OFF");
 await page.getByLabel("Chế độ AEB").selectOption("OFF");await offRequest;
 await page.getByText("Không có kết quả phù hợp. Hãy thử điều chỉnh tìm kiếm hoặc bộ lọc.",{exact:true}).waitFor();
 explorerSimulator="CARLA";
 checks.push("empty-summary distinguishes zero from null; kinematic runs do not expose CARLA analysis and AEB filter reaches server");
 await page.goto(base+"/analysis/failures");
 await page.getByRole("heading",{name:"Họ kịch bản",exact:true}).waitFor();
 await page.getByText("Chọn lượt chạy để xem kết quả đã lưu. Mở các công cụ bổ sung khi cần điều tra hoặc bàn giao.",{exact:true}).waitFor();
 await page.getByRole("link",{name:/Họ kiểm thử · CP/}).waitFor();await shot("scenario-overview");
 await page.getByRole("searchbox",{name:"Tìm kiếm",exact:true}).fill("2499");
 await page.waitForURL(url=>url.searchParams.get("fa_q")==="2499");
 await page.getByRole("link",{name:/Họ kiểm thử · CP/}).click();
 await page.getByRole("button",{name:/Biến thể 3 · ID 1033/}).click();
 assert.match(await page.getByRole("region",{name:"Bảng biến thể và lượt chạy"}).innerText(),/Phanh nhưng không đủ hiệu quả/);
 await shot("scenario-runs");
 assert.equal(await page.getByText("Biến thể chưa có lượt chạy",{exact:true}).isVisible(),false);
 assert.equal(requests.filter(r=>r.path.includes("/explorer/scenarios/42/variants")).length,0);
 await page.getByText("Tìm kiếm nâng cao",{exact:true}).click();
 await page.getByLabel("Đánh giá AEB").selectOption("SUSPECTED");
 await page.waitForURL(url=>url.searchParams.get("fa_class")==="SUSPECTED");
 const weatherRequest=page.waitForResponse(response=>response.url().includes("/explorer/scenarios/42/runs")&&new URL(response.url()).searchParams.get("weather")==="RAIN").catch(()=>null);
 await page.getByRole("region",{name:"Khám phá họ kịch bản"}).locator("label").filter({hasText:"Thời tiết"}).locator("select").selectOption("RAIN");
 assert(await weatherRequest,"Weather filter must reach the server: "+JSON.stringify(requests.slice(-5)));
 // Follow the action in the row, then return to the same family and filters.
 const filteredUrl=page.url();
 const row2499=page.getByRole("row").filter({hasText:"Lượt 2499"});
 const replay2499=row2499.getByRole("link",{name:"Xem phát lại lượt 2499",exact:true});
 const primaryColor=await page.evaluate(()=>{
  const probe=document.createElement("span");probe.style.color="var(--color-vehicsim-primary)";document.body.append(probe);
  const color=getComputedStyle(probe).color;probe.remove();return color;
 });
 const style=locator=>locator.evaluate(element=>{const s=getComputedStyle(element);return {background:s.backgroundColor,color:s.color,border:s.borderTopWidth,borderStyle:s.borderTopStyle}});
 const playbackStyle=await style(replay2499), secondaryStyle=await style(row2499.getByRole("button",{name:"Xem phân tích",exact:true}));
 assert.equal(playbackStyle.background,primaryColor,"Playback navigation is the dark-green primary action");
 assert.equal(playbackStyle.color,"rgb(255, 255, 255)");
 assert.notEqual(secondaryStyle.background,primaryColor,"Reviewing an existing analysis is secondary");
 assert.equal(secondaryStyle.borderStyle,"solid");assert(parseFloat(secondaryStyle.border)>0);
 const table=page.getByRole("region",{name:"Bảng biến thể và lượt chạy"});
 for(const width of [1440,769,375]) {
  await page.setViewportSize({width,height:900});
  assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),`No page overflow at width ${width}`);
  for(const scroll of ["start","end"]) {
   await table.evaluate((el,edge)=>{el.scrollLeft=edge==="start"?0:el.scrollWidth},scroll);
   const tableBounds=await table.boundingBox();
   for(const action of [row2499.getByRole("button",{name:"Xem phân tích",exact:true}),replay2499]) {
    const buttonBounds=await action.boundingBox();
    assert(buttonBounds && tableBounds && buttonBounds.x>=tableBounds.x-1 && buttonBounds.x+buttonBounds.width<=tableBounds.x+tableBounds.width+1,`Both actions must remain visible at width ${width}, scroll ${scroll}`);
   }
  }
  await table.evaluate(el=>{el.scrollLeft=0});
  await shot(`scenario-actions-${width}`);
 }
 await page.setViewportSize({width:1440,height:1000});
 const firstReplay=new URL(await replay2499.getAttribute("href"),base);
 assert.equal(firstReplay.pathname,"/analysis/failures/2499/playback");
 const returned=new URL(firstReplay.searchParams.get("returnTo"),base);
 const filtered=new URL(filteredUrl);
 assert.equal(returned.pathname,filtered.pathname);
 for(const [key,value] of filtered.searchParams) assert.equal(returned.searchParams.get(key),value);
 assert.equal(returned.searchParams.get("fa_open_variant"),"1033");
 await replay2499.click();
 await page.getByRole("region",{name:"Điều khiển playback",exact:true}).waitFor();
 assert(requests.some(r=>r.path==="/vehicsim/runs/2499/playback"),"Playback must load the selected run");
 await page.getByRole("link",{name:"← Về danh sách đang xem",exact:true}).click();
 await page.waitForURL(url=>url.pathname==="/analysis/failures"&&url.searchParams.get("fa_open_variant")==="1033");
 assert.equal(new URL(page.url()).searchParams.get("fa_scenario"),"42");
 assert.equal(new URL(page.url()).searchParams.get("fa_q"),"2499");
 assert.equal(new URL(page.url()).searchParams.get("fa_class"),"SUSPECTED");
 assert.equal(new URL(page.url()).searchParams.get("fa_weather"),"RAIN");
 await page.getByRole("row").filter({hasText:"Lượt 2499"}).waitFor();
 assert.equal(await page.getByRole("button",{name:/Biến thể 3 · ID 1033/}).getAttribute("aria-expanded"),"true");
 // Remove the classification filter to expose the second run and verify row identity.
 await page.getByText("Tìm kiếm nâng cao",{exact:true}).click();
 await page.getByLabel("Đánh giá AEB").selectOption("");
 await page.waitForURL(url=>!url.searchParams.has("fa_class"));
 const row2500=page.getByRole("row").filter({hasText:"Lượt 2500"});
 const replay2500=row2500.getByRole("link",{name:"Xem phát lại lượt 2500",exact:true});
 const analyze2500=row2500.getByRole("button",{name:"Phân tích",exact:true});
 assert.equal(await analyze2500.isEnabled(),true);
 for(const action of [analyze2500,replay2500]) {const appearance=await style(action);assert.equal(appearance.background,primaryColor);assert.equal(appearance.color,"rgb(255, 255, 255)");}
 checks.push("primary analysis and replay use dark green, secondary review is outlined, and navigation remains a link");
 assert.equal(new URL(await replay2500.getAttribute("href"),base).pathname,"/analysis/failures/2500/playback");
 await replay2500.click();
 await page.getByRole("region",{name:"Điều khiển playback",exact:true}).waitFor();
 assert(requests.some(r=>r.path==="/vehicsim/runs/2500/playback"),"Each row must load its own run");
 await page.getByRole("link",{name:"← Về danh sách đang xem",exact:true}).click();
 await page.getByRole("row").filter({hasText:"Lượt 2499"}).waitFor();
 assert.equal(await page.getByRole("button",{name:/Biến thể 3 · ID 1033/}).getAttribute("aria-expanded"),"true");
 await page.getByText("Tìm kiếm nâng cao",{exact:true}).click();
 await page.getByLabel("Đánh giá AEB").selectOption("SUSPECTED");
 await page.waitForURL(url=>url.searchParams.get("fa_class")==="SUSPECTED");
 checks.push("each scenario row opens the correct replay and returns to the selected family, search and filters");
 await page.getByRole("button",{name:"Xem phân tích",exact:true}).click();await report().waitFor();await shot("diagnostic-detail");
 await page.getByRole("button",{name:"← Chọn kết quả khác",exact:true}).click();
 assert.equal(new URL(page.url()).searchParams.get("fa_q"),"2499");
 assert.equal(new URL(page.url()).searchParams.get("fa_class"),"SUSPECTED");
 assert.equal(new URL(page.url()).searchParams.get("fa_weather"),"RAIN");
 checks.push("scenario explorer uses server search, filters and returns to the preserved scope");
 await openExecution(c);assert.equal(new URL(page.url()).searchParams.get("fa_execution"),c.execution.id);
 assert.equal(await page.getByRole("button",{name:/^Xem kết quả /}).count(),2);
 await page.getByRole("button",{name:"Xem kết quả 2499",exact:true}).click();await report().waitFor();
 assert.match(await report().innerText(),/Nghi ngờ|Cần kiểm tra/);assert.match(await report().innerText(),/nguyên nhân/i);
 assert.equal(await report().getByText("Công thức và bằng chứng kỹ thuật",{exact:true}).count(),0);
 assert.equal(await report().getByText("Dữ liệu cần bổ sung và ảnh hưởng",{exact:true}).count(),0);
 assert.equal(await report().getByText("Tham số AEB cần điều tra",{exact:true}).count(),0);
 assert.equal(await report().getByText("Xem vị trí bằng chứng trong báo cáo",{exact:true}).count(),0);
 const predictionTable=report().getByRole("region",{name:"So sánh dự đoán và kết quả mô phỏng",exact:true});
 await predictionTable.waitFor();assert.equal(await predictionTable.locator("tbody tr").count(),4);
 if(process.env.FA_PHASE05_REPORTS){assert.match(await predictionTable.innerText(),/Khoảng dự đoán va chạm: 5 s/);assert.match(await predictionTable.innerText(),/chưa tính sai số/)}
 const pairedTable=report().getByRole("region",{name:"So sánh AEB bật và tắt",exact:true});
 await pairedTable.waitFor();assert.match(await pairedTable.innerText(),/13,999 m\/s/);assert.match(await pairedTable.innerText(),/37 m/);
 assert.match(await pairedTable.innerText(),/Quãng đường dừng/);assert.match(await pairedTable.innerText(),/Không áp dụng/);
 checks.push("four prediction rows and matched ON/OFF evidence including travel distance (HTTP fixture only)");
 const comparisonUrl=page.url();
 await report().getByRole("region",{name:"Ba chỉ số chính",exact:true}).waitFor();
 await shot("comparison-detail");
 await page.getByRole("link",{name:"Xem phát lại lượt 2499",exact:true}).click();
 const mapped=page.getByRole("button",{name:/Hệ thống phát hiện mục tiêu · Xem thời điểm này/});await mapped.waitFor();
 await mapped.click();await page.waitForURL(url=>Number(url.searchParams.get("t"))===.25);
 assert(requests.filter(r=>r.path.endsWith("/playback-link")).length>=2,"verified jump rechecks the link");
 await page.getByRole("link",{name:"Về kết quả phân tích",exact:true}).click();await report().waitFor();
 linkMode="wrong-attempt";await page.getByRole("link",{name:"Xem phát lại lượt 2499",exact:true}).click();
 await page.getByText(/Chưa thể chuyển trực tiếp từ sự kiện trong báo cáo đến khung hình/).waitFor();assert.equal(await mapped.count(),0);
 await page.getByRole("link",{name:"Về kết quả phân tích",exact:true}).click();await report().waitFor();linkMode="verified";
 checks.push("report/playback navigation and exact mapping recheck; mismatched attempt cannot jump (HTTP fixture only)");
 const deep=page.url();await page.reload();await report().waitFor();assert.equal(page.url(),deep);
 await page.getByRole("button",{name:"Xem kết quả 2511",exact:true}).click();await report().getByText(/Lượt chạy 2511/).waitFor();assert.match(await report().innerText(),/AEB tắt/);
 checks.push("saved source, collection execution, selected report and OFF reference remain available after reload");
 await page.getByRole("region",{name:"Bước tiếp theo",exact:true}).waitFor();
 for(const name of ["partial","blocked"]){await openExecution(cases[name]);await page.getByText("Chưa thể phân tích",{exact:true}).first().waitFor();assert.match(await workspace().innerText(),/chưa thể phân tích/)}
 checks.push("partial and blocked executions remain visible and cannot be silently promoted");
 // Hidden source/history tools must not mount or issue background requests.
 await page.goto(base+"/analysis/failures?view=runs&scenario_id=42&q=kept");
 await page.getByRole("region",{name:"Khám phá họ kịch bản"}).waitFor();
 assert.equal(await page.getByText("Phân tích theo nguồn kết quả",{exact:true}).count(),0);
 assert.equal(await page.getByText("Kết quả phân tích trước đây",{exact:true}).count(),0);
 assert.equal(requests.filter(r=>r.path==="/vehicsim/analysis/v3/sources" || /^\/vehicsim\/analysis\/v3\/database\/(runs|collections)$/.test(r.path)).length,0);
 checks.push("hidden source and history tools are not mounted and make no background source requests");
 await openExecution(c);await page.getByRole("button",{name:"Xem kết quả 2499",exact:true}).click();await report().waitFor();
 for(const width of [320,375,768,1440]){await page.setViewportSize({width,height:900});assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),"overflow "+width)}
 assert.deepEqual(errors,[]);await shot("current-report");
 await page.goto(base+"/analysis/failures?fa_scenario=42");await page.getByText("Tìm kiếm nâng cao",{exact:true}).click();
 await page.getByLabel("Nguyên nhân nghi ngờ").selectOption("INEFFECTIVE_BRAKING_MECHANISM_INVESTIGATION");
 const hypothesisRequest=page.waitForResponse(response=>response.url().includes("/explorer/scenarios/42/runs")&&new URL(response.url()).searchParams.get("hypothesis_status")==="SUSPECTED");
 await page.getByLabel("Trạng thái giả thuyết").selectOption("SUSPECTED");
 await page.waitForURL(url=>url.searchParams.get("fa_hyp_status")==="SUSPECTED");
 await hypothesisRequest;
 assert(requests.some(r=>r.path.endsWith("/explorer/scenarios/42/runs")&&r.query.includes("root_cause=INEFFECTIVE_BRAKING_MECHANISM_INVESTIGATION")&&r.query.includes("hypothesis_status=SUSPECTED")));
 await page.getByRole("button",{name:"Xóa bộ lọc",exact:true}).click();await page.waitForURL(url=>!url.searchParams.has("fa_hyp_status")&&!url.searchParams.has("fa_cause"));
 checks.push("hypothesis type and status reach the server together; clear filters removes both");
 for(const invalid of ["wrong-project","wrong-report","wrong-run","wrong-mode","error"]) {
  pairMode=invalid;
  const response=page.waitForResponse(r=>r.url().includes("/on-off-comparison"));
  await page.goto(comparisonUrl);await report().waitFor();await response;
  await page.waitForTimeout(100);
  assert.equal(await pairedTable.count(),0,`${invalid} must never show paired values`);
 }
 checks.push("mismatched project, report, run or AEB mode and failed request cannot show stale pair");
 await fs.writeFile(path.join(output,"result.json"),JSON.stringify({status:"PASS",kind:"BROWSER_FIXTURE_ONLY",checks,screenshots,errors,liveBackendVerified:false,carlaRuntimeVerified:false},null,2));console.log("PASS V3 current browser flow; BROWSER_FIXTURE_ONLY");
} catch(error) {await page?.screenshot({path:path.join(output,"failure.png"),fullPage:true}).catch(()=>{});await fs.writeFile(path.join(output,"failure.json"),JSON.stringify({error:String(error),requests,errors,text:await page?.locator("body").innerText().catch(()=>"")},null,2));throw error;} finally {release?.();await browser.close()}
