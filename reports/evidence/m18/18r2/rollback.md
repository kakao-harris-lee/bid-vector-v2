# M18 / 18R-2 — 게이트·토큰·단언·주석이 사실을 말하게 한다 · rollback

되돌리는 방법은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 목록은 기계 산출이고,
라운드마다 다시 산출한다.

## 자리

```
$ git rev-parse HEAD
c08e2e328d1848f0b82a2cde2ad2fd63ac2923a9
$ git cat-file -t c08e2e328d1848f0b82a2cde2ad2fd63ac2923a9
commit
$ git rev-parse dbdec9aa6a6064f574c6d93c1b389cd767a4756b
dbdec9aa6a6064f574c6d93c1b389cd767a4756b
$ git cat-file -t dbdec9aa6a6064f574c6d93c1b389cd767a4756b
commit
```

- **실측 HEAD**: 위 첫 줄의 커밋 — 이 slice 의 **마지막 산출물 커밋**이다.
- **복원 원천**: 위 셋째 줄의 커밋 — scope.md 가 `base_sha` 로 선언한 **18R-1(PR #252)의 동결 head**.

착수 head(18R-1 동결본을 병합한 자리)와 복원 원천 사이에서 **in_scope 경로의 차이는 한 줄**이고,
그 한 줄은 이 slice 자신의 계약 문서가 생긴 것이다:

```
$ git diff --name-status <복원 원천>..<착수 head> -- <in_scope 경로들>
A	reports/evidence/m18/18r2/scope.md
```

그래서 이 원천으로 복원하는 것이 **18R-1 의 산출물까지 되돌리지 않는다**(원천이 18R-1 의 동결
head 자신이다).

## 실측 HEAD 와 판정 SHA 사이

이 evidence 를 담는 커밋은 실측 뒤에 오므로 **둘은 영원히 다르다** — 대조하는 것은 「같은가」가
아니라 **「그 사이에 되돌림 대상이 움직였는가」** 다.

그 사이에 움직이는 경로는 전부 `reports/evidence/m18/18r2/` 아래이고, **그 디렉터리는 복원
원천에 없다**:

```
$ git ls-tree --name-only <복원 원천> -- reports/evidence/m18/18r2/ | grep -c ''
0
```

따라서 움직인 경로는 전부 **원천에 없는 신설 파일**이다(2026-11-11 의 유일한 예외). 전칭식만
여기에 적고, 열거와 원천 부재 확인은 verifier 가 한다. 병합도 없다 —
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인지 함께 본다.

## 되돌리는 명령

```
git restore --source=<복원 원천> --staged --worktree -- \
  web/src web/e2e web/scripts web/config web/index.html \
  web/package.json web/package-lock.json web/vite.config.ts \
  web/THIRD_PARTY_NOTICES.md docker/web.Dockerfile \
  reports/evidence/m18/18r2
```

경로는 **개별 인자**다(한 글자로 묶지 않는다). 목록은 계약의 in_scope 전수이고, 이 slice 가
실제로 만진 것보다 넓다 — **선언된 범위**를 되돌린다.

복원 뒤 그 경로 아래에 추적되지 않은 잔여가 남으면 `git clean -fd -- <같은 경로들>` 로 지운다.
그 명령은 **그 경로 아래의 다른 추적되지 않은 파일도 함께 지우므로**, 먼저
`git status --porcelain -- <같은 경로들>` 로 `??` 줄을 본다. 이번 실측에서 그 줄은 **0** 이었다
(`--worktree` 가 원천에 없는 파일을 스스로 지웠다).

## 실측 — 버릴 clone 에서 (①~⑥)

실측은 위 **실측 HEAD** 에서 돌았다. 앞 라운드의 실측을 옮기지 않았다.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록(기계 산출) | `A 8 · D 2 · M 45` = **55 줄** |
| ① 복원 명령 | exit **0** |
| ①b 복원 직후 추적되지 않은 잔여 | `??` **0 줄** |
| ①c 신설 파일 지우기 | exit **0** · 지운 것 없음 |
| ③ 복원 뒤 원천과의 diff | **0 줄** |
| 목록 ↔ 되돌린 집합 등식(`comm` 양쪽) | 목록에만 **0** · 되돌림에만 **0** |
| ④ 컴파일(`npm run typecheck`) | exit **0** |
| ⑤ test(`npm run test`) | exit **0** — 파일 **82** · test **2,415**(이 slice 가 더한 파일 둘·지운 파일 하나와 test 60 이 그대로 빠진 수) |
| ⑥ 게이트 | `lint` 0 · `gate:src-tree` 0 · `build` 0 · `gate:tests` 0 · `gate:boundary-canary` 0 |

**갈음은 트리 동일성으로만** 한다(「HEAD 가 초록이다」로 갈음하지 않는다). 복원한 index·작업
트리를 tree 로 써서 원천의 같은 경로와 견뤘고, **열 경로가 「같다」**, 그리고

```
$ git diff-index --quiet <복원 원천> -- <in_scope 경로들>
exit=0
```

`reports/evidence/m18/18r2` 한 행만 실측 스크립트가 「다르다」로 적었는데, **그것은 스크립트의
오류 경로가 만든 허상이다** — 그 경로는 두 트리 **모두에 없고**(복원 뒤 디스크에서도 사라졌다),
`git rev-parse <tree>:<없는 경로>` 가 실패하며 **자기 입력 문자열을 되돌려 주어** 두 값이
tree 해시 접두만으로 달라졌다. 직접 확인했다: 두 `rev-parse` 가 **모두 실패**하고, 같은 경로에
대한 `git diff-index --quiet` 가 **exit 0** 이다. 동일성의 근거는 ③ · `comm` 양쪽 · `diff-index`
셋이고, 그 한 행이 아니다.

## 비활성화 — 되돌리지 않고 끄는 길

이 slice 는 거동을 바꾸지 않으므로 「끌 기능」이 없다. **게이트만 끄는 길**은 있다.

| 끄려는 것 | 길 |
| --- | --- |
| 대비 게이트 첫째 층 | `web/config/gate-tests.txt` 에서 `scripts/stylesheet-colors.test.mjs` 줄을 걷는다(그 파일의 test 는 `npm run test` 에 남는다 — 함께 끄려면 파일을 지운다) |
| 대비 게이트 둘째 층 | `web/config/journey-specs.txt` 에서 `contrast.spec.ts` 줄을 걷는다 — 그 등록부는 **집합 등식**이라 파일도 함께 지워야 한다 |
| 고지 생성·검사 | `web/vite.config.ts` 의 `thirdPartyNotices(...)` 등록을 걷는다. **그러면 경계 플러그인이 붉는다**(출하물에 고지가 없다) — 둘은 짝이고, 함께 끄려면 `module-graph-boundary.mjs` 의 고지 검사도 걷는다 |
| 글자 크기 눈금 | 끄는 길이 없다 — 토큰을 걷으면 그 토큰을 쓰는 선언이 값을 잃는다. 되돌림은 위의 복원뿐이다 |

## 되돌린 뒤에 남는 것

복원이 닿지 않는 자리는 **없다** — 이 slice 는 `web/**` 와 `docker/web.Dockerfile` 밖을 만지지
않았고(DB 마이그레이션 0 · 운영 설정 0 · 계약 파일 0 · fixture 0), 생성 타입은 바이트까지 같다.
