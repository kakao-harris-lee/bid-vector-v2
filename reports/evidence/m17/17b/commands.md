# M17/17B — commands

acceptance 와 변이 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

## acceptance

| # | 명령 | 결과 |
|---|---|---|
| ① | `./gradlew --no-daemon check --continue` (마지막 산출물 커밋 `046e226d8`) | `exit 0` · `' FAILED$'` **0 줄** · `BUILD SUCCESSFUL in 37m 16s` · **424 중 105 실행 · 318 up-to-date · 1 from cache** · `:workflow:test`·`:adapters:test`·`:app:test` **셋 다 실행**(UP-TO-DATE/FROM-CACHE 0) · XML 합계 workflow 831 · adapters 1499 · app 1192 에 실패·오류 **0** · `actual was /tmp` **0 건** · `leakPatternGate` 1 회 |
| ② | `bash -n tools/census/<파일>` (파일마다) | 둘 다 `0` |
| ③ | `./tools/prod-guards-check.sh` | `exit 0` · **통과 1338 · 어긋남 0**(`BAD` 0 줄). **17J(PR #227)를 병합한 뒤** 돌렸다 — 그 판은 검사 전용 프로젝트 이름의 잠금만 만들고 지우므로 운영 잠금 파일을 만지지 않는다. 실측으로 확인했다: 운영 잠금 파일의 inode·mtime·크기가 전후 **같고**, 끝난 뒤 그 자리에 남은 파일은 운영 것 하나뿐이다. (라운드 1 에는 돌리지 않았고 verifier 가 vr L-b 로 지적했다) |
| ④ | 같은 전건을 **병합 커밋 `1bebc33bf`** 에서 한 번 더 | `exit 0` · `' FAILED$'` **0 줄** · **424 중 37 실행 · 387 up-to-date**. 실행된 서른일곱은 병합이 입력을 바꾼 게이트(텍스트·셸·이미지·계약·build-logic)이고 전부 초록이다. 컴파일·test 는 `UP-TO-DATE` 라 **이 run 을 acceptance 로 쓰지 않는다** — acceptance 는 ① 이고, 병합 커밋의 컴파일·test 는 **입력 동일성**으로 갈음한다(`rollback.md` 의 ④⑤ 문단: 모듈 열둘의 `<module>/src` 트리 객체 SHA · 빌드 스크립트 · `gate-tests`·`architecture-policy` 가 두 커밋에서 전부 같고, 병합이 바꾼 경로 열넷에 `*/src/**`·빌드 스크립트가 하나도 없다) |

**초록의 자격을 두 가지로 본다.** 종료 코드와 `' FAILED$'` 줄 수만으로는 모자라다 — 한때 전건이
`BUILD SUCCESSFUL in 42s` 였는데 test task 셋이 **전부 `UP-TO-DATE`**(433 중 36 실행)였다. **test 가
돌지 않은 초록**이라 acceptance 로 쓰지 않았고, 그 뒤로는 **test task 셋이 실제로 실행됐는지**를 함께
본다(위 ① 의 「셋 다 실행」). cache 적중을 실행으로 읽지 않는다. 위 ④ 가 같은 부류다 — 병합 뒤의
전건은 `exit 0` 이지만 test 가 `UP-TO-DATE` 라 **그 run 을 acceptance 로 쓰지 않고** 입력 동일성을
근거로 적는다(그 근거는 트리 객체 SHA 비교이지 「HEAD 가 초록이다」가 아니다).

## 좁히기가 실제로 좁히는가 (음성 대조)

함의만 재면 거르기가 `true` 여도 전부 초록이다. 그래서 「줄었다」를 따로 센다.

| 무엇 | 수 |
|---|---|
| 좁히지 않은 후보(fixture 전건) | 10 |
| 관심 업종 축으로 좁힌 뒤 | 2 — 낱말에 맞는 1 + **칸이 비-ASCII 라 가드가 남기는** 1 |
| 운영 DB 실측(걸음 1): 좁히기 전 → 넉넉한 술어 | 5,346 → 568 |
| 같은 자리의 도메인 정확 일치 | 498 (넉넉한 술어는 그 상계) |

## 변이 실측 — 전부 바꿔치우기

**분모를 적지 않는다**(vr L-a = cr r2 L-6). 앞 판은 붉은 수를 손으로 적었고 그 수가 최종 HEAD 의
class 계수와 맞지 않았다(라운드가 한 표에 섞였다). 재현에 필요한 것은 **바꿔치운 문면**과 **어느
class 가 붉는가**이고, class 계수는 아래 명령 하나가 낸다.

```bash
# class 계수 — 손으로 적지 않는다(통제군 run 의 XML 에서 센다)
for f in */build/test-results/test/TEST-*.xml; do
  printf '%s %s\n' "$(basename "$f" .xml)" "$(command grep -o 'tests="[0-9]*"' "$f" | head -1)"
done
```

| # | 바꿔치운 것 | 붉은 class |
|---|---|---|
| M1 | `evaluate()` 의 예산 가지 → `val prefilter = candidatePrefilterFor(strategy)` | `EvaluateCandidatesUseCaseTest` · `JdbcCandidateBudgetSemanticsTest` |
| M2 | `PrefilterSqlFragment.init` 의 자리 수 등식 `require` → `require(termArrays.size >= 0)` | `CandidatePrefilterSqlFragmentTest` |
| M3 | `ServiceDivision.of` 의 `raw.trim()` → 전각 공백(`U+3000`)을 지운 뒤 `trim()` (= verifier 의 N20) | `PrefilterSourceNormalizationTest` — `JdbcCandidatePrefilterEqualityTest` 는 **초록**(그 변이를 못 본다) |
| M4 | `NoticeTitle.of` 의 `raw.trim()` → 괄호 둘을 지운 뒤 `trim()` | `PrefilterSourceNormalizationTest` |
| M5 | `AgencyName.of` 의 `raw.trim()` → `U+00B7` 를 지운 뒤 `trim()` | `PrefilterSourceNormalizationTest` |
| M6 | `MainConstructionType.of` → `trim()` 뒤 `U+00A0` 를 보통 공백으로 **바꿈**(길이 보존) | `PrefilterSourceNormalizationTest` |
| M7 | 매퍼(`noticeToWatchSubject`)의 `detailName` → `/` 를 지운다 | `PrefilterSourceNormalizationTest` |
| R1 | 유도 본문 → `return FullScan()` | 유도 |
| R1′ | 같은 자리에서 `AdmitsNothing` 분기만 남김 | 유도 |
| ① | 질의 술어 부분문자열 → **정확 일치** | 등식 |
| ② | 관심 업종 칸 목록에서 **주공종 하나 뺌** | 등식 |
| ③ | `isPushable` 의 **조립 구분자 검사 뺌** | 등식 · 유도 |
| ④ | `stateOf` → **좁힌 목록 길이**를 봄 | 제안 |
| ⑤ | 업무구분 코드 칸의 **순수 ASCII 가드 뺌** | 등식 |
| N7 · N7b | 접기 표 `'A'..'Y'` · `'a'..'y'` | 등식(26 글자 표본이 `'Z'` 를 이름으로 댄다) |
| N10 | `NoticeTitle.of` 에 유니코드 소문자화 | 전제 |
| N11 | `NoticeTitle.of` 에 NFKC | 전제 |
| N12 | 매퍼가 제목에서 `-` 제거 | 전제 |
| N14 | 두 use case 가 넘기는 인자 → `FullScan()` | 호출부(평가 · 제안) |

**M1~M7 은 이 라운드에 돌렸다**(통제군 → 변이 → 복원 순). 그 아래 행들은 앞 라운드의 실측이고 최종
HEAD 에서 재현되는지는 **미측정**이다 — 문면이 있으므로 감사자가 같은 자리에서 다시 돌릴 수 있다.
앞 라운드의 N13(유도에서 예산 검사 뺌)은 **M1 이 대체한다**: 그 가지가 유도에 없다.

규율 — 변이마다 ⓐ 적용 전 `git status --porcelain` **빈 출력** ⓑ `git diff --numstat` 으로 **1 줄
바꿔치움** 확인(더하기 아님) ⓒ test task 가 실제로 **실행**됐는지 확인(UP-TO-DATE/FROM-CACHE 아님)
ⓓ 복원 뒤 다시 porcelain 빈 출력. 통제군은 변이 없이 `--rerun-tasks` 로 한 번 돌려 43/43 실행 ·
`' FAILED$'` 0 을 확인했다.

**실패 문면이 범인을 가리킨다.** 생성 탐침은 8 천 글자라 전문을 적지 않고 처음 갈리는 자리의 창만
낸다 — M3 은 `칸 SERVICE_DIVISION … 8191 자리에서 갈린다: … U+3000 U+0061 → … U+0061`, M4 는
`칸 NOTICE_TITLE … 79 자리 … U+0028 … U+0029 →` 다.

RED 에서 남는 쪽(그 변이에서 **초록이 맞는** 단언)은 `FullScan` 을 단언하는 자리다 — 안전한 실패
방향을 재는 단언이라 좁히기를 끄는 변이에서 붉지 않는 것이 옳다.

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
