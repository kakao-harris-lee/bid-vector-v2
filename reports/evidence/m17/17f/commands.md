# M17/17F — commands

acceptance 와 게이트 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

## 2026-12-01T11:27:28Z — acceptance ①
- cmd: `bash -n tools/census/run-readonly.sh`
- exit: 0
- 핵심 결과: 구문 오류 없음(`tools/census/*.sh` 는 이 파일 하나다)

## 2026-12-01T11:27:36Z — 질의 1회차
- cmd: `bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql`
- exit: 0
- 핵심 결과: 81줄 · 닫힌 항등식 여섯 전부 OK · 전체 29,905 · 칸 511

## 2026-12-01T11:27:41Z — 질의 2회차 (같은 파일)
- exit: 0
- 핵심 결과: 아래 재현 비교의 입력

## 2026-12-01T11:27:43Z / 11:27:44Z — 창·채움률 질의 두 번
- cmd: `bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql`
- exit: 0 / 0
- 핵심 결과: 38줄 · 운영 창 4,407 · 창 이전 25,498

## 2026-12-01T11:27:44Z — acceptance ② 재현
- cmd: 두 실행에서 DB 시각에서 나오는 칸 셋을 뺀 뒤 `diff -q`
- exit: 0 (census) · 0 (coverage)
- 핵심 결과: 두 질의 모두 두 실행의 수 표가 같다

## 2026-12-01T11:27:44Z — 재현 비교의 음성 대조 둘
- 핵심 결과 ⓐ: 시각 칸을 **빼지 않으면** 두 실행이 다르다 — `diff -q` exit 1(기대값). 뺀 비교가
  시각 때문에 공허하게 같아진 것이 아님을 든다
- 핵심 결과 ⓑ: 한 칸의 수를 바꿔치운 사본과 비교하면 `diff -q` exit 1(기대값). 비교가 실제로
  발화한다

## 2026-12-01T11:15:17Z — rollback 임시 clone 실측
- cmd: `rollback.md` 의 복원 명령을 버릴 clone 의 실측 HEAD 에서 끝까지 실행
- exit: 0
- 핵심 결과: D 5 · M 1 · in_scope diff 0줄 · 되돌린 트리가 base 트리와 같은 객체 SHA · 내 표지 0 ·
  남의 표지 보존. 상세는 `rollback.md`

## 2026-12-01T11:56:35Z — acceptance ③ 전건
- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon check` (CI `ci` 워크플로 Kotlin job 의 명령 그대로)
- exit: 0
- 핵심 결과: `BUILD SUCCESSFUL in 40m 47s` · 433 task(278 실행 · 155 cache). 전건 앞 호스트 점검
  세 줄을 별도 호출로 먼저 돌렸고(다른 Gradle 빌드 없음 · available 15,322MB · swap free 5,691MB)
  빌드 자리는 래퍼가 잡았다

> Python `ml-engine` job 은 돌리지 않았다 — 이 slice 는 `ml-engine/**` 를 한 파일도 만지지 않고,
> 워크플로가 두 job 의 소스가 겹치지 않는다고 스스로 선언한다. 줄인 단위는 게이트가 아니라 **job** 이다.

## 2026-12-01T12:01:52Z — 비밀값 스캔 (참조형)
- cmd: `command grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들> reports/evidence/m17/17f/`
- exit: 1 (신설 경로 — 매치 없음 = 통과)
- 핵심 결과: 이 slice 가 **새로 만든** 경로(산출물 문서 · `tools/census` · evidence)의 매치 0.
  `docs/discovery/capability-map.md` 의 매치 셋은 base 복원본에서도 같은 수라 이 slice 가 더한 것이
  아니다(등재된 baseline 항목). 육안 확인 — 접속 문자열·자격값·사업자 축은 산출물에 한 칸도 없다.
  질의가 꺼내는 칸은 공고 축뿐이고 계정 표는 읽지 않는다

## 2026-12-01T12:00Z — clean-tree 게이트 + 양성 대조
- cmd: `git status --porcelain -- <in_scope 경로 개별 인자>`
- exit: 0
- 핵심 결과: 산출물 경로 빈 출력. **양성 대조 1회** — 산출물 문서에 한 줄을 심으니 ` M` 로 잡혔고,
  `head -n <원래 줄 수>` 로 **비파괴 절삭**해 걷은 뒤 다시 빈 출력이고 `git diff` 도 0줄이다
  (`git checkout --` 은 쓰지 않았다 — 같은 파일의 미커밋 편집을 함께 지운다)

## 2026-12-01T12:01:52Z — 산출물 문서의 수가 질의 출력과 같은지
- cmd: 문서의 생성 구간과 새 실행 출력을 시각 칸을 뺀 뒤 줄 단위로 대조
- exit: 0
- 핵심 결과: 115줄 전부 같다 — 문서의 수는 손으로 옮겨 적은 것이 아니다

## 2026-12-01T12:01:52Z — 사전 거르기 사유 대조 (산출물 §5 의 2 가 쓰는 수)
- cmd: 상위 30칸의 방법명을 질의 출력에서 뽑아 `config/quality/award-method-corpus.tsv` 의 사유 열과 맞댐
- exit: 0
- 핵심 결과: 이름 21개 → `NONE` 10 · `NOT_QUALIFICATION_SCREENING` 8 · `SMALL_SUM_QUOTE` 2 ·
  corpus 미등재 1. 공사·용역 열의 사유가 다른 이름은 없다

## 알려진 제한

정본은 산출물 문서의 **§6 한계** 절이다(표본 기간 · 6G 이관분 · 정정 미측정 · 낙찰 결과 부재 ·
「값이 있다 ≠ 값이 맞다」 · corpus 등재 범위 · 스냅숏 하나). slice 쪽 제한 하나가 더 있고 그것은
같은 문서 §1 끝에 있다 — 질의가 둘이라 **트랜잭션도 둘**이고 두 표의 스냅숏 시각이 몇 초 다르다.
되돌리는 방법은 `rollback.md` 이고, 되돌릴 거동은 없다(읽기 전용 측정이라 flag·route·writer 0).
