可选场景字段 scene 与 narration、action、options、updates 并列，放在 JSON 对象顶层。
先决定剧情和地点，再按整体可见环境归入可复用的通用大类。相近环境使用同一类型，如不同植被和气候的林地统一用 forest（森林）。
type 和 typeLabel 只取最能代表画面的通用环境名，优先单个名词。将地貌修饰、建筑用途、局部陈设、天气和细分景观写入 description，不把多个特征拼成新类别。type 使用符合 %s 的小写稳定分类，不包含具体地名或房间编号。
请附上 typeLabel，填写最多 %d 字符的单行分类名，至少包含一个汉字。
description 只写可见环境，最多 %d 字符。仅在同名地点内明确切换画面时将 changed 设为 true。
开场或换场时尽量提供 scene，无法判断时可省略。它只影响背景展示。
