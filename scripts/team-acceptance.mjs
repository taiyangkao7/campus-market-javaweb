import fs from 'node:fs/promises';
import path from 'node:path';
import os from 'node:os';
import crypto from 'node:crypto';
import {fileURLToPath} from 'node:url';

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
export const CANDIDATE_PATH = 'docs/candidates/TEAM_CANDIDATE_20261130_MULTI_ACCOUNT.json';
export const CANDIDATE_ID = 'TEAM-20261130-MULTI-ACCOUNT';
const statuses = new Set(['PENDING', 'PASS', 'FAIL', 'BLOCKED']);
const sha = bytes => crypto.createHash('sha256').update(bytes).digest('hex');
const now = () => new Date().toISOString();
const assert = (condition, message) => { if (!condition) throw new Error(message); };
const compare = (a, b) => a < b ? -1 : a > b ? 1 : 0;
const escapeHtml = value => String(value).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));

export function normalizedHash(bytes) {
  try { return sha(new TextDecoder('utf-8', {fatal:true}).decode(bytes).replace(/^\uFEFF/, '').replace(/\r/g, '')); }
  catch { return sha(bytes); }
}

export function inventoryFingerprint(files) {
  return sha(JSON.stringify(files.map(file => [file.path, file.sha256])));
}

export async function inventory(project) {
  const files = [];
  async function visit(relative) {
    const target = path.join(project, relative);
    const stat = await fs.lstat(target);
    assert(!stat.isSymbolicLink(), `源码包含符号链接，停止核对：${relative}`);
    if (stat.isDirectory()) {
      for (const name of (await fs.readdir(target)).sort(compare)) await visit(relative + '/' + name);
    } else {
      assert(stat.isFile(), `不是普通源码文件：${relative}`);
      files.push({path:relative, sha256:normalizedHash(await fs.readFile(target))});
    }
  }
  for (const relative of ['src', 'scripts', '.mvn', 'pom.xml', 'mvnw', 'mvnw.cmd']) await visit(relative);
  return files.sort((a, b) => compare(a.path, b.path));
}

async function readJson(filename) {
  assert((await fs.stat(filename)).size <= 2 * 1024 * 1024, 'JSON文件超过2MiB，请核对是否选错文件。');
  try { return JSON.parse((await fs.readFile(filename, 'utf8')).replace(/^\uFEFF/, '')); }
  catch { throw new Error('JSON格式无效，请使用工具导出的原始回执。'); }
}

export async function verifySource(project) {
  const candidate = await readJson(path.join(project, CANDIDATE_PATH));
  assert(candidate.schemaVersion === 1 && candidate.candidateId === CANDIDATE_ID && Array.isArray(candidate.files), '候选清单不匹配。');
  const actual = await inventory(project);
  assert(candidate.files.length === actual.length, '源码文件数量与候选版不同，可能有缺失或额外文件。');
  for (let i = 0; i < actual.length; i++) {
    assert(candidate.files[i].path === actual[i].path && candidate.files[i].sha256 === actual[i].sha256,
      `源码与候选版不同：${actual[i].path}。请核对本机改动，不要直接覆盖。`);
  }
  const fingerprint = inventoryFingerprint(actual);
  assert(candidate.fingerprint === fingerprint, '候选清单自身不一致。');
  return {candidateId:candidate.candidateId, fingerprint, fileCount:actual.length, verifiedAt:now()};
}

export async function loadCases(project) {
  const cases = await readJson(path.join(project, 'scripts/team-acceptance-cases.json'));
  assert(Array.isArray(cases) && cases.length === 14 && new Set(cases.map(item => item.id)).size === 14, '验收步骤清单不完整。');
  return cases;
}

export function machineInfo() {
  return {fingerprint:sha(os.hostname().toLowerCase() + '\0' + os.platform() + '\0' + os.arch()), platform:os.platform(), arch:os.arch()};
}

function validateText(value, label, max, required = true) {
  assert(typeof value === 'string' && value.length <= max && !/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/.test(value), `${label}格式无效。`);
  assert(!required || value.trim().length > 0, `${label}不能为空。`);
}

function dateValue(value) {
  assert(typeof value === 'string' && /^\d{4}-\d\d-\d\dT/.test(value) && Number.isFinite(Date.parse(value)), '回执时间无效。');
  return Date.parse(value);
}

export function validateReceipt(receipt, cases, source) {
  assert(receipt.schemaVersion === 1 && ['member-draft', 'member-submitted'].includes(receipt.kind), '不是本轮成员回执。');
  validateText(receipt.runId, '回执编号', 100);
  assert(/^[A-Za-z0-9_-]+$/.test(receipt.runId), '回执编号无效。');
  validateText(receipt.member, '姓名', 40);
  assert(!/[\r\n]/.test(receipt.member), '姓名不能换行。');
  assert(['A','B','C'].includes(receipt.role), '组内角色必须是A、B或C。');
  assert(receipt.machine && /^[a-f0-9]{64}$/.test(receipt.machine.fingerprint), '本机标识缺失。');
  assert(receipt.sourceBefore?.candidateId === source.candidateId && receipt.sourceBefore?.fingerprint === source.fingerprint && receipt.sourceBefore?.fileCount === source.fileCount, '成员回执来自不同候选源码。');
  assert(dateValue(receipt.exportedAt) >= dateValue(receipt.sourceBefore.verifiedAt), '回执导出早于源码核对。');
  assert(dateValue(receipt.exportedAt) <= Date.now() + 120000, '回执时间超前，请检查电脑时钟。');
  assert(Array.isArray(receipt.cases) && receipt.cases.length === cases.length, '回执项目不完整。');
  assert(new Set(receipt.cases.map(item => item.id)).size === cases.length, '回执有重复项目。');
  const expected = new Set(cases.map(item => item.id));
  for (const item of receipt.cases) {
    assert(expected.has(item.id) && statuses.has(item.status), '回执有未知项目或状态。');
    validateText(item.note, '实际结果', 1500, item.status !== 'PENDING');
    validateText(item.evidence, '证据文件名', 240, ['PASS','FAIL'].includes(item.status));
  }
  return receipt;
}

async function outputFolder(project, prefix) {
  const parent = path.join(project, 'output/team-acceptance');
  await fs.mkdir(parent, {recursive:true});
  return fs.mkdtemp(path.join(parent, prefix + '-'));
}

export async function prepare(project, member, role) {
  validateText(member, '姓名', 40);
  assert(!/[\r\n]/.test(member), '姓名不能换行。');
  assert(['A','B','C'].includes(role), '组内角色必须是A、B或C。');
  const source = await verifySource(project);
  const cases = await loadCases(project);
  const receipt = {schemaVersion:1, kind:'member-draft', runId:crypto.randomUUID(), member:member.trim(), role,
    machine:machineInfo(), sourceBefore:source,
    cases:cases.map(item => ({id:item.id, status:'PENDING', note:'', evidence:''})), exportedAt:now()};
  const folder = await outputFolder(project, 'prepare-' + role);
  const data = JSON.stringify({receipt, definitions:cases}).replace(/</g, '\\u003c');
  const template = await fs.readFile(path.join(project, 'scripts/team-acceptance.html'), 'utf8');
  assert(template.split('/*__ACCEPTANCE_DATA__*/').length === 2, '回执页面模板无效。');
  await fs.writeFile(path.join(folder, '验收回执.html'), template.replace('/*__ACCEPTANCE_DATA__*/', () => data));
  await fs.writeFile(path.join(folder, 'source-check.json'), JSON.stringify(source, null, 2) + '\n');
  const guide = ['# 本机验收操作清单', '', `成员：${member.trim()}，角色：${role}。候选：${source.candidateId}。`,
    '打开同目录验收回执.html，逐项填写实际结果并下载JSON。把截图/日志放在下载JSON旁，回执内填写相对文件名。再用“提交填好的回执”核对源码并收集证据。',
    '默认全部待测。不要记录密码、恢复码、Cookie或联系方式，截图先脱敏。', ''];
  for (const item of cases) guide.push(`## ${item.id} ${item.title}`, '', `操作身份：${item.actor}。`, item.steps,
    '', '预期：' + item.expected, '', '截图及记录：' + item.screenshot, '');
  await fs.writeFile(path.join(folder, '操作清单.md'), guide.join('\n'));
  return {result:'PREPARED', folder, html:path.join(folder, '验收回执.html'), candidateId:source.candidateId, pending:cases.length};
}

function relativeEvidence(value) {
  assert(value && !path.isAbsolute(value) && !/^[A-Za-z]:/.test(value) && !value.includes('\\') && !value.split('/').some(p => !p || p === '.' || p === '..'), '证据需使用JSON旁的相对文件名，不能使用绝对路径或上级目录。');
  assert(['.png','.jpg','.jpeg','.webp','.txt','.log','.json'].includes(path.extname(value).toLowerCase()), '证据仅支持图片、TXT、LOG或JSON。');
  return value;
}

async function evidenceBytes(base, relative) {
  relativeEvidence(relative);
  const root = await fs.realpath(base);
  const resolved = await fs.realpath(path.join(base, relative));
  const rel = path.relative(root, resolved);
  assert(rel && !rel.startsWith('..' + path.sep) && rel !== '..' && !path.isAbsolute(rel), '证据路径超出回执目录。');
  const stat = await fs.stat(resolved);
  assert(stat.isFile() && stat.size > 0 && stat.size <= 20 * 1024 * 1024, '证据文件需为非空普通文件，且不超过20MiB。');
  return fs.readFile(resolved);
}

export async function submit(project, filename) {
  const source = await verifySource(project);
  const cases = await loadCases(project);
  const draft = validateReceipt(await readJson(filename), cases, source);
  assert(dateValue(source.verifiedAt) >= dateValue(draft.exportedAt), '电脑时钟早于回执导出，请校准后重新提交。');
  assert(draft.kind === 'member-draft', '请选择HTML刚导出的草稿JSON，已提交回执请直接交给组长。');
  assert(draft.machine.fingerprint === machineInfo().fingerprint, '请在生成该回执的原电脑上提交。');
  const evidence = [];
  for (const item of draft.cases) {
    if (!item.evidence.trim()) continue;
    const bytes = await evidenceBytes(path.dirname(filename), item.evidence.trim());
    evidence.push({caseId:item.id, path:'evidence/' + item.id + path.extname(item.evidence).toLowerCase(), sha256:sha(bytes), bytes});
  }
  const folder = await outputFolder(project, 'submitted-' + draft.role);
  try {
    await fs.mkdir(path.join(folder, 'evidence'));
    for (const item of evidence) await fs.writeFile(path.join(folder, item.path), item.bytes);
    const receipt = {schemaVersion:1, kind:'member-submitted', runId:draft.runId, member:draft.member.trim(), role:draft.role,
      machine:machineInfo(), sourceBefore:draft.sourceBefore, sourceAfter:source, exportedAt:draft.exportedAt, submittedAt:now(),
      cases:draft.cases.map(item => ({id:item.id, status:item.status, note:item.note.trim(), evidence:item.evidence.trim()})),
      evidence:evidence.map(item => ({caseId:item.caseId, path:item.path, sha256:item.sha256, sizeBytes:item.bytes.length})),
      basis:'Member-reported manual results; files present and hashed; no independent observation or signoff', finalAcceptanceReady:false};
    await fs.writeFile(path.join(folder, 'member-receipt.json'), JSON.stringify(receipt, null, 2) + '\n');
    await fs.writeFile(path.join(folder, '发给组长的说明.txt'), '请把本文件所在整个文件夹压缩给组长，保留member-receipt.json和evidence目录。不要只发JSON。\n回执为本人记录，仍需组长核对证据和交叉复测。\n');
    return {result:'SUBMITTED_FOR_REVIEW', folder, receipt:path.join(folder, 'member-receipt.json'), evidenceFiles:evidence.length, finalAcceptanceReady:false};
  } catch (error) { await fs.rm(folder, {recursive:true, force:true}); throw error; }
}

export async function inspectSubmitted(filename, cases, source) {
  const receipt = validateReceipt(await readJson(filename), cases, source);
  assert(receipt.kind === 'member-submitted', '请提供“提交”后生成的member-receipt.json，不能直接汇总草稿。');
  assert(receipt.sourceAfter?.candidateId === source.candidateId && receipt.sourceAfter?.fingerprint === source.fingerprint && receipt.sourceAfter?.fileCount === source.fileCount, '成员提交时源码不一致。');
  assert(dateValue(receipt.sourceAfter.verifiedAt) >= dateValue(receipt.exportedAt) && dateValue(receipt.submittedAt) >= dateValue(receipt.sourceAfter.verifiedAt), '成员提交时间无效。');
  assert(dateValue(receipt.submittedAt) <= Date.now() + 120000, '成员提交时间超前。');
  assert(receipt.finalAcceptanceReady === false && Array.isArray(receipt.evidence), '回执格式无效或擅自声明最终验收。');
  const byCase = new Map();
  for (const item of receipt.evidence) {
    assert(cases.some(test => test.id === item.caseId) && !byCase.has(item.caseId), '证据项目未知或重复。');
    assert(item.path === 'evidence/' + item.caseId + path.extname(item.path) && /^[a-f0-9]{64}$/.test(item.sha256), '提交证据路径或哈希无效。');
    const bytes = await evidenceBytes(path.dirname(filename), item.path);
    assert(bytes.length === item.sizeBytes && sha(bytes) === item.sha256, '证据丢失或提交后已变化，停止汇总。');
    byCase.set(item.caseId, item);
  }
  for (const item of receipt.cases) {
    assert(!['PASS','FAIL'].includes(item.status) || byCase.has(item.id), `${item.id}缺少实际证据文件。`);
    assert(Boolean(item.evidence) === byCase.has(item.id), `${item.id}证据记录不一致。`);
  }
  return receipt;
}

export async function collect(project, filenames) {
  assert(filenames.length === 3, '需选择A、B、C三份提交后的member-receipt.json。');
  const source = await verifySource(project);
  const cases = await loadCases(project);
  const receipts = [];
  for (const filename of filenames) receipts.push(await inspectSubmitted(filename, cases, source));
  assert(new Set(receipts.map(item => item.role)).size === 3, '三份回执必须分别来自A、B、C。');
  assert(new Set(receipts.map(item => item.member.toLocaleLowerCase())).size === 3, '三份回执姓名重复，请核对成员。');
  assert(new Set(receipts.map(item => item.machine.fingerprint)).size === 3, '本机标识重复，请核对是否使用了三台独立电脑。');
  assert(new Set(receipts.map(item => item.runId)).size === 3, '同一回执被重复使用。');
  const counts = {PENDING:0, PASS:0, FAIL:0, BLOCKED:0};
  for (const receipt of receipts) for (const item of receipt.cases) counts[item.status]++;
  const rows = cases.map(test => ({id:test.id, title:test.title, members:receipts.map(receipt => ({member:receipt.member, role:receipt.role, ...receipt.cases.find(item => item.id === test.id)}))}));
  const report = {schemaVersion:1, candidateId:source.candidateId, fingerprint:source.fingerprint, collectedAt:now(),
    result:counts.PASS === cases.length * 3 ? 'READY_FOR_LEADER_REVIEW' : 'INCOMPLETE', counts,
    members:receipts.map(receipt => ({member:receipt.member, role:receipt.role, machine:receipt.machine, submittedAt:receipt.submittedAt})), rows,
    sourceAndEvidenceHashesChecked:true, independentPhysicalMachinesVerified:false, finalAcceptanceReady:false,
    pending:['组长核对成员身份、截图/日志内容与真实三机环境','其他成员交叉复测缺陷','共享测试站部署与实际验收','按学校模板合并总报告并由组长签认']};
  const folder = await outputFolder(project, 'team-summary');
  await fs.writeFile(path.join(folder, 'team-summary.json'), JSON.stringify(report, null, 2) + '\n');
  const lines = ['# 三人验收回执汇总', '', `候选：${source.candidateId}；状态：${report.result}。`,
    `本人填报：通过${counts.PASS}，失败${counts.FAIL}，受阻${counts.BLOCKED}，待测${counts.PENDING}。`,
    '源码和所附证据文件哈希已核对。本机标识仅由主机名/平台生成，不证明物理三机；文字和截图仍待组长复核。最终验收未签认。', ''];
  for (const row of rows) {
    lines.push(`## ${row.id} ${row.title}`, '');
    for (const item of row.members) lines.push(`${item.role} ${escapeHtml(item.member)}：${item.status}。实际结果：${escapeHtml(item.note || '未填写')}。证据：${escapeHtml(item.evidence || '未提供')}。`, '');
  }
  lines.push('## 待实际完成', '', ...report.pending.map(item => '- [ ] ' + item), '');
  await fs.writeFile(path.join(folder, '三人验收汇总.md'), lines.join('\n'));
  return {result:report.result, folder, counts, finalAcceptanceReady:false};
}

function options(args) {
  const result = {receipt:[]};
  for (let i = 0; i < args.length; i += 2) {
    const key = args[i];
    assert(['--project','--member','--role','--receipt'].includes(key) && typeof args[i+1] === 'string' && !args[i+1].startsWith('--'), '参数无效。使用prepare、check、submit或collect命令。');
    if (key === '--receipt') result.receipt.push(args[i+1]);
    else { assert(result[key.slice(2)] === undefined, '参数重复。'); result[key.slice(2)] = args[i+1]; }
  }
  return result;
}

export async function main(args) {
  const [command, ...rest] = args;
  const config = options(rest);
  const project = path.resolve(config.project || path.join(scriptDir, '..'));
  if (command === 'check') return {result:'SOURCE_MATCH', ...await verifySource(project)};
  if (command === 'prepare') return prepare(project, config.member, config.role);
  if (command === 'submit') { assert(config.receipt.length === 1, '提交时请选择一份HTML导出的JSON。'); return submit(project, path.resolve(config.receipt[0])); }
  if (command === 'collect') return collect(project, config.receipt.map(file => path.resolve(file)));
  throw new Error('使用prepare、check、submit或collect命令；Windows可双击scripts/team-acceptance.cmd。');
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try { assert(Number(process.versions.node.split('.')[0]) >= 20, '此可选工具需要Node.js 20或以上；日常启动网站不需要Node。'); console.log(JSON.stringify(await main(process.argv.slice(2)))); }
  catch (error) { console.error('验收工具停止：' + error.message); process.exitCode = 1; }
}
