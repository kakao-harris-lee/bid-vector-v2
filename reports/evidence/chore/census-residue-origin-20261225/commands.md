# commands — chore/census-residue-origin-20261225

## 2026-12-25T12:03Z — 표적 실행(판정 worktree)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:test --tests 'bidvector.adapters.evaluation.RecollectionResidueOriginCensusTest'`
- exit: 0
- 핵심 결과: tests=5 skipped=0 failures=0 errors=0

## 2026-12-25T12:06Z — 통제군(버릴 clone · `--rerun`)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:test --rerun --tests 'bidvector.adapters.evaluation.RecollectionResidueOriginCensusTest'`
- exit: 0
- 핵심 결과: tests=5 failures=0 — `> Task :adapters:test` 가 FROM-CACHE 가 아니라 실행됐다

## 2026-12-25T12:12Z — 변이 일곱(버릴 clone, 바꿔치우기)

변이마다 `git diff --numstat` 이 `1 1 tools/census/recollection-residue-origin-census.sql` 이고,
판정은 위 통제군과 **같은 명령의 종료 코드**다. 판정 worktree 에는 변이를 넣지 않았다.

| 바꿔치운 것 | exit | 붉어진 test |
| --- | --- | --- |
| ⓑ 의 출처를 `c.created_at` → `w.last_walk` | 1 | 4/5 — 원문 없는 행에서 달이 NULL 이 되어 키가 NULL 인 줄이 실리고 판독이 NPE 로 선다 |
| ⓒ 가장 이른 걷기를 `w.first_walk` → `w.last_walk` | 1 | 취소공고 일곱 축(달 등식) |
| ⓔ 의 부등호 `>` → `>=` | 1 | 취소공고 일곱 축 · 옛 행 일곱 축(경계와 같은 시각의 행이 옮겨 간다) |
| ㉡ 의 모집단을 `eff` → `cand_flagged`(유효 차수 술어를 걷는다) | 1 | 모집단 행 수(4 → 9 · 형제 질의와의 등식) · 옛 행 일곱 축 |
| ⓑ 의 띠 `'Asia/Seoul'` → `'UTC'` | 1 | 취소공고 일곱 축 · 옛 행 일곱 축(KST 12-01 00:30 행이 전달로 간다) |
| ⓕ 의 비교 `c.row_key = u.observation_key` → `c.row_key IS NOT NULL` | 1 | 취소공고 일곱 축 · 옛 행 일곱 축 |
| 거르기의 `r.pii_masked_at IS NULL` → 항상 참 | 1 | 취소공고 일곱 축 · 옛 행 일곱 축(마스킹된 걷기가 원문 수와 「원문 없는 행」에 든다) |

## 2026-12-25T12:14Z — lint · 중복 래칫(판정 worktree)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:ktlintCheck :adapters:detekt cpdCheckObserved --rerun`
- exit: 0
- 핵심 결과: BUILD SUCCESSFUL

- cmd: `python3 -I tools/duplication-ratchet.py`
- exit: 0
- 핵심 결과: Kotlin test CPD adapters 148 / 허용 148 — 올린 축 0

## 2026-12-25T12:16Z — 게이트 등재(끌고 오는 범위부터)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon gateRegistrationGate --dry-run`
- exit: 0
- 핵심 결과: 루트 task 는 **열 모듈의 `test` 를 전부** 끌고 온다(`:<모듈>:test SKIPPED` 10 줄) — 돌리지 않는다

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:gateRegistrationGate --dry-run`
- exit: 0
- 핵심 결과: 모듈 한정은 `:adapters:test` 하나만 끌고 온다(`^:[a-z-]+:test SKIPPED` 계수 1)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:gateRegistrationGate`
- exit: 0
- 핵심 결과: adapters 전건 test **1,795**(파일 265 · 실패 0 · 건너뜀 4)과 등재 등식이 함께 초록 —
  리포트 `population=266` · `excluded=2` · 위반 줄 0

## 2026-12-25T12:20Z — 비밀값 어휘(산출물)

- cmd: `command grep -cniE -f <(command grep -vE '^\s*(#|$)' config/quality/leak-patterns.txt) <질의 파일> <test 파일>`
- exit: 1(일치 0)
- 핵심 결과: 두 파일 모두 0

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon leakPatternGate`
- exit: 0
- 핵심 결과: 이 디렉터리의 evidence 가 선 상태에서 초록 — 이 줄 자체는 그 실행 **뒤에** 붙으므로
  마지막 HEAD 의 정본은 verifier 와 PR 조치 코멘트다(어휘 계수는 위 참조형 grep 으로 0)

## 2026-12-25T12:45Z — rollback 실측(버릴 clone · 실측 HEAD 에서)

- cmd: `git -C <clone> restore --source=<원천> --staged --worktree -- <in_scope 개별 인자>` 와 ②~⑥
- exit: 0
- 핵심 결과: 되돌린 트리의 adapters test **1,790**(실측 HEAD 의 1,795 − 다섯) · 게이트 둘 0 —
  축별 수는 `rollback.md` 의 실측 표가 정본이다
