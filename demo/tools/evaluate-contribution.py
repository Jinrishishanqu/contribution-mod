"""Small-server replay. Input quantities are accepted actions, not attempted clicks or machine output."""
import argparse, json, re, random, statistics
from pathlib import Path
from collections import Counter, defaultdict
from economy_scenarios import scenarios
ROOT=Path(__file__).resolve().parents[2]
SRC=ROOT/'code/src/main'
DATA=SRC/'resources/contribution'
JAVA=SRC/'java/cn/contribution'
REPORT=ROOT/'demo/reports'
CATALOG=json.loads((DATA/'cosmetics.json').read_text(encoding='utf8'))
PRICES=sorted(r['price'] for r in CATALOG)
FUN=[int(x) for x in re.findall(r'new Entry\(\s*"[^"]+",\s*"[^"]+",\s*(?:BASE|"minecraft:[^"]+"),\s*(\d+),',
        (JAVA/'items/FunItems.java').read_text(encoding='utf8'))]
TARGETS=(10,35,65,100,210,270)
CONFIG=(JAVA/'config/RewardConfig.java').read_text(encoding='utf8')
CYCLE=list(map(int,re.search(r'dailyCycleRewards = \{(.*?)\}',CONFIG)[1].split(',')))
MINIMUM=int(re.search(r'dailyRequiredSeconds = (\d+)',CONFIG)[1])
RAW=json.loads((DATA/'activity-rules.json').read_text(encoding='utf8'))
RULES={f'{action}/{key.split(":")[1]}':row for action in ['mine','premium','place','use','craft','event']
       for row in RAW[action] for key in row['ids']}
FIRMS=dict(zip('construction_landscaping mining_metallurgy energy_chemical processing_manufacturing technology_magic agriculture_forestry_livestock_fishery military_food_medicine circulation_services culture_education_livelihood'.split(),'sky deep fire mill red farm camp rail book'.split()))
SECTOR={**{v:k for k,v in FIRMS.items()},'rare':'mining_metallurgy'}
# full points, marginal twentieths, hourly credited ceiling, UTC daily credited ceiling
LIMITS={'INTERACTION':(1000,2,1500,3000),'BULK':(6000,4,9000,18000),
        'ENGINEERING':(12000,5,16000,40000),'EXPLORATION':(6000,5,8000,20000)}
PROFILES={
 '挂机':{},
 '敲钟压力':{'event/culture/bell':18000},
 '掘进':{'mine/stone':16000},
 '清下界岩':{'mine/netherrack':16000},
 '下界采矿':{'mine/netherrack':8000,'premium/ancient_debris':12},
 '石层采钻':{'mine/stone':3000,'premium/diamond_ore':32},
 '建筑':{'place/stone':1350,'place/oak_slab':400,'mine/stone':250},
 '红石工程':{'place/redstone_wire':460,'place/observer':150,'place/piston':130,'place/repeater':90,'place/hopper':100,'craft/observer':192},
 '农业':{'mine/wheat':1050,'place/wheat':1050,'event/entity/breed':35},
 '探索':{'event/explore/biome':6,'event/explore/structure':3,'event/collect/archaeology':6,'event/logistics/distance/elytra':20000000000,'event/entity/kill_hostile':100},
 '轻度协作':{'craft/hopper':96,'event/service/villager_trade':100,'event/modify/anvil_repair':5,'place/powered_rail':160},
 '刷怪上界':{'event/entity/kill_hostile':7200},
 '批量制作压力':{'craft/observer':64000},
 '高速放置压力':{'place/observer':18000},
}
def score(actions,phase,spent,carry):
    # One hour; split into three accepted batches to model game-day support independently.
    per_hour=defaultdict(int); out=[]; rock=[0,0]; ore=[0,0]
    for index in range(3):
        work=defaultdict(int)
        def credit(group,key,points):
            limit,rate,hour_cap,day_cap=LIMITS[group]
            before=per_hour[group]
            full=min(points,max(0,limit-before))
            units=20*full+(points-full)*rate
            if phase>=1:
                used=min(before,limit)*20+max(0,before-limit)*rate
                units=min(units,max(0,hour_cap*20-used))
            if phase>=2:
                units=min(units,max(0,day_cap*20-spent[group]))
            per_hour[group]+=points
            spent[group]+=units
            work[key]+=units
        for action,n in sorted(actions.items()):
            rule=RULES[action]
            qty=n*(index+1)//3-n*index//3
            count,carry[action]=divmod(carry[action]+qty,rule['unit_size'])
            sector=FIRMS[rule['industry'].split(':')[1]]
            group=rule['group']
            if action.startswith('event/entity/kill'):
                group='INTERACTION' if phase>=2 else 'BULK'
            dim=int(action in ('mine/netherrack','premium/ancient_debris'))
            prior=min(rock[dim]//(1+dim),ore[dim],6000)
            if action.startswith('premium/'):
                credit('BULK',sector,count)
                ore[dim]+=count*(rule['unit_value']-1)
            else:
                if action in ['mine/stone','mine/netherrack']: rock[dim]+=qty
                credit(group,sector,count*rule['unit_value'])
            credit('EXPLORATION','rare',min(rock[dim]//(1+dim),ore[dim],6000)-prior)
        out.append(dict(work))
    return out

def replay(roster,days,phase,seed=None,consume=False,tape=None):
    # Default sign-in once per active day. All ordinary sessions stay on one local date.
    rng=random.Random(seed)
    state=[dict(streak=0,carry=defaultdict(int),earned=0,bonus=0,paid=0,signin=0,cash=0,owned=0,spent=0,afford={}) for _ in roster]
    history=[]; trace=[]
    for day in range(days):
        daily=[defaultdict(int) for _ in roster]
        actions_today=[Counter() for _ in roster]
        baseline=[p['paid']+p['signin'] for p in state]
        sessions=[]
        for i,(name,hours,chance) in enumerate(roster):
            p=state[i]
            active=chance==1 or rng.random()<chance
            sessions.append(hours if active else 0)
            if not active or hours*3600<MINIMUM:
                p['streak']=0
            else:
                reward=CYCLE[p['streak']%len(CYCLE)]
                p['streak']+=1;p['signin']+=reward;p['cash']+=reward
        for hour in range(24):
            positions=[]; people=[]
            for i,(name,hours,chance) in enumerate(roster):
                # Daily sessions at 12:00 UTC, with stress workloads spread over all 24 h.
                online=((hour-12)%24)<sessions[i]
                role=rng.choice(name) if isinstance(name,list) else name
                actions=PROFILES[role] if online else {}
                if seed is not None:
                    factor=rng.uniform(.55,1.35)
                    actions={k:round(v*factor) for k,v in actions.items()}
                if tape is not None: actions_today[i].update(actions)
                batches=score(actions,phase,daily[i],state[i]['carry']) if actions else [{},{},{}]
                positions.append(batches)
                work=defaultdict(int)
                for batch in batches:
                    for firm,units in batch.items(): work[firm]+=units
                state[i]['earned']+=sum(work.values())
                people.append({k:min(20000,v) for k,v in work.items() if v})
            for b in range(3 if any(people) else 0):
                sectors=[defaultdict(int) for p in state]
                for i,batches in enumerate(positions):
                    for firm,units in batches[b].items(): sectors[i][SECTOR[firm]]+=units
                totals={s:sum(min(20000,p[s]) for p in sectors) for s in FIRMS}
                if max(totals.values())>=2000:
                    if len(history)==6:
                        for sector in FIRMS:
                            if sum(row[sector] for row in history)<2000:
                                for i,p in enumerate(sectors):state[i]['bonus']+=min(8000,p[sector])//4
                    history=(history+[totals])[-6:]
            incomes=[]
            for i,p in enumerate(state):
                due=(p['earned']+p['bonus'])//20000-p['paid']
                p['paid']+=due;p['cash']+=due
                signin=CYCLE[(p['streak']-1)%len(CYCLE)] if hour==12 and p['streak'] else 0
                incomes.append(due+signin)
                for price in TARGETS:
                    if p['signin']+p['paid']>=price:p['afford'].setdefault(price,day+1)
                if consume and hour==23 and p['owned']<len(PRICES) and p['cash']>=PRICES[p['owned']]:
                    cost=PRICES[p['owned']];p['cash']-=cost;p['spent']+=cost;p['owned']+=1
                assert p['cash']+p['spent']==p['signin']+p['paid']
            if seed is not None:trace.append([incomes,people])
        if tape is not None:
            tape.append([(p['paid']+p['signin']-baseline[i],actions_today[i]) for i,p in enumerate(state)])
    for p in state:
        del p['carry']
        p['bonus']=round(p['bonus']/20000,4)
        p['earned']=round(p['earned']/20000,4)
    return state,trace

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--no-output',action='store_true',help='print results without writing reports or traces')
    args=parser.parse_args()
    source=(JAVA/'industry/activity/ActivityGroup.java').read_text(encoding='utf8')
    for group,values in LIMITS.items():
        params=re.search(group+r'\(([^)]+)\)',source)[1].replace('_','')
        assert tuple(map(int,params.split(',')))==values
    for k in ('kill','kill_hostile'):
        assert RULES['event/entity/'+k]['group']=='INTERACTION'
    assert len(CATALOG)==len({r['key'] for r in CATALOG})==149
    assert [PRICES.count(n) for n in [100,210,270]]==[78,25,4]
    assert FUN==[40,45,60,65,65,65,50,55,60,40,45,50]
    assert sum(CYCLE)==105 and MINIMUM==600
    profiles={}
    for phase in range(3):
        levels={}
        for role in PROFILES:
            daily_hours=24 if role.endswith(('压力','上界')) else (1 if role=='挂机' else 2)
            p=replay([(role,daily_hours,1)],7,phase)[0][0]
            levels[role]={'hours':daily_hours,'work':p['earned'],'support':p['bonus'],'total':p['cash']}
        profiles[str(phase)]=levels
    for role in PROFILES:
        print(role,*[profiles[str(i)][role]['total'] for i in range(3)])
    roster=[(['红石工程','建筑','轻度协作'],2,.84),(['下界采矿','石层采钻','掘进','探索'],2,.65),(['挂机','农业','轻度协作'],1,.92)]
    results=[];traces=[];tapes=[]
    for seed in range(32):
        tape=[]
        group,trace=replay(roster,84,2,seed,False,tape)
        purchases,_=replay(roster,84,2,seed,True)
        assert all(p['cash']==q['cash']+q['spent'] for p,q in zip(group,purchases))
        results.extend(purchases)
        traces.append(trace)
        tapes.append(tape)
    summary={}
    for i,role in enumerate(['施工','采掘','轻量']):
        ps=results[i::3]
        summary[role]={k:round(statistics.median(p[k] for p in ps),2) for k in ['cash','paid','signin','spent','owned']}
        summary[role]['afford']={price:statistics.median(p['afford'][price] for p in ps) for price in TARGETS}
    assert profiles['2']['挂机']['total']==105
    assert profiles['2']['刷怪上界']['work']<=21 and profiles['2']['敲钟压力']['work']<=21
    assert profiles['2']['批量制作压力']['work']<=126 and profiles['2']['高速放置压力']['work']<=280
    assert profiles['2']['下界采矿']['work']>profiles['2']['清下界岩']['work']
    for role in ['掘进','下界采矿','农业','建筑','轻度协作','红石工程']:
        assert profiles['2'][role]['work']==profiles['0'][role]['work'],role
    # At 20 TPS about three complete game days per real hour without skipped nights.
    assert all(6<=p['afford'][100]<=12 for p in summary.values())
    assert all(10<=p['afford'][210]<=21 for p in summary.values())
    stress=scenarios(tapes,JAVA,CATALOG,FUN,CYCLE,RULES)
    print('SCENARIOS',json.dumps(stress,ensure_ascii=False))
    report=dict(shopTotal=sum(PRICES),permanentPrices=Counter(PRICES),physicalPrices=Counter(FUN),
                oneOfEach=sum(PRICES)+sum(FUN),profiles=profiles,days=84,seeds=32,median=summary,scenarios=stress)
    print('ECONOMY_PASS',summary)
    if args.no_output: return
    (REPORT/'contribution-economy.json').write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n',encoding='utf8')
    out=ROOT/'code/build/simulation'
    out.mkdir(exist_ok=True,parents=True)
    (out/'player-hours.json').write_text(json.dumps(traces,separators=(',',':')),encoding='utf8')
if __name__=='__main__':main()
