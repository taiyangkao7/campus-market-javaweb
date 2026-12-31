# 交易页面窄屏与表单改进

本轮基于campus-market_db_restart_20261101.zip继续开发。新增独立trade.css，只作用于订单、评价和交易处置页面的trade-page区域；共享app.css、前台商品查询、登录页和后端交易权限/状态逻辑沿用原实现。仍15条迁移、最高V013。

## 页面变化与人工测试

| 改动 | 入口 | 对应操作与预期 |
| --- | --- | --- |
| 订单表单尺寸和间距 | 我的订单→待交接详情 | 区域、1—15栋、时间及原因输入分行，输入框/选择框/按钮至少44像素高；窄屏不横向超出 |
| 完成确认 | 待交接买家订单 | 未勾选“已收到商品”时浏览器阻止提交；点击文字可勾选；勾选后仍由本人决定是否确认完成 |
| 评价填写 | 已完成买家订单 | 评分和正文分行，空表单不能提交；长正文正常换行 |
| 长标题和记录 | 我的订单、详情、发出/收到/公开评价 | 长英文标题、长评价和处置原因可换行，不用横向拖动阅读 |
| 管理处置 | 个人中心→交易处置/评价管理 | 筛选框、处置原因和按钮适应窄屏，长商品名称和评价证据完整显示 |
| 键盘操作 | 订单预约表单 | 点击标签可定位选择框，Tab切换时有清晰焦点边框 |

更新后先Ctrl+F5，再从已有入口测试，无新增导航菜单。已完成订单仍不提供预约表单；已经评价的订单不重复提供评价表单；被屏蔽的评价本人只显示状态，管理员证据页保留原文。

真实浏览器对旧样式复测时，楼栋/区域选择框约22像素高、部分原因输入框约31像素高；在4种宽度检查中记录44条控件高度不足。这是同一控件在不同页面/宽度的检查记录，不是44个独立功能缺陷。修正后以320、390、768、1280像素复测。

## 自动浏览器检查范围

新增TradeLayoutMySqlTest及verify-trade-layout.mjs，复用既有20阶段真实HTTP交易流程，在待交接、完成待评价、已评价、屏蔽后和管理关闭5个节点调用自建浏览器。

每个节点使用合成账号真实登录，检查实际Thymeleaf页面。15组页面/状态分别按4种宽度测量，共60组布局检查，另有5项浏览器交互：预约必填和标签/键盘焦点、完成确认框必填、评价必填、发出/收到切换、屏蔽后正文隔离，总计65组记录。

检查包含页面和文字是否超宽、控件高度、按钮、长标题与249字符评价样本。浏览器确实点击、填写和切换；为避免改变后续HTTP流程，预约、完成和评价的浏览器检查只验证必填拦截和填写有效性，实际成功写入仍由复用的真实HTTP请求执行。不能把它说成所有交易按钮均由浏览器点击成交。

这属于桌面Chromium窄屏模拟，不等于真实Android/iPhone、Safari、相机或三台电脑的验收。只给B页面增加局部样式，没有改写审核、联系人、取消、完成、评价或屏蔽规则。

## 可选：组员复现自动检查

日常使用网站无需安装浏览器测试依赖。自动复现需JDK25、Node.js 20以上、Playwright和本机MySQL独立空库campus_market_b_http_test。普通数据、.env.local和8081网站不用于造样本。

先在MySQL查询窗口创建独立空库并给自己的测试账号授予该库迁移和读写权限。PowerShell终端中可将依赖安装到工程的临时目录：

```powershell
Set-Location -LiteralPath 'D:\javaweb大作业\campus-market'
npm install --prefix .\.run\trade-ui playwright@1.62.1
$env:DB_USERNAME = '你自己的独立测试账号'
$testSecret = Read-Host '独立测试账号密码' -AsSecureString
$testCredential = New-Object System.Management.Automation.PSCredential($env:DB_USERNAME, $testSecret)
$env:DB_PASSWORD = $testCredential.GetNetworkCredential().Password
powershell -ExecutionPolicy Bypass -File .\scripts\verify-trade-layout.ps1 -DbPort 3306
Remove-Item Env:DB_PASSWORD
```

默认启动工具自己的Edge会话，普通浏览器窗口和用户日常账号不参与。可用-BrowserChannel chrome或指定-BrowserExecutable；Playwright不在默认临时目录时传-PlaywrightModule。需要自带Chromium时，按所安装Playwright版本的说明安装对应浏览器。

报告为target/trade-layout/result.json及waiting、completed、reviewed、hidden、closed五个JSON。入口结束时会将本轮JSON和文字日志另存到output/trade-layout-history下的独立目录，便于保留每次结果。正式通过须Maven成功、每个阶段PASS、issues为空、共65组记录。密码通过子进程stdin传递，不写报告或命令行。工具生成的合成账号由其自动登录并清理。浏览器检查默认条件跳过，构建守卫已登记b.layout.mysql。

## 人工截图节点

1. 手机或浏览器窄屏打开待交接订单，截区域/15栋/时间表单，保留订单编号，记“订单窄屏表单”。
2. 买家完成后截评价填写界面，写明评分和正文是否方便填写，记“评价填写”。
3. 截卖家“我收到的”和管理员处置界面，核对长文字、屏蔽状态和按钮，分别记“收到评价”“管理处置”。

截图放在本轮本人验收记录的对应行后，记录候选ZIP、姓名、时间、预期和实际结果；不要回传密码、恢复码或私人联系方式。本轮完成清单见DELIVERY_CHECKLIST_TRADE_UI_20261101.md。
