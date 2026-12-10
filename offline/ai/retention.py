"""Read-only retention advisory. Never emit deletion instructions or mutate a workbook."""
import json
from reader import verify_bundle
from staged import require
from dbb_report import capacity


def retention(before, after, grids, tables, *, pending_ids=None, archives=(), planned=(), limit=10_000_000, synthetic=False):
    """Caller supplies complete current literal bundle; None means pending state unknown.
    Archive tuples contain (pointer, grids, tables). Verify exact archived content;
    an archive is NOT proof that current inactive grids still have that content.
    """
    grids=tuple(grids)
    report=capacity(grids,planned,limit)
    verify_bundle(before,after,grids,tables,synthetic=synthetic)
    active={t['sheetId'] for t in json.loads(before)['tables']}
    live={g.id:g for g in grids}
    pending_known=pending_ids is not None
    pending=set() if not pending_known else set(pending_ids)
    require(all(type(i) is int and i in live for i in pending),'unknown pending grid')
    backed=set()
    for pointer, old_grids, old_tables in archives:
        old_grids=tuple(old_grids)
        verify_bundle(pointer,pointer,old_grids,old_tables,synthetic=synthetic)
        refs={t['sheetId'] for t in json.loads(pointer)['tables']}
        backed.update(g.id for g in old_grids if g.id in refs and live.get(g.id)==g)
    entries=[]
    for g in grids:
        if g.id in active or g.owner=='pointer': state='PROTECTED_ACTIVE'
        elif g.id in pending: state='PROTECTED_PENDING'
        elif not g.owner.startswith('stage:'): state='PROTECTED_OTHER'
        elif not pending_known: state='PROTECTED_PENDING_UNKNOWN'
        elif g.id in backed: state='ARCHIVE_VERIFIED_REVIEW_ONLY'
        else: state='PROTECTED_NO_VERIFIED_ARCHIVE'
        entries.append(dict(sheet_id=g.id,cells=g.rows*g.cols,state=state))
    report.update(pending_known=pending_known,grids=entries,delete_authorized=False)
    return report
