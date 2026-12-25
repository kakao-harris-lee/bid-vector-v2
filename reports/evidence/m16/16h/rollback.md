# M16 / 16H-1 — rollback 실측

실측 HEAD: `1a4d1b565` — 이 slice 의 마지막 산출물 커밋이다. evidence 커밋은 언제나 이 뒤에 오므로 판정 SHA 와
같을 수 없다. 대조해야 하는 것은 **그 사이에 되돌림 대상이 움직였는가**다:
`git diff --name-only 1a4d1b565..<판정 SHA> -- <아래 목록의 경로들>` 이 빈 출력이면 유효하다. 이 slice 가
그 뒤에 만지는 것은 `reports/evidence/m16/16h/` 아래 파일뿐이고, 그것들은 **착수 base 에 없는 신설 파일**이다.

## 되돌리는 명령

머지 전이다. 범위 revert 가 아니라 in_scope 경로 한정 복원이다.

```
git restore --source=78358ddc5b3e05300bbe8886c577ac59b3504e10 --staged --worktree -- \
  milestone-16.md reports/evidence/m16/16h/ \
  ml-engine/src/ml_engine/evaluation/backtest/ ml-engine/src/ml_engine/app/ \
  ml-engine/tests/ ml-engine/pyproject.toml ml-engine/tools/
```

머지 뒤라면 그 PR 의 머지 커밋 revert 다. 운영에는 되돌릴 것이 없다 — 출하 경로는 무변경이고 측정 CLI 는 손으로만
돈다(unit · timer · 운영 스크립트에 들어가지 않는다).

## 되돌리는 목록 (기계 산출)

`git diff --name-status 78358ddc5..1a4d1b565 -- <위 경로들>` 의 출력이다. 라운드마다 다시 산출한다.

- `M` 여섯: `milestone-16.md` · `ml-engine/pyproject.toml` ·
  `ml-engine/src/ml_engine/app/fit_diagnosis_cli.py` ·
  `ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis_prices.py` ·
  `ml-engine/tests/evaluation/test_evaluation_no_stray_numeric_literals.py` ·
  `ml-engine/tests/gates/test_job_store_assembly_boundary.py`
- `A` 열여덟: `reports/evidence/m16/16h/{scope,commands,rollback}.md` ·
  `ml-engine/src/ml_engine/app/fit_diagnosis_inputs.py` ·
  `ml-engine/src/ml_engine/app/fit_diagnosis_placement_cli.py` ·
  `ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis_placement{,_buckets,_candidates,_comparison,_constants,_grids,_group,_metrics,_misfits,_references,_synthetic}.py` ·
  `ml-engine/tests/app/test_fit_diagnosis_placement_cli.py` ·
  `ml-engine/tests/evaluation/test_fit_diagnosis_placement.py`

`milestone-16.md` 는 공유 파일이고 이 slice 가 고친 것은 16H 절뿐이다. 머지 전이므로 복원 원천은 착수 base 이고,
그때 「남의 줄 보존」은 ③ 의 빈 diff 가 든다(base 와 글자 하나까지 같다 = 남의 줄도 base 그대로다).

## 실측 (버릴 clone)

`/tmp` 에 `--no-hardlinks` clone 을 만들어 `1a4d1b565` 를 체크아웃하고 위 명령을 돌렸다. 공유 작업 트리에서는
돌리지 않는다.

| 걸음 | 잰 것 | 결과 |
| --- | --- | --- |
| ① | 명령 종료 코드 | 0 |
| ② | `git status --porcelain` 의 표지 수 | `D` 18 · `M` 6 (= 목록의 18 + 6) |
| ③ | `git diff <base> -- <위 경로들>` | 빈 출력 (0 줄) |
| ④ | `uv run mypy --strict src/ml_engine` | 0 — 112 source files (slice 전의 수) |
| ⑤ | `uv run python -m pytest tests -q` | 0 — 1870 passed (612.39s) |
| ⑥ | `ruff check --no-cache` · `ruff format --check` · `lint-imports` · `design_ratchet --check` | 전부 0 — 계약 9 KEPT · 래칫 위반 0 |

⑤ 의 1870 은 **16G 종결 시점의 수와 같다** — 이 slice 가 더한 test 129 건이 전부 사라진 뒤의 수이고, 그래서
「내 표지 0」이 계수로도 선다(1999 − 129 = 1870). ⑥ 은 초록이므로 보완 경로를 탈 일이 없었다.

복원 원천을 바꾸는 일이 생기면(머지 뒤) 셋째 단언을 다시 잰다 — 복원 대상 blob 이 착수 base 와 새 원천에서
같은가이고, 다르면 새 원천 기준으로 ②~⑥ 을 다시 센다.
