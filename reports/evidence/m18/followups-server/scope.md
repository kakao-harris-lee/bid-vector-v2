# M18 후속 묶음 — 서버 test · 조사 질의 · 장부 (production 거동 0)

> M18 의 slice 들이 판정·조치 코멘트에서 「후속 묶음으로 넘긴다」고 적은 것 가운데 **서버의 test · 조사 질의 ·
> 주석과 장부**를 받는다. 색인은 `milestone-18.md` 「M18 종결」의 「넘긴 후속」 표(PR #266)이고 선례는 M17 의 #248
> 이다. **production 의 거동은 바뀌지 않는다** — 바꿔야 닫히는 항목은 받지 않고 보고한다. web 쪽은 형제 묶음
> (`reports/evidence/m18/followups-web/`)이 받는다. 지위: 승인된 M18 계획의 후속 걸음 — 계약의 문면 확인은 PR 에서.

```yaml
milestone: M18
slice: followups-server
base_sha: 09e27bb24263207eb86ccd548a9bf539e30e8962   # main — 18C 화면 걸음(#264) 머지 커밋
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다>
in_scope:
  - tools/census/effective-round-cancel-census.sql   # 「뒤」를 재는 줄 · 낡은 라벨
  - app/src/test/ · adapters/src/test/ · workflow/src/test/   # test 만 — src/main 무변경
  - config/ · build-logic/        # 새 test 클래스의 등재가 드는 자리만(gate-tests 류)
  - docker/                       # 주석 문장만 — 지시문 무변경
  - reports/evidence/m18/18d-screen/ · reports/evidence/m18/18c-screen/   # 사실 정정만(판정 이력은 그대로)
  - reports/evidence/chore/cve-go-stdlib-xnet-shadow-20261216/           # 같은 규칙
  - reports/evidence/m18/followups-server/
out_of_scope:
  - `src/main` 의 Kotlin · openapi · 마이그레이션 · 정책 값 — 거동을 바꾸는 일
  - web/ — 형제 묶음의 일
  - runbook — 이 묶음이 고치지 않는다(조사 질의의 실행 절차는 그대로다)
  - 조사 질의를 운영에 돌리는 일 — 반입 뒤 팀장이 읽기 통로로 한다. 레인과 verifier 는 운영에 돌리지 않는다
  - capability-map 의 「후속 slice」 행(차수 승계 · 취소 알림 · 줄 단위 표지 등)
acceptance_commands:   # CI job 의 명령 그대로. 줄일 수 있는 단위는 job 뿐이다
  - ./gradlew --no-daemon check             # 빌드 래퍼로 · 알려진 빨강이 없으므로 --continue 없이
  - python3 tools/duplication-ratchet.py    # 관찰 CPD 리포트를 --rerun 으로 먼저 만든다 · `app` 축은 한도에 꽉 차 있다
  - job `container` 의 명령                  # docker/ 의 주석을 만지므로 — 닿는지는 돌려서 판정한다
  - ./gradlew --no-daemon leakPatternGate   # evidence 커밋 뒤
  - job `ml-engine` · `web` · `mutation`    # PR 의 CI 가 정본(이 묶음이 닿지 않는다는 것을 열거로 주장하지 않는다)
rollback: reports/evidence/m18/followups-server/rollback.md
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 결정

각 항목의 원문은 괄호 속 PR 의 판정 코멘트다(`gh pr view <N> --json comments`). 「기본값」이 조사와 어긋나면 걸음 1
에서 멈추고 묻는다.

- **S-1 (종결 대조 · 완료 조건 4) 조사 질의가 「뒤」를 잰다.** `milestone-18.md` 의 종결 절은 조건 4 의 뒤 수를
  평가 run 마침 줄의 `scanned=` 로 정했다 — 출하 술어가 좁히기 전에 센 후보 행 수다. 그 수를 같은 시점의 조사
  질의와 **등식으로** 맞대려면 질의가 출하 술어를 따라야 하는데, 지금 그 질의의 후보 집합은 18C 앞의 술어다.
  ⓐ 출하 술어와 같은 뜻으로 센 행 수 한 줄을 더한다(유효 차수만 · 최고 차수가 취소면 그 번호를 뺀다 — 술어의
  뜻은 `CandidateSql.kt` 가 정본이다) ⓑ 앞 판의 `A.candidates` 줄은 지우지 않고 **라벨을 사실로** 고친다(18C
  앞의 술어로 센 수 — 「출하 후보 질의가 내는 행 수」는 이제 거짓이다). 앞 수와의 비교가 그 줄에 달려 있다
  ⓒ **두 사본이 갈리지 않게 잠근다**: 같은 DB 에서 그 새 줄의 값 == `JdbcCandidateSource` 가 내는 `scanned` 임을
  test 가 잰다(차수가 둘인 번호 · 최고 차수가 취소인 번호 · 마감이 지난 행을 심은 표본에서). 증인: 질의의 새
  줄에서 「최고 차수만」을 걷는다 → 붉다 ⓓ 읽기 통로의 제약 안이다 — `SELECT` 뿐이고, 문장 제한 시간(앞 실행이
  상한에 가까웠다) 안에서 돈다. 새 줄이 큰 스캔을 한 번 더 부르지 않게 기존 CTE 위에 선다.
- **S-2 (#262 — 18D 화면 걸음이 넘긴 Kotlin 쪽) 요약 카드의 사실 키.** 사실 키의 집합과 그 밖의 키의 집합이
  겹치지 않는다는 단언(R2-6) · 요약 카드의 독립 키 전수(cr R-6) · R2-4 · R2-5. 걸음 1 이 원문을 읽어 항목마다
  「받는다 / 받지 않는다(사유)」로 가른다. test 로만 닫는다.
- **S-3 (#258 · #259 — 서버 slice 가 넘긴 low) test 로 닫히는 것만.** 걸음 1 이 두 PR 의 마지막 조치 코멘트에서
  넘긴 것을 목록으로 만들고, `src/main` 을 만지지 않고 닫히는 것만 받는다. 나머지는 목록에 사유와 함께 남긴다
  (그 목록이 다음 서버 slice 의 입력이다).
- **S-4 (#265 — 이미지 취약점 처방이 넘긴 것) 주석과 장부.** ml-serving Dockerfile 주석의 회차 서술 한 문장 ·
  caddy 빌드 주석이 빌더와 실행 이미지의 alpine minor 를 말하는 문장(계약 D-8 이 「그 주석이 싣는다」고 적은
  문장이 실제로는 없다 — 주석을 사실로 세우거나 계약의 그 문장을 고친다. 걸음 1 이 어느 쪽이 참인지 본다) ·
  계약의 acceptance 가 없는 파일 이름을 가리키는 것 · evidence 의 줄 수. **지시문은 한 글자도 바꾸지 않는다** —
  `git diff` 가 주석 줄만 내는 것으로 확인하고, `container` job 의 줄 집합 게이트가 그 주석을 읽는지 먼저 본다.
- **S-5 장부 정정 — 머지된 slice 의 evidence 가 말하는 거짓 몇 줄.** 18d-screen: 「별칭·구조분해」 줄 세 자리 ·
  checklist 의 줄 수 한 자리 · rollback.md 의 「여정의 세 상태」 · 탐침 수 · 알려진 제한을 가리키는 포인터 ·
  D-27 의 문장(18E 화면 걸음이 닫은 뒤의 사실로). 18c-screen: checklist 의 D-17 행 — 화면 쪽 주석은 형제 묶음이
  고친다. **그 행은 「그때는 반만 닫혔고 후속 묶음(web)이 닫았다」로 적는다**(형제 묶음이 먼저 머지되지 않았으면
  「닫는다」로 — 머지 순서에 맞춘다). 원문은 #262 · #264 의 verifier 판정 코멘트의 장부 절이다. 판정 이력과 수치의
  출처는 건드리지 않는다 — 사실과 다른 문장만 고친다.
- **S-6 중복 래칫의 `app` 축은 한도에 꽉 차 있다(127/127).** test 를 더하면 넘을 수 있다 — **한도는 올리지
  않는다.** 커밋 전에 먼저 잰다. 넘으면 짝의 양쪽을 한 몸으로 옮긴다.

## 걸음

1. **조사 → 멈춤.** 위 항목마다 「사실 · 닿는 파일 · 제안 처분 · 증인」을 `_workspace/m18-followups-server/01_survey.md`
   에 표로 적는다. S-1 은 설계(새 줄의 SQL 꼴 · 기존 CTE 재사용 · test 를 어느 모듈에 둘지 — 층 게이트가 허락하는
   자리)를 제안한다. 판정 코멘트에는 있는데 이 계약에 없는 서버·장부 쪽 넘긴 지적을 찾으면 더한다. **팀장의 계약
   갱신 ① 을 받은 뒤 구현한다.**
2. 구현 — 붉은 것을 먼저. 항목마다 커밋을 가른다. 새 test 클래스는 만드는 커밋에서 등재한다.
3. 전건(한 HEAD 에서) → 변이(버릴 clone · 바꿔치우기 · 적용 직후 numstat) → rollback 실측(복원 대상을 마지막으로
   만진 커밋에서 · 그 뒤는 자기 evidence 디렉터리만 — 다른 slice 의 evidence 를 고치는 커밋은 **실측 앞**이다) →
   evidence → `leakPatternGate` → 동결 보고.

## 값 획득 축

production 의 공개 표면은 늘지 않는다(`src/main` 무변경). test 가 출하 술어의 값을 얻으려고 가시성을 넓히고 싶어지는
자리가 표적이다 — **넓히지 않는다.** 포트로 이미 얻을 수 있는 값(`scanned`)으로 잰다.

## 하네스 레인 변경

없음(착수 시점).

## 계약 갱신 ① — 걸음 1 의 조사를 받고 (2026-12-16)

조사(`_workspace/m18-followups-server/01_survey.md`)가 계약의 기본값 둘을 뒤집었다. 둘 다 조사가 맞다.

- **S-1′ (S-1 ⓐ 를 거둔다) 「뒤」를 재는 줄은 이미 있다 — 새 줄을 더하지 않는다.** 계약은 그 질의의 후보 집합이
  18C 앞의 술어라는 것만 보고 줄 하나를 더하라고 적었다. 틀렸다: §B 의 `B.candidates_after` 가 **수집된 최고
  차수만** 남긴 후보 행을 세고(`notice` 전체에서 뽑은 최고 차수와 견준다), 그것이 출하 술어의 셋째 성질(더 높은
  차수가 없다)과 같은 뜻이다. 그래서 평가 마침 줄의 `scanned=` 와 맞댈 상대는 **그 줄**이다 — 앞 수 8,491 이
  바로 그 줄이었다. 같은 수를 두 라벨로 내는 사본을 만들지 않는다.
  ⓐ′ 그 줄의 설명이 출하와의 대응을 말하게 한다(「= 평가 마침 줄의 `scanned` 와 같은 뜻」).
  ⓑ 그대로다 — `A.candidates` 의 설명을 사실로(18C 앞의 술어로 센 수 · 앞 판과의 비교가 이 줄에 달려 있다 ·
  출하가 내는 수는 `B.candidates_after` 다). 줄은 지우지 않는다. **질의의 문장은 한 글자도 바꾸지 않는다 —
  바뀌는 것은 설명 글자뿐이다.**
  ⓒ 등식 test 는 조사의 설계대로: `JdbcCandidateSourceTest` 곁의 새 클래스 하나가 질의 **파일에서** 그 CTE
  묶음과 그 한 줄을 뽑아 돌리고(질의 문자열을 test 가 다시 적지 않는다), 같은 DB 에서 포트가 내는 `scanned` 와
  맞댄다. 표본은 셋을 가른다(차수가 둘인 번호 · 최고 차수가 취소인 번호 · 마감이 지난 행) — 그리고 **둘 다 0
  이 아님**을 먼저 단언한다(빈 표본의 등식은 아무것도 말하지 않는다). 파일은 `ReadonlyRoleTest` 의 선례대로
  **Gradle 선언 입력 + 시스템 프로퍼티**로 받는다(선언 입력이 없으면 질의만 고친 변경에서 그 test 가 돌지
  않는다). 뽑는 자리의 표지가 정확히 한 번 맞지 않으면 test 가 **던진다**(조용히 빈 문자열을 돌리지 않는다).
  질의는 DB 의 `now()` 를, 포트는 주입 시계를 쓴다 — 표본의 마감을 지금에서 넉넉히 떨어뜨려 그 차이가 결과를
  가르지 않게 한다(그 근사는 질의 머리말이 이미 적고 있다).
  증인 둘: 질의의 그 줄을 「후보 집합 안 최고 차수」로 바꾼다 → 붉다 · 질의의 설명만 바꾼 커밋에서 그 test 가
  **실제로 돈다**(task 가 UP-TO-DATE 로 건너뛰지 않는다).
- **S-6′ 한도의 정본은 `config/quality/duplication-ratchet.toml` 의 `[limits.cpd]` 다**(`app = 127`). 계약이 그
  자리를 적지 않았다. 올리지 않는다.

**받는 것 · 받지 않는 것(조사의 처분을 그대로 받는다).**

- **S-2′** R2-6 · code-review R-6 을 받고, 같은 자리의 N-6 · N-9 와 #258 LOW-3(공유 표본을 지원 파일로)을 **한
  커밋**으로 묶는다 — 넷이 같은 두 집합과 같은 object 를 쓴다. R2-4 는 받지 않는다(판정이 등재로 끝냈다).
  R2-5 는 형제 묶음(web)으로 보낸다.
- **S-3′** #258 LOW-4(갈래 칸 기대값을 축어 문자열로)를 받는다. **#259 L-1 을 받는다**: 응답의 `overdue` 와
  `reconciliationCandidate` 가 **서로 다른 값**인 표본 하나를, 응답 칸을 값으로 재는 그 test(`BidCaseEndpointTest`
  — 18E 의 D-40′ 가 세운 자리) 곁에 둔다. 증인은 그 판정의 변이 그대로다(두 칸의 매핑을 맞바꾼다 → 붉다).
  **이 커밋을 마지막에 두고, 그 앞에서 래칫을 잰다.** 새 「전부 빈 수집 명령」 토막을 만들지 않고 있는 도우미를
  쓴다. 넘으면 #258 LOW-5 의 처방(세 토막을 한 자리로)으로 닫는다 — 그때만 LOW-5 를 받는다.
  받지 않는다: 꼴 test 의 시간 상한(#258 N-4 — production 의 꼴을 고쳐야 닫힌다. 종결 PR #266 이
  `OPEN-18D-PATTERN-MATCH-WITHOUT-DEADLINE` 행으로 세운다) · #259 L-3(이미 OPEN 행이다) · #259 R-5(runbook 에
  판정 질의를 싣는 일 — 운영자 결정으로 종결 절에 올렸다).
- **S-4′** M-1 · M-2 ⓐ · L-1 · L-2(ⓐⓑⓒ 셋 다 — 두 회차 연속 미룬 것을 끊는다) · verifier L-1 · L-2 · L-3 을
  받는다. M-2 는 두 Dockerfile 에 **같은 글자**로 한 문장을 둔다. 「같은 글자」에는 증인이 없다(산출물 등식은
  바이너리의 해시라 주석에 닿지 않는다) — **알려진 제한으로 적고 새 게이트를 세우지 않는다.** 줄 수는 절대 수를
  빼고 다시 낡지 않는 꼴로. NIT 둘은 판정대로 그대로 둔다.
- **S-5′** 조사가 짚은 일곱 자리 그대로. 18c-screen 의 그 행은 머지 순서에 맞춘다.
- **S-7 (신설 — 종결 PR #266 의 verifier L-5) runbook §7 머리의 「주의(M18/18E)」 한 문장.** 그 주의는 「이 어휘를
  처음 든 release 에는 빼는 조작이 화면에 없다 — 잔재가 실제로 생기는 것은 화면 걸음이 든 release 부터다」라고
  적는다. M18 은 **한 번에** 반입한다(운영자 결정 2026-12-09) — 그 어휘를 처음 든 release 가 화면 걸음까지
  싣는다. 그 문장을 사실로 고친다(산문 한두 문장 — **명령 줄은 더하지 않는다** · 판정 질의를 옮겨 싣지 않는다).
  줄 집합 게이트에 닿는지는 `container` 의 그 명령을 돌려서 판정한다.

**in_scope 에 더한다**(위 결정이 드는 자리 — 그 밖은 그대로다): `adapters/build.gradle.kts`(선언 입력과 프로퍼티
한 쌍) · `config/quality/gate-tests.properties`(새 test 클래스) · `config/quality/vuln-allowlist.properties`(주석
문장만 — 키와 값 무변경) · `docs/runbook/m7-7f-production.md`(S-7 의 그 문단만). out_of_scope 의 「runbook」 줄은
S-7 의 그 문단을 뺀 나머지로 읽는다.

**커밋 차례**: ① S-1′(질의의 설명 · 배선 · 새 test · 등재) ② S-2′ 묶음(+LOW-3) ③ LOW-4 ④ S-4′(주석 · chore 장부)
⑤ S-5′ · S-7 ⑥ 래칫 측정 → #259 L-1. 다른 slice 의 evidence 와 runbook 을 고치는 커밋은 rollback 실측 **앞**이다.

## 계약 갱신 ② — main 따라잡기 (2026-12-16)

- 종결 PR #266 이 머지돼 main 이 움직였다. 고정 SHA `fa1c27fb604cf72b194a5e75d70915de609464d5` 를 병합하고
  **base 와 복원 원천을 그 SHA 로 옮긴다**. 그 PR 이 들인 세 경로(`milestone-18.md` · `milestone-17.md` ·
  `docs/discovery/capability-map.md`)와 이 묶음의 경로는 겹치지 않는다 — 교집합이 `comm -12` 빈 출력이고
  `container` 의 어느 명령도 그 셋을 읽지 않는다(둘 다 레인이 재서 적었다).
