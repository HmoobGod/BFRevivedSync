"""Cross-language exact manifest parity using the fictional Java fixture."""
import json,sys
from staged import Grid,encode
from segmented_packed import plan_segmented

with open(sys.argv[1],encoding='utf-8') as f:
    fixture=json.load(f)
old=encode(fixture['old']).decode();expected=fixture['candidate']
plan,stats=plan_segmented(old,old,[Grid(*g) for g in fixture['grids']],{int(k):v for k,v in fixture['physical'].items()},fixture['target'],generation=expected['generation'],source=expected['source_sha256'],revision=expected['source_revision'],synthetic=True)
assert plan.pointer.rows[0][0]==encode(expected).decode(), 'Java/Python v5 manifest differs'
print('R156 Java/Python v5 manifest byte parity PASS',stats)
