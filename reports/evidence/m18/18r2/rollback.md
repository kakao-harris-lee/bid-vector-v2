# M18 / 18R-2 — 게이트·토큰·단언·주석이 사실을 말하게 한다 · rollback

되돌리는 방법은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 목록은 기계 산출이고,
라운드마다 다시 산출한다.

## 자리

```
$ git rev-parse HEAD
86ca786e6e179d7940bea20e6d82ad1b79ff3a5a
$ git cat-file -t 86ca786e6e179d7940bea20e6d82ad1b79ff3a5a
commit
$ git rev-parse a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b
a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b
$ git cat-file -t a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b
commit
```

- **실측 HEAD**: 위 첫 줄의 커밋 — 이 브랜치가 main 을 따라잡은 **병합 커밋**이다. 그 병합이
  마지막 산출물 커밋 **뒤에** 오므로 실측 자리가 거기다(마지막 산출물 커밋이 아니다).
- **복원 원천**: 위 셋째 줄의 커밋 — **18A(#250) · 18R-1(#252) · 서버 줄(#248)이 든 main**
  이고, 이 브랜치가 고정 SHA 로 병합한 바로 그 커밋이다. 앞 원천(`a785bb4af…`)에서 **옮겼다** —
  아래 「셋째 단언」이 그 이동을 센다.

이 원천으로 복원하는 것은 **앞 slice 들의 산출물을 되돌리지 않는다**(셋 다 원천 안에 있다).
새 원천에는 이 slice 의 evidence 디렉터리가 **없다**:

```
$ git ls-tree --name-only <복원 원천> -- reports/evidence/m18/18r2/ | grep -c ''
0
```

**전제**: 이 slice 의 첫 산출물 커밋이 복원 원천에 **들어 있지 않다** —
`git merge-base --is-ancestor <첫 산출물 커밋> <복원 원천>` 이 **exit 1** 이다(들어 있으면 이
복원이 남의 것까지 되돌린다).

## 실측 — 버릴 clone 에서 (①~⑥)

main 병합으로 **원천이 바뀌었으므로** ①~⑥ 과 갈음을 새 원천 기준으로 돌렸고 셋째 단언도 다시 쟀다.
실측은 위 「자리」의 첫 줄 — **병합 커밋**에서 돌았다(그 병합이 마지막 산출물 커밋 뒤에 온다).
앞의 실측을 옮기지 않았다.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록(기계 산출) | **63 줄**(A 12 · D 2 · M 49) |
| ① 복원 · ①b `??` · ①c clean | exit 0 · **0 줄** · exit 0 |
| ③ 복원 뒤 원천과의 diff | **0 줄** |
| 목록 ↔ 되돌린 집합(`comm` 양쪽) | **0 · 0** |
| ④ typecheck | 0 |
| ⑤ test | 0 — 파일 **82** · test **2,473**(실측 HEAD 의 84 · 2,575 에서 이 slice 의 것이 빠진 수) |
| ⑥ 게이트 | `lint` 0 · `gate:src-tree` 0 · `build` 0 · `gate:tests` 0 · `gate:boundary-canary` 0 |
| 갈음(트리 동일성) | in_scope **열한 경로 전부 「같다」** · `git diff-index --quiet <새 원천>` **exit 0** |
| 셋째 단언 | 아래 — **열한 경로 전부 같다**(두 원천 사이의 변경이 전부 in_scope 밖이다) |

### 셋째 단언 — 원천을 옮겼으므로 다시 셌다

재는 것은 「복원 대상 blob 이 **앞 원천과 새 원천에서 같은가**」다. in_scope **열한 경로가 전부
같다** — 두 원천 사이에서 바뀐 열넷은 전부 이 slice 의 in_scope 밖이기 때문이다(서버 쪽 도구 ·
compose · runbook · 마일스톤 문서 · 다른 slice 의 evidence). 두 쪽의 변경 집합을 교차하면 **빈
출력**이다:

```
$ comm -12 <(git diff --name-only <병합 기준> <내 head> | sort) \
>          <(git diff --name-only <병합 기준> <새 원천> | sort) | grep -c ''
0
```

그래서 앞 원천 기준의 실측을 **다시 셀 필요가 없다** — 그럼에도 위 ①~⑥ 과 갈음은 **새 원천으로
다시 돌렸다**(앞 라운드의 수를 옮기지 않는다).

### 내 표지 0 · 남의 표지 보존

복원이 「이 slice 의 것만」 되돌렸는지는 종료 코드가 아니라 **계수**로 본다. 복원한 clone 에서:

| 표지 | 복원 뒤 |
| --- | --- |
| 이 slice 가 세운 게이트 test 파일 | **없다** |
| 이 slice 의 새 public 표면 셋(정의 자리 · 펼친 at-rule · 어두운 판 상수) | **0 파일** |
| 18A 의 문구 사전 상수 | **2 파일**(보존) |
| 18R-1 의 출처 술어 · 진입 문서 정본 | **2 파일 · 2 줄**(보존) |
| #248 의 서버 쪽 도구(복원 경로 밖) | **있다** |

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

## 비활성화 — 되돌리지 않고 끄는 길

이 slice 는 거동을 바꾸지 않으므로 「끌 기능」이 없다. **게이트만 끄는 길**은 있다.

| 끄려는 것 | 길 |
| --- | --- |
| 대비 게이트 첫째 층 | `web/config/gate-tests.txt` 에서 `scripts/stylesheet-colors.test.mjs` 줄을 걷는다(그 파일의 test 는 `npm run test` 에 남는다 — 함께 끄려면 파일을 지운다) |
| 대비 게이트 둘째 층 | `web/config/journey-specs.txt` 에서 `contrast.spec.ts` 줄을 걷는다 — 그 등록부는 **집합 등식**이라 파일도 함께 지워야 한다 |
| 고지 생성·검사 | `web/vite.config.ts` 의 `thirdPartyNotices(...)` 등록을 걷는다. **그러면 경계 플러그인이 붉는다**(출하물에 고지가 없다) — 둘은 짝이고, 함께 끄려면 `module-graph-boundary.mjs` 의 고지 검사도 걷는다 |
| 비활성 예외의 등식(D-13 ⓑ) | 화면 표의 `inactiveTextCount` 를 그 화면의 실측값으로 올린다 — **그것이 끄는 길이고, 그 편집이 곧 기록이다**(그래서 하한이 아니라 등식으로 뒀다). 예외 자체를 끄려면 측정의 `closest(':disabled')` 분기를 걷는다(그러면 설정 화면이 기준 미달로 붉는다 — 기준 자신의 예외를 위반으로 세는 상태가 된다) |
| 글자 크기 눈금 | 끄는 길이 없다 — 토큰을 걷으면 그 토큰을 쓰는 선언이 값을 잃는다. 되돌림은 위의 복원뿐이다 |

## 되돌린 뒤에 남는 것

복원이 닿지 않는 자리는 **없다** — 이 slice 는 `web/**` 와 `docker/web.Dockerfile` 밖을 만지지
않았고(DB 마이그레이션 0 · 운영 설정 0 · 계약 파일 0 · fixture 0), 생성 타입은 바이트까지 같다.
