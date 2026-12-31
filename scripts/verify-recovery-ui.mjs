import fs from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import assert from 'node:assert/strict';
import {setTimeout as delay} from 'node:timers/promises';
const base=process.argv[2]||'http://127.0.0.1:18082',debug=process.argv[3]||'http://127.0.0.1:19224';
for(const value of [base,debug]) assert.ok(['127.0.0.1','localhost'].includes(new URL(value).hostname),'Local test instance only');
const output=process.argv[4]?path.resolve(process.argv[4]):fileURLToPath(new URL('../output/a1-a6-verification/',import.meta.url));await fs.mkdir(output,{recursive:true});
const tabs=await(await fetch(debug+'/json/list')).json();
const socket=new WebSocket(tabs.find(t=>t.type==='page').webSocketDebuggerUrl);
await new Promise(resolve=>socket.addEventListener('open',resolve,{once:true}));
let seq=0;const pending=new Map(),checks=[],errors=[];
socket.addEventListener('message',event=>{
  const message=JSON.parse(event.data);
  if(message.method==='Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.text);
  if(!message.id)return;const result=pending.get(message.id);pending.delete(message.id);
  if(message.error)result.reject(new Error(message.error.message));else result.resolve(message.result);
});
function send(method,params={}) { return new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});socket.send(JSON.stringify({id,method,params}));}); }
async function evaluate(expression) { const value=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(value.exceptionDetails)throw new Error('Browser evaluation failed');return value.result.value; }
async function until(expression) { for(let n=0;n<100;n++){if(await evaluate(expression))return;await delay(100);}throw new Error('Browser condition timed out'); }
async function navigate(route) { await send('Page.navigate',{url:base+route});await until('location.href==='+JSON.stringify(base+route)+' && document.readyState==="complete"');await evaluate('document.fonts.ready.then(()=>true)'); }
async function fill(values) { await evaluate('Object.entries('+JSON.stringify(values)+').forEach(([name,value])=>{document.querySelector("[name="+name+"]").value=value;})'); }
function check(name,value) {assert.ok(value,name);checks.push(name);}
async function screenshot(name) {
  // Recovery credentials never enter saved screenshots.
  await evaluate('document.querySelectorAll(".recovery-code").forEach(e=>e.textContent="恢复码已隐藏（截图不包含凭据）");document.querySelectorAll("input[type=password]").forEach(e=>e.value="")');
  const value=await send('Page.captureScreenshot',{format:'png',captureBeyondViewport:true});await fs.writeFile(path.join(output,name+'.png'),Buffer.from(value.data,'base64'));
}
const account='ui_recover_'+Date.now().toString(36),password='Campus_'+crypto.randomUUID(),next=password+'_New';
try {
  await send('Page.enable');await send('Runtime.enable');await send('Network.clearBrowserCookies');
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:1000,deviceScaleFactor:1,mobile:false});
  await navigate('/login');check('login links to recovery',await evaluate(`document.querySelector('a[href="/forgot-password"]')!==null`));
  await navigate('/register');await fill({account,nickname:'恢复码同学',password,confirmPassword:password});
  await evaluate('document.querySelector(".account-form").requestSubmit()');await until('location.pathname==="/login" && document.readyState==="complete" && document.querySelector(".recovery-code")!==null');
  const firstCode=await evaluate('document.querySelector(".recovery-code").textContent');check('registration shows recovery code once',/^[A-Za-z0-9_-]{43}$/.test(firstCode));
  await screenshot('registration-code-desktop');
  await navigate('/login');check('login refresh hides code',await evaluate('document.querySelector(".recovery-code")===null'));
  await fill({account,password});await evaluate('document.querySelector(".account-form").requestSubmit()');await until('location.pathname==="/user/center" && document.readyState==="complete"');
  check('center has account security entry',await evaluate(`document.querySelector('a[href="/user/security"]')!==null`));
  for(const route of ['/user/products','/user/orders','/user/reviews']) {
    await navigate(route);check(route+' remains an honest unavailable module',await evaluate('document.body.textContent.includes("该模块正在接入")'));
  }
  await navigate('/product/detail/1');
  check('purchase is visibly unavailable without real order service',await evaluate('document.body.textContent.includes("购买功能暂未开放") && !document.querySelector("form[action*=purchase]")'));
  const purchase=await evaluate(`fetch('/product/1/purchase',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','Accept':'application/json'},body:new URLSearchParams({_csrf:document.querySelector('meta[name=csrf-token]').content})}).then(async r=>({status:r.status,body:await r.json()}))`);
  check('direct purchase honestly returns module unavailable',purchase.status===503 && purchase.body.code===50301);
  const csrfStatus=await evaluate(`fetch('/product/1/purchase',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','Accept':'application/json'},body:''}).then(r=>r.status)`);
  check('native session purchase still requires CSRF',csrfStatus===403);
  const injectionStatus=await evaluate(`fetch('/product/1/purchase',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','Accept':'application/json'},body:new URLSearchParams({_csrf:document.querySelector('meta[name=csrf-token]').content,buyerId:'123'})}).then(r=>r.status)`);
  check('native session cannot inject a buyer',injectionStatus===400);
  await screenshot('purchase-unavailable-desktop');
  await navigate('/user/security');await fill({password});await evaluate('document.querySelector(".account-form").requestSubmit()');
  await until('document.querySelector(".recovery-code")!==null && document.readyState==="complete"');
  const code=await evaluate('document.querySelector(".recovery-code").textContent');check('native security form rotates recovery code',code!==firstCode && /^[A-Za-z0-9_-]{43}$/.test(code));
  check('full recovery code fits desktop',await evaluate('document.documentElement.scrollWidth<=innerWidth'));
  await screenshot('account-security-desktop');
  await navigate('/forgot-password');await screenshot('forgot-password-desktop');
  for(const width of [390,320]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height:844,deviceScaleFactor:1,mobile:true});
    for(const route of ['/forgot-password','/user/security','/product/1/report','/announcement/list','/product/detail/1','/user/orders']) {
      await navigate(route);check(width+'px '+route+' fits viewport',await evaluate('document.documentElement.scrollWidth<=innerWidth'));
      if(width===390)await screenshot({'/forgot-password':'forgot-password-mobile','/user/security':'security-mobile','/product/1/report':'report-entry-mobile','/announcement/list':'announcements-mobile','/product/detail/1':'purchase-unavailable-mobile','/user/orders':'member-orders-mobile'}[route]);
    }
  }
  await navigate('/forgot-password');await fill({account,recoveryCode:code,password:next,confirmPassword:next});
  await evaluate('document.querySelector(".account-form").requestSubmit()');await until('location.pathname==="/login" && document.readyState==="complete"');
  check('native recovery succeeds and asks for login',await evaluate('document.body.textContent.includes("密码已重置")'));
  await fill({account,password:next});await evaluate('document.querySelector(".account-form").requestSubmit()');await until('location.pathname==="/user/center" && document.readyState==="complete"');
  check('native login accepts new password',await evaluate('document.body.textContent.includes("恢复码同学")'));
  check('no browser JavaScript exceptions',errors.length===0);
  const report={checkedAt:new Date().toISOString(),passed:checks.length,checks,errors,result:'PASS'};
  await fs.writeFile(path.join(output,'browser.json'),JSON.stringify(report,null,2));process.stdout.write(JSON.stringify(report));
} finally {socket.close();}
