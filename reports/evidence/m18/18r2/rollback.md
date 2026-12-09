# M18 / 18R-2 — 게이트·토큰·단언·주석이 사실을 말하게 한다 · rollback

되돌리는 방법은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 목록은 기계 산출이고,
라운드마다 다시 산출한다.

## 자리

```
$ git rev-parse HEAD
e9ba266857b9c4c9097dcfd6e9f6f39dba5e75a4
$ git cat-file -t e9ba266857b9c4c9097dcfd6e9f6f39dba5e75a4
commit
$ git rev-parse 8f95aace14ea56f20e6c9f2a4dd9a59c9b9a382f
8f95aace14ea56f20e6c9f2a4dd9a59c9b9a382f
$ git cat-file -t 8f95aace14ea56f20e6c9f2a4dd9a59c9b9a382f
commit
```

- **실측 HEAD**: 위 첫 줄의 커밋 — 이 slice 의 **마지막 산출물 커밋**이다(라운드 3 의 마지막).
- **복원 원천**: 위 셋째 줄의 커밋 — scope.md 가 `base_sha` 로 선언한 **18R-1 의 새 동결 head**.
  라운드 1 의 원천(`dbdec9aa6…`)에서 **갱신되었다** — 18R-1 레인이 자기 evidence 한 줄을 고쳐
  누출 패턴 게이트를 닫았고, 그 head 가 이 브랜치에 병합됐다(아래 「셋째 단언」).

착수 head 와 복원 원천 사이에서 **in_scope 경로의 차이는 한 줄**이고, 그 한 줄은 이 slice 자신의
계약 문서가 생긴 것이다(`A reports/evidence/m18/18r2/scope.md`). 그래서 이 원천으로 복원하는
것이 **18R-1 의 산출물까지 되돌리지 않는다**(원천이 18R-1 의 동결 head 자신이다).

## 라운드 5 — 실측 HEAD 만 옮겼다

라운드 5(계약 갱신 ④)도 복원 원천을 바꾸지 않았다. 실측을 새 마지막 산출물 커밋에서 다시
돌렸다 — ①~⑥ 전부 초록, 「같다」 **22 줄 · 「다르다」 0** · `diff-index --quiet` **exit 0**.
되돌릴 목록은 **62 줄**(라운드 4 와 같다 — 바뀐 파일이 이미 목록 안이다).

## 라운드 4 — 실측 HEAD 만 옮겼다

라운드 4 가 바꾼 산출물은 **여정 spec 하나**이고 원천은 그대로다. 실측을 새 마지막 산출물
커밋에서 다시 돌렸다 — ①~⑥ 전부 초록이고, 「같다」 줄이 **22**(트리 동일성 열한 + 셋째 단언
열한)이며 「다르다」는 **0** 이다. `diff-index --quiet` **exit 0**.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록 | **62 줄**(라운드 3 과 같다 — 바뀐 파일이 이미 목록 안이다) |
| ① 복원 · ①b `??` · ①c clean | exit 0 · **0 줄** · exit 0 |
| ③ 복원 뒤 원천과의 diff | **0 줄** |
| 목록 ↔ 되돌린 집합(`comm` 양쪽) | **0 · 0** |
| ④ typecheck · ⑤ test | 0 · 0 |
| ⑥ 게이트 | lint 0 · gate:src-tree 0 · build 0 · gate:tests 0 · gate:boundary-canary 0 |
| 갈음 + 셋째 단언 | 「같다」 **22** · 「다르다」 **0** · `diff-index` exit 0 |

## 라운드 3 — 원천은 그대로다

계약 갱신 ③ 의 수정 라운드는 **복원 원천을 바꾸지 않았다**(`8f95aace1` 그대로). 그래서 아래
「셋째 단언」은 그대로 서고(앞 원천과 새 원천을 **같은 커밋**으로 줘 다시 쟀다 — 열한 경로 전부
같다), 이 라운드는 **실측 HEAD 만** 새로 잡는다.

라운드 3 이 바꾼 파일은 열여덟이고 **새 파일은 0** 이다 — 전부 `web/**` 안이며 `package.json` ·
자물쇠 파일 · `vite.config.ts` 는 계약 갱신 ① 이 들인 in_scope 다.

### 라운드 3 의 실측 (①~⑥)

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록 | **62 줄**(라운드 2 의 58 + 이 라운드가 바꾼 파일 넷이 새로 들어왔다) |
| ① 복원 · ①b `??` · ①c clean | exit 0 · **0 줄** · exit 0 |
| ③ 복원 뒤 원천과의 diff | **0 줄** |
| 목록 ↔ 되돌린 집합(`comm` 양쪽) | **0 · 0** |
| ④ typecheck | 0 |
| ⑤ test | 0 — 파일 **82** · test **2,415**(라운드 2 와 같다 — 원천이 같다) |
| ⑥ 게이트 | `lint` 0 · `gate:src-tree` 0 · `build` 0 · `gate:tests` 0 · `gate:boundary-canary` 0 |
| 갈음(트리 동일성) | **열한 경로 전부 「같다」** + `git diff-index --quiet <원천>` **exit 0** |
| 셋째 단언(앞 원천 == 새 원천) | in_scope **열한 경로 전부 같다** — 라운드 3 은 원천을 바꾸지 않았다 |

## 셋째 단언 — 복원 원천이 바뀌었다

원천을 바꾸면 재는 것은 「복원 대상 blob 이 **앞 원천과 새 원천에서 같은가**」다. 다르면 새 원천
기준으로 다시 세야 한다. in_scope 열한 경로 **전부 같다**:

```
$ for one in <in_scope 경로들>; do
>   a=$(git rev-parse --verify --quiet "<앞 원천>:$one" || echo MISSING)
>   b=$(git rev-parse --verify --quiet "<새 원천>:$one" || echo MISSING)
>   [ "$a" = "$b" ] && echo "같다 $one" || echo "다르다 $one"
> done
같다 … (열 경로 · evidence 디렉터리는 두 원천 모두 MISSING)
$ git diff --name-only <앞 원천> <새 원천>
reports/evidence/m18/18r1/checklist.md
reports/evidence/m18/18r1/commands.md
```

두 원천의 차이는 **18R-1 의 evidence 두 파일뿐**이고 그 둘은 이 slice 의 in_scope 밖이다 —
그래서 **다시 셀 필요가 없다**(라운드 1 의 실측과 같은 바이트를 복원한다).

읽는 함정 하나: 맨 `git rev-parse <tree>:<없는 경로>` 는 실패하면서 **자기 입력 문자열을 되돌려
주므로**, 둘 다 없을 때도 tree 접두만으로 값이 달라져 「다르다」로 보인다. `--verify --quiet` 로
읽어야 두 쪽이 모두 `MISSING` 이다(라운드 1 rollback 실측의 그 한 행이 이 허상이었다).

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

실측은 위 **실측 HEAD** 에서 돌았다. **앞 라운드의 실측을 옮기지 않았다** — 라운드 2 의 실측
HEAD 와 새 복원 원천으로 다시 돌렸다.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록(기계 산출) | **58 줄**(라운드 1 의 55 에 이 slice 의 evidence 세 파일이 더해졌다 — 그 커밋이 이제 범위 안이다) |
| ① 복원 명령 | exit **0** |
| ①b 복원 직후 추적되지 않은 잔여 | `??` **0 줄** |
| ①c 신설 파일 지우기 | exit **0** · 지운 것 없음 |
| ③ 복원 뒤 원천과의 diff | **0 줄** |
| 목록 ↔ 되돌린 집합 등식(`comm` 양쪽) | 목록에만 **0** · 되돌림에만 **0** |
| ④ 컴파일(`npm run typecheck`) | exit **0** |
| ⑤ test(`npm run test`) | exit **0** — 파일 **82** · test **2,415**(이 slice 가 더한 파일 둘·지운 파일 하나와 test 60 이 그대로 빠진 수) |
| ⑥ 게이트 | `lint` 0 · `gate:src-tree` 0 · `build` 0 · `gate:tests` 0 · `gate:boundary-canary` 0 |
| 셋째 단언(원천이 바뀌었다) | in_scope **열한 경로 전부 「같다」** — 위의 그 절 |

**갈음은 트리 동일성으로만** 한다(「HEAD 가 초록이다」로 갈음하지 않는다). 복원한 index·작업
트리를 tree 로 써서 원천의 같은 경로와 견뤘고, **열한 경로 전부 「같다」**다(evidence 디렉터리는
두 쪽 모두 `MISSING` — 그 경로는 원천에 없고 복원 뒤 디스크에서도 사라졌다). 그리고

```
$ git diff-index --quiet <복원 원천> -- <in_scope 경로들>
exit=0
```

라운드 1 의 실측에서 그 한 행만 「다르다」로 적혔던 것은 **스크립트의 오류 경로가 만든 허상**
이었다 — 맨 `git rev-parse <tree>:<없는 경로>` 는 실패하면서 **자기 입력 문자열을 되돌려 주므로**
둘 다 없을 때도 tree 해시 접두만으로 값이 달라졌다. `--verify --quiet` 로 읽게 고쳤고, 라운드 2
에서는 그 행도 두 쪽이 `MISSING` 으로 같다. 동일성의 근거는 ③ · `comm` 양쪽 · `diff-index` 셋이다.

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
