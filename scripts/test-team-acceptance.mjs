import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import {fileURLToPath} from 'node:url';
import {CANDIDATE_PATH, CANDIDATE_ID, inventory, inventoryFingerprint, verifySource, prepare, submit, collect,
  validateReceipt, loadCases, machineInfo, main} from './team-acceptance.mjs';

const source = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const hash = text => crypto.createHash('sha256').update(text).digest('hex');
async function fixture(action) {
  const parent = await fs.mkdtemp(path.join(os.tmpdir(), 'campus-b8-test-'));
  const project = path.join(parent, '含空格 工程');
  try {
    await fs.mkdir(project);
    for (const name of ['src','scripts','.mvn','pom.xml','mvnw','mvnw.cmd']) await fs.cp(path.join(source,name), path.join(project,name), {recursive:true});
    await fs.mkdir(path.dirname(path.join(project,CANDIDATE_PATH)), {recursive:true});
    const files=await inventory(project);
    await fs.writeFile(path.join(project,CANDIDATE_PATH), JSON.stringify({schemaVersion:1,candidateId:CANDIDATE_ID,files,fingerprint:inventoryFingerprint(files)}));
    await action(project,parent);
  } finally { await fs.rm(parent,{recursive:true,force:true}); }
}
async function draft(project, folder, role='B', member='合成成员B') {
  const sourceBefore=await verifySource(project);
  const definitions=await loadCases(project);
  const data={schemaVersion:1,kind:'member-draft',runId:crypto.randomUUID(),member,role,machine:machineInfo(),sourceBefore,
    cases:definitions.map(item=>({id:item.id,status:'PENDING',note:'',evidence:''})),exportedAt:new Date().toISOString()};
  const file=path.join(folder,'draft-'+role+'-'+data.runId+'.json');
  await fs.writeFile(file,JSON.stringify(data)); return {data,file};
}
async function save(file,data) { await fs.writeFile(file,JSON.stringify(data)); }
async function submitted(project,folder,role,status='PASS',sameMachine=false) {
  const {data,file}=await draft(project,folder,role,'合成成员'+role);
  for (const item of data.cases) { item.status=status; item.note=status==='PENDING'?'':'合成测试结果，非实际成员验收'; item.evidence=['PASS','FAIL'].includes(status)?'synthetic.txt':''; }
  await fs.writeFile(path.join(folder,'synthetic.txt'),'SYNTHETIC FIXTURE ONLY\n');
  await save(file,data); const result=await submit(project,file);
  const receipt=JSON.parse(await fs.readFile(result.receipt,'utf8'));
  if (!sameMachine) receipt.machine.fingerprint=hash('SYNTHETIC-MACHINE-'+role);
  await save(result.receipt,receipt); return result.receipt;
}

test('准备生成14项待测回执，源码和配置保持不变',()=>fixture(async(project)=>{
  await fs.writeFile(path.join(project,'.env.local'),'SENTINEL');
  const before=inventoryFingerprint(await inventory(project));
  const result=await prepare(project,'本人B','B');
  assert.equal(result.pending,14); assert.equal(result.result,'PREPARED');
  const html=await fs.readFile(result.html,'utf8'); assert.equal((html.match(/"status":"PENDING"/g)||[]).length,14);
  assert.equal(before,inventoryFingerprint(await inventory(project))); assert.equal(await fs.readFile(path.join(project,'.env.local'),'utf8'),'SENTINEL');
  assert.ok((await fs.readFile(path.join(result.folder,'操作清单.md'),'utf8')).includes('截图及记录'));
}));
test('BOM和CRLF不造成版本误判',()=>fixture(async(project)=>{
  const file=path.join(project,'pom.xml');const before=await verifySource(project);
  await fs.writeFile(file,'\uFEFF'+(await fs.readFile(file,'utf8')).replace(/^\uFEFF/,'').replace(/\r/g,'').replace(/\n/g,'\r\n'));
  assert.equal((await verifySource(project)).fingerprint,before.fingerprint);
}));
test('修改业务源码时拒绝准备',()=>fixture(async(project)=>{
  await fs.appendFile(path.join(project,'src/main/java/com/campus/market/CampusMarketApplication.java'),'\n// altered\n');
  await assert.rejects(prepare(project,'B','B'),/源码与候选版不同/);
  await assert.rejects(fs.access(path.join(project,'output')));
}));
test('新增或删除源码均拒绝版本核对',()=>fixture(async(project)=>{
  const file=path.join(project,'scripts/extra.mjs');await fs.writeFile(file,'// local'); await assert.rejects(verifySource(project),/数量/);
  await fs.unlink(file);await fs.unlink(path.join(project,'mvnw'));await assert.rejects(verifySource(project));
}));
test('缺失候选清单不会自行生成可信基线',()=>fixture(async(project)=>{
  await fs.unlink(path.join(project,CANDIDATE_PATH));await assert.rejects(prepare(project,'B','B'));
}));
test('拒绝空姓名、换行和未知角色',()=>fixture(async(project)=>{
  await assert.rejects(prepare(project,'','B'));
  await assert.rejects(prepare(project,'两\n行','B'));
  await assert.rejects(prepare(project,'B','D'));
}));
test('成员文字不能注入回执脚本',()=>fixture(async(project)=>{
  const result=await prepare(project,'</script><script>bad()</script>','B');const html=await fs.readFile(result.html,'utf8');
  assert.ok(html.includes('\\u003c/script>')); assert.equal((html.match(/<\/script>/g)||[]).length,1);
  assert.ok(html.includes('textContent'));
}));
test('姓名中的美元替换符保持原文，不能破坏页面数据',()=>fixture(async(project)=>{
  const member="$& $' $`";const result=await prepare(project,member,'B');const html=await fs.readFile(result.html,'utf8');
  const data=JSON.parse(html.match(/const data = (.*);\nconst \{receipt, definitions\}/)[1]);assert.equal(data.receipt.member,member);
}));
test('未执行项可提交，仍全部待测且不签认',()=>fixture(async(project,parent)=>{
  const {file}=await draft(project,parent);const result=await submit(project,file);
  const receipt=JSON.parse(await fs.readFile(result.receipt,'utf8'));
  assert.equal(receipt.cases.filter(item=>item.status==='PENDING').length,14);
  assert.equal(receipt.finalAcceptanceReady,false);assert.equal(result.evidenceFiles,0);
}));
test('通过项目必须有实际结果和证据文件名',()=>fixture(async(project,parent)=>{
  const {data}=await draft(project,parent);const cases=await loadCases(project);const source=await verifySource(project);
  data.cases[0].status='PASS';assert.throws(()=>validateReceipt(data,cases,source),/实际结果/);
  data.cases[0].note='合成结果';assert.throws(()=>validateReceipt(data,cases,source),/证据文件名/);
}));
test('拒绝重复、遗漏和未知回执项目',()=>fixture(async(project,parent)=>{
  const {data}=await draft(project,parent);const cases=await loadCases(project);const source=await verifySource(project);
  data.cases[0].id=data.cases[1].id;assert.throws(()=>validateReceipt(data,cases,source),/重复/);
  data.cases.pop();assert.throws(()=>validateReceipt(data,cases,source),/不完整/);
}));
test('受阻必须说明原因',()=>fixture(async(project,parent)=>{
  const {data,file}=await draft(project,parent);data.cases[0].status='BLOCKED';await save(file,data);
  await assert.rejects(submit(project,file),/实际结果/);
}));
test('只填写证据文件名但文件不存在不能提交',()=>fixture(async(project,parent)=>{
  const {data,file}=await draft(project,parent);Object.assign(data.cases[0],{status:'PASS',note:'合成',evidence:'missing.png'});await save(file,data);
  await assert.rejects(submit(project,file));
}));
test('证据不能越界或使用绝对路径',()=>fixture(async(project,parent)=>{
  const {data,file}=await draft(project,parent);
  for(const evidence of ['../outside.txt','/etc/passwd','C:/secret.txt','..\\outside.txt']) {
    Object.assign(data.cases[0],{status:'PASS',note:'合成',evidence});await save(file,data);await assert.rejects(submit(project,file),/相对文件名/);
  }
}));
test('符号链接不能把目录外文件作为证据',()=>fixture(async(project,parent)=>{
  const elsewhere=await fs.mkdtemp(path.join(os.tmpdir(),'campus-b8-outside-'));
  try {
    await fs.writeFile(path.join(elsewhere,'private.txt'),'outside');await fs.symlink(path.join(elsewhere,'private.txt'),path.join(parent,'link.txt'));
    const {data,file}=await draft(project,parent);Object.assign(data.cases[0],{status:'PASS',note:'合成',evidence:'link.txt'});await save(file,data);
    await assert.rejects(submit(project,file),/超出/);
  } finally { await fs.rm(elsewhere,{recursive:true,force:true}); }
}));
test('空证据和不支持的文件类型拒绝提交',()=>fixture(async(project,parent)=>{
  const {data,file}=await draft(project,parent);
  for (const evidence of ['empty.txt','active.html']) {
    await fs.writeFile(path.join(parent,evidence),'');Object.assign(data.cases[0],{status:'PASS',note:'合成',evidence});await save(file,data);await assert.rejects(submit(project,file));
  }
}));
test('提交复制实际证据并核对SHA256',()=>fixture(async(project,parent)=>{
  const {data,file}=await draft(project,parent);await fs.writeFile(path.join(parent,'result.txt'),'FIXTURE');
  Object.assign(data.cases[0],{status:'PASS',note:'合成结果',evidence:'result.txt'});await save(file,data);
  const result=await submit(project,file);const receipt=JSON.parse(await fs.readFile(result.receipt,'utf8'));
  assert.equal(receipt.evidence[0].sha256,hash('FIXTURE'));assert.equal(await fs.readFile(path.join(result.folder,'evidence/B8-01.txt'),'utf8'),'FIXTURE');
  assert.equal(receipt.finalAcceptanceReady,false);
}));
test('准备之后源码变化，提交被拒',()=>fixture(async(project,parent)=>{
  const {file}=await draft(project,parent);await fs.appendFile(path.join(project,'scripts/start.ps1'),'\n# altered');await assert.rejects(submit(project,file),/源码与候选版不同/);
}));
test('不能替另一台电脑提交草稿',()=>fixture(async(project,parent)=>{
  const {data,file}=await draft(project,parent);data.machine.fingerprint=hash('other');await save(file,data);await assert.rejects(submit(project,file),/原电脑/);
}));
test('时间超前和候选版本不一致均拒绝',()=>fixture(async(project,parent)=>{
  const {data,file}=await draft(project,parent);data.exportedAt=new Date(Date.now()+86400000).toISOString();await save(file,data);await assert.rejects(submit(project,file),/时间超前/);
  data.exportedAt=new Date().toISOString();data.sourceBefore.fingerprint=hash('other');await save(file,data);await assert.rejects(submit(project,file),/不同候选/);
}));
test('草稿不能直接当作已提交回执汇总',()=>fixture(async(project,parent)=>{
  const {file}=await draft(project,parent);await assert.rejects(collect(project,[file,file,file]),/提交.*member-receipt/);
}));
test('同一台电脑三份回执不能记成三机',()=>fixture(async(project,parent)=>{
  const files=[];for(const role of ['A','B','C'])files.push(await submitted(project,parent,role,'PASS',true));
  await assert.rejects(collect(project,files),/本机标识重复/);
}));
test('三份回执角色不能重复',()=>fixture(async(project,parent)=>{
  const files=[];for(const role of ['A','B','C'])files.push(await submitted(project,parent,role));
  const last=JSON.parse(await fs.readFile(files[2],'utf8'));last.role='B';await save(files[2],last);
  await assert.rejects(collect(project,files),/分别来自A、B、C/);
}));
test('同姓名或重复回执不能汇总',()=>fixture(async(project,parent)=>{
  const files=[];for(const role of ['A','B','C'])files.push(await submitted(project,parent,role));
  const last=JSON.parse(await fs.readFile(files[2],'utf8'));last.member='合成成员A';await save(files[2],last);
  await assert.rejects(collect(project,files),/姓名重复/);
}));
test('不同候选源码的回执不能混入',()=>fixture(async(project,parent)=>{
  const files=[];for(const role of ['A','B','C'])files.push(await submitted(project,parent,role));
  const last=JSON.parse(await fs.readFile(files[2],'utf8'));last.sourceAfter.fingerprint=hash('other');await save(files[2],last);
  await assert.rejects(collect(project,files),/提交时源码不一致/);
}));
test('已提交证据被修改或缺失时拒绝汇总',()=>fixture(async(project,parent)=>{
  const files=[];for(const role of ['A','B','C'])files.push(await submitted(project,parent,role));
  await fs.writeFile(path.join(path.dirname(files[1]),'evidence/B8-01.txt'),'TAMPERED');await assert.rejects(collect(project,files),/证据丢失或提交后已变化/);
}));
test('待测和受阻项目保持未完成，汇总列出对应成员',()=>fixture(async(project,parent)=>{
  const files=[];for(const [role,status] of [['A','PASS'],['B','PENDING'],['C','BLOCKED']])files.push(await submitted(project,parent,role,status));
  const result=await collect(project,files);assert.equal(result.result,'INCOMPLETE');assert.deepEqual(result.counts,{PENDING:14,PASS:14,FAIL:0,BLOCKED:14});
  const report=JSON.parse(await fs.readFile(path.join(result.folder,'team-summary.json'),'utf8'));assert.equal(report.rows[0].members.length,3);assert.equal(report.finalAcceptanceReady,false);
}));
test('失败项目不能汇总成通过',()=>fixture(async(project,parent)=>{
  const files=[];for(const [role,status] of [['A','PASS'],['B','PASS'],['C','FAIL']])files.push(await submitted(project,parent,role,status));
  const result=await collect(project,files);assert.equal(result.result,'INCOMPLETE');assert.equal(result.counts.FAIL,14);
}));
test('全员填报通过仍只进入组长复核，不能自动签认或证明物理三机',()=>fixture(async(project,parent)=>{
  const files=[];for(const role of ['A','B','C'])files.push(await submitted(project,parent,role));
  const result=await collect(project,files);const report=JSON.parse(await fs.readFile(path.join(result.folder,'team-summary.json'),'utf8'));
  assert.equal(result.result,'READY_FOR_LEADER_REVIEW');assert.equal(result.finalAcceptanceReady,false);assert.equal(report.independentPhysicalMachinesVerified,false);assert.equal(result.counts.PASS,42);
}));
test('拒绝未知CLI参数和不足三份回执',()=>fixture(async(project)=>{
  await assert.rejects(main(['check','--project',project,'--bad','x']),/参数无效/);
  await assert.rejects(collect(project,[]),/三份/);
}));
