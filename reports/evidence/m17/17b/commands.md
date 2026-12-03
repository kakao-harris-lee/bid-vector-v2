# M17/17B — commands

acceptance 와 변이 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

## acceptance

| # | 명령 | 결과 |
|---|---|---|
| ① | `./gradlew --no-daemon check --continue :workflow:test --rerun :adapters:test --rerun :app:test --rerun` (마지막 산출물 커밋) | `exit 0` · `' FAILED$'` **0 줄** · `BUILD SUCCESSFUL in 46m 48s` · **424 중 60 실행** · test task 셋 **전부 실행**(세 `--rerun` 으로 강제 — 그러지 않으면 입력이 안 바뀐 둘이 `UP-TO-DATE` 로 빠져 또 갈음 논증이 필요하다) · XML 합계 workflow 831 · adapters 1512(skip 4 = `RealServerIntegrationTest`) · app 1192 에 실패·오류 **0** · `actual was /tmp` **0 건** |
| ② | `bash -n tools/census/<파일>` (파일마다) | 둘 다 `0` |
| ③ | `./tools/prod-guards-check.sh` | `exit 0` · **통과 1338 · 어긋남 0**(`BAD` 0 줄). 운영 잠금 파일의 inode·mtime·크기가 전후 **같고** 끝난 뒤 그 자리에 남은 파일은 운영 것 하나다 |
| ④ | `python3 tools/duplication-ratchet.py` (#230 이 `one-command-check.sh` 에 등재한 축) | `exit 0` — `adapters` **152 / 160** · `workflow` **37 / 37** · 나머지 축 전부 한도 이하. 입력은 ① 이 남긴 `*/build/reports/cpd/*-observed.xml` 이다(단독 실행은 fail-closed) |

**`tools/one-command-check.sh` 전체는 돌리지 않았다.** 그 스크립트의 첫 걸음이 `./gradlew --no-daemon check`
로 ① 과 같고(같은 트리에서 이미 초록이다), 그 뒤가 `uv sync`·`npm ci` 를 포함한 ml-engine·web 전건이라
한 시간을 넘긴다. 이 slice 의 acceptance 계약은 `check` + `bash -n` + 가드이고, 그 스크립트에서 **새로**
들어온 축은 ④ 하나다 — 그래서 ④ 를 같은 트리에서 그 스크립트와 **같은 명령으로** 돌렸다. ml-engine·web
축은 이 slice 가 한 줄도 만지지 않았다(`git diff --name-only` 에 `ml-engine/`·`web/` 0 건).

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
| V4supp | `NoticeTitle.of` 가 BMP 밖 글자를 지운다(서로게이트 제거) | `PrefilterSupplementaryPlaneTest` — `PrefilterSourceNormalizationTest` 는 **초록**(BMP 탐침이 그 변이를 못 본다) |
| Vstate | 빈 결과의 뜻을 **좁힌 수**로 판정(`stateOf` 의 첫 인자) | `SuggestionBudgetPrefilterEquivalenceTest`(빈 상태 둘) |
| Vsort | 질의의 꼬리 정렬 둘(PK)을 걷는다 | `SuggestionBudgetPrefilterEquivalenceTest`(순서 단언) — **fixture 를 번호 역순으로 고친 뒤** 붉다. 삽입 순이 번호 순과 같던 앞 fixture 에서는 거동 0 이라 초록이었다 |
| Vexpr | 전건 가지의 식 상수 `"true"` → `"1 = 1"` | `CandidatePrefilterSqlFragmentTest` |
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

**V4supp·Vstate·Vsort·Vexpr 는 일괄 정리 라운드에, M1~M7 은 수정 라운드 2 에 돌렸다**(둘 다
통제군 → 변이 → 복원 순). **M5·M6·M7 과 그 아래 앞 라운드 행들은 「r2 시점 실측」이고 최종 HEAD
에서 재현되는지는 미측정이다**(vr L-e) — 문면이 있으므로 감사자가 같은 자리에서 다시 돌릴 수 있고,
같은 기제의 N20·PAREN·NFC·NFD 는 verifier r3 가 판정 SHA 에서 다시 쟀다. 앞 라운드의
N13(유도에서 예산 검사 뺌)은 **M1 이 대체한다**: 그 가지가 유도에 없다.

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
