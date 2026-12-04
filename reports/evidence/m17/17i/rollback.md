# M17 / 17I — rollback

되돌리는 대상은 **in_scope 경로의 변경**이다(range revert 가 아니다). 이 slice 가 운영에 거는 것은
**없다** — 수집 러너는 `bidvector.requirement-collection.mode=once` 가 없으면 배선 전체가 올라오지
않고, 그 줄은 래퍼가 일회 run 에만 준다. 평가 경로와 제안 목록은 출하 배선에서 **기록 전용**이라
요건 표가 차도 사용자 가시 출력이 오늘과 같다. 그래서 되돌림은 세 층이다.

## 층 0 — 켜져 있다면 설정 한 줄 (운영자 · 이 slice 밖)

`sudo systemctl disable --now bidvector-requirement-collection.timer` 한 줄이면 **그 뒤 아무것도
돌지 않는다**(runbook §19.7). unit 파일과 drop-in 은 남겨도 무해하다. **이미 적힌 요건은 지우지
않는다** — 판정이 기록 전용이라 그 행들이 사용자 가시 출력을 바꾸지 않는다.
**예상 복구 시간: 1 분 안**(systemd 한 줄).

## 층 1 — 등재만 되돌린다 (P-17 은 승인됐다 — 다른 사유로 되돌릴 때)

**P-17 은 2026-12-04 에 승인됐으므로 이 층은 승인 때문이 아니다** — 응답 필드가 개편으로 달라졌거나
사전 확인(§19.2)이 어긋나 등재를 물려야 할 때의 자리다. 되돌릴 것은 **필드 계약 세 행 +
`FieldConcept` 토큰 셋 + PII 축 분류 세 줄**이고, 되돌리면 요건을 **읽을 수 없는 상태**로 돌아간다
(계약 없는 키는 canonical 값으로 소비될 수 없다 — 그 구조가 이 저장소의 방어다). 나머지 산출물은
돌지 않는 경로로 남는다. 그 상태로 출하하지 않고 **층 2** 로 간다.

## 층 2 — 저장소에서 되돌린다 (이 slice 의 몫)

### 전제

- 복원 원천은 **고정 SHA** `a0b4e50054ea76418342364fd841e016f007d726` 다(= 이 slice 의 base).
  움직이는 `origin/main` 을 쓰지 않는다.
- **이 브랜치에 main 병합이 없다** — `git rev-list --merges <base>..HEAD` 가 빈 출력이다(아래 실측).
  그래서 공유 파일 복원이 다른 slice 의 줄을 떨어뜨릴 수 없다.
- 그 SHA 는 HEAD 의 **조상**이고 이 slice 의 **첫 산출물 커밋을 담지 않는다**(아래 실측).
- **머지 전**을 전제한다. 머지 뒤의 되돌림은 그 PR 의 머지 커밋 revert 다 — 같은 복원은 머지 순간
  아무것도 지우지 않으면서 exit 0 을 낸다(의미가 뒤집힌다).
- **하네스 경로(`CLAUDE.md`·`.claude/**`)는 되돌리지 않는다** — 이 slice 의 range 에 그 경로의 커밋이
  **0 건**이다(`git log --oneline <base>..HEAD -- CLAUDE.md .claude/`).

### 명령 — in_scope 경로 한정

```bash
git restore --source=a0b4e50054ea76418342364fd841e016f007d726 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/requirement \
  adapters/src/test/kotlin/bidvector/adapters/requirement \
  adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt \
  adapters/src/test/kotlin/bidvector/adapters/architecture/ScopedAllowedRoots.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsLicenseLimitDocumentSourceTest.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionCandidates.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionProperties.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionRunner.kt \
  app/src/main/kotlin/bidvector/app/evaluation/LicenseShadowLine.kt \
  app/src/main/kotlin/bidvector/app/wiring/EvaluationWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/LicenseShadowWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/RequirementCollectionWiring.kt \
  app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionRunTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/CollectionWiringSleeperTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/LicenseEnforcementWiringTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  config/quality/runbook-koneps-env-lines.txt \
  config/quality/runbook-prod-path-lines.txt \
  docs/discovery/capability-map.md \
  docs/discovery/regression-ledger.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  procurement/src/main/kotlin/bidvector/procurement/CollectionPolicy.kt \
  procurement/src/main/kotlin/bidvector/procurement/DetailFetch.kt \
  procurement/src/main/kotlin/bidvector/procurement/FieldConcept.kt \
  procurement/src/main/kotlin/bidvector/procurement/KonepsOpeningAxisFieldContracts.kt \
  procurement/src/test/kotlin/bidvector/procurement/CollectionPolicyTest.kt \
  procurement/src/test/kotlin/bidvector/procurement/DetailFetchTest.kt \
  procurement/src/test/kotlin/bidvector/procurement/PortsTest.kt \
  qualification/src/main/kotlin/bidvector/qualification/LicensePolicy.kt \
  qualification/src/test/kotlin/bidvector/qualification/LicenseComparisonKeyTest.kt \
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

**복원 목록은 기계 산출이다** — `git diff --name-status <base>..HEAD` 의 경로 집합에서 **둘만
접었다**: 신설 패키지 둘(`adapters/{main,test}/.../requirement`, 그 아래가 전부 이 slice 의 신규다)과
`reports/evidence/m17/17i`(라운드마다 파일이 는다). 그 접음을 되돌리면 위 인자 목록과 기계 산출 집합이
같다(`comm -23` 빈 출력). 라운드마다 재산출한다.

**hunk 격리는 쓰지 않는다.** 이 slice 가 만지는 공유 파일(가드·래퍼 공유 술어·runbook·등재본 넷·
capability-map·회귀 장부·milestone·정책 장부·procurement·qualification)의 `<base>..HEAD` 커밋은
**전부 이 slice 의 것**이다(`git log --oneline <base>..HEAD -- <그 파일들>` 가 그 증인이고, 위 「하네스
경로 0 건」·「merges 0」이 남의 줄이 섞일 통로를 닫는다). 그래서 통째 복원이 남의 줄을 걷지 않는다.

### 「되돌림 대상이 움직였는가」 — 실측 HEAD 이후

`실측 HEAD` 와 판정 SHA 는 **영원히 다르다**(evidence 커밋이 언제나 뒤에 온다). 봐야 하는 것은 그
사이에 **되돌림 대상이 움직였는가**다: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>`
이 빈 출력이면 유효하다. 비지 않으면 **전칭식 하나만 적는다**:

> 나온 경로는 전부 **원천(`a0b4e5005…`)에 없는 신설 파일**이다.

열거와 원천 부재 확인은 verifier 가 한다(이 문서가 그 목록을 적으면 커밋마다 낡는다). 그리고
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력인지 본다.

**복원 원천을 바꾸지 않았다** — base 와 「이 브랜치에 마지막으로 병합한 main 커밋」이 같은 SHA 이므로
셋째 단언(복원 대상 blob 이 착수 base 와 새 원천에서 같은가)을 잴 자리가 없다.

### 실측 ①~⑥ (버릴 clone)

**실측 HEAD: `2b08ae8c48bc04d66ef987ff81b235030cc52bc4`**(이 slice 의 마지막 산출물 커밋)

| 걸음 | 결과 |
|---|---|
| ⓐ base 가 HEAD 의 조상 | 참 (`merge-base --is-ancestor`) |
| ⓑ base 가 첫 산출물 커밋을 담지 않음 | 참 — 첫 산출물 커밋 `116aeb7d8` 이 base 의 조상이 **아니다** |
| ⓒ `rev-list --merges <base>..HEAD` | **빈 출력** — 이 브랜치에 main 병합이 없다 |
| ① 복원 명령 종료 코드 | **0** |
| ② `git status --porcelain` D/M 수 | **D 21 · M 25 · 전체 46** — 인자는 **40** 이고 그 가운데 셋(신설 패키지 둘 · evidence 디렉터리)이 여러 파일을 담아 porcelain 이 더 많은 줄을 낸다. D = 이 slice 의 신설 · M = 원천에 있던 공유 파일. **이 수는 손으로 적지 않는다** — 위 복원 명령 뒤의 `git status --porcelain -- <40 인자>` 가 낸다 |
| ③ `git diff <base> -- <경로들>` 줄 수 · 트리 동일성 | diff **0 줄** · `write-tree` = `c9477228a511dc9df7563d1a85410666add6b3f9` = **base tree 와 같다**(바이트 동일). 트리는 `git add -A` 뒤에 쟀으므로 등식이 **복원 경로만이 아니라 트리 전체**를 말한다 — 복원이 남긴 미추적 파일도 없다 |
| ④⑤ 되돌린 트리의 compile · test | **이 라운드에 돌리지 않았다** — ③ 의 트리 동일성이 그 자리를 갈음한다. 되돌린 트리는 base `a0b4e5005…` 의 트리와 **바이트로 같고**, 그 커밋은 main 에 병합된 것이다. 갈음의 근거는 「HEAD 초록」이 아니라 **트리 해시 등식** 하나다(같은 트리에 같은 명령은 같은 답을 낸다). base 자신의 전건 결과는 그 PR 의 CI 가 낸 것이고 이 레인이 다시 재지 않았다 |
| ⑥ 되돌린 트리의 `./tools/prod-guards-check.sh` | **exit 0** — `통과 1637 · 어긋남 0`(= base 의 계수). `nohup` 없이 돌렸다 — `nohup` 아래에서는 같은 트리가 신호 단언에서 붉고 그것은 부하가 아니라 **SIGHUP 무시 상속**이다 |

### 되돌린 뒤 무엇이 남는가

- `OPEN-6F5-EXTRACTION-FILL` 이 17F 가 적은 문면으로 돌아간다(빠진 고리 넷 + 다섯째) — capability map
  의 그 행이 사라지고, 신설 OPEN 둘도 사라진다.
- 요건 표는 **다시 영원히 빈다** — 쓰는 경로가 0 이므로 저장된 것만 읽는 게이트가 늘 `DataAbsent` 다.
- **PII 축 분할이 base 의 열거로 돌아간다**(자유텍스트 제한 목록도 여섯에서 넷으로). 개념 셋이 함께
  사라지므로 분할 등식은 복원 뒤에도 참이다 — 그 둘을 따로 되돌리면 그 게이트가 붉는다(한 묶음이다).
- **비교 키의 collapse 가 되돌아온다**(D-5). 그것이 이 되돌림의 **유일한 거동 후퇴**이고 방향은
  「없는 자격을 `Eligible`」 쪽이다 — 요건 표가 함께 비므로 **소비자가 없어 발화하지 않는다**(그 수정이
  요건보다 먼저 서야 했던 이유와 같은 논거의 뒤집음).
- 가드의 통과 계수가 base 의 값으로 돌아간다 — **1730 → 1637**(둘 다 실측. 이 slice 가 더한 단언이 **93** 이다).
- **운영에는 아무 변화가 없다** — 이 slice 는 `/etc`·systemd 를 만지지 않았고 조달청 실호출 0 ·
  운영 DB 쓰기·읽기 0 이었다. 층 0 이 끝났으면 거기서도 남는 것이 없다.
