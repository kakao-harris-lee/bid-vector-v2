# M17/17F — commands

acceptance 와 게이트 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

아래는 **수정 라운드 1** 의 실측이다. 라운드 이력을 서술하지 않는다 — 무엇을 고쳤는지는 git log 와
리뷰 verdict 가 갖는다.

## 2026-12-01T13:22:24Z — acceptance ①
- cmd: `bash -n tools/census/run-readonly.sh` · `bash -n tools/census/award-method-prefilter-reading.sh`
- exit: 0 · 0
- 핵심 결과: 구문 오류 없음(`tools/census/*.sh` 는 이 둘이다)

## 2026-12-01T13:22:40Z / 13:22:56Z — 칸 표 질의 두 번
- cmd: `bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql`
- exit: 0 / 0
- 핵심 결과: 120줄 · 항등식 여섯 전부 OK · 공고×차수 29,905 · 공고번호 28,133 · 칸 511

## 2026-12-01T13:22:58Z / 13:23:01Z — 창·채움률 질의 두 번
- cmd: `bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql`
- exit: 0 / 0
- 핵심 결과: 40줄 · 운영 창 4,407 · 창 이전 25,498 · 창 판정 불가 0

## 2026-12-01T13:23:04Z / 13:23:06Z — 거르기 사유 대조 두 번 (DB 호출 0)
- cmd: `bash tools/census/award-method-prefilter-reading.sh <칸 표 출력>`
- exit: 0 / 0
- 핵심 결과: 합산 상위 30칸 방법명 21 · `NONE` 10 · 그 칸 합 2,246 / 25,143 = 8.9% ·
  운영 창 상위 30칸은 20 · 12 · 979 / 3,748 = 26.1% · 공사·용역 열이 갈리는 이름 0

## 2026-12-01T13:23:06Z — acceptance ② 재현
- cmd: 세 산출 명령을 두 번씩 돌려 DB 시각에서 나오는 칸 셋을 뺀 뒤 `diff -q`
- exit: 0 · 0 · 0
- 핵심 결과: 칸 표 · 창 표 · 거르기 대조 셋 모두 두 실행의 수가 같다

## 2026-12-01T13:23:06Z — 재현 비교의 음성 대조 둘
- 핵심 결과 ⓐ: 시각 칸을 **빼지 않으면** 두 실행이 다르다 — `diff -q` exit 1(기대값)
- 핵심 결과 ⓑ: 한 칸의 수를 바꿔치운 사본과 비교하면 `diff -q` exit 1(기대값)

## 2026-12-01T13:23Z — 산출물 문서의 수가 명령 출력과 같은지
- cmd: 문서의 생성 구간과 세 명령의 새 출력을 시각 칸을 뺀 뒤 줄 단위로 대조
- exit: 0
- 핵심 결과: 162줄 전부 같다 — 문서의 수는 손으로 옮겨 적은 것이 아니다

## 2026-12-01T13:1xZ — 항등식 여섯의 변이 음성 대조 (사본 질의 · 운영 DB 는 읽기만)
- cmd: 사본 여섯에 각각 한 칸을 바꿔치워 돌리고 그 항등식 줄만 읽는다
- exit: 각 0(질의는 선다)
- 핵심 결과: 여섯 전부 **발화**했다 — ⓐ `29904 = 29905` · ⓑ `1` · ⓒ `1` · ⓓ `16242` ·
  ⓔ `1 / 7` · ⓕ `17364 = 24000`. 즉 앞 판에서 공허했던 ⓐ·ⓔ·ⓕ 도 이제 데이터를 본다

## 2026-12-01T12:4xZ — 읽기 전용 통로의 우회 꼴 실측 (버릴 postgres 컨테이너)
운영 DB 가 **아니다**. 버릴 컨테이너(다른 이름 · 포트 미공개 · 끝에 삭제)를 세우고, 그 컨테이너를
가리키는 버릴 clone 에서 **출하 스크립트 그대로** 돌렸다. 통제군은 정상 읽기 질의다.

| 꼴 | 무엇을 심었나 | rc | 표 행 수 | 셸 탈출 파일 |
|---|---|---|---|---|
| ① | 선언 **앞**의 `DELETE` | 3 (DB 가 거절) | 안 바뀜 | — |
| ② | 선언 **뒤**의 `UPDATE` | 3 (DB 가 거절) | 안 바뀜 | — |
| ③ | psql 메타명령으로 셸 실행 | 2 (전건 거절) | 안 바뀜 | 없음 |
| ④ | 트랜잭션 특성을 읽기·쓰기로 되돌림 | 2 (전건 거절) | 안 바뀜 | — |
| ⑤ | GUC 이름을 문자열로 쪼개 되돌림 | 2 (전건 거절) | 안 바뀜 | — |
| ⑥ | 서버 쪽에서 문자열을 실행(`DO`) | 2 (전건 거절) | 안 바뀜 | — |
| ⑦ | `COPY … TO PROGRAM` 으로 셸 실행 | 2 (전건 거절) | 안 바뀜 | 없음 |
| 통제군 | 정상 읽기 | 0 | 안 바뀜 | 없음 |

**음성 대조 둘** — ⓐ 세션 속성 겹을 빼고 꼴 ① 을 보내면 **행이 실제로 지워진다**(그 겹이 막던
것이 맞다). ⓑ 세션 속성을 켠 채 텍스트 겹을 건너뛰고 꼴 ④ 를 보내면 **역시 지워진다**(그래서 둘째
겹이 필요하다). 꼴 ⑤·⑦ 은 둘째 겹을 넓히기 **전에는 통과했고**(⑦ 은 셸 탈출 파일이 실제로 생겼다)
넓힌 뒤 막혔다 — 열거를 넓힌 근거가 그 측정이다. 남는 구멍은 산출물 문서 §6 과 스크립트 주석에 있다.
출하 `.sql` 둘은 새 가드를 그대로 지난다(rc 0).

## 2026-12-01T13:20:10Z — 전건 (cache 가 섞인 판)
- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon check`
- exit: 0
- 핵심 결과: `BUILD SUCCESSFUL` · 424 task 중 34 실행 · 390 up-to-date. **이 판을 acceptance 로
  쓰지 않는다** — 문서를 바꿨는데 문서를 훑는 게이트가 `UP-TO-DATE` 로 건너뛰었다(아래)

## 2026-12-01T13:21Z — 문서를 훑는 게이트만 강제 재실행
- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon leakPatternGate --rerun`
- exit: 0
- 핵심 결과: 상태 줄에 접미가 없다(= 실제 실행) · 통과. 같은 트리에서 전건의 그 task 는
  `UP-TO-DATE` 였다 — **선언 입력이 문서를 담지 않는다**는 뜻이고, 이 slice 가 고칠 자리는 아니다
  (`build-logic/**` 은 in_scope 밖). 완료 보고로 넘긴다

## 2026-12-01T14:08:35Z — acceptance ③ 전건 (강제)
- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon check --rerun-tasks`
  (CI `ci` 워크플로 Kotlin job 의 명령에 강제 재실행을 더한 것)
- exit: 0
- 핵심 결과: `BUILD SUCCESSFUL in 46m 30s` · **424 task 전부 실행**(up-to-date·cache 0) ·
  문서를 훑는 게이트도 실행됐다. 전건 앞 호스트 점검 셋을 별도 호출로 먼저 돌렸고(다른 Gradle
  빌드 없음 · available 17,232MB · swap free 5,324MB) 빌드 자리는 래퍼가 잡았다

> Python `ml-engine` job 은 돌리지 않았다 — 이 slice 는 `ml-engine/**` 를 한 파일도 만지지 않고,
> 워크플로가 두 job 의 소스가 겹치지 않는다고 스스로 선언한다. 줄인 단위는 게이트가 아니라 **job** 이다.

## 2026-12-01T14:1xZ — 비밀값 스캔 (참조형)
- cmd: `command grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들> reports/evidence/m17/17f/`
- exit: 1 (신설 경로 — 매치 없음 = 통과)
- 핵심 결과: 이 slice 가 **새로 만든** 경로(산출물 문서 · `tools/census` · evidence)의 매치 0.
  `docs/discovery/capability-map.md` 의 매치 셋은 base 복원본에서도 같은 수라 이 slice 가 더한 것이
  아니다(등재된 baseline 항목). 육안 확인 — 접속 문자열·자격값·사업자 축은 산출물에 한 칸도 없다.
  질의가 꺼내는 칸은 공고 축뿐이고 계정 표는 읽지 않는다

## 2026-12-01T14:1xZ — clean-tree 게이트 + 양성 대조
- cmd: `git status --porcelain -- <산출물 경로 개별 인자 여섯>`
- exit: 0
- 핵심 결과: 빈 출력. **양성 대조 1회** — 산출물 문서에 한 줄을 심으니 ` M` 로 잡혔고,
  `head -n <원래 줄 수>` 로 **비파괴 절삭**해 걷은 뒤 다시 빈 출력이고 `git diff` 도 0줄이다
  (`git checkout --` 은 쓰지 않았다 — 같은 파일의 미커밋 편집을 함께 지운다)

## 2026-12-01T14:0xZ — rollback 임시 clone 실측
- cmd: `rollback.md` 의 복원 명령을 버릴 clone 의 실측 HEAD(`000f592e6…`)에서 끝까지 실행
- exit: 0
- 핵심 결과: D 8 · M 1 · in_scope diff 0줄 · 되돌린 트리가 base 트리와 같은 객체 SHA · 내 표지 0 ·
  남의 표지 보존 · `tools/census` 빈 디렉터리. 상세는 `rollback.md`

## 알려진 제한

정본은 산출물 문서의 **§6 한계** 절이다(표본 기간 · 6G 이관분 · 정정 미측정과 그 사유 · 낙찰 결과
부재 · 「값이 있다 ≠ 값이 맞다」 · corpus 등재 범위 · **읽기 전용 통로에 남는 구멍** · 스냅숏 하나).
slice 쪽 제한 하나가 더 있고 그것은 같은 문서 §1 끝에 있다 — 운영 DB 질의가 둘이라 **트랜잭션도
둘**이고 두 표의 스냅숏 시각이 몇 초 다르다(칸 표·항등식·자격 축·정정 표는 한 문이라 같은 스냅숏).
되돌리는 방법은 `rollback.md` 이고, 되돌릴 거동은 없다(읽기 전용 측정이라 flag·route·writer 0).
