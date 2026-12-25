# docs — 재수집이 남긴 것을 한 주 뒤 다시 잰 수를 적는다(M18 완료 조건 5 · 7)

2026-12-18 의 문서가 「한 주 뒤 같은 질의로 다시 잰다」로 남긴 걸음이다(운영자 승인 2026-12-22 — 읽기 전용 조회).
같은 질의를 2026-12-24 · 2026-12-25 에 한 번씩 돌렸고, 그 수를 `milestone-18.md` 와 정본 OPEN 두 행에 적는다.

```yaml
base_sha: 26c391cdd207fa884941ade1304d51c4887707a4   # main
in_scope:
  - milestone-18.md                    # 「다시 잰 것」 문단 신설 · 판정 표 5 · 7 행 · 조건 5 문단 · 걸음 문단 · OPEN 색인 한 행
  - docs/discovery/capability-map.md   # OPEN 두 행에 다시 잰 수 한 문장씩
  - reports/evidence/docs/m18-recollection-residue-recheck-20261225/
out_of_scope:
  - 조사 질의 파일(12-18 의 것 그대로 돌렸다) · 판정 표의 판정 칸 · OPEN 의 처분 · 2026-12-18 의 evidence · runbook
acceptance_commands:
  - bash tools/census/run-readonly.sh tools/census/recollection-residue-census.sql   # 운영 · 읽기 전용 — 팀장이 돈다
  - CI 의 Kotlin `check` job(`leakPatternGate`)
rollback: 머지 전에는 브랜치를 버린다 · 머지 뒤에는 PR revert. 질의가 운영에 남긴 것은 없다(읽기 전용)
```

결정: 두 OPEN 은 닫지 않는다 — 남은 수로 어떻게 할지는 운영자가 정한다 · 날이 다른 두 읽기의 마감 띠를 같은 행의
것으로 맞대지 않는다(띠는 재는 때를 기준으로 갈린다) · 행이 어떻게 줄었는지는 적지 않는다(질의는 수만 낸다).
하네스 레인 변경: 없음.
