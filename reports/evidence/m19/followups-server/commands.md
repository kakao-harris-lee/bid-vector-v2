# M19 / followups-server — commands

**실측 HEAD 는 `rollback.md` 가 든다.** 판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 실측 HEAD 뒤에 오는 커밋은
이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 운영 경로 무접촉 · `tools/census/*` 실행 **0**.

## acceptance

판정은 **종료 코드**다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `./gradlew --no-daemon check --continue` | **0** | `BUILD SUCCESSFUL` · 붉은 줄 0 |
| `python3 tools/duplication-ratchet.py`(위 전건 뒤) | **0** | 전 축 한도 이하 — 올린 한도 0 |
| `./tools/prod-guards-check.sh`(전경) | **0** | 끝줄 「통과 2270 · 어긋남 0」 — 원천(main)의 수와 같다: runbook 의 펜스 줄을 건드리지 않았다 |
| CI job `ml-engine` 의 명령 열(`ml-engine/` 에서 — ruff 둘은 `--no-cache`) | **0**(열 전부) | ruff · mypy · import 계약 · pytest 전건 · 설계 래칫 통과 |

**잰 트리**: Kotlin 전건 · 래칫 · 운영 가드는 **실측 HEAD(병합 커밋)** 에서 쟀다. `ml-engine` 의 명령 열은 구현 레인이 커밋
`2c21e311d` 에서 쟀다 — 그 커밋과 실측 HEAD 사이에 `ml-engine/` 의 차이는 없다(`git diff --name-only 2c21e311d <실측 HEAD> --
ml-engine` 빈 출력). 종말 판정은 PR 의 CI 다(job 다섯을 돌려서 판정한다).

## 경계

`git diff --stat <원천>..<실측 HEAD> -- '*/src/main/*' adapters/src/main/resources ml-engine/src tools` 가 내는 것은
`BiddingSql.kt` **한 파일**이다 — 마이그레이션 · 운영 스크립트 · 그 밖의 출하 코드가 무접촉이다. 새 Kotlin test 클래스와 새
Python test 파일은 없다(게이트 등재 장부 무변경).

## 고치기 전 판이 놓치던 것 — 먼저 쟀다

- **S-5**: 합성 입력 둘(공백 둘 · 플래그 없음)이 가드 앞 판에서는 던지지 않았다.
- **S-6**: 버릴 clone 의 마이그레이션 하나에 그 꼴을 심으면 그 test 하나가 붉고 단언이 그 파일의 번호를 댄다.
- **S-4**: 메서드 차례를 강제로 뒤집어도 새 판은 초록이고, 앞 판의 test 에서 차례 선언만 걷은 것은 붉다.
- **S-13**: 가드와 직렬화 사이에 고치는 줄을 심으면 새 판은 붉고 앞 판은 초록이다.

## 안 잰 것

- **변이의 수** — 이 문서는 적지 않는다. 실측의 정본은 PR 의 검증 판정 코멘트다.
- runbook 의 고친 문장들은 어느 게이트도 읽지 않는다(산문이다) — 리뷰가 읽는다.

## 새 public 표면이 밖에 허락하는 것

없다 — 출하 코드의 변경은 질의 문장 안의 별칭 하나이고 뽑는 열의 이름은 그대로다.
