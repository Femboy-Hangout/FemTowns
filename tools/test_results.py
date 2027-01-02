"""Shows on GitHub which tests passed, failed or were skipped. Reads what Maven wrote in target/."""
import glob
import os
import xml.etree.ElementTree as ET


def note(kind, title, text):
    # GitHub reads one line, with the line breaks written like this.
    text = text.replace("%", "%25").replace("\r", "").replace("\n", "%0A")
    print(f"::{kind} title={title}::{text}")


quick = {"passed": 0, "failed": 0, "skipped": 0}
live, problems = [], []
for path in sorted(glob.glob("target/surefire-reports/TEST-*.xml") + glob.glob("target/failsafe-reports/TEST-*.xml")):
    for case in ET.parse(path).getroot().iter("testcase"):
        bad = case.find("failure") if case.find("failure") is not None else case.find("error")
        skipped = case.find("skipped")
        result = "failed" if bad is not None else "skipped" if skipped is not None else "passed"
        name = f"{case.get('classname', '').split('.')[-1]}: {case.get('name')}"
        if "failsafe" in path:
            why = f" ({skipped.get('message')})" if skipped is not None and skipped.get("message") else ""
            live.append(f"{result.upper()} {name}, {float(case.get('time', 0)):.0f} s{why}")
        else:
            quick[result] += 1
        if bad is not None:
            problems.append((name, (bad.get("message") or bad.text or "")[:1500]))

note("notice", "Quick tests", ", ".join(f"{count} {result}" for result, count in quick.items()))
note("notice", "Tests on a real server", "\n".join(live) or "None ran")
# GitHub shows ten of these for each step.
if os.path.exists("target/heights.txt"):
    # How high the land of each test town was before and after, in blocks above or below the campfire.
    with open("target/heights.txt", encoding="utf-8") as maps:
        for town in maps.read().split("# ")[1:8]:
            title, _, rows = town.partition("\n")
            note("notice", "Land of " + title.split(":")[0].split(" done")[0], title + "\n" + rows)
for name, text in problems[:10]:
    note("error", name.replace(",", "").replace(":", " -"), text)
summary = os.environ.get("GITHUB_STEP_SUMMARY")
if summary:
    with open(summary, "a", encoding="utf-8") as out:
        out.write("\n".join(f"- {line}" for line in live) + "\n")
