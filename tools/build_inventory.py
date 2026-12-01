"""Build FEATURES.md, APPS.md and the CSV matrix from research/*.json.

Run from the project folder:  python tools/build_inventory.py
"""
import csv
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RESEARCH = ROOT / "research"
DATA = ROOT / "data"

CATEGORIES = {
    "google": "Google",
    "oem": "Phone makers",
    "commercial": "Third-party dialers and caller ID",
    "protection": "Spam blockers and assistants",
    "carrier": "Carriers",
    "recorder": "Call recorders",
    "foss": "Open source",
}
MARKS = {"Y": "Included", "P": "Paid", "L": "Limited"}

BASE_APP = "opendialer"  # the fork candidate that GAPS.md measures against
WEAK_NOTE = re.compile(r"search (summary|result|extract|snippet)|snippet|secondary|press|community|"
                       r"forum|mirror|inferred|marketing|readme.only|unverified|third.party", re.I)
WEAK_SITE = re.compile(r"apkpure|apkcombo|uptodown|softonic|rustore|apk[a-z]*\.(com|net)", re.I)
# Source links that returned 404 when checked on 2026-12-01.
DEAD = ("support.youmail.com/en/articles/10848694", "amazon.com/DW-Contacts-Phone-Dialer-Pro",
        "digit.in/apps/truecaller-app-for-android")


def is_weak(entry):
    src = str(entry.get("src", ""))
    return bool(WEAK_NOTE.search(str(entry.get("note", ""))) or WEAK_SITE.search(src)
                or any(part in src for part in DEAD))

# What each feature needs on Android, and the plan phase that would deliver it.
# These are engineering estimates, not researched facts.
NEEDS = {
    "std": "Standard Android APIs (default dialer role)",
    "data": "A number database or online service",
    "audio": "Call audio capture (Shizuku or root)",
    "inject": "Capture plus speech injection into the call",
    "carrier": "Carrier support",
    "service": "Our own server or user network",
    "extra": "Separate app, role or component",
    "modem": "Access to the phone's audio processing",
}


def _plan(ids, need, phase):
    return {f"F{i:03d}": (need, phase) for i in ids}


PLAN = {
    **_plan([1, 2, 3, 4, 5, 6, 10, 11, 12, 13, 16], "std", "1"),
    **_plan([7, 8, 9, 17, 18, 19, 20, 22], "std", "Later"),
    **_plan([14], "carrier", "Later"),
    **_plan([15], "service", "Later"),
    **_plan([21], "extra", "Not planned"),
    **_plan([30, 31, 32, 33, 34], "std", "1"),
    **_plan([35, 36, 37, 38, 39, 40], "std", "Later"),
    **_plan([50, 51, 52], "data", "Later"),
    **_plan([53, 57], "data", "2"),
    **_plan([54, 55], "carrier", "2"),
    **_plan([56], "data", "Later"),
    **_plan([58], "service", "Not planned"),
    **_plan([59], "service", "Later"),
    **_plan([60, 61, 63, 64, 65], "std", "2"),
    **_plan([62, 67], "data", "2"),
    **_plan([66], "extra", "Not planned"),
    **_plan([68], "inject", "Later"),
    **_plan([70, 71, 73, 74, 86], "inject", "4"),
    **_plan([75, 76], "inject", "Skipped"),
    **_plan([72], "audio", "4"),
    **_plan([77, 78], "service", "Not planned"),
    **_plan([79, 80, 81, 82, 83], "audio", "3"),
    **_plan([87], "audio", "4"),
    **_plan([84], "audio", "Skipped"),
    **_plan([85], "inject", "Later"),
    **_plan([88], "modem", "Not planned"),
    **_plan([89], "audio", "Later"),
    **_plan([90, 92], "carrier", "Later"),
    **_plan([91], "carrier", "Later"),
    **_plan([100, 101], "std", "Later"),
    **_plan([102, 103, 104, 110, 111], "std", "1"),
    **_plan([105], "carrier", "Later"),
    **_plan([106, 107], "service", "Not planned"),
    **_plan([112, 116, 117], "std", "Later"),
    **_plan([114], "std", "5"),
    **_plan([113], "extra", "5"),
    **_plan([115, 120, 121, 122, 123], "std", "1"),
    **_plan([124], "std", "3"),
}


def load_taxonomy():
    features, category = [], None
    for line in (RESEARCH / "BRIEF.md").read_text(encoding="utf-8").splitlines():
        if line.startswith("### "):
            category = line[4:].strip()
        elif match := re.match(r"(F\d{3}) (.+)", line):
            features.append((match[1], match[2].strip(), category))
    return features


def load_priorities():
    with open(DATA / "priorities.csv", newline="", encoding="utf-8-sig") as handle:
        return {row["id"]: row for row in csv.DictReader(handle)}


def write_priorities_md(features):
    chosen = load_priorities()
    lines = ["# Feature priorities", "",
             "Generated from `data/priorities.csv` by `tools/build_inventory.py`.", ""]
    for level in ("Must-have", "Nice-to-have", "Skip"):
        lines += [f"## {level}", "", "| ID | Feature | Phase | Decided |", "|---|---|---|---|"]
        for fid, name, _ in features:
            row = chosen.get(fid)
            if row and row["priority"] == level:
                lines.append(f"| {fid} | {name} | {PLAN[fid][1]} | {row['decided']} |")
        lines.append("")
    rest = [f"{fid} {name}" for fid, name, _ in features if fid not in chosen]
    lines += [f"## Not yet rated ({len(rest)})", ""] + [f"- {item}" for item in rest]
    text = chr(10).join(lines) + chr(10)
    (ROOT / "PRIORITIES.md").write_text(text, encoding="utf-8")


def load_apps():
    apps, unconfirmed, seen = [], [], set()
    for path in sorted(RESEARCH.glob("*.json")):
        doc = json.loads(path.read_text(encoding="utf-8-sig"))
        for app in doc.get("apps", []):
            if app["id"] in seen:
                print(f"WARNING duplicate app {app['id']} in {path.name}; skipped")
                continue
            seen.add(app["id"])
            apps.append(app)
        unconfirmed += [(path.stem, str(item)) for item in doc.get("unconfirmed", [])]
    order = list(CATEGORIES)
    apps.sort(key=lambda a: (order.index(a["category"]) if a["category"] in order else 99,
                             a["name"].lower()))
    return apps, unconfirmed


def validate(apps, features):
    known = {f[0] for f in features}
    problems = []
    for app in apps:
        if app.get("category") not in CATEGORIES:
            problems.append(f"{app['id']}: unknown category {app.get('category')}")
        for fid, entry in app.get("features", {}).items():
            if fid not in known:
                problems.append(f"{app['id']}: unknown feature {fid}")
            if entry.get("m") not in MARKS:
                problems.append(f"{app['id']} {fid}: bad mark {entry.get('m')}")
            if not str(entry.get("src", "")).startswith("http"):
                problems.append(f"{app['id']} {fid}: no source link")
    missing_plan = known - set(PLAN)
    problems += [f"no plan entry for {fid}" for fid in sorted(missing_plan)]
    return problems


def cell(text):
    return str(text).replace("|", "/").replace("\n", " ").strip()


def write_features_md(apps, features):
    lines = [
        "# Feature list: Android dialers and call apps",
        "",
        "Generated by `tools/build_inventory.py` from `research/`. Edit the data, not this file.",
        "",
        f"{len(features)} features across {len(apps)} apps. Researched 2026-12-01.",
        "",
        "- **Included**: no extra charge. **Paid**: subscription or purchase. "
        "**Limited**: certain devices, regions or carriers, partial, or beta.",
        "- An app that is not listed means no source was found, not that the feature is absent.",
        "- `*` marks weaker evidence: press, community posts, store mirrors, search extracts, "
        "inference or a dead link.",
        "- **Needs** and **Phase** are engineering estimates for our dialer.",
        "",
    ]
    category = None
    for fid, name, cat in features:
        if cat != category:
            category = cat
            lines += [f"## {cat}", ""]
        need, phase = PLAN.get(fid, (None, "?"))
        priority = load_priorities().get(fid, {}).get("priority", "not yet rated")
        lines += [f"### {fid} {name}", "",
                  f"Priority: {priority}. Needs: {NEEDS.get(need, '?')}. Phase: {phase}.", ""]
        found = False
        for mark, label in MARKS.items():
            names = []
            for a in apps:
                entry = a.get("features", {}).get(fid, {})
                if entry.get("m") == mark:
                    names.append(a["name"] + ("*" if is_weak(entry) else ""))
            if names:
                found = True
                lines.append(f"- **{label} ({len(names)}):** {', '.join(names)}")
        if not found:
            lines.append("- No app confirmed.")
        lines.append("")
    extras = [(a, e) for a in apps for e in a.get("extra_features", [])]
    if extras:
        lines += ["## Other features seen (not yet in the numbered list)", "",
                  "| App | Feature | Mark | Description |", "|---|---|---|---|"]
        for app, extra in extras:
            src = extra.get("src", "")
            title = cell(extra.get("name", ""))
            if src.startswith("http"):
                title = f"[{title}]({src})"
            lines.append(f"| {cell(app['name'])} | {title} | {MARKS.get(extra.get('m'), '?')} "
                         f"| {cell(extra.get('description', ''))} |")
    (ROOT / "FEATURES.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def write_apps_md(apps, unconfirmed):
    lines = ["# Apps covered", "",
             "Generated by `tools/build_inventory.py`. Per-mark sources are in `data/marks.csv`.", ""]
    for key, label in CATEGORIES.items():
        group = [a for a in apps if a["category"] == key]
        if not group:
            continue
        lines += [f"## {label}", "",
                  "| App | Dialer | Price | License | Status | Availability | Features | Source |",
                  "|---|---|---|---|---|---|---|---|"]
        for a in group:
            source = next((s for s in a.get("sources", []) if s.startswith("http")), "")
            lines.append(
                f"| {cell(a['name'])} | {'yes' if a.get('is_dialer') else 'no'} "
                f"| {cell(a.get('price', '?'))} | {cell(a.get('license', '?'))} "
                f"| {cell(a.get('status', '?'))} | {cell(a.get('availability', '?'))} "
                f"| {len(a.get('features', {}))} | {f'[link]({source})' if source else ''} |")
        lines.append("")
    if unconfirmed:
        lines += ["## Not confirmed", ""]
        lines += [f"- ({group}) {cell(item)}" for group, item in unconfirmed]
    (ROOT / "APPS.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def safe(value):
    """Stop spreadsheet programs from reading web-sourced text as a formula."""
    text = str(value)
    return "'" + text if text[:1] in ("=", "+", "-", "@") else text


def write_csv(apps, features):
    DATA.mkdir(exist_ok=True)
    with open(DATA / "matrix.csv", "w", newline="", encoding="utf-8-sig") as handle:
        writer = csv.writer(handle)
        writer.writerow(["id", "category", "feature", "needs", "phase"]
                        + [safe(a["name"]) for a in apps])
        for fid, name, cat in features:
            need, phase = PLAN.get(fid, (None, "?"))
            writer.writerow([fid, cat, name, NEEDS.get(need, "?"), phase]
                            + [a.get("features", {}).get(fid, {}).get("m", "") for a in apps])
    names = {f[0]: f[1] for f in features}
    with open(DATA / "marks.csv", "w", newline="", encoding="utf-8-sig") as handle:
        writer = csv.writer(handle)
        writer.writerow(["app", "feature_id", "feature", "mark", "weak_evidence", "note", "source"])
        for a in apps:
            for fid, entry in sorted(a.get("features", {}).items()):
                writer.writerow([safe(a["name"]), fid, names.get(fid, "?"), entry.get("m", ""),
                                 "yes" if is_weak(entry) else "",
                                 safe(entry.get("note", "")), safe(entry.get("src", ""))])


def write_gaps_md(apps, features):
    by_id = {a["id"]: a for a in apps}
    base, pixel = by_id[BASE_APP], by_id["google-pixel"]
    donors = [a for a in apps
              if (a["category"] == "foss" or "F104" in a.get("features", {})) and a is not base]
    lines = ["# What OpenDialer lacks, and where to look", "",
             "Generated by `tools/build_inventory.py`. Covers features planned for phases 1-5.",
             "\"Not found\" means no source showed it; confirm by running the app. "
             "Copying code from a GPL project makes our app GPL.", ""]
    for phase in ("1", "2", "3", "4", "5"):
        lines += [f"## Phase {phase}", "",
                  "| ID | Feature | Pixel | OpenDialer | Other open-source apps with it (license) |",
                  "|---|---|---|---|---|"]
        for fid, name, _ in features:
            if PLAN.get(fid, (None, None))[1] != phase:
                continue

            def status(app):
                entry = app.get("features", {}).get(fid)
                if not entry:
                    return "not found"
                return MARKS[entry["m"]].lower() + ("*" if is_weak(entry) else "")

            have = [f"{cell(a['name'])} ({cell(a.get('license', '?'))})"
                    + ("*" if is_weak(a["features"][fid]) else "")
                    for a in donors if fid in a.get("features", {})]
            lines.append(f"| {fid} | {name} | {status(pixel)} | {status(base)} "
                         f"| {'; '.join(have) or 'none found'} |")
        lines.append("")
    text = chr(10).join(lines) + chr(10)
    (ROOT / "GAPS.md").write_text(text, encoding="utf-8")


def main():
    features = load_taxonomy()
    apps, unconfirmed = load_apps()
    if not apps:
        sys.exit("No apps found in research/*.json")
    problems = validate(apps, features)
    write_features_md(apps, features)
    write_apps_md(apps, unconfirmed)
    write_csv(apps, features)
    write_gaps_md(apps, features)
    write_priorities_md(features)
    marks = sum(len(a.get("features", {})) for a in apps)
    print(f"{len(apps)} apps, {len(features)} features, {marks} marks")
    for key, label in CATEGORIES.items():
        print(f"  {label}: {sum(a['category'] == key for a in apps)}")
    print(f"{len(problems)} problems")
    for problem in problems[:40]:
        print("  " + problem)


if __name__ == "__main__":
    main()
