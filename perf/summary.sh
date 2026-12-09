#!/usr/bin/env bash
# perfTest가 쓴 결과 JSON을 마크다운 표로 보여 준다. 사용: perf/summary.sh [결과 폴더]
set -euo pipefail
dir=${1:-build/perf-metrics}
for f in "$dir"/*.json; do
  jq -r '
    "### \(.title) (`\(.metricSet)`, stable: \(.stable))",
    "",
    "| 지표 | kind | 값 | 표본 |",
    "|---|---|---|---|",
    (.metrics[] | "| \(.label) (`\(.id)`) | \(.kind) | \(.value) \(.unit) | \([.samples[]? | "\(.label): \(.value)"] | join(", ")) |"),
    "",
    (.details | to_entries[] | "<details><summary>\(.key)</summary>\n\n```sql\n\(.value | join("\n"))\n```\n</details>\n")
  ' "$f"
done
