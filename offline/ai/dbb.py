"""Offline DBB candidate matching; no account-state inference or writes."""
import re
import json
from urllib.parse import urlsplit
from reader import verify_bundle
from dbb_bulk import merged_catalog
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
    ('860798', '840798', 'Ruinous Ambition', 'REVIVED_MISSING_EFFECTS_REPORTED', (
        'https://bfrevive.net/bounty/', 'https://bfrevive.net/units/840798-miriam-elysia-s-steel/')),
    ('820628', '820568', "Antediluvian S'uhn", 'ORIGINAL_PAIR_REVIVED_IDS', (
        'https://bfrevive.net/units/820628-8-saerenthis/', 'https://bfrevive.net/units/820568-endless-abyss-tsovinar/',
        'https://e9wiki.com/bf/en/units/820568?skill=dbb-3820628')),
    ('820678', '830678', 'Beyond Human', 'ORIGINAL_PAIR_REVIVED_IDS', (
        'https://bfrevive.net/units/820678-8-galene/', 'https://bfrevive.net/units/830678-scraptech-vektor/',
        'https://e9wiki.com/bf/en/units/820678')),
)


def validate_catalog(entries):
    """Validate structure, not the truth of external citations."""
    require(isinstance(entries, (list, tuple)) and 0 < len(entries) <= 5000, 'catalog size')
    result, seen = [], set()
    for entry in entries:
        require(isinstance(entry, (list, tuple)) and len(entry) == 5, 'catalog entry')
        a, b, name, tier, sources = entry
        require(all(isinstance(x, str) and re.fullmatch('[1-9][0-9]{0,31}', x) for x in (a,b)) and a != b, 'catalog IDs')
        require(isinstance(name, str) and 0 < len(name.strip()) <= 200, 'catalog name')
        require(tier in ('ORIGINAL_PAIR_REVIVED_IDS','REVIVED_MISSING_EFFECTS_REPORTED'), 'catalog tier')
        require(isinstance(sources, (list,tuple)) and 2 <= len(sources) <= 10, 'catalog sources')
        require(all(isinstance(u,str) and len(u)<=2048 and urlsplit(u).scheme=='https' and urlsplit(u).hostname and not urlsplit(u).username for u in sources), 'catalog URLs')
        require(len(set(sources)) == len(sources), 'duplicate source')
        key = frozenset((a,b))
        require(key not in seen, 'duplicate pair')
        seen.add(key); result.append((a,b,name,tier,tuple(sources)))
    return tuple(result)


def load_catalog(path):
    with open(path, 'rb') as f:
        raw = f.read(2_000_001)
    require(len(raw) <= 2_000_000, 'catalog byte cap')
    return validate_catalog(json.loads(raw))


def match_bundle(before, after, grids, tables, *, synthetic=False, catalog=None):
    """Require the existing eight-table verification before matching current copies.

    Return grouped copy IDs rather than a quadratic list of combinations. A
    catalog candidate is not evidence of unlock, bond, availability or readiness.
    """
    inv = verify_bundle(before, after, grids, tables, synthetic=synthetic)
    def ids(name):
        header, *rows = tables[name]
        a, b = header.index('copy_id'), header.index('unit_id')
        require(all(re.fullmatch('[1-9][0-9]{0,31}', r[b]) or r[b] == '' for r in rows), 'invalid unit ID')
        return {r[a]: r[b] for r in rows}
    roster = ids('Current roster')
    require(roster == ids('Unit builds'), 'DBB roster/build identity mismatch')
    owned = {}
    for copy, unit in roster.items():
        owned.setdefault(unit, []).append(copy)
    pairs = []
    covered = set()
    for left, right, name, evidence, sources in validate_catalog(merged_catalog(CATALOG) if catalog is None else catalog):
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
        unknown_unit_id_copies=len(owned.get('', [])),
        uncovered_current_copies=sum(len(v) for k,v in owned.items() if k not in covered), pairs=pairs)
