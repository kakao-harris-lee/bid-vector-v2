# M17 / 17I — rollback

되돌리는 대상은 **in_scope 경로의 변경**이다(range revert 가 아니다). 이 slice 가 운영에 거는 것은
**없다** — 수집 러너는 `bidvector.requirement-collection.mode=once` 가 없으면 배선 전체가 올라오지
않고, 그 줄은 래퍼가 일회 run 에만 준다. 평가 경로와 제안 목록은 출하 배선에서 **기록 전용**이라
요건 표가 차도 사용자 가시 출력이 오늘과 같다. 그래서 되돌림은 세 층이다.

## 층 0 — 켜져 있다면 설정 한 줄 (운영자 · 이 slice 밖)

`sudo systemctl disable --now bidvector-requirement-collection.timer` 한 줄이면 **그 뒤 아무것도
돌지 않는다**(runbook §19.7). unit 파일과 drop-in 은 남겨도 무해하다. **예상 복구 시간: 1 분 안**
(systemd 한 줄).

### 층 0a — 적재가 한 번이라도 돌았고 **17I 앞 이미지로** 되돌릴 때의 **필수 선행 걸음**

**「적힌 요건은 지우지 않아도 된다」는 이 build 안에서만 참이다**(Codex r1 high · 처방 그대로). 요건
행이 사용자 가시 출력을 바꾸지 않는 근거는 **이 slice 가 들여온 `RecordOnly` 배선**이고, 17I 앞
배선은 요건 저장소를 그대로 읽는다 — 마이그레이션 차이가 0 이라 이미지 되돌림은 막히지 않으므로,
적재 뒤에 그 이미지로 돌아가면 **승인 없이 거르기가 켜진 것과 같은 결과**가 된다(남은 행에서
`Ineligible` 이 나오는 공고가 사용자 목록에서 사라진다).

그래서 되돌림 경로가 둘로 갈린다.

- **권장 — 이 slice 를 담은 build(또는 그 뒤)에 남는다.** 층 0 한 줄이면 끝이고 요건 행은 남겨도
  무해하다(판정 입력에 들어가지 않는다).
- **17I 앞 이미지로 간다면 — 요건 행을 먼저 처분한다.** 걸음·명령·역할·확인 계수는 runbook §19.7 ⓑ
  가 정본이고 여기서는 **순서만** 못 박는다: ① 타이머를 끄고 `is-active` 로 확인 ② 지우기 전 행 수를
  적는다 ③ `DELETE FROM notice_requirement`(V13 의 `ON DELETE CASCADE` 가 자식 행을 함께 지운다 ·
  역할은 `bidvector_app` — V13 의 `GRANT` 에 DELETE 가 있다) ④ 두 표의 행 수가 **둘 다 0** 인지
  확인한다. **0 이 아니면 이미지를 되돌리지 않고 보고한다.** 운영 DB 쓰기라 **운영자 걸음**이다
  (이 slice 는 그 명령을 실행하지 않는다).
  **예상 복구 시간: 5 분 안**(타이머 정지 + 한 문장 DELETE + 계수 둘).

## 층 1 — 등재만 되돌린다 (P-17 은 승인됐다 — 다른 사유로 되돌릴 때)

**P-17 은 2026-12-04 에 승인됐으므로 이 층은 승인 때문이 아니다** — 응답 필드가 개편으로 달라졌거나
사전 확인(§19.2)이 어긋나 등재를 물려야 할 때의 자리다. 되돌릴 것은 **필드 계약 세 행 +
`FieldConcept` 토큰 셋 + PII 축 분류 세 줄**이고, 되돌리면 요건을 **읽을 수 없는 상태**로 돌아간다
(계약 없는 키는 canonical 값으로 소비될 수 없다 — 그 구조가 이 저장소의 방어다). 나머지 산출물은
돌지 않는 경로로 남는다. 그 상태로 출하하지 않고 **층 2** 로 간다.

## 층 2 — 저장소에서 되돌린다 (이 slice 의 몫)

### 전제

- 복원 원천은 **고정 SHA** `08b294bf70fbd0c3c6aeb168ec6279c0a69614d8` 다 — 이 브랜치에 **마지막으로
  병합한 main 커밋**(#237, 17C)이고 착수 base(`a0b4e5005…`)도 앞서 병합한 `642c21414`(#236)도
  아니다. 움직이는 `origin/main` 을 쓰지 않는다. **원천은 병합마다 그 병합 커밋으로 옮긴다** —
  옮기지 않으면 복원이 그 사이 trunk 가 더한 줄을 함께 지운다.
- **원천을 바꿨으므로 셋째 단언을 다시 잰다**: 복원 대상의 blob 이 앞 원천(`642c21414`)과 새 원천에서
  같은가. **일곱이 다르다** — `app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt` ·
  `config/quality/architecture-policy.properties` · `config/quality/gate-tests.properties` ·
  `docs/discovery/capability-map.md` · `docs/runbook/m7-7f-production.md` · `milestone-17.md` ·
  `tools/prod-guards-check.sh`. 그 일곱이 17C 와 **겹친 파일**이고(나머지 21 은 두 원천에서 같은
  blob 이며 신설 26 은 어느 원천에도 없다 — 셋을 더하면 복원 대상 전부다), 그래서 **새 원천 기준으로
  다시 셌다**(아래 ①~⑥ 전부 이 원천에서 쟀다). 앞 원천에서 복원하면 17C 의 줄이 사라진다 — 그것이
  원천을 옮기는 이유다.
- **복원 목록은 라운드마다 다시 산출한다** — 기계 산출의 자리가
  `git diff --name-status 08b294bf7..HEAD` 다(그 집합이 곧 이 slice 의 변경이다). 병합은 내 변경
  집합을 넓히지 않았지만 **수정 라운드 3 은 넓혔다**: `A` 26 → **29** · `M` 28 → **39**(68 파일 ·
  인자 **60**). 늘어난 인자 열넷은 공유 호출 원장과 그 test · 공유 mock 넷과 E2E 하네스 · 중복 래칫
  한도 파일 · 면허제한 매퍼와 호출 게이트 test 다. 양방향 집합 등식(기계 ∖ 손 · 손 ∖ 기계)은 둘 다
  빈 출력이다.
- 그 SHA 는 HEAD 의 **조상**이고 이 slice 의 **첫 산출물 커밋을 담지 않는다**(아래 실측).
- **머지 전**을 전제한다. 머지 뒤의 되돌림은 그 PR 의 머지 커밋 revert 다 — 같은 복원은 머지 순간
  아무것도 지우지 않으면서 exit 0 을 낸다(의미가 뒤집힌다).
- **하네스 경로(`CLAUDE.md`·`.claude/**`)는 되돌리지 않는다** — 이 slice 의 range 에 그 경로의 커밋이
  **0 건**이다(`git log --oneline 08b294bf7..HEAD -- CLAUDE.md .claude/`). 그 경로가 이 라운드에
  바뀐 것은 **병합이 trunk 의 판을 들여온 것**이고(17C 가 그 둘을 고쳤다) 내 커밋이 아니다 —
  복원 목록에 넣으면 trunk 의 하네스를 되돌린다.

### 명령 — in_scope 경로 한정

```bash
git restore --source=08b294bf70fbd0c3c6aeb168ec6279c0a69614d8 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/koneps/KonepsLicenseLimitDocumentSource.kt \
  adapters/src/main/kotlin/bidvector/adapters/requirement \
  adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt \
  adapters/src/test/kotlin/bidvector/adapters/architecture/ScopedAllowedRoots.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsCallGateTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsLicenseLimitDocumentSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/requirement \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionCandidates.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionProperties.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionRunner.kt \
  app/src/main/kotlin/bidvector/app/evaluation/LicenseShadowLine.kt \
  app/src/main/kotlin/bidvector/app/wiring/EvaluationWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/LicenseShadowWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/RequirementCollectionWiring.kt \
  app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt \
  app/src/test/kotlin/bidvector/app/collection/AwardCollectionE2EHarness.kt \
  app/src/test/kotlin/bidvector/app/collection/CollectionRunStateFixtures.kt \
  app/src/test/kotlin/bidvector/app/collection/MockAwardKonepsHttp.kt \
  app/src/test/kotlin/bidvector/app/collection/MockKonepsEnvelope.kt \
  app/src/test/kotlin/bidvector/app/collection/MockKonepsHttp.kt \
  app/src/test/kotlin/bidvector/app/collection/MockLoopbackJsonServer.kt \
  app/src/test/kotlin/bidvector/app/collection/MockOpeningKonepsHttp.kt \
  app/src/test/kotlin/bidvector/app/collection/MockRequirementKonepsHttp.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionRunTest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementRunnerArgumentContractTest.kt \
  app/src/test/kotlin/bidvector/app/evaluation/LicenseShadowLineTest.kt \
  app/src/test/kotlin/bidvector/app/http/BidPriceRequestE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/RequirementShadowFixtures.kt \
  app/src/test/kotlin/bidvector/app/http/SuggestionProductionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/wiring/CollectionWiringSleeperTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/LicenseEnforcementWiringTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/duplication-ratchet.toml \
  config/quality/gate-tests.properties \
  config/quality/runbook-koneps-env-lines.txt \
  config/quality/runbook-prod-path-lines.txt \
  docs/discovery/capability-map.md \
  docs/discovery/regression-ledger.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  procurement/src/main/kotlin/bidvector/procurement/CollectionCallBudget.kt \
  procurement/src/main/kotlin/bidvector/procurement/CollectionPolicy.kt \
  procurement/src/main/kotlin/bidvector/procurement/DetailFetch.kt \
  procurement/src/main/kotlin/bidvector/procurement/FieldConcept.kt \
  procurement/src/main/kotlin/bidvector/procurement/KonepsOpeningAxisFieldContracts.kt \
  procurement/src/test/kotlin/bidvector/procurement/CollectionCallBudgetTest.kt \
  procurement/src/test/kotlin/bidvector/procurement/CollectionPolicyTest.kt \
  procurement/src/test/kotlin/bidvector/procurement/DetailFetchTest.kt \
  procurement/src/test/kotlin/bidvector/procurement/PortsTest.kt \
  qualification/src/main/kotlin/bidvector/qualification/LicensePolicy.kt \
  qualification/src/test/kotlin/bidvector/qualification/LicenseComparisonKeyTest.kt \
  qualification/src/test/kotlin/bidvector/qualification/LicenseEligibilityTest.kt \
  reports/evidence/m17/17i \
  reports/evidence/m3/3a/policy-values.md \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  tools/prod-requirement-collection.sh \
  workflow/src/main/kotlin/bidvector/workflow/collection/CollectRequirementsUseCase.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectRequirementsUseCaseTest.kt
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). `--source` 에 없는 경로는
**삭제되므로** 신규 파일에 별도 `git rm` 이 필요 없다.

**복원 목록은 기계 산출이다** — `git diff --name-status 08b294bf7..HEAD` 의 경로 집합에서 **둘만
접었다**: 신설 패키지 둘(`adapters/{main,test}/.../requirement`, 그 아래가 전부 이 slice 의 신규다)과
`reports/evidence/m17/17i`(라운드마다 파일이 는다). **공유 디렉터리는 접지 않는다** — 라운드 3 이
`app/.../collection/` 아래 공유 mock·하네스를 건드렸지만 그 디렉터리를 인자로 주면 남의 신설 파일까지
지운다. 그 접음을 되돌리면 위 인자 목록과 기계 산출 집합이 같다(`comm` 양방향 빈 출력). 라운드마다
재산출한다 — 수정 라운드 1 에 다섯, **수정 라운드 3 에 열넷**이 늘었다.

**hunk 격리는 쓰지 않는다.** 공유 파일의 `08b294bf7..HEAD` 커밋은 **전부 이 slice 의 것**이다
(`git log --oneline 08b294bf7..HEAD --no-merges -- <그 일곱>` 이 그 증인이고 저자가 한 사람이다).
trunk 의 줄은 **원천 안에** 있으므로 통째 복원이 그것을 걷지 않는다 — 원천을 병합 커밋으로 옮긴 것이
hunk 격리를 대신한다. 격리를 택하면 끝까지 실행되지 않는다: 병합 커밋의 **충돌 해소 줄**은
`--no-merges` 목록 밖이고 `--3way` 도 자동 해소에 실패한다. 이 레인에는 그 줄이 실제로 있다 —
면제 계수를 109 로 다시 센 자리와 OPEN 표의 열두 행이 그 둘이고, 통째 복원이 그 둘을 함께 걷는다
(`git rev-list --merges 08b294bf7..HEAD` 가 **둘**을 낸다: #236 병합과 #237 병합, 둘 다 이 브랜치의
것이다).

### 「되돌림 대상이 움직였는가」 — 실측 HEAD 이후

`실측 HEAD` 와 판정 SHA 는 **영원히 다르다**(evidence 커밋이 언제나 뒤에 온다). 봐야 하는 것은 그
사이에 **되돌림 대상이 움직였는가**다: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>`
이 빈 출력이면 유효하다. 비지 않으면 **전칭식 하나만 적는다**:

> 나온 경로는 전부 **원천(`08b294bf7…`)에 없는 신설 파일**이다.

열거와 원천 부재 확인은 verifier 가 한다(이 문서가 그 목록을 적으면 커밋마다 낡는다). 그리고
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력인지 본다.

**복원 원천을 두 번 옮겼고 사유와 계수는 위 「전제」에 있다** — 그때마다 공유 파일의 blob 이 앞
원천과 새 원천에서 달라졌고(첫 옮김 다섯 · 둘째 옮김 일곱), 그래서 아래 ①~⑥ 을 **그 원천 기준으로
다시 쟀다**. 앞 원천의 실측값은 옮기지 않는다 — 트리 해시부터 다르다.

### 실측 ①~⑥ (버릴 clone)

**실측 HEAD: `be946e8f21ced660936c934282160f8a8918b8f2`**(수정 라운드 3 의 **마지막 산출물 커밋**).
앞 라운드들의 실측은 하나도 옮기지 않았다 — 라운드가 복원 목록 안의 파일을 고칠 때마다, 그리고
원천이 바뀔 때마다 앞 실측은 그대로는 유효하지 않다. 라운드 3 은 그 목록의 파일 스물 넘게 고치고
**인자를 열넷 늘렸다**(위 집합 등식이 그 증인이다).

| 걸음 | 결과 |
|---|---|
| ⓐ 원천이 HEAD 의 조상 | 참 (`merge-base --is-ancestor`) |
| ⓑ 원천이 첫 산출물 커밋을 담지 않음 | 참 — 첫 산출물 커밋 `116aeb7d8` 이 원천의 조상이 **아니다** |
| ⓒ `rev-list --merges <원천>..HEAD` | **두 줄** — 이 브랜치가 main 을 병합한 커밋 **둘**(#236 · #237)이고 둘 다 이 브랜치의 것이다. 원천이 뒤의 것(#237)이므로 앞 병합은 원천 **안에** 없고 범위 안에 남는다 — 그 커밋의 충돌 해소 줄까지 **통째 복원이 걷는다**(hunk 격리를 쓰지 않는 이유) |
| ① 복원 명령 종료 코드 | **0** |
| ② `git status --porcelain` D/M 수 | **D 29 · M 39 · 전체 68** — 인자는 **60** 이고 그 가운데 셋(신설 패키지 둘 · evidence 디렉터리)이 여러 파일을 담아 porcelain 이 더 많은 줄을 낸다. D = 이 slice 의 신설 · M = 원천에 있던 공유 파일. **이 수는 손으로 적지 않는다** — 위 복원 명령 뒤의 `git status --porcelain -- <인자 전수>` 가 낸다 |
| ③ `git diff <원천> -- <경로들>` 줄 수 · 트리 동일성 | diff **0 줄** · `write-tree` = `2e1d7efb390f921300ff00bf32ecb87afde307d8` = **원천(병합한 main 커밋 #237)의 tree 와 같다**(바이트 동일 — 라운드 3 에서 다시 쟀고 같은 해시다). 트리는 `git add -A` 뒤에 쟀으므로 등식이 **복원 경로만이 아니라 트리 전체**를 말한다 — 이 slice 의 발자국이 그 인자들 안에 **전부** 들어 있고 trunk 의 것은 하나도 사라지지 않았다는 뜻이다 |
| ④⑤ 되돌린 트리의 compile · test | **이 라운드에 돌리지 않았다** — ③ 의 트리 동일성이 그 자리를 갈음한다. 되돌린 트리는 원천 `08b294bf7…`(= main 의 #237 병합 커밋)의 트리와 **바이트로 같다**(`write-tree` 등식 — 원천이 바뀌었으므로 이 해시도 앞 라운드의 것과 다르다). 갈음의 근거는 「HEAD 초록」이 아니라 **트리 해시 등식** 하나다(같은 트리에 같은 명령은 같은 답을 낸다). 그 커밋 자신의 전건 결과는 그 PR 의 CI 가 낸 것이고 이 레인이 다시 재지 않았다 |
| ⑥ 되돌린 트리의 `./tools/prod-guards-check.sh` | **exit 0** — `통과 1637 · 어긋남 0`(병합 뒤 실측 HEAD 에서 다시 쟀다 · **원천을 옮겨도 같은 수**다: 17C 가 그 파일에 더한 13 줄은 주석이라 단언을 늘리지 않았다 — 실측으로 확인했다)(= 원천의 계수 · trunk 가 그 파일에 더한 15 줄은 주석 정정이라 단언을 늘리지 않았다). `nohup` 없이 돌렸다 — **같은 트리를 `nohup` 아래에서 돌리면 `어긋남 36`** 이 나고 그 36 은 전부 신호 단언이다(HUP 로 죽어야 하는 네 자리 × 아홉 래퍼). 부하가 아니라 **SIGHUP 무시 상속**이다 — 이 라운드에 그 거짓 빨강을 **실측했다**(먼저 배경으로 돌렸다가 36 을 보고 전경에서 다시 쟀다) |

### 되돌린 뒤 무엇이 남는가

- `OPEN-6F5-EXTRACTION-FILL` 이 17F 가 적은 문면으로 돌아간다(빠진 고리 넷 + 다섯째) — capability map
  의 그 행이 사라지고, 신설 OPEN 둘도 사라진다.
- 요건 표는 **다시 영원히 빈다** — 쓰는 경로가 0 이므로 저장된 것만 읽는 게이트가 늘 `DataAbsent` 다.
- **PII 축 분할이 원천의 열거로 돌아간다**(자유텍스트 제한 목록도 여섯에서 넷으로). 개념 셋이 함께
  사라지므로 분할 등식은 복원 뒤에도 참이다 — 그 둘을 따로 되돌리면 그 게이트가 붉는다(한 묶음이다).
- **비교 키의 collapse 가 되돌아온다**(D-5). 요건 표가 함께 비므로 **소비자가 없어 발화하지
  않는다**(그 수정이 요건보다 먼저 서야 했던 이유와 같은 논거의 뒤집음).
- **형제 갈래가 라운드 3 의 세 수정을 함께 잃는다 — 이것이 이 되돌림의 가장 무거운 후퇴다.** 셋 다
  공유 자리에 있고 요건 갈래만의 것이 아니다: ① 호출 원장이 **run 이 KST 자정을 넘으면 다시** 일
  상한만큼 쓸 수 있게 된다(수집 갈래 넷 전부 · fail-closed 가 사라지는 방향) ② 해석된 compose 의 app
  JVM 옵션 **값 검사**가 사라져 금지 옵션이 실린 판도 수집이 돈다(아홉 래퍼) ③ `_prod_release_context`
  의 **xtrace 가림**이 사라져 `bash -x` 가 compose 해석 결과를 추적에 싣는다. 되돌리는 쪽이 이 셋을
  **따로 보전할 수 없다** — 복원은 파일 단위다. 그래서 층 2 되돌림은 「요건 갈래를 끈다」가 아니라
  **「형제 갈래의 방어를 라운드 3 이전으로 돌린다」**로 읽어야 하고, 층 0(timer·설정 한 줄)이 먼저
  검토돼야 한다.
- 가드의 통과 계수가 원천의 값으로 돌아간다 — **1753 → 1637**(둘 다 라운드 3 의 마지막 산출물
  커밋에서 실측 — 앞의 것은 그 트리에서, 뒤의 것은 되돌린 트리에서). 이 slice 가 더한 단언은 그 둘의
  차이이고 **손으로 적은 수가 아니다**. 라운드마다 값이 움직인다(라운드 2 에 1742 · 라운드 1 에
  1739 · 그 앞에 1730) — 그래서 `milestone-17.md` 는 이 수를 더 적지 않고 이 자리를 가리킨다
  (vr r2 L-r2-1).
- **운영에는 아무 변화가 없다** — 이 slice 는 `/etc`·systemd 를 만지지 않았고 조달청 실호출 0 ·
  운영 DB 쓰기·읽기 0 이었다. 층 0 이 끝났으면 거기서도 남는 것이 없다.
