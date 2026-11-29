# M16 / backup-hash — 되돌림

실측 HEAD: `042994e1fba62ed3a286592831eb4ed2dd5afcbb` (이 slice 의 **마지막 산출물 커밋** — main 병합
뒤에 산출물 커밋이 더 왔으므로 실측 자리는 그 마지막 커밋이고, 병합 커밋이 아니다)
복원 원천: `889862fd95051c9885b23e331c850fed9ddd4a60` (이 브랜치에 마지막으로 병합한 main 커밋 —
움직이는 `origin/main` 을 쓰지 않는다. 착수 base 는 `10339dfd5314b17fc216e25524ce79a1c8859f0a`)

**전제**: 이 slice 는 아직 main 에 없다. 머지 뒤의 되돌림은 아래 복원이 아니라 **그 PR 의 머지 커밋
revert** 다 — 머지 순간 같은 복원은 아무것도 지우지 않으면서 exit 0 을 낸다.

## 무엇을 되돌리는가

이 slice 는 **플래그·라우트·writer 를 만들지 않는다.** 되돌림은 in_scope 경로를 원천 상태로
돌리는 것 하나이고, 돌아간 트리에서 백업은 다시 옛 꼴로 잰다(= 1 GB 를 넘는 표에서 다시 서지
못한다. 그것이 되돌림의 비용이다).

목록은 손으로 쓰지 않는다 — 기계 산출이고 **라운드마다 재산출한다**. 원천과 실측 자리를 옮기면
**양끝을 함께** 옮긴다:

```
git diff --name-status <원천>..<실측 HEAD> -- \
  tools/db-backup.sh tools/db-restore.sh tools/db-rehearsal.sh tools/prod-guards-check.sh \
  docs/runbook/ docs/discovery/capability-map.md reports/evidence/m16/backup-hash/
```

실측 HEAD 에서 이 명령이 낸 것은 **M 여섯 · A 셋 · D 0** 이다(`tools/prod-guards-check.sh` 는
변경 0 — 그 파일에 백업 절이 없다).

## 명령

```
git restore --source=889862fd95051c9885b23e331c850fed9ddd4a60 --staged --worktree -- \
  tools/db-backup.sh tools/db-restore.sh tools/db-rehearsal.sh \
  docs/runbook/m6-6b2-backup-restore.md docs/runbook/m16-6g-sample-import.md \
  docs/discovery/capability-map.md reports/evidence/m16/backup-hash
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). 원천에 없는 경로는 삭제되므로
신설 파일에 별도 `git rm` 이 필요 없다. `git checkout <base> -- <경로>` 는 쓰지 않는다.
하네스 경로(`CLAUDE.md`·`.claude/**`)와 마일스톤 문서는 **되돌리지 않는다** — 이 range 에 그 경로의
커밋이 하나도 없다(scope.md 「하네스 레인 변경」 절).

**공유 파일에 hunk 격리가 필요하지 않은 이유가 원천을 옮긴 사유다.** `docs/discovery/capability-map.md`
는 main 이 같은 라운드에 만진 공유 파일이다(착수 base 와 새 원천에서 blob 이 **다르다** — 아래 셋째
단언). 착수 base 에서 복원하면 main 이 더한 줄까지 걷힌다. 새 원천은 **main 으로부터 만든 트리**라
그 파일을 통째로 복원해도 남의 줄이 떨어지지 않는다 — 그래서 파일 단위 복원으로 닫힌다. 나머지
다섯 경로는 두 원천에서 blob 이 같다.

## 임시 clone 실측 (①~⑥)

실측 HEAD 를 체크아웃한 임시 clone 에서 위 명령을 **실제로** 돌렸다.

| # | 재는 것 | 결과 |
|---|---|---|
| 단언 1 | 원천이 실측 HEAD 의 조상 | yes |
| 단언 2 | 원천에 이 slice 의 **첫** 산출물 커밋(`b89eec9ec`)이 없다 | 없다 |
| 단언 3 | 복원 대상 blob 이 **착수 base 와 새 원천에서 같은가**(M·D 경로) | 다섯은 같다 · `capability-map.md` 는 **다르다** → ①~⑥ 을 새 원천 기준으로 다시 냈다(이 표가 그것이다). A 셋은 두 원천 어느 쪽에도 없어 대조 대상이 아니다 |
| ① | 복원 명령 종료 코드 | **0** |
| ② | 되돌린 뒤 `git status --porcelain` | `D` 3(신설 evidence 삭제) · `M` 6(원천 상태로) |
| ③ | in_scope 의 `git diff <원천> --` | **빈 출력** |
| ④⑤⑥ | compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 트리의 `git write-tree` 가 `c0f76ccd77031f82ad645e828cb802a51204e71e` 이고 이것이 **원천의 트리 해시와 같다**(저장소 전체가 바이트 동일 · `git diff --cached <원천>` 빈 출력). 그 트리는 main 의 PR #216 머지 커밋 자신이고 그 CI 가 초록이다. 「HEAD 가 초록이다」나 cache 적중을 근거로 쓰지 않는다 |
| 계수 | **내 표지 0 · 남의 표지 보존** | 되돌린 `capability-map.md` 에 내 OPEN 둘이 **0 회** · main 이 그 파일에 더한 17 줄은 **전부 남았다**(줄 단위 `grep -F` 대조, 어휘가 아니라 항목으로) |

③ 의 D 수는 evidence 가 늘면 함께 는다 — **판정 SHA 에서 다시 센다**(이 표의 수는 실측 HEAD 의 것이다).

## §4 술어 — 실측이 아직 유효한가

```
git diff --name-only 042994e1fba62ed3a286592831eb4ed2dd5afcbb..<판정 SHA> -- <위 복원 목록의 경로들>
git rev-list --merges 042994e1fba62ed3a286592831eb4ed2dd5afcbb..<판정 SHA>
```

첫 명령이 빈 출력이고 둘째가 빈 출력이면 실측은 유효하다. 첫 명령이 비지 않을 때 유효로 읽는 예외는
하나다 — **나온 경로가 전부 복원 원천에 없는 신설 파일**일 때다(복원이 그 파일을 내용과 무관하게
지우므로 그 사이의 편집이 되돌린 트리를 바꾸지 못한다). 이 slice 에서 실측 뒤에 오는 커밋은
`reports/evidence/m16/backup-hash/` 안의 파일만 만지고 그 디렉터리는 원천에 **없다**. 열거와
경로별 원천 부재 확인(`git cat-file -e <원천>:<경로>` 실패)은 verifier 가 판정 SHA 에서 한다.

## 되돌린 뒤 무엇이 돌아오는가 — 확인 지점

- 백업: 표 내용 지문이 다시 `sha256(string_agg(r::text …))` 다. 1 GB 를 넘는 표에서 `db-backup.sh` 가
  `Cannot enlarge string buffer containing 1073…` 로 선다(commands.md 의 RED 두 줄이 그 상태의 실측이다).
  전행 참조도 수식 없는 별칭으로 돌아가 **같은 이름의 열에 가려질 수 있다.**
- manifest: `digestForms` 칸이 사라지고 표별 칸 이름이 `contentSha256` 으로 돌아간다 —
  `tools/sample-import-6g.sh` 의 신선도 술어가 다시 그 칸을 **읽는다**(그 식 자신은 여전히 1 GB 에서 선다).
- 비교: `--compare` 의 코드가 다시 `0·1·2·3` 이고 **4 가 없다.** 옛 꼴 ↔ 새 꼴 대조는 「어긋남」으로
  읽히고, **모르는 꼴을 거르는 열거도 사라진다.**
- 리허설: 6 절이 사라져 지문의 꼴·**계산**(골든)·비공허를 CI 가 더 이상 잠그지 않는다.

예상 복구 시간: 명령 하나(초 단위). 되돌린 트리는 원천과 바이트 동일하므로 추가 빌드가 필요 없다.
