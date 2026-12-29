"""Recheck recorded Rapoo holdouts against the locked policy using the project's BGE worker.
No generation, writes only derived JSON and CSV to the evidence directory.
"""
import csv
import datetime as dt
import hashlib
import json
import subprocess
import sys
from bs4 import BeautifulSoup
from pathlib import Path

root = Path(__file__).resolve().parent
data = Path(sys.argv[1]).resolve() if len(sys.argv)>1 else root.parent/'output/知域GEO/雷柏检索学习-20261228'
def read(name):
    return json.loads((data/name).read_text('utf-8-sig'))
def sha(text):
    return hashlib.sha256(text.encode('utf-8')).hexdigest()
def stamp(value):
    return dt.datetime.fromisoformat(value.replace('Z','+00:00'))
def snapshot(row):
    return json.loads(row['snapshot'])
def embedding(passage):
    return passage.get('indexText') or passage['title']+'\n'+passage['text']
def at(question):
    return '为这个句子生成表示以用于检索相关文章：'+question
def verify():
    registry=read('盲测登记.json')
    assert hashlib.sha256((data/'盲测登记.json').read_bytes()).hexdigest()==(data/'登记.sha256').read_text('utf-8').split()[0]
    record=read('资料快照.json')
    assert sha(record['snapshot'])==record['digest']==registry['digest']
    plan=snapshot(record)
    parent=read('锁定旧方案69.json')
    assert parent['id']==registry['reference'] and parent['digest']==record['digest']
    assert parent['stageState']=='WAITING' and stamp(parent['finishedAt'])<stamp(registry['registered'])
    old=snapshot(parent)['draft']['passages']
    mid=snapshot(read('开放题首版.json'))['draft']['passages']
    source=(data/'官网产品页.html.raw').read_bytes()
    assert hashlib.sha256(source).hexdigest()==plan['facts'][0]['sha256']
    page=BeautifulSoup(source,'html.parser').get_text()
    def flattened(text):return ''.join(text.split())
    inputs=[embedding(p) for p in plan['corpus']+plan['baseline']+old+mid]
    pairs=[]
    previous=set()
    cases=[registry['pilot']]+registry['questions']
    for prefix in ['','回查组']:
        raw=read(prefix+'外部出题.json')
        drawn=json.loads(raw['response']['choices'][0]['message']['content'])['questions']
        assert len(drawn)==6 and raw['request']['model']=='qwen-plus'
        assert raw['parent']==read(prefix+'开放题首版.json')['id']
        assert stamp(raw['createdAt'])>stamp(read(prefix+'开放题首版.json')['finishedAt'])
        assert '雷柏' not in str(raw['request']) and '760' not in str(raw['request'])
        cases.extend(drawn)
    for i,question in enumerate(cases):
        lock=read(f'题{i:02d}方案.json')
        item=read(f'题{i:02d}结果.json')
        context=snapshot(lock)
        trial=snapshot(item)
        assert item['parentId']==lock['id'] and item['digest']==lock['digest']==registry['digest']
        assert item['question']==question and question not in lock['snapshot']
        assert stamp(lock['finishedAt'])<=stamp(item['startedAt'])
        assert stamp(registry['registered'])<stamp(item['startedAt'])
        assert item['live'] and item['independent'] and trial['similarity']<.95
        assert item['status']=='完成' and item['action'] in {'ACCEPT','KEEP','REVERT'}
        assert not context['result'] and not context['intent'] and not lock['calls']
        assert context['draft']==trial['draft'] and context['policy']==trial['policy']
        assert context['instruction']==trial['instruction']==plan['instruction']
        assert context['original']==trial['original']==plan['baseline']
        assert set(h['id'] for h in context['policy']['history'])==previous|{57,59,61,63,65,68}
        previous.add(item['id'])
        draft=json.dumps(trial['draft'],ensure_ascii=False,separators=(',',':'))
        assert sha(item['digest']+'\n'+draft)==lock['draftHash']==item['draftHash']
        assert all(p['key']==plan['target'] for p in trial['draft']['passages'])
        for f in trial['draft']['facts']:
            if f in plan['facts']:continue
            assert i>=19 and f['url']==plan['facts'][0]['url'] and f['sha256']==plan['facts'][0]['sha256']
            assert flattened(f['excerpt']) in flattened(page),f['id']
            assert any(f['excerpt'] in p['text'] for p in trial['draft']['passages'])
        inputs.extend(embedding(p) for p in trial['draft']['passages'])
        inputs.append(at(question))
        pairs.append((item,trial))
    inputs.append(at(plan['control']))
    unique=list(dict.fromkeys(inputs))
    real=Path.home()/'QMZY-GEO'/'real'
    cmd=[real/'encoder/Scripts/python.exe','-X','utf8',root/'server/src/main/resources/encode.py',real/'bge']
    enc=subprocess.run(cmd,input=json.dumps(unique).encode('utf-8'),stdout=subprocess.PIPE,timeout=120,check=True)
    vec=dict(zip(unique,json.loads(enc.stdout),strict=True))
    def rank(query,docs):
        qv=vec[at(query)]
        def score(p):
            return sum(a*b for a,b in zip(qv,vec[embedding(p)],strict=True))
        best=max(docs,key=score)
        items=sorted(plan['corpus']+[best],key=lambda x:(-score(x),x['key']))
        place=items.index(best)+1
        return place,items[:plan['k']],best if place<=plan['k'] else None
    def facts(doc,pool):
        if doc is None:return []
        reviewed=any(all(p[k]==doc[k] for k in ('key','url','kind','text')) for p in plan['candidate'])
        return sorted(f['id'] for f in pool if (reviewed and f in plan['facts']) or f['excerpt'] in doc['text'])
    results=[]
    for i,(item,trial) in enumerate(pairs):
        query=item['question']
        raw=trial['result']
        proposed=trial['draft']['passages']
        prior,oldhits,oldhit=rank(query,old if i<19 else mid)
        oldfacts=facts(oldhit,plan['facts'])
        shadow=read(f'题{i}旧版复核.json') if i>12 else None
        if shadow:
            assert shadow['id']==item['id'] and shadow['question']==query and shadow['model']==item['model']
            assert shadow['reference']==(69 if i<19 else 95)
            arm=shadow['pair']['after']
            assert prior==arm['position'] and oldhits==[h['passage'] for h in arm['hits']]
            assert shadow['pair']['before']['answer']['answer']==raw['before']['answer']['answer']
            if not shadow['calls']:
                reuse=raw['before'] if shadow['pair']['reused'] else raw['after']
                assert arm['answer']['answer']==reuse['answer']['answer']
        before,after=raw['before'],raw['after']
        for label,arm,docs in [('before',before,plan['baseline']),('after',after,proposed)]:
            pos,hits,hit=rank(query,docs)
            assert pos==arm['position'] and hits==[h['passage'] for h in arm['hits']],(item['id'],label,pos,arm['position'])
            assert rank(plan['control'],docs)[0]==raw['control'][label]
            assert arm['answer']['answer'].strip() and not arm['answer']['invalid']
        assert len({h['passage']['key'] for h in after['hits']})==plan['k']
        assert not (raw['control']['before']>plan['k']>=raw['control']['after'])
        if raw['reused']:
            assert before['answer']['answer']==after['answer']['answer'] and item['calls']==1 and item['action']=='KEEP'
        audit=raw.get('audit') or {}
        refs=audit.get('refs') or []
        newfacts=facts(hit,trial['draft']['facts'])
        if item['action']=='ACCEPT':
            assert audit.get('pass') and after['result']['supported'] and refs and set(refs)<=set(newfacts)
        results.append(dict(number=i,id=item['id'],parent=item['parentId'],question=query,decision=item['action'],
                       calls=item['calls'],model=item['model'],layout=trial['policy'].get('layout','原分段'),fingerprint=item['draftHash'],
                       before=before['position'],old=prior,after=after['position'],originalBrand=before['answer']['mentioned'],
                       finalBrand=after['answer']['mentioned'],originalRank=before['result']['rank'],finalRank=after['result']['rank'],
                       oldFacts=oldfacts,newFacts=newfacts,refs=refs,oldHit=oldhit,newHit=hit,reference=69 if i<19 else 95,
                       comparison=shadow['decision']['action'] if shadow else '',comparisonCalls=shadow['calls'] if shadow else 0,
                       comparisonText=shadow['pair']['after']['answer']['answer'] if shadow else '',
                       comparisonAudit=shadow['pair'].get('audit') if shadow else None,
                       sourceFacts=trial['draft']['facts'],
                       decisionReason=item['reason'],review=audit.get('reason'),beforeText=before['answer']['answer'],afterText=after['answer']['answer'],
                       control=raw['control']['after'],same=raw['reused'],similarity=trial['similarity'],
                       feedback=trial['policy']['candidates'][0]['feedback'],time=item['startedAt']))
    return results

if __name__=='__main__':
    result=verify()
    (data/'逐题核验.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),'utf-8')
    with (data/'检索学习逐题记录.csv').open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.writer(f)
        w.writerow('组别 题号 实验 冻结稿 题目 模型 请求次数 原稿检索 旧方案检索 本轮检索 前品牌 后品牌 前型号位次 后型号位次 旧入选原文 新入选原文 审核证据 动作 原因 复核说明 方案指纹 对照稿 对照结论 对照增量请求'.split())
        for r in result:
            w.writerow(['旧版校准' if not r['number'] else '千问开放二' if r['number']>18 else '千问开放一' if r['number']>12 else (r['number']-1)//4+1]+[
                '、'.join(r[k]) if isinstance(r[k],list) else r[k] for k in
                'number id parent question model calls before old after originalBrand finalBrand originalRank finalRank oldFacts newFacts refs decision decisionReason review fingerprint reference comparison comparisonCalls'.split()])
    cases=result[1:]
    print('Verified',len(cases),'holdouts, 1 separate calibration, baseline / reference / chosen Top 5',*[sum(x[k]<=5 for x in cases) for k in ('before','old','after')])
    for r in result:
        print(r['id'],r['decision'],r['before'],r['old'],r['after'],'old evidence',r['oldFacts'],'reviewed',r['refs'])
