# M18 / 18R-5 — 되돌림

실측 HEAD: `2f196518c2d03626cef917c58b52fce618928f96`

이 slice 의 **마지막 산출물 커밋**이다(거짓 빨강의 길 둘과 낮은 것 일괄). 이 뒤에 오는 커밋은
evidence 뿐이고, 그것이 더하는 경로는 **원천에 없는 신설 파일**이다 — 실측 HEAD 와 판정 SHA 사이에 움직인 되돌림
대상은 전부 그 부류다(열거와 「원천 부재」 확인은 검증 레인이 한다). 그 사이에 main 병합도 없다.

## 머지 **앞** — in_scope 경로 한정 복원

range revert 가 아니다. 원천은 착수 base 커밋이고, 대상은 그 사이에 움직인 경로뿐이다.

```sh
BASE=56e5e6feea62c98bcc5a5228da623700871a85ea
mapfile -t PATHS < <(git diff --name-only "$BASE"..HEAD)
git restore --source="$BASE" --staged --worktree -- "${PATHS[@]}"
```

**목록은 기계가 낸다**(`git diff --name-status <base>..HEAD`) — 라운드마다 다시 산출한다. 손으로
적은 목록은 라운드가 파일을 더할 때 조용히 낡는다.

`milestone-18.md` 는 팀장이 **같은 브랜치에서** 고친 공유 파일이다. 이 브랜치에는 다른 slice 의
줄이 없으므로 base 에서 통째 복원이 맞다 — 전제는 「**base 에 이 slice 가 없다**」이고, base 는
이 브랜치가 갈라져 나온 main 커밋이라 참이다.

## 머지 **뒤**

**지금은 이 절이다** — 이 slice 는 2027-01-01 에 머지됐고(#330) 2027-01-02 에 반입됐다. 위 「머지 앞」의 복원과 아래 실측은
머지 앞까지의 것이다.

PR revert 다(위 복원이 아니다 — 머지 뒤에는 그 경로에 다른 slice 의 줄이 올 수 있다). 운영은
이 slice 가 반입되기 전의 release(`rel-5a1bc86c7a7f`)를 다시 반입한다. 서버·마이그레이션 변화가 없으므로 되돌림에
데이터 쪽 걸음이 없다.

## 실측 (버릴 clone · `mktemp -d` + `git clone`)

실측 HEAD 를 체크아웃한 clone 에서 위 명령을 그대로 돌렸다. worktree 에서는 `git checkout --` ·
`git clean` 을 쓰지 않았다.

| 축 | 잰 것 | 결과 |
|---|---|---|
| 양성 대조 | 복원 **전** base 대비 달라진 경로 수 | 목록과 같다(전부 다르다 — 복원이 할 일이 있다) |
| ① 명령 | `git restore …` 종료 코드 | 0 |
| ② D/M | 복원 뒤 `git status --porcelain` 의 표지별 수 | `D` 넷(이 slice 가 새로 만든 파일) · `M` 스물하나 |
| ③ diff | 복원 뒤 `git diff --stat <base> -- <경로들>` | **빈 출력** |
| ④ ~ ⑥ | 컴파일 · test · 게이트 | **트리 동일성으로 갈음한다** — ③ 이 빈 출력이라 복원된 트리의 대상 경로가 base 트리와 **같다**(「HEAD 가 초록」은 근거로 쓰지 않았다) |

복원 목록의 항목 수는 스물다섯이고 그 가운데 넷이 신설(복원하면 사라진다)이다.
`git rev-list --merges <base>..<실측 HEAD>` 도 빈 출력이다 — 이 브랜치에 main 병합이 없다.
