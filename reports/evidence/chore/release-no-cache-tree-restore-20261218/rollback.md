# rollback — 원천 main `ca535f53f5ae489b41e4de3df45bdaa8369b48a0`(착수 base · 병합 없음) · 머지 뒤에는 PR revert

`git restore --source=ca535f53f5ae489b41e4de3df45bdaa8369b48a0 --staged --worktree -- tools/prod-release.sh tools/prod-guards-check.sh docs/runbook/m7-7f-production.md config/quality/runbook-prod-path-lines.txt docker/web.Dockerfile docker/proxy.Dockerfile`
`git rm -q -r reports/evidence/chore/release-no-cache-tree-restore-20261218`

실측 HEAD: `1d2aa7d22862097923402ae563643621a2f692d7`(마지막 산출물 커밋 — 리뷰 반영 · 버릴 clone): 두 명령 exit 0 · **트리 해시 == 원천의 트리**
(목록은 `git diff --name-status` 의 기계 산출 — M 여섯 · A 는 이 디렉터리). 실측 HEAD 뒤의 커밋이 만지는 되돌림 대상은 전부
원천에 없는 신설 파일이다. **되돌리면 release 가 다시 캐시로 짓고**(#276 의 하한이 그 한 건은 계속 막는다) 실패한 뒤의 안내가 사라진다.
운영에는 반입한 release 의 스크립트가 서 있으므로, 되돌림이 운영에 닿는 것은 다음 반입부터다.
