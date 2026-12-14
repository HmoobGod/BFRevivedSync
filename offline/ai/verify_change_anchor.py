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
if __name__=='__main__': verify(sys.argv[1])
