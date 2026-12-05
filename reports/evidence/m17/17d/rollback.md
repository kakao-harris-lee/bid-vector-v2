# M17 / 17D rollback

착수 base **`a0b4e5005`** · **복원 원천 `6eab77750`** · 실측 HEAD는 §3.

**원천이 base 가 아닌 이유**: 이 브랜치는 main 을 **두 번** 합쳤다 — 마무리 라운드의 `ac2ad3a3d`
(17C #237 · 하네스 #239 를 담은 `08b294bf7`)와 결정 라운드의 `c6e6d5b0d`(17K #241 을 담은
`6eab77750`). 공유 파일을 착수 base 로 되돌리면 그 사이 main 에 들어온 남의 분을 함께 지운다.
그래서 원천은 **마지막으로 병합한 main 커밋의 고정 SHA** 다(움직이는 `origin/main` 이 아니고, 앞
병합의 SHA 도 아니다 — 그것으로 되돌리면 17K 분을 지운다). 전제는 하나다 — 그 SHA 에 이 slice 가
없다(17D 는 아직 머지되지 않았고, 첫 산출물 커밋이 그 조상에 들어 있지 않다). 머지 **뒤** 되돌림은
PR revert 다.

**원천을 옮겼으므로 셋째 단언을 잰다** — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가. 다른
경로는 main 이 그 사이에 고친 자리이고, 그 경로는 **새 원천 기준으로** 복원된다(그래야 되돌림이
남의 작업을 지우지 않는다). 계수는 §3 의 표가 든다.

되돌릴 마이그레이션은 **하나** — `V32__evaluation_snapshot.sql`. 17E 가 V33 을 쓴다는 전제가
계약에 있으므로(D-17D-14) 이 번호를 비우는 되돌림은 뒤 slice 의 번호를 당기지 않는다.

evidence 커밋은 언제나 실측 뒤에 오므로 「실측 HEAD == 판정 SHA」가 아니다 — 대조해야 하는 것은
**그 사이에 되돌림 대상이 움직였는가**이고, 그 확인 명령은 §4 다.

## 1. 되돌리는 법 — 미적용 DB(머지 전 · CI)

range revert 가 아니라 **in_scope 경로 한정 복원**이고 목록은 **기계가 낸다**.

```
SOURCE=6eab77750                               # 복원 원천 = 마지막으로 병합한 main 커밋(고정)
EXCL=':(exclude)reports/evidence/m17/17d'      # 자기 자신은 되돌릴 수 없다

# 목록은 **두 트리의 차이**다 — 이력이 아니다(CLAUDE.md 「기계 산출」).
changes() { git diff --name-status "$SOURCE..HEAD" -- . "$EXCL"; }
mapfile -t RESTORE < <(changes | awk '$1=="M"||$1=="D"{print $2}')  # 원천에 있다 → 복원
mapfile -t DELETE  < <(changes | awk '$1=="A"{print $2}')           # 원천에 없다 → 지운다

# M/D/A 밖의 상태(R·C 등)가 한 줄이라도 나오면 멈춘다 — 이 절차가 다루는 모양이 아니다.
changes | awk '$1!="M"&&$1!="D"&&$1!="A"' | command grep -q . && exit 3

git restore --source=$SOURCE --staged --worktree -- "${RESTORE[@]}"
git rm -q -f -- "${DELETE[@]}"
```

`git rm -f` 인 이유는 색인까지 지워야 복원 뒤 색인이 원천과 같아지기 때문이다.

`DELETE` 가운데 **하나가 V 파일**(`V32__evaluation_snapshot.sql`)이다. 미적용 DB 에서는 그 파일이
사라지는 것이 되돌림의 전부다 — Flyway 이력에 없으므로 흔적이 0 이고 체크섬 충돌도 없다.

**`web/` 생성 타입은 복원 목록에 든다**(`web/src/api/generated/operator-api.ts`). 그 파일은
`openapi/bidvector-operator-api.yaml` 에서 생성되고 둘 다 같은 목록에 있으므로, 복원 뒤
`npm run api:types:check`(바이트 등식)가 그대로 선다 — 한쪽만 되돌리면 그 게이트가 붉다.

## 2. 되돌리는 법 — 적용 DB(배포 뒤)

Flyway community 에 undo 가 없으므로 **forward-fix** 다. 새 V 하나가 V32 를 거꾸로 밟는다.

**SQL 을 손으로 적지 않는다 — V32 가 만드는 객체에서 도출한다.** 앞 판은 손으로 적었고, 그 사이
개정이 계정 단독 index 를 걷자(cr r1 L-2) 목록에만 남아 **되돌림이 멈추는** SQL 이 되었다
(codex r2 R4). 도출은 이것이다:

```
# 트리거 → index → 표 순서로, V32 의 CREATE 문에서 이름을 뽑는다.
command grep -oE 'CREATE TRIGGER +\w+|CREATE( UNIQUE)? INDEX +\w+|CREATE TABLE +\w+' \
  adapters/src/main/resources/db/migration/V32__evaluation_snapshot.sql
```

오늘 그 도출이 내는 SQL(순서: 트리거 → index → 표. 트리거가 남은 채 표를 떨구면
`reject_mutation()` 은 멀쩡하다 — 그 함수는 V3 소유이고 다른 표들이 함께 쓴다, **떨구지 않는다**):

```sql
DROP TRIGGER evaluation_snapshot_no_update ON evaluation_snapshot;
DROP INDEX evaluation_snapshot_latest_idx;
DROP INDEX evaluation_snapshot_retention_cutoff_idx;
DROP TABLE evaluation_snapshot;
```

**실행으로 쟀다**(버릴 PostgreSQL 16, 마이그레이션 30 개를 **버전 수**로 정렬해 적용). r3 가 V32 를
고쳤으므로(요청 키의 열·CHECK·유일 제약) **같은 측정을 다시 돌렸다** — 앞 라운드의 수를 옮기지
않았다. **도출이 내는 이름 넷은 그대로다**: 새 유일 제약은 `CREATE TABLE` 안의 **표 제약**이라
독립한 `CREATE INDEX` 가 아니고, 표를 떨구면 그 제약과 딸린 index 가 함께 간다.

| 센 것 | 결과 |
|---|---|
| ① V1~V31 적용 뒤 카탈로그(표·index·제약·트리거·표별 열 계수) | 429 줄 |
| ② V32 적용 뒤 | 500 줄 (V32 가 더한 것 **71** — r3 전 판보다 셋 많다: 꼴 CHECK 하나 · 유일 제약 하나 · 그 제약의 index 하나) |
| ③ 위 되돌림 SQL 실행 | **exit 0** |
| ④ 되돌림 뒤 카탈로그 == ①  | `diff` **빈 출력**(exit 0) — **공허하지 않다**: 양쪽이 429 줄이고 ②가 71 줄 더 많았다 |
| 음성 대조 — **앞 판의 SQL**(없는 index DROP 포함) | **exit 3** · `ERROR: index "…_account_idx" does not exist` · 그 자리에서 멈춰 **표가 남는다**(`evaluation_snapshot` 계수 1) |

측정 자체의 양성 대조가 하나 더 있다 — 첫 실행의 카탈로그 질의가 `contype` 의 타입 때문에 터져
**양쪽이 0 줄**이었고 ④ 의 `diff` 가 그 자리에서도 빈 출력이었다. 그래서 「빈 출력」을 그대로 읽지
않고 **양쪽의 줄 수**를 함께 적는다(초록이 조용한 자리다).

음성 대조가 이 결함의 증인이다 — 되돌림이 **첫 실패에서 멈추므로** 뒤의 `DROP TABLE` 에 닿지
못한다. 도출로 바꾸면 index 목록이 V32 와 **같은 출처**가 되어 같은 어긋남이 다시 생기지 않는다.

**행 처분이 따로 필요 없다** — 이 축이 더한 것은 표 하나뿐이고 표를 떨구면 행도 함께 간다. 그 표에
딸린 CHECK 제약 **전부**와 GRANT 도 함께 사라진다(`REVOKE TRUNCATE … FROM PUBLIC` 도 표와 함께).
**제약 수를 이 문서에 적지 않는다** — 그 수는 V32 가 개정될 때마다 바뀌어 손으로 적은 수가 낡는다
(앞 판의 「20 여 개」가 그렇게 낡았다 — vr r2-F1). 필요하면 적용한 DB 에서 센다:
`psql -Atc "select count(*) from pg_constraint where conrelid = 'evaluation_snapshot'::regclass"`.

**`bid_record` 의 메모 칸은 이 축이 더한 것이 아니다**(실측 D-17D-15 — V21 이 이미 들고 있었고 이
slice 는 읽기 표면만 더했다). 그래서 되돌림이 그 열을 건드리지 않는다.

**이 갈래는 §1 의 파일 삭제와 배타다.** 적용 뒤 V 파일을 지우면 Flyway `validateOnMigrate` 가
「applied migration not resolved locally」로 기동을 막는다 — 적용 뒤에는 새 V 뿐이다.

**순서는 앱 되돌림이 먼저다 — 선택이 아니다**(codex r4 M4 정정). 옛 앱은 이 표를 모르므로 표가
사라져도 멀쩡하다. **새 앱은 다르다**: 멱등 키가 평가 **전에** 같은 표를 읽으므로(`byRequestKey`),
표가 없으면 그 `SELECT` 의 `SQLException` 이 그대로 올라가 **키를 보낸 평가 POST 자체가 실패한다**.
평가에도 `INSERT` 에도 닿지 못한다.

**키 없는 요청은 그 되읽기를 건너뛴다**(vr r5-F2 — H4 로 키가 선택 항목이 된 뒤의 자리다): 표가
없어도 평가는 돌고 200 에 적재 실패 사유가 실린다. 결론은 그대로 **앱 먼저**다 — 출하 web 은 언제나
키를 보내므로(옛 번들이 배포 순간에만 키 없이 보낸다) 운영에서 마주치는 것은 위의 실패다.

그래서 앞 판의 문면(「표가 먼저 사라져도 평가 자체는 200 으로 나간다 — 되살림만 서지 않는다」)은
**틀렸다**. R-3 의 「삼키지 않고 응답 사유로 싣는다」는 **쓰기**(`store`)의 규약이고, 읽기 둘
(`byRequestKey`·`latest`)은 `SQLException` 을 값으로 바꾸지 않는다. 표를 먼저 떨구면 평가 POST 와
평가 스냅샷 GET **둘 다** 500 이다. 초안·기록 표면 둘은 이 표를 읽지 않으므로 그 구간에도
멀쩡하다(vr r1 F-9 정정 — 더 옛 문면은 「표면 셋이 404」였고 그것도 틀렸다).

**읽기가 삼키지 않는 것은 설계다.** 그 `SELECT` 가 실패했는데 평가를 계속하면, 이미 저장된 요청을
**다시 평가**하고 알림함에 다시 적는다(멱등의 전제가 그 읽기다). 그러니 되돌림의 순서가 앱 쪽을
먼저 두는 것으로 닫는다 — 읽기를 값으로 바꾸는 쪽이 아니다.

**끄는 법(되돌리지 않고)**: 되살림 표면 셋은 **읽기 전용**이라 스위치가 따로 없다. 거동을 멈추려면
적재를 멈추는 것으로 족하고, 그것은 표의 `GRANT INSERT` 를 회수하면 된다 —
`REVOKE INSERT ON evaluation_snapshot FROM bidvector_app`. 그 뒤 평가는 「이번 평가는 저장되지
않았다」를 응답 사유로 싣고(R-3) 되살림은 이미 적힌 것만 낸다. 마이그레이션 없이 되고,
되돌리면 그대로 복귀한다.

## 3. 실측 (버릴 clone)

**실측 HEAD: `8103f32d4`** — 승인 전 일괄까지 담은 이 slice 의 **마지막 산출물 커밋**이다(그 뒤의
커밋은 evidence 뿐이고 evidence 는 되돌림의 제외 경로다). 앞 라운드의 실측을 옮기지 않고 **되돌림
대상이 움직일 때마다** 다시 쟀다 — 원천을 17K 병합 커밋으로 옮긴 판에서 한 번, 승인 전 일괄이 web
표면·계약·장부를 또 만진 이 판에서 한 번이다. 버릴 clone(`git clone --no-hardlinks`)에서 §1 을
**끝까지** 돌렸다.

| 센 것 | 결과 |
|---|---|
| 전제 — 원천이 조상인가 | **yes** |
| 전제 — 원천에 이 slice 의 첫 산출물이 없는가(V32 파일 부재로 센다) | **없다**(yes) |
| 전제 — `원천..HEAD` 의 병합 커밋 | **2** — 이 브랜치가 main 을 합친 그 둘 자신이다(부모가 각각 `08b294bf7`·`6eab77750`). 산출물 커밋 **뒤에는** 병합이 없다(§4 의 둘째 명령) |
| ② 목록 계수 | `M`+`D` **68** · `A` **41** · **`M`/`D`/`A` 밖의 상태 0 줄** |
| 목록 비공허 | RESTORE 68 · DELETE 41 — 둘 다 0 이 아니다 |
| 음성 대조 — 목록의 축 | 심은 **미추적** 파일은 목록에 **들지 않는다**(0). 목록은 커밋 이력이 아니라 **두 트리의 차이**라서 그렇다 |
| 양성 대조 — 목록의 축 | 커밋된 신설 파일은 든다: `V32__evaluation_snapshot.sql` 이 DELETE 목록에 **1** |
| **셋째 단언** — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가 | 같다 **49** · 다르다 **19** · 한쪽에 없다 **0**. 다른 19 는 main 이 그 사이 고친 자리(게이트 장부 둘 · app 구조 test 셋 · OpenAPI · 생성 타입 · web 표면·여정 · capability-map · milestone)이고, 되돌림은 그 경로를 **새 원천 기준으로** 복원한다 — 앞 원천이나 착수 base 로 되돌리면 그 19 에서 남의 작업을 지운다 |
| ① 명령 exit | `git restore …` **0** · `git rm -f …` **0** |
| ③ **트리 동일성** | `git diff --quiet <원천> -- . :(exclude)evidence` **exit 0** · `--cached` 도 **exit 0** |
| 되돌림이 건드린 경로 | 109 = 복원 68 + 삭제 41, 그 가운데 evidence 경로 **0**(제외 경로라 손대지 않는다) |
| 내 표지 0 | evidence 밖의 추적 파일 3642 개에서 이 slice 의 이름을 담은 파일 **0**(V32 · 스냅샷 타입 · 신설 패키지 · 단건 조회 컨트롤러 · 이 라운드가 가른 test class 둘, 여섯 어휘 전부 0) |
| 남의 표지 보존 | `V31` **1** · V 파일 전체 **29**(원천과 같다) · **17K 의 표지**(신선도 보고 러너·그 test·배선 · 감시 등재 · 감시 스크립트) **5** |

**④ compile · ⑤ test · ⑥ 게이트는 트리 동일성으로 갈음했다.** 복원 뒤 트리와 색인이 원천
(`6eab77750`, 이미 머지된 main 커밋)과 **종료 코드 0 으로 같다** — 갈음의 근거는 「HEAD 가
초록이었다」가 아니라 그 동일성이다(CLAUDE.md). 같은 트리에서 그 커밋의 compile·test·게이트 결과가
이 되돌림의 결과다.

## 4. 실측 HEAD 와 판정 SHA 사이의 이동 확인

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- "${RESTORE[@]}" "${DELETE[@]}"
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

둘 다 빈 출력이면 이 절차가 판정 SHA 에서도 유효하다. 첫 명령이 한 줄이라도 내면, 그 경로가 전부
**원천(`6eab77750`)에 없는 신설 파일**일 때만 유효하다 — 그 전칭식의 열거와 원천 부재 확인은
verifier 가 한다(CLAUDE.md 2026-11-11 예외).
