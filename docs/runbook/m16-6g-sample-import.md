# M16/16A0 — 6G 표본의 운영 DB 이관 (한 번 도는 절차)

> 계약: `reports/evidence/m16/16a0/scope.md` · 스크립트: `tools/sample-import-6g.sh` ·
> 되돌림: `reports/evidence/m16/16a0/rollback.md` · 실측: `reports/evidence/m16/16a0/commands.md`
>
> **이 절차는 한 번 돈다.** 주기 운영이 아니다(주기 수집은 16A 의 일이다). 모든 단계는 멱등이고
> `status` 는 읽기 전용이다.

## 0. 이 절차가 옮기는 것

dev 데이터 볼륨에 있는 6G 캠페인의 **개찰 축 원문**과 그 공고의 canonical `notice` 행을 운영 DB 로
옮기고, **승격은 운영에서** 돌려 `opening_result`·`opening_reserve_price` 를 만든다. 옮기는 양과
산출은 `commands.md` 가 실측으로 든다.

**옮기지 않는 것**: `collection_run`(수집 회계 원장 — 운영에는 `release_sha` 가 NOT NULL 을 요구하는
트리거가 있고 dev 에는 그 열이 없다) · `notice_audit`(감사 원장) · `provenance_authority`(마이그레이션
V2 가 심는다) · canonical 개찰 표(운영에서 승격이 만든다) · 낙찰 갈래(dev 에 0 행 — 16A 의 일이다).

## 1. 전제

| 축 | 요구 | 재는 법 |
|---|---|---|
| dev 원본 볼륨 | `bid-vector-v2-dev-data` 가 있다 | `status` |
| 6G 실행 상태 | `~/.local/bid-vector-run-state/m6-6g` 에 네 파일이 있다 | `status` |
| 이미지 | release app · `postgres:16.4` · `busybox:1.36` 가 **host 에 있다** | 단계가 거부한다(내려받지 않는다) |
| 운영 판 | flyway 30 | `prod-import` 가 거부한다 |
| 운영 타이머 | 수집·평가 커밋·훑기·relay 가 `inactive` 또는 `failed` | 단계가 거부한다 — **다만 정본은 잠금이다**(§3 ④) |
| 운영 접속 role | `raw_observation` 의 **소유자 권한**을 쓸 수 있다 | `prod-import` 가 단언한다(§5) |
| host 자원 | available ≥ `--promote-mem` + 2GB · swap 여유 ≥ 2GB · 타이머 창 밖 | 모든 무거운 단계가 거부한다 |
| **운영 단계의 자리** | `prod-*` 는 **반입 트리의 사본**(`/srv/bidvector-v2/tools/…`)으로 돌린다 | `_prod_preflight` 가 단언한다(§3 ④) |

### 1.1 메모리 — 두 값을 함께 준다

승격 러너는 승격 축의 적격 행 **전부**를 메모리에 올린다. 두 값이 필요하다.

| 인자 | 기본 | 무엇 |
|---|---|---|
| `--heap` | `12g` | JVM `-Xmx`. 6G 규모에서 `6g` 는 `OutOfMemoryError` 다 |
| `--promote-mem` | `14g` | **컨테이너 메모리 한도.** 힙보다 커야 한다 |

**둘 다 필요한 사유.** 운영 승격은 `docker compose run` 으로 app 서비스 정의에서 일회 컨테이너를
만들고 그 정의의 `mem_limit` 을 물려받는다 — 운영의 그 값은 상주 서비스용이다(실측 2 GiB). 힙만 올리면
cgroup 이 **커널 SIGKILL** 로 죽이고(실측 종료 코드 **137**) 그것은 Java `OutOfMemoryError` 가 아니라
`-XX:+ExitOnOutOfMemoryError` 도 발화하지 못한다. 그래서 단계가 **그 한 호출에만** 한도를 올린다
(host 셸 env 가 compose 의 `--env-file` 보간을 이긴다). **예행도 같은 한도 아래에서 돈다** —
예행이 잰 모양과 운영이 도는 모양이 같아야 한다.

## 2. 순서

### 2.1 예행 (운영 DB 쓰기 0 — 어느 트리에서나 돈다)

```
./tools/sample-import-6g.sh status
./tools/sample-import-6g.sh runstate-stage --yes
./tools/sample-import-6g.sh copy-prepare --yes
./tools/sample-import-6g.sh copy-up --yes
./tools/sample-import-6g.sh copy-migrate --yes
./tools/sample-import-6g.sh promote-full --yes
./tools/sample-import-6g.sh snapshot-full --yes
./tools/sample-import-6g.sh subset-up --yes
./tools/sample-import-6g.sh subset-migrate --yes
./tools/sample-import-6g.sh subset-load --yes
./tools/sample-import-6g.sh promote-subset --yes
./tools/sample-import-6g.sh snapshot-subset --yes
./tools/sample-import-6g.sh compare
```

`compare` 가 등식 1·2 와 음성 대조를 낸다. **하나라도 서지 않으면 `compare` 가 비-0 으로 돌아오고
통과 표식(`compare.ok`)을 쓰지 않으며, `prod-import` 가 그 표식 부재로 거부한다** — 그 멈춤은 사람이
읽어야만 서는 것이 아니다(D-16A0-2).

### 2.2 운영 반입 (운영자 지시 뒤 · **반입 트리의 사본으로**)

이 slice 가 머지·반입된 뒤에만 돈다 — `prod-env.sh` 의 compose 파일 목록은 상대 경로이고 그 뿌리가
스크립트 자리에서 나오므로, 개발 트리에서 부르면 개발 트리의 compose 로 운영 스택을 조립한다.
단계가 그 자리를 단언하고, `_prod_git_sha_match` 가 「반입 트리 == 그 release 의 커밋」까지 본다.

```
/srv/bidvector-v2/tools/sample-import-6g.sh prod-backup --yes
/srv/bidvector-v2/tools/sample-import-6g.sh prod-import --yes
/srv/bidvector-v2/tools/sample-import-6g.sh prod-promote --yes
/srv/bidvector-v2/tools/sample-import-6g.sh prod-verify
```

`prod-import` 는 **부분집합 DB** 를 원천으로 쓴다 — 예행에서 등식을 지난 그 바이트다. 전수 사본을
다시 읽지 않는다. 그래서 **예행의 사본을 반입이 끝날 때까지 지우지 않는다**(`cleanup` 은 그 뒤다).

### 2.3 정리

```
./tools/sample-import-6g.sh cleanup       # 임시 컨테이너·볼륨·네트워크
./tools/sample-import-6g.sh cleanup-work  # 작업 디렉터리(예행 산출·로그)
```

`cleanup-work` 는 운영 백업이 있으면 **거부한다** — 그것이 반입의 유일한 되돌림 원천이다. 지우려면
`--delete-prod-backup` 을 함께 준다.

## 3. 반드시 지키는 넷

### ① dev 원본 볼륨에 postgres 를 띄우지 않는다

원본은 6G 수집의 유일한 사본이다. `copy-prepare` 는 원본을 `:ro` 로 열고 임시 볼륨에 복사하며, 그
사본에서만 postgres 가 돈다. 사본의 `pg_hba.conf` 는 `trust` 로 바뀌므로(이 절차가 dev 자격 값을
다루지 않기 위해서다) **사본은 공개 포트가 없는 `--internal` 네트워크에만** 붙는다.

`--internal` 이 없애는 것은 **인터넷으로 나가는 길**이다. host 의 로컬 프로세스는 그 서브넷 안에서
5432 에 닿을 수 있다 — 그 축의 보호는 「이 자리의 모든 것이 dev 볼륨을 이미 소유한 uid 로 돈다」는
쪽이다.

**사본이 끝났는지는 완료 표식으로 본다.** 볼륨은 복사 **전에** 생기므로 존재만 보면 끊긴 사본 위에
postgres 를 띄운다. 그 반쪽은 보통보다 아프다: 부분집합은 전수 사본에서 적재되므로 행이 빠진 전수
사본은 등식 2a 의 **양변을 함께** 작게 만들고, 그 등식은 구조적으로 그것을 보지 못한다.

### ② 6G 실행 상태 디렉터리의 **원본을 러너에 붙이지 않는다**

승격·스냅숏 러너는 그 디렉터리에 **쓴다** — `SnapshotExtractionRunner` 의 KDoc 이 그것을 선언한다
(「실행 상태 디렉터리는 읽기 전용이 아니다(D-6G-71) — 잠금을 잡고, 원장이 장부보다 앞서 있으면
`state.json` 을 재동기한다」). 자물쇠는 `CREATE|WRITE` 로 열리므로 **읽기 전용 마운트로는 러너가
`UNLOCKABLE`(4)로 거부한다** — 읽기 전용은 선택지가 아니다.

그래서 `runstate-stage` 가 **사본을 뜨고, 컨테이너 안에서 원본과 같은 절대 경로에 붙인다.** 장부의
자리 표식은 `RunStateDirectory.directoryId = sha256(realpath(root))` 이므로 경로가 같으면 표식이
맞는다. 그 단계가 그 등식을 직접 재고 어긋나면 거부한다.

**원본이 그대로인지 확인하는 법**: `runstate-stage` 가 사본을 뜨는 순간 원본의 지문을
`runstate-src.sha256` 에 남기고, `status` 가 **원본 ↔ 그 기준선**을 견준다. 사본과 견주는 줄은 따로
있고 그쪽은 러너가 쓰므로 「다름」이 정상일 수 있다.

### ③ 운영 DB 쓰기 전에 백업 한 번 — 그리고 그 백업이 신선해야 한다

`prod-import` 는 `prod-backup` 의 산출이 없으면 거부하고, **있어도 낡았으면 거부한다**: manifest 가
담은 표별 행 수와 **내용 해시**를 지금 운영의 같은 식과 대조한다(`db-backup.sh` 자신의 측정을
되읽는다 — 둘째 구현을 두지 않는다). 반입이 한 번 거부된 뒤 다음날 재시도하면 그 사이의 수집분이
백업 밖이고, 복원은 그것을 잃는다.

### ④ 운영 쓰기 단계는 `tools/prod-env.sh` 를 지난다

`docker/compose.prod.yaml` 머리말의 규율이다 — 「호출의 단일 출처는 `tools/prod-env.sh` 의
`BIDVECTOR_PROD_COMPOSE` 이고, 반입·되돌림·헬스 스크립트가 모두 그것을 지난다」. `prod-backup`·
`prod-import`·`prod-promote`·`prod-verify` 가 같은 순서를 지난다:

```
source prod-env.sh → 반입 트리 자리 단언 → release 태그·manifest → 이미지 ID · 트리 커밋
→ 금지 JVM 옵션 → 프로젝트 잠금 → 이 slice 의 잠금 → BIDVECTOR_PROD_COMPOSE → 설정 표면
→ 프로젝트 이름 대조 → 일회 컨테이너 잔존 → 접속 이름 → 타이머 사진 → 신호 trap
```

**타이머 사진보다 잠금이 정본이다.** `systemctl is-active` 는 한 순간의 값이고, 네 unit 은 전부
`Type=oneshot RemainAfterExit=no` 라 **도는 동안 `activating`** 이다 — 그래서 술어는 `inactive`·
`failed` 만 통과시키고 그 밖(빈 값 포함) 전부 거부한다. 겹침을 실제로 막는 것은
`_prod_project_lock` 이다: 그것을 쥐면 수집·평가 래퍼가 같은 잠금에서 경합으로 미룬다.

**반입과 승격 사이에는 잠금을 놓는다.** 둘을 한 단계로 묶지 않은 사유 셋 — ① 이 절차의 주된 안전
성질이 「한 번에 한 단계 · 사람이 결과를 읽는다」이고 가장 위험한 두 쓰기를 묶으면 그것이 사라진다
② 두 단계에 걸쳐 flock 을 쥐려면 배경 보유 프로세스가 필요하고 그것은 주인 없는 고아 잠금이라는
새 실패 모양이다 ③ **틈은 막는 것보다 재는 것이 쉽다** — `prod-promote` 가 「반입 집합의 키가 운영에
전부 있는가」를 세므로 그 사이에 무엇이 끼어들었어도 반입의 온전함은 판정된다. 그 계수는 **키의
존재**를 세고 표 전체 행 수를 세지 않으므로, 틈 사이에 수집이 돌아 행이 늘어도 거짓 거부가 없다.

## 4. 조달청 호출이 일어날 수 없는 구성

승격·스냅숏 러너는 **DB 만 읽는다** — 그 배선은 KONEPS 서비스 키 설정을 요구하지 않는다
(`OpeningPromotionWiring`·`SnapshotExtractionWiring` KDoc). 이 절차는 두 겹을 더 둔다.

1. **서비스 키 env 를 주지 않는다.** 운영 단계도 `--env-from-file` 로 `koneps.env` 를 넘기지 않는다
   (수집 래퍼와 다른 점이다 — 이 스크립트에 `--env-from-file` 은 0 건이다).
2. **예행 네트워크는 `--internal`** 이다 — 인터넷으로 나가는 길이 없다.

## 5. 전송은 「계수를 대조한 뒤에만 커밋」한다

**파이프로 직접 흘리지 않는다.** 원천 psql 이 스트리밍 **도중** 실패하면 그 출력은 **행 경계에서**
끊기고(트레일러 없음), 싱크의 binary `COPY FROM STDIN` 은 그 EOF 를 **정상 종료로 받아 부분을
커밋한다** — 실측: 10,000 행 가운데 4,999 행이 커밋됐고 `pipefail` 이 rc 1 을 주었지만 행은 이미
들어가 있었다. `raw_observation` 은 append-only 라 그 행을 지울 수도 없다.

그래서 세 겹이다.

1. **덤프를 파일로 받는다** — 평범한 명령이라 종료 코드가 신뢰된다.
2. **트레일러를 본다** — binary COPY 의 끝 두 바이트는 `ffff` 다.
3. **한 트랜잭션 안에서 계수를 대조한 뒤 커밋한다** — staging 표(`LIKE <표>`)에 적재하고 원천에서
   미리 센 수와 같을 때만 본 표로 `INSERT`. 다르면 `RAISE` 로 전체가 롤백된다.

같은 함수가 예행(전수 → 부분집합)과 운영 반입(부분집합 → 운영)을 모두 한다.

`inserted_at` 보존(D-16A0-3)은 **접속 role 이 표 소유자 권한을 쓸 수 있다**는 전제에 기대므로,
`prod-import` 가 `pg_has_role(current_user, <raw_observation 소유자>, 'USAGE')` 를 직접 단언하고
`prod-verify` 가 반입 뒤 「반입 키의 적재 시각 집계 == 부분집합」으로 다시 본다.

## 6. 보존 정책이 옮긴 행을 언제 건드리는가

보존 분류(`RetentionTableRegistry`)에서 `raw_observation` 은 **마스킹**(파기 아님 — 운영자 결정 A-3,
6G 백테스트 표본 보존이 그 사유다)이고 `notice`·`opening_result`·`opening_reserve_price` 는 **파기**다.
기준 시각은 적재 시각 축(`inserted_at`·`created_at`)이고 창은 2026-11-05 부터 365일이다.

| 표 | 가장 이른 기준 시각 | 365일 창이 닫는 날 |
|---|---|---|
| `raw_observation`(마스킹) | 2026-09-24 | 2027-09-24 |
| `notice`(파기) | 2026-09-24 | 2027-09-24 |
| `opening_result`·`opening_reserve_price`(파기) | 운영 승격 실행일 | 그 날 + 365일 |

**순서 제약 하나**: 마스킹이 먼저 돌면 그 행은 승격의 읽기 질의(`pii_masked_at IS NULL`)에서 **영구히
빠진다.** 승격이 마스킹보다 먼저 돌아야 한다. 오늘 운영에는 보존 러너의 길이 없어
(`bidvector.retention.mode` 가 `docker/**`·`tools/**` 어디에도 없고 타이머도 없다 — `m6-6b3-retention.md`
§2.4 의 판정 축) 그 순서가 저절로 지켜지지만, **보존 cron 을 거는 날에는 이 사실을 먼저 본다.**

## 7. 종료 코드

| 코드 | 뜻 |
|---|---|
| 0 | 그 단계가 끝났다(또는 이미 되어 있어 아무것도 하지 않았다) |
| 2 | 사용법 |
| 3 | 전제 실패 — 아무것도 하지 않았다 |
| 4 | 그 단계 자신의 실패(경합은 아니다) — 로그(`~/.local/bid-vector-m16-16a0/logs/`)를 읽는다 |

`prod-*` 단계는 **경합(미룸)을 4 로** 낸다 — 다른 반입·수집·평가가 잠금을 쥐고 있을 때다. 전제
실패(3)와 가르는 값은 문면이 아니라 `prod-env.sh` 의 `_PROD_LOCK_BUSY` 다.

`prod-promote` 는 승격 러너의 종료 코드를 **열거로** 번역한다 — 그 밖은 통과시키지 않는다.

| 러너 | 단계 | 뜻 |
|---|---|---|
| 0 | 0 | 끝났다 |
| 2 | 5 | INCOMPLETE — 일부가 승격됐을 수 있다(`prod-verify` 로 잰다) |
| 3 | 6 | ALREADY_RUNNING — 다른 프로세스가 실행 상태를 쥐었다. 쓰기 0 |
| 4 | 7 | UNLOCKABLE — 실행 상태 사본의 경로·권한. 쓰기 0 |
| 137·143 | 8 | 일회 컨테이너가 신호로 죽었다. 137 이면 cgroup OOM 이 가장 흔하다(`--promote-mem` 를 올린다). **쓰기가 일어났을 수 있다** |
| 그 밖 | 9 | docker 자신의 실패(125·126·127)이거나 러너의 새 코드. **쓰기 여부는 `prod-verify` 로 잰다** |

## 8. 알려진 제한

1. **힙·한도가 인자다.** 승격의 읽기 어댑터(`JdbcOpeningRawAxisSource`)가 적격 행 전부를 파싱해 들고
   있어 6G 규모에서 큰 힙과 큰 컨테이너 한도를 요구한다. 러너 코드는 이 slice 의 범위 밖이라 고치지
   않고 값을 재어 적었다(`OPEN-16A0-PROMOTE-HEAP`).
2. **일회 컨테이너를 `--user <호스트 uid>` 로 돌린다.** 붙인 실행 상태 디렉터리에 쓰려면 그 자리의
   소유자여야 하는데, 이미지 기본 사용자(10001)로 맞추려면 `chown` 이 **sudo** 를 요구하고 ACL 은
   이 host 에 **`setfacl` 이 없다**(둘 다 실측). 수집 래퍼가 쓰는 group 공유(setgid + `chmod 2770`)는
   그 자리를 운영자가 미리 만들어 둔 덕분이고 이 절차의 자리는 그렇지 않다. **운영자 승인이 필요한
   자리다.**
3. **추첨 번호 축은 canonical 에 실리지 않는다.** 승격 슬롯 선언(`OPENING_PROMOTION_SLOT_AXES`)에
   `DRAW_NUMBER` 개념이 없어 `draw_numbers_*` 네 칸이 전부 비어 있다(실측: 24,000 행 전부 NULL).
   원문에는 그 값이 있다. 표본 자격 판정은 그 부재를 **정상 부재**로 읽으므로
   (`NotObserved → emptySet()`) 자격에는 영향이 없고, 백테스트는 그 값을 원문에서 읽는다.
   `OPEN-16A0-DRAW-NUMBER-SLOT`.
4. **운영 `raw_observation` 은 6G 원문의 부분집합이다.** 반입 집합은 표본 24,000 이 요구하는 것으로
   좁혔고 그 충분성은 등식 2 가 보인다 — 다만 운영에서 **표본 밖 공고까지 쓰는 새 질의**가 생기면
   그 질의의 답은 dev 전수와 다르다.
5. **반입 집합에 열린 공고가 하나 있다**(계약 갱신 ①). 표본 24,000 의 마감은 전부 과거지만 「같은
   번호 다른 차수」로 들어온 공고 하나가 `status=Open`·마감 2027-07 이다. 넣는 것이 계약의 결정이고,
   완료 기준 4a 가 「반입 뒤 후보 수 == 반입 전 + 반입 집합의 열린 공고 수」로 그것을 센다.
   그 공고는 반입 뒤 평가 후보에 들어간다.
6. **운영 preflight 의 전 사슬은 머지·반입 전에는 돌 수 없다** — 스크립트가 반입 트리의 사본이어야
   하고 그 트리는 release 커밋에 고정돼 있다. 그 전까지 확인할 수 있는 것은 자리 단언의 발화와
   `prod-env.sh` 술어들을 따로 부른 결과다(`commands.md` 가 그 둘을 든다).
