# M17 / 17M 후속 ② — 켜기 리터럴의 게이트를 「이 파일이 값을 정한다」로 닫는다

```yaml
milestone: M17
slice: 17m-public-on-followups
base_sha: 1bf7eb7d25333fa21b8a5394567e2cf4bd8fc897   # main, PR #247 머지 커밋
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 라운드마다 움직인다>   # 마지막 산출물 커밋은 rollback.md 의 「실측 HEAD」
in_scope:
  - tools/prod-guards-check.sh             # 새 게이트의 술어 · 파일 열기 실패의 사유 가름
  - tools/prod-env.sh                      # 단언 사유 문면(빈 값 갈래) — 문면만
  - tools/prod-proxy-sites-check.sh        # 주석·출력의 「값 꼴 술어」 수 — 문면만
  - docs/runbook/m7-7f-production.md       # 요약 표 칸의 한정어 · 「급히 닫는 법」의 절 포인터
  - docker/compose.local-tls.yaml          # 주석의 한정어(값은 그대로다)
  - docker/compose.prod.yaml               # 게이트가 받는 꼴이 바뀌면 그 주석(값·줄은 그대로다)
  - app/src/main/kotlin/bidvector/app/BidVectorApplication.kt   # 설정 타입 KDoc 한 문장(주석만)
  - config/quality/                        # runbook 줄 등재본이 그 편집으로 움직일 때만
  - tools/census/apply-readonly-role.sh    # 계약 갱신 ① — 가드의 런타임 문면(문면만)
  - tools/census/readonly-role-check.sh    # 계약 갱신 ① — 정리 단언 둘 · 정책 보조 단언
  - docs/discovery/capability-map.md       # 계약 갱신 ① — 읽기 범위 OPEN 행에 한 줄
  - milestone-17.md                        # 계약 갱신 ① — 운영자 걸음 표에 실행된 사실
  - reports/evidence/m17/17m-public-on-followups/
out_of_scope:
  - 운영 compose 의 켜기 **값**과 그 단언의 값(이미 켜져 있고 운영에 반입됐다)
  - 앱의 거동(`app/` 는 주석 한 자리뿐이다 — 바이트코드가 같음을 잰다)
  - 조각 없는 host 로의 반입을 막는 구조(#247 의 알려진 제한 그대로 — 고치지 않는다)
  - 운영 host · 운영 env · 저장소 변수
acceptance_commands:   # job `container` 는 CI 가 정본이다. 이 slice 의 입력이 닿는 걸음을 미리 잰다
  - ./tools/prod-guards-check.sh           # 전경으로
  - ./tools/prod-env-keys-check.sh
  - bash -n tools/prod-guards-check.sh
  - bash -n tools/prod-env.sh
  - bash -n tools/prod-proxy-sites-check.sh
  - bash -n tools/census/apply-readonly-role.sh      # 계약 갱신 ④ — ① 이 그 둘을 in_scope 에 들였으나 이 목록에 없었다
  - bash -n tools/census/readonly-role-check.sh
  - ./tools/census/readonly-role-check.sh  # 자체 하네스(일회용 DB 컨테이너) — 운영·dev DB 에 닿지 않는다
  - ./tools/one-command-check.sh           # job `check`(빌드 래퍼로) — CI 가 정본이다
  - python3 tools/duplication-ratchet.py
rollback: reports/evidence/m17/17m-public-on-followups/rollback.md
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 무엇을 닫는가

#247 이 머지될 때 넘긴 것이다(그 PR 의 조치 코멘트가 목록을 든다). 차단 지적은 없었고, 게이트 술어의 구멍
하나와 문면 여럿이 남았다.

**구멍**: #247 의 새 게이트는 「운영 compose 가 그 키를 명시적으로 든다」를 **키 이름이 매핑에 있는가**로
잰다. 그 줄을 `!reset null` 로 바꾼 판은 키를 든 채 값을 내려놓고, 해석값은 가운데 파일의 참으로 남는다 —
세 게이트가 전부 초록이다(verifier 재현). 줄 삭제와 같은 상태를 다른 꼴로 만든 것이다. 운영 위해는 오늘
0 이다(켜진 채다).

## 결정

- **D-1 — 게이트는 꼴의 열거가 아니라 받는 꼴 하나로 닫는다.** 운영 compose 파일에서 그 키는
  `services.app.environment` **매핑에 직접** 있고 그 값은 **태그 없는 문자열 스칼라**여야 한다. 그 밖의
  꼴(태그 · 병합 키로 들어온 값 · 별칭 · null · 따옴표 없는 불리언 · 목록 꼴 · 다른 자리)은 전부 붉거나
  판정 불가다 — 꼴을 하나씩 막지 않고 **하나만 받는다**. 그 꼴이면 뒤 파일의 스칼라가 앞 파일을 덮으므로
  「이 파일이 값을 정한다」가 서고, 그 값이 단언과 같은지는 실 compose 를 해석하는 걸음이 이미 잰다.
  판정은 값을 푼 뒤의 자료가 아니라 **노드**(태그와 꼴이 보이는 층)에서 한다 — 앞 판은 태그를 흡수하는
  로더 위에 서 있어 이 축을 볼 수 없었다.
- **D-2 — 사유는 원인을 말한다.** 그 파일을 열지 못한 것과 구조가 기대와 다른 것이 같은 코드·같은 문면으로
  접혀 있다 — 가른다. 게이트의 판정(fail-closed)은 바꾸지 않는다.
- **D-3 — 문면은 사실 하나씩이다.** ⓐ 단언 사유의 불리언 갈래에 **빈 값**이 빠졌다 — 적기 전에 잰다(앱의
  바인딩이 빈 값을 어떻게 받는지 — 기존 test 에 경우가 없으면 「재지 않았다」로 적고 단정하지 않는다)
  ⓑ runbook 요약 표의 그 칸과 로컬 조립 주석에 「main 의」 한정어(머지와 반입 사이의 창에서 운영 상태로
  읽히지 않게) ⓒ 「급히 닫는 법」이 가리키는 절 — 렌더·설치를 실제로 도는 걸음만 가리킨다 ⓓ 실 compose 를
  해석하는 걸음의 주석·출력이 말하는 값 꼴 술어의 수 ⓔ 앱 설정 타입의 KDoc 한 문장(「기본값을 꺼짐에
  두면 그 창이 구조상 없다」는 운영 조립에서 사실이 아니다 — 가운데 파일이 그 값을 참으로 둔다).
- **D-4 — 받지 않는 것.** 가운데 파일도 파싱해 사유를 측정으로 만들자는 제안은 받지 않는다(그 파일에서
  키가 사라지면 삭제가 실제로 닫히므로 게이트는 과잉 보호 쪽으로만 틀린다 — 낡는 것은 문면이다).
  파서 격리 옵션의 가용 조건은 등재만 한다(러너에서 그 파서는 시스템 자리에 있다).

## 값 획득 축

새 공개 표면이 없다. 게이트가 받는 입력이 좁아질 뿐이다.

## 계약 갱신

① **#246 머지 뒤(팀장 · 2026-12-08).** 이 slice 에 둘을 얹는다 — CI 한 바퀴가 한 시간을 넘어 후속을 한 PR 로
묶는다. 이 브랜치는 그 머지를 담은 main 을 병합한다.

- **#246 의 마지막 리뷰가 남긴 낮은 등급 셋과 관찰 하나**(그 PR 의 조치 코멘트가 목록을 든다). ⓐ 가드의
  문면이 세 자리(적용 스크립트의 런타임 문면 · runbook 의 다시 치기 절과 종료 코드 절)에서 「소유」로 남았다
  — 술어는 「걷기 밖의 것」(소유 객체 · 행 보안 정책 등)으로 넓어졌다. **문면만** 고친다(하네스가 거는
  표지는 SQL 쪽 문자열이고 이 셋이 아니다) ⓑ 하네스의 정리 단언 둘이 공허하다(있든 없든 0 으로 끝나는
  명령의 종료 코드를 센다) — 지우기 **전에** 탐침이 있는지를 재게 한다 ⓒ 두 역할을 함께 겨냥한 정책의 보조
  단언이 둔하다(그 걷기는 정책을 지우지 않고 역할만 뺀다 — 행 수가 아니라 **겨냥한 역할 집합**을 본다)
  ⓓ 읽기 범위 OPEN 행에 한 줄 — 행 보안 정책으로 좁히는 처방을 고르면 가드와 다시 치기의 순서를 함께
  정해야 한다. 역할 SQL · 자세 질의 · 통로는 **건드리지 않는다**.
- **운영자 걸음 표에 실행된 사실을 적는다.** 2026-12-07 ~ 08 에 운영자가 친 걸음과 팀장이 확인한 결과다 —
  사실은 팀장 메모(`_workspace/m17-17m-public-on-followups/05_operator-steps-facts.md`)가 들고, 레인은
  그것을 옮기되 **확인되지 않은 것은 적지 않는다**(특히 예약 감시는 「손 실행 초록」까지만 확인됐다).

② **PR #248 리뷰 라운드 1 뒤(팀장 · 2026-12-08).** code-reviewer 가 `approve` 와 함께 낸 **MEDIUM 1 ·
LOW 6** 을 **이 PR 에서 전부 닫는다**(이 PR 자체가 후속 묶음이라 다시 넘기지 않는다). **in_scope 는 바뀌지
않는다** — 일곱이 가리키는 파일(runbook · `tools/prod-guards-check.sh` · `tools/census/readonly-role-check.sh` ·
`milestone-17.md`)이 모두 이미 그 목록 안이다. LOW 1(게이트 술어)은 값싼 쪽(주석)이 아니라 **구조 쪽**으로
받는다. 같은 걸음에서 main(web 리디자인 한 커밋)을 병합하고, 운영자 걸음 6 행의 예약 실행 사실을 팀장 메모의
새 절(「갱신 — 2026-12-08 22:22 KST」)로 갱신한다 — 역시 **메모에 없는 것은 적지 않는다**.

③ main 병합(`cbabe9d44` — #249 · #257 · #250 · #256 포함) · 복원 원천을 그 SHA 로 옮김(verifier 직전의 병합, 2026-12-11).

④ **verifier(ready-for-review · 장부 low 2)와 code-reviewer r4(approve · MEDIUM 1)를 받고(팀장 · 2026-12-11).**
산출물 지적은 code-reviewer 의 하나다 — 이 PR 에서 닫는다.

- **`milestone-17.md` 의 예약 실행 문장 둘을 그 뒤의 사실로 잇는다.** 종결 절의 문단과 운영자 걸음 6 행이
  「원인은 확인하지 못했다」에서 멈춰 있다. 병합으로 들어온 runbook 의 「왜 매시간인가」는 더 넓은 관측과 짚은
  원인과 이미 나간 처방(#256)을 든다 — 한 저장소의 두 문서가 다른 때를 말한다. 그날의 사실(다섯 가운데
  하나 · 그날은 원인을 확인하지 못했다)은 남기고, 뒤를 잇는다: 이틀을 더 읽은 관측이 원인을 저장소 밖으로
  짚었고 예약을 매시간으로 옮겼으며, 그 처방이 누락을 견디는지는 머지 뒤 48 시간의 실측으로 잰다. 「예약
  감시가 선다」로는 여전히 적지 않는다. 문면은 팀장이 정해 건넨 그대로다.
- **acceptance 목록에 셋을 더했다**(위 yaml). ① 이 census 의 두 스크립트를 in_scope 에 들였으나 그 점검이
  목록에 없었다(명령 장부와 CI 에는 있었다).
- **rollback 의 셋째 단언은 비교 상대를 밝힌다.** 「아홉 같고 둘 다르다」는 앞 복원 원천과의 비교였다 —
  규율이 말하는 상대(착수 base)와의 수를 함께 적는다.
- **main 을 한 번 더 따라잡는다.** main 의 보호 규칙이 머지되는 브랜치가 main 의 지금 판을 품기를 요구하고,
  web 줄의 PR(#252)이 먼저 머지됐다. 고정 SHA `a785bb4af744adec31af7c1970043030843cb50d` 를 병합하고 복원 원천을
  그 SHA 로 옮긴다(#252 의 경로와 이 slice 의 경로는 겹침 0).

## 하네스 레인 변경

없음.
