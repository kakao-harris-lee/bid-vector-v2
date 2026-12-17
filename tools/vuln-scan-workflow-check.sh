#!/usr/bin/env bash
# 취약점 스캔 워크플로의 구조와 게이트 자신의 음성 대조를 잰다.
# 인자 둘은 임시 사본을 판정할 때 쓴다: <vuln-scan.yml> <ci.yml>.
set -euo pipefail

TOOLS="$(cd "$(dirname "$0")" && pwd)"
cd "$(dirname "$0")/.."
WF="${1:-.github/workflows/vuln-scan.yml}"
CI="${2:-.github/workflows/ci.yml}"
[ -f "$WF" ] || { echo "vuln-scan-workflow-check: 워크플로가 없다: $WF" >&2; exit 2; }
[ -f "$CI" ] || { echo "vuln-scan-workflow-check: CI 워크플로가 없다: $CI" >&2; exit 2; }
command -v python3 >/dev/null 2>&1 \
  || { echo "vuln-scan-workflow-check: python3 가 필요하다" >&2; exit 2; }

python3 "$TOOLS/vuln-scan-workflow-contract.py" "$WF" "$CI"
