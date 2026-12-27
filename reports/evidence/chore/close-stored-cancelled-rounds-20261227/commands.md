# commands — chore/close-stored-cancelled-rounds-20261227

시각은 UTC 다(KST 로는 16:09 ~ 16:10). 수는 출력 파일에서 프로그램으로 뽑았다.

## 2026-12-27T07:09Z — 읽기 전 점검(운영 자리 · 읽기만)

- cmd: `systemctl list-timers 'bidvector-*'` · 도는 unit 수 · 기본 체크아웃의 상태 · 보낼 질의의 blob
- exit: 0
- 핵심 결과: 다음 타이머까지 8 시간 · 도는 unit 0 · 체크아웃은 깨끗한 main `2a4dbabc3` · 실패로 남은 unit 1 은 그날 새벽의 개찰 수집이다(이 읽기와 닿지 않는다 — 그 실패는 `reports/evidence/m19/19e/commands.md` 의 「관측창 — 2026-12-27」 절이 적는다)

## 2026-12-27T07:09Z — 운영 읽기 한 번(읽기 통로)

- cmd: `bash tools/census/run-readonly.sh tools/census/recollection-residue-census.sql`
- exit: 0
- 핵심 결과: 통로가 main `2a4dbabc3` 의 blob 을 고정했고 자세 점검이 ok 다 · `R.asof` 2026-12-27 16:09(KST) · 취소공고 0 행 · 판독되지 않은 원문 0 · 미마스킹 원문이 없는 후보 0 · 관측되지 않은 옛 행 0

- cmd: `git diff --numstat <앞 읽기가 고정한 커밋> HEAD -- tools/census/recollection-residue-census.sql` (2026-12-24 · 2026-12-25 의 두 커밋)
- exit: 0
- 핵심 결과: 둘 다 빈 출력 — 세 읽기가 보낸 blob 이 같다

## 이 PR 의 게이트

마지막 HEAD 의 결과는 verifier 와 PR 조치 코멘트가 정본이다. 로컬에서는 runbook 을 읽는 셸 검사 셋과 `git diff --check` 만 돌렸다. evidence 를
훑는 `leakPatternGate` 는 로컬에서 돌리지 않았다(패턴 파일을 참조하는 grep 으로 더한 줄을 봤다) — 전건의 증인은 CI 의 `check` job 이다.
