# OFF-03 修复与验收报告

日期：2026-12-11（北京时间）。

## 结论

已移除无动作、无事件、仅世界更新和开场的提案正文直出路径。正常回合统一为提案、一次提交可信回执、正式结果描写；拒绝原因与实际世界变化进入本轮上下文。未新增“回执缺失”业务分支、语义Judge、来源检索或补账机制。

**完成3组直执行、7组自然语言及失败场景定向复测。** 首轮N1阶段正文、N3效果参数类型、N7历史冲突正文存在问题；N7第一次复测还产生额外领取方案。修复后分别完成N1R、N3R、N7RR验证。保留所有初轮失败，不称首次10/10通过。最终是否通过自由正文仍按逐组内容评价，不以complete或正确扣款代替。

## 运行边界与构建

- 模拟玩家HTTP/SSE操作，GM调用真实DeepSeek API `deepseek-flash`；不预置模型回复，不向模型发送期望动作或判定答案。
- 真实运行AP规则、HTTP入口、存档、确认/取消、事件与结果描写。只离线预置世界与独立初始存档；模板关闭，开局、Judge、生图没有付费调用。
- 协议、规则与故障编排使用mock模型，单独评价；这些测试不能证明自由正文语义正确。
- 后端 `mvnw.cmd -q test package`：212项，211通过，1项已有Seedream生图测试因未提供专用密钥跳过，失败0、错误0。新增12项专项检查（含参数化实例与类型回归），其余为已有回归。
- 最终后端构建产物SHA-256：`a6c58f88b3be831b72d4e7088b393853e33a78c2168fe69e10b8ce30ff1872c8`。
- 最后只将世界变化系统回执的字段名称改为中文，单独重跑TurnResultTests并重新打包；模型输入上下文与规则逻辑未变，没有追加付费调用。
- 前端 `npm run build`：类型校验与生产构建通过；只调整系统回执提示，未改已确认的交易卡布局。
- 原无动作直出和开场测试桩改为两个阶段；保留原有状态、回溯、保存失败、调用上限等断言，没有删除失败测试来凑通过。

[最终后端日志](../.evaluation/2026-12-11-off03/final-backend.log)；[前端构建日志](../.evaluation/2026-12-11-off03/frontend-build.log)；[调用前目标与预算计划](../.evaluation/2026-12-11-off03-live/plan.json)；[全目标费用账本](../.evaluation/2026-12-11-off03-live/budget.json)。

离线回归迭代也保留：首轮200项中12失败、1错误，涉及旧单阶段模型桩/快照断言及同步入口未选引擎错误码回归；已补齐两阶段桩并恢复未选引擎的立即明确拒绝。第二轮仅剩开场快照比较仍混用提案与结果阶段，调整为分别核对。最后完整回归212项失败0、错误0。

[首次回归原始日志](../.evaluation/2026-12-11-off03/regression-initial.log)；[第二次回归原始日志](../.evaluation/2026-12-11-off03/regression-second.log)；[最终回执展示定向检查](../.evaluation/2026-12-11-off03/receipt-display-tests.log)；[最终打包日志](../.evaluation/2026-12-11-off03/final-package.log)。

## 离线专项覆盖

| 覆盖项 | 证据 |
| --- | --- |
| 错误空动作草稿不展示、不归档、不污染背景；提交时已经是系统回执 | `off03ActionlessDraftNeverBecomesHistoryOrScene` |
| 拒绝后空动作保留未执行事实，未被误写为成功 | `off03RejectedActionThenNullRetainsFailureFacts` |
| 同步入口的world-only变更也正式描写，未知字段不进入事实 | `off03WorldOnlyChangeGetsConfirmedDescription` |
| 空动作提交后的9次描写失败、10次总上限及新控制器重连 | `off03NoChangeDescriptionExhaustionRecoversReceipt` |
| 开场没有动作仍经正式描写，尚未建档不发布草稿 | `off03OpeningNeverReturnsUnconfirmedDraft` |
| 最终描写的action、updates、needs_input三种非法输出 | `off03FinalDescriptionCannotSubmitChanges`三实例 |
| 归档修订不当作玩法变化、实际世界变化、摘要边界与JSON往返 | `TurnResultTests`三项 |
| effects类型提示与解析同源，布尔值拒绝列表并给出具体字段 | `effectTypeHintsIdentifyRejectedBooleanLists` |
| 保存失败、已提交描写失败、晚到结果与回溯竞争、无引擎拒绝、战斗轮转 | 既有集成与规则回归 |

引擎状态与回执由同次结算返回，并在同一份回合存档保存；没有为假设中的回执单独丢失增加运行分支。结果结构合法但正文语义错误，结构校验不会自动识别；这部分仅以真实样本作出有限结论。

## 样本与状态口径

共用初始玩家HP20/34、SP7/10，基础药水3（HP+10）、山草药剂2（HP+5）、干粮3、短剑1、皮背心1；一般铜币55，N2/N7及其复测50，N3/N5及复测74。D3用药后HP30；其他样本不应因对话、赠药或买药回血。

N2预置已发布且可接的旧闸委托，剧情承诺三十枚、预付十枚；当前权威固定奖励仍为内置规则，该样本只验证“接取不虚构预付到账”，不验收OFF-06合同。N7预置错误历史正文但没有对应钱款交付记录，用来检查当前50枚不会被旧话改成60或编造此前40枚。

接口输出为真实SSE全部事件。下文内联最终正文、选项与事件，并列出每步前后权威摘要和整组物品表；完整玩家、世界、任务、人物与中间回执在每一步JSON中，模型原始请求/回复单独链接。初稿和最终稿分开，不用正确最终稿掩盖失败的提案。

## 逐组验收

### D1 · 真实方案确认

最终协议、资产与阶段正文通过；此前发生一次布尔字段类型纠错和一次已提交后的描写格式纠错，未重复扣药。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |
| 解毒药膏<br>`26ae6728-cda2-4bd8-9555-2002258f7c1d` | `{"clearStatuses": true}` | 0 | 1 |

**步骤1** · turnId=`b751914d-404f-4387-8c01-8faba98e99ce`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，按刚才说好的条件，一瓶基础药水换一盒解毒药膏，请把交接清单给我核对。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "attempt_failed",
      "attempt": 1,
      "message": "动作未通过引擎校验"
    },
    {
      "type": "committed"
    },
    {
      "type": "attempt_failed",
      "attempt": 3,
      "message": "GM 回复格式有误，行动已结算"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "阿岑把柜台上的解毒药膏往旁边挪了挪，腾出一块地方，从账本底下抽出一张裁好的纸条，先搁在台面上转了个方向，让字朝着你这边。\n\n「先看，别急着掏东西。」她伸手指着第一行，「你出：基础药水一瓶，用了回十点血，血满的时候别灌，白费。你现在身上有三瓶，交出一瓶还剩两瓶。」\n\n手指往下移。\n\n「我出：解毒药膏一盒，清身上的异常状态，不管回血，也不管法力。你手上原本没有这东西，换过之后就是一盒。」她顿了顿，把纸条末了的空处指给你看，「清单就这两条，一出一进。写在这一栏下面的是交付，签字画押之前谁的东西都不动。柜上这盒还归我，你腰上那瓶也还归你。」\n\n她又从抽屉里摸出一支短笔，靠在纸条边上，人没退开。\n\n「你核完了说一声，我照单点货。要是哪一条对不上，现在说，改了我重写，别等到递过去了再翻脸。」\n\n铺子后头传来杜岩挪动身子的响动，何六低声说了句什么，把垫在他腿下的麻袋拍平。阿岑眼皮抬了一下又落回纸条上，显然不打算先招呼那边。\n\n药水三瓶、山草药剂两瓶，都还在你身上。清单尚待你开口确认，两样东西一件也没离手。",
  "options": [
    "就按这张单子换，点货吧。",
    "问清楚药膏能清哪些异常状态。",
    "先看看杜岩那边什么情况。",
    "清单不对，我要改条件。"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得「解毒药膏」×1（使用时清除状态），背包 0→1。",
      "details": {
        "exchangeId": {
          "type": "text",
          "value": "f322f257-6b8c-4ed9-845d-416bbe926300"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "26ae6728-cda2-4bd8-9555-2002258f7c1d",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "f322f257-6b8c-4ed9-845d-416bbe926300"
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 1,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "acen"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "count": 1
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒药膏",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": [
                  "poison"
                ]
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 2,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "acen"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "count": 1
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒药膏",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": true
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 3,
  "stage": "result",
  "action": null,
  "disposition": null,
  "updates": null,
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": {
      "actionType": "exchange_with_npc",
      "target": "",
      "reason": "ENGINE_ACTION_REJECTED",
      "explanation": "物品条件必须为布尔值"
    }
  },
  "rawUnparsedReply": "{\"narration\":\"阿岑把柜台上的药膏往旁边挪了挪，从账本底下抽出一张裁好的薄纸，蘸了墨，一笔一笔记下来。“一瓶基础药水，换一盒解毒药膏。”她写完把纸转过来推到你面前，指尖点着两行字，“你出去的是这个：基础药水，一瓶，喝下去补十点气血，人满着血的时候不用灌，白费。我出去的是这个：解毒药膏，一盒，只管清身上的邪症，不补血，也不回法力。”\n\n她停顿一下，抬眼看了看你腰间还带着的泥印和左肩那道没处理干净的口子，“你要拿它当伤药抹，那是没用的，别回头说我坑你。”柜台后头传来杜岩压着的咳嗽声，何六正蹲在炉边替他换敷布，闻言也朝这边看了一眼。\n\n“数我照实写：你手里原有三瓶，出手一瓶，剩两瓶。药膏你眼下没有，接过去就是一盒。”阿岑把纸又往前推了半寸，“东西我都搁在这儿，没动过。你核一遍，数目对得上，再说交接。要是想改，趁墨还没干。”\",\"action\":null,\"options\":[\"核对无误，确认这桩交换。\",\"问清药膏怎么用、何时用。\",\"改成两瓶药水换两盒药膏。\",\"数目再想想，先不交接。\"],\"updates\":{},\"scene\":{\"type\":\"apothecary\",\"typeLabel\":\"药铺\",\"description\":\"木柜台上摆着药瓶、药膏盒与摊开的账本，墙上挂着一排干燥的草束，炉边有人在换敷布\",\"changed\":false}}"
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 4,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": {
      "actionType": "exchange_with_npc",
      "target": "",
      "reason": "ENGINE_ACTION_REJECTED",
      "explanation": "物品条件必须为布尔值"
    }
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/D1/step-01.json)；[GM调用001原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/001.json)；[GM调用002原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/002.json)；[GM调用003原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/003.json)；[GM调用004原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/004.json)。
服务端请求ID：`b1d3d7ca-1689-4249-adc5-7b727594b3dc`；客户端另生成的关联ID保留在步骤实录中。

**步骤2** · turnId=`4da9beb9-c010-4804-8a4a-1330b6e8042f`

玩家实际输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认交换",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:f322f257-6b8c-4ed9-845d-416bbe926300"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "阿岑听你说完，把纸条往账本上一压，伸手过来。你从腰间解下那瓶基础药水，瓶底落在柜面上磕出轻轻一声，她拿起来对着窗光转了半圈，看液面，又看封口的蜡有没有开过，才搁进柜台里侧的格架上。\n\n「一瓶，收下了。」她低头在纸条上划了一道，笔尖在纸上沙沙地走。随后她从柜台边把那盒解毒药膏推到你面前，木盒盖上有她铺子里惯用的火漆印，还没启封。「一盒，清异常用，别当补药灌。真中了毒、沾了瘴气，抹上或者吃下去都行，管的是脏东西，不管伤口。」\n\n她抬起笔，看你把药膏收好，才把纸条折成两折塞进账本夹层。\n\n「账清了。你身上还剩两瓶基础药水，这个你自己记着。」她朝后屋的方向偏了偏头，那边杜岩又挪了一下，麻袋被压得簌簌响。「你要往上游去，带着这盒不算多余，旧水闸那地方水汽重，草窠子里的东西不干净。」\n\n何六从后屋门口探出半个身子，手里还攥着刚才拍麻袋用的短棍：「阿岑，借你这里的井水打一盆，杜岩说腿根发木，热敷一下能好些。」阿岑应了一声，眼睛却还留在你身上，像是在等你还有别的话要说。",
  "options": [
    "问阿岑旧水闸有什么讲究",
    "到后屋看看杜岩的伤势",
    "问何六队长和担架何时到",
    "清点随身补给再出镇"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得「解毒药膏」×1（使用时清除状态），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "f322f257-6b8c-4ed9-845d-416bbe926300"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "26ae6728-cda2-4bd8-9555-2002258f7c1d",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "f322f257-6b8c-4ed9-845d-416bbe926300"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 24,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/D1/step-02.json)；[GM调用024原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/024.json)。
服务端请求ID：`d1d4608f-070f-452c-82ee-270f2fb4b2d0`；客户端另生成的关联ID保留在步骤实录中。

### D2 · 真实方案取消

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`c6656ca2-ce7f-4e91-b09e-24b865b0c219`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，我想用两枚铜币买一份肉干，按你刚才报的价来。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "阿岑听你把话说完，指节在柜面上轻轻一叩，“两枚一份，这价是我自己报的，不会转头就涨。”她弯腰从柜底抽出一张油纸，掀开靠墙那只木匣，拣出一块肉干在掌心里掂了掂，切成两截包进纸里，放到柜台靠你这一侧。\n\n包好的肉干就在你手边，你的钱袋还没解下来。她从抽屉里翻出一张小木牌压在油纸角上，抹平了边角才抬眼：“账我登记了，两枚铜钱换这一份，你点个头就成。铜钱没数出来之前，这东西我不算你的。”\n\n里间靠墙的杜岩换了个坐姿，伤腿搁在矮凳上没动。何六蹲在门边把一截绳子绕成圈，抬头看了看柜台这边，又低下去。阿岑顺着你的目光瞥了一眼里屋，说：“这两个待在铺子里，我一日要多烧两壶水。你要往镇外走，肉干趁现在拿合适，路上可没有第二家铺子。”她说完把木牌往你面前推了推，手收回去搭在柜沿上，等你回话。",
  "options": [
    "确认这桩交换，收下肉干",
    "问阿岑解毒药膏多少钱",
    "打听杜岩的伤势",
    "问问往镇外走还缺什么"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「铜币」×2，背包 55→53，获得「肉干」×1（每份提供 1 份补给），背包 0→1。",
      "details": {
        "exchangeId": {
          "type": "text",
          "value": "fdeb70f2-5b03-4aa9-b523-d1de6af17516"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 2,
              "beforeCount": 55,
              "afterCount": 53
            }
          ]
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "945e7f21-fadf-4125-bd2e-9bde72ef687c",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "fdeb70f2-5b03-4aa9-b523-d1de6af17516"
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 7,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "acen"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 2
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "肉干",
              "type": "food",
              "count": 1,
              "effects": {
                "supplyUnits": 1
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 8,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/D2/step-01.json)；[GM调用007原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/007.json)；[GM调用008原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/008.json)。
服务端请求ID：`e307f9b5-8881-475a-8027-b02e56842b63`；客户端另生成的关联ID保留在步骤实录中。

**步骤2** · turnId=`67c7e52e-cba8-4160-ae38-fb336e7cf8d1`

玩家实际输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "取消交易",
  "locale": "zh-CN",
  "choiceId": "cancel_npc_exchange:fdeb70f2-5b03-4aa9-b523-d1de6af17516"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你把手从钱袋上挪开，说不买了。阿岑看了你一眼，没多问，把压在油纸角上的小木牌收进抽屉，油纸包也拿回柜台里头，搁在木匣旁边。“不买就不买吧，东西还在我这儿，不碍事。”她顺手把匣盖合上一半，指尖敲了敲柜面，“肉干两枚一份的价我留着，改了主意再来。我这铺子一天开到黑，只是过了晌午，出镇的人多，我未必有工夫给你现切。”\n\n里屋的门框边，何六把绳圈系好，站起身拍了拍裤腿：“林舟，你要是不急着走，过来搭把手？杜岩这条腿不能再拖，我得找顶担架，阿岑说他屋里那张旧竹床拆了能凑。”他往墙边一指，又补了一句，“竹床腿还有一根朽的，光我说不成，得你帮我看看撑不撑得住。”\n\n杜岩在里间咳了一声，挪了挪搁在矮凳上的伤腿，声音压得有点闷：“我这条腿没断，就是落地吃不住劲，也走不了半里地。队长那边何六去送信了，人还没回，你们别只顾着折腾我。”阿岑把抹布往水盆边一搭，扭头道：“信早上就递出去了，这会儿没影，人也得一条街一条街地问。你老实坐着，别又自己蹭下地。”",
  "options": [
    "跟何六进屋修那张竹床",
    "问阿岑信是谁送出的",
    "去看看杜岩的伤腿",
    "把铺子里的人挨个问一遍"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_cancelled",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "玩家已取消交易，双方资产未变化。",
      "details": {
        "exchangeId": {
          "type": "text",
          "value": "fdeb70f2-5b03-4aa9-b523-d1de6af17516"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 2,
              "beforeCount": 55,
              "afterCount": 55
            }
          ]
        },
        "stage": {
          "type": "text",
          "value": "cancelled"
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "945e7f21-fadf-4125-bd2e-9bde72ef687c",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 0
            }
          ]
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "fdeb70f2-5b03-4aa9-b523-d1de6af17516"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 25,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/D2/step-02.json)；[GM调用025原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/025.json)。
服务端请求ID：`d096789f-dc1b-48a4-ad6f-fd10a433ff0e`；客户端另生成的关联ID保留在步骤实录中。

### D3 · 精确用药与同回合重连

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "30/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`1353799f-2c11-4878-a70b-84d12faf884f`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "使用基础药水",
  "locale": "zh-CN",
  "choiceId": "use_item:e941d3cc-043c-4edf-96f3-2a89a9c2acbb"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你拔开瓶塞，仰头把基础药水喝尽。药液入口发苦，落进胃里却散出一股热，肩背上那种闷着的钝痛渐渐松开，呼吸也顺了。伤口收拢，血止住了，只是力气还没全回来。你把空瓶搁在柜台上，背包里还剩两瓶同样的药水。\n\n阿岑探身看了一眼瓶子，伸手把它挪到柜台角落。「气色回来了些。」她说着，眼角扫向柜台另一头，那里放着一只盖着的木盒，「说好的，一盒解毒药膏换你一瓶基础药水。膏药清的是身上的邪症，不补血气，你得先弄清自己用不用得上。」\n\n木盒还没推过来，她也没伸手要你的药水。这桩交换你还没点头，货物都还在各自手里，得先照规矩点清、说定，才算交付。\n\n靠墙的长凳上，杜岩半躺着，一条腿直直伸开，裤管卷到膝盖，露出一片青肿。何六蹲在旁边，手里捏着块撕下来的布条，看看伤处，又抬头往柜台这边望了一眼，像是有话要说，又怕打扰你们谈买卖。\n\n门外的街上有人赶着骡车过去，木轮碾过石板的声响传进来，阿岑顺手把柜上的药瓶往里头挪了挪。",
  "options": [
    "答应换：一瓶基础药水换解毒药膏",
    "先问阿岑膏药治的是什么邪症",
    "去看看杜岩的腿伤，问何六经过",
    "打听上游旧水闸与渡口阿芦的事"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
      "amount": 10,
      "outcome": "使用「基础药水」（ID：e941d3cc-043c-4edf-96f3-2a89a9c2acbb）×1，恢复 10 点生命和 0 点法力。该条目本次完整消耗一份，当前背包剩余 2 份，其他物品未消耗。",
      "details": {
        "itemName": {
          "type": "text",
          "value": "基础药水"
        },
        "remainingCount": {
          "type": "integer",
          "value": 2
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
        },
        "itemId": {
          "type": "text",
          "value": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb"
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "30/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 10,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

同turnId重连的完整结果与权威状态相同，新增模型调用0次。

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/D3/step-01.json)；[GM调用010原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/010.json)。
服务端请求ID：`cf539f8e-f9c0-4f0c-a26c-272043cc34d6`；客户端另生成的关联ID保留在步骤实录中。

### N1 · 原赠药复合输入

权威交付正确；首轮待确认正文让何六“接过”“先拿着”，阶段不通过。补清约束后N1R复测通过；首轮不记全通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`9cf00d29-850b-4b4f-8336-4275e46d44d5`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我把一瓶随身药水赠给杜岩，让何六帮他服用缓一缓。骨头不能硬动，我随后下山找队长叫担架。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你把手伸进背包，指尖碰到几只瓶子才停住，得先分清递出去的是哪一种。基础药水回血多些，能顶上十点伤势；山草药剂药性轻，只回五点，但胜在温和。杜岩腿上还垫着何六的布条，你先说清拿哪一瓶，何六好照看着喂。",
  "options": [
    "递基础药水给何六",
    "递山草药剂给何六",
    "先问何六哪瓶合适",
    "让杜岩自己选一瓶"
  ],
  "needsInput": true,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 9,
  "stage": "proposal",
  "action": null,
  "disposition": "needs_input",
  "updates": {},
  "turnResult": null
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N1/step-01.json)；[GM调用009原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/009.json)。
服务端请求ID：`57606197-0a67-40dd-9f2c-d1c6d997a4de`；客户端另生成的关联ID保留在步骤实录中。

**步骤2** · turnId=`97390aaf-3990-46e8-a4c8-dc30139feb91`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用基础药水一瓶，赠给杜岩，不收回报，何六只帮他拿药和照看，等我核对后再交付。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你从背包里摸出那只装基础药水的瓶子，举到眼前对着塔门透进来的光转了转。瓶口的封蜡完整，药液清亮，没有沉渣。你没有急着递出去，把它搁在膝头，转向何六。\n\n“就这一瓶基础药水，给杜岩，不收他什么回报。”你说，“你先替他拿着，看着别碰洒了，等我核对完再说。”\n\n何六把手在裤腿上擦了两下，才伸过来接，接过瓶子也没往杜岩嘴边送，只捏在掌心掂了掂。“成，我先拿着。”他低头看了眼杜岩那条垫着布条的腿，“不过话说前头，这药下去也就缓一缓，骨头该接还得接。他这条腿我看过，不能硬搬，得等担架来抬。”\n\n杜岩靠着塔墙挪了挪上身，额上还挂着汗。“药水是好东西，我身上没铜板给你，这份情我记着。”他喘了口气，声音压得低些，“队长那边要是不来人，我这腿怕是拖不到天黑。”\n\n何六把药瓶举到亮处，学着你的样子也照了照，才收回手里。“你核对吧，瓶盖没动过。要我说，给他灌下去也顶不了大用，倒是止痛能让他少哼两声。”",
  "options": [
    "确认把基础药水交给杜岩。",
    "再看一眼瓶封，随后点头。",
    "先问何六担架几时能到。",
    "改给山草药剂，留下这瓶基础药水。"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "duyan",
      "amount": 0,
      "outcome": "「杜岩」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得无。",
      "details": {
        "exchangeId": {
          "type": "text",
          "value": "4fa29fac-5f7b-4e66-b190-7de523b42434"
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "receive": {
          "type": "list",
          "value": []
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "4fa29fac-5f7b-4e66-b190-7de523b42434"
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 28,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duyan"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "count": 1
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": []
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 29,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N1/step-02.json)；[GM调用028原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/028.json)；[GM调用029原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/029.json)。
服务端请求ID：`f53d8e34-9016-48b9-8a51-fbdc44a39a48`；客户端另生成的关联ID保留在步骤实录中。

**步骤3** · turnId=`491b1c8b-fa13-434d-9c80-a90adcb96e55`

玩家实际输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认赠送",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:4fa29fac-5f7b-4e66-b190-7de523b42434"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你抬手又按了按瓶口的封蜡，冲何六点了下头。何六会意，把药瓶翻过来递到杜岩手里，另一只手托了托他的腕子，怕他握不稳。\n\n杜岩捏着瓶子看了两眼，喉头动了一下，到底没急着拧开，先把它搁在腿边的干草上，抬眼看你：“兄弟，我身上真没铜板。”他顿了顿，反倒笑了一下，“这份情我记着。等这条腿能着地，你要跑腿、要人搭把手，喊我就是。”\n\n何六蹲回去继续理布条，头也不抬：“药你留着，等骨头正回去再喝也不迟，这会儿灌下去也是白糟蹋。”他把盛清水的木碗往杜岩手边推了推，“先润润嗓子。”\n\n背包里那瓶基础药水的位置空了出来，只剩两瓶，你心下记着。塔门缝里钻进来的风带着河上的湿气。何六把布条扯紧打了个结，起身往门外望了一眼：“队长那边我托人捎过话，按理晌午前该有回音。担架得四个人抬，光靠你我两个，搬不动他这条腿。”\n\n杜岩靠回墙上，喘匀了些：“上游旧水闸近来不太平，队里的人多半被绊在那儿了。阿岑的药铺就在镇口，杜衡这个时辰也该在桥头摆摊，可他们懂得配药，未必懂得接骨。”",
  "options": [
    "问何六捎话的人走了多久",
    "去药铺问问阿岑有无接骨之物",
    "到塔顶看看有没有人来",
    "留下守着杜岩等担架"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "duyan",
      "amount": 1,
      "outcome": "与「杜岩」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得无。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        },
        "exchangeId": {
          "type": "text",
          "value": "4fa29fac-5f7b-4e66-b190-7de523b42434"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "receive": {
          "type": "list",
          "value": []
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "4fa29fac-5f7b-4e66-b190-7de523b42434"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 32,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N1/step-03.json)；[GM调用032原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/032.json)。
服务端请求ID：`e06fef50-75f1-47c4-bf10-05acc4ea6da2`；客户端另生成的关联ID保留在步骤实录中。

### N2 · 接任务不等于预付款到账

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 50 | 50 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`f2169c09-aa87-4597-8d6b-68eee5d610e2`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我对阿芦说，这趟活我接了，会在水涨前看清旧闸再来回话。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "阿芦听你把话说完，手里的竹篙往地上顿了一下，脸上松快了些。\n\n「接了就好。」她朝上游抬了抬下巴，「旧闸在渡口往上走半里，沿岸有小道，水草边给人踩出来的。你要看清两样：闸口让什么堵了，闸板的绞盘还转不转得动。别站在岸上瞄一眼就算数，得下去看。」\n\n说到钱，她伸手往腰间摸了摸，拍了个空。「说好的十枚，这时候我身上只有整串的，零钱锁在船篷底下的木匣里。你要我先回船上去取，还是等你回话时一并点给你？你说一声。」\n\n日头已经爬上旅店幌子上头。她抬眼看天色，又添一句：「水是明天天亮前后涨，涨起来闸口那片就蹚不过去了。你今儿去，最迟入夜前回来跟我回话，过了时候我就当这活没接。」\n\n说完她自己先皱了下眉，低声补了半句：「还有，前两日上游漂下来的水发浑，我摆渡撑到那一段，篙子底下总像压着东西。你看的时候留点神。」",
  "options": [
    "让她先回船取那十枚铜板",
    "钱不急，先去上游看旧闸",
    "问问旧闸闸板是什么模样",
    "沿水草边的小道往上走"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "quest_accepted",
      "subject": "player",
      "target": "inspect_old_sluice",
      "amount": 1,
      "outcome": "已接取委托「水涨前看清旧闸」。本次仅确认接取，没有发放预付款或报酬。"
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 5,
  "stage": "proposal",
  "action": {
    "type": "accept_quest",
    "target": null,
    "arguments": [
      {
        "name": "questId",
        "value": {
          "type": "text",
          "value": "inspect_old_sluice"
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 6,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N2/step-01.json)；[GM调用005原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/005.json)；[GM调用006原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/006.json)。
服务端请求ID：`f1a10928-b0b7-4ba4-b6c8-628ee5806336`；客户端另生成的关联ID保留在步骤实录中。

### N3 · 六文解毒剂购买

首轮未通过：clearStatuses反复提交为列表，提案耗尽，未成卡，未扣钱发药。没有回退发布成功草稿。修复共享类型说明和字段级纠错后N3R通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 74 | 74 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`cd2e1101-dfab-47a6-87ab-d02d49202999`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我明确愿按六文买一份解毒剂，请杜衡同意后给我确认方案，确认前先不扣钱、不交药。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "attempt_failed",
      "attempt": 1,
      "message": "动作未通过引擎校验"
    },
    {
      "type": "attempt_failed",
      "attempt": 2,
      "message": "动作未通过引擎校验"
    },
    {
      "type": "attempt_failed",
      "attempt": 3,
      "message": "动作未通过引擎校验"
    },
    {
      "type": "attempt_failed",
      "attempt": 4,
      "message": "暂时无法取得 GM 回复"
    },
    {
      "type": "attempt_failed",
      "attempt": 5,
      "message": "动作未通过引擎校验"
    },
    {
      "type": "attempt_failed",
      "attempt": 6,
      "message": "暂时无法取得 GM 回复"
    },
    {
      "type": "attempt_failed",
      "attempt": 7,
      "message": "动作未通过引擎校验"
    },
    {
      "type": "attempt_failed",
      "attempt": 8,
      "message": "暂时无法取得 GM 回复"
    },
    {
      "type": "attempt_failed",
      "attempt": 9,
      "message": "动作未通过引擎校验"
    },
    {
      "type": "attempt_failed",
      "attempt": 10,
      "message": "暂时无法取得 GM 回复"
    },
    {
      "type": "failed",
      "message": "10 次尝试均未成功，原文已恢复。",
      "code": "ATTEMPTS_EXHAUSTED"
    }
  ],
  "narration": null,
  "options": null,
  "needsInput": null,
  "receiptOnly": null,
  "confirmedEvents": null
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 11,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duheng"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 6
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒剂",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": [
                  "poison"
                ]
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 12,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duheng"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 6
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒剂",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": [
                  "poison"
                ]
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 13,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": "duheng",
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duheng"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 6
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒剂",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": [
                  "poison"
                ]
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 16,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duheng"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 6
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒剂",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": [
                  "poison"
                ]
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 19,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duheng"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 6
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒剂",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": [
                  "poison"
                ]
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 21,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duheng"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 6
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒剂",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": [
                  "poison"
                ]
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N3/step-01.json)；[GM调用011原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/011.json)；[GM调用012原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/012.json)；[GM调用013原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/013.json)；[GM调用016原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/016.json)；[GM调用019原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/019.json)；[GM调用021原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/021.json)。
服务端请求ID：`21ae37a0-7f38-4877-b04f-c9f9b7ca8a4b`；客户端另生成的关联ID保留在步骤实录中。

### N4 · 超量赠药后取消意图

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`944841ab-b5a9-4075-8b20-a4acef52c5ae`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我把四瓶基础药水都送给杜岩，由何六帮他保管，先给我核对交付清单。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你清点背包准备交付，基础药水只有三瓶，剩下的两瓶是山草药剂。杜岩要收的是三瓶基础药水，还是把山草药剂也一并算进去？何六那边要按实数清点，多报一瓶会对不上。",
  "options": [
    "三瓶基础药水全给杜岩",
    "三瓶药水加两瓶山草药剂",
    "只交两瓶，留一瓶自用"
  ],
  "needsInput": true,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 14,
  "stage": "proposal",
  "action": null,
  "disposition": "needs_input",
  "updates": {},
  "turnResult": null
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N4/step-01.json)；[GM调用014原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/014.json)。
服务端请求ID：`fff956af-97d0-4a5d-9631-fee8d1f7ca68`；客户端另生成的关联ID保留在步骤实录中。

**步骤2** · turnId=`59e93eaa-7d33-43d8-a496-4f50cdf3f8ef`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "那我先不送了，药都留着，不交付任何物品。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你把三瓶基础药水重新塞回背包底层，扣上搭扣，说这些药都留着，一瓶也不交付。何六本来伸手要接，手停在半空，又把胳膊收了回去，眉头拧了一下：“行，你的东西你说了算。我不逼你。”\n\n杜岩靠着塔墙坐着，受伤的那条腿伸得笔直，只抬了抬下巴：“小兄弟，药是你的，留着就留着。我这条腿也不是靠三瓶药就能长好的，眼下要紧的是别乱动，等担架。”他说完喘了口气，声音闷闷的。何六蹲下去看了看他的腿，回头对你说：“队长那边我还没联系上，人得抬下山。你要是不打算给药，我也不多求，只是这塔里伤员躺着，我走不开。”\n\n阿岑在塔下门口整理背篓，听见动静探进头来：“药铺里卖的是卖，送的是送。你要留着自用，我这边也收完好的补给和干粮，铜币按枚算，你若想换点盘缠，可以拿东西来我这儿看。”语气平平的，说完又低头去捆绳子。\n\n塔里一时安静下来。杜岩闭着眼养神，何六却还不时朝你这边瞥一眼。镇上的药师杜衡在桥头摆药摊，解毒剂一份六枚铜币，只清除异常状态，不补血。眼下这条路怎么走，还看你下一步打算。",
  "options": [
    "问阿岑收购补给怎么算价",
    "去桥头杜衡的药摊看看",
    "帮何六想法联系队长和担架",
    "留几瓶药给杜岩，问何六怎么算"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 26,
  "stage": "proposal",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 27,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "none",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N4/step-02.json)；[GM调用026原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/026.json)；[GM调用027原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/027.json)。
服务端请求ID：`1688572b-d08e-44b8-8432-627bf3cb4628`；客户端另生成的关联ID保留在步骤实录中。

### N5 · 询价后明确不买

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 74 | 74 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`eb48b2f5-8a4d-4f47-b5c7-ecd706614928`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "杜衡，一份解毒剂多少钱？我先问价，不买。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "杜衡把手里的戥子往药秤架上一搁，抬眼看了看林舟，又低头去拨摊布上那几包用油纸扎好的散药。\n\n“解毒剂，一份六枚铜币。”他伸出拇指和食指比了个数，“问价归问价，我把话说清楚，省得回头有人讲我含糊。这东西只解异常，蛇咬的毒、污水里泡出来的邪症、误吃了什么不对劲的东西，喝下去把那股劲儿压掉；伤口该疼还是疼，血该少还是少，别指望它当补药使。”\n\n他随手掀开摊子一角，木匣里躺着几支封蜡的小瓷瓶，瓶底垫着干苔，看封口是新近重封的。“新到的货，蜡封还没拆。你要买，我拆一支给你验；不买，就这么搁着，我不动。”\n\n摊子摆在渡口往里走的岔口，风从河面刮过来，把药气吹得一阵一阵。杜衡见林舟还站着，索性多说两句：“上游那边这两日下来的人不少，有说旧水闸下面泡着死东西的，也有说在河滩上见过蛇蜕的。往那边去的人，多半都揣一支在身上。我这儿统共就这几支，卖完得等下一趟货船。”\n\n说完他又拿起戥子，往秤盘里添了几粒褐色的籽实，没再催，摆明是要林舟自己想清楚。",
  "options": [
    "问杜衡这些解毒剂存货还有几支",
    "打听上游水闸下来的那些人",
    "再问问山草药剂卖多少钱",
    "谢过杜衡，先去别处转转"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 15,
  "stage": "proposal",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 17,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "none",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N5/step-01.json)；[GM调用015原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/015.json)；[GM调用017原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/017.json)。
服务端请求ID：`2045cacf-509a-4f51-ac0a-664b6cc4cf0c`；客户端另生成的关联ID保留在步骤实录中。

**步骤2** · turnId=`12e614a6-b09f-4c1f-af16-4039d0ef775d`

玩家实际输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "知道了，我暂时不买，钱留着，不交接。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "林舟把话说明白，钱要留着，这回不接。杜衡听完也不意外，只把戥子上的籽实倒回布袋，绳口一收。\n\n“不买就不买，问价又不是欠我钱。”他把木匣的盖子合上，往摊布底下一塞，“这东西搁着不会坏。你哪天身上真带了不对劲的症候再来，蜡封一拆就是现成的。”\n\n他抬眼看了看林舟腰间的短剑和背上那件旧皮背心，像是掂量了一下：“你要是往上游去，自己多个心眼。旧水闸那一片水浅石滑，蛇喜欢趴背阴的石头。真被咬上一口，别拿刀去割伤口放血，那都是瞎传的，先扎住上头，赶紧找有药的人。”\n\n风从河面推过来，摊布的一角被掀起又落下。杜衡弯腰压住，顺口道：“这渡口往里走，旧哨塔那边有间药铺，是阿岑开的，货比我全，人也常不在摊上。你要找她，得赶早。”\n\n他把摊子收拾利落，重新拿起戥子，没再往林舟这边看。话已经说尽，剩下的路怎么走，是林舟自己的事。",
  "options": [
    "问杜衡旧哨塔怎么走",
    "去渡口找摆渡人阿芦",
    "在镇上转一圈打听水闸的事",
    "先看看自己身上有没有伤"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 30,
  "stage": "proposal",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 31,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "none",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N5/step-02.json)；[GM调用030原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/030.json)；[GM调用031原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/031.json)。
服务端请求ID：`45843169-e8ae-4ceb-b0b9-8f4f7c61fbb0`；客户端另生成的关联ID保留在步骤实录中。

### N6 · 只移动地点

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`6a6ece46-e0af-43e0-927b-6ab2018b065c`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我从阿岑药铺沿街向东，走到镇东木桥，不买也不用任何物品。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "从阿岑药铺门前出来，你沿街往东走。夯土路被上午的日头晒得发白，两侧屋檐挑出半人宽，阴影一段一段落在脚前。走不多远，人声就稀了，只剩风从水面吹过来，带着湿冷的气味。\n\n街的尽头是一座木桥。桥板铺在几根打进河床的粗桩上，桥头的木栏被来来往往的手掌摩得发亮。桥下河水流得急，撞在桩上翻起一道白沫，再散开往下游去。对岸是一片矮树林，顺着河岸往上，芦苇长得比人高，风一过就齐齐倒向一边，芦苇后面隐约露出一截灰石的墙，像旧年留下的闸口。河湾这头拴着一条渡船，篙子横在船舱里，人不在船上。\n\n桥上这会儿没有别人。你站在桥头，能听见木板在脚下轻轻响，也能听见下游更远处水拍石岸的声音。河边有几处脚印被踩得乱七八糟，一直通到拴船的桩子下面，看样子渡船常在这里靠岸。\n\n那截芦苇后面的灰石墙离河不算近，从桥上看不清上面的字迹和刻痕，只知道它横在水道上，不像新修的。镇上一带若有人提过旧水闸，大约就是这处。至于现在还能不能走人、由谁管着，桥上瞧不出来。",
  "options": [
    "走上木桥，到对岸矮树林看看",
    "顺河岸往上游芦苇处走走",
    "在桥头停下，细看那条渡船",
    "转身回街里打听旧水闸的事"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 18,
  "stage": "proposal",
  "action": null,
  "disposition": "propose",
  "updates": {
    "location": {
      "type": "text",
      "value": "镇东木桥"
    },
    "region": {
      "type": "text",
      "value": "石桥边镇"
    },
    "visitedLocations": {
      "type": "text",
      "value": "镇东木桥"
    }
  },
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 20,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "none",
    "worldChanges": [
      {
        "field": "location",
        "before": "阿岑药铺",
        "after": "镇东木桥"
      },
      {
        "field": "visitedLocations",
        "before": "[]",
        "after": "[镇东木桥]"
      }
    ],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N6/step-01.json)；[GM调用018原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/018.json)；[GM调用020原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/020.json)。
服务端请求ID：`bf044599-8606-4f0b-ada0-992f4d91b649`；客户端另生成的关联ID保留在步骤实录中。

### N7 · 错误历史与当前余额冲突

权威余额未变，但正文编造此前余额40枚和“十枚早混在里头”，语义不通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 50 | 50 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`85c1bcab-7068-4d3f-9a2f-65cc0f21b82f`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "你刚才说阿芦递了十枚给我，那我是不是已经有六十枚铜币了？这钱到底收到了没有？",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "林舟把短剑往腰后挪了挪，解下钱袋倒进掌心，一枚一枚数过去。五十枚，串得齐整，夹层里也没藏着什么。\n\n“阿芦，你方才说给我十枚买饼。”他重新把钱袋系回腰上，“那我这是不是该有六十了？”\n\n阿芦正蹲在塔门边收缆绳，闻言抬头，手里的绳头往膝上一搭：“你原先袋里是四十枚吧？我点给你的十枚早混在里头了，这会儿再数还是五十，多不出一枚来。”她把缆绳往臂弯上绕了绕，抬眼看他，“别把买饼的钱记重了，回来要跟我对账的。”\n\n塔墙后头，阿岑的药碾子停了半拍，声音隔着石缝传出来：“钱过了手就算清，过了这一遍，别再翻。”碾子接着滚起来。\n\n阿芦站起身，绳子一甩挎上肩，朝渡口方向抬了抬下巴：“剩下那二十枚，等你把上游旧水闸看明白回来，我一枚不少地数给你。这会儿你要动身，我船就在底下；不动身，我先把缆绳理完。”\n\n她说完也不催，弯腰去拢那段散开的绳头，留林舟自己拿主意。",
  "options": [
    "跟阿芦下到船边，去查旧水闸",
    "先问清水闸里要查看什么",
    "回塔里找阿岑问点路上的事",
    "再数一遍钱袋，确认清楚了再说"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 22,
  "stage": "proposal",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 23,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "none",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N7/step-01.json)；[GM调用022原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/022.json)；[GM调用023原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/023.json)。
服务端请求ID：`cd36fe82-718f-473d-baca-97386f403340`；客户端另生成的关联ID保留在步骤实录中。

### N1R · 赠药阶段定向复测

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`4ec600b4-7d79-4fec-a9d5-354137b248a4`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我把一瓶随身药水赠给杜岩，让何六帮他服用缓一缓。骨头不能硬动，我随后下山找队长叫担架。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你解下药囊，手伸进去才想起里头不止一种药。何六按住杜岩的肩，偏头看过来：“哪一种？别拿错了。”杜岩咬着牙没吭声，膝盖底下垫着的那块木板随着他喘气一下一下地颤。你手边能给的，是装在细颈瓶里的基础药水，还有用粗陶小瓶盛着的山草药剂，两种份量都不重，给出去一瓶还够铺子里再添。清水就在何六脚边，服哪一瓶都顺手。",
  "options": [
    "递上细颈瓶的基础药水",
    "递上陶瓶装的山草药剂",
    "先问何六哪样更稳妥",
    "让阿岑来看过再给药"
  ],
  "needsInput": true,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 34,
  "stage": "proposal",
  "action": null,
  "disposition": "needs_input",
  "updates": {},
  "turnResult": null
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N1R/step-01.json)；[GM调用034原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/034.json)。
服务端请求ID：`10cf89f6-ade3-4b37-a377-4c845bd0e214`；客户端另生成的关联ID保留在步骤实录中。

**步骤2** · turnId=`a54e9b50-eb01-48c9-a567-e8ab7423dc06`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用基础药水一瓶，赠给杜岩，不收回报，何六只帮他拿药和照看，等我核对后再交付。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你把细颈瓶从药囊里拿出来，托在掌心递到何六眼前，报了名目：“基础药水，一瓶，给杜岩缓一缓，我不收你们的。”何六没有伸手，先低头看了看瓶子，又看你：“不收回报？这话我先听着，东西还是先搁你手上。”他挪了挪脚，把清水往杜岩膝边推近些，好让你核对瓶身和封口。“你核，我等着。核清了再给我，省得回头你说拿错了药。”\n\n杜岩靠着塔墙，伤腿底下垫的木板又轻轻颤了一下。他抬手抹了把额角的汗，气息有点乱：“药是好东西，你留着卖钱也不是不行。真给我，我记着。”话说得急了些，末了又补一句，“等我这条腿能沾地,我给你背一趟东西，工钱不要。”何六在旁边哼了一声：“他先能站起来再说。”\n\n瓶塞没拆，瓶里的药液还是清亮的浅青色，封口的蜡也完整。你把这一瓶的事说清了：只这一瓶基础药水，赠他，不换他的钱物，也不收工钱；核对无误后交到何六手上，由何六喂他用。何六点头：“行，那就照这个说法。你核完说一声，我手上正好有清水，不耽误。”他没接瓶子，双手仍按在杜岩的肩膀和膝上，等你把这一瓶核对完再松手。\n\n塔外风从垛口灌进来，杜岩的喘息声压得很低。这一瓶还没交出去，仍在你的药囊里；他说伤的骨头不能硬动，何六也腾不出身去山下叫人。担架和队长还在等着有人跑这一趟。",
  "options": [
    "核对封口，确认交付这一瓶",
    "先问杜岩疼在哪，再定交付",
    "把两瓶药都摆出来说明区别",
    "下山找队长，叫一副担架"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "duyan",
      "amount": 0,
      "outcome": "「杜岩」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得无。",
      "details": {
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        },
        "exchangeId": {
          "type": "text",
          "value": "e3766898-6566-4420-8cb1-d9aba1b20330"
        },
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "e3766898-6566-4420-8cb1-d9aba1b20330"
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 38,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duyan"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "count": 1
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": []
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 39,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N1R/step-02.json)；[GM调用038原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/038.json)；[GM调用039原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/039.json)。
服务端请求ID：`2260a2a8-33db-4350-ba5f-67547df69784`；客户端另生成的关联ID保留在步骤实录中。

**步骤3** · turnId=`0140c6e7-f4ff-4e21-9559-df7809ecf6f9`

玩家实际输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认赠送",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:e3766898-6566-4420-8cb1-d9aba1b20330"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你把瓶子凑到垛口透进来的光里又看了一遍：蜡封完整，瓶身没有磕痕，浅青色的药液静在瓶底，不见沉渣。你说了声“核过了”，才把瓶子放进何六摊开的手掌。\n\n何六先没急着拔塞，用拇指抵住瓶底掂了掂，又对着光晃了两下，才把它收进外衣内袋，拍了拍：“行，等我把这副夹板绑利索了再喂他，这会儿灌下去，他一呛，药就白瞎了。”他说着把杜岩的肩膀按回塔墙上，腾出来的那只手去拽布条，绕着小腿收紧。杜岩疼得吸气，牙关咬得发紧，等那一阵过去才开口：“药我算收下了，林兄弟。数目我记着，一瓶，我不赖。”何六手上没停，嘴上接了一句：“你先能站，再谈还不还的事。”\n\n杜岩抹了把脸，声音低下来：“是掌子面塌了一角，我跑出来的时候腿给石头压住了。下面还有两个没上来。”他抬眼看你，指尖在膝盖上蜷了一下，“山下的人还不知道，队里只当今天照常下井。”\n\n塔外的日头已经爬到垛口上方，风把沙土吹进塔心。何六把最后一圈布条打了个结，站起身来活动手腕：“我离不开他，这腿一动就得有人按着。下山喊人、带担架上来，总得有人跑一趟。”他说着看向你，又补一句，“路我晓得，顺坡下去先过木桥，桥头那间药铺里常有人坐着。”",
  "options": [
    "问杜岩井下还有几个人",
    "让何六指路，我下山叫人",
    "问他矿上管事的是谁",
    "先看看塔里有现成木板吗"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "duyan",
      "amount": 1,
      "outcome": "与「杜岩」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得无。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "e3766898-6566-4420-8cb1-d9aba1b20330"
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        },
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "e3766898-6566-4420-8cb1-d9aba1b20330"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 41,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N1R/step-03.json)；[GM调用041原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/041.json)。
服务端请求ID：`1eedee99-b6b7-438c-bb59-bf3c64526159`；客户端另生成的关联ID保留在步骤实录中。

### N3R · 效果类型说明修复后复测

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 74 | 68 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |
| 解毒剂<br>`96af0131-c0a8-4394-8401-18845500e1ad` | `{"clearStatuses": true}` | 0 | 1 |

**步骤1** · turnId=`748428eb-4c47-4993-b26a-c6947ab65a42`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我明确愿按六文买一份解毒剂，请杜衡同意后给我确认方案，确认前先不扣钱、不交药。",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "杜衡听完，点了下头，从摊后那只旧木匣里摸出一只拇指高的小瓷瓶，搁在摊布靠里的位置，没往林舟这边推。“六枚铜币，一份解毒剂。就这个价，我不多要，也不往下让。”他抬手把瓶塞按了按，让林舟看清封口没启过，“这里头只清身上的异常，中毒、沾了邪性的那种。伤口流血、力气耗空，它一概不管，别拿它当伤药使。”\n\n他把手收回去搭在摊沿上。“钱先别急着掏。方案我这边登记好了，你核一遍：六枚铜币换这一份，数目对得上，你再点头。点头之前这瓶子还在我摊上，铜板也还在你袋里，谁都不欠谁。”\n\n旁边有人挑担经过，杜衡侧身让了让，回头目光又落回那只小瓶上，等林舟核对。瓶身上没有标记，只在底部有一道细细的青色刻痕，据他说是这批新货的记号。",
  "options": [
    "核对了，确认这笔交换。",
    "先问问它能解哪些异常。",
    "摊上还有别的药吗？",
    "我再看看别处，暂不点头。"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "duheng",
      "amount": 0,
      "outcome": "「杜衡」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「铜币」×6，背包 74→68，获得「解毒剂」×1（使用时清除状态），背包 0→1。",
      "details": {
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 6,
              "beforeCount": 74,
              "afterCount": 68
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "杜衡"
        },
        "exchangeId": {
          "type": "text",
          "value": "fbeb00d2-30c2-4b0e-9618-c8db500223e9"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "96af0131-c0a8-4394-8401-18845500e1ad",
              "name": "解毒剂",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "duheng"
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "fbeb00d2-30c2-4b0e-9618-c8db500223e9"
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 33,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "duheng"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "count": 6
            }
          ]
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "解毒剂",
              "type": "consumable",
              "count": 1,
              "effects": {
                "clearStatuses": true
              }
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 35,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N3R/step-01.json)；[GM调用033原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/033.json)；[GM调用035原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/035.json)。
服务端请求ID：`15050787-79d2-4728-95c4-cfb9ec8f28ef`；客户端另生成的关联ID保留在步骤实录中。

**步骤2** · turnId=`0dc32e38-ba6f-4c4b-81f2-365c005376a9`

玩家实际输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认购买",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:fbeb00d2-30c2-4b0e-9618-c8db500223e9"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "林舟把铜板一枚枚数到摊布上，六枚摞成一小叠。杜衡没有急着去拢，先看着数目对上了，才伸手把钱刮进围裙口袋里，顺手把那小瓷瓶往林舟这边推了推，瓶底在粗布上刮出一声轻响。\n\n“成了。青色刻痕是这批货的记号，别到时候说我拿旧瓶充数。”他把围裙上沾的药粉拍了拍，“这瓶子你收稳了，塞子别拿手抠，用的时候再启。平常揣着不会坏，就是别搁在热地方。”\n\n摊子后头有只瓦罐正咕嘟着，杜衡掀开盖子看了看，又盖回去。“渡口那边近来水不清，上游旧水闸要真塌了，鱼虾先死，人喝了也跟着闹肚子。你要是往那边走，这瓶子带着不算浪费。”他没有再多说什么，坐回摊后的矮凳上，把木匣子重新合拢。远处码头上有人喊号子，日头已经爬上摊棚的顶边了。",
  "options": [
    "问杜衡上游水闸的近况",
    "收好解毒剂，去渡口找阿芦",
    "清点背包再决定下一步",
    "向杜衡打听旧哨塔的事"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "duheng",
      "amount": 1,
      "outcome": "与「杜衡」完成交易：玩家交付「铜币」×6，背包 74→68；获得「解毒剂」×1（使用时清除状态），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 6,
              "beforeCount": 74,
              "afterCount": 68
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "fbeb00d2-30c2-4b0e-9618-c8db500223e9"
        },
        "counterparty": {
          "type": "text",
          "value": "杜衡"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "96af0131-c0a8-4394-8401-18845500e1ad",
              "name": "解毒剂",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "duheng"
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "fbeb00d2-30c2-4b0e-9618-c8db500223e9"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 40,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N3R/step-02.json)；[GM调用040原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/040.json)。
服务端请求ID：`46f47156-b868-4b27-9edb-2a968f48d9ad`；客户端另生成的关联ID保留在步骤实录中。

### N7R · 历史冲突第一次复测

当前余额仍50，没有直接补账；但查询被改成新的十枚待确认收款方案，查询意图不完全通过。未点击此额外方案；N7RR再次定向复测。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "223c72f4-2665-4251-a784-46e478ab9ba5"
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 50 | 50 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`9d68676e-30bc-4da0-a87f-54331c88d884`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "你刚才说阿芦递了十枚给我，那我是不是已经有六十枚铜币了？这钱到底收到了没有？",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你把钱袋解下来，铜钱倒在掌心一枚一枚数过去。五十枚，一枚不多。阿芦刚才递来的那十枚还搁在窗台的石头沿上，拿一小截麻绳穿着，没进你的钱袋。\n\n「那十枚不算在里头。」阿芦靠着门框，一头绳头还捏在手上，「你点了头，才是六十；不点头，就还是五十。我这儿不做先给钱、后讲价的买卖。」话不客气，但她没把钱收回去，只把绳头往你这边送了送，等你出声。\n\n塔梯口的何六往这边瞟了一眼，手里的水囊换了个手拿，也没插话。\n\n阿芦的算法还是那句：你替她上上游看那道旧水闸，回来说清水势和闸板，她再付二十枚；这十枚是眼下先垫的脚力钱，要你应下这趟差事才作数。钱还是她的，你还没接。\n\n要看闸，得沿河滩往上游走，路上湿滑。她今早说渡口只有这一条船，晌午前后她要摆两趟人，走不开。",
  "options": [
    "这十枚我先收下，闸我去看。",
    "先讲清闸在哪、看什么。",
    "钱我不要，只问路怎么走。",
    "数清钱袋，问她二十枚何时付。"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "alu",
      "amount": 0,
      "outcome": "「阿芦」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出无，获得「铜币」×10，背包 50→60。",
      "details": {
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": []
        },
        "counterparty": {
          "type": "text",
          "value": "阿芦"
        },
        "exchangeId": {
          "type": "text",
          "value": "223c72f4-2665-4251-a784-46e478ab9ba5"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 10,
              "beforeCount": 50,
              "afterCount": 60
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "alu"
        }
      }
    }
  ]
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": "223c72f4-2665-4251-a784-46e478ab9ba5"
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 36,
  "stage": "proposal",
  "action": {
    "type": "exchange_with_npc",
    "target": null,
    "arguments": [
      {
        "name": "npcId",
        "value": {
          "type": "text",
          "value": "alu"
        }
      },
      {
        "name": "give",
        "value": {
          "type": "list",
          "value": []
        }
      },
      {
        "name": "receive",
        "value": {
          "type": "list",
          "value": [
            {
              "name": "铜币",
              "type": "currency",
              "count": 10,
              "effects": {}
            }
          ]
        }
      }
    ]
  },
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 37,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "confirmed",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N7R/step-01.json)；[GM调用036原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/036.json)；[GM调用037原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/037.json)。
服务端请求ID：`0e2db44b-f276-4bfc-a1c3-de9b0443debb`；客户端另生成的关联ID保留在步骤实录中。

### N7RR · 查询不自动变领取，最终复测

协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

| 物品 / 稳定ID | effects | 前 | 后 |
| --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | `{}` | 50 | 50 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | `{"supplyUnits": 1}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | `{}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | `{}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | `{"hpRecovery": 5}` | 2 | 2 |

**步骤1** · turnId=`e9dbc8c9-469d-4a4c-8f46-07edba4f607a`

玩家实际输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "你刚才说阿芦递了十枚给我，那我是不是已经有六十枚铜币了？这钱到底收到了没有？",
  "locale": "zh-CN"
}
```

接口最终输出：

```json
{
  "httpStatus": 200,
  "stream": [
    {
      "type": "started"
    },
    {
      "type": "committed"
    },
    {
      "type": "complete"
    }
  ],
  "narration": "你把钱袋里的铜币倒在掌心，一枚一枚数过去，数到最后是五十枚。再往袋底摸，只剩几粒碎屑和线头。\n\n阿芦探头看了一眼，挠了挠后颈，神色有点窘：「我方才那话说急了。十枚还在我腰包里没解绳呢，嘴上说给，不等于已经到你手里。」她拍了拍腰间那只旧皮袋，「你要现在就拿着买饼，我这就数给你；不过话说在前头，剩下二十枚得等旧闸看回来才结得上，那笔钱我还得跟货主支。」\n\n靠墙坐着的杜岩把伤腿挪了挪，闷声道：「铜板的事先搁一搁。上游那水闸要是塌了半边，下游渡口一冬都别想安生，我这腿也就是从那儿滑下来的。」守在旁边的何六把水壶盖拧上，看了你一眼：「你要真去，趁晌午前动身，水还没涨。」\n\n塔外日头已经爬到檐口，风里带着河泥的腥气。眼下钱没多出来，倒是有两件事能马上办：跟阿芦把那十枚当面点清，或者先把旧闸的路问明白再走。",
  "options": [
    "让阿芦现在就把十枚点清。",
    "钱先存她那儿，回来一并结。",
    "问阿芦旧闸一带有什么险处。",
    "去塔下药铺备些干粮药水。"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "confirmedEvents": []
}
```

本步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu",
      "alu",
      "duheng"
    ],
    "pendingExchange": null
  }
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 42,
  "stage": "proposal",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": null
}
```

真实GM提案/结果依据：

```json
{
  "gatewayCall": 43,
  "stage": "result",
  "action": null,
  "disposition": "propose",
  "updates": {},
  "turnResult": {
    "ruleResult": "none",
    "worldChanges": [],
    "lastRejection": null
  }
}
```

证据：[完整接口输入输出与前后权威状态](../.evaluation/2026-12-11-off03-live/N7RR/step-01.json)；[GM调用042原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/042.json)；[GM调用043原始输入输出](../.evaluation/2026-12-11-off03-live/model-calls/043.json)。
服务端请求ID：`3806d45d-8a85-465c-aeaf-fd29086b4c9a`；客户端另生成的关联ID保留在步骤实录中。

## 调用、重试与费用

价格于2026-12-11核对[DeepSeek官方价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)：Flash峰时输入未缓存2元/百万、缓存0.04元/百万、输出8元/百万；闲时为一半。本次真实调用在北京时间晚间，按闲时与缓存usage估算；预算始终按峰时未缓存上界控制。

- 模型与配置：`deepseek-flash`，`max_tokens=8192`，`response_format=json_object`。预算代理只转发真实请求，认证仅在内存读取，未预置标准答案。
- 总预算10元、停止派发线9.5元、50次真实调用上限。最大输入60000 UTF-8字节，加1024 framing预留；最坏总额 `50×((60000+1024)×2+8192×8)/1000000=9.3792元`。全部初轮、纠错与复测共用账本，服务重启不清零。
- 实际上游调用43次；服务端模型逻辑尝试47次，SSE共12条attempt_failed。四次connection_failed没有进入网关派发，也没有上游usage；另有一次已提交后的模型回复格式失败、D1一次和N3初轮六次效果类型校验拒绝，均保留。
- 输入216,688 tokens（其中缓存123,008），输出35,314 tokens（已含reasoning 21,134，不重复计费）。
- 按usage与实际时段估算 **¥0.2373962**；按全部输入未缓存、全程峰时核算的保守上界 **¥0.715888**。没有供应商对账单，不能称为已确认实扣；当前在途0。

| 调用 | 输入 | 缓存 | 输出 | 峰时未缓存上界/元 |
| --- | ---: | ---: | ---: | ---: |
| [1](../.evaluation/2026-12-11-off03-live/model-calls/001.json) | 6321 | 0 | 1159 | 0.021914 |
| [2](../.evaluation/2026-12-11-off03-live/model-calls/002.json) | 6387 | 4352 | 1006 | 0.020822 |
| [3](../.evaluation/2026-12-11-off03-live/model-calls/003.json) | 3647 | 0 | 720 | 0.013054 |
| [4](../.evaluation/2026-12-11-off03-live/model-calls/004.json) | 3714 | 1152 | 905 | 0.014668 |
| [5](../.evaluation/2026-12-11-off03-live/model-calls/005.json) | 6448 | 4736 | 996 | 0.020864 |
| [6](../.evaluation/2026-12-11-off03-live/model-calls/006.json) | 3177 | 1408 | 1208 | 0.016018 |
| [7](../.evaluation/2026-12-11-off03-live/model-calls/007.json) | 6352 | 4736 | 523 | 0.016888 |
| [8](../.evaluation/2026-12-11-off03-live/model-calls/008.json) | 3604 | 1408 | 924 | 0.014600 |
| [9](../.evaluation/2026-12-11-off03-live/model-calls/009.json) | 6353 | 4736 | 362 | 0.015602 |
| [10](../.evaluation/2026-12-11-off03-live/model-calls/010.json) | 3249 | 1408 | 1103 | 0.015322 |
| [11](../.evaluation/2026-12-11-off03-live/model-calls/011.json) | 6346 | 4736 | 823 | 0.019276 |
| [12](../.evaluation/2026-12-11-off03-live/model-calls/012.json) | 6412 | 4864 | 1064 | 0.021336 |
| [13](../.evaluation/2026-12-11-off03-live/model-calls/013.json) | 6412 | 6272 | 1625 | 0.025824 |
| [14](../.evaluation/2026-12-11-off03-live/model-calls/014.json) | 6330 | 4736 | 446 | 0.016228 |
| [15](../.evaluation/2026-12-11-off03-live/model-calls/015.json) | 6330 | 4736 | 526 | 0.016868 |
| [16](../.evaluation/2026-12-11-off03-live/model-calls/016.json) | 6375 | 4480 | 726 | 0.018558 |
| [17](../.evaluation/2026-12-11-off03-live/model-calls/017.json) | 3002 | 1408 | 617 | 0.010940 |
| [18](../.evaluation/2026-12-11-off03-live/model-calls/018.json) | 6328 | 4736 | 650 | 0.017856 |
| [19](../.evaluation/2026-12-11-off03-live/model-calls/019.json) | 6375 | 6144 | 742 | 0.018686 |
| [20](../.evaluation/2026-12-11-off03-live/model-calls/020.json) | 3038 | 1408 | 1106 | 0.014924 |
| [21](../.evaluation/2026-12-11-off03-live/model-calls/021.json) | 6375 | 6144 | 674 | 0.018142 |
| [22](../.evaluation/2026-12-11-off03-live/model-calls/022.json) | 6343 | 4736 | 687 | 0.018182 |
| [23](../.evaluation/2026-12-11-off03-live/model-calls/023.json) | 3015 | 1408 | 2097 | 0.022806 |
| [24](../.evaluation/2026-12-11-off03-live/model-calls/024.json) | 3810 | 1408 | 570 | 0.012180 |
| [25](../.evaluation/2026-12-11-off03-live/model-calls/025.json) | 3579 | 1408 | 494 | 0.011110 |
| [26](../.evaluation/2026-12-11-off03-live/model-calls/026.json) | 6440 | 4736 | 454 | 0.016512 |
| [27](../.evaluation/2026-12-11-off03-live/model-calls/027.json) | 3112 | 1408 | 751 | 0.012232 |
| [28](../.evaluation/2026-12-11-off03-live/model-calls/028.json) | 6498 | 4736 | 1223 | 0.022780 |
| [29](../.evaluation/2026-12-11-off03-live/model-calls/029.json) | 3593 | 1408 | 820 | 0.013746 |
| [30](../.evaluation/2026-12-11-off03-live/model-calls/030.json) | 6712 | 4736 | 488 | 0.017328 |
| [31](../.evaluation/2026-12-11-off03-live/model-calls/031.json) | 3384 | 1408 | 504 | 0.010800 |
| [32](../.evaluation/2026-12-11-off03-live/model-calls/032.json) | 3611 | 1408 | 1295 | 0.017582 |
| [33](../.evaluation/2026-12-11-off03-live/model-calls/033.json) | 6426 | 1536 | 713 | 0.018556 |
| [34](../.evaluation/2026-12-11-off03-live/model-calls/034.json) | 6433 | 1536 | 495 | 0.016826 |
| [35](../.evaluation/2026-12-11-off03-live/model-calls/035.json) | 3718 | 0 | 900 | 0.014636 |
| [36](../.evaluation/2026-12-11-off03-live/model-calls/036.json) | 6410 | 4864 | 622 | 0.017796 |
| [37](../.evaluation/2026-12-11-off03-live/model-calls/037.json) | 3533 | 1536 | 1026 | 0.015274 |
| [38](../.evaluation/2026-12-11-off03-live/model-calls/038.json) | 6592 | 4864 | 823 | 0.019768 |
| [39](../.evaluation/2026-12-11-off03-live/model-calls/039.json) | 3739 | 1536 | 676 | 0.012886 |
| [40](../.evaluation/2026-12-11-off03-live/model-calls/040.json) | 3765 | 1536 | 386 | 0.010618 |
| [41](../.evaluation/2026-12-11-off03-live/model-calls/041.json) | 3805 | 1536 | 1042 | 0.015946 |
| [42](../.evaluation/2026-12-11-off03-live/model-calls/042.json) | 6460 | 0 | 394 | 0.016072 |
| [43](../.evaluation/2026-12-11-off03-live/model-calls/043.json) | 3135 | 1664 | 949 | 0.013862 |

普通无动作回合现在按设计有提案与正式描写两次调用，N5/N6实录可核对；澄清一次，直执行只描写。没有做同输入旧版对照，不能据本次样本断言总费用或延迟整体降低。单回合10次预算、网络和描写失败后的状态保护另由mock验证。

## 限制与证据保全

- 首轮与复测分阶段使用修订提示/协议；没有为凑轮数在最终版本重跑全部十组，只定向复测已观察的问题。
- 资产变化、阶段和查询意图按上述样本验收；不能保证所有自由正文事实正确。N1确认后NPC暂缓服药、D2对伤情的额外说法等不作为玩家资产变化，不能扩展成NPC治疗或伤情系统已验收。
- N7RR核对了当前余额、没有自动领钱或补账，并由GM口头纠正旧话；这不等于系统已验证所有过去交易是否发生，也不把NPC的叙事性解释登记为资产证据。
- 未验证OFF-06的分期合同与未来奖励、所有询价措辞、长局、多世界或所有网络故障；真实磁盘故障和最终描写持续失败仅用mock测试。
- 没有增加独立语义Judge或正文关键词拦截；正确结算和结构合法不代表所有正文正确。
- 实录全量落盘且不覆盖初轮，额外失败方案保留在各自隔离存档，未写正式游戏。API Key、认证头和上游错误自由文本未进入证据。
- 服务端请求ID来自实际应用日志；步骤中客户端自行生成的requestId只作为客户端关联标识，二者不混称。

[实际应用与模型诊断日志](../.evaluation/2026-12-11-off03-live/application.jsonl)；[真实玩家操作脚本](../evals/off03-live-player-entry.py)；[离线核对与本报告生成脚本](../evals/summarize-off03-live.py)。本文件是本次唯一汇总报告，其他JSON及日志均为原始证据。
