# 第 3 阶段 · 任务 2 和 3　用户名账号和游戏数据

**本机开发，待构建验证。** [账号操作草图](shared-login.html)演示注册、重名、登录、改密和退出，只展示页面切换。[正式表单](../frontend/src/components/AccountForm.vue)访问同源后端。账号操作沿用设置页。

**升级前**　V3 将旧练习账号改为 legacy_ 加由 UUID 转换的字母串，保留用户 ID 和密码哈希，未激活账号转为停用。旧邮箱、验证时间和一次性链接将删除，旧会话失效。需要留存旧资料时请先备份或使用新项目卷。可在练习库查询 SELECT user_id, username, status FROM player_account。V4 新建游戏表，未导入旧共享文件，也不会修改单人存档。

## 如何在本机体验

Windows PowerShell 7.4+，仓库根目录。先按[任务 1 第 2 节](deployment-database.md#2-启动独立项目)生成 .env.mysql 并确认 Docker Desktop 使用本机 Linux 引擎。下面使用同一个练习项目和卷。不要用真实密码或真实模型密钥。

```powershell
Set-Location D:\AIgame
$env:AIGAME_PORT = '18085'
$env:AIGAME_TAG = 'db-dev'
$dc = @('--env-file','.env.mysql','-p','aigame-db-dev','-f','compose.yaml','-f','compose.shared.yaml')
docker compose @dc up -d --build --wait
docker compose @dc ps
```

1. 打开[设置](http://127.0.0.1:18085/settings)，用 Player_A 和 12 至 128 字符的测试密码注册。确认 player_a 重名、含数字或空格的用户名无效，成功后可直接登录并回到设置。
2. 用另一个浏览器配置文件登录同一账号，确认创建的自定义世界书可见。用不同账号查看对应列表应为空或只含自己的内容。存档列表从服务端按时间倒序读取。模型地址默认关闭，存档和回合可用下方集成测试验证。
3. 在设置中修改密码。其他设备的会话应在下次请求时失效。执行 docker compose @dc restart backend，重新登录后应保留同一 UUID 与世界书。结束后 docker compose @dc down 保留卷。
4. 失败先看 docker compose @dc ps -a 和 docker compose @dc logs --tail 60 backend。不要分享密码、Cookie 或完整配置。

## 数据写入链路

- [注册、登录、改密](../src/main/java/com/gameneko/aigame/application/AccountService.java)使用 PBKDF2 保存密码哈希，用户名原样展示，按数据库唯一索引忽略大小写。改密时核对原密码并撤销全部旧会话。暂不提供找回密码。
- [过滤器](../src/main/java/com/gameneko/aigame/api/PlayerSessionFilter.java)核对服务端会话与版本。GET /api/session 返回 shared、player 和 username。客户端账号头仅用于拦截旧标签页。仓库从已认证上下文取 UUID，异步任务继承发起者身份。
- [世界书](../src/main/java/com/gameneko/aigame/persistence/JdbcWorldbookRepository.java)以账号和书 ID 为联合主键，创建拒绝覆盖，编辑只更新已有记录。内置内容仍从应用资源读取。
- [游戏仓库](../src/main/java/com/gameneko/aigame/persistence/JdbcGameRepository.java)以账号、存档 ID 和旧修订号更新 game_save，包含权威状态、开场、修订和最近回溯回执。game_turn 逐轮保存输入、前快照、事件和展示回执。相同存档的回合 ID 唯一，冲突回滚整个事务。描写仅更新当前修订的对应回合。回溯提升修订号，清除目标及之后的回合、失效修订。删档级联删除回合。
- 当前单实例。登录会话、未完成的世界构建、开局和流缓存仍在内存。模型配置和图片仍在玩家文件目录，暂勿填写真实密钥。重启后需要重新登录。暂未验收真实 GM、跨设备重连和生产环境。

## 待执行验证

在仓库根目录的 PowerShell 执行，集成测试要求 Docker Desktop 使用 Linux 引擎。测试使用独立 MySQL，直接构造存档和回执，不调用模型。

~~~powershell
.\mvnw.cmd verify
.\mvnw.cmd "-Dtest=SharedDatabaseIT,SharedPlayerIT" test
Push-Location frontend
npm run build
node --test tests/session.test.mjs
Pop-Location
~~~

[SharedDatabaseIT](../src/test/java/com/gameneko/aigame/persistence/SharedDatabaseIT.java)检查迁移、重启与账号约束。[SharedPlayerIT](../src/test/java/com/gameneko/aigame/SharedPlayerIT.java)覆盖注册登录、双账号同 ID、两个独立仓库并发提交、旧修订和重复回合、回执补写、修订、回溯和删除。并发双设备、旧库升级和跨重启实际续玩仍需单独验收。

## 历史记录，仅适用于 V2 邮箱版

- Maven verify 共 313 项，312 通过，1 项真实生图跳过。SharedPlayerTests 模拟账号服务、数据源和 Flyway，验证 HTTP 边界和文件隔离。第一次因退出接口已改为 204、旧断言仍要求 200 而失败，更正断言后通过。
- 显式运行 SharedDatabaseIT 通过。使用一次性 MySQL 和模拟邮件，覆盖过期、冷却、重发、重置核销、会话撤销和停用。Compose 实际从 V1 升到 V2，V1 安装时间及校验值保持不变。
- 经 Nginx、真实 MySQL 与 Mailpit 进行 HTTP 演练。并发注册、错误确认值、未激活登录、重复验证、重复注册保护、旧密码失效、两个会话撤销、退出和重启后同一用户 ID 均通过。
- Edge 无头浏览器，375×810 视口。首次从 /settings 登录后跳回首页。原因是同一页面使用两个 BroadcastChannel，发送通知时也触发了本页监听。复用同一通道后重走注册、验证、设置深链接登录、修改密码、找回密码与重置流程通过。
