# M6/6B-3 보존 runbook — 기한 파기 · 원문 PII 마스킹 (2026-10-14 · 보존 1년 개정 2026-11-05)

운영자 결정 2026-09-26 ②(「보존 기간 90일 — 공고·평가 이력·audit」)와 6B-3 운영자 결정 A-1~A-4 를
실행하는 절차다. 설정·종료 코드의 일반 관례는 `m6-6e-operations.md` §1·§3 이 정본이고, 이 문서는
보존 축만 더한다.

**보존 기간은 2026-11-05 부터 1년이다**(사용자 결정 — 90일을 대체한다). 값의 정본은 코드의
`RETENTION_POLICY` **날짜 개정 표**이고 90일 항목은 지우지 않고 남겨 둔다 — 개정일 앞쪽 기준일로
해소하면 그 시대의 값이 선다(소급 금지).

**개정일은 KST 달력일로 판정한다**(D-8). 파기 러너는 주입된 시계의 **Asia/Seoul 날짜**로 정책을
해소하므로 아래 §2.1 의 04:10 KST cron 은 개정일 당일부터 1년으로 돈다. 승격(개찰 canonical)은 축이
다르다 — 그 창은 시계가 아니라 **운영자가 주는 `bidvector.opening-promote.reference-date`** 로 해소되므로,
개정일 앞쪽 날짜를 주면 그 run 의 보존 창은 90일로 선다(알려진 제한 22). 아래에서 숫자를 적는 자리는 **세어 보는 질의**(§2.2)뿐이고,
정책이 다시 개정되면 그 자리도 함께 바꾼다. 기간을 늘리는 개정은 **이미 지워진 행을 되살리지
않는다** — 그래서 §2.4 로 「이 절차가 운영에서 돈 적이 있는가」를 먼저 본다.

**실행은 별도 승인이다.** 이 문서는 절차를 적을 뿐이고, 운영 DB 에 파기를 돌리는 것은
`milestone-6.md` 「완료 후 별도 승인 사항」에 걸린다. 6B-3 은 Testcontainers 위에서만 실행했다.

## 1. 무엇이 사라지고 무엇이 남는가

기준 시각은 **적재 시각 축 하나**다(A-2) — 표마다 DB 가 적재 때 찍는 열이고, cutoff 는
`시계 - 보존기간` 한 값이다(한 run 안에서 표마다 다르지 않다).

| 처분 | 표 | 기준 시각 열 | 조건 |
|---|---|---|---|
| **파기** | `notice` · `opening_result` · `opening_reserve_price` · `qualification_text` · `notice_requirement` | `created_at` | 시각만 |
| **파기** | `rejected_write` | `recorded_at` | 시각만 |
| **파기** | `api_request_audit` | `occurred_at` | 시각만 |
| **파기** | `edit_session` | `created_at` | 시각만(버려진 비종단 행을 포함한다 — A-4) |
| **파기** | `outbox` | `inserted_at` | **`DELIVERED` 만**(발송된 행 하나 — `FAILED`·`ISOLATED` 는 미발송이라 제외) |
| **부모와 함께** | `notice_requirement_row` | `created_at` | 헤더가 지워질 때 FK `ON DELETE CASCADE` 로. **단 기한 안쪽 행이 있으면 헤더를 남긴다** |
| **마스킹만** | `raw_observation` | `inserted_at` | `pii_masked_at IS NULL` 인 행 |
| **제외** | `notice_audit` · `inbox` · `collection_run` · `operator_strategy` · `operator_profile` · `operator_strategy_revision` · `provenance_authority` · `account` · `flyway_schema_history` | — | 분류 레지스트리가 사유를 함께 싣는다 |
| **제외** | `bid_case` · `bid_case_transition` · `bid_draft` · `bid_record` | — | **운영자의 입찰 이력**(M7/7B, `OPERATOR_BID_HISTORY`). 아래 1.4 |

분류는 코드 한 자리(`RETENTION_TABLE_RULES`)에 있고 **스키마의 표 집합과 등식**이다. 새 마이그레이션이
표를 더하면 그 등식이 깨지고, 러너는 **아무것도 지우지 않고** 종료 코드 4 로 멈춘다(§3).

### 1.4 입찰 건 넷은 시간으로 지우지 않는다 (M7/7B)

`bid_case` · `bid_case_transition` · `bid_draft` · `bid_record` 는 **파기 대상이 아니다.**
「기한이 지난 행 삭제」가 여기 걸리면 운영자의 **정산·증빙 근거**가 사라진다 — 그 데이터의 수명은
시간이 아니라 **R-5(제출확인서 참조 보관 3년)와 운영자의 결정**이 정하고, 그 날짜는
`bid_record.evidence_retain_until` 이 행마다 들고 있다.

**이 slice 는 그 3년을 집행하지 않는다.** PDF 저장소와 파기 실행 경로가 범위 밖이라, 오늘
그 열은 「이 **참조**를 언제까지 보관하는가」를 적어 둘 뿐이다. 집행 경로는 저장소 slice 가
연다 — 그때 이 분류를 `Purge` 로 바꿀지는 **그 slice 의 결정**이지 기본값이 아니다.

**`bid_case` 가 `notice` 를 FK 로 참조하지 않는 것은 이 절과 직접 관련이 있다.** `notice` 는
`파기`(시각만)인데, 건이 공고를 FK 로 가리키면 기한이 지난 공고를 지울 때 ⓐ RESTRICT 로
**파기 run 자체가 멈추거나**(종료 코드가 나고 아무것도 안 지워진다) ⓑ CASCADE 로 **운영자의
투찰 기록이 공고와 함께 사라진다.** 그래서 공고 키와 초안의 공고 스냅샷(마감·하한율·기초금액·
판 번호)은 **사본**이다 — 공고가 파기된 뒤에도 건과 기록은 남고, 그때 필요한 값은 스냅샷이
이미 들고 있다. 사유는 `V21__bid_case.sql` 머리말에도 같은 문면으로 있다.

### 1.1 공고 파기가 원문까지 지우지는 않는다

`raw_observation` 은 파기 대상이 아니다(A-3) — 6G 백테스트 표본을 남기기 위해서다. 그 표에서
사라지는 것은 **담당자 키**(`payload` 안의 이름·전화·전자우편)와 **업체 식별을 나르는 등재 개념
전부**(운영자 결정 2026-10-14)다. 그 개념은 셋이다 — 투찰업체명 · 최종낙찰업체명 · **개찰결과 목록의
합성 문자열**(수집 시점 마스킹이 사업자등록번호·대표자명을 버리고 상호·투찰금액·투찰율을 남기므로
상호가 그 안에 산다). 셋째는 앞 판에서 빠져 있었고, 그 누락은 **사후에 고칠 수 없다**(마스킹된 행은
표지가 찍혀 둘째 마스킹이 거부된다) — 그래서 지금은 「어느 등재 개념이 업체 식별을 나르는가」가
**한 자리에 선언되고 `FieldConcept` 전수와 분할 등식**이다. 새 개념은 분류 없이 빌드를 지나지 못한다.

업체 식별 키는 담당자 키와 달리 필드 계약에 등재되어 투영 열에도 실리므로 마스킹이 **두 열**
(`payload`·`payload_fields`)을 함께 줄인다. **남길 키의 출처는 계약 레지스트리**다(그 행의 투영 열이
아니다) — 전 개정의 rawName 합집합에서 업체 식별을 뺀 집합이고, 그래서 ⓐ 적재자가 투영에 담당자 키를
실어도 그 키는 남지 않고 ⓑ 계약이 개정돼 옛 키가 사라져도 묵은 행의 옛 키가 지울 집합에 그대로 남는다.
6G 백테스트·스냅숏 추출·수집 축 조회가 읽는 키 집합에 업체 식별 개념이 없음을 기계 수집으로
확인했다(evidence).

마스킹은 **한 방향**이다: 표지(`pii_masked_at`)가 NULL 에서 값으로 한 번만 가고, 되돌리는 UPDATE 는
DB 트리거가 거부한다. 마스킹을 정하는 **세 입력 전부가 적재자 손을 벗어나 있다**: 표지는 적재가 미리
찍을 수 없고(INSERT 관문), 남길 키는 계약에서 오고, **적재 시각은 DB 시계가 소유한다**(비소유자 적재의
`inserted_at` 은 트리거가 `now()` 로 바꿔 쓴다 — 미래 시각으로 마스킹 후보에서 영구히 빠지는 길을
닫는다. 출하 수집 경로는 그 열을 쓰지 않으므로 비용이 0 이다).

판독 깊이 상한은 **수집 상한과 같다**. 수집이 받아들인 원문을 마스킹이 「형태가 다르다」로 버리는
일이 없게 두 값의 관계를 test 가 잠근다(상한을 넘는 원문만 fail-closed 다 — §3.1).

`notice_audit` 도 파기하지 않고 마스킹도 하지 않는다. 사유를 사실대로 적는다: 그 표의
`previous_row` 는 `notice` 행의 **전체 스냅숏**이고 `notice` 로 가는 FK 가 없다 — 그래서 `notice` 행이
파기돼도 그 스냅숏(금액 축·분류·마감)은 **보존 창 밖에도 남고 그 표는 무한히 자란다**(알려진 제한 8).
담당자 PII 는 그 스냅숏에 없다(`notice` 에 담당자 열이 없다 — 그 사실을 「`notice` 열 집합 ↔ 보존
분류가 아는 열 집합」 등식이 잠근다. 새 열은 분류를 거치지 않고는 빌드를 지나지 못한다). 그래서 그
표의 append-only 트리거는 **손대지 않았다** — 구멍은 `raw_observation` 하나다.

### 1.2 되돌릴 수 없는 것

파기된 행과 마스킹된 값은 **백업 복원으로만** 돌아온다(`m6-6b2-backup-restore.md`). V18·V19 자체의
되돌림은 forward-fix 다 — 순서대로 ⓐ 새 V 로 트리거를 V3 의 `reject_mutation` 으로 재지정
(먼저 해야 한다: 역순이면 함수 본문의 `OLD.pii_masked_at` 이 깨진다. DELETE 거부는 첫 분기라
살아남아 fail-closed 다). **그 한 줄이 함께 잃는 것 둘**(mig L-3): 적재의 **표지 관문**과
**`inserted_at` 소유**(비소유자 적재의 DB 시계 강제) — §1.1 이 「세 입력」으로 선언한 것 가운데
둘이 그 재지정에 달려 있다 ⓑ `DROP FUNCTION reject_mutation_except_masking()`(빠뜨리면 고아 함수가
남고 트리거→함수 등재는 초록이다 — 되돌림이 반쯤 된 상태가 장부에 안 보인다) ⓒ V19 의 인덱스
열 개와 CHECK 제약 `raw_observation_payload_fields_object` DROP ⓓ `pii_masked_at` DROP.

**ⓓ 는 「이 행은 마스킹했다」를 영구히 지운다.** `payload`·`payload_fields` 는 이미 줄어든 채 남고
표지가 없으니 원문 행과 **구별되지 않는다** — 되돌린 뒤 V18 을 다시 적용하면 모든 행이 다시 후보가
되고, fail-closed 표식(`{"pii_masked":"fail_closed"}`)은 평평한 객체라 다시 판독되어 남김 집합이 비고
`payload` 가 `{}` 가 된다(「판독할 수 없었다」는 사실이 사라진다). 그래서 되돌림 전에 **백업 복원
여부를 먼저 결정한다**.

### 1.3 V18·V19 적용 창 — 무엇이 얼마나 막히는가

마이그레이션은 **기동의 부수효과**로 돈다(`DataSource` 빈 생성). 그래서 적용 창은 곧 기동 창이고,
적용 전에 그 창의 모양을 알고 있어야 한다. 아래 숫자는 **110만 행(`raw_observation` 36만 · 292MB)**
에서 독립 레인이 실측한 값이다.

| 파일 | 쥐는 잠금 | 막히는 것 | 창의 길이 |
|---|---|---|---|
| **V18** | `ACCESS EXCLUSIVE`(`raw_observation`) | 그 표의 읽기·쓰기 | 작업 자체는 **밀리초**(열 추가 nullable·DEFAULT 없음 → rewrite 없음 · CHECK `NOT VALID` → 스캔 없음 · 함수·트리거 교체). 그러나 **창 = 잠금 획득 대기 + 작업**이다: 그 표에 열린 트랜잭션이 하나라도 있으면 `ALTER TABLE` 이 큐에서 기다리고 **그 뒤의 평범한 읽기까지 전부 큐에 선다**. 그래서 첫 문장이 `SET LOCAL lock_timeout` 이다 — 대기가 길면 **실패**하고(기동 실패 → 재시도) 무한히 서지 않는다 |
| **V19** | 표별 `SHARE`(인덱스 빌드) + `raw_observation` 에 `SHARE UPDATE EXCLUSIVE`(검증) | **쓰기만**(읽기는 지난다) | **열 표 전부가 V19 전 구간 동안** 막힌다 — 한 트랜잭션이라 잠금이 COMMIT 까지 유지된다(실측: 모든 빌드가 끝나고 트랜잭션만 열려 있는 동안에도 `INSERT INTO notice` 가 `lock_timeout` 을 소진했다). 제일 작은 표도 `raw_observation` 빌드가 끝날 때까지 쓰기가 막히므로 수집·relay·편집 세션이 전부 그 창에 든다. 순수 작업은 3M 행에서 1.7s. **반대 방향도 성립한다** — 첫 문장이 `SET LOCAL lock_timeout` 이므로 적용 시점에 진행 중인 쓰기가 있으면 **기동이 55P03 으로 실패**한다(무한 정지가 아니다 — 처분은 §4.6). 열 표 아무 곳의 **평범한 INSERT 하나로 충분**하다 |

인덱스를 V18 에서 떼어낸 이유가 이 표다: 한 트랜잭션에 두면 V18 의 `ACCESS EXCLUSIVE` 가 빌드 내내
유지되어 **읽기까지** 막힌다.

**한 트랜잭션의 다른 면**: 마지막 문장에서 실패하면 **인덱스 열 개가 전부 사라진다**(실측) — 재시도는
전체 빌드 비용을 다시 낸다. 반쯤 적용된 상태나 invalid 인덱스가 남지 않는 것이 이득이고, 그 대가가
이것이다.

**실패 뒤에 남는 상태가 둘에서 다르다**(mig I-1). V18 이 잠금 대기로 실패하면 스키마는 **적용 전 그대로**다
— 마스킹 표지 열도, 형태 CHECK 도, 교체된 트리거도 없다. 보존 러너는 그 상태에서 애초에 돌 수 없다
(마스킹 UPDATE 가 없는 열을 짚는다). V19 가 실패하면 **V18 은 이미 적용된 상태**다 — 열과 트리거는 서
있고 cutoff 인덱스 열 개와 형태 CHECK 의 검증만 없다. 그 상태의 러너는 **동작은 한다**: 파기·마스킹
후보 조회가 인덱스 없이 전수 스캔이 되어 느리고, 투영 열 형태는 아직 검증되지 않았다(기존 행에 객체가
아닌 값이 있어도 그 사실을 아직 모른다). 어느 쪽도 `flyway repair` 가 필요 없다 — 두 파일 모두 한
트랜잭션이라 실패하면 스키마 이력 기록까지 함께 롤백되고, **재시도가 그대로 선다**(실측: 잠금을 놓은
뒤 같은 마이그레이션 재실행이 성공).

**적용 전 점검 셋.** 소유자 연결로 돈다.

```sql
-- ⓐ 창의 길이를 가늠한다(표 크기).
SELECT relname, pg_size_pretty(pg_total_relation_size(oid)) AS size, reltuples::bigint AS approx_rows
  FROM pg_class
 WHERE relname IN ('raw_observation','notice','opening_result','opening_reserve_price','qualification_text',
                   'notice_requirement','notice_requirement_row','rejected_write','edit_session','outbox')
 ORDER BY pg_total_relation_size(oid) DESC;

-- ⓑ **V19 를 데이터 때문에 실패시키는 조건** — 0 이 아니면 적용하지 않는다(그 행을 먼저 조사한다).
--    0 이 아닌 채 적용하면 실패하는 것은 보존이 아니라 **앱 기동**이다. 데이터가 아닌 쪽의 실패
--    조건은 ⓒ 의 진행 중인 쓰기다(55P03) — 둘은 처분이 다르다: 이쪽은 재시도가 소용없고(그 행을
--    고쳐야 한다) 저쪽은 재시도가 전부다.
SELECT count(*) FROM raw_observation WHERE jsonb_typeof(payload_fields) <> 'object';

-- ⓒ 지금 열려 있는 트랜잭션 — **둘 다** 이것 때문에 실패한다. 목록이 비어 있어야 적용한다.
SELECT pid, state, now() - xact_start AS age, left(query, 60) AS q
  FROM pg_stat_activity WHERE xact_start IS NOT NULL ORDER BY xact_start;
```

**ⓒ 는 「긴 트랜잭션 사냥」이 아니다.** V18 은 `ACCESS EXCLUSIVE` 를 요구하므로 그 표의 **읽기 하나**로도
대기가 생기지만, V19 는 `SHARE` 를 요구하므로 열 표 어디서든 **진행 중인 평범한 INSERT 하나**로 충분하다
(실측: `ROW EXCLUSIVE` 홀더 아래에서 V19 가 55P03 으로 실패한다). 수집은 초 단위로 적재하므로 운영
중에는 그 조건이 **거의 항상 참**이다. 그래서 처방은 오래 열린 세션을 찾아 끊는 것이 아니라 **쓰기를
멈춘 창에서 적용**하는 것이다 — 수집 cron 과 relay·편집 트래픽을 멈추고, ⓒ 가 비는 것을 확인한 뒤
기동한다. 읽기는 V19 에서 막히지 않으므로 조회 API 는 그 창에도 살아 있다(V18 은 밀리초다).

**`CONCURRENTLY` 를 쓰지 않는다 — 실측 때문이다.** `CREATE INDEX CONCURRENTLY` + 형제 `.sql.conf`
(`executeInTransaction=false`)는 Flyway 아래에서 **끝나지 않았다**(Testcontainers 실측: `idle in
transaction` 인 Flyway 메타데이터 연결과 `Lock/virtualxid` 로 막힌 마이그레이션이 14분간 그대로).

메커니즘은 「동시 트랜잭션 전부를 기다린다」가 아니다 — **스냅숏을 쥔 트랜잭션**을 기다린다(독립 레인
실측: advisory 잠금만 쥔 `idle in transaction` 은 `CONCURRENTLY` 를 막지 않았고, `REPEATABLE READ` 로
스냅숏을 쥔 트랜잭션은 막았다). 즉 그 정지는 Flyway 의 메타데이터 연결이 **스냅숏을 쥐고** 있었다는
뜻이다. `flyway.postgresql.transactional.lock=false` 로 풀리지만 **Flyway 를 부르는 자리 넷이 전부**
그것을 알아야 하고, 하나라도 잊으면 거기서 실패가 아니라 **정지**한다. 실패한 `CONCURRENTLY` 는
INVALID 인덱스를 남기므로(실측) 재시도에 정리가 따라붙는다. 창을 줄이려고 더 나쁜 실패 모양을 사지
않았다.

**CHECK 검증 실패**(`raw_observation_payload_fields_object`)는 재시도의 문제가 아니다 — 적용 **전에
이미** 객체가 아닌 `payload_fields` 행이 있었다는 뜻이고(위 ⓑ 가 그것을 미리 센다), 그 행을 조사하는
것이 답이다(쓰기 경로는 늘 평평한 객체를 쓴다). 멈추고 보고한다(§4).

## 2. 실행

러너는 기본 꺼짐이고 `bidvector.retention.mode=once` 하나로 켜진다. 다른 일회 러너와 같은
프로세스에 켜면 **기동하지 않는다**(`OneShotRunnerGuard`).

**자격 값은 환경변수로만 준다** — 명령행 인자로 적으면 `/proc/<pid>/cmdline` 에 들어가 같은 호스트의
아무 사용자나 `ps` 로 읽는다. 그 값은 **DB 소유자** 자격이고(트리거를 DROP 할 수 있는 주체다) 이
절차가 그 사용을 매일 도는 cron 으로 만든다. 규약은 `m6-6e-operations.md` §1.4 가 정본이다.
`jdbc-url`·`username` 은 자격 값이 아니므로 인자로 두어도 된다.

**값을 셸 줄에 놓지도 않는다**(cr L-6) — 같은 줄에 `VAR=<값> java …` 로 쓰면 argv 는 깨끗해도 셸
이력과 cron 래퍼 파일에 그대로 남는다(argv 를 거부한 사유의 절반이 그것이다). 래퍼가 자격을 **읽어
export** 한다:

```sh
# /opt/bidvector/run-retention.sh — 값은 이 파일에도 적지 않는다(읽어 온다).
set -eu
# 자격이 **아닌** 두 값도 환경에서 읽는다 — `set -u` 아래에서 없는 변수를 참조하면 래퍼가 그
# 줄에서 죽고 cron 로그에는 `unbound variable` 만 남는다(cr low).
. /etc/bidvector/retention.env   # BIDVECTOR_JDBC_URL · BIDVECTOR_DB_OWNER · BIDVECTOR_RELEASE_SHA (자격 값이 아니다)
BIDVECTOR_PERSISTENCE_CREDENTIAL="$(cat /etc/bidvector/owner.credential)"   # 0400, 운영자 소유
export BIDVECTOR_PERSISTENCE_CREDENTIAL
SPRING_MAIN_WEB_APPLICATION_TYPE=none exec java -jar /opt/bidvector/app.jar \
  --bidvector.retention.mode=once \
  --bidvector.persistence.jdbc-url="$BIDVECTOR_JDBC_URL" \
  --bidvector.persistence.username="$BIDVECTOR_DB_OWNER" \
  --bidvector.release.sha="$BIDVECTOR_RELEASE_SHA"
```

`bidvector.release.sha` 는 **기본값이 없다**(M9/OPS-10) — 주지 않으면 래퍼가 바인딩 실패로 죽고
cron 로그에만 남아 **파기·마스킹이 조용히 멈춘다**. 그래서 `retention.env` 에 배포 SHA 를 함께
둔다(자격 값이 아니라 식별자다 — 운영 compose 의 `BIDVECTOR_RELEASE_TAG` 와 같은 값을 쓴다).

접속 사용자는 **표 소유자**여야 한다 — 파기는 런타임 풀을 지나지 않는다(A-1).

**경계는 그 연결이다** — 권한 표가 그 경계를 **대신** 지키지는 않는다(PR #73 P1 · vr R3c-L1 정정).

권한 사실은 이렇다: 「`bidvector_app` 에는 대상 표 어디에도 DELETE·UPDATE 권한이 없다」는 **거짓**이다 —
V13 이 그 역할에 `notice_requirement` · `notice_requirement_row` 의 **DELETE** 를 주고(헤더 upsert 가 행을
리셋한다) 여러 표의 UPDATE 도 준다.

**그러나 풀로 돌린 run 의 실제 거동은 「부분 파기」가 아니다**(앞 판의 이 자리가 그렇게 적었고 그것도
틀렸다 — 권한만 보고 결과를 추론한 문장이었다). 실측된 순서는 둘이다:
- **계획 단계에서 거부된다.** 분류 등식의 상대는 `information_schema.tables` 이고, 그 뷰는 **역할이 어떤
  권한도 갖지 않은 표를 숨긴다** — `flyway_schema_history` 가 그 역할에 보이지 않으므로 「분류에 있고
  스키마에 없는 표」가 생겨 run 이 `REFUSED`(`UNCLASSIFIED_TABLES`, 종료 코드 4)로 끝난다. **한 행도
  지우지 않는다.**
- 그 관문을 지난다 해도 **파기 순서의 첫 표가 `notice`** 이고(파기 대상 가운데 `notice` 를 참조하는
  자식이 없어 첫 패스에서 ready 가 된다) 그 역할에는 `notice` 의 DELETE 가 없다 — **42501 이 요건 두 표에
  닿기 전에** 난다.

즉 두 겹이 먼저 멈춘다. 그래도 이 문단이 「권한이 막아 준다」로 읽혀서는 안 된다 — 분류 등식이 바뀌거나
삭제 순서가 바뀌면 그 두 겹은 사라지고, 남는 보장은 **배선이 소유자 연결만 넘긴다**는 사실 하나다.
마스킹 쪽은 별개로 닫혀 있다(그 역할은 `raw_observation` 에 UPDATE 를 아예 못 받았고 — V2 는
SELECT·INSERT 만 준다 — V18 관문이 소유자 역할을 다시 요구한다).

`pg_stat_activity.application_name` 에서 이 세션은 `bidvector-retention` 이다(앱 풀 `bidvector-app`·
migration `bidvector-migration` 과 가른다).

### 2.1 cron

주기는 외부 cron 이 진다(러너는 상주 루프가 아니다 — `m6-6e-operations.md` §1.3 관례).
하루 한 번, 수집·relay 와 **겹치지 않는 시간**에 둔다(한 프로세스에 둘을 켤 수 없으므로 시간대를
가른다).

```
# 매일 04:10 (KST) — 보존 파기·마스킹
10 4 * * * /opt/bidvector/run-retention.sh >> /var/log/bidvector/retention.log 2>&1
```

러너 둘이 겹쳐도 **둘째는 아무것도 하지 않는다**(DB advisory lock 임대 — 종료 코드 3).

### 2.2 첫 실행 전에 **세어 본다** (되돌림이 백업 복원뿐이므로)

§4.3 의 멈춤 조건(「파기 수가 예상과 자릿수로 다를 때」)은 **예상이 있어야** 발화한다. 러너에는 세기만
하는 모드가 없으므로(설계대로 `mode=once` 하나다) 운영 DB 첫 실행 **전에** 소유자 연결로 같은 술어의
`COUNT(*)` 를 돌려 수를 기록하고 그 수를 예상으로 쓴다. 보존 기간은 승인된 값(**2026-11-05 부터 1년**,
그 전에는 90일)이고 아래 질의의 `365 days` 가 그 값이다 — 정책이 다시 개정되면 이 숫자도 함께 바꾼다.

```sql
-- 파기 대상(표마다 기준 시각 열이 §1 의 표와 같아야 한다)
SELECT 'notice', count(*) FROM notice WHERE created_at < now() - interval '365 days'
UNION ALL SELECT 'opening_result', count(*) FROM opening_result WHERE created_at < now() - interval '365 days'
UNION ALL SELECT 'opening_reserve_price', count(*) FROM opening_reserve_price
    WHERE created_at < now() - interval '365 days'
UNION ALL SELECT 'qualification_text', count(*) FROM qualification_text WHERE created_at < now() - interval '365 days'
UNION ALL SELECT 'notice_requirement', count(*) FROM notice_requirement WHERE created_at < now() - interval '365 days'
UNION ALL SELECT 'rejected_write', count(*) FROM rejected_write WHERE recorded_at < now() - interval '365 days'
UNION ALL SELECT 'api_request_audit', count(*) FROM api_request_audit WHERE occurred_at < now() - interval '365 days'
UNION ALL SELECT 'edit_session', count(*) FROM edit_session WHERE created_at < now() - interval '365 days'
UNION ALL SELECT 'outbox', count(*) FROM outbox
    WHERE inserted_at < now() - interval '365 days' AND state = 'DELIVERED'
-- 마스킹 대상
UNION ALL SELECT 'raw_observation(mask)', count(*) FROM raw_observation
    WHERE inserted_at < now() - interval '365 days' AND pii_masked_at IS NULL;
```

자식 가드 때문에 **실제 파기 수는 이 수보다 적을 수 있다**(기한 안쪽 자식이 있는 부모는 남는다 —
알려진 제한 2). 자릿수가 다르면 멈춘다.

### 2.3 한 run 이 얼마나 지우는가

cutoff 는 run 시작에 고정되고, 러너는 표별로 일괄 상한(정책 값)만큼 반복해 **그 cutoff 기준
백로그를 비운다**. 도중에 실패하면 앞서 커밋된 일괄은 남고 **다음 run 이 이어받는다**(이어받기에
상태가 필요 없다 — cutoff 가 시각으로 정해진다).

첫 실행은 **기한을 넘긴 누적 백로그**를 지운다. 기간을 **늘리는** 개정은 그 집합을 **줄인다** — 이제 1년을
넘긴 행만 대상이고, 6G 적재가 2026-10-02 이후이므로 오늘 그 집합은 사실상 비어 있다(알려진 제한 6: 첫 파기
대상 시점이 2027-10-02 로 밀렸다). 그래서 첫 실행의 부풀음(bloat) 우려와 `VACUUM` 운영 반입은 **미뤄졌다**
(`OPEN-6B3-BLOAT-AFTER-FIRST-PURGE` 의 전제가 90일 시대의 것이다 — 처분이 아니라 전제 변경이다).

같은 이유로 **V19 인덱스 선택의 계획기 논거도 90일 시대의 전제**다(그 주석은 「만료 부모 ≈ 4만, 첫 운영
실행」을 든다). 1년 개정 뒤 첫 실행의 만료 부모는 오히려 적어 계획기가 다른 분기를 고를 수 있다. 적용된
마이그레이션은 checksum 때문에 고치지 않으므로(D-4) 그 정정은 이 자리에 둔다.

### 2.4 이 절차가 운영에서 돈 적이 있는가 — 1년 개정 뒤 첫 실행 전에 본다

기간을 늘리는 개정은 **이미 사라진 행을 되살리지 않는다.** 그래서 「개정 전에 무엇이 사라졌나」를
알아야 하고, 그 답의 출발점은 「이 러너가 운영에서 한 번이라도 돌았는가」다.

구조적 사실 하나가 범위를 좁힌다: **운영 compose 는 `bidvector.retention.mode` 를 설정하지 않는다**
(일회 러너 공통 관례 D-6A2a-5 — 그래서 기본 조립은 「보존이 꺼진 상태」다). 보존 run 이 돌 수 있는
길은 **§2.1 의 호스트 cron 하나**이고 그 cron 은 운영자가 직접 걸어야 한다.

| 확인 | 무엇을 본다 | 읽는 법 |
|---|---|---|
| cron 등재 | 운영자 crontab 에 보존 줄이 있는지 · §2.1 의 래퍼 스크립트가 호스트에 있는지 | 둘 다 없으면 이 절차는 **한 번도 돌지 않았다** |
| run 로그 | §2.1 cron 줄이 가리키는 로그 파일 | 없으면 run 기록이 없다. 있으면 **시작 줄의 `retentionDays=`** 를 먼저 읽는다 — 기간을 직접 싣는 것은 그 줄이다. 마침·실패 줄의 `cutoff=` 는 교차 확인(그 값만으로는 run 시각을 알아야 기간이 나온다) |
| 마스킹 표지 | `SELECT count(*) FROM raw_observation WHERE pii_masked_at IS NOT NULL` | 0 이면 마스킹이 한 행도 처리하지 않았다 |
| 파기 흔적 | §2.2 의 질의를 **옛 기간**(`interval '90 days'`)으로 한 번 더 | 90일을 넘긴 행이 **그대로 있으면** 90일 시대의 파기가 돌지 않았다는 뜻이다(개정 뒤 그 행들은 1년까지 남는다) |

**결정적인 축은 cron 등재다** — 등재와 래퍼가 둘 다 없으면 이 절차는 한 번도 돌지 않았다. 나머지 셋은
방향이 한쪽으로만 선다: 마스킹 표지나 파기 흔적이 **0 이어도 「돌았다」를 배제하지 못한다**(그만큼 묵은 행이
애초에 없었을 수 있고, 적재가 2026-10-02 이후인 오늘이 바로 그 상태다). 네 축이 전부 「돈 적 없음」으로
읽히고 cron 이 없으면 개정의 데이터 영향은 **0** 이다. 하나라도 「돌았다」면 그 run 의 시작 줄에서 기간을
읽어 **무엇이 옛 기준으로 사라졌는지**를 먼저 적고, 그 뒤에 새 기준 첫 실행을 §2.2 로 세어 본다.

이 확인은 읽기 질의와 파일 존재 확인뿐이다. **운영 DB 에서의 파기 실행은 여전히 별도 승인**이다(§4.1).

## 3. 종료 코드로 읽는다

| 코드 | 이름 | 뜻 | 처방 |
|---|---|---|---|
| 0 | `COMPLETE` | 기한 지난 행이 처분되고 판독 실패가 없다 | 없음 |
| 1 | `FAILED` | 실행이 예외로 끝났다 | 실패 줄의 `causeCode` 를 보고 §3.2 · **그 줄의 `partial …` 계수**를 §3.4 로 읽는다 |
| 2 | `INCOMPLETE` | 판독할 수 없는 원문이 있어 값 전체를 버렸다(`maskFailClosed`), **또는 후보로 고른 행을 처리하지 못했다**(`maskSkipped`) | §3.1 |
| 3 | `LEASE_BUSY` | 다른 보존 러너가 돌고 있다 | **장애가 아니다.** 다음 주기를 기다린다 |
| 4 | `REFUSED` | 분류와 스키마가 어긋났거나 FK 에 순환이 있다. **한 행도 지우지 않았다** | §3.3 |

마침 줄은 표별 계수를 싣는다(`<표>:purged=N,masked=N,failClosed=N,skipped=N`) — 어느 표가 몇 행인지 보고,
제외 표가 `exempt=[...]` 목록에 그대로 있는지 확인한다. 줄에는 **행 값이 없다**(표 이름·계수·cutoff
시각뿐이다).

### 3.1 `failClosed` 가 0 이 아니면

상류 응답 형태가 바뀌었다는 신호다 — 그 행들의 `payload` 는 판독되지 않아 **값 전체가 표지로
대체**됐다(부분 치환을 하지 않는다). 수집 축(`KonepsJsonParser`·필드 계약)을 먼저 본다. 이미
대체된 값은 돌아오지 않는다(§1.2).

### 3.1b `maskSkipped` 가 0 이 아니면

후보로 **골랐는데 처리하지 못한** 행이다(마스킹 UPDATE 가 0 행을 돌렸다). 그 run 은 백로그를 비우지
못했고, 같은 일괄이 다음 run 에도 같은 모양으로 올 수 있다. 오늘 그 수가 0 이 아닐 구조적 경로는
없다(`observation_key` 가 PK 이고 조회 술어가 `pii_masked_at IS NULL` 이다) — 그래서 0 이 아니면
**스키마나 질의가 전제와 달라진 것**이고, 다음 run 을 돌리기 전에 그 행을 본다. 러너는 진척이 없는
일괄에서 **루프를 끝낸다**(임대를 쥔 채 영구히 돌지 않는다).

### 3.2 `causeCode` 읽기

`m6-6e-operations.md` §3.5 와 같은 규약이다 — 클래스 이름 + SQLSTATE 5자리까지이고 메시지는 없다.
`sqlState=42501`(권한 부족)은 **「풀로 돌렸다」는 뜻이 아니다**(vr R3c-L1 정정 — 앞 판은 그렇게
읽으라고 적었다). 풀 역할로 돌리면 그 전에 `REFUSED`(`UNCLASSIFIED_TABLES`, 코드 4)로 끝난다 —
그 역할에는 `flyway_schema_history` 가 보이지 않아 분류 등식이 먼저 깨진다(§2). 그러니 42501 이
보인다면 읽을 것은 **다른 셋**이다: ⓐ 접속 역할이 표 소유자가 아니다(소유자 자격이 아닌 값을 줬다)
ⓑ 표의 소유자가 바뀌었다(마이그레이션·수동 작업) ⓒ 분류 대상 표 전수를 **볼 수는 있으나** DELETE 가
없는 제3의 역할로 돌았다. 세 경우 모두 처분은 접속 주체를 고치는 것이고, 재시도로 풀리지 않는다.

### 3.3 `REFUSED` 가 났을 때

마침 줄이 어느 표가 어긋났는지 적는다.
- `missingClassification=[...]` — 새 마이그레이션이 표를 더했고 분류가 없다. `RETENTION_TABLE_RULES`
  에 처분을 적고(운영자 결정이 필요하면 받고) 배포한다. 코드를 고치지 않고 돌릴 길은 없다 —
  의도된 것이다.
- `missingFromSchema=[...]` — 분류에 있는 표가 스키마에 없다(낡은 분류). 분류를 지운다.

### 3.4 실패 줄의 `partial` 계수 — **파기는 정확하고 마스킹은 하한이다**

도중에 죽은 run 은 그때까지 **커밋된** 계수를 실패 줄에 싣는다(`partial cutoff=… purged=N masked=N …`).
일괄은 각자 커밋되므로 그 행들은 돌아오지 않는다 — 그래서 이 수가 「이미 사라진 행」의 척도다.

**두 축의 정확도가 다르다**(vr R3c-L2):
- **파기(`purged`)는 정확하다.** 일괄 하나가 DELETE 문장 하나이고, 터진 문장은 통째로 롤백되므로
  계수에 들어가지 않는다.
- **마스킹(`masked`·`failClosed`·`skipped`)은 하한이다.** 마스킹 일괄은 **행마다 UPDATE** 를 돌리고
  autocommit 이라 **행마다 커밋된다**. 계수는 일괄이 끝난 뒤 한 번 더해지므로, 일괄 **도중에** 터지면
  그 일괄에서 이미 커밋된 행들이 수에 **빠진다** — 최대 `batchSize − 1` 행만큼 적게 보인다.

**정확한 수는 로그가 아니라 표지 열이다.** 소유자 연결로 센다:

```sql
-- 지금까지 마스킹된 행 전수(표지가 찍힌 행) — 로그의 누적 masked 와 다를 수 있고, 이쪽이 정본이다.
SELECT count(*) FROM raw_observation WHERE pii_masked_at IS NOT NULL;

-- 이 run 이 찍은 것만 보려면 run 시작 시각 이후로 좁힌다(표지는 DB 시계가 찍는다).
SELECT count(*) FROM raw_observation WHERE pii_masked_at >= '<run 시작 시각>'::timestamptz;
```

## 4. 멈춤 조건 — 이때는 고치지 말고 보고한다

1. **운영 DB 에서의 첫 실행** — 별도 승인 사항이다. 승인 없이 돌리지 않는다.
2. `REFUSED` 가 났고 새 표의 처분이 운영자 결정 축일 때(무엇을 지우는가는 운영자가 정한다).
3. 파기 수가 예상과 **자릿수로** 다를 때 — cutoff·시계·기준 시각 열 가운데 하나가 어긋난 것이다.
   되돌릴 수 없으므로 다음 run 을 돌리기 전에 멈춘다.
4. `failClosed` 가 전체 마스킹 대상에 가까울 때 — 상류 형태가 통째로 바뀐 것이고, 계속 돌리면
   원문을 계속 버린다.
5. 트리거가 파기·마스킹을 거부할 때(`sqlState=P0001`) — append-only 계약과 어긋난 UPDATE 를
   보내고 있다는 뜻이고, 그것은 코드 결함이다.
6. **마이그레이션이 `55P03`(`lock_not_available`)으로 실패해 기동이 멈췄을 때 — 이것은 설계된
   실패다.** 진행 중인 쓰기·읽기가 그 마이그레이션이 요구하는 잠금과 부딪혔고, 상한이 무한 대기를
   실패로 바꿨다. **이 처분은 어느 마이그레이션에나 같다** — V18 이 관례를 세운 뒤로 V19·V23·V24·
   V25·V26·V27 이 같은 상한을 선언하고, M9/ops-migrations 부터는 **migrate 연결 자체**에도 같은
   상한이 걸려(`PersistenceWiring.ownerMigration`) 선언을 하지 않은 파일도 같은 실패를 낸다.
   **스키마는 손대지 않았고 `flyway repair` 도 필요 없다**(§1.3 「실패 뒤에 남는 상태」) —
   쓰기를 멈춘 창에서 **그대로 재시도**하면 선다. 쓰기를 멈춘 창에서도 반복해 같은 코드로 실패하면
   그때는 멈추고 보고한다(ⓒ 가 비어 있는데 실패한다면 전제가 틀렸다는 뜻이다).

### 4.5 탈퇴 파기 레인 (M17/17E) — **다른 레인이다**

보존 레인과 **같은 꼴**이지만 **다른 설정 키·다른 unit** 이다. 한 키로 묶지 않은 이유는 둘이 다른
질문에 답하기 때문이다: 보존은 「오래된 행」을, 파기는 「탈퇴한 계정의 행」을 지운다. 묶으면 둘 중
하나만 켜는 운영이 불가능하고, **보존이 운영에서 아직 한 번도 돌지 않았다는 실측** 위에서 그것은
「파기도 안 돈다」를 뜻한다(계약 R-1).

**그 실측이 이 절의 모양도 정했다.** 보존 레인은 repo 래퍼도 unit 도 없이 「운영자가 host 에 스크립트를
두면 된다」로 적혀 있었고, 그래서 **한 번도 돌지 않았다**. 파기를 그 꼴로 두면 완료 조건 5 의
「파기된다」가 운영에서 서지 않는 것이 기본 상태가 된다 — 그래서 `tools/prod-account-purge.sh` 를
저장소에 두고 다른 운영 래퍼 일곱과 같은 가드·같은 등식 아래 세운다.

#### 무엇이 사라지는가

`closed_at` 이 **하루** 넘게 지난 계정의 행 전수다 — 분류는 `AccountErasureRegistry` 한 자리에 있고,
카탈로그 술어 셋이 그 분류를 잠근다(스키마와의 분할 등식 · `account` 참조 FK 자식의 포함 · 선언한
소유 열과 실제 FK 자식 열의 일치). **`account_id` 를 가진 새 표가 분류 없이 들어오면 빌드가 붉는다** —
17D 의 `evaluation_snapshot` 이 실제로 그렇게 잡혔다.

**입찰 이력도 사라진다**(계약 D-17E-6, 위임에 따라 팀장이 추천안으로 닫았다). 법무 확인 항목이
`OPEN-17E-BID-HISTORY-LEGAL-HOLD` 로 열려 있다.

남는 것은 공용 수집 자료(공고·원문 관측·개찰), 시간 축이 지우는 감사·알림 장부, 그리고 소유 축이
없는 outbox·inbox 다.

#### 실행

```sh
./tools/prod-account-purge.sh \
  --env-file /etc/bidvector-v2/prod.env \
  --state-dir /var/lib/bidvector-v2 \
  --owner-credential-file /etc/bidvector-v2/owner.credential \
  --owner-username <표 소유자> \
  [--max-accounts <N>]        # 제동을 그 run 에 한해 올린다(아래 「제동」)
```

러너는 기본 꺼짐이고 래퍼가 `bidvector.purge.mode=once` 로 켠다. 보존 러너와 **같은 프로세스에 켤 수
없다**(`OneShotRunnerGuard` — 먼저 끝난 쪽이 JVM 을 끝내 나머지가 조용히 안 돈다). 그래서 unit 도
타이머도 따로다.

**소유자 자격으로 돈다.** 파기는 런타임 풀을 지나지 않는다 — 앱 역할에는 계정 소유 표의 DELETE
권한이 없고(V33 은 GRANT 를 넓히지 않았다) 입찰 이력 셋은 트리거가 표 소유자만 통과시킨다. 자격
**값**은 `0400` 파일에서 읽어 `-e NAME` 으로 이름만 싣는다 — argv·프로세스 표 어디에도 값이 없고,
읽기와 빈 값 검사를 **추적이 꺼진 범위**에 가두므로 `bash -x` 로 돌려도 값이 나오지 않는다(그
단언은 가드가 합성 표식으로 잰다). 앞 판은 `VAR="$(cat …)"` 였고 bash 의 xtrace 는 대입을
**확장된 값으로** 찍는다 — 이 문단이 안전을 약속하면서 그 축만 열려 있던 자리였다. 사용자 이름은
자격이 아니므로 인자로 둔다.

래퍼가 지나는 전제는 다른 운영 래퍼와 **같은 공유 술어**다: compose 판 하한 · 잠금 둘 · 반입 기록 ·
끝나지 않은 반입 · manifest 이미지 ID · **반입 트리 == 그 release 의 커밋** · 설정 통로 · 일회 컨테이너
이름 충돌 · host 여력 · 신호 trap. 하나라도 어긋나면 **한 행도 지우기 전에** `3` 으로 선다.

**되돌릴 수 없는 삭제 앞의 마지막 전제는 둘이다** — 둘 다 「지우려는 DB 가 그 DB 인가」이고,
어긋나면 **질의 0 회**로 `3` 이다.

1. **이 스택이 가리키는 DB 인가.** 운영 env 가 반입 뒤 달라져 app 이 다른 DB 에 붙어 있으면,
   소유자 자격을 쥔 이 러너는 **그 다른 DB 의 계정 행을 지우고** 「다 지웠다」고 보고한다. 술어는
   URL 의 마지막 조각이 아니라 **URL 전체**다. 그 술어는 반입 가드·요건 행 처분과 **같은 한
   자리**(`tools/prod-env.sh` 의 `_prod_app_db_matches`)이고 거절 문면은 자격을 가린다.
2. **돌고 있는 app 이 실제로 붙은 DB 인가.** 1 만으로는 닫히지 않는다 — 비교하는 두 값이 같은
   `compose config` 에서 나오므로 **DB 이름과 JDBC URL 이 함께 바뀌면** 둘은 여전히 같다. 그때
   실행 중인 app 은 옛 DB 를 쓰고 이 러너는 새 DB 를 지운다. 그래서 해석값이 아니라 **돌고 있는
   컨테이너의 설정을 실측**해 같은 술어에 건다(변수 하나만 꺼낸다 — 전체 env 덤프는 다른 자격을
   함께 끌고 온다). 실측한 그 값을 러너 실행에 **고정**하므로 검사와 실행 사이의 창도 없다.
   컨테이너가 없거나(스택이 내려가 있다) 둘 이상이거나 값이 비면 **판정 불가라 `3`** 이다 —
   모르는 것을 통과로 접지 않는다. 그러므로 **파기는 스택이 떠 있을 때만 돈다**.

#### 주기와 설치 — 운영자 걸음

주기는 **하루**다. 그렇다고 「최대 하루 안에 파기된다」가 참이 되지는 않는다 — 대상이 되는 조건이
`closed_at <= now − 1일` 이고 타이머가 하루 한 번이므로, 닫힌 시각에 따라 실제 삭제는 **[1일, 2일)**
에 떨어진다(05:10 직후에 닫으면 다음 날 05:10 에는 아직 대상이 아니다). 화면 문면도 「24 시간이 지난
뒤 다음 파기 작업에서」로 적는다 — 보장할 수 없는 상한을 약속하지 않는다.

세션 이름표는 `bidvector-account-purge` 이고, 운영자가 `pg_stat_activity` 에서 보존·migration·앱
풀과 가를 때 쓴다.

```ini
# /etc/systemd/system/bidvector-account-purge.service
[Unit]
Description=bid-vector 탈퇴 파기(하루 한 번) — 되돌릴 수 없는 삭제
OnFailure=bidvector-alert@%n.service

[Service]
Type=oneshot
# **인스턴스 unit 이 아니다** — `%i` 를 쓰면 **빈 문자열**로 확장되어 래퍼가 사용법(`3`)으로 매일
# 선다. `OWNER_ROLE` 자리에 운영 env 의 `POSTGRES_USER` 값(그 DB 의 소유자 계정)을 리터럴로 적는다.
User=deploy
WorkingDirectory=/srv/bidvector-v2
ExecStart=/srv/bidvector-v2/tools/prod-account-purge.sh \
  --env-file /etc/bidvector-v2/prod.env \
  --state-dir /var/lib/bidvector-v2 \
  --owner-credential-file /etc/bidvector-v2/owner.credential \
  --owner-username OWNER_ROLE
# **미룸(4)은 실패가 아니다** — 수집·승격·반입이 도는 동안 잠금을 못 잡은 run 이고 다음 타이머가
# 다시 집는다. 그 코드를 성공으로 보지 않으면 경보가 매일 운다.
SuccessExitStatus=4
# **전체 실행 시간 상한** — 이 run 은 프로젝트·상태 디렉터리 잠금 **둘을** 쥔다. 상한이 없으면 한
# 계정의 경합이 수집·백업·반입을 함께 민다(계정별 트랜잭션에도 잠금 대기 상한이 따로 있다).
# 값은 같은 일회 컨테이너를 쓰는 표본 계기판(`20m`)의 절반이다 — 파기는 질의가 가볍다.
TimeoutStartSec=10m
```

> **`User=` 와 자격 파일.** `User=` 는 §1 에서 반입을 돌린 사용자와 **같아야 한다** — docker 소켓
> 접근이 필요하고, `_prod_project_lock` 이 잠금 디렉터리 소유자와 **같은 UID** 를 요구한다(다르면
> 그 run 은 매일 거절된다). 그 사용자가 자격 파일을 **직접 읽으므로**
> `/etc/bidvector-v2/owner.credential` 은 `deploy:deploy 0400` 이어야 한다 — 래퍼가 그 권한을
> 확인하고 넓으면 전제 실패 `3` 이다.

```ini
# /etc/systemd/system/bidvector-account-purge.timer
[Unit]
Description=bid-vector 탈퇴 파기 타이머(하루 한 번)

[Timer]
OnCalendar=*-*-* 05:10:00
Persistent=true

[Install]
WantedBy=timers.target
```

**설치는 운영자 걸음이다**(17J·17K·17M 과 같은 꼴) — 이 slice 는 unit 도 타이머도 설치하지 않았고,
운영 DB 에서 한 번도 돌리지 않았다. 설치 전에 위 「아직 비어 있는 전제」가 채워져야 한다.

#### 종료 코드

| 코드 | 뜻 | 경보 |
|---|---|---|
| `0` | 창이 지난 계정 전수를 지웠다. **대상이 0 이어도 `0`** 이다 | — |
| `1` | 러너가 예외로 끝났다 — 정제된 원인 코드만 로그에 남는다. **계정마다 한 트랜잭션**이라 반쯤 지워진 계정은 없다 | 운다 |
| `2` | 계정 하나 이상이 실패했거나 FK 순환으로 **한 행도** 못 지웠다. 남은 계정은 다음 run 이 집는다 — **`0` 으로 접지 않는 이유**가 그것이다 | 운다 |
| `3` | **래퍼의 전제 실패** — 인자 · 자격 파일 · compose · 반입 기록·트리 · 이름 충돌 · host 여력 · **지울 DB 판정 불가**. **한 행도 지우지 않았다**. 스택이 내려가 있는 **계획된 창**에서는 이 코드가 뜰 수 있다(사유 문면이 「실행 중인 app 컨테이너가 없다」면 그 경우다) — 그 run 은 아무것도 지우지 않았고 다음 run 이 그대로 집는다 | 운다 |
| `4` | **미뤘다**(잠금 경합 — 설계된 정상) | **—**(`SuccessExitStatus`) |
| `5` | **제동** — 창이 지난 대상이 상한을 넘어 **한 행도 지우지 않았다**. 아래 「제동」 절 | 운다 |
| `7` | **모르는 코드** — 러너의 셋 밖(`docker run` 자신의 실패 125·126·127 · 신호로 죽어 돌아온 128+n · cgroup OOM 137). 그때까지 커밋된 계정은 완결이다 | 운다 |

이 표의 코드 집합은 가드가 **래퍼가 낼 수 있는 집합과 등식으로** 잰다 — 코드를 더하면 표를 함께
고쳐야 초록이다.

#### 제동 — 한 run 이 지우는 계정 수에 상한이 있다

**사유.** 계정을 닫는 능력은 요청 경로(앱 역할)에 있다. V33 은 그 역할에 `closed_at` UPDATE 를
**모든 행**에 열었고, 「자기 계정만」이라는 조건은 앱이 짓는 SQL 에만 있다 — 출하 프로세스를 손에
넣은 쪽은 전 계정을 닫을 수 있고, 창이 지나면 그 닫힘이 **되돌릴 수 없는 파기**가 된다. 닫는 쪽을
DB 층에서 막는 길은 아직 없다(`OPEN-17E-SESSION-ROW-FORGERY` 와 같은 축). 그래서 **지우는 쪽**에
제동을 둔다.

창이 지난 대상이 상한을 넘으면 러너는 **한 행도 지우지 않고** `5` 로 끝난다. 「상한까지만 지운다」가
아닌 이유는 그러면 며칠에 걸쳐 같은 결과가 나오고 그동안 보고가 매일 정상으로 보이기 때문이다.

**처치.** 먼저 닫힌 계정 수를 센다(아래 질의). 수가 **설명되면** 그 run 에 한해 올린다.

```sh
./tools/prod-account-purge.sh … --max-accounts <N>
```

기본값은 올리지 않는다 — 올리는 순간 이 제동은 없는 것과 같다. 수가 설명되지 않으면 **파기를 돌리지
말고** 아래 「사고 처치」로 간다.

#### 사고 처치 — 악의로 닫힌 계정을 창 안에 되살린다

창(하루) 안이라면 행이 아직 DB 에 있다. 되살리는 것은 **소유자 걸음**이고, 단방향 가드는
**소유자에게도** 서므로 가드를 잠시 내렸다 다시 단다(그 순서는 test 가 실측한다 —
`AccountClosurePrivilegeTest`).

```sql
BEGIN;
SET LOCAL lock_timeout = '5s';
ALTER TABLE account DISABLE TRIGGER account_closure_guard;
UPDATE account SET closed_at = NULL WHERE id IN (…);   -- 되살릴 계정만
ALTER TABLE account ENABLE TRIGGER account_closure_guard;
COMMIT;
```

**첫 문장이 잠금 대기의 상한이다**(V33 의 첫 주석과 같은 사유 — 기본 `lock_timeout` 은 0 이라 그
대기가 **무한**하다). 이 절차가 불려 나오는 상황이 하필 `account` 에 쓰기가 몰려 있는 때다: 파기
레인의 DELETE 와 로그인 확정·실패 계수·자격 교체·닫기가 전부 그 표의 쓰기이고, `ALTER TABLE …
DISABLE TRIGGER` 가 그 가운데 하나를 기다리는 동안 **뒤에 오는 쓰기가 그 대기 뒤에 줄을 선다**
(잠금 큐는 선착순이다). 상한이 없으면 사고를 수습하려 친 명령 하나가 끝없는 정지를 만든다.
막히면 이 트랜잭션은 **실패로 끝난다** — 파기 레인이 돌고 있는지 먼저 본다.

**가드를 다시 다는 줄을 같은 트랜잭션에 둔다** — 내린 채로 끝나면 그 사고 처치가 다음 사고의
입구다. 중간 문장이 실패해도 롤백이 가드를 되돌리지만, autocommit 으로 같은 순서를 치면 **내려간
채로 남는다**(둘 다 실측 확인).

되돌린 뒤 가드가 그대로 서는지는 **표에 묻는다**. 계정을 닫아 보지 **않는다** — 닫기는 되돌릴 수
없으므로, 확인하겠다고 친 그 한 줄이 실제 계정 하나를 영영 닫고 하루 뒤 파기한다.

```sql
SELECT tgenabled FROM pg_trigger WHERE tgname = 'account_closure_guard';   -- 'O' 여야 한다
```

파기가 **이미 지운** 행은 이 절차로 돌아오지 않는다 — 백업 복원뿐이다.

#### 창이 만드는 사실

닫기와 파기 사이의 **하루** 동안 그 계정의 행은 DB 에 있고 **그날의 덤프에 실린다**. 「유예」가
아니라 레인 지연이다 — 복구 경로는 짓지 않았다(운영자의 DB 개입뿐). 화면 문면도 그렇게 적는다.

이 수는 **개인정보처리방침·17L 보관 기간과 같은 값으로 말해야 한다**(`OPEN-17E-RETENTION-PROSE-PARITY`).

창을 넘겨 아직 안 지워진 계정은 이 질의로 센다(`OPEN-17E-PURGE-LAG-WATCH` — **17K 등재본에 올리지
않는다**. 받는 자리가 정해지면 그 OPEN 이 닫힌다):

```sql
SELECT count(*) FROM account
WHERE closed_at IS NOT NULL AND closed_at <= now() - interval '1 day';
```

## 5. 알려진 제한

1. **`outbox` 의 `FAILED`·`ISOLATED` 행은 영구히 남는다.** 둘 다 종단이지만 **한 번도 보내지지
   않은** 상태라 A-4 의 「미발송 제외」에 들어간다 — 잃은 알림의 유일한 흔적이고(`ISOLATED` 는
   `m6-6e-operations.md` §3.6 의 조사 경로가 읽는 행이다) 남기는 쪽을 골랐다. 그 행 수가 자라면
   처분이 결정 축이다.
2. **기한 안쪽 자식이 있는 부모는 그 run 에서 남는다.** `opening_reserve_price` 가 부모보다 늦게
   생길 수 있어 그 조합이 실재한다 — 자식이 기한을 넘는 다음 run 에서 함께 사라진다.
   **`ON DELETE CASCADE` 자식도 같다**(운영자 결정 2026-10-14): 헤더 upsert 가 `created_at` 을
   유지하고 행은 새 `created_at` 을 받으므로 「120일 전 헤더 · 오늘 행」이 실재하고, 가드가 없으면
   cascade 가 기한 안쪽 행을 함께 지웠다. 자식이 기한을 넘을 때 둘이 함께 사라진다.
3. **수집 시점 마스킹은 하지 않는다.** 원문은 보존 기간 동안(2026-11-05 부터 **1년**) 담당자 PII
   **와 업체 식별 키**를 가진다
   (결정 문면 그대로 — §1.1 과 같은 문면이다, cr L-5).
4. **백업 산출물 속 과거 행**은 이 절차의 밖이다(`m6-6b2-backup-restore.md` · M7).
5. **시계는 신뢰 앵커다.** 호스트 시계가 미래로 틀어지면 cutoff 도 미래로 움직인다. 정책 값이
   0·음수를 거부하는 것까지가 이 slice 의 방어다.
6. **6G 실수집 표본의 첫 파기 대상 시점**은 적재(2026-10-02 이후) + 보존 기간이다 — 1년 개정으로
   **2027-10-02 이후**로 밀렸다(90일 시대의 값은 2026-12-31 이었다). 그 전에 스냅숏 추출이
   끝나므로 이 slice 가 6G 를 막지 않는다.
7. `VACUUM`/부풀음 운영 반입은 M7 축이다(§2.3).
8. **`notice_audit` 은 파기도 마스킹도 받지 않아 무한히 자란다.** 그 표의 `previous_row` 는 파기된
   `notice` 행의 전체 스냅숏(금액 축 셋·분류·마감)이고 `notice` 로 가는 FK 가 없으므로, 공고 파기
   뒤에도 그 스냅숏은 남는다. 담당자 PII 는 그 스냅숏에 없다(§1.1 의 등식). 보존 자체를 바꾸는 것은
   운영자 결정 축이다(`OPEN-6B3-NOTICE-AUDIT-SNAPSHOT-RETENTION`).
9. **소유자 마스킹 UPDATE 는 키 제거가 아닌 임의 내용 주입도 통과한다**(표지만 찍고 `payload` 를
   그대로 두는 UPDATE 포함) — 소유자 자격을 가진 주체의 임의 SQL 은 비방어다
   (`OPEN-6E2A-OWNER-CREDENTIAL-IN-APP`). 출하 경로는 늘 치환값을 함께 쓴다.
10. **적재마다 트리거 함수가 한 번 더 돈다**(INSERT 관문). 분기 셋이라 행당 비용은 마이크로초
    단위이고, 그 대가로 마스킹을 정하는 입력 둘(표지·적재 시각)이 적재자 손을 벗어난다. 수집 처리량
    실측은 M7 축이다. 그 강제는 **조용하다**(cr L-6): 비소유자 적재의 `inserted_at` 을 거부 대신
    `now()` 로 **말없이 바꿔 쓴다**. 거부를 고르지 않은 이유는 측정에 있지만(트랜잭션의 `now()` 는
    시작 시각이라 허용 오차 거부가 긴 트랜잭션의 정상 적재를 막는다), 앞으로 그 열을 **뜻을 담아**
    쓰는 적재자가 생기면 그 값은 오류도 계수도 없이 사라진다.
11. **`raw_observation` 을 쓰는 `SECURITY DEFINER` 함수를 더하지 않는다**(mig L-2). 그런 함수에
    `EXECUTE` 를 주면 앱 역할이 그 안에서 소유자가 되어 **관문 ③ 밖**에서 원문을 쓸 수 있다. 이
    저장소에는 이미 그 패턴의 선례가 있다(V2 의 audit 함수) — 마이그레이션 검토에서 이 줄을 본다.
12. **소유자의 `TRUNCATE` 는 행 트리거 밖이다**(mig I-1). 「파기하지 않는다」는 행 트리거의 주장이고
    `TRUNCATE raw_observation CASCADE` 는 그 밖에서 표를 비운다(앱 역할은 권한이 없어 거부된다).
    V3 때부터의 성질이고 `OPEN-6E2A` 와 같은 축이다.
13. **`outbox` 파기는 일괄마다 만료 행 전체를 다시 정렬한다**(mig L-1). 술어가 `state = ANY(배열)`
    라 플래너가 인덱스 순서를 쓰지 못한다 — 종단 집합이 한 값인 동안은 `= ?` 로 쓰면 정렬이 사라지지만
    집합 타입을 유지하는 한 이 모양은 구조적이다. 비용 축이고 거동은 같다.
14. **마스킹된 `payload` 는 엄격 JSON 이 아닐 수 있다**(cr L-7). 재직렬화가 쓰는 render 는 escape 가
    최소이고(제어문자를 그대로 낸다) 키 축만 안전하다(남길 키가 계약 rawName 이라 영문·숫자뿐이다).
    오늘 그 열의 production 독자는 0 이므로 실해가 없다 — 6G 표본을 엄격 파서로 읽는 소비자가 생기면
    그때는 고칠 수 없다(관문 ④). 공유 render 를 이 slice 에서 바꾸지 않은 이유는 호출부 둘이 더
    있어서다.
15. **`outbox` 의 `FAILED`·`ISOLATED` 영구 잔류의 PII 축은 아무도 재지 않는다**(privacy F-9). 오늘 그
    행이 담는 것은 전략 개정 번호·정책 버전·공고 id·판정 사유·운영자 자신이고 **제3자 PII 0** 이다.
    payload 타입이 늘고 그 타입이 제3자 이름을 담으면 그 행은 파기도 마스킹도 받지 않는다(타입 추가가
    fail-closed 코드 변경을 요구하므로 사람이 그 자리를 지난다).
16. **CASCADE 기한 가드는 한 단계다**(vr R2-F7). 파기 대상 부모의 **직계** CASCADE 자식만 본다 —
    CASCADE 손자나 「마스킹만」으로 분류된 CASCADE 자식이 생기면 그 행은 기한 안쪽이어도 부모와 함께
    사라진다. 오늘 스키마에 둘 다 없고 **그 부재를 빌드가 센다**(그런 간선이 들어오면 RED).

17. **분할 등식은 개념 단위다 — rawName 단위가 아니다**(vr R3-F2). 업체 식별을 나르는 새 rawName 이
    **기존 비PII 개념 아래로** 등재되면 그 키는 남김 집합에 들어오고 아무것도 붉어지지 않는다
    (`opengCorpInfo` 가 바로 그 꼴이었다 — 합성 문자열이 기존 개념 아래 있었다). 오늘 계약 rawName
    전수에 그런 키는 없다. 사람이 값 모양을 보게 되는 자리는 **개념을 새로 만들 때**이고, 기존 개념에
    키를 더할 때는 강제되지 않는다.
18. **자유텍스트 개념의 비PII 분류는 「키의 의미」 축이다 — 값의 내용은 보지 않는다**(cr L-1 ·
    privacy F-11). `NON_PII_CONCEPTS` 에는 공고명·적용기준내용·시공능력요건·업무분류라벨처럼 상류가
    쓰는 **자유 문자열**이 든다. 그 키가 담기로 한 것은 사람 이름도 상호도 아니지만, 담겨 **들어오면**
    그 문자열은 `raw_observation` 이 파기 대상이 아니므로(A-3) 보존 기간 뒤에도 남고 마스킹 뒤에도 남는다
    (표지가 찍히므로 영구). 측정이 아니라 **가정**이고, 그 가정을 운영 첫 실행 전에 실물 표본으로
    재확인한다(`OPEN-6B3-FREE-TEXT-PII-AXIS`).
19. **마스킹은 키 이름으로 고른다 — 값에 심은 상호는 두 열 모두에 남는다**(privacy F-10 의 닫을 수
    없는 절반). 계약 키의 **값**에 상호·이름을 넣으면 키 축 allow-list 로는 걸러지지 않는다. 값 축은
    **비방어**다(수집 시점 마스킹 부재와 같은 축 — 제한 3).

20. **오늘 다시 저장된 헤더라도 자식이 0 이면 `created_at` 으로 파기된다**(PR #73 P8).
    `notice_requirement` 의 기준 시각은 **헤더가 처음 생긴 때**이고 upsert 는 그 값을 갱신하지 않는다.
    그래서 요건 재수집이 **행 0 으로 끝난**(상류가 `FAILED`·요건 부재) 헤더는 오늘 손댔어도 기한 안쪽
    자식이 없어 가드를 지나고, 기한을 지난 `created_at` 때문에 사라진다. 대가는 **KONEPS 재수집 한 번**
    (그 공고를 다시 평가할 때 요건을 다시 받는다) — 데이터 손실이 아니라 호출 비용이고, 그래서
    고치지 않았다. 재수집이 비싸지면 처분은 「기준 시각을 갱신한다」가 아니라 「행 0 헤더의 분류」다.

21. **파기·마스킹 문장에는 잠금 대기 상한이 없다**(PR #73 P9 · `OPEN-6B3-PURGE-LOCK-TIMEOUT`).
    마이그레이션 둘은 `SET LOCAL lock_timeout` 을 갖지만 보존 run 의 DELETE·UPDATE 는 기본값(0 =
    무한)으로 돈다. 긴 트랜잭션이 대상 행을 쥐고 있으면 그 일괄이 **임대와 소유자 연결을 쥔 채**
    기다리고, 그 사이 다음 cron run 은 `LEASE_BUSY`(3)로 끝난다 — 조용한 지연이고 §3 의 어느 코드도
    「기다리는 중」을 말하지 않는다. 증상은 `pg_stat_activity` 에서 `bidvector-retention` 세션이
    `wait_event_type = Lock` 으로 남아 있는 것이다(§1.3 ⓒ 의 질의가 그 자리도 보여 준다).

22. **보존 창의 해소 기준일이 두 축이다**(v M-1 · cr M-1). 파기 러너는 **주입된 시계의 KST 날짜**로
    해소하고(D-8), 개찰 승격은 **운영자가 주는 `bidvector.opening-promote.reference-date`** 로 해소한다.
    그래서 운영자가 과거 수집일을 주면(그 속성의 용도가 바로 그것이다) **같은 한 자리 정책이 두 시대로**
    해소돼 승격 창은 90일, 파기는 1년으로 돈다. 그 run 의 만료 계수도 살아 있는 정책에서는 만료가 아닌
    행을 만료로 공시한다. 코드로 닫는 쪽(보존 해소만 주입 시계로 옮기기)은 별 slice 축이다(D-9).
