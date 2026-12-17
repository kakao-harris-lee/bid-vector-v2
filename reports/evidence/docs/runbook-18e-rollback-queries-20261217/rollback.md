# rollback — 원천 main `fdeebf0216addc49995c9a9dd0f4e7a78098baf9`(머지 전)

`git restore --source=<원천> --staged --worktree -- docs/runbook/m7-7f-production.md` 뒤 신설 둘(SQL 파일 · 이 evidence 디렉터리) 삭제.
목록(`git diff --name-status <원천>`): `M` runbook · `A` SQL 파일 · `A` evidence. 버릴 clone 실측: 두 명령 exit 0 · 원천 대비 diff 빈 출력 · 트리 해시 == 원천의 트리. 실측 HEAD 는 산출물 커밋이다(그 뒤는 evidence 뿐).
