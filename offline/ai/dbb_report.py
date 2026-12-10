"""Local-only reporting over independently collected literal publication bundles."""
import argparse
import json
from dbb import match_bundle, load_catalog, CATALOG
from staged import Grid, require, Refused


def capacity(grids, planned, limit=10_000_000):
    """Conservative advisory; includes all allocated grids, never deletes anything."""
    require(type(limit) is int and limit > 0, 'capacity limit')
    grids = tuple(grids)
    require(all(isinstance(g,Grid) and type(g.id) is int and g.id>=0 and type(g.rows) is int and type(g.cols) is int and g.rows>0 and g.cols>0 for g in grids), 'capacity grid')
    require(len({g.id for g in grids}) == len(grids), 'duplicate grid')
    require(all(isinstance(p,(tuple,list)) and len(p)==2 and all(type(n) is int and n>0 for n in p) for p in planned), 'planned shape')
    used = sum(g.rows*g.cols for g in grids)
    extra = sum(r*c for r,c in planned)
    return dict(allocated=used, planned_additional=extra, budget=limit,
                projected=used+extra, remaining=limit-used-extra,
                decision='WITHIN_ADVISORY_BUDGET' if used+extra<=limit else 'STOP_AND_REVIEW',
                actual_provider_limit='UNKNOWN', deletes=0)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('bundle', help='JSON with before, after, grids and tables from literal reads')
    p.add_argument('--catalog', help='reviewed JSON array of five-field catalog entries')
    p.add_argument('--synthetic', action='store_true')
    args = p.parse_args()
    try:
        with open(args.bundle,'rb') as f:
            raw = f.read(100_000_001)
        require(len(raw)<=100_000_000, 'bundle input cap')
        b=json.loads(raw)
        report=match_bundle(b['before'],b['after'],[Grid(**g) for g in b['grids']],b['tables'],
                            synthetic=args.synthetic,catalog=load_catalog(args.catalog) if args.catalog else CATALOG)
        print(json.dumps(report,ensure_ascii=False,indent=2))
    except (Refused,ValueError,TypeError,KeyError,OSError,RecursionError) as e:
        p.exit(2,'DBB report refused: invalid or unverified input\n')

if __name__=='__main__':
    main()
