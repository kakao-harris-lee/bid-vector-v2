# rollback — 원천 main `8d096a4d5aecbd10474f42b3d04a80a5a5c206e6`(착수 base · 이 slice 의 커밋을 담지 않는다) · 머지 뒤에는 PR revert

`git restore --source=8d096a4d5aecbd10474f42b3d04a80a5a5c206e6 --staged --worktree -- web/src/screens/WorksheetRecord.tsx web/src/screens/WorksheetScreen.test.tsx docs/runbook/m17-17h-handoff-link-check.md docs/discovery/capability-map.md milestone-17.md`
`git rm -q -r reports/evidence/m17/17h-device-check`

실측 HEAD: `1de0e470fd14eb883733785f781d2686efc6c239`(마지막 산출물 커밋 · 버릴 clone): 두 명령 exit 0 · 바뀐 파일 **여섯**(M 다섯 ·
D 하나)이 되돌림 목록과 같고 · **되돌린 트리 해시 == 원천의 트리 해시** · 원천 대비 남은 diff 빈 출력 · 내 표지(안내 줄의
표지 · 닫힘 표지) 0 · 이웃 행(`OPEN-17H-HANDOFF-URL-SOURCE`) 보존. 목록은 `git diff --name-status <원천>..<실측 HEAD>` 의
기계 산출이다. 실측 HEAD 뒤의 커밋이 만지는 되돌림 대상은 전부 원천에 없는 신설 파일이다.

**되돌리면** 화면의 안내 한 줄이 사라지고 문서 셋이 「기기 확인은 아직」으로 돌아간다 — 운영자의 확인 자체는 되돌려지지
않는다. 공유 문서 둘(`capability-map.md` · `milestone-17.md`)은 머지 전이라 고정 SHA 에서 복원한다. 그 사이 main 이 그
둘을 고치면 원천을 그 main 커밋으로 바꾸고 다시 잰다.
