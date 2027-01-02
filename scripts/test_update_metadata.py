import json
import os
import sys
from types import SimpleNamespace

import pytest

os.environ.setdefault("GH_TOKEN", "test-dummy-token")

sys.path.insert(0, os.path.dirname(__file__))
import update_metadata  # noqa: I001
from update_metadata import summarize_check_runs  # noqa: I001


def test_single_null_conclusion():
    assert summarize_check_runs({"Jenkins": None}) == "success"

def test_all_null_conclusions():
    assert summarize_check_runs({"Jenkins": None, "CI": None}) == "success"

def test_empty_checks():
    assert summarize_check_runs({}) == "success"

def test_null_alongside_success():
    assert summarize_check_runs({"Jenkins": None, "CI": "success"}) == "success"

def test_null_alongside_failure():
    assert summarize_check_runs({"Jenkins": None, "CI": "failure"}) == "failure"

def test_null_alongside_timed_out():
    assert summarize_check_runs({"Jenkins": None, "CI": "timed_out"}) == "failure"

def test_null_alongside_cancelled():
    assert summarize_check_runs({"Jenkins": None, "CI": "cancelled"}) == "failure"

def test_all_success():
    assert summarize_check_runs({"Jenkins": "success", "CI": "success"}) == "success"

def test_one_failure():
    assert summarize_check_runs({"Jenkins": "failure", "CI": "success"}) == "failure"

def test_timed_out():
    assert summarize_check_runs({"Jenkins": "timed_out"}) == "failure"

def test_cancelled():
    assert summarize_check_runs({"Jenkins": "cancelled"}) == "failure"

def test_pending_conclusion():
    assert summarize_check_runs({"Jenkins": "pending", "CI": "success"}) == "pending"

def test_pending_takes_priority_over_success():
    assert summarize_check_runs({"A": "success", "B": "pending"}) == "pending"

def test_neutral_conclusion():
    assert summarize_check_runs({"Jenkins": "neutral"}) == "neutral"

def test_skipped_conclusion():
    assert summarize_check_runs({"Jenkins": "skipped"}) == "neutral"

def test_mixed_success_and_neutral():
    assert summarize_check_runs({"A": "success", "B": "neutral"}) == "neutral"

def test_failure_takes_priority_over_pending():
    assert summarize_check_runs({"A": "failure", "B": "pending"}) == "failure"


def run_update(monkeypatch, tmp_path, saved, github_checks):
    """Run update_metadata() on a record, with GitHub returning the given checks."""
    checks = [SimpleNamespace(name=name, conclusion=conclusion) for name, conclusion in github_checks.items()]
    repo = SimpleNamespace(
        default_branch="main",
        get_pull=lambda number: SimpleNamespace(merged=False, state="closed", head=SimpleNamespace(sha="abc")),
        get_commit=lambda sha: SimpleNamespace(get_check_runs=lambda: checks),
        get_branch=lambda name: SimpleNamespace(commit=SimpleNamespace(sha="def")),
    )
    monkeypatch.setattr(update_metadata, "g", SimpleNamespace(get_repo=lambda name: repo))

    file = tmp_path / "metadata.json"
    file.write_text(json.dumps({"pullRequestUrl": "https://github.com/jenkinsci/a-plugin/pull/1", **saved}))
    update_metadata.update_metadata(str(file))
    return json.loads(file.read_text())


@pytest.mark.parametrize("conclusion", ["failure", "success"])
def test_keeps_saved_checks_when_github_returns_none(monkeypatch, tmp_path, conclusion):
    saved = {"checkRuns": {"Jenkins": conclusion}, "checkRunsSummary": conclusion}
    result = run_update(monkeypatch, tmp_path, saved, {})
    assert result["checkRuns"] == {"Jenkins": conclusion}
    assert result["checkRunsSummary"] == conclusion
    assert result["pullRequestStatus"] == "closed"


def test_replaces_saved_checks_with_new_ones(monkeypatch, tmp_path):
    saved = {"checkRuns": {"Jenkins": "failure"}, "checkRunsSummary": "failure"}
    result = run_update(monkeypatch, tmp_path, saved, {"Jenkins": "success"})
    assert result["checkRuns"] == {"Jenkins": "success"}
    assert result["checkRunsSummary"] == "success"


def test_record_without_any_checks(monkeypatch, tmp_path):
    result = run_update(monkeypatch, tmp_path, {}, {})
    assert result["checkRuns"] == {}
    assert result["checkRunsSummary"] == "success"
