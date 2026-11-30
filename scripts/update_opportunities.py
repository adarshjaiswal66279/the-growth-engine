#!/usr/bin/env python3
"""Refresh the cached India-eligible remote jobs feed from Jobicy's public API."""
import json
import os
import sys
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "data" / "opportunities.json"
BASE = "https://jobicy.com/api/v2/remote-jobs"
HEADERS = {
    "Accept": "application/json",
    "User-Agent": "TheGrowthEngine-CareerHub/1.0 (public job discovery; source attribution preserved)",
}
MAX_PAGES = 3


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
    geo = clean(job.get("jobGeo")).lower()
    # "Anywhere" is explicitly open globally; otherwise require India to be named.
    return geo == "anywhere" or "india" in geo


def classify(job):
    title = clean(job.get("jobTitle")).lower()
    types = " ".join(job.get("jobType") or []).lower()
    return "internships" if "intern" in title or "intern" in types else "jobs"


def main():
    jobs = []
    cursor = None
    pages = 0
    while pages < MAX_PAGES:
        params = {"count": "100", "geo": "india"}
        if cursor:
            params["cursor"] = cursor
        url = BASE + "?" + urllib.parse.urlencode(params)
        payload = fetch_json(url)
        if payload.get("success") is False:
            raise RuntimeError(clean(payload.get("error")) or "Jobicy API reported failure")
        batch = payload.get("jobs")
        if not isinstance(batch, list):
            raise RuntimeError("Jobicy API response did not contain a jobs array")
        for job in batch:
            if not isinstance(job, dict) or not is_india_eligible(job):
                continue
            title = clean(job.get("jobTitle"))
            company = clean(job.get("companyName"))
            source_url = clean(job.get("url"))
            if not title or not company or not source_url.startswith("https://"):
                continue
            pub_date = clean(job.get("pubDate"))
            jobs.append({
                "id": str(job.get("id") or source_url),
                "type": classify(job),
                "cost": "all",
                "title": title,
                "company": company,
                "desc": clean(job.get("jobExcerpt")) or "Open the original listing to review responsibilities and eligibility.",
                "source": "Jobicy",
                "tag": "India-eligible remote · verify details",
                "url": source_url,
                "location": clean(job.get("jobGeo")) or "Remote",
                "employmentType": ", ".join(job.get("jobType") or []) or "Not specified",
                "level": clean(job.get("jobLevel")) or "Not specified",
                "date": pub_date,
                "salaryMin": job.get("salaryMin"),
                "salaryMax": job.get("salaryMax"),
                "salaryCurrency": clean(job.get("salaryCurrency")),
                "salaryPeriod": clean(job.get("salaryPeriod")),
                "tags": job.get("jobIndustry") if isinstance(job.get("jobIndustry"), list) else [],
            })
        cursor = payload.get("nextCursor")
        pages += 1
        if not cursor:
            break

    # Keep one canonical record per source ID and sort newest first.
    unique = {}
    for job in jobs:
        unique[job["id"]] = job
    jobs = sorted(unique.values(), key=lambda x: x.get("date") or "", reverse=True)

    result = {
        "schemaVersion": 1,
        "source": "Jobicy public remote jobs API",
        "scope": "India-eligible remote roles only (India or explicitly worldwide eligibility)",
        "generatedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "windowNote": "The source API returns recent listings. A listing disappearing from this feed does not by itself prove the role has closed.",
        "jobCount": len(jobs),
        "jobs": jobs,
    }
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    temp = OUTPUT.with_suffix(".json.tmp")
    temp.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temp.replace(OUTPUT)
    print(f"Updated {OUTPUT.relative_to(ROOT)} with {len(jobs)} India-eligible remote listings across {pages} page(s).")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"Feed refresh failed; existing data was preserved: {exc}", file=sys.stderr)
        sys.exit(1)
