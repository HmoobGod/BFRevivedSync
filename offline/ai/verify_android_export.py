"""Replay the Android export with the Python reference and compare raw Java plans."""
import json
import sys
from pathlib import Path
from zipfile import ZipFile

from staged import FileJournal, Grid, NAMES, digest, encode, plan, publish
from test_staged import Journal, Memory, fixture, large_fixture
from reader import verify_bundle


def verify_android_export(path):
    raw = path.read_bytes()
    tables = json.loads(raw)
    metadata = dict(tables["Metadata"][1:])
    revision = int(metadata["final_revision"])
    generation = "android-fixture"
    targets = {name: 100 + i for i, name in enumerate(sorted(NAMES))}
    grids = [Grid(targets[name], len(rows), len(rows[0]), f"stage:{generation}")
             for name, rows in tables.items()]
    grids.extend((Grid(1, 100, 30, "manual"), Grid(99, 1, 1, "pointer")))
    workbook_plan = plan(tables, grids, targets, 99, "", generation, digest(raw), revision)
    backend, journal = Memory(workbook_plan), Journal()
    result = publish(workbook_plan, backend, journal)
    assert backend.applied[-1] == workbook_plan.pointer
    assert publish(workbook_plan, backend, journal) == result
    assert len(set(backend.posts)) == len(backend.posts) == len(workbook_plan.chunks) + 1
    assert not any(sheet == 1 for sheet, _, _ in backend.cells)
    print(f"Verified {len(tables)} Android-generated tables, {metadata['membership_count']} current copies, "
          f"{len(workbook_plan.chunks)} RAW chunks, one pointer write, and a no-write restart.")
    return workbook_plan


def compare_plan(archive, prefix, expected):
    parts = {f'{i}.raw.json': chunk.body for i, chunk in enumerate(expected.chunks)}
    parts['pointer.raw.json'] = expected.pointer.body
    parts['fingerprint.txt'] = expected.fingerprint.encode('ascii')
    entries = [name for name in archive.namelist() if name.startswith(prefix + '/')]
    assert sorted(entries) == sorted(f'{prefix}/{name}' for name in parts), f'{prefix} receipt entries'
    for name, payload in parts.items():
        assert archive.read(f'{prefix}/{name}') == payload, f'{prefix}/{name} byte mismatch'
    print(f'Exact Python/Android Java {prefix} parity for {len(expected.chunks)} RAW chunks, pointer and fingerprint.')


def add_literal_probe(tables):
    tables['Equipment'][1][1] = '=literal 🙂 / \\ " \b\t\n\f\r\x01\u2028'


def verify_java_artifacts(picker, plan_archive, journal_path, tables):
    large = large_fixture()
    add_literal_probe(large[0])
    with ZipFile(plan_archive) as archive:
        compare_plan(archive, 'picker', picker)
        actual_pointer = json.loads(archive.read('picker/pointer.raw.json'))['data'][0]['values'][0][0]
        inventory = verify_bundle(actual_pointer, actual_pointer, picker.grids, tables, synthetic=True)
        print(f'Offline reader verified all eight Android fixture table digests, generation {inventory.generation}.')
        compare_plan(archive, 'rotation', plan(*large))

    small = fixture()
    add_literal_probe(small[0])
    expected = plan(*small)
    writes = len(expected.chunks) + 1
    state = {'plan': expected.fingerprint, 'next': writes, 'revision': expected.revision + writes, 'pending': False}
    assert FileJournal(journal_path).load() == state, 'Android journal state differs'
    assert journal_path.read_bytes() == encode({'state': state, 'sha256': digest(encode(state))}), 'journal bytes differ'
    print('Exact Python/Android Java private journal state and checksum parity.')


if __name__ == "__main__":
    android_plan = verify_android_export(Path(sys.argv[1]))
    if len(sys.argv) == 4:
        verify_java_artifacts(android_plan, Path(sys.argv[2]), Path(sys.argv[3]), json.loads(Path(sys.argv[1]).read_bytes()))
