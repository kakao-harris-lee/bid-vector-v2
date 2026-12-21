# M19 / followups-server — commands

**실측 HEAD 는 `rollback.md` 가 든다.** 판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 실측 HEAD 뒤에 오는 커밋은
이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 운영 경로 무접촉 · `tools/census/*` 실행 **0**.

## acceptance

판정은 **종료 코드**다. 전부 **실측 HEAD** 에서 쟀다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `./gradlew --no-daemon check --continue` | **0** | `BUILD SUCCESSFUL` · 붉은 줄 0 |
| `python3 tools/duplication-ratchet.py`(위 전건 뒤) | **0** | 전 축 한도 이하 — 올린 한도 0 |
| `./tools/prod-guards-check.sh`(전경) | **0** | 끝줄 「통과 2270 · 어긋남 0」 — 원천(main)의 수와 같다: runbook 의 펜스 줄을 건드리지 않았다 |
| `ml-engine` job 의 ruff 둘(`--no-cache`) · mypy · import 계약 · pytest 전건 · 설계 래칫 · 재활용 출처 대조 | **0**(열 전부) | 그 job 의 나머지 걸음(extras 분리 · wheel · 액션 핀)은 PR 의 CI 가 돈다 |

종말 판정은 PR 의 CI 다(job 다섯을 돌려서 판정한다).

## 경계

`git diff --stat <원천>..<실측 HEAD> -- '*/src/main/*' adapters/src/main/resources ml-engine/src tools` 가 내는 것은
`BiddingSql.kt` **한 파일**이다 — 마이그레이션 · 운영 스크립트 · 그 밖의 출하 코드가 무접촉이다. 새 Kotlin test 클래스와 새
Python test 파일은 없다(게이트 등재 장부 무변경). runbook 의 바뀐 줄 가운데 펜스 안의 줄은 0 이다.

## 어느 술어가 무엇을 보는가 — 변이로 쟀다

- **S-5**: 합성 입력 둘(공백 둘 · 플래그 없음)은 「줄마다 정확히 하나」 가드가 없으면 던지지 않는다.
- **S-6**: 버릴 clone 의 마이그레이션 하나에 그 꼴을 심으면 그 test 하나가 붉고 단언이 그 파일의 번호를 댄다.
- **S-4**: 메서드 차례를 강제로 뒤집어도 상대 증인은 초록이고, 절대 수 단언은 차례 선언 없이 붉다. 「이미 저장」 계수를
  죽이는 변이는 두 run 의 차를 재는 단언만 본다(호출 수의 단언들은 초록이다).
- **S-13**: 가드와 직렬화 사이에서 고치는 줄은 바이트에 건 가드가 본다. 가드와 반환 사이에서 고치는 줄은 함수 안의 가드가
  보지 못하고, 공개 출구의 결과에 가드를 거는 test 가 본다.

## 안 잰 것

- **변이의 수** — 적지 않는다. 정본은 PR 의 검증 판정 코멘트다.
- runbook 의 고친 문장들은 어느 게이트도 읽지 않는다(산문이다) — 리뷰가 읽는다.

## 새 public 표면이 밖에 허락하는 것

없다 — 출하 코드의 변경은 질의 문장 안의 별칭 하나이고 뽑는 열의 이름은 그대로다.
