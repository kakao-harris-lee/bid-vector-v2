# M16 / 16B — 표본 충족 계기판

```yaml
milestone: M16
slice: 16b-sample-gauge
base_sha: fbce377417bb2d690c2cd6c4548ebf445c561507   # main, PR #231 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - app/src/main/kotlin/bidvector/app/          # 읽기 전용 러너(기존 러너 자리·배선 꼴을 따른다)
  - app/src/test/kotlin/bidvector/app/
  - workflow/src/main/kotlin/bidvector/workflow/ # 계수 use case 가 필요하면
  - workflow/src/test/kotlin/bidvector/workflow/
  - adapters/src/main/kotlin/bidvector/adapters/ # 읽기 질의
  - adapters/src/test/kotlin/bidvector/adapters/
  - tools/prod-sample-gauge.sh                  # 운영 래퍼(신설 — 공유 술어는 tools/prod-env.sh 것을 쓴다)
  - tools/prod-guards-check.sh                  # 새 래퍼의 단언
  - tools/one-command-check.sh                  # 여정에 태울 때만
  - docs/runbook/m7-7f-production.md            # 계기판 절(손 실행 · unit·timer 문면 · 읽는 법)
  - config/quality/                             # gate-tests · architecture-policy · runbook 줄 등재
  - docs/discovery/capability-map.md
  - milestone-16.md
  - reports/evidence/m16/16b/
out_of_scope:
  - 쓰기 0 — 러너는 어떤 표에도 쓰지 않는다(읽기 전용 트랜잭션). 마이그레이션 0.
  - 수집·승격 러너, 표본 자격 규칙(`SampleEligibility`)·관문 문턱의 뜻 — 바꾸지 않는다. 읽어 쓴다.
  - `contracts/**` · ml-engine · web.
  - /etc · systemd 의 실제 설치 · 운영 DB 접속 · 조달청 실호출 — slice 안에서는 0.
acceptance_commands:
  - ./gradlew check
  - ./tools/prod-guards-check.sh
  - bash -n tools/prod-sample-gauge.sh tools/prod-guards-check.sh
  - tools/one-command-check.sh
rollback: reports/evidence/m16/16b/rollback.md
```

## 무엇을 닫는가

`milestone-16.md` 「16B」 — 「지금 표본이 관문까지 얼마나 남았는가」를 매일 같은 수로 낸다. 관문을 넘는 날을
사람이 세지 않게 한다. 16F(채점)는 이 수가 통과를 알릴 때 열린다.

## 결정

- **D-1 질의 묶음이 아니라 러너다.** 표본 자격은 Kotlin 의 규칙(`SampleEligibility`)이다. 같은 규칙을 SQL 로
  다시 쓰면 정규화가 어긋나 행이 조용히 빠진다(16A 계열의 선례). 러너가 **그 규칙 자신**을 불러 센다. 층
  게이트가 어댑터에서 그 규칙을 이름으로 못 부르게 하면 술어를 받아 넘긴다.
- **D-2 내는 수는 닫힌 열거다.** ⓐ 승격된 개찰 행 수 ⓑ 창(ISO 공고주)별 크기 ⓒ 업종 코드 채움률(공사·용역
  갈라서 — `OPEN-6F9-ML-CATEGORY-CODE-SPACE` 의 영향을 수로 낸다) ⓓ 표본 자격 통과 수·통과율과 **탈락 사유별
  수** ⓔ 「승격은 됐으나 상세가 없는」 행 수(16A 실측: 승격 수 ≠ 상세가 찬 공고 수) ⓕ 관문 문턱과 **남은 수**,
  통과 여부. 관문 문턱은 M8 채점이 쓰는 그 값을 **같은 원천에서 읽는다**(사본 상수 금지 — 원천이 어디인지는
  착수 실측으로 찾고, 읽을 길이 없으면 멈추고 보고한다).
- **D-3 출력은 기계가 읽는 한 줄 + 사람이 읽는 표.** 마지막 줄은 `key=value` 한 줄(다른 러너의 결말 줄 꼴)이고
  17K(미실행 경보)가 뒤에 읽을 수 있게 키 집합을 test 가 등식으로 잠근다. 계정·공고 식별자·원문은 출력에
  싣지 않는다(수만).
- **D-4 종료 코드.** 0 = 쟀다(관문 미달 포함) · 관문 통과는 **코드가 아니라 출력 칸**으로 알린다(unit 이
  「통과」를 실패로 읽지 않게). 그 밖은 기존 러너의 번역 표를 따른다.
- **D-5 메모리는 표 크기에 묶이지 않는다.** 개찰 표는 매일 는다. 전건을 리스트로 올리지 않고 흘려 센다 —
  행 수를 늘린 test 하나로 잠근다(크기 N 과 2N 에서 최대 보유가 같음을 재는 꼴이면 충분하다).
- **D-6 래퍼는 사본을 만들지 않는다.** `tools/prod-env.sh` 의 공유 술어(잠금 · manifest · 둘째 env 없음 여부 ·
  종료 코드 번역)를 쓴다. PR #230 이 그 파일들을 정리 중이다 — `../bid-vector-v2-pr230` 을 **읽기 전용으로**
  보고 그 뒤의 꼴에 맞춰 쓰고, #230 이 머지되면 main 을 병합한 뒤 마지막 전건을 돈다.
- **D-7 unit·timer 는 문면까지.** runbook 에 unit·timer 문면(승격 05:30 뒤 — 06:10 KST)과 손 실행 단계를 적는다.
  설치는 운영자다.

## 착수 실측 (구현 전에 재고 `_workspace/m16-16b/01_survey.md` 에 적는다)

1. 관문 문턱과 표본 자격의 원천 — 어느 타입·정책 파일인가, 러너에서 읽을 길.
2. 기존 읽기 전용 러너·래퍼 중 가장 가까운 선례와 그 배선(architecture-policy tier · EXPECTED_EXEMPT_COUNT ·
   gate-tests 등재 자리).
3. D-2 의 각 수가 어느 표·칸에서 나오는가. 나오지 않는 수가 있으면 그 수를 빼지 말고 보고한다.

## 알려진 제한 · rollback

구현 뒤 `rollback.md`(in_scope 경로 한정 `git restore --source=<base>`)와 함께 채운다.

## 하네스 레인 변경

없음(착수 시점).
