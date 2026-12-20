# M19 / 19d — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `998cef4751f7473a5453d740fb0bc64f3ad9b002` 다(#284 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `7b11cd335aa31d4e3f36b630e8d308d555debc61`** — 마지막 산출물 커밋 **뒤에 온 main 병합 커밋**이다(실측 자리는 그 병합 커밋이다). 그 뒤의 커밋은 `reports/evidence/m19/19d/` 아래뿐이고 그
디렉터리는 **원천에 없는 신설**이다(원천의 `ls-tree -- reports/evidence/m19/19d/` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `2a6c7502e` → 위 원천)** — 고친 파일 20 의 blob 이 두 커밋에서 같은가:
  `git diff --name-only <착수 base> <원천> -- <고친 파일들>` 이 **빈 출력**이다(그 사이 main 이 움직인 것은 다른 slice 의
  채점 코드이고 이 목록 밖이다).
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **20** · 신설 **12**
  (그 가운데 넷이 이 evidence 다) · 삭제·이름 변경 **0**.
- **머지 뒤에 되돌리는 길은 PR revert** 다. 운영에 반입된 뒤의 되돌림은 아래 「스키마를 넘는 되돌림」이 든다.

## 복원 — 고친 파일 20

```bash
git restore --source=998cef4751f7473a5453d740fb0bc64f3ad9b002 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/notificationinbox/JdbcNotificationSweepCandidates.kt \
  adapters/src/main/kotlin/bidvector/adapters/notificationinbox/NotificationSweepSql.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/NotificationSweepCandidatesTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/notificationinbox/NotificationInboxTestSupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/MigrationLockTimeoutTest.kt \
  app/src/test/kotlin/bidvector/app/notificationinbox/NotificationSweepRunnerTest.kt \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/discovery/m7-screen-data-requirements.md \
  docs/runbook/m7-7f-production.md \
  milestone-19.md \
  openapi/bidvector-operator-api.yaml \
  web/src/api/generated/operator-api.ts \
  web/src/display/notificationDisplay.test.ts \
  web/src/display/notificationDisplay.ts \
  web/src/screens/InboxScreen.test.tsx \
  workflow/src/main/kotlin/bidvector/workflow/bidding/NotificationSweep.kt \
  workflow/src/main/kotlin/bidvector/workflow/notificationinbox/NotificationInbox.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/NotificationSweepTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/notificationinbox/NotificationFactTest.kt
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  adapters/src/main/resources/db/migration/V37__notification_inbox_notice_cancelled.sql \
  adapters/src/test/kotlin/bidvector/adapters/bidding/NoticeCancelSweepCandidatesTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/SweepCandidatesFixture.kt \
  adapters/src/test/kotlin/bidvector/adapters/notificationinbox/NotificationSweepSqlPolicyTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NotificationKindMigrationTest.kt \
  tools/census/notification-kind-rollback.sql \
  workflow/src/test/kotlin/bidvector/workflow/bidding/NoticeChangeSweepTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/NotificationSweepFixture.kt \
  reports/evidence/m19/19d
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **20** 복원 · 신설 **12** 삭제 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`007d40b62a1d77397c61efbd15dc2e2623b815fb`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/19d/` 아래의 — 원천에 없는 — 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.

## 스키마를 넘는 되돌림 — V37 이 적용된 DB

위 복원은 **코드와 마이그레이션 파일**을 되돌린다. V37 이 이미 적용된 DB 는 그대로 남는다 — 그 세계의 사실은 넷이다.

0. **그 상태로 가는 승인된 길은 가드가 막는다.** 운영에 반입된 뒤 앞 release 의 이미지로 되돌리려 하면 되돌림 스크립트와
   반입 스크립트가 둘 다 「떠 있는 release 가 가려는 release 에 없는 마이그레이션을 실었다」로 **exit 3** 에 선다(runbook 의
   「DB 를 넘는 경우 — 멈춘다」). 선택은 둘이고 운영자 결정이다 — 고친 release 로 앞으로 가거나 반입 직전 백업을 복원한다.
   아래 1 · 2 는 그 가드 너머 — 앞 판의 코드가 V37 위에 선 세계 — 의 사실이다.
1. **넓어진 CHECK 만 남는 것은 무해하다.** V37 이 바꾸는 것은 알림 표의 종류 어휘 CHECK 하나다(열 · 인덱스 · 키 · 권한
   변경 0). 그 종류의 행이 **한 줄도 없으면** 앞 판은 그 표를 지금과 똑같이 읽고 쓴다.
2. **그 종류의 행이 한 줄이라도 있으면, 그 종류를 모르는 판에서는 그 행이 결과에 드는 알림함 목록 요청이 실패한다** — 목록
   질의가 종류의 글자를 열거로 되살리다 예외로 선다. 안읽음 배지 · 읽음 처리 · 그 행이 결과에 들지 않는 쪽은 서고, 훑기 ·
   relay · 보존 · 계정 파기는 알림 표의 종류를 읽지 않아 멈추지 않는다. **판정은 그 수 하나다** —
   `tools/census/notification-kind-rollback.sql`(읽기 전용 조사 통로 · 수 한 줄). 0 이 아니면 그 종류를 아는 판으로만
   가거나, 그 행을 지운다(소유자 연결의 걸음이고 운영자 결정이다 — 지운 항목은 돌아오지 않는다). 지우는 걸음에는 차례가
   있다 — 그 종류를 아는 판의 훑기는 지운 행을 다시 적으므로 **훑기 타이머를 먼저 멈추고 전환 직전에 다시 센다**(runbook 의
   그 소절이 걸음을 든다). 그 종류를 모르는 판의 훑기는 다시 적지 않는다.
3. **스키마까지 되돌리는 것은 별 slice 다** — 파일을 지워 되돌리지 않는다. 새 마이그레이션이 종류 어휘를 여덟으로 다시
   세우고, 그 앞에 그 종류의 행이 0 이어야 한다(남아 있으면 그 마이그레이션이 선다).

1 · 2 의 실측은 PR 의 검증 판정 코멘트가 든다(앞 판의 코드로 그 종류의 행을 읽어 본 탐침). 세는 질의는 운영에 돌리지 않았다(운영 읽기는
운영자 승인 사항이다). 그 문장이 읽는 표 · 열 · 글자는 마이그레이션 test 가 같은 글자의 행을 그 표에 적어 확인한다.
