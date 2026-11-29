# M16 / backup-hash — 되돌림

이 문서는 **지금 열려 있는 후속 PR**(골든 탐침의 정의역 · 선언·모양 어긋남)의 되돌림이다.
#217(지문의 꼴·계산)은 main 에 들어갔으므로 그 되돌림은 **그 PR 의 머지 커밋 revert** 다 — 아래
복원은 그것을 되돌리지 않는다(그 복원 원천이 이미 #217 을 담고 있다).

실측 HEAD: `a5b575a50185e955b1729bb6b9fae5b4c3d70dd6` (이 후속의 **마지막 산출물 커밋**)
복원 원천: `daefb66d340b1d96ae21d1326f7e485004bf2458` (착수 base · main 의 #217 머지 커밋.
이 브랜치는 main 을 다시 병합하지 않았다 — 원천과 base 가 같다)

**전제**: 이 후속은 아직 main 에 없다.

## 무엇을 되돌리는가

플래그·라우트·writer 를 만들지 않는다. 되돌림은 네 경로를 원천 상태로 돌리는 것 하나다. 돌아간
트리에서 **지문 계산은 그대로다**(이 후속이 `tools/db-backup.sh` 를 만지지 않는다 — base 와 바이트
동일) — 돌아가는 것은 **게이트가 덮는 정의역**과 **비교의 모양 검사**다.

목록은 손으로 쓰지 않는다 — 기계 산출이고 **라운드마다 재산출한다**:

```
git diff --name-status <원천>..<실측 HEAD> -- \
  tools/db-rehearsal.sh tools/db-restore.sh docs/runbook/ docs/discovery/capability-map.md
```

실측 HEAD 에서 이 명령이 낸 것은 **M 넷 · A 0 · D 0** 이다.

## 되돌리지 않는 것 둘 — 그리고 그 사유

- **`reports/evidence/m16/backup-hash/scope.md`.** 이 range 에 그 파일을 만진 커밋 `59e400a2d`
  (「계약 갱신 ① — 후속 PR」)이 있는데 **오케스트레이터 레인의 것**이다. 이 레인은 그 파일을 만지지
  않았고, 되돌림도 그것을 지우지 않는다(하네스·승인 문서를 되돌리지 않는 것과 같은 규율).
  `CLAUDE.md`·`.claude/**` 를 만진 커밋은 이 range 에 **없다**.
- **`reports/evidence/m16/backup-hash/{commands,rollback}.md`.** 이 slice 의 evidence 는 복원 목록
  밖이다. 그 둘은 원천에 **이미 있고**(#217 이 main 에 들었다) 이 후속이 내용을 갱신하므로, 복원
  목록에 넣으면 §4 술어가 「원천에 없는 신설」 예외로 설 수 없다. 대신 **알려진 제한**으로 든다:
  되돌린 트리의 evidence 는 되돌려진 거동을 서술한 채로 남는다. 그 사실이 게이트를 붉히지는 않는다
  (아래 ⑥ 에서 실측 — 되돌린 트리의 전건이 초록이다).

## 명령

```
git restore --source=daefb66d340b1d96ae21d1326f7e485004bf2458 --staged --worktree -- \
  tools/db-rehearsal.sh tools/db-restore.sh \
  docs/runbook/m6-6b2-backup-restore.md docs/discovery/capability-map.md
```

경로는 **개별 인자**다. `git checkout <base> -- <경로>` 는 쓰지 않는다.

**공유 파일의 hunk 격리는 필요하지 않다.** 위 네 경로를 원천..실측 HEAD 에서 만진 커밋은 전부 이
후속의 것이다(`git log --oneline <원천>..<실측 HEAD> -- <각 경로>` 가 그 목록을 낸다 — 다른 레인의
줄이 섞인 파일이 없다. `docs/discovery/capability-map.md` 와 runbook 은 **겹칠 수 있는** 공유 파일이라
이 확인을 라운드마다 다시 돌린다).

## 임시 clone 실측 (①~⑥)

실측 HEAD 를 체크아웃한 임시 clone 에서 위 명령을 **실제로** 돌렸다.

| # | 재는 것 | 결과 |
|---|---|---|
| 단언 1 | 원천이 실측 HEAD 의 조상 | yes |
| 단언 2 | 원천에 이 후속의 **첫** 산출물 커밋(`e96d43a51`)이 없다 | 없다 |
| 단언 3 | 복원 원천을 옮겼는가 | **아니다** — 착수 base 와 원천이 같은 커밋이다(main 재병합 0). 그래서 blob 대조가 필요한 자리가 없다 |
| ① | 복원 명령 종료 코드 | **0** |
| ② | 되돌린 뒤 `git status --porcelain` | `M` 4 · `D` 0 |
| ③ | in_scope 의 `git diff <원천> --` | **빈 출력** |
| ④⑤⑥ | compile · test · 게이트 | **되돌린 트리에서 전건을 실제로 돌렸다**(트리 동일성으로 갈음하지 않았다). 되돌린 트리의 `git write-tree` 는 `425efdc0e31797be2268dac9ad207a75511b1431` 이고 이것은 **원천의 트리가 아니다** — 되돌리지 않는 `scope.md` 때문에 원천 + 그 한 파일이다(그 트리는 `59e400a2d` 의 트리와 같다. 즉 이 레인이 받은 분기점). 그 트리에서 `bv-build.sh ./gradlew --no-daemon check --continue` 가 **exit 0** 이다 — `BUILD SUCCESSFUL` · `FAILED` 0 · 433 task 가운데 **278 실행**(155 cache) · `:leakPatternGate` **실행**(접미 없음). 임시 clone 에서 돌렸고 공유 트리를 건드리지 않았다 |

③ 의 수는 evidence 가 늘어도 변하지 않는다 — evidence 가 복원 목록 밖이다.

## §4 술어 — 실측이 아직 유효한가

```
git diff --name-only a5b575a50185e955b1729bb6b9fae5b4c3d70dd6..<판정 SHA> -- \
  tools/db-rehearsal.sh tools/db-restore.sh docs/runbook/ docs/discovery/capability-map.md
git rev-list --merges a5b575a50185e955b1729bb6b9fae5b4c3d70dd6..<판정 SHA>
```

둘 다 빈 출력이면 실측은 유효하다. 실측 뒤에 오는 커밋은 **evidence 두 파일만** 만지고 그 둘은
복원 목록 밖이므로, 이 slice 에서 첫 술어는 **예외를 쓰지 않고** 빈 출력으로 선다.

## 되돌린 뒤 무엇이 돌아오는가 — 확인 지점

- **지문 값은 그대로다**(계산을 만지지 않았다). 되돌림이 바꾸는 것은 게이트와 비교의 판정뿐이다.
- 리허설 6 절의 탐침이 **짧은 ASCII 일곱 행**으로 돌아간다 — 그러면 계산 변이 다섯(절단 · 인용 제거 ·
  개행→공백 · 끝 NULL→빈 문자열 · 수식 없는 별칭 참조)이 **다시 초록**이다(commands.md 의 변이 표가
  그 쌍을 든다). 레코드 출력 규칙을 내던 `_pg_record_text` 와 「선언만 옛 꼴」 단언도 사라진다.
- 비교에서 **모양 검사**가 사라진다 — 꼴 칸을 지우거나 null·비객체로 두거나 옛 이름을 명시하면 표별
  칸이 새 이름인 채 「옛 꼴」로 접혀 **4**(전 복원 0)가 된다(앞 판의 거동).
- runbook §3·§4·§5·§7 의 그 문장들과 capability-map 의 닫힘 한 줄이 사라진다.

예상 복구 시간: 명령 하나(초 단위) + 되돌린 트리의 전건 확인.
