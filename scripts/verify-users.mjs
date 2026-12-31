// 本机 HTTP 验收工具：由 smoke-mysql.ps1 -CheckUsers 调用；不参与应用启动。
import { randomUUID } from 'node:crypto';
import { setTimeout as delay } from 'node:timers/promises';

const [base, mode = 'full', existingAccount] = process.argv.slice(2);
const origin = new URL(base);
if (!['127.0.0.1', 'localhost', '[::1]'].includes(origin.hostname)) throw new Error('验收工具仅连接本机服务');
const password = process.env.USER_SMOKE_PASSWORD;
if (!password) throw new Error('缺少验收进程专用密码');
const checks = [];
function check(name, condition) {
  if (!condition) throw new Error('FAIL: ' + name);
  checks.push(name);
}
class Client {
  cookies = new Map();
  token;
  async request(path, { data, token = this.token, json = false } = {}) {
    const headers = { Cookie: [...this.cookies].map(([k, v]) => k + '=' + v).join('; ') };
    if (json) headers.Accept = 'application/json';
    let body;
    if (data) {
      headers['Content-Type'] = 'application/x-www-form-urlencoded';
      body = new URLSearchParams(data);
      if (token != null) body.set('_csrf', token);
    }
    const response = await fetch(new URL(path, origin), { method: data ? 'POST' : 'GET', body, headers, redirect: 'manual' });
    for (const cookie of response.headers.getSetCookie()) {
      const [pair] = cookie.split(';');
      const at = pair.indexOf('=');
      this.cookies.set(pair.slice(0, at), pair.slice(at + 1));
    }
    const text = await response.text();
    const match = text.match(/<meta name="csrf-token" content="([^"]+)"/);
    if (match) this.token = match[1];
    return { status: response.status, location: response.headers.get('location'), text,
      json: response.headers.get('content-type')?.includes('application/json') ? JSON.parse(text) : null };
  }
}
const credentials = account => ({ account, password });
const registration = account => ({ ...credentials(account), confirmPassword: password, nickname: '验收同学', contact: 'private-contact-' + account });

if (mode === 'disabled') {
  const client = new Client();
  await client.request('/login');
  const result = await client.request('/auth/login', { data: credentials(existingAccount), json: true });
  check('MySQL 停用账号不能登录，保持统一失败提示', result.status === 401 && result.json.code === 40101);
} else if (mode === 'expiry') {
  const client = new Client();
  await client.request('/login');
  check('短会话验收账号登录成功', (await client.request('/auth/login', { data: credentials(existingAccount) })).status === 302);
  await client.request('/user/profile');
  // 内嵌 Tomcat 按分钟设置超时，最小有效值为 1 分钟。
  await delay(61000);
  const expired = await client.request('/user/profile');
  check('Tomcat 会话到期后跳转登录提示', expired.status === 302 && expired.location.endsWith('/login?required=true'));
  const prompt = await client.request('/login?required=true');
  check('页面显示会话过期提示', prompt.text.includes('你尚未登录，或会话已过期'));
  check('过期会话无法读取联系方式', (await client.request('/api/user/profile', { json: true })).status === 401);
} else if (mode === 'full') {
  const suffix = randomUUID().replaceAll('-', '').slice(0, 12);
  const account = 'member_' + suffix;
  const secondAccount = 'second_' + suffix;
  const raceAccount = 'race_' + suffix;
  const member = new Client();
  check('注册页可访问', (await member.request('/register')).status === 200);
  const initial = await member.request('/auth/register', { data: registration(account) });
  check('注册成功跳转登录', initial.status === 302 && initial.location.endsWith('/login'));
  const duplicate = new Client();
  await duplicate.request('/register');
  const repeated = await duplicate.request('/auth/register', { data: registration(account.toUpperCase()), json: true });
  check('账号大小写变体按重复注册拒绝', repeated.status === 409 && repeated.json.code === 40900);
  const missingCsrf = await duplicate.request('/auth/register', { data: registration(secondAccount), token: null, json: true });
  check('注册写入要求 CSRF', missingCsrf.status === 403 && missingCsrf.json.code === 40301);
  const invalid = await duplicate.request('/auth/register', { data: { ...registration(secondAccount), password: '密'.repeat(25), confirmPassword: '密'.repeat(25) }, json: true });
  check('超出 BCrypt 字节上限被拒绝', invalid.status === 400 && invalid.json.data.fieldErrors.password);
  const escalated = await duplicate.request('/auth/register', { data: { ...registration(secondAccount), role: 'ADMIN' }, json: true });
  check('普通注册不能指定管理员角色', escalated.status === 400);
  const races = [new Client(), new Client()];
  await Promise.all(races.map(client => client.request('/register')));
  const race = await Promise.all(races.map(client => client.request('/auth/register', { data: registration(raceAccount) })));
  check('并发重复注册仅一条成功', race.map(r => r.status).sort().join(',') === '302,409');
  const loginPage = await member.request('/login');
  check('注册后的成功提示显示', loginPage.text.includes('注册成功'));
  const oldId = member.cookies.get('JSESSIONID');
  const beforeLoginToken = member.token;
  const wrong = await member.request('/auth/login', { data: { account, password: 'Wrong-1234' }, json: true });
  check('错误密码使用统一失败响应', wrong.status === 401 && wrong.json.code === 40101);
  const authenticated = await member.request('/auth/login', { data: credentials(account.toUpperCase()) });
  check('登录成功且更换会话标识', authenticated.status === 302 && oldId !== member.cookies.get('JSESSIONID'));
  const center = await member.request('/user/center');
  check('个人中心显示本人昵称', center.status === 200 && center.text.includes('验收同学'));
  const oldCsrf = await member.request('/user/profile', { data: { nickname: '不应保存' }, token: beforeLoginToken, json: true });
  check('登录前的 CSRF 令牌已失效', oldCsrf.status === 403 && oldCsrf.json.code === 40301);
  const identity = await member.request('/api/session', { json: true });
  check('Session 接口不泄露密码或联系方式', identity.status === 200 && !('contact' in identity.json.data) && !identity.text.includes('password'));
  const own = await member.request('/api/user/profile', { json: true });
  check('本人可以查看自己的联系方式', own.status === 200 && own.json.data.account === account && own.json.data.contact === registration(account).contact);
  const other = new Client();
  await other.request('/register');
  check('第二个独立账号注册成功', (await other.request('/auth/register', { data: registration(secondAccount) })).status === 302);
  await other.request('/login');
  check('第二个账号登录成功', (await other.request('/auth/login', { data: credentials(secondAccount) })).status === 302);
  const otherProfile = await other.request('/api/user/profile', { json: true });
  const otherId = otherProfile.json.data.id;
  await member.request('/user/profile');
  const forged = await member.request('/user/profile', { data: { nickname: '越权修改', userId: String(otherId), role: 'ADMIN' }, json: true });
  check('资料接口拒绝伪造身份与角色', forged.status === 400);
  const contactProbe = await member.request('/api/user/profile?userId=' + otherId, { json: true });
  check('任意用户编号不能用于读取他人联系方式', contactProbe.json.data.id === own.json.data.id && !contactProbe.text.includes(registration(secondAccount).contact));
  const noToken = await member.request('/user/profile', { data: { nickname: 'CSRF' }, token: null, json: true });
  check('资料变更要求 CSRF', noToken.status === 403);
  const saved = await member.request('/user/profile', { data: { nickname: '资料已更新', contact: 'new-private-contact' } });
  check('本人资料保存成功', saved.status === 302 && saved.location.endsWith('/user/profile'));
  const updated = await member.request('/api/user/profile', { json: true });
  check('资料保存后从数据库读取新值', updated.json.data.nickname === '资料已更新' && updated.json.data.contact === 'new-private-contact');
  const otherUnchanged = await other.request('/api/user/profile', { json: true });
  check('修改本人资料不影响他人', otherUnchanged.json.data.nickname === '验收同学' && otherUnchanged.json.data.contact === registration(secondAccount).contact);
  const publicPage = await member.request('/');
  check('公开首页不包含联系方式', !publicPage.text.includes('new-private-contact') && !publicPage.text.includes(registration(secondAccount).contact));
  for (const slug of ['products', 'favorites', 'wanted', 'orders', 'reviews']) {
    const page = await member.request('/user/' + slug);
    const expected = slug === 'favorites' ? '还没有收藏好物' : slug === 'wanted' ? '还没有求购记录' : '该模块正在接入';
    check('本人入口可访问：' + slug, page.status === 200 && page.text.includes(expected));
  }
  await member.request('/user/profile');
  check('GET 不能退出登录', (await member.request('/auth/logout')).status === 405);
  check('无 CSRF 不能退出登录', (await member.request('/auth/logout', { data: {}, token: null, json: true })).status === 403);
  check('POST 正常退出登录', (await member.request('/auth/logout', { data: {} })).status === 302);
  check('退出后身份立即失效', (await member.request('/api/session', { json: true })).status === 401);
  check('未登录不能读取个人资料', (await member.request('/api/user/profile', { json: true })).status === 401);
  console.log(JSON.stringify({ result: 'PASS', mode, primaryAccount: account, raceAccount, passed: checks.length, checks }));
  process.exit(0);
} else {
  throw new Error('未知验收模式');
}
console.log(JSON.stringify({ result: 'PASS', mode, passed: checks.length, checks }));
