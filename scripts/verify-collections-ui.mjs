import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';
import { setTimeout as delay } from 'node:timers/promises';

// Run against a disposable preview instance and a headless Chromium debugging port.
const base = process.argv[2] || 'http://127.0.0.1:8080';
const debug = process.argv[3] || 'http://127.0.0.1:19223';
const output = fileURLToPath(new URL('../output/collections-preview/', import.meta.url));
await fs.mkdir(output, { recursive: true });
const tabs = await (await fetch(debug + '/json/list')).json();
const socket = new WebSocket(tabs.find(tab => tab.type === 'page').webSocketDebuggerUrl);
await new Promise(resolve => socket.addEventListener('open', resolve, {once:true}));
let sequence = 0;
const pending = new Map();
const errors = [];
const checks = [];
socket.addEventListener('message', event => {
  const message = JSON.parse(event.data);
  if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.text);
  if (!message.id) return;
  const callback = pending.get(message.id);
  pending.delete(message.id);
  message.error ? callback.reject(new Error(message.error.message)) : callback.resolve(message.result);
});
function send(method, params={}) {
  return new Promise((resolve,reject) => {
    const id=++sequence;
    pending.set(id,{resolve,reject});
    socket.send(JSON.stringify({id,method,params}));
  });
}
async function evaluate(expression) {
  const r=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});
  if (r.exceptionDetails) throw new Error(JSON.stringify(r.exceptionDetails));
  return r.result.value;
}
async function until(expression) {
  for(let n=0;n<100;n++) { try {if(await evaluate(expression)) return;} catch {} await delay(100); }
  throw new Error('Browser condition timed out: '+expression);
}
async function navigate(route) {
  await send('Page.navigate',{url:base+route});
  await until('location.href === '+JSON.stringify(base+route)+' && document.readyState === "complete"');
  await evaluate('document.fonts.ready.then(()=>true)');
}
function check(name,value) { assert.ok(value,name); checks.push(name); }
async function screenshot(name) {
  const r=await send('Page.captureScreenshot',{format:'png',captureBeyondViewport:true});
  await fs.writeFile(path.join(output,name+'.png'),Buffer.from(r.data,'base64'));
}
async function fill(values) {
  await evaluate('Object.entries('+JSON.stringify(values)+').forEach(([name,value])=>{const field=document.querySelector("[name="+name+"]");field.value=value;field.dispatchEvent(new Event("input",{bubbles:true}));})');
}
socket.addEventListener('message',event=>{
  const message=JSON.parse(event.data);
  if(message.method==='Page.javascriptDialogOpening') void send('Page.handleJavaScriptDialog',{accept:true});
});
try {
  await send('Page.enable');await send('Runtime.enable');
  await send('Network.clearBrowserCookies');
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:1000,deviceScaleFactor:1,mobile:false});
  await navigate('/wanted/list');
  check('public wanted square has an empty state',await evaluate('document.body.textContent.includes("暂无符合条件的求购")'));
  await navigate('/product/detail/1');
  check('anonymous visitor sees login-to-favorite link',await evaluate('document.body.textContent.includes("登录后收藏")'));
  await navigate('/register');
  const account='ui_a5_'+Date.now().toString(36),password='Campus_'+crypto.randomUUID();
  await fill({account,nickname:'校园好物同学',password,confirmPassword:password,contact:'private-ui-a5-contact'});
  await evaluate('document.querySelector(".account-form").requestSubmit()');
  await until('location.pathname==="/login" && document.readyState==="complete"');
  await fill({account,password});await evaluate('document.querySelector(".account-form").requestSubmit()');
  await until('location.pathname==="/user/center" && document.readyState==="complete"');
  check('center marks favorites and wanted as available',await evaluate('Array.from(document.querySelectorAll(".member-entry"),e=>e.textContent).filter(t=>t.includes("可以使用")).length===3'));
  await navigate('/product/detail/1');
  await evaluate(`document.querySelector('form[action="/favorites/1/add"] button').click()`);
  await until(`document.querySelector('form[action="/favorites/1/remove"]')!==null && document.readyState==="complete"`);
  check('native favorite form updates detail state',await evaluate('document.body.textContent.includes("已加入收藏")'));
  await navigate('/user/favorites');
  check('favorite page shows the actual product',await evaluate('document.querySelectorAll(".favorite-card").length===1 && document.body.textContent.includes("高等数学教材")'));
  await screenshot('favorites-desktop');
  await navigate('/wanted/new');
  await fill({title:'求购一本高等数学教材',categoryId:'1',areaId:'1',budget:'25.50',description:'需要第八版教材，可以有课堂笔记。\n希望在图书馆附近交接。'});
  await evaluate('document.querySelector(".wanted-form").requestSubmit()');
  await until('location.pathname==="/user/wanted" && document.readyState==="complete" && document.querySelector(".my-wanted-card")!==null');
  check('native wanted form creates a real record',await evaluate('document.body.textContent.includes("求购已发布") && document.body.textContent.includes("25.50")'));
  const wantedId=await evaluate(`Number(document.querySelector('.my-wanted-card a[href$="/edit"]').getAttribute('href').split('/')[2])`);
  await screenshot('my-wanted-desktop');
  await navigate('/wanted/list');
  check('new wanted appears publicly',await evaluate('document.querySelectorAll(".wanted-card").length===1'));
  await screenshot('wanted-square-desktop');
  await navigate('/wanted/detail/'+wantedId);
  check('wanted detail keeps contacts private',await evaluate('!document.body.textContent.includes("private-ui-a5-contact") && document.body.textContent.includes("具体需求")'));
  await navigate('/wanted/'+wantedId+'/edit');
  await fill({title:'求购高等数学教材（预算已更新）',budget:'28.00'});
  await evaluate('document.querySelector(".wanted-form").requestSubmit()');
  await until('location.pathname==="/user/wanted" && document.readyState==="complete"');
  check('native edit updates wanted',await evaluate('document.body.textContent.includes("预算已更新") && document.body.textContent.includes("28.00")'));
  for(const width of [390,320]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height:844,deviceScaleFactor:1,mobile:true});
    for(const [route,name] of [['/wanted/list','wanted-square'],['/wanted/new','wanted-form'],['/user/wanted','my-wanted'],['/user/favorites','favorites'],['/wanted/detail/'+wantedId,'wanted-detail'],['/product/detail/1','product-detail']]) {
      await navigate(route);
      check(width+'px '+name+' fits viewport',await evaluate('document.documentElement.scrollWidth<=innerWidth'));
      if(width===390) await screenshot(name+'-mobile');
    }
  }
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:1000,deviceScaleFactor:1,mobile:false});
  await navigate('/user/wanted');
  await evaluate(`document.querySelector('form[action$="/resolve"] button').click()`);
  await until('document.querySelector(".my-wanted-card .wanted-badge").textContent==="已解决" && document.readyState==="complete"');
  check('confirmation and resolve form finish wanted',await evaluate(`!document.querySelector('form[action$="/resolve"]')`));
  await navigate('/wanted/detail/'+wantedId);
  check('resolved direct public detail returns error page',await evaluate('document.body.textContent.includes("页面或记录不存在")'));
  await navigate('/user/favorites');
  await evaluate('document.querySelector(".favorite-card form button").click()');
  await until('document.querySelectorAll(".favorite-card").length===0 && document.readyState==="complete"');
  check('native remove returns to an empty favorites list',await evaluate('document.body.textContent.includes("还没有收藏好物")'));
  check('no browser JavaScript exceptions',errors.length===0);
  await fs.writeFile(path.join(output,'verification.json'),JSON.stringify({checkedAt:new Date().toISOString(),passed:checks.length,checks,errors,result:'PASS'},null,2));
  process.stdout.write(JSON.stringify({passed:checks.length,checks,errors,result:'PASS'}));
} finally { socket.close(); }
