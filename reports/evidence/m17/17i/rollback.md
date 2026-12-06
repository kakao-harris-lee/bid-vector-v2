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

- 복원 원천은 **고정 SHA** `86ec39ebf6680bbbc25b7e768ca416f1b675a095` 다 — 이 브랜치에 **마지막으로
  병합한 main 커밋**(#240, 17D)이고 앞 원천 `6eab77750`(#241, 17K)도 착수 base(`a0b4e5005…`)도 앞서 병합한 `642c21414`(#236) ·
  `08b294bf7`(#237)도 아니다. 움직이는 `origin/main` 을 쓰지 않는다. **원천은 병합마다 그 병합
  커밋으로 옮긴다** — 옮기지 않으면 복원이 그 사이 trunk 가 더한 줄을 함께 지운다.
- **원천을 또 바꿨으므로 셋째 단언을 다시 잰다 — 이번에는 규율이 말하는 기준으로 쟀다**(vr r4 L-r4-1 ·
  앞 라운드는 「앞 원천 대 새 원천」으로 적었다). 복원 대상의 blob 이 **착수 base 와 새 원천**에서
  같은가: **열이 다르다**(`M` 아홉 + `A` 하나 — 그 `A` 는 17K 가 **만든** 등재본이고 base 에 없다).
  같은 명령을 앞 원천 기준으로도 돌려 **아홉**을 얻었다(두 열을 함께 적는다 — 어느 기준인지가 수를
  바꾼다). 두 열 전부 **기계 산출**이다:
  `git diff --name-status <앞 원천> <새 원천> -- <복원 인자 전수>`. 그래서 아래 ①~⑥ 은 **새 원천
  기준으로 다시 쟀다**. 앞 원천에서 복원하면 17K 의 줄이 사라진다 — 그것이 원천을 옮기는 이유다.
- **복원 목록은 라운드마다 다시 산출한다** — 기계 산출의 자리가
  `git diff --name-status 86ec39ebf..HEAD` 다(그 집합이 곧 이 slice 의 변경이다). **수정 라운드 4 가
  또 넓혔다**: `A` 29 → **32** · `M` 39 → **44**(76 파일 · 인자 **68**). 늘어난 인자 여덟은 신설
  처분 스크립트 · 기간 대조 test 와 그 공유 helper 파일 · 중복 짝을 함께 옮긴 형제 test 둘과 공유
  fixture · 자정 재확인을 받은 호출 관문 · 17K 의 감시 등재본(내 타이머 한 줄을 올렸다)이다.
  양방향 집합 등식(기계 ∖ 인자 · 인자 ∖ 기계)은 **둘 다 빈 출력**이고, 인자를 전개한 파일 집합이
  기계 목록과 **크기까지 같다**(전개 76 = 기계 76).
- **#240 병합은 복원 목록을 넓히지 않았다**(2026-12-06). 새 원천 기준으로 기계 재산출했고
  (`git diff --name-status 86ec39ebf..HEAD`) 집합이 **그대로**다 — `A` 32 · `M` 45 · 77 파일 ·
  인자 69 · 양방향 등식(기계 ∖ 전개 · 전개 ∖ 기계) **둘 다 빈 출력** · 전개 77 = 기계 77. 병합이
  고친 두 test 는 이미 목록 안이었다.
- **원천을 옮겼으므로 셋째 단언을 다시 쟀다**(두 열 · 기계 산출). 복원 대상 blob 이 **착수 base 와
  새 원천**에서 다른 것: **13**(`M` 12 + `A` 1 — 그 `A` 는 17K 가 만든 등재본이고 base 에 없다).
  **앞 원천과 새 원천** 사이: **8**(17D 가 고친 공유 파일 전부). 다르므로 아래 ①~⑥ 을 **새 원천
  기준으로 다시 쟀다** — 앞 원천에서 복원하면 17D 의 줄이 사라진다.
- **수정 라운드 5 는 하나 넓혔다** — 재산출에서 `기계 ∖ 전개` 가 **한 줄**을 냈다(개찰 수집 E2E
  하네스). 부재 단언의 대상을 공유 자리로 뽑으면서 **중복 짝의 다른 쪽**을 함께 옮겼기 때문이다
  (한쪽만 옮기면 짝이 남는다). 넣은 뒤 양방향 등식은 다시 **둘 다 빈 출력**이고 전개 77 = 기계 77
  (`A` 32 · `M` 45 · 인자 69)이다. **원천은 이 라운드에 움직이지 않았다**(새 병합이 없다) — 그래서
  셋째 단언(복원 대상 blob 이 착수 base 와 원천에서 같은가)은 라운드 4 의 값 그대로이고 다시 세지
  않았다. 다시 잰 것은 아래 ①~⑥ 이고, 사유는 **복원 목록이 늘었다**는 것 하나다.
- 그 SHA 는 HEAD 의 **조상**이고 이 slice 의 **첫 산출물 커밋을 담지 않는다**(아래 실측).
- **머지 전**을 전제한다. 머지 뒤의 되돌림은 그 PR 의 머지 커밋 revert 다 — 같은 복원은 머지 순간
  아무것도 지우지 않으면서 exit 0 을 낸다(의미가 뒤집힌다).
- **하네스 경로(`CLAUDE.md`·`.claude/**`)는 되돌리지 않는다** — 원천과 HEAD 사이에 그 경로의 **diff
  가 0 줄**이고(`git diff --name-only 86ec39ebf..HEAD -- CLAUDE.md .claude/` — 새 원천에서 재측정), 내 커밋 가운데 그
  경로를 만진 것은 **0 건**이다(`git log --first-parent --no-merges`). 범위의 그 경로 커밋 한 건은
  **내 병합 커밋**이고 trunk 의 판을 들여온 것이다 — 복원 목록에 넣으면 trunk 의 하네스를 되돌린다.

### 명령 — in_scope 경로 한정

```bash
git restore --source=86ec39ebf6680bbbc25b7e768ca416f1b675a095 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/koneps/KonepsCallGate.kt \
  adapters/src/main/kotlin/bidvector/adapters/koneps/KonepsLicenseLimitDocumentSource.kt \
  adapters/src/main/kotlin/bidvector/adapters/requirement \
  adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt \
  adapters/src/test/kotlin/bidvector/adapters/architecture/ScopedAllowedRoots.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsCallGateTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsEnvelopeFixtures.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsLicenseLimitDocumentSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsOpeningResultSourceTest.kt \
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
  app/src/test/kotlin/bidvector/app/collection/OpeningCollectionE2EHarness.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionRunTest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementRunnerArgumentContractTest.kt \
  app/src/test/kotlin/bidvector/app/evaluation/LicenseShadowLineTest.kt \
  app/src/test/kotlin/bidvector/app/http/BidPriceRequestE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/RequirementShadowFixtures.kt \
  app/src/test/kotlin/bidvector/app/http/SuggestionProductionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/wiring/CollectionLedgerSurfaceTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/CollectionLedgerTestMoments.kt \
  app/src/test/kotlin/bidvector/app/wiring/CollectionWiringSleeperTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/LicenseEnforcementWiringTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/RequirementAccountingPeriodTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/duplication-ratchet.toml \
  config/quality/gate-tests.properties \
  config/quality/run-watch-units.txt \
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
  tools/prod-requirement-disposal.sh \
  workflow/src/main/kotlin/bidvector/workflow/collection/CollectRequirementsUseCase.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectRequirementsUseCaseTest.kt
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). `--source` 에 없는 경로는
**삭제되므로** 신규 파일에 별도 `git rm` 이 필요 없다.

**위 펜스는 실행으로 닫혔다**(vr r7 R7-1 의 처방). 그 본문을 **기계로 뽑아**(손으로 옮겨 적지 않고)
버릴 clone 의 실측 HEAD 에서 그대로 돌렸다 — exit **0** · `D 32 · M 45` · `write-tree` =
**원천 tree 와 바이트 동일**. 그래서 「측정한 줄」과 「문서에 적힌 줄」이 같다(앞 판은 측정만 새
원천이고 문면은 앞 원천이었다 — 그 어긋남은 수가 아니라 **문서**의 결함이다).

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

> 나온 경로는 전부 **원천(`86ec39ebf…`)에 없는 신설 파일**이다.

열거와 원천 부재 확인은 verifier 가 한다(이 문서가 그 목록을 적으면 커밋마다 낡는다). 그리고
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력인지 본다.

**복원 원천을 네 번 옮겼고 사유와 계수는 위 「전제」에 있다** — 그때마다 공유 파일의 blob 이 앞
원천과 새 원천에서 달라졌고(첫 옮김 다섯 · 둘째 일곱 · 셋째 아홉 · **넷째 여덟**), 그래서 아래
①~⑥ 을 **그 원천 기준으로 다시 쟀다**. 앞 원천의 실측값은 옮기지 않는다 — 트리 해시부터 다르다.
셋째·넷째 옮김에서는 규율의 기준(착수 base 대 새 원천)으로도 세어 각각 **열**과 **열셋**을 얻었다
(위 「전제」의 두 열).

**명령 절의 `--source` 도 그 원천이어야 한다**(vr r7 R7-1). 넷째 옮김에서 「전제」와 측정은 새
원천으로 갔는데 **명령 문자열만 앞 원천에 남았다** — 적힌 대로 돌리면 공유 파일 여덟에서 17D 의
줄이 함께 지워진다(측정은 옳고 **문서가 틀린** 꼴이다). 그래서 이 문서의 명령은 **기계로 뽑아**
버릴 clone 에서 그대로 돌려 `write-tree` 가 원천 tree 와 같은지로 닫는다 — 아래 ③ 의 수가 그
실행의 것이다.

### 실측 ①~⑥ (버릴 clone)

**실측 HEAD: `88eaa3d0ba6746efa76ad88b7d18fffeb67c0ad7`**(#240 병합 커밋 — **마지막 산출물 커밋이
그것**이다: 병합이 뒤에 오면 실측 자리가 그 병합 커밋이고, 이 병합은 충돌 해소와 조용히 깨진 두
자리의 수정을 함께 담는다). 앞 라운드들의 실측은 하나도 옮기지 않았다 — 원천이 바뀌었다.

| 걸음 | 결과 |
|---|---|
| ⓐ 원천이 HEAD 의 조상 | 참 (`merge-base --is-ancestor`) |
| ⓑ 원천이 첫 산출물 커밋을 담지 않음 | 참 — 첫 산출물 커밋 `116aeb7d8` 이 원천의 조상이 **아니다**. **첫 커밋을 고르는 자리에 함정이 있다**: `git log --reverse <base>..HEAD \| head -1` 은 **병합이 들여온 trunk 커밋**(다른 slice 의 것)을 낸다 — 범위가 내 줄기만이 아니기 때문이다. `--first-parent` 로 걸어야 내 첫 커밋이 나온다(이 라운드에 그 어긋남을 실측했다) |
| ⓒ `rev-list --merges <원천>..HEAD` | **네 줄**(#236 · #237 · #241 · #240 — 전부 이 브랜치가 main 을 병합한 커밋이다) — 이 브랜치가 main 을 병합한 커밋 셋(#236 · #237 · #241)이고 전부 이 브랜치의 것이다. 원천이 마지막 것(#241)의 **main 쪽 커밋**이므로 내 병합 커밋 셋은 범위 안에 남는다 — 그 커밋들의 충돌 해소 줄까지 **통째 복원이 걷는다**(hunk 격리를 쓰지 않는 이유) |
| ① 복원 명령 종료 코드 | **0** |
| ② `git status --porcelain` D/M 수 | **D 32 · M 45 · 전체 77** — 인자 69 를 전개한 파일 수와 같다(디렉터리 인자 셋이 여러 파일을 담는다). D = 이 slice 의 신설 · M = 원천에 있던 공유 파일. **이 수는 손으로 적지 않는다** — 복원 명령 뒤의 `git status --porcelain -- <인자 전수>` 가 낸다 |
| ③ `git diff <원천> -- <경로들>` 줄 수 · 트리 동일성 | diff **0 줄** · `write-tree` = `4422dc39d03b291167cfbd8ace963ad3c6365279` = **원천(병합한 main 커밋 #240)의 tree 와 같다**(바이트 동일). 트리는 `git add -A` 뒤에 쟀으므로 등식이 **복원 경로만이 아니라 트리 전체**를 말한다 — 이 slice 의 발자국이 그 인자들 안에 **전부** 들어 있고 trunk 의 것은 하나도 사라지지 않았다는 뜻이다 |
| ④⑤ 되돌린 트리의 compile · test | **이 라운드에도 돌리지 않았다** — ③ 의 **트리 해시 등식**이 그 자리를 갈음한다(같은 트리에 같은 명령은 같은 답을 낸다). 갈음의 근거는 「HEAD 초록」이 아니다. 그 커밋 자신의 전건 결과는 그 PR 의 CI 가 낸 것이고 이 레인이 다시 재지 않았다 |
| ⑥ 되돌린 트리의 `./tools/prod-guards-check.sh` | **exit 0** — `통과 1745 · 어긋남 0`(= 원천의 계수 — 17D 는 `tools/` 를 만지지 않아 앞 원천과 같다). 같은 트리의 현재 판은 `1911` 이다(같은 clone 에서 되돌림 **전**에 쟀다) — 차이가 이 slice 가 더한 단언이고 **손으로 적은 수가 아니다**. `nohup` 없이 전경에서 돌렸다(그 아래에서는 신호 단언이 거짓으로 붉는다 — 라운드 3 에 실측) |

### 「내 표지 0 · 남의 표지 보존」 — 항목 집합으로 센다

어휘 `grep` 이 아니라 **항목 집합**이다(어휘는 상류가 같은 말을 채택하면 공허해진다). 같은 clone 에서
되돌림 **전후**를 각각 셌다.

| 축 | 되돌림 전 | 되돌린 뒤 |
|---|---|---|
| 조립 면제 항목(세 층 합집합) | **113** · 내 일곱 **7/7** · 17D 둘 **2/2** | **106** · 내 일곱 **0/7** · 17D 둘 **2/2** |
| 17K 의 감시 등재본 항목 | **13** · 내 타이머 줄 **1** | **12** · 내 타이머 줄 **0** |
| 디렉터리·파일 | 요건 어댑터 패키지 **있음** · 처분 스크립트 **있음** · 17D 스냅샷 패키지 **있음** | 앞의 둘 **없음** · 17D 스냅샷 패키지 **있음** |

세 축 모두 「내 것은 0 · 남의 것은 그대로」다. ③ 의 **트리 해시 등식**이 이 계수의 상위 단언이고
(트리 전체가 원천과 바이트로 같다), 이 표는 그 등식이 **어느 방향으로** 참인지를 읽는 자리다.

### 되돌린 뒤 무엇이 남는가

- `OPEN-6F5-EXTRACTION-FILL` 이 17F 가 적은 문면으로 돌아간다(빠진 고리 넷 + 다섯째) — capability map
  의 그 행이 사라지고, 신설 OPEN 둘도 사라진다.
- 요건 표는 **다시 영원히 빈다** — 쓰는 경로가 0 이므로 저장된 것만 읽는 게이트가 늘 `DataAbsent` 다.
- **PII 축 분할이 원천의 열거로 돌아간다**(자유텍스트 제한 목록도 여섯에서 넷으로). 개념 셋이 함께
  사라지므로 분할 등식은 복원 뒤에도 참이다 — 그 둘을 따로 되돌리면 그 게이트가 붉는다(한 묶음이다).
- **비교 키의 collapse 가 되돌아온다**(D-5). 요건 표가 함께 비므로 **소비자가 없어 발화하지
  않는다**(그 수정이 요건보다 먼저 서야 했던 이유와 같은 논거의 뒤집음).
- **형제 갈래가 라운드 3·4 의 수정 다섯을 함께 잃는다 — 이것이 이 되돌림의 가장 무거운 후퇴다.**
  다섯 다 공유 자리에 있고 요건 갈래만의 것이 아니다: ① 호출 원장이 **run 이 KST 자정을 넘으면
  다시** 일 상한만큼 쓸 수 있게 된다(수집 갈래 넷 전부 · fail-closed 가 사라지는 방향) ② 해석된
  compose 의 app JVM 옵션 **값 검사**가 사라진다(그 조각을 source 하는 운영 스크립트 전부) ③
  `_prod_release_context` 의 **xtrace 가림**이 사라져 `bash -x` 가 compose 해석 결과를 추적에 싣는다
  ④ **전송 직전의 날 재확인**이 사라져 간격 대기가 자정을 넘긴 run 이 어제 몫으로 보낸다(수집 관문
  하나 — 갈래 넷이 함께 잃는다) ⑤ 가드의 문면 술어가 **읽기 실패를 「없다」로** 읽는 판으로 돌아간다
  (그 술어가 드는 단언 전부가 그만큼 약해진다). 되돌리는 쪽이 이 다섯을 **따로 보전할 수 없다** —
  복원은 파일 단위다. 그래서 층 2 되돌림은 「요건 갈래를 끈다」가 아니라 **「형제 갈래의 방어를
  라운드 3 이전으로 돌린다」**로 읽어야 하고, 층 0(timer·설정 한 줄)이 먼저 검토돼야 한다.
- **17K 의 미실행 감시가 이 갈래를 보지 않게 된다** — 복원이 등재본에서 내 한 줄을 걷으므로 감시의
  대상 집합이 17K 의 열둘로 돌아간다(그 파일은 **원천의 것**이라 사라지지 않는다 — 내 줄만 빠진다).
  타이머를 이미 깔았다면 **깔린 전수** 쪽에서 여전히 보이고, 등재본에 없는 타이머로 문면에 뜬다.
- **수정 라운드 5 의 다섯도 함께 사라진다.** ① 요건 수집 래퍼의 유지보수 표식 검사가 **잠금 앞**으로
  돌아간다 — 사전 검사와 잠금 사이에 처분이 끝나면 그 run 이 **처분 직후에 행을 다시 적는다**
  ② 요건 행 처분이 「app 이 붙는 DB == 지울 DB」를 대조하지 않고 컨테이너를 **작명 관례로 짐작하는**
  판으로 돌아간다(다른 DB 의 요건을 지우고 「0」을 보고하는 길) ③ 예산 빈이 기동 시각을 **두 번**
  읽고, 전송 관문이 선기록 뒤 허가 날짜를 **다시 보지 않는** 판으로 돌아간다(둘 다 자정 축 —
  **갈래 넷이 함께 잃는다**) ④ 요건 E2E 의 부재 단언이 **메시지만** 보는 판으로 돌아간다. 형제 둘은
  공유 자리를 잃지만 **원천의 자기 사본**이 살아 있어 넓은 축을 그대로 본다(잃는 것은 요건 갈래
  하나다) ⑤ §19.2 의 go 조건 두 축과 §19 모집단 측정의 **실패 분기**가 사라진다(측정이 조용히 0 으로
  끝나는 판).
- app 의 test 중복 한도가 **129 → 130** 으로 돌아간다(사본 셋이 되살아나므로 그 수가 맞다).
- 가드의 통과 계수가 원천의 값으로 돌아간다 — **1911 → 1745**(둘 다 라운드 4 의 마지막 산출물
  커밋에서 실측 — 앞의 것은 그 트리에서, 뒤의 것은 되돌린 트리에서 · 라운드 5 재실측). 이 slice 가 더한 단언은 그 둘의
  차이이고 **손으로 적은 수가 아니다**. 라운드마다, 그리고 **병합마다** 값이 움직인다 — 그래서
  `milestone-17.md` 는 이 수를 적지 않고 이 자리를 가리킨다(vr r2 L-r2-1).
- **운영에는 아무 변화가 없다** — 이 slice 는 `/etc`·systemd 를 만지지 않았고 조달청 실호출 0 ·
  운영 DB 쓰기·읽기 0 이었다. 층 0 이 끝났으면 거기서도 남는 것이 없다.
