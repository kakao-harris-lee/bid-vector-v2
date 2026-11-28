# M16/16A0 — 실측 (예행 · 2026-11-29)

> 운영 DB 쓰기 **0**. dev 원본 볼륨 변경 **0**. 6G 실행 상태 원본 변경 **0**. 조달청 호출 **0**.
> sudo·systemd 변경 **0**. 단계는 전부 `tools/sample-import-6g.sh` 이고 절차는
> `docs/runbook/m16-6g-sample-import.md` 다. 비밀값 어휘는 축어로 적지 않는다 — 참조형
> `grep -rniE -f config/quality/leak-patterns.txt`.
>
> **이 문서의 수는 명령의 출력이다** — 산문으로 옮겨 적지 않는다. 러너의 끝 줄과 `compare` 의 출력이
> 그 자리다. 운영 단계의 거동은 **버릴 postgres 로 세운 하네스**에서 쟀다(가짜 운영 DB).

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
| PGDATA 안 완료 표식 | postgres 가 그 표식이 있어도 기동한다(사본 재기동으로 확인) |
| postgres 이미지 | compose 와 **같은 digest** 로 핀했고 그 digest 가 host 에 있다 |

## 2. 실행 상태 디렉터리 — 러너가 쓴다

| 축 | 실측 |
|---|---|
| 자리 표식 등식 | `sha256(원본 절대 경로)` == 장부의 `directory_id` — **일치** |
| 원본 | 러너에 **한 번도 붙이지 않았다**. `sha256sum -c` 로 착수 기준선과 **일치**(네 파일 + 자물쇠) |
| 기준선 ↔ 독립 검증 | 네 파일의 sha256 이 verifier 가 따로 적은 값과 **자리까지 같다** |
| 사본(러너가 여러 번 열었다) | 장부 대상 네 파일이 원본과 같음 · 새로 생긴 것은 **자물쇠 하나** |

**읽기 전용 마운트는 선택지가 아니다** — 자물쇠가 `CREATE|WRITE` 로 열리므로 러너가 `UNLOCKABLE` 로
거부한다. 사본을 같은 경로에 붙이는 것이 원본을 보존하는 길이다.

## 3. 메모리 — 두 값이 필요하다

| 축 | 실측 |
|---|---|
| 운영 app 컨테이너의 cgroup 한도 | **2147483648**(2 GiB) |
| 기본 보간으로 해석된 app `mem_limit` | **2147483648** |
| host 셸 env 로 덮은 뒤 | `BIDVECTOR_APP_MEM_LIMIT=14g` → **15032385536** |
| `docker run --memory 14g` 의 cgroup | **15032385536** |

**음성 대조 — 운영 기본 한도에서 승격은 설 수 없다.**

| 한도 | 결과 |
|---|---|
| 2 GiB · 힙 12g | 종료 코드 **137**(SIGKILL · cgroup OOM) · 로그에 **Java 예외가 없다** · `opening_result` **0 행** |
| 14 GiB · 힙 12g | 통과(§5) |

**JVM 옵션 우선순위**(일회 컨테이너는 서비스의 `JAVA_TOOL_OPTIONS` 도 물려받는다 — 같은 env 를 함께
준 사본 컨테이너에서 쟀다).

| 준 것 | 힙 상한 | 출처 표시 |
|---|---|---|
| `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70` 만 | **10527703040**(≈9.8 GiB = 14 GiB 의 70%) | `{ergonomic}` |
| 거기에 `JDK_JAVA_OPTIONS=-Xmx12g` 를 더함 | **12884901888**(12 GiB) | `{command line}` |

즉 **`-Xmx` 가 이긴다** — 승격이 도는 꼴이 그것이다. 로그 첫 줄에 두 `Picked up …` 이 함께 보인다.

**꼴 검사**: `--heap 14`·`12x` → rc 2 · 한도 ≤ 힙 → rc 2. `--heap 0g` 는 꼴 검사를 지난다(제한 8).

## 4. 전송 — 「계수를 대조한 뒤에만 커밋」

**앞 판의 전송은 부분 커밋을 허용했다.** 버릴 postgres:

| 판 | 원천이 스트리밍 도중 행 경계에서 실패 | 바이트 중간 절단 |
|---|---|---|
| 파이프 직결(앞 판) | 끝 2바이트 `7831`(트레일러 없음) · `pipefail` rc **1** · **dst 4,999 행 커밋** | `unexpected EOF` · dst 0 |
| 세 겹(지금) | 트레일러 검사에서 끊기거나 계수 대조가 `RAISE` → **dst 0** | 거부 → **dst 0** |

즉 앞 판이 안전했던 것은 **바이트 중간 절단**뿐이고, 원천 실패의 실제 모양인 **행 경계 절단**은
`raw_observation`(append-only — 지울 수 없다)에 부분을 남겼다.

**마스킹 전 덤프의 잔존**(하네스 · 서브셸 없이 = 실제 스크립트의 모양):

| 경로 | host `$WORK` | 싱크 컨테이너 `/tmp` | 커밋 |
|---|---|---|---|
| 계수 불일치로 적재 실패 | **0** | **0** | 0 행 |
| 덤프 `docker cp` 실패 | **0** | **0** | — |
| 정상 | **0** | **0** | 전수 |

예행에서 그 기구로 **실제 규모를 다시 옮겼다**:

```
transfer[subset-raw]: 3151982 행 — 트레일러 확인 · 계수 대조 뒤 커밋
transfer[subset-notice]: 25498 행 — 트레일러 확인 · 계수 대조 뒤 커밋
```

소요 2분 55초 · 전송 뒤 두 자리 잔존 **0** · `inserted_at` 보존(두 DB 의 최소 적재 시각 같음 ·
마스킹 표지 0). 그 전제(접속 role 의 소유자 권한)는 `prod-import` 가 `pg_has_role(…,'USAGE')` 로
**직접 단언**하고 `prod-verify` 의 4d 가 반입 뒤 다시 본다.

## 5. 등식 1 — 예행 승격의 산출 (한도 아래 · 새 전송 기구로 재적재한 사본에서)

```
전수   opening-promote finished groupsRead=69511 promoted=24000 skippedUnchanged=0 outsideSample=45511
         noUsableAxis=0 rejected=0 unkeyedRows=0 maskedRows=0 expiredRows=0
부분집합 opening-promote finished groupsRead=24000 promoted=24000 skippedUnchanged=0 outsideSample=0
         noUsableAxis=0 rejected=0 unkeyedRows=0 maskedRows=0 expiredRows=0
전수   snapshot-extract finished rows=18314 sampleSize=24000 sampledWithoutDetail=5685
         skippedWithoutNotice=0 incompleteAxis=1 unusableRawRows=0 fractionalAmounts=519
         incompleteAValues=0 outsideSample=64478 bytes=125877368
부분집합 snapshot-extract finished rows=18314 … outsideSample=1498 bytes=125877368
```

닫힌 항등식: 24,000 = 18,314 + 5,685 + 0 + 1.
소요: 전수 승격 2분 12초 · 부분집합 승격 3분 02초 · 전수 추출 1분 38초 · 부분집합 추출 1분 22초.

## 6. 부분집합 — 규칙과 크기

규칙은 **승격·스냅숏 코드가 읽는 것에서 유도**했다(스크립트의 `subset-load` 주석이 ⓐ~ⓓ 로 적는다).
표본 해시의 정본은 확정 표본 파일이고 그 **줄 수가 기대값**이다(상수를 적지 않는다).

키 식은 Kotlin `NoticeNumber.canonicalOf` 를 축어로 옮겼다(ASCII 만 대문자화 · 공백 런 → `'-'`).

| 축 | 실측 |
|---|---|
| 옛 식과 충실식이 다른 키를 내는 원문 행 | **0**(전수 4,314,305 행) |
| 충실식의 표본 양성 대조 | **24,000 / 24,000** |

| 축 | 전수 | 부분집합 |
|---|---|---|
| `raw_observation` 행 | 4,314,305 | **3,151,982** |
| `notice` 행 | 88,478 | **25,498** |

개찰완료 축(2,317,697 행 · 바이트의 큰 쪽)이 전부 표본 공고의 것이라 그 축은 한 행도 줄지 않는다 —
조사 단계의 「1/18 로 줄어든다」 추정은 틀렸다.

## 7. 등식 2 — 부분집합 충분성 (`compare` 의 출력)

```
등식 2a: 같다
  full:   opening_result 24000 a9f0148004c375a493e09943e9b35ea7
          opening_reserve_price 188775 1f75db636aef199f2a2d0cf3058007c4
  subset: (같은 두 값)
음성 대조(opening_result): 해시가 달라진다
음성 대조(opening_reserve_price): 해시가 달라진다
등식 2b: rows.jsonl f3a1f427… · sample-list.tsv 791c0d60… · manifest.json a65428e2…(식별자 칸 제외)
```

술어는 행마다 `to_jsonb(행) - 적재시각 - 갱신시각` 의 md5 를 짓고 정렬해 다시 md5 한다. 그 두 칸을
빼는 사유는 DB 가 적재 순간에 찍으므로 두 번의 승격이 같은 값을 낼 수 없다는 것이다(개정 번호는
빼지 않는다). 음성 대조는 `jsonb_set` 으로 **실재하는 열**(`revision`)을 바꿔치우고 **표마다 줄 단위로
집행한다** — 묶음을 통째로 비교하면 한 표의 변이가 공허해도 다른 표가 달라져 통과한다.

**`compare` 자신의 음성 대조**

| 판 | 결과 |
|---|---|
| 산출 하나를 치워 등식 2b 를 깬다 | `compare` rc **4** · `compare.ok` **쓰지 않음** |
| 그 상태에서 `prod-import` | rc **3** — 「등식 2 통과 표식이 없다」로 **운영 DB 접촉 전에** 거부 |
| 되돌린 뒤 | `compare` rc 0 · 표식 있음 |

### 정의상 달라지는 칸

승격 `groupsRead` 69,511 ↔ 24,000 · 승격 `outsideSample` 45,511 ↔ 0 · 추출 `outsideSample`
64,478 ↔ 1,498(유도 ⓒ 가 들인 「같은 번호 다른 차수」 그 수) · 승격 `maskedRows`·`expiredRows`.

## 8. 운영 단계 — 하네스로 잰 거동

가짜 운영 DB(버릴 postgres · 원래 행 2 + 반입 3)에서 쟀다. 운영 DB 에는 닿지 않았다.

### 8.1 백업·반입의 순서 (다섯 판)

| 판 | 결과 |
|---|---|
| 완결 상태에서 `prod-import` 재실행 | rc **0** · 「이미 운영에 전부 있다」 — 백업 삭제 안내 **없음** |
| 반쪽 상태(원문만 들어감) | rc **3** · 「**백업을 지우지 말 것**: 유일한 되돌림 원천」 |
| 반쪽 상태에서 `prod-backup` 재실행 | rc **0** · 「반입이 이미 시작됐다 … **지우지 않는다**」 |
| 반입 전 + 신선한 백업 | 신선도 통과 → 전송까지 끝(rc 0) |
| 반입 전 + **낡은** 백업 | rc **3** · 백업을 다시 뜨라 — **이때는 그 처방이 맞다** |

앞 판은 신선도를 반입 상태보다 **먼저** 물어, 반입이 커밋된 뒤에는 **언제나** 「백업을 치우고 다시」가
났다(두 상태 모두 재현했다).

### 8.2 `prod-verify` — 두 원인이 다른 문면·코드를 받는가 (세 판)

| 판 | rc | 4a·4b |
|---|---|---|
| 틈 없음 · 전부 일치 | **0** | 전부 「같다」 |
| **틈만** 있다(정상 수집처럼 원문 1 + 열린 공고 1) | **5** | 셋 다 「**판정 불가** — 틈 사이에 들어온 … (복원이 아니다)」 |
| **진짜 불일치만**(운영 원래 행 하나를 바꿈) | **4** | 4b(공고) 「**다르다**」 + 해시 둘 |

판정 불가의 문면은 백업 복원을 **가리키지 않는다**(「그 뜻이 아니다」를 명시한다). 종료 코드가 4 와 5
로 갈린다.

### 8.3 잠금·순서

| 축 | 실측 |
|---|---|
| 같은 프로세스에서 같은 파일을 다시 `flock` | **거부**(경합 코드) — 그래서 `prod-run` 은 표식으로 한 번만 쥔다 |
| 재진입 표식 | 1회 쥠 → 2회 건너뜀(거짓 경합 없음) |
| 다른 프로세스 | 여전히 **거부**(「다른 반입·되돌림·훑기가 …」) |
| preflight 순서 | 잠금을 쥔 **뒤에** release 태그·이미지·트리 커밋을 읽는다 |
| 타이머 술어 | `inactive`·`failed` 만 통과 · `active`·`activating`·`deactivating`·`reloading`·빈 값 **거부**(격리 시험) |
| 네 unit | `Type=oneshot RemainAfterExit=no` · 지금 전부 `inactive` |

### 8.4 운영에서 읽기만 한 것

| 축 | 실측 |
|---|---|
| 운영 판 | 30 |
| `prod-env.sh` 술어 | 반입 트리에서 `_prod_compose_version_ok`·`_prod_valid_tag`·`_prod_images_match`·`_prod_git_sha_match`·`_prod_jvm_env_log_free`·`_prod_oneoff_residue` **전부 통과** |
| 반입 트리 자리 단언 | 개발 트리에서 `prod-backup` → rc **3** · 운영 DB 접촉 0 |
| `prod-health.sh` | `--public` 만 → rc **2**(사용법) · `--env-file` 과 함께 → rc **0 · OK** |
| 백업 신선도 식 | 운영에서 선다(`db-backup.sh` 의 `measurements.tables.<표>` 와 같은 식) |
| 겹침 | 원문 키 0 · 공고 키 0(부분집합 전수 키를 실제로 대조) |
| 반입 집합 안의 **열린 공고** | **1 건**(상태 `Open` · 마감 2027-07) — 계약 갱신 ① 의 결정 |
| 접속 이름 | 해석된 compose 에서 읽고 **값은 찍지 않았다** |

**운영 preflight 의 전 사슬은 머지·반입 전에 돌 수 없다** — 스크립트가 반입 트리의 사본이어야 하고
그 트리는 release 커밋에 고정돼 있다. 위 두 줄이 지금 잴 수 있는 전부다(계약 갱신 ② 가 그 사실을
「첫 실행이 곧 첫 사슬 측정」으로 등재했다).

## 9. 리뷰 지적 가운데 **전제가 거짓이던 것** · 내가 틀린 것

- **`opening_result` 에 `participant_count` 가 없다**는 지적은 거짓이다 — V4 가 더했고 24,000 행 전부
  채워져 있다. 리뷰어가 뒤 라운드에서 그 오류를 인정했다. 유효했던 나머지(예비가격 표에 대조 부재)는
  닫았다.
- **binary COPY 가 표 단위로 원자적이다**는 리뷰어의 긍정 항목도 거짓이었다(§4) — 같은 리뷰어가
  인정했다.
- **내가 틀린 것**: 「한 프로세스 안에서는 `flock` 재진입이 선다」고 적었는데 **거부된다**(실측 §8.3).
  `prod-run` 을 그 전제로 짰다가 측정으로 잡아 표식을 두었다. 또 「두 단계에 걸쳐 잠금을 쥐려면 배경
  보유 프로세스가 필요하다」던 앞 라운드의 판단은 **한 프로세스가 세 단계를 도는 꼴**에서는 성립하지
  않는다 — `prod-run` 이 그 자리다.

## 10. acceptance

`bash -n tools/sample-import-6g.sh` — 통과. 큰따옴표 문면 안의 백틱 **0**.

`./gradlew check` 는 이 slice 의 acceptance job 이고 **마지막 HEAD 의 결과 정본은 이 문서가 아니다** —
레인 보고와 PR 조치 코멘트다(evidence 에 결과를 넣으려는 편집이 커밋을 또 낳고 그 커밋이 재실측을
부른다). 이 문서는 **무엇을 돌리는가**만 든다.

## 11. clean tree

술어: `git status --porcelain -- <in_scope 경로 개별 인자>` 가 빈 출력. 양성 대조는 한 파일의 마지막
줄을 **비파괴로 절삭**해 그 술어가 발화하는지 보고 되돌리는 것이다(`checkout --` 를 쓰지 않는다).
결과는 §10 과 같은 사유로 레인 보고가 든다.
