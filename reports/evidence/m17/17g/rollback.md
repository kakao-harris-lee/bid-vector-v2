# M17 / 17G — 되돌림

실측 HEAD `a12286501` (마지막 산출물 커밋 — 그 뒤는 evidence 뿐이다)
복원 원천(base) `a59114d35e3cfd805f5a6d966f987fc371810755`

**전제: 이 slice 는 아직 main 에 없고 main 을 병합한 적도 없다**(`git rev-list --merges <base>..HEAD`
빈 출력). base 가 곧 그 고정 main SHA 다. **머지 뒤의 되돌림은 이 절차가 아니라 그 PR 의 머지 커밋
revert** 다 — 머지 순간 같은 복원은 아무것도 지우지 않으면서 exit 0 이다.

## 운영 거동을 되돌릴 일이 없다

**문서와 게이트 등재본만** 바꾼다. 운영 host 의 unit·타이머·env·DB 에 더한 거동이 **없고**(리허설은
버릴 사본에서 돌았고 끝에 지웠다 — 잔존 0 은 `commands.md`), `db-restore.sh`·`db-backup.sh` 는 손대지
않았다. 그래서 「운영에서 먼저 끄는 길」 절이 없다 — 되돌릴 것은 저장소의 글자뿐이다.

## 복원 목록과 명령 — 기계 산출, in_scope 한정, 개별 인자

목록은 `git diff --name-status "$BASE"..HEAD` 로 **라운드마다 다시** 낸다(`A` 삭제 대상 · `M` 복원).
`git checkout <base> -- <경로>` 를 쓰지 않는다 — base 에 없는 경로마다 pathspec 오류로 exit 1 이고
아무것도 적용되지 않는다. 범위 revert 도 쓰지 않는다. (**하네스 레인 변경 없음** —
`git log <base>..HEAD -- CLAUDE.md .claude/` 빈 출력.)

```bash
BASE=a59114d35e3cfd805f5a6d966f987fc371810755
git restore --source="$BASE" --staged --worktree -- \
  docs/runbook/m7-7f-production.md \
  docs/discovery/capability-map.md \
  config/quality/runbook-prod-path-lines.txt \
  tools/db-restore.sh \
  tools/db-backup.sh \
  tools/prod-guards-check.sh \
  reports/evidence/m17/17g
```

**경로는 개별 인자다** — 한 변수에 담으면 pathspec 이 하나가 되어 아무것도 매치하지 않고
「결과 없음·exit 0」이 된다(더러운 트리와 구별되지 않는다).

## 공유 파일 — 「내 표지 0 · 남의 표지 보존」

셋 다 다른 slice 도 만지는 파일이다. 그러나 이 range 에서 그것을 만진 커밋은 **전부 이 slice 의 것**이라
(`git log --oneline "$BASE"..HEAD -- <그 셋>`) hunk 격리가 필요 없다. 완료는 종료 코드가 아니라 **계수**다:

| 표지 | 기대 | 실측(복원 뒤) |
|---|---|---|
| 내 표지 `17G`·`17g` — 공유 파일 셋 | 모두 **0** | 모두 **0**(복원 전에는 셋 다 비어 있지 않다) |
| 남의 표지 runbook `^## 15\.` | 복원 전과 같다 | **1** |
| 남의 표지 capability map `OPEN-16A` | 같다 | **14** |
| 남의 표지 등재본 `relay.env` 줄 | 같다 | **8** |

## 실측 — 버릴 clone 에서 ①~⑥

`git clone --no-hardlinks` 뒤 실측 HEAD 체크아웃, 위 명령을 **그대로**.

| # | 재는 것 | 결과 |
|---|---|---|
| ① | 복원 명령 종료 코드 | **0** |
| ② | `A`/`M` 수 대 복원 뒤 porcelain | **D 1 = A 1 · M 3 = M 3** |
| ③ | 복원 뒤 `git diff <base> -- <복원 경로들>` | **0 줄** |
| ④⑤ | compile·test | **트리 동일성으로 갈음** — 아래 |
| ⑥ | 게이트 | 복원 트리에서 **직접**: `prod-guards-check.sh` **exit 0 · 통과 1015 · 어긋남 0** · `bash -n` 셋 **exit 0** |

**갈음의 근거는 트리 동일성 하나다**: 복원 뒤 `git write-tree` 가 `git rev-parse <base>^{tree}` 와
**같은 해시**(`9d3bfa97…`) — 되돌린 트리가 base 의 트리와 **바이트로 같다**. base 는 main 의 머지
커밋이라 그 트리에서 CI 가 전건을 돌았다. 「HEAD 가 초록이다」도 `FROM-CACHE` 도 근거가 아니다.
해시 일치가 깨지는 라운드에서는 ④⑤ 를 직접 돌린다. ⑥ 은 그 일치와 무관하게 매 라운드 돌렸다.

## 목록이 자기를 담지 않는다

이 파일을 쓰는 커밋은 **evidence 경로만** 만진다 — 공유 파일을 만지는 문서 커밋 다섯(`3c8475ab1`~`a12286501`)과
이 목록 갱신은 이미 다른 커밋이다.

## §4 술어 — 실측이 아직 유효한가

`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>` 과
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 **둘 다 빈 출력**이면 유효하다. 아닐 때의 예외는
하나뿐이다 — 나온 경로가 **전부 복원 원천에 없는 신설 파일**일 때다(복원이 내용과 무관하게 지우므로
그 사이의 편집이 되돌린 트리를 바꾸지 못한다). 여기 올 수 있는 것은 **이 evidence 디렉터리의
파일들**뿐이다. 열거와 원천 부재 확인(`git cat-file -e <base>:<경로>` 실패)은 **verifier 가 판정
SHA 에서** 한다 — 여기 열거하면 이 파일 자신이 들어가 자기 참조가 된다. 그 예외를 쓸 때 ② 의
**D 수는 판정 SHA 에서 다시 센다**.
