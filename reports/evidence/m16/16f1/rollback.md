# M16 / 16f1 — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `2a6c7502e9a6cebec3927077a0807f5ba6cf83cf` 다(#283 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `d26629252a31c89be0d58cba647aba276e791333`** — 마지막 산출물 커밋 **뒤에 온 main 병합 커밋**이다(실측 자리는 그 병합 커밋이다). 그 뒤의 커밋은
`reports/evidence/m16/16f1/` 아래뿐이고 그 디렉터리는 **원천에 없는 신설**이다(원천의
`ls-tree -- reports/evidence/m16/16f1/` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `2c901299c` → 위 원천)** — 고친 파일 16 의 blob 이 두 커밋에서
  같은가: `git diff --name-only <착수 base> <원천> -- <고친 파일들>` 이 **빈 출력**이다(그 사이 main 이 움직인
  것은 다른 slice 의 화면 · 건 응답 · 요건 수집이고 이 목록 밖이다).
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **16** · 신설 **13**
  (그 가운데 넷이 이 evidence 다) · 삭제·이름 변경 **0**.
- 운영에 되돌릴 것이 없다 — 채점 CLI 는 운영에서 돈 적이 없고 이 slice 는 운영에 닿지 않았다. **머지 뒤에 되돌리는 길은
  PR revert** 다. 판정 JSON 의 형식 version 이 오른 채로 낸 판정 파일이 생긴 뒤라면(16F-3) 되돌린 코드는 그 파일을 읽지
  않는다 — 저장소에 판정 JSON 을 읽는 코드가 없다.

## 복원 — 고친 파일 16

```bash
git restore --source=2a6c7502e9a6cebec3927077a0807f5ba6cf83cf --staged --worktree -- \
  docs/runbook/m6-6g-real-collection.md \
  ml-engine/src/ml_engine/app/backtest_cli.py \
  ml-engine/src/ml_engine/app/backtest_job.py \
  ml-engine/src/ml_engine/evaluation/backtest/observations.py \
  ml-engine/src/ml_engine/evaluation/backtest/records.py \
  ml-engine/src/ml_engine/evaluation/backtest/report.py \
  ml-engine/src/ml_engine/evaluation/backtest/run.py \
  ml-engine/src/ml_engine/evaluation/backtest/snapshot.py \
  ml-engine/tests/app/test_backtest_cli.py \
  ml-engine/tests/app/test_backtest_golden.py \
  ml-engine/tests/app/test_backtest_job.py \
  ml-engine/tests/app/test_backtest_policy_sensitivity.py \
  ml-engine/tests/evaluation/_backtest_support.py \
  ml-engine/tests/evaluation/test_backtest_sample_scope.py \
  ml-engine/tests/evaluation/test_backtest_snapshot.py \
  ml-engine/tests/evaluation/test_backtest_verdict.py
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  ml-engine/src/ml_engine/evaluation/backtest/combine.py \
  ml-engine/tests/app/_verdict_baseline.py \
  ml-engine/tests/app/fixtures/verdict-baseline/README.md \
  ml-engine/tests/app/fixtures/verdict-baseline/backtest-policy.yaml \
  ml-engine/tests/app/fixtures/verdict-baseline/inference-policy.yaml \
  ml-engine/tests/app/fixtures/verdict-baseline/verdict.json \
  ml-engine/tests/app/test_backtest_multi_snapshot.py \
  ml-engine/tests/app/test_backtest_verdict_baseline.py \
  ml-engine/tests/evaluation/test_backtest_combine.py \
  reports/evidence/m16/16f1
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **16** 복원 · 신설 **13** 삭제 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`2e64628aae06837d54b84d7b412d53f56c17cf82`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m16/16f1/` 아래의 신설 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.
