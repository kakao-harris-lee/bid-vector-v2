# rollback — 원천 main `43cb6feda6b9f1152af7c6e0360231bc4f12f2de`(병합한 고정 SHA · 첫 산출물 커밋 `79131f9a7` 는 그 조상이 아니다)

머지 뒤의 되돌림은 PR revert 다. 머지 전에는:

```bash
git restore --source=43cb6feda6b9f1152af7c6e0360231bc4f12f2de --staged --worktree -- \
  .github/workflows/ci.yml docs/runbook/m6-6e-operations.md tools/prod-release.sh docs/harness/change-history.md \
  tools/workflow-step-refs-check.sh
git rm -q -r .github/workflows/vuln-scan.yml tools/vuln-scan-workflow-check.sh tools/vuln-scan-workflow-contract.py \
  reports/evidence/chore/vuln-scan-off-pr-path-20261217
```

목록은 `git diff --name-status <원천>..HEAD` 의 기계 산출이다(M 다섯 · A 는 새 파일 셋과 이 evidence 디렉터리).
원천을 앞 판(`436f6a16d`)에서 옮겼다 — M 다섯의 blob 은 두 원천에서 같다(`git diff --name-only` 빈 출력).

실측 HEAD: `5e1ec50586f84ae09439d44a94488e6bafd938b6`(새 main 을 병합한 커밋 · 마지막 산출물 커밋 `00c356032` 뒤 · 버릴 clone):
두 명령 exit 0 · 원천 대비 diff 빈 출력 · **트리 해시 == 원천의 트리**(컴파일 · test · 게이트는 원천과 같다 — 트리 동일성으로
갈음) · 남의 줄 보존(PR #272 · #273 의 runbook 문장 · 이력 표의 행 수가 원천과 같다) · 되돌린 트리에서 워크플로 게이트 셋 exit 0.

**실측 HEAD 뒤에 오는 커밋이 만지는 되돌림 대상은 전부 원천에 없는 신설 파일이다**(이 evidence 디렉터리 — `git rm` 쪽).

되돌리면 스캔은 `container` job 으로 돌아온다(필수 경로) — 스캔의 문턱 · allowlist · release 게이트는 이 변경이 건드리지 않았다.
