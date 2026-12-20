# M19 / 19d — commands

**실측 HEAD 는 `rollback.md` 가 든다.** 판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 실측 HEAD 뒤에 오는 커밋은
이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 외부 발송 **0** · 운영 경로 무접촉 · `tools/census/*` 실행 **0**.

## acceptance

판정은 **종료 코드**다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `./gradlew --no-daemon check --continue` | **0** | `BUILD SUCCESSFUL` — 같은 worktree 의 앞선 실행(구현 레인의 모듈 test) 위에서 **증분으로** 돌았다: 바뀐 모듈만 다시 실행되고 나머지는 up-to-date 다. 처음부터 도는 판정은 PR 의 CI 다 |
| `python3 tools/duplication-ratchet.py` | **0** | 열세 축 전부 한도 이하 — 한도 값 변경 0(Kotlin test CPD 는 `cpdCheckObserved` 의 리포트를 읽는다 — 위 전건 뒤에 쟀다) |
| `./tools/prod-guards-check.sh`(전경) | **0** | 끝줄 `prod-guards-check: 통과 2019 · 어긋남 0` |
| web job 의 명령 열 — `lint` · `typecheck` · `gate:src-tree` · `api:types:check` · `test` · `gate:tests` · `build` · `gate:boundary-canary` · `test:e2e` · `test:e2e:journey` | **0**(열 전부) | 생성 타입의 바이트 등식 성립 · 단위 · 스모크 · 여정 전건 통과 |

**잰 트리**: Kotlin 전건 · 래칫 · 운영 가드는 **실측 HEAD(병합 커밋)** 에서 쟀다. web 명령 열은 구현 레인이 커밋 `32880cdd9` 에서
쟀다 — 그 커밋과 실측 HEAD 사이에 `web/` · `openapi/` 의 차이는 없다(`git diff --name-only 32880cdd9 <실측 HEAD> -- web openapi`
빈 출력). 종말
판정은 PR 의 CI 다(job 다섯을 돌려서 판정한다).

## 외부 통로의 경계 (D-10)

`git diff --stat <착수 base>..<실측 HEAD> -- adapters/src/main/kotlin/bidvector/adapters/notification contracts
tools/prod-notification-relay.sh tools/prod-notification-sweep.sh` 가 **빈 출력**이다 — 문면 렌더러 · outbox · relay ·
운영 알림 래퍼 둘 · 계약 파일이 무접촉이다.

## 안 잰 것

- **변이** — 이 문서는 변이의 수를 적지 않는다. 실측의 정본은 PR 의 검증 판정 코멘트다.
- **세는 질의의 실행** — 읽기 전용 통로로도 돌리지 않았다(운영 읽기는 운영자 승인 사항이다).
- **운영에서의 첫 훑기** — 반입 뒤 이미 취소돼 있던 건에 몇 줄이 서는가는 반입 뒤에 안다(`scope.md` 「알려진 제한」).
- 훑기는 여정 하네스에서 돌지 않는다 — 여정은 회귀만 본다.

## 새 public 표면이 밖에 허락하는 것

| 표면 | 밖에 허락하는 것 | 판정 |
| --- | --- | --- |
| 알림 종류 하나(wire · DB) | 그 계정의 알림함 항목 하나 — 같은 계정이 건 응답과 공고 검색에서 이미 보는 사실(공고의 취소)이다 | 연다 — 계약의 두 자리 · DB 의 CHECK · 화면 표가 같은 아홉이고 등식 test 가 잠근다 |
| 훑기가 읽는 건의 사실에 불리언 하나 | 후보 포트를 구현하는 쪽이 그 값을 임의로 실을 수 있다 — 그 사실의 다른 칸과 같은 성질 | 연다 — **기본값이 없다**(이중체가 「취소 아님」으로 묵시로 접지 못한다) |
| 세는 질의(읽기 전용 통로) | 그 종류의 행 수 하나 — 계정 · 공고 식별자를 내지 않는다 | 연다 |
