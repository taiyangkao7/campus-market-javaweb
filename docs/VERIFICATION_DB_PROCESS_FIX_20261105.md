# 本轮验证记录：2026-11-05

## 本轮实际执行

环境：Linux云容器，JDK25.0.2、Maven3.9.11、MySQL8.0.46、PowerShell7.5.4。测试连接隔离临时数据库，未访问用户业务数据库。Mockito使用云环境专用javaagent启动参数，未改工程pom。

| 验证 | 结果与范围 |
|---|---|
| clean verify | 505总计：372通过、133条件跳过、0失败、0错误 |
| MySQL业务 | 153通过 |
| 真实HTTP流程 | 1通过，20阶段及两次应用重启；与业务共154项 |
| 新增进程图逻辑 | 12项通过，使用Mockito构造原生API快照，不等于实际Windows进程 |
| 新增目录逻辑 | 6项通过，含注入短暂/持续文件占用，不等于Windows锁实测 |
| 新增结果证据逻辑 | 4项通过 |
| 回执工具 | 30项 |
| PowerShell入口 | 14项模拟报告检查，PowerShell7/Linux |
| 打包护栏 | 25项；发布归档及内嵌源码一致性核对 |
| 发布运行冒烟 | 解包后preview H2启动，首页、登录、商品列表HTTP200 |

最终机器记录见 docs/test-evidence/db-process-20261105/DELIVERY_VALIDATION.json。安装器检查数量以该记录和installer-checks.log为准。

## 原生进程阻塞

本环境os.getpid()与/proc进程表不在相同PID命名空间，Java ProcessBuilder和ProcessHandle不能互相验证身份。第一次真实进程检查失败并保留记录。未降低归属检查、未把真实重启标为通过；状态 BLOCKED_BY_SANDBOX_PROCESS_METADATA。可选NativeOwnedProcessProbe已随源码提供，但实际Windows服务识别、完整退出和两次数据库重启仍为PENDING。

## 组长上一轮结果（历史，非本轮重跑）

HTTP20阶段和页面65项通过；仅设置DB账号即可传给Flyway。Windows数据库重启因启动父PID被误当实际服务PID而失败，清理也受文件占用影响。上一轮常规350通过、133跳过；MySQL业务/HTTP/性能/页面共156通过，数据库重启1失败。这些历史通过项不与本轮154项相加，也不计为新候选Windows重启通过。

## 验收状态

本轮未重新执行真实浏览器65项/性能专项；其生产代码不变，保留组长历史结果。手机Edge及OPPO拍照保存为用户人工反馈通过；三台实体机器联调未完成。没有合并主工程、部署测试站或签整体验收。Windows补测步骤和预期见 DB_PROCESS_FIX_20261105.md。
