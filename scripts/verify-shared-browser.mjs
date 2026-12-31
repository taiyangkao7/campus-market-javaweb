import fs from 'node:fs/promises';
import path from 'node:path';
import assert from 'node:assert/strict';
import {setTimeout as delay} from 'node:timers/promises';
const base=new URL(process.argv[2]);
assert.ok(base.protocol==='https:' && /^[a-z0-9-]+\.trycloudflare\.com$/.test(base.hostname));
const debug=process.argv[3]||'http://127.0.0.1:19226';
assert.ok(['localhost','127.0.0.1'].includes(new URL(debug).hostname));
const accounts=JSON.parse(await fs.readFile(new URL('../.run/shared-site/access.json',import.meta.url),'utf8'));
const output=path.resolve('output/shared-site-verification');await fs.mkdir(output,{recursive:true});
const tabs=await(await fetch(debug+'/json/list')).json();
const socket=new WebSocket(tabs.find(t=>t.type==='page').webSocketDebuggerUrl);
await new Promise(resolve=>socket.addEventListener('open',resolve,{once:true}));
let sequence=0;const pending=new Map(),checks=[];let challenges=0;
function send(method,params={}){const id=++sequence;return new Promise((resolve,reject)=>{pending.set(id,{resolve,reject});socket.send(JSON.stringify({id,method,params}));});}
socket.addEventListener('message',event=>{
  const value=JSON.parse(event.data);
  if(value.id){const operation=pending.get(value.id);if(operation){pending.delete(value.id);value.error?operation.reject(new Error('Browser protocol failure')):operation.resolve(value.result);}return;}
  if(value.method==='Fetch.requestPaused')void send('Fetch.continueRequest',{requestId:value.params.requestId});
  if(value.method==='Fetch.authRequired'){
    const challenge=value.params.authChallenge;
    const allowed=challenge.origin===base.origin && challenge.realm==='CampusTeam' && challenge.scheme.toLowerCase()==='basic';
    if(allowed)challenges++;
    void send('Fetch.continueWithAuth',{requestId:value.params.requestId,authChallengeResponse:allowed?{response:'ProvideCredentials',username:accounts.usernames[0],password:accounts.password}:{response:'CancelAuth'}});
  }
});
async function evaluate(expression){const result=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(result.exceptionDetails)throw new Error('Browser evaluation failure');return result.result.value;}
async function until(expression){for(let n=0;n<150;n++){if(await evaluate(expression))return;await delay(200);}throw new Error('Browser page timeout');}
function check(name,condition){assert.ok(condition,name);checks.push(name);}
try{
  await send('Page.enable');await send('Runtime.enable');await send('Network.enable');await send('Network.clearBrowserCookies');await send('Fetch.enable',{handleAuthRequests:true});
  await send('Page.navigate',{url:new URL('/login',base).href});
  await until('document.readyState==="complete" && document.querySelector("input[name=account]")!==null');
  check('browser passed site password challenge',challenges>0);
  await evaluate('document.querySelector("input[name=account]").value='+JSON.stringify(accounts.usernames[0])+';document.querySelector("input[name=password]").value='+JSON.stringify(accounts.password)+';document.querySelector(".account-form").requestSubmit()');
  await until('document.readyState==="complete" && location.pathname==="/user/center"');
  check('browser login stays on public HTTPS origin',await evaluate('location.origin')===base.origin);
  check('browser displays ADMIN badge',await evaluate('document.querySelector(".member-badge")?.textContent')==='管理员');
  check('session cookie is secure',((await send('Network.getCookies',{urls:[base.href]})).cookies.find(cookie=>cookie.name==='JSESSIONID'))?.secure===true);
  await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});
  check('admin center fits mobile width',await evaluate('document.documentElement.scrollWidth<=innerWidth'));
  const screenshot=await send('Page.captureScreenshot',{format:'png',captureBeyondViewport:true});await fs.writeFile(path.join(output,'admin-center-mobile.png'),Buffer.from(screenshot.data,'base64'));
  if(process.argv.includes('--downloads')){
    const metadata=JSON.parse(await fs.readFile(new URL('../.run/shared-site/downloads/latest.json',import.meta.url),'utf8'));
    await send('Page.navigate',{url:new URL('/team-downloads/',base).href});
    await until('document.readyState==="complete" && document.querySelector(".download")!==null');
    check('browser shows current source version',await evaluate('document.body.textContent.includes('+JSON.stringify(metadata.version)+')'));
    check('browser download points to verified ZIP',await evaluate('document.querySelector(".download").getAttribute("href")')===metadata.download);
    check('download page fits mobile width',await evaluate('document.documentElement.scrollWidth<=innerWidth'));
    const mobile=await send('Page.captureScreenshot',{format:'png',captureBeyondViewport:true});await fs.writeFile(path.join(output,'source-download-mobile.png'),Buffer.from(mobile.data,'base64'));
    await send('Emulation.setDeviceMetricsOverride',{width:1280,height:900,deviceScaleFactor:1,mobile:false});
    const desktop=await send('Page.captureScreenshot',{format:'png',captureBeyondViewport:true});await fs.writeFile(path.join(output,'source-download-desktop.png'),Buffer.from(desktop.data,'base64'));
  }
  const report={result:'PASS',passed:checks.length,checks};await fs.writeFile(path.join(output,'browser.json'),JSON.stringify(report,null,2));process.stdout.write(JSON.stringify(report));
}finally{socket.close();}
