# M16/16A0 — 실측 (예행 · 2026-11-29)

> 운영 DB 쓰기 **0**. dev 원본 볼륨 변경 **0**. 6G 실행 상태 원본 변경 **0**. 조달청 호출 **0**.
> sudo·systemd 변경 **0**. 단계는 전부 `tools/sample-import-6g.sh` 이고 절차는
> `docs/runbook/m16-6g-sample-import.md` 다. 비밀값 어휘는 축어로 적지 않는다 — 참조형
> `grep -rniE -f config/quality/leak-patterns.txt`.
>
> **이 문서의 수는 명령의 출력이다** — 산문으로 옮겨 적지 않는다. 러너의 끝 줄과 `compare` 의 출력이
> 그 자리다.

## 0. 러너 바이트의 출처

`git diff --name-only 8eca244b5 a4097afec` → `milestone-16.md` **한 줄**. 예행에 건 release 이미지는
그 앞 커밋에서 만들어졌고 둘 사이에 `app/**`·`workflow/**`·`adapters/**`·`procurement/**` 변경이 0 이라
**이미지의 러너는 계약 base 가 빌드할 러너와 같다**. 이미지 사용자 uid/gid 10001 · 진입점 `java -jar`.

## 1. 사본과 판

| 축 | 실측 |
|---|---|
| dev 볼륨 | PostgreSQL 16 · 3.8 GB · 깨끗이 종료되지 않아 사본 첫 기동이 crash recovery 를 한 번 돌았다(손실 WAL 0) |
| dev flyway 최고 판 → 사본 | **17 → 30** · 13 개 전부 `success` · 소요 8 초 |
| V18·V19 산출 | 마스킹 표지 열 · 투영 object CHECK **validated** · append-only 트리거 1 · 미마스킹 행 인덱스 1 |
| 운영 flyway 최고 판 | **30**(같다) |
| 열 집합 차이 | 운영에만 둘(`raw_observation` 마스킹 표지 · `collection_run` 릴리스 식별자, 둘 다 nullable) · dev 에만 **0** |
| dev 행의 운영 제약 위배 | 비-object 투영 0 · 빈 payload·식별자 0 · 차수 형식 위배 0 · 업무 어휘 밖 0 · 금액·하한율 쌍 위배 0 |
| PGDATA 안 완료 표식 | postgres 가 그 표식이 있어도 기동한다(사본 재기동으로 확인 — 표식을 볼륨 안에 두는 설계의 전제) |

## 2. 실행 상태 디렉터리 — 러너가 쓴다

| 축 | 실측 |
|---|---|
| 자리 표식 등식 | `sha256(원본 절대 경로)` == 장부의 `directory_id` — **일치**(그래서 사본을 같은 경로에 붙이면 지난다) |
| 원본 | 러너에 **한 번도 붙이지 않았다**. `runstate-stage` 가 남긴 기준선과 원본이 지금도 같다(`status` 가 그 대조를 든다) |
| 기준선 ↔ 독립 검증 | 네 파일의 sha256 이 verifier 가 따로 적은 값과 **자리까지 같다** |
| 사본(러너가 여러 번 열었다) | 장부 대상 네 파일의 sha256 이 원본과 전부 같음 · 새로 생긴 것은 **자물쇠 하나** |

이 자료에서 실제 쓰기는 자물쇠뿐이었다(원장이 온전해 꼬리 복구·장부 재동기가 발화하지 않았다).
그래도 **읽기 전용 마운트는 선택지가 아니다** — 자물쇠가 `CREATE|WRITE` 로 열리므로 러너가
`UNLOCKABLE` 로 거부한다. 사본을 같은 경로에 붙이는 것이 원본을 보존하는 길이다.

**원본의 검출기는 이제 기준선이다.** 앞 판은 `status` 가 원본 ↔ **사본**을 견줬고, 러너가 사본에
쓰므로 첫 승격 뒤 「다름」이 정상이 되어 그 출력은 원본에 대해 아무것도 말하지 않았다.

## 3. 메모리 — 두 값이 필요하다

**운영 모양을 먼저 쟀다.**

| 축 | 실측 |
|---|---|
| 운영 app 컨테이너의 cgroup 한도 | `docker inspect … .HostConfig.Memory` → **2147483648**(2 GiB) |
| 기본 보간으로 해석된 app `mem_limit` | **2147483648** |
| host 셸 env 로 덮은 뒤 | `BIDVECTOR_APP_MEM_LIMIT=14g` → **15032385536** (덮는다) |
| `docker run --memory 14g` 의 cgroup | `/sys/fs/cgroup/memory.max` → **15032385536** (적용된다) |

**음성 대조 — 운영 기본 한도에서 승격은 설 수 없다.**

| 한도 | 결과 |
|---|---|
| 2 GiB(운영 기본) · 힙 12g | 일회 컨테이너 종료 코드 **137**(= 128+9 SIGKILL · cgroup OOM). 로그는 기동 줄 뒤에서 끊기고 **Java 예외가 없다** — `-XX:+ExitOnOutOfMemoryError` 는 발화하지 못한다. `opening_result` **0 행**(읽기 구간에서 죽는다) |
| 14 GiB · 힙 12g | 통과(§4) |

앞 판의 예행은 `docker run` 에 `--memory` 가 **없어** 이 축을 재지 못했다. 지금은 예행 경로에도 같은
한도를 걸고, `_host_ready` 의 문턱이 그 한도의 함수다(상수 6 GB 가 아니다).

## 4. 등식 1 — 예행 승격의 산출 (**한도 아래에서 다시 쟀다**)

전수 사본(입력이 더 큰 쪽 — 승격 축 적격 행 약 4.1M):

```
opening-promote finished groupsRead=69511 promoted=24000 skippedUnchanged=0 outsideSample=45511
  noUsableAxis=0 rejected=0 unkeyedRows=0 maskedRows=0 expiredRows=0
```

부분집합 사본:

```
opening-promote finished groupsRead=24000 promoted=24000 skippedUnchanged=0 outsideSample=0
  noUsableAxis=0 rejected=0 unkeyedRows=0 maskedRows=0 expiredRows=0
```

스냅숏 추출(전수 / 부분집합 — 표본 쪽 계수가 전부 같고 `outsideSample` 만 다르다):

```
snapshot-extract finished rows=18314 sampleSize=24000 sampledWithoutDetail=5685
  skippedWithoutNotice=0 incompleteAxis=1 unusableRawRows=0 blankNoticeNumber=0 malformedRound=0
  unknownEndpoint=0 fractionalAmounts=519 incompleteAValues=0 outsideSample=64478 bytes=125877368
snapshot-extract finished rows=18314 … outsideSample=1498 bytes=125877368
```

닫힌 항등식이 선다: 24,000 = 18,314 + 5,685 + 0 + 1.

소요(한도 아래): 전수 승격 2분 12초 · 부분집합 승격 2분 43초 · 전수 추출 1분 38초 · 부분집합 추출
1분 22초 · 전송 2분 58초.

## 5. 전송 — 「계수를 대조한 뒤에만 커밋」

**앞 판의 전송은 부분 커밋을 허용했다**(verifier 가 든 축을 내 하네스에서 재현했다). 버릴 postgres:

| 판 | 원천이 스트리밍 도중 행 경계에서 실패 | 바이트 중간 절단 |
|---|---|---|
| 파이프 직결(앞 판) | 끝 2바이트 `7831`(트레일러 없음) · `pipefail` rc **1** · **dst 4,999 행 커밋** | `unexpected EOF` · dst 0 |
| 세 겹(지금) | 트레일러 검사에서 끊기거나, 계수 대조가 `4999 <> 10000` 으로 `RAISE` → rc 3 · **dst 0** | `unexpected EOF` → rc 3 · **dst 0** |

즉 앞 판이 안전했던 것은 **바이트 중간 절단**뿐이고, 원천 실패의 실제 모양인 **행 경계 절단**은
`raw_observation`(append-only — 지울 수 없다)에 부분을 남겼다. 지금은 ① 덤프를 파일로 받아 종료 코드를
신뢰하고 ② 트레일러(`ffff`)를 보고 ③ staging 표에 적재해 **원천에서 미리 센 수와 같을 때만** 본 표로
`INSERT` 한다(한 트랜잭션).

같은 함수가 예행과 운영 반입을 모두 한다. 예행에서 그 기구로 다시 옮긴 결과:

```
transfer[subset-raw]: 3151982 행 — 트레일러 확인 · 계수 대조 뒤 커밋
transfer[subset-notice]: 25498 행 — 트레일러 확인 · 계수 대조 뒤 커밋
```

`inserted_at` 보존 — 전수 사본과 부분집합의 최소 적재 시각이 같고 마스킹 표지는 둘 다 0 이다.
그 전제(접속 role 의 소유자 권한)는 `prod-import` 가 `pg_has_role(…, 'USAGE')` 로 **직접 단언**하고
`prod-verify` 가 반입 뒤 「반입 키의 적재 시각 집계 == 부분집합」으로 다시 본다.

## 6. 부분집합 — 규칙과 크기

규칙은 **승격·스냅숏 코드가 읽는 것에서 유도**했다(스크립트의 `subset-load` 주석이 ⓐ~ⓓ 로 적는다).
표본 해시의 정본은 DB 가 아니라 확정 표본 파일이고, 그 **줄 수가 기대값**이다(상수를 적지 않는다).

**키 식을 Kotlin 에 충실하게 고쳤다.** 앞 판은 공백 런을 `' '` 로 바꿨는데 커널은 `'-'` 이고,
`upper()` 는 로케일을 보는데 커널은 ASCII `a`~`z` 만 올린다. 지금은 `translate` 로 ASCII 만 올리고
`'-'` 로 바꾸며 `btrim` 도 공백류 전부를 깎는다.

| 축 | 실측 |
|---|---|
| 두 식이 다른 키를 내는 원문 행 | **0**(전수 4,314,305 행) |
| 충실식의 표본 양성 대조 | **24,000 / 24,000** |
| 충실식이 만드는 집합 크기 | 옛 식과 같다(표본 항 3,150,484 + 공고 부모 항 1,498 = 3,151,982) |

즉 이 정정은 반입 집합을 바꾸지 않는다.

| 축 | 전수 | 부분집합 |
|---|---|---|
| `raw_observation` 행 | 4,314,305 | **3,151,982** |
| `notice` 행 | 88,478 | **25,498** |
| `raw_observation` 크기 | 3,638 MB | 2,662 MB |

개찰완료 축(2,317,697 행 · 바이트의 큰 쪽)이 전부 표본 공고의 것이라 그 축은 한 행도 줄지 않는다 —
조사 단계의 「1/18 로 줄어든다」 추정은 틀렸다.

## 7. 등식 2 — 부분집합 충분성 (`compare` 의 출력)

```
등식 2a: 같다
  full:   opening_result 24000 a9f0148004c375a493e09943e9b35ea7
          opening_reserve_price 188775 1f75db636aef199f2a2d0cf3058007c4
  subset: opening_result 24000 a9f0148004c375a493e09943e9b35ea7
          opening_reserve_price 188775 1f75db636aef199f2a2d0cf3058007c4
음성 대조: 두 표의 해시가 달라진다 — 등식 2a 는 공허하지 않다
  mutated: opening_result 24000 8103f2aaa3bf9e965306e02de65b10eb
           opening_reserve_price 188775 366d28b762f7cc1dca6efc59b9aa1a2f
등식 2b: rows.jsonl f3a1f427… · sample-list.tsv 791c0d60… · manifest.json a65428e2…(식별자 칸 제외) — 셋 다 같다
```

술어는 행마다 `to_jsonb(행) - 적재시각 - 갱신시각` 의 md5 를 짓고 정렬해 다시 md5 한다. **적재·갱신
시각 두 칸을 빼는 사유**는 DB 가 적재 순간에 찍으므로 두 번의 승격이 같은 값을 낼 수 없다는 것이다
(개정 번호는 빼지 않는다 — 한 행이 두 번 쓰이면 해시가 그것을 본다).

**음성 대조를 바꿔치우기로 고치고 두 표로 넓혔다.** 앞 판은 `opening_result` 하나만 재고 변이가
`jsonb_build_object` 로 키를 **더하는** 꼴이었다. 지금은 `jsonb_set` 으로 **실재하는 열**(`revision`,
두 표에 공통이고 전 행이 1 이라 NULL 분기가 없다)의 값을 바꿔치우고 `opening_reserve_price`(188,775 행)
에도 같은 짝을 둔다.

**`compare` 자신의 음성 대조** — 등식이 깨질 때 멈추는지도 쟀다.

| 판 | 결과 |
|---|---|
| 산출 하나를 치워 등식 2b 를 깬다 | `compare` rc **4** · `compare.ok` **쓰지 않음** |
| 그 상태에서 `prod-import` | rc **3** — 「등식 2 통과 표식이 없다」로 **운영 DB 접촉 전에** 거부 |
| 되돌린 뒤 | `compare` rc 0 · `compare.ok` 있음 |

### 정의상 달라지는 칸

승격 `groupsRead` 69,511 ↔ 24,000 · 승격 `outsideSample` 45,511 ↔ 0 · 추출 `outsideSample`
64,478 ↔ 1,498 · 승격 `maskedRows`·`expiredRows`(표 전체를 세는 칸, 이 자료에서는 둘 다 0).
추출의 남은 1,498 은 유도 ⓒ 가 들인 「같은 번호 다른 차수」 그 수와 같다.

## 8. 운영 쪽 — 읽기만 한 측정

| 축 | 실측 |
|---|---|
| 운영 판 | 30 |
| 운영 타이머 넷 | `Type=oneshot RemainAfterExit=no` · 지금 전부 `inactive` |
| 타이머 술어 | `inactive`·`failed` 만 통과 · `active`·`activating`·`deactivating`·`reloading`·빈 값은 **거부**(격리 시험) |
| `prod-env.sh` 술어 | 반입 트리에서 `_prod_valid_tag`·`_prod_images_match`·`_prod_git_sha_match`·`_prod_jvm_env_log_free`·`_prod_oneoff_residue` **전부 통과** |
| 반입 트리 자리 단언 | 개발 트리에서 `prod-backup` → rc **3** · 운영 DB 접촉 0 |
| `prod-health.sh` | `--public` 만 주면 rc **2**(사용법 — 앞 판은 **언제나** 이 값이었다) · `--env-file` 과 함께 주면 rc **0 · prod-health: OK** |
| 백업 신선도 식 | 운영에서 선다(`db-backup.sh` 의 `measurements.tables.<표>` 와 같은 식 — 행 수 + 내용 해시) |
| 겹침 | 원문 키 0 · 공고 키 0 — 부분집합 전수 키를 실제로 대조해 쟀다 |
| 반입 집합 안의 **열린 공고** | **1 건**(상태 `Open` · 마감 2027-07) — 계약 갱신 ① 이 「넣는다」로 정했고 완료 기준 4a 가 그 수를 센다 |
| 접속 이름 | 해석된 compose 에서 읽고 **값은 찍지 않았다** |

**운영 preflight 의 전 사슬은 머지·반입 전에 돌 수 없다** — 스크립트가 반입 트리의 사본이어야 하고
그 트리는 release 커밋에 고정돼 있다. 위 두 줄(자리 단언의 발화 · 술어들을 따로 부른 결과)이 그
사슬에 대해 지금 잴 수 있는 전부다.

## 9. 리뷰 지적 가운데 **전제가 거짓이던 것**

`opening_result` 에 `participant_count` 열이 **없다**는 지적은 거짓이다 — V4 가 그 열을 더했고
24,000 행 전부 채워져 있으며 첫 행(PK 순)의 값은 NULL 이 아니다. 그래서 앞 판의 음성 대조도
**실재하는 값을 바꿔치우고** 있었다. 다만 같은 지적의 나머지(「`opening_reserve_price` 에는 대조가
아예 없다」)는 참이고 §7 이 그것을 닫았다. 변이 칸을 `revision` 으로 옮긴 것은 두 표에 공통인 열을
쓰기 위해서다.

## 10. acceptance

`bash -n tools/sample-import-6g.sh` — 통과. 큰따옴표 문면 안의 백틱 **0**.

`./gradlew check` 는 이 slice 의 acceptance job 이고 **마지막 HEAD 의 결과 정본은 이 문서가 아니다** —
레인 보고와 PR 조치 코멘트다(evidence 에 결과를 넣으려는 편집이 커밋을 또 낳고 그 커밋이 재실측을
부른다). 이 문서는 **무엇을 돌리는가**만 든다.

## 11. clean tree

술어: `git status --porcelain -- <in_scope 경로 개별 인자>` 가 빈 출력. 양성 대조는 한 파일의 마지막
줄을 **비파괴로 절삭**해 그 술어가 발화하는지 보고 되돌리는 것이다(`checkout --` 를 쓰지 않는다 —
미커밋 산출물을 함께 지운다). 결과는 §10 과 같은 사유로 레인 보고가 든다.
