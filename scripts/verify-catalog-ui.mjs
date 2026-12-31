import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';
import { setTimeout as delay } from 'node:timers/promises';

// Run against a disposable preview instance and a headless Chromium debugging port.
const base = process.argv[2] || 'http://127.0.0.1:8080';
const debug = process.argv[3] || 'http://127.0.0.1:19223';
const output = fileURLToPath(new URL('../output/catalog-preview/', import.meta.url));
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
try {
  await send('Page.enable'); await send('Runtime.enable');
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:1000,deviceScaleFactor:1,mobile:false});
  await navigate('/');
  check('homepage shows 12 database products',await evaluate('document.querySelectorAll(".product-card").length===12'));
  check('homepage has no horizontal overflow',await evaluate('document.documentElement.scrollWidth<=innerWidth'));
  check('published announcements linked',await evaluate('document.querySelectorAll(".announcement-teaser").length===2'));
  await screenshot('home-desktop');
  const firstIds=await evaluate('Array.from(document.querySelectorAll(".product-open"),a=>a.pathname)');
  await evaluate('document.querySelector("a[rel=next]").click()');
  await until('location.search.includes("page=2") && document.readyState==="complete"');
  const secondIds=await evaluate('Array.from(document.querySelectorAll(".product-open"),a=>a.pathname)');
  check('next page has six different products',secondIds.length===6 && !secondIds.some(id=>firstIds.includes(id)));
  await navigate('/product/list?sort=popular');
  check('popular item comes from favorite counts',await evaluate('document.querySelector(".product-open").pathname==="/product/detail/3"'));
  await fill({keyword:'高等数学',areaId:'1',minPrice:'18',maxPrice:'18',courseName:'高等数学',major:'计算机',edition:'第八版'});
  await evaluate('document.querySelector(".catalog-form").requestSubmit()');
  await until('location.search.includes("courseName=") && document.readyState==="complete"');
  check('combined form filters to one textbook',await evaluate('document.querySelectorAll(".product-card").length===1 && document.querySelector(".product-open").pathname==="/product/detail/1"'));
  check('form keeps keyword and textbook fields',await evaluate('document.querySelector("[name=keyword]").value==="高等数学" && document.querySelector("[name=edition]").value==="第八版"'));
  await evaluate('document.querySelector(".product-open").click()');
  await until('location.pathname==="/product/detail/1" && document.readyState==="complete"');
  check('real detail includes textbook information',await evaluate('document.querySelector("h1").textContent==="高等数学教材" && document.querySelector(".textbook-details").textContent.includes("计算机" )'));
  await screenshot('detail-desktop');
  await evaluate('document.querySelector("img[data-image-fallback]").src="/images/does-not-exist.png"');
  await until('document.querySelector("img[data-image-fallback]").currentSrc.endsWith("/images/product-placeholder.svg") && document.querySelector("img[data-image-fallback]").naturalWidth>0');
  check('failed image replaced with loaded placeholder',true);
  await navigate('/product/list?keyword=NoMatchingItem');
  check('no-result message and clear action',await evaluate('document.querySelector(".empty-state").textContent.includes("暂无符合条件的商品")'));
  await evaluate('document.querySelector(".empty-state a").click()');
  await until('location.pathname==="/product/list" && location.search==="" && document.readyState==="complete"');
  check('clear action restores default results',await evaluate('document.querySelectorAll(".product-card").length===12'));
  await fill({minPrice:'30',maxPrice:'10'});
  check('browser validates inverted price range',await evaluate('!document.querySelector("[name=maxPrice]").checkValidity()'));
  for(const width of [390,320]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height:844,deviceScaleFactor:1,mobile:true});
    for(const route of ['/product/list','/product/detail/1','/announcement/list','/announcement/detail/1']) {
      await navigate(route);
      check(width+'px fits '+route,await evaluate('document.documentElement.scrollWidth<=innerWidth'));
      if(width===390) await screenshot(route.includes('announcement')?'announcement-'+(route.includes('detail')?'detail':'list')+'-mobile':(route.includes('detail')?'detail':'list')+'-mobile');
    }
  }
  await navigate('/announcement/detail/3');
  check('draft direct link shows 404 page',await evaluate('document.querySelector(".error-number")?.textContent.includes("404")'));
  await navigate('/product/detail/19');
  check('pending product direct link shows 404 page',await evaluate('document.querySelector(".error-number")?.textContent.includes("404")'));
  check('no browser JavaScript exceptions',errors.length===0);
  const report={checkedAt:new Date().toISOString(),passed:checks.length,checks,errors,result:'PASS'};
  await fs.writeFile(path.join(output,'verification.json'),JSON.stringify(report,null,2));
  console.log(JSON.stringify(report,null,2));
} finally { socket.close(); }
