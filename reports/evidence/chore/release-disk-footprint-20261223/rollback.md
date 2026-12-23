# rollback — 원천 main `9da40210aff5ba8a436038432cb3dcb1685dd3fd`(착수 base · 이 브랜치에 병합 없음) · 머지 뒤에는 PR revert

`git restore --source=9da40210aff5ba8a436038432cb3dcb1685dd3fd --staged --worktree -- tools/prod-release.sh tools/prod-guards-check.sh docs/runbook/m7-7f-production.md`
`git rm -q -r reports/evidence/chore/release-disk-footprint-20261223`

목록은 `git diff --name-status <원천>..<실측 HEAD>` 의 **기계 산출**이다(M 셋 = 복원 · A 하나 = 삭제).
**라운드마다 파일이 늘면 이 절차를 다시 돌린다.**

복원 목록의 세 파일은 이 range 에서 **이 slice 만** 만졌다(`git log --oneline <원천>..<실측 HEAD> -- <파일>`
각각이 이 slice 의 커밋만 낸다) — 그래서 hunk 격리가 아니라 범위 복원이다. 이 range 의 병합 커밋은 0 이다.

실측 HEAD: `ccc04d07be973680d46386788f094172cefbdd78`(마지막 산출물 커밋 · 버릴 `/dev/shm` clone):
① 두 명령 exit 0 · ② 바뀐 파일 **넷**(M 셋 · D 하나)이 되돌림 목록과 같고 · ③ **되돌린 트리 해시 ==
원천의 트리 해시** · 원천 대비 남은 diff 빈 출력. ④⑤ 는 그 **트리 동일성**으로 갈음한다 — 되돌린 트리가
원천 커밋의 트리와 같은 해시이고 그 커밋의 main `ci` run 은 success 였다. ⑥ 은 갈음하지 않고 되돌린
트리에서 직접 쟀다: `./tools/prod-guards-check.sh` exit 0 · `통과 2270 · 어긋남 0` · `BAD` 줄 0.

실측 HEAD 와 판정 SHA 사이에서 `git diff --name-only` 가 내는 되돌림 대상 경로가 **모두 원천에 없는 신설
파일**이면 이 실측은 유효하다(복원이 그 파일을 내용과 무관하게 지운다). 열거와 경로별 원천 부재 확인은
verifier 가 판정 SHA 에서 한다. `git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력이어야 한다.

**되돌리면 release 가 다시 그 둘을 하지 않는다** — 지은 뒤 죽은 빌드 캐시를 거두지 않고(캐시 없는 빌드
한 번마다 이미지가 참조하지 않는 2.33GB 가 쌓인다), 짓기 전에 가상 디스크가 놓인 볼륨의 여유를 보지 않는다
(2026-12-22 에 그 볼륨이 차서 WSL 이 끊기고 운영이 약 47 분 섰다). 운영 이미지 · 운영 상태 · 주기 러너는
바뀌지 않는다 — 이 slice 가 만지는 것은 release 를 만드는 스크립트와 그 하네스 · runbook 뿐이고, 운영은
이 PR 이 아니라 머지 뒤의 반입이 바꾼다. 그러므로 머지 전 되돌림은 운영을 건드리지 않는다.
