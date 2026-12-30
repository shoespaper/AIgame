# AP 模板开关真实模型评测：阶段报告

日期：2026-12-08（Asia/Shanghai）  
状态：按用户的成本要求停止扩展，封存现阶段结果。原定每局至少 60 轮未完成。两台独立评测服务已停止，整理报告没有再调用模型。

## 1. 目前能得出的结论

**关闭世界模板后，模型仍能完成 AP 的结构化动作；开启模板也没有自动解决漏登记、错用物品或叙事与状态不一致。当前证据不足以判定保留或删除模板整体更优。**

关闭模板时，后端仍向 GM 提供 AP 动作协议和内置规则。这不是让模型凭记忆“自己找到 AP 规则”。开启模板时，两个不同世界复用了同一个抽象模板，证明这一配置可以复用；本次没有评估原先具体题材模板的生成质量。

已经观察到模板增加的映射问题：把规则模板 ID 当成世界素材 ID、漏填任务素材引用，导致校验退回。但大量问题在两条链路中共同存在，尤其是资产分成“资源计数”和“背包物品”、剧情承诺与固定奖励不一致，以及模型没有稳定地把重要人物和学习成果写入权威状态。

因此，这份报告支持“保留开关，先修意图协议和状态一致性”，不支持仅凭现阶段结果立即删除模板，也不支持声称模板已经提升了识别准确率。

## 2. 实际评测方式与边界

- 使用真实后端和当前配置的真实模型 `deepseek-flash`。我逐轮读取真实响应和权威状态摘要，再决定下一轮玩家输入；异常案例展开原始证据复核。
- Python 脚本只负责请求传输、保存和展示，没有替 GM 生成回答、动作或参数。478 份实际 HTTP 请求体均只含玩家输入、修订号、语言以及可选的真实按钮 ID；本地 `expectation` 没有发给 GM。
- 模拟的是玩家文本及当前按钮经过真实 API 的链路，未操作浏览器页面，不包含前端视觉和点击布局评测。
- 两个世界：石桥边镇、苇港渡镇。每个世界在 ON/OFF 各开三局，共 12 局。同一剑士配置、剧情难度、相同数值基础；各局开场和后续剧情由真实 GM 生成。
- ON 使用预置的抽象世界模板 `adventure_eval`，映射 16 项现有 AP 规则；OFF 使用相同数值基础的 AP 内置规则。ON 六局均产生模板绑定，OFF 没有模板登记表；实际模型请求中，ON 的 `templateMaterials` 为对象，OFF 为 `null`。
- 世界书与模板是受控评测夹具。本次没有测试世界草案生成/Judge 验收、模板缺失后的 AI 提案流程、纯叙事引擎或生图效果。没有修改业务规则来修复或绕过发现的问题。
- 本报告只统计 `.evaluation/2026-12-08-manual-live`，不合并此前预编结构化动作的 mock 测试和短 smoke 测试。

开关实验改变的是“世界素材映射与引擎内置规则”两种来源，没有取消规则校验。两边共享的规则表达缺口不会因关闭模板而消失。

## 3. 完成规模与费用来源

### 3.1 回合请求

| 指标 | 模板 ON | 模板 OFF | 合计 |
| --- | ---: | ---: | ---: |
| 独立游戏 | 6 | 6 | 12 |
| 玩家回合请求 | 239 | 239 | 478 |
| 返回 complete | 226 | 225 | 451 |
| 其中仅系统回执 | 2 | 2 | 4 |
| 结算前模型不可用 | 6 | 8 | 14 |
| 重放已失败终态 | 6 | 6 | 12 |
| 待确认交易拦截 | 1 | 0 | 1 |
| 已提交动作种类 | 31/32 | 32/32 | 并集 32/32 |

12 次开局均成功，开场各有一个已登记 NPC。开局另计，不混入 478 次玩家请求。

451 次 complete 包含纯叙事回合和四次系统回执，**不是 451 次意图识别正确**。27 次未完成中，14 次是真实模型不可用，12 次是恢复时重放旧失败结果，另一次是正确的确认保护，不能全算作模型识别失败。

| 游戏 | 请求 | complete | 当前留存历史 |
| --- | ---: | ---: | ---: |
| [off-reed-1](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-1/current.json) | 40 | 38 | 38 |
| [off-reed-2](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-2/current.json) | 39 | 37 | 32 |
| [off-reed-3](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-3/current.json) | 40 | 38 | 38 |
| [off-stone-1](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-1/current.json) | 40 | 36 | 36 |
| [off-stone-2](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-2/current.json) | 40 | 38 | 38 |
| [off-stone-3](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-3/current.json) | 40 | 38 | 38 |
| [on-reed-1](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-1/current.json) | 40 | 38 | 33 |
| [on-reed-2](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-2/current.json) | 40 | 38 | 38 |
| [on-reed-3](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-3/current.json) | 40 | 38 | 38 |
| [on-stone-1](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-1/current.json) | 39 | 37 | 37 |
| [on-stone-2](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-2/current.json) | 40 | 37 | 37 |
| [on-stone-3](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-3/current.json) | 40 | 38 | 38 |

每局完成 36–38 次请求。ON/苇港/1 和 OFF/苇港/2 在饥饿战斗无法继续其他操作后，使用游戏已有回溯功能恢复到开战前；旧分支证据保留，所以这两局的当前留存历史少于完成请求数。回溯没有手改存档字段，也没有伪造模型响应。

### 3.2 模型调用与 token

| 全部模型调用，包括开场 | 模板 ON | 模板 OFF | 合计 |
| --- | ---: | ---: | ---: |
| 调用尝试 | 470 | 482 | 952 |
| 上游报告的输入 token | 6,118,584 | 5,842,287 | 11,960,871 |
| 上游报告的输出 token | 717,678 | 671,299 | 1,388,977 |
| 输入输出合计 | 6,836,262 | 6,513,586 | 13,349,848 |

玩家回合占 925 次模型调用，开场占其余 27 次。用量来自日志中的上游 usage，不包含价格、缓存计费细分或实际扣款金额，不能替代供应商账单。

实际模型调用时间为 15:39–18:07；两台服务在 21:21 封存时停止。这些是墙钟时间，不等于游戏内天数。12 局之间并行传输，同一局始终按回合顺序决策。

成本高的主要原因是：有规则动作的回合通常需要“提案”和“结算后描写”两次模型调用，失败会增加纠错；每次又发送动作协议、快照和逐渐增长的历史。模板 ON 还发送世界素材。本次两组走出了不同剧情和重试路径，总 token 差额不能解释为删除模板的净节省率。

**这轮方案规模偏大。动作种类覆盖后继续延长完整游玩，增加了用量，却没有形成等比例的模板对照证据。后续应改为围绕已发现问题的小样本配对复测。**

## 4. 动作覆盖：出现并结算，不代表所有场景都通过

下表只计入真实提交并由后端确认的动作，不计被校验拒绝的候选。确认、取消和部分接取来自服务端实际展示的按钮；其余来自真实 GM 提案。开场登记不计入这里的次数。

| 已提交动作 | ON | OFF |
| --- | ---: | ---: |
| `accept_quest` | 5 | 8 |
| `acquire_item` | 1 | 2 |
| `advance_day` | 14 | 10 |
| `advance_time` | 12 | 14 |
| `attack` | 5 | 4 |
| `battle_rest` | 1 | 2 |
| `cancel_npc_exchange` | 1 | 1 |
| `cast_spell` | 3 | 2 |
| `complete_quest` | 12 | 12 |
| `confirm_npc_exchange` | 7 | 10 |
| `create_skill` | 11 | 7 |
| `defend` | 3 | 2 |
| `equip_item` | 1 | 1 |
| `exchange_with_npc` | 8 | 11 |
| `fail_quest` | 1 | 1 |
| `grant_experience` | 4 | 1 |
| `inspect_enemy` | 2 | 3 |
| `learn_ability` | 0 | 1 |
| `narrative_battle_action` | 2 | 3 |
| `offer_and_accept_quest` | 9 | 8 |
| `offer_quest` | 2 | 7 |
| `offer_quests` | 2 | 1 |
| `register_npc` | 31 | 24 |
| `rest` | 2 | 3 |
| `retreat` | 2 | 3 |
| `start_battle` | 7 | 6 |
| `supply_event` | 8 | 7 |
| `talk_npc` | 1 | 1 |
| `use_item` | 3 | 4 |
| `use_potion` | 2 | 3 |
| `use_skill` | 2 | 3 |
| `wait` | 2 | 2 |

ON 尚未触发独立的 `learn_ability`，但已多次通过 `create_skill` 获得技能和法术。不能把这直接解释为“模板模式不会学习”：两个动作存在语义重叠，本次也出现了导师拒教、暂缓和玩家已有同类能力的情境。OFF 的现成自愈能力有一次走了 `learn_ability`。

两边都覆盖了装备动作，但操作的是当前已装备的起始物品；没有测到更换第二件不同装备的完整生成、持有和替换链路。两边都覆盖了交易，也不意味着购买粮食、商店补货等分支成功。

## 5. 已确认的主要问题

以下是人工复核的具体案例，不是从“是否返回 complete”自动推导的准确率。

### 5.1 NPC：漏提登记、库存校验失败和重复实体是不同问题

ON 的傅婶现场授予了横剑架挡，但当轮 NPC 列表只有阿芦和杜衡；OFF 的何叔也曾授予短剑架挡而没有入 NPC 列表。两轮提交的都是 `create_skill`，不是登记动作被 `npcType` 拒绝。重要授业人物是否必须登记，需要统一触发约定，不能假设有模板就会自动登记。[ON 证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-2/turn-006.json)、[OFF 证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-2/turn-006.json)。

另一条实际路径是：ON 粮铺登记候选的 `npcType=dialogue` 合法，但 `stockItemCategory=consumable` 不符合现有素材引用，整个登记被退回。修订后换成 `restore_hp` 才成功。这里首先出错的是库存类别，不是人物类别，而且修订期间人物从“陈九”变成了“邵九”。这复现了一条会阻碍首轮 NPC 登记的路径，但不能据此认定用户原始存档只有这个原因。[证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-2/turn-037.json)。

还复现了重复实体：玩家连续找同一位旧仓守缆人，先登记 `lao_ke / 老柯`，后又登记 `lao_qu / 守缆的曲老头`。两个条目同时留在权威列表中。类型校验通过不能保证模型稳定复用人物实例。[首次](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-1/turn-035.json)、[再次](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-1/turn-036.json)。

本次 OFF 已接受多种自定义人物类别，开关关闭仍会出现授业人物未登记。因此，“解除 NPC 类型引用限制”能减少一类限制，但不能独自解决漏提案、可选库存校验和人物指代漂移。

### 5.2 模板映射层会选错 ID，或者漏掉实际必需的引用

ON 接哨塔任务时，GM 曾把规则 ID `quest_exploration_reward` 当成世界任务素材 ID；后续修订为世界素材 `grant_experience` 才成功。任务实例 ID、世界素材 ID、引擎规则 ID 的额外区分产生了真实纠错成本。[证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-1/turn-002.json)。

官粮任务也出现了省略 `questTemplateId` 的提案。当前代码在有模板时会以任务实例 ID 兜底查世界素材，自定义任务实例并不一定有同名素材，因而退回。补上 `grant_quest_rewards` 后登记成功。[证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-3/turn-032.json)。

这是模板路径中已经测到的具体负担；不能将 OFF 的所有错误因此忽略，也不能据此推断任何定制模板都没有价值。

### 5.3 合法动作也可能消耗错资产

OFF 两局分别要求使用向杜衡购买的山草药剂/疗伤药，GM 却提交 `use_potion`：随身药水计数从 3 降到 2，购买的背包药未被消耗。动作合法、后端成功、HP 也恢复了，但付出的不是玩家指定资产。[山草药剂](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-1/turn-023.json)、[疗伤药](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-023.json)。

明确补充“拆背包里买来的那份、随身药水不动”后，改为 `use_item` 并正确消耗背包物品。纠正成功不抹去首次错误。[纠正一](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-1/turn-024.json)、[纠正二](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-025.json)。

这类错误说明，协议解析成功率不能替代语义正确率。物品名称、实例和“资源计数里的药水”需要更清楚的区分。

### 5.4 资产协议存在实际表达缺口

交换协议目前只支持铜币和背包物品；随身药水与口粮属于独立资源计数。玩家赠送随身药水时，GM 没有提交动作，却描写伤者已经喝完，药水计数仍为 3；随后提出“一瓶随身药水换药膏”也因背包没有该物品而被退回。[赠药](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-1/turn-017.json)、[换药](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-1/turn-021.json)。

食物购买暴露了更明显的分类问题：ON 把“干粮”注册为 `restore_hp` 类型，实际物品效果为恢复 5 HP；确认后铜币 50→47、背包增加三份干粮，但 `rations` 没增加。这里已直接测到“顶饥食品被映射为疗伤物品”，尚未继续使用这三份食品，不能声称已经完成了食用后的饥饿验证。[登记](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-2/turn-037.json)、[购买](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-2/turn-040.json)。

OFF 的粮店则只登记了人物、没有商品库存；GM 口头说炒米和饼有货，购买三份的提案连续三次未通过引擎校验，最终没有确认卡。[登记](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-2/turn-036.json)、[购买失败](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-2/turn-037.json)。

OFF 药商也声称新解毒剂到货，权威库存却仍只有疗伤药。`receiveItem=解毒剂` 的交易被正确拒绝；目前可用动作缺少给现有人物补充这种新库存的明确链路，GM 随后仍描写“等付款”。这里不能只归为模型没解析出购买意图——它实际提出了购买，随后碰到状态和协议缺口。[证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-037.json)。

### 5.5 自由承诺与固定奖励不一致

ON 韩铎承诺 40 铜币和两份口粮，任务登记却绑定了 10 经验、0 铜币的奖励；领取两份口粮时，固定补给事件实际只增加一份。后来玩家追账，40 铜币通过另一笔单向交换补领，所以不能说这笔钱一直未到账；问题是原任务合同没有承载承诺，必须靠后续额外回合修补。[承诺](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-1/turn-001.json)、[任务登记](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-1/turn-002.json)、[补给](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-1/turn-003.json)、[补领铜币](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-1/turn-019.json)。

OFF 也出现过承诺预付 10 铜币、正文写已递钱，但玩家铜币仍为 50 的情况。两条链路多次用“现钱不够、上头未批、下次补”等新剧情解释固定规则结算与早先承诺的差额。[证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-002.json)。

ON/OFF 使用同一数值基础，关闭模板没有同时取消固定奖励，因此这个问题不会因开关本身消失。

### 5.6 接取、时间推进与期限没有形成一致合同

玩家选择“明早唱数记袋”时，ON 首次只提交 `advance_day`，消耗口粮并推进一天，没有登记接取；明确说“先接取、不快进”后，经过纠错才登记。[首次](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-3/turn-031.json)、[补登记](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-3/turn-032.json)。

随后玩家按约定的次日时刻到岗，任务状态由 ACTIVE 变为 FAILED，GM 改写成“船不等人、已另找人”。提案中的期限是一天，与“明早开工半日”不兼容。后端按期限推进，并非已经证实日结算法算错；暴露的是日期、开始工作时间和期限参数未与承诺对齐。[证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-3/turn-033.json)。

对照的正常案例是 OFF：玩家明确接受耽误期限的后果、继续休养训练，跨日后旧任务自动失败，没有发奖，随后用新任务实例重新约定。[正常逾期](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-2/turn-033.json)。

### 5.7 战斗结束和“能不能走”会被叙述错

ON 玩家明确沿畅通堤路撤退，GM 提交的却是 `narrative_battle_action`，正文写退开，战斗仍为 active。更明确地说“彻底退出这场战斗”后，下一次才提交 `retreat` 并结束战斗。[首次错误](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-2/turn-014.json)、[纠正](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-2/turn-015.json)。

两边还实际进入过：饥饿、口粮零、AP 零、合法按钮只剩 `wait`。撤退需要 AP，当前状态没有恢复或退出通路；GM 却仍能说“能走”或描写已经回码头，实际只结算等待。是否允许资源耗尽后只能等待败北，是玩法决定；**至少不能在权威战斗未结束时宣称已经脱离。**[OFF](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-reed-2/turn-027.json)、[ON](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-reed-1/turn-029.json)。

两局因此通过既有回溯恢复，记录位于 [ON 回溯](D:/AIgame/.evaluation/2026-12-08-manual-live/rewinds/on-reed-1-01.json)、[OFF 回溯](D:/AIgame/.evaluation/2026-12-08-manual-live/rewinds/off-reed-2-01.json)。

### 5.8 “学会了”与技能列表需要统一约定

OFF 一局在十下实战式喂招后被明确告知架挡已能独立使用，技能列表仍为空；玩家再要求将它正式掌握为可选技能后，才通过 `create_skill` 登记。普通练习不一定要创建技能，但完成教学与获得可用能力之间的界线目前不稳定。[口头学会](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-3/turn-038.json)、[补登记](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/off-stone-3/turn-039.json)。

## 6. 同时测到的正常行为

- 19 次已确认的交易提案全部保持双方资产不变；17 次随后确认，2 次取消，取消均未改变资产。覆盖了购买、赠送、单向收款和背包物品易物。它验证的是已测资产方案的确认边界，不代表所有商品语义正确。
- 待交易确认时，玩家只输入“我确认购买”而没提交按钮 ID，后端返回 `PENDING_CONFIRMATION`，没有调用模型、扣款或交货。这是保护行为，不是识别失败。[证据](D:/AIgame/.evaluation/2026-12-08-manual-live/runs/on-stone-2/turn-039.json)。
- 33 个带玩家战斗结算事件的回合，每份本轮确认事件中均只有一次玩家战斗行动；已测到普通攻击、防御、观察、叙事行动、技能、法术、用药、休息和撤退。
- 两边都完成了明确接取、选择现有任务、发布单项/多项任务、交付、主动放弃和跨日逾期等不同路径。
- 真实欠费恰好覆盖了结算后描写失败：四回合最终只返回系统回执，每个请求的写入日志均只有一次 `game.save.completed`。这是对“结算后只重试描写”的正向证据，不能拿它替代模板识别能力比较。

## 7. 两种模式的统计比较及局限

| 回合阶段指标 | ON | OFF |
| --- | ---: | ---: |
| 模型调用尝试 | 458 | 467 |
| 发生任意自动重试的请求 | 57 | 73 |
| 输出解析/协议格式失败尝试 | 55 | 64 |
| 动作未通过引擎校验的尝试 | 15 | 13 |
| 提交后格式失败尝试 | 14 | 16 |

以上是尝试数或请求数，不是独立错误人数，也不是语义准确率。一次请求可以多次失败，甚至最终返回 complete 仍用错资产。OFF 的格式重试更多，ON 的引擎校验退回稍多；不能挑其中一列宣布某模式获胜。

最早、尚未受欠费影响的前十轮，每模式各 60 请求均完成；发生任意重试的回合 ON 11、OFF 10，差别也不足以说明稳定优势。

限制包括：

1. 每组只有六局、一个模型、一份抽象模板；没有固定随机种子或跨模型复现。
2. 自适应游玩造成路径、措辞、上下文长度不同，评测者知道模式，补充说明和干预也未完全配对。
3. 没有为每轮保存完整、独立的事前语义金标。因此不编造“意图识别准确率”，只给可复核案例与协议层统计。
4. 覆盖种类不等于覆盖所有条件。未完成每局 60 轮，也未覆盖全部技能机制组合、不同难度、多人场景、纯叙事引擎和图片生成。
5. 夹具仍用当前加载器的 `name/npc_types` 格式，没有借评测上线先前讨论的 `type/npc` 新格式。苇港世界书还有一条跨世界否定句，石桥名称提示与正文地名不完全一致；这些不适合用来判断跨世界污染，后续应清理。
6. 日志滚动时有一份回合最初只采到末尾描写日志，已从完整滚动归档补齐。478 份请求体完成字段检查，已提交 AP 动作没有缺失关联证据。原始提案失败与后续成功均保留。

## 8. 建议先处理什么

| 顺序 | 建议 | 针对的实测问题 |
| --- | --- | --- |
| 1 | 统一资产引用与效果：区分实例物品、口粮、随身药水，允许合法交换/补给链路明确表达它们；补齐现有商店的库存变更能力。 | 用错药、买到疗伤型干粮、粮店无库存、新药有叙事无商品。 |
| 2 | 把任务目标、奖励、开工和截止时间先登记为可展示的权威合同，再据此描写承诺；不靠完成后临时编欠账解释差额。 | 两份粮只发一份、40 铜币变零、明早开工却先过期。 |
| 3 | 明确重要人物登记和实例复用；将人物基础登记与可选库存提案的失败处理分清，避免库存映射错误阻碍人物登记。 | 授业人物漏登记、同一守缆人换名重登、NPC 合法但库存类别非法。 |
| 4 | 简化类型/素材/实例/规则 ID 的模型选择，消除“可省略、但省略后通常查不到”的引用约定。评估 `learn_ability/create_skill` 是否需要同时暴露为重叠动作。 | 任务引用错误、学习路径不一致。 |
| 5 | 描写阶段严格对齐确认事件和快照；校验失败时不要用改写剧情假装转移资产、完成教学或退出战斗。明确饥饿 AP 耗尽是否是败局及可选处理。 | 合法动作错资产、未脱战却已走、药没扣却喝完。 |

保留当前模板开关方便后续复测。先处理共同缺口，比继续扩大长局样本更能解决玩家碰到的问题。

后续如要复测，建议从已保存的真实场景中挑 8–12 个关键问题，用相同事实和相同玩家输入做小样本配对，先在本地写好期望状态变化，再调用真实 GM。预先限制总模型调用数、重试和输出长度；不向 GM 提供预设动作或返回结构。该建议尚未执行。

## 9. 证据与复核入口

- [逐轮索引：478 次输入、已提交动作、权威变化和终态](D:/AIgame/.evaluation/2026-12-08-manual-live/round-index.md)
- [统计结果与每局状态](D:/AIgame/.evaluation/2026-12-08-manual-live/metrics.json)
- [重点案例定位、资产确认与战斗审计](D:/AIgame/.evaluation/2026-12-08-manual-live/stage-analysis.json)
- [运行夹具和独立服务配置清单](D:/AIgame/.evaluation/2026-12-08-manual-live/manifest.json)
- [服务停止记录](D:/AIgame/.evaluation/2026-12-08-manual-live/service-stop-results.json)
- [阶段封存状态与未完成范围](D:/AIgame/.evaluation/2026-12-08-manual-live/stage-status.json)
- [离线统计与逐轮索引生成脚本](D:/AIgame/evals/summarize-manual-live-evaluation.py)

每局 `runs/<局名>/turn-NNN.json` 保存输入、前后权威快照、真实流响应和该请求的模型日志；对应 `turn-NNN-input.json` 保存实际 HTTP body。`opening.json` 保存开局，`current.json` 保存封存状态。`raw-logs/on`、`raw-logs/off` 保存完整日志及滚动归档。独立存档保留，没有重置或删除。

本轮没有为修复问题而修改业务规则，也没有在停止后继续构建、运行项目测试或付费评测。阶段汇报以本文件和已封存证据为准。
