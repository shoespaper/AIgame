# 第 3 阶段 · 任务 1　MySQL 基础与迁移

**数据库基础已验证。** 原演练验证 V1 和 V2。当前共享后端和 MySQL 无需邮件容器。V3、V4 与[用户名账号及游戏仓库](deployment-shared.md)待验证。

**实测记录**　实际 MySQL 8.4.13 空库启动生成 V1，账号数为 0。停止后端和数据库后单独启动后端，连接失败，退出码 1。恢复 MySQL 并重建后端，V1 只有一条成功记录，校验值 1650037832，安装时间 2026-12-31 09:21:04 UTC 未变。随后任务 2 在该卷追加 V2。这里实测了数据库停止和应用重建，未测试灾难恢复。

**首次失败与复验**　Docker Desktop 29.10.2 可通过 CLI 访问，SharedDatabaseIT 首次提示找不到有效 Docker 环境。指定本机管道和 API 1.44 后通过，随后仅将 API 版本写入[测试资源](../src/test/resources/docker-java.properties)，不再指定管道，原命令复验通过。该设置不改变 Docker 引擎配置。最终版再次通过真实 MySQL 集成测试。

## 从启动到建表

1. 默认 `LOCAL` 无需 MySQL。[应用入口](../src/main/java/com/gameneko/aigame/AIgameApplication.java)关闭无条件的数据源自动创建。沿用 `aigame.mode`，只有 `SHARED` 装配[共享数据源](../src/main/java/com/gameneko/aigame/persistence/SharedDatabaseConfiguration.java)。共享模式缺少配置、连接失败或迁移校验失败应中止启动。
2. [Compose 覆盖配置](../compose.shared.yaml)在内部网络启动 MySQL 8.4，复用独立命名卷。MySQL 以应用账号执行查询通过后，后端才启动。应用使用 `aigame` 库的账号，不使用 root。本机演练使用同一账号执行建表和读写，真实部署前拆分迁移与运行权限。初始化变量仅用于新卷，见 [MySQL Docker 初始化说明](https://dev.mysql.com/doc/refman/8.4/en/docker-mysql-more-topics.html)。
3. 后端使用 HikariCP 连接池。首版选 Spring JDBC，业务仓库可注入 JdbcClient，跨表写入由 Spring 事务管理。存档后续会有修订号条件更新和回合去重，显式 SQL 便于检查实际更新行数。无需先引入 ORM 或 Redis。
4. 由 Flyway 一处执行版本迁移。[V1](../src/main/resources/db/migration/V1__create_player_account.sql) 创建空的 `player_account` 表，Flyway 自己记录 `flyway_schema_history`。已应用的脚本保留原样，后续新增 `V2__说明.sql` 等。不要用删表、清历史或关闭校验处理失败。参见 [Spring Boot 数据库初始化](https://docs.spring.io/spring-boot/3.5/how-to/data-initialization.html)。
5. 共享后端容器通过回环地址查询 `/actuator/health`，包含数据源状态。原 `/api/health` 仅表示进程能响应。两者都不能证明注册、登录或跨账号数据隔离已通过。

**账号表约定**　保留 V1、V2 历史迁移校验值。V3 改用唯一用户名、密码哈希和 ACTIVE、DISABLED 两种状态。V4 按账号 UUID 关联自定义世界书、存档和回合。

## 手动验证

Windows PowerShell 7.4+，仓库根目录，JDK 21。以下为供开发者执行的命令。首次需要下载 Maven 依赖和容器镜像。不要提交或分享密码、完整环境变量或展开后的 Compose 配置。

### 1. 分开核对配置和真实数据库

```powershell
Set-Location D:\AIgame
.\mvnw.cmd "-Dtest=SharedDatabaseConfigurationTests" test
docker context ls
.\mvnw.cmd "-Dtest=SharedDatabaseIT,SharedPlayerIT" test
```

第一条检查模式与连接配置。第二条使用 Testcontainers 启动独立 MySQL，检查迁移、重复注册、事务、重建上下文和双账号隔离。失败先看 target/surefire-reports。

### 2. 启动独立项目

使用专用终端。首次生成两份不同的密码，保存到 Git 忽略的本机文件。已有文件会沿用，不重新生成。普通单人部署命令保持不变。

```powershell
Set-Location D:\AIgame
if (-not (Test-Path -LiteralPath .env.mysql)) {
    $appSecret = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    $rootSecret = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    @("AIGAME_DB_PASSWORD=$appSecret", "AIGAME_DB_ROOT_PASSWORD=$rootSecret") |
        Set-Content -LiteralPath .env.mysql -Encoding ascii -ErrorAction Stop
    Remove-Variable appSecret,rootSecret
}
$env:AIGAME_TAG = 'db-dev'
$dc = @('--env-file','.env.mysql','-p','aigame-db-dev','-f','compose.yaml','-f','compose.shared.yaml')
docker compose @dc up -d --build --wait backend
if ($LASTEXITCODE) { throw '启动失败，保留首次错误并查看下面的排障说明' }
docker compose @dc ps
docker compose @dc exec -T backend wget -qO- http://127.0.0.1:8080/api/session
```

预期 mysql 和 backend 均 healthy，未向宿主机发布端口。会话返回 shared 为 true、player 为空。若显示单人模式，请停止演练并核对两份 Compose 文件是否都传入。请勿直接执行 `docker compose config` 并分享其输出，环境变量中有数据库密码。

### 3. 检查迁移与持久卷

继续使用同一终端。下列 SQL 只读取表结构和迁移记录。

```powershell
$sql = 'SHOW CREATE TABLE player_account; SELECT installed_rank,version,script,checksum,installed_on,success FROM flyway_schema_history ORDER BY installed_rank;'
$client = 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysql -u "$MYSQL_USER" -D "$MYSQL_DATABASE"'
$sql | docker compose @dc exec -T mysql sh -c $client
docker compose @dc down
if ($LASTEXITCODE) { throw '拆除失败，请先检查容器状态' }
docker compose @dc up -d --no-build --wait backend
if ($LASTEXITCODE) { throw '重新启动失败，保留原卷' }
$sql | docker compose @dc exec -T mysql sh -c $client
```

核对 V1 至 V4 各有一条成功记录，重建前后 checksum、installed_on 不变。检查用户名唯一索引、账号状态和回合外键。不要加 `down -v`，该参数会删除本项目的数据卷。

### 4. 验证断库时拒绝启动

仅在上述独立练习项目执行。先停后端和数据库，再单独启动临时后端，避免 Compose 自动带起 MySQL。

```powershell
docker compose @dc stop backend mysql
if ($LASTEXITCODE) { throw '停止失败，请先核对项目' }
try {
    docker compose @dc run --rm --no-deps -T backend
    if ($LASTEXITCODE -eq 0) { throw '意外成功，请检查数据库依赖' }
} finally {
    docker compose @dc up -d --no-build --wait backend
}
docker compose @dc ps
```

预期临时后端因连接 MySQL 失败而非零退出，恢复后两个容器重新 healthy。若临时后端持续运行，按 Ctrl+C 并保留日志，单独执行恢复命令。镜像缺失、命令错误等其他失败不算通过。结束时执行 `docker compose @dc down` 并关闭专用终端，保留 .env.mysql 与命名卷。

**排障**　先看 `docker compose @dc ps -a` 和 `docker compose @dc logs --tail 80 mysql backend`。MySQL 不健康先查初始化错误和已有卷的原密码，修改环境文件不会自动改库内口令。后端连接失败检查主机名 mysql、权限和连接参数。迁移缺失检查 [.dockerignore](../.dockerignore) 与 JAR 内 db/migration。校验不一致先找回已应用脚本并核对实际表结构，再决定后续迁移。升级前需独立备份数据库和文件卷，第 1 课的文件备份未包含 MySQL。
