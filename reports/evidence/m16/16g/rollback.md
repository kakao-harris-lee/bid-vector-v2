# M16 / 16G-1 — rollback

실측 HEAD: `3e3f515a7` (산출물 마지막 커밋). 착수 base: `428164a74`.

되돌림은 range revert 가 아니라 **in_scope 경로 한정 복원**이다. 복원 목록은 손으로 적지 않고 기계로 산출한다.

```
git diff --name-only 428164a74..3e3f515a7
git restore --source=428164a74 --staged --worktree -- <그 목록의 경로들을 개별 인자로>
```

## 복원 목록 (21 경로 · `git diff --name-status` 그대로)

신설 12(복원하면 사라진다) · 수정 9(복원하면 base 판으로 돌아간다).

```
A  ml-engine/src/ml_engine/app/fit_diagnosis_cli.py
A  ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis.py
A  ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis_axes.py
A  ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis_positions.py
A  ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis_prices.py
A  ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis_reproduction.py
A  ml-engine/src/ml_engine/evaluation/backtest/fit_diagnosis_windows.py
A  ml-engine/src/ml_engine/evaluation/backtest/variants.py
A  ml-engine/tests/app/test_fit_diagnosis_cli.py
A  ml-engine/tests/evaluation/test_fit_diagnosis.py
A  reports/evidence/m16/16g/commands.md
A  reports/evidence/m16/16g/scope.md
M  milestone-16.md
M  ml-engine/pyproject.toml
M  ml-engine/src/ml_engine/evaluation/backtest/exclusions.py
M  ml-engine/src/ml_engine/evaluation/backtest/fit.py
M  ml-engine/src/ml_engine/evaluation/backtest/institution.py
M  ml-engine/src/ml_engine/evaluation/backtest/records.py
M  ml-engine/src/ml_engine/evaluation/backtest/run.py
M  ml-engine/tests/app/test_backtest_policy_sensitivity.py
M  ml-engine/tests/evaluation/test_evaluation_no_stray_numeric_literals.py
```

이 파일 자신과 같은 커밋의 `commands.md` 갱신은 목록 **뒤에** 온다 — 자기를 담은 커밋을 가리키지 않기 위해서다.

## 실측 (버릴 clone)

clone 을 실측 HEAD 로 detach 하고, 복원 **전** `git status --porcelain` 이 빈 것을 확인한 뒤 위 두 줄을 돌렸다.

| 확인 | 결과 |
| --- | --- |
| ① 복원 명령 exit | 0 |
| ② porcelain 계수 | `D` 12 · `M` 9 (복원 목록의 신설/수정 수와 같다) |
| ③ `git diff 428164a74` | 빈 출력 |
| ④⑤⑥ compile · test · 게이트 | **트리 동일성으로 갈음** — `git write-tree` == `git rev-parse 428164a74^{tree}` (`9d23bb7f0a…` 두 자리에서 같은 해시). 트리가 글자 하나까지 base 와 같으므로 base 에서 초록이던 것이 그대로 초록이다 |

갈음은 「HEAD 가 초록이다」가 아니라 **트리가 같다**로만 한다. 같지 않았다면 갈음하지 않고 남은 차이를 적었을 것이다.

## 전제와 예외

- **main 에 이 slice 가 없다.** 복원 원천 `428164a74` 는 이 slice 의 첫 산출물 커밋을 담지 않는다(그 커밋들은 전부
  `428164a74` 뒤에 온다). 머지 뒤에 되돌릴 일이 생기면 이 복원이 아니라 **PR revert** 다.
- **실측 HEAD 와 판정 SHA 사이에 움직인 경로는 전부 원천에 없는 신설 파일이다** — evidence 커밋은 언제나 산출물
  뒤에 오므로 둘은 다르다. 열거와 「원천 부재」 확인은 검증자가 한다.
- **공유 문서 하나** — `milestone-16.md` 는 base 에도 있는 파일이고, 이 slice 의 착수 커밋이 16G 의 계약과 함께
  **16F 의 운영자 결정 등재**를 같은 커밋에 담았다. 위 복원은 그 문단도 base 판으로 되돌리므로, 되돌린 뒤 16F 의
  결정 등재를 **다시 등재**해야 한다(이 slice 의 것이 아닌 유일한 줄 묶음이다). 그 밖의 20 경로에는 남의 표지가
  없다.
- 정책 파일(`ml-engine/policy/**`)과 `reports/evidence/m16/16f/**` 는 이 slice 가 만지지 않았다 — 복원 목록에
  없는 것이 그 증거다.
