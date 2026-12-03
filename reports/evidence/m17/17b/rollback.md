# M17/17B — rollback

실측 HEAD: `e89d37b3e63c436721fd5a6515f01f80217a8364` (**마지막 산출물 커밋** — 병합 아님, 부모 하나).
일괄 정리에서는 main 병합 둘(`f1d0bbeb3`·`5d57e3c33`)이 마지막 산출물 커밋 **앞**에 왔으므로 실측 자리가
병합 커밋으로 옮겨가지 않는다 — 수정 라운드 2 는 그 반대여서 병합 커밋이 자리였다.

## 전제

- **머지 전이다.** `main` 에 이 slice 가 없다. 다만 **복원 원천을 라운드마다 바꿨다** — 착수 base
  `5d9ad8ca1` → `035bfe5f6` → `fbce37741` → **`9099ab64d`**(병합된 main 의 고정 SHA · 움직이는
  `origin/main` 을 쓰지 않는다). 들여온 것은 PR #227(17J) · #229(CVE openssl) · #231(CVE busybox) ·
  #230(주석·중복 정리)과 운영자의 `CLAUDE.md` 직접 커밋이다. 단언 셋:
  - 그 SHA 는 실측 HEAD 의 **조상**이다.
  - 그 SHA 에 이 slice 가 **없다** — `reports/evidence/m17/17b/scope.md` 와
    `workflow/.../CandidatePrefilter.kt` 둘 다 `cat-file -e` 실패다(첫 산출물 커밋 `40bfffeae` 를
    포함하지 않는다).
  - **셋째 단언 — 복원 대상 blob 이 앞 원천과 새 원천에서 같은가.** 라운드마다 쟀다 —
    `5d9ad8ca1`→`035bfe5f6` 에서 셋(`capability-map.md`·`m7-7f-production.md`·`milestone-17.md`),
    `035bfe5f6`→`fbce37741` 에서 **0**, `fbce37741`→`9099ab64d` 에서 셋
    (`config/quality/architecture-policy.properties`·`duplication-ratchet.toml`·`gate-tests.properties`
    — #230 이 만진 자리다). 다를 때마다 목록과 복원을 **그 라운드의 원천 기준으로 다시 셌고**, 아래
    수는 전부 `9099ab64d` 기준이다.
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
git diff --name-status 9099ab64d..<판정 SHA>
```

**끝점이 실측 HEAD 가 아니라 판정 SHA 다**(vr L-2). evidence 커밋은 실측 HEAD **뒤**에 오므로 실측
HEAD 로 뜬 목록을 판정 SHA 트리에 그대로 적용하면 `commands.md`·`rollback.md` 가 남아 write-tree 가
base 와 달라진다. 라운드마다 다시 산출한다 — 목록이 낡는 것이 이 결함의 실제 원인이다.

실측 HEAD 에서 뜬 목록은 **66 경로**(A 17 · M 49)이고 **전부 in_scope 안**이다. 그 판정은
`scope.md` 의 YAML `in_scope` 를 **단일 원천**으로 읽어 냈다(접두 29 · 변경 66 · 밖 **0**) — 앞
라운드가 「0 건」을 틀리게 낸 것은 그 집합을 **제 변경 목록에서** 적어 자기충족이 됐기 때문이고
(vr M-1 = cr M-1), E-12·E-15 의 경로를 산문에서 YAML 로 옮겨 그 측정이 기계로 서게 했다. 수정
라운드 2 가 만든 새 파일 하나(`CandidatePrefilterSqlFragmentTest.kt`)와 일괄 정리가 만든 셋
(`PrefilterProbeSupport.kt` · `PrefilterSupplementaryPlaneTest.kt` ·
`SuggestionBudgetPrefilterEquivalenceTest.kt`)도 같은 YAML 로 대조했다 — 전부 접두
`adapters/src/test/kotlin/bidvector/adapters/evaluation/` 안이라 계약 갱신이 필요 없었다. 일괄 정리가
**편집**한 다섯(공용 심기 helper 의 양쪽)은 그 접두 밖이어서 계약 ③ **E-16** 으로 들였다.

신설(A) 열일곱:

| 경로 |
|---|
| `adapters/src/main/kotlin/bidvector/adapters/evaluation/CandidatePrefilterSql.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidatePrefilterDbSupport.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidatePrefilterSqlFragmentTest.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/PrefilterProbeSupport.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/PrefilterSupplementaryPlaneTest.kt` |
| `adapters/src/test/kotlin/bidvector/adapters/evaluation/SuggestionBudgetPrefilterEquivalenceTest.kt` |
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
mapfile -t PATHS < <(git diff --name-status 9099ab64d..<판정 SHA> | awk '{print $2}')
git restore --source=9099ab64d --staged --worktree -- "${PATHS[@]}"
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). 하네스 경로(`CLAUDE.md` ·
`.claude/**`)는 되돌리지 않는다 — 이 slice 는 그 경로를 한 번도 만지지 않았다(기계 산출 목록에
한 줄도 없다).

공유 파일 넷(`docs/discovery/capability-map.md` · `docs/runbook/m7-7f-production.md` ·
`milestone-17.md` · `config/quality/*`)은 **hunk 역적용이 필요 없다.** 복원 원천이 **병합된 main 의
커밋**이라 그 트리는 17J·CVE 의 줄을 **이미 담고 있고**, 파일 단위 복원은 그 트리의 내용을 그대로
되돌려 놓으므로 남의 줄을 떨어뜨릴 수 없다. 그것을 산문이 아니라 계수로 확인했다 — 아래 표의
「남의 표지 다섯」과 「17J·CVE 산출물 보존」이다.

## 임시 clone 실측 (실측 HEAD 에서)

| # | 무엇 | 결과 |
|---|---|---|
| ① | 복원 명령 종료 코드 | `0` |
| ② | D / M 수 | `D 17` · `M 49` — 복원 목록의 A 17 · M 49 와 같다. `.claude/**` 는 한 줄도 없고 `CLAUDE.md` 는 **복원 뒤에도 present** 다(이번 main 이 만진 파일이라 복원 목록 밖이다) |
| ③ | `git diff <새 원천> -- <복원 목록>` | 0 줄 |
| ④⑤⑥ | compile · test · 게이트 | **트리 동일성으로 갈음한다**(아래) |
| — | 내 표지 **열넷** | 전부 `0` 파일 — `CandidatePrefilter` · `candidatePrefilterFor` · `PrefilterSource` · `CandidateScan` · `lastPrefilter` · `CandidatePrefilterDbSupport` · `unnarrowedPrefilter` · `probeChunks` · `PrefilterProbeSupport` · `SuggestionBudgetPrefilterEquivalenceTest` · `updateNoticeColumn` · `OPEN-17B-BASE-AMOUNT-VAT-UNKNOWN` · `OPEN-17B-BUDGET-ON-NARROWED` · `OPEN-17B-PREFILTER-MULTICHAR-NORMALIZATION` |
| — | 같은 표지가 **실측 HEAD 에서는** | 27 · 15 · 11 · 21 · 4 · 6 · 4 · 2 · 4 · 3 · 5 · 3 · 3 · 3 파일 — 그래서 위 0 은 **측정이지 부재가 아니다** |
| — | 표지의 **유일성** | 열넷 전부 복원 원천(`9099ab64d`)에서 **0 파일**이다(`git grep -l <이름> 9099ab64d` 로 각각 확인) — 그래서 0 이 「되돌렸다」를 뜻한다 |
| — | 남의 표지 **다섯** | `OPEN-17F-NOTICE-RUN-PROVENANCE` `6` · `OPEN-M15-COLLECTION-RUN-STATE-GID` `7` · `OPEN-M15-EVAL-COST-PER-ACCOUNT` `20` · `OPEN-17G-NO-BACKUP-TIMER` `7` · `OPEN-17G-NO-MISSED-RUN-ALERT` `4` 파일 — 보존됐다(뒤 둘은 17J 가 갱신한 행이다) |
| — | `tools/census` 남은 파일 | `4` — 17F 의 넷이 그대로이고 이 slice 의 둘만 사라졌다 |
| — | 17J·CVE 산출물 | `tools/prod-backup.sh` · `tools/prod-restore-check.sh` · `reports/evidence/m17/17j/scope.md` · `reports/evidence/chore/cve-openssl-alpine-20261202/scope.md` · `docker/web.Dockerfile` **전부 present** — 복원이 남의 산출물을 지우지 않는다 |

**세는 단위는 「그 이름을 담은 파일 수」다**(`git grep -rl … | wc -l`, `.git` 제외). 앞 라운드가 남의
표지를 「각 1 회」로 적은 것은 다른 단위였다 — 이 라운드는 단위를 문면에 적고 같은 명령으로 양끝
(실측 HEAD · 복원 뒤)을 쟀다. 표지 둘(`unnarrowedPrefilter` · `probeChunks`)은 이 라운드가 도입한
이름이라 함께 더했다.

**표지는 slice 에 유일한 이름이어야 한다.** 수정 라운드 1 에 쓰려던 `shapeOf` 는 base 의
`build-logic/src/test/.../TypeShapeFixtureTest.kt` 에 이미 있어 **0 이 될 수 없는** 이름이었다 —
목록에서 걷고 `lastPrefilter` 로 바꿨다. **일괄 정리에서 같은 함정을 두 번 더 밟았다**: 공용
helper 로 둔 `seedNotice` 와 `noticeObservation` 을 표지로 올렸는데, 복원 뒤 18·1 파일이 남았다.
원인은 되돌림 실패가 아니라 **이름이 main 에 이미 있었다**는 것이다(`seedNotice` 는 `BidCaseDbFixture`
등 18 파일 · `noticeObservation` 은 `AwardCollectionE2EHarness` 1 파일). 둘을 목록에서 걷고
`updateNoticeColumn`(main 에 0)만 남겼다 — **표지로 올리기 전에 원천에서 0 인지 먼저 재야 한다.** 「내 표지 0」은 어휘 grep 이 아니라 **이 slice 가 도입한
항목 집합**으로 세어야 한다는 것이 그 자리의 교훈이다.

**④⑤⑥ 의 갈음 근거는 트리 동일성 하나다.** 되돌린 트리의 `git write-tree` 가
`c5e845b886870d6afd31b620ee9896b748cf7430` 이고 이것은 복원 원천 `9099ab64d` 의 트리와 **같다**(두
값을 나란히 재서 비교했다). 즉 되돌린 트리는 그 main 커밋의 트리 **그 자체**이고, 그 SHA 의 `ci`
워크플로는 `success` 다. 「HEAD 가 초록이다」나 Gradle cache 적중을 근거로 쓰지 않았다 — 비교한 것은
트리 객체 SHA 다. 이 등식이 서는 이유는 복원 목록이 `새 원천..실측 HEAD` 의 **전수**라서 복원 뒤
남는 차이가 없기 때문이다. (착수 base `5d9ad8ca1` 의 트리는 `10a57edb7aec…` 로 **다르다** — 원천을
바꿨으므로 그 값과 비교하지 않는다.)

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

**이 slice 에서 그 예외가 실제로 쓰인다**: 실측 HEAD 뒤의 커밋은 evidence 커밋뿐이고
그것이 만지는 경로는 `reports/evidence/m17/17b/**` 다. 그 디렉터리는 복원 원천 `035bfe5f6` 에
**없다**(slice 계약 `scope.md` 조차 그 뒤에 생겼다) — 그래서 전칭식이 성립한다. 열거는 verifier 가
한다. 둘째 명령(`rev-list --merges`)도 빈 출력이다: 병합 둘이 실측 HEAD **앞**에 있고 그 뒤에 또 오지
않는다. 수정 라운드 2 에서는 병합이 뒤에 와서 실측 자리가 병합 커밋으로 옮겨 갔다 — 같은 규율의
두 얼굴이다.

**컴파일·test(④⑤)는 병합 커밋에서 다시 재지 않고 `046e226d8` 의 전건으로 갈음한다.** 근거는 산문이
아니라 트리 SHA 다 — 병합이 바꾼 경로 열넷에 `*/src/**` · `*.gradle.kts` · `gradle.properties` ·
`gradle/libs.versions.toml` 이 **하나도 없고**, 모듈 열둘의 `<module>/src` 트리 객체 SHA 와 빌드
스크립트·`gate-tests`·`architecture-policy` 가 두 커밋에서 **전부 같다**(개별 비교). 그래서 병합
커밋의 전건은 그 입력이 바뀐 게이트 서른일곱만 실행했고(전부 초록), 입력이 같은 컴파일·test 는
`UP-TO-DATE` 였다 — cache 적중을 실행으로 읽지 않으려고 그 run 을 acceptance 로 쓰지 않고 **입력
동일성**을 근거로 적는다.
