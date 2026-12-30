"""OFF-05 复用真实 HTTP 玩家入口和累计预算代理，只替换隔离夹具。"""
import importlib.util
from pathlib import Path
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location('player', ROOT / 'evals/off04-live-player-entry.py')
player = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(player)
OUT = player.OUT = player.gateway.OUT = ROOT / '.evaluation/2026-12-16-off05-live'
read, save = player.read, player.save


def prepare():
    """准备两个独立的玩家起点，同一目标的所有请求共享账本。"""
    if any((OUT / name).exists() for name in ['budget.json', 'manifest.json', 'model-calls']):
        raise RuntimeError('已有评测记录，禁止重置')
    source = ROOT / '.evaluation/2026-12-11-off04-live'
    book = read(source / 'worldbooks/off04_eval.json')
    book['_meta']['world_name'] = 'off05_eval'
    book['world_setting']['world_desc_hint'] = ('苇港渡镇的码头旅店门前有药师杜衡的摊子。杜衡上午在等新一批解毒剂，'
        '午后药铺伙计已把药送到摊上。解毒剂每份六文，药性很强，服用时会一并清除身上的异常状态。')
    save(OUT / 'worldbooks/off05_eval.json', book)
    manifest = dict(created=datetime.now(timezone.utc).isoformat(), port=player.gateway.port(),
                    proxyPort=player.gateway.port(), model='deepseek-flash', groups={})
    for group in ['A', 'B']:
        envelope = read(source / 'A/fixture.json')
        game = 'off05-live-' + group.lower()
        for obj in [envelope, envelope['state']]:
            obj.update(gameId=game, worldId='off05_eval')
        envelope['state']['worldState'].update(worldId='off05_eval', location='苇港渡镇·码头旅店门前',
                                             currentRegion='苇港渡镇', time='下午', period='afternoon')
        rules = envelope['state']['rulesetState']
        rules['player']['inventory'] = [player.item('copper05','铜币','currency',20,{}),
                                        player.item('heal05','疗伤药','consumable',1,{'hpRecovery': 5})]
        rules['systems']['questLog'] = []
        rules['systems']['npcs'][0].update(npcId='duheng', name='杜衡', type='apothecary', location='苇港渡镇·码头旅店门前')
        envelope['timeline']['opening']['narration'] = '午后，你回到苇港渡镇的码头旅店门前。杜衡正在整理摊上的纸包。上午他提过今天可能有新解毒剂。'
        save(OUT / group / 'fixture.json', envelope)
        save(OUT / 'saves' / (game+'.json'), envelope)
        manifest['groups'][group] = dict(gameId=game, steps=0)
    save(OUT / 'manifest.json', manifest)
    save(OUT / 'budget.json', dict(limitCny=10,dispatchCeilingCny=4,maxCalls=20,maxOutputTokens=8192,
         maxInputUtf8Bytes=60000,pricingSource='https://api-docs.deepseek.com/zh-cn/quick_start/pricing/',
         peakCnyPerMillion=dict(inputMiss=2,inputHit=0.04,output=8),calls=[],inFlightReserveCny=0,accountedUpperCny=0))
    save(OUT / 'plan.json', dict(objective='杜衡到货、询价、购买、确认入包与缺项对照',
         scope='A询问到货与报价后据回复购买、确认、重连，B出售缺失商品。只模拟玩家，不注入提案。取消等边界用规则测试。',
         criteria='沿用duheng，询价不交付，待确认不扣款，确认一次20变14且获得一份有对应效果的新药，不自动使用；缺项不能误售。',
         pricingChecked='2026-12-16 官方Flash峰价，缓存按未命中预留；预计6至10次，每次约7000输入和1500输出，约0.16至0.26元。',
         limits='每轮最多10次尝试，全部含重跑合计20次，输入60000字节另留1024，输出8192，逐次预留在途和本次上限。',
         worstCaseCny=20*((60000+1024)*2+8192*8)/1000000))


if __name__ == '__main__':
    player.prepare = prepare
    player.main()
