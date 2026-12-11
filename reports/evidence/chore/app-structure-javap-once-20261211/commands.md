# commands — chore/app-structure-javap-once-20261211

산출물은 19 줄이다. **크기 게이트(evidence ≤ 산출물)는 이 slice 에서 성립하지 않는다** — 명령·실측·되돌림을
한 줄씩만 적어도 산출물보다 길다. 줄일 수 있는 것은 전부 줄였고(출력 전문 없음 · 라운드 이력 없음), 그 사실을
여기 한 줄로 선언한다.

## 2026-12-11T00:26:22Z — 고친 뒤 두 클래스 (D-4 · 증인 ⓒ)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :app:test --rerun --tests 'bidvector.app.http.AccountCarrierStructureTest' --tests 'bidvector.app.http.AccountBindingStructureTest'`
- exit: 0
- 핵심 결과: 두 클래스 14 · 14 tests, 0 failed — 소요는 `app/build/test-results/test/TEST-*.xml` 의 `time` 으로 읽는다(먼저 도는 클래스가 전수 읽기 한 번을 치르고 뒤는 그 값을 본다).

### D-4 — 고치기 전·후 (초, 같은 장비)

| 클래스 | 고치기 전 | 고친 뒤 |
|---|---|---|
| `AccountCarrierStructureTest` | 1266 | 0.806 |
| `AccountBindingStructureTest` | 379 | 146.255 |
| 합 | 1645 | 147.061 |

- 고치기 전 두 수의 출처: PR #248 병합 라운드 전건(`:app:test` 2570 초)의 test 결과 — `scope.md` 「왜」가 든
  실측이다. 이 slice 가 다시 재지 않았다(같은 장비 · 같은 명령이고, 27 분을 아껴 빌드 자리를 다른 레인에 둔다).
- 고친 뒤 두 수의 출처: 위 2026-12-11T00:26:22Z 실행의 `TEST-*.xml` `time` 속성.
- 두 실행의 꼴이 다르다(전건 vs 두 클래스만). 그 차이는 **고친 뒤 쪽에 불리하게** 작용한다 — 전건에서는 앞선
  test 들이 JVM 을 덥혀 놓는다. 그러므로 「13 번 → 1 번」의 결론에는 보수적인 비교다.
- 기대(한 번의 읽기 ≈ 126 초 남짓)와 맞는다. 배분은 먼저 도는 클래스 쪽으로 쏠렸다.

## 2026-12-11T00:36:20Z — 증인 ⓐ 변이: 관측 집합의 원소 하나를 바꿔치움

- cmd: 위와 같은 명령 (변이는 커밋 `d31a7305c` 뒤에 올리고 바로 되돌렸다)
- exit: 1
- 핵심 결과: 두 클래스에서 각각 **그 원소가 속한 등식 하나만** FAILED(14 중 1 · 14 중 1) — 문면이 실제로 읽힌다.
- 변이 꼴: `ACCOUNT_READERS` 의 원소 하나와 `OBSERVED_JACKSON_MEMBERS` 의 원소 하나를 **치환**(더하기가 아니다 — `git diff --numstat` 이 파일마다 `1 1`). 되돌린 뒤 in_scope `git status --porcelain` 빈 출력.

## 2026-12-11T00:21Z — 비밀값 스캔 (참조형)

- cmd: `command grep -rniE -f config/quality/leak-patterns.txt <in_scope 두 .kt>`
- exit: 1 (매치 없음 = 통과)
- 핵심 결과: 통과. 같은 패턴 파일로 심은 표본 하나를 스캔하면 exit 0 으로 잡힌다(술어가 공허하지 않다는 대조).

## 2026-12-11T00:41Z — rollback 실측 (임시 clone, 착수 base 기준)

- cmd: `rollback.md` 의 ① 복원 + ② 삭제 — `mktemp -d` 한 clone 에서 `git -C` 로만 실행
- exit: 0 (둘 다)
- 핵심 결과: 복원 트리의 `git write-tree` 가 착수 base 의 트리와 **같은 해시**다. **이 실측은 아래 병합으로 대체됐다.**

## 2026-12-11T01:05Z — main 따라잡기 (빌드 없음)

- cmd: `git -C <worktree> fetch origin` → `git merge --no-ff 38e76272ce481686cf45700b8daf9ca06fe5f746` (고정 SHA · stash 쓰지 않음)
- exit: 0
- 핵심 결과: 충돌 없이 병합, 부모 둘 확인, `merge-base --is-ancestor <새 원천> HEAD` exit 0. main 이 바꾼 경로와 이 slice 가 바꾼 경로의 `comm -12` 가 빈 출력(겹침 0)이고, 병합이 이 slice 의 두 파일을 건드리지 않았다.

## 2026-12-11T01:08Z — rollback 재실측 (새 원천 기준)

- cmd: 위와 같은 절차를 **새 원천**으로 — 새 `mktemp -d` clone, 실측 자리는 병합 커밋
- exit: 0 (둘 다)
- 핵심 결과: 복원 트리의 `git write-tree` 가 **새 원천의 트리와 같은 해시**다. 원천 이동의 단언 셋(조상 · 첫 산출물 커밋 미포함 · 복원 대상 blob 동일)과 ①~⑥ 은 `rollback.md`.

## 2026-12-11T10:12Z — main 따라잡기 둘째 라운드 (CVE 처방 #261)

- cmd: `git -C <worktree> fetch origin` → `git merge --no-ff 96a9f6dd3998b102a8a478af46b0b4d79f0da980` (고정 SHA · stash 쓰지 않음)
- exit: 0
- 핵심 결과: 충돌 없이 병합, 부모 둘 확인. main 이 들고 온 경로와 이 slice 가 바꾼 경로의 `comm -12` 가 빈 출력(겹침 0)이고, 병합이 이 slice 의 두 `.kt` 를 건드리지 않았다(독립 검증이 본 SHA 이후로도 그 둘은 무변동).

## 2026-12-11T10:14Z — rollback 재실측 (원천을 #261 머지 커밋으로)

- cmd: `rollback.md` 의 ① 복원 + ② 삭제를 **새 원천**으로 — 새 `mktemp -d` clone, 실측 자리는 이번 병합 커밋
- exit: 0 (둘 다)
- 핵심 결과: 복원 트리의 `git write-tree` 가 **새 원천의 트리와 같은 해시**다. 단언 셋(조상 · 첫 산출물 커밋 미포함 · 복원 대상 blob 이 **직전 원천**과 동일) · 복원 목록 등식(`comm -23` 빈 출력) · 「내 표지 0 · 남의 표지 보존」 계수는 `rollback.md`.

## 2026-12-11T04:58:11Z — M-1 하한 단언의 발화 실측 (cr r1 MEDIUM)

- cmd: 버릴 clone(`mktemp -d` + `git -C`, 판정 SHA 에서)에서 `MINIMUM_APP_CLASSES` 를 읽은 수보다 크게 **바꿔치운** 1 줄 변이(`git diff --numstat` 이 `1 1`) 뒤 두 클래스 표적 실행 — 래퍼로
- exit: 1 (`BUILD FAILED in 35m 47s`)
- 핵심 결과: `28 tests completed, 13 failed` — 실패 **13 전부**가 하한 단언의 같은 문면(`IllegalStateException: app main class 를 381 개만 읽었다 — 전수가 아니다`)이고 다른 사유는 없다. 붉어진 쪽은 **Carrier 10 · Binding 3** 이고 남은 15(Carrier 의 양성 대조 넷 · Binding 의 11)는 census 를 읽지 않아 초록이다.
- 그 13 이 바로 **앞 판에서 전수 읽기를 되풀이하던 13** 이다(계약 「왜」의 「열세 번」). 하한이 없으면 캐시가 비어도 빈 집합을 단언하는 test 둘이 공허하게 초록이 되는 자리다.
- 되돌린 뒤 clone porcelain 빈 출력, clone 삭제. 판정 worktree 는 이 변이를 한 번도 들지 않았다.

## acceptance

`scope.md` 의 `./tools/one-command-check.sh`(CI job `check`)는 **마지막 커밋의 HEAD 에서** 돈다. 이 표는 그
직전까지만 담는다 — **마지막 HEAD 의 결과 정본은 verifier 와 PR 조치 코멘트**다(evidence 에 적으려는 시도가
커밋을 또 낳고 그 커밋이 다시 같은 줄을 요구한다).

## 알려진 제한

- **읽는 꼴은 그대로다(D-3).** class 파일마다 도구를 한 번씩 부르는 비용(한 번의 전수 읽기)은 남는다. 한 호출에
  여러 파일을 넘기거나 나란히 부르면 더 줄지만 출력을 다시 가르는 자리가 새 결함의 자리가 된다.
- **되풀이가 다 걷힌 것은 아니다 — `appClasses()` 는 그대로다**(cr r1 L-3). `AccountBindingStructureTest` 의
  `appClasses()` 는 같은 디렉터리를 다시 훑어 전수를 이름으로 적재하는 **또 하나의 census** 이고, 여섯 test
  메서드가 각자 부른다(캐시 없음). 이 slice 가 걷는 것은 **javap 문면의 되풀이 하나**다 — 그쪽은 class 파일마다
  프로세스를 띄워 비용 차수가 다르고, 같이 고치면 diff 가 「캐시의 선언과 그것을 읽는 줄뿐」이라는 D-2 의 자기
  점검을 잃는다. 고치지 않고 사실로 남긴다.
- **`ConstantTimeComparisonStructureTest` 는 이 slice 밖이다**(열린 PR 둘이 만진다). 그 클래스는 **다른 census**
  (한 패키지 · 다른 도구 인자)를 자기 test 메서드 안에서 한 번 읽으므로 이 되풀이에 해당하지 않는다.
- **하한이 깨진 상태에서는 절감이 사라진다**(위 M-1 실행이 드러냈다 — 35 분 47 초). `by lazy` 는 **실패를 기억하지
  않아** 초기화가 던지면 다음 접근이 전수를 다시 읽는다. 그래서 붉을 때의 비용은 고치기 전과 같은 되풀이다.
  초록일 때의 절감에는 영향이 없다(값이 나오면 그때부터 한 벌이다). 실패를 기억시키는 것은 이 slice 가 지키는
  「diff 는 캐시의 선언과 그것을 읽는 줄뿐」(D-2)을 넘으므로 고치지 않고 사실로 남긴다.
- 고친 뒤 소요는 **그 test 가 먼저 도는 클래스**에 실린다. 전건에서는 어느 클래스가 먼저인지에 따라 두 수의
  배분이 달라지고 **합만 안정적**이다.
