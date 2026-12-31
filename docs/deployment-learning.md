# AIgame 上线开发与学习路线

## 当前交接

| 项目 | 当前记录 |
|---|---|
| 进度 | 第 3 阶段任务 1 数据库基础已验证。任务 2 改用户名登录，任务 3 已实现共享游戏数据持久化，新版待构建和运行验证 |
| 环境 | Windows、JDK 21、Docker Desktop desktop-linux、MySQL 8.4.13。临时项目 aigame-dbcheck-1231 已 down，保留测试卷。未操作原单人实例。后续按任务 2 文档使用独立开发项目 |
| 下一步 | 按[本机验证](deployment-shared.md)核对 V3、V4 升级、账号、双设备存档与回合重连。测试按当次授权执行。通过后进入[任务 4](online-requirements.md)模型设置与图片等 |
| 本轮边界 | 中国大陆，本人和少数朋友通过手机或电脑浏览器访问。玩家自行建档、配置模型和密钥，彼此隔离。暂无服务器和域名，不购买、开放公网或调用模型 |
| 现场 | 保留既有未提交改动。SHARED 仅用 MySQL 保存账号、自定义世界书、存档和回合，旧游戏文件不迁移。LOCAL 保留文件。模型设置和图片仍在文件中。未运行新迁移 |
| 采购时机 | 用户决定在线版开发完成后再考虑购买服务器、域名和付费备份。届时按在线版实测负载和当期价格重新选型。独立实例演练未验证共享后端的用户隔离 |

**新窗口可以直接发送下面这句话。**

> 继续 AIgame 上线开发与学习。读 AGENTS.md 和 docs/deployment-learning.md，核对当前交接与工作区，直接完成当前阶段可实现的内容，总结关键取舍和验证方法，更新交接。

### 怎么一起学

- 开发者有 Java 后端、大模型 API、流式响应和监控经验，熟悉 Linux 常用操作、MySQL 与 Redis，曾用 Docker 部署过项目。按有编程经验、需要重新熟悉部署和独立运维的水平讲解。
- 按阶段连续实现，最后简述关键取舍与待验事项。开发者需要细节时会主动提问，不逐项等待练习反馈。
- 给出可复制的命令，标清执行目录、Windows PowerShell 或服务器 Linux 环境、预期现象、失败时先看哪里，以及如何恢复。出现故障时保留第一次失败的证据。
- 遵守 [AGENTS.md](../AGENTS.md)。构建、测试由用户手动执行，除非明确要求代跑。学习路线本身不授权部署到公网、付费调用或修改云资源。真实模型验收另按仓库预算与报告规范执行。
- 求职目标是能独立解释和维护一个真实产品。区分本人设计、参考学习、工具协助和亲手验证的部分。只把有证据的工作和指标写入履历。不要为了覆盖技术名词引入基础设施。

## 产品方向与已确认的决定

**玩家目标是打开网页就能开始，尽量减少安装和配置步骤。** 初期自己使用，随后邀请朋友，再面向国内玩家免费开放。是否商业化取决于真实反馈、成本和运营条件。

| 形态 | 玩家需要做什么 | 维护者需要承担什么 |
|---|---|---|
| 个人私有部署 | 自己部署一次，以后通过浏览器访问 | 维护一个环境，限制访问，备份和恢复 |
| 玩家自托管 | 每位玩家安装或部署自己的实例 | 提供安装、升级、排障说明，通常少承担集中托管和多用户隔离成本 |
| 在线托管 | 打开网站，登录并连接自己的模型 | 持续提供可用服务，隔离用户、密钥与数据，处理滥用、备份和合规问题 |

在线托管通常降低玩家的使用门槛，自托管通常降低维护者的集中运营负担。先做容器化，因为私有部署和在线服务都能复用同一套构建产物。**无需先发布自托管产品才可以做在线版。** 可参考 [DiceFrame 的交付和模型配置流程](https://github.com/diceframe/diceframe/blob/main/docs/zh/install.md)，不预设要复刻其界面。

### 玩家自带模型密钥（BYOK）

已确认由玩家提供密钥并承担模型费用。以下是在线版的设计约定，尚不能视为已通过验收。

1. 玩家先选择受支持的服务商，查看申请密钥的说明，填写密钥、选择模型、主动检测后开始。检测前说明请求发向哪里、是否可能计费。区分凭据错误、模型不可用、网络失败和协议不兼容。
2. 明示请求经过 AIgame 后端，服务端会接触密钥和发送给模型的内容。在线版默认仅在当前会话使用，退出或会话过期后清除。若以后允许主动选择长期保存，使用服务端加密存储，主密钥与业务数据分开管理，支持替换和删除。
3. 接口只返回配置状态，禁止将密钥写入日志、前端构建产物和镜像。账号、服务商、协议或地址变化时不得误用原凭据。检查配置备份和异常路径，避免绕过保护。
4. 在线版初期只开放批准的服务商地址。模型发现、连接检测、GM、Judge 和生图都要覆盖，限制重定向及服务端出站访问。自托管可保留自定义地址。玩家付费时仍要限制并发、频率和重试。
5. 复用[模型接入设计](model-connections-design.md)和[可直接打开的设置页草图](model-connections-preview.html)。草图覆盖服务、模型、模拟检测和用途选择，未覆盖首次引导、登录隔离、会话过期或真实计费。正式调整交互时同步补齐草图和对应文档。

## 当前实现与上线差距

以下来自工作区静态阅读。每次动手前沿调用链复核，尤其注意未提交的改动。

| 入口 | 已看到的实现 | 部署时要确认的事 |
|---|---|---|
| [后端构建](../pom.xml) 和 [配置入口](../config/application.properties) | Java 21、Spring Boot，Maven 将配置目录的 properties 打入包 | 哪些配置随镜像发布，哪些在启动时覆盖，容器工作目录如何影响相对路径 |
| [前端构建](../frontend/package.json)、[请求入口](../frontend/src/api/client.ts)、[路由](../frontend/src/router.ts) | Vue 3、Vite，默认请求 /api，使用浏览器历史路由 | 静态页面深链接刷新可用，API 错误不会返回首页 HTML |
| [流式回合](../src/main/java/com/gameneko/aigame/api/NarrationStreamController.java) | 通过 POST 返回 SSE，使用 gameId 和 turnId | 代理是否及时转发事件，断线后是否沿用同一回合，进程重启后能恢复到哪个阶段 |
| [存储](../config/storage.properties) 和 [模型设置](../config/models.properties) | 默认 ./data 包含存档、图片和模型配置 | 明确持久化目录及读写权限。共享一份配置不能提供用户隔离。备份按敏感数据保护 |
| [文字设置接口](../src/main/java/com/gameneko/aigame/api/NarrativeSettingsController.java) 和 [设置服务](../src/main/java/com/gameneko/aigame/application/NarrativeRuntimeSettingsService.java) | 当前工作区 GET 和保存返回值均调用 masked()。此前关于直接回传明文密钥的判断已过时 | 响应脱敏与密钥落盘、访问授权是三个问题。核查真实响应、磁盘、日志和跨用户访问 |
| [存档接口](../src/main/java/com/gameneko/aigame/api/GameSaveController.java) 和 [日志配置](../config/logging.properties) | 尚未确认玩家归属校验，日志导出默认开启 | 代理后不能只凭本机来源识别管理员。部署配置关闭导出，限制原始模型日志的读取、留存和备份 |

## 第 1 课 · 在本机跑通生产构建

**完成标志**　在仓库根目录用一条 `docker compose up -d --build` 启动，通过一个本机地址访问页面和后端。重建容器后仍可读取专用练习数据。

### 1.1 先读清请求与数据路径

在 Windows PowerShell 的仓库根目录，先确认工作区和工具状态。以下命令不构建项目。

```powershell
git status --short --untracked-files=normal
docker version
docker compose version
```

如果只有 Docker Client 信息，先检查 Docker Desktop 的引擎状态与当前 context。本机按用户安装，CLI 位于 `$env:LOCALAPPDATA\Programs\DockerDesktop\resources\bin\docker.exe`。若旧终端找不到命令，先对照进程 PATH 和用户 PATH，可用完整路径调用。用户终端已能连接服务端，无需重装。

```text
浏览器 → 127.0.0.1 上唯一发布的端口 → Nginx
                                      ├─ 页面及静态文件 → Vue dist
                                      └─ /api/* → backend:8080 → Spring Boot
                                                                 ├─ 持久化目录
                                                                 └─ 外部模型服务
```

上图对应本机 Compose 配置。当前开发环境由 [Vite](../frontend/vite.config.ts) 在 5173 端口代理 `/api`，默认上游为 `localhost:8080`。生产构建只输出静态资源，开发代理随 Vite 开发服务器退出而消失。浏览器继续请求页面同源的 `/api`，Compose 网络内的 Nginx 才使用服务名 `backend`。如果照搬开发上游，代理容器里的 localhost 指向 Nginx 自己。刷新 `/game/{gameId}` 时应返回 Vue 入口，访问 `/api/...` 必须保留前缀并由后端处理，包括错误响应。

#### 追踪一次玩家点击直执行选项

1. [游戏状态仓库](../frontend/src/stores/game.ts) 的 `resumeTurn` 取出待处理回合。[streamNarration](../frontend/src/api/client.ts) 发出 `POST /api/games/{gameId}/narration/turns/{turnId}`，正文含 `choiceId` 和 `expectedRevision`。连接中断时前端可用同一份 pending 再请求一次。
2. [NarrationStreamController](../src/main/java/com/gameneko/aigame/api/NarrationStreamController.java) 返回 SSE。`started` 只能说明流已开始。[retryChoice](../src/main/java/com/gameneko/aigame/application/NarrativeApplicationService.java) 根据当前选项查找意图，[GameActionService](../src/main/java/com/gameneko/aigame/application/GameActionService.java) 核对修订号、调用引擎并通过 `saveTurn` 保存状态和回执，随后才通知前端 `committed`，再尝试 GM 描写。这里追踪的是直执行分支，文本提案另走 `retryNarration`。
3. [文件仓库](../src/main/java/com/gameneko/aigame/persistence/FileGameRepository.java) 默认写入工作目录下的 `data/saves/{gameId}.json`。若后端工作目录选 `/app`，练习卷应挂到 `/app/data`，覆盖存档、世界书、图片和[模型设置](../config/models.properties)。只挂 saves 会丢失其他内容。日志默认写入 `/app/logs/dev`，需另给写权限。卷保留文件，进程内的流会话随重启消失，重启后能恢复到哪一步仍待实测。

**断线边界**　收到 committed 后立即断网，磁盘上应该已有本轮回执。若仅看到 started，无法据此判断结算是否完成。后续验证要对照同一 turnId 的修订号和历史。

### 1.2 按依赖顺序实现

- [x] **构建上下文配置。** [.dockerignore](../.dockerignore) 导出清单与预期 250 个文件一致。
- [x] [后端镜像](../deploy/backend.Dockerfile) 用 JDK 21 和仓库 Maven Wrapper 打包，缓存 Maven 下载。运行层使用 JRE 21，UID 10001 对 /app/data 和 /app/logs 有写权限。镜像构建跳过测试。
- [x] [前端镜像](../deploy/web.Dockerfile) 用 Node 22、npm ci 和 npm run build，运行层仅保留 Nginx 及静态产物。两个服务均以非 root 身份运行。
- [x] [Nginx](../deploy/nginx.conf) 将 /api 及子路径原样转发，使用 Docker DNS 跟随后端地址变化。关闭响应缓冲和上游重试。两个 SSE 控制器的超时均为 20 分钟，代理两次读取之间允许 21 分钟。2 MiB 请求上限给 1 MiB 世界书及表单留出空间。静态资源缺失返回 404，前端历史路由回退到首页。
- [x] [Compose](../compose.yaml) 仅发布本机入口，后端可出站访问模型。后端健康后启动代理，禁用日志导出。每个容器的标准输出日志最多 3 份，每份 10 MiB。应用文件日志按 logback-spring.xml 轮转，随容器替换清除，不进入数据卷。
- [x] 下方已提供运维命令。勾选表示实现完成，实测范围见文末。

#### 两个构建阶段各自需要什么

两端都从仓库根目录构建。白名单给出两者的并集，后续 Dockerfile 仍要分别指定 COPY 来源，避免前端改动使后端依赖层失效。最终运行镜像只接收各自的产物及运行配置。

| 构建 | 输入与目录约束 | 后续运行产物 |
|---|---|---|
| Spring Boot | [pom.xml](../pom.xml)、LF 的 mvnw、[only-script Wrapper 配置](../.mvn/wrapper/maven-wrapper.properties)、src/main/java、src/main/resources、config 下入口和导入的四份 properties。Java 21，首次需要下载 Maven 和依赖。未包含测试源码，另行执行测试 | 可执行 JAR。Maven 已将 properties 打入包，config/test-key 和实际模型设置文件不参与打包 |
| Vue | frontend 下的 package.json、package-lock.json、index.html、三份 tsconfig、vite.config.ts、src，以及仓库的 src/main/resources/scene-types.json。[sceneTypes.ts](../frontend/src/components/sceneTypes.ts) 按相对路径导入它，必须保留两棵目录的相对位置。在 frontend 内执行 npm ci 和 npm run build | dist 和 deploy/nginx.conf。无需把 Node、开发代理或本地 .env 带入运行镜像 |

[.gitignore](../.gitignore) 影响 Git 对未跟踪文件的处理。Docker 本地目录构建由 .dockerignore 单独过滤。首行规则 `**` 默认全部排除，后面的 `!` 逐项放行，末尾再次排除嵌套依赖和产物。新增资源类型需同步更新。白名单按路径匹配，无法识别写入已放行源码或配置的密钥。

#### 可选排障 · 核对构建上下文

Windows PowerShell，从 `D:\AIgame` 执行。先运行 1.1 的版本命令及 `docker context ls`，确认使用本机 Linux 引擎和本地构建器。若找不到命令，先检查 Docker Desktop 安装和 PATH，重开终端。以下用临时 Dockerfile 把过滤后的文件导出到新的临时目录，不下载基础镜像、不编译项目、不启动服务。仅在本机执行，避免意外把工作区交给远程构建器。

```powershell
Set-Location D:\AIgame
$out = Join-Path $env:TEMP ("aigame-context-" + [guid]::NewGuid())
"FROM scratch`nCOPY . /" | docker build --no-cache --output "type=local,dest=$out" -f - .
if ($LASTEXITCODE -ne 0) { throw "导出失败，请保留首次报错" }
$actual = Get-ChildItem -LiteralPath $out -File -Force -Recurse |
    ForEach-Object { $_.FullName.Substring($out.Length + 1).Replace('\','/') }
$expected = git ls-files -- mvnw .mvn/wrapper/maven-wrapper.properties pom.xml 'config/*.properties' src/main frontend/src frontend/index.html frontend/package.json frontend/package-lock.json frontend/vite.config.ts 'frontend/tsconfig*.json'
$expected += 'deploy/nginx.conf'
Compare-Object -ReferenceObject $expected -DifferenceObject $actual -CaseSensitive
Write-Output $out
```

本次工作区预期只打印导出目录，无差异行。先在导出目录确认共享的 scene-types.json 存在，config/test-key、data、logs、backups、.evaluation、.m2、.git、node_modules、dist 和 target 均缺席。`<=` 表示 Git 清单中有文件未导出，`=>` 表示额外导出，包含可能尚未跟踪的新源码。先看路径再调整规则，若出现敏感文件，停止后续构建。保留首次错误或差异路径，修正后用新目录重试。用资源管理器仅清理打印出的临时目录。清单对比不能证明编译、代理或持久化成功。

### 本地部署与维护

Windows PowerShell，仓库根目录。首次需要访问镜像仓库、Maven Central 和 npm。默认使用独立卷 aigame-local_practice-data，不挂载宿主机 data。当前没有随包发布的世界书，[内容目录](../src/main/java/com/gameneko/aigame/content/ClasspathContentCatalog.java) 允许为空。缺省叙事模型关闭，模板开关沿用仓库配置。已有设置不会自动复制。

```powershell
Set-Location D:\AIgame
docker compose up -d --build
docker compose ps
docker compose logs --tail 80 backend web
```

入口为 [本机首页](http://127.0.0.1:18080)。端口冲突可先设置 `$env:AIGAME_PORT = '18081'` 再启动，同步修改下方地址。构建失败先保留第一条错误及所在构建阶段。后端不健康先看 backend 日志，502 先检查后端状态与 Docker DNS。重建会清除容器内文件日志，排障前先保留脱敏证据。

```powershell
$base = 'http://127.0.0.1:18080'
Invoke-RestMethod "$base/api/health"
curl.exe -sS -o NUL -w "%{http_code} %{content_type}\n" "$base/api/unknown"
curl.exe -sS -o NUL -w "%{http_code}\n" "$base/api/settings/logs/export"
(Invoke-RestMethod "$base/api/games/initialization/catalog").worlds | Select-Object id,name
```

预期依次为 UP、404 且无 Vue 首页、403 和世界书列表。后端健康检查只看 /api/health，web 只看首页。用浏览器刷新 [/worldbooks](http://127.0.0.1:18080/worldbooks)，导入非敏感 UTF-8 TXT，重新查询目录并记下新 id。执行 `docker compose up -d --force-recreate --wait` 后检查同一 id 和正文。导入走文件接口，无需检测模型或开局。

普通暂停和恢复用 `docker compose stop` 与 `docker compose start`。拆除容器与网络用 `docker compose down`，再次启动沿用卷。不要加 `-v`，该选项会删除项目卷。

#### 备份与独立恢复

以下在同一 PowerShell 7.4+ 会话执行，使用二进制管道传递 tar 归档，避免给容器挂载宿主机备份目录。先等回合结束，再停止写入。快照可能包含模型密钥和玩家内容，仅保存在受控本地目录。备份命令复用后端镜像中的 tar，覆盖入口以避免启动 Java。

```powershell
$snapshot = 'snap-' + [guid]::NewGuid().ToString('N')
$dir = Join-Path $HOME "aigame-backups\$snapshot"
New-Item -ItemType Directory -Path $dir -ErrorAction Stop | Out-Null
docker compose stop
if ($LASTEXITCODE) { throw "停止失败" }
try {
    docker compose run --rm -T --no-deps --entrypoint tar backend -czf - -C /app/data . > "$dir\data.tgz"
    if ($LASTEXITCODE) { throw "备份失败，不要使用此快照" }
} finally {
    docker compose start
}
Write-Output $dir
```

恢复只使用自己生成的可信归档。新项目名对应独立空卷，恢复到新端口，不覆盖原实例。若解压失败，保留现场，重试时重新生成项目名。

```powershell
$restore = 'restore-' + [guid]::NewGuid().ToString('N')
Get-Content -AsByteStream -Raw "$dir\data.tgz" | docker compose -p $restore run --rm -T --no-deps --entrypoint tar backend -xzf - -C /app/data
if ($LASTEXITCODE) { throw "恢复失败" }
$previousPort = $env:AIGAME_PORT
try {
    $env:AIGAME_PORT = '18082'
    docker compose -p $restore up -d --no-build --wait
    if ($LASTEXITCODE) { throw "恢复实例未就绪" }
    (Invoke-RestMethod 'http://127.0.0.1:18082/api/games/initialization/catalog').worlds | Select-Object id,name
} finally {
    $env:AIGAME_PORT = $previousPort
}
```

对照同一 id 和正文后执行 `docker compose -p $restore down`，保留恢复卷。记录项目名和备份路径，避免混用。

#### 镜像回滚

默认 local 标签会在重建时更新。升级前完成上述备份，用当前运行容器的镜像 ID 留下对应版本，记录 $snapshot 和当时的 Compose 文件。以下命令使用本地镜像，无需推送。

```powershell
foreach ($service in 'backend','web') {
    $id = docker inspect --format '{{.Image}}' (docker compose ps -q $service)
    if ($LASTEXITCODE -or !$id) { throw "无法定位运行镜像" }
    docker image tag $id "aigame-${service}:$snapshot"
    if ($LASTEXITCODE) { throw "保留镜像失败" }
}
```

若升级失败且数据格式兼容，在同一配置下设置 `$env:AIGAME_TAG = $snapshot`，执行 `docker compose up -d --no-build --force-recreate --wait`。数据不兼容时先设置旧标签，再用升级前归档按上节恢复到新项目。镜像标签不恢复数据。回滚标签下不要执行 --build，下一次开发前用 `Remove-Item Env:AIGAME_TAG` 恢复默认标签。

### 1.3 手动验证与排障

| 验证场景 | 通过依据 | 失败先查 |
|---|---|---|
| 首页和已存在的前端子路由直接刷新 | 页面及静态资源可加载 | 静态目录、路由回退 |
| /api/health 和不存在的 API | 健康检查正常，错误请求不会返回首页 | 代理路径、容器 DNS、后端日志。健康检查不代表模型可用 |
| 访问边界 | 仅本机入口发布，后端没有宿主机映射，日志导出被禁用 | Compose 端口绑定、实际生效配置 |
| 重建后恢复 | 在独立练习环境写入非敏感数据，重建后核对同一对象，再从备份恢复到另一个空目录 | 挂载目标、工作目录、文件权限 |
| 真实游玩，单独授权后执行 | 能观察到分段输出，断线后核对同一 turnId、修订号、资源和历史，无重复结算 | 分开看直连和代理事件时序、结算记录和描写重试 |

不调用付费模型时可先验收静态页面、代理和持久化。真实 GM、SSE 时序及结算恢复若未覆盖，在交接中保留待验项。不要用健康检查成功替代游玩验收。

## 第 2 课 · 私有部署与朋友隔离

见[方案、手动演练和上线前检查](deployment-isolation.md)。第 2 阶段提前演练两人隔离，第 3 阶段再验收真实朋友接入。

## 第 3 课 · 共享服务

按[在线版需求清单](online-requirements.md)推进。见[数据库搭建与验证](deployment-database.md)和[用户名账号与游戏持久化](deployment-shared.md)。

## 后续路线与阶段出口

当前先做第 3 阶段可在本机完成的开发。在线版开发完成后再回到第 2 阶段，补验 SSH、最小权限、安全组、可信 HTTPS、本人跨设备访问、宿主机重启和异地恢复，再安排朋友接入。

| 阶段 | 学习和建设内容 | 进入下一阶段前应拿到的证据 |
|---|---|---|
| 2 · 私有云部署 | 选区、SSH、最小权限、安全组、受限访问、HTTPS、持久化和异地备份 | 本人跨设备访问成功，未授权访问被拒绝，重启后可读档，能从备份恢复 |
| 3 · 朋友内测 | 决定独立实例或共享服务。共享服务需账号鉴权、用户归属、BYOK、日志隔离和限流 | 两个玩家即使知道对方对象 ID，也不能读取、修改、回溯、删除或消费对方资源。覆盖存档、世界书、会话、图片、模型和流式重连 |
| 4 · 发布和运维 | 固定镜像版本、发布前备份、健康检查、回滚演练，按重复成本决定何时自动化。观察回合耗时、模型失败、纠错和资源占用 | 留下一次升级、一次失败回滚和一次故障定位记录。数据库或存档格式变化时单独验证数据恢复 |
| 5 · 公开免费服务 | 对国内目标玩家验证网络和模型可用性，按实际地区和服务形态核实备案、游戏运营、生成式 AI、隐私与内容治理要求 | 确认开放条件、费用与滥用控制、反馈渠道和数据保留承诺，再决定开放范围 |

保留模块化单体。单人模式使用文件存储。共享模式选用 MySQL，按业务模块逐步接入，保留引擎类型边界。Redis、消息队列、多实例和监控平台按实测瓶颈引入。首次向玩家承诺保留存档前，需明确存档版本、迁移与兼容策略，并同步调整仓库开发期约定。

## 每次交接怎么记

有进展就覆盖更新顶部“当前交接”，将关键决策和实测证据追加在这里。未验证的实现保留待验状态。新窗口不依赖聊天记忆。证据可链接到已有报告，避免复制密钥、玩家对话、个人资料和原始敏感日志。

| 阶段与版本 | 变化和选择理由 | 验证环境、结果与证据 | 未覆盖项和下一步 |
|---|---|---|---|
| 0 · 初始规划 | 先完成私有部署共用的容器构建，再决定发行形式 | 仅静态核对，见上方实现表 | 第 1 课从 1.1 开始 |
| 1.1–1.2 · 基于 85c4c45 工作区 | 追踪直执行回合，发现 Vue 跨目录导入场景字典，采用根上下文及文件白名单 | 已核对源码、资源清单和 Git 状态。PowerShell 未找到 docker 命令 | 待本机导出对比，随后编写后端镜像。尚无运行证据 |
| 1.2 · 代理选型 | 确认采用 Nginx，结合项目练习反向代理、流式响应与故障排查 | 仅确定方案，未运行 | 后端镜像之后实现前端及代理 |
| 1.2 · 环境复核 | 用户 PATH 已包含 Docker，旧工具进程 PATH 未包含该目录。仅为检查命令临时补入路径 | docker version 返回 linux/amd64 服务端，docker context ls 指向本机命名管道，docker buildx ls 显示 desktop-linux running，WSL 2 复查为 Running | 环境检查通过，未运行构建或项目测试 |
| 1.2 · 本地交付 | 后端和前端多阶段镜像、Nginx、Compose、独立卷、维护说明已写入 | Docker Compose v5.8.1 配置解析确认本机端口、卷名、依赖和关闭导出参数 | 尚未构建和运行。待核对代理、重建与恢复，真实回合另行授权 |
| 1.3 · 85c4c45 工作区实测 | Docker Desktop Linux amd64，两个镜像首次构建成功。快照仓库元数据 TLS 警告未阻断 Maven 打包 | 两服务 healthy，UID 分别为 10001 和 101，仅发布 127.0.0.1:18080。宿主机隔离目录 Maven 离线 verify 306 通过，跳过真实生图 1 项。Node 5 项通过 | 使用未提交工作区，未测试跨版本回滚 |
| 2.1 · 9a5febd 工作区 | 增加本地双实例覆盖配置和 HTTPS 入口 | 使用占位摘要解析两份 Compose 配置，卷和内部网络名不同，web 无发布端口，网关分别绑定 127.0.0.1 的 18443 和 18444 | 引擎不可达，当时未启动容器，后续见下行 |
| 2.2 · 2026-12-31 | 两套已有应用镜像加独立网关 | 两边错误口令均 401，跨实例世界书读写被拒，A 停机时 B 可读，空闲合计约 467 MiB | 仅本机 HTTPS 客户端，详见 2.4。无模型调用 |
| 2.5 · 2026-12-31 | A 单独停写、加密备份并恢复到新项目 | 4 个文件校验一致，修订 13 和 167 互不可读，B 在 A 停机时仍可读档 | 仅本机，复用已有评测存档，未调用模型 |
| 3.1 · 9a5febd 工作区 | 单 JVM、固定账号 UUID、独立文件目录和内存索引，模型外连默认关闭 | 已核对读写链路与三个虚拟线程入口，已编写 MockMvc 用例，未执行 | 历史登录码设计已由任务 2 替换 |
| 3 · 需求复核 | 常规网站账号流程，取消邀请登录方向。首版建议将账号操作并入设置 | 仅更新 Markdown 需求与交接，已核对配置预置账号和文件仓库现状。未接入数据库 | 先核对登录标识与 MySQL 持久化范围，再按模块实现 |
| 3 · 任务 1 | 共享模式接入 MySQL、Spring JDBC、HikariCP 和 Flyway | 实测空库建表、重复启动保留 V1 和断库拒绝启动。Testcontainers 首次未找到 Docker，调整测试 API 版本后原命令通过 | [数据库验证记录](deployment-database.md)，尚未演练数据库备份恢复 |
| 3 · 任务 2 | 邮箱注册、验证、登录、退出、改密与重置 | 后端 312 通过、真实生图 1 跳过，另有 MySQL IT 1 通过。前端生产构建及 Node 7 通过。Edge 375 像素宽完成账号流程。首次退出断言及登录回跳问题和复验见[记录](deployment-shared.md) | 历史邮箱版，已替换 |
| 3 · 任务 2 调整及任务 3 | V3 用户名唯一，V4 世界书、存档和回合表。结算与回执事务提交 | 已核对代码路径并补充 MySQL 集成用例，本轮未运行构建测试 | 待验升级、跨账号隔离、并发、重启和重连 |

**本地验收证据（2026-12-30 至 31）**

- HTTP 检查覆盖首页、四条深链接的入口 HTML 和 JS 资源。缺失资源 404，/api 和未知 API 返回 JSON 404，/api/health 返回 UP，日志导出在容器内直连和经代理均返回 403。未做浏览器交互验收。
- 独立模拟上游经同一 Nginx 镜像转发两条相隔 2 秒的 SSE，客户端在 2088 ms 和 4068 ms 收到。实际后端对不存在存档的 POST 返回 started、failed（SAVE_NOT_FOUND）。未验证真实结算、重连或模型输出。
- 导入 TXT 得到 `custom_d4bb9945156d4849bb97d53420e41baf`，强制重建后及独立恢复到 18082 后均比对 ID 和 TXT 正文一致。挂载宿主机备份目录的命令被执行策略拒绝，改用 PowerShell 7.7 二进制管道。实测归档取自无写入的运行实例，另核对了一次性容器导出，未完整演练停写脚本。恢复使用 Get-Content 将整个归档读入内存，适用于小型练习卷。
- 恢复首次等待报 `application not healthy after 1m10s`，工具会话中断。后续检查两个容器均 healthy，原容器以 --no-recreate --wait 复核通过。首次超时原因未确认。恢复项目 `restore-d4bb9945156d4849bb97d53420e41baf` 已 down 并保留练习卷，主实例已删除本次测试世界书，健康状态 UP。

每阶段留一个自己能复述的工程案例。记录遇到什么问题、比较过哪些方案、如何复现失败、最终用什么证据证明改动有效。优先积累模型意图与规则结算分离、结算后描写失败恢复、真实模型评测、部署与回滚这四类案例。
