# 日志系统与导出日志开发需求

**分卷日志与按回合导出已实现**

[打开日志设置与请求 ID 弹窗 HTML 草图](logging-preview.html)。可切换导出方式，演示左侧按钮、复制和无 ID 的状态。草图使用示例数据，选择仅在本页有效，不访问真实日志接口。

玩家遇到异常时可以复制请求 ID，再导出日志，按同一个 ID 查找失败发生的环节。文字交互主界面顶部不再显示请求 ID 行。

[打开导出范围交互草图](logging-optimization-preview.html)。可切换游戏回合、单次请求和最近记录，演示缺卷和无匹配状态。草图只使用示例。正式页面采用下拉选项，下载后根据服务器响应显示条数和完整性提示。

## 设置交互

| 操作 | 页面行为 |
| --- | --- |
| 点击顶部「设置」 | 展开「模型配置」「显示设置」「日志设置」，留在当前页面 |
| 点击「模型配置」 | 跳转到现有模型配置页面，复用现有的配置读取和保存功能 |
| 点击「日志设置」 | 在「日志文件（.log）」和「请求 ID」间单选。默认文件，浏览器允许时在本机记住选择。切换选项只改变按钮用途 |
| 在游戏页操作 | 左侧状态栏开关下方，第一项为「导出日志」或「请求 ID」，其下依次为「保存」「退出」。没有游戏工具栏的页面在「日志设置」内提供同一操作 |
| 点击「导出日志」 | 打开范围选择框，确认后下载。游戏内优先使用当前提交或最近回合，其他页面默认最近摘要。导出失败、部分可读或超限均在弹窗中提示 |
| 点击「请求 ID」 | 弹窗显示本页最近一次失败请求的 ID，可复制、关闭或按 Escape 退出。关闭后可再次打开。没有 ID 时显示提示并禁用复制。剪贴板不可用时选中全文供手动复制 |

顶部菜单与游戏页共用 `frontend/src/components/LogExportButton.vue`。保留 `/settings` 作为模型配置页的直达路由，首页现有的「设置」快捷入口继续直达该页。顶部菜单再次点击「设置」、点击菜单外或按 Escape 时收起。普通错误与流式请求失败共用最近一次失败的 ID，切换路由或收到无 ID 的新错误时清空。ID 不写入本地存储，查看时不请求日志文件。

## 日志记录

每个 API 请求由后端生成 `requestId`，写入 MDC 和响应头 `X-Request-Id`。请求结束后清理 MDC。请求摘要记录路由模板、HTTP 方法、响应状态和服务端耗时。错误响应沿用 `error`，增加 `code` 和 `requestId`。前端在收到带请求 ID 的错误响应时提供复制入口。浏览器未收到响应时显示连接失败提示。

| 场景 | 需要记录的信息 |
| --- | --- |
| 模型调用 | 模型名称、业务阶段、请求内逻辑调用序号、网络尝试次数、响应格式、耗时、上游 HTTP 状态、输出预算与可用 token 用量。区分上游拒绝、回复解析失败、业务校验失败和 Judge 正常退回。 |
| 动作处理 | 动作接口记录游戏 ID、可选引擎 ID、动作类型和两侧版本。叙事回合用请求 ID 关联模型提议、动作拒绝以及存档写入结果 |
| 初始化与存档 | 世界书或模板 ID、游戏 ID、操作类型、失败阶段及异常类型。区分读取、解析、临时文件写入与文件替换失败 |
| API 异常 | 在统一异常处理出口记录最终错误码和请求 ID。对意外异常保留经过安全处理的堆栈，同一失败只记录一次堆栈 |

动作诊断基于 `ActionIntent` 和引擎中立的结果。未选引擎时提交引擎动作，记录 `engine_required`。AP 等具体引擎的内部诊断由各引擎自己记录。

复用 SLF4J 和 Spring Boot 的 Logback 配置。控制台保留可读输出，文件以 UTF-8 逐行写入 JSON，开发目录默认为 `logs/dev/`。日志目录与存档目录分开，并加入 `.gitignore`。

每次模型调用及重试记录实际发送的系统消息、用户消息和收到的模型回复原文，包括截断的回复和模型拒绝说明。其他事件使用结构化字段记录。API Key、认证头、应用接口的请求体和存档文件原文不得写入日志。

上游 HTTP 错误响应仅在内存中用于分类。记录固定诊断码和证据来源，字段包括 `upstreamDiagnosis` 和 `diagnosisSource`。可选字段 `upstreamErrorCode`、`upstreamErrorParam`、`upstreamRequestId` 须通过固定白名单或安全格式校验。上游错误响应原文和自由文本不写入日志。能从上游错误识别 JSON 模式缺少关键词时记录 `upstream_error`，根据实际请求推断时记录 `request_inspection`，无法分类时记录 `unclassified_upstream_error`。

在同一 `requestId` 下，用 `operation` 和 `callIndex` 关联生成、Judge 验收与类型提取。`attempt` 是该逻辑调用内的网络尝试次数。解析失败可记录安全字段路径、目标类型或行列位置。业务验收另记结果、原因、字段和可用的数值，例如正文实际字符数、长度上限或 Judge 修订意见条数。

## 异常处理与诊断边界

Filter 负责请求 ID 和请求摘要。HTTP 异常处理器负责最终失败的响应和日志。诊断层维护允许记录的字段和安全堆栈格式。模型传输适配器统一记录单次尝试和上游错误，模型协议组件在校验输出时记录字段或验收结果。应用编排消费校验后的结果，并通过类型化异常传递业务语义。文件适配器在写入成功后记录提交结果。

只有需要重试、降级、清理或补充错误语义时，才在对应位置捕获异常。转换后的异常保留原始原因。清理失败附加到原始异常，供统一出口排查。

| HTTP 状态 | 代表性错误码 |
| --- | --- |
| 400 | `INVALID_REQUEST`、`INVALID_JSON`、`UNSUPPORTED_ENGINE` |
| 404 | `SAVE_NOT_FOUND`、`SESSION_NOT_FOUND`、`LOGS_NOT_AVAILABLE` |
| 409 | `REVISION_MISMATCH`、`CONTENT_ALREADY_EXISTS` |
| 422 | `ENGINE_REQUIRED`、`ENGINE_ACTION_REJECTED`、`WORLD_ACTION_REJECTED` |
| 500 | `INTERNAL_ERROR`、`PERSISTENCE_FAILED`、`LOG_EXPORT_FAILED` |
| 502 | `NARRATIVE_PROVIDER_FAILED` |

前端收到 `REVISION_MISMATCH` 后刷新最新存档。未明确分类的 `IllegalArgumentException` 走内部错误出口，返回通用提示和请求 ID。

## 日志级别与调试配置

保留现有的 `logging.level.root=INFO`。控制台和日志文件使用相同的记录级别。常规排障需要请求摘要、重试和错误的上下文，默认从 `INFO` 开始记录。控制台不输出原文与键值对。

| 级别 | 场景 |
| --- | --- |
| `ERROR` | 模型调用最终失败、存档 I/O 失败、未处理异常。意外异常按日志字段规则保留安全的堆栈 |
| `WARN` | 模型调用即将重试、应用通过降级继续运行。记录原因和本次尝试次数等可用信息 |
| `INFO` | 普通 API 请求摘要、动作提交结果，以及参数校验失败、版本冲突等预期业务拒绝。拒绝仅记录原因码及必要上下文 |
| `DEBUG` | 例行健康检查成功的摘要，以及定位问题所需的阶段耗时、模型重试预算变化等细节。同步遵守日志字段白名单 |
| `TRACE` | 第一版不设常规采集点 |

默认配置放在 `config/logging.properties`。需要排查某个模块时，只临时把对应包的级别调到 `DEBUG`。例如排查模型调用，在 Spring Boot 启动参数中加入 `--logging.level.com.gameneko.aigame.narrative=DEBUG`，复现完成后移除该参数。健康检查失败仍按实际失败原因记录。


## 文件滚动与保留

[分卷和关联字段设计](logging-optimization.md)列出五类文件和保留容量。每类独立按大小滚动，.1 是最近一卷。游戏与模型摘要各保留 3 卷，其余各 2 卷，数量均含活动卷。模型原文每卷 10 MiB，其他每卷 5 MiB。开发运行使用 logs/dev，Spring 集成测试使用 target/logs/test-{PID}，评测启动脚本在各样本目录配置独立 logs 子目录与 runId。旧混合文件和压缩包不参与导出。

## 导出接口

GET /api/settings/logs/export 仅接受本机连接，受 aigame.logging.export-enabled 控制。参数不接受路径。成功返回 UTF-8 text/plain 附件，禁止缓存。

|参数|范围|
|---|---|
|无|四类摘要卷中最近 300 条完整记录|
|requestId|单次请求 UUID|
|gameId、turnId|游戏标识与回合 UUID 同时匹配，覆盖重连请求|

各卷按打开时大小分块读取，略过未换行的尾部。按时间升序归并，同一文件时间相同的行保留原顺序。定向查询最多保留最近 2,000 条。所有查询的附件上限为 5 MiB。只输出允许的字段，不导出模型原文、异常堆栈、未知字段或启动自由文本。X-Log-Count 表示行数，X-Log-Partial 表示检测到不可读记录或缺卷，X-Log-Truncated 表示超过查询限制。未找到记录返回 404，条件冲突或标识非法返回 400，禁用或非本机访问返回 403。滚动清理导致的历史缺失可能无法检测。

## 排查与验证

1. 先查 game.log 的 turn.finished，用 commitStatus 和 narrationStatus 分别判断写入和描写。turn.recovered 表示已有回执。turn.stream.finished 记录本次连接发送结果，不代表玩家已读。
2. 按游戏和回合查找各连接的 requestId。核对 game.save.completed 的 purpose 和 revision。区分一次结算、描写归档及其他用途的保存。
3. 在 model.log 查看 phase、businessAttempt、operation、callIndex 及网络 attempt。需要查看实际输入输出时，在本机 model-content.log 通过 attemptId 配对。评测脚本仅在本地关联原文。
4. 修改时验证重连、结算后回执、模型回复截断、上游拒绝、跨卷查询、半行、部分损坏、容量限制、本机访问和下载失败。验证原文未进入摘要、控制台及附件。
