# 日志分流与导出验证记录

2026-12-25，Windows，Java 21.0.2、Maven 3.10.0、Node 24.19.0。验证目标为日志文件分流、回合关联、摘要导出和评测证据配对。通过条件为同一回合只出现一次实际提交，重连沿用结果，筛选准确且附件没有模型原文字段。

## 构建与测试

|检查|结果|
|---|---|
|[后端离线 verify](../target/logging-final.txt)|267 项，266 通过，0 失败，0 错误。SceneBackgroundTests 中的真实生图测试缺少 AIGAME_LIVE_ARK_TEST_KEY，跳过 1 项。已生成可执行 JAR|
|[前端生产构建](../target/logging-frontend.txt)|vue-tsc 和 Vite 构建通过|
|[前端 Node 测试](../target/logging-node.txt)|5 项通过，含下载参数、部分读取和截断提示、回执请求 ID、导出失败保留 ID。使用模拟 fetch 与下载对象|
|评测脚本|检查 evals 顶层 Python 文件语法，用真实生成的测试日志离线关联 33 对摘要与原文，按请求筛选通过|

## 协议和规则测试（模拟模型）

|范围|输入、输出与状态|结论|
|---|---|---|
|[模型协议](../src/test/java/com/gameneko/aigame/narrative/NarrationOutputReliabilityTests.java)|模拟 HTTP 模型端点，输入 input，前两次截断，第三次返回有效 JSON。输出上限依次为 256、512、1024。另模拟 400 拒绝。未触发游戏写入|三个不同 attemptId 分别配对，保留截断回复，摘要无原文字段，上游错误自由文本不写入。仅验证解析和诊断|
|[回合恢复](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java)|模拟 NarrativeProvider。玩家输入“继续走到下午”，首次提议 advance_time，随后 9 次描写失败。修订号 0 → 1，时段为 afternoon。更换流控制器后同一回合恢复，修订号仍为 1|提交一次，返回 committed + receipt_only，原因 invalid_model_output。重连有 turn.recovered，未二次结算。见[回合摘要](../target/log-smoke-zzqofj7c/turn.jsonl)|
|[导出边界](../src/test/java/com/gameneko/aigame/logging/LogExportTests.java)|构造多卷、损坏行、半行、混合旧文件、原文、跨请求记录、2,001 条匹配和超过 5 MiB 的样本。无游戏写入|按完整行限制大小与数量，损坏或缺卷返回提示。非法过滤、非本机、关闭导出和空数据均拒绝下载|

[最终测试目录](../target/logs/test-25328/)中共 180 条 turn.started，171 条 turn.finished 和 9 条 turn.recovered。171 条处理中，137 条已提交且描写完成，16 条已提交仅回执，1 条提交后发生失败，14 条未提交且失败，3 条未提交且需澄清。测试包含刻意制造的失败，不能用于推算实际游玩成功率。四类摘要共 1,694 条，未出现模型消息、回复或拒答字段。原文文件有 33 条，包含模拟消息，仅在本机查阅。

## 实际 HTTP 下载

使用 [本地验证脚本](../target/logging-smoke.py) 在随机回环端口启动打包服务，复制测试日志至临时目录并把游戏活动卷改为 .1。没有读取玩家存档。实际 GET 接口返回 [最近 300 条](../target/log-smoke-zzqofj7c/recent.jsonl)、[按请求筛选 6 条](../target/log-smoke-zzqofj7c/request.jsonl)、[按回合筛选 10 条](../target/log-smoke-zzqofj7c/turn.jsonl)。三个附件时间有序、关联标识匹配、响应条数正确、禁止缓存，均无原文和堆栈。缺少回合标识返回 400，无匹配返回 404。验证进程已停止。

## 首轮问题与复验

- 首轮定向 79 项通过，但外部配置优先，导致测试日志写入新建的 logs/dev。该批文件已移至 [首轮目录](../target/logging-first-test/)。两个 Spring 集成测试入口显式覆盖目录与运行标识后，全量复验只产生 target/logs/test-{PID}，原有 logs/aigame.log 和历史压缩包保留。
- 旧 OFF-01 测试写入固定历史报告目录。已从执行前备份还原历史文件并核对内容一致，后续生成文件位于测试目录的 off01 子目录。
- 前端并行测试首次出现 Vite WebSocket 端口冲突提示。关闭新增测试的 WebSocket 后复跑 5 项通过，无端口冲突。

## 真实模型与覆盖限制

本轮为基础设施构建与测试。真实 GM、真实生图调用均为 0，付费 token 和费用均为 0。未评价玩家意图识别或 GM 正文质量。没有进行浏览器人工点击、持续负载或真实磁盘写满验证。跨卷读取使用预置的卷文件，未对全部五类文件逐一写满触发滚动。target 下的本机附件会随构建清理而失效。
