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
