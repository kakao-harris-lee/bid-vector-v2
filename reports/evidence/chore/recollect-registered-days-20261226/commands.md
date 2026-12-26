# commands — chore/recollect-registered-days-20261226

시각은 UTC 다(KST 로는 17:15 ~ 17:33 · 운영 실행과 뒤 읽기는 17:17 ~ 17:21). 수는 실행 로그 · 시도 원장 · 출력 파일에서 프로그램으로 뽑았다.

## 2026-12-26T08:15Z — 실행 전 점검(운영 자리 · 읽기만)

- cmd: `systemctl list-timers 'bidvector-*'` · 도는 unit · 남은 일회 컨테이너 · 메모리 · 운영 자리 체크아웃과 현행 release 의 커밋 대조
- exit: 0
- 핵심 결과: 다음 타이머까지 7 시간 · 도는 unit 0 · 남은 일회 컨테이너 0 · 체크아웃이 현행 release(`rel-c06c2b0d6c78`)의 커밋과 같다 · 공고 목록 갈래의 달 디렉터리는 둘(11 월 · 12 월)

## 2026-12-26T08:17Z ~ 08:20Z — 운영 실행: 일곱 날을 하루씩(조달청 실호출 · 운영 DB 쓰기)

- cmd: runbook §14.7 의 수집 명령 — `--from <날> --to <날>` 만 그 날로 바꿔 일곱 번(2026-10-02 · 10-07 · 10-14 · 10-23 · 11-02 · 11-03 · 11-12).
  그 줄을 여기 옮겨 적지 않는다(runbook 이 정본이다)
- exit: 0 · 0 · 0 · 0 · 0 · 0 · 0
- 핵심 결과: 슬롯 14 · 절단 0 · 멈춤 0 · 조달청 호출 97 회(시도 원장 — 쪽 수 합과 같다) · 받은 9,131 행이 전부 갱신(`inserted` 0 · `updated` 9,131 · `rejected` 0) · `statusMoved` 551 · `noticeDetailUrlsCarried` 9,131 · `rejectedFactValues` 0 — 날마다의 수는 `milestone-18.md` 의 「일곱 날의 재수집」 표 · 10 월의 달 디렉터리가 이 실행 때 섰다(그 잠금 파일의 시각이 첫 실행의 시작과 같은 분이다)

## 2026-12-26T08:21Z — 운영 읽기 한 번(재수집 뒤 · 읽기 통로)

- cmd: `bash tools/census/run-readonly.sh tools/census/recollection-residue-origin-census.sql`
- exit: 0
- 핵심 결과: 통로가 main `1919de2e4` 의 blob 을 고정했고 자세 점검이 ok 다 · `R.asof` 2026-12-26 17:21(KST) · 열린 후보의 취소공고 1 → 0 행 · 관측되지 않은 옛 행 9 → 0 행(앞 수는 같은 날 11:31 의 읽기)

## 2026-12-26T08:22Z — 실행 뒤 점검(운영 자리 · 읽기만)

- cmd: `tools/prod-health.sh …` · 실패한 unit 수 · 남은 일회 컨테이너
- exit: 0
- 핵심 결과: `prod-health: OK` · 실패한 unit 0 · 남은 일회 컨테이너 0

## 2026-12-26T08:28Z ~ 08:33Z — runbook 을 읽는 셸 검사 셋(판정 worktree · 커밋 전의 고친 트리 · 전경)

- cmd: `bash tools/prod-guards-check.sh` · `bash tools/pulse-workflow-check.sh` · `bash tools/pulse-check-guard.sh`
- exit: 0 · 0 · 0
- 핵심 결과: `prod-guards-check: 통과 2382 · 어긋남 0`

- cmd: `git diff -U0 ce77f0c03 1919de2e4 -- tools/census/recollection-residue-origin-census.sql` 에서 주석이 아닌 줄을 센다
- exit: 0
- 핵심 결과: 0 줄 — 같은 날 두 읽기(11:31 · 17:21)가 고정한 blob 은 머리말 주석만 다르다

## 이 PR 의 게이트

마지막 HEAD 의 게이트 결과는 verifier 와 PR 조치 코멘트가 정본이다. 문서 PR 이라 로컬에서는 위 셸 검사만 돌렸고 전건의 증인은 CI 의 job 들이다.
