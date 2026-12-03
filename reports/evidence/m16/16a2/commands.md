# M16 / 16A2 — 실행한 명령과 핵심 결과

base `fbce377417bb2d690c2cd6c4548ebf445c561507`(main · PR #231 머지 커밋) · worktree
`/home/deploy/project/bid-vector-v2-16a2` · 브랜치 `feat/m16a2-award-collection`.

출력 전문은 싣지 않는다 — 명령과 **핵심 결과 한 줄**이다. 실측값은 손으로 적지 않고 명령이 찍게 한다.

## 착수 실측

```bash
# 러너·배선·속성·창 정책·오퍼레이션 표
command grep -rn 'AWARD_COLLECTION_RANGE_POLICY' --include=*.kt .
command grep -rn 'getScsbid\|getOpeng\|getBid' --include=*.kt app/src/main/kotlin
# 승격이 이 갈래의 적재 축을 읽는가
command grep -rn 'OPENING_AWARD_LIST' --include=*.kt .
# 포털 한도의 기준
command grep -rn 'operation 별\|키 × operation' docs/runbook/m6-6g-real-collection.md
```

- 핵심 결과: 러너 `AwardCollectionRunner` + 배선 `AwardCollectionWiring` 이 **있고** 운영 주기용 인자가
  전부 있다(기본값 없음 — 창·업종·상한 둘·실행 상태). 창 상한은 이 갈래의 정책 인스턴스(`maxSpanDays`)다.
  승격은 이 갈래의 축을 **목록 축 둘 가운데 하나**로 읽는다(`PromoteOpeningAxisClassTest`). 한도는
  **키 × operation × 일 1,000** 이고 두 갈래의 operation 집합이 서로소다. → 전문 `_workspace/m16-16a2/01_survey.md`
- **6G 에 낙찰 갈래의 실 수집 기록이 없다**(그 문서의 「낙찰」 언급 셋은 전부 다른 축) — 창·호출 수·소요의
  수가 없다는 사실이 알려진 제한 1 이다.

## RED — 가드 단언을 먼저 붉게 본다

가드 절을 넣고 **래퍼를 치운 뒤** 전건을 돌렸다.

```bash
mv tools/prod-award-collection.sh <저장소 밖>
./tools/prod-guards-check.sh
```

- 핵심 결과: **RED** — 새 절의 단언이 붉고(`exit 127 ≠ 3` 계열) 앞 절들은 그대로 초록이다.
  붉은 수는 로그에서 센다: `command grep 'BAD ' <로그> | command grep -c '낙찰수집'`.
- 그 run 에서 `_expect_no_log ' run --rm'`(호출 0 회 대조)는 **공허하게** 초록이었다 — 래퍼가 없으니
  아무것도 부르지 않는다. 그 단언의 하중은 아래 변이 m2 가 받는다.

## 전건 — acceptance

```bash
./tools/prod-guards-check.sh
bash -n tools/prod-award-collection.sh tools/prod-env.sh tools/prod-guards-check.sh
~/.local/bin/bv-build.sh ./gradlew --no-daemon check --continue
tools/one-command-check.sh
```

- `prod-guards-check.sh`: **exit 0 · 어긋남 0**. 통과 수는 마지막 줄이 찍는다(`통과 <N> · 어긋남 0`).
  이 slice 가 더한 수는 두 실행의 차이고, 절 단위로는
  `command grep ' ok   — ' <로그> | command grep -c '낙찰수집'` 과 같은 명령의 `'^  ok   — award-collection '`
  (신호 케이스) 합이다.
- `bash -n` 셋: **exit 0**(문법).
- Kotlin `check --continue`: **BUILD SUCCESSFUL** · ` FAILED$` 로 끝나는 줄 **0** · 실제 실행된 test
  task 는 로그가 찍는다(`command grep -cE '^> Task :[a-z-]+:test$'`) — 변경이 셸·문서뿐이라 나머지
  모듈은 캐시에서 온다. 세 축을 **함께** 보는 이유는 `check` 가 첫 빨강에서 멈추기 때문이다.
- `one-command-check.sh`: Kotlin 전건 + `qualityBaseline` + Python 전건 + web 전건. **판정 정본은
  PR 의 조치 코멘트**다(이 파일에 넣으려는 시도가 커밋을 또 낳는다 — evidence-pack 규율).

## 변이 실측 — 바꿔치우고 전건을 돌린다

변이는 **더하지 않고 바꿔치운다**. 변이 전에 커밋해 `git status --porcelain` 이 빈 출력임을 확인하고,
변이마다 전건 가드를 돌린 뒤 `git checkout -- <래퍼>` 로 되돌렸다. 구동기는
`<scratchpad>/mutate.sh` 이고 변이마다 「파일이 실제로 바뀌었는가」를 먼저 센다(바뀌지 않으면 중단).

| # | 무엇을 바꿔치웠나 | 붉은 단언 |
|---|---|---|
| m1 | 창의 끝을 `+6 days` → `+5 days` | argv 항목열 등식 셋(주 선택 세 갈래 전부) |
| m2 | 개찰 표식 게이트를 `if false` 로 | 「표식이 없으면 exit 0」 · 기다리는 주 문면 둘 · **호출 0 회 대조 둘** · 「자리를 남기지 않는다」 |
| m3 | 완결 표식을 `0)` 가지에서 `2)` 가지로 옮김 | 「러너 0: 표식이 선다」 · 「러너 2: 표식이 서지 않는다」 |
| m4 | 차단 어휘를 닫힌 토큰 → 타입 이름(`AccessBlocked`) | 「러너 2 → 래퍼 8」 · 차단 문면 · **어휘 등식** |
| m5 | 메시지 경계 앵커 `(^|: )` → 빈 문자열 | **음성 대조 ⓑ**(줄 가운데 꼴이 열린다 — 「러너 2 → 래퍼 2」가 8 이 된다) · 어휘 등식 |
| m6 | 하루 몫 자리에 누적 상한 값을 실음 | argv 항목열 등식 셋 |
| m7 | 시작 주 하한을 `2026-09-28` 로 | **하한 등식**(두 래퍼의 값 비교) · 「하한보다 이른 시작 주」 거절 |
| m8 | 완결 표식과 **함께 개찰 표식도** 쓴다 | ⑥ 개찰 자리 무접촉(아래) |

**m8 이 공허한 단언 하나를 찾았다.** 처음의 ⑥ 는 개찰 갈래 자리의 **이름 목록**(`ls -A`)만 run 앞뒤로
맞댔고, 그 변이는 **이미 있는 표식을 덮어쓰므로** 이름이 바뀌지 않아 **초록이었다**. fixture 의 표식에
표지 바이트를 넣고 지문을 **이름·종류·크기**로 바꾼 뒤 같은 변이가 붉다(크기 1 → 0 을 문면이 보인다).
운영의 그 표식은 빈 파일이고 래퍼는 `-e` 만 보므로 거동은 달라지지 않는다. 그 보강은 별 커밋이다.

**통제군**: 보강 뒤 깨끗한 트리에서 전건이 **exit 0 · 어긋남 0** 이고 통과 수가 변이 전과 같다.

## 중복 래칫 — 짝을 늘리지 않았는가

`tools/duplication-ratchet.py` 는 **PR #230 이 들여오는 게이트**이고 base main 에는 없다. 그래서 셸 축만
떼어 낸 probe 로 **두 꼴에서** 쟀다(모집단을 `git ls-files` 가 아니라 파일 시스템 glob 으로 잡는다 —
그 게이트는 추적 전엔 미추적 신설 파일을 보지 못한다).

```bash
python3 -I <scratchpad>/shell-dup-probe.py <저장소> tools/prod-award-collection.sh
# #230 뒤 꼴: pr230 worktree 의 tools/ 사본 + 이 래퍼
```

- 핵심 결과: **이 파일이 끼는 짝 0** — main 꼴과 #230 뒤 꼴 **둘 다**에서 0 이다. #230 worktree 에서
  그 게이트를 직접 돌린 값은 **셸 축 5/5**(여유 0)이므로 짝 하나라도 늘면 붉는다. 0 인 사유는 지역
  이름과 호출 순서가 달라 8 줄 축어 창이 서지 않는 것이고, #230 뒤에는 다른 두 래퍼가 그 블록을
  **버리므로** 이 사본이 유일해진다.

## 누출 어휘

```bash
command grep -ciE -f config/quality/leak-patterns.txt <편집한 파일>
# 내가 더한 줄만: git diff HEAD -- <파일> | command grep '^+' | ... | command grep -ciE -f ...
```

- 핵심 결과: 편집한 일곱 파일 가운데 둘(운영 runbook · capability-map)이 0 이 아니지만 **내가 더한
  줄에서는 둘 다 0** 이고, base 쪽 계수와 같다(기존 줄이다). 신설·그 밖의 다섯은 0 이다.

## main 병합 — PR #230 머지 뒤

```bash
git fetch origin && git merge --no-ff origin/main   # main 9099ab64d
# 합집합 함정
command grep -vE '^#|^[[:space:]]*$' config/quality/gate-tests.properties | sed 's/=.*//' | LC_ALL=C sort | uniq -d
# 가드가 grep 하는 어휘가 병합 뒤에도 있는가(그 PR 이 CollectionAttemptLedger.kt 를 만졌다)
command grep -cF 'TruncationCause.AccessBlocked -> "ACCESS_BLOCKED"' procurement/src/main/kotlin/bidvector/procurement/CollectionAttemptLedger.kt
```

- 핵심 결과: **충돌 0 · 부모 둘** · `gate-tests.properties` 중복 키 **0** · 등재본 둘의 데이터 줄 수와
  중복 줄 수가 병합 전과 **같다**(그 PR 이 두 파일을 만지지 않았다) · 가드의 어휘 셋이 **각각 1 건**.
- 그 뒤 **release 문맥 블록 29 줄을 `_prod_release_context` 호출 한 줄로** 바꿨다(제한 3 이 닫혔다).
  치환 뒤 중복 대입이 없는지(`REL=`·`COMPOSE=(` 각각 1 건)와 `bash -n` 을 함께 쟀다.
- **셸 중복 래칫**(이제 `tools/one-command-check.sh` 안에서 돈다): 병합 트리에서 **짝 5/5 · 이 파일이
  끼는 짝 0**. 앞 라운드의 probe 값과 같다.

## 범위 — 건드리지 않은 것

```bash
git diff --name-status <base>..HEAD
git log --oneline <base>..HEAD -- CLAUDE.md .claude/
```

- 도메인 거동(`workflow/**`·`adapters/**`·`procurement/**`·`settlement/**`)과 `app/**`: **변경 0**
  (착수 실측이 「인자가 전부 있다」를 재어 in_scope 의 조건절이 서지 않았다).
- **개찰 갈래 래퍼 둘(`tools/prod-opening-*.sh`): 변경 0** — `git diff --stat <base>..HEAD --
  tools/prod-opening-collection.sh tools/prod-opening-promote.sh` 가 빈 출력이고, 그 절의 단언이 전건에서
  그대로 초록이다(거동 무변경의 계수).
- `tools/prod-env.sh`·`tools/one-command-check.sh`: 변경 0(쓰려는 술어가 전부 이미 있고 `award-list` 도
  등재돼 있었다 · 이 러너는 one-command 의 여정에 타지 않는다).
- 마이그레이션 · `contracts/**` · `/etc` · systemd 실제 설치 · 조달청 실호출 · 운영 DB 쓰기: **0**.
- 하네스 레인 변경: 없다(위 둘째 명령이 빈 출력).
