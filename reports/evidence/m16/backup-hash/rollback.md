# M16 / backup-hash — 되돌림

실측 HEAD: `4c630ce87716d4489717306753b77deb2bd11a92` (이 slice 의 **마지막 산출물 커밋**)
복원 원천: `10339dfd5314b17fc216e25524ce79a1c8859f0a` (착수 base · 이 브랜치는 main 을 병합하지 않았다)

**전제**: 이 slice 는 아직 main 에 없다. 머지 뒤의 되돌림은 아래 복원이 아니라 **그 PR 의 머지 커밋
revert** 다 — 머지 순간 같은 복원은 아무것도 지우지 않으면서 exit 0 을 낸다.

## 무엇을 되돌리는가

이 slice 는 **플래그·라우트·writer 를 만들지 않는다.** 되돌림은 in_scope 경로를 원천 상태로
돌리는 것 하나이고, 돌아간 트리에서 백업은 다시 옛 꼴로 잰다(= 1 GB 를 넘는 표에서 다시 서지
못한다. 그것이 되돌림의 비용이다).

목록은 손으로 쓰지 않는다 — 기계 산출이고 **라운드마다 재산출한다**:

```
git diff --name-status <원천>..<HEAD> -- \
  tools/db-backup.sh tools/db-restore.sh tools/db-rehearsal.sh tools/prod-guards-check.sh \
  docs/runbook/ docs/discovery/capability-map.md reports/evidence/m16/backup-hash/
```

실측 HEAD 에서 이 명령이 낸 것은 **M 여섯 · A 하나 · D 0** 이다(`tools/prod-guards-check.sh` 는
변경 0 — 그 파일에 백업 절이 없다).

## 명령

```
git restore --source=10339dfd5314b17fc216e25524ce79a1c8859f0a --staged --worktree -- \
  tools/db-backup.sh tools/db-restore.sh tools/db-rehearsal.sh \
  docs/runbook/m6-6b2-backup-restore.md docs/runbook/m16-6g-sample-import.md \
  docs/discovery/capability-map.md reports/evidence/m16/backup-hash
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). 원천에 없는 경로는 삭제되므로
신설 파일에 별도 `git rm` 이 필요 없다. `git checkout <base> -- <경로>` 는 쓰지 않는다.
하네스 경로(`CLAUDE.md`·`.claude/**`)와 마일스톤 문서는 **되돌리지 않는다** — 이 range 에 그 경로의
커밋이 하나도 없다(scope.md 「하네스 레인 변경」 절).

**공유 파일의 hunk 격리는 필요하지 않다.** 위 여섯 경로를 원천..HEAD 에서 만진 커밋은 전부 이
slice 의 것이다(`git log --oneline <원천>..HEAD -- <각 경로>` 가 그 목록을 낸다 — 다른 slice 의 줄이
섞인 파일이 없다). `docs/discovery/capability-map.md` 와 두 runbook 은 **다른 slice 와 겹칠 수 있는
공유 파일**이므로, 이 전제는 라운드마다 그 명령으로 다시 확인한다 — 겹치는 커밋이 생기면 전체 복원
대신 자기 커밋 해시로 hunk 를 격리하고(`git diff <sha>~1..<sha> -- <파일> | git apply -R`) 「내 줄
사라짐」과 「남의 줄 남음」을 **둘 다** 센다.

## 임시 clone 실측 (①~⑥)

실측 HEAD 를 체크아웃한 임시 clone 에서 위 명령을 **실제로** 돌렸다.

| # | 재는 것 | 결과 |
|---|---|---|
| 단언 1 | 원천이 HEAD 의 조상 | yes |
| 단언 2 | 원천에 이 slice 의 **첫** 산출물 커밋(`b89eec9ec`)이 없다 | 없다 |
| ① | 복원 명령 종료 코드 | **0** |
| ② | 되돌린 뒤 `git status --porcelain` | `D` 1(신설 `scope.md` 삭제) · 그 밖 6(M → 원천 상태) |
| ③ | in_scope 의 `git diff <원천> --` | **빈 출력** |
| ④⑤⑥ | compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 트리의 `git write-tree` 가 `aa6db92709d57ccab0f17f5a0ce61e4210a4e29a` 이고 이것이 원천의 트리 해시와 **같다**(저장소 전체가 바이트 동일 · `git diff --cached <원천>` 빈 출력). 그 트리는 main 의 PR #214 머지 커밋 자신이고 그 CI 가 초록이다. 「HEAD 가 초록이다」나 cache 적중을 근거로 쓰지 않는다 |

③ 의 D 수는 evidence 가 늘면 함께 는다 — **판정 SHA 에서 다시 센다**(이 문서의 수는 실측 HEAD 의 것이다).

## §4 술어 — 실측이 아직 유효한가

```
git diff --name-only 4c630ce87716d4489717306753b77deb2bd11a92..<판정 SHA> -- <위 복원 목록의 경로들>
git rev-list --merges 4c630ce87716d4489717306753b77deb2bd11a92..<판정 SHA>
```

첫 명령이 빈 출력이고 둘째가 빈 출력이면 실측은 유효하다. 첫 명령이 비지 않을 때 유효로 읽는 예외는
하나다 — **나온 경로가 전부 복원 원천에 없는 신설 파일**일 때다(복원이 그 파일을 내용과 무관하게
지우므로 그 사이의 편집이 되돌린 트리를 바꾸지 못한다). 이 slice 에서 실측 뒤에 오는 커밋은
`reports/evidence/m16/backup-hash/` 안의 파일만 만지고 그 디렉터리는 원천에 **없다**. 열거와
경로별 원천 부재 확인(`git cat-file -e <원천>:<경로>` 실패)은 verifier 가 판정 SHA 에서 한다.

## 되돌린 뒤 무엇이 돌아오는가 — 확인 지점

- 백업: 표 내용 지문이 다시 `sha256(string_agg(r::text …))` 다. 1 GB 를 넘는 표에서 `db-backup.sh` 가
  `Cannot enlarge string buffer containing 1073…` 로 선다(commands.md 의 RED 두 줄이 그 상태의 실측이다).
- manifest: `digestForms` 칸이 사라지고 표별 칸 이름이 `contentSha256` 으로 돌아간다 —
  `tools/sample-import-6g.sh` 의 신선도 술어가 다시 그 칸을 **읽는다**(그 식 자신은 여전히 1 GB 에서 선다).
- 비교: `--compare` 의 코드가 다시 `0·1·2·3` 이고 **4 가 없다.** 옛 꼴 ↔ 새 꼴 대조는 「어긋남」으로 읽힌다.
- 리허설: 6 절이 사라져 지문의 꼴·비공허를 CI 가 더 이상 잠그지 않는다.

예상 복구 시간: 명령 하나(초 단위). 되돌린 트리는 원천과 바이트 동일하므로 추가 빌드가 필요 없다.
