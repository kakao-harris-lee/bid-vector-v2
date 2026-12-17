# rollback — 원천 main `436f6a16d13de73b26e6937319cab6abed1b5b70`(병합한 고정 SHA · 첫 산출물 커밋 `79131f9a7` 는 그 조상이 아니다)

머지 뒤의 되돌림은 PR revert 다. 머지 전에는:

```bash
git restore --source=436f6a16d13de73b26e6937319cab6abed1b5b70 --staged --worktree -- \
  .github/workflows/ci.yml docs/runbook/m6-6e-operations.md tools/prod-release.sh docs/harness/change-history.md
git rm -q -r .github/workflows/vuln-scan.yml tools/vuln-scan-workflow-check.sh tools/vuln-scan-workflow-contract.py \
  reports/evidence/chore/vuln-scan-off-pr-path-20261217
```

목록은 `git diff --name-status <원천>..HEAD` 의 기계 산출이다(M 넷 · A 는 새 파일 셋과 이 evidence 디렉터리).

실측 HEAD: `c183ff71ac14bfe8df3a888ad39d41f6ddb27bd1`(main 을 병합한 커밋 · 버릴 clone): 두 명령 exit 0 · 원천 대비 diff 빈 출력 ·
**트리 해시 == 원천의 트리**(컴파일 · test · 게이트는 원천과 같다 — 트리 동일성으로 갈음) · 남의 줄 보존(PR #272 의 runbook
소절 1 · 이력 표의 행 수가 원천과 같다) · 되돌린 트리에서 워크플로 게이트 셋(step 참조 · 액션 핀 · one-command 등식) exit 0.

되돌리면 스캔은 `container` job 으로 돌아온다(필수 경로) — 스캔의 문턱 · allowlist · release 게이트는 이 변경이 건드리지 않았다.
