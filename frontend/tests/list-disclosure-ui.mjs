import assert from "node:assert/strict";
import { chromium } from "playwright";
const browser = await chromium.launch({headless:true,executablePath:process.env.BROWSER_EXECUTABLE||"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"});
const user={id:1,email:"fixture@example.invalid",full_name:"Fixture User",role:"ENGINEER"};
try { for(const width of [320,1440]) {
 const context=await browser.newContext({viewport:{width,height:900}});
 await context.route("**/api/v1/**",async route=>{
  const req=route.request(),p=new URL(req.url()).pathname.replace("/api/v1","");
  const reply=body=>route.fulfill({status:200,contentType:"application/json",headers:{"Access-Control-Allow-Origin":"*"},body:JSON.stringify(body)});
  if(req.method()==="OPTIONS") return route.fulfill({status:204,headers:{"Access-Control-Allow-Origin":"*","Access-Control-Allow-Headers":"authorization,content-type","Access-Control-Allow-Methods":"GET,POST,OPTIONS"}});
  if(p==="/auth/login") return reply({access_token:"fixture",token_type:"bearer",expires_in:3600,user});
  if(req.method()!=="GET") return route.abort();
  if(p==="/auth/me") return reply(user);
  if(p==="/vehicsim/context") return reply({project:{id:1,name:"Fixture"},workspace:{id:1,name:"Fixture"},vehicle:{id:2,name:"Fixture"},system:{id:1,name:"AEB",baseline:{id:7,label:"v7"}},versions:[],families:[],parameters:[],reviewer_projects:[],project_writable:true});
  if(p==="/vehicsim/aeb/versions") return reply([{id:7,label:"v7",status:"BASELINE",parameters:{}},{id:8,label:"v8",status:"CANDIDATE",source:"MANUAL",parameters:{},created_at:"2026-01-01"}]);
  if(p==="/vehicsim/regression") return reply({kpis:{total:1,passed:1,failed:0,running:0,running_progress:null,since:null},items:[{id:5,code:"TEST-5",name:"Fixture",baseline:"v7",candidate:"v8",status:"PASSED",scenarios:1,progress:{done:1,total:1},fixed:0,regressed:0,created_by:"Fixture",created_at:"2026-01-01"}]});
  if(p==="/vehicsim/notifications") return reply({items:[],unread_count:0});
  return reply([]);
 });
 const page=await context.newPage(); await page.goto("http://127.0.0.1:3219/login");
 await page.getByLabel("Email",{exact:true}).fill(user.email); await page.getByLabel("Mật khẩu",{exact:true}).fill("fixture-password"); await page.getByRole("button",{name:"Đăng nhập",exact:true}).click(); await page.waitForURL(u=>u.pathname!=="/login");
 await page.goto("http://127.0.0.1:3219/aeb/candidates"); await page.getByText("AEB v8").filter({visible:true}).waitFor();
 await page.getByText("Xem 4 tham số").filter({visible:true}).click(); assert.equal(await page.locator("details[open] dl dt").count(),4);
 if(process.env.LIST_UI_SHOTS) await page.screenshot({path:`${process.env.LIST_UI_SHOTS}/candidates-${width}.png`});
 assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
 await page.goto("http://127.0.0.1:3219/validation/regression"); await page.getByText("TEST-5").filter({visible:true}).waitFor();
 await page.getByText("Bộ lọc khác",{exact:true}).click(); await page.getByText("Người tạo",{exact:false}).first().waitFor();
 if(process.env.LIST_UI_SHOTS) await page.screenshot({path:`${process.env.LIST_UI_SHOTS}/regression-${width}.png`});
 assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
 await context.close(); console.log(`PASS list fixtures ${width}px`);
} } finally { await browser.close(); }
