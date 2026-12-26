# commands — chore/census-residue-registered-20261226

시각은 그 실행이 남긴 로그 파일 · 커밋의 것이다. **두 절은 시각을 적지 않는다** — 그 로그를 뒤 실행이
덮어써서 잴 수 없다(차례만 아래 절들보다 앞이라고 적는다). 손으로 지어낸 시각을 두지 않는다.

## RED 먼저(판정 worktree · 시각 측정 불가)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:test --rerun --tests 'bidvector.adapters.evaluation.RecollectionResidueOriginCensusTest'`
- exit: 1
- 핵심 결과: 9 중 **5 붉음** — 날짜 축 둘의 표가 빈 map 이고, 빈 모집단의 줄 집합에 축마다의 두 줄이
  없고, 출력 꼴 전수가 새 꼴 다섯을 못 찾았다. **있던 ⓐ ~ ⓖ 의 세 test 와 상태 집합 test 는 초록**
  이었다(씨앗이 그 일곱 축을 건드리지 않았다는 첫 증인).

## lint · 중복 래칫의 **앞 판**(판정 worktree · 시각 측정 불가)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:ktlintCheck :adapters:detekt cpdCheckObserved --rerun`
- exit: 1
- 핵심 결과: `:adapters:detekt` 가 **6 건** — 날짜 씨앗 여섯이 `const val` 일 수 있다
  (`MayBeConstant`). 그 여섯을 `const` 로 바꿨다.

- cmd: `python3 -I tools/duplication-ratchet.py`
- exit: 1
- 핵심 결과: Kotlin test CPD **adapters 149 / 허용 148** — 새로 둔 `dateAxisOf` 가 있던 `axisOf` 와
  **본문이 같은 쌍둥이 함수**였다(CPD 리포트가 그 두 자리를 짝으로 냈다). 새 함수를 지우고 있던
  `axisOf` 를 그대로 불렀다 — 접두사 규칙이 날짜 축에도 그대로 맞는다. 한도는 올리지 않았다.

## 2026-12-25T23:35Z — 표적 실행과 lint · 래칫(판정 worktree)

- cmd: 위 표적 실행과 같은 명령
- exit: 0
- 핵심 결과: tests=9 skipped=0 failures=0 errors=0

- cmd: 위 lint 묶음과 같은 명령
- exit: 0
- 핵심 결과: BUILD SUCCESSFUL

- cmd: `python3 -I tools/duplication-ratchet.py`
- exit: 0
- 핵심 결과: Kotlin test CPD **adapters 148 / 허용 148** — 올린 축 0(셸 5/5 · web 0/0 · python 1/1)

## 2026-12-25T23:36Z ~ 23:42Z — 게이트(먼저 `--dry-run`, 그다음 같은 묶음 실행)

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:gateRegistrationGate leakPatternGate unusedImportGate --dry-run` · 같은 묶음에서 `--dry-run` 을 뺀 것
- exit: 0 · 0
- 핵심 결과: dry-run 은 모듈 한정이라 `:<모듈>:test SKIPPED` 가 **하나**(`:adapters:test`)뿐임을 보였고
  (`unusedImportGate` 는 열 모듈로 퍼지지만 test 를 끌고 오지 않는다), 실행은 adapters 전건 test
  **1,812**(파일 266 · 실패 0 · 건너뜀 4) · 등재 리포트 `population=267` `excluded=2` 위반 0 ·
  `leakPatternGate` · `unusedImportGate` 초록

## 2026-12-25T23:42Z — D-5 의 증인 둘(산출물 커밋 `8f315acd1`)

- cmd: `git diff --numstat` · `git diff -U0 -- <질의> | command grep -c '^-[^-]'`
- exit: 0 · 1(일치 0)
- 핵심 결과: 질의는 **108 추가 · 10 삭제**이고 **삭제된 줄 가운데 주석이 아닌 줄은 0**이다. 그 삭제는
  머리말의 **다섯 자리**에서만 났고(`git diff -U0` 의 hunk 여섯) 본문(CTE · 출력 절)에는 한 줄도
  없다 — 여는 두 줄 · 「재는 것은 …」 · 「쓰기 0. 조달청 호출 0.」 · 「`created_at` 은 게시일이
  아니라 …」 · 「달은 서울 시각으로 가른다」. 둘째 증인은 위 RED 절의 「있던 세 test 초록」이다.

## 2026-12-25T23:44Z — 통제군(버릴 clone · `--rerun`)

- cmd: 위 표적 실행과 같은 명령
- exit: 0
- 핵심 결과: tests=9 failures=0 — `> Task :adapters:test` 가 FROM-CACHE 가 아니라 **실행**됐다

## 2026-12-25T23:45Z ~ 23:49Z — 변이 아홉(버릴 clone, 바꿔치우기)

전부 같은 head 에서 쟀다. 변이마다 적용을 `git diff --numstat` 으로 확인했고(바뀐 줄 수를 괄호에
적는다), 판정은 위 통제군과 **같은 명령의 종료 코드**이며 붉은 자리는 그 실행의 결과 XML 에서 읽었다.
판정 worktree 에는 변이를 넣지 않았다. 붉어진 자리는 짧은 이름으로 적는다 — 취소공고 날짜 축 ·
옛 행 날짜 축 · 창의 두 끝 · 빈 모집단 · 출력 세 칸.

| 바꿔치운 것 (바뀐 줄) | exit | 붉어진 test |
| --- | --- | --- |
| 축 둘의 **원문 키를 맞바꿈** (2) | 1 | 취소공고 날짜 축 · 옛 행 날짜 축 |
| 창의 첫날 리터럴을 **하루 뒤로** (1) | 1 | 취소공고 날짜 축 · 창의 두 끝 |
| 승자 원문을 **등재분 투영**에서 읽음 (1) | 1 | 취소공고 날짜 축 · 옛 행 날짜 축 · 출력 세 칸 |
| 19 자 **꼴 거르기 제거**(달력 판정만 남김) (1) | 1 | 취소공고 날짜 축 |
| 공백 판정의 `btrim` 제거 (1) | 1 | 취소공고 날짜 축 |
| 0 줄을 내는 두 자리의 `LEFT JOIN` → `JOIN` (2) | 1 | 빈 모집단(여덟 줄이 **사라진다**) |
| 창의 끝날을 **창 안으로 접음**(부등호) (1) | 1 | 취소공고 날짜 축 |
| 승자 대신 **그 차수의 원문 전부**를 읽음 (4) | 1 | 취소공고 날짜 축 · 옛 행 날짜 축 |
| **음성 대조** — 객체 관문(`jsonb_typeof`) 제거 (1) | **0** | 없음 |

마지막 줄은 초록인 변이이고 그대로 남긴다. `jsonb` 의 키 접근 연산자는 객체가 아닌 값에 **NULL 을
내므로**(오류가 아니다) 이 씨앗들로는 그 관문을 떼도 거동이 같다 — 그 줄은 D-2 의 「객체가 아니면 값
없음」 갈래를 문면으로 세우고 같은 파일의 취소 판정 CTE 와 꼴이 같으며 `json` 타입이었다면 오류가 날
자리를 막는다. **거동으로는 잠기지 않는다.** 셋째 줄의 변이는 「투영에서 읽기」를 **두 축 모두에서**
재현한다 — 심은 날짜 값은 어느 축도 투영에 없다(투영은 계약 등재 키만 담고 씨앗은 날짜를 원문 글자
에만 싣는다).

## 2026-12-25T23:50Z ~ 23:56Z — rollback 실측 **1 라운드**(버릴 clone · 그때의 실측 HEAD 에서)

- 핵심 결과: ①~⑥ 을 전부 실제로 돌렸다(④ 컴파일 exit 0 · ⑤ adapters 전건 **1,809** · ⑥ 게이트 exit 0).
  **아래 병합이 그 자리를 옮겼으므로 정본은 재실측**이고, 이 수들은 옮기지 않고 다시 쟀다

## 2026-12-26T00:06Z — main 병합(브랜치 보호가 strict 라 필요하다)

- cmd: `git fetch origin main` · `git diff --name-only <착수 base>..58cf36f3c…` ·
  `git merge --no-edit 58cf36f3cd986561fb3f71fd01b5c4cfbbbbfe1a`(움직이는 ref 가 아닌 고정 SHA ·
  `stash` 를 쓰지 않았다)
- exit: 0 · 0 · 0
- 핵심 결과: main 쪽 차이는 **파일 하나**(이 저장소의 마일스톤 문서 · 산출물과 겹치지 않는다)이고 그
  파일만 64 추가 · 13 삭제로 충돌 없이 들어왔다 · 병합 커밋의 **부모 둘** 확인 ·
  `git merge-base --is-ancestor 58cf36f3c… HEAD` exit 0

- cmd: `git diff --name-only <첫 산출물 커밋>..<병합 커밋> -- tools adapters`
- exit: 0
- 핵심 결과: **빈 출력** — 병합이 산출물을 한 글자도 움직이지 않았다. 그래서 이 라운드는 Gradle 을
  다시 돌리지 않았고 ④⑤⑥ 은 트리 동일성으로 갈음했다

## 2026-12-26T00:10Z — rollback 재실측(버릴 clone · **병합 커밋**에서)

- cmd: 위 1 라운드와 같은 복원 명령(원천만 병합된 main 커밋으로 옮김)과 ①~③ · ②b · `git write-tree` ·
  `git log --oneline <옮긴 원천>..HEAD -- CLAUDE.md .claude/` ·
  `gh run list --branch main --limit 3 --json headSha,status,conclusion,name`
- exit: 0
- 핵심 결과: 단언 **셋**(옮긴 원천의 blob 등식 포함) 전부 통과 · 되돌린 트리 해시 = 원천의 트리 해시 ·
  하네스 레인은 병합 뒤 값으로 다시 세도 **0**(빈 출력) · 갈음의 증인인 그 SHA 의 `ci` 는 **진행 중**,
  `vuln-scan` 은 **success**(09:10 KST 관측 — 끝난 결과는 머지 전에 팀장이 확인한다). 축별 수는
  `rollback.md` 의 실측 표가 정본이다

## 2026-12-25T23:58Z — 비밀값 어휘 · clean tree(판정 worktree)

- cmd: `command grep -cniE -f <(command grep -vE '^\s*(#|$)' config/quality/leak-patterns.txt) <질의 · test 둘>`
- exit: 1(일치 0)
- 핵심 결과: 세 파일 모두 0

- cmd: `git status --porcelain -- <in_scope 개별 인자>`
- exit: 0
- 핵심 결과: 빈 출력. **양성 대조 1회** — 질의 끝의 `COMMIT;` 한 줄을 사본을 떠 두고 잘라낸 상태에서
  같은 명령이 그 경로 한 줄(` M`)을 냈고, 사본을 되돌린 뒤(`cmp` 로 바이트 동일 확인) 다시 빈 출력
  이다. `git checkout --` 은 쓰지 않았다

## 2026-12-26 — 수정 라운드 1(하네스 가르기 · D-8 · 전용 장면)

앞 절들의 명령을 그대로 다시 돌렸다. 시각은 **리포트 · 로그 · 커밋의 것**만 적는다 — 게이트 묶음과
래칫의 마지막 실행은 그 리포트의 mtime 이 `01:13Z`(앞 실행은 같은 파일을 덮어써 잴 수 없다), 산출물
커밋이 `01:14Z`, 변이가 `01:16Z ~ 01:20Z`, rollback 재실측이 `01:21Z` 다.

- cmd: 표적 실행(앞 절과 같은 명령)
- exit: 0
- 핵심 결과: tests=**11** failures=0 — 새 `@Test` **둘**이 **첫 실행에 초록**이었다(기대 표가 씨앗
  리터럴에서 나왔다). 거동의 증인은 아래 변이다

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :adapters:sizeGate :adapters:gateRegistrationGate leakPatternGate unusedImportGate :adapters:ktlintCheck :adapters:detekt --dry-run`
- exit: 0
- 핵심 결과: `:<모듈>:test SKIPPED` 는 여전히 **하나**(`:adapters:test`)뿐이다

- cmd: 같은 묶음에서 `--dry-run` 을 뺀 것 — **첫 판**
- exit: 1
- 핵심 결과: `:adapters:sizeGate` 가 **함수 50 줄 한도 초과 1건**(새 test 함수 61 줄) — 파일 한도는 그
  판에서 이미 통과했다(가르기가 들었다). 전용 장면의 등식을 **모집단마다** 나누고(두 `@Test`), 네 번
  되풀이되던 기대 표를 한 자리로 모아 고쳤다

- cmd: 같은 묶음 — **둘째 판**(`01:13Z`)
- exit: 0
- 핵심 결과: 파일 **489 · 220 · 275 줄**(한도 500) · adapters 전건 test **1,814**(파일 266 · 실패 0 ·
  건너뜀 4) · 등재 리포트 `population=267` `excluded=2`(**새 test 클래스 0** — 등재가 늘지 않았다) ·
  `leakPatternGate` · `unusedImportGate` · ktlint · detekt 초록

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon cpdCheckObserved --rerun` · `python3 -I tools/duplication-ratchet.py`
- exit: 0 · 1 → 0
- 핵심 결과: 첫 판이 **adapters 149 / 허용 148** 이었다 — 전용 장면의 기대 표 둘이 **10 줄 58 토큰**으로
  짝이었다(CPD 리포트에서 읽었다). 그 표를 꼴 한 자리로 모으고 수만 부르는 쪽이 적게 하자 **148 / 148**
  로 돌아왔다. 한도는 올리지 않았고 다른 축도 그대로다

- cmd: `git diff --numstat` · `git diff -U0 -- <질의> | command grep -c '^-[^-]'`(이 라운드 · 착수 base 둘)
- exit: 0 · 1(일치 0)
- 핵심 결과: **D-5 의 첫 증인** — 질의는 이 라운드에 46 추가 · 10 삭제, 착수 base 대비 144 추가 · 10
  삭제이고 **두 쪽 모두 삭제된 줄 가운데 주석이 아닌 줄은 0** 이다(이 라운드가 지운 열 줄은 앞 라운드가
  쓴 머리말이다). **둘째 증인** — test 에서 지운 줄은 **둘**(클래스 KDoc)뿐이고 ⓐ ~ ⓖ 의 기대 줄은
  `axisOf(census, <모집단>, "…")` 로 세어 **0 줄** 움직였다

- cmd: 변이 열하나(버릴 clone · 바꿔치우기 · 아래 표)
- exit: 아래 표
- 핵심 결과: 통제군 exit 0 · tests=11 · `> Task :adapters:test` **실행**(FROM-CACHE 0). 앞 라운드에
  초록이던 N2 · N4 · N5 · N10 이 **전부 붉어졌다**

| 바꿔치운 것 | numstat | exit | 붉어진 test |
| --- | --- | --- | --- |
| 통제군(바꾸지 않음) | 0 | 0 | 없음 |
| N2 「꼴이 다름」을 ⓘ 에서만 | 1/1 | 1 | 전용 ㉡ |
| N4 「창 앞」을 ⓗ 에서만 | 1/1 | 1 | 전용 ㉠ · 전용 ㉡ |
| N5 「창의 끝날」을 ㉠ 에서만 | 1/1 | 1 | 전용 ㉡ |
| N10 꼴의 **끝 앵커 제거** | 1/1 | 1 | 전용 ㉠ |
| 수 칸에 **1 을 못박기**(창과의 자리) | 1/1 | 1 | 전용 ㉠ · 전용 ㉡ |
| `dated` 에 **`DISTINCT`** | 1/1 | 1 | 전용 ㉠ · 전용 ㉡ · 있던 ㉡ 날짜 축 |
| D-8 비교를 **언제나 참** | 1/1 | 1 | 전용 ㉠ · 전용 ㉡ |
| D-8 비교를 **언제나 거짓** | 1/1 | 1 | 전용 ㉡ |
| D-8 의 모집단 조건을 **한쪽으로** | 1/1 | 1 | 전용 ㉡ |
| **음성 대조** — 시각 자리를 `\d` 로 | 1/1 | **0** | 없음 |

- cmd: rollback 재실측(버릴 clone · 새 산출물 커밋에서)
- exit: 0
- 핵심 결과: 단언 셋 통과 · 되돌린 트리 해시 = 원천의 트리 해시 · 갈음의 증인인 그 SHA 의 main `ci` 는
  이제 **success**(2026-12-26 10:21 KST 관측). 축별 수는 `rollback.md` 가 정본이다

`01:52Z ~ 02:01Z` — 재검증과 재리뷰가 낸 지적을 한 묶음으로 닫은 걸음(계약 갱신이 받은 것). 시각은 앞과
같이 리포트 · 로그 · 커밋의 것이고, 그 산출물 커밋은 `01:59Z` 다.

- cmd: 표적 실행(앞 절과 같은 명령 · `01:52Z`)
- exit: 0
- 핵심 결과: tests=11 failures=0 — 전용 장면에 행 셋을 더하고 ㉡ 의 기대 수를 씨앗에서 다시 센 판이
  **첫 실행에 초록**이었다(행 9 · ⓗ 값 없음 3 · ⓘ 값 없음 2 · 창 뒤 3)

- cmd: 게이트 묶음 `--dry-run` · 그 묶음(`01:57Z`)
- exit: 0 · 0
- 핵심 결과: `:test SKIPPED` 는 여전히 `:adapters:test` 하나뿐 · 파일 **495 · 248 · 283 줄**(한도 500 —
  하네스를 **다시 가르지 않았다**) · adapters 전건 test **1,814**(파일 266 · 실패 0 · 건너뜀 4) · 등재
  리포트 `population=267` `excluded=2`(그대로) · ktlint · detekt · 누출 · 미사용 import 초록

- cmd: `cpdCheckObserved --rerun` 뒤 중복 래칫(`01:58Z`)
- exit: 0 · 0
- 핵심 결과: adapters **148 / 148** 그대로이고 다른 축도 전부 한도 안이다(한도 상향 0)

- cmd: 질의 diff 의 주석 아닌 변경 계수(계약 갱신 커밋 ↔ 이 라운드의 산출물 커밋)
- exit: 1(일치 0)
- 핵심 결과: 질의는 22 추가 · 8 삭제이고 **그 가운데 주석이 아닌 줄은 0** 이다 — D-5 가 선다

- cmd: 변이 넷(버릴 clone · 바꿔치우기 · `02:00Z ~ 02:01Z`)
- exit: 아래
- 핵심 결과: 통제군 exit 0 · tests=11 · `> Task :adapters:test` 실행(FROM-CACHE 0). **재검증이 초록으로
  남긴 셋이 전부 붉어졌다**

| 바꿔치운 것 | numstat | exit | 붉어진 test |
| --- | --- | --- | --- |
| 통제군(바꾸지 않음) | 0 | 0 | 없음 |
| ⓙ 의 등식을 **「ⓗ 의 키가 없는 행」**으로 | 1/1 | 1 | 전용 ㉡ |
| ⓙ 의 **차수 조건** 제거 | 1/1 | 1 | 전용 ㉠ |
| ⓙ 의 **판독 관문** 제거 | 1/2 | 1 | 전용 ㉠ · 전용 ㉡ |

- cmd: 비밀값 어휘 참조형 스캔(in_scope **전부** — 질의 · 하네스 둘 · test · evidence 셋)
- exit: 1(일치 0)
- 핵심 결과: 일곱 파일 모두 **0**

- cmd: rollback 재실측(버릴 clone · 새 산출물 커밋에서 · `02:01Z`)
- exit: 0
- 핵심 결과: 단언 셋 통과 · 되돌린 트리 해시 = 원천의 트리 해시 · 축별 수는 `rollback.md` 가 정본이다

## 알려진 제한

- 전건 Kotlin `check`(CI job)는 로컬에서 돌리지 않았다 — 위 게이트가 adapters 전건 test 까지 덮지만
  다른 아홉 모듈과 루트 게이트 전수의 증인은 CI 다.
- **운영 원문에 등록일시가 실제로 차는지는 이 slice 가 재지 않았다**(계약 D-4) — 이 저장소의
  `fixtures/` 에 그 키가 없어 심은 값은 전부 하네스가 지은 것이다. 하네스에는 있다
  (`CanonicalizeBlankValuesTest` 의 「실수집이 낸 형태 …」 test) — 실제 응답을 옮긴 것인지는 확인하지
  않았다. ⓗ 의 「값 없음」은 **뺄셈으로** 읽는다(질의 머리말의 식) — 원문이 붙지 않는 행과 ⓙ 를 빼고,
  남는 것에서 **판독되지 않는 승자**를 형제 질의로 가른 뒤에야 「응답에 없었다」가 선다.
- **꼴의 숫자 집합은 이 DB 의 로캘에서만 거동이 같다**(위 음성 대조) — `[0-9]` 를 `\d` 로 바꿔도 이
  장면에서는 결말이 같다. 까닭을 **고쳐 적는다**(앞 라운드의 문장은 틀렸다): 바뀌는 자리에는 **시각**도
  들고, 전각 숫자가 시각에만 있는 값이라면 앞 열 자는 멀쩡한 날이라 「꼴이 다름」이 아니라 날 줄로 간다.
  이 장면이 가르지 못하는 것은 씨앗의 전각 숫자가 **해**에 있어 어느 읽기로 가도 날 형변환에서 떨어지기
  때문이고, 그 위에 `\d` 자체가 **기본 로캘(libc)에서는 전각 숫자에 맞지 않는다**(ICU 정렬에서는
  맞는다) — **검증 레인이** 버릴 `postgres:16.4` 에서 잰 것이고 이 레인은 재지 않았다. 질의가 `[0-9]`
  를 쓰는 것은 그래서 옳다.
- **D-8 은 「우연히 투영과 같은 원문 글자」도 함께 센다** — 그런 글자에는 미등재 키가 없으므로 읽는
  결론은 달라지지 않는다(머리말의 근사 목록).
- ⓘ 의 원문 키가 출하 계약이 등재한 **그 이름**과 같은지는 test 가 재지 않는다(질의와 하네스가 같은
  글자를 쓰므로 둘이 함께 틀리면 조용하다). 등재 사실은 계약 D-1 이 `command grep` 으로 확인한 것이다.
- 객체 관문 한 줄도 거동으로 잠기지 않는다(1 라운드의 음성 대조 — 계약 갱신이 그 줄을 남기기로 했다).
- 갈라 놓은 하네스의 **여유가 5 줄**이다(495 / 500 — 이 묶음이 그 파일에 여섯 줄을 더했다). 다음
  라운드가 그 파일에 다섯 줄 넘게 더하면 같은 게이트가 다시 붉는다 — 더하는 쪽은 날짜 축 파일(248 줄)
  이거나 또 한 번의 가르기다.
- 이 slice 의 구현 · 검증 레인은 운영 DB 를 읽지 않았다(계약 D-7) — 운영 실행은 머지 뒤 팀장이 **한 번**
  돌렸고 아래 절이 그 기록이다.
- evidence 를 담는 커밋은 산출물 커밋 뒤에 오므로 **그 마지막 HEAD 의 게이트 결과는 이 파일에 없다** —
  정본은 verifier 와 PR 조치 코멘트다.

## 2026-12-26T02:31Z — 운영 읽기 한 번(계약 D-7 · 팀장 · 읽기 통로)

- cmd: `bash tools/census/run-readonly.sh tools/census/recollection-residue-origin-census.sql`
- exit: 0
- 핵심 결과: 통로가 main `ce77f0c03` 의 blob 을 고정했고 자세 점검이 ok 다 · `R.asof` 2026-12-26 11:31(KST) · 두 모집단 모두 ⓗ · ⓘ 의 「값 없음」 · 「꼴이 다름」과 ⓙ 가 0 이고 창의 자리 줄은 「창 앞」뿐이다 — 줄마다의 수와 날은 `milestone-18.md` 의 「남은 행의 등록일」이 적는다(그 문단의 수는 출력 파일에서 기계로 옮겼다 · 출력 파일은 저장소 밖이다)
