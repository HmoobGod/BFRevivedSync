"""Offline DBB candidate matching; no account-state inference or writes."""
import re
from reader import verify_bundle
from staged import require

# Partial catalog: Revived IDs, separately labelled pairing evidence.
CATALOG = (
    ('820938', '820948', 'Vow of the Phillarm Cross',
     'ORIGINAL_PAIR_REVIVED_IDS', (
        'https://bfrevive.net/units/820938-serpent-legacy-hilda/',
        'https://bfrevive.net/units/820948-icy-steel-rene/',
        'https://bravefrontierglobal.fandom.com/wiki/List_of_Units_with_Elemental_Synergy')),
    ('860798', '810908', 'Helios Ascendant',
     'REVIVED_MISSING_EFFECTS_REPORTED', (
        'https://bfrevive.net/bounty/',
        'https://bfrevive.net/units/810908-gortius-elysia-s-crown/')),
)


def match_bundle(before, after, grids, tables, *, synthetic=False):
    """Require the existing eight-table verification before matching current copies.

    Return grouped copy IDs rather than a quadratic list of combinations. A
    catalog candidate is not evidence of unlock, bond, availability or readiness.
    """
    inv = verify_bundle(before, after, grids, tables, synthetic=synthetic)
    def ids(name):
        header, *rows = tables[name]
        a, b = header.index('copy_id'), header.index('unit_id')
        require(all(re.fullmatch('[1-9][0-9]{0,31}', r[b]) for r in rows), 'invalid unit ID')
        return {r[a]: r[b] for r in rows}
    roster = ids('Current roster')
    require(roster == ids('Unit builds'), 'DBB roster/build identity mismatch')
    owned = {}
    for copy, unit in roster.items():
        owned.setdefault(unit, []).append(copy)
    pairs = []
    covered = set()
    for left, right, name, evidence, sources in CATALOG:
        covered.update((left, right))
        a, b = sorted(owned.get(left, [])), sorted(owned.get(right, []))
        if not a and not b:
            continue
        pairs.append(dict(unit_ids=[left, right], copy_ids=[a, b], dbb=name,
            candidate_combinations=len(a)*len(b), evidence=evidence, sources=list(sources),
            ownership='BOTH_OWNED' if a and b else 'PARTNER_NOT_IN_CURRENT_SNAPSHOT',
            unlock='UNKNOWN', bond_level=None, golem_requirements='UNKNOWN',
            recommendation=('VERIFY_AVAILABLE_AND_BOND_STATE' if a and b and evidence == 'ORIGINAL_PAIR_REVIVED_IDS'
                            else 'CHECK_SOURCE_AND_AVAILABILITY')))
    return dict(generation=inv.generation, proof_scope=inv.proof_scope,
        catalog_coverage='PARTIAL', membership_at=inv.membership_at,
        uncovered_current_copies=sum(len(v) for k,v in owned.items() if k not in covered), pairs=pairs)
