# 三人共享测试网站

2026-10-13。用户选择电脑保持开机、内网穿透，随后明确改为三个账号密码访问，并要求三个校园集市 ADMIN 账号。当前以 Caddy 三账号保护入口连接 Cloudflare Quick Tunnel；不开放匿名直达测试站。

## 访问方式

组员打开共享 HTTPS 网址，浏览器先提示输入访问账号和密码；通过后进入校园集市，在网站登录页再使用同一账号及初始密码登录。三个账号为 `taiyangkao`、`ladao`、`yangguoshi`；按用户要求使用相同的生成密码，并已在当前共享数据库授予 ADMIN 角色。

密码只保存在本机 `.run/shared-site/access-accounts.txt`，配置和 BCrypt 哈希位于 `.run/shared-site/access.json`，均不进入源码包。校园账号初始化后的三个恢复码另存于本机迁移目录，由各人分别保管，不要上传截图。

入口登录只允许查看共享站点，不代替网站 Session 或业务权限检查。2026-10-25 已整合商品审核、公告管理、用户启停和统计；完整订单、举报处理与管理强制下架仍待接入，具体见 C_LOCAL_INTEGRATION.md。后续在网站内修改校园账号密码不会同步修改外层入口密码。

## 启动与查看

当前组长电脑已配置独立的持久化 MySQL（127.0.0.1:33308），没有修改原 MySQL80 服务。当前预览的八张业务表已保全迁入；原四个演示用户、24 件商品、27 条收藏、3 条公告及字典数据保留，再创建三个 ADMIN。本机凭据位于 .env.local 与 .run/shared-mysql，数据目录为 .run/shared-mysql/data；这些不是可删除的临时测试产物，不进入源码包。

重启电脑后，在源码工程根目录启动整套协作站（部署 ZIP 内先解压 source/campus-market-starter.zip，再进入该源码目录）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-team-site.ps1
```

该命令启动本机持久化 MySQL、已验证 JAR、三账号保护入口和穿透。首次在其他电脑执行只会建立其独立数据库，不复制组长数据库或管理员密码；三个校园 ADMIN 是此次受控初始化创建的，不随源码自动生成。

直接使用可执行部署包时，可先运行 shared-mysql.ps1，再在一个终端运行 start-release.ps1 -Profile mysql，在另一终端运行 share-site.ps1；start-team-site.ps1 的构建发布功能需要完整源码工程。

如果本机网站已经由其他方式启动，只需启动保护与穿透：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\share-site.ps1
```

初次需要 Cloudflare/Caddy 官方客户端，安装器核对官方 GitHub 发布的 SHA256，二进制保存在 .tools，不放进源码包。分享脚本只接受本机 HTTP 根地址，先检查保护网关匿名请求为 401，才把该网关连接到公网；不直接分享裸应用或 MySQL 端口。

查看当前网址和进程状态：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\share-site.ps1 -Action Status
```

停止分享：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\share-site.ps1 -Action Stop
```

停止分享会停止连接守护、穿透与访问保护，不停止网站或清空数据库。脚本核对本项目 PID、程序路径和启动时间后才操作。查看状态中的 running 只表示本机穿透进程存活；ready 读取 cloudflared 的本机 /ready 实时检查，connectionState 还会区分 address-changed、waiting-network、reconnecting 等情况，不再凭历史连接成功日志判断在线。若进程由管理员窗口启动、当前窗口无法读取详情，则 running 为 null、processDetailsReadable 为 false；请在原管理员 PowerShell 中执行启动、发布或停止命令。

分享启动后会启动本项目的后台连接守护，约每 10 秒执行一次检查（网络探测可能增加时间）。网卡地址变化或穿透进程退出时，重新读取当前地址并建立受三个账号保护的连接；短暂断线先让 cloudflared 自行恢复，持续失败约 90 秒或明确过期才受控重建。失败后按 30/60/120/240/300 秒退避，避免不停创建域名；网络暂时不可用时等待恢复。公网探测自身超时不会单独触发重建。守护进程不自动重启应用或数据库，也不是 Windows 开机服务。

同一时刻只允许一个分享命令更改连接，守护与人工启动共用文件锁。每次创建公网连接前检查本机网关必须返回带 CampusTeam 认证要求的 401；若该保护失效，会停止本项目连接并等待修复，不会改为直接分享 8080。守护日志位于 .run/shared-site/supervisor.log，健康状态位于 health.json。

2026-10-19 补充：遇到 Cloudflare 1033 时，先检查 connectionState；network-error 表示程序仍在运行，但从未成功连到 Cloudflare，不能把已分配的网址当作可用。检查日志中的 TLS handshake、DialContext 和 DNS 错误；仅重新构建 Java 工程不会恢复这条网络连接。[Cloudflare 官方排查说明](https://developers.cloudflare.com/tunnel/troubleshooting/)。

本机最初默认路由经过 zlcloud 虚拟网卡，发生握手中断；绑定 WLAN 后连接恢复。随后切换网络，WLAN 地址变化，旧连接仍绑定已经不存在的地址，日志报 bind: The requested address is not valid in its context，造成第二次 1033。现在守护会比较已绑定地址与网卡当前地址，修复这类运行中的地址变化。分享脚本保留可选的网卡参数：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\share-site.ps1 -EdgeInterface WLAN
```

这项设置保存在本机 settings.json 中，后续普通启动和 -Publish 会继续使用；每次新建连接重新读取网卡的当前 IPv4 地址，运行中也持续检测。其他电脑请填写其真实联网网卡名称；没有可用地址时脚本等待网络恢复。此参数只设置本项目穿透连接，不修改 Windows 路由、DNS、代理配置或防火墙。

连接通过公网 401 身份验证检查后，最新地址写入 .run/shared-site/current-url.txt，并同步更新三个本机账号说明文件。重新建立 Quick Tunnel 仍可能换域名，必须把新网址发给组员；Cloudflare 旧域名上的 1033 页面无法由本机脚本跳转到新域名。需要保留固定网址时需另配正式隧道和域名，当前临时方案没有在线保证。

此次更新不需要重新构建 Java 工程：在原管理员 PowerShell 执行 share-site.ps1 即可更换失效连接并启动守护；之后仍使用 start-team-site.ps1 启动整套网站，修改业务代码时使用 -Publish。

停止整套协作站（保留数据库文件）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-team-site.ps1 -Action Stop -StopDatabase
```

## 改进如何展示给组员

网页内容由本机正在运行的网站提供。改完源码后发布：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-team-site.ps1 -Publish
```

该命令先运行 mvnw verify，失败时保留原网站；成功后复制新版 JAR 并重启网站，同时发布对应的最新源码包。MySQL 保留运行，保护入口配置有变化时会更新；仍有效的穿透继续使用，已失效的穿透重新建立。网站恢复后组员刷新网址即可看到改进；旧 Session 会因应用重启而需要重新登录，账号和数据保留。前端样式和模板也随新包发布，避免页面与后端版本不一致。

## 页面加载优化（2026-10-14）

CSS、JavaScript 和静态图片带内容版本号，允许浏览器私有缓存 24 小时；修改文件后 URL 随内容变化，不需要让组员手动清缓存。网关和应用均支持文本压缩，首页及登录背景图片改为像素一致的无损 WebP，商品图片延迟加载。页面、登录状态、API、下载页和源码包仍不缓存，权限检查继续读取当前账号状态。

商品列表的收藏数查询改为按商品索引计数；侧栏公告仅取最近三条，避免每次读取完整公告正文和总条数。没有缓存商品审核状态、账号角色或联系方式。

本机同一数据库、同一浏览器窗口尺寸的对比中，首页首次传输约从 2.31 MB 降至 1.66 MB，重复访问从 2.31 MB 降至 4.85 KB；商品列表重复访问从约 74 KB 降至 4.73 KB。这是浏览器传输量，不代表公网延迟同比下降；穿透网络仍会影响实际等待时间。原始证据位于 output/performance，测量脚本为 scripts/measure-page-performance.mjs，仅在组长电脑读取私密共享账号配置，不输出密码或 Cookie。

验证：mvnw clean verify 的 105 项测试通过；独立本机网关及实际公网的三管理员下载与权限验证分别 42 项通过。缓存测试覆盖版本化样式、图片响应、私有缓存以及登录/API/下载鉴权的 no-store。一次公网浏览器测量中，首页首次加载约 3.41 秒，重复访问约 0.43 秒；商品列表重复访问约 0.54 秒，公告列表约 1.26 秒。这些是当次网络条件下的结果，不是响应时间保证。

## 组员随时下载最新源码

2026-10-14 增加 `/team-downloads/` 下载页，随后补充顶部导航「源码下载」和个人中心同名卡片。三个账号 `taiyangkao`、`ladao`、`yangguoshi` 必须在校园集市登录，且数据库中的角色仍为 ADMIN、账号启用、会话凭据版本有效，才能看到入口及下载。其他管理员、普通用户和访客均不可见，也不能直接输入下载 URL 绕过。

下载页、latest.json、各版本 ZIP 都在 Caddy 三账号验证之后，通过 [forward_auth](https://caddyserver.com/docs/caddyfile/directives/forward_auth) 调用应用 `/internal/team-download-access` 核对当前 Session 和数据库账号名单；没有校园会话时跳转登录页，越权返回 403，退出/停用/角色变更或密码重置后立即失去访问资格。名单使用账号而非昵称，客户端参数不参与授权。其他电脑的默认启动不显示入口，只有协作站专用启动开启。

页面显示版本、北京时间更新时间、测试数量、文件大小、SHA256。每 60 秒刷新一次，下载链接使用固定 SHA256 版本目录，更新过程中旧链接仍可用；不提供目录浏览。`latest.json` 提供相同版本信息，不含本机路径、账号或凭据。

每次执行上面的 `start-team-site.ps1 -Publish`，会自动构建、测试并生成白名单源码包，再原子更新下载页。只有已验证构建与当前运行 JAR 一致时才允许发布源码。普通保存代码不会发布；测试失败时保持原网站和原下载包。源码 ZIP 仅含 src/docs/scripts/database/.mvn 与指定根文件，不含 .env.local、.run、数据库、上传文件、密码或恢复码。旧源码版本保留在本机 downloads 目录，清理前需确认没有组员使用；不要清理 .run/shared-mysql/data。

组员下载后先保存或提交自己开发中的代码，将新版解压到另一目录，对比后合并。下载包不会自动同步、覆盖组员电脑上的修改；组员自己的数据库配置和数据也不会随组长网站变化。

源码包下载验证：`node scripts/verify-source-download.mjs <当前共享网址>`，使用本机私密凭据测试匿名拦截、三账号下载、字节数和 SHA256、错误路径及目录限制；不会输出密码。独立更新源码页可运行 `scripts/publish-source-download.ps1`，仍会核对已验证构建及实际运行进程；通常直接使用统一的 -Publish 即可。

若只交付最新本地源码、暂不部署网站，可在已完成 `mvnw.cmd verify` 后运行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\publish-source-download.ps1 -SourceOnly
```

此模式仍检查构建及测试报告，只更新下载 ZIP、版本元数据和下载页，不启动/重启应用、数据库、网关或穿透。下载页明确标注“最新本地整合源码，尚未同步部署网站”，元数据记为 `publicationMode=source-only`、`runningSiteVerified=false`，不声称与在线功能一致。网站和下载网关需处于运行状态，组员才能通过原有管理员权限下载；本站未运行时只能先准备下载文件。默认不传 SourceOnly 时仍严格要求正在运行的 JAR 与已验证构建一致。

更新时保持穿透程序运行，把新版网站重新启动到同一 8080 端口。短暂重启期间可能显示连接错误，网站恢复后组员刷新原网址即可。无需每次改代码都重新建穿透。

当前协作站使用 MySQL，不再使用内存 preview。若另行启动 preview，它仍会在重启后清空数据，不能与协作站混用。不要把本地地址 127.0.0.1 发给组员，它指向各自电脑。

## 保持可访问

- 本机保持开机、联网且不进入睡眠，校园集市和 cloudflared 都要运行；锁屏不会主动停止这两个程序。
- Quick Tunnel 适合开发测试，不保证全天在线；重新创建时生成新域名，需重新把网址发给组员。没有配置自动开机启动或修改系统睡眠设置。
- 本次只代理网站 HTTP 服务，不分享 MySQL 端口或项目目录；不关闭 CSRF 或后端权限检查。
- 需要固定网址和长期托管时，另配置正式 Cloudflare Tunnel/域名或云服务器，不能把临时链接当作正式部署。

官方说明：[Quick Tunnels](https://developers.cloudflare.com/tunnel/get-started/quick-tunnels/)、[Cloudflare 下载](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/downloads/)、[Caddy 账号密码保护](https://caddyserver.com/docs/caddyfile/directives/basic_auth)。

## 本次验证记录

2026-10-13：本机网关 21 项、公网三账号/管理员/HTTPS 跳转 24 项、真实浏览器 5 项通过。浏览器确认入口密码挑战、校园 ADMIN 标识、Secure 会话 Cookie 和 390px 个人中心；截图已目视核对，不含密码或恢复码。执行 -Publish 后 98 项 Maven 测试通过、原网址保持不变、三管理员仍可登录，业务行数保持原值。

本机证据位于 output/shared-site-verification；当前私密账号文件位于 .run/shared-site/accounts，每人一份，密码相同但恢复码独立。运行数据、密码、恢复码、网关配置与数据库备份不进入交接 ZIP。
