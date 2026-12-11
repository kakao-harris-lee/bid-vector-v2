# chore — 구조 test 가 바이트코드 문면을 한 번만 읽는다

```yaml
milestone: chore
slice: app-structure-javap-once-20261211
base_sha: a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b   # main, PR #248 머지 커밋
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 라운드마다 움직인다>
in_scope:
  - app/src/test/kotlin/bidvector/app/http/AccountCarrierStructureTest.kt    # 문면을 읽는 자리와 그 캐시
  - app/src/test/kotlin/bidvector/app/http/AccountBindingStructureTest.kt    # 같은 캐시를 읽는 쪽
  - reports/evidence/chore/app-structure-javap-once-20261211/
out_of_scope:
  - 두 test 의 술어와 관측 집합(등식의 오른쪽) — 한 글자도 바꾸지 않는다
  - app/src/test/kotlin/bidvector/app/http/ConstantTimeComparisonStructureTest.kt — 열린 PR 둘(#258 · #259)이 만진다
  - app/src/main · 다른 모듈 · Gradle 설정(test task 의 포크 · 병렬 설정 포함) · CI 워크플로
  - 문면을 읽는 도구와 그 인자(javap 의 플래그 · class 파일마다 한 번 부르는 꼴) — 아래 D-3
acceptance_commands:   # CI job `check` 의 명령 그대로
  - ./tools/one-command-check.sh            # 빌드 래퍼로 — evidence 가 서면 누출 게이트가 읽는다
rollback: git restore --source=a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b --staged --worktree -- app/src/test/kotlin/bidvector/app/http/AccountCarrierStructureTest.kt app/src/test/kotlin/bidvector/app/http/AccountBindingStructureTest.kt   # + evidence 디렉터리 삭제(원천에 없다)
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 왜

Kotlin `check` 한 바퀴가 44 분이고 그 가운데 43 분이 `:app:test` 하나다(실측: #248 의 병합 라운드 전건 — 43 분
56 초). `:app:test` 의 2,570 초 가운데 **1,645 초가 이 두 test 클래스**다: `AccountCarrierStructureTest` 1,266 초
(test 열이 각각 126 초 안팎) · `AccountBindingStructureTest` 379 초(셋이 각각 126 초).

까닭은 하나다. 두 클래스는 `app` 의 컴파일된 class 전수(오늘 381 개)의 바이트코드 문면을 읽어 집합 등식을 재는데,
그 문면을 **test 클래스의 인스턴스 프로퍼티**에 게으르게 담는다. JUnit 은 test 메서드마다 인스턴스를 새로 만들므로
그 캐시는 메서드마다 버려지고, 전수 읽기(126 초)가 열세 번 되풀이된다.

운영자가 지금 고치기로 정했다(2026-12-11) — 열린 서버 쪽 PR 셋의 CI 와 로컬 전건이 회마다 이 시간을 낸다.

## 결정

- **D-1 문면은 test 프로세스에서 한 번만 읽는다.** 캐시를 인스턴스에서 떼어 그 test JVM 의 수명에 둔다 — 두
  클래스가 **같은 한 벌**을 읽는다(둘은 이미 같은 읽기 함수를 부른다). 처음 읽는 쪽이 값을 내고 그 뒤는 그 값을
  본다. 캐시는 읽기 전용 값이다(어느 test 도 그것을 고치지 않는다 — 그 사실을 타입으로 확인한다).
- **D-2 재는 것은 그대로다.** 술어 · 관측 집합 · 양성 대조 · test 의 이름과 수가 바뀌지 않는다. 바뀌는 것은
  「언제 읽는가」뿐이고 「무엇을 읽는가」(같은 class 파일 · 같은 도구 · 같은 인자 · 같은 묶는 꼴)는 같다 — 그래서
  캐시에 담기는 값은 구성상 앞 판과 같은 값이다. 증인 둘: ⓐ 관측 집합의 원소 하나를 바꿔치운 변이가 두 클래스
  에서 여전히 그 등식으로 붉다(문면이 실제로 읽힌다 — 빈 캐시로 등식이 공허해지지 않는다) ⓑ 캐시가 비었을 때
  (class 디렉터리를 못 찾거나 0 개를 읽었을 때) 조용히 지나가지 않는다 — 지금 그 자리가 던지는지 먼저 재고,
  던지지 않으면 읽은 class 수의 하한을 단언한다.
- **D-3 읽는 꼴은 건드리지 않는다.** class 파일마다 도구를 한 번씩 부르는 126 초는 남는다(한 번의 호출에 여러
  파일을 넘기거나 나란히 부르면 더 줄지만, 출력을 다시 가르는 자리가 새 결함의 자리가 된다). 알려진 제한에
  적고 이 slice 는 되풀이만 걷는다.
- **D-4 시간을 잰다.** 고치기 전·후의 두 클래스 소요를 같은 장비의 test 결과에서 읽어 적는다(수는 명령 출력에서
  옮긴다). 기대는 1,645 초 → 한 번의 읽기(약 126 초) 남짓이다 — 그만큼 줄지 않으면 캐시가 나뉘지 않은 것이므로
  멈추고 보고한다.

## 설계 검토 (세션 모델)

**경계.** 이 변경이 지켜야 하는 것은 하나다 — 두 구조 test 가 **느슨해지지 않는다**. 막는 것: 캐시를 옮기다
등식이 빈 집합끼리 맞아떨어지거나, 한 클래스가 다른 클래스의 낡은 값을 보는 일. 막지 않는 것: test 실행 도중
class 파일이 바뀌는 경우(그 task 의 입력은 실행 전에 굳는다).

| 실패 모양 | 막는 자리 |
|---|---|
| 캐시가 비어 등식이 공허해진다 | D-2 ⓑ — 읽은 수의 하한 또는 이미 있는 던짐 |
| 캐시가 여전히 인스턴스마다 만들어진다 | D-4 — 소요가 줄지 않으면 붉은 신호다 |
| 두 클래스가 서로 다른 인자로 읽은 값을 섞는다 | 읽기 함수는 하나이고 인자가 없다 — 그대로 둔다 |
| 나란히 도는 test 가 캐시를 동시에 채운다 | 게으른 초기화의 기본 동기화에 맡긴다(그 task 는 포크 하나 · 직렬이다) |
| 변경이 술어를 건드린다 | diff 가 캐시의 선언과 그것을 읽는 줄뿐인지 리뷰가 본다 |

**값 획득 축.** 새 표면은 test 소스 집합 안의 캐시 하나다(출하에 실리지 않는다).

## 하네스 레인 변경

없음.

## 계약 갱신 ① — main 따라잡기 (2026-12-11)

- main 병합(`38e76272c` — #253 포함) · 복원 원천을 그 SHA 로 옮김. 이 slice 의 두 파일과 겹침 0
- main 병합(`96a9f6dd3` — CVE 처방 #261 포함) · 복원 원천을 그 SHA 로 옮김. 이 slice 의 두 파일과 겹침 0
