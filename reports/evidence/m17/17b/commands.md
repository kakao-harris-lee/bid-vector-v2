# M17/17B — commands

acceptance 와 변이 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

## acceptance

| # | 명령 | 결과 |
|---|---|---|
| ① | `./gradlew check --continue --rerun-tasks --no-build-cache` | `exit 0` · `' FAILED$'` 줄 **0** · `BUILD SUCCESSFUL in 39m 20s` · **424 actionable tasks: 424 executed**(UP-TO-DATE 0) · `:workflow:test`·`:adapters:test`·`:app:test` 셋 다 실행 · `leakPatternGate` 1 회 |
| ② | `bash -n tools/census/*.sh` | 0 (census 스크립트 무변경 — 이 slice 는 `.sql` 하나만 더했다) |
| ③ | `./tools/prod-guards-check.sh` | **돌리지 않았다 — 돌릴 이유가 없다.** 이 slice 가 고친 runbook 문면(후보 상한 값·종료 코드·측정 표)을 그 가드가 **물지 않는다**: 무는 것은 `ExecStopPost` 와 `SuccessExitStatus` 줄뿐이고(`command grep -n m7-7f-production tools/prod-guards-check.sh` 가 그 한 자리를 낸다) 그 두 줄은 한 글자도 바뀌지 않았다 |

**`--rerun-tasks --no-build-cache` 인 것이 요점이다.** 그 앞 전건은 `BUILD SUCCESSFUL in 42s` 였는데
`:workflow:test`·`:adapters:test`·`:app:test` 가 **전부 `UP-TO-DATE`** 였다(433 중 36 실행 · 397
up-to-date). 종료 코드만 보면 초록이지만 **test 가 돌지 않은 초록**이라 acceptance 로 쓰지 않았다 —
cache 적중을 실행으로 읽지 않는다.

## 좁히기가 실제로 좁히는가 (음성 대조)

함의만 재면 거르기가 `true` 여도 전부 초록이다. 그래서 「줄었다」를 따로 센다.

| 무엇 | 수 |
|---|---|
| 좁히지 않은 후보(fixture 전건) | 10 |
| 관심 업종 축으로 좁힌 뒤 | 2 — 낱말에 맞는 1 + **칸이 비-ASCII 라 가드가 남기는** 1 |
| 운영 DB 실측(걸음 1): 좁히기 전 → 넉넉한 술어 | 5,346 → 568 |
| 같은 자리의 도메인 정확 일치 | 498 (넉넉한 술어는 그 상계) |

## 변이 실측 — 전부 바꿔치우기

**바꿔치운 문면은 보고서가 든다**(vr L-3 — `_workspace/m17-17b/05_fix_r1.md` 의 변이 표).
앞 라운드는 붉은 수만 적어 재현되지 않았다.

| # | 바꿔치운 것 | 붉은 수 |
|---|---|---|
| R1 | 유도 본문 → `return FullScan()` | 유도 **12 / 21** |
| R1′ | 같은 자리에서 `AdmitsNothing` 분기만 남김 | 유도 **11 / 21** |
| ① | 질의 술어 부분문자열 → **정확 일치** | 등식 **6 / 12** |
| ② | 관심 업종 칸 목록에서 **주공종 하나 뺌** | 등식 **1 / 12** |
| ③ | `isPushable` 의 **조립 구분자 검사 뺌** | 등식 1 / 12 · 유도 2 / 18 |
| ④ | `stateOf` → **좁힌 목록 길이**를 봄 | 제안 **2 / 13** |
| ⑤ | 업무구분 코드 칸의 **순수 ASCII 가드 뺌** | 등식 **3 / 13** |
| N7 · N7b | 접기 표 `'A'..'Y'` · `'a'..'y'` | 등식 **1 / 16** 각 — `'Z'` 를 이름으로 댄다 |
| N10 | `NoticeTitle.of` 에 유니코드 소문자화 | 전제 **1 / 3** |
| N11 | `NoticeTitle.of` 에 NFKC | 전제 **1 / 3** |
| N12 | 매퍼가 제목에서 `-` 제거 | 전제 **1 / 3** |
| N13 | 유도에서 **예산 검사 뺌**(E-14) | 유도 2 / 21 · 등식 **1 / 15** |
| N14 | 두 use case 가 넘기는 인자 → `FullScan()` | 호출부 **3 / 31** |

통제군은 매번 변이 없이 같은 묶음을 돌려 초록을 확인하고, 복원 뒤 `git status --porcelain` 빈 출력을
확인했다. 신설 파일은 `git diff --numstat` 이 비므로 사본 대조로 적용을 확인한다.

RED 에서 남는 6 은 `FullScan` 을 단언하는 쪽이다 — 그 변이에서 초록인 것이 **맞다**(안전한 실패
방향을 재는 단언이다).

**①이 먼저 공허했던 것을 적어 둔다.** E-10 ① 표본을 출하 경로(`insert(category = …)`)로 심었더니
쓰기가 이미 정규화해(`CategoryCode.of`) 저장 값이 `041a` 가 되고 **정확 일치 변이에서도 초록**이었다.
그런 행이 실제로 있는 자리는 정규화 이전에 적힌 행(`OPEN-4B8-CATEGORY-BACKFILL`)이라 **직접 SQL** 로
옮겨 심은 뒤 붉어졌다. 걸음 1 의 `code_not_normalized|0` 도 같은 사실의 다른 얼굴이다.

## 운영 DB 읽기 (걸음 1)

`tools/census/run-readonly.sh` 통로로만 두 번(`2901bc6e3`·`97e97cb3a` 의 질의). 쓰기 0 · 운영
postgres 직접 `docker exec` 0(통로 스크립트 안에서만) · env 파일 값 출력 0 · sudo·systemd 0.
수는 `_workspace/m17-17b/01_kickoff.md` 가 명령 출력 그대로 담는다. 금지 창(07:00~07:50)을 지나
07:50·07:54 에 돌렸다.

## 누출 어휘 스캔

`command grep -rniE -f config/quality/leak-patterns.txt <이 slice 가 편집한 파일>` — 추가한 줄만
걸러 본 결과 0 건(공유 문서의 기존 적중은 baseline 소관이고 이 slice 가 더한 줄이 아니다).
