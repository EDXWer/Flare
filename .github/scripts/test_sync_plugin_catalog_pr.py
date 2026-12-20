import base64
import io
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from sync_plugin_catalog_pr import (
    BOT_EMAIL,
    BOT_NAME,
    COMMIT_MESSAGE,
    PR_TITLE,
    git_auth_env,
    needs_branch_update,
    render_pr_body,
    summarize_changes,
    sync_pr,
)


def git(*args, cwd):
    return subprocess.check_output(["git", *args], cwd=cwd, text=True).strip()


def write_catalog(repo: Path, plugins: list) -> None:
    path = repo / "docs" / "plugins" / "index.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = {"schemaVersion": 1, "plugins": plugins}
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def make_plugin(plugin_id: str, name: str, version: str, updated_at: str, commit_sha: str) -> dict:
    return {
        "id": plugin_id,
        "name": name,
        "description": f"{name} plugin",
        "repository": f"https://github.com/example/{plugin_id}",
        "icon": f"https://raw.githubusercontent.com/example/{plugin_id}/{commit_sha}/assets/icon.png",
        "version": version,
        "updatedAt": updated_at,
        "commitSha": commit_sha,
    }


def init_repo_with_remote(temp_dir: Path, initial_plugins: list):
    remote = temp_dir / "remote.git"
    repo = temp_dir / "work"
    subprocess.check_call(["git", "init", "--bare", "--quiet", "-b", "master", str(remote)])
    subprocess.check_call(["git", "init", "--quiet", "-b", "master", str(repo)])
    git("config", "user.name", "Maintainer", cwd=repo)
    git("config", "user.email", "maintainer@example.com", cwd=repo)
    git("remote", "add", "origin", str(remote), cwd=repo)
    write_catalog(repo, initial_plugins)
    git("add", "docs/plugins/index.json", cwd=repo)
    git("-c", "commit.gpgsign=false", "commit", "-qm", "initial catalog", cwd=repo)
    git("push", "--quiet", "-u", "origin", "master", cwd=repo)
    return remote, repo


class FakeGh:
    def __init__(self, open_prs=None, create_url="https://github.com/flaresocialapp/Flare/pull/42", merge_error=None):
        self.open_prs = list(open_prs or [])
        self.create_url = create_url
        self.merge_error = merge_error
        self.calls = []

    def __call__(self, args, cwd, env):
        self.calls.append(list(args))
        if args[:2] == ["pr", "list"]:
            return json.dumps(self.open_prs)
        if args[:2] == ["pr", "create"]:
            return self.create_url + "\n"
        if args[:2] in (["pr", "edit"], ["pr", "close"]):
            return ""
        if args[:2] == ["pr", "merge"]:
            if self.merge_error is not None:
                raise subprocess.CalledProcessError(1, ["gh", *args], output="", stderr=self.merge_error)
            return ""
        raise AssertionError(f"Unexpected gh command: {args}")


class SyncPluginCatalogPrTest(unittest.TestCase):
    def test_summarize_changes_and_render_pr_body(self):
        before = {
            "schemaVersion": 1,
            "plugins": [
                make_plugin("dev.example.unchanged", "Unchanged", "1.0.0", "2026-11-01", "1" * 40),
                make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "2" * 40),
                make_plugin("dev.example.tieba", "贴吧", "0.2.0", "2026-12-04", "3" * 40),
            ],
        }
        after = {
            "schemaVersion": 1,
            "plugins": [
                make_plugin("dev.example.unchanged", "Unchanged", "1.0.0", "2026-11-01", "1" * 40),
                make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "4" * 40),
                make_plugin("dev.example.tieba", "贴吧", "0.2.0", "2026-12-19", "5" * 40),
                make_plugin("dev.example.reddit", "Reddit", "0.2.0", "2026-12-12", "6" * 40),
            ],
        }
        changes = summarize_changes(before, after)
        self.assertEqual(len(changes), 3)
        self.assertIn("知乎", changes[0])
        self.assertIn("`0.1.11` -> `0.3.0`", changes[0])
        self.assertIn("2026-12-12", changes[0])
        self.assertIn("贴吧", changes[1])
        self.assertIn("`0.2.0`", changes[1])
        self.assertIn("2026-12-19", changes[1])
        self.assertIn("5555555", changes[1])
        self.assertIn("Reddit", changes[2])
        self.assertIn("`none` -> `0.2.0`", changes[2])
        for line in changes:
            self.assertNotIn("Unchanged", line)

        body = render_pr_body(changes)
        for line in changes:
            self.assertIn(line, body)
        self.assertIn("auto-merge", body.lower())

    def test_git_auth_env_injects_scoped_basic_header_without_mutating_caller(self):
        base = {"PATH": "/usr/bin"}
        without_token = git_auth_env(None, base_env=base)
        self.assertEqual(without_token, {"PATH": "/usr/bin"})
        self.assertNotIn("GIT_CONFIG_COUNT", without_token)

        empty_token = git_auth_env("", base_env=base)
        self.assertNotIn("GIT_CONFIG_COUNT", empty_token)

        with_token = git_auth_env("secret-token-value", base_env=base)
        self.assertEqual(base, {"PATH": "/usr/bin"})
        self.assertEqual(with_token["GIT_CONFIG_COUNT"], "1")
        self.assertEqual(with_token["GIT_CONFIG_KEY_0"], "http.https://github.com/.extraheader")
        value = with_token["GIT_CONFIG_VALUE_0"]
        self.assertTrue(value.startswith("AUTHORIZATION: basic "))
        decoded = base64.b64decode(value.split(" ", 2)[2]).decode("utf-8")
        self.assertEqual(decoded, "x-access-token:secret-token-value")

    def test_noop_when_catalog_matches_head_and_no_open_pr(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)],
            )
            gh = FakeGh()
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)
            self.assertEqual(result, "noop")
            self.assertEqual(gh.calls, [["pr", "list", "--base", "master", "--head", "chore/update-plugin-catalog",
                                         "--state", "open", "--json", "number,url,title,body,autoMergeRequest"]])
            self.assertEqual(git("branch", "-a", cwd=remote), "* master")

    def test_closes_stale_pr_when_catalog_matches_head(self):
        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)],
            )
            gh = FakeGh(open_prs=[{
                "number": 77,
                "url": "https://github.com/flaresocialapp/Flare/pull/77",
                "title": PR_TITLE,
                "body": "old",
                "autoMergeRequest": None,
            }])
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)
            self.assertEqual(result, "closed_stale_pr")
            close_calls = [call for call in gh.calls if call[:2] == ["pr", "close"]]
            self.assertEqual(len(close_calls), 1)
            self.assertEqual(close_calls[0][:4], ["pr", "close", "77", "--delete-branch"])

    def test_creates_pr_and_enables_auto_merge_when_catalog_changed(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            master_head = git("rev-parse", "HEAD", cwd=repo)
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)])
            gh = FakeGh()
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)
            self.assertEqual(result, "created_pr")

            # Working tree stays on master and remote PR branch has a single clean commit on master.
            self.assertEqual(git("rev-parse", "HEAD", cwd=repo), master_head)
            remote_pr_oid = git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote)
            self.assertEqual(git("rev-parse", f"{remote_pr_oid}^1", cwd=remote), master_head)
            self.assertEqual(git("show", "-s", "--format=%an|%ae|%s", remote_pr_oid, cwd=remote),
                             f"{BOT_NAME}|{BOT_EMAIL}|{COMMIT_MESSAGE}")
            self.assertEqual(git("diff", "--name-only", f"{master_head}..{remote_pr_oid}", cwd=remote),
                             "docs/plugins/index.json")

            create_calls = [call for call in gh.calls if call[:2] == ["pr", "create"]]
            merge_calls = [call for call in gh.calls if call[:2] == ["pr", "merge"]]
            self.assertEqual(len(create_calls), 1)
            self.assertIn("--base", create_calls[0])
            self.assertIn("master", create_calls[0])
            self.assertIn("--head", create_calls[0])
            self.assertIn("chore/update-plugin-catalog", create_calls[0])
            self.assertIn(PR_TITLE, create_calls[0])
            self.assertEqual(merge_calls, [["pr", "merge", "--auto", "--merge", gh.create_url]])

    def test_skips_force_push_when_open_pr_already_matches_and_base_undiverged(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            updated = [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)]
            write_catalog(repo, updated)
            first_gh = FakeGh()
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=first_gh),
                "created_pr",
            )
            first_oid = git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote)
            created_body = first_gh.calls[1][first_gh.calls[1].index("--body") + 1]

            # Second run: open PR has autoMergeRequest=None -> no push, enables auto-merge.
            second_gh = FakeGh(open_prs=[{
                "number": 42,
                "url": first_gh.create_url,
                "title": PR_TITLE,
                "body": created_body,
                "autoMergeRequest": None,
            }])
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=second_gh),
                "up_to_date_pr",
            )
            self.assertEqual(git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote), first_oid)
            self.assertEqual([c for c in second_gh.calls if c[:2] == ["pr", "merge"]],
                             [["pr", "merge", "--auto", "--merge", first_gh.create_url]])
            self.assertEqual([c for c in second_gh.calls if c[:2] == ["pr", "edit"]], [])

            # Third run: autoMergeRequest already enabled -> skips pr merge too.
            third_gh = FakeGh(open_prs=[{
                "number": 42,
                "url": first_gh.create_url,
                "title": PR_TITLE,
                "body": created_body,
                "autoMergeRequest": {"enabledAt": "2026-12-20T00:00:00Z"},
            }])
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=third_gh),
                "up_to_date_pr",
            )
            self.assertEqual(git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote), first_oid)
            self.assertEqual([c for c in third_gh.calls if c[:2] == ["pr", "merge"]], [])

    def test_updates_open_pr_when_master_catalog_diverged_even_if_file_matches(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            updated = [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)]
            write_catalog(repo, updated)
            first_gh = FakeGh()
            sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=first_gh)
            first_oid = git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote)

            # Master advances with another catalog change (e.g. description tweak), then refresh produces same file.
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.2.0", "2026-12-01", "c" * 40)])
            git("add", "docs/plugins/index.json", cwd=repo)
            git("-c", "commit.gpgsign=false", "commit", "-qm", "master catalog change", cwd=repo)
            git("push", "--quiet", "origin", "master", cwd=repo)
            new_master = git("rev-parse", "HEAD", cwd=repo)

            write_catalog(repo, updated)
            second_gh = FakeGh(open_prs=[{
                "number": 42,
                "url": first_gh.create_url,
                "title": PR_TITLE,
                "body": "stale",
                "autoMergeRequest": {"enabledAt": "2026-12-20T00:00:00Z"},
            }])
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=second_gh)
            self.assertEqual(result, "updated_pr")
            new_oid = git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote)
            self.assertNotEqual(new_oid, first_oid)
            self.assertEqual(git("rev-parse", f"{new_oid}^1", cwd=remote), new_master)
            self.assertEqual(len([c for c in second_gh.calls if c[:2] == ["pr", "edit"]]), 1)

    def test_updates_open_pr_when_refreshed_catalog_differs(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.2.0", "2026-12-01", "b" * 40)])
            first_gh = FakeGh()
            sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=first_gh)
            first_oid = git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote)

            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "c" * 40)])
            second_gh = FakeGh(open_prs=[{
                "number": 42,
                "url": first_gh.create_url,
                "title": PR_TITLE,
                "body": "old body",
                "autoMergeRequest": None,
            }])
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=second_gh)
            self.assertEqual(result, "updated_pr")
            new_oid = git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote)
            self.assertNotEqual(new_oid, first_oid)
            edit_calls = [c for c in second_gh.calls if c[:2] == ["pr", "edit"]]
            self.assertEqual(len(edit_calls), 1)
            self.assertIn("`0.1.11` -> `0.3.0`", edit_calls[0][edit_calls[0].index("--body") + 1])

    def test_auto_merge_clean_status_warns_without_failing_but_auth_error_raises(self):
        for non_fatal in (
            "GraphQL: Pull request is in clean status (enablePullRequestAutoMerge)",
            "GraphQL: Auto merge is not allowed for this repository",
        ):
            with tempfile.TemporaryDirectory() as tmp:
                _, repo = init_repo_with_remote(
                    Path(tmp),
                    [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
                )
                write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)])
                gh = FakeGh(merge_error=non_fatal)
                stderr = io.StringIO()
                with patch("sys.stderr", stderr):
                    result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)
                self.assertEqual(result, "created_pr")
                self.assertIn("::warning::", stderr.getvalue())

        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)])
            gh = FakeGh(merge_error="HTTP 401: Bad credentials")
            with self.assertRaises(subprocess.CalledProcessError):
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)


if __name__ == "__main__":
    unittest.main()
