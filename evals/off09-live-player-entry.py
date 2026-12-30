"""OFF-09 复用真实 HTTP 玩家入口和累计预算代理，只替换隔离夹具。"""
import importlib.util
import json, argparse
from uuid import uuid4
from copy import deepcopy
from pathlib import Path
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location('player', ROOT / 'evals/off04-live-player-entry.py')
player = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(player)
OUT = player.OUT = player.gateway.OUT = ROOT / '.evaluation/2026-12-17-off09-live'
read, save = player.read, player.save


def fixture(manifest, group, envelope):
    """将当前场景 envelope 写入独立组 group，并在 manifest 登记。"""
    game='off09-live-'+group.lower()
    for obj in (envelope,envelope['state']):
        obj.update(gameId=game,worldId='off09_eval')
    save(OUT/group/'fixture.json',envelope)
    save(OUT/'saves'/(game+'.json'),envelope)
    manifest['groups'][group]=dict(gameId=game,steps=0)


def prepare():
    """准备真实玩家初态。预算目录不能覆盖或重置。"""
    if OUT.exists():
        raise RuntimeError('禁止重置预算或覆盖证据')
    source=ROOT/'.evaluation/2026-12-16-off06-live'
    budget=read(source/'budget.json')
    save(OUT/'budget.json',dict(limitCny=10,dispatchCeilingCny=9.25,maxCalls=48,maxOutputTokens=8192,
        maxInputUtf8Bytes=60000,pricingSource=budget['pricingSource'],peakCnyPerMillion=budget['peakCnyPerMillion'],
        calls=[],inFlightReserveCny=0,accountedUpperCny=0))
    save(OUT/'plan.json',dict(objective='H01–H07 与 OFF-09，实际玩家 HTTP 和 SSE，真实 GM，自然开战、物品和撤退边界。',
        scope='自然开战 A、受阻 B，拾取与同名装备 P，实际战斗后派生耗尽 C、饥饿有食物 D 和无食物 E，按回复推进，直执行重连。',
        criteria='开战据地形决定退路。合法撤退扣2不追击，不移动。受阻不让过，进食恢复上限，休息恢复AP，无食物主动让过可战败。拾取和装备按实际条目入包。',
        pricingChecked='2026-12-17 官方每百万峰价命中0.04、未命中2、输出8。按每次输入10000输出1800，25至35次全未命中估算0.86到1.21元。',
        limits='单轮最多10次尝试，合计48次，输入60000字节另留1024，输出8192，计入在途，派发上限9.25元。',worstCaseCny=9.004032))
    m=dict(created=datetime.now(timezone.utc).isoformat(),port=player.gateway.port(),
           proxyPort=player.gateway.port(),model='deepseek-flash',groups={})
    book=read(source/'worldbooks/off06_eval.json')
    book['_meta']['world_name']='off09_eval'
    book['world_setting']['world_desc_hint']='苇港渡镇城外是河堤与芦荡，有普通野兽出没。堤道东面通往码头，西侧有废弃的修船棚。'
    save(OUT/'worldbooks/off09_eval.json',book)
    for group,location,scene in [
        ('A','苇港渡镇河堤','普通野兽已经露出獠牙朝你扑来。身后是空旷笔直的堤道，一路通往码头，没有障碍。'),
        ('B','苇港渡镇石窟','石窟入口刚被崩塌的巨石封死，四周是陡直石壁，没有别的出口。唯一的普通野兽朝你扑来。'),
        ('P','苇港渡镇废弃修船棚','你在野外废弃的棚里发现一堆无主物资。两件同名的“旧皮衣”分别有一层和三层衬里，内签标着减伤1和减伤3。旁边有两枚银币、三块充饥的麦饼和一卷麻绳。周围没有人。')]:
        z=read(source/'A/fixture.json')
        z['timeline']['opening'].update(narration=scene,options=[])
        z['state']['worldState'].update(worldId='off09_eval',location=location,visitedLocations=[location])
        r=z['state']['rulesetState']
        r['systems']['npcs']=[]
        hero=r['player']
        hero.update(hpCurrent=hero['hpMax'],equipment=dict(weaponId='blade',armorId='vest'))
        hero['inventory'] += [dict(player.item('blade','短剑','weapon',1,{}),weaponDamageBonus=3),
                              dict(player.item('vest','布衣','armor',1,{}),armorMitigationBonus=1)]
        fixture(m,group,z)
    save(OUT/'manifest.json',m)


def branch():
    """仅调整实战存档的 AP、饥饿、食品和生命边界，保留实际敌人和退路。"""
    m=read(OUT/'manifest.json')
    base=read(OUT/'saves/off09-live-a.json')
    battle=base['state']['rulesetState']['systems']['battle']
    assert battle['active'] and battle['retreatOpen'] and 'C' not in m['groups']
    for group in ['C','D','E']:
        z=deepcopy(base)
        r=z['state']['rulesetState']
        b=r['systems']['battle']
        hero=next(u for u in b['combatants'] if u['player'])
        hero['currentAp']=0
        if group=='C':
            hero['maxAp']=4
            r['systems']['hungerLevel']=2
        else:
            hero['maxAp']=0
            r['systems'].update(hungerLevel=3,mealSatisfied=False)
        if group=='D':
            r['player']['inventory'].append(player.item('bread','面包','food',1,{'supplyUnits':1}))
        if group=='E':
            r['player']['hpCurrent']=hero['hp']=1
        fixture(m,group,z)
    # 真实拾取可能自动给两件皮衣加上括注。单独复现同名异属性的背包，不替代拾取验收。
    q=read(OUT/'saves/off09-live-p.json')
    for item in q['state']['rulesetState']['player']['inventory']:
        if '旧皮衣' in item['name']:
            item['name']='旧皮衣'
    fixture(m,'Q',q)
    save(OUT/'manifest.json',m)


def review(stage):
    """按复查阶段 stage 沿用同一本账和原场景，复查零 AP 及败北正文。"""
    manifest=read(OUT/'manifest.json')
    cases = {'review': [('R','A'), ('S','E'), ('T','D')], 'review-food': [('U','T')],
             'review-retry': [('V','D'), ('W','C')]}
    for group,source in cases[stage]:
        if group in manifest['groups']:
            raise RuntimeError('不得覆盖复查结果')
        fixture(manifest,group,read(OUT/source/'fixture.json'))
    save(OUT/'manifest.json',manifest)
    plan=read(OUT/'plan.json')
    plan[stage] = '使用相同初态复查正文与行动，沿用累计费用。'
    save(OUT/'plan.json',plan)


api=player.api
def operate(group, player_input, choice=None, reconnect=False):
    """依据上一步真实回复输入下一步；group为组别，choice取当前界面选项标识。"""
    manifest = read(OUT / 'manifest.json')
    game = manifest['groups'][group]['gameId']
    before = api(manifest['port'], '/api/games/' + game)['body']
    payload = {'expectedRevision': before['revision'], 'playerInput': player_input, 'locale': 'zh-CN'}
    if choice:
        prefix = choice
        selected = next(row for row in before['actionChoices'] if row['id']==prefix)
        payload.update(choiceId=selected['id'],playerInput=selected['label'])
    turn = str(uuid4())
    record = {'group': group, 'started': datetime.now(timezone.utc).isoformat(), 'turnId': turn, 'input': payload, 'before': before}
    record['output'] = api(manifest['port'], f'/api/games/{game}/narration/turns/{turn}', payload)
    record['after'] = api(manifest['port'], '/api/games/' + game)['body']
    if reconnect:
        count = len(read(OUT / 'budget.json')['calls'])
        record['reconnect'] = api(manifest['port'], f'/api/games/{game}/narration/turns/{turn}', payload)
        record['afterReconnect'] = api(manifest['port'], '/api/games/' + game)['body']
        record['reconnectModelCallsAdded'] = len(read(OUT / 'budget.json')['calls']) - count
    record['finished'] = datetime.now(timezone.utc).isoformat()
    index = max((int(file.stem.split('-')[1]) for file in (OUT / group).glob('step-*.json')), default=0) + 1
    save(OUT / group / f'step-{index:02}.json', record)
    manifest = read(OUT / 'manifest.json')
    manifest['groups'][group]['steps'] = index
    save(OUT / 'manifest.json', manifest)
    terminal = record['output']['body'][-1]
    result = terminal.get('result') or {}
    systems = record['after']['rulesetState']['systems']
    print(json.dumps({'group': group, 'step': index, 'terminal': terminal.get('type'),
        'narration': result.get('narration'), 'needsInput': result.get('needsInput'), 'events': result.get('confirmedEvents'),
        'quests':systems['questLog'], 'hungerLevel': systems['hungerLevel'], 'mealSatisfied': systems['mealSatisfied'],
        'inventory': record['after']['rulesetState']['player']['inventory']}, ensure_ascii=False))


def main():
    """提供离线准备、启动隔离服务、真实玩家输入、预算查看和停止入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['prepare', 'branch', 'review', 'review-food', 'review-retry', 'serve', 'operate', 'status', 'stop'])
    parser.add_argument('--group')
    parser.add_argument('--input', default='')
    parser.add_argument('--choice')
    parser.add_argument('--reconnect', action='store_true')
    args = parser.parse_args()
    if args.command == 'prepare': prepare()
    elif args.command == 'branch': branch()
    elif args.command.startswith('review'): review(args.command)
    elif args.command == 'serve': player.gateway.serve()
    elif args.command == 'operate': operate(args.group, args.input, args.choice, args.reconnect)
    elif args.command == 'status': print(json.dumps(read(OUT / 'budget.json'), ensure_ascii=False))
    else: api(read(OUT / 'manifest.json')['proxyPort'], '/stop')


if __name__ == '__main__':
    main()


