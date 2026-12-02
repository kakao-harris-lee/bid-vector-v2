# M17/17B — rollback

실측 HEAD: `54ecdb8fd2f9b0b7b4f0329843cb5582cc626994` (수정 라운드 1 의 마지막 산출물 커밋)

## 전제

- **머지 전이다.** `main` 에 이 slice 가 없다. 복원 원천은 착수 base
  `5d9ad8ca1`(PR #224 의 main 머지 커밋)이고, 이 브랜치는 그 위에서 갈라진 뒤 main 을 다시 병합하지
  않았다. 단언 둘: 그 SHA 는 실측 HEAD 의 조상이고, 이 slice 의 첫 산출물 커밋(`40bfffeae`)을
  포함하지 않는다. 복원 원천을 바꾸지 않았으므로 셋째 단언(복원 대상 blob 동등)은 해당 없다.
- **머지 뒤의 되돌림은 이 문서가 아니라 그 PR 의 머지 커밋 revert 다** — 같은 base 복원은 머지
  순간 아무것도 지우지 않으면서 exit 0 을 낸다.
- **되돌릴 거동이 둘 있다.** ⓐ 후보 스캔이 사전 거르기를 받는다 ⓑ 평가 마침 줄이 `scanned=` 를
  싣는다. 둘 다 **코드 안에서만** 서고 flag·route·writer·마이그레이션·`/etc`·systemd 를 하나도
  세우지 않았다(운영 DB 쓰기 0 · 조달청 호출 0 · `web/`·OpenAPI 무접촉). 되돌릴 것은 **파일뿐**이고
  예상 복구 시간은 명령 한 줄 + 재배포다.
- **운영 설정은 건드리지 않았다** — 상한의 테스트 단계 기본값 3,000 은 runbook 의 **권장값 문면**이고
  `prod.env` 의 실제 값을 바꾸는 것은 반입 뒤 걸음이다(E-9). 되돌림이 운영 값을 만지지 않는다.

## 복원 목록 — 기계 산출 (**판정 SHA 에서 다시 산출한다**)

```
git diff --name-status 5d9ad8ca1..<판정 SHA>
```

**끝점이 실측 HEAD 가 아니라 판정 SHA 다**(vr L-2). evidence 커밋은 실측 HEAD **뒤**에 오므로 실측
HEAD 로 뜬 목록을 판정 SHA 트리에 그대로 적용하면 `commands.md`·`rollback.md` 가 남아 write-tree 가
base 와 달라진다. 라운드마다 다시 산출한다 — 목록이 낡는 것이 이 결함의 실제 원인이다.

실측 HEAD 에서 뜬 목록은 **55 경로**(A 13 · M 42)이고 **전부 in_scope 안**이다. 그 판정은
`scope.md` 의 YAML `in_scope` 를 **단일 원천**으로 읽어 냈다(접두 24 · 변경 55 · 밖 **0**) — 앞
라운드가 「0 건」을 틀리게 낸 것은 그 집합을 **제 변경 목록에서** 적어 자기충족이 됐기 때문이고
(vr M-1 = cr M-1), E-12·E-15 의 경로를 산문에서 YAML 로 옮겨 그 측정이 기계로 서게 했다.

신설(A) 열셋:

| 경로 |
|---|
| `adapters/src/main/kotlin/bidvector/adapters/evaluation/CandidatePrefilterSql.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidatePrefilterDbSupport.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidatePrefilterTestStrategies.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcCandidateBudgetSemanticsTest.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcCandidatePrefilterEqualityTest.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/PrefilterSourceNormalizationTest.kt` |
| `reports/evidence/m17/17b/commands.md` |
| `reports/evidence/m17/17b/rollback.md` |
| `reports/evidence/m17/17b/scope.md` |
| `tools/census/candidate-scope-census.sql` |
| `tools/census/server-encoding.sql` |
| `workflow/src/main/kotlin/bidvector/workflow/evaluation/CandidatePrefilter.kt` |
| `workflow/src/test/kotlin/bidvector/workflow/evaluation/CandidatePrefilterTest.kt` |

## 명령

```bash
mapfile -t PATHS < <(git diff --name-status 5d9ad8ca1..<판정 SHA> | awk '{print $2}')
git restore --source=5d9ad8ca1 --staged --worktree -- "${PATHS[@]}"
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). 하네스 경로(`CLAUDE.md` ·
`.claude/**`)는 되돌리지 않는다 — 이 slice 는 그 경로를 한 번도 만지지 않았다(기계 산출 목록에
한 줄도 없다).

공유 파일 넷(`docs/discovery/capability-map.md` · `docs/runbook/m7-7f-production.md` ·
`milestone-17.md` · `config/quality/*`)은 **hunk 역적용이 필요 없다.** 복원 원천이 main 머지 커밋이라
그 트리에는 다른 slice 의 진행 중 줄이 없고, 파일 단위 복원이 남의 줄을 떨어뜨릴 수 없다.

## 임시 clone 실측 (실측 HEAD 에서)

| # | 무엇 | 결과 |
|---|---|---|
| ① | 복원 명령 종료 코드 | `0` |
| ② | D / M 수 | `D 13` · `M 42` — 복원 목록의 A 13 · M 42 와 같다. `CLAUDE.md`·`.claude/**` 는 한 줄도 없다 |
| ③ | `git diff <base> -- <복원 목록>` | 0 줄 |
| ④⑤⑥ | compile · test · 게이트 | **트리 동일성으로 갈음한다**(아래) |
| — | 내 표지 **여덟** | 전부 `0` 파일 — `CandidatePrefilter` · `candidatePrefilterFor` · `PrefilterSource` · `CandidateScan` · `lastPrefilter` · `CandidatePrefilterDbSupport` · `OPEN-17B-BASE-AMOUNT-VAT-UNKNOWN` · `OPEN-17B-BUDGET-ON-NARROWED` |
| — | 같은 표지가 **실측 HEAD 에서는** | 24 · 10 · 7 · 21 · 3 · 3 · 3 · 2 파일 — 그래서 위 0 은 **측정이지 부재가 아니다** |
| — | 남의 표지 셋 | `OPEN-17F-NOTICE-RUN-PROVENANCE` · `OPEN-M15-COLLECTION-RUN-STATE-GID` · `OPEN-M15-EVAL-COST-PER-ACCOUNT` 각 `1` 회 — 보존됐다 |
| — | `tools/census` 남은 파일 | `4` — 17F 의 넷이 그대로이고 이 slice 의 둘만 사라졌다 |

**표지는 slice 에 유일한 이름이어야 한다.** 이 라운드에 쓰려던 `shapeOf` 는 base 의
`build-logic/src/test/.../TypeShapeFixtureTest.kt` 에 이미 있어 **0 이 될 수 없는** 이름이었다 —
목록에서 걷고 `lastPrefilter` 로 바꿨다. 「내 표지 0」은 어휘 grep 이 아니라 **이 slice 가 도입한
항목 집합**으로 세어야 한다는 것이 그 자리의 교훈이다.

**④⑤⑥ 의 갈음 근거는 트리 동일성 하나다.** 되돌린 트리의 `git write-tree` 가
`10a57edb7aec45dd1a4f56d8407859e36dbfe933` 이고 이것은 base `5d9ad8ca1` 의 트리와 **같다**(두 값을
나란히 재서 비교했다). 즉 되돌린 트리는 그 main 커밋의 트리 **그 자체**이고, 그 SHA 의 `ci` 워크플로는
`success` 다. 「HEAD 가 초록이다」나 Gradle cache 적중을 근거로 쓰지 않았다 — 비교한 것은 트리 객체
SHA 다. 이 등식이 서는 이유는 복원 목록이 `base..HEAD` 의 **전수**라서 복원 뒤 남는 차이가 없기
때문이다.

## 실측이 유효한지 보는 술어 (verifier)

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- <판정 SHA 에서 산출한 복원 목록>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

첫 명령이 빈 출력이면 유효하다. 비어 있지 않을 때 유효로 읽는 예외는 하나다 — **나온 경로가 전부
복원 원천에 없는 신설 파일일 때**다. 복원이 그 파일을 내용과 무관하게 지우므로 그 사이의 편집이
되돌린 트리를 바꾸지 못한다. 열거와 경로별 원천 부재 확인은 verifier 가 판정 SHA 에서 한다. 그 예외를
쓰면 ② 의 D 수는 판정 SHA 에서 다시 센다. 둘째 명령은 빈 출력이어야 한다 — 실측 뒤에 main 병합이
오면 되돌림이 적용될 트리가 그 병합 커밋의 트리이고 실측 자리가 거기로 옮겨간다.

**이 slice 에서 그 예외가 실제로 쓰인다**: 실측 HEAD 뒤의 커밋은 evidence 커밋뿐이고 그것이 만지는
경로는 `reports/evidence/m17/17b/**` 다. 그 디렉터리는 base `5d9ad8ca1` 에 **없다**(slice 계약
`scope.md` 조차 base 뒤에 생겼다) — 그래서 전칭식이 성립한다. 열거는 verifier 가 한다.
