# 最新源码包运行说明

当前为2026-10-27订单、楼栋、评价入口完整源码交接版；最高迁移V013，共15条。旧部署版说明另存 history/DEPLOYMENT_before_latest_20261027.md，不作为当前功能或迁移数量依据。

## 运行环境

JDK25.0.2、Maven Wrapper3.9.11、MySQL8.0.46，业务时区Asia/Shanghai。运行前使用IDEA打开包含pom.xml的campus-market目录；PowerShell也应位于此目录。

```powershell
.\mvnw.cmd clean verify
```

上式下载依赖、构建并执行默认测试，特定环境专项默认条件跳过；详细范围见VERIFICATION_20261027.md。

## MySQL持久化

先启动自己的MySQL服务，准备campus_market数据库（参考database/00-create-database.sql）和具有该库业务与迁移所需权限的应用账户。

没有.env.local时，复制样例并填写本机DB_HOST、DB_PORT、DB_NAME、DB_USERNAME、DB_PASSWORD：

```powershell
Copy-Item -LiteralPath '.\.env.example' -Destination '.\.env.local'
notepad .\.env.local
```

已有配置则保留并核对；然后启动：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\start.ps1 -Profile mysql -Port 8081
```

看到Started CampusMarketApplication才表示成功，保持终端打开，访问http://127.0.0.1:8081/；Ctrl+C停止应用。注册使用自己的账户，管理员权限由团队维护人员配置；源码包不包含固定账号密码。

## 临时页面预览

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\start.ps1 -Profile preview -Port 8081
```

使用内存H2，停止后数据清空。正式数据需用MySQL模式。没有商品时需发布、审核，不自动复制原电脑测试数据。

## 升级与保留资料

已有数据库先备份，停旧应用，独立解压新源码并配置原数据库。Flyway校验并执行缺少的迁移。V011管理审计、V012预约楼栋、V013商品楼栋；评价入口更新没有新迁移。不得为了通过启动而删除迁移历史或改写已执行文件。同号不同内容先核对共同基线。

真实.env.local、业务数据库和图片未随包发送。复用原业务数据库时，需要接收方另外保留其对应上传目录。旧商品/预约缺楼栋时仍为空；已完成订单只展示历史，不再提供预约修改表单。

## 常见问题

- Communications link failure / Connection refused：先确认MySQL已启动并监听配置端口，再核对主机与配置；本次用户已启动MySQL并成功运行。
- 8081已占用：停止旧应用，或启动参数更换Port并访问相同端口。
- 新测试引用旧方法、页面旧版本：核对当前pom.xml所在目录，运行mvnw.cmd clean再启动。
- 迁移校验失败：保留日志，对照迁移历史与文件校验和协调修复。
- 没有“评价管理”：需使用有效管理员账号登录，在个人中心查看入口。
- 统计测试在凌晨因固定当天时间种子失败：见验证记录中的既有测试时间依赖，交由统计模块维护者处理。

本包提供本地开发运行，不代表共享站点或课程最终验收已完成。
