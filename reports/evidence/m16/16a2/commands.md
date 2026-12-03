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
  이름과 호출 순서가 달라 8 줄 축어 창이 서지 않는 것이다. **#230 머지 뒤로는 이 래퍼도 그 블록을
  버렸다**(호출 한 줄) — 사본 자체가 없어졌고, 수정 라운드 1 에서 그 게이트를 전건 안에서 직접 돌려
  `Shell repeated blocks: 5 / 허용 5` 를 다시 쟀다.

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

## 수정 라운드 1 — verifier F-1(high) 과 cr MEDIUM 둘

### F-1 재현 — 먼저 확인했다

```bash
python3 -I _workspace/m16-16a2/03_verifier_sim.py        # verifier 모의 그대로
# 교차 확인: 개찰 캠페인 속도를 세 판으로(주당 4~6일 · 8~12일 · 1일)
```

- 핵심 결과: **참이다.** verifier 모의가 `(60, 0)` × 5 시드이고, 속도 세 판에서도 전부 `hits 0` 이다 —
  낙찰 원문을 적재하는 시점에 관련 공고주가 미승격인 경우가 **없다**.
- 코드 사슬도 확인했다: 평시 승격이 `.promoted` 주를 건너뛰고(주 선택 루프) exit 0 에서 그 표식을
  세우므로 다시 읽는 길이 없다.

### 재승격이 래퍼만으로 서는가 — 일곱 겹 실측(전문 `_workspace/m16-16a2/05_repromote_survey.md`)

```bash
# canonical 쓰기 · 트리거 · 멱등 술어 · 관측 시각의 의미 · 읽기 축 · 질의 경계
command grep -n 'ON CONFLICT (notice_number, notice_round) DO UPDATE' adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt
command grep -n 'guard_existence_and_freshness' -A 12 adapters/src/main/resources/db/migration/V2__provenance_guard.sql
command grep -n 'fun promotionIsNew' -A 4 procurement/src/main/kotlin/bidvector/procurement/OpeningPromotion.kt
command grep -n 'walkNameOf' adapters/src/main/kotlin/bidvector/adapters/koneps/KonepsPageUriBuilder.kt
```

- 핵심 결과: **갱신된다** — upsert 의 `COALESCE` 가 빈 낙찰 칸을 채우고, 낙찰 칸 트리거의 **첫 문장**이
  `IF old_value IS NULL THEN RETURN NEW` 이며, 멱등 술어의 KDoc 이 「축 하나가 늦게 완료되는 경우도
  통과시킨다」를 **명시**한다. 관측 시각은 **우리 걷기의 벽시계**라 뒤에 걷은 행이 반드시 늦다. 낙찰 축은
  **목록 축**이어서 다른 실행 상태 디렉터리의 행도 결말 부재에서 행 시각으로 물러서서 쓰인다. 질의
  경계는 보존 창 **하한**뿐이다. → **도메인 변경 0 · 마이그레이션 0**

### 전건과 변이

```bash
./tools/prod-guards-check.sh
bash -n tools/prod-award-collection.sh tools/prod-opening-promote.sh tools/prod-env.sh tools/prod-guards-check.sh
```

- 가드: **exit 0 · 어긋남 0**. 단언 수가 라운드 전보다 늘었고(새 절 + 천장·부등식 케이스) 그 차는
  로그의 두 실행 결과가 찍는다.
- **자기 가드가 결함 하나를 잡았다**: `--award-cover-weeks ''`(빈 값)가 `${X:-기본}` 으로 **조용히
  하한이 됐다**. 「주지 않았다」와 「빈 값으로 주었다」를 따로 들고(`AWARD_COVER_GIVEN`) 모양 검사가
  끊게 바꿨다. 그 전에는 거절 케이스가 `exit 0 ≠ 3` 으로 붉었다.

| # | 바꿔치운 것 | 붉은 단언 |
|---|---|---|
| r1m1 | k 하한 거절을 `-ge 0` 으로 | `--award-cover-weeks` 0·1·4 거절 셋 |
| r1m2 | 재승격 표식 접미를 평시와 같은 `.promoted` 로 | 재승격 argv 등식 · 고른 주 문면 · 표식 · k 경계 · 기본 k — 여섯 |
| r1m3 | **평시 갈래가 낙찰 표식을 보게** 한다(그 주를 건너뛴다) | **구조 단언**(낙찰 판독이 재승격 선택 함수 밖으로 새어 나왔다 — 전체 2 · 함수 안 1) · **평시 argv 항목열 등식 둘**(낙찰 표식 하나 / 전부) · 평시 표식 — 다섯 |
| r1m4 | 하루 상한의 천장을 `99999999` 로 | `--calls-per-day` 1001·9999999 거절 셋 |
| r1m5 | `total >= per-day` 부등식을 `-ge 1` 로 | `--calls-total 799 < 800` 거절 |

**r1m3 은 한 번 다시 쟀다.** 첫 꼴(평시 루프에서 `exit 0`)은 승격 래퍼의 전제 계약을 너무 일찍 깨서
**가드가 개찰 승격 절에서 멈췄다** — 내 절에 닿지 못했으므로 그 측정은 초록이 아니라 **미측정**이었다.
제어 흐름을 보존하는 꼴(낙찰 표식이 있는 주를 평시가 **건너뛴다**)로 바꾸니 그 축만 격리되어 붉었다.
「붉지 않았다」와 「재지 못했다」를 가르는 자리가 이것이다.

### rollback 재실측

- 복원 원천은 그대로 `9099ab64d` 이고 **셋째 단언이 일곱 경로 전부에서 성립한다**(새로 들어온
  `tools/prod-opening-promote.sh` 도 #230 이 만지지 않은 파일이라 두 원천에서 같은 blob 이다).
- ①exit 0 · ②`D 4 = A 4 · M 7 = M 7` · ③원천 대비 diff **0 줄** · ④⑤⑥ **트리 동일성**(복원 트리의
  `write-tree` 가 `9099ab64d^{tree}` 와 같다).
- **새 파일 ↔ in_scope 대조**: 이 라운드가 만든 새 파일은 **없고**(편집만 넷) 변경 경로 **전부 in_scope**
  (밖 0 — 계약 갱신 ① 로 `tools/prod-opening-promote.sh` 가 그 집합에 들어왔다).

## 승인 전 일괄 정리 — r2 통과 뒤 (vr R2-1~R2-5 · cr M-1·M-2·LOW)

```bash
./tools/prod-guards-check.sh
bash -n tools/prod-award-collection.sh tools/prod-opening-promote.sh tools/prod-env.sh tools/prod-guards-check.sh
./gradlew --no-daemon --continue :adapters:test --tests 'bidvector.adapters.persistence.OpeningPromotionRepositoryTest' \
  :adapters:gateRegistrationGate :adapters:ktlintTestSourceSetCheck
./gradlew --no-daemon :adapters:cpdCheckObserved --rerun && python3 -I tools/duplication-ratchet.py
./gradlew --no-daemon check --continue
```

- 가드: **exit 0 · 어긋남 0**(이 묶음이 단언을 더 늘렸다 — 끝 줄의 두 수가 그 차를 찍는다).
- 표적 Kotlin: `:adapters:test` **12 중 실패 0**(새 test 둘 포함) · `:adapters:gateRegistrationGate` 통과 ·
  `:adapters:ktlintTestSourceSetCheck` 통과.
- Kotlin 전건 `check --continue`: **BUILD SUCCESSFUL** · ` FAILED$` 로 끝나는 줄 **0**(호스트 여유가
  16.5 GB 여서 전경으로 한 번 돌렸다).
- **`gate-tests.properties` 는 바꿀 것이 없었다** — 그 파일은 test **클래스**를 등재하고
  `OpeningPromotionRepositoryTest` 는 이미 등재돼 있다(메서드를 더한 것이라 집합이 안 바뀐다).
  `:adapters:gateRegistrationGate` 가 그 등식을 양방향으로 재어 통과한다.

### 중복 래칫 — 한도를 올리지 않고 뽑았다

새 test 둘이 adapters CPD 를 160 → **162** 로 올렸다(`[limits.cpd]` 의 「한도를 올리지 않는다」).
공유 설정을 헬퍼 둘(`seedOpeningAxesForRepromote` · `seedAwardAxis`)로 뽑아 **160** 으로 되돌렸다.

**그 측정에 함정이 하나 있었다**: 뽑은 뒤에도 래칫이 **162** 를 냈다. 리포트(`adapters-observed.xml`)의
mtime 이 소스보다 **이르다** — `cpdCheck` 는 그 파일을 내지 않고 **`cpdCheckObserved`** 가 낸다(main 쪽과
관찰 쪽이 다른 task 다). `:adapters:cpdCheckObserved --rerun` 으로 새로 만든 뒤 160 이 나왔다.
`cpdCheck --rerun` 은 그 리포트를 건드리지 않는다(mtime 그대로).

### 변이 둘 — verifier 가 지목한 두 꼴

| # | 바꿔치운 것 | 붉은 단언 |
|---|---|---|
| r2m1 | 평시 갈래가 낙찰 경로를 **직접 조립해** 읽고 표식 세우기를 미룬다 | **구조 술어**(어휘 전체 6 · **허용 밖 1**) · **상태마다의 평시 표식** 둘(낙찰 자리 없음 / 디렉터리만) · 기존 개찰 승격 단언 셋 |
| r2m3 | 러너 `1` 뒤에도 재승격 표식을 세운다 | **재승격 종료 코드 표**(러너 1: 표식 기대 no 인데 있음) · 기존 평시 표 |

**r2m1 이 앞 판의 구조 술어로는 잡히지 않는 꼴이다** — 경로를 함수 이름으로 부르지 않고 문자열로
이어 붙였다. 토큰(`award-list`·`OPENING_AWARD_BRANCH_DIR`) 출현을 허용 자리 둘 밖에서 0 으로 세는
술어가 그것을 잡는다. 공허함은 **어휘 전체 수 ≥ 2** 로 막는다(허용 밖 0 과 「어휘가 아무것도 안
맞춘다」를 가른다 — 앞선 라운드에서 그 구별이 없어 내 술어가 자기 공허함으로 붉었다).

### rollback 재실측

- 실측 HEAD `06c370ba9` · 원천 `9099ab64d` 그대로 · **셋째 단언이 여덟 경로 전부 성립**(새로 들어온
  test 파일도 #230 이 만지지 않은 파일이다).
- ①exit **0** · ②`D 4 = A 4 · M 8 = M 8` · ③원천 대비 diff **0 줄** · ④⑤⑥ **트리 동일성**(`c5e845b88`).
- **새 파일 ↔ in_scope**: 이 묶음이 만든 **새 파일은 없다**(편집만 여섯) · 변경 경로 **전부 in_scope**
  (밖 0 — 계약 갱신 ② 로 그 test 경로가 들어왔다).

## 17B main 병합 (2026-12-03 · 일괄 정리에 포함)

```bash
git fetch origin && git merge --no-ff 9f154069d5338d1af4c175a90323a6d725cbb491
```

- **충돌 0 · 부모 둘.** 17B 가 만진 64 파일 가운데 이 slice 와 겹치는 것은 **둘**이다
  (`docs/runbook/m7-7f-production.md` · `docs/discovery/capability-map.md`) — 둘 다 다른 절·다른 행이라
  자동 병합이 접지 않았다.
- **합집합 등식을 줄 수로 쟀다**(「충돌 0 자동 병합이 같은 본문을 접는다」는 이 저장소의 기록된 함정이다):
  두 파일 모두 **병합본 == 내쪽 + 17B − 공통 base** 가 **정확히** 성립하고, 양쪽 표지가 함께 산다
  (17B 표지 runbook 10 · capability-map 6 · 내 표지 §16 절·§16.9·OPEN-16A2 일곱·VR16A2 넷).
- **중복 키 0**: `gate-tests.properties`(611 줄) · `duplication-ratchet.toml`. 등재본 둘의 데이터 줄은
  83 · 14 로 그대로다(17B 가 그 둘을 만지지 않았다).
- **내 test 는 손댈 것이 없었다.** 17B 가 `PersistenceTestSupport` 에 `seedNotice`·`updateNoticeColumn`
  을 더했지만 이 slice 의 test 는 **그 하네스의 `appendRawObservation`** 을 이미 쓰고 있었고(그 서명은
  17B 뒤에도 같다) 자체 SQL 로 행을 심지 않는다. `notice` 표는 이 test 의 입력이 아니다.
- **17B 가 `UPSERT_OPENING_RESULT` 를 만지지 않았다** — 그 PR 의 `Sql.kt` 변경은 후보 질의 쪽 KDoc 이다.
  재승격의 일곱 겹 근거가 그대로 선다.

### 병합 트리의 전건

- `./tools/prod-guards-check.sh`: **exit 0 · 통과 1548 · 어긋남 0**.
- `bash -n` 넷: **exit 0**.
- `./gradlew --no-daemon check --continue`: **BUILD SUCCESSFUL**(42m37s) · ` FAILED$` 줄 **0** ·
  실제 실행 test task **3**.
- 중복 래칫(`cpdCheckObserved --rerun` 뒤): **전 축 한도 안** · `Shell 5/5` · `workflow 37/37`(17B 가
  38 → 37 로 내렸다) · **`adapters 152/160`** — 17B 의 정리가 실측을 내려 **여유가 생겼다**. 래칫이
  「기준을 152 로 낮출 수 있다」를 찍지만 **이 slice 가 낮추지 않는다**: 그 여유는 17B 의 것이고, 남의
  개선으로 한도를 조이면 그 수를 만든 레인이 아닌 쪽에서 다음 PR 이 붉는다(내리는 것이 자유라도 그
  판단은 그 레인의 것이다).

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
