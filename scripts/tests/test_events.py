import json
import tempfile
import unittest
from pathlib import Path

from scripts.check_events import check


class EventContractsTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.path = self.root / "event.json"
        self.schema = json.loads(Path("contracts/events/order.created.v1.json").read_text(encoding="utf-8"))

    def reject(self, text):
        self.path.write_text(text, encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "event.json"):
            check(self.root)

    def test_empty_directory(self):
        with self.assertRaisesRegex(ValueError, "no event contracts"):
            check(self.root)

    def test_real_contract(self):
        self.path.write_text(json.dumps(self.schema), encoding="utf-8")
        self.assertEqual(1, check(self.root))

    def test_nested_schema_error(self):
        self.schema["properties"]["data"]["type"] = "invalid"
        self.reject(json.dumps(self.schema))

    def test_duplicate_key(self):
        self.reject('{"type":"object",' + json.dumps(self.schema)[1:])

    def test_missing_envelope(self):
        self.schema["required"].remove("id")
        self.reject(json.dumps(self.schema))

    def test_mismatched_event(self):
        self.schema["ce_type"] = "different"
        self.reject(json.dumps(self.schema))
