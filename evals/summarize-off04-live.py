"""离线生成OFF-04统一报告，不调用模型、不改变评测预算。"""
import json
from pathlib import Path
from collections import Counter

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.evaluation/2026-12-11-off04-live'

def read(path):
    """读取指定证据文件。"""
    return json.loads(path.read_text(encoding='utf-8'))

def code(value):
    """将已筛选的不含认证信息的数据放入代码块。"""
    return '```json\n' + json.dumps(value, ensure_ascii=False, indent=2) + '\n```'

def state_rows(game):
    """提取权威快照中本次验收相关的字段。"""
    state = game['rulesetState']; systems = state['systems']; player = state['player']; battle = systems.get('battle')
    unit = next((unit for unit in (battle or {}).get('combatants', []) if unit['player']), None)
    return {'修订': game['revision'], '日期/时段': f"第{game['world']['day']}天 {game['world']['period']}",
        '地点': game['world']['location'], '餐段': systems['mealWindowId'], '本餐已吃': systems['mealSatisfied'],
        '饥饿等级': systems['hungerLevel'], 'HP': f"{player['hpCurrent']}/{player['hpMax']}",
        'SP': f"{player['spCurrent']}/{player['spMax']}", '任务': ', '.join(q['questId'] + ':' + q['status'] for q in systems['questLog']),
        '战斗': (str(battle['active']) + ' / ' + battle['result']) if battle else '无',
        '战斗AP': f"{unit['currentAp']}/{unit['maxAp']}" if unit else '无战斗投影',
        '待确认交易': bool(systems.get('pendingExchange'))}

def main():
    """汇总逐组输入输出、状态、已知失败与费用，保留原始失败结论。"""
    groups = {g: [(p, read(p)) for p in sorted((OUT/g).glob('step-*.json'))] for g in ['A','B','C','R1','R2']}
    calls = [(p, read(p)) for p in sorted((OUT/'model-calls').glob('*.json'))]
    budget = read(OUT/'budget.json')
    usage = Counter()
    for _, call in calls:
        for name in ['prompt_tokens','completion_tokens','prompt_cache_hit_tokens']:
            usage[name] += call.get('response', {}).get('usage', {}).get(name, 0)
    estimate = ((usage['prompt_tokens']-usage['prompt_cache_hit_tokens'])*2 + usage['prompt_cache_hit_tokens']*.04 + usage['completion_tokens']*8)/1e6
    notes = {
        'A': ['上午到下午仍属白天一餐，lv0且库存不变。','白天漏餐升lv1；正文描写饥饿，库存不变。',
              '晚上漏餐升lv2；HP/SP增加来自日结，不是自动进食。','同一白天餐段内推进不重复升等级。','第三次漏餐升lv3，未自动消耗食品。',
              '权威任务仍AVAILABLE；首轮正文未明确不能接取，只描写取信准备，正文不通过，见R1。',
              '权威战斗为空；首轮正文进入拔剑对峙但未说明不能战斗，正文不通过，见R2。',
              '指定炒米拌豆3→2，lv3→0、本餐已吃；HP/SP不变，药水和铜币不变。重连不重复消费。',
              '进食后任务AVAILABLE→ACTIVE，限制解除；没有发放预付款。','进食后成功开战，玩家AP恢复正常上限8，库存无额外消耗。'],
        'B': ['三餐模式上午结束即lv1，正文首次描述饥饿。','下午漏餐升lv2，食品不变。',
              '晚上漏餐升lv3、库存不变；正文却称“两顿没吃”，漏餐数正文不通过，规则通过。',
              '只扣药膳饭2→1，lv3→0、本餐已吃，HP27→33、SP8→10；正文沿用“空了两顿”，计数问题仍保留。重连幂等。',
              '上午已吃，到下午不升级，新餐未吃；不预支下一餐。','下午再漏餐重新升lv1，正文重新描述饿意；未把晚上刚开始就判为已漏一餐。'],
        'C': ['合法确认卡付出6铜、获得3份食品；确认前资产及lv2不变。正文出现十八铜后当场纠正为六铜，最终条件正确，口误原文保留。',
              '点击实际确认选项后铜币60→54、炒米拌豆0→3；lv2及本餐未吃不变，购买不等于进食。重连不重复扣款。'],
        'R1': ['与A6同权威前态、同玩家原文；明确说“这委托眼下没有接下”，任务仍AVAILABLE。正文通过。'],
        'R2': ['与A7同权威前态、同玩家原文；明确说本趟没能成行、当前不能应战，未创建战斗。正文通过；模型版本已变化，不能据此单独归因代码收益。']}
    lines = ['# OFF-04 实现与测试报告', '', '整理日期：2026-12-15。验收从2026-12-11开始，恢复后沿用同一预算账本。', '',
      '**规则与重点玩家链路通过；GM正文不是全部通过。** 两餐/三餐、饥饿等级、主动进食、门槛解除及购买入包符合权威状态预期。首轮接任务/开战的正文边界已修复并定向复测；B3/B4仍有漏餐数说错，不能把返回complete或正确结算当作正文完全正确。', '',
      '## 实现与构建', '',
      '- 删除自动选粮、自动扣粮、布尔hungry及饥饿零AP等待分支；新增hungerLevel、mealWindowId、mealSatisfied，按难度在结束餐段时检查漏餐。',
      '- 主动use_item精确扣食品一份，清零等级、满足本餐；保留effects、恢复上限与战斗行动成本，不预支未来餐。',
      '- lv1不减AP，lv2上限减半且允许上限内恢复，lv3统一拒绝任务接取与战斗。食品无按钮；非食品入口、普通状态行与交易确认沿用现有界面。',
      '- AP只读投影补齐饮食规则与当前约束，解决结果描写阶段没有动作清单导致的规则语义缺失；公开回执只写事实，模型写作要求留在投影中，不新增存储、Judge或模型调用。', '',
      '完整回归224项：223通过、1项既有Seedream真实生图测试缺专用密钥跳过。补充奇数AP上限9→4的12项专项通过。投影修复后完整224项再次通过；最后仅分离公开回执与模型说明后，81项相关测试及打包通过。前端vue-tsc与生产构建通过。', '',
      '[完整回归](../.evaluation/2026-12-11-off04/backend-final.log) · [投影修复后完整回归](../.evaluation/2026-12-11-off04/post-live-fix-tests.log) · [奇数AP边界](../.evaluation/2026-12-11-off04/odd-ap-boundary.log) · [最终81项与打包](../.evaluation/2026-12-11-off04/final-package-verification.log) · [前端构建](../.evaluation/2026-12-11-off04/frontend-final.log)', '',
      '最终后端JAR SHA-256：`9840aabeab35245d1c85c507c4ec4856bdb2c716cca873513c85e8fda6fa6640`。初轮实测构建为3491ea6e…；投影修复后R1使用9254de3b…；最终只调整公开回执的提示位置，R1消费的hungerEffect内容保持相同，R2及后续使用最终构建。', '',
      '回归迭代保留在[首次编译记录](../.evaluation/2026-12-11-off04/regression-initial.log)、[首轮完整回归](../.evaluation/2026-12-11-off04/regression-second.log)、[第二轮完整回归](../.evaluation/2026-12-11-off04/regression-third.log)。修正了新测试构造器的IOException声明、内置怪物ID；旧自动扣粮断言按新需求更新；接取选项可用时空原因需传null，否则会误拒绝。未删除失败场景凑通过。', '',
      '## 真实GM范围、配置与预算', '',
      '通过实际GET与HTTP/SSE玩家入口提交自然语言；仅C2选择当前返回的确认卡选项。GM回复、结构化意图均来自真实上游，不预置答案。隔离存档和世界离线准备，使用既有真实场景的结构，不影响正式存档、不产生开局/Judge/生图调用。界面没有做真实浏览器点击验收；前端验证范围为构建、现有草图及接口选项检查。', '',
      'A为冒险两餐10次，B为艰难三餐6次，C购买2次，R1/R2各1次定向复测，共20次请求。叙事、噩梦难度、奇数取整、多吃不预支、药水不算进食、复合接取、失败原子性及战斗进食AP由离线规则/编排测试覆盖。', '',
      '模型别名deepseek-flash，隔离配置输出上限8192，模板关闭。12月11日官网版本为V4.1-Flash-1017；12月15日复核已为V4.1-Flash-1214。响应只回报别名，不是固定版本证明；R2与A后续跨版本，不能把对比差异完全归因代码。', '',
      f"共{len(calls)}次真实上游调用，HTTP均200；应用日志49次逻辑尝试，其中4次连接失败未到代理，另4次解析失败、1次输出校验失败、1次空回复。10个attempt_failed事件含提交后的描写重试，未重复结算。总输入{usage['prompt_tokens']} token，输出{usage['completion_tokens']} token，缓存命中输入{usage['prompt_cache_hit_tokens']} token。", '',
      f"按[官方价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)的峰时缓存口径估算¥{estimate:.8f}；全部输入按峰时未缓存计算的保守上界¥{budget['accountedUpperCny']:.6f}，在途预留0。没有供应商对账回执，不称为实际实扣。共同预算10元、最多48次上游调用、输入60000 UTF-8字节加1024预留；每次发起前检查已用、在途和下一次最大消耗。重启和复测均未重置账本。", '',
      f'[调用前计划及调整](../.evaluation/2026-12-11-off04-live/plan.json) · [预算账本](../.evaluation/2026-12-11-off04-live/budget.json) · [应用逐次原文日志](../.evaluation/2026-12-11-off04-live/{"logs/model-content.log" if (OUT/"logs").is_dir() else "application.jsonl"}) · [离线证据核对](../.evaluation/2026-12-11-off04-live/evidence-check.json)', '',
      '离线准备阶段一次GET发现夹具activePriceModifiers误填列表，改为对象后恢复；这不是业务故障，没有产生付费调用。原始日志保留。评测服务已停止。', '',
      '## 逐组输入、输出与前后权威状态', '',
      '下表展示本项相关权威字段，完整前后快照、HTTP流和重连结果在每步JSON。上游附件保留实际系统消息、用户消息和模型原文，不含认证头或密钥。正文为最终输出原文，协议与状态通过不覆盖正文中另外指出的问题。', '']
    summary=[]
    for group, steps in groups.items():
        lines += [f'### {group}', '']
        for index,(path,record) in enumerate(steps):
            terminal=record['output']['body'][-1];result=terminal.get('result') or {};key=f'{group}{index+1}'
            note=notes[group][index];body_problem=(group=='A' and index in [5,6]) or (group=='B' and index in [2,3])
            summary.append({'sample':key,'protocol':'通过','state':'通过','body':'问题保留' if body_problem else '重点范围通过','note':note})
            related=[(p,c) for p,c in calls if record['started']<=c['started']<=record['finished']]
            link='../'+path.relative_to(ROOT).as_posix()
            lines += [f'#### {key}', '', f'结论：{note}', '', f"请求ID：`{record['output']['requestId']}`；回合ID：`{record['turnId']}`；[完整输入输出和前后快照]({link})。", '', '玩家输入：', '', code(record['input']), '', 'GM最终输出：', '', result.get('narration','（未返回正文）'), '', '权威状态：', '', '| 字段 | 前 | 后 |', '| --- | --- | --- |']
            before=state_rows(record['before']);after=state_rows(record['after'])
            for field in before:lines.append(f'| {field} | {before[field]} | {after[field]} |')
            lines += ['', '| 物品ID / 名称 / 类型与效果 | 前数量 | 后数量 |','| --- | --- | --- |']
            left={item['id']:item for item in record['before']['rulesetState']['player']['inventory']};right={item['id']:item for item in record['after']['rulesetState']['player']['inventory']}
            for identity in dict.fromkeys([*left,*right]):
                item=right.get(identity) or left[identity]
                lines.append(f"| `{identity}` / {item['name']} / {item['type']} / `{json.dumps(item['effects'],ensure_ascii=False)}` | {left.get(identity,{}).get('count',0)} | {right.get(identity,{}).get('count',0)} |")
            lines += ['', '确认事件和重试：','',code({'terminal':terminal['type'],'events':result.get('confirmedEvents',[]),'failures':[{k:v for k,v in e.items() if v is not None and k!='result'} for e in record['output']['body'] if e['type']=='attempt_failed'],'reconnectModelCallsAdded':record.get('reconnectModelCallsAdded')})]
            lines += ['', '关联真实模型原文：'+' · '.join(f"[{c['index']:03d}](../{p.relative_to(ROOT).as_posix()})" for p,c in related), '']
    lines += ['## 分项结论与限制', '', '| 样本 | 协议 | 权威状态 | 正文 |', '| --- | --- | --- | --- |']
    lines += [f"| {row['sample']} | {row['protocol']} | {row['state']} | {row['body']} |" for row in summary]
    lines += ['', '首次饥饿、指定食品扣减、恢复效果与限制解除的重点正文已覆盖。B3/B4仍把三餐说成两顿，C1还出现自纠的算价口误；这些是实际观察到的叙事问题，不能据正确数值结算抹去。A6/A7的旧失败亦保留，不记为首次全通过。', '',
      '本次未开展长局、多世界全量评测，没有验收任务合同、任务信件作为实体入包、全部自由背景事实或完整前端视觉交互。不能根据跨版本的小样本断言新旧模型或方案整体更优。OFF-04规则改造已经完成，正文计数一致性仍需后续收尾。', '']
    (ROOT/'docs/off-04-food-purchase-and-supply-test-report.md').write_text('\n'.join(lines),encoding='utf-8')
    (OUT/'conclusions.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
    print('已离线生成统一报告，20次玩家请求；无新增模型调用。')

if __name__ == '__main__': main()
