#!/usr/bin/env bash
# M17/17F — 칸 표의 낙찰방법명을 **출하 사전 거르기의 사유**와 맞댄다(cr r1 M-4).
#
# 왜 스크립트인가: 앞 판은 이 수를 산출물 문서에 손으로 적었다. 「실측값을 손으로 적지 마라」
# 규율의 대상이고, 재생성 경로가 없으면 다음 스냅숏에서 조용히 낡는다.
#
# **거르기 술어를 다시 구현하지 않는다.** 사유의 정본은 출하 규칙 표
# (`ml_engine.evaluation.backtest.rules`)이고, 그 표가 낸 결과가 `config/quality/
# award-method-corpus.tsv` 의 사유 열이다. 이 스크립트는 그 **열을 읽을 뿐**이다 — 어댑터가
# 도메인 규칙을 다른 층에 옮겨 적으면 정규화가 어긋나 행이 조용히 빠진다(M16/16A 선례).
#
# 입력은 `policy-pack-census.sql` 의 출력 파일이다. 칸 표 두 개(합산 · 운영 창)를 각각 읽어
# 방법명을 뽑고, corpus 의 **공사 열**과 맞댄다 — 공사·용역 열이 갈리는 이름이 있으면 그 수를
# 따로 낸다(갈리는 행이 있으면 아래 「열이 갈리는 이름」이 0 이 아니다).
#
# 출력은 markdown 표 줄이다. 산출물 문서의 생성 구간이 이 출력을 그대로 담는다.
#
# 사용:
#   bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql > /tmp/census.txt
#   bash tools/census/award-method-prefilter-reading.sh /tmp/census.txt
set -euo pipefail

census="${1:-}"
if [ -z "$census" ] || [ ! -r "$census" ]; then
  echo "award-method-prefilter-reading: census 출력 파일 경로를 하나 줘라" >&2
  exit 2
fi

_reading_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
corpus="${_reading_root}/config/quality/award-method-corpus.tsv"
if [ ! -r "$corpus" ]; then
  echo "award-method-prefilter-reading: corpus 를 읽지 못했다: ${corpus}" >&2
  exit 3
fi

# 칸 표 한 구간의 방법명(3번째 칸)과 행 수(5번째 칸)를 뽑는다. 구간은 `###` 제목으로 가른다.
# `| — | 나머지 …` 집계 줄은 `^\| [0-9]` 에 걸리지 않으므로 저절로 빠진다.
_slice() { # <제목 조각>
  awk -v want="$1" '
    /^### /      { inside = (index($0, want) > 0); next }
    inside && /^\| [0-9]+ \| / {
      n = split($0, f, / \| /)
      gsub(/^[^0-9]*/, "", f[5]); gsub(/[^0-9]*$/, "", f[5])
      print f[3] "\t" f[5]
    }' "$census"
}

_reason_of() { # <방법명> — corpus 의 공사 열. 없으면 「미등재」
  local row
  row="$(command grep -F "|${1}|	" -- "$corpus" | head -1 || true)"
  if [ -z "$row" ]; then printf '미등재\n'; else printf '%s\n' "$row" | cut -f2; fi
}

_split_cols() { # <방법명> — 공사 열과 용역 열이 다르면 1
  local row c s
  row="$(command grep -F "|${1}|	" -- "$corpus" | head -1 || true)"
  [ -n "$row" ] || { printf '0\n'; return; }
  c="$(printf '%s' "$row" | cut -f2)"; s="$(printf '%s' "$row" | cut -f3)"
  if [ "$c" = "$s" ]; then printf '0\n'; else printf '1\n'; fi
}

_report() { # <구간 제목 조각> <표에 쓸 이름>
  local names total_rows none_rows split_cnt
  local -A seen=() rows_of=()
  names=0; total_rows=0; none_rows=0; split_cnt=0
  local -A reason_names=() reason_rows=()
  while IFS=$'\t' read -r method rows; do
    [ -n "$method" ] || continue
    total_rows=$((total_rows + rows))
    if [ -z "${seen[$method]:-}" ]; then
      seen[$method]=1; names=$((names + 1))
      local r; r="$(_reason_of "$method")"
      reason_names[$r]=$(( ${reason_names[$r]:-0} + 1 ))
      rows_of[$method]="$r"
      split_cnt=$((split_cnt + $(_split_cols "$method")))
    fi
    local rr="${rows_of[$method]}"
    reason_rows[$rr]=$(( ${reason_rows[$rr]:-0} + rows ))
    [ "$rr" = NONE ] && none_rows=$((none_rows + rows))
  done < <(_slice "$1")

  printf '| %s | %s | %s | %s | %s%% | %s |\n' \
    "$2" "$names" \
    "$(printf '%s\n' "${!reason_names[@]}" | LC_ALL=C sort \
        | while IFS= read -r r; do printf '%s %s · ' "$r" "${reason_names[$r]}"; done | sed 's/ · $//')" \
    "${none_rows} / ${total_rows}" \
    "$(awk -v a="$none_rows" -v b="$total_rows" 'BEGIN{ if (b==0) print "—"; else printf "%.1f", 100*a/b }')" \
    "$split_cnt"
}

echo '### 사전 거르기 사유와 맞댄 결과'
echo
echo '| 칸 표 | 방법명 수 | corpus 의 사유별 이름 수 | `NONE` 인 방법명이 든 칸의 행 수 / 구간 합 | 비율 | 공사·용역 열이 갈리는 이름 |'
echo '|---|---:|---|---:|---:|---:|'
_report '칸 표 ⓐ' '합산 상위 30칸'
_report '칸 표 ⓑ' '운영 창 상위 30칸'
