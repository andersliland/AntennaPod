#!/usr/bin/env python3
import json
import os
import re
import subprocess
import sys
from pathlib import Path

REPO = os.environ.get("WHATS_NEW_REPO", "andersliland/AntennaPod")
UPSTREAM_URL = os.environ.get(
    "WHATS_NEW_UPSTREAM", "https://github.com/AntennaPod/AntennaPod.git"
)
SKIP_SUBJECT = re.compile(
    r"^(docs|doc|test|tests|ci|chore|style)(\([^)]*\))?:",
    re.IGNORECASE,
)
PR_SUBJECT = re.compile(r"\s*\(#(\d+)\)\s*$")
SLUG_KEEP = re.compile(r"[^a-z0-9]+")
SKIP_BODY = re.compile(
    r"^(made by:|co-authored-by:|signed-off-by:|closes:|close:|fixes:|fix:|### checklist)",
    re.IGNORECASE,
)
REPO_ROOT = Path(__file__).resolve().parent.parent


def git(*args, check=True):
    return subprocess.run(
        ["git", *args],
        check=check,
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
    )


def ensure_upstream():
    parsed = git("rev-parse", "--verify", "upstream/develop", check=False)
    if parsed.returncode == 0:
        return "upstream/develop"
    fetch = git(
        "fetch",
        "--no-tags",
        UPSTREAM_URL,
        "develop:refs/remotes/upstream/develop",
        check=False,
    )
    if fetch.returncode != 0:
        raise RuntimeError(
            "Could not resolve upstream/develop for What's new generation:\n"
            + fetch.stderr
        )
    return "upstream/develop"


def slugify(text):
    slug = SLUG_KEEP.sub("-", text.lower()).strip("-")
    return slug[:80] or "entry"


def should_include(subject):
    return not SKIP_SUBJECT.match(subject.strip())


def first_paragraph(body):
    if not body:
        return ""
    lines = []
    started = False
    for raw in body.splitlines():
        line = raw.strip()
        if not started:
            if not line or SKIP_BODY.match(line) or line.startswith("- ["):
                continue
            started = True
        if started:
            if not line:
                break
            if SKIP_BODY.match(line) or line.startswith("- ["):
                break
            if line.startswith("* ") or line.startswith("- "):
                line = line[2:].strip()
            lines.append(line)
    return " ".join(lines).strip()


def github_pr(number):
    result = subprocess.run(
        ["gh", "api", f"repos/{REPO}/pulls/{number}"],
        check=False,
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        return None
    try:
        return json.loads(result.stdout)
    except json.JSONDecodeError:
        return None


def collect_entries(upstream_ref):
    pretty = "%H%x1f%aN%x1f%aI%x1f%s%x1f%b%x1e"
    output = git(
        "log",
        "--no-merges",
        f"--pretty=format:{pretty}",
        f"{upstream_ref}..HEAD",
    ).stdout
    entries = []
    seen_ids = set()
    for raw in output.split("\x1e"):
        chunk = raw.strip()
        if not chunk:
            continue
        parts = chunk.split("\x1f", 4)
        if len(parts) < 4:
            continue
        sha, author, merged_at, subject = parts[:4]
        body = parts[4] if len(parts) > 4 else ""
        subject = subject.strip()
        if not should_include(subject):
            continue
        pr = PR_SUBJECT.search(subject)
        title = PR_SUBJECT.sub("", subject).strip()
        description = first_paragraph(body)
        url = f"https://github.com/{REPO}/commit/{sha}"
        if pr:
            entry_id = "pr-" + pr.group(1)
            url = f"https://github.com/{REPO}/pull/{pr.group(1)}"
            payload = github_pr(pr.group(1))
            if payload:
                if payload.get("merged_at"):
                    merged_at = payload["merged_at"]
                if payload.get("title"):
                    title = payload["title"].strip()
                if payload.get("user") and payload["user"].get("login"):
                    # Prefer git author name; only fill if missing
                    author = author or payload["user"]["login"]
        else:
            entry_id = "commit-" + slugify(title)
        if entry_id in seen_ids:
            continue
        seen_ids.add(entry_id)
        if description == title:
            description = ""
        entries.append(
            {
                "id": entry_id,
                "title": title,
                "description": description,
                "author": author.strip(),
                "mergedAt": merged_at.strip(),
                "url": url,
            }
        )
    return entries


def main():
    if len(sys.argv) != 2:
        print("Usage: generate_whats_new.py OUTPUT.json", file=sys.stderr)
        return 2
    output_path = sys.argv[1]
    upstream = ensure_upstream()
    payload = {"entries": collect_entries(upstream)}
    directory = os.path.dirname(output_path)
    if directory:
        os.makedirs(directory, exist_ok=True)
    with open(output_path, "w", encoding="utf-8") as handle:
        json.dump(payload, handle, indent=2, ensure_ascii=False)
        handle.write("\n")
    print(f"Wrote {len(payload['entries'])} What's new entries to {output_path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
