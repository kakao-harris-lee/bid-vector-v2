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

재는 것을 「실패했는가」에서 **「마지막 성공이 얼마나 오래됐는가」**로 바꾼다.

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
  (「받는 꼴을 먼저 가르고 나머지는 빈 값」 — `_tss_minutes` 선례). **가드가 두 열로 문다**: 가짜
  `systemctl` 이 runbook 값을 되비추게 하고 스크립트가 찍은 문턱과 runbook 추출에서 유도한 수를
  비교한다(한 열만 보면 둘을 함께 바꾼 변이가 초록이다 — 15U r1).
- **D-2 「성공」의 원천은 systemd + 감시자 장부다.** 축 A(11 갈래 전수)는 systemd 를 읽고 성공 집합은
  **그 unit 의 `SuccessExitStatus` ∪ {0}**, 「일을 한」 집합은 **{0}** 이다. systemd 가 역사를 갖지
  않으므로 감시자가 **마지막 성공 시각을 단조 장부로** 쥔다 — 그것이 「미룸 사흘」과 「성공 한 번」을
  가르는 자리다. `ActiveState=activating` 은 `ExecMainStartTimestamp + TimeoutStartSec` 까지 유예다.
  축 A 와 축 B(자료)는 **접지 않는다**: 「돌았는데 자료가 없다」와 「돌지 않았다」는 다른 사실이다.
- **D-3 (팀장 확정 대상) 공백·자료 축은 읽기 전용 app 러너 하나가 지고 셸에 SQL 이 0 줄이다.**
  `SampleGaugeRunner` 선례(쓰기 0)로 일회 컨테이너 러너를 더해 17C 의 port·커널·정책을 **그대로
  부르고** 갈래별 `coveredThrough`·판정·**공백 일수**를 닫힌 칸의 한 줄로 찍는다. 공백 계수는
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
  디렉터리의 임시 파일 + `mv`(원자적 rename) · 0600. **손상·부재·꼴 밖 = `UNKNOWN`**(healthy 아니다 —
  「지우면 조용해진다」가 성립하지 않는 쪽이다). 잠금은 자기 배제 하나
  (`/run/lock/bidvector-v2/prod.run-watch.excl.lock` · 비차단)뿐이고 **운영 잠금은 쥐지 않는다** —
  반입·백업과 직렬화되면 그 창이 사각이 된다.
- **D-7 백업 갈래의 원천은 파일 사실이고 journal 이 아니다.** 최신 정기 벌의 `manifest.json` mtime
  (runbook §8.7 의 꼴 앵커 그대로 — glob 만으로 집으면 손 디렉터리가 「더 신선」을 만드는 fail-open
  이다) · **staging 자리 수** · **보관 벌 수** vs `--keep`(unit 의 `ExecStart` 에서 유도). 이름 꼴 둘
  (`BK_SCHEDULED_RE`·`BK_STAGING_RE`)은 `prod-backup.sh` 에서 **공유로 뽑는다** — 사본을 두면 꼴을
  바꾸는 날 감시가 조용히 fail-open 이다.
- **D-8 17M 이 읽을 길은 사실 하나 + runbook 한 줄까지다.** 감시자는 제 상태 파일에 `watchedAt` 을
  적고 **자신을 감시 대상 열거에 넣는다**. host 밖으로 내보내는 길은 만들지 않는다(운영 DB 쓰기 0
  이므로 17C 의 읽기 표면에 실릴 자리가 없다) → `OPEN-17K-WATCH-HEARTBEAT-EXPOSURE`.
- **D-9 인증서 감시에 `20-alert.conf` 를 더한다.** `OnFailure=bidvector-alert@%n.service` 한 줄만 ·
  `10-defer.conf` 는 두지 않는다(그 갈래의 `1`·`2` 둘 다 울어야 한다). R-4 와의 자리는 §9.5 의 가름
  그대로다 — **운영 경보는 사용자 알림 발송이 아니고** 통로·자격은 기존 `relay.env` 이며 **새 자격이
  0** 이다. 같은 커밋에서 §4.5 의 「외부 발송이 없어 실패해도 울지 않는다」 · §8.6 의 표 둘째 행 ·
  가드의 쌍 집합과 수 문면을 함께 고친다.
- **D-10 감시 대상은 열거가 아니라 구성이다.** 깔린 `bidvector-*.timer` 전수를 받아 기대 집합과
  **등식**으로 본다 — 어긋나면 `UNKNOWN` 으로 운다(열거만 두면 열두 번째 타이머가 깔린 날 조용히
  빠지고, 등식이면 「안 깔린 것」과 「모르는 것」이 **양쪽** 다 보인다).
- **D-11 같은 host 한계를 runbook 에 등재한다.** ⓐ host 가 꺼져 있는 **동안**은 보지 못한다 ⓑ 감시
  타이머 자신이 뜨지 않는 사각은 같은 host 안에서 닫히지 않는다 ⓒ `relay.env` 가 없으면 경보가
  서지 않고 그 사실은 `exit 2` 로만 보인다 ⓓ journal 축 둘은 보지 않는다.
- **D-12 값(테스트 단계 위임 — 레인이 제안하고 팀장이 확정).** 감시 주기 **10:00 · 16:00 KST**
  (09:00 인증서 검사와 아침·오후 사슬 뒤 · 잠금 경합 창 밖)이고 그 수가 D-1 문턱의 셋째 항이 된다 ·
  감시 unit 의 `TimeoutStartSec` 는 러너 한 번의 실측 소요에 여유를 둔 값 · `10-defer.conf` 는
  두지 않는다(백업과 같은 판단).

## 하네스 레인 변경

**없음**(걸음 1 시점). `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가 0 건이다 — 그래서
rollback 이 되돌리지 않는 하네스 경로가 없고, `base..HEAD` 의 커밋 집합이 곧 in_scope 경로의 변경이다.
**라운드마다 다시 센다**(이 절은 상시다).

## 계약 갱신 (라운드마다 갱신)

- **D-3 의 채택 여부가 in_scope 를 가른다.** 채택하지 않으면 Kotlin 넷이 빠지고 acceptance 에서
  `./gradlew check` 가 빠진다 — 그때는 공백 계수가 셸 `psql` 로 서고 그 대가(정의 둘 · CI 에서 등식
  측정 불가)를 runbook 의 알려진 제한에 적는다.
- **D-12 의 값 셋은 제안이다**(계약 그대로 — 레인이 제안하고 팀장이 확정한다).
- 걸음 1 은 구현 0 줄이다. 새 파일·새 공개 표면이 생기면 **이 절에서 in_scope 와 대조해** 계약을
  갱신한다(수정 라운드가 만드는 새 파일의 반복 사각).
