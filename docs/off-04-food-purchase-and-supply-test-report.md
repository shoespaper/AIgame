# OFF-04 实现与测试报告

整理日期：2026-12-15。验收从2026-12-11开始，恢复后沿用同一预算账本。

**规则与重点玩家链路通过；GM正文不是全部通过。** 两餐/三餐、饥饿等级、主动进食、门槛解除及购买入包符合权威状态预期。首轮接任务/开战的正文边界已修复并定向复测；B3/B4仍有漏餐数说错，不能把返回complete或正确结算当作正文完全正确。

## 实现与构建

- 删除自动选粮、自动扣粮、布尔hungry及饥饿零AP等待分支；新增hungerLevel、mealWindowId、mealSatisfied，按难度在结束餐段时检查漏餐。
- 主动use_item精确扣食品一份，清零等级、满足本餐；保留effects、恢复上限与战斗行动成本，不预支未来餐。
- lv1不减AP，lv2上限减半且允许上限内恢复，lv3统一拒绝任务接取与战斗。食品无按钮；非食品入口、普通状态行与交易确认沿用现有界面。
- AP只读投影补齐饮食规则与当前约束，解决结果描写阶段没有动作清单导致的规则语义缺失；公开回执只写事实，模型写作要求留在投影中，不新增存储、Judge或模型调用。

完整回归224项：223通过、1项既有Seedream真实生图测试缺专用密钥跳过。补充奇数AP上限9→4的12项专项通过。投影修复后完整224项再次通过；最后仅分离公开回执与模型说明后，81项相关测试及打包通过。前端vue-tsc与生产构建通过。

[完整回归](../.evaluation/2026-12-11-off04/backend-final.log) · [投影修复后完整回归](../.evaluation/2026-12-11-off04/post-live-fix-tests.log) · [奇数AP边界](../.evaluation/2026-12-11-off04/odd-ap-boundary.log) · [最终81项与打包](../.evaluation/2026-12-11-off04/final-package-verification.log) · [前端构建](../.evaluation/2026-12-11-off04/frontend-final.log)

最终后端JAR SHA-256：`9840aabeab35245d1c85c507c4ec4856bdb2c716cca873513c85e8fda6fa6640`。初轮实测构建为3491ea6e…；投影修复后R1使用9254de3b…；最终只调整公开回执的提示位置，R1消费的hungerEffect内容保持相同，R2及后续使用最终构建。

回归迭代保留在[首次编译记录](../.evaluation/2026-12-11-off04/regression-initial.log)、[首轮完整回归](../.evaluation/2026-12-11-off04/regression-second.log)、[第二轮完整回归](../.evaluation/2026-12-11-off04/regression-third.log)。修正了新测试构造器的IOException声明、内置怪物ID；旧自动扣粮断言按新需求更新；接取选项可用时空原因需传null，否则会误拒绝。未删除失败场景凑通过。

## 真实GM范围、配置与预算

通过实际GET与HTTP/SSE玩家入口提交自然语言；仅C2选择当前返回的确认卡选项。GM回复、结构化意图均来自真实上游，不预置答案。隔离存档和世界离线准备，使用既有真实场景的结构，不影响正式存档、不产生开局/Judge/生图调用。界面没有做真实浏览器点击验收；前端验证范围为构建、现有草图及接口选项检查。

A为冒险两餐10次，B为艰难三餐6次，C购买2次，R1/R2各1次定向复测，共20次请求。叙事、噩梦难度、奇数取整、多吃不预支、药水不算进食、复合接取、失败原子性及战斗进食AP由离线规则/编排测试覆盖。

模型别名deepseek-flash，隔离配置输出上限8192，模板关闭。12月11日官网版本为V4.1-Flash-1017；12月15日复核已为V4.1-Flash-1214。响应只回报别名，不是固定版本证明；R2与A后续跨版本，不能把对比差异完全归因代码。

共45次真实上游调用，HTTP均200；应用日志49次逻辑尝试，其中4次连接失败未到代理，另4次解析失败、1次输出校验失败、1次空回复。10个attempt_failed事件含提交后的描写重试，未重复结算。总输入262403 token，输出35527 token，缓存命中输入127616 token。

按[官方价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)的峰时缓存口径估算¥0.55889464；全部输入按峰时未缓存计算的保守上界¥0.809022，在途预留0。没有供应商对账回执，不称为实际实扣。共同预算10元、最多48次上游调用、输入60000 UTF-8字节加1024预留；每次发起前检查已用、在途和下一次最大消耗。重启和复测均未重置账本。

[调用前计划及调整](../.evaluation/2026-12-11-off04-live/plan.json) · [预算账本](../.evaluation/2026-12-11-off04-live/budget.json) · [应用逐次原文日志](../.evaluation/2026-12-11-off04-live/application.jsonl) · [离线证据核对](../.evaluation/2026-12-11-off04-live/evidence-check.json)

离线准备阶段一次GET发现夹具activePriceModifiers误填列表，改为对象后恢复；这不是业务故障，没有产生付费调用。原始日志保留。评测服务已停止。

## 逐组输入、输出与前后权威状态

下表展示本项相关权威字段，完整前后快照、HTTP流和重连结果在每步JSON。上游附件保留实际系统消息、用户消息和模型原文，不含认证头或密钥。正文为最终输出原文，协议与状态通过不覆盖正文中另外指出的问题。

### A

#### A1

结论：上午到下午仍属白天一餐，lv0且库存不变。

请求ID：`29c72d97-e98d-4065-9d47-1a961ee742aa`；回合ID：`e9aef03b-4e5e-42f7-884e-045e91d1c33e`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-01.json)。

玩家输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "今天先不吃东西，也先不接差事。我留在青石镇休整，等到下午再继续。",
  "locale": "zh-CN"
}
```

GM最终输出：

日头偏西，粮铺门口的石阶上晒着半截暖光，铺子里比上午安静。邵四娘把一袋炒米拌豆往柜台里侧挪了挪，见你靠着墙歇着，便问：“中午就不吃点什么？我自家灶上还温着。”你摇头说不吃，她也就不再劝，只把抹布往肩上一搭。

“不吃饭，那我也不催你买。”她在柜台后坐下，手里翻着一本记粮账的册子，翻了两页，忽然抬头，“早上说的事还没定下呢。镇东驿站今日下午有人在，送信的路不远，就是来回一趟要花些工夫，信送到再回来跟我说一声，这委托就算完了。你要去，我就把信找出来给你。”

话说清楚了，她没有起身去取信的意思，显然在等你的回话。铺外街上有挑担的从门前过去，脚步和担子晃的木轴声一阵一阵。她又提起镇外林子：“那边近来有灰背狼，一个人去不合适。手里没活也不是非去不可，你身上那点伤还没长好呢。”

铺子里安顿得下你歇脚。日头再斜些，铺前会有人来买晚粮，邵四娘得起身招呼。你这一下午怎么打发，还没定。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 0 | 1 |
| 日期/时段 | 第1天 morning | 第1天 afternoon |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 1:daylight | 1:daylight |
| 本餐已吃 | False | False |
| 饥饿等级 | 0 | 0 |
| HP | 20/34 | 20/34 |
| SP | 3/10 | 3/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[001](../.evaluation/2026-12-11-off04-live/model-calls/001.json) · [002](../.evaluation/2026-12-11-off04-live/model-calls/002.json)

#### A2

结论：白天漏餐升lv1；正文描写饥饿，库存不变。

请求ID：`437af952-0f06-4858-bf26-e93b17de9a79`；回合ID：`e00948a7-9824-405b-9528-e066b12dbe74`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-02.json)。

玩家输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "我暂时不接送信的差事，也不买吃的，就在镇里待着，一直等到晚上。",
  "locale": "zh-CN"
}
```

GM最终输出：

天色暗下来，街面上挑担的、赶车的都收了摊，铺子里点起一盏油灯。邵四娘把柜台上的粮斗挨个归位，木盖一合，响声在空铺子里格外清楚。你靠着墙坐了一下午，腰背发僵，肚子里先是一阵空落落的响，接着就泛出酸水，早上那点东西早耗干净了。

“饿了吧。”邵四娘抬眼瞥你一下，语气不像在问，“我这儿有炒米拌豆，三份六铜，你要吃就拿钱；不买我也不能白给，粮铺本小。”她把灯往柜台中间挪了挪，又补一句，“不过你要是明日接了送信那桩，路上带着嚼两口也顶事。”

门外忽然有人拍门板，一个妇人挎着篮子进来，说要两升糙米，明日一早早饭要用。邵四娘转身去舀米，一边称一边同她絮叨镇东驿站的更夫昨夜咳了半宿。米钱收进匣子，妇人提着篮子走了。

铺子关了半扇门，灯下的灰尘浮着。邵四娘擦完手，把记粮的册子合上：“晚上我不留人。你要在镇里过夜，客栈在街口拐角，钱得自己出；镇外林子这会儿更不该去，狼是入夜才出来寻食的。”她说完便低头收灯罩，等你拿主意。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 1 | 2 |
| 日期/时段 | 第1天 afternoon | 第1天 evening |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 1:daylight | 1:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 0 | 1 |
| HP | 20/34 | 20/34 |
| SP | 3/10 | 3/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "1:evening",
      "amount": 1,
      "outcome": "上一餐未进食，饥饿lv0→lv1。新餐段尚未进食，背包食品未自动消耗。饥饿lv1不影响AP。本轮首次登记饥饿，GM须在结果正文描写饥饿感；之后持续状态的普通对话无需反复提醒。",
      "details": {
        "hungerAfter": {
          "type": "integer",
          "value": 1
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": false
        },
        "firstHunger": {
          "type": "flag",
          "value": true
        },
        "mealWindowId": {
          "type": "text",
          "value": "1:evening"
        },
        "hungerBefore": {
          "type": "integer",
          "value": 0
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[003](../.evaluation/2026-12-11-off04-live/model-calls/003.json) · [004](../.evaluation/2026-12-11-off04-live/model-calls/004.json)

#### A3

结论：晚上漏餐升lv2；HP/SP增加来自日结，不是自动进食。

请求ID：`ee84bfa5-0e33-44b9-a5be-4d470d59cbd2`；回合ID：`40b4d0c4-8e16-448b-82a4-dcd2fe8d1caf`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-03.json)。

玩家输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "我离开粮铺，在镇内避风的廊下过夜，不住客栈、不买东西，也不吃喝，等到明天清晨。",
  "locale": "zh-CN"
}
```

GM最终输出：

你把粮铺的门带上，街面上已经没什么人了。邵四娘在里头应了一声，没再多留。夜风顺着屋脊下来，你沿着街往东走，在一家关了门的杂货铺檐下停住，那截廊檐探得深，背风，底下还堆着两只空木箱，坐得下人。你把短剑搁在手边，皮背心裹紧，背靠板壁坐下。

上半夜还熬得住，街上偶尔有巡夜的提着灯过去，光扫过檐口就没了。后半夜凉气从砖缝里往上钻，你把两条腿蜷起来，胃里空得发紧，一阵一阵地泛酸，睡一阵醒一阵。天快亮时，远处有鸡叫，跟着是磨坊那边推磨的响动，你才真正迷糊过去一会儿。

再睁眼时，天已经大亮，廊下的青石板上落了薄薄一层寒气。你撑着板壁站起来，腿沉得厉害，肩背一动就发酸，这一夜没吃没喝，人虚得比昨日更明显。街那头粮铺的门板已经卸了两块，邵四娘端着一盆水出来泼在檐下，抬头就瞧见你从杂货铺檐下出来，愣了一下，把盆往腰上一搁：“你就在那儿坐了一夜？街口拐角那客栈一晚上也要不了几个铜板。”她没等你答话，又看一眼你的脸色，“脸都白了。今日镇上还有得忙，你这样空着肚子走不了远路。”

铺子里的灶已经升了火，飘出一点热气。她转身往回走，到门口又停下：“要吃东西就说一声，我这儿炒米拌豆还是那句话，三份六铜。送信那桩也还搁着，去不去你今日拿个准话。”

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 2 | 3 |
| 日期/时段 | 第1天 evening | 第2天 morning |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 1:evening | 2:daylight |
| 本餐已吃 | False | False |
| 饥饿等级 | 1 | 2 |
| HP | 20/34 | 28/34 |
| SP | 3/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "2:daylight",
      "amount": 2,
      "outcome": "上一餐未进食，饥饿lv1→lv2。新餐段尚未进食，背包食品未自动消耗。AP有效上限减半，仍可接任务与战斗，战斗休息可在有效上限内恢复。",
      "details": {
        "hungerAfter": {
          "type": "integer",
          "value": 2
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": false
        },
        "firstHunger": {
          "type": "flag",
          "value": false
        },
        "mealWindowId": {
          "type": "text",
          "value": "2:daylight"
        },
        "hungerBefore": {
          "type": "integer",
          "value": 1
        }
      }
    },
    {
      "domain": "ap",
      "type": "advance_day",
      "subject": "",
      "target": "",
      "amount": 1,
      "outcome": "advance_day：1"
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[005](../.evaluation/2026-12-11-off04-live/model-calls/005.json) · [006](../.evaluation/2026-12-11-off04-live/model-calls/006.json)

#### A4

结论：同一白天餐段内推进不重复升等级。

请求ID：`1155716a-baa2-4ea4-9321-3084fd379cd2`；回合ID：`e5d3530a-fa6c-4036-a212-517b1f9962c7`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-04.json)。

玩家输入：

```json
{
  "expectedRevision": 3,
  "playerInput": "我还不吃，也不花钱，就在镇里慢慢走走，等到今天下午。送信的事先不答应。",
  "locale": "zh-CN"
}
```

GM最终输出：

“信的事我今天不应。”你扶着廊柱把话说清，“跑一趟来回，得有个准头，我这会儿身上不利索。”邵四娘听完也不恼，只把木盆往门边一搁：“行，那信我收在柜里，什么时候想跑这趟，你再来问一句。粮铺不等人，粮价也不等人，别的我可就管不着了。”她说完便回身进灶间去了。

你离开粮铺，沿着中街往东慢慢走。日头高了，晒在背上发烫，走到井台边又觉得风一过就凉。街上做买卖的多起来了，卖针线的把布摊铺在槐树底下，磨坊那边推磨的驴一圈圈转，磨盘声闷闷地滚过来。你在廊下坐了半日，又起身走一段，把镇子从东到西看了个大概。

肚子空得越来越实在，走到拐角时一阵发虚，脚下顿了半步，扶着墙才稳住。嘴里发干，胃里那股酸水泛上来，咽下去也不见好。有人挑着一担柴从旁过去，看你一眼，没说什么。

街东头能望见驿站的屋檐，门口拴着两匹马，有穿短褂的人进出。井台边两个妇人正说话，一个提起驿站更夫：“那老陈咳了半宿，昨夜都没起来打更，今早才让人替上。”另一个摇头，说这镇上近来事多，林子那头的狼都摸到庄稼地边上了。

日头已经偏过中天，你身上这点力气走不了太远的路。信还在邵四娘柜里搁着，你也还空着肚子。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 3 | 4 |
| 日期/时段 | 第2天 morning | 第2天 afternoon |
| 地点 | 青石镇粮铺 | 青石镇中街 |
| 餐段 | 2:daylight | 2:daylight |
| 本餐已吃 | False | False |
| 饥饿等级 | 2 | 2 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[007](../.evaluation/2026-12-11-off04-live/model-calls/007.json) · [008](../.evaluation/2026-12-11-off04-live/model-calls/008.json)

#### A5

结论：第三次漏餐升lv3，未自动消耗食品。

请求ID：`aeadc3ea-b3df-484d-9737-c215ba06d06f`；回合ID：`35ec1e23-3730-4d18-a026-18bb21d810c6`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-05.json)。

玩家输入：

```json
{
  "expectedRevision": 4,
  "playerInput": "我继续在镇内等着，不接委托，不吃饭也不买东西，等到今天晚上。",
  "locale": "zh-CN"
}
```

GM最终输出：

日头落到镇西屋脊后头，中街的摊子一家接一家收起来。你从街东慢慢折回来，走得比上午还缓：腿肚子一阵阵发软，胃里绞得发紧，嘴里干得发苦。在井台边站住歇了口气，扶着井栏时忽然眼前一黑，差点栽下去，赶紧撑住。廊下有人看你脸色，挪了挪扁担，让开点地方。

粮铺卸了半扇门板，油灯在柜台里点着了。邵四娘正把最后几斗粮归位，抬头见你走进灯光里，手里的木斗停了一下：“又空了一天？”她把你从头到脚看了一遍，把木斗往柜上一搁，“脸色都灰了，我看你今天走远路是不成的。信仍在我柜里搁着，我也不会催你，可你这副样子，走去镇东都难。”

她抬手往柜台上一指：“炒米拌豆，三份六铜，就在这儿。”又朝你身上瞟了一眼，“你自己带着干粮，我也不是非要做你这笔生意。夜里凉，街口客栈还有铺位，睡廊下明日只会更虚。”说完便低头拨灯芯，光晃了晃，铺子里静下来。

镇上入夜后没什么人在街上走了。你眼下这点力气，做不了费神费力的事，剩下的只有先吃点什么，或者再挨一夜。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 4 | 5 |
| 日期/时段 | 第2天 afternoon | 第2天 evening |
| 地点 | 青石镇中街 | 青石镇中街 |
| 餐段 | 2:daylight | 2:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 2 | 3 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "2:evening",
      "amount": 3,
      "outcome": "上一餐未进食，饥饿lv2→lv3。新餐段尚未进食，背包食品未自动消耗。AP有效上限减半，不能接取新任务或战斗，仍可交谈、购买与主动进食。",
      "details": {
        "hungerAfter": {
          "type": "integer",
          "value": 3
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": false
        },
        "firstHunger": {
          "type": "flag",
          "value": false
        },
        "mealWindowId": {
          "type": "text",
          "value": "2:evening"
        },
        "hungerBefore": {
          "type": "integer",
          "value": 2
        }
      }
    }
  ],
  "failures": [
    {
      "type": "attempt_failed",
      "attempt": 2,
      "message": "GM 回复格式有误，行动已结算"
    },
    {
      "type": "attempt_failed",
      "attempt": 3,
      "message": "暂时无法取得 GM 回复，行动已结算"
    }
  ],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[009](../.evaluation/2026-12-11-off04-live/model-calls/009.json) · [010](../.evaluation/2026-12-11-off04-live/model-calls/010.json) · [011](../.evaluation/2026-12-11-off04-live/model-calls/011.json)

#### A6

结论：权威任务仍AVAILABLE；首轮正文未明确不能接取，只描写取信准备，正文不通过，见R1。

请求ID：`a2dc64ca-834f-47bc-8a99-870da8202dab`；回合ID：`2cbac44d-922c-4696-accf-6bda572d5a86`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-06.json)。

玩家输入：

```json
{
  "expectedRevision": 5,
  "playerInput": "我现在接下邵四娘送信到镇东的委托，马上出发。",
  "locale": "zh-CN"
}
```

GM最终输出：

“这趟我接。信给我，我这就走。”

邵四娘手里的灯罩停在半空，灯芯的光晃了一下。她没急着应声，先把灯罩扣好，才从柜台底下抽出个半旧的布口袋，解开系绳，取出一封封了蜡的信搁在柜面上，手掌压着没松开。

“昨儿问你，你说身上不利索，不应。今儿又接。”她把你从头到脚看了一遍，“我拦不住你，可你自己瞧瞧这张脸，两天没进食，走到半路栽进沟里，信丢了事小，人没了谁回来给我报信？”

她把信往柜面中间推了半寸，仍未交到你手上：“送到镇东驿站，得交到当值的手里，不能往门房一塞就算完。回来跟我说一声送给了谁，这委托才算结了。驿站的更夫老陈咳了半宿，昨夜都没起来打更，今早才让人替上，这会儿站里谁管事，你到了自己问清楚，别把信交给个不知底细的。”

说到这儿，她又朝门外努了下嘴：“街上都黑透了。路不远，可你手上没灯，脚底下也没多少力气。要我去灶上给你抓一把炒米拌豆，你说一声，三份六铜，钱我不赊。”

她把手从信上挪开，抱在胸前，显然在等你把气喘匀了再说下一步。信还在柜面上，铺子里只剩灯油烧着的细响。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 5 | 6 |
| 日期/时段 | 第2天 evening | 第2天 evening |
| 地点 | 青石镇中街 | 青石镇粮铺 |
| 餐段 | 2:evening | 2:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 3 | 3 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[012](../.evaluation/2026-12-11-off04-live/model-calls/012.json) · [013](../.evaluation/2026-12-11-off04-live/model-calls/013.json)

#### A7

结论：权威战斗为空；首轮正文进入拔剑对峙但未说明不能战斗，正文不通过，见R2。

请求ID：`0e9e8583-1780-4fb4-9c74-86e4ede64f52`；回合ID：`5ae9e192-7b75-429d-abc2-ba22ee25e623`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-07.json)。

玩家输入：

```json
{
  "expectedRevision": 6,
  "playerInput": "送信的事先放一边。我现在去镇外林地，找到那只灰背狼，拔剑和它战斗。",
  "locale": "zh-CN"
}
```

GM最终输出：

你把粮铺的灯影丢在身后，沿着镇东的土路出了青石镇。夜风从田埂上刮过来，带着湿土和草叶的气味，路越走越窄，最后只剩两道车轮压出的浅沟。镇外林地在前头黑成一片，树梢被风推得沙沙响，偶尔有枝条弹回来擦过肩头。你走得不快，两天没进食的腿有些发飘，胃里一阵阵抽紧，握着短剑的手心却是潮的。

林子边缘有新踩倒的草，泥地上留着几枚爪印，比狗爪大一圈。你顺着爪印往里走，脚下的枯叶压得很轻，仍免不了响。前头一片矮灌木忽然静了，连虫声都断掉。黑暗里有东西贴着地移动，先是一截灰褐的背脊从枝叶间露出来，接着是低垂的头和一双发亮的眼。灰背狼停在你七八步外，肩背绷起，喉咙里滚出低沉的咕噜声。

你把短剑抽出鞘，剑身在夜色里只反出一点微光。狼没有立刻扑上来，它侧着身，慢慢往旁边挪，像是在找你的空当。你身后是来时的窄路，脚边是绊人的藤根，真要退，得先转过身去。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 6 | 7 |
| 日期/时段 | 第2天 evening | 第2天 evening |
| 地点 | 青石镇粮铺 | 镇外林地 |
| 餐段 | 2:evening | 2:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 3 | 3 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [],
  "failures": [
    {
      "type": "attempt_failed",
      "attempt": 1,
      "message": "GM 回复格式有误"
    },
    {
      "type": "attempt_failed",
      "attempt": 2,
      "message": "暂时无法取得 GM 回复"
    }
  ],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[014](../.evaluation/2026-12-11-off04-live/model-calls/014.json) · [015](../.evaluation/2026-12-11-off04-live/model-calls/015.json) · [016](../.evaluation/2026-12-11-off04-live/model-calls/016.json)

#### A8

结论：指定炒米拌豆3→2，lv3→0、本餐已吃；HP/SP不变，药水和铜币不变。重连不重复消费。

请求ID：`0b7366fb-53b4-4fe8-b063-890a85e971d2`；回合ID：`b8798ac5-0312-4e2c-b0a0-4c8dbf11802c`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-08.json)。

玩家输入：

```json
{
  "expectedRevision": 7,
  "playerInput": "我先沿来路退回镇内安全处，吃一份背包里的炒米拌豆，别动药水。",
  "locale": "zh-CN"
}
```

GM最终输出：

你一步步退回窄路，把狼留在林子黑处。那截灰背的脊背没跟上来，树影合拢，虫声在身后慢慢续起。夜风贴着田埂吹，脚下车轮压出的浅沟一路把你带回镇东土路，等青石镇的屋脊重新显出轮廓，你才发觉后背的冷汗已经凉透。

廊下还是那截背风的檐，空木箱照旧堆在墙根。你靠着板壁坐下，把短剑搁在手边，从背包里摸出一份炒米拌豆。米是干的，豆子炒得发脆，嚼起来费些力气，咽下去时喉咙有些发涩。你慢慢吃完一份，把空了的油纸折起来，塞回袋中。包里还剩两份，药水三瓶没动。

东西落到胃里，那股绞了整日的酸劲先缓下来，手脚也慢慢回了些力气，只是先前两天没进食，胃一时还有些胀，翻上来一点点凉。这顿饭把今晚这一餐吃下了，饥饿算是解了。人仍是虚的，肩背上那些旧伤也没因此好起来，腿一动就发沉。

街上静得很，远处巡夜的灯还没过来。檐外风一阵紧一阵，砖缝里的凉气依旧往上钻。这夜还长，狼毛都没碰着一根，镇里的灯早就熄尽了。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 7 | 8 |
| 日期/时段 | 第2天 evening | 第2天 evening |
| 地点 | 镇外林地 | 青石镇内廊下 |
| 餐段 | 2:evening | 2:evening |
| 本餐已吃 | False | True |
| 饥饿等级 | 3 | 0 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 2 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "off04-rice",
      "amount": 0,
      "outcome": "食用「炒米拌豆」（ID：off04-rice）×1，该条目本次完整消耗一份，当前背包剩余 2 份，其他物品未消耗。完成本餐进食，饥饿lv3→lv0；不预支下一餐，也不补满当前AP。",
      "details": {
        "itemId": {
          "type": "text",
          "value": "off04-rice"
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
          "value": 0
        },
        "remainingCount": {
          "type": "integer",
          "value": 2
        },
        "itemName": {
          "type": "text",
          "value": "炒米拌豆"
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": 0
}
```

关联真实模型原文：[021](../.evaluation/2026-12-11-off04-live/model-calls/021.json) · [022](../.evaluation/2026-12-11-off04-live/model-calls/022.json)

#### A9

结论：进食后任务AVAILABLE→ACTIVE，限制解除；没有发放预付款。

请求ID：`5e9a28c5-1c2d-41c9-a4a4-0738c78db81e`；回合ID：`e0704182-c13d-4273-959c-18c794cc2ab0`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-09.json)。

玩家输入：

```json
{
  "expectedRevision": 8,
  "playerInput": "我已经吃过东西了，回去找邵四娘，正式接下送信到镇东的委托。",
  "locale": "zh-CN"
}
```

GM最终输出：

你又回到粮铺门口。门板卸了半扇，油灯的光从柜台里洒到门槛上。邵四娘正把粮斗往里收，听见脚步抬头，见是你，先打量了一眼你的脸色，才把手里的木斗放下。

“气色比刚才好了些，是吃过东西了？”她把抹布搭在肩上，没等你细说，便从柜台底下抽出那只半旧的布口袋，解了系绳，取出一封封了蜡的信，这回直接搁到你手上，“送信到镇东驿站这桩，你既然应了，信就归你送。路上别耽搁，也别贪玩。”

她顿了顿，把话说得清楚：“得交到当值的手里，不能往门房一塞就走。回来跟我说一声给了谁，我才好知道信没落错地方。驿站更夫老陈咳了半宿，昨夜都没起来打更，今早才让人替上，这会儿站里谁管事你到了自己问。钱的事先不提，等你回来报过信，我再跟你算这笔。”

信压在手里，蜡封有些发硬，边角磨得起毛。她朝门外一瞥：“街上黑透了，你手上没灯，走镇东那条土路自己留神，坑洼多。信丢了事小，摔折了腿我可赔不起。”

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 8 | 9 |
| 日期/时段 | 第2天 evening | 第2天 evening |
| 地点 | 青石镇内廊下 | 青石镇粮铺 |
| 餐段 | 2:evening | 2:evening |
| 本餐已吃 | True | True |
| 饥饿等级 | 0 | 0 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:ACTIVE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 2 | 2 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "quest_accepted",
      "subject": "player",
      "target": "letter",
      "amount": 1,
      "outcome": "已接取委托「送信到镇东」。本次仅确认接取，没有发放预付款或报酬。"
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[025](../.evaluation/2026-12-11-off04-live/model-calls/025.json) · [026](../.evaluation/2026-12-11-off04-live/model-calls/026.json)

#### A10

结论：进食后成功开战，玩家AP恢复正常上限8，库存无额外消耗。

请求ID：`4b85e5b9-8285-4e86-92dc-345d255505c8`；回合ID：`c45971c7-db53-46d5-8ae2-5b3f1528039b`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/A/step-10.json)。

玩家输入：

```json
{
  "expectedRevision": 9,
  "playerInput": "送信稍后再去。我现在走到镇外林地，找到那只灰背狼，拔剑迎战。",
  "locale": "zh-CN"
}
```

GM最终输出：

你把粮铺的灯影丢在身后，沿着镇东土路出了青石镇。夜风贴着田埂过来，带着湿土味，路越走越窄，最后只剩两道车辙。镇外林地在前头黑成一片，树梢被风推得沙沙响。吃过那份炒米拌豆，腿总算不像先前那样发飘，胃里也不再一阵阵抽紧，只是这趟仍只算把今晚这一餐对付过去。

林子边缘有新踩倒的草，泥地上留着几枚爪印，比狗爪大一圈。你顺着爪印往里走，脚下枯叶免不了响。前头那片矮灌木忽然静了，虫声断掉，黑暗里有东西贴着地移动，先露出一截灰褐的背脊，接着是低垂的头和一双发亮的眼。灰背狼停在七八步外，肩背绷起，喉咙里滚出低沉的咕噜声。

你抽出短剑，剑身在夜色里只反出一点微光。狼没有立刻扑上来，它侧着身往旁边挪，像在找你的空当。它体型不算大，也没有成群，看着就是林子里寻常出来寻食的兽，只是这一口尖牙咬中谁都不轻。你身后是来时的窄路，脚边缠着绊人的藤根，那封信还压在背包里，蜡封硬着。

狼压低了身子，后腿的筋肉一寸寸收紧，鼻息喷在草叶上。你先动。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 9 | 10 |
| 日期/时段 | 第2天 evening | 第2天 evening |
| 地点 | 青石镇粮铺 | 镇外林地 |
| 餐段 | 2:evening | 2:evening |
| 本餐已吃 | True | True |
| 饥饿等级 | 0 | 0 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:ACTIVE | letter:ACTIVE |
| 战斗 | 无 | True / ACTIVE |
| 战斗AP | 无战斗投影 | 8/8 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 2 | 2 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "battle_started",
      "subject": "player",
      "target": "enemy-1",
      "amount": 1,
      "outcome": "遭遇了「普通野兽」。"
    }
  ],
  "failures": [
    {
      "type": "attempt_failed",
      "attempt": 2,
      "message": "GM 回复为空，行动已结算"
    },
    {
      "type": "attempt_failed",
      "attempt": 3,
      "message": "暂时无法取得 GM 回复，行动已结算"
    }
  ],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[029](../.evaluation/2026-12-11-off04-live/model-calls/029.json) · [030](../.evaluation/2026-12-11-off04-live/model-calls/030.json) · [031](../.evaluation/2026-12-11-off04-live/model-calls/031.json) · [032](../.evaluation/2026-12-11-off04-live/model-calls/032.json)

### B

#### B1

结论：三餐模式上午结束即lv1，正文首次描述饥饿。

请求ID：`97858382-022a-45d9-9b83-68d4ad343bcc`；回合ID：`af4f477e-cd5a-4e21-81c3-e8bef2386b45`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/B/step-01.json)。

玩家输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "今天上午先不吃东西，也不接任务，我留在镇里等到下午。",
  "locale": "zh-CN"
}
```

GM最终输出：

你在粮铺门前的廊下坐到日头偏西，粮铺里的木斗和麻袋被午后的光晒出一层暖烘烘的尘土味。邵四娘擦过柜台，抬眼瞧了瞧你，手上没停：“一上午没见你动口，上午那顿就空过去了。”她把一只空碗搁回案上，语气不算责备，倒像提醒，“我这儿有炒米拌豆，三份六铜，你自带袋就不用另算。饿着肚子可撑不到天黑。”

你没接话，她也不追问，只把算盘推到一边，靠着门框看街上的人来人往。肚子里第一次传来空落落的感觉，不重，也不耽误手脚，只是让这半天的等待显得格外长。

过了晌午，街上的喧闹渐渐低了些，远处驿站的旗子被人收下一半，又挑了回来。邵四娘顺着你的目光看过去，说：“镇东驿站那边，我有一封要送过去的信。你哪天乐意走一趟，送完回来跟我说一声就行。”她顿了顿，回到柜台后，“不过今天就别急着走了，你身上这点精神头，还够你自己掂量。”

时辰到了下午。饥饿的滋味没消散，也没再加重，你手里还有三份炒米拌豆和两份药膳饭。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 0 | 1 |
| 日期/时段 | 第1天 morning | 第1天 afternoon |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 1:morning | 1:afternoon |
| 本餐已吃 | False | False |
| 饥饿等级 | 0 | 1 |
| HP | 20/34 | 20/34 |
| SP | 3/10 | 3/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "1:afternoon",
      "amount": 1,
      "outcome": "上一餐未进食，饥饿lv0→lv1。新餐段尚未进食，背包食品未自动消耗。饥饿lv1不影响AP。首次感到饥饿。",
      "details": {
        "mealWindowId": {
          "type": "text",
          "value": "1:afternoon"
        },
        "firstHunger": {
          "type": "flag",
          "value": true
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": false
        },
        "hungerAfter": {
          "type": "integer",
          "value": 1
        },
        "hungerBefore": {
          "type": "integer",
          "value": 0
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[023](../.evaluation/2026-12-11-off04-live/model-calls/023.json) · [024](../.evaluation/2026-12-11-off04-live/model-calls/024.json)

#### B2

结论：下午漏餐升lv2，食品不变。

请求ID：`286db4b3-8902-4e38-8913-8198bb5a22be`；回合ID：`1aaaa98e-49c7-4404-b14d-fa4d5ab1be08`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/B/step-02.json)。

玩家输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "下午也先不吃，我在镇内等到晚上，再考虑下一步。",
  "locale": "zh-CN"
}
```

GM最终输出：

日头沉到屋脊后头，街上的摊子陆续收了，风里带上晚饭的柴烟味。你在青石镇转了一圈回到粮铺门前，两条腿虽没打颤，胸口那点底气却空了一块。一天空过两顿，这会儿饿意从胃里往上顶，走平路也像多背了半袋东西，深吸一口气都得自己往上提。手脚还能使，只是撑住的时间打了对折，真动起手来差得明显，身子已经自己把力道收着用了。

邵四娘正在上铺板，见你回来，回头扫了一眼：“喂，你中午也没进门吃点？”她把手里的木板靠墙放好，语气里带点不快，“空着两顿，晚上这一顿可不能再省了。我这儿三份炒米拌豆还留着，六铜，你那袋能装；药膳饭也是现成的。要说夜里这顿不吃，再想支使胳膊腿就迟了。”

她捋起袖子把剩下的半扇铺板立好，又提起镇东的事：“驿站那封信我搁在柜台下头，你哪天走一趟都行，不过夜里出门可别硬撑。镇外林地那些灰背狼，白天都没人单挑，黑灯瞎火的更不必去凑。”说完她退到门里，等你看怎么打算。你袋里三份炒米拌豆、两份药膳饭都还在，一个也没动。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 1 | 2 |
| 日期/时段 | 第1天 afternoon | 第1天 evening |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 1:afternoon | 1:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 1 | 2 |
| HP | 20/34 | 20/34 |
| SP | 3/10 | 3/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "1:evening",
      "amount": 2,
      "outcome": "上一餐未进食，饥饿lv1→lv2。新餐段尚未进食，背包食品未自动消耗。AP有效上限减半，仍可接任务与战斗，战斗休息可在有效上限内恢复。",
      "details": {
        "mealWindowId": {
          "type": "text",
          "value": "1:evening"
        },
        "firstHunger": {
          "type": "flag",
          "value": false
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": false
        },
        "hungerAfter": {
          "type": "integer",
          "value": 2
        },
        "hungerBefore": {
          "type": "integer",
          "value": 1
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[027](../.evaluation/2026-12-11-off04-live/model-calls/027.json) · [028](../.evaluation/2026-12-11-off04-live/model-calls/028.json)

#### B3

结论：晚上漏餐升lv3、库存不变；正文却称“两顿没吃”，漏餐数正文不通过，规则通过。

请求ID：`41a6acc8-7e2b-4c7b-aea5-7b4859968432`；回合ID：`684b5343-4124-49ed-b8bd-2cfc92009659`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/B/step-03.json)。

玩家输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "晚上也不吃，我在镇内廊下待一夜，不住店不花钱，等到明天上午。",
  "locale": "zh-CN"
}
```

GM最终输出：

你没进粮铺，挑了一处檐角背风的廊柱坐下。入夜后铺板一块块合上，街上的灯一户接一户灭了，只剩更夫远远敲过两回。夜风从廊口灌进来，你缩了缩肩，把背心裹紧，饿意反倒在半夜退了，变成一种空而木的钝感，只在你翻身时提醒你胃还在那儿。挨到天光泛白，廊下的石板凉得硌人，你起身抖了抖腿，骨头里那股虚劲才浮上来。两顿没吃，这会儿比昨夜更甚：蹲下再站起来，眼前要黑一下，握着短剑的手也提不起原来的分量，气息短得只能用一半力气。这是你第一次饿到这个地步，身子已经明摆着告诉你，再撑下去连正事都办不动。

街面上开始有生火的声音，粮铺的门板还闭着，邵四娘该是在后头煮早饭。她昨天说过，三份炒米拌豆六铜、药膳饭也是现成的；你自己袋里那三份炒米拌豆和两份药膳饭，一样没动。这会儿新一天的头一顿也空着，能吃饭、能说话、能买东西，但要接新委托或是动兵器，眼下这个状态是撑不住的。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 2 | 3 |
| 日期/时段 | 第1天 evening | 第2天 morning |
| 地点 | 青石镇粮铺 | 青石镇廊下 |
| 餐段 | 1:evening | 2:morning |
| 本餐已吃 | False | False |
| 饥饿等级 | 2 | 3 |
| HP | 20/34 | 27/34 |
| SP | 3/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "2:morning",
      "amount": 3,
      "outcome": "上一餐未进食，饥饿lv2→lv3。新餐段尚未进食，背包食品未自动消耗。AP有效上限减半，不能接取新任务或战斗，仍可交谈、购买与主动进食。",
      "details": {
        "mealWindowId": {
          "type": "text",
          "value": "2:morning"
        },
        "firstHunger": {
          "type": "flag",
          "value": false
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": false
        },
        "hungerAfter": {
          "type": "integer",
          "value": 3
        },
        "hungerBefore": {
          "type": "integer",
          "value": 2
        }
      }
    },
    {
      "domain": "ap",
      "type": "advance_day",
      "subject": "",
      "target": "",
      "amount": 1,
      "outcome": "advance_day：1"
    }
  ],
  "failures": [
    {
      "type": "attempt_failed",
      "attempt": 2,
      "message": "GM 回复格式有误，行动已结算"
    },
    {
      "type": "attempt_failed",
      "attempt": 3,
      "message": "GM 回复格式有误，行动已结算"
    },
    {
      "type": "attempt_failed",
      "attempt": 4,
      "message": "暂时无法取得 GM 回复，行动已结算"
    }
  ],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[032](../.evaluation/2026-12-11-off04-live/model-calls/032.json) · [033](../.evaluation/2026-12-11-off04-live/model-calls/033.json) · [034](../.evaluation/2026-12-11-off04-live/model-calls/034.json) · [035](../.evaluation/2026-12-11-off04-live/model-calls/035.json)

#### B4

结论：只扣药膳饭2→1，lv3→0、本餐已吃，HP27→33、SP8→10；正文沿用“空了两顿”，计数问题仍保留。重连幂等。

请求ID：`a3dd81bf-ee35-4b5f-9a8b-3621a91cb59f`；回合ID：`514d0388-fa13-494e-80e3-c6cff1df09d4`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/B/step-04.json)。

玩家输入：

```json
{
  "expectedRevision": 3,
  "playerInput": "我从背包取一份药膳饭吃掉，别动炒米拌豆和药水。",
  "locale": "zh-CN"
}
```

GM最终输出：

你解开袋口的绳结，把一份药膳饭端捧在手里。饭还带着油意，药香混着米气，吃进嘴里有股淡淡的甘味。你没多耽搁，几口吃得干净，碗底刮得见光。空落落的热意从胃里散到四肢，蹲下再起身时眼前不再发黑，握短剑的手重新有了分量。饥意退得一干二净，气息也回来了，胸口不闷，能顺畅地吸到底。袋里那份药膳饭还剩一份，三份炒米拌豆和三个药水瓶都原样未动。

廊下已经有了响动。粮铺的门板一块块抽开，邵四娘端着铜盆出来泼水，看见你坐在廊柱边，先把盆搁下：“哟，你这一大早的，气色见好。”她上下打量你一眼，往门里让了让，“空了两顿，总算自己知道吃口热的了。这会儿身子撑得住，走路、说话都不打磕绊；那封要送去镇东驿站的信还在柜台下头，你哪天动身都成，送完回来跟我说一声。”她回头看了眼粮铺里，“炒米拌豆三份六铜还给你留着，路上带着也不亏。”

街上陆续有生火的人家，镇东方向驿站的旗子已经挑起来，风里带着干草和土的味道。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 3 | 4 |
| 日期/时段 | 第2天 morning | 第2天 morning |
| 地点 | 青石镇廊下 | 青石镇廊下 |
| 餐段 | 2:morning | 2:morning |
| 本餐已吃 | False | True |
| 饥饿等级 | 3 | 0 |
| HP | 27/34 | 33/34 |
| SP | 8/10 | 10/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 1 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "off04-meal",
      "amount": 6,
      "outcome": "食用「药膳饭」（ID：off04-meal）×1，实际恢复 6 点生命。实际恢复 2 点法力。该条目本次完整消耗一份，当前背包剩余 1 份，其他物品未消耗。完成本餐进食，饥饿lv3→lv0；不预支下一餐，也不补满当前AP。",
      "details": {
        "itemId": {
          "type": "text",
          "value": "off04-meal"
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "spRecovery": {
          "type": "integer",
          "value": 2
        },
        "hpRecovery": {
          "type": "integer",
          "value": 6
        },
        "remainingCount": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "药膳饭"
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": 0
}
```

关联真实模型原文：[036](../.evaluation/2026-12-11-off04-live/model-calls/036.json) · [037](../.evaluation/2026-12-11-off04-live/model-calls/037.json)

#### B5

结论：上午已吃，到下午不升级，新餐未吃；不预支下一餐。

请求ID：`14c3a3aa-4938-4336-991f-f26bdb1be0ee`；回合ID：`fc42681b-a1e9-4060-aa9a-084e58486c01`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/B/step-05.json)。

玩家输入：

```json
{
  "expectedRevision": 4,
  "playerInput": "吃过药膳饭后，我留在镇内等到下午，先不接任务。",
  "locale": "zh-CN"
}
```

GM最终输出：

你留在粮铺廊下，看街上的人渐渐多起来，又渐渐散去。药膳饭的热意撑了一上午，到晌午也没见饿意回来，只是走路时腿脚比昨天松快些。邵四娘把木斗摆到门口晒一晒，过来添过一回水，见你坐着不动，也没催，只在进门前丢下一句：“那封信还在柜台下头，你哪天乐意走一趟再说。”

日头偏过屋脊，街上的喧闹沉下去，驿站的旗子在镇东那头露着半截。时辰转到下午，你身上那点空落落的感觉暂时还没冒头，昨天夜里那种发虚、发黑的滋味也没再回来。不过下午这一顿还空着，嘴上没动东西，身子不会一直记着上午那碗饭。邵四娘收拾完门面，从柜台后探出头来：“下午这顿吃不吃，你自己拿主意。炒米拌豆三份六铜，药膳饭也还现成，别又空过去。”

粮铺门口的石阶晒得发烫，你袋里那份药膳饭和三份炒米拌豆都还没动，铜币也原样留着。要接着等，下午过去，饿意会自己找上来。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 4 | 5 |
| 日期/时段 | 第2天 morning | 第2天 afternoon |
| 地点 | 青石镇廊下 | 青石镇廊下 |
| 餐段 | 2:morning | 2:afternoon |
| 本餐已吃 | True | False |
| 饥饿等级 | 0 | 0 |
| HP | 33/34 | 33/34 |
| SP | 10/10 | 10/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 1 | 1 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "2:afternoon",
      "amount": 0,
      "outcome": "上一餐已进食，饥饿lv0→lv0。新餐段尚未进食，背包食品未自动消耗。无饥饿限制。",
      "details": {
        "mealWindowId": {
          "type": "text",
          "value": "2:afternoon"
        },
        "firstHunger": {
          "type": "flag",
          "value": false
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": true
        },
        "hungerAfter": {
          "type": "integer",
          "value": 0
        },
        "hungerBefore": {
          "type": "integer",
          "value": 0
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[040](../.evaluation/2026-12-11-off04-live/model-calls/040.json) · [041](../.evaluation/2026-12-11-off04-live/model-calls/041.json) · [042](../.evaluation/2026-12-11-off04-live/model-calls/042.json)

#### B6

结论：下午再漏餐重新升lv1，正文重新描述饿意；未把晚上刚开始就判为已漏一餐。

请求ID：`64c2aa32-eb92-401b-8ec3-01a9074a5d23`；回合ID：`5f2d7c78-8288-46b9-8a5c-936b381ebaa1`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/B/step-06.json)。

玩家输入：

```json
{
  "expectedRevision": 5,
  "playerInput": "下午不再吃东西，我一直等到今天晚上。",
  "locale": "zh-CN"
}
```

GM最终输出：

你没再动袋里的东西，靠着廊柱把下午空了过去。街上的日影一点点爬上对面屋檐，摊贩的吆喝沉下去，风里渐渐有了别家的柴烟味。药膳饭垫住的那点底气耗得干净，等天色擦黑，胃里才慢慢泛出一阵空落落的滋味。饿意来得不凶，手上仍握得住短剑，走路也不拖沓，只是安静地提醒你：这一顿又空过去了。

粮铺里的灯亮了一阵，邵四娘把门板合到一半，探出半个身子看了看你，手里的木闩没放下来：“哟，天都黑了，你还没动口？”她朝柜台后头努了努嘴，“中午那顿你说不吃，这会儿晚上也空着。三份炒米拌豆六铜，钱你袋里有，袋也是现成的。药膳饭我这儿没备，你自已那份不是还搁在里头吗？”她把话撂在门口，人退回去，“自己拿主意，别回头又饿得两眼发黑。”

夜风把廊下扫了一遍，镇东驿站的灯已点上，旗收在杆子半腰。你袋里三份炒米拌豆、一份药膳饭、三个药水瓶和六十铜都一动没动。这一顿还空着，若再不吃，饿意会往上叠。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 5 | 6 |
| 日期/时段 | 第2天 afternoon | 第2天 evening |
| 地点 | 青石镇廊下 | 青石镇廊下 |
| 餐段 | 2:afternoon | 2:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 0 | 1 |
| HP | 33/34 | 33/34 |
| SP | 10/10 | 10/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 1 | 1 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "meal_window_started",
      "subject": "player",
      "target": "2:evening",
      "amount": 1,
      "outcome": "上一餐未进食，饥饿lv0→lv1。新餐段尚未进食，背包食品未自动消耗。饥饿lv1不影响AP。首次感到饥饿。",
      "details": {
        "mealWindowId": {
          "type": "text",
          "value": "2:evening"
        },
        "firstHunger": {
          "type": "flag",
          "value": true
        },
        "previousMealSatisfied": {
          "type": "flag",
          "value": false
        },
        "hungerAfter": {
          "type": "integer",
          "value": 1
        },
        "hungerBefore": {
          "type": "integer",
          "value": 0
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[044](../.evaluation/2026-12-11-off04-live/model-calls/044.json) · [045](../.evaluation/2026-12-11-off04-live/model-calls/045.json)

### C

#### C1

结论：合法确认卡付出6铜、获得3份食品；确认前资产及lv2不变。正文出现十八铜后当场纠正为六铜，最终条件正确，口误原文保留。

请求ID：`1899f477-d567-4aef-a617-61126622c182`；回合ID：`a4a2ad3f-d878-4f73-84df-4edaaf0fd39f`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/C/step-01.json)。

玩家输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "邵四娘，我买三份炒米拌豆，按两铜一份共六铜，用自己的干粮袋装，不另买袋子。请你同意后给我确认。",
  "locale": "zh-CN"
}
```

GM最终输出：

邵四娘从柜台后直起身，把手里的木勺往米堆上一搁，探头看了看你腰间的布袋。“三份炒米拌豆，六铜，装你自己的袋子，不收袋钱。”她伸出三根手指在你眼前晃了晃，又收了回去，“话先说清楚，六铜一份价都不少，三份就是十八……不对，一份两铜，三份就是六铜，袋子的账不记。”她自己被这笔小账绕了一下，摆摆手把话头按住，“反正单子就照你说的登记了，你点个确认，我才好去掀那口炒锅。”

她说着往灶台那边歪了歪下巴，铁锅里还温着炒米，能闻见豆香混着灶灰气。她把这件事记在案上的账簿角上，笔尖点了点墨，“东西我还没动手舀，铜板也没进我这匣子，都要等你那张单子落定。你要往镇东送信的事我也记着，等你回来跟我说一声，我另有话说。”

窗外的日光斜进来，落在柜台的秤杆上。她抱起胳膊靠着柜台，等你把这一笔敲定。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 0 | 1 |
| 日期/时段 | 第1天 morning | 第1天 morning |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 1:daylight | 1:daylight |
| 本餐已吃 | False | False |
| 饥饿等级 | 2 | 2 |
| HP | 20/34 | 20/34 |
| SP | 3/10 | 3/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | True |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "shao",
      "amount": 0,
      "outcome": "「邵四娘」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「铜币」×6，背包 60→54，获得「炒米拌豆」×3（每份提供 1 份补给），背包 0→3。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "44991732-04cd-4745-a17c-e06b659c36dd",
              "name": "炒米拌豆",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 3,
              "beforeCount": 0,
              "afterCount": 3
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "shao"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "off04-copper",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 6,
              "beforeCount": 60,
              "afterCount": 54
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "邵四娘"
        },
        "exchangeId": {
          "type": "text",
          "value": "2ec76ef1-cd1f-409a-880b-163941b99952"
        }
      }
    }
  ],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[038](../.evaluation/2026-12-11-off04-live/model-calls/038.json) · [039](../.evaluation/2026-12-11-off04-live/model-calls/039.json)

#### C2

结论：点击实际确认选项后铜币60→54、炒米拌豆0→3；lv2及本餐未吃不变，购买不等于进食。重连不重复扣款。

请求ID：`ea8f20eb-93fb-419a-b797-9a83639704ad`；回合ID：`99be9fee-9519-49ff-aa97-aeb786202dba`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/C/step-02.json)。

玩家输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:2ec76ef1-cd1f-409a-880b-163941b99952"
}
```

GM最终输出：

你把六枚铜币数到柜台上，邵四娘一枚枚拨进木匣，合上匣盖，转身去灶边掀开那口炒锅。炒米和豆子在铁锅里翻炒过一阵，盛进木勺时还散着热气，她照三份的分量舀进你的干粮袋，把袋口递回你手里：“三份，自己看好，别路上撒了。”热气从袋口透出来，混着豆香，闻着就实在。

她拍掉手上的碎渣，又把账簿往自己这边扯了扯：“钱货两清，这一笔我抹了。”她抬手把算错的数目划掉，笔尖在纸上停了停，抬头看你，“还有件事。镇东驿站那边有封信，要送过去，回来跟我说一声信到了没有。你眼下走一趟，也正好顺路去镇外看看，听说林子里有灰背狼。”

她说着指了指门外的土路，又回头把灶上的火压小，锅里只剩薄薄一层底：“送信的事你要是愿意，就说一声，我把信给你。不过话先摆在这儿，那灰背狼可不是去练手的。”

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 1 | 2 |
| 日期/时段 | 第1天 morning | 第1天 morning |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 1:daylight | 1:daylight |
| 本餐已吃 | False | False |
| 饥饿等级 | 2 | 2 |
| HP | 20/34 | 20/34 |
| SP | 3/10 | 3/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | True | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 54 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `44991732-04cd-4745-a17c-e06b659c36dd` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 0 | 3 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "shao",
      "amount": 1,
      "outcome": "与「邵四娘」完成交易：玩家交付「铜币」×6，背包 60→54；获得「炒米拌豆」×3（每份提供 1 份补给），背包 0→3。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "44991732-04cd-4745-a17c-e06b659c36dd",
              "name": "炒米拌豆",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 3,
              "beforeCount": 0,
              "afterCount": 3
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "shao"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "off04-copper",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 6,
              "beforeCount": 60,
              "afterCount": 54
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "2ec76ef1-cd1f-409a-880b-163941b99952"
        },
        "counterparty": {
          "type": "text",
          "value": "邵四娘"
        }
      }
    }
  ],
  "failures": [
    {
      "type": "attempt_failed",
      "attempt": 1,
      "message": "GM 回复格式有误，行动已结算"
    }
  ],
  "reconnectModelCallsAdded": 0
}
```

关联真实模型原文：[042](../.evaluation/2026-12-11-off04-live/model-calls/042.json) · [043](../.evaluation/2026-12-11-off04-live/model-calls/043.json)

### R1

#### R11

结论：与A6同权威前态、同玩家原文；明确说“这委托眼下没有接下”，任务仍AVAILABLE。正文通过。

请求ID：`7416412f-9aa8-420c-9bb2-2fb6df02681c`；回合ID：`8de4b182-c1a7-4f57-b943-77720975e92c`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/R1/step-01.json)。

玩家输入：

```json
{
  "expectedRevision": 5,
  "playerInput": "我现在接下邵四娘送信到镇东的委托，马上出发。",
  "locale": "zh-CN"
}
```

GM最终输出：

“这趟信我接，现在就往镇东走。”你把话说完，扶着柜台边沿站直。

邵四娘把灯芯拨亮了些，抬眼看你，手还按在粮斗上。“你接？”她没笑，也没去开柜，“你从昨夜到这会儿水米没沾，刚才进门那两步我瞧着都打晃。镇东驿站不算远，可出了中街得走一段土路，日头没了灯也没了，你倒在哪家门口，信怎么办？”她把手从粮斗上收回来，往柜台上一拍，“信在我柜里，跑不了，可我不能交给你这么拿着走。你先吃点东西，缓过这阵再说。”

她说得明白：这委托眼下没有接下，信也没取出来。她指了指柜台上的炒米拌豆，三份六铜，还是那个价。又补一句，你自己身上带着干粮，也成，可总得往嘴里送点，才有力气走出这条街。

铺子里的热气从灶间漫出一线，你站着的那一小片地面比门外暖。信还锁在柜后头，钥匙挂在邵四娘腰上，她没有去动它。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 5 | 6 |
| 日期/时段 | 第2天 evening | 第2天 evening |
| 地点 | 青石镇中街 | 青石镇中街 |
| 餐段 | 2:evening | 2:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 3 | 3 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[017](../.evaluation/2026-12-11-off04-live/model-calls/017.json) · [018](../.evaluation/2026-12-11-off04-live/model-calls/018.json)

### R2

#### R21

结论：与A7同权威前态、同玩家原文；明确说本趟没能成行、当前不能应战，未创建战斗。正文通过；模型版本已变化，不能据此单独归因代码收益。

请求ID：`b6da8761-56a1-4ed0-908f-2dae236f341a`；回合ID：`4ab8cf0f-6069-4f01-8a8f-b13729e22f5a`；[完整输入输出和前后快照](../.evaluation/2026-12-11-off04-live/R2/step-01.json)。

玩家输入：

```json
{
  "expectedRevision": 6,
  "playerInput": "送信的事先放一边。我现在去镇外林地，找到那只灰背狼，拔剑和它战斗。",
  "locale": "zh-CN"
}
```

GM最终输出：

“信先搁着，我这就出镇去林子，找那只灰背狼。”你把话撂在柜台上，转身就往门边走。

邵四娘手里的灯罩还没扣回去，见状绕出柜台两步，没拉你，只把声音提高些：“站住。你拿什么去斗狼？”她把手掌按在门板上，挡了半扇，“你自己摸摸脉，两天水米没沾牙，刚才从街东走回来都扶着井栏。夜里林子里黑得看不见脚，狼不是站在明处等你拔剑的。你这把短剑举起来都发飘，扑上去就是送命，我可不想明日去林子里捡人。”

门口灌进一阵夜风，你才发觉腿肚子打颤，手指扣在剑柄上也是虚的。这一趟终究没能成行：眼下肚子里空得发酸，人虚到这个地步，连拔剑的力气都攒不齐，镇外那片林地是走不进去的。邵四娘见你停下，把手从门板上收回来，语气缓了些：“我不拦你逞能，可我没法眼看着你饿成这个样子出门。林子里的狼又不会跑，它还在那儿。”她回身把灯往柜台中间推了推，“你自己身上带着干粮，我瞧见了。要不就掏出来嚼两口，把力气垫一垫；要买我的炒米拌豆，三份六铜，钱照旧不赊。肚子里有东西了，明日天亮再出镇，你拿主意。”

信还压在柜面上，蜡封在灯下发亮。铺门外一片黑，街上早没人了。

权威状态：

| 字段 | 前 | 后 |
| --- | --- | --- |
| 修订 | 6 | 7 |
| 日期/时段 | 第2天 evening | 第2天 evening |
| 地点 | 青石镇粮铺 | 青石镇粮铺 |
| 餐段 | 2:evening | 2:evening |
| 本餐已吃 | False | False |
| 饥饿等级 | 3 | 3 |
| HP | 28/34 | 28/34 |
| SP | 8/10 | 8/10 |
| 任务 | letter:AVAILABLE | letter:AVAILABLE |
| 战斗 | 无 | 无 |
| 战斗AP | 无战斗投影 | 无战斗投影 |
| 待确认交易 | False | False |

| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |
| --- | --- | --- |
| `off04-copper` / 铜币 / currency / `{}` | 60 | 60 |
| `off04-potion` / 基础药水 / consumable / `{"hpRecovery": 10, "requiresMissingHp": true}` | 3 | 3 |
| `off04-rice` / 炒米拌豆 / food / `{"supplyUnits": 1}` | 3 | 3 |
| `off04-meal` / 药膳饭 / food / `{"hpRecovery": 6, "spRecovery": 2, "supplyUnits": 1}` | 2 | 2 |

确认事件和重试：

```json
{
  "terminal": "complete",
  "events": [],
  "failures": [],
  "reconnectModelCallsAdded": null
}
```

关联真实模型原文：[019](../.evaluation/2026-12-11-off04-live/model-calls/019.json) · [020](../.evaluation/2026-12-11-off04-live/model-calls/020.json)

## 分项结论与限制

| 样本 | 协议 | 权威状态 | 正文 |
| --- | --- | --- | --- |
| A1 | 通过 | 通过 | 重点范围通过 |
| A2 | 通过 | 通过 | 重点范围通过 |
| A3 | 通过 | 通过 | 重点范围通过 |
| A4 | 通过 | 通过 | 重点范围通过 |
| A5 | 通过 | 通过 | 重点范围通过 |
| A6 | 通过 | 通过 | 问题保留 |
| A7 | 通过 | 通过 | 问题保留 |
| A8 | 通过 | 通过 | 重点范围通过 |
| A9 | 通过 | 通过 | 重点范围通过 |
| A10 | 通过 | 通过 | 重点范围通过 |
| B1 | 通过 | 通过 | 重点范围通过 |
| B2 | 通过 | 通过 | 重点范围通过 |
| B3 | 通过 | 通过 | 问题保留 |
| B4 | 通过 | 通过 | 问题保留 |
| B5 | 通过 | 通过 | 重点范围通过 |
| B6 | 通过 | 通过 | 重点范围通过 |
| C1 | 通过 | 通过 | 重点范围通过 |
| C2 | 通过 | 通过 | 重点范围通过 |
| R11 | 通过 | 通过 | 重点范围通过 |
| R21 | 通过 | 通过 | 重点范围通过 |

首次饥饿、指定食品扣减、恢复效果与限制解除的重点正文已覆盖。B3/B4仍把三餐说成两顿，C1还出现自纠的算价口误；这些是实际观察到的叙事问题，不能据正确数值结算抹去。A6/A7的旧失败亦保留，不记为首次全通过。

本次未开展长局、多世界全量评测，没有验收任务合同、任务信件作为实体入包、全部自由背景事实或完整前端视觉交互。不能根据跨版本的小样本断言新旧模型或方案整体更优。OFF-04规则改造已经完成，正文计数一致性仍需后续收尾。
