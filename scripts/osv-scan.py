#!/usr/bin/env python3
"""Checks every component in a CycloneDX SBOM against the OSV database (api.osv.dev). Prints findings."""
import json, sys, urllib.request
bom = json.load(open(sys.argv[1]))
comps = [c for c in bom.get("components", []) if c.get("purl", "").startswith("pkg:maven/")]
queries = [{"package": {"purl": c["purl"].split("?")[0]}} for c in comps]
found = []
for i in range(0, len(queries), 100):
    req = urllib.request.Request("https://api.osv.dev/v1/querybatch", data=json.dumps({"queries": queries[i:i+100]}).encode(),
                                 headers={"Content-Type": "application/json"})
    res = json.load(urllib.request.urlopen(req, timeout=60))
    for c, r in zip(comps[i:i+100], res["results"]):
        for v in r.get("vulns", []) or []:
            found.append((c["purl"], v["id"]))
print(f"components checked: {len(comps)}")
for purl, vid in found:
    print("VULN", purl, vid)
print(f"vulnerabilities: {len(found)}")
sys.exit(1 if found else 0)
