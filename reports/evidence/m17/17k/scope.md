# M17 / 17K — 미실행 경보 (주기 갈래 신선도 감시 · 인증서 실패 경보)

```yaml
milestone: M17
slice: 17k-missed-run-alert
base_sha: 01bc01c30367ea227454d084214b6c9ee7ec8314   # main, PR #235(17H) 머지 커밋 (git rev-parse HEAD)
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - tools/prod-run-watch.sh              # 신설 — 주기 갈래 신선도 감시 래퍼(판정 · 상태 전이 · 발송 호출)
  - tools/prod-alert-telegram.sh         # 미실행 메시지 유형 하나(세 칸 · 고정 틀 · text 인자 없음)
  - tools/prod-alert-check.sh            # 새 문면의 전문 등식 · 음성 대조 · 전제 거부 · EXPECTED_CHECKS
  - tools/prod-guards-check.sh           # 새 거동의 단언 · 쌍 집합 래칫 · 문턱 유도 등식 · BACKTICK_FILES
  - tools/prod-env.sh                    # 공유 술어를 더 뽑을 때만(거동 무변경 — 빈 diff 또는 가드 계수로 증명)
  - tools/prod-backup.sh                 # 정기·staging 이름 꼴을 공유로 뽑을 때만(사본 금지 · D-7)
  - docs/runbook/m7-7f-production.md     # §4.5 cert 20-alert.conf · §8.6 갈래 수·미실행 행 · §9.5 · 새 §9.6
  - config/quality/                      # runbook 줄 등재본 · shell 게이트 정책이 바뀔 때만
  - docs/discovery/capability-map.md      # OPEN-17G-NO-MISSED-RUN-ALERT 의 상태 · 새 OPEN 둘
  - milestone-17.md                      # 17K 결과 한 문단
  - reports/evidence/m17/17k/
  # ── 아래 넷은 **D-3 을 채택할 때만** 들어온다(팀장 확정 대상) ─────────────────
  - procurement/src/main/kotlin/         # 형제 port 하나(공백 계수) — 17C 의 CollectionCoveragePort 는 고치지 않는다
  - workflow/src/main/kotlin/ workflow/src/test/kotlin/   # 공백 계수 커널 · 17C 커널·정책을 그대로 부른다
  - adapters/src/main/kotlin/ adapters/src/test/kotlin/   # 형제 질의(성공 술어는 17C 와 같은 내부 상수)
  - app/src/main/kotlin/ app/src/test/kotlin/ config/quality/gate-tests.properties   # 읽기 전용 러너 · 배선 · 등재 둘
out_of_scope:
  - slice 안 **실제 발송 0** — Telegram 은 가짜 서버(127.0.0.1 임의 포트) 앞에서만 돈다.
  - `/etc` · systemd 의 실제 설치 · `sudo` **0** — unit·timer·drop-in 은 runbook 문면이고 설치·활성화는
    머지·반입 뒤 운영자다.
  - **운영 DB 쓰기 0 · 운영 host 접촉 0 · 조달청 호출 0** — 실측은 가짜 `systemctl`·`docker`·임시 트리에서.
  - 공백 **메우기** — 사람이 runbook §14.7 로 한다(15U 결정 그대로). 감시는 세고 울기만 한다.
  - 주 표식(`.complete`·`.promoted`·`.award-promoted`)을 날짜 heartbeat 로 쓰는 축 — 정상 no-op 을
    정지로 읽는다(D-2 의 사유).
  - journal 본문을 읽는 축 둘(계기판 관문 미달 지속 · relay 전이 0 지속) — `OPEN-17K-JOURNAL-AXES`.
  - host 밖 맥박 수신(17M) · host 밖 백업 사본(17L) · 17C 의 `CollectionCoveragePort`·
    `collectionFreshnessOf`·`COLLECTION_FRESHNESS_POLICY` **수정**(읽고 부르기만 한다).
  - 사용자 알림 채널·외부 발송 통로(열린 결정 ② — M17 에서 들이지 않는다).
acceptance_commands:
  - ./tools/prod-guards-check.sh
  - ./tools/prod-alert-check.sh
  - bash -n tools/prod-run-watch.sh
  - bash -n tools/prod-alert-telegram.sh
  - bash -n tools/prod-alert-check.sh
  - bash -n tools/prod-guards-check.sh
  - bash -n tools/prod-env.sh
  - bash -n tools/prod-backup.sh
  - ./gradlew check        # D-3 을 채택할 때만 — CI `container` job 의 명령 그대로
rollback: reports/evidence/m17/17k/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17K · 완료 조건 8 · `OPEN-17G-NO-MISSED-RUN-ALERT`.

지금의 경보는 **돌다가 실패한 것**만 안다. 타이머가 뜨지 않으면 service 가 돌지 않고, 돌지 않은
service 는 실패하지 않는다. 복귀 뒤 `Persistent=true` 의 따라잡기 run 은 **`exit 0` 으로 성공**해
공백이 남은 채 한 통도 가지 않는다(17G 실측 · runbook §8.6). 그리고 한 갈래는 실패조차 울지 않는다 —
`bidvector-cert-check` 에 `OnFailure` 가 없다.

재는 것을 「실패했는가」에서 **「마지막 실행이 얼마나 오래됐는가」**로 바꾼다.

## 실측한 사실 (걸음 1 · 2026-12-04 · 문면과 코드만)

- **주기 unit 은 열하나다** — 계약 본문의 괄호(여덟)와 runbook §8.6 의 「여덟」은 M16 이 더한 셋
  (`award-collection` · `opening-repromote` · `sample-gauge`)을 세지 않는다. 정본은 가드의 쌍 집합
  넷이고(`ONCAL_WANT_SET` 15 쌍 · `TSS_WANT_SET` 11 쌍 · `SES_WANT_SET` 9 쌍 · `ONFAIL_WANT_SET`
  10 쌍) 감시 대상은 **그 전수**다. 계약이 「주기 unit 전부」라고 적었으므로 괄호가 낡은 것이다.
- **`OnFailure` 가 없는 주기 unit 은 `cert-check` 하나**다. `ONFAIL_WANT_SET` 의 `_ok` 문면은 쌍이
  열인데 「아홉」이라고 적는다(17J 가 백업을 더하며 수를 고치지 않았다) — 17K 가 cert 를 더하며
  열하나로 함께 고친다.
- **`cert-check` 에는 `TimeoutStartSec` 이 없다**(`TSS_WANT_SET` 에 그 unit 이 없다). 문턱 유도가
  부재를 받아야 한다(D-1 은 없으면 0 으로 센다).
- **systemd 는 역사를 갖지 않는다.** `systemctl show` 는 **마지막 run 한 번**의 `Result` ·
  `ExecMainStatus` · 두 timestamp · `ActiveState` 만 준다 — 「마지막 **성공**」은 직접 읽히지 않고,
  마지막 run 이 미룸(`4`)이면 그 앞의 성공 시각을 systemd 는 모른다.
- **17C 의 표면으로는 공백이 서지 않는다**(17c worktree `ef3e06170`, 읽기만): `coverageOf` 는
  `coveredThrough`(조회일 최댓값)·`lastRunAt` 둘만 내고 **「받지 않은 날의 수」를 내는 자리가 없다**.
  `CollectionBranch` 는 둘(`NOTICE_LIST`·`OPENING_RESULT_LIST`)이고 낙찰 축이 없다. 그 KDoc 이
  「주기 unit 전수를 보는 것은 운영자의 축이고 **M17/17K 가 든다**」라고 적는다.
- **「성공 수집」의 정의가 이미 셋이다.** 17C 의 계약(행 존재 ∧ `¬truncated`) · runbook §14.5 ⓔ 의
  구멍 재기(`count(DISTINCT reference_date) … reference_date > current_date - 30` — `source_endpoint`
  도 `truncated` 도 보지 않아 개찰·낙찰 행까지 센다) · 17J 가 넘긴 백업 축. 17K 는 정의를 늘리지
  않고 **§14.5 ⓔ 를 러너 호출로 바꾼다**(D-3).
- `shfmt` 가 이 host 에 **없다** → `./tools/prod-alert-check.sh` 는 지금 **exit 2(판정 불가)** 다.
  핀은 `config/quality/shell-guard-policy.properties` 의 `tool.shfmt.version=3.14.1`.
- `prod-guards-check.sh` 는 `/run/lock/bidvector-v2` 가 있어야 돈다(만들지 않는다 — CI 가 그 자리를
  `sudo install -d` 로 미리 만든다). 지금 있다.

## 결정

- **D-1 문턱은 깔린 타이머 문면에서 유도한다 — 손으로 적은 수가 0 이다.**
  `문턱(unit) = 2 × (그 unit 의 OnCalendar 최대 연속 간격) + TimeoutStartSec(없으면 0) + (감시
  타이머 자신의 최대 연속 간격)`. 원천은 `systemctl show <unit>.timer -p TimersCalendar`(깔린 현물 —
  운영자가 시각을 바꾸면 문턱이 따라간다). 받는 꼴은 `*-*-* HH:MM <TZ>` 하나이고 그 밖은 `UNKNOWN`
  (「받는 꼴을 먼저 가르고 나머지는 빈 값」 — `_tss_minutes` 선례). **가드가 두 열로 문다**(cr r1 L-7
  정정 — 구현이 둘로 나뉘었다): ⓐ **공식**은 합성 fixture(간격·상한·감시 간격을 가드가 세우고 같은
  재료로 따로 조립한 수와 비교)로 재고, ⓑ **runbook 값**은 `OnCalendar`·`TimeoutStartSec` 의 쌍 집합
  등식이 따로 못박는다. 두 열의 조합으로 닫히지만 「가짜가 runbook 값을 되비춘다」는 한 자리는
  아니다. `OnCalendar` 가 여럿이면 합집합을 **가장 먼저 끝나는 spec 에서 끊는다**(cr r1 M-2 — 주기가
  섞이면 느린 spec 끼리의 이웃이 최댓값을 부풀려 문턱이 느슨해진다).
- **D-2 「돌았는가」의 원천은 systemd + 감시자 장부다**(cr r1 B-1 정정). 축 A 가 재는 것은 「일을
  했는가」가 아니라 **liveness** 이고 집합은 `({0} ∪ 그 unit 의 SuccessExitStatus) − 미룸(4 · relay 의
  5)` 이다 — `SuccessExitStatus` 는 실패에서 **빼는** 목록이 아니라 성공에 **더하는** 목록이고 그
  안에 **설계된 무작업**(개찰 수집·개찰 승격·낙찰 수집의 `2`, 매일의 정상 결말)과 **미룸**이 섞여
  있다. 앞 판의 「일을 한 집합 = {0}」은 그 갈래 셋이 **건강할 때 STALE 로 우는** 경보를 만들었다.
  미룸 코드 둘의 정본은 밖이다(공유 잠금 술어의 경합 코드 · relay 러너의 `LEASE_BUSY`). systemd 가
  역사를 갖지 않으므로 감시자가 **마지막 liveness 결말의 시각을 단조 장부로** 쥔다 — 그것이 「미룸
  사흘」과 「돌았다 한 번」을 가르는 자리다. `ActiveState=activating` 은 `ExecMainStartTimestamp + TimeoutStartSec` 까지 유예다.
  축 A 와 축 B(자료)는 **접지 않는다**: 「돌았는데 자료가 없다」와 「돌지 않았다」는 다른 사실이다.
- **D-3 (팀장 확정 대상) 공백·자료 축은 읽기 전용 app 러너 하나가 지고 셸에 SQL 이 0 줄이다.**
  `SampleGaugeRunner` 선례(쓰기 0)로 일회 컨테이너 러너를 더해 17C 의 port·커널·정책을 **그대로
  부르고** 갈래별 `coveredThrough`·판정·**뒤처짐 일수**를 닫힌 칸의 한 줄로 찍는다. 공백 계수는
  **형제 port** 로 더한다(17C 의 port 는 고치지 않는다) — 성공 술어는 17C 의 계약 그대로이고 두
  질의가 같은 답을 낸다는 것을 **같은 자료 위의 거동 등식 test** 가 잰다(문자열 대조가 아니다).
  셸 `psql` 로 지으면 「성공 수집」의 정의가 둘이 되고 **그 등식을 CI 에서 잴 방법이 없다**(가드는
  가짜 `docker` 앞에서 돌고 진짜 DB 가 없다). 대가: Kotlin in_scope · acceptance 에 `./gradlew check` ·
  일회 컨테이너 이름이 하나 늘어 `ExecStopPost` 이름 집합이 **열**이 된다 · **17C 머지가 전제**다.
  대안 D-3′(셸 `psql`)은 가볍지만 계약의 「원천을 둘로 만들지 않는다」를 어긴다 — 권하지 않는다.
- **D-4 공백 구간은 「첫 성공 조회일 ~ 기대 조회일」이다.** 기대 조회일 = `오늘 − maxLagDays`
  (17C 의 문턱 · 수집 계약의 `--days-back 1` 에서 유도). 임의의 「최근 30 일」을 쓰지 않는다 —
  수집을 켠 적 없는 날을 공백으로 세면 처음부터 영영 운다. 성공 행이 하나도 없으면 공백은
  **`unknown`**(0 이 아니다)이고 판정은 `NEVER_COLLECTED` 다. 개찰·낙찰 축은 날짜 공백을 세지
  않는다(한 주를 4~6 일에 받고 `2`(미작업)가 매일의 정상 결말이다).
- **D-15 (걸음 3 정정 · 17C 최종본을 코드에서 읽고) 자료 축이 받는 것은 판정과 덮인 조회일 둘이고
  「뒤처짐 일수」도 「마지막으로 돈 시각」도 아니다.** D-3·D-4 는 17C 머지 전의 판단이라 셋이 어긋났다.
  ⓐ **「받지 않은 날의 수」는 저장소에 없다** — 덮임은 「잘림으로 끊기지 않은 연속 성공 구간」의 끝
  (`coveredThrough`)이라, 그 뒤가 비었다는 한 가지 사실만 선다. 그래서 공백 계수를 지는 **형제
  port 를 더하지 않았다**(D-3 의 대가 하나가 사라졌다). 발송 본문의 수 칸은 그 끝이 오늘에서 며칠
  뒤처졌는가이고 **표시용**이다 — 판정은 17C 의 커널이 내리고 감시는 문턱을 다시 세우지 않는다.
  ⓑ **개찰 결과 갈래는 `NOT_JUDGED`** 다(성숙 지연 캠페인). 그 갈래의 자료 축은 아무 판정도 보태지
  않고 미실행은 **축 A 가 혼자** 진다 — D-4 의 「개찰 축은 날짜 공백을 세지 않는다」와 결론은 같고,
  그 가름을 **17C 의 sealed 정책**이 들므로 감시 쪽에 조건이 없다. ⓒ **낙찰 수집에는 자료 갈래가
  없다**(17C 의 `CollectionBranch` 는 둘이다). 걸음 2 의 지도에 `OPENING_AWARD_LIST` 가 있었는데 그
  갈래의 줄은 영원히 오지 않으므로 **매 창 `UNKNOWN` 으로 거짓 경보가 되풀이**됐을 것이다 — 걷었다.
  ⓓ **`lastRunAt` 을 받지 않는다**: 그 값은 덮인 날들 가운데 마지막 마침 시각이라 덮임의 바를 못
  넘기는 수집이 돌아도 움직이지 않는다. 러너가 그 칸을 **찍지 않는** 것이 오독을 구조로 막는다.
  ⓔ **완결 표식**(`freshness-report-complete branches=<N>`)을 더했다 — 표식이 없거나 수가 받은 줄
  수와 다르면 자료 축을 읽지 않는다(끊김과 완결이 같은 모양이면 침묵이 초록이 된다).
- **D-16 러너는 바를 세우지 않고 use case 를 부른다.** `RequiredSlots` 의 생성자가 닫혀 있고 바를
  세우는 출하 자리는 신선도 use case 하나라는 **바이트코드 게이트**가 17C 에 있다. 러너는 그 use
  case 빈을 받기만 하고(배선이 짓지 않는다) 문턱·기준일·구역을 고르지 않는다 — 고르면 경보와 화면이
  다른 값을 말할 수 있다. 출력은 Spring 로거를 지나 접두를 달고 나오므로 감시는 **줄머리를 앵커로
  쓰지 않는다**(가짜 러너도 접두를 달아 그 자리를 잰다).
- **D-5 보내는 것은 발송기 안의 고정 틀이고 호출자는 칸을 넓힐 수 없다.** 유형 하나를
  `prod-alert-telegram.sh` 에 더한다: `--missed-run <갈래> --last-success <ISO|unknown>
  --gap-days <N|unknown>`. **text 인자가 없다**(구조로 닫는다) · 세 칸은 꼴 검사 + `_safe` 를 지난다 ·
  host·`Result`·`journalctl` 안내는 이 유형에 **없다**. 회복도 같은 세 칸의 한 통이다.
  `prod-alert-check.sh` 가 가짜 서버 앞에서 ⓐ 본문 전문 정규식 등식 ⓑ 음성 대조(host·`journalctl`·
  `result` 어휘 0) ⓒ 꼴 밖 값의 `exit 2` ⓓ 「파일로 쓰는 자리 0」 AST census 를 잰다.
- **D-6 상태는 `<state-dir>/run-watch.state` 이고 전이할 때만 운다.** 갈래마다 `OK`/`STALE`/`GAP`/
  `UNKNOWN` 넷 · 지속 중에는 시각·공백 수가 변해도 조용하다 · 회복도 한 통. 자리는
  `/var/lib/bidvector-v2`(`--state-dir`, 2700 · 운영자 소유)이고 **`--run-state-root` 트리가 아니다**
  (그 트리는 갈래 디렉터리 규약과 `BIDVECTOR_RUN_STATE_BRANCH_DIRS` 등식을 진다). 쓰기는 같은
  디렉터리의 임시 파일 + `mv`(원자적 rename) · 0600. **손상·꼴 밖 = `UNKNOWN`**(healthy 아니다) ·
  **부재는 손상이 아니라 첫 run 이다**(걸음 2 의 정정 — 가드가 모순을 잡았다: 부재를 손상으로 보면
  **첫 run 이 모든 갈래를 울리고** 참말은 둘째 run 에서야 나온다). 「지우면 조용해진다」는 그 가름
  에서도 성립하지 않는다 — 지운 자리의 판정은 마지막 run 의 결말에서 서고, 미룸이면 `UNKNOWN`,
  오래된 성공이면 `STALE` 로 운다(조용한 경우는 「방금 성공했다」뿐이고 참말이다. 가드가 그 둘을
  음성 대조로 잰다).
  잠금은 run 전체로는 자기 배제 하나(`prod.run-watch.excl.lock` · 비차단)뿐이고 **운영 잠금은 run 의
  시작에 쥐지 않는다**(반입과 직렬화되면 그 창이 사각이다). **자료 축만** 공유 술어
  `_prod_stack_locks` 로 프로젝트·상태 잠금을 잡고(일회 컨테이너를 띄우므로 다른 래퍼의 잔존 술어와
  같은 자리를 봐야 한다) 겹치면 **그 축을 건너뛴다** — 울지 않고 앞 상태를 그대로 둔다. 축 A 는 그
  결과와 무관하게 판정된다(가드가 통제군과 함께 잰다).
- **D-7 백업 갈래의 원천은 파일 사실이고 journal 이 아니다.** **staging 자리 수** · **보관 벌 수** vs
  `--keep`(unit 의 `ExecStart` 에서 유도). 이름 꼴 둘(`BK_SCHEDULED_RE`·`BK_STAGING_RE`)은
  `prod-backup.sh` 에서 **공유로 뽑는다** — 사본을 두면 꼴을 바꾸는 날 감시가 조용히 fail-open 이다.
  **최신 벌의 나이는 축으로 쓰지 않는다**(걸음 2 의 정정): 그 갈래의 축 A(마지막 실행의 나이)가 이미
  같은 사실을 더 좁게 재고, 벌의 mtime 은 손 디렉터리·손 복사가 「더 신선」을 만드는 fail-open 이다.
  staging 자리는 **전이 규칙**이 되풀이를 막는다(한 통 뒤 조용하다 — 「두 창 연속」 특례를 두지 않는다).
- **D-8 17M 이 읽을 길은 사실 하나 + runbook 한 줄까지다.** 감시자는 제 상태 파일에 `watchedAt` 을
  적고 **자신을 감시 대상 열거에 넣는다**. host 밖으로 내보내는 길은 만들지 않는다(운영 DB 쓰기 0
  이므로 17C 의 읽기 표면에 실릴 자리가 없다) → `OPEN-17K-WATCH-HEARTBEAT-EXPOSURE`.
- **D-9 인증서 감시에 `20-alert.conf` 를 더한다.** `OnFailure=bidvector-alert@%n.service` 한 줄만 ·
  `10-defer.conf` 는 두지 않는다(그 갈래의 `1`·`2` 둘 다 울어야 한다). R-4 와의 자리는 §9.5 의 가름
  그대로다 — **운영 경보는 사용자 알림 발송이 아니고** 통로·자격은 기존 `relay.env` 이며 **새 자격이
  0** 이다. 같은 커밋에서 §4.5 의 「외부 발송이 없어 실패해도 울지 않는다」 · §8.6 의 표 둘째 행 ·
  가드의 쌍 집합과 수 문면을 함께 고친다.
- **D-10 감시 대상은 열거가 아니라 구성이다.** 깔린 `bidvector-*.timer` 전수와 **등재본**
  (`config/quality/run-watch-units.txt`)의 **합집합**을 감시하고 차집합(깔렸는데 등재본에 없는 것)을
  문면으로 말한다 — 깔린 것만 보면 **안 깔린 갈래가 조용히 빠지고**(그것이 이 slice 가 닫는 사각이다)
  등재본만 보면 새로 깔린 열셋째가 안 보인다. 등재본 ↔ runbook 타이머 블록의 **집합 등식**은 가드가
  잰다. 그래서 `tools/prod-run-watch.sh` 에 unit 이름 리터럴이 **없다**.
- **D-11 같은 host 한계를 runbook 에 등재한다.** ⓐ host 가 꺼져 있는 **동안**은 보지 못한다 ⓑ 감시
  타이머 자신이 뜨지 않는 사각은 같은 host 안에서 닫히지 않는다 ⓒ `relay.env` 가 없으면 경보가
  서지 않고 그 사실은 `exit 2` 로만 보인다 ⓓ journal 축 둘은 보지 않는다.
- **D-12 값(테스트 단계 위임 — 레인이 제안하고 팀장이 확정).** 감시 주기 **10:00 · 17:00 KST** ·
  `TimeoutStartSec=10m` · `10-defer.conf` 없음(백업과 같은 판단) · `After=` 없음.
  **16:00 은 쓸 수 없다**(걸음 2 의 실측 정정 — 걸음 1 의 제안은 16:00 이었다): 잠금을 쥘 수 있는
  기존 unit 의 최악 종료 시각 가운데 **재승격이 15:30 + `TimeoutStartSec=1h` = 16:30** 이라 16:00 은
  그 창 **안**이다. 17:00 은 모든 창 밖이고, 둘 사이가 아침 사슬과 오후 사슬을 각각 한 번씩 따라본다.
  이 수가 D-1 문턱의 셋째 항이 된다(감시 지연).
- **D-13 「성공 수집」의 정본은 17C 의 읽기 커널이다.** 저장소에 그 뜻이 **셋** 있다(실측):
  ① **17C 의 port** — 갈래마다 `collection_run` 행이 있고 `truncated = false`(화면의 「낡음」이 쓰는 것)
  ② **runbook §14.5 ④ ⓔ** — 최근 30일의 `count(DISTINCT reference_date)`, **갈래를 접고 `truncated`
  를 보지 않는다** ③ **축 A(systemd)** — 그 service run 이 `exit 0` 으로 끝났다.
  정본은 ① 이다(사용자 화면과 운영자 경보가 같은 코드를 지나야 한다). ③ 은 **다른 축**이고 정의의
  경쟁자가 아니다 — 「돌았는가」와 「받았는가」는 각각 운다(계약의 축 둘). ② 는 **사람이 읽는 참고**로
  남기고 **그 차이를 그 질의 자리에 적었다**(§14.5 ④ ⓔ 주석 — 「이 수는 많게 센다 … 둘이 다르면
  §9.6 쪽이 맞다」). 읽는 코드가 없으므로 OPEN 을 새로 열지 않는다.
- **D-14 주기 unit 은 열둘이다**(실측 — runbook 타이머 블록과 가드 쌍 집합 넷이 같은 수를 든다):
  수집 · 훑기 · 평가 커밋 · relay · 개찰 수집 · 개찰 승격 · 재승격 · 낙찰 수집 · 표본 계기판 ·
  인증서 감시 · 정기 백업 · **미실행 감시**. 걸음 1 의 「열하나」는 감시 자신이 없던 수다. 그 전수의
  정본은 **등재본**이고 runbook 의 수 문면은 사람이 읽는 참고다(그 수를 가드가 세지 않는다 —
  세는 것은 **집합**이다).

## 하네스 레인 변경

**이 slice 는 없다.** 다만 셈법이 걸음 3 에서 바뀌었다 — 17C 머지 커밋을 병합한 뒤로는
`base..HEAD` 에 `CLAUDE.md` 와 `.claude/skills/codex-review-gate/SKILL.md` 가 **보인다**. 그 둘은 그
병합이 들여온 main 의 변경이고 이 slice 가 만진 파일이 아니다. 그래서 「range = in_scope」가 성립하지
않으며, 이 slice 의 경로 집합은 **`git diff --name-status 08b294bf7..HEAD`**(= 병합한 고정 main 커밋
이후의 변경)로 센다. 그 산출에 `CLAUDE.md`·`.claude/` 가 없음이 하네스 레인 무변경의 실측이다.
**라운드마다 다시 센다**(이 절은 상시다).

## 계약 갱신 (라운드마다 갱신)

- **D-3 의 채택 여부가 in_scope 를 가른다.** 채택하지 않으면 Kotlin 넷이 빠지고 acceptance 에서
  `./gradlew check` 가 빠진다 — 그때는 공백 계수가 셸 `psql` 로 서고 그 대가(정의 둘 · CI 에서 등식
  측정 불가)를 runbook 의 알려진 제한에 적는다.
- **걸음 2 가 만든 새 파일 둘은 in_scope 안이다**(대조 완료): `tools/prod-run-watch.sh`(열거된 경로) ·
  `config/quality/run-watch-units.txt`(`config/quality/` 아래). 수정한 것도 전부 열거 안이다 —
  `tools/prod-alert-telegram.sh` · `tools/prod-alert-check.sh` · `tools/prod-guards-check.sh` ·
  `docs/runbook/m7-7f-production.md` · `config/quality/runbook-prod-path-lines.txt` ·
  `config/quality/runbook-relay-env-lines.txt`. **`tools/prod-env.sh` 와 `tools/prod-backup.sh` 는
  고치지 않았다**(조건부 항목이었다 — 백업의 이름 꼴은 **그 파일에서 읽는다**: 사본을 두면 꼴을 바꾸는
  날 감시가 조용히 fail-open 이다).
- **러너 단계에서 출력 문법이 한 값 늘어난다**(팀장 전달 · 17C 수정 라운드). 17C 가 개찰 갈래를
  「날짜 지연 판정 대상 아님」으로 바꾸므로, 러너의 `verdict` 칸은 `FRESH|STALE|NEVER_COLLECTED` 셋이
  아니라 **면제 값 하나를 더** 갖는다. 그 값을 받은 갈래의 자료 축은 `STALE` 을 만들 수 없고 판정은
  축 A(systemd 결과 + 장부)가 혼자 진다 — 날짜가 성숙한 과거 주를 가리키는 갈래를 일일 문턱으로 재면
  **영구 STALE** 이 되어 경보가 소음이 되고, 소음이 된 경보는 꺼진다. 가짜 러너의 단언도 그때 한 줄
  늘어난다(지금의 셋은 그대로 둔다 — 값이 정해지기 전에 이름을 지으면 두 번 바꾼다).
- **걸음 3 이 러너를 더했다**(17C 머지 `08b294bf7` 를 `--no-ff` 로 한 번 병합한 뒤). in_scope 에 든
  새 파일 둘: `app/src/main/kotlin/bidvector/app/collection/FreshnessReportRunner.kt` ·
  `app/src/main/kotlin/bidvector/app/wiring/FreshnessReportWiring.kt`. test 하나:
  `app/src/test/kotlin/bidvector/app/collection/FreshnessReportRunnerTest.kt`. 등재 네 자리 —
  `config/quality/architecture-policy.properties`(배선 tier① · 러너 tier③ · 러너 타입 참조 집합 ·
  로거 사용 배선)와 `config/quality/gate-tests.properties`, 그리고
  `app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt` 의 면제 계수
  (**그 수는 명령 출력으로 맞췄다**). acceptance 에 `./gradlew check` 가 들어온다.
- **병합 충돌 셋은 합집합으로 풀었다**(`docs/discovery/capability-map.md` · `milestone-17.md` ·
  `tools/prod-guards-check.sh`). 양쪽이 만진 파일 넷 전부에서 **각 쪽이 더한 줄이 하나도 빠지지
  않았음**을 기계로 쟀다(병합 base 대비 `+` 줄 집합 ⊆ 병합 결과).
- **등재는 다섯 자리였고 빠진 자리는 없었다 — 어긋난 것은 자리였다.** 사전순을 요구하는 블록
  (`gate.tests.app` · `app.assembly.tier1-bootstrap-classes`)에 새 항목을 끝에 붙여
  `:app:gateRegistrationGate` 와 `GateRegistrationCensusTest` 가 붉었다. 어느 클래스가 왜 빠졌는지로
  보자 **빠진 클래스가 없었다** — 블록 전수의 역순 쌍·중복을 세서 자리만 고쳤다. 같은 파일의
  `tier3-collection-classes`·`app.runner.allowed-referencers`·`app.logging.allowed-users` 는 사전순이
  아니므로(역순 쌍이 셋 다 0 이 아니다) 그 셋에는 자리 규칙이 없다.
- **재작업 2/5 는 새 경로를 만들지 않았다** — 고친 자리는 전부 앞 라운드의 경로 안이다(감시 래퍼 ·
  가드 · 경보 둘 · runbook · capability-map · milestone · 이 evidence 셋). `OPEN-17K-RESIDENT-NOWORK`
  를 capability-map 에 신설했다(상주 무작업의 사각 — vr r2 M-2).
- **후속으로 등재**(cr r2 L-5, 이 slice 범위 밖): 가드 하네스에는 경보 하네스의 `EXPECTED_CHECKS`
  같은 **단언 수의 하한**이 없다. 블록이 조용히 사라져도 전건은 초록이다(「안 돌린 게이트」와 「통과한
  게이트」가 같은 값). 이 slice 가 더한 단언만 하한을 가질 수는 없고(계수는 하네스 전체의 성질이다)
  수를 손으로 적는 자리를 또 만드는 교환이 있어 **가드 전체의 셈법으로 따로** 다룬다.
- **후속으로 등재**(재작업 3/5 의 low 넷 — 거동·문면을 이 라운드에서 바꾸지 않는다):
  ⓐ journal 사유 둘이 오도한다(vr r3 L-4) — 미래 결말을 버린 창은 「마지막 run 도 0 이 아니다」로,
  시작 시각을 버린 `activating` 은 「유예를 넘겼다」로 찍힌다. 판정은 둘 다 옳고(fail-closed) 사유만
  거짓이다. ⓑ `_backup_axis` 의 `sched > keep` 가지에도 조기 반환이 남아 staging 자리 수를 버린다
  (cr r3 L-1) — 바로 위 가지는 이 slice 가 고쳤고 판정은 둘 다 `STALE` 이라 잃는 것은 사실 하나다.
  ⓒ 시작 시각을 읽지 못한 `activating` 을 `UNKNOWN` 이 아니라 `STALE` 로 말한다(cr r3 L-4) —
  독립 검증은 fail-closed 로 수용했고, 「재지 못했다 = UNKNOWN」 분류를 그 자리까지 밀면 사유 문면과
  runbook 열거를 함께 고쳐야 한다. ⓓ `milestone-17.md` 의 17K 두 자리에 옛 어휘가 남아 **축 A 가 화면
  값과 같아야 한다**로 읽힌다(cr r3 L-3) — 그 요구를 지는 것은 축 B 이고, 문면은 종결 PR 에서 고친다.
- **in_scope 최종 대조**(라운드가 만든 새 파일 포함): `08b294bf7..HEAD` 가 **12 수정 · 8 신설**이고
  전부 계약의 열거 안이다. 신설 여덟은 러너·배선·러너 test · `config/quality/run-watch-units.txt` ·
  `tools/prod-run-watch.sh` · 이 evidence 셋이다. 열거 밖 경로는 0 이다.
