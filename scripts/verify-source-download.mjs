// Local credentials stay in memory; every download also requires a current campus ADMIN session.
import fs from 'node:fs/promises';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
const base=new URL(process.argv[2]||'http://127.0.0.1:18090');
assert.ok((base.protocol==='http:' && ['localhost','127.0.0.1'].includes(base.hostname)) || (base.protocol==='https:' && /^[a-z0-9-]+\.trycloudflare\.com$/.test(base.hostname)));
const accounts=JSON.parse(await fs.readFile(new URL('../.run/shared-site/access.json',import.meta.url),'utf8'));
const metadata=JSON.parse(await fs.readFile(new URL('../.run/shared-site/downloads/latest.json',import.meta.url),'utf8'));
const checks=[],sessions=new Map();
function check(name,value){assert.ok(value,name);checks.push(name);}
async function request(route,user,password=accounts.password,data){
  const cookies=sessions.get(user)||new Map();
  const response=await fetch(new URL(route,base),{method:data?'POST':'GET',headers:{...(user?{Authorization:'Basic '+Buffer.from(user+':'+password).toString('base64'),Cookie:[...cookies].map(([k,v])=>k+'='+v).join('; ')}:{}),...(data?{'Content-Type':'application/x-www-form-urlencoded'}:{})},body:data?new URLSearchParams(data):undefined,redirect:'manual',signal:AbortSignal.timeout(60000)});
  for(const cookie of response.headers.getSetCookie()){const pair=cookie.split(';')[0],at=pair.indexOf('=');cookies.set(pair.slice(0,at),pair.slice(at+1));}
  if(user)sessions.set(user,cookies);
  return response;
}
for(const route of ['/team-downloads','/team-downloads/','/team-downloads/latest.json',metadata.download]){
  const response=await request(route);check('anonymous gate access blocked '+route,response.status===401 && response.headers.get('www-authenticate')?.startsWith('Basic'));
  const noSession=await request(route,accounts.usernames[0]);
  check('campus login required '+route,noSession.status===302 && new URL(noSession.headers.get('location'),base).pathname==='/login');
}
check('wrong gateway password blocked',(await request(metadata.download,accounts.usernames[0],'incorrect-synthetic-password')).status===401);
for(const user of accounts.usernames){
  const loginHtml=await(await request('/login',user)).text();
  check('logged out visitor cannot see download links '+user,!loginHtml.includes('href="/team-downloads/"'));
  const csrf=loginHtml.match(/<meta name="csrf-token" content="([^"]+)"/)[1];
  check('application login succeeds '+user,(await request('/auth/login',user,accounts.password,{account:user,password:accounts.password,_csrf:csrf})).status===302);
  const centerHtml=await(await request('/user/center',user)).text();
  check('top navigation and center download entry visible '+user,centerHtml.includes('team-download-nav') && centerHtml.includes('team-download-entry'));
  const page=await request('/team-downloads/',user),html=await page.text();
  check('download page available '+user,page.status===200 && html.includes('下载最新源码包') && html.includes(metadata.version) && html.includes(metadata.download));
  check('download page uncached '+user,page.headers.get('cache-control')==='no-store');
  const info=await request('/team-downloads/latest.json',user);
  check('version metadata matches '+user,info.status===200 && JSON.stringify(await info.json())===JSON.stringify(metadata));
  const archive=await request(metadata.download,user),bytes=Buffer.from(await archive.arrayBuffer());
  check('ZIP bytes and hash match '+user,archive.status===200 && bytes.length===metadata.bytes && bytes.readUInt32LE(0)===0x04034b50 && createHash('sha256').update(bytes).digest('hex')===metadata.sha256);
  check('ZIP downloaded as attachment '+user,archive.headers.get('content-disposition')?.includes('attachment'));
}
for(const route of ['/team-downloads/access.json','/team-downloads/.env.local','/team-downloads/accounts/taiyangkao.txt','/team-downloads/unknown.zip','/team-downloads/'+metadata.sha256+'/', '/team-downloads/%2e%2e/access.json','/team-downloads/%2e%2e/%2e%2e/.env.local']){
  check('private or unlisted path unavailable '+route,(await request(route,accounts.usernames[0])).status===404);
}
const user=accounts.usernames[0],center=await(await request('/user/center',user)).text();
const csrf=center.match(/<meta name="csrf-token" content="([^"]+)"/)[1];
check('logout succeeds',(await request('/auth/logout',user,accounts.password,{_csrf:csrf})).status===302);
check('logout immediately blocks ZIP',(await request(metadata.download,user)).status===302);
const report={result:'PASS',passed:checks.length,version:metadata.version,sha256:metadata.sha256,checks};
await fs.mkdir(new URL('../output/source-download-verification/',import.meta.url),{recursive:true});
await fs.writeFile(new URL('../output/source-download-verification/'+(base.protocol==='https:'?'public':'local')+'.json',import.meta.url),JSON.stringify(report,null,2));
process.stdout.write(JSON.stringify(report));
