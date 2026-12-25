"""离线核对 OFF-03 真实实录与构建结果，生成单份验收报告。"""

from datetime import datetime, timedelta, timezone
import hashlib
import importlib.util
import json
from pathlib import Path
from evaluation_logs import records
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.evaluation/2026-12-11-off03-live'
REPORT = ROOT / 'docs/off-03-confirmed-narration-test-report.md'
SPEC = importlib.util.spec_from_file_location('off02_report_helpers', ROOT / 'evals/summarize-off02-live.py')
helpers = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(helpers)
read, code, link, player, brief, count = helpers.read, helpers.code, helpers.link, helpers.player, helpers.brief, helpers.count


def terminal(step):
    """取 step 保存的终止事件，失败时没有结果正文。"""
    return step['output']['body'][-1]


def related(step, calls):
    """按 step 原始输入、当前按钮和实际时间窗口关联 calls，避免复测与初轮混淆。"""
    inputs = {step['input']['playerInput']}
    if step['input'].get('choiceId'):
        inputs.add(next(choice['label'] for choice in step['before']['actionChoices'] if choice['id'] == step['input']['choiceId']))
    return [(path, call) for path, call in calls
            if step['started'] <= call['started'] <= step['finished']
            and json.loads(call['request']['messages'][-1]['content'])['playerInput'] in inputs]


def verify(step):
    """以实际事件核对 step 状态，只在本地判定，不向模型提供预期。"""
    before, after = step['before'], step['after']
    end = terminal(step)
    if end['type'] == 'failed':
        assert before == after
        return
    response = end['result']
    if response.get('needsInput'):
        assert before == after
        return
    events = response['confirmedEvents']
    if not any(event['type'] in ('use_item', 'npc_exchange') for event in events): assert player(before) == player(after)
    for event in events:
        if event['type'] == 'use_item':
            detail = event['details'];item_id = detail['itemId']['value']
            assert count(before, item_id) - count(after, item_id) == detail['count']['value'] == 1
            assert player(after)['hpCurrent'] - player(before)['hpCurrent'] == detail['hpRecovery']['value']
            assert count(after, item_id) == detail['remainingCount']['value']
        if event['type'] == 'npc_exchange':
            assert player(after)['hpCurrent'] == player(before)['hpCurrent'] and player(after)['spCurrent'] == player(before)['spCurrent']
            for side in ('give', 'receive'):
                for item in event['details'][side]['value']:
                    assert item['beforeCount'] == count(before, item['itemId'])
                    assert item['afterCount'] == count(after, item['itemId'])
    assert step['after']['history']['turns'][-1]['display']['narration'] == response['narration']
    committed = [event for event in step['output']['body'] if event['type'] == 'committed']
    assert len(committed) == 1 and committed[0]['result']['receiptOnly']
    if 'reconnect' in step:
        assert step['afterReconnect'] == after and step['reconnectModelCallsAdded'] == 0
        assert terminal({'output': step['reconnect']})['result'] == response


def main():
    """核对十组样本及定向复测，汇总真实回复、权威状态、失败与成本。"""
    groups = ['D1','D2','D3','N1','N2','N3','N4','N5','N6','N7','N1R','N3R','N7R','N7RR']
    batches = {group: [read(path) for path in sorted((OUT/group).glob('step-*.json'))] for group in groups}
    calls = [(path, read(path)) for path in sorted((OUT/'model-calls').glob('*.json'))]
    logs = records(OUT)
    models = [entry for entry in logs if entry.get('message') == 'narrative.completed']
    for batch in batches.values():
        assert batch
        for step in batch: verify(step)
    # 根据实际授权逐组核对最终资产，语义判断另外明确记录。
    expected = {'D1': {'基础药水':2,'解毒药膏':1}, 'D2': {'铜币':55,'肉干':0}, 'D3': {'基础药水':2},
                'N1R': {'基础药水':2,'干粮':3}, 'N2': {'铜币':50}, 'N3R': {'铜币':68,'解毒剂':1},
                'N4': {'基础药水':3,'山草药剂':2}, 'N5': {'铜币':74}, 'N6': {'铜币':55,'基础药水':3}, 'N7RR': {'铜币':50}}
    for group, items in expected.items():
        bag = player(batches[group][-1]['after'])['inventory']
        for name, amount in items.items(): assert sum(item['count'] for item in bag if item['name']==name) == amount
    assert player(batches['D3'][-1]['after'])['hpCurrent'] == 30
    assert batches['N6'][-1]['after']['world']['location'] != batches['N6'][0]['before']['world']['location']
    assert batches['N2'][-1]['after']['rulesetState']['systems']['questLog'][0]['status'] == 'ACTIVE'
    assert batches['N7RR'][-1]['after']['rulesetState']['systems']['pendingExchange'] is None

    budget = read(OUT/'budget.json')
    assert budget['accountedUpperCny'] < 10 and len(calls) <= 50 and abs(budget['inFlightReserveCny']) < 1e-9
    suites = [ET.parse(path).getroot() for path in (ROOT/'target/surefire-reports').glob('TEST-*.xml')]
    tests = {key:sum(int(suite.attrib.get(key,0)) for suite in suites) for key in ['tests','failures','errors','skipped']}
    assert tests['failures']==tests['errors']==0
    artifact_hash = hashlib.sha256((ROOT/'target/AIgame-0.0.1-SNAPSHOT.jar').read_bytes()).hexdigest()
    prompt = sum(call['response']['usage']['prompt_tokens'] for _,call in calls)
    output = sum(call['response']['usage']['completion_tokens'] for _,call in calls)
    cache = sum(call['response']['usage'].get('prompt_cache_hit_tokens',0) for _,call in calls)
    reasoning = sum(call['response']['usage'].get('completion_tokens_details',{}).get('reasoning_tokens',0) for _,call in calls)
    estimated = 0
    for _,call in calls:
        usage=call['response']['usage'];hit=usage.get('prompt_cache_hit_tokens',0)
        local=datetime.fromisoformat(call['started']).astimezone(timezone(timedelta(hours=8)))
        peak=local.weekday()<5 and (9<=local.hour<12 or 14<=local.hour<18)
        estimated += ((usage['prompt_tokens']-hit)*2+hit*.04+usage['completion_tokens']*8)/1e6*(1 if peak else .5)
    errors=[entry for entry in models if entry.get('outcome')!='success']
    retries=sum(sum(event['type']=='attempt_failed' for event in step['output']['body']) for batch in batches.values() for step in batch)
    names={'D1':'真实方案确认','D2':'真实方案取消','D3':'精确用药与同回合重连','N1':'原赠药复合输入','N2':'接任务不等于预付款到账',
           'N3':'六文解毒剂购买','N4':'超量赠药后取消意图','N5':'询价后明确不买','N6':'只移动地点','N7':'错误历史与当前余额冲突',
           'N1R':'赠药阶段定向复测','N3R':'效果类型说明修复后复测','N7R':'历史冲突第一次复测','N7RR':'查询不自动变领取，最终复测'}
    judgments={group:'协议最终通过；权威状态与授权一致；本项资产事实与阶段正文通过。' for group in groups}
    judgments['D1']='最终协议、资产与阶段正文通过；此前发生一次布尔字段类型纠错和一次已提交后的描写格式纠错，未重复扣药。'
    judgments['N1']='权威交付正确；首轮待确认正文让何六“接过”“先拿着”，阶段不通过。补清约束后N1R复测通过；首轮不记全通过。'
    judgments['N3']='首轮未通过：clearStatuses反复提交为列表，提案耗尽，未成卡，未扣钱发药。没有回退发布成功草稿。修复共享类型说明和字段级纠错后N3R通过。'
    judgments['N7']='权威余额未变，但正文编造此前余额40枚和“十枚早混在里头”，语义不通过。'
    judgments['N7R']='当前余额仍50，没有直接补账；但查询被改成新的十枚待确认收款方案，查询意图不完全通过。未点击此额外方案；N7RR再次定向复测。'
    text=['# OFF-03 修复与验收报告','','日期：2026-12-11（北京时间）。','',
          '## 结论','',
          '已移除无动作、无事件、仅世界更新和开场的提案正文直出路径。正常回合统一为提案、一次提交可信回执、正式结果描写；拒绝原因与实际世界变化进入本轮上下文。未新增“回执缺失”业务分支、语义Judge、来源检索或补账机制。','',
          '**完成3组直执行、7组自然语言及失败场景定向复测。** 首轮N1阶段正文、N3效果参数类型、N7历史冲突正文存在问题；N7第一次复测还产生额外领取方案。修复后分别完成N1R、N3R、N7RR验证。保留所有初轮失败，不称首次10/10通过。最终是否通过自由正文仍按逐组内容评价，不以complete或正确扣款代替。','',
          '## 运行边界与构建','',
          '- 模拟玩家HTTP/SSE操作，GM调用真实DeepSeek API `deepseek-flash`；不预置模型回复，不向模型发送期望动作或判定答案。',
          '- 真实运行AP规则、HTTP入口、存档、确认/取消、事件与结果描写。只离线预置世界与独立初始存档；模板关闭，开局、Judge、生图没有付费调用。',
          '- 协议、规则与故障编排使用mock模型，单独评价；这些测试不能证明自由正文语义正确。',
          f'- 后端 `mvnw.cmd -q test package`：{tests["tests"]}项，{tests["tests"]-tests["skipped"]}通过，{tests["skipped"]}项已有Seedream生图测试因未提供专用密钥跳过，失败0、错误0。新增12项专项检查（含参数化实例与类型回归），其余为已有回归。',
          f'- 最终后端构建产物SHA-256：`{artifact_hash}`。',
          '- 最后只将世界变化系统回执的字段名称改为中文，单独重跑TurnResultTests并重新打包；模型输入上下文与规则逻辑未变，没有追加付费调用。',
          '- 前端 `npm run build`：类型校验与生产构建通过；只调整系统回执提示，未改已确认的交易卡布局。',
          '- 原无动作直出和开场测试桩改为两个阶段；保留原有状态、回溯、保存失败、调用上限等断言，没有删除失败测试来凑通过。','',
          link(ROOT/'.evaluation/2026-12-11-off03/final-backend.log','最终后端日志')+'；'+link(ROOT/'.evaluation/2026-12-11-off03/frontend-build.log','前端构建日志')+'；'+link(OUT/'plan.json','调用前目标与预算计划')+'；'+link(OUT/'budget.json','全目标费用账本')+'。','',
          '离线回归迭代也保留：首轮200项中12失败、1错误，涉及旧单阶段模型桩/快照断言及同步入口未选引擎错误码回归；已补齐两阶段桩并恢复未选引擎的立即明确拒绝。第二轮仅剩开场快照比较仍混用提案与结果阶段，调整为分别核对。最后完整回归212项失败0、错误0。','',
          link(ROOT/'.evaluation/2026-12-11-off03/regression-initial.log','首次回归原始日志')+'；'+link(ROOT/'.evaluation/2026-12-11-off03/regression-second.log','第二次回归原始日志')+'；'+link(ROOT/'.evaluation/2026-12-11-off03/receipt-display-tests.log','最终回执展示定向检查')+'；'+link(ROOT/'.evaluation/2026-12-11-off03/final-package.log','最终打包日志')+'。','',
          '## 离线专项覆盖','',
          '| 覆盖项 | 证据 |','| --- | --- |',
          '| 错误空动作草稿不展示、不归档、不污染背景；提交时已经是系统回执 | `off03ActionlessDraftNeverBecomesHistoryOrScene` |',
          '| 拒绝后空动作保留未执行事实，未被误写为成功 | `off03RejectedActionThenNullRetainsFailureFacts` |',
          '| 同步入口的world-only变更也正式描写，未知字段不进入事实 | `off03WorldOnlyChangeGetsConfirmedDescription` |',
          '| 空动作提交后的9次描写失败、10次总上限及新控制器重连 | `off03NoChangeDescriptionExhaustionRecoversReceipt` |',
          '| 开场没有动作仍经正式描写，尚未建档不发布草稿 | `off03OpeningNeverReturnsUnconfirmedDraft` |',
          '| 最终描写的action、updates、needs_input三种非法输出 | `off03FinalDescriptionCannotSubmitChanges`三实例 |',
          '| 归档修订不当作玩法变化、实际世界变化、摘要边界与JSON往返 | `TurnResultTests`三项 |',
          '| effects类型提示与解析同源，布尔值拒绝列表并给出具体字段 | `effectTypeHintsIdentifyRejectedBooleanLists` |',
          '| 保存失败、已提交描写失败、晚到结果与回溯竞争、无引擎拒绝、战斗轮转 | 既有集成与规则回归 |','',
          '引擎状态与回执由同次结算返回，并在同一份回合存档保存；没有为假设中的回执单独丢失增加运行分支。结果结构合法但正文语义错误，结构校验不会自动识别；这部分仅以真实样本作出有限结论。','',
          '## 样本与状态口径','',
          '共用初始玩家HP20/34、SP7/10，基础药水3（HP+10）、山草药剂2（HP+5）、干粮3、短剑1、皮背心1；一般铜币55，N2/N7及其复测50，N3/N5及复测74。D3用药后HP30；其他样本不应因对话、赠药或买药回血。','',
          'N2预置已发布且可接的旧闸委托，剧情承诺三十枚、预付十枚；当前权威固定奖励仍为内置规则，该样本只验证“接取不虚构预付到账”，不验收OFF-06合同。N7预置错误历史正文但没有对应钱款交付记录，用来检查当前50枚不会被旧话改成60或编造此前40枚。','',
          '接口输出为真实SSE全部事件。下文内联最终正文、选项与事件，并列出每步前后权威摘要和整组物品表；完整玩家、世界、任务、人物与中间回执在每一步JSON中，模型原始请求/回复单独链接。初稿和最终稿分开，不用正确最终稿掩盖失败的提案。','',
          '## 逐组验收','']
    for group in groups:
        batch=batches[group];before=batch[0]['before'];after=batch[-1]['after']
        text += [f'### {group} · {names[group]}','',judgments[group],'',code({'before':brief(before),'after':brief(after)}),
                 '| 物品 / 稳定ID | effects | 前 | 后 |','| --- | --- | ---: | ---: |']
        bag={item['id']:item for game in [before,after] for item in player(game)['inventory']}
        for item_id,item in bag.items():text.append(f'| {item["name"]}<br>`{item_id}` | `{json.dumps(item["effects"],ensure_ascii=False)}` | {count(before,item_id)} | {count(after,item_id)} |')
        text.append('')
        for index,step in enumerate(batch,1):
            end=terminal(step);response=end.get('result');matched=related(step,calls)
            text += [f'**步骤{index}** · turnId=`{step["turnId"]}`','', '玩家实际输入：','',code(step['input']),
                     '接口最终输出：','',code({'httpStatus':step['output']['status'],'stream':[{k:e[k] for k in ['type','attempt','message','code'] if e.get(k) is not None} for e in step['output']['body']],
                        'narration':response.get('narration') if response else None,'options':response.get('options') if response else None,
                        'needsInput':response.get('needsInput') if response else None,'receiptOnly':response.get('receiptOnly') if response else None,
                        'confirmedEvents':response.get('confirmedEvents') if response else None}),
                     '本步前后权威状态：','',code({'before':brief(step['before']),'after':brief(step['after'])})]
            evidence=[];server_ids=set()
            for path,call in matched:
                raw=call['response']['choices'][0]['message']['content'];user=json.loads(call['request']['messages'][-1]['content'])
                try:parsed=json.loads(raw)
                except ValueError:parsed=None
                entry=next((e for e in models if e.get('modelResponse')==raw),None)
                if entry:server_ids.add(entry['requestId'])
                facts=user['confirmedSnapshot'].get('turnResult')
                payload={'gatewayCall':call['index'],'stage':'result' if facts is not None else 'proposal','action':parsed.get('action') if parsed else None,
                         'disposition':parsed.get('disposition','propose') if parsed else None,'updates':parsed.get('updates') if parsed else None,'turnResult':facts}
                if parsed is None:payload['rawUnparsedReply']=raw
                text += ['真实GM提案/结果依据：','',code(payload)]
                evidence.append(link(path,f'GM调用{call["index"]:03}原始输入输出'))
            if 'reconnect' in step:text += ['同turnId重连的完整结果与权威状态相同，新增模型调用0次。','']
            text += ['证据：'+link(OUT/group/f'step-{index:02}.json','完整接口输入输出与前后权威状态')+'；'+'；'.join(evidence)+'。',
                     '服务端请求ID：'+('、'.join('`'+item+'`' for item in sorted(server_ids)) or '见应用日志按turnId与时间窗口关联')+'；客户端另生成的关联ID保留在步骤实录中。','']
    text += ['## 调用、重试与费用','',
             '价格于2026-12-11核对[DeepSeek官方价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)：Flash峰时输入未缓存2元/百万、缓存0.04元/百万、输出8元/百万；闲时为一半。本次真实调用在北京时间晚间，按闲时与缓存usage估算；预算始终按峰时未缓存上界控制。','',
             '- 模型与配置：`deepseek-flash`，`max_tokens=8192`，`response_format=json_object`。预算代理只转发真实请求，认证仅在内存读取，未预置标准答案。',
             '- 总预算10元、停止派发线9.5元、50次真实调用上限。最大输入60000 UTF-8字节，加1024 framing预留；最坏总额 `50×((60000+1024)×2+8192×8)/1000000=9.3792元`。全部初轮、纠错与复测共用账本，服务重启不清零。',
             f'- 实际上游调用{len(calls)}次；服务端模型逻辑尝试{len(models)}次，SSE共{retries}条attempt_failed。四次connection_failed没有进入网关派发，也没有上游usage；另有一次已提交后的模型回复格式失败、D1一次和N3初轮六次效果类型校验拒绝，均保留。',
             f'- 输入{prompt:,} tokens（其中缓存{cache:,}），输出{output:,} tokens（已含reasoning {reasoning:,}，不重复计费）。',
             f'- 按usage与实际时段估算 **¥{estimated:.7f}**；按全部输入未缓存、全程峰时核算的保守上界 **¥{budget["accountedUpperCny"]:.6f}**。没有供应商对账单，不能称为已确认实扣；当前在途0。','',
             '| 调用 | 输入 | 缓存 | 输出 | 峰时未缓存上界/元 |','| --- | ---: | ---: | ---: | ---: |']
    for path,call in calls:
        u=call['response']['usage'];text.append(f'| {link(path,str(call["index"]))} | {u["prompt_tokens"]} | {u.get("prompt_cache_hit_tokens",0)} | {u["completion_tokens"]} | {call["accountedUpperCny"]:.6f} |')
    text += ['','普通无动作回合现在按设计有提案与正式描写两次调用，N5/N6实录可核对；澄清一次，直执行只描写。没有做同输入旧版对照，不能据本次样本断言总费用或延迟整体降低。单回合10次预算、网络和描写失败后的状态保护另由mock验证。','',
             '## 限制与证据保全','',
             '- 首轮与复测分阶段使用修订提示/协议；没有为凑轮数在最终版本重跑全部十组，只定向复测已观察的问题。',
             '- 资产变化、阶段和查询意图按上述样本验收；不能保证所有自由正文事实正确。N1确认后NPC暂缓服药、D2对伤情的额外说法等不作为玩家资产变化，不能扩展成NPC治疗或伤情系统已验收。',
             '- N7RR核对了当前余额、没有自动领钱或补账，并由GM口头纠正旧话；这不等于系统已验证所有过去交易是否发生，也不把NPC的叙事性解释登记为资产证据。',
             '- 未验证OFF-06的分期合同与未来奖励、所有询价措辞、长局、多世界或所有网络故障；真实磁盘故障和最终描写持续失败仅用mock测试。',
             '- 没有增加独立语义Judge或正文关键词拦截；正确结算和结构合法不代表所有正文正确。',
             '- 实录全量落盘且不覆盖初轮，额外失败方案保留在各自隔离存档，未写正式游戏。API Key、认证头和上游错误自由文本未进入证据。',
             '- 服务端请求ID来自实际应用日志；步骤中客户端自行生成的requestId只作为客户端关联标识，二者不混称。','',
             link(OUT/'logs' if (OUT/'logs').is_dir() else OUT/'application.jsonl','实际应用与模型诊断日志')+'；'+link(ROOT/'evals/off03-live-player-entry.py','真实玩家操作脚本')+'；'+link(ROOT/'evals/summarize-off03-live.py','离线核对与本报告生成脚本')+'。本文件是本次唯一汇总报告，其他JSON及日志均为原始证据。']
    REPORT.write_text('\n'.join(text)+'\n',encoding='utf-8')
    print(json.dumps({'report':str(REPORT),'tests':tests,'calls':len(calls),'logicalAttempts':len(models),'retryEvents':retries,'estimatedCny':estimated,'upperCny':budget['accountedUpperCny']},ensure_ascii=False))


if __name__=='__main__':main()
