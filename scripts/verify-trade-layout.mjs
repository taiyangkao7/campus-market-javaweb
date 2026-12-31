// Uses an owned local test application; credentials are supplied through stdin and never reported.
import fs from 'node:fs/promises';
import path from 'node:path';
import assert from 'node:assert/strict';
import {pathToFileURL} from 'node:url';

let input='';for await(const chunk of process.stdin) input+=chunk;
const settings=JSON.parse(input);const base=new URL(settings.baseUrl);
assert.equal(base.protocol,'http:');assert.equal(base.hostname,'127.0.0.1');assert.equal(base.pathname,'/');
const modulePath=process.env.B_UI_PLAYWRIGHT_MODULE;
const {chromium}=await import(modulePath?pathToFileURL(path.resolve(modulePath)).href:'playwright');
const browser=await chromium.launch({headless:true,...(process.env.B_UI_BROWSER_CHANNEL?{channel:process.env.B_UI_BROWSER_CHANNEL}:{}),
  ...(process.env.B_UI_BROWSER_EXECUTABLE?{executablePath:process.env.B_UI_BROWSER_EXECUTABLE}:{})});
const checks=[];const issues=[];const pages=new Map();
const widths=[320,390,768,1280];
async function login(role) {
  const context=await browser.newContext({viewport:{width:390,height:844}});
  const page=await context.newPage();pages.set(role,page);
  await page.goto(new URL('/login',base).href);
  await page.getByLabel('账号',{exact:true}).fill('http_'+role);
  await page.getByLabel('密码',{exact:true}).fill(settings.password);
  await Promise.all([page.waitForURL('**/user/center'),page.getByRole('button',{name:'登录',exact:true}).click()]);
  return page;
}
async function audit(role,route,label) {
  const page=pages.get(role)||await login(role);
  for(const width of widths) {
    await page.setViewportSize({width,height:900});
    const response=await page.goto(new URL(route,base).href);assert.equal(response.status(),200);
    await page.locator('main section').first().waitFor();
    // Wait for stylesheets before measuring; cached and uncached page loads use the same checks.
    await page.waitForLoadState('load');
    const result=await page.evaluate(()=>{
      const root=document.querySelector('main section');const problems=[];
      const viewport=document.documentElement.clientWidth;
      const elements=[...root.querySelectorAll('h1,h2,p,time,label,input:not([type=hidden]):not([type=checkbox]),select,textarea,button,a.button')];
      for(const element of elements) {
        const r=element.getBoundingClientRect();if(r.width===0||r.height===0)continue;
        const tag=element.tagName.toLowerCase();const id=element.id||element.getAttribute('name')||tag;
        if(r.left< -1||r.right>viewport+1)problems.push({kind:'outside-viewport',element:id});
        if(['h1','h2','p'].includes(tag)&&element.scrollWidth>element.clientWidth+1)problems.push({kind:'clipped-text',element:id});
        if((['input','select','textarea','button'].includes(tag)||element.matches('a.button'))&&r.height<43)problems.push({kind:'small-control',element:id,height:Math.round(r.height)});
      }
      if(root.scrollWidth>root.clientWidth+1)problems.push({kind:'section-horizontal-overflow'});
      return {problems,sectionWidth:Math.round(root.getBoundingClientRect().width),viewport};
    });
    checks.push({label,role,width,...result});
    issues.push(...result.problems.map(problem=>({label,role,width,...problem})));
    if(width===390&&['waiting-seller','completed-buyer','received-reviews','product-moderation'].includes(label)) {
      const directory=path.join(settings.outputDirectory,'screenshots');await fs.mkdir(directory,{recursive:true});
      await page.screenshot({path:path.join(directory,label+'.png'),fullPage:true});
    }
  }
}
try {
  if(settings.phase==='waiting') {
    await audit('seller','/order/'+settings.order,'waiting-seller');
    await audit('buyer','/order/'+settings.order,'waiting-buyer');
    await audit('buyer','/order/'+settings.order+'/contact','contact');
    await audit('admin','/admin/trade/products/'+settings.product,'product-moderation');
    const page=pages.get('seller');await page.setViewportSize({width:390,height:844});
    await page.goto(new URL('/order/'+settings.order,base).href);
    const form=page.locator('form[action="/order/'+settings.order+'/appointment"]');
    await form.getByRole('button').click();
    assert.equal(await form.evaluate(form=>form.checkValidity()),false);
    assert.equal(new URL(page.url()).pathname,'/order/'+settings.order);
    await page.getByLabel('交接区域',{exact:true}).selectOption('990099');
    await page.getByLabel('交接楼栋',{exact:true}).selectOption('15');
    const [date,clock]=settings.futureTime.split('T');
    const [year,month,day]=date.split('-');
    await page.getByLabel('年',{exact:true}).fill(year);
    await page.getByLabel('月',{exact:true}).fill(month);
    await page.getByLabel('日',{exact:true}).fill(day);
    await page.getByLabel('交接时刻',{exact:true}).fill(clock.slice(0,5));
    await page.getByLabel('预约说明',{exact:true}).fill('浏览器填写检查，尚未提交');
    assert.equal(await form.evaluate(form=>form.checkValidity()),true);
    await page.locator('label[for="appointment-building"]').click();
    assert.equal(await page.locator('#appointment-building').evaluate(el=>document.activeElement===el),true);
    await page.locator('#appointment-area').focus();await page.keyboard.press('Tab');
    assert.equal(await page.locator('#appointment-building').evaluate(el=>document.activeElement===el),true);
    assert.ok(await page.locator('#appointment-building').evaluate(el=>parseFloat(getComputedStyle(el).outlineWidth)>=3));
    checks.push({label:'appointment-required-fields-and-label-focus',role:'seller',width:390,passed:true});
    const buyer=pages.get('buyer');await buyer.goto(new URL('/order/'+settings.order,base).href);
    const completion=buyer.locator('form[action="/order/'+settings.order+'/complete"]');
    await completion.getByRole('button').click();assert.equal(await completion.evaluate(el=>el.checkValidity()),false);
    await completion.getByLabel('我已收到商品，确认本次交易完成').check();
    assert.equal(await completion.evaluate(el=>el.checkValidity()),true);
    checks.push({label:'completion-checkbox-required',passed:true});
  } else if(settings.phase==='completed') {
    await audit('buyer','/order/'+settings.order,'completed-buyer');
    const buyer=pages.get('buyer');await buyer.setViewportSize({width:390,height:844});
    const form=buyer.locator('form[action="/order/'+settings.order+'/review"]');
    await form.getByRole('button').click();assert.equal(await form.evaluate(el=>el.checkValidity()),false);
    await buyer.getByLabel('评分',{exact:true}).selectOption('1');
    await buyer.getByLabel('评价内容',{exact:true}).fill(settings.reviewText);
    assert.equal(await form.evaluate(el=>el.checkValidity()),true);
    checks.push({label:'review-required-fields',passed:true});
  } else if(settings.phase==='reviewed') {
    await audit('buyer','/user/orders','orders');
    await audit('buyer','/user/reviews','sent-reviews');
    await audit('seller','/user/reviews/received','received-reviews');
    await audit('other','/seller/990001/reviews','public-reviews');
    await audit('admin','/admin/trade/reviews','review-management');
    await audit('admin','/admin/trade/reviews/'+settings.review,'review-evidence');
    const seller=pages.get('seller');await seller.goto(new URL('/user/reviews/received',base).href);
    assert.equal(await seller.getByText(settings.reviewText,{exact:true}).count(),1);
    await Promise.all([seller.waitForURL('**/user/reviews'),seller.getByRole('link',{name:'我发出的',exact:true}).click()]);
    assert.equal(await seller.getByText('还没有评价',{exact:true}).count(),1);
    await Promise.all([seller.waitForURL('**/user/reviews/received'),seller.getByRole('link',{name:'我收到的',exact:true}).click()]);
    assert.equal(await seller.getByText(settings.reviewText,{exact:true}).count(),1);
    checks.push({label:'sent-received-navigation',passed:true});
  } else if(settings.phase==='hidden') {
    await audit('seller','/user/reviews/received','hidden-received');
    await audit('admin','/admin/trade/reviews/'+settings.review,'hidden-evidence');
    const seller=pages.get('seller');
    assert.equal(await seller.getByText('该评价已被管理员屏蔽。',{exact:true}).count(),1);
    assert.equal(await seller.getByText(settings.reviewText,{exact:true}).count(),0);
    assert.equal(await pages.get('admin').getByText(settings.reviewText,{exact:true}).count(),1);
    checks.push({label:'hidden-body-not-exposed-to-seller',passed:true});
  } else if(settings.phase==='closed') {
    await audit('admin','/admin/trade/products','trade-management');
    await audit('admin','/admin/trade/products/'+settings.closedProduct,'closed-product');
  } else throw new Error('Unknown phase');
} catch(error) {
  issues.push({kind:'browser-step-failed',phase:settings.phase,
    detail:String(error.message).replaceAll(settings.password,'[redacted]').split('\n')[0]});
} finally {
  await browser.close();
  const report={phase:settings.phase,result:issues.length?'FAIL':'PASS',checks,issues,
    runtime:'owned headless Chromium; viewport simulation, not a physical phone',browserVersion:browser.version(),widths};
  const destination=path.join(settings.outputDirectory,settings.phase+'.json');await fs.mkdir(settings.outputDirectory,{recursive:true});
  await fs.writeFile(destination,JSON.stringify(report,null,2));
  process.stdout.write(JSON.stringify({phase:settings.phase,result:report.result,checks:checks.length,issues}));
  if(issues.length)process.exitCode=1;
}
