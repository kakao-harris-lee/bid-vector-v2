# M17/17F — commands

acceptance 와 게이트 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

아래는 **수정 라운드 2** 의 실측이다. 라운드 이력을 서술하지 않는다 — 무엇을 고쳤는지는 git log 와
리뷰 verdict 가 갖는다.

## 2026-12-01T15:20:37Z — acceptance ①
- cmd: `bash -n tools/census/run-readonly.sh` · `bash -n tools/census/award-method-prefilter-reading.sh`
- exit: 0 · 0

## 2026-12-01T15:20:48Z / 15:20:59Z — 칸 표 질의 두 번
- cmd: `bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql`
- exit: 0 / 0
- 핵심 결과: 127줄 · 항등식 여섯 OK · 공고×차수 29,905 · 공고번호 28,133 · 칸 511

## 2026-12-01T15:21:00Z / 15:21:02Z — 창·채움률 질의 두 번
- cmd: `bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql`
- exit: 0 / 0
- 핵심 결과: 40줄 · 운영 창 4,407 · 창 이전 25,498 · 창 판정 불가 0

## 2026-12-01T15:21:03Z / 15:21:04Z — 거르기 사유 대조 두 번 (DB 호출 0)
- cmd: `bash tools/census/award-method-prefilter-reading.sh <칸 표 출력>`
- exit: 0 / 0

## 2026-12-01T15:21:04Z — acceptance ② 재현 + 음성 대조 둘
- cmd: 세 산출 명령을 두 번씩 돌려 DB 시각에서 나오는 칸 셋을 뺀 뒤 `diff -q`
- exit: 0 · 0 · 0
- 핵심 결과 ⓐ: 시각 칸을 **빼지 않으면** 두 실행이 다르다 — exit 1(기대값)
- 핵심 결과 ⓑ: 한 칸의 수를 바꿔치운 사본과 비교하면 exit 1(기대값)

## 2026-12-01T15:21Z — 산출물 문서의 수가 명령 출력과 같은지
- cmd: 문서의 생성 구간과 세 명령의 새 출력을 시각 칸을 뺀 뒤 줄 단위로 대조
- exit: 0
- 핵심 결과: 169줄 전부 같다. 운영 개찰 수집 주기(00:30 KST)가 지난 뒤 다시 재서도 같다

## 2026-12-01T15:11Z — 거르기 대조 스크립트의 비공허 단언
- cmd: 구간 제목을 바꾼 사본을 입력으로 준다
- exit: 4 (기대값)
- 핵심 결과: 앞 판은 같은 입력에서 `방법명 수 0 · 비율 —` 를 **exit 0** 으로 조용히 냈다

## 2026-12-01T13:1xZ — 항등식 여섯의 변이 음성 대조 (사본 질의 · 운영 DB 는 읽기만)
r1 에서 쟀고 r2 에서 질의가 바뀌지 않은 축이다(ⓔ 주석과 ⓑ 표의 조인만 바뀌었다). 여섯 전부 발화 —
ⓐ `29904 = 29905` · ⓑ `1` · ⓒ `1` · ⓓ `16242` · ⓔ `1 / 7` · ⓕ `17364 = 24000`.
**오늘의 데이터로는 일곱 축 어느 것도 발화하지 않는다** — ⓔ 가 지는 것은 회귀이고 비공허의 근거는
이 변이 실측이다(산출물 §2 와 질의 주석이 그대로 적는다).

## 2026-12-01T15:13~15:19Z — 읽기 전용 통로의 겹 둘 실측 (버릴 postgres 컨테이너)
운영 DB 가 **아니다**. 버릴 컨테이너(`--network none` · 포트 미공개 · 끝에 `docker rm -f`)를 세우고,
그 컨테이너를 가리키는 버릴 clone 에서 **출하 스크립트 그대로** 돌렸다. 심은 열두 꼴은 verifier r2 가
r1 가드를 뚫은 그 꼴들이다(줄바꿈 낀 트랜잭션 특성 · 접두 없는 GUC · 식별자 이스케이프 · 문자열 이어
붙이기 · 줄 중간 메타명령 셋 · 서버 쪽 동적 실행 · 영구 서버 설정).

**ⓐ 겹 ②(커밋된 그대로의 파일만) — 열두 꼴 전부 접속 전 거절**

| 입력 | rc | 표 행 | 셸 탈출 | 거절 자리 |
|---|---|---|---|---|
| 열두 꼴 각각(미추적 파일) | 2 | 안 바뀜 | 없음 | 접속 **전** — 추적되지 않은 파일 |
| 통제군: 커밋된 읽기 질의 | 0 | 안 바뀜 | 없음 | 통과(출력 정상) |

**ⓑ 겹 ①(메타명령 해석기를 지나지 않는 길) — 커밋됐다고 가정한 대조군**

겹 ②를 끈 사본으로 돌렸다.

| 꼴 | rc | 표 행 | 셸 탈출 | 결과 |
|---|---|---|---|---|
| 줄 중간 셸 실행 | 1 | 안 바뀜 | 없음 | 서버 구문 오류 |
| 결과를 파이프로 흘리는 메타명령 둘 | 1 · 1 | 안 바뀜 | 없음 | 서버 구문 오류 |
| 클라이언트 쪽 복사 메타명령 | 1 | 안 바뀜 | 없음 | 서버 구문 오류 |

**ⓒ 정직한 음성 대조 — 겹 ②를 끄면 여전히 쓰는 것 셋**

| 꼴 | rc | 결과 |
|---|---|---|
| 접두 없는 트랜잭션 읽기 전용 GUC 를 끄고 DML | 0 | **표 행 0 — 실제 삭제** |
| 서버 쪽 동적 실행으로 셸 호출 | 0 | **셸 실행됨(파일 생김)** |
| 영구 서버 설정 쓰기 | 0 | **서버의 자동 설정 파일에 기록됨** |
| (대조) **접두 붙은** 기본값 GUC 를 끄고 DML | 1 | 거절 — 한 `-c` 문자열이 한 트랜잭션이라 「다음 트랜잭션의 기본값」이 지금 트랜잭션을 바꾸지 않는다 |

즉 **막는 것은 커밋되지 않은 파일과 메타명령 부류**이고, **막지 않는 것은 악의 질의를 커밋할 수 있는
저자**다. 하드 경계는 `OPEN-17F-READONLY-ROLE` 이 든다. 출하 질의 셋은 새 길에서 rc 0 이고 출력이
시각 칸 말고 **바이트로 같다**(운영 DB 실측).

## 2026-12-01T15:26Z — 면허 쓰기 경로 네 자리의 계수 (DB 호출 0 · `SRC=$(ls -d */src/main/kotlin)`)
산문이 아니라 명령으로 남긴다 — 다음 스냅숏에서 다시 셀 수 있게.

| 자리 | 명령 | 수 |
|---|---|---|
| ⓐ 포트 구현의 생성 | `command grep -rn 'KonepsLicenseLimitDocumentSource(' --include=*.kt $SRC \| command grep -v 'class KonepsLicenseLimitDocumentSource(' \| command grep -c ''` | 0 |
| ⓑ 조회 가치 판정의 호출 | `command grep -rn 'decideQualificationFetch(' --include=*.kt $SRC \| command grep -v 'fun decideQualificationFetch(' \| command grep -c ''` | 0 |
| ⓒ 원문→요건 행 파서 | `command grep -rl 'RequirementRow\.Parsed(' --include=*.kt $SRC` 가 2 파일 · 그 둘 가운데 요건 상세 엔드포인트 토큰을 참조하는 파일 | 2 / **0** |
| ⓓ 요건 표 writer 의 호출 | `command grep -rn '\.save(' --include=*.kt $SRC \| command grep -vE ':[[:space:]]*(\*\|//\|/\*)' \| command grep -i requirement \| command grep -c ''` | 0 |
| ⓓ 양성 대조 | 같은 명령에서 `grep -i requirement` 를 뺀 수(필터가 공허하지 않다) | 6 |

## 2026-12-01T15:58:06Z — acceptance ③ 전건 (강제)
- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon check --rerun-tasks`
- exit: **0**
- 핵심 결과: `BUILD SUCCESSFUL` · **424 task 전부 실행**(up-to-date·cache 0)
- 전건 앞 호스트 점검을 별도 호출로 먼저 돌렸다 — 도는 빌드를 `pgrep -a java | command grep -e
  gradle-wrapper.jar -e GradleWorkerMain` 로 세어 빈 출력 · available 17,950MB · swap free 5,305MB.
  **「다른 빌드 없음」의 근거는 이 술어이고, 자리 직렬화의 근거는 `bv-build.sh` 의 잠금이다** —
  r1 의 이 자리는 래퍼 이름만 보는 옛 술어였고 그 술어의 「없음」은 미측정이다(그 문면을 고쳤다)

> Python `ml-engine` job 은 돌리지 않았다 — 이 slice 는 `ml-engine/**` 를 한 파일도 만지지 않고,
> 워크플로가 두 job 의 소스가 겹치지 않는다고 스스로 선언한다. 줄인 단위는 게이트가 아니라 **job** 이다.

## 2026-12-01T15:59Z — 비밀값 스캔 (참조형)
- cmd: `command grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들> reports/evidence/m17/17f/`
- exit: 1 (신설 경로 — 매치 없음 = 통과)
- 핵심 결과: 산출물 문서 · `tools/census` · evidence 의 매치 0. `docs/discovery/capability-map.md` 의
  매치 셋은 base 복원본에서도 같은 수라 이 slice 가 더한 것이 아니다. 육안 확인 — 접속 문자열·자격값·
  사업자 축은 산출물에 한 칸도 없다

### 이 손 스캔이 덮는 범위가 Gradle 게이트와 다르다
저장소의 누출 어휘 게이트는 **스캔 뿌리가 `reports/evidence` 하나로 선언**돼 있어
`docs/discovery/**`·`tools/**` 를 훑지 않는다. **r1 의 이 자리에 적은 「문서 변경에 재실행되지 않는
캐시 결함」은 틀렸다** — 캐시가 아니라 **범위**이고, 그래서 강제 재실행도 그 두 경로를 보지 않는다.
17F 는 그 범위를 고치지 않는다(`build-logic/**` 은 in_scope 밖). 등재 자리는
`OPEN-LEAKGATE-SCAN-SCOPE` 이고 요지의 실측은 verifier r2 리포트가 든다. 그 두 경로를 지금 덮는 것은
위의 참조형 손 스캔뿐이다.

## 2026-12-01T15:59Z — clean-tree 게이트 + 양성 대조
- cmd: `git status --porcelain -- <산출물 경로 개별 인자 여섯>`
- exit: 0
- 핵심 결과: 빈 출력. **양성 대조 1회** — 산출물 문서에 한 줄을 심으니 ` M` 로 잡혔고,
  `head -n <원래 줄 수>` 로 **비파괴 절삭**해 걷은 뒤 다시 빈 출력이고 `git diff` 도 0줄이다
  (`git checkout --` 은 쓰지 않았다)

## 2026-12-01T15:20Z — rollback 임시 clone 실측
- cmd: `rollback.md` 의 복원 명령을 버릴 clone 의 실측 HEAD(`64a2af524…`)에서 끝까지 실행
- exit: 0
- 핵심 결과: D 8 · M 1 · in_scope diff 0줄 · 되돌린 트리가 base 트리와 같은 객체 SHA ·
  내 표지 셋 0 · 남의 표지 보존 · `tools/census` 빈 디렉터리. 상세는 `rollback.md`

## 알려진 제한

정본은 산출물 문서의 **§6 한계** 절이다(표본 기간 · 6G 이관분 · 정정 미측정과 그 사유 · 낙찰 결과
부재 · 「값이 있다 ≠ 값이 맞다」와 그 바깥에서 확인한 한 축 · corpus 등재 범위 · **읽기 전용 통로가
막는 것과 막지 않는 것** · 스냅숏 하나). slice 쪽 제한 하나가 더 있고 그것은 같은 문서 §1 끝에 있다 —
운영 DB 질의가 둘이라 **트랜잭션도 둘**이고 두 표의 스냅숏 시각이 몇 초 다르다(칸 표·항등식·자격 축·
정정 표·한계 확인은 한 문이라 같은 스냅숏). 저장소 쪽 제한 하나는 위의 누출 어휘 스캔 범위다.
되돌리는 방법은 `rollback.md` 이고, 되돌릴 거동은 없다(읽기 전용 측정이라 flag·route·writer 0).
