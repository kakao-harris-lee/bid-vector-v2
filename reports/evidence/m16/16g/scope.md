# M16 / 16G — 적합도 거부의 까닭 조사

지위: 초안 — 확인은 PR 에서. 무엇을 재고 무엇을 하지 않는지의 정본은 `milestone-16.md` 「16G 의 계약 (2026-12-24)」
이다(G-1 ~ G-10 · H-1 ~ H-4 · 「읽는 법」 · 완료 조건). 이 파일은 그 계약의 slice 경계만 든다.

```yaml
milestone: M16
slice: 16g
base_sha: 428164a74412726fba92f1fe14bdd8e2b6d20d4b
head_sha: <리뷰 요청 시점에 PR 이 든다>
in_scope:
  - milestone-16.md                                  # 운영자 결정 등재 · 16G 계약 절
  - reports/evidence/m16/16g/
  - ml-engine/src/ml_engine/evaluation/backtest/     # 진단 모듈 신설 · 판 술어를 한 자리로 뽑는 거동 0 추출
  - ml-engine/src/ml_engine/app/                     # 진단 CLI 하나
  - ml-engine/tests/
  - ml-engine/pyproject.toml                         # import 계약 · 진입점이 필요할 때만
  - ml-engine/tools/                                 # 설계 래칫 등재가 필요할 때만
out_of_scope:
  - 채점의 거동 — `run_strategy_backtest` 의 결과 · 판정 JSON 의 꼴 · 정책 파일(`ml-engine/policy/**`)
  - reports/evidence/m16/16f/ — 판정 보고와 실행 기록은 고치지 않는다
  - Kotlin 출하 코드 · 운영 스크립트 · runbook
  - 조달청 호출 · 운영 DB · 추출 다시 — 0
acceptance_commands:
  - CI 의 Python `ml-engine` job 이 도는 명령 그대로(로컬에서도 같은 명령)
  - CI 의 Kotlin `check` job(evidence 를 쓰므로 — 전건의 증인은 CI, 로컬은 `leakPatternGate`)
rollback: 머지 전 — in_scope 경로를 base 로 `git restore --source=<base> --staged --worktree --`. 머지 뒤 — 그 PR 의 머지 커밋 revert. 운영에는 되돌릴 것이 없다(출하 경로 무변경 · 진단 CLI 는 손으로만 돈다).
```

## 걸음과 PR

- **16G-1**(이 브랜치): 계약 커밋 → 진단 도구와 test. 합성 자료만 쓴다. 실제 스냅숏을 읽지 않는다.
- **16G-2**(다음 브랜치): 16G-1 이 머지된 커밋에서 실제 스냅숏에 돌리고 `findings.md` 를 쓴다. 집계 JSON 은 저장소
  밖에 둔다.

## 계약이 실행보다 앞선다는 것

재는 목록(G-1 ~ G-10)과 「읽는 법」은 진단을 한 번도 돌리지 않은 채로 썼고, 이 계약 커밋을 도구보다 먼저 origin 에
올린다. 이 계약을 쓸 때 알고 있던 실제 자료의 수는 판정 보고(`reports/evidence/m16/16f/verdict.md`)에 적힌 것이
전부다 — 주 판과 민감도 a 의 적합도 값 · 넓은 범위 공고의 몫 · 제외 사유별 수.

## 하네스 레인 변경

없음(`git log --oneline 428164a74..HEAD -- CLAUDE.md .claude/` 0 줄).

## 알려진 제한

- 탐색 분석이다. 군 여럿을 함께 보므로 낱낱의 통계량을 문턱 판정으로 읽을 수 없다 — 계약의 「하지 않는 것」.
- 모집단은 승인 표본이다. 제외된 행(2,166)이 어긋남과 닿는지는 이 조사가 보지 않는다.
- 16G-2 의 실행은 저장소 밖 파일(`/var/lib/bidvector-v2-snapshots/opening` · 판정 JSON)을 읽는다 — CI 는 그 실행을
  재현하지 못한다. 실행 기록이 지문과 명령을 든다.
