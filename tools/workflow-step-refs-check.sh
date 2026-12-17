#!/usr/bin/env bash
# M7/7F-local(검토 r2 R2-H1, r3 에서 술어를 단단히 함) — 워크플로의 조건·식이 **없는 step id** 를
# 가리키는지 잰다.
#
# 왜 있는가: r1 이 빌드 step 둘을 하나로 합치면서(`build_web`·`build_proxy` → `build_web_proxy`)
# 취약점 게이트 두 step 의 조건은 **옛 id 를 그대로** 가리켰다. Actions 에서 없는 step 의
# `outcome` 은 null 이라 `== 'success'` 가 거짓이 되고, 두 게이트는 **매 실행 조용히 skipped**
# 였다 — 실패가 아니라 부재라서 job 은 초록이었다.
#
# 술어: **job 마다** 그 job 의 어느 자리에서든 참조하는 `steps.<id>` 전부가 그 job 에 정의된 id
# 집합 안에 있어야 한다(Actions 의 `steps` 문맥은 job 안으로 닫혀 있다).
#
# **파서 선택(계약 D-7F-7)**: 진짜 YAML 파서를 쓰고 싶었으나 이 검사는 `container` job 에서 돌고
# 그 job 이 설치하는 것은 Java·Gradle 뿐이다. 저장소가 고정한 `pyyaml` 은 `ml-engine` job 의
# uv 환경 안에만 있고, 러너의 주변 python 패키지에 기대는 것은 「러너에 도구가 없으면 로컬 초록은
# 의미가 없다」 그 자체다. 그래서 **새 의존 0(awk)** 으로 가되, 읽지 못하는 표기는 통과가 아니라
# **정지(exit 2)** 로 둔다 — 열거가 아니라 구성이다.
#
# r3 이 닫은 것:
#   · id 는 **step 항목 자리**에서만 센다(`run:` 본문의 `id:` 한 줄이 가짜 정의를 만들지 못한다).
#   · 블록 스칼라(`|`·`>`) 본문을 추적해 id 집계에서 뺀다. 참조는 **본문에서도** 줍는다
#     (`run:`·`env:` 안의 `${{ steps.… }}` 도 같은 부류의 조용한 결함이다).
#   · `if:` 를 블록 스칼라로 쓰면 **exit 2**(이 저장소는 한 줄로만 쓴다 — 읽지 못하는 형태는 정지).
#   · 흐름 매핑 step(`- {id: …}`)도 **exit 2**.
#   · 색인 표기 `steps['id']`·`steps["id"]` 를 함께 센다.
#   · 끝에 점이 없는 참조(`toJSON(steps.foo)`)도 센다.
#   · 주석은 따옴표 밖의 `#` 부터 잘라낸다(주석 속 이름은 참조가 아니다).
#   · 따옴표로 쓴 id 정의(`id: "foo"`)도 정의로 센다(r3 이 남긴 fail-closed 오탐 제거).
#
# **범위 밖**: `needs.<job>` 참조는 이 검사가 보지 않는다(job 간 의존은 다른 축이고 이 워크플로는
# 오늘 `needs` 를 쓰지 않는다). `${{ }}` 안의 동적 조립(`steps[format(…)]`)도 보지 않는다 —
# 색인 표기 규칙에 걸리지 않고 조용히 빠지므로, 그런 표기가 들어오는 날 이 줄을 고친다.
#
# 실행:
#
#     ./tools/workflow-step-refs-check.sh .github/workflows/ci.yml
set -euo pipefail

# **파일 하나 또는 디렉터리를 받는다**(M17/17M). 디렉터리를 받는 쪽이 기본이어야 한다 — 파일
# 이름을 CI 가 인자로 들고 있으면 **새 워크플로는 아무 게이트에도 안 걸린 채 태어난다**(이
# 저장소의 핀 게이트가 처음부터 디렉터리를 받는 이유가 그것이다). 예약 감시 워크플로가 더해지는
# 순간이 그 사각이 열리는 순간이었다.
TARGET="${1:-}"
[ -n "$TARGET" ] || { echo "사용법: $0 <워크플로 yml 또는 디렉터리>" >&2; exit 2; }
WORKFLOW_FILES=()
if [ -d "$TARGET" ]; then
  while IFS= read -r _f; do WORKFLOW_FILES+=("$_f"); done < <(
    find "$TARGET" -maxdepth 1 -type f \( -name '*.yml' -o -name '*.yaml' \) | sort
  )
  [ "${#WORKFLOW_FILES[@]}" -gt 0 ] \
    || { echo "디렉터리에 워크플로 파일이 없다: $TARGET(판정 불가)" >&2; exit 2; }
elif [ -f "$TARGET" ]; then
  WORKFLOW_FILES=("$TARGET")
else
  echo "워크플로 파일도 디렉터리도 아니다: $TARGET" >&2; exit 2
fi

# 양성 대조 하한 — **현 실측(2026-12-17, 취약점 스캔 분리 뒤, `ci.yml`): job 5 · step id 16 · `steps.<id>` 참조 6.**
# 이미지 취약점 스캔이 `vuln-scan.yml` 로 옮겨 가며 줄었다(그 파일: job 1 · step id 7 · 참조 11 · 합계: job 7 · id 23 · 참조 17).
# 앞 실측은 같은 날 `ci.yml` 의 job 5 · step id 21 · `steps.<id>` 참조 22 였고, 그 앞은
# 2026-11-06 의 job 5 · id 15 · 참조 18 이었다. chore/ci-check-job-dedup 이 `check` job 의
# S-20 을 조건부로 돌리며 id 여섯(CI 전용 표지)과 조건식 참조 넷을 더했다. 그 앞은 2026-10-19 의
# job 4 · id 14 · 참조 17 이고, M9/adr07-pitest 가 `mutation` job 을 더하며 셋이 하나씩 올랐다.
# 하한은 **2026-10-19 실측의 절반(내림)이고 그대로 둔다** — 잡으려는 것은 「조금 줄었다」가 아니라
# **「훑지 못했다」**다. 한두 개가 조용히 사라지는 경우는 하한이 아니라 위의 **exit 2 표기 거부**가
# 받는다(cr R3-2·R3-4). 위 수를 갱신하는 이유는 모수를 읽는 독자가 틀린 수를 근거로 쓰지 않게 하는
# 것뿐이다.
#
# **하한은 훑은 파일 전체의 합**이다(M17/17M). 파일마다 걸면 step id 도 참조도 0 인 작은
# 워크플로(예약 감시)가 「훑지 못했다」로 읽혀, 하한이 잡으려던 것과 반대 방향으로 붉는다.
# 합으로 두면 하한의 뜻이 그대로다 — 「이 검사가 아무것도 읽지 못한 상태를 통과시키지 않는다」.
MIN_JOBS=2
MIN_IDS=7
MIN_REFS=8

TOTAL_JOBS=0
TOTAL_IDS=0
TOTAL_REFS=0
DANGLING_ALL=""

# 파일 하나를 훑는다. **awk 는 파일마다 새로 돈다** — 한 호출에 여러 파일을 주면 `job` 상태와
# `NR` 이 파일 경계를 넘어 흐르고, 다른 파일의 같은 이름 job 이 id 집합을 섞어 **매달린 참조를
# 가린다**. 파서를 건드리지 않고 구동부만 돌린다.
_scan_one() {
  local WORKFLOW="$1" report counts njobs nids nrefs bad dangling

  report="$(
  awk '
    function strip_comment(s,   i, c, q) {
      q = ""
      for (i = 1; i <= length(s); i++) {
        c = substr(s, i, 1)
        if (q != "") { if (c == q) q = "" }
        else if (c == "\"" || c == "\047") { q = c }
        else if (c == "#" && (i == 1 || substr(s, i - 1, 1) ~ /[ \t]/)) { return substr(s, 1, i - 1) }
      }
      return s
    }
    function indent_of(s) { match(s, /^ */); return RLENGTH }
    function scan_refs(s,   rest, hit, name) {
      rest = s
      while (match(rest, /steps(\.[A-Za-z0-9_-]+|\[ *["\047][A-Za-z0-9_-]+["\047] *\])/)) {
        hit = substr(rest, RSTART, RLENGTH)
        rest = substr(rest, RSTART + RLENGTH)
        name = hit
        sub(/^steps/, "", name)
        gsub(/[].[ "\047]/, "", name)
        if (name != "") { if (!((job "\t" name) in refs)) refs[job "\t" name] = NR; nrefs++ }
      }
    }
    function unsupported(what) { printf "UNSUPPORTED\t%s\t%d\n", what, NR; bad = 1 }
    {
      line = strip_comment($0)
      ind = indent_of(line)
      body = line
      sub(/^ +/, "", body)
      sub(/[ \t]+$/, "", body)
      blank = (body == "")
    }
    # 블록 스칼라 본문 — id 집계에서 빼고, 참조는 줍는다.
    inblock {
      if (blank || ind > block_indent) { if (job != "") scan_refs(line); next }
      inblock = 0
    }
    # ① YAML 앵커·별칭. 별칭 줄에는 텍스트가 없어 참조가 **보이지 않는다**(워크플로 수준 `env:`
    # 에 앵커를 두고 `if: *별칭` 으로 쓰면 매달린 참조가 통째로 숨는다 — r4 vr R4-M2 ⓐ).
    # 따옴표 밖의 `&이름`·`*이름` 토큰이 보이면 읽지 못하는 표기로 정지한다.
    line ~ /(^|[ \t[{,])[&*][A-Za-z0-9_-]+([ \t\]},]|$)/ { unsupported("YAML 앵커·별칭 — 별칭이 가리키는 값을 이 검사가 풀지 못한다") }
    /^jobs:[ \t]*$/ { injobs = 1; job = ""; next }
    injobs && ind == 0 && !blank { injobs = 0; job = "" }
    injobs && ind == 2 && body ~ /^[A-Za-z0-9_.-]+:$/ {
      job = body; sub(/:$/, "", job); njobs++
      step_key_indent = -1; steps_key_indent = -1; next
    }
    # ② `jobs:` 아래 들여쓰기 2 의 줄인데 job 머리 패턴이 아니면 정지한다. 따옴표 친 job 키
    # (`"container":`)가 job 머리로 인식되지 않으면 그 job 의 줄이 **앞 job 에 합쳐져**, 남의
    # id 를 가리키는 매달린 조건이 정의된 것처럼 보인다(r4 vr R4-M2 ⓑ).
    injobs && ind == 2 && !blank { unsupported("jobs: 아래 들여쓰기 2 의 줄이 job 머리 형태가 아니다(따옴표 친 job 키 등)") }
    job == "" { next }
    {
      scan_refs(line)
      # ③ 동적 색인 `steps[format(…)]` 처럼 **정적으로 읽을 수 없는** 색인은 통과가 아니라 정지다.
      # 머리 주석이 「범위 밖」으로 적던 자리인데, 그날이 왔음을 알리는 장치가 없었다(cr R4-2).
      if (line ~ /steps\[/ && line !~ /steps\[ *["\047][A-Za-z0-9_-]+["\047] *\]/) {
        unsupported("동적 색인 steps[…] — 정적으로 읽을 수 없는 표기")
      }
      # `steps:` 키를 만나면 그 아래 목록만 step 항목으로 본다(r4 cr R4-8). 앞 판은 job 안의
      # **어떤** `- ` 항목으로도 창이 갱신돼, `with:`·`env:` 아래 중첩 목록이 생기면 그 뒤의 진짜
      # `id:` 가 창 밖으로 밀려 **정의를 놓치고 거짓 DANGLING** 이 났다(fail-closed 이지만 오답).
      if (body ~ /^steps:[ \t]*$/) { steps_key_indent = ind; step_key_indent = -1 }
      if (body ~ /^- / && steps_key_indent >= 0 && ind == steps_key_indent + 2) {
        if (body ~ /^- *\{/) { unsupported("흐름 매핑 step(- {…}) — 이 검사가 읽지 못하는 표기") }
        step_key_indent = ind + 2
        if (body ~ /^- +id: *["\047]?[A-Za-z0-9_-]+["\047]? *$/) {
          v = body; sub(/^- +id: */, "", v); gsub(/["\047 ]/, "", v)
          defined[job "\t" v] = 1; nids++
        }
      }
      else if (step_key_indent > 0 && ind == step_key_indent && body ~ /^id: *["\047]?[A-Za-z0-9_-]+["\047]? *$/) {
        v = body; sub(/^id: */, "", v); gsub(/["\047 ]/, "", v)
        defined[job "\t" v] = 1; nids++
      }
      if (body ~ /:[ \t]*[|>][-+0-9]*$/) {
        key = body; sub(/^- +/, "", key); sub(/:[ \t]*[|>][-+0-9]*$/, "", key)
        if (key == "if") { unsupported("블록 스칼라 if:(이 저장소는 if: 를 한 줄로만 쓴다)") }
        inblock = 1; block_indent = ind
      }
    }
    END {
      for (k in refs) {
        split(k, a, "\t")
        if (!(k in defined)) printf "DANGLING\t%s\t%s\t%d\n", a[1], a[2], refs[k]
      }
      printf "COUNT\t%d\t%d\t%d\t%d\n", njobs, nids, nrefs, bad
    }
    ' "$WORKFLOW"
  )"

  counts="$(printf '%s\n' "$report" | awk -F'\t' '$1=="COUNT" {print $2, $3, $4, $5}')"
  set -- $counts
  njobs="${1:-0}"; nids="${2:-0}"; nrefs="${3:-0}"; bad="${4:-0}"

  if [ "$bad" != "0" ]; then
    echo "워크플로에 이 검사가 읽지 못하는 표기가 있다 — 통과시키지 않고 정지한다(판정 불가): ${WORKFLOW}" >&2
    printf '%s\n' "$report" | awk -F'\t' '$1=="UNSUPPORTED" {printf "  %d행: %s\n", $3, $2}' | sort -n >&2
    exit 2
  fi

  dangling="$(printf '%s\n' "$report" \
    | awk -F'\t' -v f="$WORKFLOW" '$1=="DANGLING" {printf "  %s %s행: job %s 의 식이 없는 step id 를 가리킨다: %s\n", f, $4, $2, $3}' \
    | sort -n)"
  [ -z "$dangling" ] || DANGLING_ALL="${DANGLING_ALL}${dangling}"$'\n'

  TOTAL_JOBS=$((TOTAL_JOBS + njobs))
  TOTAL_IDS=$((TOTAL_IDS + nids))
  TOTAL_REFS=$((TOTAL_REFS + nrefs))
  echo "  ${WORKFLOW}: job ${njobs} · id ${nids} · 참조 ${nrefs}"
}

for _wf in "${WORKFLOW_FILES[@]}"; do _scan_one "$_wf"; done

if [ "$TOTAL_JOBS" -lt "$MIN_JOBS" ] || [ "$TOTAL_IDS" -lt "$MIN_IDS" ] || [ "$TOTAL_REFS" -lt "$MIN_REFS" ]; then
  echo "워크플로를 훑지 못했다 — 합계 job ${TOTAL_JOBS}(하한 ${MIN_JOBS}) · id ${TOTAL_IDS}(하한 ${MIN_IDS}) · 참조 ${TOTAL_REFS}(하한 ${MIN_REFS}): ${TARGET}(판정 불가)" >&2
  exit 2
fi

if [ -n "$DANGLING_ALL" ]; then
  echo "워크플로 step 참조 위반 — 없는 id 를 가리키는 조건은 **실패가 아니라 영원한 skip** 이다:" >&2
  printf '%s' "$DANGLING_ALL" >&2
  exit 1
fi

echo "워크플로 step 참조 통과 — 파일 ${#WORKFLOW_FILES[@]} · 합계 job ${TOTAL_JOBS} · id ${TOTAL_IDS} · steps.<id> 참조 ${TOTAL_REFS} · 매달린 참조 0 (${TARGET})"
