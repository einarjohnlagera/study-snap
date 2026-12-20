"""Synthetic custody cases only; the hdiutil runner is always a stub."""
import contextlib
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest import mock

MODULE = Path(__file__).with_name("inspect_custody.py")
spec = importlib.util.spec_from_file_location("inspect_custody", MODULE)
custody = importlib.util.module_from_spec(spec)
spec.loader.exec_module(custody)


def digest(data):
    return hashlib.sha256(data).hexdigest()


class Result:
    def __init__(self, stdout, returncode=0):
        self.stdout, self.returncode = stdout, returncode


class CustodyTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.repo = self.root / "repo"
        self.repo.mkdir()
        self.volume = self.root / "volumes" / "EVAL"
        self.volume.mkdir(parents=True)
        (self.volume / ".metadata_never_index").write_text("")
        self.image = self.root / "disk.sparsebundle"
        self.key = self.volume / "arm-key.jsonl"
        self.key.write_bytes(b'{"arm":"A"}\n')
        self.key.chmod(0o600)
        self.packets = self.root / "packets"
        self.packets.mkdir()
        self.packet_bytes = b'{"question":"synthetic","nested":{"safe":"stratum"}}\n'
        (self.packets / "slice.jsonl").write_bytes(self.packet_bytes)
        self.workspace = self.root / "workspace"
        self.workspace.mkdir()
        (self.workspace / "slice.jsonl").write_bytes(self.packet_bytes)
        self.seal = self.root / "seal.json"
        self.seal.write_text(json.dumps({"armKeySha256": digest(self.key.read_bytes()),
                                         "armKeyFileName": self.key.name,
                                         "packetFiles": [{"name": "slice.jsonl",
                                                          "sha256": digest(self.packet_bytes), "lines": 1}]}))
        self.lock = self.root / "lock-record.json"
        self.lock.write_text("{}")
        self.layout = {"repo": str(self.repo), "volume": {"image": str(self.image), "mountpoint": str(self.volume)},
                       "private": [{"name": "arm-key", "path": str(self.key), "kind": "file",
                                    "insideVolume": True}],
                       "packets": [str(self.packets)], "scorerWorkspaces": [str(self.workspace)]}
        self.layout_path = self.root / "layout.json"

    def run_check(self, phase="scoring", *, mounted=False, info=None, returncode=0,
                  extra=(), include_seal=True):
        self.layout_path.write_text(json.dumps(self.layout))
        if info is None:
            info = "image-path: " + str(self.image) + "\n" if mounted else "No images attached\n"
        def runner(*args, **kwargs):
            return Result(info, returncode)
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = custody.main(["--layout", str(self.layout_path), "--phase", phase,
                                 *(["--seal", str(self.seal)] if include_seal else []),
                                 "--lock-record", str(self.lock),
                                 *extra], runner=runner, volumes_dir=str(self.volume.parent))
        return code, output.getvalue()

    def detached(self):
        self.key.unlink()

    def assertFails(self, expected, phase="scoring", **kwargs):
        code, output = self.run_check(phase, **kwargs)
        self.assertEqual(1, code, output)
        self.assertIn("FAIL " + expected, output)
        self.assertIn("FAILURES PRESENT", output)

    def test_valid_synthetic_generation_export_scoring_review_lock_open(self):
        for phase in ("generation", "export", "lock", "open"):
            code, output = self.run_check(phase, mounted=True)
            self.assertEqual(0, code, (phase, output))
        self.detached()
        for phase in ("scoring", "review", "lock"):
            code, output = self.run_check(phase)
            self.assertEqual(0, code, (phase, output))

    def test_empty_layout_fails_schema(self):
        self.layout = {}
        self.assertFails("layout schema", phase="generation")

    def test_minimum_check_count_is_enforced(self):
        with mock.patch.object(custody, "MIN_CHECKS", 1000):
            self.assertFails("minimum evidence", phase="generation", mounted=True)

    def test_empty_private_fails_every_phase(self):
        self.layout["private"] = []
        for phase in custody.ORDER:
            self.assertFails("private evidence present", phase=phase, mounted=phase not in ("scoring", "review"))

    def test_missing_packet_and_workspace_lists_fail(self):
        self.layout["packets"] = []
        self.assertFails("packet directories present", phase="export", mounted=True)
        self.layout["packets"] = [str(self.packets)]
        self.layout["scorerWorkspaces"] = []
        self.detached()
        self.assertFails("scorer workspaces present")

    def test_misspelt_inside_volume_refused(self):
        self.layout["private"][0]["inside_volume"] = True
        self.assertFails("layout schema")

    def test_unknown_top_and_volume_fields_refused(self):
        self.layout["typo"] = 1
        self.assertFails("layout schema")
        del self.layout["typo"]
        self.layout["volume"]["extra"] = 1
        self.assertFails("layout schema")

    def test_duplicate_names_refused(self):
        self.layout["private"].append(dict(self.layout["private"][0]))
        self.assertFails("layout schema")

    def test_inside_volume_item_still_present_while_scoring_fails_even_if_volume_reads_unmounted(self):
        # release-session test (ENG-56 audit): an inside-volume item that exists on disk during scoring is a leak
        self.assertFails("arm-key: unreachable")

    def test_key_not_flagged_inside_volume_fails(self):
        self.layout["private"][0]["insideVolume"] = False
        self.assertFails("arm-key: blind critical inside volume")

    def test_inside_volume_path_outside_mount_fails(self):
        outside = self.root / "plain"
        outside.write_bytes(b"x")
        outside.chmod(0o600)
        self.layout["private"][0]["path"] = str(outside)
        self.assertFails("arm-key: inside declared mount", phase="export", mounted=True)

    def test_inside_volume_symlink_outside_mount_fails(self):
        outside = self.root / "plain"
        outside.write_bytes(b"x")
        self.key.unlink()
        self.key.symlink_to(outside)
        self.assertFails("arm-key: inside declared mount", phase="export", mounted=True)

    def test_renamed_private_copy_fails_detached(self):
        data = self.key.read_bytes()
        self.detached()
        (self.workspace / "context.jsonl").write_bytes(data)
        self.assertFails("scorer workspace 1: no private byte copies")

    def test_private_hard_link_fails(self):
        link = self.workspace / "other.jsonl"
        os.link(self.key, link)
        self.assertFails("scorer workspace 1: no private hard links", phase="export", mounted=True)

    def test_unallowed_workspace_file_fails(self):
        self.detached()
        (self.workspace / "other.txt").write_text("unlisted")
        self.assertFails("scorer workspace 1: no unallowed workspace entries")

    def test_workspace_under_repo_fails(self):
        self.detached()
        self.layout["scorerWorkspaces"] = [str(self.repo)]
        self.assertFails("scorer workspace 1: outside repo")

    def test_second_attached_image_fails(self):
        self.detached()
        self.assertFails("no disk image attached", info="image-path: /synthetic/other.sparsebundle\n")

    def test_numbered_alternate_mount_fails(self):
        self.detached()
        (self.volume.parent / "EVAL 1").mkdir()
        self.assertFails("no numbered alternate mount")

    def test_hdiutil_failure_and_empty_output_are_unknown(self):
        self.detached()
        self.assertFails("volume UNMOUNTED", returncode=1)
        self.assertFails("volume UNMOUNTED", info="")

    def test_lock_mounted_before_record_fails(self):
        self.lock.unlink()
        self.assertFails("lock record before mounting", phase="lock", mounted=True)

    def test_open_without_lock_record_fails(self):
        self.lock.unlink()
        self.assertFails("lock record exists", phase="open", mounted=True)

    def test_forbidden_name_on_directory_fails(self):
        self.detached()
        (self.packets / "baseline").mkdir()
        self.assertFails("packets 1: no forbidden names")

    def test_cloud_path_on_workspace_fails(self):
        self.detached()
        cloud = self.root / "OneDrive" / "ws"
        cloud.mkdir(parents=True)
        self.layout["scorerWorkspaces"] = [str(cloud)]
        self.assertFails("scorer workspace 1: outside cloud sync")

    def test_private_directory_member_mode_fails(self):
        private_dir = self.volume / "receipts"
        private_dir.mkdir(mode=0o700)
        child = private_dir / "x"
        child.write_text("private")
        child.chmod(0o644)
        self.layout["private"].append({"name": "receipts", "path": str(private_dir),
                                       "kind": "dir", "insideVolume": True})
        self.assertFails("receipts: member mode", phase="export", mounted=True)

    def test_nested_forbidden_json_object_key_fails_but_value_does_not(self):
        self.detached()
        (self.packets / "slice.jsonl").write_text('{"safe":{"fixtureId":1}}\n')
        self.assertFails("packets 1: no forbidden JSON keys")
        (self.packets / "slice.jsonl").write_text('{"safe":"fixtureId"}\n')
        code, output = self.run_check()
        self.assertEqual(0, code, output)

    def test_missing_seal_fails_scoring(self):
        self.detached()
        self.seal.unlink()
        self.assertFails("seal metadata")

    def test_scoring_requires_at_least_one_seal_argument(self):
        self.detached()
        self.assertFails("scoring seals present", include_seal=False)

    def test_seal_outside_volume_required(self):
        self.detached()
        self.layout_path.write_text(json.dumps(self.layout))
        code, output = self.run_check(extra=("--seal", str(self.volume / "fake.json")))
        self.assertEqual(1, code)
        self.assertIn("FAIL seal metadata", output)


if __name__ == "__main__":
    unittest.main()
