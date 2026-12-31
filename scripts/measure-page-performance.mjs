// Reproducible browser timings; credentials/cookies remain in memory.
import fs from 'node:fs/promises';
import path from 'node:path';
import assert from 'node:assert/strict';
import {setTimeout as delay} from 'node:timers/promises';
const base=new URL(process.argv[2]);
assert.ok((base.protocol==='https:'&&/^[a-z0-9-]+\.trycloudflare\.com$/.test(base.hostname)) || (base.protocol==='http:'&&['127.0.0.1','localhost'].includes(base.hostname)));
const debug=process.argv[3]||'http://127.0.0.1:19228';
assert.ok(['127.0.0.1','localhost'].includes(new URL(debug).hostname));
const label=process.argv[4]||'measurement';assert.ok(/^[a-z0-9-]+$/.test(label));
const accounts=JSON.parse(await fs.readFile(new URL('../.run/shared-site/access.json',import.meta.url),'utf8'));
const tabs=await(await fetch(debug+'/json/list')).json();
const socket=new WebSocket(tabs.find(t=>t.type==='page').webSocketDebuggerUrl);
await new Promise(resolve=>socket.addEventListener('open',resolve,{once:true}));
let sequence=0;const pending=new Map();
function send(method,params={}){const id=++sequence;return new Promise((resolve,reject)=>{pending.set(id,{resolve,reject});socket.send(JSON.stringify({id,method,params}));});}
socket.addEventListener('message',event=>{
  const value=JSON.parse(event.data);
  if(value.id){const task=pending.get(value.id);if(task){pending.delete(value.id);value.error?task.reject(new Error('Browser protocol failure')):task.resolve(value.result);}return;}
  if(value.method==='Fetch.requestPaused')void send('Fetch.continueRequest',{requestId:value.params.requestId});
  if(value.method==='Fetch.authRequired'){
    const c=value.params.authChallenge,allowed=c.origin===base.origin && c.realm==='CampusTeam' && c.scheme.toLowerCase()==='basic';
    void send('Fetch.continueWithAuth',{requestId:value.params.requestId,authChallengeResponse:allowed?{response:'ProvideCredentials',username:accounts.usernames[0],password:accounts.password}:{response:'CancelAuth'}});
  }
});
async function evaluate(expression){const r=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw new Error('Browser script failed');return r.result.value;}
async function until(expression){for(let n=0;n<250;n++){if(await evaluate(expression))return;await delay(200);}throw new Error('Browser page timed out');}
async function navigate(route){await send('Page.navigate',{url:new URL(route,base).href});await until('document.readyState==="complete" && location.pathname==='+JSON.stringify(new URL(route,base).pathname)+' && performance.getEntriesByType("navigation")[0]?.loadEventEnd>0');}
try{
  await send('Page.enable');await send('Runtime.enable');await send('Network.enable');await send('Network.clearBrowserCookies');await send('Network.clearBrowserCache');
  await send('Emulation.setDeviceMetricsOverride',{width:1280,height:900,deviceScaleFactor:1,mobile:false});
  // Fetch interception is disabled after the first challenge so it cannot skew timings or cache behavior.
  await send('Fetch.enable',{handleAuthRequests:true});await navigate('/login');await send('Fetch.disable');
  if(!process.argv.includes('--anonymous')){
    await evaluate('document.querySelector("input[name=account]").value='+JSON.stringify(accounts.usernames[0])+';document.querySelector("input[name=password]").value='+JSON.stringify(accounts.password)+';document.querySelector(".account-form").requestSubmit()');
    await until('location.pathname==="/user/center" && document.readyState==="complete"');
  }
  const pages=[];
  for(const route of ['/','/product/list','/wanted/list','/announcement/list',process.argv.includes('--anonymous')?'/login':'/user/center']){
    for(const mode of ['cold','warm']){
      if(mode==='cold')await send('Network.clearBrowserCache');
      await navigate(route);
      const timing=await evaluate('(()=>{const n=performance.getEntriesByType("navigation")[0];const resources=performance.getEntriesByType("resource").map(r=>({path:new URL(r.name).pathname,type:r.initiatorType,ms:Math.round(r.duration),bytes:r.transferSize,decoded:r.decodedBodySize}));return {ttfbMs:Math.round(n.responseStart-n.requestStart),domMs:Math.round(n.domContentLoadedEventEnd),loadMs:Math.round(n.loadEventEnd),bytes:n.transferSize+resources.reduce((s,r)=>s+r.bytes,0),resources};})()');
      pages.push({route,mode,...timing});process.stderr.write(route+' '+mode+': '+timing.loadMs+' ms, '+timing.bytes+' bytes\n');
    }
  }
  const output=path.resolve('output/performance');await fs.mkdir(output,{recursive:true});
  const report={label,base:base.origin,pages};await fs.writeFile(path.join(output,label+'.json'),JSON.stringify(report,null,2));
  process.stdout.write(JSON.stringify({label,pages:pages.map(({resources,...page})=>page)}));
}finally{socket.close();}
