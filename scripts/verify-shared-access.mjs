// Read local credentials in memory; never print passwords, hashes, cookies or recovery codes.
import fs from 'node:fs/promises';
import assert from 'node:assert/strict';
const base=new URL(process.argv[2]||'http://127.0.0.1:18090');
assert.ok((base.protocol==='http:' && ['127.0.0.1','localhost'].includes(base.hostname)) ||
  (base.protocol==='https:' && /^[a-z0-9-]+\.trycloudflare\.com$/.test(base.hostname)),'Only the local gateway or its official tunnel is supported');
const accounts=JSON.parse(await fs.readFile(new URL('../.run/shared-site/access.json',import.meta.url),'utf8'));
const checks=[];
function check(name,value){assert.ok(value,name);checks.push(name);}
const header=(name,secret=accounts.password)=>'Basic '+Buffer.from(name+':'+secret).toString('base64');
if(!process.argv.includes('--application-only')){
for(const route of ['/','/login','/register','/api/public/products','/css/app.css','/.env.local']){
  const response=await fetch(new URL(route,base),{redirect:'manual'});
  check('anonymous blocked '+route,response.status===401 && response.headers.get('www-authenticate')?.startsWith('Basic'));
}
for(const name of accounts.usernames){
  const response=await fetch(new URL('/login',base),{headers:{Authorization:header(name)},redirect:'manual'});
  check('account can enter '+name,response.status===200 && (await response.text()).includes('校园集市'));
}
for(const [name,password] of [[accounts.usernames[0],'incorrect-synthetic-password'],['unknown_member',accounts.password]]){
  check('invalid credentials rejected '+name,(await fetch(base,{headers:{Authorization:header(name,password)},redirect:'manual'})).status===401);
}
const privateResponse=await fetch(new URL('/api/session',base),{headers:{Authorization:header(accounts.usernames[0])},redirect:'manual'});
check('gateway login does not bypass application session',privateResponse.status===401 && (await privateResponse.json()).code===40100);
}
if(process.argv.includes('--with-admins')){
  for(const name of accounts.usernames){
    const cookies=new Map();const authorization=header(name);
    const request=async(route,data)=>{
      const response=await fetch(new URL(route,base),{method:data?'POST':'GET',headers:{Authorization:authorization,Cookie:[...cookies].map(([k,v])=>k+'='+v).join('; '),...(data?{'Content-Type':'application/x-www-form-urlencoded'}:{})},body:data?new URLSearchParams(data):undefined,redirect:'manual'});
      for(const cookie of response.headers.getSetCookie()){const pair=cookie.split(';')[0],at=pair.indexOf('=');cookies.set(pair.slice(0,at),pair.slice(at+1));}
      return {response,text:await response.text()};
    };
    const page=await request('/login');
    const token=page.text.match(/<meta name="csrf-token" content="([^"]+)"/)[1];
    const login=await request('/auth/login',{account:name,password:accounts.password,_csrf:token});
    const location=login.response.headers.get('location');
    check('application login succeeds '+name,login.response.status===302 && location && new URL(location,base).pathname==='/user/center');
    if(base.protocol==='https:')check('public login keeps HTTPS and original hostname '+name,new URL(location,base).origin===base.origin);
    const session=await request('/api/session');
    check('application ADMIN role '+name,session.response.status===200 && JSON.parse(session.text).data.role==='ADMIN');
    check('personal center displays admin '+name,(await request('/user/center')).text.includes('管理员'));
  }
}
process.stdout.write(JSON.stringify({result:'PASS',passed:checks.length,checks}));
