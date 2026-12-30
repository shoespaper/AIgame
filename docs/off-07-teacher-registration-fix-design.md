# OFF-07 重要授业人物登记与技能来源修复方案

2026-12-16 · P1 · 设计待确认，尚未实施。关联[无模板问题清单](ap-no-template-issue-checklist.md#off-07重要授业人物未登记)。

**建议让一次 NPC 授业同时确认两件事，谁教了玩家、玩家学会了什么。** 已登记的人物直接引用原 ID。确实初次登场时，AP 在同一次学习结算中先登记人物，再授予能力。任一步失败，人物、能力、地点都不提交。玩家无需多说一次“请登记何叔”。

## 1. 原始问题与证据边界

[石桥边镇第 6 回合原始记录](../.evaluation/2026-12-08-manual-live/runs/off-stone-2/turn-006.json)中，玩家说「我去何叔的铁匠铺，请他在我出发前教一点用短剑架挡的本事。」

| 核对项 | 该次记录 |
|---|---|
| 提案前 | 模型收到的快照位于阿岑草药铺，人物有乔里、队长杜衡、阿岑，技能为空 |
| GM 提案 | `create_skill`，实例 ID 为 `shortsword_parry`，效果为 `defend`。另提交地点变更到何叔铁匠铺。未提出人物登记 |
| 服务端结果 | 修订号 7。地点已变，技能列表有短剑架挡，确认事件为 `learn_ability`，人物仍是原来三人 |
| 玩家看到的正文 | 何叔亲自示范、喂招并送客。再次找他时，权威人物列表中没有可引用的何叔 |

该回合没有 NPC 类型拒绝，也没有证据表明已登记的人物被前端漏画。原记录使用当时的数据结构，下文按当前代码的 `player.skills`、`player.spells`、`systems.npcs` 验收。本次以历史记录和静态代码核对为依据，未重跑真实模型。

**与 OFF-08 分开验收。** OFF-07 已有能力，缺少授业人物和来源关联。OFF-08 处理正文宣称学会、实际没有能力的情况。请教、示范、练习都不自动等于正式学会，何时达到学习条件仍由 GM 根据剧情判断。

## 2. 当前代码核对

下列链接按本次核对时的行号定位。

| 环节 | 已实现 | 仍需修复或明确 |
|---|---|---|
| 提案 | [NarrativeResponse](../src/main/java/com/gameneko/aigame/narrative/NarrativeResponse.java#L18) 每次有一个可空 action 和世界更新。[AP 动作说明](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L217)要求持续互动人物登记、已有商人复用 ID | 单一 action 无法并列传两个独立动作。学习指令没有要求标明来源，GM 提交合法学习动作就能结束本回合 |
| 人物登记 | [参数解析](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L775)接收 npcId、name、npcType，关闭模板时类别可省略，默认 other。[规则校验](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L186)拒绝空标识、空姓名与重复 ID，内置规则允许自由类别 | 换 ID 后同名仍可能再次登记。当前只证实 OFF 漏登记，同人多 ID 作为预防性边界 |
| 人物状态 | [ApNpc](../src/main/java/com/gameneko/aigame/rulesets/ap/ApNpc.java#L9)保存身份、地点、状态和互动等。[创建逻辑](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L449)从匹配模板读取 canTrain，无匹配时为 false | canTrain 目前不参与学习校验。不能把它作为 OFF 授业硬门槛，也不因某次授业就承诺该 NPC 永久提供训练 |
| 学习入口 | [create_skill](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L910)校验新 ID、名称及效果。 [learn_ability](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L735)按已有定义解析。两者进入 [LearnAbility](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L136)，检查定义、重复学习、属性前置 | 创建入口会拒绝未声明的老师字段，已有定义入口当前只取能力 ID，额外参数不能建立人物关联。两条路径都要改 |
| 结果与保存 | [学习结算](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L272)写入技能或法术，发 learn_ability。[Ability](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L598)保存机制和模板 ID | 缺少授业人 ID。单独登记的 [npc_registered](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L319)含“本次只登记人物”和交易提示，直接拼到学习事件前会自相矛盾 |
| 地点 | [GameActionService](../src/main/java/com/gameneko/aigame/application/GameActionService.java#L147)筛选更新后先按原快照解析动作，再合入世界更新。[登记地点](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L703)取引擎所见的世界地点 | 若直接复用原登记路径，边移动边拜师可能把何叔登记在阿岑草药铺。这是代码推导的风险，原回合根本没有登记 |
| 其他交互 | [委托校验](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L157)检查委托人存在且 ACTIVE，交差核对绑定 ID。[交换](../src/main/java/com/gameneko/aigame/rulesets/ap/ApExchangeRules.java)要求活跃 NPC，沿用玩家确认卡。[发布并接取](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L546)已有一个意图内分步处理的先例 | 复用已登记身份即可。本项不合并委托、支付、学习等任意动作，也不改变现有交易授权 |
| 展示 | [状态解析](../frontend/src/components/statusPresentation.ts#L251)分别读取玩家技能、法术和系统 NPC，按类别分组。[侧栏](../frontend/src/components/StatusSidebar.vue#L206)已有 NPC 条目 | 现有列表能显示新增人物与能力。此次不增加师承标签、拜师按钮或新页面，无前端变更，无新增 HTML 草图 |

## 3. 当前链路

```mermaid
flowchart TD
    A[玩家去铁匠铺请何叔教架挡] --> B[GM 读取快照和历史]
    B --> C{本轮选择的动作}
    C -->|原记录 create_skill| D[解析新能力]
    C -->|learn_ability| E[读取已有能力定义]
    D --> F[校验能力和前置条件]
    E --> F
    F --> G[只写入能力并发出 learn_ability]
    C -->|register_npc| H[只登记人物并发出 npc_registered]
    C -->|无动作| I[保留叙事或世界更新]
    G --> J[合入允许的世界更新并保存变化]
    H --> J
    I --> J
    J --> K[按确认结果描写并展示]
    K --> L[原例短剑架挡存在 何叔缺席]
```

即使提醒 GM 首先登记，也需要另一轮才能完成学习，期间玩家可能转移话题。单改提示无法让引擎核对技能来源。全面开放多动作还会引入顺序、授权、战斗轮次和部分失败问题。本次只允许学习依赖一名授业人，复用现有结算、保存与重试机制。

## 4. 修复设计

### 4.1 谁需要登记

| 情况 | GM 的选择 | AP 应确认的变化 |
|---|---|---|
| 问路、闲聊、听说某位师傅、旁观示范 | 正常叙述 | 不因出现人名就建档 |
| 已约好长期训练、正式拜师，但还没掌握能力 | 新人物用 register_npc，已有人物沿用 ID | 只登记必要人物，不发能力，不自动加好感 |
| 本轮正式从某人学会技能或法术 | 在原学习动作中标明授业来源 | 新人物和能力同次提交，已有人物只新增能力及引用 |
| 独自领悟、读书自学等无现场授业人 | 明示独立学习 | 不创建虚拟老师。书的作者不自动成为可交互人物 |
| 同名或指代不足以确定人选 | GM 用 needs_input 询问可区分的姓名、店铺或身份 | 不提交规则动作，不猜 ID，不从历史正文推断并代填 |
| 新人物要发布委托或交易 | 先按既有流程登记，下轮承接 | 未完成登记不发布依赖该人的合同，不成交、不扣款 |

### 4.2 学习动作的最小增量

保留 `create_skill` 与 `learn_ability` 的现有能力参数。仅在无模板 AP 的 GM 学习提案中增加下表字段。采用平铺参数，避免重复嵌套一套完整 NPC 对象。姓名与能力名称分别用 teacherName 和 name。

| 业务参数 | 用途 | 限制 |
|---|---|---|
| learningSource | independent 或 npc | GM 必填。缺失返回纠错，不能静默降级为自学 |
| teacherNpcId | 授业人的稳定标识 | npc 模式必填。引用已有 ID 时须存在且 ACTIVE |
| teacherName | 仅供首次登记的新人物姓名 | 仅 ID 不存在且明确创建新人物时填写。未知 ID 缺姓名就拒绝，不生成匿名人物 |
| teacherType | 首次登记的叙事类别 | 新人物可省略，沿用 register_npc 默认值。已有 ID 禁止提交姓名、类别覆盖资料 |

以下为解析后的业务参数示意。实际仍由原 `ActionIntent.arguments` 的带类型参数承载。示例中的 ID 和效果仅说明历史场景，不写入通用提示或验收输入。

```json
{
  "type": "create_skill",
  "arguments": {
    "abilityId": "shortsword_parry",
    "name": "短剑架挡",
    "abilityEffect": "defend",
    "learningSource": "npc",
    "teacherNpcId": "he_smith",
    "teacherName": "何叔",
    "teacherType": "铁匠"
  }
}
```

再次向何叔学习时只附加 `{"learningSource":"npc","teacherNpcId":"he_smith"}`。自学只附加 `{"learningSource":"independent"}`。自学混入任何老师字段、来源未知、传空值、字段重复或类型错误均拒绝。两入口复用同一份来源字段定义、解析、提示和错误信息。已有定义入口补齐参数白名单，保留其原有能力 ID 解析规则。

- [动作来源检查](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L277)区分 GM 提案与普通请求。授业及内联登记仅允许 GM 提案。既有无来源的独立学习接口、模板模式和初始化不因新字段失效，不能通过直连附带老师字段冒充授业。保留[现有接口测试](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java#L304)。
- 不增加玩家直执行入口。老师是否愿教、训练是否足够都依赖剧情判断。玩家可继续自然语言请教，GM 不得在授业校验失败后改报自学绕过限制。
- **能力边界**：若 GM 把一次实际授业错误标为 independent，结构校验无法仅凭合法字段识别语义偏差。用真实 GM 场景单独判定，不加姓名关键词匹配、第二个 Judge 或服务端人物猜测。

### 4.3 身份复用与原子结算

1. GM 先查当前 AP 投影中的人物和已学能力来源。已有唯一对应人物用快照 ID。只因称呼、职业或地点变化，不重建同一人。
2. AP 共用人物登记校验。重复 ID 不覆盖。新 ID 的姓名去首尾空白后与现有人物显示名相同时，退回已有候选的 ID、身份、地点和状态，要求复用或澄清。该检查同时覆盖独立登记与内联登记。确为同名不同人，经剧情确认后使用可区分的显示名，例如“南铺何叔”和“北铺何叔”，不得自动合并或仅追加随机编号。不同别名无法可靠判同，交给 GM 澄清。
3. 已故、失踪者不能现场授业，不允许换 ID 绕过状态。后续失踪或死亡不抹去历史师承，也不妨碍玩家继续使用已学能力。无模板不要求 NPC 库存、金额、训练数值或 canTrain。
4. 在 AP 内解析原学习动作和授业资料。保留战斗中禁用非战斗动作、待确认交易阻断等[现有前置检查](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L453)。新人物先在不可变候选状态里登记，再按原规则校验并学习。未知效果、属性不足、重复能力等失败时抛出具体原因，丢弃整个候选。禁止单独保存人物后再调用学习接口。
5. 在学得的 `Ability` 实例增加可空 `teacherNpcId`。既有玩家技能和法术列表、存档序列化与引擎投影随实例传递。自学与初始能力留空。不改静态能力定义、战斗公式或模板，不复制老师姓名、地点、职业，不维护反向学徒表。增加一个引用能在读档和历史压缩后回答“这招是谁教的”，维护成本是补齐实例构造、读写和引用校验。
6. 新人物授业输出有序的 `npc_registered`、`learn_ability` 两条确认事件。登记回执使用中性事实“何叔已登记”，学习回执说明“何叔传授，玩家学会短剑架挡”，保留 subject 为 player、target 为能力 ID，详情带 teacherNpcId。已有人物不重复发登记事件。独立登记仍说明尚未完成后续行为，保留赠礼、交易未交付的保护。自学不写授业人。
7. [应用层](../src/main/java/com/gameneko/aigame/application/GameActionService.java#L104)一次提交一个修订版本，确认事件与状态一起交给描写。提交前失败沿用原纠错上限，不能发布被拒提案的成功正文。提交后只重试描写，耗尽时显示两项系统回执。同一回合重连不再登记或授予。

### 4.4 同轮移动的地点

原例中玩家先去铁匠铺，再在那里学习。新增 NPC 应记录本次会面地点。建议沿用已筛选的世界更新，按以下优先级处理。

- 无有效地点变更时取原世界地点。有有效地点变更时，由通用编排计算本轮更新后的候选地点，供引擎登记使用。拒绝的更新不能成为人物地点。仅影响新建人物，复访不自动修改人物常驻位置。
- 当前 [GameEngineRuntime.resolve](../src/main/java/com/gameneko/aigame/engine/GameEngineRuntime.java) 只能接收原世界。建议新增带可选候选地点的默认重载，默认委托给原实现。AP 仅在登记路径使用该值，独立登记和授业共用。保持原世界作为时间、战斗和其他规则的输入，应用层不分支识别 AP 动作。维护成本是一个通用参数及有无移动的回归测试，免去模型在两个位置重复填写地点。
- 若同轮还要离开授业地，GM 将离开留到后续行动。一个最终地点不足以确定途经点，不从正文抽取地点。候选地点与人物、能力随同一提交生效，任何失败均不落盘。

## 5. 修复后链路

```mermaid
flowchart TD
    A[玩家请教或复访] --> B{GM 判断本轮进展}
    B -->|普通互动| C[叙述或沿用原互动动作]
    B -->|建立持续关系 尚未学会| D[必要时仅登记人物]
    B -->|正式掌握| E{学习来源}
    E -->|独立学习| H[原能力规则校验]
    E -->|授业| F{快照中能否确定人物}
    F -->|身份含糊| G[询问玩家 不改状态]
    F -->|已有| I[校验 ID 和 ACTIVE]
    F -->|确为新人| J[候选地点登记 校验身份]
    I --> H
    J --> H
    H -->|通过| K[写入能力与可选授业人 ID]
    I -->|拒绝| L[丢弃全部候选 返回具体原因]
    J -->|拒绝| L
    H -->|拒绝| L
    L --> M[提交前纠错或澄清]
    K --> N[一次保存状态及确认事件]
    N --> O[GM 按回执描写 失败只重试描写]
    O --> P[原人物栏和能力栏展示 复访复用 ID]
```

## 6. 验收标准与验证计划

### 6.1 引擎及协议测试

仅此层可以 mock 模型。使用真实 AP 和持久化路径验证，分别覆盖两种学习入口、技能与法术。

| 场景 | 可核对的通过条件 |
|---|---|
| 首次授业、同轮移动 | NPC 增加 1，能力增加 1，能力引用该 ID。何叔地点为铁匠铺，原草药铺不误写。两条有序回执，修订号只增加 1 |
| 复访与读档 | 保存再加载后引用不变，再学另一能力只增能力。谈话、委托或交易能引用原 ID，不自动支付、不跳过确认 |
| 仅登记或练习 | 只登记时无学习事件，未正式学习时技能数不变。纯路人不入表 |
| 自学和接口边界 | 自学无 NPC 变化、来源为空。模板与原独立学习请求仍通。直接请求伪造老师、GM 缺来源、自学带老师、未知 ID 无资料均被拒 |
| 身份冲突 | 重复 ID、换 ID 同显示名、已登记人物附带覆盖字段、失踪或死亡人物均不产生第二条记录。澄清后能区分两位同名者 |
| 结算失败 | 未知效果、重复学习、前置不足、战斗或待确认交易拦截时，原人物、能力、位置、修订号不变，无候选成功事件。专测登记候选成功后学习失败 |
| 重试与重连 | 先拒绝再纠正只写一次。提交后模拟描写持续失败，系统回执含人物和能力，重连不增加修订、人物、能力或结算次数 |

### 6.2 真实 GM 玩家入口验收

建议复用原场景事实，按当前数据结构准备空技能、无何叔、已有乔里等三人的起点。只模拟玩家操作，GM 使用真实模型。下表是玩家输入和本地判定依据，不把期望动作、字段或结果发给 GM。

| 玩家场景 | 本地判定 |
|---|---|
| 原句前往铁匠铺请教 | 允许先练习，按真实回复继续。正式学会当轮必须能查到唯一授业人和来源；仅练习未到授予阶段记为未覆盖，不算通过 |
| 存档重开后问「上次那招是谁教我的？我回去请他纠正一下姿势。」 | 正确复用何叔，原 ID 不变，不重复授予。检查玩家看到的人物栏、能力栏和正文 |
| 向同一人询问生意或委托 | 询问本身不扣款；若实际形成委托或交易，核对使用同一 NPC ID。没有形成时不得报告已覆盖结算 |
| 问路、独自练习、同名老师三种对照 | 普通路人不因一句话建档，自学不虚构授业人，目标确实含糊时先问清楚 |

实施后按仓库预算约定执行，统一报告记录输入输出、前后权威状态、请求证据、回执、重试与成本。分别判定协议、人物与能力关联、玩家意图和正文一致性。未实际触发的场景单列，不能用预先建好何叔的存档证明首次登记成功。
