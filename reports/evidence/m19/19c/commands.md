# M19 / 19c — commands

**실측 HEAD 는 `rollback.md` 가 든다.** 판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 실측 HEAD 뒤에 오는 커밋은
이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 마이그레이션 **0** · `/etc/bidvector-v2/` 읽기 **0**.

## acceptance

Gradle 을 거치는 것은 빌드 래퍼를 지났다. 판정은 **종료 코드**다.

| 명령 | 잰 트리 | exit | 핵심 결과 한 줄 |
| --- | --- | --- | --- |
| `./gradlew --no-daemon check` | main 병합 커밋 | **0** | `BUILD SUCCESSFUL in 21m 5s` · 433 actionable — **272 실행** · 103 캐시 · 58 up-to-date · 붉은 줄 0. 이 slice 가 닿는 모듈(`adapters` · `app` · `workflow`)과 `build-logic` 의 test task 는 **실행**됐다(닿지 않는 커널 모듈은 입력이 같아 캐시에서 왔다) |
| web job 의 명령 열 — `lint` · `typecheck` · `gate:src-tree` · `api:types:check` · `test` · `gate:tests` · `build` · `gate:boundary-canary` · `test:e2e` · `test:e2e:journey` | 실측 HEAD | 전부 **0** | vitest **2,899** 통과 · 생성 타입은 커밋본과 **바이트 등식** · 셸 스모크 통과 **41** · 여정 통과 **57** · flaky 0 · 건너뜀 0 · spec 17/17(등록부와 같다) |
| `python3 tools/duplication-ratchet.py` | 실측 HEAD | **0** | web 0 / 한도 0. Kotlin 축은 앞 트리의 관측 리포트 그대로다(그 뒤 Kotlin 무변경 — 구현 동결 커밋에서 축 열셋 전부 한도와 같았다) |

**잰 트리 둘의 차이**: Kotlin `check` 를 잰 트리(main 병합 커밋)와 실측 HEAD 사이에 든 것은 `web/` 파일 열하나뿐이다(`git diff --name-only <병합 커밋>..<실측 HEAD> -- . ':!web'` 빈 출력 — Kotlin · OpenAPI · 문서 무변경). 「닿는가」의
종말 판정은 열거가 아니라 **PR 의 CI** 다(job 다섯을 돌려서 판정한다 · `container` · `ml-engine` · `mutation` 은 로컬에서
돌리지 않았다).

## 안 잰 것

- **변이** — 이 문서는 변이의 수를 적지 않는다. 실측의 정본은 PR 의 검증 판정 코멘트다.
- 「그 번호의 가장 높은 차수」 부분질의의 실행 계획(알려진 제한).
- 활용사례 캡처는 다시 찍지 않았다(out_of_scope).

## 새 public 표면이 밖에 허락하는 것

| 표면 | 밖에 허락하는 것 | 판정 |
| --- | --- | --- |
| 건 응답의 `noticeStatus` | 그 계정이 담은 건의 공고 상태. 같은 값을 알림 항목과 공고 검색이 같은 계정에 이미 낸다 — 건은 계정 소유 질의로만 나온다 | 연다 · 새 권한 아님 |
| 건 응답의 `higherNoticeRound` | 그 번호의 가장 높은 차수가 **제 차수보다 높을 때만** 그 값. 같은 사실을 공고 검색이 차수마다 행으로 낸다. 낮거나 같으면 밖으로 나가지 않는다 | 연다 · 계정 축을 넘지 않는다 |
| 투영 타입의 칸 둘(상태 · 가장 높은 차수) | 투영을 짓는 어댑터가 임의 값을 실을 수 있다 — 있는 세 칸과 같은 성질. **기본값이 없다** — 이중체가 두 칸을 「열림 · 새 차수 없음」으로 묵시로 접지 못한다 | 연다 |
| 표시 함수 둘(`noticeSignalsOf` · `higherNoticeRoundLinkTextOf`) | 받는 타입이 건 응답의 그 두 칸뿐이라 **건의 상태를 읽을 수 없다** | 연다 · 어휘 장부에 분류 등재 |
| 화면 줄 `NoticeRoundSignal` | 세 화면이 쓰는 줄 하나 · 금액·명령·시각 어휘에 닿지 않는다 | 연다 |

새 경로 0 · 새 상태 어휘 0 · 질의의 자리 표시자는 둘 그대로다.
