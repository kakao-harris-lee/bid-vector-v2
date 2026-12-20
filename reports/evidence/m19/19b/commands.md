# M19 / 19b — commands

**실측 HEAD 는 `rollback.md` 가 든다.** 판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 실측 HEAD 뒤에 오는 커밋은
이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 운영 경로 무접촉 · `tools/census/*`(읽기 전용 통로 포함) 실행 **0**.

## acceptance

판정은 **종료 코드**다. 셋 다 **실측 HEAD(병합 커밋)** 에서 쟀다. 전건에는 계약의 명령에 `--continue` 를 붙였다 — 첫 붉음에서
멈추지 않고 붉은 것을 전부 보게 한다(종료 코드의 뜻은 같다).

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `./gradlew --no-daemon check --continue` | **0** | `BUILD SUCCESSFUL` — 같은 worktree 의 앞선 전건 실행 위에서 **증분으로** 돌았다(바뀐 입력에 닿는 task 만 다시 실행 · 나머지는 up-to-date). 처음부터 도는 판정은 PR 의 CI 다 |
| `python3 tools/duplication-ratchet.py` | **0** | 열세 축 전부 한도 이하 — `app` 축의 한도를 **내렸다**(127 → 126 · 계약 갱신 ④). 올린 한도 0 |
| `./tools/prod-guards-check.sh`(전경) | **0** | 끝줄 `prod-guards-check: 통과 2019 · 어긋남 0` |

종말 판정은 PR 의 CI 다(job 다섯을 돌려서 판정한다).

## 경계 — diff 0 줄인 자리

`git diff --stat <착수 base>..<실측 HEAD> -- workflow/src/main/kotlin/bidvector/workflow/notice
adapters/src/main/kotlin/bidvector/adapters/notice adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcCandidateSource.kt
app/src/main/kotlin/bidvector/app/collection/RequirementCollectionRunner.kt
app/src/main/kotlin/bidvector/app/collection/RequirementCollectionProperties.kt tools/prod-requirement-collection.sh
tools/prod-guards-check.sh workflow/src/main/kotlin/bidvector/workflow/collection contracts` 가 **빈 출력**이다 — 공고 검색 ·
평가 후보의 출하 포트 · 걷기와 마침 줄 · 설정 클래스 · 래퍼 · 운영 가드 · 계약 파일이 무접촉이다. 층 정책 파일의 diff 는 죽은
허용 쌍 한 줄의 삭제뿐이고 허용 뿌리 값(`source.scoped-allowed-roots.*`)을 담은 줄은 그 diff 에 없다(계약 갱신 ③).

## 조사 질의 (D-10)

`tools/census/requirement-candidate-census.sql` 은 **운영에 돌리지 않았다** — 읽기 전용 통로의 운영 실행은 운영자 승인
사항이다. 그 수(앞 · 뒤 · 분해 · 남은 몫)는 `milestone-19.md` 완료 조건 5 의 증인이고, 승인 뒤의 출력 그대로 여기에 싣는다
(머지 뒤면 마일스톤의 종결 절이 싣는다). 지금 그 질의를 지지하는 것은 씨앗 DB 의 등식 test 다(checklist 의 D-11 행).

## 안 잰 것

- **변이** — 이 문서는 변이의 수를 적지 않는다. 실측의 정본은 PR 의 검증 판정 코멘트다.
- **운영 규모의 실행 계획** — 창 질의(상한과 `OFFSET` 이 붙은 꼴)와 조사 질의의 운영 계획 · 소요 시간. 조사 질의는 문장
  상한(180 초) 아래에서 돌고, 넘으면 그 실행이 실패로 선다(수를 내지 않는다).
- **운영에서의 앞 · 뒤 수** — 위 「조사 질의」.

## 새 public 표면이 밖에 허락하는 것

| 표면 | 밖에 허락하는 것 | 판정 |
| --- | --- | --- |
| `adapters.evaluation` 의 창 읽기 클래스(메서드 하나) | `DataSource` 를 가진 주체에게 공고 식별자의 목록(읽기). 평가 포트가 같은 모집단을 공고 전체로 이미 낸다 | 연다 — 새 권한이 아니다 · 쓰기 0 |
| `RequirementCollectionCandidates` 의 이음매(중첩 함수 인터페이스) | 배선이 꽂는다 — 배선은 지금도 후보 포트 전체를 갈아 끼울 수 있다 | 연다 — 동치 |
| 조사 질의(읽기 전용 통로) | 수와 기준 시각 — 공고 식별자를 내지 않는다 | 연다 |
