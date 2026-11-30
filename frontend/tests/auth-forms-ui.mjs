import assert from "node:assert/strict";
import { chromium } from "playwright";

// All API calls are intercepted; this test never contacts or changes a backend.
const base = process.env.AUTH_TEST_URL || "http://127.0.0.1:3219";
const url = new URL(base);
if (url.hostname !== "127.0.0.1" || url.port !== "3219") throw new Error("Use the isolated local test server on port 3219");
const browser = await chromium.launch({headless:true, executablePath: process.env.BROWSER_EXECUTABLE || "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"});
const session = {access_token:"fixture-only", token_type:"bearer", expires_in:3600, user:{id:1,email:"demo@example.invalid",full_name:"Nguyễn Văn An",role:"EXPERIENCER"}};
/** Nút con mắt hiện / ẩn mật khẩu nằm gọn trong ô mật khẩu, sát cạnh phải (như Facebook). */
const assertEyeInside = async (page, fieldSelector) => {
 const eye = await page.getByRole("button",{name:"Hiện mật khẩu"}).boundingBox(), field = await page.locator(fieldSelector).boundingBox();
 assert(eye && field && eye.x >= field.x && eye.x + eye.width <= field.x + field.width + 1 && eye.y >= field.y - 1 && eye.y + eye.height <= field.y + field.height + 1
  && eye.x + eye.width > field.x + field.width / 2, "Nút hiện mật khẩu phải nằm trong ô mật khẩu, ở nửa bên phải");
};
const assertNavigation = async locator => {
 // Link nhận ra được nhờ gạch chân (link giữa câu), mũi tên, hoặc màu link khác màu chữ xung quanh.
 const view = await locator.evaluate(element => ({ decoration: getComputedStyle(element).textDecorationLine, text: element.textContent || "",
  colored: !!element.parentElement && getComputedStyle(element).color !== getComputedStyle(element.parentElement).color }));
 assert(view.decoration.includes("underline") || /[←→↗›]/.test(view.text) || view.colored, "Liên kết phải có dấu hiệu điều hướng");
};
try {
 for (const width of [320, 1440]) {
  for (const mode of ["one_step", "otp"]) {
   const context = await browser.newContext({viewport:{width,height:900}});
   const requests = [];
   let loginFails = true, emailTaken = true, invalidOtp = true;
   await context.route("**/api/v1/**", async route => {
    const req=route.request(), path=new URL(req.url()).pathname;
    requests.push({path, body:req.postDataJSON()});
    let body = {};
    if (path.endsWith("/auth/login") && loginFails) { loginFails = false; return route.fulfill({status:401,contentType:"application/json",headers:{"access-control-allow-origin":"*"},body:JSON.stringify({detail:"Email hoặc mật khẩu không đúng"})}); }
    if (path.endsWith("/auth/login") && !req.postDataJSON()?.mfa_code) return route.fulfill({status:401,contentType:"application/json",headers:{"access-control-allow-origin":"*"},body:JSON.stringify({code:"MFA_REQUIRED",detail:"Cần mã xác thực hoặc mã khôi phục hợp lệ."})});
    if (path.endsWith("/auth/register/mode")) body={mode};
    else if (path.endsWith("/auth/register/request")) body={message_vi:"Mã đã gửi"};
    else if (path.endsWith("/auth/register") || path.endsWith("/auth/register/verify") || path.endsWith("/auth/login")) body=session;
    else if (path.endsWith("/auth/me")) body=session.user;
    else body=[];
    await route.fulfill({status:200, contentType:"application/json", headers:{"access-control-allow-origin":"*"}, body:JSON.stringify(body)});
   });
   const page=await context.newPage();
   await page.goto(base+"/login");
   await assertNavigation(page.getByRole("link",{name:"Quên mật khẩu?",exact:true}));
   await assertEyeInside(page,"#login-password");
   await page.getByRole("button",{name:"Đăng nhập",exact:true}).click();
   assert(await page.locator("#login-email-error").isVisible());
   assert(await page.locator("#login-password-error").isVisible());
   await page.locator("#login-email").fill("demo@example.invalid");
   await page.locator("#login-password").fill("password123");
   await page.getByRole("button",{name:"Hiện mật khẩu"}).click();
   assert.equal(await page.locator("#login-password").getAttribute("type"),"text");
   assert.equal(await page.getByRole("button",{name:"Ẩn mật khẩu"}).getAttribute("aria-pressed"),"true");
   await page.getByRole("button",{name:"Đăng nhập",exact:true}).click();
   await page.getByRole("alert").filter({hasText:"Email hoặc mật khẩu không đúng"}).waitFor();
   await page.getByRole("button",{name:"Đăng nhập",exact:true}).click();
   await page.locator("dialog #login-mfa").fill("123456");
   await page.getByRole("button",{name:"Xác nhận và đăng nhập"}).click();
   await page.waitForURL(u => u.pathname !== "/login");
   assert.equal(requests.find(r=>r.path.endsWith("/auth/login")).body.email,"demo@example.invalid");
   assert.equal(requests.filter(r=>r.path.endsWith("/auth/login")).at(-1).body.mfa_code,"123456");
   await context.close();
   const reg = await browser.newContext({viewport:{width,height:900}});
   await reg.route("**/api/v1/**", async route => {
    const req=route.request(), path=new URL(req.url()).pathname;
    requests.push({path, body:req.postDataJSON()});
    if (path.endsWith("/auth/register/request") && emailTaken) { emailTaken=false; return route.fulfill({status:409,contentType:"application/json",headers:{"access-control-allow-origin":"*"},body:JSON.stringify({detail:"Email này đã có tài khoản."})}); }
    if (path.endsWith("/auth/register/verify") && invalidOtp) { invalidOtp=false; return route.fulfill({status:400,contentType:"application/json",headers:{"access-control-allow-origin":"*"},body:JSON.stringify({detail:"Mã xác minh không đúng hoặc đã hết hạn. Vui lòng yêu cầu mã mới."})}); }
    const body=path.endsWith("/auth/register/mode")?{mode}:path.endsWith("/auth/register/request")?{message_vi:"Mã đã gửi"}:path.endsWith("/auth/register")||path.endsWith("/auth/register/verify")?session:[];
    await route.fulfill({status:200,contentType:"application/json",headers:{"access-control-allow-origin":"*"},body:JSON.stringify(body)});
   });
   const p=await reg.newPage(); await p.goto(base+"/register");
   if(mode==="otp") {
    await p.getByRole("button",{name:"Gửi mã xác minh"}).click();
    assert(await p.locator("#register-email-error").isVisible());
    await p.locator("#register-email").fill("demo@example.invalid");
    await p.getByRole("button",{name:"Gửi mã xác minh"}).click();
    assert.match(await p.locator("#register-email-error").innerText(),/đã có tài khoản/);
    await p.getByRole("button",{name:"Gửi mã xác minh"}).click();
    await p.locator("#otp-code").fill("123456");
   } else {
    await p.getByRole("button",{name:"Tạo tài khoản",exact:true}).click();
    assert(await p.locator("#register-name-error").isVisible());
    assert(await p.locator("#register-email-error").isVisible());
    assert(await p.locator("#register-password-error").isVisible());
    await p.locator("#register-email").fill("demo@example.invalid");
   }
   await p.locator("#register-name").fill("Nguyễn Văn An");
   await p.locator("#register-password").fill("é".repeat(40));
   await p.getByRole("button",{name:"Tạo tài khoản",exact:true}).click();
   assert.match(await p.locator("#register-password-error").innerText(),/72 byte/);
   await p.locator("#register-password").fill("password123");
   await assertEyeInside(p,"#register-password");
   await p.getByRole("button",{name:"Hiện mật khẩu"}).click();
   assert.equal(await p.locator("#register-password").getAttribute("type"),"text");
   assert.equal(await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true, `overflow ${width} ${mode}`);
   await p.getByRole("button",{name:"Tạo tài khoản",exact:true}).click();
   if(mode==="otp") {
    assert.match(await p.locator("#otp-code-error").innerText(),/không đúng/);
    await p.locator("#otp-code").fill("654321");
    await p.getByRole("button",{name:"Tạo tài khoản",exact:true}).click();
   }
   await p.waitForURL(u => u.pathname !== "/register");
   const sent=requests.find(r=>r.path.endsWith(mode==="otp"?"/auth/register/verify":"/auth/register"));
   assert(sent);
   if(mode==="otp") assert.equal(sent.body.full_name,"Nguyễn Văn An");
   else assert.deepEqual([sent.body.lastName,sent.body.middleName,sent.body.firstName],["Nguyễn","Văn","An"]);
   await reg.close(); console.log(`PASS auth ${mode} ${width}px`);
  }
 }
} finally { await browser.close(); }
