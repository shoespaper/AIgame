# 项目历史遗留与重复入口清单

2026-12-18 更新 · [构建和真实 GM 验收](off-09-and-legacy-test-report.md)

本轮已处理第一节 H01–H07。第二节仍需玩法决定，第三节保留各自职责，OFF-07 和 OFF-08 继续暂缓。早期调查基线为 `8d5c40a`，以下历史分析保留当时的现象和提交依据。

## 一、建议处理及实施结果

| 进度 | 编号 | 优先级 | 改动 |
|---|---|---|---|
| [x] | H01 | P0 | 开战声明按参数名复用，保留掉落与退路，详见 [OFF-09](off-09-retreat-zero-ap-fix-design.md) |
| [x] | H02 | P0 | 武器、护甲槽改存 weaponId、armorId。装备按 itemId 推断槽位，战斗取值和最后一件保护按同一 ID 判断 |
| [x] | H03 | P1 | 旧模板对照脚本只作归档，手动评测按 inventory、hungerLevel 和实际可选项读取 |
| [x] | H04 | P1 | 移除拾取专属随机源，拒绝 seed、proposalSeed 等额外参数 |
| [x] | H05 | P1 | 无模板时允许任意背包物品的野外拾取，统一条目校验和合并，逐项回执 |
| [x] | H06 | P2 | 移除未挂载的旧游玩页面、组件与废弃样式，保留 GameView 及其使用的存档界面 |
| [x] | H07 | P2 | 批量入包归 ApInventory.addAll，经验归 ApPlayer.gainExperience，各处保持原发放时机 |

### 野外拾取和换装

无模板下，GM 判断场景中是否有可拾取物。确认拾取才提案 `acquire_item`，参数 `items` 是 [ApItemProtocol](../src/main/java/com/gameneko/aigame/rulesets/ap/ApItemProtocol.java) 条目列表。支持食品、货币、材料、消耗品、战利品、武器、护甲、饰品，可自定义名称。无效果填 `effects: {}`。引擎检查类型、计数和已实现效果，分配或复用条目 ID。同质叠加，同名异属性分开。NPC 交付、战利品、任务发奖各走原链路。显式开启模板仍按模板类别与品质生成，不能绕过模板。

[打开换装 HTML 草图](equipment-id-preview.html)。两件同名护甲按减伤区分，点击“立即装备”切换已装备标记，换下的衣服仍在包中。模拟战斗时隐藏换装入口。示例只改页面状态，正式界面依据服务器提供的选项与修订号操作。装备数据结构变更按开发期约定不兼容旧存档。

### 2026-12-16 修复前调查

下文的“当前”指调查时版本，文件链接指向工作区，旧行号仅供基线定位。

### H01　参数表扩展后旧下标仍生效

`493052b` 引入撤退，`2b2e70a` 的无模板分支通过索引 1 复用退路参数。`0ecc0c6` 增加掉落清单后，[完整表](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L57)顺序为 monsterId、loot、retreatOpen，[OFF 分支](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L204)仍取索引 1。解析器接受退路，GM 所见清单却未列出它。按参数名替换 monsterId 的说明，其余声明原样复用。验证 ON/OFF 的提示、解析、缺省和来源校验，勿简单改为索引 2 丢掉 loot。

### H02　装备沿用早期名称引用

`ac43cd5` 已有装备动作，`0ecc0c6` 改为统一背包。[同质判断](../src/main/java/com/gameneko/aigame/rulesets/ap/ApItem.java#L53)允许同名不同属性分条，但[装备校验和写入](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L144)仍使用名称和槽位，[战斗属性](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L711)按名称取首条，[交易保护](../src/main/java/com/gameneko/aigame/rulesets/ap/ApExchangeRules.java#L35)也比较名称。

例如背包里两件同名衣服的减伤不同，当前不能可靠指定第二件，也可能阻止交出未穿的那一件。这是代码可推导的风险，未据此认定已有玩家损失。建议初始化、装备动作、槽位、属性读取和最后一件保护都用物品 ID，显示时解析名称。验证换序、切装、出售非装备条目、同一堆保留最后一件及读档。若变更界面，在专项需求中补 HTML 草图。

### H03　旧评测脚本可能给出错误结论

[模板对照脚本](../evals/archive/ap-template-modes-2026-12-08.py.txt#L309)仍读 resources、NPC 库存和金额，第 350、376 行还调用 use_potion、wait。[旧手动评测](../evals/manual-live-evaluation.py#L155)仍摘要 resources 和 hungry。`0ecc0c6` 已改玩家背包，`2b4dc04` 已去掉旧等待。另有[通用提案提示](../src/main/java/com/gameneko/aigame/narrative/DefaultNarrationService.java#L179)在禁止替代动作的反例中提到 wait，它并非可选动作。

保留历史证据，区分旧版本回放与当前验收。仍用于当前版本的脚本应读取 player.inventory、systems.hungerLevel 和真实 actionChoices，选择实际物品 ID，区分战斗休息和主动进食。模型桩脚本只评协议。先离线检查状态路径、选项及断言，不为整理启动付费评测。

### H04　拾取动作存在两层无效种子

`d038b43` 曾生成 proposalSeed。[当前解析](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L757)还按 proposalSeed、seed、0 取值，而[公开参数](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L252)只有名称、类别和品质。[结算](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L345)构造随机源，[createItem](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L386)只检查其非空，属性完全来自物品定义。

建议移除拾取专属 seed、双重回退和无效随机源，拒绝多余入参。核对拾取属性、合并数量和回执 ID。NPC 性格、互动和日结仍使用随机数，不应全局删除 seed。

### H05　同一背包的多种物品输入方式

`d038d98` 时期已有 acquire_item，当前按类别与品质生成一件，OFF 通过[内置表](../src/main/java/com/gameneko/aigame/rulesets/ap/ApTemplateContent.java#L32)建立效果加 common 的键。后来[交易接收及怪物掉落](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L798)和[委托清单](../src/main/java/com/gameneko/aigame/rulesets/ap/ApQuestTerms.java#L81)使用 ApItemProtocol，能描述多种物品、数量和效果。交易收礼能表达的面包或工具，纯拾取未必能表达。

先明确野外拾取是否允许任意物品。若允许，复用已有条目协议与上限，明确生成权限，保留模板模式的规则限制。不能借交易伪造拾取，也不能让拾取绕过交易确认或重复发放任务奖励。验证多份食品、同名异属性、非法效果、数量溢出。此项属于能力差异，未确认需要放宽发放范围。

### H06　旧游玩页面已脱离路由

`a567d61` 的 PlayView 在 `ef33918` 被 GameView 替代。[当前路由](../frontend/src/router.ts#L13)的开局和读档均进 [GameView](../frontend/src/views/GameView.vue#L376)，使用 [ActionPopover](../frontend/src/components/ActionPopover.vue#L72)。旧版 PlayView 仍引用 NarrativeTurn，后者的“更多行动”容易误导代码核对。当前 frontend/src 未找到挂载 PlayView 的入口。

建议删除前检查独立构建、动态加载与测试引用。SavesView 虽然也没有独立路由，但由 GameView 直接渲染；NarrationRetryNotice 也有其他调用。验证新开局、读档、重连、行动弹层和交易卡。旧原型可保留并注明版本。

### H07　抽离战斗后留下重复辅助方法

`0ecc0c6` 拆出 [ApBattleRules](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L47)，其中 applyExperience、addAll 与 [ApRulesetRuntime](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L472)实现相同。两处均委托玩家和背包对象处理。若后续再改，优先由 ApInventory 提供批量添加、玩家复用 gainExperience，保留各事件的结算时机与回执。用战利品、委托尾款和最后一项溢出对照验证，无需新建通用奖励服务。

## 二、有内部实现，但常规玩家入口未接通

`d038d98` 曾集中引入任务、人物及战斗规则。当前核对了 [AP 动作声明与解析](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L194)、生产构造点和[底层测试](../src/test/java/com/gameneko/aigame/rulesets/ap/ApCombatStatusTests.java#L76)。以下条目仍有实现和直接测试，不能据测试通过认定玩家已经能用，也不能凭未公开就直接删除。

| 编号 | 内部能力 | 当前差异 | 后续决定 |
|---|---|---|---|
| H08 | ProgressQuest 与 Objective | [发布](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L864)创建空目标列表。[进度与完成校验](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L170)仍支持非空目标。[测试](../src/test/java/com/gameneko/aigame/AdvancedApFeatureTests.java#L55)手建目标并调用进度动作 | 决定是否支持结构化计数委托。若接通，需要可信计数依据，不能仅开放任意加进度 |
| H09 | RecordNpcLifeEvent、SetNpcStatus | [底层](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L333)支持记录生活事件、更新人物状态，未找到常规提案解析入口 | 区分引擎内部行为与需要 GM 提案的行为。TickNpcs 有[日结调用](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L629)，不要一并删除 |
| H10 | HEAVY、DODGE、FOCUS | [战斗枚举](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattle.java#L13)与规则存在，[玩家允许列表](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L45)未开放，当前敌方策略也没有选用 | 先核对玩法方向，再决定清理或单独设计。CHARGE、RELEASE 为敌方策略真实使用，不能按无玩家按钮删掉 |

## 三、相似但暂时保留

| 编号 | 相似入口 | 核对结论 |
|---|---|---|
| H11 | learn_ability / create_skill | `ac43cd5` 的已有定义学习与 `05aabe9` 的新能力创建，最后都落到 [LearnAbility](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L272)。普通学习和自定义命名的输入需求确有差别。[OFF-08](off-08-skill-learning-fix-design.md)暂缓，先明确训练代价和授予时机 |
| H12 | rewardType / terms / grant_experience | [OFF-06](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L855)允许固定奖励档或具体物品条款，显式两者互斥。grant_experience 同时是档位名和独立动作，前者在验收时结算，后者可单独加经验。保留场景区别，避免 GM 在自动发奖后额外补一次 |
| H13 | offer_quest / offer_quests / offer_and_accept_quest | [单项、批量、复合](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L546)分别解决数量和明确授权问题。复用单项结算，不能把询价或查看等同接取 |
| H14 | rest / battle_rest，advance_time / advance_day | [休息与推进](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L194)有场景、资源和时间跨度差异。战斗休息不恢复生命，跨日需处理经过的餐段。保留 |
| H15 | [同步叙事](../src/main/java/com/gameneko/aigame/api/NarrativeController.java#L32) / [流式回合](../src/main/java/com/gameneko/aigame/api/NarrationStreamController.java#L52) / [直接动作](../src/main/java/com/gameneko/aigame/api/GameSaveController.java#L58) | `58b2f70` 到 `f18e1c4` 演进。前端[实际使用带回合 ID 的流式路径](../frontend/src/api/client.ts#L214)。同步叙事由服务端生成新 ID，调用方重发不具备同一回合恢复语义。直接动作另有来源权限和用途。先盘点调用方及测试，禁止用旧路径替代玩家验收 |
| H16 | 世界构建 answer / answer/stream | [两入口](../src/main/java/com/gameneko/aigame/api/WorldbuildSessionController.java#L48)均调用 worldbuild.answer，流式路径额外发布进度。[前端](../frontend/src/api/client.ts#L287)使用流式。保留同一业务实现，删除端点前核对调用方 |

## 四、清理边界

旧 consume_ration、use_potion、claim_quest_reward、wait 在当前 AP 公开动作中均已找不到，不能将它们再列为现行重复动作。旧脚本、旧报告和注释要分别判断用途。模板开关、模型提案与直接选项、候选状态与确认事件各自承担不同职责，本清单没有建议一并撤掉。任何清理都应先锁定实际可达路径，核对测试、提示、脚本与文档，再分别实施。
