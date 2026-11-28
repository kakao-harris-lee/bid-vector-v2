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
| release 이미지 | `bidvector/app:<태그>` 가 host 에 있다(내려받지 않는다) | 단계가 거부한다 |
| 운영 판 | flyway 30 | `prod-import` 가 거부한다 |
| 운영 타이머 | 수집·평가 커밋·훑기·relay 가 `inactive` | `prod-import`·`prod-promote` 가 거부한다 |
| host 자원 | available ≥ 6GB · swap 여유 ≥ 2GB · 타이머 창 밖 | 모든 무거운 단계가 거부한다 |

**힙**: 승격 러너는 승격 축의 적격 행 **전부**를 메모리에 올린다. 6G 규모에서 기본값으로는
`OutOfMemoryError` 로 죽는다 — 단계의 기본 힙은 `12g` 이고 `--heap` 으로 바꾼다. 실측값은
`commands.md` 가 든다.

## 2. 순서

### 2.1 예행 (운영 DB 쓰기 0)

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

`compare` 가 등식 1·2 를 낸다. **등식 2 가 깨지면 멈춘다** — 반입 집합이 부족하다는 뜻이고, 처방은
집합을 넓히는 것이지 등식을 접는 것이 아니다(D-16A0-2).

### 2.2 운영 반입 (운영자 지시 뒤)

```
./tools/sample-import-6g.sh prod-backup --yes
./tools/sample-import-6g.sh prod-import --yes
./tools/sample-import-6g.sh prod-promote --yes
./tools/sample-import-6g.sh prod-verify
```

`prod-import` 는 **부분집합 DB** 를 원천으로 쓴다 — 예행에서 등식을 지난 그 바이트다. 전수 사본을
다시 읽지 않는다. 그래서 **예행의 사본을 반입이 끝날 때까지 지우지 않는다**(`cleanup` 은 그 뒤다).

### 2.3 정리

```
./tools/sample-import-6g.sh cleanup       # 임시 컨테이너·볼륨·네트워크
./tools/sample-import-6g.sh cleanup-work  # 작업 디렉터리(예행 산출·로그·백업)
```

`cleanup-work` 는 `prod-backup` 의 산출도 지운다 — 되돌림의 원천이므로 **되돌릴 필요가 없다고 판단한
뒤에만** 돈다.

## 3. 반드시 지키는 셋

### ① dev 원본 볼륨에 postgres 를 띄우지 않는다

원본은 6G 수집의 유일한 사본이다. `copy-prepare` 는 원본을 `:ro` 로 열고 임시 볼륨에 복사하며, 그
사본에서만 postgres 가 돈다. 사본의 `pg_hba.conf` 는 `trust` 로 바뀌므로(이 절차가 dev 자격 값을
다루지 않기 위해서다) **사본은 공개 포트가 없는 `--internal` 네트워크에만** 붙는다.

### ② 6G 실행 상태 디렉터리의 **원본을 러너에 붙이지 않는다**

승격·스냅숏 러너는 그 디렉터리에 **쓴다** — `SnapshotExtractionRunner` 의 KDoc 이 그것을 선언한다
(「실행 상태 디렉터리는 읽기 전용이 아니다(D-6G-71) — 잠금을 잡고, 원장이 장부보다 앞서 있으면
`state.json` 을 재동기한다」). 자물쇠는 `CREATE|WRITE` 로 열리므로 **읽기 전용 마운트로는 러너가
`UNLOCKABLE`(4)로 거부한다** — 읽기 전용은 선택지가 아니다.

그래서 `runstate-stage` 가 **사본을 뜨고, 컨테이너 안에서 원본과 같은 절대 경로에 붙인다.** 장부의
자리 표식은 `RunStateDirectory.directoryId = sha256(realpath(root))` 이므로 경로가 같으면 표식이
맞는다. 그 단계가 그 등식을 직접 재고 어긋나면 거부한다. 다른 경로에 붙이면 러너가 기동에서
「실행 상태 장부가 다른 자리에서 왔다」로 거부한다.

원본이 그대로인지 확인하는 법: `status` 가 네 파일의 sha256 을 원본과 대조해 낸다.

### ③ 운영 DB 쓰기 전에 백업 한 번

`prod-import` 는 `prod-backup` 의 산출(`manifest.json`)이 없으면 거부한다. 되돌림은 그 백업의
복원이고 절차는 `rollback.md` 와 `tools/db-restore.sh` 다.

## 4. 조달청 호출이 일어날 수 없는 구성

승격·스냅숏 러너는 **DB 만 읽는다** — 그 배선은 KONEPS 서비스 키 설정을 요구하지 않는다
(`OpeningPromotionWiring`·`SnapshotExtractionWiring` KDoc). 이 절차는 두 겹을 더 둔다.

1. **서비스 키 env 를 주지 않는다.** 운영 단계도 `--env-from-file` 로 `koneps.env` 를 넘기지 않는다
   (수집 래퍼와 다른 점이다).
2. **예행 네트워크는 `--internal`** 이다 — 밖으로 나가는 길이 없다.

## 5. 보존 정책이 옮긴 행을 언제 건드리는가

보존 분류(`RetentionTableRegistry`)에서 `raw_observation` 은 **마스킹**(파기 아님 — 운영자 결정 A-3,
6G 백테스트 표본 보존이 그 사유다)이고 `notice`·`opening_result`·`opening_reserve_price` 는 **파기**다.
기준 시각은 적재 시각 축(`inserted_at`·`created_at`)이고 창은 2026-11-05 부터 365일이다.

`inserted_at` 은 dev 의 값을 보존한다(D-16A0-3) — 표 소유자로 넣으면 append-only 트리거가 그 값을
덮지 않는다. 그래서 옮긴 원문의 가장 이른 적재 시각이 보존 창의 시작이다.

| 표 | 가장 이른 기준 시각 | 365일 창이 닫는 날 |
|---|---|---|
| `raw_observation`(마스킹) | 2026-09-24 | 2027-09-24 |
| `notice`(파기) | 2026-09-24 | 2027-09-24 |
| `opening_result`·`opening_reserve_price`(파기) | 운영 승격 실행일 | 그 날 + 365일 |

**순서 제약 하나**: 마스킹이 먼저 돌면 그 행은 승격의 읽기 질의(`pii_masked_at IS NULL`)에서 **영구히
빠진다.** 승격이 마스킹보다 먼저 돌아야 한다. 오늘 운영에는 보존 러너의 길이 없어
(`bidvector.retention.mode` 가 `docker/**`·`tools/**` 어디에도 없고 타이머도 없다 — `m6-6b3-retention.md`
§2.4 의 판정 축) 그 순서가 저절로 지켜지지만, **보존 cron 을 거는 날에는 이 사실을 먼저 본다.**

## 6. 종료 코드

| 코드 | 뜻 |
|---|---|
| 0 | 그 단계가 끝났다(또는 이미 되어 있어 아무것도 하지 않았다) |
| 2 | 사용법 |
| 3 | 전제 실패 — 아무것도 하지 않았다 |
| 4 | 그 단계 자신의 실패 — 로그(`~/.local/bid-vector-m16-16a0/logs/`)를 읽는다 |

`prod-promote` 는 승격 러너의 코드를 번역해 낸다: 2 INCOMPLETE · 3 ALREADY_RUNNING(쓰기 0) ·
4 UNLOCKABLE(쓰기 0).

## 7. 알려진 제한

1. **힙이 인자다.** 승격의 읽기 어댑터(`JdbcOpeningRawAxisSource`)가 적격 행 전부를 파싱해 들고 있어
   6G 규모에서 큰 힙을 요구한다. 러너 코드는 이 slice 의 범위 밖이라 고치지 않고 값을 재어 적었다
   (`OPEN-16A0-PROMOTE-HEAP`).
2. **일회 컨테이너를 `--user <호스트 uid>` 로 돌린다.** 붙인 실행 상태 디렉터리에 쓰려면 그 자리의
   소유자여야 하는데, 이미지 기본 사용자(10001)로 맞추려면 `chown` 이 필요하고 이 slice 에는 `sudo`
   가 없다. 수집 래퍼가 쓰는 group 공유(setgid + `chmod 2770`)는 그 자리를 운영자가 미리 만들어 둔
   덕분이고, 이 절차의 자리는 그렇지 않다.
3. **추첨 번호 축은 canonical 에 실리지 않는다.** 승격 슬롯 선언(`OPENING_PROMOTION_SLOT_AXES`)에
   `DRAW_NUMBER` 개념이 없어 `draw_numbers_*` 네 칸이 전부 비어 있다(실측: 24,000 행 전부 NULL).
   원문에는 그 값이 있다. 표본 자격 판정은 그 부재를 **정상 부재**로 읽으므로
   (`NotObserved → emptySet()`) 자격에는 영향이 없고, 백테스트는 그 값을 원문에서 읽는다.
   `OPEN-16A0-DRAW-NUMBER-SLOT`.
4. **운영 `raw_observation` 은 6G 원문의 부분집합이다.** 반입 집합은 표본 24,000 이 요구하는 것으로
   좁혔고 그 충분성은 등식 2 가 보인다 — 다만 운영에서 **표본 밖 공고까지 쓰는 새 질의**가 생기면
   그 질의의 답은 dev 전수와 다르다.
