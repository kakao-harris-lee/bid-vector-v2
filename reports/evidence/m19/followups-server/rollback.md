# M19 / followups-server — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `93a84e6a1d43fde3238779b013f075d6262dc75a` 다(#288 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `2da5cc287f288943e928705c08bb99d51f2a8839`** — 마지막 산출물 커밋 **뒤에 온 main 병합 커밋**이다(실측 자리는 그 병합 커밋이다). 그 뒤의 커밋은
`reports/evidence/m19/followups-server/` 아래뿐이고 그 디렉터리는 **원천에 없는 신설**이다(원천의
`ls-tree -- reports/evidence/m19/followups-server/` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `cec7fc81c` → 위 원천)** — 고친 파일 10 의 blob 이 두 커밋에서 같은가:
  **둘이 다르다**(capability map 과 운영 runbook — main 이 같은 문서의 다른 자리를 고쳤다). 규율대로 **새 원천 기준으로
  다시 셌고** 아래 수와 트리 동일성이 그 실측이다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **10** · 신설 **4**(이 evidence 의
  문서 넷) · 삭제·이름 변경 **0**.
- **되돌리면 무엇이 돌아오는가** — 출하 코드는 공고 투영 질의의 바깥 별칭 하나다(문장의 뜻이 같다 — 어느 쪽에서도 같은
  행을 낸다). 나머지는 test 와 산문이다: 되돌리면 그 증인들과 runbook 의 고친 문장이 사라진다. 마이그레이션 · 스키마 ·
  저장된 자료 · 운영 스크립트에 닿는 것이 없다. **머지 뒤에 되돌리는 길은 PR revert** 다.

## 복원 — 고친 파일 10

```bash
git restore --source=93a84e6a1d43fde3238779b013f075d6262dc75a --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/bidding/BiddingSql.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/NoticeProjectionQueryTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementCandidateCensusParityTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/MigrationLockTimeoutTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/qualification/JdbcRequirementStoreTest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionE2ETest.kt \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  ml-engine/tests/app/_verdict_baseline.py \
  ml-engine/tests/app/test_backtest_verdict_baseline.py
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  reports/evidence/m19/followups-server
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **10** 복원 · 신설 디렉터리 삭제(문서 **4**) |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`d3e8a8f3869b99c34acbc221c2a58c6a00151348`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/followups-server/` 아래의 — 원천에 없는 — 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.
