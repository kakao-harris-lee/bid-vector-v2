# M19 / followups-web — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `4bf5e716a171e9a4e3d6bb54e0effaa7e2d802f9` 다(#285 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `020b6bd53ff6591a0e48178aaf71a29372b0b64d`** — 마지막 산출물 커밋이다(main 병합은 그 앞에 있다). 그 뒤의
커밋은 `reports/evidence/m19/followups-web/` 아래뿐이고 그 디렉터리는 **원천에 없는 신설**이다(원천의
`ls-tree -- reports/evidence/m19/followups-web/` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `cec7fc81c` → 위 원천)** — 고친 파일 6 의 blob 이 두 커밋에서 같은가:
  `git diff --name-only <착수 base> <원천> -- <고친 파일들>` 이 **빈 출력**이다(그 사이 main 이 움직인 것은 다른 slice 의
  운영 래퍼이고 이 목록 밖이다).
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **6** · 신설 **4**(이 evidence 의
  문서 넷) · 삭제·이름 변경 **0**.
- **되돌리면 무엇이 돌아오는가** — 더 높은 차수로 가는 링크의 접근성 이름이 보이는 글자만으로 돌아가고, 접근성 이름
  prop 의 선언 주석이 앞 문장으로 돌아간다(보이는 화면은 어느 쪽에서도 같다). 나머지는 test 다 — 되돌리면 그 증인들이
  사라진다. 서버 · 스키마 · 저장된 자료에 닿는 것이 없다. **머지 뒤에 되돌리는 길은 PR revert** 다.

## 복원 — 고친 파일 6

```bash
git restore --source=4bf5e716a171e9a4e3d6bb54e0effaa7e2d802f9 --staged --worktree -- \
  web/e2e/harness/opening-axis.test.mjs \
  web/e2e/journey/notice-rounds.spec.ts \
  web/src/components/Button.tsx \
  web/src/screens/BidBoxCard.test.tsx \
  web/src/screens/NoticeRoundSignal.tsx \
  web/src/screens/TodayNoticesScreen.test.tsx
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  reports/evidence/m19/followups-web
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **6** 복원 · 신설 디렉터리 삭제(문서 **4**) |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`a967e6adbb2218ab57eed8a3a036b964016647e0`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/followups-web/` 아래의 — 원천에 없는 — 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.
