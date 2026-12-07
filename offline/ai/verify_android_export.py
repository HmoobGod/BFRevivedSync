"""Exercise the original offline planner and publisher on an Android CI fixture."""
import json
import sys
from pathlib import Path

from staged import Grid, NAMES, digest, plan, publish
from test_staged import Journal, Memory


def main(path):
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


if __name__ == "__main__":
    main(Path(sys.argv[1]))
