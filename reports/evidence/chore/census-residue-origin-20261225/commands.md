# commands — chore/census-residue-origin-20261225

## 2026-12-25T13:05Z — 표적 실행(판정 worktree)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:test --rerun --tests 'bidvector.adapters.evaluation.RecollectionResidueOriginCensusTest'`
- exit: 0
- 핵심 결과: tests=6 skipped=0 failures=0 errors=0

**표적 실행은 한 번에 초록이었다** — 손으로 센 기댓값이 처음부터 맞았으므로 축마다 RED 를 먼저 본
증거는 없다. **축별 RED 의 정본은 아래 변이 표**다(그 축의 식을 바꿔치우면 그 축을 재는 test 가
붉는다는 실측).

## 2026-12-25T13:12Z — 통제군(버릴 clone · `--rerun`)

- cmd: 위와 같은 명령
- exit: 0
- 핵심 결과: tests=6 failures=0 — `> Task :adapters:test` 가 FROM-CACHE 가 아니라 실행됐다

## 2026-12-25T13:30Z — 변이 열여섯(버릴 clone, 바꿔치우기)

전부 **같은 head** 에서 쟀다. 변이마다 적용을 `git diff --numstat` 으로 확인했고(바뀐 줄 수를 괄호에
적는다), 판정은 위 통제군과 **같은 명령의 종료 코드**다. 판정 worktree 에는 변이를 넣지 않았다.
붉어진 자리는 짧은 이름으로 적는다 — 행 수 · 취소공고 축 · 옛 행 축 · 빈 모집단 · 출력 세 칸.

| 바꿔치운 것 (바뀐 줄) | exit | 붉어진 test |
| --- | --- | --- |
| ⓑ 의 출처 `c.created_at` → `w.last_walk` (1) | 1 | 행 수 · 취소공고 축 · 옛 행 축 · 출력 세 칸 — 원문 없는 행에서 달이 NULL 이 되어 키가 NULL 인 줄이 실리고 판독이 NPE 로 선다 |
| ⓒ 가장 이른 걷기 `w.first_walk` → `w.last_walk` (1) | 1 | 취소공고 축 |
| ⓔ 의 부등호 `>` → `>=` (1) | 1 | 취소공고 축 · 옛 행 축 |
| ㉡ 의 모집단 `eff` → `cand_flagged` (1) | 1 | 행 수(4 → 9 · 형제 등식) · 옛 행 축 · 빈 모집단 |
| ⓑ 의 띠 `'Asia/Seoul'` → `'UTC'` (1) | 1 | 취소공고 축 · 옛 행 축 |
| ⓕ 비교 `c.row_key = u.observation_key` → `IS NOT NULL` (1) | 1 | 취소공고 축 · 옛 행 축 |
| 마스킹 거르기 `r.pii_masked_at IS NULL` → 항상 참 (1) | 1 | 취소공고 축 · 옛 행 축 |
| 업무구분 어휘 뒤에 **공고명**을 이어 붙임 (2) | 1 | 출력 세 칸(그 키가 어느 꼴에도 안 든다) · 취소공고 축 · 옛 행 축 |
| 상태 설명 칸 뒤에 **기관명**을 이어 붙임 (3) | 1 | 출력 세 칸(설명이 질의의 리터럴 집합 밖) |
| 상태 어휘 뒤에 **관측 키**를 이어 붙임 (1) | 1 | 출력 세 칸 · 취소공고 축 · 옛 행 축 |
| `pops LEFT JOIN measured` → `JOIN`(두 자리) (2) | 1 | 빈 모집단(네 줄이 **사라진다**) |
| 꼴 문턱 `<= 3` → `<= 2` (1) | 1 | 취소공고 축(원문이 정확히 셋인 행이 옮겨 간다) |
| `source_endpoint = 'NOTICE_LIST'` → 항상 참 (1) | 1 | 행 수 · 취소공고 축 |
| `walks` 의 차수 조건 제거 (1) | 1 | 취소공고 축(열린 차수가 둘인 공고의 원문을 두 번 센다) |
| 취소 라벨 비교의 `btrim` 제거 (1) | 1 | 행 수 · 취소공고 축 |
| 동률 규칙 `inserted_at ASC` → `DESC` (1) | 1 | 행 수 · 취소공고 축 |

서울 시각 축의 변이는 `AT TIME ZONE` 을 **떼는** 대신 `'UTC'` 로 **바꿨다**. 떼면 `to_char` 가 세션
TimeZone 을 따르는데 이 장비의 세션 TZ 가 KST 라(`date +%Z`) 그 변이는 **환경 때문에 조용했을
것**이다 — 띠를 바꾸는 변이는 환경과 무관하게 붉는다.

## 2026-12-25T13:18Z — lint · 중복 래칫(판정 worktree)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:ktlintCheck :adapters:detekt cpdCheckObserved --rerun`
- exit: 0
- 핵심 결과: BUILD SUCCESSFUL

- cmd: `python3 -I tools/duplication-ratchet.py`
- exit: 0
- 핵심 결과: Kotlin test CPD **adapters 148 / 허용 148** — 올린 축 0(셸 5/5 · web 0/0 · python 1/1)

## 2026-12-25T13:33Z — 게이트(끌고 오는 범위부터)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon gateRegistrationGate --dry-run`
- exit: 0
- 핵심 결과: 루트 task 는 **열 모듈의 `test` 를 전부** 끌고 온다(`:<모듈>:test SKIPPED` 10 줄) — 돌리지 않는다

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:gateRegistrationGate --dry-run`
- exit: 0
- 핵심 결과: 모듈 한정은 `:adapters:test` 하나만 끌고 온다(`^:[a-z-]+:test SKIPPED` 계수 1)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:gateRegistrationGate leakPatternGate`
- exit: 0
- 핵심 결과: adapters 전건 test **1,796**(파일 265 · 실패 0 · 건너뜀 4) · 등재 리포트 `population=266`
  `excluded=2` 위반 0 · `leakPatternGate` 초록(지원 파일은 추상 클래스라 등재 모집단에 들지 않는다)

## 2026-12-25T13:55Z — 비밀값 어휘 · clean tree

- cmd: `command grep -cniE -f <(command grep -vE '^\s*(#|$)' config/quality/leak-patterns.txt) <질의 · test 둘 · evidence 둘>`
- exit: 1(일치 0)
- 핵심 결과: 다섯 파일 모두 0

- cmd: `git status --porcelain -- <in_scope 개별 인자>`
- exit: 0
- 핵심 결과: 빈 출력. **양성 대조 1회** — 질의 끝의 `COMMIT;` 한 줄을 비파괴로 잘라낸 상태에서 같은
  명령이 그 경로 한 줄(` M`)을 냈고, 되돌린 뒤 다시 빈 출력이다(이 절을 담는 커밋은 그 실측 뒤에
  오므로 마지막 HEAD 의 정본은 verifier 와 PR 조치 코멘트다)

## 2026-12-25T13:50Z — rollback 실측(버릴 clone · 실측 HEAD 에서)

- cmd: `git -C <clone> restore --source=<원천> --staged --worktree -- <in_scope 개별 인자>` 와 ②~⑥
- exit: 0
- 핵심 결과: 축별 수는 `rollback.md` 의 실측 표가 정본이다

## 2026-12-25T15:01Z — 운영 읽기 한 번(계약 D-7 · 팀장 · 읽기 통로)

- cmd: `bash tools/census/run-readonly.sh tools/census/recollection-residue-origin-census.sql`
- exit: 0
- 핵심 결과: 통로가 main `b3d7f96e7` 의 blob 을 고정했고 자세 점검이 ok 다 · `R.asof` 2026-12-26 00:01(KST) · 두 모집단 모두 전 행이
  12 월에 처음 섰고 가장 늦은 걷기가 반입 경계의 뒤가 아니다 — 줄마다의 수는 `milestone-18.md` 의 「남은 행의 출처」가
  적는다(그 문단의 수는 출력 파일에서 기계로 옮겼다 · 출력 파일은 저장소 밖이다)

## 알려진 제한

- 전건 Kotlin `check`(CI job)는 로컬에서 돌리지 않았다 — 위 게이트가 adapters 전건 test 까지 덮지만
  다른 아홉 모듈과 루트 게이트 전수의 증인은 CI 다.
- 이 질의는 게시 일시를 재지 않았다 — 계약 D-4 의 틀린 괄호 탓이고(`scope.md` 「정정」) 그 축은 저장된 원문에서 잴 수 있다(그 원문들에 값이 실제로 찼는지는 재지 않았다).
- 이 slice 의 구현 · 검증 레인은 운영 DB 를 읽지 않았다(계약 D-7) — 운영 실행은 머지 뒤 팀장이 한 번 돌렸고 위 절이 그
  기록이다.
