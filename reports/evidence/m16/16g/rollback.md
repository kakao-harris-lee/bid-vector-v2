# M16 / 16G-1 — rollback

실측 HEAD: `425bbc251` (이 slice 의 **마지막 산출물 커밋** · main 병합 뒤). 복원 원천: **`fc10ffe7a`** (병합한
main 커밋 · 고정 SHA — 움직이는 `origin/main` 을 쓰지 않는다).

되돌림은 range revert 가 아니라 **in_scope 경로 한정 복원**이다. 복원 목록은 손으로 적지 않고 기계로 산출하고,
양끝을 함께 옮긴다.

```
git diff --name-only fc10ffe7a..425bbc251
git restore --source=fc10ffe7a --staged --worktree -- <그 목록의 경로들을 개별 인자로>
```

## 복원 목록 (22 경로 · `git diff --name-status` 그대로)

신설 13(복원하면 사라진다) · 수정 9(복원하면 원천 판으로 돌아간다).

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
A  reports/evidence/m16/16g/rollback.md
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

착수 base(`428164a74`) 기준 목록과 `comm` 으로 대조했다 — 앞 목록에만 있는 경로 **0**, 새 목록에만 있는 경로는
`reports/evidence/m16/16g/rollback.md` **하나**(이 파일 자신 · 앞 목록을 낸 커밋에는 아직 없었다). 계약 갱신 ③ 은
`scope.md` 안이라 경로를 늘리지 않는다. 즉 **원천을 main 쪽으로 옮겨도 되돌릴 대상 집합은 같다**.

이 파일 자신과 같은 커밋의 `commands.md` 갱신은 목록 **뒤에** 온다 — 자기를 담은 커밋을 가리키지 않기 위해서다.

## 실행 전 단언 셋 (버릴 clone · `git -C` · 판정 worktree 에서 복원 명령을 돌리지 않는다)

| 단언 | 결과 |
| --- | --- |
| ① 원천이 실측 HEAD 의 조상인가 | `merge-base --is-ancestor` exit 0 |
| ② 원천이 이 slice 의 **첫 산출물 커밋**을 담지 않는가 | 담지 않는다(그 커밋은 원천의 조상이 아니다) |
| ③ 복원 대상 blob 이 두 원천(`428164a74` · `fc10ffe7a`)에서 같은가 | 목록 22 경로 전수에서 **다름 0**(양쪽에 없는 신설 경로는 둘 다 부재로 같다). 원천을 바꾼 것이 복원 결과를 바꾸지 않는다 |

## 실측

복원 **전** `git status --porcelain` 이 빈 것을 확인한 뒤 위 두 줄을 돌렸다.

| 확인 | 결과 |
| --- | --- |
| ① 복원 명령 exit | 0 |
| ② porcelain 계수 | `D` 13 · `M` 9 (복원 목록의 신설/수정 수와 같다) |
| ③ `git diff fc10ffe7a -- <목록>` | 빈 출력 |
| ④⑤⑥ compile · test · 게이트 | **트리 동일성으로 갈음** — `git write-tree` == `git rev-parse fc10ffe7a^{tree}`(`8a50db4df7…` 두 자리에서 같은 해시). 트리가 글자 하나까지 원천과 같으므로 그 트리의 CI 가 그대로 증인이다 |

갈음은 「HEAD 가 초록이다」가 아니라 **트리가 같다**로만 한다. 같지 않았다면 갈음하지 않고 남은 차이를 적었을 것이다.

이력 가운데 병합은 **하나뿐**이고 손 해소 줄이 없다 — `git diff-tree --cc 9952f4faf` 가 빈 출력(커밋 줄만)이고
부모는 둘이다.
「병합 커밋의 충돌 해소 줄이 `--no-merges` 목록 밖에 남는」 함정이 이 자리에는 없다.

## 전제와 예외

- **main 에 이 slice 가 없다.** 원천 `fc10ffe7a` 는 이 slice 의 첫 산출물 커밋을 담지 않는다(단언 ②). 위 복원은
  **머지 전** 절차다 — 머지 뒤에 되돌릴 일이 생기면 이 복원이 아니라 **그 PR 머지 커밋의 revert** 다.
- **실측 HEAD 와 판정 SHA 사이**: 둘 사이에서 나온 경로가 모두 **원천에 없는 신설 파일**이면 이 실측은 유효하다
  (evidence 커밋은 언제나 산출물 뒤에 온다). 열거와 「원천 부재」 확인은 검증자가 한다.
- **공유 문서 하나** — `milestone-16.md` 는 원천에도 있는 파일이고, 이 slice 의 착수 커밋이 16G 의 계약과 함께
  **16F 의 운영자 결정 등재**를 같은 커밋에 담았다. 위 복원은 그 문단도 원천 판으로 되돌리므로, 되돌린 뒤 16F 의
  결정 등재를 **다시 등재**해야 한다(이 slice 의 것이 아닌 유일한 줄 묶음이다). 그 밖의 21 경로에는 남의 표지가
  없다.
- 정책 파일(`ml-engine/policy/**`)과 `reports/evidence/m16/16f/**` 는 이 slice 가 만지지 않았다 — 복원 목록에
  없는 것이 그 증거다.
