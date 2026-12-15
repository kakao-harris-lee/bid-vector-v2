# M18 / 18E — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 **이 slice 를 뺀 그 자리의
고정 커밋** — 앞 slice(18D)가 든 **main 커밋 `63e6f73162dfbb77e112100027277717836c5d1c`** 다(움직이는
`origin/main` 이 아니다). 이 slice 는 그 앞 slice 의 head 를 두 번, 그리고 그것이 든 main 을 한 번
병합했으므로 「이 slice 가 없는 트리」는 그 커밋이다.

## 전제 — 네 가지를 명령으로 잰다

- **ⓐ 원천에 이 slice 가 없다** — 첫 산출물 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이
  exit **1**(조상 아님). 그러므로 이 복원이 머지 순간 아무것도 지우지 않는다.
- **ⓑ 목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>` 의 출력이고 손으로 고치지
  않았다. 이름 변경·삭제(`D`·`R`·`C`)는 **0** 이라 목록 꼴이 둘로 끝난다: 고친 파일 **43** · 신설 **10**.
- **ⓒ 신설은 원천에 없다** — 원천의 `ls-tree` 로 이 slice 의 evidence 디렉터리 항목이 **0** 이다. 그
  디렉터리 아래가 전부 신설이므로 되돌릴 때 통째로 지운다. **이 파일 자신도 그 안에 있다** — 그래서 이
  파일을 담은 커밋이 실측 HEAD 뒤에 오는 것은 「되돌림 대상이 움직였다」가 아니다.
- **ⓓ 셋째 단언 — 복원 대상 blob 이 앞 원천과 새 원천에서 같은가.** 원천을 앞 slice 의 head 에서 그것이
  든 main 커밋으로 옮겼으므로 둘을 견준다: 고친 파일 **43** 가운데 **같은 blob 43 · 다른 blob 0 ·
  한쪽에 없음 0**. 그래서 앞 원천에서 잰 값이 이 원천에서도 그대로 선다(두 원천의 차이는 앞 slice 의
  test 두 파일과 evidence 뿐이고 **production 은 무변동**이다 — 명령 출력으로 확인).

## 전제 — 판정은 **타임라인 한 자리**다

계약 갱신 ③ D-30(갱신 ② D-23 을 고친다). 세는 질의는 둘이지만 **판정은 ② 하나**다. 둘을 차례로
세어 ① 에 조치를 붙이는 꼴은 쓸모가 없다 — **빼는 전이 자체가 타임라인에 한 줄을 쓰므로 ① 이 0 이
아닌 적이 있었다면 ② 는 이미 0 이 아니다.** ① 은 「되돌려도 되는가」를 가르지 않고 **옛 판을 띄워야만
하는 때의 피해 크기**를 가른다.

**근거는 둘이다**(꼬리표 ⓐ·ⓑ·ⓒ 는 아래 「전제」 절의 것이고 여기서는 쓰지 않는다). **첫째**, 건의 상태를 쓰는 길이 **하나**다 — 그 열을 바꾸는 SQL 이 하나이고 그것을 쓰는
비공개 함수가 하나이며 그 함수의 호출자도 전이 쓰기 하나다(명령 출력으로 셌다: 그 상수 1 자리 ·
그 함수 호출 1 자리 · `UPDATE bid_case SET` 1 자리). **둘째**, 그 전이 쓰기에서 상태 갱신과 타임라인 삽입이
**한 트랜잭션** 안에 있다 — `inTransaction` 블록에서 상태 UPDATE 가 성공한 뒤 타임라인 INSERT 가 같은
판 번호로 서고, 어느 하나만 커밋되는 길이 없다. 그래서 상태가 그 낱말로 바뀐 적이 있으면 그 낱말의
타임라인 줄이 반드시 커밋되어 있다.

```sql
-- ① 현 상태의 잔재 — **피해 범위를 가른다**. 사용자 조작으로 0 이 될 수 있다
--    (그 건들을 입찰함으로 되살리면 된다). 되돌림의 조건이 아니다.
SELECT count(*) FROM bid_case WHERE state = 'REMOVED_FROM_BID_BOX';

-- ② 타임라인의 잔재 — **이것이 판정이다**. append-only 라 0 으로 만들 수 없다.
--    되살려도 줄이 하나 더 늘 뿐이고, ① 을 0 으로 만드는 조치가 이 수를 더 올린다.
SELECT count(*) FROM bid_case_transition
 WHERE 'REMOVED_FROM_BID_BOX' IN (from_state, to_state)
    OR command IN ('REMOVE_FROM_BID_BOX', 'RESTORE_TO_BID_BOX');
```

**판정 — ② 하나로 갈린다.**

- **② 가 0 이다**: 빼기가 한 번도 없었다는 뜻이고(그러면 ① 도 0 이다 — 위 근거) **코드만 되돌려도
  된다**. 넓어진 CHECK 만 남는 것은 무해하다.
- **② 가 0 이 아니다**: **코드만 되돌리는 길이 없다.** 그 건들의 타임라인 조회가 옛 판에서 계속
  실패하고, 그 잔재는 사용자 조작으로도 0 이 되지 않는다(추가 전용이라 되살려도 줄이 하나 더 늘
  뿐이다). 길은 그 어휘를 **아는 판**으로 되돌리는 것뿐이다.

**① 의 쓸모 — 피해의 크기다.** 그래도 옛 판을 띄워야만 하는 때에 ① 이 남아 있으면 실패가
**그 계정의 목록·읽기·다시 담기와 전 계정의 알림 훑기**까지 번지고, ① 을 0 으로 만든 뒤라면
(그 건들을 입찰함으로 되살린다 — 사용자 조작이고 운영 DB 에 손으로 쓰지 않는다) 실패가
**그 건들의 타임라인 조회**로 좁아진다. **되돌려도 된다는 말이 아니다** — 번지는 범위에 대한 사실이다.

앞 판(D-23)이 틀린 자리는 이것이다: ① 에 붙인 조치(「입찰함으로 돌아온 뒤에 되돌린다」)를 **되돌림의
조건**처럼 적었는데, 그 조치는 ② 를 없애지 못하고 오히려 줄을 하나 더 만든다.

**옛 판에서 무엇이 실패하는가 — `BidStateTag.valueOf` 호출 자리로 세었다.** 상태 꼬리표를 열거로
복원하므로 모르는 낱말에서 터지고, 조용한 기본값이 없는 것은 의도된 설계다.

| 잔재 | 실패하는 읽기 | 범위 |
| --- | --- | --- |
| ① 현 상태 | 건 목록의 기본 읽기 | **그 계정 전체**(한 행이 목록 전체를 끝낸다) |
| ① 현 상태 | 건 하나의 읽기 | 그 건 |
| ① 현 상태 | **그 공고를 다시 담기** — 담기의 충돌 되읽기가 그 행을 복원한다 | 그 건 |
| ① 현 상태 | **알림 훑기** — 후보 질의에 상태 축이 **없고** 모집단이 전 계정이다. 행 판독이 그 자리에서 터지면 한 번의 훑기가 통째로 끝난다 | **전 계정** |
| ② 타임라인 | 그 건의 타임라인 조회 | 그 건 — **계속** 실패한다 |

**안전한 읽기 넷**(그 낱말이 모집단에 닿지 않는다): 마감 판정 후보 질의(상태 배열에도 리터럴에도
그 낱말이 없다) · 담기의 삽입 반환(돌려주는 행의 상태가 리터럴 하나다) · 결과 집계(투찰 기록 조인이라
뺄 수 있는 상태가 모집단에 없다) · 되돌림 판단의 마지막 전이 한 줄(그 자리를 부르는 상태의 마지막
줄은 시스템 마감 판정이다).

**이 slice 가 든 release 에는 빼는 조작이 화면에 없다** — 새 표면을 직접 부르지 않는 한 그 어휘의
행이 생기지 않는다(약속이 아니라 **조건**이다). 잔재가 실제로 생기는 것은 화면 걸음이 든 release
부터이고, 그때 되돌릴 곳은 이 어휘를 아는 판이어야 한다. 넓어진 CHECK 만 남는 것은 **무해하다** —
옛 판은 새 값을 쓰지 않는다.

같은 문장이 `commands.md` 의 알려진 제한 · capability map 의 그 OPEN 행 · 운영 반입의 되돌림 절에
**같은 뜻으로** 선다(그 절은 산문이다 — 실행 줄을 더하지 않는다).

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

**되돌릴 운영 변경이 없다.** 이 slice 는 운영 DB 에 닿지 않았고 마이그레이션은 어휘 CHECK 넷을 다시
선언할 뿐이다. 운영에 반입된 적이 없으므로 운영 자리에서 되돌릴 것은 없다.

## 복원 — 고친 파일 43

```bash
git restore --source=63e6f73162dfbb77e112100027277717836c5d1c --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/bidding/BidCaseRow.kt \
  adapters/src/main/kotlin/bidvector/adapters/bidding/BiddingSql.kt \
  adapters/src/main/kotlin/bidvector/adapters/bidding/JdbcBidCaseStore.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/BidCaseConcurrencyTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/BidCaseDbFixture.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/BidCaseOwnershipTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/BidCaseRowTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/MigrationLockTimeoutTest.kt \
  app/src/test/kotlin/bidvector/app/http/BidCaseEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/http/InMemoryBidCaseStore.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiRequestBodyContractTest.kt \
  bidding/src/main/kotlin/bidvector/bidding/ActiveBidCapacity.kt \
  bidding/src/main/kotlin/bidvector/bidding/BidCommand.kt \
  bidding/src/main/kotlin/bidvector/bidding/BidState.kt \
  bidding/src/main/kotlin/bidvector/bidding/BidTransitions.kt \
  bidding/src/main/kotlin/bidvector/bidding/NextCheckpoint.kt \
  bidding/src/test/kotlin/bidvector/bidding/ActiveBidCapacityTest.kt \
  bidding/src/test/kotlin/bidvector/bidding/BidFixtures.kt \
  bidding/src/test/kotlin/bidvector/bidding/BidTransitionTableTest.kt \
  bidding/src/test/kotlin/bidvector/bidding/NextCheckpointTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/discovery/ux-journey-research.md \
  docs/runbook/m7-7f-production.md \
  openapi/bidvector-operator-api.yaml \
  web/e2e/journey/shared.ts \
  web/src/api/generated/operator-api.ts \
  web/src/display/bidBoxDisplay.ts \
  web/src/display/caseDisplay.test.ts \
  web/src/display/caseDisplay.ts \
  web/src/display/resultDisplay.ts \
  web/src/screens/screenVocabulary.test.tsx \
  workflow/src/main/kotlin/bidvector/workflow/bidding/BidCaseNotifications.kt \
  workflow/src/main/kotlin/bidvector/workflow/bidding/BidCaseWorkflow.kt \
  workflow/src/main/kotlin/bidvector/workflow/bidding/BiddingPorts.kt \
  workflow/src/main/kotlin/bidvector/workflow/bidding/DeadlineSettlement.kt \
  workflow/src/main/kotlin/bidvector/workflow/bidding/NotificationSweep.kt \
  workflow/src/main/kotlin/bidvector/workflow/result/MyBidResultTally.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/BidCaseNotificationTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/BidCaseWorkflowTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/FakeBidCaseStore.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/NotificationSweepTest.kt
```

## 삭제 — 신설 10

`git restore` 는 원천에 없는 파일을 지우지 않는다. 아래 목록은 `--name-status` 산출이라 **아직 추적되지
않은 파일을 보지 못한다** — 그래서 evidence 는 전칭식으로 받는다(그 디렉터리 전체가 신설이다).

```bash
git rm -rf --quiet -- \
  adapters/src/main/resources/db/migration/V35__bid_case_removal.sql \
  adapters/src/test/kotlin/bidvector/adapters/bidding/BarrierBidCaseStore.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/BidCaseRemovalPersistenceTest.kt \
  app/src/main/kotlin/bidvector/app/http/BidCaseRemovalController.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/BidCaseRemovalTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/BidCaseWorkflowFixture.kt \
  reports/evidence/m18/18e
```

evidence 파일 **4** 은 그 디렉터리 아래에 있어 마지막 인자 하나로 함께 지워진다 — 신설 10 가 인자
**7** 로 선다. **삭제 범위는 이 slice 의 evidence 디렉터리 하나다** — 원천에는 형제 evidence
**일곱**(`18a` · `18b` · `18c` · `18d` · `18r1` · `18r2` · `18r3`)이 있고 되돌린 뒤에도 그 일곱이 그대로
선다(실측: 복원 뒤 목록이 그 일곱이다).

목록은 **원천이 움직일 때마다 다시 산출한다** — 앞 slice 의 head 를 병합할 때마다 「이 slice 가 없는
트리」가 바뀌므로 앞 라운드의 목록을 옮기지 않는다.

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 기계 산출 목록을 그대로 넘겼다.
Gradle 은 ④·⑤ 의 갈음 때문에 쓰지 않았고, 마지막 한 줄만 실 DB 로 쟀다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 되돌림이 바꾼 것(index vs 실측 HEAD) | **M 43 · D 10** — 복원 목록과 삭제 목록 그대로다(기계 산출도 `M 43 · A 10`) |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 스테이징 diff **0 줄** · 남은 미추적 **0** |
| ④·⑤ 컴파일·test | **트리 동일성으로 갈음한다**(아래 ⑥) — 복원된 트리가 원천 커밋의 트리와 **같은 객체**라 그 자리에서 돌리는 컴파일·test 는 이 복원이 아니라 원천을 재는 것이다 |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` — 둘 다 `e12c201408f0eae4e0b0458c678b9a8ec6986dbd` |
| ⑥ 게이트 | 같은 사유로 갈음한다. 갈음의 근거는 「HEAD 가 초록이다」가 아니라 **트리가 같은 객체다** 이다 |
| **V35 가 적용된 DB 위의 되돌린 코드** | 되돌린 트리(= 원천의 코드)에 이 slice 의 마이그레이션만 얹어 실 DB test 를 돌렸다 — `BUILD SUCCESSFUL` · 그 클래스 **10 test · 실패 0**. 그 실측은 **한 커밋 앞**(병합 커밋)에서 돌렸고 그 뒤 이 실측 HEAD 까지 `*/src/*` 의 차이가 **빈 출력**이라 그대로 선다(장부 커밋은 문서만 만졌다). 「넓어진 CHECK 만 남는 것은 무해하다」가 실측으로 선다(그 클래스가 11 이 아니라 10 인 것은 이 slice 의 판 번호 단언이 복원으로 사라졌기 때문이다) |

**표지 계수 — 「내 표지 0 · 남의 표지 보존」** (종료 코드가 아니라 이 계수로 완료를 본다)

어휘 계수는 **`git grep`** 으로 센다 — 이 호스트의 셸 `grep` 은 래퍼라 추적 파일에서 0 을 낼 수 있고,
`git grep` 은 그 PATH 와 무관하며 **원천 커밋의 트리**도 같은 술어로 센다. 축마다 **복원 뒤 수와 원천의
수를 함께** 재고 같은지를 본다(파일 수).

- **내 표지 18 축이 전부 `복원 뒤 0 · 원천 0`** — 상태·명령 어휘 여섯 · 입찰함 밖 집합 · 새 controller ·
  새 test 둘과 fixture · 장벽 장식자 · 되살리는 함수 · 자식 행 유도 · 새 operation · 이 slice 의 OPEN 접두 ·
  응답 칸 전수 단언의 이름 · 이 slice 가 마지막에 세운 OPEN 의 id · V35 파일 · 이 slice 의 evidence 디렉터리.
- **되돌린 파일이 원천과 바이트까지 같다** — 이 slice 가 행을 **더한** 공유 문서 셋(capability map ·
  운영 반입 runbook · 계약 문서)에서 복원 뒤 index 의 blob 해시가 **원천의 blob 해시와 같다**. 그래서
  되돌림이 이 slice 의 행만 정확히 걷고 남의 행은 건드리지 않는다 — 계수보다 센 단언이다.
- **남의 표지는 수까지 보존된다** — 앞 slice 의 새 test 4 · 그 slice 의 OPEN 행 6 · 그 앞 slice 의
  OPEN 행 4 · 여는 명령 어휘 23 · 건너뜀 어휘 49 · 건 use case 34 · 앞 slice 의 마이그레이션 1.

원천 어휘가 **비어 있지 않다**는 것이 이 대조가 공허하지 않다는 증거다 — 내 표지만 사라지고 남의 표지는
수까지 그대로다.

**실측 HEAD**: `aa5953db3f20c7a676a2931abdf90615ab0d700b` — 이 파일을 담은 커밋 **직전**의 HEAD 이고 그 40자는 실측 로그의 첫 줄이 낸
것이다(손으로 적지 않았다). 실측 HEAD 와 판정 SHA 가 다른 것은 정상이다(이 파일을 담은 커밋이 언제나
뒤에 온다) — 봐야 하는 것은 **그 사이에 되돌림 대상이 움직였는가**이고, 그 사이에 움직이는 경로는 전부
원천에 없는 신설 파일이다(위 ⓒ 가 그 전제를 든다). 같은 구간에 **병합 커밋이 없다**는 것도 함께 본다.
