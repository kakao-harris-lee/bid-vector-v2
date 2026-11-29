# M16 / backup-hash — 명령과 종료 코드

명령은 저장소 루트에서 돈다. Gradle 은 `~/.local/bin/bv-build.sh ./gradlew --no-daemon …`.
실측 대상은 셋뿐이다 — **버릴 컨테이너** `bkhash-pg`·`bkhash-restore`(`postgres:16.4@sha256:e62f…`,
compose 가 고정한 것과 같은 다이제스트 · 끝에 볼륨까지 지움)와 **16A0 예행 사본**
`m16-16a0-pg-subset`(읽기 질의만 · TEMP 표 0 · 쓰기 0). 운영 DB·운영 컨테이너·`/var/lib/bidvector-v2`·
`/srv`·`/etc`·sudo·조달청 호출 **0**.

합성 표는 `big_payload`(300,000 행 × 약 4 KB — `sum(length(r::text))` 가 1,231,388,895 바이트로
1 GB 한도를 넘는다) · `small_tbl`(10 행) · `order_a`/`order_b`(같은 2,000 행을 오름·내림 순으로 넣어
**물리 순서만** 다르게) · `one_col`·`nully`(한 열 · NULL·빈 문자열·TIMESTAMPTZ·NUMERIC) ·
`shadow`(**`t` 라는 열**을 가진 표) · `empty_tbl`.

## RED — 지금 스크립트가 운영과 같은 문면으로 죽는다

| 자리 | 명령 | exit | 핵심 결과 |
|---|---|---|---|
| 예행 사본(읽기) | 옛 꼴 질의(`string_agg(r::text …)`)를 `raw_observation` 에 | 3 | `ERROR: out of memory / Cannot enlarge string buffer containing 1073739854 bytes` — 운영 반입이 멈춘 그 문면 · 25 초 |
| 버릴 컨테이너 | `./tools/db-backup.sh bkhash-pg <out>` (base `10339dfd5`) | 1 | 같은 오류 → `jq: invalid JSON text passed to --argjson` → `manifest 조립 실패` · 18 초 · **0 바이트 manifest 가 담긴 「반쯤 실패한 백업」 디렉터리를 남긴다** |
| 버릴 컨테이너 | 옛 꼴의 **수식 없는 별칭**을 `t` 열이 있는 표에 | 0 | 지문이 `a879d2e5…` — 그 값이 **`'same'`·`'same2'` 두 줄만의** 셸 지문과 **같다**(id 열이 지문 밖이다) |

## 완료 기준 1 — 1 GB 를 넘는 표에서 백업이 선다

| 명령 | exit | 핵심 결과 |
|---|---|---|
| 예행 사본에 **스크립트의 지문 질의 그대로**(`_table_digest_select raw_observation` 를 파일에서 뽑아 실행, 읽기 전용) | 0 | `3151982 · fe69b3f0…9edf · 묶음 256 · 최대 묶음 12,663 행` · 22.7 초 |
| `./tools/db-backup.sh bkhash-pg <out> restore_2` | 0 | 14.1 초 · `digestForms.tableContent = sha256-rows-hex2bucket/1` · `big_payload` 지문 `8ee7ad00…` |
| `./tools/db-restore.sh <out> bkhash-restore <image> restored_big bkhash-run` | 0 | 22.0 초 · 복원된 `big_payload` **300,000 행** · 복원본을 다시 재어 원본 manifest 와 `--compare` → **0**(어긋난 측정 0) |

**전행 참조를 `row(t.*)` 로 바꿔도 지문 값이 그대로다**(그래서 꼴 판 번호를 올리지 않았다):
행 텍스트가 한 열·NULL·빈 문자열·TIMESTAMPTZ·NUMERIC 표에서 **바이트 동일**(`count(*) filter (where
t::text <> row(t.*)::text)` 가 전부 0) · 예행 사본 `raw_observation` 3,151,982 행의 지문이 같은
`fe69b3f0…` · 합성 `big_payload` 의 지문이 앞 라운드와 같은 `8ee7ad00…` · `small_tbl` 등 기존 값 동일.
`t` 열을 가진 표에서는 **달라진다**(위 RED 셋째 줄) — 그것이 이 변경이 닫은 자리다.

**결정성·순서 무관함**(예행 사본 3,151,982 행): 기본 계획(`Workers Launched: 4`) ·
`max_parallel_workers_per_gather=0`(63 초) · `materialized`(22.7 초) 세 계획이 **같은 지문**. 같은 내용을
역순으로 넣은 `order_a`/`order_b` 의 `contentDigest` 가 같다. 두 번 돌린 같은 질의도 같다.

**소요·메모리**(D-4): 위 22.7 초 · 질의 도중 `docker stats` 한 점 = `3.889GiB / 21.5GiB`(**컨테이너 전체 ·
2 GB 표의 페이지 캐시 포함**이라 백엔드 사용량이 아니다). 서버측 상한은 `EXPLAIN (ANALYZE)` 가 낸다 —
`GroupAggregate` + `Sort Method: external merge Disk: 240616kB`(work_mem 로 묶이고 디스크로 흘린다) ·
가장 긴 단일 문자열은 묶음 하나 = 12,663 × 65 B ≈ 823 KB. 백업은 반입 **앞** 단계이고 compose 의
`--wait-timeout` 아래가 아니다 — 그 상한과 부딪치지 않는다.

## 완료 기준 2 — 음성 대조와 꼴 구분

`--compare` 의 코드는 **0 일치 · 1 어긋남 · 3 판정 불가(모르는 꼴) · 4 비교 불가**다.

| 대조 | exit | 핵심 결과 |
|---|---|---|
| 양성 — 같은 manifest 끼리 | 0 | `등식 일치 — 어긋난 측정 0` |
| **한 칸 변이** — 한 행의 한 칸 | 1 | `등식 어긋남: … / contentDigest` · **행 수는 그대로** |
| 그 칸을 되돌림 | 0 | 지문이 돌아온다(지문이 내용의 함수다) |
| 행 하나 삭제 / 행 하나 추가 | 1 / 1 | `contentDigest` 어긋남 · 원상 복구하면 0 |
| **옛 꼴 ↔ 새 꼴**(옛 꼴 manifest 를 **열거**로 지음) | **4** | `비교 불가 — 표 내용 지문의 꼴이 다르다(원본 'sha256-wholetable/0' · 복원본 'sha256-rows-hex2bucket/1')` |
| 옛 꼴 + **행 수** 변조 | 1 | `등식 어긋남: tables / big_payload / rows` — 어긋남이 비교 불가를 이긴다(그 가지가 행 수를 여전히 잰다) |
| 옛 꼴 + **시퀀스** 변조 | 1 | `등식 어긋남: sequences / tampered` |
| 옛 꼴 ↔ 옛 꼴 | 0 | 부재가 같은 이름으로 기본값이 되어 등식으로 재어진다 |
| **모르는 꼴**(`…/9`) ↔ 새 꼴 · 그 역방향 · 아무 글자 | **3 · 3 · 3** | `표 내용 지문 꼴 '…' 을 이 스크립트가 모른다 — 판정이 서지 않는다(아는 꼴: …). 그 백업을 뜬 release 의 checkout 에서 복원·대조한다` |
| 모르는 꼴 백업 한 벌의 **전 복원** | **3** | 같은 문면 · 그런데 복원된 DB 의 행 수는 맞다(**데이터는 들어갔고 선 것은 판정이다**) |
| **옛 꼴 백업 한 벌의 전 복원**(운영에 보존된 백업이 이 꼴이다) | **0** | `복원 완료 — 측정 10가지 일치. 표 내용 지문은 재지 않았다 …` · 1.23 GB 표를 담은 벌에서도 같다 |

무시 목록 축(앞 slice 가 세운 「판정이 아무것도 재지 않는 초록」 계열)도 **두 꼴 모두에서** 잰다 —
`flywayHistory` 를 무시하고 ⓐ 차이 없음 ⓑ 이력만 변조 ⓒ **시퀀스 변조**: 같은 꼴에서 `0 · 0 · 1`,
꼴이 다를 때 `4 · 4 · 1`. ⓒ 가 1 이므로 무시 목록이 전 측정을 삼키지 않는다.

### 골든 벡터 — 계산이 그 꼴인가

리허설 6 절이 탐침 표(고정 7 행 · **섞어 넣음** · 묶음을 공유하는 한 쌍 · 중복 한 쌍)의
`contentDigest` 를 **셸 도구로 따로 접은 값**과 등식으로 맞춘다(변이 전·후 두 번 · 두 값이 서로
다름도 단언). 유도는 꼴의 정의를 그대로 따라간다 — 행 `::text` → `sha256` → hex 앞 두 자 묶음 →
묶음 안을 `LC_ALL=C` 정렬해 개행으로 이어 `sha256` → `묶음 행수 묶음지문` 줄을 묶음 키 순으로
이어 `sha256`. 유도 명령(그 절의 `_golden_table_digest` 를 파일에서 뽑아 실행):

```
_golden_table_digest '(1,a)' '(36,v)' '(3,c)' '(3,c)' '(2,b)' '(5,e)' '(6,f)'
_golden_table_digest '(1,a)' '(36,v)' '(3,c)' '(3,c)' '(2,B)' '(5,e)' '(6,f)'
```

양변 가운데 하나가 SQL 이 아니므로 「양변을 같은 스크립트가 잰다」가 여기서 깨진다. 같은 유도를
`small_tbl`(10 행)과 `shadow`(2 행)에도 돌려 **스크립트의 SQL 지문과 같은 값**을 확인했다.

### 변이 — 게이트가 그 값을 실제로 잠그는가

전부 커밋 뒤 **바꿔치우기**이고 `git diff --numstat` 이 **1/1 또는 2/2**(더하기만 한 변이가 아니다 ·
옛 꼴 복귀는 함수 본문 교체라 5/16), 되돌린 뒤 `git status --porcelain` 빈 출력.

| 변이(바꿔치움) | 리허설 6 절 | 잡은 단언 |
|---|---|---|
| 계산을 **옛 꼴**로(표 전체 `string_agg` · 꼴 이름 유지) | **1** | ④ 골든 — `탐침 표의 지문이 골든 값과 다르다` |
| 묶음 키를 `'00'` 으로 고정 | **1** | ④ 골든 |
| 묶음 키를 **`ctid`** 에서(물리 위치) | **1** | ④ 골든 |
| 행 지문을 **상수**로 | **1** | ④ 골든 |
| `_tables_json` 의 마지막 **투영 제거**(manifest 에 묶음 칸이 실린다) | **1** | ② 옛 꼴 대조 — `비교 불가(4)가 아니라 코드 1` |
| **아는 꼴 열거** 검사 제거 | **1** | ② 모르는 꼴 — `판정 불가(3)가 아니라 코드 4` |
| 묶음 상한을 100 행으로 | — | 백업이 **1** 로 선다 + 사유 한 줄 · **파일 0**(덤프 앞에서 섰다 · 출력 디렉터리는 빈 채로 남는다) |
| 통제군(변이 없음) | **0** | — |

**사각이었음의 쌍**(이 라운드가 닫은 것): ⓐ 위 네 계산 변이는 **앞 판의 6 절에서 전부 초록**이었다
(꼴 이름끼리의 등식은 문자열 비교다) — 그 가운데 `ctid` 변이는 그 상태에서 같은 내용 역순 두 표의
지문을 갈라 **모든 운영 복원을 거짓 어긋남으로** 만든다. ⓑ 투영 제거 변이는 **옛 꼴 manifest 를
더하기식 개명으로 지을 때 초록**이고 열거로 지으면 붉는다(두 꼴을 각각 돌려 확인).

리허설 6 절은 compose 환경·앱 이미지가 필요한 전건 리허설을 로컬에서 돌릴 수 없으므로, **그 절의
줄을 파일에서 뽑아**(`sed -n '/^# ---- 6\. /,/^echo "== 리허설 통과/p'` + 같은 파일의
`_die`·`_step`·`_tgt_psql`) 버릴 컨테이너의 `restore_2` 에 그대로 돌렸다.

## acceptance

| 명령 | exit | 핵심 결과 |
|---|---|---|
| `bash -n tools/db-backup.sh tools/db-restore.sh tools/db-rehearsal.sh` | 0 | — |
| `./tools/prod-guards-check.sh` | 0 | `통과 828 · 어긋남 0`(이 스크립트에 백업 절이 없다 — in_scope 의 「해당 절이 있으면」이 N/A) |
| 리허설 6 절 재현(위 하네스 · main 병합 뒤 · 1.23 GB 표 포함) | 0 | `_step` 세 줄 — 꼴·옛 꼴 4·행 수 1·모르는 꼴 3 / 골든 등식 / 한 칸 변이 1 · 42 초 |
| `bv-build.sh ./gradlew --no-daemon check --continue` (main 병합 뒤 전건) | 0 | `BUILD SUCCESSFUL in 37m 8s` · `FAILED` 0 · 433 task(176 실행 · 40 cache · 217 up-to-date) · `:leakPatternGate` **실행**(접미 없음) |
| 같은 명령, **마지막 산출물 커밋**에서 증분 | 0 | `BUILD SUCCESSFUL in 21s` · `FAILED` 0 · 424 task(35 실행) · `:leakPatternGate` **실행** — 앞 전건 뒤에 주석 두 줄만 바뀌었고 그 게이트가 그 트리에서 다시 돌았다 |
| (CI) container job 의 백업·복원 예행 step | **미실행** | 로컬에서 서지 않는다 — compose 환경·`bidvector/app:local` 이미지·S-23b 쓰기 왕복이 전제다. 위 6 절 재현과 등식 왕복이 대신 서고, **그 step 의 정본은 PR CI** 다 |
| 비밀값 참조 스캔 | — | 매치 집합이 **원천과 바이트 동일**(줄 번호를 지운 뒤 `comm` — 더한 것 0 · 지운 것 0). Telegram id·사업자 정보 육안 0 |

**마지막 HEAD 의 게이트 결과 정본은 이 문서가 아니다** — evidence 를 고치는 커밋은 자기 post-state 를
담을 수 없으므로, 그 HEAD 의 `check` 는 **verifier 와 완료 보고**가 정본이다(`evidence-pack` 규격).

## 호환 — in_scope 밖 소비자

`tools/sample-import-6g.sh` 의 `_prod_backup_fresh_or_die` 는 manifest 의 **옛 칸 이름**을 읽는다.
그 스크립트의 python 한 줄을 새 꼴 manifest 에 그대로 돌린 실측: `rows → 10` · `contentSha256 → ?` ·
`contentDigest → f573…`. `?` 는 그 스크립트에서 `_die … 3`(「측정을 읽지 못했다 — 신선도를 판정할 수
없다」)로 가고 **「백업을 치우고 다시」로 가지 않는다**(fail-closed). 그 파일이 manifest 에서 읽는 자리는
전수 둘(행 수·내용 해시)과 `-f manifest.json` 존재 검사뿐이다 — 고치지 않았고(in_scope 밖)
`OPEN-M16-BACKUP-FRESHNESS-FORM` 으로 등재했다.

## main 병합

`889862fd9`(#216 머지)를 수정 뒤에 병합했다 — 겹치는 in_scope 파일은 `docs/discovery/capability-map.md`
하나다. 합집합 확인: 줄 수 산술이 닫힌다(`base + (main−base) + (내−base)` = 병합본) · main 이 그 파일에
더한 **17 줄 전부**가 병합본에 있다(`grep -F` 줄 단위) · 내 OPEN 둘이 각 1 회 · 병합 커밋의 부모 둘.
rollback 원천을 그 SHA 로 옮겼다(rollback.md — 셋째 단언과 「내 표지 0 · 남의 표지 보존」 계수 포함).

## 정리

`docker rm -f -v bkhash-pg bkhash-restore` — 이 레인이 만든 것은 이름에 `bkhash` 가 든 둘뿐이고
볼륨까지 지운다. 디스크 여유는 시작 전 475 GB(`df -h /var/lib/docker`), 합성 표는 TOAST 압축으로
디스크 35 MB.
