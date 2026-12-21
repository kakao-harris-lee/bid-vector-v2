# M19 / journey-list-wait — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 따라잡은 **main 의 고정 커밋**
`5bcecc7db78bf2baf4822d497dd13ae9c0f9fa5d` 다(#291 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `d2c026b7c1ac3a0028523ca6e2185c6976d19344`** — 마지막 산출물 커밋이다(main 병합은 그 앞에 있다). 그 뒤의
커밋은 `reports/evidence/m19/journey-list-wait/` 아래뿐이고 그 디렉터리는 **원천에 없는 신설**이다.

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `ddafd9a8e` → 위 원천)** — 고친 파일 7 의 blob 이 두 커밋에서 같다:
  `git diff --name-only <착수 base> <원천> -- <고친 파일들>` 이 **빈 출력**이다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **7** · 신설 **5**(순수 모듈 · 그 단위
  증인 · 이 evidence 의 문서 셋) · 삭제·이름 변경 **0**.
- **되돌리면 무엇이 돌아오는가** — 여정의 기다림이 건 목록의 두 읽기를 다시 가르지 못한다(그 경합이 돌아온다). 화면 ·
  서버 · 스키마 · 저장된 자료에 닿는 것이 없다. **머지 뒤에 되돌리는 길은 PR revert** 다.

## 복원(고친 파일 7) · 삭제(신설)

```bash
git restore --source=5bcecc7db78bf2baf4822d497dd13ae9c0f9fa5d --staged --worktree -- \
  web/config/gate-tests.txt \
  web/e2e/journey/case-exits.spec.ts \
  web/e2e/journey/case-removal.spec.ts \
  web/e2e/journey/journey.spec.ts \
  web/e2e/journey/notice-rounds.spec.ts \
  web/e2e/journey/results.spec.ts \
  web/e2e/journey/shared.ts
git rm -r -q -- \
  web/e2e/harness/bid-box-list-url.test.mjs \
  web/e2e/journey/bidBoxListUrl.ts \
  reports/evidence/m19/journey-list-wait
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`4b289d09ee13531e51fece0a7bc7c956a0094cf0`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |
