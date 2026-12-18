"""Render Maven Surefire and JaCoCo output from a clean reactor build."""
from pathlib import Path
from xml.etree import ElementTree as ET

MODULES = (
    "reporting-domain/reporting-domain-core",
    "reporting-domain/reporting-application-service",
    "reporting-application",
    "reporting-infrastructure",
    "reporting-messaging",
    "reporting-container",
)


def results(target):
    suites = [ET.parse(p).getroot() for p in target.glob("surefire-reports/TEST-*.xml")]
    counts = [sum(int(s.attrib[k]) for s in suites)
              for k in ("tests", "failures", "errors", "skipped")]
    report = target / "site/jacoco/jacoco.xml"
    line = ET.parse(report).find("./counter[@type='LINE']") if report.exists() else None
    covered = int(line.get("covered")) if line is not None else 0
    missed = int(line.get("missed")) if line is not None else 0
    return [*counts, covered, covered + missed]


def row(label, values):
    tests, failures, errors, skipped, hit, total = values
    passed = tests - failures - errors - skipped
    coverage = f"{hit / total:.1%} ({hit}/{total})" if total else "Unavailable"
    print(f"| {label} | {passed} | {failures} | {errors} | {skipped} | {coverage} |")


print("| Module | Passed | Failures | Errors | Skipped | Line coverage |")
print("| --- | ---: | ---: | ---: | ---: | ---: |")
rows = []
invalid = []
for module in MODULES:
    target = Path(module) / "target"
    values = results(target)
    row(target.parent.name, values)
    rows.append(values)
    tests, failures, errors, skipped, _, lines = values
    if tests <= skipped or failures or errors or not lines or not (target / "site/jacoco/index.html").exists():
        invalid.append(module)
if invalid:
    raise SystemExit("Failed tests or incomplete reports in " + ", ".join(invalid))
row("**Total**", list(map(sum, zip(*rows))))
