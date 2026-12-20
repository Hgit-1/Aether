#!/usr/bin/env python3
"""Exercise the exact Kotlin-embedded read-only Git commands in a disposable repo."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from textwrap import dedent

root = Path(__file__).resolve().parents[1]
source = (root / "app/src/main/java/com/zhousl/aether/ui/ProjectGitGraph.kt").read_text()
prelude_raw, history_raw, diff_raw = re.findall(r'"""(.*?)"""\.trim(?:Indent|Margin)\(\)', source, re.S)
prelude = dedent(prelude_raw.strip("\n")).rstrip()
def margin(value):
    return "\n".join(line.split("|", 1)[1] for line in value.splitlines() if "|" in line)
def script(raw, commit=None):
    return (prelude + margin(raw)).replace("${'$'}", "$").replace("$commitId", commit or "")
with TemporaryDirectory(prefix="aether-git-fixture-") as temporary:
    repo = Path(temporary)
    env = dict(os.environ, GIT_AUTHOR_NAME="Aether Fixture", GIT_AUTHOR_EMAIL="aether@example.invalid",
               GIT_COMMITTER_NAME="Aether Fixture", GIT_COMMITTER_EMAIL="aether@example.invalid",
               GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL="/dev/null")
    def run(*cmd, check=True):
        return subprocess.run(cmd, cwd=repo, env=env, text=True, check=check, capture_output=True)
    def git(*args):
        return run("git", *args).stdout.strip()
    def commit(name, text):
        (repo / name).write_text(text + "\n")
        git("add", name)
        git("commit", "-m", text)
        return git("rev-parse", "HEAD")
    def fingerprint():
        return {
            str(p.relative_to(repo)): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in sorted(repo.rglob("*")) if p.is_file()
        }
    git("init", "--initial-branch=main")
    empty = run("bash", "-c", script(history_raw)).stdout
    assert empty == "branch:main\n", repr(empty)
    base = commit("common.txt", "Shared base")
    git("checkout", "-b", "topic")
    topic = commit("topic.txt", "Topic change")
    git("checkout", "main")
    main = commit("main.txt", "Main change")
    before = fingerprint()
    graph = run("bash", "-c", script(history_raw)).stdout
    assert graph.startswith("branch:main\n"), repr(graph)
    assert "HEAD -> refs/heads/main" in graph and "refs/heads/topic" in graph, repr(graph)
    assert all(sha in graph for sha in (base, topic, main)), repr(graph)
    assert "|/" in graph or "|\\\n" in graph, repr(graph)
    for sha, text, other in ((topic, "Topic change", "Main change"), (main, "Main change", "Topic change")):
        diff = run("bash", "-c", script(diff_raw, sha)).stdout
        assert f"+{text}" in diff and f"+{other}" not in diff, repr(diff)
    assert run("bash", "-c", script(diff_raw, "a" * 40), check=False).returncode == 14
    assert fingerprint() == before, "read-only commands changed repository files"
    print("Git fixture passed: unborn branch, divergent local lanes, both commit diffs, missing commit, and identical repository fingerprints.")
