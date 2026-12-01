# M17/17F — commands

acceptance 와 게이트 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

아래는 **수정 라운드 3** 의 실측이다. 라운드 이력을 서술하지 않는다 — 무엇을 고쳤는지는 git log 와
리뷰 verdict 가 갖는다.

통로가 받는 것은 **저장소 루트 상대 경로**이고 보내는 바이트는 `HEAD` 의 blob 이다. 그래서 질의를
고치면 **커밋한 뒤에** 돌린다 — 아래 실행은 전부 그 순서다. 컨테이너의 psql 판은 **16.4** 다
(`docker exec <운영 postgres> psql --version` · `-c` 의 다중 문장 거동이 판에 달려 있어 적는다).

## 2026-12-01T17:06:34Z — acceptance ①
- cmd: `bash -n tools/census/run-readonly.sh` · `bash -n tools/census/award-method-prefilter-reading.sh`
- exit: 0 · 0

## 2026-12-01T17:07:20Z / 17:07:36Z — 칸 표 질의 두 번
- cmd: `bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql`
- exit: 0 / 0
- 핵심 결과: 132줄 · 항등식 **일곱** OK · 상한 안 공고×차수 29,905 · 상한 뒤 15,168 · 칸 511

## 2026-12-01T17:07:39Z / 17:07:41Z — 창·채움률 질의 두 번
- cmd: `bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql`
- exit: 0 / 0
- 핵심 결과: 52줄 · 창 이전 25,498 · 운영 수집 4,407 · 상한 뒤 15,168 · 공고 목록 수집 run 표

## 2026-12-01T17:07:42Z / 17:07:45Z — 거르기 사유 대조 두 번 (DB 호출 0)
- exit: 0 / 0

## 2026-12-01T17:07:45Z — acceptance ② 재현 + 음성 대조 둘
- exit: 0 · 0 · 0 (셋 모두 같음)
- 핵심 결과 ⓐ: 시각 칸을 **빼지 않으면** 두 실행이 다르다 — exit 1(기대값)
- 핵심 결과 ⓑ: 한 칸의 수를 바꿔치운 사본과 비교하면 exit 1(기대값)
- **커밋된 상한이 재현을 지킨다** — 상한 뒤로 행이 계속 늘어나는 동안에도 두 실행의 수가 같다

## 2026-12-01T17:07Z — 산출물 문서의 수가 명령 출력과 같은지
- exit: 0
- 핵심 결과: 186줄 전부 같다

## 2026-12-01T16:3x~17:0xZ — 읽기 전용 통로의 겹 둘 실측 (버릴 postgres)
운영 DB 가 **아니다**. 버릴 컨테이너(`--network none` · 포트 미공개 · 끝에 `docker rm -f`)와 그것을
가리키는 버릴 clone 에서 **출하 스크립트 그대로** 돌렸다. 심은 내용은 읽기 전용을 끄고 표를 지우는
질의다. 「행」은 실행 뒤 표의 행 수(시작값 1 · 0 이면 삭제가 돌았다), 「셸」은 컨테이너 안에 파일이
생겼는지다.

**ⓐ 겹 ② — worktree 오염이 DB 에 닿는가** (앞 판을 열었던 다섯 꼴 + 경쟁 + **「추적 + HEAD 와 다름」 가지**)

| # | 꼴 | rc | 행 | 보낸 바이트 |
|---|---|---|---|---|
| ① | 저장소 밖 cwd 에서 같은 상대 경로 | 0 | 1 | **커밋본** |
| ② | 지역 index 플래그(변경 무시) | 0 | 1 | **커밋본** |
| ③ | 지역 index 플래그(worktree 건너뛰기) | 0 | 1 | **커밋본** |
| ④ | 로컬 clean 필터 | 0 | 1 | **커밋본** |
| ⑤ | `GIT_DIR`/`GIT_WORK_TREE` 주입 | 0 | 1 | **커밋본** |
| ⑥ | 검사·전송 사이 바꿔치우기(10회 경쟁) | 0 | 1 | **커밋본 10/10** |
| ⑦ | **추적 + HEAD 와 다름**(평범한 미커밋 수정) | 0 | 1 | **커밋본** |

앞 판의 열두 꼴은 전부 **미추적**이라 ⑦ 가지가 한 번도 발화하지 않았고, 깨진 곳이 그 가지였다.
이제 worktree 를 읽지 않으므로 오염 내용이 **한 번도 DB 에 닿지 않는다**.

**ⓑ 접속 전 거절** — rev 문법 주입 셋(`…:x` · `HEAD~1:…` · `../…`) · 절대 경로 · 앞의 `-`·`.` ·
`HEAD` 에 없는 경로 · 트리 경로 · 상한 초과(140,039 바이트) 전부 `rc 2` 이고 접속하지 않는다.
상한 초과는 **원인을 말하며** 거절한다(앞 판은 `Argument list too long` 으로 크게 실패했다).

**ⓒ 겹 ① — 첫 바이트가 `\` 인 커밋 파일**

| 판 | rc | 셸 | 결과 |
|---|---|---|---|
| 출하판(내용 앞에 개행) | 1 | **없음** | 서버 구문 오류 |
| 음성 대조(개행 접두를 뺀 사본) | 0 | **있음** | psql 이 단일 메타명령으로 실행 |

**ⓓ 정직한 음성 대조 — 겹 ②를 끄면 여전히 쓰는 것 셋**(r2 에서 쟀고 경계 밖이라 그대로 둔다):
접두 없는 트랜잭션 읽기 전용 GUC 를 끄고 DML · 서버 쪽 동적 실행으로 셸 호출 · 영구 서버 설정 쓰기.

통제군: 커밋된 읽기 질의 rc 0 · 출력 정상 · 행 안 바뀜. 출하 질의 둘도 새 길에서 rc 0 이고 출력이
시각 칸 말고 **바이트로 같다**(운영 DB 실측).

## 2026-12-01T16:5xZ — 창 갈래를 가를 칸이 있는가 (읽기 전용 · 버릴 clone 의 진단 질의)
- 핵심 결과: **없다.** `notice`·`raw_observation` 에 run 식별자가 없고 `collection_run` 의 열은
  V1 의 회계 축 + V27 의 release 식별자뿐이다(갈래 열 0). run 쪽에서만 두 패턴이 보인다 —
  공고 목록 수집 run 의 조회일이 run 날짜와 인접한가. 그 수는 산출물의 「한계 확인」과 「공고 목록
  수집 run」 표가 낸다(조회일이 7일 이상 과거인 run: 상한 안 0 · 상한 뒤 52).
- 처분: 라벨을 지어내지 않고 **커밋된 상한**을 두어 산출물의 수가 재현되게 했다. 등재 자리는
  `OPEN-17F-NOTICE-RUN-PROVENANCE`

## 2026-12-01T17:0xZ — 면허 쓰기 경로 네 자리의 계수 (DB 호출 0 · `SRC=$(ls -d */src/main/kotlin)`)
| 자리 | 명령 | 수 |
|---|---|---|
| ⓐ 포트 구현의 생성 | `command grep -rn 'KonepsLicenseLimitDocumentSource(' --include=*.kt $SRC \| command grep -v 'class KonepsLicenseLimitDocumentSource(' \| command grep -c ''` | 0 |
| ⓑ 조회 가치 판정의 호출 | `command grep -rn 'decideQualificationFetch(' --include=*.kt $SRC \| command grep -v 'fun decideQualificationFetch(' \| command grep -c ''` | 0 |
| ⓒ 원문→요건 행 파서 | `command grep -rl 'RequirementRow\.Parsed(' --include=*.kt $SRC` 가 2 파일 · 그 둘 가운데 요건 상세 엔드포인트 토큰을 참조하는 파일 | 2 / **0** |
| ⓓ 요건 표 writer 의 호출 | **타입 참조 지점에서 센다**(vr r3 R3-4 — 변수 이름에 기대지 않는다): `for f in $(command grep -rl 'JdbcRequirementStore' --include=*.kt $SRC); do command grep -nE '\.save\(' "$f" \| command grep -vE ':[[:space:]]*(\*\|//)'; done \| command grep -c ''` | 0 |
| ⓓ 양성 대조 | 같은 꼴을 운영자 프로필 저장 타입에 적용한 수(술어가 공허하지 않다) | 1 |

## 2026-12-01T17:45:45Z — acceptance ③ 전건 (강제)
- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon check --rerun-tasks`
- exit: **0**
- 핵심 결과: `BUILD SUCCESSFUL in 39m 27s` · **424 task 전부 실행**(up-to-date·cache 0)
- 전건 앞 호스트 점검을 별도 호출로 먼저 돌렸다 — 도는 빌드를 `pgrep -a java | command grep -e
  gradle-wrapper.jar -e GradleWorkerMain` 로 세어 빈 출력 · available 18,069MB · swap free 5,189MB.
  **「다른 빌드 없음」의 근거는 이 술어이고, 자리 직렬화의 근거는 `bv-build.sh` 의 잠금이다**

> Python `ml-engine` job 은 돌리지 않았다 — 이 slice 는 `ml-engine/**` 를 한 파일도 만지지 않고,
> 워크플로가 두 job 의 소스가 겹치지 않는다고 스스로 선언한다. 줄인 단위는 게이트가 아니라 **job** 이다.

## 2026-12-01T17:47Z — 비밀값 스캔 (참조형)
- cmd: `command grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들> reports/evidence/m17/17f/`
- exit: 1 (신설 경로 — 매치 없음 = 통과)
- 핵심 결과: 산출물 문서 · `tools/census` · evidence 의 매치 0. `docs/discovery/capability-map.md` 의
  매치 셋은 base 복원본에서도 같은 수라 이 slice 가 더한 것이 아니다. 육안 확인 — 접속 문자열·자격값·
  사업자 축은 산출물에 한 칸도 없다

### 이 손 스캔이 덮는 범위가 Gradle 게이트와 다르다
저장소의 누출 어휘 게이트는 **스캔 뿌리가 `reports/evidence` 하나로 선언**돼 있어
`docs/discovery/**`·`tools/**` 를 훑지 않는다 — **캐시가 아니라 범위**이고 강제 재실행도 그 두 경로를
보지 않는다. 17F 는 그 범위를 고치지 않는다(`build-logic/**` 은 in_scope 밖). 등재 자리는
`OPEN-LEAKGATE-SCAN-SCOPE` 이고, 넓힐 때의 비용 쪽 수도 그 행에 적었다(두 트리를 참조형으로 훑으면
2026-12-02 기준 20건).

## 2026-12-01T17:47Z — clean-tree 게이트 + 양성 대조
- cmd: `git status --porcelain -- <산출물 경로 개별 인자 여섯>`
- exit: 0
- 핵심 결과: 빈 출력. **양성 대조 1회** — 산출물 문서에 한 줄을 심으니 ` M` 로 잡혔고,
  `head -n <원래 줄 수>` 로 **비파괴 절삭**해 걷은 뒤 다시 빈 출력이고 `git diff` 도 0줄이다

## 2026-12-01T17:1xZ — rollback 임시 clone 실측
- cmd: `rollback.md` 의 복원 명령을 버릴 clone 의 실측 HEAD(`9ad82c1e0…`)에서 끝까지 실행
- exit: 0
- 핵심 결과: D 8 · M 1 · in_scope diff 0줄 · 되돌린 트리가 base 트리와 같은 객체 SHA ·
  내 표지 **넷** 0 · 남의 표지 보존 · `tools/census` 빈 디렉터리. 상세는 `rollback.md`

## 알려진 제한

정본은 산출물 문서의 **§6 한계** 절이다(표본 기간 · 6G 이관분 · **상한 뒤는 갈래를 가르지 못한다** ·
정정 미측정과 그 사유 · 낙찰 결과 부재 · 「값이 있다 ≠ 값이 맞다」와 그 바깥에서 확인한 한 축 ·
corpus 등재 범위 · **읽기 전용 통로가 주는 것과 주지 않는 것** · 스냅숏 하나). slice 쪽 제한 하나는
같은 문서 §1 끝에 있다 — 운영 DB 질의가 둘이라 **트랜잭션도 둘**이다. 저장소 쪽 제한 하나는 위의
누출 어휘 스캔 범위다. 되돌리는 방법은 `rollback.md` 이고, 되돌릴 거동은 없다(읽기 전용 측정이라
flag·route·writer 0).
