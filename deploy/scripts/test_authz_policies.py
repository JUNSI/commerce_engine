"""Verify the serialized mesh contract. This does not simulate an Istio deployment."""
import re
import runpy
import unittest
from pathlib import Path

import yaml


generator = runpy.run_path(str(Path(__file__).with_name("generate-authz-policies.py")))
directory = generator["DEFAULT_OUTPUT"]


def read(path):
    return yaml.safe_load(path.read_text(encoding="utf8"))


def allows(callee, caller, method, path):
    for rule in read(directory / f"{callee}-authz.yaml")["spec"]["rules"]:
        operation = rule["to"][0]["operation"]
        if rule["from"][0]["source"]["principals"] != [f"cluster.local/ns/default/sa/{caller}"]:
            continue
        route, = operation["paths"]
        pattern = re.escape(route).replace(r"\{\*\}", "[^/]+").replace(r"\*", ".*")
        if operation["methods"] == [method] and re.fullmatch(pattern, path):
            return True
    return False


class MeshPolicyTest(unittest.TestCase):
    def setUp(self):
        self.matrix = read(generator["REPO_ROOT"] / "contracts/mesh-operations.yaml")

    def test_complete_matrix_and_namespace_default(self):
        self.assertEqual(read(directory / "00-default-deny.yaml")["spec"], {"action": "ALLOW", "rules": []})
        self.assertEqual({p.name for p in directory.glob("*.yaml")},
                         {"00-default-deny.yaml"} | {f"{key}-authz.yaml" for key in self.matrix})
        for callee, callers in self.matrix.items():
            spec = read(directory / f"{callee}-authz.yaml")["spec"]
            self.assertEqual(spec["selector"], {"matchLabels": {"app": callee}})
            self.assertEqual(spec["action"], "ALLOW")
            expected = []
            for caller, grant in callers.items():
                for operation in grant["allow"]:
                    method, path = operation.split()
                    self.assertNotIn(path, ("*", "/*", "/{**}"))
                    expected.append({
                        "from": [{"source": {"principals": [f"cluster.local/ns/default/sa/{caller}"]}}],
                        "to": [{"operation": {"methods": [method], "paths": [path]}}],
                    })
            self.assertCountEqual(spec["rules"], expected)

    def test_unknown_caller_method_path_and_extra_segment(self):
        self.assertTrue(allows("order", "bff-web", "GET", "/orders/123"))
        self.assertFalse(allows("order", "unregistered", "GET", "/orders/123"))
        self.assertFalse(allows("order", "bff-web", "DELETE", "/orders/123"))
        self.assertFalse(allows("order", "bff-web", "GET", "/orders/123/private"))
        self.assertFalse(allows("order", "bff-web", "GET", "/actuator/env"))

    def test_auth_forward_is_not_verify_or_introspect(self):
        for caller in ("bff-pos", "bff-web", "admin-bff"):
            for path in ("/auth/forward", "/auth/verify", "/auth/introspect"):
                self.assertFalse(allows("auth-forwarder", caller, "POST", path))

    def test_payment_routes_stay_with_their_principals(self):
        rpc = "/com.deepcommerce.proto.payment.PaymentService/Refund"
        for caller, method, path in (("bff-web", "GET", "/payments/42"),
                                     ("bff-pos", "POST", "/payments/in-store"),
                                     ("bff-wechat", "POST", "/payments/wechat-prepay"),
                                     ("saga-orchestrator", "POST", rpc),
                                     ("admin-bff", "GET", "/admin/api/v1/payments/42")):
            for source in self.matrix["payment"]:
                self.assertEqual(allows("payment", source, method, path), source == caller)
        self.assertFalse(allows("payment", "saga-orchestrator", "POST", rpc.replace("Refund", "GetDetails")))
        self.assertFalse(allows("payment", "admin-bff", "POST", "/admin/api/v1/payments/42"))

    def test_stale_or_expanded_grants_fail_generation(self):
        grant = self.matrix["payment"]["bff-web"]
        for op in ("DELETE /payments/{*}", "GET /*", "POST /payments/in-store"):
            grant["allow"] = [op]
            with self.assertRaises(ValueError):
                generator["group_by_callee"](generator["load_dependencies"](), self.matrix)
        grant["allow"] = []
        grant["interface"] = "GET /something-else"
        with self.assertRaises(ValueError):
            generator["group_by_callee"](generator["load_dependencies"](), self.matrix)


if __name__ == "__main__":
    unittest.main()
