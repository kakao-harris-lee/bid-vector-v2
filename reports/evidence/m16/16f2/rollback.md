# M16 / 16f2 — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `cec7fc81cbc07c8be64e60e4ae3ba94c6de02747` 다(#287 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `f36546c8106c2add629a839b75cb56458ab2ec5a`** — 마지막 산출물 커밋 **뒤에 온 main 병합 커밋**이다(실측 자리는 그 병합 커밋이다). 그 뒤의 커밋은
`reports/evidence/m16/16f2/` 아래뿐이고 그 디렉터리는 **원천에 없는 신설**이다(원천의
`ls-tree -- reports/evidence/m16/16f2/` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `2c901299c` → 위 원천)** — 고친 파일 6 의 blob 이 두 커밋에서 같은가:
  **둘이 다르다**(capability map 과 운영 runbook — main 이 같은 문서의 다른 자리를 고쳤다). 규율대로 **새 원천 기준으로
  다시 셌고** 아래 수와 트리 동일성이 그 실측이다. 바로 앞 원천(`998cef475`)과 위 원천 사이에서도 같은 둘이 다르다(main 에 실린
  다른 slice 둘이 그 두 문서의 다른 자리를 고쳤다).
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **6** · 신설 **5**
  (그 가운데 넷이 이 evidence 다) · 삭제·이름 변경 **0**.
- **형제 래퍼 하나가 함께 돌아온다** — 공용 술어로 뽑은 블록이 승격 래퍼로 되돌아간다. 두 파일(공용 파일과 승격 래퍼)을
  **같이** 복원해야 한다(한쪽만 되돌리면 승격 래퍼가 없는 함수를 부른다) — 아래 한 명령이 둘을 함께 든다.
- 운영에 되돌릴 것이 없다 — 이 래퍼는 운영에서 돈 적이 없고 출력 뿌리도 만들지 않았다(운영자 걸음이다). **머지 뒤에
  되돌리는 길은 PR revert** 다. 반입된 뒤라면 되돌린 release 에는 이 래퍼가 없을 뿐이고 이미 뽑은 스냅숏 디렉터리는
  그대로 남는다(지우지 않는다 — 채점의 입력이다).

## 복원 — 고친 파일 6

```bash
git restore --source=cec7fc81cbc07c8be64e60e4ae3ba94c6de02747 --staged --worktree -- \
  config/quality/runbook-prod-path-lines.txt \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  tools/prod-opening-promote.sh
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  tools/prod-snapshot-extract.sh \
  reports/evidence/m16/16f2
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **6** 복원 · 신설 **5** 삭제 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`75116b7720caa52ec1deb58c96c246a2a53ec617`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m16/16f2/` 아래의 신설 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.
