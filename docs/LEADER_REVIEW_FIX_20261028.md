# 2026年10月28日组长审核问题修复

## 基线与暂存工作

审核基线：campus-market_team_handoff_latest_20261027.zip，SHA256为513232cc3b487f378743cb13ffca8a7bf30c596bd0bddff60b03aa5792453487。原包和GROUP_LEADER_REPORT_20261027.md原汇报文字保持不变，本次另交修正版。

今天另行开发的campus-market_trade_management_20261028.zip，SHA256为703b65824b7fe86bf10eee039f9a72cf3b187b1b6aa5cdde0d2bf8f16e117108，按用户要求暂存。它尚未合入本次修复；重新接续该分支时必须先合并两项修复并登记其新增MySQL测试，不能把该旧更新包再覆盖到本修正版。

## 组长独立反馈（用户转述）

订单、预约和评价已落地；两个合并阻塞项是卖家删除已售商品后其评价退出公开列表/均分，以及新增MySQL测试未登记导致构建成功但打包被拦。组长独立复核为常规309通过/106条件跳过、MySQL130通过、12条迁移升级15条通过，并跑通真实交易流程。

上述为组长的独立审核结果，不记作本轮助手新执行的检查。组长明确仅审核，尚未合入本地主工程或更新测试站；三人联调仍待完成。

## 修复一：删除商品不能消除差评

ReviewRepository公共评价和均分共用的查询条件不再按products.deleted_at排除已完成交易。卖家仍可按原规则从本人商品中逻辑删除已售商品，公开商品详情继续不可访问；评价列表、评价总数、均分和商品详情的卖家评价概览不因此改变。旧数据中已删除商品的合法评价也自动重新纳入，无需改表或手工补数据。

已屏蔽评价、非已完成订单、审核不通过商品和停用卖家的原过滤规则继续保留。管理员仍可依据原因屏蔽已删除商品对应的评价，原文、订单历史及审计保留。没有授予卖家隐藏评价的权限。

原测试错误地把“删除商品排除评价”作为正确预期；本轮纠正，并新增真实HTML删除场景：同一卖家5星与1星，删除1星对应已售商品后仍有两条评价且均分3.0；管理员随后屏蔽才变为一条、均分5.0，同时保留原文证据。测试同时覆盖已软删除历史数据。

## 修复二：新增MySQL测试漏登记

scripts/build-evidence.ps1补登记OrderWorkflowMySqlIntegrationTest(b3.mysql)、TradeCompletionFeaturesMySqlIntegrationTest和AppointmentBuildingMigrationMySqlTest(b456.mysql)、ProductBuildingMySqlIntegrationTest(building.mysql)、ReviewEntryMySqlIntegrationTest(review.entries.mysql)。原四类登记保留。

仅允许精确类名、精确JUnit“系统属性不存在”原因、整套测试条件跳过；跳过数仍单独记录，不当作通过。未知套件、手工Disabled、错误原因、部分跳过、失败/错误、空套件、缺失或过期报告、过期JAR继续拒绝。

新增scripts/test-build-evidence.ps1，扫描源码的条件测试逐一核对登记并验证上述拒绝场景。使用PowerShell执行即可，不依赖Pester；人工构造报告只用于检查守卫，实际发布包另以真实构建验证。

## 合并与范围

不新增或改写迁移，继续15条、最高V013；不改C统计、举报处理，不发布或改写共享站。修复源码差异见docs/integration/LEADER_REVIEW_FIX_FROM_20261027.json及.diff。组长先在独立目录复核，再与自己的最新主工程合并。本包不含个人配置、业务数据库、上传图片或编译产物。

2026-10-29后续：此历史修复已与交易处置列表整合，当前范围和安装方式见UPDATE_20261029.md。原2026-10-28独立修复包仍保持不变。
