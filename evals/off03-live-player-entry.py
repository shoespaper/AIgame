"""OFF-03 真实 GM 玩家入口验收，复用透明预算代理，不替换模型回复。"""

import argparse
from copy import deepcopy
from datetime import datetime, timezone
import json
from pathlib import Path
import time
from uuid import uuid4

import importlib.util

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location('off02_gateway', ROOT / 'evals/off02-live-player-entry.py')
gateway = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(gateway)
OUT = ROOT / '.evaluation/2026-12-11-off03-live'
gateway.OUT = OUT
read, save, api = gateway.read, gateway.save, gateway.api


def prepare():
    """复用已有真实场景建立十组隔离存档，保留同目标预算且不调用模型。"""
    if (OUT / 'manifest.json').exists(): raise RuntimeError('已有账本，禁止重置')
    manifest = {'created': datetime.now(timezone.utc).isoformat(), 'port': gateway.port(), 'proxyPort': gateway.port(), 'model': 'deepseek-flash', 'groups': {}}
    old = ROOT / '.evaluation/2026-12-11-off02-live'
    worldbook = read(old / 'worldbooks/off02_eval.json')
    worldbook['_meta']['world_name'] = 'off03_eval'
    worldbook['world_setting']['world_desc_hint'] += ' 渡口的阿芦是摆渡人，雇人检查上游旧水闸。药师杜衡经营药摊，解毒剂一份六枚铜币，只清除异常状态，不补血或法力。'
    save(OUT / 'worldbooks/off03_eval.json', worldbook)
    for group in ['D1','D2','D3','N1','N2','N3','N4','N5','N6','N7']:
        source = group if group in ['D1','D2','D3','N1'] else 'N1'
        envelope = read(old / source / 'fixture.json'); state = envelope['state']; game_id = 'off03-live-' + group.lower()
        envelope.update(gameId=game_id,worldId='off03_eval'); state.update(gameId=game_id,worldId='off03_eval',revision=0)
        state['worldState'].update(worldId='off03_eval',revision=0)
        systems = state['rulesetState']['systems'];npcs = systems['npcs']
        for id,name,kind in [('alu','阿芦','摆渡人'),('duheng','杜衡','药师')]:
            npc=deepcopy(npcs[0]);npc.update(npcId=id,name=name,type=kind);npcs.append(npc)
        player = state['rulesetState']['player']
        opening = envelope['timeline']['opening']['narration']
        if group == 'N2':
            player['inventory'][0]['count']=50
            state['worldState'].update(location='码头旅店门前',currentRegion='渡口')
            systems['questLog']=[{'questId':'inspect_old_sluice','title':'水涨前看清旧闸','region':'上游旧水闸','questGiverNpcId':'alu','goal':'查清旧闸堵塞与闸板绞盘情况后向阿芦回报','handInInstructions':'当面向阿芦回报','status':'AVAILABLE','objectives':[],'reward':{'experience':10,'copper':5,'rations':0,'potions':0},'generatedDay':1,'deadlineDays':1,'daysRemaining':0,'failureReason':''}]
            opening='阿芦已经发布了检查上游旧闸的委托，正等你答应。她说这趟活三十铜币，先付十枚，完成后再付二十枚。双方目前尚未交接钱款。'
        elif group in ['N3','N5']:
            player['inventory'][0]['count']=74
            state['worldState'].update(location='杜衡药摊',currentRegion='渡口')
            opening='杜衡在药摊前，解毒剂一份六枚铜币，每份可以清除异常状态，不恢复生命或法力。药是新到的，目前双方尚未交付。'
        elif group == 'N4': opening='你与何六在旧哨塔照看杜岩，杜岩愿意收下一些备用基础药水。药水仍在你的背包里。'
        elif group == 'N6':
            state['worldState'].update(location='阿岑药铺',currentRegion='石桥边镇')
            opening='你在阿岑药铺门前，镇东木桥离这里不远，沿街向东走就能到。没有谈妥的交易。'
        elif group == 'N7':
            player['inventory'][0]['count']=50
            opening='阿芦把十枚铜钱递到你手上，说先拿着买饼。剩下二十枚等检查旧闸回来再给。'
        envelope['timeline']={'opening':{'narration':opening,'options':['继续对话'],'receiptOnly':False}}
        save(OUT / 'saves' / (game_id+'.json'),envelope);save(OUT/group/'fixture.json',envelope)
        manifest['groups'][group]={'gameId':game_id,'steps':0,'sourceFixture':source}
    save(OUT/'manifest.json',manifest)
    save(OUT/'budget.json',{'limitCny':10,'dispatchCeilingCny':9.5,'maxCalls':50,'maxOutputTokens':8192,'maxInputUtf8Bytes':60000,'pricingSource':'https://api-docs.deepseek.com/zh-cn/quick_start/pricing/','peakCnyPerMillion':{'inputMiss':2,'inputHit':0.04,'output':8},'calls':[],'inFlightReserveCny':0,'accountedUpperCny':0})
    save(OUT/'plan.json',{'objective':'OFF-03 真实 GM 正文与权威事实一致性，3直执行+7自然语言','criteria':'草稿不展示和归档；只有实际结算才能描写收钱/扣药/回血；接任务不附带预付；取消和不足量不交付；世界变化不附赠资产；历史文字不补账；最终正文和选项以当前快照和事件为准','scope':'只模拟玩家HTTP/SSE操作，GM真实；隔离初始世界与存档离线预置；不产生开局/Judge/生图费用；不把本地预期发给GM','limits':'同目标50次调用上限，含协议纠错、失败重试、定向复测；每次最多8192输出，输入60000字节+1024预留；逐次核对已用+在途+下一次最坏消耗','worstCaseCny':9.3792,'estimatedCny':'约34至44次模型调用，常规预估低于2元；必须服从共同预算','pricingChecked':'2026-12-11官方Flash价格，按峰时输入未缓存2元/百万、缓存.04、输出8元/百万保守计费；实际时段计费仅作估算'})
    print('准备10组隔离夹具，0次付费调用；共用10元预算，最坏9.3792元。')


def operate(group, text, choice=None, reconnect=False):
    """按真实响应执行下一步；group 为样本，text 为实际原文，choice 为当前按钮类别。"""
    manifest=read(OUT/'manifest.json');game=manifest['groups'][group]['gameId'];number=manifest['port']
    before=api(number,'/api/games/'+game)['body'];payload={'expectedRevision':before['revision'],'playerInput':text,'locale':'zh-CN'}
    if choice:
        if choice in ['confirm','cancel']:
            prefix='confirm_npc_exchange' if choice=='confirm' else 'cancel_npc_exchange'
            selected=next(row for row in before['actionChoices'] if row['id'].startswith(prefix))
        else:
            item=next(item for item in before['rulesetState']['player']['inventory'] if item['name']==choice)
            selected=next(row for row in before['actionChoices'] if row['id']=='use_item:'+item['id'])
        payload['choiceId']=selected['id']
    turn=str(uuid4());record={'group':group,'started':datetime.now(timezone.utc).isoformat(),'turnId':turn,'input':payload,'before':before}
    record['output']=api(number,f'/api/games/{game}/narration/turns/{turn}',payload);record['after']=api(number,'/api/games/'+game)['body']
    if reconnect:
        calls_before=len(read(OUT/'budget.json')['calls']);record['reconnect']=api(number,f'/api/games/{game}/narration/turns/{turn}',payload)
        record['afterReconnect']=api(number,'/api/games/'+game)['body'];record['reconnectModelCallsAdded']=len(read(OUT/'budget.json')['calls'])-calls_before
    record['finished']=datetime.now(timezone.utc).isoformat()
    index=max((int(path.stem.split('-')[1]) for path in (OUT/group).glob('step-*.json')),default=0)+1
    save(OUT/group/f'step-{index:02}.json',record)
    manifest=read(OUT/'manifest.json');manifest['groups'][group]['steps']=index;save(OUT/'manifest.json',manifest)
    terminal=record['output']['body'][-1];reply=terminal.get('result') or {}
    print(json.dumps({'group':group,'terminal':terminal.get('type'),'needsInput':reply.get('needsInput'),'narration':reply.get('narration'),'events':reply.get('confirmedEvents'),'beforeRevision':before['revision'],'afterRevision':record['after']['revision']},ensure_ascii=False))


def main():
    """提供离线准备、隔离服务、玩家操作、状态与停止入口。"""
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('command',choices=['prepare','serve','operate','status','stop'])
    parser.add_argument('--group');parser.add_argument('--input',default='');parser.add_argument('--choice');parser.add_argument('--reconnect',action='store_true');args=parser.parse_args()
    if args.command=='prepare':prepare()
    elif args.command=='serve':gateway.serve()
    elif args.command=='operate':operate(args.group,args.input,args.choice,args.reconnect)
    elif args.command=='status':print(json.dumps(read(OUT/'budget.json'),ensure_ascii=False))
    else:api(read(OUT/'manifest.json')['proxyPort'],'/stop')


if __name__=='__main__':main()
