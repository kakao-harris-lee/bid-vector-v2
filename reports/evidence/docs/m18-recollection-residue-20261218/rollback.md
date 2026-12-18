# rollback — 원천 main `3dbb211814809537cb984c44689aba30f83a72ea`(머지 전)

`git restore --source=<원천> --staged --worktree -- milestone-18.md docs/discovery/capability-map.md` 뒤 신설 둘(조사 질의 파일 · 이 evidence 디렉터리) 삭제.
목록(`git diff --name-status <원천>`): `M` 문서 둘 · `A` 조사 질의 · `A` evidence. 버릴 clone 실측: 두 명령 exit 0 · 원천 대비 색인 diff 빈 출력 · 트리 해시 == 원천의 트리 · 그 사이 병합 0. 실측 HEAD: `c85298f3b`(리뷰 r2 뒤의 마지막 산출물 커밋 — 그 뒤는 evidence 뿐).
머지 뒤의 되돌림은 PR revert 다. 질의가 운영에 남긴 것은 없다(읽기 전용).
