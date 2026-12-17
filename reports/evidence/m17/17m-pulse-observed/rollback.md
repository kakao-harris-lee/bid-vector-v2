# rollback — 원천 main `436f6a16d13de73b26e6937319cab6abed1b5b70`(병합한 고정 SHA · runbook 은 공유 파일이라 착수 base 가 아니라 여기서 복원한다)
`git restore --source=<원천> --staged --worktree -- tools/pulse-workflow-contract.py docs/runbook/m7-7f-production.md .github/workflows/pulse.yml deploy/nginx/zz-bidvector_kr.conf.template milestone-17.md milestone-18.md`
`git rm -q -r reports/evidence/m17/17m-pulse-observed`
버릴 clone 실측(실측 HEAD: `79fb29ea9217b61c2e0cddb72bd1bad63aa39591` — 마지막 산출물 커밋): 두 명령 exit 0 · 원천 대비 diff 빈 출력 · 트리 해시 == 원천의 트리 · runbook 에 PR #272 의 소절이 남는다(남의 줄 보존).
