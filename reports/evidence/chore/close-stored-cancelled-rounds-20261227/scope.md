# scope — chore/close-stored-cancelled-rounds-20261227

```yaml
milestone: M18 (종결 뒤의 운영 걸음)
slice: chore/close-stored-cancelled-rounds-20261227
base_sha: 2a4dbabc3e6cdb24caf4e4c17221e1fc4f82e349
head_sha: <리뷰 요청 시점에 PR 이 든다>
in_scope:
  - milestone-18.md                    # 「사각을 잰 읽기」와 판정 표 · 「운영자가 볼 OPEN」의 그 행
  - milestone-19.md                    # 그 OPEN 을 든 세 자리
  - docs/runbook/m7-7f-production.md   # §14.7b 의 산문(코드 블록은 건드리지 않는다)
  - docs/discovery/capability-map.md   # 그 OPEN 의 행 · 그것을 가리키는 닫힌 행 · 18D 의 행
  - reports/evidence/chore/close-stored-cancelled-rounds-20261227/
out_of_scope:
  - 코드 · 질의 · 설정 · unit — 한 줄도 고치지 않는다
  - `OPEN-18D-STALE-ROWS-WITHOUT-FACTS` 의 종결 — 열어 둔다
  - 완료 조건 5 의 판정 낱말 — 운영자의 답이 닿지 않았다(그대로 두고 따로 묻는다)
  - 추가 운영 읽기 · 재수집
acceptance_commands:
  - N/A — 문서 PR 이다. 전건의 증인은 CI 의 job 들이다
rollback: 머지 전에는 브랜치를 버리고 머지 뒤에는 그 PR 의 머지 커밋을 revert 한다. 운영 읽기는 쓰기가 없어 되돌릴 것이 없다
```

## 왜 · 한 일

`milestone-18.md` 의 「일곱 날의 재수집」은 열린 후보의 취소공고 0 이 그 거르기를 지난 후보에서만 센 수라고 적었다. 그 밖의 후보를
`tools/census/recollection-residue-census.sql` 로 한 번 쟀고(읽기 통로 · 쓰기 0 · 조달청 호출 0) 둘 다 0 이라 그 OPEN 을 닫았다. 운영자에게
올린 물음과 답(2026-12-27) · 수 · 판독의 정본은 같은 문서의 「사각을 잰 읽기」다. 출력은 저장소 밖에 둔다.

## 알려진 제한

재지 않은 것은 `milestone-18.md` 「사각을 잰 읽기」의 끝이 든다(한 시각의 단면 · 공백을 걷는 폭 · 공고 종류 칸이 없는 원문 · 열린 후보 밖의 행 ·
운영 화면). 12-25 와 12-27 의 수가 같은 행들에 대한 것인지도 재지 않았다 — 두 읽기는 수만 낸다.

## 하네스 레인 변경

없음 — 이 PR 의 range 에 `CLAUDE.md` · `.claude/` 를 만진 커밋이 없다.
