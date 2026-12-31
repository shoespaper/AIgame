# 第 2 课 · 少数朋友独立使用 AIgame

## 2.1 部署边界

已确认用户在中国大陆，本人和少数朋友用手机或电脑浏览器直接访问。维护者负责入口、分配访问凭据、升级和备份。玩家自己建档、选择模型、填写自己的密钥。维护者不代填，不复制自己的 data 给朋友。当前没有服务器或域名。

建议先给每人分配一个固定的 Compose 项目和独立子域名，复用同一对应用镜像。项目名是内部实例标识，不随昵称变化。每人一套网关凭据、前后端、网络和卷。能复用现有单人读写逻辑，代价是每人多一个 JVM、独立升级与恢复工作。先测两套实例的空闲与使用峰值，再决定服务器规格。人数增加或需要自助注册时重新评估共享后端和账号归属校验。

理由见[存储目录](../config/storage.properties)、[模型设置写入](../src/main/java/com/gameneko/aigame/application/NarrativeRuntimeSettingsService.java)和[存档接口](../src/main/java/com/gameneko/aigame/api/GameSaveController.java)。同一后端的请求使用同一套目录，给同一个后端加两组入口口令仍会共享数据。模型设置返回时脱敏，保存时会写入含密钥的配置。宿主机管理员能接触卷、日志和备份。玩家间隔离无法向玩家承诺管理员看不到密钥。

## 2.2 本机演练（实测记录见 2.4）

[覆盖文件](../deploy/compose.isolation.yaml)通过 [Compose 的 !reset](https://docs.docker.com/reference/compose-file/merge/) 清掉原 web 端口。每个[项目](https://docs.docker.com/compose/how-tos/project-name/)只有自己的 [Caddy 入口](../deploy/Caddyfile.lab)，以 [HTTPS 和 Basic Auth](https://caddyserver.com/docs/caddyfile/directives/basic_auth) 保护全部页面和 API，转发前删除入口认证头。Nginx 仍负责静态资源、深链接和 SSE。后端仅连接内部网络，不安排真实模型调用。该拓扑仅供本机演练，内部网络不能代替出站地址校验。

Windows PowerShell，启动 Docker Desktop 后在 D:\AIgame 操作。先确认引擎可用、已有第 1 课的 local 镜像。镜像缺失或需更新时按[第 1 课](deployment-learning.md#本地部署与维护)构建。首次使用会拉取 Caddy 镜像。两个项目名已留有本次演练卷，复用会读到上次标记。全新演练请更换项目名并同步替换下文地址。

```powershell
Set-Location D:\AIgame
docker version
docker compose ls -a
docker image ls 'aigame-*'
docker run --rm -it caddy:2-alpine caddy hash-password
docker run --rm -it caddy:2-alpine caddy hash-password
```

两次交互分别输入不同的临时口令，保留各自的 bcrypt 摘要。不要用模型密钥当口令。以下用两个独立 PowerShell 窗口，各执行一次，窗口 B 将第一行换成注释中的值。保留窗口供后续维护。

```powershell
$project = 'aigame-a'; $env:LAB_PORT = '18443'
# $project = 'aigame-b'; $env:LAB_PORT = '18444'
Set-Location D:\AIgame
$env:AIGAME_TAG = 'local'
$env:LAB_HASH = Read-Host '粘贴当前实例的完整 bcrypt 摘要'
$dc = @('-p', $project, '-f', 'compose.yaml', '-f', 'deploy/compose.isolation.yaml')
docker compose @dc up -d --no-build --wait --wait-timeout 180
docker compose @dc ps
$ca = Join-Path $env:TEMP "$project.crt"
docker compose @dc exec -T gateway sh -c 'for i in $(seq 1 30); do test -s /data/caddy/pki/authorities/local/root.crt && exit 0; sleep 1; done; exit 1'
if ($LASTEXITCODE -ne 0) { throw "网关根证书未就绪，请检查 gateway 日志" }
docker compose @dc cp gateway:/data/caddy/pki/authorities/local/root.crt $ca
$site = "$project.localhost"
$base = "https://${site}:$env:LAB_PORT"
$opts = @('--cacert', $ca, '--resolve', "${site}:$($env:LAB_PORT):127.0.0.1", '--noproxy', '*')
curl.exe @opts -i "$base/api/health"
curl.exe @opts -i -u player "$base/api/health"
curl.exe @opts -i -u player "$base/api/settings/narrative"
```

- 先看 ps。只有 gateway 发布 127.0.0.1 端口。无凭据应为 401。用 -u player 时按提示输入口令，分别试对方口令和本人口令，前者应为 401，后者健康检查应返回 UP。两个方向都要试。网关启动可能稍晚，连接失败时先看 gateway 日志。证书失败核对主机名、项目和根证书，不用 -k。只复制公开根证书，不导出 CA 私钥。
- 本地证书只供演练，curl 单次指定信任。若需浏览器交互，在独立测试环境信任对应测试根证书后分别打开 https://aigame-a.localhost:18443 与 https://aigame-b.localhost:18444 ，用不同浏览器配置文件避免缓存口令。结束后撤销测试信任。不要要求朋友安装测试证书。
- 两人各自新建不同的测试世界书，模型设置使用不同名称、不同的本机地址（如 http://127.0.0.1:9301/v1 和 http://127.0.0.1:9302/v1）和空密钥，保持模型禁用，不点检测或发现模型。若界面不允许空密钥，记录限制，不能据此宣称设置隔离已通过。分别重新读取设置和世界书列表，确认只出现自己的标记。用 A 的世界书 ID 在 B 入口请求同一读取路径，确认拿不到 A 的内容，反向再做一次。无密钥无法开局时，存档读写、回溯、删除与 SSE 重连留待有独立测试存档时验证。
- 在 A 窗口执行 docker compose @dc restart backend，等健康后复查两边标记，确认 B 仍可用。记录 docker stats --no-stream 的资源占用。故障先保留 docker compose @dc logs --tail 60 gateway web backend 的脱敏片段。502 依次检查 web 和 backend。两边数据混用立即停止演练，核查项目名、卷和端口。各窗口执行 docker compose @dc down 停止并保留卷，原参数 up 可恢复。不要加 -v。

## 2.3 从演练到朋友可用

1. 尚未选区或购买。先按本人和朋友所在城市、运营商比较候选区域到浏览器及所选模型服务的实际连通性、延迟、流量和备份成本。确定服务形态后核实当地接入与备案要求，再决定域名和主机。先由本人验收。
2. 正式环境改用统一的可信 HTTPS 入口，按固定域名绑定对应凭据和唯一上游，拒绝未知域名。只向玩家开放 HTTPS，管理 SSH 限定来源、密钥和维护账号。撤销一人访问时验证旧凭据失效，其他人不受影响。演练配置不能直接对公网发布。
3. 开放模型访问前，覆盖文字、图片、模型发现与检测的服务商白名单、重定向、内网和云元数据访问限制，检查跨站写入、限流和敏感日志。解决密钥落盘与会话清除问题后再收真实密钥。单独验证每个实例只能使用自己的凭据。
4. 逐实例停写、加密异地备份，在新项目恢复并核对归属，避免恢复到他人卷。验证宿主机重启、版本回滚及代理 SSE。最后用两台实际设备完成双向越权检查，覆盖已知对象 ID、图片、会话和模型消费。记录未通过项后再决定是否邀请朋友。

## 2.4 本机实测 · 2026-12-31

使用已有镜像 backend 131409503cf1、web 8fb9a70de2d7，Caddy v2.11.9。未重新构建当前源码。Python HTTPS 客户端将两个演练域名分别解析到回环地址，显式校验各自 CA 和主机名，未修改系统信任。docker ps 确认只有两个网关发布 127.0.0.1:18443、18444。inspect 确认后端分别连接 aigame-a_private、aigame-b_private，挂载各自的 practice-data 卷。

首次并行准备时，B 的 web 尚在等待健康检查，提前复制证书报 Could not find the file /data/caddy/pki/authorities/local/root.crt。网关启动后原项目重试成功。上方手动流程增加证书就绪检查，新增等待命令未单独实测。

| 检查 | 双向结果 |
|---|---|
| 首页、健康、文字设置、初始化目录 | 每个入口每条路径，无凭据和对方口令均为 401，本人口令为 200。无凭据和错误口令 PUT 设置也均为 401 |
| 文字设置 | 每边分别保存禁用的 lab-a 或 lab-b，回环端口 9301 或 9302，空密钥。读取仅见自己的服务商名称 |
| 世界书 | A 导入 custom_261f33c9e080498e939121d34e52c703，B 导入 custom_310b0a35d9b84f31bec4b9f759c1ca22。各自目录无对方 ID，本人 TXT 导出与原文一致 |
| 已知对方 ID | 本人口令在自己入口访问对方 ID，详情和导出均 400 INVALID_WORLD_CONTENT，修改和删除均 403，原文仍在。403 提示内置世界书只读，实际为本实例没有对应自定义对象 |
| 停机与恢复 | 停 A 后端时 B 正文可读。启动 A 后复核双方设置名称、目录、正文及跨实例读取和导出，结果一致 |

Docker Linux 引擎报告 16 CPU 和 7.603 GiB。以下为 docker stats --no-stream 同轮容器读数相加，CPU 按 100% 对应一个逻辑核计。每边每秒约两次 GET，轮读设置、目录、世界书和健康，约 8 秒，合计 32/32 返回 200。

| 采样 | A 三容器 MiB | B 三容器 MiB | 总 MiB | CPU 合计 |
|---|---:|---:|---:|---:|
| 空闲 | 238.05 | 228.80 | 466.85 | 0.59% |
| 并发读取 1 | 240.69 | 230.83 | 471.52 | 16.87% |
| 并发读取 2 | 240.99 | 230.92 | 471.91 | 8.33% |

首次导入后另一次快照合计约 496 MiB。采样不含宿主机及 Docker Desktop 开销，不能推断真实游戏峰值或云主机容量。未调用模型、未模拟 GM，未覆盖真实密钥、游戏存档、图片、SSE、手机浏览器、跨主机恢复或公网安全。

两个演练项目均已 down，保留数据和 CA 卷，临时口令文件已删除。原 aigame-local 保持停止。复跑需生成新口令摘要。

## 2.5 单实例加密备份与恢复（2026-12-31 本机实测）

复用 2.4 镜像和卷，向 A、B 各写入一份已有评测存档副本及其依赖世界书，未调用模型。A 来自 .evaluation/prompt-review-10，修订号 13，B 来自 .evaluation/elanti-20，修订号 167。B 首次访问报 WinError 10061，当时 web 仍在等待健康检查，网关未启动。等网关启动后两边 GET /api/games/{gameId} 均为 200，读取对方 ID 均为 404 SAVE_NOT_FOUND。

1. 停止整个 A 项目，B 的读档 JSON 与停机前一致。一次性容器只读挂载 A 数据卷，禁用网络，用 tar 输出 24980 字节压缩归档。在内存使用 Python cryptography 的 Fernet 加密，随后启动 A。
2. 从磁盘读取密文并解密，解压到新项目 aigame-restore-923c9df27a 的新卷。启动前比对全部 4 个文件的相对路径和 SHA-256，一致。恢复网关另用独立口令和 CA，仅绑定 127.0.0.1:18445。
3. 恢复入口无凭据及使用原 A、B 口令均 401。新凭据读取的存档、文字设置和测试世界书 JSON 与重启后的 A 一致。恢复实例读取 B 存档返回 404，读取 B 测试世界书返回 400。B 仍为修订号 167。
4. 三个项目均已 down，保留练习卷，临时口令已删除。归档在用户主目录 aigame-backups/lab-99b700aa9232/a.fernet。演练密钥用当前 Windows 用户 DPAPI 保护，保存为同目录 local-key.dpapi，已核对可解回原值。仅适用于本机演练，不能作为主机丢失后的密钥托管方案。

未执行宿主机重启、异地备份或跨设备接入。后续用独立测试数据验证云主机、自启动、受限 HTTPS、手机访问和独立于主机的备份恢复。禁止将现有评测存档或个人配置自动上传。
