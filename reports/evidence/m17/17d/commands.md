# M17/17D — commands

acceptance 와 **실측**만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
마지막 HEAD 의 게이트 결과 정본은 **verifier 와 PR 조치 코멘트**다(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

## acceptance

CI 워크플로 job 의 명령 그대로다(`.github/workflows/ci.yml`). `container` job 은 **CI 가 든다** —
로컬에서 이미지를 만들지 않는다.

| # | 명령 | 종료 코드 |
|---|---|---|
| ① | `./gradlew --no-daemon :adapters:cpdCheck --rerun :adapters:cpdCheckObserved --rerun check --continue` | **0** |
| ② | `python3 tools/duplication-ratchet.py` | **0** (13 축 전부 한도와 **같다** — 올리지 않았다) |
| ③ | web W-1~W-9 — `npm ci`·`lint`·`typecheck`·`gate:src-tree`·`api:types:check`·`test`·`gate:tests`·`build`·`gate:boundary-canary` | **전부 0** (`test` 는 파일 78 · test 2133) |
| ④ | web W-10·W-11 — `npx playwright install chromium`·`npm run test:e2e` | **0** — 셸 스모크 39 통과 · flaky 0 · spec 4/4(등록부와 같다) |
| ⑤ | web W-12·W-13 — `./gradlew --no-daemon :app:bootJar`·`npm run test:e2e:journey` | **0** — 여정 34 통과 · flaky 0 · spec 11/11(등록부와 같다) |

① 의 test 계수(모듈별 XML 합): shared-kernel 94 · procurement 340 · qualification 31 · strategy 84 · decision 272 · settlement 51 · bidding 33 · workflow 845 · adapters 1555 · app 1228 = **4533**, 실패·오류 0

## 첫 실제 DB 왕복이 바꾼 것 — 이 slice 에서 `:adapters:test` 가 처음 끝까지 돌았다

이중체는 표가 거부하는 행을 조용히 받는다. 그래서 왕복의 정본은 Postgres 다.

| 드러난 것 | 처분 |
|---|---|
| 이르른 평가 fixture 가 점수 칸을 들었다(투영은 **탈락 사유 둘**에서만 점수를 낸다) | 표가 옳고 fixture 가 틀렸다 — 점수를 비우고, 점수 칸을 **드는** 모양(점수 문턱 탈락)을 fixture 로 더해 두 열과 두 짝 CHECK 의 참 쪽을 잰다 |
| 적재 실패의 어댑터 층 단언이 **없었다**(R-3 은 app 층 이중체만 지고 있었다) | 표가 거부하는 조합을 넣어 **결과 값**과 **행 수 불변**을 잰다 |
| 같은 열거를 적는 두 표의 등식이 열 이름을 잘못 짚어 **0 행**을 봤다 | V31 의 그 열은 `reason` 이고 두 열거를 담는다 — 등식이 아니라 **포함** + 비공허 |
| 허용 뿌리의 두 층이 갈렸다(이름 층만 등재) | 축 dependency test 를 더해 레지스트리에 **심볼로** 등재 · 정책에서 실측에 없는 뿌리 하나를 걷었다 |
| 기대 칸 집합이 새 묶음을 몰랐다 | 묶음 이름 등재와 묶음 **목록** 등재가 짝이다 |
| 사다리 단계 어휘를 reflection 으로 내려 kotlin-reflect 가 없는 모듈에서 깨졌다 | 무게를 더하지 않고 **필요를 없앴다** — 저장 어휘를 스냅샷이 소유한 열거로 두고 투영 사상 하나로 내린다(세 번째 어휘와 쌍둥이 codec 이 함께 사라졌다) |

## R-1 ② 실측 — 앱 코드에 이 표의 UPDATE·DELETE 경로가 없다

| 무엇 | 수 |
|---|---|
| production 에서 이 표를 이름으로 든 파일 | 4 — 적재/조회 어댑터 둘 · 보존 분류 한 줄 · V32 |
| 그 어댑터가 든 SQL 문장 꼴 | **2** — `INSERT INTO evaluation_snapshot (…)` · `SELECT … FROM evaluation_snapshot` |
| production 의 `UPDATE`·`DELETE … evaluation_snapshot` | **1** — V32 의 `BEFORE UPDATE ON`(트리거 **선언**이고 실행 경로가 아니다) |

파기는 보존 러너가 **소유자 연결**로 돈다(R-1 ①, `RetentionWiring.ownerDataSource`). 그 둘을
`RESET ROLE` 이 벗을 수 있다는 전사 제한(`OPEN-6E2A-OWNER-CREDENTIAL-IN-APP`)은 이 slice 가
좁히지 않는다 — 계약이 그 이상을 주장하지 않는다.

## 우회 열 가지 — 차단면과 그것을 **재는** 자리

「경계로 처리」 행도 실측했다(열거만 한 행은 없다).

| # | 우회 | 차단면 | 재는 자리 |
|---|---|---|---|
| 1 | 적힌 판정을 `UPDATE` 로 고친다 | 권한 미부여(1차) + `BEFORE UPDATE` 트리거(2차) | `축9 유효 권한 행렬 …` 의 이 표 행 `update=false` · `소유자 연결의 UPDATE 도 트리거가 거부한다`(변이 C) |
| 2 | 불리한 스냅샷을 `DELETE` 로 지운다 | 권한 미부여 **한 겹**(트리거는 DELETE 를 막지 않는다) | 같은 행렬의 `delete=false` · **경계로 처리**: 소유자 연결은 지울 수 있고 **그것이 보존 파기다** — `RetentionSweepTest > 기한을 1초 넘긴 행은 사라지고 1초 안쪽 행은 남는다` 가 이 표의 행으로 그 능력을 실제로 쓴다(통제군 `cutoff 와 같은 시각의 행도 남는다` 가 술어를 strict 로 고정) · `RESET ROLE` 은 전사 제한 |
| 3 | `TRUNCATE` 로 표를 비운다 | 미부여 + `REVOKE … FROM PUBLIC` | 같은 행렬의 `truncate=false`(행렬은 public 의 **전** BASE TABLE 전수 등식이라 새 표가 빠질 수 없다) |
| 4 | `created_at` 을 먼 미래로 적어 보존 cutoff 를 피한다 | 열 단위 `GRANT INSERT` 에 그 열이 **없다** | `앱 역할의 INSERT 열 집합에 적재 시각과 대리 키가 없다`(변이 D) |
| 5 | 요청이 스냅샷 값을 실어 「그때 이랬다」를 지어낸다 | 쓰기 표면 0 · 요청 칸 셋 · 알 수 없는 키는 **무시**(D-17D-19) | `요청 본문에 스냅샷 어휘를 실어도 적힌 스냅샷이 달라지지 않는다` |
| 6 | 남의 건·스냅샷을 id 로 읽는다 | 계정 술어가 질의에 있고 부재는 404(존재 여부 비노출) | `남의 계정이 얼린 평가는 없는 것과 같다`(변이 A) · `남의 건의 초안과 기록은 id 를 알아도 읽히지 않는다`(변이 B) |
| 7 | 공고 단건 조회로 수집 범위를 긁는다 | 새로 흘리는 칸이 **없다** — 단건과 검색 행이 **같은 응답 타입·같은 스키마 component** | 계약의 `$ref` 동일성(둘 다 `#/components/schemas/NoticeSummary`) · 어댑터의 투영은 `NoticeSummaryResponse.from` 하나 |
| 8 | 복원된 낡은 판정을 새 판정처럼 보인다 | **화면이 「지금 값이 아니다」를 낸다**(설계가 적은 wire 쪽 차단면 `evaluatedAt` 은 **없다** — 아래 OPEN) | `얼린 평가가 있으면 다시 묻지 않고 그때의 근거가 선다`(표지 단언) · 통제군 `이번 요청의 답이 서면 복원 표지가 없다` · 여정 `worksheet-resume` 양방향(변이 E′·E″) |
| 9 | 같은 평가를 두 번 적어 계수를 부풀린다 | `UNIQUE (account_id, correlation_id)` + `ON CONFLICT DO NOTHING` | `같은 correlation ID 로 다시 적으면 행이 늘지 않고 이미 적혔다고 답한다` · `계정이 다르면 같은 correlation ID 가 각자 한 행이다`(변이 F) |
| 10 | 메모를 **고쳐** 지난 진술을 바꾼다 | `bid_draft`·`bid_record` append-only(UPDATE·DELETE 둘 다 거부) | 기존 트리거 test · **경계로 처리**: 메모 열은 V21 이 이미 들고 있었고 이 slice 는 **읽기 표면만** 더했다(D-17D-15) — 이 slice 가 새로 만든 쓰기 경로가 없다는 것이 그 행의 사실이다 |

## 변이 실측 — 전부 바꿔치우기

### adapters 여섯 — 묶음 한 번이 서로를 가렸다

**묶어서 재면 귀속이 틀린다 — 그것을 실측했다.** 여섯을 한 번에 넣은 run 의 붉은 자리는 **12**
였지만 A 의 **지정 자리**(`남의 계정이 얼린 평가는 없는 것과 같다`)는 **초록**이었다. F 의 전역
UNIQUE 가 둘째 계정의 행을 아예 적지 못하게 해(같은 상관 ID + `ON CONFLICT DO NOTHING`) 「남의
것이 안 보인다」가 **공허하게** 참이 된 것이다. 그래서 귀속은 **하나씩** 다시 쟀다.

| 변이 | 바꿔치운 것 | numstat | 혼자 넣었을 때 붉은 자리 |
|---|---|---|---|
| A | 적재/조회 질의의 계정 술어를 `OR TRUE` 로 | `1 1` | **1** — `남의 계정이 얼린 평가는 없는 것과 같다` |
| B | 초안·기록 조회의 계정 술어를 `OR TRUE` 로 | `1 1` | **1** — `남의 건의 초안과 기록은 id 를 알아도 읽히지 않는다` |
| C | `BEFORE UPDATE` 트리거 선언을 걷는다 | `1 3` | **1** — `소유자 연결의 UPDATE 도 트리거가 거부한다` |
| D | 열 단위 `GRANT INSERT` 에 `created_at` 을 **넣는다** | `1 0` | **1** — `앱 역할의 INSERT 열 집합에 적재 시각과 대리 키가 없다` |
| F | `UNIQUE (account_id, correlation_id)` → 상관 ID 전역 UNIQUE | `1 1` | **7** — 지정 자리 `계정이 다르면 같은 correlation ID 가 각자 한 행이다` 포함(형제 fixture 가 상관 ID 를 공유해 왕복이 함께 무너진다) |
| G | 적재 실패를 삼키고 `Stored` 로 답한다 | `1 1` | **1** — `표가 거부하는 스냅샷은 적히지 않고 실패로 답한다` |

D 는 **더하는** 변이다(결함이 「더 넓은 권한」이므로 그 꼴이 옳다). 더하기만 한 변이가 초록이면
방어 부재와 미측정이 같은 값이 되는데, 이 D 는 붉었다 — 그 행렬이 **집합 등식**이라 넓어지는
쪽도 잡는다.

묶음 run 의 쓸모는 따로 있었다: 마이그레이션 재고 test
둘(`CleanMigrationIndexTest`·`CleanMigrationTriggerTest`)이 C·D·F 로 함께 붉는다 — 표의 모양을
바꾸면 그 재고가 먼저 말한다.

### web 세 갈래

| 변이 | 바꿔치운 것 | numstat | 붉은 자리 |
|---|---|---|---|
| E | 되살림 합성을 끊는다(`restoredBidForm(draft, record)` → `(null, null)`) | `1 1` | **3** — 기록이 폼을 채운다 · 초안이 금액·과세를 채운다 · 초안이 있으면 금액 안내가 서지 않는다 |
| E′ | 복원 표지를 **영영 그리지 않는다** | `1 1` | **1** — 얼린 평가가 서는 자리의 표지 단언 |
| E″ | 복원 표지를 **늘 그린다**(반대 방향) | `1 1` | **1** — 통제군(이번 요청의 답에는 표지가 없다) |

E′·E″ 가 양방향으로 각각 하나씩만 붉는 것이 그 표지의 방어가 **둘 다** 있다는 뜻이다 — 한쪽만
재면 「늘 그리기」가 통과한다.

변이 전 `git status --porcelain` 은 빈 출력이었고(미커밋 산출물을 되돌림이 함께 지우지 않도록),
되돌린 뒤에도 빈 출력이다 — 여섯 라운드 모두 기록에 남겼다.

## 새 게이트의 RED 선행

| 게이트 | 구판에서 붉었는가 |
|---|---|
| `사다리 단계 어휘가 저장 열거 전수와 같다` | 그렇다 — 열거가 없던 판에서는 컴파일되지 않았고, 사상 하나가 빠진 판에서 `when` 소진이 깨진다(컴파일 층) |
| `표가 거부하는 스냅샷은 적히지 않고 실패로 답한다` | 그렇다 — 변이 G 가 그 자리다(실패를 삼키면 붉는다) |
| `점수 문턱에서 멈춘 스냅샷이 점수 칸까지 값으로 왕복한다` | 그렇다 — 점수 칸을 비우면 두 짝 CHECK 의 참 쪽이 재지지 않고, 반대로 이르른 fixture 에 점수를 넣으면 표가 거부한다(이 라운드의 실패 다섯이 그 실측이다) |
| `응답 꼴과 정책 판정 층은 이 패키지의 허용 루트가 아니다` | 그렇다 — 뿌리 목록에 `bidvector.app.http` 를 넣으면 초록이 되고, 빼면 붉는다(두 층 등식 test 가 이름 층과 심볼 층을 함께 잡는다) |
| `grounds-restored` 양방향 | 그렇다 — E′·E″ 가 각 방향의 RED 다 |

## 누출 어휘 스캔

`grep -rniE -f config/quality/leak-patterns.txt -- reports/evidence/m17/17d/` → **0**(게이트 의미 = 대소문자 구분). 게이트 자신의 리포트는 `patterns=7 · baseline=279 · matches=302 · new=0 · stale=0` 이고 그 `matches` 목록에 이 slice 의 evidence 경로는 **한 줄도 없다**. 참조형에 `-i` 를 얹으면 한 줄이 뜨는데 그것은 산문 낱말의 대소문자 접힘이고 게이트가 보는 집합 밖이다 — 어휘를 축어로 적지 않으므로 그 낱말은 여기 적지 않는다.
(`check` 안의 `leakPatternGate` 가 같은 어휘로 `reports/evidence/` 전체를 훑는다 — ① 의 종료
코드가 그 판정을 포함한다.)

## clean-tree

`git status --porcelain -- <in_scope 개별 인자>` → **빈 출력**(인자 32 = in_scope 항목 전수, 개별 인자)

양성 대조 1회(비파괴 절삭): 내 파일 하나의 **마지막 바이트 하나**를 절삭 → 출력 **1 줄** → 그 바이트를 다시 붙여 → **빈 출력** · `git diff --quiet` 가 0. `checkout --` 를 쓰지 않았다.
