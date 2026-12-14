"""CI cross-language proof from fictional Java-generated ledger anchors."""
import json,sys
from change_reader import observe_anchor,verify_suffix
from staged import Grid

def verify(path):
    with open(path,encoding='utf-8') as f: fixture=json.load(f)
    def anchor(x):
        # Java foreground-schema fixture, fictional tracker only.
        t=fixture['tracker']; return observe_anchor(t,t,1,x['revision'],x['pointer'],[Grid(*g) for g in x['grids']],x['metadata'])
    old,new=anchor(fixture['prior']),anchor(fixture['end'])
    report=verify_suffix(old,new,new,enumerate(fixture['suffix'],old.rows+1))
    assert report['rows_read']==len(fixture['suffix']) and report['rows_read']>0
    print('R193 Java/Python exact anchor and suffix parity PASS:', report['rows_read'],'rows,',report['decoded_cell_bytes'],'decoded cell bytes')
    if 'java_delta' in fixture:
        from classified_changes import seed_reviewed,classify_interval
        from ledger_archive import HEADER
        checkpoint=seed_reviewed(old,[HEADER]+fixture['prefix'])
        def read_page(first,count):
            i=first-old.rows-1
            return list(enumerate(fixture['suffix'][i:i+count],first))
        classified=classify_interval(checkpoint,lambda:new,read_page)
        events=classified.report['changes'];java=json.loads(fixture['java_delta'])['Change events']
        assert java[0]==['ledger_row','category','entity_id','field','old_value','new_value','old_state','new_state','old_recorded_at','new_recorded_at','status','observation_id','recommendation_status']
        actual=[[str(e['ledger_row']),e['category'],e['entity_id'],e['field'],e['old']['value'] or '',e['new']['value'] or '',e['old']['state'],e['new']['state'],e['old']['recorded_at'] or '',e['new']['recorded_at'] or '',e['status'],e['observation_id'],''] for e in events]
        assert actual==java[1:], 'Java/Python classified event mismatch'
        assert classified.report['recommendations']==[] and classified.report['review_status']=='NOT_ACKNOWLEDGED'
        print('R204 Java/Python exact classified change-event parity PASS:',len(actual),'events')

if __name__=='__main__': verify(sys.argv[1])
