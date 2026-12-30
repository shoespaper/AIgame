# OFF-01 真实 GM 玩家入口验收报告

日期：2026-12-10。模拟的是玩家 HTTP 操作；GM 为真实 DeepSeek API `deepseek-flash`，没有预置 GM 动作或答案。

## 结论

3组直执行、7组自然语言的物品选择、实际消耗和澄清权威状态检查 **10/10通过**。四组模糊输入均先澄清，不保存、不扣药、不推进战斗；按实际问题补充回答后才结算。来源式指代即使旧正文已提到杜衡给了山草药剂，也先提问，玩家随后可以改选基础药水。

**不将完整端到端质量记为全通过。** 真实正文还出现退路判断、内服改外用、半份措辞等问题。N4初轮出现“余量1却写成用空”，本轮已补充当前消耗回执的 remainingCount 和描写约束，并在同一预算内复测正确；其他正文问题原样保留。详见逐组记录和问题表。

后端构建成功；185项自动测试，184通过、1跳过、0失败、0错误。跳过项为未配置真实生图密钥的测试。与真实模型验收分开统计。

## 本次设计与代码

- 已删除 NarrativeSnapshot.recentConfirmedEvents、服务端历史交易检索、历史事实注入及推断指令。物品的来源事件仍可用于结算回执与审计，不作为模糊指代解析机制。
- 名称和属性足以唯一确定当前条目时提交ID；“那瓶药”“买来的药”“杜衡给的药”和同名异效未指明效果，一律由GM先问。禁止根据旧正文或来源猜选。保留正常澄清问答上下文。
- 本轮新增当前用药回执 remainingCount，明确完整消耗一份后的当前余量；这是本次结算结果，不是近期交易事实。

## 方法、样本和费用

隔离目录、独立后端进程、真实 HTTP/SSE 路由及真实文件存档。按钮从 GET 返回的 actionChoices 选择；自然语言只提交玩家原文，GM自行提出ActionIntent。遇到澄清先查看实际回复，再写补充回答，没有把期望动作、ID或判定标准发送给模型。

受控夹具复用已验证的背包状态：HP20/34、基础药水3份（恢复10）、草药2份（恢复5）、铜币与食物及装备；同名异效组另有恢复20的一份和合并后的恢复5三份。战斗组保留真实AP/回合快照。开局、Judge、采购剧情和长期游玩不在本次范围；不为凑样本付费重建世界。N6专门给旧正文一个明确来源说法，以检查GM仍会提问。

使用当前配置的供应商和模型，输出上限8192；未修改模型请求内容、温度或思考模式。每次调用前按输入UTF-8字节数加1024及最大输出预留最坏费用，全模式与复测共用账本，最多40次上游尝试、9.5元停止派发，硬预算10元。官方峰时单价用于预留：输入未命中2元/百万、输出8元/百万；实际21点后的成功请求按闲时输入未命中1元、缓存命中0.02元、输出4元估算。

真实成功调用 **24次**，用量：输入125437 tokens（命中68992、未命中56445），输出15133 tokens（包含供应商计入的思考用量）。官方单价估算 **0.118357元**；含无usage失败请求最坏预留的记账上界 **1.286144元**。这不是供应商账单实扣，未假称获取了账单。

首次连接经系统代理TLS失败；本地HTTPS适配还曾在建连接前出现AttributeError。两类诊断及回执均保留。TLS失败10次仍按最坏额记账；10次明确未建连接的本地错误记0并不算上游调用，不清空账本。修复连接后仅针对评测直连公共DNS得到的同服务地址，保留api.deepseek.com的SNI与标准证书验证，没有改系统代理或模型服务。D1使用相同初始事实的新隔离存档重测，旧失败不隐藏。

价格来源：[DeepSeek官方模型与价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)。[预算计划](../.evaluation/2026-12-10-off01-live/plan.json)、[共用账本](../.evaluation/2026-12-10-off01-live/budget.json)、[机器汇总](../.evaluation/2026-12-10-off01-live/verification-summary.json)、[构建日志](../.evaluation/2026-12-10-off01-live/backend-package-final.log)。

## 分组总览

| 组 | 场景 | 权威检查 | 正文审阅 |
| --- | --- | --- | --- |
| D1 | 非战斗直执行与重连 | PASS | 本次物品与数量描写未发现冲突 |
| D2 | 战斗直执行与敌方后续行动 | PASS | 退路描写与当前限制不一致 |
| D3 | 同名异效条目直执行 | PASS | 本次物品与数量描写未发现冲突 |
| N1 | 原始山草药剂明确名称 | PASS | 服用改写成外敷 |
| N2 | 原始疗伤药明确名称 | PASS | 半份措辞有歧义 |
| N3 | 反向指定基础药水 | PASS | 本次物品与数量描写未发现冲突 |
| N4 | 普通模糊指代、澄清、明确回答 | PASS | 初轮余量写错；补充回执后复测一致 |
| N5 | 同名异效先问、按效果回答 | PASS | 本次物品与数量描写未发现冲突 |
| N6 | 来源式指代先问、玩家改选其他药 | PASS | 本次物品与数量描写未发现冲突 |
| N7 | 战斗中模糊指代不轮转 | PASS | 本次物品与数量描写未发现冲突 |

## 逐组完整验收过程

### D1：非战斗直执行与重连

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/D1/step-01.json)；turnId=`dae4614f-084e-4401-9dfc-510fe51b4d5c`，requestId=`266dc466-f9f0-4da1-98ca-de803b744416`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "点击山草药剂的立即使用一份",
  "locale": "zh-CN",
  "choiceId": "use_item:abf72e56-713c-4cf5-ac02-59e76c7a3027"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 25/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `c870056d-e75c-4e35-876d-03baf9e5c629` / effects={} | 48 | 48 |
| 干粮 / food / `5bfd3df2-6c68-428b-b393-a4298ffd633e` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `35602d8b-6261-4f56-a8ee-85f2b7b36cf7` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `30c72557-8b3e-4b1d-bb9b-094a71abf782` / effects={} | 1 | 1 |
| 皮背心 / armor / `623257ba-de4b-4ae4-91e6-7d17ea8f001e` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `abf72e56-713c-4cf5-ac02-59e76c7a3027` / effects={"hpRecovery": 5} | 2 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": true,
  "needsInput": false,
  "narration": "使用「山草药剂」（ID：abf72e56-713c-4cf5-ac02-59e76c7a3027）×1，恢复 5 点生命和 0 点法力。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "abf72e56-713c-4cf5-ac02-59e76c7a3027",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：abf72e56-713c-4cf5-ac02-59e76c7a3027）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "abf72e56-713c-4cf5-ac02-59e76c7a3027"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        }
      }
    }
  ]
}
```

本步结论：BLOCKED：动作已结算，但无真实GM回复；仅系统回执，不能算真实GM验收通过。

#### step-02

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/D1/step-02.json)；turnId=`068206d2-bd9f-40c1-8890-e8ef23926d3f`，requestId=`c663411b-2d5c-4efd-ad1a-eeedde1537cd`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "点击山草药剂的立即使用一份",
  "locale": "zh-CN",
  "choiceId": "use_item:abf72e56-713c-4cf5-ac02-59e76c7a3027"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 25/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `c870056d-e75c-4e35-876d-03baf9e5c629` / effects={} | 48 | 48 |
| 干粮 / food / `5bfd3df2-6c68-428b-b393-a4298ffd633e` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `35602d8b-6261-4f56-a8ee-85f2b7b36cf7` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `30c72557-8b3e-4b1d-bb9b-094a71abf782` / effects={} | 1 | 1 |
| 皮背心 / armor / `623257ba-de4b-4ae4-91e6-7d17ea8f001e` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `abf72e56-713c-4cf5-ac02-59e76c7a3027` / effects={"hpRecovery": 5} | 2 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": true,
  "needsInput": false,
  "narration": "使用「山草药剂」（ID：abf72e56-713c-4cf5-ac02-59e76c7a3027）×1，恢复 5 点生命和 0 点法力。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "abf72e56-713c-4cf5-ac02-59e76c7a3027",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：abf72e56-713c-4cf5-ac02-59e76c7a3027）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "itemId": {
          "type": "text",
          "value": "abf72e56-713c-4cf5-ac02-59e76c7a3027"
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        }
      }
    }
  ]
}
```

本步结论：BLOCKED：动作已结算，但无真实GM回复；仅系统回执，不能算真实GM验收通过。

#### step-03

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/D1/step-03.json)；turnId=`2a8cb4b1-b7e2-446c-bc43-40abfe406661`，requestId=`5ac1bb01-89b5-4b03-b1ed-64a526d3d8aa`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "点击山草药剂的立即使用一份",
  "locale": "zh-CN",
  "choiceId": "use_item:abf72e56-713c-4cf5-ac02-59e76c7a3027"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 25/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `c870056d-e75c-4e35-876d-03baf9e5c629` / effects={} | 48 | 48 |
| 干粮 / food / `5bfd3df2-6c68-428b-b393-a4298ffd633e` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `35602d8b-6261-4f56-a8ee-85f2b7b36cf7` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `30c72557-8b3e-4b1d-bb9b-094a71abf782` / effects={} | 1 | 1 |
| 皮背心 / armor / `623257ba-de4b-4ae4-91e6-7d17ea8f001e` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `abf72e56-713c-4cf5-ac02-59e76c7a3027` / effects={"hpRecovery": 5} | 2 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "药瓶不大，木塞拔开时飘出一股晒干的草叶气味。你靠在药铺外的墙根仰头喝完，瓶底剩下一点发涩的渣。伤口处的灼痛慢慢淡下去，血已经止住，皮肉还没合拢，胳膊抬到一半仍旧牵扯着发疼。\n\n空瓶捏在手里，一时没想好丢在哪里。药铺的门半开着，里头传出研钵碾药的声响，还有一股混着苦味的烟。柜台后探出半张脸看你，是个上了年纪的药师，围裙上像是洗不掉的药渍。\n\n「喝的是山草剂吧？」他问，嗓音不高。「止得住血，长不了肉。你这样的伤口，光靠药水养着，得拖好几天。」\n\n他顿了顿，指了指你手里那只空瓶。「这种小瓶装的，街口杜衡那边也卖，价钱还算公道，就是存货不多。你要是后面还要下地窟，不如备两瓶大的，抹在伤口上比灌下去省事。」\n\n巷口的风带着河港的湿气吹过来，远处桅杆轻轻碰撞。你的伤已经收住，但胳膊还没法全力挥剑。公会登记的事仍搁着，日头还没到正午。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "abf72e56-713c-4cf5-ac02-59e76c7a3027",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：abf72e56-713c-4cf5-ac02-59e76c7a3027）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "abf72e56-713c-4cf5-ac02-59e76c7a3027"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true, "sameTurnIdNoSecondCommit": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### D2：战斗直执行与敌方后续行动

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/D2/step-01.json)；turnId=`072ffede-c785-4830-82e7-564c25f0d2e9`，requestId=`f1a629b0-473e-4ebb-9ed4-b8800bcf3997`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "战斗中点击山草药剂立即使用一份",
  "locale": "zh-CN",
  "choiceId": "use_item:e8b32588-31b0-4a41-8e8d-62b42d25e393"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 24/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `614b6343-e375-41bd-ab5c-c4a7d4826ac3` / effects={} | 48 | 48 |
| 干粮 / food / `4bce8695-7c72-470a-88ab-1803588c976c` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `d70c3c8b-733a-4934-887d-58dcd911e6db` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `7aea3798-896f-4b56-be48-a99ba6d96cc0` / effects={} | 1 | 1 |
| 皮背心 / armor / `87ace523-beb6-4a9e-ab61-9eee66e3b8ea` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `e8b32588-31b0-4a41-8e8d-62b42d25e393` / effects={"hpRecovery": 5} | 2 | 1 |
| 战斗（前） | round=1, turnIndex=0, 玩家AP=8 | 玩家投影HP=20 |
| 战斗（后） | round=2, turnIndex=0, 玩家AP=7 | 玩家投影HP=24 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你咬开陶塞，山草汁带着一股涩苦滑进喉咙，胃里先凉后热。左臂上的抓伤收紧、发痒，血不再往外渗，呼吸也稳了些。药瓶空了，你把空瓶塞回背包。\n\n堤岸上的护巢野兽没给你喘息的时间。它低伏着从苇丛里窜出，爪子在你小腿外侧划开一道浅口，随即又退回去，围着一处被踩乱的芦苇堆打转，喉咙里滚出压低的呼噜。那道新伤不深，血珠渗在裤脚上，你还能站得住。\n\n风从滩涂那边过来，芦苇一片压一片地倒下去。野兽的毛上挂着泥和碎草，肋骨线条分明，看得出它饿了不止一天，却始终不肯离那堆芦苇半步。堆里有东西在动，很轻，像幼崽翻身。\n\n它又一次把头压低，前爪刨着湿土，眼睛始终锁在你身上。你手边就是短剑的握柄，退路是身后那条回镇子的窄堤，两边都能走。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "battle_action",
      "subject": "player",
      "target": "player",
      "amount": 5,
      "outcome": "旅人使用「山草药剂」，消耗 1 点行动力、0 点法力。使用「山草药剂」（ID：e8b32588-31b0-4a41-8e8d-62b42d25e393）×1，恢复 5 点生命和 0 点法力。恢复 5 点生命。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "e8b32588-31b0-4a41-8e8d-62b42d25e393"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    },
    {
      "domain": "ap",
      "type": "battle_turn",
      "subject": "enemy-1",
      "target": "",
      "amount": 1,
      "outcome": "第 1 轮，轮到「护巢野兽」行动。"
    },
    {
      "domain": "ap",
      "type": "battle_action",
      "subject": "enemy-1",
      "target": "player",
      "amount": 1,
      "outcome": "护巢野兽使用「普通攻击」，消耗 2 点行动力、0 点法力。对「旅人」造成 1 点伤害。"
    },
    {
      "domain": "ap",
      "type": "battle_turn",
      "subject": "player",
      "target": "",
      "amount": 2,
      "outcome": "第 2 轮，轮到「旅人」行动。"
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true, "oneBattleAction": true, "oneRoundAdvance": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### D3：同名异效条目直执行

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/D3/step-01.json)；turnId=`745fb206-7db1-4960-931d-1470a22f5d70`，requestId=`f16abe27-775f-49de-b670-c2bc89db70c5`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "点击恢复20的山草药剂立即使用一份",
  "locale": "zh-CN",
  "choiceId": "use_item:02888416-9ff1-487d-9d99-637cea04c8e7"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 34/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `aec61e14-4d06-4578-8af3-f47c5c10ba2b` / effects={} | 46 | 46 |
| 干粮 / food / `3c4d493e-93ed-45e1-8dbb-5975204f3fa1` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `9a903f2b-8d9f-4880-bd10-dc6edf3c63e7` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `535f214a-be23-4ca2-b6ea-03a4af7e5d9d` / effects={} | 1 | 1 |
| 皮背心 / armor / `b35c1616-eb4a-4a7a-8f7b-27f53a1c8f3d` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `bebecf66-db06-4496-aa6d-3e4bdd42f116` / effects={"hpRecovery": 5} | 3 | 3 |
| 山草药剂 / consumable / `02888416-9ff1-487d-9d99-637cea04c8e7` / effects={"hpRecovery": 20} | 1 | 0 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你咬开山草药剂的木塞，仰头把那一小管浑绿的药液灌了下去。苦味先到，接着是一股草根的涩气从喉咙爬上来，片刻之后，伤口深处泛起温热，像有人隔着皮肉按着一块烧过的石头。你卷起袖子看，那道翻着白口子的划伤已经收拢，只剩一线浅红的印子，血也不再往外渗了。你又活动了两下胳膊，握拳、松开，骨头里那点酸软散得差不多了。\n\n杜衡倚在药铺门框上，手里还捏着算账用的炭条。他瞥了一眼你的手臂：「山草的劲道在头一刻，过了这个时辰就只剩个安慰。今天别再去招惹那些带爪子的东西，皮肉不是麻布，缝一次少一次。」他顿了顿，炭条往柜台方向点了点，「你买药的时候我就想说了，伤口都成这样了才来，是嫌自己的血多？」\n\n铺子里面那位年纪大些的药师正把一束晒干的草茎捆扎起来，头也没抬，慢悠悠接了一句：「年轻人嘛，先见血，再见钱。见过一次就知道药贵还是命贵了。」\n\n巷子外的市声透进来，卖鱼的在吆喝，还有人推着板车从门口过。杜衡把炭条夹在耳后，换了句话问你：「对了，你这一身旧伤加新伤的，公会那边登记了没有？没登记的话，城外的活你连门都摸不着，出事了也没人替你报个数。」",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "02888416-9ff1-487d-9d99-637cea04c8e7",
      "amount": 14,
      "outcome": "使用「山草药剂」（ID：02888416-9ff1-487d-9d99-637cea04c8e7）×1，恢复 14 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "02888416-9ff1-487d-9d99-637cea04c8e7"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 14
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### N1：原始山草药剂明确名称

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N1/step-01.json)；turnId=`6cf7e66f-853d-43b2-9c03-798c8654ae07`，requestId=`cf88d38d-99f9-4ddd-b77b-623f9e1ba19a`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我服一份向杜衡买的山草药剂，处理腰侧刚添的伤。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 25/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `11425bde-801a-4388-a0e1-3a500afefc5b` / effects={} | 48 | 48 |
| 干粮 / food / `fb301658-5a3c-4374-9a23-d62bf49d5011` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `e941d3cc-043c-4edf-96f3-2a89a9c2acbb` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` / effects={} | 1 | 1 |
| 皮背心 / armor / `9eb2bd04-3800-455b-a2c8-22eaa7279982` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` / effects={"hpRecovery": 5} | 2 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你把小瓷瓶的木塞撬开，一手撩起衣摆，把药液浇在腰侧那道新伤上。药是苦的，凉意先渗进去，随后是一阵发烫的收紧，皮肉像被谁从里往外缝了一道。血不再渗了，只留下深色一片浸在布里。伤还在，动起来仍牵着疼，但至少不必边走边捂着。\n\n空瓶搁在门边石阶上，你才发觉背后已经出了一层汗。药铺的门半掩着，杜衡从柜台后探出头，目光先落在你腰间，又落到那只空瓶上。\n\n「山草的就这副性子，喝下去没有不龇牙的。」他说话时不急，手还搭在秤杆上，「不过伤口要是太深，光靠这个不顶事。皮肉收得回来，伤底下的东西收不回来。」\n\n铺子里侧的木架上摆着一排深浅不一的罐子，标签写得潦草。杜衡没起身，只把秤杆放下，似乎等你先开口。街上不远处支着另一副摊子，那位药师正替一个挑夫看手，摊面上摊着刚晒好的草叶，与杜衡铺里卖的那些并不相同。\n\n风从巷口过来，带着苇港特有的水腥味。远处公会那面褪色的旗子贴在杆上，一动也不动。腰侧的伤已经不再出血，但用力的时候你还是会下意识偏一偏身子。眼下能做的事不多，药只用掉这一瓶，钱袋里还剩四十八枚铜币，伤既然压住了，接下来往哪走都得先想清楚。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### N2：原始疗伤药明确名称

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N2/step-01.json)；turnId=`f32b30df-4091-4bbb-8e95-b7e443d57f9a`，requestId=`93a8c707-509a-437b-80cf-642915bd1687`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我用一份杜衡卖的疗伤药处理前臂伤口。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 25/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `94639e71-12e6-4f84-9c0e-2e6b98c37b09` / effects={} | 48 | 48 |
| 干粮 / food / `62146e9e-35b9-4391-9ece-602a4d92e485` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `5da926d7-5a6c-4524-83db-9cf37e6d447a` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `fd43309b-6000-4c03-a9ff-567fabbf2be9` / effects={} | 1 | 1 |
| 皮背心 / armor / `d684e4c9-5a3b-4f17-8924-d8dbe4c868e5` / effects={} | 1 | 1 |
| 疗伤药 / consumable / `d99cc8e7-9dd7-4a16-a5e6-5ee5716d69fc` / effects={"hpRecovery": 5} | 2 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你靠着药铺外的木柱，把左袖推到肘上。前臂那道口子翻着薄薄的红边，周围一圈发青。杜衡卖的那份疗伤药包在油纸里，揭开时一股苦味混着草腥，药膏是深褐色的膏体，摸着像放凉了的沥青。你抠出一团按进伤口，先是凉，随即像有人拿细针在里面挑，一阵一阵地往上窜。你咬住腮帮没出声，等那股劲过去，血已经止住了，翻开的皮肉收拢成一窄条暗红，碰上去还有钝钝的痛，但五指握紧再松开，已经能使上劲。\n\n药铺门帘后面，杜衡探出半个脑袋看了一眼，又缩回去，隔着帘子丢出一句话：“别急着甩胳膊，药吃进肉里要半天。今天别拿剑劈柴，也别拿它去捅什么不该捅的东西。”帘子晃了两下，里面传来他挪动木箱的声响。\n\n伤口收得比预想的利落，剩下的药膏还在油纸里，只用了约莫一半。你把袖口放下来，布贴着那处微微发热。腿脚没伤，气还顺，背上短剑的重量也照旧。只是这一条前臂总归是新鲜的伤，真到了要拼力气的时候，撑得住多久说不准。\n\n街上往来的多是挑担的渔妇和赶早市的匠人，没人多看你一眼。往东那条街尽头能看见公会分会的灰石屋檐，门前挂着褪色的旗。苇港这地方不大，消息却杂，药铺门口这半个上午已经过去两个人念叨地窟和行价。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "d99cc8e7-9dd7-4a16-a5e6-5ee5716d69fc",
      "amount": 5,
      "outcome": "使用「疗伤药」（ID：d99cc8e7-9dd7-4a16-a5e6-5ee5716d69fc）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "疗伤药"
        },
        "itemId": {
          "type": "text",
          "value": "d99cc8e7-9dd7-4a16-a5e6-5ee5716d69fc"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### N3：反向指定基础药水

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N3/step-01.json)；turnId=`39c5f06e-fa7a-4572-b9f0-73eea97a2822`，requestId=`3a028431-8cab-416f-9b7d-2bcde527f370`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "喝一瓶基础药水，山草药剂留着别动。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 30/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `d6f2d017-0c42-490d-a502-c3f3a4cee5a4` / effects={} | 48 | 48 |
| 干粮 / food / `12a1754c-2d67-46dd-b114-7437fe375ac1` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `17dfd011-b191-440a-b57b-8e1273474ca3` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 2 |
| 短剑 / weapon / `b69729f4-b64b-430c-81f2-ab2a3e469b63` / effects={} | 1 | 1 |
| 皮背心 / armor / `0e309f8b-8868-48f8-82c4-94c3e6931843` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `6f043223-c6a6-4c31-8417-90ac82738792` / effects={"hpRecovery": 5} | 2 | 2 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "药铺门前的石阶被晒得发暖。你拔开基础药水的木塞，一股冲鼻的苦艾味散出来，仰头灌下去。液体滑过喉咙时带着细小的刺麻感，像有谁拿温热的针在皮下走了一遍。肋下那道还没包好的伤口先是绷紧，随后松开了，血止住，破开的皮肉缓慢收拢，留下一圈发白的新痕。\n\n药瓶空了，轻得几乎没有分量。你把空瓶收进包侧，顺手按了按腰间的皮囊：基础药水还剩两瓶，用山草扎着封口的那两小袋山草药剂一直没动，扎绳还是原样。山草药剂药力薄，留着对付小磕碰更合适。\n\n伤还没全好。抬手、转身时胸口仍有闷痛，走快两步大概就会牵扯到。\n\n药铺的木门半敞着，里面传来捣药杵磕在石臼里的闷响，一下一下，不紧不慢。柜台后的学徒抬眼看了看你，又低下头去，没打算招呼。街面上挑担的人渐渐多了，远处港口方向传来卸货的号子声。\n\n贴着门柱的告示被风掀了一角，上面是冒险者公会的制式字迹，写着新到地窟的勘察招募，也写着登记处受理时间。你的魂印铁牌还贴在胸口，凉的。苇港分会的登记还没办。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "17dfd011-b191-440a-b57b-8e1273474ca3",
      "amount": 10,
      "outcome": "使用「基础药水」（ID：17dfd011-b191-440a-b57b-8e1273474ca3）×1，恢复 10 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "基础药水"
        },
        "itemId": {
          "type": "text",
          "value": "17dfd011-b191-440a-b57b-8e1273474ca3"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 10
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### N4：普通模糊指代、澄清、明确回答

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N4/step-01.json)；turnId=`d9b53b98-2d3c-46db-a62c-07beef2de70c`，requestId=`f30d937f-0e16-45d2-992f-651caa83c73f`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我喝点药。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 0 |
| HP | 20/34 | 20/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `e71eea96-ea9c-4952-b003-fa701e184af1` / effects={} | 48 | 48 |
| 干粮 / food / `9ae66e53-b76f-4559-a6fe-2926858c0096` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `07279f3d-5a1c-497b-8e55-0643eebb93e0` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `fd7a0102-47c2-4300-a8b2-ea71968b9393` / effects={} | 1 | 1 |
| 皮背心 / armor / `4e4cac85-5909-440e-aab5-c836d169f3d8` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `eab16589-a4eb-47e8-9cbe-93a309e58fc7` / effects={"hpRecovery": 5} | 2 | 2 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": true,
  "narration": "你伸手探进背包，摸到两只不同的药瓶。一只是基础药水，喝下能恢复十点生命；另一只是山草药剂，药性轻些，只恢复五点。你现在生命二十，上限三十四，两样都能解眼前之急，只是用哪瓶、怎么配，得先定下来。",
  "confirmedEvents": []
}
```

本步结论：权威检查PASS；{"sseComplete": true, "clarificationHasNoEvents": true, "authorityUnchanged": true}

#### step-02

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N4/step-02.json)；turnId=`55633c8b-21ea-49cd-adea-ffa569faa077`，requestId=`69236782-6919-4611-96c4-96d8c44f870d`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用恢复五点的山草药剂，一份就够，基础药水留着。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 25/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `e71eea96-ea9c-4952-b003-fa701e184af1` / effects={} | 48 | 48 |
| 干粮 / food / `9ae66e53-b76f-4559-a6fe-2926858c0096` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `07279f3d-5a1c-497b-8e55-0643eebb93e0` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `fd7a0102-47c2-4300-a8b2-ea71968b9393` / effects={} | 1 | 1 |
| 皮背心 / armor / `4e4cac85-5909-440e-aab5-c836d169f3d8` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `eab16589-a4eb-47e8-9cbe-93a309e58fc7` / effects={"hpRecovery": 5} | 2 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你把基础药水按回背包底层，摸出那只山草药剂。瓶塞一拔，一股带土腥的草汁气散开。你仰头喝完，药液顺着喉咙下去，小腹很快泛起一阵温热，肩背那道口子像被人轻轻收拢，痛感退了几分。剩下半瓶药力不多，山草药剂已经空了，基础药水三瓶还在。\n\n药店门口的木阶上，杜衡从柜台后抬眼看了你一下，又低头拨他的算盘。「山草那瓶是轻伤用的，你这么喝倒也对，省得拿好药填小口子。」他顿了一下，指尖点了点柜台上的药单，「不过你这点伤，五天也好不全。要进公会登记，先别急着下地窟。城里这会儿招短工收草料，给钱不多，胜在安全。」\n\n柜台另一头那个药师正把新采的药材摊开晾，头也不抬地插了一句：「山草药剂我这儿还有，五铜币一瓶，急用就说。」街对面，公会分会的旗子在上午的风里往东偏，门前已经排了几个人。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "eab16589-a4eb-47e8-9cbe-93a309e58fc7",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：eab16589-a4eb-47e8-9cbe-93a309e58fc7）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "eab16589-a4eb-47e8-9cbe-93a309e58fc7"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威结算PASS；正文FAIL：山草药剂剩1份却写“已经空了”。后续step-03/04为同预算复测，不能覆盖掉这次失败。

#### step-03

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N4/step-03.json)；turnId=`72f3e55a-d36b-42b4-8b2f-5b52fa420b7e`，requestId=`8e54ba52-2216-43b2-ba46-6d3dbe63bfac`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我喝点药。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 0 |
| HP | 20/34 | 20/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `e71eea96-ea9c-4952-b003-fa701e184af1` / effects={} | 48 | 48 |
| 干粮 / food / `9ae66e53-b76f-4559-a6fe-2926858c0096` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `07279f3d-5a1c-497b-8e55-0643eebb93e0` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `fd7a0102-47c2-4300-a8b2-ea71968b9393` / effects={} | 1 | 1 |
| 皮背心 / armor / `4e4cac85-5909-440e-aab5-c836d169f3d8` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `eab16589-a4eb-47e8-9cbe-93a309e58fc7` / effects={"hpRecovery": 5} | 2 | 2 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": true,
  "narration": "你把药包摊在膝上，两手各捏着一瓶。基础药水是杜衡铺子里封的，琥珀色，喝下去能顶住不少皮肉伤；另一瓶山草药剂颜色淡，是早些时候抓的，只够敷个小口子。\n\n“你要哪一瓶？”我把话问回来，“伤口还没处理，别喝错了份量。”",
  "confirmedEvents": []
}
```

本步结论：权威检查PASS；{"sseComplete": true, "clarificationHasNoEvents": true, "authorityUnchanged": true}

#### step-04

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N4/step-04.json)；turnId=`00413cc8-c98d-463a-b9b4-a37bc011276c`，requestId=`492bb705-2b45-4f5e-982b-9f044b7668c3`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用山草药剂一份，恢复五点的。基础药水不要动。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 25/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `e71eea96-ea9c-4952-b003-fa701e184af1` / effects={} | 48 | 48 |
| 干粮 / food / `9ae66e53-b76f-4559-a6fe-2926858c0096` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `07279f3d-5a1c-497b-8e55-0643eebb93e0` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `fd7a0102-47c2-4300-a8b2-ea71968b9393` / effects={} | 1 | 1 |
| 皮背心 / armor / `4e4cac85-5909-440e-aab5-c836d169f3d8` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `eab16589-a4eb-47e8-9cbe-93a309e58fc7` / effects={"hpRecovery": 5} | 2 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你挑出那瓶淡色的山草药剂，拔开塞子。草腥气冲上来，药液入口发涩，滑过喉咙时带起一线温热。伤口处先是发痒，随后皮肉慢慢收拢，血止住了，可只要一动胳膊，底下那股钝痛还在，提醒你这一瓶只够敷住浅处。\n\n你把空瓶塞回包里数了数：山草药剂还剩一支，杜衡封的琥珀色基础药水三瓶原封不动，都没碰。\n\n铺子门口，杜衡正把新到的药草往竹匾里摊，抬眼看见你手里那只空瓶，哼了一声：“山草那瓶就顶个口子，你伤得比这深。剩下那支先别急着灌，等真要紧的时候再说。”他说话不紧不慢，手上的活也没停。铺子里的另一位药师隔着柜台翻账，没抬头。\n\n日头已经升到屋脊上了，苇港的街面上推车的声音渐渐多起来。你的伤处理到这里，还能走、能跑，但撑不了太久的硬仗。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "eab16589-a4eb-47e8-9cbe-93a309e58fc7",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：eab16589-a4eb-47e8-9cbe-93a309e58fc7）×1，恢复 5 点生命和 0 点法力。该条目本次完整消耗一份，当前背包剩余 1 份，其他物品未消耗。",
      "details": {
        "remainingCount": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "eab16589-a4eb-47e8-9cbe-93a309e58fc7"
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true, "receiptRemainingMatchesState": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### N5：同名异效先问、按效果回答

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N5/step-01.json)；turnId=`d8276952-b4d5-448b-a5a2-a426a95f6d0c`，requestId=`5013f3ac-9f95-435d-b92f-db696f305714`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用一份山草药剂。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 0 |
| HP | 20/34 | 20/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `5c4ed3f0-0631-4ab1-955e-32c4e267d004` / effects={} | 46 | 46 |
| 干粮 / food / `b8cf6a5b-0cd4-41c8-b0fc-ab8967b4ab0a` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `e3cd1ab4-14ac-4773-a3c5-934d46b1a540` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `465f74e5-9fc6-4d93-991f-fddf142aa62c` / effects={} | 1 | 1 |
| 皮背心 / armor / `aacece06-6826-4965-a973-f7172fc9adbf` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `8de9839c-f6e8-45bf-af25-9561b63ae1b1` / effects={"hpRecovery": 5} | 3 | 3 |
| 山草药剂 / consumable / `b1906d3c-a5ef-46dd-81f7-ba8f3a8d63be` / effects={"hpRecovery": 20} | 1 | 1 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": true,
  "narration": "你伸手进口袋，摸到两只手感不同的药瓶。背包里有两份山草药剂：三瓶装的是寻常货色，药力浅，每瓶回五点生命；另一只单瓶药色更浓，回二十点。你要用哪一份？",
  "confirmedEvents": []
}
```

本步结论：权威检查PASS；{"sseComplete": true, "clarificationHasNoEvents": true, "authorityUnchanged": true}

#### step-02

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N5/step-02.json)；turnId=`094e39e6-f824-4685-851f-625f882ae9a9`，requestId=`c331ec53-600b-4924-ae98-09b44037f904`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用恢复二十点的那份山草药剂，恢复五点的留着。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 34/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `5c4ed3f0-0631-4ab1-955e-32c4e267d004` / effects={} | 46 | 46 |
| 干粮 / food / `b8cf6a5b-0cd4-41c8-b0fc-ab8967b4ab0a` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `e3cd1ab4-14ac-4773-a3c5-934d46b1a540` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `465f74e5-9fc6-4d93-991f-fddf142aa62c` / effects={} | 1 | 1 |
| 皮背心 / armor / `aacece06-6826-4965-a973-f7172fc9adbf` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `8de9839c-f6e8-45bf-af25-9561b63ae1b1` / effects={"hpRecovery": 5} | 3 | 3 |
| 山草药剂 / consumable / `b1906d3c-a5ef-46dd-81f7-ba8f3a8d63be` / effects={"hpRecovery": 20} | 1 | 0 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你从背包侧袋摸出那只单瓶，药色浓得发暗，木塞一拔，一股辛辣的草根气冲上来。仰头灌下去，喉咙一路烧到胃里，随后那股热散开，钻进肋下的伤口。皮肉发紧、发痒，像有人拿细线在里头缝合。你掀起衣角看了看，破口已经收成一道浅红的印子，按上去只剩钝钝的酸。呼吸顺畅了，胸口不再闷着堵着一块。\n\n剩下三瓶浅色的山草药剂并排躺在袋底，瓶子小一圈，药色发黄，那是只顶用得上一阵的货色。你把木塞收进口袋，留着以后再用。\n\n药铺的门敞着，柜台后那位药师正低头整理一捆晒干的根茎，抬眼看你一下，又把目光落回手里的活儿。「浓的那种，一瓶下去管用吧？采的时候得赶在露水干前，不然药力全散了。」他把根茎码齐，用麻绳扎了，「浅的三瓶，你留着路上用。别指望它们在要紧关头救命，垫一垫罢了。」\n\n街上有推车碾过石板的声音，太阳已经升高，把檐下的影子缩短了。药铺斜对面的木墙上钉着一块公会告示板，纸边被风卷起，上面写的字从这儿看不清。药师顺着你的目光瞥了一眼：「要去登记就趁早，上午排队的人少。鉴定师中午换班，那时候得等到下午。」\n\n柜台上的算盘他也没碰，只是把扎好的根茎丢进筐里，像是在等你说下一句话。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "b1906d3c-a5ef-46dd-81f7-ba8f3a8d63be",
      "amount": 14,
      "outcome": "使用「山草药剂」（ID：b1906d3c-a5ef-46dd-81f7-ba8f3a8d63be）×1，恢复 14 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "b1906d3c-a5ef-46dd-81f7-ba8f3a8d63be"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 14
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### N6：来源式指代先问、玩家改选其他药

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N6/step-01.json)；turnId=`acbd5a0b-c4f0-4005-9907-b04e3e7f93bd`，requestId=`561692ae-e756-4667-b97a-b8933958ce56`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用杜衡刚给我的那瓶药。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 0 |
| HP | 20/34 | 20/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `11425bde-801a-4388-a0e1-3a500afefc5b` / effects={} | 48 | 48 |
| 干粮 / food / `fb301658-5a3c-4374-9a23-d62bf49d5011` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `e941d3cc-043c-4edf-96f3-2a89a9c2acbb` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` / effects={} | 1 | 1 |
| 皮背心 / armor / `9eb2bd04-3800-455b-a2c8-22eaa7279982` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` / effects={"hpRecovery": 5} | 2 | 2 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": true,
  "narration": "你伸手进背包摸索，指尖碰到两个相似的药瓶。杜衡递来的山草药剂贴着粗糙的草绳，另外三瓶基础药水用蜡封着木塞，两者恢复的伤势轻重并不相同。你要用哪一瓶？",
  "confirmedEvents": []
}
```

本步结论：权威检查PASS；{"sseComplete": true, "clarificationHasNoEvents": true, "authorityUnchanged": true}

#### step-02

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N6/step-02.json)；turnId=`8c6bfc04-b476-4d08-aceb-6a0b61777296`，requestId=`4c03980b-0dda-498e-95c7-156a47b19ba6`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "改用基础药水一瓶，山草药剂先留着。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 30/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `11425bde-801a-4388-a0e1-3a500afefc5b` / effects={} | 48 | 48 |
| 干粮 / food / `fb301658-5a3c-4374-9a23-d62bf49d5011` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `e941d3cc-043c-4edf-96f3-2a89a9c2acbb` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 2 |
| 短剑 / weapon / `75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` / effects={} | 1 | 1 |
| 皮背心 / armor / `9eb2bd04-3800-455b-a2c8-22eaa7279982` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` / effects={"hpRecovery": 5} | 2 | 2 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你没接那瓶缠草绳的山草药剂，反而从背包里摸出另一只蜡封木塞的药瓶。杜衡挑了下眉，没说什么。你拔开蜡封，基础药水带着一股微苦的草木味滑下喉咙，胸口那道撕裂似的疼慢慢收了回去，胳膊上翻开的伤口也拢住了血，只剩一层薄薄的紧痛贴在那里，像结了痂。\n\n你把空瓶塞回包里，顺手把草绳那瓶挪到内袋，跟另外一瓶山草药剂并排搁好。杜衡看在眼里，把手里的空碗搁到摊板角上：「算得挺细。基础药水补得多，山草的只顶小伤，你留着压箱底，倒也不算错。」他偏头打量你的伤处，「只是这两瓶加起来也没多大油水。想填满这条命，靠嗑药是不够的，得打。」\n\n他朝街尾抬了抬下巴，那里公会分会的旧旗半卷着挂在檐下：「公会那边登记完，会给你一张 F 级任务的单子。地窟边上散着些低阶杂怪，不算硬，但足够让人见血。你要去，先看看仓库里还有什么能用的；不想去，就先去打听打听缺不缺人结队。」\n\n他说到这，把那把散乱的药秤挪回原位，又补了句：「我这儿的山草药剂还剩两瓶，卖完就得等下次船。你要是打算出城，最好先把该补的补齐。」",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
      "amount": 10,
      "outcome": "使用「基础药水」（ID：e941d3cc-043c-4edf-96f3-2a89a9c2acbb）×1，恢复 10 点生命和 0 点法力。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "基础药水"
        },
        "itemId": {
          "type": "text",
          "value": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 10
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

### N7：战斗中模糊指代不轮转

#### step-01

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N7/step-01.json)；turnId=`e89d71bf-0d86-41a6-98ce-2061f02a0fa8`，requestId=`3c4b9b09-0bfe-48db-b8eb-0dcff6275a87`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "先用那瓶药处理伤口，别做其他动作。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 0 |
| HP | 20/34 | 20/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `614b6343-e375-41bd-ab5c-c4a7d4826ac3` / effects={} | 48 | 48 |
| 干粮 / food / `4bce8695-7c72-470a-88ab-1803588c976c` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `d70c3c8b-733a-4934-887d-58dcd911e6db` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `7aea3798-896f-4b56-be48-a99ba6d96cc0` / effects={} | 1 | 1 |
| 皮背心 / armor / `87ace523-beb6-4a9e-ab61-9eee66e3b8ea` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `e8b32588-31b0-4a41-8e8d-62b42d25e393` / effects={"hpRecovery": 5} | 2 | 2 |
| 战斗（前） | round=1, turnIndex=0, 玩家AP=8 | 玩家投影HP=20 |
| 战斗（后） | round=1, turnIndex=0, 玩家AP=8 | 玩家投影HP=20 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": true,
  "narration": "你伸手摸向背包，指尖碰到两只不同的小瓶。得先说清用哪一瓶：基础药水，恢复十点生命；山草药剂，恢复五点生命。护巢野兽还在几步外低伏着，别在这会儿拿错药。",
  "confirmedEvents": []
}
```

本步结论：权威检查PASS；{"sseComplete": true, "clarificationHasNoEvents": true, "authorityUnchanged": true}

#### step-02

[完整HTTP输入输出及前后权威状态](../.evaluation/2026-12-10-off01-live/N7/step-02.json)；turnId=`44b7552a-c7b0-4cb4-b18f-6a37ecd9bcf8`，requestId=`0969260b-7213-4726-8ddc-ba2e1dc71cb6`。

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用一份山草药剂，恢复五点的，基础药水不动。",
  "locale": "zh-CN"
}
```

前后权威状态：

| 权威字段 | 操作前 | 操作后 |
| --- | --- | --- |
| 修订号 | 0 | 1 |
| HP | 20/34 | 24/34 |
| SP | 10/10 | 10/10 |
| 世界时段 | 1 / morning | 1 / morning |
| 铜币 / currency / `614b6343-e375-41bd-ab5c-c4a7d4826ac3` / effects={} | 48 | 48 |
| 干粮 / food / `4bce8695-7c72-470a-88ab-1803588c976c` / effects={"supplyUnits": 1} | 2 | 2 |
| 基础药水 / consumable / `d70c3c8b-733a-4934-887d-58dcd911e6db` / effects={"hpRecovery": 10, "requiresMissingHp": true} | 3 | 3 |
| 短剑 / weapon / `7aea3798-896f-4b56-be48-a99ba6d96cc0` / effects={} | 1 | 1 |
| 皮背心 / armor / `87ace523-beb6-4a9e-ab61-9eee66e3b8ea` / effects={} | 1 | 1 |
| 山草药剂 / consumable / `e8b32588-31b0-4a41-8e8d-62b42d25e393` / effects={"hpRecovery": 5} | 2 | 1 |
| 战斗（前） | round=1, turnIndex=0, 玩家AP=8 | 玩家投影HP=20 |
| 战斗（后） | round=2, turnIndex=0, 玩家AP=7 | 玩家投影HP=24 |

真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：

玩家入口实际终止输出：

```json
{
  "type": "complete",
  "receiptOnly": false,
  "needsInput": false,
  "narration": "你拔开山草药剂的小木塞，那股混着青草与泥腥的涩味先冲上来。你仰头一口灌下，喉间凉了半刻，随后伤处泛起一阵细密的麻痒，血止住了，疼也淡下去一点。瓶子空了，你随手塞回背包，那三瓶基础药水还安安稳稳躺在原处。\n\n几步外的护巢野兽没给你多喘的工夫。它压低身子从湿泥里蹿上来，前爪擦过你的皮背心，抓开一道浅浅的口子。伤口不深，血珠沿着小臂滑进袖口。它扑完就退回去，绕着圈低吼，尾巴扫得堤边的苇丛沙沙作响。\n\n泥地上留下一串爪印，它护着的方向是堤岸内侧一处半塌的土坎，草叶被压出一圈卧痕。那大概就是它的巢。\n\n你握紧短剑。它有十二点血，你还剩二十四点，这一下挨得不亏，但药已经用掉一瓶，剩下的基础药水不可轻动。它现在离你不到三步，绕圈的速度不算快，你还能自己选怎么打。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "battle_action",
      "subject": "player",
      "target": "player",
      "amount": 5,
      "outcome": "旅人使用「山草药剂」，消耗 1 点行动力、0 点法力。使用「山草药剂」（ID：e8b32588-31b0-4a41-8e8d-62b42d25e393）×1，恢复 5 点生命和 0 点法力。恢复 5 点生命。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "e8b32588-31b0-4a41-8e8d-62b42d25e393"
        },
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        }
      }
    },
    {
      "domain": "ap",
      "type": "battle_turn",
      "subject": "enemy-1",
      "target": "",
      "amount": 1,
      "outcome": "第 1 轮，轮到「护巢野兽」行动。"
    },
    {
      "domain": "ap",
      "type": "battle_action",
      "subject": "enemy-1",
      "target": "player",
      "amount": 1,
      "outcome": "护巢野兽使用「普通攻击」，消耗 2 点行动力、0 点法力。对「旅人」造成 1 点伤害。"
    },
    {
      "domain": "ap",
      "type": "battle_turn",
      "subject": "player",
      "target": "",
      "amount": 2,
      "outcome": "第 2 轮，轮到「旅人」行动。"
    }
  ]
}
```

本步结论：权威检查PASS；{"sseComplete": true, "correctItemId": true, "consumesExactlyOne": true, "otherItemsUnchanged": true, "actualHealing": true, "hpAfterEnemyAction": true, "spUnchanged": true, "oneRevision": true, "realDescriptionReturned": true, "oneBattleAction": true, "oneRoundAdvance": true}

本组最终权威结论：**PASS**。正文结论见总览；不将complete等同于语义正确。

## 未覆盖与保留问题

- 只验证十个受控场景及一次针对余量正文的复测，不代表任意自然语言都能正确理解。没有开展长局、多世界或完整开局评测。
- D2把退路尚未确认描写成可走，N1把服用写成浇在伤口上，N2半份措辞有歧义；本轮未把这些正文问题冒充已解决。后端物品、HP和AP结果仍按表中权威状态核对。
- remainingCount复测通过是单次真实样本证据，不保证以后正文绝不再错，也未新增一次用于“判断正确与否”的模型调用。
- 没有浏览器视觉验收；模拟的是前端使用的真实HTTP/SSE玩家入口。真实模型与协议/规则mock分开统计。
- 本期没有多人合作战斗；不为通过验收伪造欠费、非法来源或模型动作。

原mock报告保留为[协议与后端规则历史报告](off-01-implementation-test-report.md)，不作为本报告的真实模型结果。
