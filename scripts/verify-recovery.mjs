// Disposable local HTTP verification. Never prints passwords, recovery codes or hashes.
import {randomUUID} from 'node:crypto';
import assert from 'node:assert/strict';
const [base,mode='full',existingAccount]=process.argv.slice(2);
const origin=new URL(base);
assert.ok(origin.protocol==='http:' && ['127.0.0.1','localhost','[::1]'].includes(origin.hostname),'Local instance required');
const password=process.env.USER_SMOKE_PASSWORD;
assert.ok(password,'Missing synthetic test password');
const nextPassword=password+'_New';
const checks=[];
function check(name,value) { assert.ok(value,name); checks.push(name); }
class Client {
  cookies=new Map(); token;
  async request(route,data,csrf=true,json=false) {
    const headers={Cookie:[...this.cookies].map(([k,v])=>k+'='+v).join('; ')};
    if(json) headers.Accept='application/json';
    let body;
    if(data) { headers['Content-Type']='application/x-www-form-urlencoded'; body=new URLSearchParams(data); if(csrf && this.token) body.set('_csrf',this.token); }
    const response=await fetch(new URL(route,origin),{method:data?'POST':'GET',headers,body,redirect:'manual'});
    for(const cookie of response.headers.getSetCookie()) { const pair=cookie.split(';')[0],at=pair.indexOf('=');this.cookies.set(pair.slice(0,at),pair.slice(at+1)); }
    const text=await response.text(),match=text.match(/<meta name="csrf-token" content="([^"]+)"/);
    if(match) this.token=match[1];
    return {status:response.status,text,location:response.headers.get('location'),cache:response.headers.get('cache-control'),json:response.headers.get('content-type')?.includes('application/json')?JSON.parse(text):null};
  }
  async login(account,secret) { await this.request('/login'); return this.request('/auth/login',{account,password:secret}); }
}
function codeFrom(page) { const match=page.text.match(/<code class="recovery-code">([A-Za-z0-9_-]{43})<\/code>/); assert.ok(match,'Recovery code rendered');return match[1]; }
const payload=(account,code)=>({account,recoveryCode:code,password:nextPassword,confirmPassword:nextPassword});
let account=existingAccount;
if(mode==='legacy') {
  account='legacy_'+randomUUID().replaceAll('-','').slice(0,12);
  const user=new Client();await user.request('/register');
  check('old baseline registration works',(await user.request('/auth/register',{account,password,confirmPassword:password,nickname:'升级前同学'})).status===302);
  check('old baseline login works',(await user.login(account,password)).status===302);
  await user.request('/user/profile');
  check('old baseline profile is saved',(await user.request('/user/profile',{nickname:'升级前保留昵称',contact:'synthetic-upgrade-contact'})).status===302);
} else if(mode==='upgrade') {
  const user=new Client();check('old account password survives incremental migration',(await user.login(account,password)).status===302);
  const own=await user.request('/api/user/profile',undefined,true,true);
  check('old account profile survives incremental migration',own.json?.data.nickname==='升级前保留昵称' && own.json?.data.contact==='synthetic-upgrade-contact');
  await user.request('/user/security');
  const code=codeFrom(await user.request('/user/security/recovery-code',{password}));
  const visitor=new Client();await visitor.request('/forgot-password');
  check('legacy account can issue a recovery code and reset',(await visitor.request('/auth/reset-password',payload(account,code))).status===302);
  check('legacy account logs in with new password',(await user.login(account,nextPassword)).status===302);
} else if(mode==='restart') {
  const user=new Client();check('new password survives MySQL application restart',(await user.login(account,nextPassword)).status===302);
  const own=await user.request('/api/session',undefined,true,true);
  check('new session works after restart',own.status===200 && own.json.code===0 && !('credentialVersion' in own.json.data));
  check('old password still rejected after restart',(await new Client().login(account,password)).status===401);
} else if(mode==='full') {
  account='recover_'+randomUUID().replaceAll('-','').slice(0,12);
  const user=new Client(),other=new Client(),anonymous=new Client();
  check('forgot password is public',(await anonymous.request('/forgot-password')).status===200);
  check('account security requires login',(await anonymous.request('/user/security')).status===302);
  await user.request('/register');
  check('registration succeeds',(await user.request('/auth/register',{account,password,confirmPassword:password,nickname:'恢复码验收'})).status===302);
  const registered=await user.request('/login'),code=codeFrom(registered);
  check('code display is not cacheable',registered.cache?.includes('no-store'));
  check('registration code is displayed once',!(await user.request('/login')).text.includes(code));
  check('first login works',(await user.login(account,password)).status===302);
  check('second independent login works',(await other.login(account,password)).status===302);
  await anonymous.request('/forgot-password');
  check('reset requires CSRF',(await anonymous.request('/auth/reset-password',payload(account,code),false,true)).status===403);
  check('reset rejects identity injection',(await anonymous.request('/auth/reset-password',{...payload(account,code),userId:'1'},true,true)).status===400);
  check('reset rejects long UTF8 password',(await anonymous.request('/auth/reset-password',{...payload(account,code),password:'密'.repeat(25),confirmPassword:'密'.repeat(25)},true,true)).status===400);
  const invalid=await anonymous.request('/auth/reset-password',payload(account,'z'.repeat(43)));
  check('wrong code is rejected without secret reflection',invalid.status===401 && !invalid.text.includes(nextPassword) && !invalid.text.includes('z'.repeat(43)));
  check('unknown account has same generic failure',(await anonymous.request('/auth/reset-password',payload('missing_'+account,'z'.repeat(43)))).text.includes('账号或恢复码无效'));
  await user.request('/user/security');
  check('issue requires current password',(await user.request('/user/security/recovery-code',{password:nextPassword})).status===401);
  const issued=await user.request('/user/security/recovery-code',{password}),replacement=codeFrom(issued);
  check('issuing rotates recovery code',replacement!==code && !issued.text.includes(password));
  check('replaced code cannot reset',(await anonymous.request('/auth/reset-password',payload(account,code))).status===401);
  const contenders=[new Client(),new Client()];await Promise.all(contenders.map(c=>c.request('/forgot-password')));
  const results=await Promise.all(contenders.map(c=>c.request('/auth/reset-password',payload(account,replacement))));
  check('concurrent reset has one success and one rejection',results.map(r=>r.status).sort().join(',')==='302,401');
  check('first old session is invalid',(await user.request('/api/session',undefined,true,true)).status===401);
  check('second old session is invalid',(await other.request('/api/session',undefined,true,true)).status===401);
  check('old password no longer works',(await new Client().login(account,password)).status===401);
  check('new password logs in',(await user.login(account,nextPassword)).status===302);
  await user.request('/user/profile');
  check('profile update after reset works',(await user.request('/user/profile',{nickname:'找回成功同学'})).status===302);
  check('profile update keeps new session valid',(await user.request('/api/session',undefined,true,true)).status===200);
  await user.request('/user/security');
  const finalCode=codeFrom(await user.request('/user/security/recovery-code',{password:nextPassword}));
  check('new code can be issued after recovery',finalCode!==replacement);
  check('security refresh does not repeat code',!(await user.request('/user/security')).text.includes(finalCode));
  // Separate account: test persisted retry lock without affecting the restart account.
  const lockedAccount='locked_'+account,locked=new Client();await locked.request('/register');
  await locked.request('/auth/register',{account:lockedAccount,password,confirmPassword:password,nickname:'限流验收'});
  const lockedCode=codeFrom(await locked.request('/login'));
  for(let n=0;n<5;n++) await anonymous.request('/auth/reset-password',payload(lockedAccount,'z'.repeat(43)));
  check('five failures block even the correct code',(await anonymous.request('/auth/reset-password',payload(lockedAccount,lockedCode))).status===401);
} else { throw new Error('Unknown mode'); }
process.stdout.write(JSON.stringify({mode,account,passed:checks.length,checks,result:'PASS'}));
