"""Port changes to core files already shared with the tracked HongguoTV upstream."""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile

UPSTREAM_CORE = "kotlin-tv/core/src/main/kotlin/com/hongguotv/core/"
LOCAL_CORE = Path("app/src/main/java/com/hongguotv/core")
BASELINE = Path("tools/interface-updates/hongguo-upstream.txt")


def git(repo, *args):
    return subprocess.check_output(["git", "-C", str(repo), *args])


def sync(upstream, output):
    baseline = BASELINE.read_text().strip()
    head = git(upstream, "rev-parse", "HEAD").decode().strip()
    git(upstream, "merge-base", "--is-ancestor", baseline, head)
    changed = git(upstream, "diff", "--no-renames", "--name-status", "-z", baseline, head, "--", UPSTREAM_CORE)
    fields = changed.decode().strip("\0").split("\0") if changed else []
    pending = {}
    blockers = []
    with tempfile.TemporaryDirectory() as tmp:
        old, new = Path(tmp) / "base.kt", Path(tmp) / "upstream.kt"
        for status, path in zip(fields[::2], fields[1::2]):
            local = LOCAL_CORE / path.removeprefix(UPSTREAM_CORE)
            if status != "M" or not local.is_file():
                blockers.append(path)
                continue
            old.write_bytes(git(upstream, "show", f"{baseline}:{path}"))
            new.write_bytes(git(upstream, "show", f"{head}:{path}"))
            merge = subprocess.run(
                ["git", "merge-file", "-p", str(local), str(old), str(new)], capture_output=True
            )
            if merge.returncode:
                blockers.append(path)
            elif merge.stdout != local.read_bytes():
                pending[local] = merge.stdout
    if blockers:
        raise SystemExit("红果上游改动需要适配：\n" + "\n".join(blockers))
    for local, content in pending.items():
        local.write_bytes(content)
    BASELINE.write_text(head + "\n")
    with output.open("a") as handle:
        handle.write(f"changed={'true' if pending else 'false'}\n")
        handle.write(f"upstream={head}\n")
    print(json.dumps({"baseline": baseline, "upstream": head, "changed": [str(p) for p in pending]}, ensure_ascii=False))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("upstream", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    sync(args.upstream, args.output)
