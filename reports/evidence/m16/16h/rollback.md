# M16 / 16H-1 — rollback 실측

실측 HEAD: `5a3c80a1c` — **main 병합 커밋**이다. 이 slice 의 마지막 산출물 커밋(`57b3556c5`) 뒤에 main 병합이
오므로 실측 자리는 그 병합이다. evidence 커밋은 언제나 이 뒤에 오므로 판정 SHA 와 같을 수 없다. 대조해야 하는 것은
**그 사이에 되돌림 대상이 움직였는가**다: `git diff --name-only 5a3c80a1c..<판정 SHA> -- <아래 목록의 경로들>` 이
빈 출력이면 유효하다. 이 slice 가 그 뒤에 만지는 것은 `reports/evidence/m16/16h/` 아래 파일뿐이고, 그것들은
**복원 원천에 없는 신설 파일**이다. 실측 자리가 병합 커밋 자체이므로 `git rev-list --merges 5a3c80a1c..<판정 SHA>`
도 빈 출력이다.

## 되돌리는 명령

이 PR 은 아직 main 에 머지되지 않았다 — 범위 revert 가 아니라 in_scope 경로 한정 복원이다. 다만 이 브랜치가
main 을 두 번 병합했으므로 복원 원천은 착수 base 가 아니라 **나중 병합이 가져온 그 커밋**이다(움직이는
`origin/main` 이 아니라 고정 SHA).

```
git restore --source=7f18ecafc26f61ba5b4ab370b02a433a8bcd6d9a --staged --worktree -- \
  milestone-16.md reports/evidence/m16/16h/ \
  ml-engine/src/ml_engine/evaluation/backtest/ ml-engine/src/ml_engine/app/ \
  ml-engine/tests/ ml-engine/pyproject.toml ml-engine/tools/
```

원천을 옮겼으므로 단언 넷을 잰다(실측 로그에 그대로 있다).

| 단언 | 잰 것 | 결과 |
| --- | --- | --- |
| ⓐ | 원천이 실측 HEAD 의 조상인가(`merge-base --is-ancestor`) | exit 0 |
| ⓑ | 원천이 이 slice 의 **첫 산출물 커밋**을 담지 않는가 | 담지 않는다(조상 아님) |
| ⓒ | 복원 대상 blob 이 착수 base 와 새 원천에서 같은가 | 다름 계수 0 (24 경로 전수 · 신설 18 은 양쪽에서 부재) |
| ⓓ | main 이 복원 pathspec 안에 파일을 더하거나 고쳤는가(`git diff --name-only <착수 base>..<원천> -- <pathspec>`) | 빈 출력 (0 줄) |

ⓒ 가 전수 0 이므로 복원 결과는 착수 base 로 복원한 것과 **같은 트리**다 — 아래 ②~⑥ 의 수가 원천을 옮기기 전과
같은 사유다. ⓓ 는 그 반대 방향을 닫는다: 복원 pathspec 은 디렉터리째라 **내가 만들지 않은 파일**도 담을 수 있고,
착수 base 와 원천 사이에 main 이 그 안에 파일을 더했다면 그 파일은 목록에 없이 복원에 쓸려 간다. 창 자체가 비어서
0 이 된 것이 아니라는 대조도 같이 잰다 — 같은 창을 **경로 한정 없이** 세면 12 줄이다.

원천을 `435c300ff` 에서 `7f18ecafc` 로 옮긴 뒤 ⓒ 를 다시 쟀고(셋째 단언) 다름 계수는 그대로 0 이다.

머지 뒤라면 그 PR 의 머지 커밋 revert 다. 운영에는 되돌릴 것이 없다 — 출하 경로는 무변경이고 측정 CLI 는 손으로만
돈다(unit · timer · 운영 스크립트에 들어가지 않는다).

## 되돌리는 목록 (기계 산출)

`git diff --name-status 7f18ecafc..5a3c80a1c -- <위 경로들>` 의 출력이다. 원천이나 실측 자리가 움직일 때마다
**양끝을 옮겨** 다시 산출하고 앞 목록과 `comm` 으로 맞댄다(앞 목록만 0 · 새 목록만 0 — 두 번째 병합이 가져온 둘은
`ml-engine` 밖의 문서라 이 목록에 들어오지 않는다). in_scope **밖** 변경은 0 이다(전체 24 · in_scope 24).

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

`milestone-16.md` 는 공유 파일이고 이 slice 가 고친 것은 16H 절뿐이다. 복원 원천이 병합한 main 커밋이므로 그
커밋까지의 남의 줄은 그대로 남고, 「남의 줄 보존」은 ③ 의 빈 diff 와 트리 동일성이 든다.

## 실측 (버릴 clone)

`/tmp` 에 `--no-hardlinks` clone 을 만들어 실측 HEAD 를 체크아웃하고 위 명령을 돌렸다. 공유 작업 트리에서는
돌리지 않는다.

| 걸음 | 잰 것 | 결과 |
| --- | --- | --- |
| ① | 명령 종료 코드 | 0 |
| ② | `git status --porcelain` 의 표지 수 | `D` 18 · `M` 6 (= 목록의 18 + 6) |
| ③ | `git diff <원천> -- <위 경로들>` | 빈 출력 (0 줄) |
| ④ | `uv run mypy --strict src/ml_engine` | 0 — 112 source files (slice 전의 수) |
| ⑤ | `uv run python -m pytest tests -q` | 0 — 1870 passed (504.88s) |
| ⑥ | `ruff check --no-cache` · `ruff format --check` · `lint-imports` · `design_ratchet --check` | 전부 0 — 계약 9 KEPT · 래칫 위반 0 |

⑤ 의 1870 은 **16G 종결 시점의 수와 같다** — 이 slice 가 더한 test 146 건이 전부 사라진 뒤의 수이고, 그래서
「내 표지 0」이 계수로도 선다(2016 − 146 = 1870). ⑥ 은 초록이므로 보완 경로를 탈 일이 없었다. 갈음은 종료 코드가
아니라 **트리 동일성**이다 — 복원 뒤 `write-tree` 가 원천의 `^{tree}` 와 같다(둘 다
`998df72bdc34fbab2fe3ff4a63e410afb0cf6441`). ④ ~ ⑥ 은 **이번에 복원한 트리에서 실제로** 돌렸다 — 앞 원천으로 복원한
트리와 이번 트리는 두 번째 병합이 가져온 문서 둘만큼 다르므로 앞 수를 옮겨 적지 않는다.
