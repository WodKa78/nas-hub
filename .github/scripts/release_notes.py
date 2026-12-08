#!/usr/bin/env python3
"""Release notes from CHANGELOG.md.

  release_notes.py 0.1.25      -> writes notes.md and sets the step output `title` (GitHub Actions)
  release_notes.py --all       -> updates every existing GitHub release from the changelog (uses gh)
"""
import os
import re
import subprocess
import sys

FOOTER = ("\n\n---\n**Install:** in NAS Hub open **Settings → Updates**, "
          "or download `NasHub.apk` below (first install: see the README).")


def sections():
    text = open("CHANGELOG.md", encoding="utf-8").read()
    found = {}
    for m in re.finditer(r"^## (\S+) · (.+?)\n(.*?)(?=^## |\Z)", text, re.S | re.M):
        found[m.group(1)] = (m.group(2).strip(), m.group(3).strip())
    return found


def notes_for(version, all_sections):
    if version in all_sections:
        title, body = all_sections[version]
    else:
        title = "Update"
        body = subprocess.run(["git", "log", "-1", "--format=%s"], capture_output=True, text=True).stdout.strip()
    if "temporary key" not in body:
        body += FOOTER
    return f"NAS Hub {version} · {title}", f"## {title}\n\n{body}"


def main():
    s = sections()
    if sys.argv[1:] == ["--all"]:
        tags = subprocess.run(["gh", "release", "list", "--limit", "200", "--json", "tagName", "--jq", ".[].tagName"],
                              capture_output=True, text=True, check=True).stdout.split()
        for tag in tags:
            version = tag.lstrip("v")
            if version not in s:
                print(f"{tag}: not in CHANGELOG.md, left as is")
                continue
            title, body = notes_for(version, s)
            subprocess.run(["gh", "release", "edit", tag, "--title", title, "--notes", body], check=True)
            print(f"{tag}: updated")
        return
    title, body = notes_for(sys.argv[1], s)
    open("notes.md", "w", encoding="utf-8").write(body)
    with open(os.environ.get("GITHUB_OUTPUT", os.devnull), "a", encoding="utf-8") as f:
        f.write(f"title={title}\n")
    print(title)


if __name__ == "__main__":
    main()
