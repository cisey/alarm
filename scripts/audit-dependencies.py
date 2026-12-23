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
    raw_lines = [line.strip() for line in (root / "dependencies.txt").read_text().splitlines() if line.strip()]
    if not raw_lines:
        raise ValueError("Dependency list is empty")
    entries = []
    scope_counts = {"RUNTIME": 0, "TEST": 0, "BUILDSCRIPT": 0}
    for line in raw_lines:
        if "\t" in line:
            scopes_str, dep = line.split("\t", 1)
            scopes = [s for s in scopes_str.split(",") if s] or ["UNKNOWN"]
        else:
            scopes, dep = ["UNKNOWN"], line
        for scope in scopes:
            scope_counts[scope] = scope_counts.get(scope, 0) + 1
        entries.append((scopes_str if "\t" in line else "UNKNOWN", dep))
    summary_scopes = ", ".join(f"{k}: {v}" for k, v in scope_counts.items() if v > 0 or k in ("RUNTIME", "TEST", "BUILDSCRIPT"))
    lines.append(f"Resolved Maven coordinates checked: {len(entries)} ({summary_scopes})")
    queries = []
    for _, dep in entries:
        group, name, version = dep.split(":", 2)
        queries.append({"package": {"ecosystem": "Maven", "name": f"{group}:{name}"}, "version": version})
    for start in range(0, len(queries), 100):
        batch = queries[start:start + 100]
        pending = list(zip(entries[start:start + 100], batch))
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
            for ((scope_label, dep), query), result in zip(pending, results):
                for vuln in result.get("vulns", []):
                    lines.append(f"FINDING [{scope_label}] {dep}: {vuln['id']}")
                    failed = True
                if result.get("next_page_token"):
                    next_pending.append(((scope_label, dep), dict(query, page_token=result["next_page_token"])))
            pending = next_pending
    if not failed:
        lines.append("No known vulnerabilities returned by OSV for the checked coordinate versions.")
except Exception as exc:
    lines.append(f"SCAN INCOMPLETE: {type(exc).__name__}: {exc}")
    failed = True
lines.append("Scope: resolved RUNTIME (release compile/runtime), TEST (debug unit test runtime), and BUILDSCRIPT (root/app Gradle classpath) Maven dependencies; not a device or source-code security guarantee.")
report.write_text("\n".join(lines) + "\n")
print(report.read_text())
sys.exit(1 if failed else 0)
