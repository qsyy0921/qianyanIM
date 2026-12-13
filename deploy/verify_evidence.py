"""Check local 006 reports and emit a compact, non-sensitive summary."""
import argparse
import json
import re
import zipfile
from build_services import TARGET, components
from services import HOME, ROLES
from runtime import digest

def batch(value):
    if not re.fullmatch('[a-f0-9]{8}',value): raise ValueError('expected report id')
    return value

def completed(tag,required):
    doc=json.loads((HOME/batch(tag)/'report.json').read_text(encoding='utf8'))
    rows=doc['results']
    assert doc['tag']==tag and 'failure' not in rows
    for key in ('baseline','restored','cleanup','after',*required):
        if key not in rows: raise ValueError('missing '+key)
    data={k:r['data'] for k,r in rows.items()}
    for host in ('app','data'):
        assert data['baseline'][host]['fingerprint']==data['after'][host]['fingerprint']
    for v in data.values():
        if isinstance(v,dict): assert not v.get('leaks',0)
    return data

def verify(full,special,cost):
    base=completed(full,('AC-03','AC-06','AC-11','AC-14','AC-15','B-07','final','G-08',
            'socialAudit','boundaryAudit','003-privacy','004-AC-03','005-AC-06'))
    assert base['G-08']['forward']['legacyRejected']
    assert base['AC-11']['elapsed']<=30000
    metrics=base['AC-14']['metrics']
    assert metrics['im_connections']==2 and metrics['ready_services']==6
    assert metrics['im_stored_messages']==base['AC-14']['stored']
    cases=completed(special,('denied','direct','group','lostHint','withoutGroups','withoutInbox',
         'withoutRealtime','staleMembership','authorization','pairRollback','cut-before','cut-after','safety'))
    assert cases['denied']['internal']==6 and cases['withoutRealtime']['delivered']==10
    assert cases['lostHint']['oneCopy']
    for item in ('withoutGroups','withoutInbox','withoutRealtime','pairRollback'):
        assert cases[item]['recovery']<=30000
    for name in ('cut-before','cut-after'):
        line=cases[name]
        assert line['change']['otherPidsStable']==5 and len(line['rows'])==1 and line['rows'][0]['events']==1
    trial=json.loads((HOME/f'compare-{batch(cost)}.json').read_text(encoding='utf8'))
    assert trial['restored'] and trial['complete']==dict(leaks=0,matching=32)
    assert trial['initial']['matching'] and trial['fallback']['counts']==trial['reupgrade']['counts']
    assert trial['upgrade']['counts']['messages']+32==trial['reupgrade']['counts']['messages']
    for version in ('005','006'):
        assert trial[version]['received']==trial[version]['writes']==30
    for role in ROLES:
        pair=trial['cycle-'+role]
        jar=TARGET/f'qianyan-{role}.jar'
        assert digest(jar)==pair['original']!=pair['candidate'] and min(pair['publish'],pair['rollback'])>0
        with zipfile.ZipFile(jar) as z:
            assert not any('FaultDataSource' in n or 'mybatis' in n or 'classes/db/' in n for n in z.namelist())
            assert {n.split('/')[-1].split('.')[0].split('$')[0] for n in z.namelist()
                    if n.startswith('BOOT-INF/classes/im/') and n.endswith('.class')}==components(role)
    print('Verified',full,special,cost,'six independent archives and release cycles')
    print('Full regression stages',len(base),'focused stages',len(cases))

if __name__=='__main__':
    cli=argparse.ArgumentParser(description=__doc__)
    for name in ('full','special','comparison'): cli.add_argument(name,type=batch)
    args=cli.parse_args()
    verify(args.full,args.special,args.comparison)
