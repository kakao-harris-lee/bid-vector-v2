# M18 / 18a-copy-facts — rollback

**되돌리는 방법은 하나다**: in_scope 경로를 **복원 원천의 blob 으로 복원**한다. range revert 가
아니다 — 이 브랜치의 커밋 집합은 range 가 아니라 in_scope 경로의 변경이고, 공유 파일을 만지는
문서 커밋이 그 사이에 있다.

**복원 원천을 옮겼다**(verifier 직전의 main 병합, 2026-12-10). 공유 파일은 움직이는 `origin/main`
이 아니라 **병합된 main 커밋의 고정 SHA** 에서 복원한다. 세 단언을 쟀다:

| 단언 | 결과 |
| --- | --- |
| **전제** — 이 slice 의 첫 산출물 커밋이 새 원천의 조상이 **아니다**(그 SHA 에 이 slice 가 없다) | `git merge-base --is-ancestor <첫 산출물 커밋> <새 원천>` **rc=1** |
| **셋째** — 복원 대상 blob 이 착수 base 와 새 원천에서 **같은가** | `git diff --name-status <착수 base>..<새 원천> -- <복원 경로들>` **빈 출력**. 같으므로 수를 새로 세지 않아도 되지만, 아래 실측은 **새 원천 기준으로 다시 돌렸다** |
| **완료** — 「내 표지 0 · 남의 표지 보존」 | 아래 실측 ③ 과 「남의 표지」 절 |

```
실측 HEAD: 311fdb9ae9d32cc9388f64a5f7e417798f54a7f7
복원 원천: c9a59cd8df1139b60eeeb626226e958658bf755f
```

**실측 자리는 마지막 산출물 커밋이다.** 규율이 「그 slice 의 마지막 산출물 커밋」을 실측 자리로 두되
**main 병합이 그 뒤에 오면 실측 자리는 그 병합 커밋**이라 정한다 — 이 slice 는 main 병합 뒤에 산출물
커밋이 더 왔으므로(계약 갱신 ⑦ 의 잔여 라운드) 실측 자리가 병합 커밋이 아니라 그 뒤의 것이다. evidence
커밋은 언제나 그 뒤에 오므로 실측 HEAD 와 판정 SHA 는 같을 수 없다. verifier 가 볼 것은 **그 사이에
되돌림 대상이 움직였는가**다:

```sh
git diff --name-only <실측 HEAD>..<판정 SHA> -- <아래 복원 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

앞의 출력에 나오는 경로는 **전부 원천에 없는 신설 파일**이어야 한다(그 전칭식만 여기 적는다 —
열거와 원천 부재 확인은 verifier 가 한다). 뒤의 출력은 비어 있어야 한다.

## 복원 경로 (기계 산출 · 라운드마다 재산출)

```sh
git diff --name-status c9a59cd8df1139b60eeeb626226e958658bf755f..<실측 HEAD> -- \
  docs/usecase/copy-guide.md \
  web/src/display/ web/src/screens/ web/src/components/ web/src/session/ \
  web/src/AppShell.tsx web/src/AppShell.test.tsx \
  web/src/LoginScreen.tsx web/src/LoginScreen.test.tsx \
  web/src/SignUpScreen.tsx web/src/RouteError.tsx web/src/ScreenPlaceholder.tsx \
  web/src/main.tsx \
  web/e2e/ web/scripts/ web/config/ \
  reports/evidence/m18/18a/
```

그 목록과 아래 복원이 **같은 경로 인자**를 쓴다 — 목록을 손으로 적지 않는다. 산출한 집합과 복원이
되돌린 집합을 `comm -23` 으로 맞대 **빈 출력**임을 실측했다.

## 복원

```sh
git restore --source=c9a59cd8df1139b60eeeb626226e958658bf755f --staged --worktree -- <위 경로들>
```

`web/config/` 는 이 slice 가 바꾸지 않았다(신설 test 파일이 0 이라 등재가 늘지 않았다). 목록에
남겨 두는 까닭은 계약의 in_scope 와 **같은 집합**을 쓰는 것이고, 복원에 드는 비용이 0 이다.

## 실측 (버릴 clone · 실측 HEAD 에서 · `mktemp -d` + `git -C` — 판정 worktree 에서 돌리지 않는다)

여섯 자리를 순서대로 쟀다. 판정은 **종료 코드**다.

| # | 무엇 | 결과 |
| --- | --- | --- |
| ① | 복원 명령 | exit 0 |
| ② | 되돌려진 상태별 수 | 원천에 없는 신설 파일이 `D` · 나머지가 `M` — 산출 목록의 상태별 수와 같다 |
| ③ | in_scope 경로가 원천과 같은가 | `git diff <원천> --name-only -- <경로들>` 이 **0 줄** |
| ④ | 컴파일 | `npm run typecheck` exit 0 |
| ⑤ | test | `npm run test` exit 0 · 실패 0 |
| ⑥ | 게이트 | `lint` · `gate:src-tree` · `gate:tests` · `api:types:check` · `build` · `gate:boundary-canary` 전부 exit 0 |

**갈음은 트리 동일성으로만 했다** — ③ 이 그것이다. 「HEAD 가 초록이다」로 갈음하지 않았다.

### 양성 대조 (비파괴 절삭)

복원 목록에서 **경로 하나를 빼고**(라운드마다 다른 경로 — 마지막 라운드에서는 소스 층 게이트가
사는 `web/scripts/`) 같은 명령을 돌리면, 그 경로의 파일이 원천과 **다른 채로 남는다**(`git diff <원천> --name-only -- <뺀 경로>` 가
여러 줄). 즉 목록이 공허하지 않다. `checkout --` 는 쓰지 않았다(미커밋 산출물을 함께 지운다).

### clean-tree 게이트

`git status --porcelain -- <in_scope 개별 인자>` 가 **빈 출력**이다. 그 게이트의 양성 대조는 **복원
그 자체**다 — 복원한 뒤 같은 명령이 다시 서고, **그 줄 수가 복원 목록의 파일 수와 같다**(같은
clone · 비파괴 · 쟀다). 위의 절삭은 이 게이트의 대조가 **아니다**: 목록에서 뺀 경로는 원천이 아니라
HEAD 에 남으므로 porcelain 에 서지 않는다(그 절삭이 재는 것은 「목록이 공허하지 않다」 쪽이다).

### 남의 표지 — 복원이 보존한다

완료는 종료 코드가 아니라 **「내 표지 0 · 남의 표지 보존」 계수**다. 병합이 가져온 파일(이 slice 의
in_scope 밖 — 마일스톤 문서 · 리뷰 원문 · 아이콘 둘 · `docker/` Dockerfile 둘 · chore evidence 둘)을
기계로 산출해(`git diff --name-only <착수 base>..<새 원천>`) 세 가지를 쟀다.

| 계수 | 결과 |
| --- | --- |
| 그 집합이 복원 목록과 겹치는가 | `comm -12` **빈 출력** |
| 복원 뒤에도 그 파일이 **전부 있는가** | 존재 수 == 집합 크기 |
| 복원 뒤 그 파일이 새 원천과 **다른가** | `git diff <새 원천> --name-only -- <그 경로들>` **0 줄** |

## 되돌림이 건드리지 않는 것

- **서버·DB·운영**: 이 slice 는 `openapi/**` · 생성 타입 · Kotlin 모듈 · 마이그레이션 · 운영 env 를
  한 줄도 열지 않았다. 되돌릴 운영 상태가 없다.
- **`docs/usecase/captures/`**: 계약 갱신 ② D-21 로 in_scope 밖이고 이 slice 가 찍지 않았다. 앞·뒤
  캡처는 저장소 밖(`_workspace/m18-18a/captures/`)이라 복원 대상이 아니다. 캡처를 뜨는 동안
  그 디렉터리에 쓰인 산출물은 **복사한 뒤 `git restore` 로 트리를 되돌렸고**, 그 사실은 커밋마다
  `git status --porcelain` 빈 출력으로 실측했다.
- **공유 파일**: 이 브랜치가 만진 공유 파일은 지침(`docs/usecase/copy-guide.md`)과 이 evidence
  디렉터리뿐이고 **둘 다 원천에 없다** — 복원이 그 둘을 지운다. 머지 **뒤**의 되돌림은 이 복원이
  아니라 PR revert 다.
- **병합이 가져온 것**: 위 「남의 표지」 절이 그 보존을 계수로 쟀다. 복원 경로는 in_scope 뿐이므로
  그 파일들은 애초에 복원의 사정권 밖이고, 그 사실 자체를 `comm -12` 빈 출력으로 실측했다.

## 머지 뒤

머지 뒤에 되돌릴 일이 생기면 **PR revert** 다. 이 문서의 경로 한정 복원은 **머지 전** 수단이고,
그 전제는 「원천에 이 slice 가 없다」다 — 원천이 병합된 main 의 고정 SHA 이고 이 브랜치의 첫 산출물
커밋을 담지 않는다(위 전제 단언 rc=1). 그래서 **같은 복원이 머지 순간 아무것도 지우지 않고 exit 0**
이다.
