"""Synchronize refreshed docs/plugins/index.json updates via a single auto-merge PR."""

from __future__ import annotations

import argparse
import base64
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path
from typing import Callable, Dict, List, Optional
from urllib.parse import quote


PR_TITLE = "chore(plugin): update plugin catalog versions"
COMMIT_MESSAGE = "chore(plugin): update plugin catalog versions"
BOT_NAME = "github-actions[bot]"
BOT_EMAIL = "41898282+github-actions[bot]@users.noreply.github.com"
AUTO_MERGE_NON_FATAL_HINTS = (
    "clean status",
    "auto merge is not allowed",
    "auto-merge is not allowed",
    "auto merge is not enabled",
    "auto-merge is not enabled",
    "already enabled",
)


def _git_bytes(
    *args: str,
    cwd: Path,
    env: Optional[Dict[str, str]] = None,
    check: bool = True,
) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["git", *args],
        cwd=cwd,
        env=env,
        capture_output=True,
        check=check,
        timeout=120,
    )


def _git_text(
    *args: str,
    cwd: Path,
    env: Optional[Dict[str, str]] = None,
    check: bool = True,
) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["git", *args],
        cwd=cwd,
        env=env,
        text=True,
        capture_output=True,
        check=check,
        timeout=120,
    )


def _default_gh_runner(args: List[str], cwd: Path, env: Dict[str, str]) -> str:
    result = subprocess.run(
        ["gh", *args],
        cwd=cwd,
        env=env,
        text=True,
        capture_output=True,
        check=True,
        timeout=120,
    )
    return result.stdout


def git_auth_env(
    token: Optional[str],
    base_env: Optional[Dict[str, str]] = None,
) -> Dict[str, str]:
    env = dict(os.environ if base_env is None else base_env)
    if not token:
        return env
    count = int(env.get("GIT_CONFIG_COUNT", "0"))
    encoded = base64.b64encode(f"x-access-token:{token}".encode("utf-8")).decode("ascii")
    env["GIT_CONFIG_COUNT"] = str(count + 1)
    env[f"GIT_CONFIG_KEY_{count}"] = "http.https://github.com/.extraheader"
    env[f"GIT_CONFIG_VALUE_{count}"] = f"AUTHORIZATION: basic {encoded}"
    return env


def summarize_changes(before: dict, after: dict) -> List[str]:
    before_by_id = {entry["id"]: entry for entry in before.get("plugins", [])}
    changes: List[str] = []
    for entry in after.get("plugins", []):
        prev = before_by_id.get(entry["id"])
        old_version = prev.get("version") if prev else None
        new_version = entry.get("version")
        old_updated = prev.get("updatedAt") if prev else None
        new_updated = entry.get("updatedAt")
        old_sha = prev.get("commitSha") if prev else None
        new_sha = entry.get("commitSha")

        if prev is not None and (old_version, old_updated, old_sha) == (new_version, new_updated, new_sha):
            continue

        updated_label = new_updated or "unknown"
        if old_version != new_version:
            changes.append(
                f"- **{entry['name']}** (`{entry['id']}`): "
                f"`{old_version or 'none'}` -> `{new_version or 'none'}` (updated {updated_label})"
            )
        else:
            short_sha = (new_sha or "")[:7]
            sha_part = f", `{short_sha}`" if short_sha else ""
            changes.append(
                f"- **{entry['name']}** (`{entry['id']}`): "
                f"`{new_version or 'none'}` (updated {updated_label}{sha_part})"
            )
    return changes


def render_pr_body(changes: List[str], base_branch: str = "master") -> str:
    bullets = "\n".join(changes) if changes else "- Updated plugin catalog release metadata."
    return (
        "Refreshes checked-in plugin catalog release metadata (`version`, `updatedAt`, `commitSha`) "
        "from each plugin's latest stable tag.\n\n"
        "### Changes\n"
        f"{bullets}\n\n"
        f"Auto-merge is enabled on this pull request; approve once to merge into `{base_branch}`.\n"
    )


def needs_branch_update(
    repo: Path,
    catalog_path: str,
    base_ref: str,
    remote_branch_ref: str,
    env: Optional[Dict[str, str]] = None,
) -> bool:
    rel_path = Path(catalog_path).as_posix()
    if _git_text("rev-parse", "--verify", "--quiet", remote_branch_ref, cwd=repo, env=env, check=False).returncode != 0:
        return True

    remote_blob = _git_bytes("show", f"{remote_branch_ref}:{rel_path}", cwd=repo, env=env, check=False)
    if remote_blob.returncode != 0 or remote_blob.stdout != (repo / rel_path).read_bytes():
        return True

    merge_base_proc = _git_text("merge-base", base_ref, remote_branch_ref, cwd=repo, env=env, check=False)
    if merge_base_proc.returncode != 0:
        return True
    merge_base = merge_base_proc.stdout.strip()

    changed_proc = _git_text("diff", "--name-only", f"{merge_base}..{remote_branch_ref}", cwd=repo, env=env, check=False)
    if changed_proc.returncode != 0:
        return True
    changed_files = [line for line in changed_proc.stdout.splitlines() if line]
    if changed_files != [rel_path]:
        return True

    base_blob = _git_bytes("show", f"{base_ref}:{rel_path}", cwd=repo, env=env, check=False)
    merge_base_blob = _git_bytes("show", f"{merge_base}:{rel_path}", cwd=repo, env=env, check=False)
    if base_blob.returncode != 0 or merge_base_blob.returncode != 0:
        return True
    return base_blob.stdout != merge_base_blob.stdout


def _create_catalog_commit(repo: Path, rel_path: str, head_oid: str) -> str:
    blob_oid = _git_text("hash-object", "-w", str(repo / rel_path), cwd=repo).stdout.strip()
    ls_tree = _git_text("ls-tree", head_oid, "--", rel_path, cwd=repo, check=False).stdout.strip()
    mode = ls_tree.split()[0] if ls_tree else "100644"

    with tempfile.TemporaryDirectory() as tmp_dir:
        tmp_index = Path(tmp_dir) / "index"
        index_env = {**os.environ, "GIT_INDEX_FILE": str(tmp_index)}
        _git_text("read-tree", head_oid, cwd=repo, env=index_env)
        _git_text("update-index", "--cacheinfo", f"{mode},{blob_oid},{rel_path}", cwd=repo, env=index_env)
        tree_oid = _git_text("write-tree", cwd=repo, env=index_env).stdout.strip()

    commit_env = {
        **os.environ,
        "GIT_AUTHOR_NAME": BOT_NAME,
        "GIT_AUTHOR_EMAIL": BOT_EMAIL,
        "GIT_COMMITTER_NAME": BOT_NAME,
        "GIT_COMMITTER_EMAIL": BOT_EMAIL,
    }
    return _git_text(
        "-c",
        "commit.gpgsign=false",
        "commit-tree",
        tree_oid,
        "-p",
        head_oid,
        "-m",
        COMMIT_MESSAGE,
        cwd=repo,
        env=commit_env,
    ).stdout.strip()


def _fetch_remote_branch(repo: Path, pr_branch: str, auth_env: Dict[str, str]) -> Optional[str]:
    ls_remote = _git_text(
        "ls-remote",
        "--heads",
        "origin",
        f"refs/heads/{pr_branch}",
        cwd=repo,
        env=auth_env,
    )
    if not ls_remote.stdout.strip():
        return None
    remote_ref = f"refs/remotes/origin/{pr_branch}"
    _git_text(
        "fetch",
        "--quiet",
        "origin",
        f"+refs/heads/{pr_branch}:{remote_ref}",
        cwd=repo,
        env=auth_env,
    )
    return _git_text("rev-parse", "--verify", "--quiet", remote_ref, cwd=repo).stdout.strip()


def _is_same_repository_pr(pr: dict) -> bool:
    head_repo = ((pr.get("head") or {}).get("repo") or {}).get("full_name")
    base_repo = ((pr.get("base") or {}).get("repo") or {}).get("full_name")
    return bool(head_repo and base_repo and head_repo == base_repo)


def _enable_auto_merge(
    pr_url: str,
    cwd: Path,
    gh_env: Dict[str, str],
    gh_runner: Callable[[List[str], Path, Dict[str, str]], str],
) -> None:
    try:
        gh_runner(["pr", "merge", "--auto", "--merge", pr_url], cwd, gh_env)
    except subprocess.CalledProcessError as error:
        details = ((error.stderr or "") + "\n" + (error.output or "")).strip()
        lowered = details.lower()
        if any(hint in lowered for hint in AUTO_MERGE_NON_FATAL_HINTS):
            print(f"::warning::Could not enable auto-merge for {pr_url}: {details}", file=sys.stderr)
            return
        raise


def sync_pr(
    repo: Path,
    catalog_path: str,
    base_branch: str,
    pr_branch: str,
    token: Optional[str],
    gh_runner: Optional[Callable[[List[str], Path, Dict[str, str]], str]] = None,
) -> str:
    runner = gh_runner or _default_gh_runner
    rel_path = Path(catalog_path).as_posix()
    auth_env = git_auth_env(token)
    gh_env = dict(os.environ)
    if token:
        gh_env["GH_TOKEN"] = token

    head_oid = _git_text("rev-parse", "HEAD", cwd=repo).stdout.strip()
    head_bytes = _git_bytes("show", f"HEAD:{rel_path}", cwd=repo).stdout
    current_bytes = (repo / rel_path).read_bytes()

    endpoint = (
        "repos/{owner}/{repo}/pulls?state=open"
        f"&base={quote(base_branch, safe='')}"
        f"&head={{owner}}:{quote(pr_branch, safe='')}"
    )
    open_prs = json.loads(runner(["api", endpoint], repo, gh_env) or "[]")
    existing_pr = next((pr for pr in open_prs if _is_same_repository_pr(pr)), None)

    if current_bytes == head_bytes:
        if existing_pr is not None:
            runner(
                [
                    "pr",
                    "close",
                    str(existing_pr["number"]),
                    "--delete-branch",
                    "--comment",
                    f"Closing obsolete catalog sync PR: `{base_branch}` already contains the latest catalog snapshot.",
                ],
                repo,
                gh_env,
            )
            return "closed_stale_pr"
        return "noop"

    before_catalog = json.loads(head_bytes.decode("utf-8"))
    after_catalog = json.loads(current_bytes.decode("utf-8"))
    body = render_pr_body(summarize_changes(before_catalog, after_catalog), base_branch=base_branch)

    remote_oid = _fetch_remote_branch(repo, pr_branch, auth_env)
    remote_ref = f"refs/remotes/origin/{pr_branch}"

    if existing_pr is not None and not needs_branch_update(repo, rel_path, "HEAD", remote_ref, env=auth_env):
        if existing_pr.get("title") != PR_TITLE or existing_pr.get("body") != body:
            runner(
                ["pr", "edit", str(existing_pr["number"]), "--title", PR_TITLE, "--body", body],
                repo,
                gh_env,
            )
        if not existing_pr.get("auto_merge"):
            _enable_auto_merge(existing_pr["html_url"], repo, gh_env, runner)
        return "up_to_date_pr"

    commit_oid = _create_catalog_commit(repo, rel_path, head_oid)
    push_args = ["push"]
    if remote_oid:
        push_args.append(f"--force-with-lease=refs/heads/{pr_branch}:{remote_oid}")
    push_args.extend(["origin", f"{commit_oid}:refs/heads/{pr_branch}"])
    _git_text(*push_args, cwd=repo, env=auth_env)

    if existing_pr is not None:
        runner(
            ["pr", "edit", str(existing_pr["number"]), "--title", PR_TITLE, "--body", body],
            repo,
            gh_env,
        )
        if not existing_pr.get("auto_merge"):
            _enable_auto_merge(existing_pr["html_url"], repo, gh_env, runner)
        return "updated_pr"

    pr_url = runner(
        [
            "pr",
            "create",
            "--base",
            base_branch,
            "--head",
            pr_branch,
            "--title",
            PR_TITLE,
            "--body",
            body,
        ],
        repo,
        gh_env,
    ).strip()
    _enable_auto_merge(pr_url, repo, gh_env, runner)
    return "created_pr"


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog", default="docs/plugins/index.json", help="Path to plugin catalog JSON")
    parser.add_argument("--base", default="master", help="Base branch for the pull request")
    parser.add_argument("--branch", default="chore/update-plugin-catalog", help="Head branch for the pull request")
    parser.add_argument("--repo", default=".", help="Git repository root")
    args = parser.parse_args(argv)

    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    try:
        action = sync_pr(
            repo=Path(args.repo).resolve(),
            catalog_path=args.catalog,
            base_branch=args.base,
            pr_branch=args.branch,
            token=token,
        )
    except subprocess.CalledProcessError as error:
        details = error.stderr or error.output or str(error)
        if isinstance(details, bytes):
            details = details.decode("utf-8", errors="replace")
        details = details.strip()
        print(f"Command failed ({error.returncode}): {error.cmd}", file=sys.stderr)
        if details:
            print(details, file=sys.stderr)
        return error.returncode or 1
    print(f"plugin-catalog-pr-sync: {action}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
