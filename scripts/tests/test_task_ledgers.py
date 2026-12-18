import io
import unittest
from graphlib import CycleError
from unittest.mock import patch

from scripts import check_task_ledgers as ledgers


class TaskLedgersTest(unittest.TestCase):
    def test_wave_ids_must_be_unique_across_waves(self):
        item = {"id": "W1-01", "name": "one", "status": "completed"}
        data = {"version": "2.0", "waves": [{"id": "W1", "tasks": [item]}]}
        self.assertEqual(ledgers.check_waves(data), 1)
        data["waves"].append({"id": "W2", "tasks": [item]})
        with self.assertRaisesRegex(ValueError, "duplicate"):
            ledgers.check_waves(data)

    def test_unknown_and_duplicate_edges(self):
        for edges in (["unknown"], ["B", "B"], "B"):
            with self.subTest(edges=edges), self.assertRaises(ValueError):
                ledgers.check_graph({"A": {"depends_on": edges}, "B": {}})

    def test_cycles_including_self_edges(self):
        for target in ("A", "B"):
            with self.subTest(target=target), self.assertRaises(CycleError):
                ledgers.check_graph({"A": {"depends_on": [target]}, "B": {"depends_on": ["A"]}})

    def test_p0_ids_and_acceptance_are_required(self):
        def task(key):
            return dict(id=key, title="title", scope="scope", requirements=["R"], files=["file"],
                        ce_modules=["module"], depends_on=[],
                        acceptance=[{"id": key + "-AC1", "criterion": "criterion"}])

        items = [task(f"P0-{i:02}") for i in range(1, 33)]
        data = {"schema_version": 1, "tasks": items}
        self.assertEqual(ledgers.check_p0(data)[1], 32)
        with self.assertRaisesRegex(ValueError, "exactly"):
            ledgers.check_p0(dict(data, tasks=items[:-1]))
        items[0]["acceptance"][0]["criterion"] = " "
        with self.assertRaisesRegex(ValueError, "invalid criterion"):
            ledgers.check_p0(data)

    def test_core_ranges_and_dependency_drift(self):
        graph = {"P0-01": set(), "P0-02": {"P0-01"}, "P0-03": {"P0-01", "P0-02"}}
        rows = ["| [P0-01](url) | title | P | 无 | note |",
                "| [P0-02](url) | title | P | 01 | note |",
                "| [P0-03](url) | title | P | 01～02 | note |"]
        source = "\n".join(rows)
        ledgers.check_core(source, graph)
        ledgers.check_core(source.replace("01～02", "02、01"), graph)
        for invalid in ("01", "01、01", "01、02、02", "02～01", "01、04"):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                ledgers.check_core(source.replace("01～02", invalid), graph)
        for invalid in (source + "\n" + rows[0], "\n".join(rows[1:])):
            with self.assertRaises(ValueError):
                ledgers.check_core(invalid, graph)

    @patch("sys.argv", ["check_task_ledgers.py"])
    @patch.object(ledgers.subprocess, "check_output", return_value=b'{"tasks":[]}')
    def test_wrong_reference_digest_fails(self, git):
        with patch("sys.stderr", new_callable=io.StringIO) as errors:
            self.assertEqual(ledgers.main(), 1)
            self.assertIn("unexpected P0 source digest", errors.getvalue())
        self.assertIn(ledgers.REFERENCE + ":" + ledgers.LEDGER, git.call_args.args[0])
