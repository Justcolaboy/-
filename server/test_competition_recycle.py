"""Exercise trial counters with isolated local databases only."""
import tempfile
import time
import unittest
import uuid
from contextlib import closing
from pathlib import Path

from server.public_trial import PublicTrial, TrialDenied


class TrialRecycleTest(unittest.TestCase):
    def test_same_database_retains_limits_but_new_instance_storage_does_not(self):
        with tempfile.TemporaryDirectory() as tmp:
            until = int(time.time()) + 300
            install = str(uuid.uuid4())
            path = str(Path(tmp) / "instance-a.sqlite3")
            first = PublicTrial(until, 1, path, per_install=1)
            token = first.issue({"installId": install})["token"]
            first.reserve_call("Bearer " + token)
            reopened = PublicTrial(until, 1, path, per_install=1)
            renewed = reopened.issue({"installId": install})["token"]
            with self.assertRaisesRegex(TrialDenied, "trial_quota"):
                reopened.reserve_call("Bearer " + renewed)
            recycled = PublicTrial(until, 1, str(Path(tmp) / "instance-b.sqlite3"), per_install=1)
            fresh = recycled.issue({"installId": install})["token"]
            recycled.reserve_call("Bearer " + fresh)

    def test_global_rejection_does_not_spend_install_quota(self):
        with tempfile.TemporaryDirectory() as tmp:
            trial = PublicTrial(int(time.time()) + 300, 1, str(Path(tmp) / "trial.db"), per_install=2)
            first = trial.issue({"installId": str(uuid.uuid4())})["token"]
            second_install = str(uuid.uuid4())
            second = trial.issue({"installId": second_install})["token"]
            trial.reserve_call("Bearer " + first)
            with self.assertRaisesRegex(TrialDenied, "trial_quota"):
                trial.reserve_call("Bearer " + second)
            with closing(trial.connection()) as db:
                row = db.execute("SELECT used FROM usage WHERE scope=?", (second_install,)).fetchone()
                self.assertIsNone(row)


if __name__ == "__main__":
    unittest.main()
