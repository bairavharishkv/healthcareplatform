#!/usr/bin/env python3
"""Reproducible HTTP + Kafka projection benchmark. Use only against disposable synthetic-data environments."""
import argparse
import concurrent.futures
import datetime as dt
import json
import math
import pathlib
import time
import urllib.request
import uuid

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--base-url", default="http://localhost:8080")
parser.add_argument("--requests", type=int, default=100)
parser.add_argument("--concurrency", type=int, default=10)
parser.add_argument("--tenant", default="demo-alpha")
parser.add_argument("--start-days", type=int, default=7)
parser.add_argument("--timeout", type=int, default=120)
parser.add_argument("--output", default="benchmark/results/latest.json")
args = parser.parse_args()
if min(args.requests, args.concurrency, args.timeout) < 1:
    parser.error("requests, concurrency and timeout must be positive")

def req(path, method="GET", body=None, token=None, key=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if key:
        headers["Idempotency-Key"] = key
    request = urllib.request.Request(args.base_url.rstrip("/") + path, method=method,
        headers=headers, data=json.dumps(body).encode() if body is not None else None)
    with urllib.request.urlopen(request, timeout=15) as response:
        return json.load(response)["data"]

run = uuid.uuid4().hex
auth = req("/api/auth/register", "POST", {
    "name": "Synthetic Benchmark", "email": f"benchmark-{run}@example.invalid",
    "password": "Demo-" + run, "tenantId": args.tenant})
token = auth["token"]
doctors = req("/api/doctors", token=token)
if not doctors:
    raise SystemExit("No doctors in demo tenant")
jobs = []
# Discover genuinely free slots rather than treating conflicts as lost events.
day = dt.date.today() + dt.timedelta(days=max(1,args.start_days))
while len(jobs) < args.requests:
    for doctor in doctors:
        slots = req(f'/api/doctors/{doctor["id"]}/slots?date={day.isoformat()}', token=token)
        for slot in slots:
            if slot["available"]:
                jobs.append({"doctorId": doctor["id"], "appointmentDate": day.isoformat(), "startTime": slot["startTime"]})
                if len(jobs) == args.requests:
                    break
        if len(jobs) == args.requests:
            break
    day += dt.timedelta(days=1)
    if day > dt.date.today() + dt.timedelta(days=args.start_days+365):
        raise SystemExit("Could not allocate sufficient free slots")

def book(job):
    i, body = job
    start = time.monotonic()
    try:
        appointment=req("/api/appointments","POST",body,token,f"{run}-{i}")
        return (appointment["id"], (time.monotonic()-start)*1000, None)
    except Exception as e:
        return (None, (time.monotonic()-start)*1000, type(e).__name__ + ": " + str(e))

started = time.monotonic()
with concurrent.futures.ThreadPoolExecutor(max_workers=args.concurrency) as pool:
    outcomes = list(pool.map(book,enumerate(jobs)))
booking_seconds = time.monotonic()-started
successes = [o for o in outcomes if o[0]]
ids = {o[0] for o in successes}
pending = set(ids)
errors = [o[2] for o in outcomes if o[2]]
deadline = time.monotonic()+args.timeout
def notification_done(apt):
    try:
        result = req("/api/appointments/"+apt+"/events",token=token)
        return apt if any(e["eventType"]=="APPOINTMENT_BOOKED" and e["status"]=="PROCESSED" for e in result) else None
    except Exception:
        return None
with concurrent.futures.ThreadPoolExecutor(max_workers=args.concurrency) as pool:
    while pending and time.monotonic()<deadline:
        done = set(filter(None,pool.map(notification_done,list(pending))))
        pending -= done
        if pending:
            time.sleep(0.5)
elapsed = time.monotonic()-started
latencies = sorted(o[1] for o in successes)
def percentile(p):
    return round(latencies[max(0,math.ceil(p*len(latencies))-1)],2) if latencies else None
result = {
    "utc": dt.datetime.now(dt.timezone.utc).isoformat(),"run_id":run,"base_url":args.base_url,
    "requested_bookings":args.requests,"concurrency":args.concurrency,"successful_http_bookings":len(successes),
    "distinct_appointments":len(ids),"completed_notification_projections": len(ids)-len(pending),
    "http_errors":errors,"unprocessed_count":len(pending),"http_latency_p50_ms":percentile(.5),
    "http_latency_p95_ms":percentile(.95),"booking_throughput_per_second":round(len(successes)/booking_seconds,2),
    "end_to_end_elapsed_seconds":round(elapsed,3),"end_to_end_throughput_per_second":round((len(ids)-len(pending))/elapsed,2),
    "completion_ratio":round((len(ids)-len(pending))/args.requests,4),
}
print(json.dumps(result,indent=2))
path = pathlib.Path(args.output)
path.parent.mkdir(parents=True,exist_ok=True)
path.write_text(json.dumps(result,indent=2)+"\n")
raise SystemExit(0 if len(ids)==args.requests and not pending else 1)
