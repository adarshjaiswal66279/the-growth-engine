#!/usr/bin/env python3
"""Refresh India-eligible remote jobs and remove listings explicitly marked closed."""
import json
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "data" / "opportunities.json"
BASE = "https://jobicy.com/api/jobs"
HEADERS = {
    "Accept": "application/json",
    "User-Agent": "TheGrowthEngine-CareerHub/1.0 (public job discovery; source attribution preserved)",
}
MAX_PAGES = 3
REQUEST_GAP_SECONDS = 1.1


def fetch_json(url):
    request = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(request, timeout=30) as response:
        if response.status != 200:
            raise RuntimeError(f"Source returned HTTP {response.status}")
        return json.loads(response.read().decode("utf-8"))


def clean(value):
    if isinstance(value, str):
        return value.strip()
    return ""


def is_india_eligible(job):
    # Include India-specific roles and globally unrestricted remote roles; label the latter clearly.
    geo = clean(job.get("jobGeo")).lower()
    return "india" in geo or geo == "anywhere"


def classify(job):
    title = clean(job.get("jobTitle")).lower()
    types = " ".join(job.get("jobType") or []).lower()
    return "internships" if "intern" in title or "intern" in types else "jobs"


def read_previous_jobs():
    try:
        data = json.loads(OUTPUT.read_text(encoding="utf-8"))
        jobs = data.get("jobs", [])
        return [job for job in jobs if isinstance(job, dict) and job.get("id") and job.get("url")]
    except (OSError, ValueError, AttributeError):
        return []


def fetch_statuses(jobs):
    ids = []
    for job in jobs:
        value = str(job.get("id", ""))
        if value.isdigit() and int(value) > 0:
            ids.append(value)
    statuses = {}
    for batch_index, start in enumerate(range(0, len(set(ids)), 100)):
        batch = list(dict.fromkeys(ids))[start:start + 100]
        if not batch:
            continue
        if batch_index:
            time.sleep(REQUEST_GAP_SECONDS)
        url = "https://jobicy.com/api/jobs/status?" + urllib.parse.urlencode({"ids": ",".join(batch)})
        payload = fetch_json(url)
        if payload.get("success") is False:
            raise RuntimeError(clean(payload.get("error")) or "Job status API reported failure")
        for item in payload.get("jobs", []):
            if isinstance(item, dict) and item.get("id") is not None:
                statuses[str(item["id"])] = clean(item.get("status")).lower()
    return statuses


def main():
    previous = read_previous_jobs()
    jobs_by_id = {}
    cursor = None
    pages = 0

    while pages < MAX_PAGES:
        if pages:
            time.sleep(REQUEST_GAP_SECONDS)
        params = {"count": "100"}
        if cursor:
            params["cursor"] = cursor
        payload = fetch_json(BASE + "?" + urllib.parse.urlencode(params))
        if payload.get("success") is False:
            raise RuntimeError(clean(payload.get("error")) or "Job API reported failure")
        batch = payload.get("jobs")
        if not isinstance(batch, list):
            raise RuntimeError("Job API response did not contain a jobs array")

        for job in batch:
            if not isinstance(job, dict) or not is_india_eligible(job):
                continue
            title = clean(job.get("jobTitle"))
            company = clean(job.get("companyName"))
            source_url = clean(job.get("url"))
            if not title or not company or not source_url.startswith("https://"):
                continue
            job_id = str(job.get("id") or source_url)
            jobs_by_id[job_id] = {
                "id": job_id,
                "type": classify(job),
                "cost": "all",
                "title": title,
                "company": company,
                "desc": clean(job.get("jobExcerpt")) or "Open the source listing to review responsibilities and eligibility.",
                "source": "Jobicy",
                "tag": "Availability being checked",
                "url": source_url,
                "location": clean(job.get("jobGeo")) or "Not specified",
                "employmentType": ", ".join(job.get("jobType") or []) or "Not specified",
                "level": clean(job.get("jobLevel")) or "Not specified",
                "date": clean(job.get("pubDate")),
                "salaryMin": job.get("salaryMin"),
                "salaryMax": job.get("salaryMax"),
                "salaryCurrency": clean(job.get("salaryCurrency")),
                "salaryPeriod": clean(job.get("salaryPeriod")),
                "tags": job.get("jobIndustry") if isinstance(job.get("jobIndustry"), list) else [],
            }
        cursor = payload.get("nextCursor")
        pages += 1
        if not cursor:
            break

    # Retain older cached roles long enough to verify their availability, not just the 7-day feed.
    for job in previous:
        jobs_by_id.setdefault(str(job["id"]), job)

    all_jobs = list(jobs_by_id.values())
    statuses = {}
    try:
        if all_jobs:
            time.sleep(REQUEST_GAP_SECONDS)
        statuses = fetch_statuses(all_jobs)
    except Exception as exc:
        # A status API outage must never cause jobs to be falsely labelled closed.
        print(f"Warning: status check failed; availability remains unverified: {exc}", file=sys.stderr)

    verified = []
    for job in all_jobs:
        status = statuses.get(str(job.get("id", "")), "")
        if status == "closed":
            continue
        job["availability"] = status if status in ("active", "unknown") else "unverified"
        job["tag"] = ("Active on last check" if status == "active" else "Availability unverified · check source") if "india" in clean(job.get("location")).lower() else (("Worldwide remote · active on last check" if status == "active" else "Worldwide remote · verify India eligibility"))
        verified.append(job)

    verified.sort(key=lambda x: x.get("date") or "", reverse=True)
    result = {
        "schemaVersion": 1,
        "source": "Jobicy public remote jobs API",
        "scope": "India-located roles and globally unrestricted remote roles; worldwide eligibility must be verified",
        "generatedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "windowNote": "Closed listings confirmed by the source status endpoint are removed. Unknown or unavailable status is labelled unverified, not falsely marked closed.",
        "jobCount": len(verified),
        "jobs": verified,
    }
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    temp = OUTPUT.with_suffix(".json.tmp")
    temp.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temp.replace(OUTPUT)
    print(f"Updated {OUTPUT.relative_to(ROOT)} with {len(verified)} India-eligible listings across {pages} page(s).")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"Feed refresh failed; existing data was preserved: {exc}", file=sys.stderr)
        sys.exit(1)
