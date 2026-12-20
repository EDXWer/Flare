import base64
import io
import json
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
    main,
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


def make_plugin(
    plugin_id: str,
    name: str,
    version: str,
    updated_at: str,
    commit_sha: str,
    icon_sha: str = "0" * 40,
) -> dict:
    return {
        "id": plugin_id,
        "name": name,
        "description": f"{name} plugin",
        "repository": f"https://github.com/example/{plugin_id}",
        "icon": f"https://raw.githubusercontent.com/example/{plugin_id}/{icon_sha}/assets/icon.png",
        "version": version,
        "updatedAt": updated_at,
        "commitSha": commit_sha,
    }


def make_pr(
    number: int,
    url: str,
    title: str = PR_TITLE,
    body: str = "",
    auto_merge=None,
    head_repo: str = "flaresocialapp/Flare",
    base_repo: str = "flaresocialapp/Flare",
) -> dict:
    return {
        "number": number,
        "html_url": url,
        "title": title,
        "body": body,
        "auto_merge": auto_merge,
        "head": {"repo": {"full_name": head_repo} if head_repo is not None else None},
        "base": {"repo": {"full_name": base_repo}},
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
        if args[:1] == ["api"] and len(args) >= 2 and args[1].startswith("repos/{owner}/{repo}/pulls?"):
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

        blank_count = git_auth_env("secret-token-value", base_env={"GIT_CONFIG_COUNT": ""})
        self.assertEqual(blank_count["GIT_CONFIG_COUNT"], "1")

    def test_noop_when_catalog_matches_head_and_no_open_pr(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)],
            )
            gh = FakeGh()
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)
            self.assertEqual(result, "noop")
            self.assertEqual(
                gh.calls,
                [["api", "repos/{owner}/{repo}/pulls?state=open&base=master&head={owner}:chore%2Fupdate-plugin-catalog"]],
            )
            self.assertEqual(git("branch", "-a", cwd=remote), "* master")

    def test_closes_stale_pr_when_catalog_matches_head(self):
        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)],
            )
            gh = FakeGh(open_prs=[make_pr(77, "https://github.com/flaresocialapp/Flare/pull/77", body="old")])
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)
            self.assertEqual(result, "closed_stale_pr")
            close_calls = [call for call in gh.calls if call[:2] == ["pr", "close"]]
            self.assertEqual(len(close_calls), 1)
            self.assertEqual(close_calls[0][:4], ["pr", "close", "77", "--delete-branch"])

    def test_ignores_cross_repository_fork_prs_and_never_arms_auto_merge_on_them(self):
        fork_pr = make_pr(
            999,
            "https://github.com/flaresocialapp/Flare/pull/999",
            title="Evil fork PR",
            body="malicious",
            head_repo="attacker/Flare",
        )
        # Case 1: Catalog matches HEAD -> fork PR must NOT be closed.
        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)],
            )
            gh = FakeGh(open_prs=[fork_pr])
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh),
                "noop",
            )
            self.assertEqual([c for c in gh.calls if c[:2] == ["pr", "close"]], [])

        # Case 2: Catalog changed, only fork PR present -> must create a new same-repo PR, never edit/merge fork PR.
        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)])
            gh = FakeGh(open_prs=[fork_pr])
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh),
                "created_pr",
            )
            self.assertEqual([c for c in gh.calls if c[:2] == ["pr", "edit"]], [])
            self.assertEqual(
                [c for c in gh.calls if c[:2] == ["pr", "merge"]],
                [["pr", "merge", "--auto", "--merge", gh.create_url]],
            )

        # Case 3: Fork PR listed ahead of legitimate same-repo PR -> must update/merge ONLY the same-repo PR.
        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)])
            legit_pr = make_pr(42, "https://github.com/flaresocialapp/Flare/pull/42", body="old")
            gh = FakeGh(open_prs=[fork_pr, legit_pr])
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh),
                "updated_pr",
            )
            edit_calls = [c for c in gh.calls if c[:2] == ["pr", "edit"]]
            merge_calls = [c for c in gh.calls if c[:2] == ["pr", "merge"]]
            self.assertEqual(len(edit_calls), 1)
            self.assertEqual(edit_calls[0][2], "42")
            self.assertEqual(merge_calls, [["pr", "merge", "--auto", "--merge", legit_pr["html_url"]]])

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

            # Second run with custom manually edited title/body: must NOT push or overwrite PR title/body, only enable auto-merge.
            second_gh = FakeGh(open_prs=[make_pr(42, first_gh.create_url, title="Custom title", body="Manual note", auto_merge=None)])
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=second_gh),
                "up_to_date_pr",
            )
            self.assertEqual(git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote), first_oid)
            self.assertEqual([c for c in second_gh.calls if c[:2] == ["pr", "merge"]],
                             [["pr", "merge", "--auto", "--merge", first_gh.create_url]])
            self.assertEqual([c for c in second_gh.calls if c[:2] == ["pr", "edit"]], [])

            # Unrelated commit on master must not trigger force-push either.
            (repo / "README.md").write_text("unrelated change\n", encoding="utf-8")
            git("add", "README.md", cwd=repo)
            git("-c", "commit.gpgsign=false", "commit", "-qm", "unrelated master commit", cwd=repo)
            git("push", "--quiet", "origin", "master", cwd=repo)

            third_gh = FakeGh(open_prs=[
                make_pr(42, first_gh.create_url, body=created_body, auto_merge={"merge_method": "merge"}),
            ])
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=third_gh),
                "up_to_date_pr",
            )
            self.assertEqual(git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote), first_oid)
            self.assertEqual([c for c in third_gh.calls if c[:2] == ["pr", "merge"]], [])
            self.assertEqual([c for c in third_gh.calls if c[:2] == ["pr", "edit"]], [])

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

            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.2.0", "2026-12-01", "c" * 40)])
            git("add", "docs/plugins/index.json", cwd=repo)
            git("-c", "commit.gpgsign=false", "commit", "-qm", "master catalog change", cwd=repo)
            git("push", "--quiet", "origin", "master", cwd=repo)
            new_master = git("rev-parse", "HEAD", cwd=repo)

            write_catalog(repo, updated)
            second_gh = FakeGh(open_prs=[make_pr(42, first_gh.create_url, body="stale", auto_merge={"merge_method": "merge"})])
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
            second_gh = FakeGh(open_prs=[make_pr(42, first_gh.create_url, body="old body", auto_merge=None)])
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

    def test_fetch_remote_branch_raises_on_transport_error_instead_of_treating_as_missing(self):
        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)])
            # Point origin at a nonexistent path to simulate transport/auth failure during remote inspection.
            git("remote", "set-url", "origin", str(Path(tmp) / "missing-remote.git"), cwd=repo)
            gh = FakeGh(open_prs=[make_pr(42, "https://github.com/flaresocialapp/Flare/pull/42", body="old")])
            with self.assertRaises(subprocess.CalledProcessError) as ctx:
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=gh)
            # Must fail during remote ls-remote/fetch before attempting to push or edit the PR.
            self.assertIn(ctx.exception.cmd[1], ("ls-remote", "fetch"))
            self.assertEqual([c for c in gh.calls if c[:2] in (["pr", "edit"], ["pr", "create"])], [])

    def test_recreates_remote_branch_even_if_stale_local_tracking_ref_exists(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.1.11", "2026-11-11", "a" * 40)],
            )
            updated = [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "b" * 40)]
            write_catalog(repo, updated)
            first_gh = FakeGh()
            sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=first_gh)
            # Fetch leaves refs/remotes/origin/chore/update-plugin-catalog in local repo; now delete branch on remote.
            git("fetch", "--quiet", "origin", "+refs/heads/chore/update-plugin-catalog:refs/remotes/origin/chore/update-plugin-catalog", cwd=repo)
            git("branch", "-D", "chore/update-plugin-catalog", cwd=remote)

            second_gh = FakeGh(open_prs=[make_pr(42, first_gh.create_url, body="old", auto_merge={"merge_method": "merge"})])
            result = sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=second_gh)
            self.assertEqual(result, "updated_pr")
            # Remote branch must have been recreated!
            self.assertTrue(git("rev-parse", "--verify", "refs/heads/chore/update-plugin-catalog", cwd=remote))

    def test_preserves_open_pr_when_refresh_fails_and_working_tree_matches_head(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)],
            )
            # First run succeeds and creates PR with 0.4.0.
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.4.0", "2026-12-20", "b" * 40)])
            first_gh = FakeGh()
            self.assertEqual(
                sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=first_gh),
                "created_pr",
            )
            first_oid = git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote)

            # Subsequent run fails to refresh zhihu, leaving working tree matching master (0.3.0).
            write_catalog(repo, [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)])
            second_gh = FakeGh(open_prs=[make_pr(42, first_gh.create_url, auto_merge={"merge_method": "merge"})])
            result = sync_pr(
                repo,
                "docs/plugins/index.json",
                "master",
                "chore/update-plugin-catalog",
                "tok",
                gh_runner=second_gh,
                failed_plugins=["dev.example.zhihu"],
            )
            self.assertEqual(result, "up_to_date_pr")
            self.assertEqual([c for c in second_gh.calls if c[:2] == ["pr", "close"]], [])
            self.assertEqual(git("rev-parse", "refs/heads/chore/update-plugin-catalog", cwd=remote), first_oid)

    def test_preserves_pending_plugin_update_during_partial_refresh_failure(self):
        with tempfile.TemporaryDirectory() as tmp:
            remote, repo = init_repo_with_remote(
                Path(tmp),
                [
                    make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40),
                    make_plugin("dev.example.tieba", "贴吧", "0.3.1", "2026-12-19", "b" * 40),
                ],
            )
            write_catalog(
                repo,
                [
                    make_plugin("dev.example.zhihu", "知乎", "0.4.0", "2026-12-20", "c" * 40),
                    make_plugin("dev.example.tieba", "贴吧", "0.4.0", "2026-12-20", "d" * 40),
                ],
            )
            first_gh = FakeGh()
            sync_pr(repo, "docs/plugins/index.json", "master", "chore/update-plugin-catalog", "tok", gh_runner=first_gh)

            # Next run: zhihu bumps to 0.4.1, tieba refresh fails and stays at master's 0.3.1 on disk.
            write_catalog(
                repo,
                [
                    make_plugin("dev.example.zhihu", "知乎", "0.4.1", "2026-12-21", "e" * 40),
                    make_plugin("dev.example.tieba", "贴吧", "0.3.1", "2026-12-19", "b" * 40),
                ],
            )
            second_gh = FakeGh(open_prs=[make_pr(42, first_gh.create_url, auto_merge={"merge_method": "merge"})])
            result = sync_pr(
                repo,
                "docs/plugins/index.json",
                "master",
                "chore/update-plugin-catalog",
                "tok",
                gh_runner=second_gh,
                failed_plugins=["dev.example.tieba"],
            )
            self.assertEqual(result, "updated_pr")
            pr_catalog = json.loads(git("show", "refs/heads/chore/update-plugin-catalog:docs/plugins/index.json", cwd=remote))
            by_id = {entry["id"]: entry for entry in pr_catalog["plugins"]}
            self.assertEqual(by_id["dev.example.zhihu"]["version"], "0.4.1")
            self.assertEqual(by_id["dev.example.tieba"]["version"], "0.4.0")

    def test_does_not_close_open_pr_on_refresh_failure_when_remote_branch_missing(self):
        with tempfile.TemporaryDirectory() as tmp:
            _, repo = init_repo_with_remote(
                Path(tmp),
                [make_plugin("dev.example.zhihu", "知乎", "0.3.0", "2026-12-12", "a" * 40)],
            )
            gh = FakeGh(open_prs=[make_pr(42, "https://github.com/flaresocialapp/Flare/pull/42")])
            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                result = sync_pr(
                    repo,
                    "docs/plugins/index.json",
                    "master",
                    "chore/update-plugin-catalog",
                    "tok",
                    gh_runner=gh,
                    failed_plugins=["dev.example.zhihu"],
                )
            self.assertEqual(result, "preserved_pr_on_refresh_failure")
            self.assertEqual([c for c in gh.calls if c[:2] == ["pr", "close"]], [])
            self.assertIn("::warning::", stderr.getvalue())

    def test_main_reads_refresh_report_and_passes_failed_plugins(self):
        with tempfile.TemporaryDirectory() as tmp:
            report = Path(tmp) / "refresh.json"
            report.write_text(json.dumps({"failed": ["dev.example.zhihu"]}), encoding="utf-8")
            with patch("sync_plugin_catalog_pr.sync_pr", return_value="noop") as sync_mock:
                code = main([
                    "--catalog", "docs/plugins/index.json",
                    "--base", "master",
                    "--branch", "chore/update-plugin-catalog",
                    "--refresh-report", str(report),
                ])
            self.assertEqual(code, 0)
            self.assertEqual(sync_mock.call_args.kwargs["failed_plugins"], ["dev.example.zhihu"])

    def test_main_prints_subprocess_stderr_on_called_process_error(self):
        error = subprocess.CalledProcessError(
            128,
            ["git", "push", "origin", "abc:refs/heads/chore/update-plugin-catalog"],
            output="",
            stderr="remote: permission denied\n",
        )
        stderr = io.StringIO()
        with patch("sync_plugin_catalog_pr.sync_pr", side_effect=error), patch("sys.stderr", stderr):
            code = main(["--catalog", "docs/plugins/index.json", "--base", "master", "--branch", "chore/update-plugin-catalog"])
        self.assertEqual(code, 128)
        self.assertIn("remote: permission denied", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
