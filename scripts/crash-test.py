#!/usr/bin/env python3
"""Kills the running application (SIGKILL) while it works on a partner file, starts it again, and checks the result.

Needs Java 21, a built jar and an EMPTY PostgreSQL database (CLAIMS_DB_URL, CLAIMS_DB_USER, CLAIMS_DB_PASSWORD).
Set CLAIMS_INTAKE_RUNNER=temporal to test the Temporal runner. Uses the Python standard library only.

    mvn -q -DskipTests package && python3 scripts/crash-test.py --kills 8
"""
import argparse
import base64
import glob
import json
import os
import random
import secrets
import signal
import subprocess
import sys
import time
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PASSWORD = secrets.token_hex(12)


def partner_file(claims: int) -> str:
    """One provider without an NPI, so every claim is an exception. Different ids and amounts per claim."""
    out = ["ISA*00*          *00*          *ZZ*CRASHTEST      *ZZ*EXCEPTIONDESK  *261201*0900*^*00501*000000101*0*T*:",
           "GS*HC*CRASHTEST*EXCEPTIONDESK*20261201*0900*101*X*005010X222A1", "ST*837*0001*005010X222A1",
           "NM1*85*2*LAKESIDE FAMILY CLINIC*****XX*", "REF*EI*TX-11", "SBR*P*18*PLAN-A", "NM1*IL*1*DOE*JAN****MI*M1001"]
    for n in range(claims):
        out += [f"CLM*K-{n:04d}*{100 + n}.00", "DTP*472*D8*20260210", f"SV1*HC:C300*{100 + n}.00*UN*1"]
    return "~".join(out + ["SE*9*0001", "GE*1*101", "IEA*1*000000101"]) + "~"


class App:
    def __init__(self, port: int):
        self.port, self.process = port, None

    def start(self) -> None:
        jar = [j for j in glob.glob(os.path.join(ROOT, "target", "claims-exception-agent-*.jar")) if "original" not in j]
        env = {**os.environ, "SPRING_PROFILES_ACTIVE": "postgres", "SERVER_PORT": str(self.port), "CLAIMS_SWEEP_INTERVAL": "PT1S",
               **{f"CLAIMS_USERS_{u}_PASSWORD": PASSWORD for u in ("ANALYST", "APPROVER", "LEAD")}}
        with open(os.path.join(ROOT, "target", "crash-test.log"), "ab") as log:
            self.process = subprocess.Popen(["java", "-jar", jar[0]], env=env, stdout=log, stderr=log)
        deadline = time.time() + 120
        while time.time() < deadline:
            try:
                if self.call("GET", "/me"):
                    return
            except (urllib.error.URLError, ConnectionError, TimeoutError):
                time.sleep(0.05)
        sys.exit("the application did not start; see target/crash-test.log")

    def kill(self) -> None:
        self.process.send_signal(signal.SIGKILL)
        self.process.wait()

    def call(self, method: str, path: str, body: str | None = None):
        request = urllib.request.Request(f"http://127.0.0.1:{self.port}{path}", method=method, data=body.encode() if body else None)
        request.add_header("Authorization", "Basic " + base64.b64encode(f"analyst:{PASSWORD}".encode()).decode())
        request.add_header("Content-Type", "text/plain")
        with urllib.request.urlopen(request, timeout=10) as response:
            return json.load(response)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--claims", type=int, default=500)
    parser.add_argument("--kills", type=int, default=8)
    parser.add_argument("--port", type=int, default=18080)
    args = parser.parse_args()
    app = App(args.port)
    app.start()
    file = partner_file(args.claims)
    job_id = app.call("POST", "/intake/x12/jobs", file)["jobId"]
    kills = []
    while True:
        job = app.call("GET", f"/intake/jobs/{job_id}")
        if job["state"] != "RUNNING":
            break
        # Kill only after progress since the last start, at a random moment, so that each kill interrupts real work.
        if len(kills) < args.kills and job["claimsDone"] > (kills[-1] if kills else 0) and random.random() < 0.5:
            app.kill()
            kills.append(job["claimsDone"])
            print(f"killed with {job['claimsDone']} of {job['claimsTotal']} claims recorded as done")
            app.start()
        time.sleep(0.005)

    problems = []
    if not kills:
        problems.append("the job ended before the first kill, so nothing was tested")
    if job["state"] != "DONE" or len(job["report"]["exceptions"]) != args.claims:
        problems.append(f"job state {job['state']}, attempts {job['attempts']}")
    for n in range(args.claims):
        events = [e["event"] for e in app.call("GET", f"/cases/CASE-X12-K-{n:04d}/audit")]
        if events != ["CASE_CREATED", "PROPOSED", "ROUTED"]:
            problems.append(f"claim {n}: {events}")
    if [e["event"] for e in app.call("GET", "/cases/INTAKE/audit")] != ["X12_INGESTED"]:
        problems.append("the file is not recorded exactly once")
    verify = app.call("GET", "/audit/verify")
    if verify != {"intact": True, "entries": 3 * args.claims + 1}:
        problems.append(f"audit log: {verify}")
    app.kill()
    print(f"{args.claims} claims, {len(kills)} kills, {verify['entries']} audit entries")
    for p in problems[:20]:
        print("PROBLEM", p)
    print("FAILED" if problems else "OK: every claim has one case and one set of audit entries; the audit chain is intact")
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
