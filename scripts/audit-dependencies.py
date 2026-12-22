"""Check resolved Maven versions against the public OSV API. No account/key."""
import json
import pathlib
import sys
import urllib.request

root = pathlib.Path("qa-output")
report = root / "dependency-audit.txt"
lines = []
failed = False
try:
    dependencies = (root / "dependencies.txt").read_text().splitlines()
    if not dependencies:
        raise ValueError("Dependency list is empty")
    lines.append(f"Resolved Maven coordinates checked: {len(dependencies)}")
    queries = []
    for dep in dependencies:
        group, name, version = dep.split(":", 2)
        queries.append({"package": {"ecosystem": "Maven", "name": f"{group}:{name}"}, "version": version})
    for start in range(0, len(queries), 100):
        batch = queries[start:start + 100]
        pending = list(zip(dependencies[start:start + 100], batch))
        while pending:
            req = urllib.request.Request(
                "https://api.osv.dev/v1/querybatch",
                data=json.dumps({"queries": [q for _, q in pending]}).encode(),
                headers={"Content-Type": "application/json"},
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=45) as response:
                results = json.load(response)["results"]
            if len(results) != len(pending):
                raise ValueError("OSV response did not match query count")
            next_pending = []
            for (dep, query), result in zip(pending, results):
                for vuln in result.get("vulns", []):
                    lines.append(f"FINDING {dep}: {vuln['id']}")
                    failed = True
                if result.get("next_page_token"):
                    next_pending.append((dep, dict(query, page_token=result["next_page_token"])))
            pending = next_pending
    if not failed:
        lines.append("No known vulnerabilities returned by OSV for the checked coordinate versions.")
except Exception as exc:
    lines.append(f"SCAN INCOMPLETE: {type(exc).__name__}: {exc}")
    failed = True
lines.append("Scope: resolved runtime, unit test and Gradle buildscript Maven dependencies; not a device or source-code security guarantee.")
report.write_text("\n".join(lines) + "\n")
print(report.read_text())
sys.exit(1 if failed else 0)
