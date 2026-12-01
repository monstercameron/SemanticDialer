"""Writes the list of shipped libraries that the app's notices screen shows.

Each license is the one the library's own POM declares, read from the Gradle cache; nothing is
typed in here, except for the one library that comes as a bare file with no POM.

    python -I tools/generate-notices.py <modules.txt>

<modules.txt> holds one group:name:version a line. The build task checkNoticesRelease names the
ones missing from the list.
"""

import os
import pathlib
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
LIST = ROOT / "android/app/src/main/assets/notices/libraries.txt"
CACHE = pathlib.Path(os.environ.get("GRADLE_USER_HOME", pathlib.Path.home() / ".gradle")) / "caches/modules-2/files-2.1"

# Taken from a file in this repository, as no POM comes with it.
WITHOUT_POM = {
    "local.k2fsa": ("Apache-2.0", "docs/planning/inference.md section 2.1; the file itself holds no license"),
}


def local(tag):
    return tag.split("}")[-1]


def child(element, name):
    return next((c for c in element if local(c.tag) == name), None)


def text(element, name):
    found = child(element, name)
    return (found.text or "").strip() if found is not None else ""


def declared(group, name, version, depth=0):
    """The licenses of a module's POM, or of the nearest parent POM that declares some."""
    poms = list((CACHE / group / name / version).rglob("*.pom"))
    if not poms:
        sys.exit(f"No POM in the Gradle cache for {group}:{name}:{version}")
    root = ET.parse(poms[0]).getroot()
    licenses = child(root, "licenses")
    if licenses is not None and len(licenses):
        names = " and ".join(f"{text(l, 'name')} ({text(l, 'url')})" for l in licenses)
        return names, f"{group}:{name}:{version} POM"
    parent = child(root, "parent")
    if parent is None or depth > 4:
        sys.exit(f"No license declared for {group}:{name}:{version}")
    return declared(text(parent, "groupId"), text(parent, "artifactId"), text(parent, "version"), depth + 1)


def main():
    modules = sorted({line.strip() for line in open(sys.argv[1], encoding="utf-8-sig") if line.strip()})
    lines = []
    for module in modules:
        group, name, version = module.split(":")
        # A bill of materials only names versions; nothing of it is shipped.
        if name.endswith("-bom"):
            continue
        license_name, source = WITHOUT_POM.get(group) or declared(group, name, version)
        lines.append(f"{module}\t{license_name}\t{source}")
    LIST.parent.mkdir(parents=True, exist_ok=True)
    LIST.write_bytes(("\n".join(lines) + "\n").encode("utf-8"))
    print(f"{len(lines)} libraries")


if __name__ == "__main__":
    main()
