# M16 / 16B — 실측

base `fbce37741` · 산출물 HEAD 는 `scope.md` 의 `head_sha`. 아래는 **무엇을 어떻게 쟀는가**이고,
출력 전문은 싣지 않는다(핵심 결과 한 줄).

## 1. 착수 실측 — 계약이 정정된 자리

노트 전문은 레인의 `_workspace/m16-16b/01_survey.md` 다. 계약으로 올라간 것은 `scope.md` 「계약 갱신」
둘이고, 그 근거 셋은 명령으로 다시 난다.

```bash
# ① canonical notice 에 날짜·시각 칸을 더한 마이그레이션이 있는가 (전수)
command grep -rn "ADD COLUMN[^,]*\(DATE\|TIMESTAMP\)" adapters/src/main/resources/db/migration/*.sql
# ② 관문의 창을 자르는 축 — 모듈 머리말과 블록 산출 함수
command grep -n "개찰 주\|_calendar_windows" ml-engine/src/ml_engine/evaluation/backtest/windows.py
# ③ Kotlin 에 문턱의 사본이 있는가
command grep -rn "minWindowRows\|min_window_rows\|minWindowCount" --include=*.kt .
```

실측: ① `opening_result` 셋 · `raw_observation` 하나(= `notice` **0**) · ② 머리말이 「성숙도 축 대신
개찰 주로 자른다」 · `_calendar_windows(opened_days, …)` · ③ 이 slice 전까지 **0 건**.

## 2. RED → GREEN

```bash
./gradlew --no-daemon :workflow:compileTestKotlin      # RED: Unresolved reference (타입 신설 전)
./gradlew --no-daemon :workflow:test --tests '*SampleGaugeTest*'
./gradlew --no-daemon :adapters:test --tests '*SampleGaugeCounterTest*' \
  --tests '*JdbcPromotedOpeningKeysTest*' --tests '*JdbcCompetitionSampleSourceTest*'
./gradlew --no-daemon :app:test --tests '*SampleGauge*' --tests '*SampleGateThreshold*' \
  --tests '*AppHttpDependencyGateTest*'
```

RED 는 **타입이 없는 자리**에서 났고(순수 계수 test 를 먼저 썼다), 구현 뒤 같은 명령이 초록이다.
`AppHttpDependencyGateTest` 는 **구현 중 두 번 RED 였다** — 그 게이트가 면제 목록의 자리를 가리켰다:
① 제한 층의 **주입 표면**(값 타입의 생성자 인자)에 새 이름이 들어왔고 ② 주입 허용 목록의 집합 등식이
함께 깨졌다. 처방은 면제를 넓히는 것이 아니라 그 둘을 **읽기 자리 안으로 중첩**시키는 것이었다
(`SampleGateThresholdFile.Outcome`·`.Problem`) — 그래서 면제는 셋만 늘었다.

**표적 실행은 전건을 대신하지 않는다.** 위 넷이 전부 초록인 자리에서 돌린 첫 전건이 **21 개 FAILED**
를 냈다 — detekt·ktlint·배포물 내용 게이트 둘·대분류 값 획득 둘·전송 표면 넷·로거·러너 타입.
처방은 두 갈래로 갈렸다.

- **등재하지 않고 없앤 것 둘** — `@JvmInline`(`kotlin.jvm`)과 `Map.merge(…, Int::plus)`
  (`java.util.function`)가 `workflow` 모듈의 **바깥 참조 패키지**를 둘 늘렸다. 계수 한 칸 올리려고
  모듈의 참조 표면을 넓힐 이유가 없어 `data class` 와 확장 함수로 바꿔 **등재 0** 으로 닫았다.
  `sortedBy` 가 낳는 비교자 클래스도 같은 부류다(`SourceFile` 이 stdlib 의 것이라 배포물 내용 게이트
  둘이 거부했다) — `sorted()` 하나로 족하다.
- **등재한 것** — 로거·러너 타입·대분류 값 획득 둘(소진 `when` 이 요구하는 여섯 + 공고 칸 읽기 하나)·
  전송 표면 쌍 셋·3층 멤버 둘·`app` 의 바깥 패키지 셋(snakeyaml 둘 · `java.io`). 마지막 셋에는 **손
  파서를 쓰지 않는 사유**를 그 자리에 적었다: 그 파일은 Python 로더가 읽는 바로 그 바이트이고, 두 번째
  파서는 그 로더와 **다른 답을 낼 수 있는** 둘째 축이다.

## 3. acceptance 전건

```bash
./gradlew --no-daemon check --continue      # 로그를 파일로 — 판정은 종료 코드 + ' FAILED$' 계수
./tools/prod-guards-check.sh
bash -n tools/prod-sample-gauge.sh tools/prod-guards-check.sh
tools/one-command-check.sh
```

`--continue` 인 사유는 `scope.md` acceptance 주석에 있다(첫 빨강에서 멈추면 그 뒤 게이트는 **안 돌린
것**이고 「그 밖은 통과」가 미측정이 된다 — 15B 선례).

판정은 세 축으로 함께 본다 — ⓐ 종료 코드 ⓑ 로그의 ` FAILED$` 계수 ⓒ **test task 가 실제로 돌았는지**
(`:*:test` 가 `UP-TO-DATE`·`FROM-CACHE` 가 아닌지). ⓒ 를 함께 보는 사유: 캐시 적중한 task 는 실행이
아니다.

**마지막 산출물 커밋에서의 전건**: `check --continue` 종료 코드 **0** · ` FAILED$` **0** 건 ·
`:app:test`·`:adapters:test`·`:workflow:test` 가 **모두 실행**(나머지 모듈은 입력이 바뀌지 않아
`UP-TO-DATE` — 이 slice 가 만진 모듈 셋이 바로 그 셋이다). 가드는 **통과 1401 · 어긋남 0**(계기판
단언 50) 이고 `bash -n` 은 두 파일 모두 초록이다.

`tools/one-command-check.sh` 는 종료 코드 **0**(단계 **28** 전부 — Kotlin 전건 + `qualityBaseline` +
**중복 래칫** + Python 전건 + web 전건, 여정 e2e 의 통과 33 · flaky 0 포함)이다. 단계가 하나 는 것이
#230 이 그 안에 중복 래칫을 넣은 결과다. 이 slice 는 `ml-engine` 과 `web` 을
만지지 않았고, 그 두 전건은 **만지지 않았다는 사실의 측정**이다.

**evidence 커밋은 그 뒤에 온다.** 이 세 파일은 `reports/` 아래 Markdown 이고 어느 Gradle task 의
선언 입력도 아니다 — 그래서 evidence 편집이 위 측정을 낡게 만들지 않는다(마지막 HEAD 의 결과 정본은
verifier 와 PR 조치 코멘트다).

가드의 계기판 절은 **단언 50** 을 더한다(`grep -c '계기판 —'`). 모집단·래칫으로 함께 움직인 자리 다섯:
백틱 스캐너의 파일 수 · `ExecStopPost` 정규식과 이름 집합 · `OnCalendar` 쌍 · `TimeoutStartSec` 쌍 ·
`SuccessExitStatus` 쌍 · 경보 drop-in 쌍. 전부 **이 slice 가 unit 하나를 더해** 집합이 자란 자리다.

## 4. 변이 실측 — 바꿔치우는 변이와 그 대조

**변이 전에 커밋한다**(porcelain 빈 출력 확인) — 그러지 않으면 되돌리는 `git checkout --` 가 미커밋
산출물을 함께 지운다. 각 변이는 ⓐ 바꿔치우고 ⓑ 표적을 돌려 RED 를 보고 ⓒ 되돌려 초록을 다시 본다.

실측 스크립트는 세션 scratchpad 에 두고 변이 전후의 porcelain(산출물 경로)이 **둘 다 0** 임을 같은
실행에서 함께 적었다.

| # | 바꿔치운 것 | 표적 | 결과 |
|---|---|---|---|
| M1 | `OpeningWeek.of` 의 주 기준 연도 → 달력 연도 | `:workflow:test *SampleGaugeTest*` | RED |
| M2 | `gateRemaining` 의 「가장 큰 창 셋」 → 하나 | `:workflow:test *SampleGaugeTest*` | RED |
| M3 | 정책 키 이름 한 글자 | `:app:test *SampleGateThresholdFileTest*` | RED |
| M4 | 키 스캔의 `autoCommit = false` 삭제 | `:adapters:test *JdbcPromotedOpeningKeysTest*` | RED |
| M5 | 결말 줄의 칸 이름 하나 | `:app:test *SampleGaugeLinesTest*` | RED |
| M6 | 러너 종료 코드 열거에 항목 하나 추가 | `./tools/prod-guards-check.sh` | RED(집합 등식) |
| M7 | 엔진의 출하 판 상수 **이름** | 가드 + 래퍼 직접 호출 | **처음 GREEN** → 아래 |

변이 일곱은 **병합 전** 트리에서 쟀다. 병합이 바꾼 것은 래퍼의 전제 블록(공유 술어로 옮김)과 test
빌더이고, 일곱 가운데 그 둘에 걸리는 변이는 없다 — M1·M2 는 순수 계수, M3·M5 는 app, M4 는 키 스캔,
M6·M7 은 종료 코드 열거와 엔진 상수다. 병합 뒤 가드 전건(**통과 1401 · 어긋남 0**)이 그 경로를 다시 지난다.

**M4 가 이 표의 첫째 요점이다.** 「fetchSize 1 이어도 같은 집합」 test 는 **결과 집합**만 보므로 그
변이에서 초록이었다(드라이버가 전 행을 당겨도 같은 행이 나온다) — 그래서 연결에 건 설정을 세는 test
(`커서 조건 둘과 읽기 전용을 연결에 건다`)를 따로 두었고, 그 test 가 없으면 D-15 의 절반은 **주석의
주장**일 뿐이다.

**M7 이 둘째 요점이고, 변이가 결함을 찾았다.** 래퍼와 가드가 둘 다 상수 이름의 **접두**만 보고 있어서
이름을 바꾼 변이(`…_RENAMED`)가 **양쪽에서 그대로 통과**했다. 그러면 ⓐ 이름을 바꾼 날 조용히
지나가고 ⓑ 접두를 공유하는 상수가 먼저 오는 날 래퍼가 **다른 판을 읽는다**. 이름 뒤의 형 주석 `:`
까지 묶도록 양쪽을 고치고 같은 변이를 다시 쟀다 — 가드 **2**(판정 불가) · 래퍼 **3**(전제 실패)이고,
변이 없는 양성은 **통과 1401 · 어긋남 0** 이다. 이 축이 `알려진 제한 4`(상시 게이트가 아니라 변이로
재는 갈래)의 음성 대조다.

## 5. 쓰기 0 — 무엇으로 셈하는가

호출 꼴을 세지 않는다. 셋이 **구조**다.

- 어댑터가 받는 것은 **쓰기 멤버가 없는 타입** 둘(`NoticeReader`·`OpeningResultReader`, 16C ⑤ 가 신설).
- 키 스캔은 `isReadOnly` 로 연 트랜잭션이다 — 쓰기를 **서버가** 거부한다.
- 배선이 canonical **저장소**(`JdbcOpeningResultRepository`)를 짓지 않는다(그 자리는 승격 배선 하나다).

가드는 그 위에 argv 축을 더한다 — 실행 상태 마운트 없음 · 메모리 덮기 없음 · 힙 없음 · 서비스 키 env
없음 · compose 해석 하나.

## 6. rollback

`rollback.md` — 복원 목록은 기계 산출이고 실측 ①~⑥ 과 「실측 뒤 움직인 것」의 전칭식이 그 파일에 있다.

## 7. main 병합(PR #230) 뒤 재실측

병합은 `git merge --no-ff` 이고 **충돌 0** 이었다. 충돌 0 은 「접히지 않았다」가 아니라서 셋을 따로
쟀다 — 겹친 파일은 properties 둘뿐이다(`gate-tests`·`architecture-policy`).

```bash
command grep -oE '^[a-zA-Z][a-zA-Z0-9._-]*=' <두 파일> | LC_ALL=C sort | uniq -d   # 중복 키: 빈 출력
comm -23 <(git show origin/main:<파일> | …항목 추출) <(…같은 추출…)                 # main 항목 유실: 0
command grep -c "SampleGauge\|SampleGateThreshold\|DivisionAxis" <두 파일>           # 내 항목: 살아 있다
```

**#230 이 들여온 것 둘이 이 slice 를 고쳤다.**

- `_prod_release_context`(공유 술어) — 래퍼가 그 블록을 사본으로 들고 있었으므로 **25 줄을 지우고**
  그 술어를 부른다. D-6 이 요구하는 꼴이다.
- `tools/duplication-ratchet.py`(중복 래칫, 이제 `one-command-check` 안에서 돈다) — 셸 축 5→9 ·
  Kotlin test CPD adapters 160→162 에서 붉었다. **한도를 올리지 않고** 뽑았다(계약 갱신 ③).
  재실측: 셸 **5/5** · adapters **160/160** · app **132/132** · 나머지 축 전부 한도 그대로.

**CPD 축을 낡은 리포트로 재면 틀린다** — 그 축의 입력이 앞선 `check` 가 남긴 `*-observed.xml` 이라
병합 전 리포트로는 app 이 132 대신 165 로 보였다. `--rerun-tasks` 로 다시 낸 뒤 재었다.

**전건이 또 하나를 가리켰다**: 빌더를 뽑은 뒤 세 test 의 import 24 줄이 본문에서 쓰이지 않게 됐고
`:adapters:unusedImportGate` 가 그 전부를 이름으로 가리켰다 — 표적 실행으로는 보이지 않는 자리다
(그 게이트는 모듈 전체를 본다).

**병합 트리의 전건은 두 run 이고, 셋 다 실행됐다.** 첫 run 은 `unusedImportGate` **하나만** 붉었고
(test 실패 0) `:app:test`·`:adapters:test`·`:workflow:test` 가 **모두 실행**됐다. 그 뒤 바뀐 것은
adapters test 둘(import)과 evidence 둘이므로, 마지막 run 에서 `:adapters:test` 가 **다시 실행**되고
app·workflow 는 입력 무변경으로 `UP-TO-DATE` 다 — 즉 **세 test task 가 모두 지금 트리의 입력으로
실행된 결과**다. 마지막 run: 종료 코드 **0** · ` FAILED$` **0**.

## 8. 머지 전 일괄 정리(2026-12-03) — 리뷰 둘을 받은 뒤

입력: verifier `ready-for-review`(F1~F5) · code-reviewer `approve`(M-1~M-4 ·
L-1~L-9). 고친 것의 전문은 레인 노트 `05_cleanup.md` 이고, **수가 바뀐 자리는 하나**다.

**관문의 이력 요구를 계수에 넣었다**(vr F1 · cr M-1). `plan_backtest_windows` 는 창마다
`개찰일 < 창 시작 − embargo` 를 요구하고 비면 `NO_HISTORY` 로 그 창을 뺀다 — 그 규칙이 없던 앞 판은
가장 이른 창 둘을 세어 통과를 **적어도 두 주 이르게** 냈다. 문턱이 네 칸이 되고(`window.days` ·
`window.embargo_days` 를 더 읽는다 · fail-closed) 후보 창이 「이력이 선 주」가 됐다. **상수 2 를
박지 않았다** — embargo 0 에서 후보 수가 달라지는 것을 test 가 잰다.

```bash
# verifier 가 재현한 Python 쪽 수를 Kotlin 표로 고정한다(살아 있는 parity 가 아니다 — 알려진 제한 1)
./gradlew --no-daemon :workflow:test --tests '*SampleGaugeTest*'   # 483행 주 셋 → 후보 1 · 다섯 → 3
```

**vr F2 의 빈 자리를 닫았다** — 기록 대역이 `PreparedStatement.setFetchSize` 까지 센다. 앞 판은
`fetchSize = 0` 변이가 초록이었다(결과 집합은 드라이버가 전 행을 당겨도 같다).

**cr M-2** — 저장소 예외 경로를 던지는 fake 로 재고, 사유가 **클래스 이름 + SQLSTATE** 뿐이며 예외
메시지가 줄에 **없다**는 음성 단언을 함께 둔다.

그 밖(장부·문면): F3 실패 줄 접두와 그 grep · F4 `head_sha` · F5 읽기 전용의 실제 범위 · L-1 러너
KDoc · L-2 통과율 척도 고정(후행 0 사례 셋) · L-4 중첩 타입 이름 · L-5 주 표기 리터럴 ·
L-6 `Locale.ROOT` · L-8 문턱 줄을 계수 앞으로. 넘김 둘은 capability map 에 등재했다.

**정리 뒤 acceptance 전건**(마지막 산출물 커밋에서): `check --continue` **0** · ` FAILED$` **0** ·
`:adapters:test` 실행(앞 run 에서 셋 다 실행·test 실패 0, 그 뒤 바뀐 것이 adapters test 하나) ·
가드 **통과 1401 · 어긋남 0** · `bash -n` 세 파일 초록 · `one-command-check.sh` **0**(단계 28 · 여정
e2e 통과 33 · flaky 0). 중복 래칫은 **adapters 를 152 로 내렸다** — 하네스 통합으로 실측이 8 줄었고
스크립트가 그 값을 알려 준다(정책이 「내리는 것은 자유다」로 적는다). 나머지 축은 한도 그대로다.

**17B(#228) 병합** — 충돌 하나(`gate-tests.properties` 의 같은 자리)를 합집합으로 풀었다. 17B 가
더한 공용 하네스(`PersistenceTestSupport.seedNotice` · top-level `noticeObservation`)와 내 빌더가
같은 몸을 갖고 있어 **그쪽을 쓰도록 옮겼다** — 중복 래칫이 그 사본을 짝으로 세기 전에 맞춘 것이고,
옮긴 뒤 모듈 전체 게이트가 남은 import 둘을 가리켰다(표적 실행에는 보이지 않는 자리다).

## 9. clean-tree 게이트

```bash
git status --porcelain -- <in_scope 산출물 경로를 개별 인자로>     # 빈 출력
git status --porcelain -- reports/evidence/m16/16b/                # 양성 대조 — 비어 있지 않다
```

산출물 경로는 빈 출력이고, **같은 술어**를 변경이 있는 경로에 걸면 세 줄이 난다 — 그 한 쌍이 「빈
출력이 술어의 침묵이 아니라 사실」임을 세운다(파괴적 절삭을 쓰지 않는다).

## 10. 누출 어휘

```bash
command grep -ciE -f config/quality/leak-patterns.txt reports/evidence/m16/16b/*.md
```

0 이다. evidence 와 PR 본문에 그 어휘를 축어로 적지 않는다(참조형으로만 명령을 남긴다).

## 11. main 병합 — 계기판 절이 §18 로 내려간 자리 · 래칫 합집합

이 브랜치는 머지 전에 main 을 네 번 병합했다(#230 · #228 · #233 · #232). 뒤의 둘이 **같은 세 파일**을
만졌다 — 가드 · runbook · `runbook-prod-path-lines.txt`. 충돌은 전부 **양쪽이 같은 자리에 더한** 꼴이라
합집합으로 풀었고, runbook 은 충돌 토막을 하나씩 풀지 않고 **main 판을 그대로 두고 내 절만 그 뒤에
붙였다**(토막으로 풀면 두 절의 본문이 접힌다).

**절 번호가 두 번 겹쳤다.** 16A2 가 §16 을 낙찰 수집 절로, 16E 가 §17 을 가격 경로 shadow 절로 쓴다 —
그래서 계기판 절은 **§18** 이다. 절 번호는 문서 밖에도 살아서 같이 옮겼다: 러너 주석 · 래퍼 `_die`
문면 · capability-map 의 OPEN-16B 인용 · milestone 16B 절 · evidence 셋. 찾는 방법은 `§1[67]` 전수
grep 을 **내 어휘(gauge·계기판·16B)로 거르는 것**이다(남의 절을 같이 옮기지 않으려면 그 여과가 필요하다).
unit 시각은 넷이 됐다(계기판 06:10 · 낙찰 14:30 · 재승격 15:30 · 평시 승격 05:30) — 낙찰 절의
「아침 창」 표에 계기판 행을 세워 그 표가 아침에 잠금을 쥘 수 있는 unit 을 다 열거하게 했다.

```bash
# 가드 단언 수는 양쪽 합이다 — 버릴 clone 에서 main 을 따로 재고 병합 트리와 맞춘다
./tools/prod-guards-check.sh | tail -1    # main 1574 + 내 몫 63 = 병합 1637 · 어긋남 0
# 양쪽이 더한 줄 가운데 병합 결과에 없는 줄 · properties 중복 키
comm -23 <(git diff <base> <한쪽> -- <파일> | …추가 줄…) <(…병합 결과의 줄…)
command grep -o '^[^=#]*=' <properties> | sort | uniq -d
```

유실은 **0** 이다 — `gate-tests`·`architecture-policy`·`runbook-prod-path-lines`·`prod-env.sh`·
`capability-map`·`milestone-16.md` 에서 양쪽 추가 줄이 전부 살아 있고, 중복 키와 중복 함수 이름도 0 이다
(16E 가 `prod-env.sh` 에 내 신설 함수 넷과 **같은 파일**에 셋을 더했다). runbook 은 재조립이라 양쪽을
따로 쟀다 — 그때 **내가 main 절에 더한 표 한 줄이 빠지는 것**이 잡혔다(그 줄은 main 판에 없다). 그
유실 검사가 없으면 조용히 사라졌을 자리다.

**중복 래칫**: 리포트를 `cpdCheckObserved --rerun-tasks` 로 다시 낸 뒤(낡은 리포트로 재면 틀린다)
`adapters` **152 / 허용 152** — 두 PR 의 새 adapters test 가 들어온 뒤에도 한도 안이다. 한도를 되돌리지
않았고 사본을 더 뽑을 필요도 없었다. 나머지 축은 전부 한도 그대로.

**변이가 남긴 낡은 CPD 리포트**(로컬 전용): 아래 §12 의 변이 둘이 `workflow` 소스의 mtime 을 올려
`cpdCheck` 가 UP-TO-DATE 가 되고, 그다음 전건이 `:workflow:cpdReportPresenceGate` 에서 붉었다
(「리포트가 잴 소스보다 낡았다」). 그 게이트가 하는 일이 그것이다 — `:workflow:cpdCheck --rerun` 으로
리포트를 다시 내고 전건을 다시 돌렸다.

## 12. verifier r2 가 가리킨 빈 자리 넷

**R1 — 이력 규칙이 지나는 운영 경로가 test 를 지나지 않았다.** 누산기의 `.min()` 을 `.max()` 로 바꾼
변이가 계기판 test **전부에서 초록**이었다. 이력·후보 창 test 가 전부 `SampleGaugeCounts` 를 직접 짓고
가장 이른 개찰일을 손으로 넣었기 때문이다. 그래서 행을 누산기로 흘리는 test 를 하나 뒀다 — 날짜를
섞어 넣고(가장 이른 날을 **가운데**) 최소 개찰일과 **그 값이 정하는 후보 창 수**를 함께 단언한다.
가운데에 두면 「첫 값」·「마지막 값」·최대값 어느 것으로 바꿔도 같이 붉는다.

**R3 — 새 칸이 이웃 값으로 바꿔 쳐도 초록이었다.** 줄 test 의 fixture 가 이력을 앞에 둬 **모든 주가
후보**였고, 그래서 `openingWeekCandidates` 와 `openingWeeks` 가 같은 수였다. 이력을 첫 주 **안에** 두어
그 주가 후보에서 빠지게 했고, 창 넷의 칸이 서로 다른 수가 됐다.

```bash
# 두 변이를 심어 바꿔치우고 각각 붉는 것을 실측했다(심기 전 porcelain 은 산출물에서 빈 출력)
./gradlew --no-daemon :adapters:test --tests '*SampleGaugeCounterTest*' \
  :app:test --tests '*SampleGaugeLinesTest*' :workflow:test --tests '*SampleGaugeTest*'
```

- 누산기 `min` → `max`: **RED** — 누산기 경로 test 하나(앞 판에서는 전 test 초록).
- 후보 칸 `candidateWeeks` → `weekSizes.size`: **RED** — 줄 test 의 칸 등식(앞 판에서는 5/5 초록).

**R2 는 문면이다 — 술어를 바꾸지 않았다.** 정박 때문에 남는 근사의 **방향과 크기**를 알려진 제한 1 과
runbook 「읽는 법」에 적었다: 계기판의 후보 경계는 「가장 이른 개찰일 + embargo 보다 늦은 첫 월요일」,
관문의 경계는 「가장 이른 개찰일 + window + embargo」이므로 계기판의 후보 구간이 **0~6 일 일찍**
시작하고 어긋남은 **낙관 쪽으로만** 간다(크기는 많아야 창 하나). 비관 쪽으로 옮기는 술어 교체를 **하지
않은** 사유도 같이 적었다 — 이 갈래의 목적이 「열리는 날을 미리 알리는 것」이고, 그 날 16F 를 여는
걸음이 실제 백테스트다.

**R4** — runbook 「어긋날 때」에 `GATE_POLICY_WINDOW_DAYS_NOT_A_WEEK`·`GATE_POLICY_NOT_A_MAPPING` 두
사유를 더했다. 이제 러너의 사유 열거 **다섯이 모두** 그 목록에 있다.

## 13. 병합 트리의 acceptance 전건

| 명령 | 실측 |
|---|---|
| `./gradlew --no-daemon check --continue` | exit **0** · ` FAILED$` **0** |
| 세 test task | `:adapters:test`·`:app:test` 실행(첫 run) · `:workflow:test` 는 `--rerun` 으로 실행 |
| `./tools/prod-guards-check.sh` | 통과 **1637** · 어긋남 **0**(= main 1574 + 63) |
| `bash -n` 래퍼·공유 술어·가드 | 셋 초록 |
| `./tools/one-command-check.sh` | exit **0** · 단계 28 · 여정 e2e 통과 33 · flaky 0 |
| 중복 래칫 | `adapters` 152/152 · 그 밖 한도 그대로 |
