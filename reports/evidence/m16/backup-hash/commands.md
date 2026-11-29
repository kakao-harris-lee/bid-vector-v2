# M16 / backup-hash — 명령과 종료 코드

명령은 저장소 루트에서 돈다. Gradle 은 `~/.local/bin/bv-build.sh ./gradlew --no-daemon …`.
실측 대상은 셋뿐이다 — **버릴 컨테이너** `bkhash-pg`·`bkhash-restore`(`postgres:16.4@sha256:e62f…`,
compose 가 고정한 것과 같은 다이제스트 · 끝에 볼륨까지 지움)와 **16A0 예행 사본**
`m16-16a0-pg-subset`(읽기 질의만 · TEMP 표 0 · 쓰기 0). 운영 DB·운영 컨테이너·`/var/lib/bidvector-v2`·
`/srv`·`/etc`·sudo·조달청 호출 **0**.

합성 표는 `big_payload`(300,000 행 × 약 4 KB — `sum(length(r::text))` 가 1,231,388,895 바이트로
1 GB 한도를 넘는다) · `small_tbl`(10 행, 한 칸 변이용) · `order_a`/`order_b`(같은 2,000 행을 오름·내림
순으로 넣어 **물리 순서만** 다르게) · `empty_tbl`(빈 표의 `empty` 가지).

## RED — 지금 스크립트가 운영과 같은 문면으로 죽는다

| 자리 | 명령 | exit | 핵심 결과 |
|---|---|---|---|
| 예행 사본(읽기) | 옛 꼴 질의(`string_agg(r::text …)`)를 `raw_observation` 에 | 3 | `ERROR: out of memory / Cannot enlarge string buffer containing 1073739854 bytes` — 운영 반입이 멈춘 그 문면 · 25 초 |
| 버릴 컨테이너 | `./tools/db-backup.sh bkhash-pg <out>` (base `ac98714a9`) | 1 | 같은 오류 → `jq: invalid JSON text passed to --argjson` → `manifest 조립 실패` · 18 초 · **0 바이트 manifest 가 담긴 「반쯤 실패한 백업」 디렉터리를 남긴다** |

## 완료 기준 1 — 1 GB 를 넘는 표에서 백업이 선다

| 명령 | exit | 핵심 결과 |
|---|---|---|
| 예행 사본에 **스크립트의 지문 질의 그대로**(`_table_digest_select raw_observation` 를 파일에서 뽑아 실행, 읽기 전용) | 0 | `3151982 · fe69b3f0…9edf · 묶음 256 · 최대 묶음 12,663 행` · 22.7 초 |
| `./tools/db-backup.sh bkhash-pg <out>` | 0 | `표 5 · 역할 1` · 13.8 초 · `digestForms.tableContent = sha256-rows-hex2bucket/1` |
| `./tools/db-restore.sh <out> bkhash-restore <image> restored_1 bkhash-run` | 0 | `복원 완료 — 측정 10가지 전부 일치` · 23.5 초 |

**결정성·순서 무관함**(예행 사본 3,151,982 행): 기본 계획(`Workers Launched: 4`) · `max_parallel_workers_per_gather=0`
(63 초) · `materialized`(22.7 초) 세 계획이 **같은 지문**. 같은 내용을 역순으로 넣은 `order_a`/`order_b` 의
`contentDigest` 가 같다(manifest 에서 두 값 대조). 두 번 돌린 같은 질의도 같다.

**소요·메모리**(D-4): 위 22.7 초 · 질의 도중 `docker stats` 한 점 = `3.889GiB / 21.5GiB`(**컨테이너 전체 ·
2 GB 표의 페이지 캐시 포함**이라 백엔드 사용량이 아니다). 서버측 상한은 `EXPLAIN (ANALYZE)` 가 낸다 —
`GroupAggregate` + `Sort Method: external merge Disk: 240616kB`(work_mem 로 묶이고 디스크로 흘린다) ·
가장 긴 단일 문자열은 묶음 하나 = 12,663 × 65 B ≈ 823 KB. 백업은 반입 **앞** 단계이고 compose 의
`--wait-timeout` 아래가 아니다 — 그 상한과 부딪치지 않는다.

## 완료 기준 2 — 음성 대조와 옛 꼴 한 판

`--compare` 의 코드는 **0 일치 · 1 어긋남 · 4 비교 불가**다. 변이는 전부 커밋 뒤 **바꿔치우기**이고
`git diff --numstat` 이 **1/1**(더하기만 한 변이가 아니다), 되돌린 뒤 `git status --porcelain` 0 줄.

| 대조 | exit | 핵심 결과 |
|---|---|---|
| 양성 — 같은 manifest 끼리 | 0 | `등식 일치 — 어긋난 측정 0` |
| **한 칸 변이** — `small_tbl` 한 행의 한 칸 | 1 | `등식 어긋남: tables / small_tbl / contentDigest` · **행 수는 10 그대로** |
| 그 칸을 되돌림 | 0 | 지문이 돌아온다(지문이 내용의 함수다) |
| 행 하나 삭제 | 1 | `contentDigest` 어긋남 |
| 행 하나 추가 | 1 | `contentDigest` 어긋남 |
| 원상 복구 | 0 | 어긋난 측정 0 |
| **옛 꼴 ↔ 새 꼴** | **4** | `비교 불가 — 표 내용 지문의 꼴이 다르다(원본 'sha256-wholetable/0' · 복원본 'sha256-rows-hex2bucket/1')` |
| 옛 꼴 + **행 수** 변조 | 1 | `등식 어긋남: tables / big_payload / rows` — 어긋남이 비교 불가를 이긴다(그 가지가 행 수를 여전히 잰다) |
| 옛 꼴 + **시퀀스** 변조 | 1 | `등식 어긋남: sequences / tampered` |
| 옛 꼴 ↔ 옛 꼴 | 0 | 부재가 같은 이름으로 기본값이 되어 등식으로 재어진다 |
| **옛 꼴 백업 한 벌의 전 복원**(운영에 보존된 백업이 이 꼴이다) | **0** | `복원 완료 — 측정 10가지 일치. 표 내용 지문은 재지 않았다 …` + 복원된 DB 의 실제 행 수 확인(`big_payload 300000`) |

무시 목록 축(앞 slice 가 세운 「판정이 아무것도 재지 않는 초록」 계열)도 **두 꼴 모두에서** 잰다 —
`flywayHistory` 를 무시하고 ⓐ 차이 없음 ⓑ 이력만 변조 ⓒ **시퀀스 변조**: 같은 꼴에서 `0 · 0 · 1`,
꼴이 다를 때 `4 · 4 · 1`. ⓒ 가 1 이므로 무시 목록이 전 측정을 삼키지 않는다.

### 변이 — 게이트가 그 값을 실제로 잠그는가

| 변이(바꿔치움) | 기존 등식 | 리허설 6 절 | 잡은 단언 |
|---|---|---|---|
| 지문 꼴 이름을 다른 판으로(`db-backup.sh`) | 초록(백업도 선다) | **1** | 꼴 이름 단언 — `'…/9' 이다 — '…/1' 이어야 한다` |
| 내용 지문을 **상수**로(`db-backup.sh`) | **초록 — `등식 일치 — 어긋난 측정 0`** | **1** | 한 칸 변이 — `어긋남(1)이 아니라 코드 0 … 내용 지문이 아무것도 재지 않는다` |
| 꼴 가르기 제거(언제나 그대로 비교, `db-restore.sh`) | — | **1** | 옛 꼴 대조 — `비교 불가(4)가 아니라 코드 1` |
| 꼴이 다르면 비교를 **건너뛰고** 4(`db-restore.sh`) | — | **1** | 행 수 변조 — `어긋남(1)이 아니라 코드 4 … 비교 불가 가지가 행 수를 재지 않는다` |
| 묶음 상한을 100 행으로(`db-backup.sh`) | — | — | 백업이 **1** 로 선다 + 산출물 0(덤프 앞에서 섰다) |
| 통제군(변이 없음) | 0 | **0** | — |

리허설 6 절은 compose 환경·앱 이미지가 필요한 전건 리허설을 로컬에서 돌릴 수 없으므로, **그 절의 줄을
파일에서 뽑아**(`sed -n '/^# ---- 6\./,/^echo "== 리허설 통과/p'` + 같은 파일의 `_die`·`_step`·`_tgt_psql`)
`bkhash-restore` 의 `restore_2` 에 그대로 돌렸다. 통제군은 `-- db-rehearsal: 지문 꼴 … · 옛 꼴 대조 비교
불가(4) · 그 가지에서 행 수 변조는 어긋남(1)` 과 `-- db-rehearsal: 한 칸 변이 — 행 수 3 그대로인데
contentDigest 가 어긋난다(1)` 두 줄을 내고 exit 0.

## acceptance

| 명령 | exit | 핵심 결과 |
|---|---|---|
| `bash -n tools/db-backup.sh tools/db-restore.sh tools/db-rehearsal.sh` | 0 | — |
| `./tools/prod-guards-check.sh` | 0 | `통과 828 · 어긋남 0`(이 스크립트에 백업 절이 없다 — in_scope 의 「해당 절이 있으면」이 N/A) |
| `bv-build.sh ./gradlew --no-daemon check --continue` (1 회차) | **1** | `FAILED` 는 넷의 `cpdReportPresenceGate`(+Observed)뿐 — `PMD CPD 리포트가 잴 소스보다 낡았다`(`OPEN-CPD-GATE-RENAME-BYPASS`). 이 slice 의 diff 에 Kotlin 소스가 **0** 이고 리포트는 전날 20:12~20:14 산물이다 — 공유 워킹트리의 로컬 전용 상태다. `:leakPatternGate` 는 **실행**(접미 없음)되고 통과 |
| 낡은 리포트 넷을 지우고 재실행(`<모듈>/build/reports/cpd/*.xml` — build 산출물만) | **0** | `BUILD SUCCESSFUL` · `FAILED` 0 · 424 task(34 실행 · 8 cache) |
| (CI) container job 의 백업·복원 예행 step | **미실행** | 로컬에서 서지 않는다 — compose 환경·`bidvector/app:local` 이미지·S-23b 쓰기 왕복이 전제다. 위 「리허설 6 절」 실측과 등식 왕복이 대신 서고, **그 step 의 정본은 PR CI** 다 |
| 비밀값 참조 스캔 | — | 매치 집합이 **base 와 바이트 동일**(13 줄 · HEAD 에만 있는 것 0 · base 에만 있는 것 0 — 줄 번호를 지운 뒤 `comm`). 내 줄이 더한 매치가 없다. Telegram id·사업자 정보 육안 0 |

**마지막 HEAD 의 게이트 결과 정본은 이 문서가 아니다** — evidence 를 고치는 커밋은 자기 post-state 를
담을 수 없으므로, 그 HEAD 의 `check` 는 **verifier 와 완료 보고**가 정본이다(`evidence-pack` 규격).

## 호환 — in_scope 밖 소비자

`tools/sample-import-6g.sh` 의 `_prod_backup_fresh_or_die` 는 manifest 의 **옛 칸 이름**을 읽는다.
그 스크립트의 python 한 줄을 새 꼴 manifest 에 그대로 돌린 실측: `rows → 10` · `contentSha256 → ?` ·
`contentDigest → f573…`. `?` 는 그 스크립트에서 `_die … 3`(「측정을 읽지 못했다 — 신선도를 판정할 수
없다」)로 가고 **「백업을 치우고 다시」로 가지 않는다**(fail-closed). 그 파일이 manifest 에서 읽는 자리는
전수 둘(행 수·내용 해시)과 `-f manifest.json` 존재 검사뿐이다 — 고치지 않았고(in_scope 밖)
`OPEN-M16-BACKUP-FRESHNESS-FORM` 으로 등재했다.

## 정리

`docker rm -f -v bkhash-pg bkhash-restore` — 이 레인이 만든 것은 이름에 `bkhash` 가 든 둘뿐이고
볼륨까지 지운다. 디스크 여유는 시작 전 475 GB(`df -h /var/lib/docker`), 합성 표는 TOAST 압축으로
디스크 35 MB.
