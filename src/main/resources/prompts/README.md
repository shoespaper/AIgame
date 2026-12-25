# 模型提示词索引

[PromptText](../../java/com/gameneko/aigame/narrative/prompt/PromptText.java) 登记 UTF-8 Markdown 资源。启动时世界构建等服务首次引用该枚举，就会一次读取全部指令，缺失或空白会报告路径并阻止启动。编辑后需重新打包并重启。资源随 Git 版本发布。

## 从调用场景找文件

| 场景 | 组装顺序与入口 |
|---|---|
| 普通游玩 | [GameplayPromptBuilder](../../java/com/gameneko/aigame/narrative/GameplayPromptBuilder.java) 组合 [GM](gameplay/gm.md)、引擎动作清单。有动作时附参数协议和[物品指代](gameplay/items.md)。共用文风之后补充[玩家意图](gameplay/intent.md)，明确咨询例外 |
| 开场提案 | GM、[开场](gameplay/opening.md)、[地点](gameplay/location.md)、引擎动作及参数协议。用户消息用[序章要求](gameplay/opening-input.md) |
| 结算后描写 | [回合引言](gameplay/turn-intro.md)或[开场引言](gameplay/opening-intro.md)加开场要求，随后使用[确认事实](gameplay/confirmed.md)。只描述已结算结果 |
| 以上场景共用 | [场景](gameplay/scene.md)、[文风](gameplay/style.md)，有约定时追加[约定](gameplay/agreements.md)。发生错误时追加[提案](correction/retry.md)、[开场](correction/opening-retry.md)或[描写](correction/confirmed-retry.md)对应的纠错说明 |
| 剧情外咨询 | GmConsultation 使用[答疑](gameplay/consultation.md)，独立于游玩提案 |
| 世界构建 | WorldDraftModel 分别将[草案](world/draft.md)和[独立 Judge](world/judge.md)与[共同标准](world/criteria.md)组合。保存时使用[元数据](world/metadata.md) |
| 模板提案 | ConfirmedTemplateRegistry 在模板开关开启时使用[提案](template/proposal.md)、[生成](template/generation.md)与[引用](template/references.md)或[补齐](template/repair.md)，按所选引擎附[规则](template/rules.md)，最后给出[素材约束](template/materials.md)和[响应示例](template/example.md)。默认关闭，加载静态指令不会读取世界模板目录 |
| 格式修复 | OpenAiCompatibleNarrativeProvider 的独立[格式纠错](correction/format.md)只修正表示方式。单次游玩调用的重试由业务层管理 |

## 修改约定

- 新增文件时在 PromptText 登记，保留文件末尾换行。带有格式参数的文件使用 Java String.formatted，%d 表示数量，%s 表示文本或结构化上下文，字面百分号写成 %% 。参数含义见对应调用处。不要把用户输入当作格式字符串。
- [CorrectionHints](../../java/com/gameneko/aigame/narrative/prompt/CorrectionHints.java) 集中维护短纠错语句。错误分类和字段路径来自 NarrativeProviderException，真实拒绝原因随本轮请求传递。
- 数量和长度限制由 NarrativeResponse 等协议类定义。NarrativeProviderConfiguration 提供提案与已结算两套响应约束，由提供器在发送前追加。动作和参数由所选引擎通过 SupportedAction 提供，复杂参数边界来自 ActionProtocol。
- 玩家原文、历史、已确认事件和权威快照作为独立数据发送。修改时可用 GameplayPromptBuilderTests 检查阶段隔离和协议边界，用已有模型调用日志核对最终消息。
