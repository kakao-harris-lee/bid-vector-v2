# M19 / 19E — 걸음 19E-1 · 요건 수집의 후보를 판정이 읽는 공고로 좁힌다(구현)

지위: 초안 — 확인은 PR 에서. 운영자가 2026-12-25 에 정한 것은 「코드와 시험을 구현 레인에 맡겨 PR 로 올리고 검증 · 리뷰를
거쳐 머지까지 한다 — 운영 반입과 반입 앞뒤의 운영 DB 읽기는 포함하지 않는다」까지다(제한 둘 — 설계 검토의 경계 ㉰ · ㉱ — 을
알리고 받은 답이다). 반입 · 반입 앞뒤의 단면 읽기 · 하루 몫은 정해지지 않았다(이 계약을 쓴 때의 말이다 — 반입의 날과
단면 읽기는 2026-12-26 에 정해졌고 `milestone-19.md` 의 그 절 머리말에 있다). 무엇을 왜 짓는지의 정본은 `milestone-19.md` 의
「종결 뒤의 slice — 19E 의 계약 초안」(결정 E-1 ~ E-11 · 설계 검토 · 완료 조건 · 알려진 제한)이고, 이 파일은 그 걸음의 slice
경계다. 그 절과 이 파일이 어긋나면 그 절이 이긴다.

```yaml
milestone: M19
slice: 19e1 (걸음 19E-1)
base_sha: 40a7a7c036fadb3f2b4e023ce619c2bf8944bad2
head_sha: <리뷰 요청 시점에 PR 이 든다>
in_scope:
  - adapters/src/main/kotlin/bidvector/adapters/evaluation/     # 조각을 잇는 한 함수(E-10) · 창 읽기(E-1 · E-3 · E-5)
  - adapters/src/main/kotlin/bidvector/adapters/persistence/CandidateSql.kt   # 창 질의가 거르기 조각을 받는 자리(필요할 때만)
  - adapters/src/test/kotlin/bidvector/adapters/evaluation/     # E-7 ⓐ · ⓒ · ⓓ · ⓖ 의 실 DB test
  - workflow/src/main/kotlin/bidvector/workflow/collection/     # 후보 이음매(E-9 가 넓히기로 정할 때만)
  - workflow/src/test/kotlin/bidvector/workflow/collection/
  - app/src/main/kotlin/bidvector/app/collection/               # 러너 — 꼴 줄(E-9) · 읽기 실패의 처리(E-5 · E-8)
  - app/src/main/kotlin/bidvector/app/wiring/RequirementCollectionWiring.kt
  - app/src/test/kotlin/bidvector/app/collection/               # E-7 ⓑ(넓힌 증인) · ⓔ · ⓕ
  - app/src/test/kotlin/bidvector/app/architecture/             # E-7 ⓗ 의 게이트 — 자리는 구현이 정한다(build-logic 이면 계약 갱신)
  - config/quality/gate-tests.properties                        # 새 test 클래스 등재
  - config/quality/architecture-policy.properties               # 새 배선 클래스가 생길 때만
  - docs/runbook/m7-7f-production.md                            # §19 머리말(완료 조건 6)
  - docs/discovery/capability-map.md                            # OPEN-17I-CANDIDATE-NARROWING 행(완료 조건 6)
  - milestone-19.md                                             # 19E 계약 절 — 착수 결정의 등재(팀장) · 구현이 정한 것의 기록
  - reports/evidence/m19/19e1/
out_of_scope:
  - unit · timer · 운영 스크립트(`tools/prod-*.sh`) — 건드려야 하면 멈추고 먼저 올린다(재설치가 운영자 걸음이다)
  - 요건 수집의 시작 줄과 마침 줄의 문면(E-4 · E-9) · 쪽 걷기 · 끝 술어 · 호출 예산 · 실패 갈래
  - `CandidatePrefilter` 의 갈래를 늘리는 것(E-2) · 요건 수집용 거르기 식을 따로 적는 것
  - 마이그레이션 · 새 표 · 새 설정 키 · 좁히기를 끄는 스위치(설계 검토 (3))
  - 단건 평가 경로(E-11 · 경계 ㉱) · `LicenseEnforcement` · 하루 몫과 시각 · 실패 헤더의 회복 · 이미 적힌 요건 행
  - 운영 DB 읽기 · 쓰기 · 조달청 호출 — 0. 운영 호스트의 unit · 컨테이너도 건드리지 않는다
acceptance_commands:
  - ./gradlew --no-daemon check          # CI 의 Kotlin `check` job 명령 그대로 — 마지막 산출물 커밋에서 한 번은 로컬 전건
  - CI 의 `container` job                # runbook 을 고친 커밋이 닿는지는 돌려서 판정한다(줄 집합 등식)
  - python3 tools/duplication-ratchet.py # 중복 래칫 — `cpdCheckObserved --rerun` 뒤에 잰다
rollback: 정본은 이 디렉터리의 `rollback.md` 다 — 머지 전에는 in_scope 경로 한정 복원(목록은 기계 산출 · 공유 파일은 고정된 main 커밋에서 복원 · 버릴 clone 에서 ①~⑥ 실측 · `실측 HEAD` 한 줄). 머지 뒤에는 그 PR 의 머지 커밋 revert. 운영은 release 를 되돌린다 — 적힌 요건 행은 남고, 기록 전용이라 출력은 같다
```

## 이 걸음이 잠그는 것

완료 조건 2 · 3 이다 — `milestone-19.md` 의 E-7 ⓐ ~ ⓗ 여덟을 test 로 세운다. 그 절의 문면을 여기 옮겨 적지 않는다.
이 걸음이 스스로 정하는 것은 그 절이 「19E-1 이 정한다」로 남긴 둘이다.

- **꼴 줄의 수가 러너에 닿는 길**(E-9) — 후보 이음매를 넓히는가 · 둘째 자리를 두는가. 정한 표면을 설계 검토의 (2b) 표에
  올린다(`milestone-19.md` 의 그 표를 갱신한다 — 싣는 것은 수 넷뿐이다).
- **E-7 ⓗ 의 게이트가 사는 자리와 닫힌 목록** — 컴파일된 생산 class 에서 다시 세어 세운다(패키지 뿌리 전수가
  모집단이고 `workflow` · `adapters` · `app` 는 공허 방지의 바닥이다). 술어는 선언 이름이 아니라 **두 층**에
  건다 — 호출 관계와 상수 풀의 표 이름 문면. 심은 자리에서 **축마다** 붉는 양성 대조를 함께 둔다.

구현이 내놓는 새 public 표면은 전수해 (2b) 표에 더한다 — 「경계로 처리」 행(요청에 실리는 것이 공고번호와 차수뿐인가)은
요청을 짓는 자리에서 실측해 `commands.md` 에 한 줄로 남긴다.

## 증인을 세우는 차례

E-7 ⓑ 의 넓힌 증인은 **거르기를 쪽 안으로 옮긴 변이에서 붉은 것을 먼저 확인한 뒤** 등재한다(RED 가 선행하지 않은 등재는
증인이 아니다). 변이는 버릴 clone 에서 넣고, 넣은 직후 `git diff --numstat` 으로 줄이 실제로 바뀌었는지 본다. 변이마다
「바꿔치운 것」과 「붉어진 test」를 두 열로 `commands.md` 에 적는다.

## 하네스 레인 변경

없음(`git log --oneline 40a7a7c03..HEAD -- CLAUDE.md .claude/` 0 줄 — 리뷰 요청 때 다시 센다).
