import { randomUUID } from 'node:crypto';
import assert from 'node:assert/strict';
const [base,mode='full',existingA,existingB,existingWanted] = process.argv.slice(2);
const origin=new URL(base);
assert.ok(['127.0.0.1','localhost','[::1]'].includes(origin.hostname),'Only local test instances');
const password=process.env.USER_SMOKE_PASSWORD;
assert.ok(password,'Missing test password');
const checks=[];
function check(name,condition) { assert.ok(condition,name);checks.push(name); }
class Client {
  cookies=new Map(); token;
  async request(path,{data,json,token=this.token}={}) {
    const headers={Accept:'application/json',Cookie:[...this.cookies].map(([k,v])=>k+'='+v).join('; ')};
    let body;
    if(json!==undefined) { headers['Content-Type']='application/json';body=JSON.stringify(json);if(token) headers['X-CSRF-TOKEN']=token; }
    if(data!==undefined) { headers['Content-Type']='application/x-www-form-urlencoded';body=new URLSearchParams(data);if(token) body.set('_csrf',token); }
    const response=await fetch(new URL(path,origin),{method:body===undefined?'GET':'POST',headers,body,redirect:'manual'});
    for(const cookie of response.headers.getSetCookie()) { const pair=cookie.split(';')[0],at=pair.indexOf('=');this.cookies.set(pair.slice(0,at),pair.slice(at+1)); }
    const text=await response.text(),match=text.match(/<meta name="csrf-token" content="([^"]+)"/);
    if(match) this.token=match[1];
    return {status:response.status,text,location:response.headers.get('location'),json:response.headers.get('content-type')?.includes('application/json')?JSON.parse(text):null};
  }
  async login(account,register=false) {
    await this.request(register?'/register':'/login');
    if(register) check('register '+account,(await this.request('/auth/register',{data:{account,password,confirmPassword:password,nickname:'收藏求购验收同学',contact:'private-'+account}})).status===302);
    await this.request('/login');
    check('login '+account,(await this.request('/auth/login',{data:{account,password}})).status===302);
    await this.request('/user/center');
  }
}
const payload={title:'求购高数教材',categoryId:1,budget:30,areaId:720001,description:'需要第八版\n可以有笔记'};
const userA=new Client(),userB=new Client();
let accountA=existingA,accountB=existingB,wantedId=Number(existingWanted);
if(mode==='full') {
  const suffix=randomUUID().replaceAll('-','').slice(0,12);accountA='a5a_'+suffix;accountB='a5b_'+suffix;
  const guest=new Client();
  check('anonymous private favorites rejected',(await guest.request('/api/user/favorites')).status===401);
  await userA.login(accountA,true);await userB.login(accountB,true);
  check('favorite add requires CSRF',(await userA.request('/api/favorites/add',{json:{productId:720001},token:null})).status===403);
  for(let n=0;n<2;n++) check('favorite add is idempotent '+n,(await userA.request('/api/favorites/add',{json:{productId:720001}})).json?.data.favorited===true);
  const own=(await userA.request('/api/user/favorites')).json.data;
  check('one favorite row after repeated add',own.total===1&&own.items[0].title==='收藏接口真实测试商品');
  const popular=(await guest.request('/api/public/products/720001')).json.data;
  check('public popularity changes with real favorite writes',popular.favoriteCount===1);
  check('favorite cannot inject user identity',(await userA.request('/api/favorites/add',{json:{productId:720001,userId:123}})).status===400);
  await userB.request('/api/favorites/add',{json:{productId:720001}});
  await userB.request('/api/favorites/remove',{json:{productId:720001}});
  await userB.request('/api/favorites/remove',{json:{productId:720001}});
  check('remove affects only own records',(await userA.request('/api/user/favorites')).json.data.total===1);
  const secondSession=new Client();await secondSession.login(accountA);
  const races=await Promise.all([userA,secondSession].map(c=>c.request('/api/favorites/add',{json:{productId:720002}})));
  check('two sessions add the same favorite successfully',races.every(r=>r.status===200));
  const afterRace=(await userA.request('/api/user/favorites')).json.data;
  check('concurrent add creates one combination',afterRace.total===2);
  const bad=await userA.request('/api/wanted/create',{json:{...payload,budget:-1}});check('negative budget rejected',bad.status===400);
  check('wanted identity injection rejected',(await userA.request('/api/wanted/create',{json:{...payload,userId:123,status:'OPEN'}})).status===400);
  check('wanted create requires CSRF',(await userA.request('/api/wanted/create',{json:payload,token:null})).status===403);
  const created=await userA.request('/api/wanted/create',{json:payload});check('wanted create succeeds',created.status===200&&created.json.data.status==='OPEN');wantedId=created.json.data.wantedId;
  const publicPost=await guest.request('/api/public/wanted/'+wantedId);
  check('wanted is public without contacts',publicPost.status===200&&!publicPost.text.includes('private-')&&!('userId'in publicPost.json.data));
  check('third party edit rejected',(await userB.request('/api/wanted/'+wantedId+'/update',{json:payload})).status===403);
  check('third party close rejected',(await userB.request('/api/wanted/'+wantedId+'/close',{json:{}})).status===403);
  check('owner edit succeeds',(await userA.request('/api/wanted/'+wantedId+'/update',{json:{...payload,title:'求购高数教材（已更新）'}})).status===200);
  check('non-admin management close rejected',(await userB.request('/api/admin/wanted/'+wantedId+'/close',{json:{reason:'不能越权'}})).status===403);
  for(let n=0;n<13;n++) assert.equal((await userA.request('/api/wanted/create',{json:{...payload,title:'分页求购 '+n}})).status,200);
  const page2=await guest.request('/api/public/wanted?keyword='+encodeURIComponent('分页求购')+'&categoryId=1&areaId=720001&minBudget=30&maxBudget=30&page=2');
  check('combined wanted search and twelve-item pagination',page2.json.data.total===13&&page2.json.data.items.length===1&&page2.json.data.size===12);
  const other=(await userA.request('/api/wanted/create',{json:{...payload,title:'解决后隐藏'}})).json.data.wantedId;
  check('resolve succeeds',(await userA.request('/api/wanted/'+other+'/resolve',{json:{}})).status===200);
  check('repeat resolve idempotent',(await userA.request('/api/wanted/'+other+'/resolve',{json:{}})).status===200);
  check('resolved wanted direct URL becomes inaccessible',(await guest.request('/api/public/wanted/'+other)).status===404);
  check('resolved wanted cannot be edited',(await userA.request('/api/wanted/'+other+'/update',{json:payload})).status===409);
  const closed=(await userA.request('/api/wanted/create',{json:payload})).json.data.wantedId;
  await userA.request('/api/wanted/'+closed+'/close',{json:{}});
  check('closed wanted cannot resolve again',(await userA.request('/api/wanted/'+closed+'/resolve',{json:{}})).status===409);
  const rival=(await userA.request('/api/wanted/create',{json:payload})).json.data.wantedId;
  const transitions=await Promise.all([userA.request('/api/wanted/'+rival+'/resolve',{json:{}}),secondSession.request('/api/wanted/'+rival+'/close',{json:{}})]);
  check('concurrent resolve and close have one winner',transitions.map(r=>r.status).sort().join(',')==='200,409');
  for(const path of ['/wanted/list','/wanted/new','/user/wanted','/user/favorites']) check('HTML renders '+path,(await userA.request(path)).status===200);
} else if(mode==='revoked') {
  assert.match(accountA,/^a5a_[a-f0-9]{12}$/);assert.match(accountB,/^a5b_[a-f0-9]{12}$/);assert.ok(wantedId>0);
  await userA.login(accountA);await userB.login(accountB);
  const items=(await userA.request('/api/user/favorites')).json.data.items;
  const hidden=items.find(item=>item.productId===720001);
  check('blocked favorite retains record with no private content',hidden&&!hidden.available&&hidden.title===null&&hidden.price===null&&hidden.imageUrl===null);
  check('blocked product cannot be favorited',(await userA.request('/api/favorites/add',{json:{productId:720001}})).status===404);
  check('disabled category rejects create',(await userA.request('/api/wanted/create',{json:payload})).status===400);
  check('disabled category rejects edit',(await userA.request('/api/wanted/'+wantedId+'/update',{json:payload})).status===400);
  check('disabled category does not destroy historical display',(await userA.request('/api/public/wanted/'+wantedId)).status===200);
  check('management close requires a reason',(await userB.request('/api/admin/wanted/'+wantedId+'/close',{json:{reason:' '}})).status===400);
  const managed=await userB.request('/api/admin/wanted/'+wantedId+'/close',{json:{reason:'合成数据违规关闭'}});
  check('management close succeeds',managed.status===200&&managed.json.data.changed===true);
  const repeated=await userB.request('/api/admin/wanted/'+wantedId+'/close',{json:{reason:'不能覆盖第一次关闭原因'}});
  check('management closed wanted disappears from public',(await userA.request('/api/public/wanted/'+wantedId)).status===404);
  check('owner cannot reopen management-closed wanted',(await userA.request('/api/wanted/'+wantedId+'/update',{json:payload})).status===409);
  check('owner cannot resolve management-closed wanted',(await userA.request('/api/wanted/'+wantedId+'/resolve',{json:{}})).status===409);
  await userA.request('/api/wanted/'+wantedId+'/close',{json:{}});
  const mine=(await userA.request('/api/user/wanted?status=CLOSED')).json.data.items.find(item=>item.post.id===wantedId);
  check('repeated management and owner close preserve administrator evidence',mine?.closeReason==='合成数据违规关闭'&&repeated.json?.data.changed===false);
  check('invalid favorite can be removed',(await userA.request('/api/favorites/remove',{json:{productId:720001}})).status===200);
} else throw new Error('Unknown mode');
process.stdout.write(JSON.stringify({mode,accountA,accountB,wantedId,passed:checks.length,checks,result:'PASS'}));
