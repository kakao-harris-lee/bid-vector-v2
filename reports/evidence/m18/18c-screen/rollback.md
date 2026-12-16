# M18 / 18C 화면 걸음 — rollback

되돌리는 방법은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 목록은 기계 산출이다.

## 자리

```
$ git rev-parse HEAD
d6092d389df1339f8c8c33195f63e148aa00cf8e
$ git cat-file -t d6092d389df1339f8c8c33195f63e148aa00cf8e
commit
$ git rev-parse 17ec1dcfdcb94a72c7e43ecbde122d832f95325a
17ec1dcfdcb94a72c7e43ecbde122d832f95325a
commit
```

- **실측 HEAD**: 위 첫 줄 — **복원 대상을 마지막으로 만진 커밋**이다(마지막 *산출물* 커밋과 같은
  자리이기도 하다). `capability-map.md` 와 캡처를 만지는 커밋은 **전부 이 앞**에 뒀다 — 그 둘은
  복원 대상이고 원천에 있으므로, 뒤에 두면 「실측 뒤에 움직인 경로는 전부 원천에 없는 신설
  파일」이라는 예외가 깨진다.
- **복원 원천**: 위 셋째 줄 — 계약이 `base_sha` 로 선언한 main 커밋이다. **원천을 바꾸지 않았다**
  (그 값 하나) — 그래서 「셋째 단언」이 설 자리가 없다.

```
$ git merge-base --is-ancestor 17ec1dcfd HEAD
exit=0
$ git ls-tree -r --name-only 17ec1dcfd -- reports/evidence/m18/18c-screen | grep -c ''
0
```

**원천에 이 slice 의 evidence 디렉터리가 없다** — 그래서 이 원천으로 복원하는 것이 이 slice 의
산출물을 되돌리고 앞 slice 의 것을 되돌리지 않는다. 원천에 **형제 evidence 열**(18a · 18b · 18c ·
18d · 18d-screen · 18e · 18e-screen · 18r1 · 18r2 · 18r3)이 있고 되돌린 뒤 그 열이 그대로 선다.

## 실측 HEAD 와 판정 SHA 사이

이 evidence 를 담는 커밋은 실측 뒤에 오므로 **둘은 영원히 다르다** — 대조하는 것은 「같은가」가
아니라 **「그 사이에 되돌림 대상이 움직였는가」** 다. 그 사이에 움직이는 경로는 **전부 이 slice 의
evidence 디렉터리 아래**이고, 복원 원천에 그 디렉터리는 없다 — 따라서 움직인 경로는 **원천에 없는
신설 파일**이다. **전칭식만** 여기 적는다(열거를 적으면 장부를 한 번 더 고치는 커밋이 그 열거를
거짓으로 만든다). 열거와 원천 부재 확인은 verifier 가 한다. 병합도 없어야 한다 —
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인지 함께 본다.

## 되돌리는 명령

```
git restore --source=17ec1dcfdcb94a72c7e43ecbde122d832f95325a --staged --worktree -- \
  web/src web/e2e web/scripts web/config \
  docs/usecase/captures docs/discovery/capability-map.md docs/usecase/copy-guide.md \
  reports/evidence/m18/18c-screen
```

경로는 **개별 인자**다. 목록은 계약의 in_scope 전수이고 이 slice 가 실제로 만진 것보다 넓다 —
**선언된 범위**를 되돌린다(`web/scripts` · `docs/usecase/copy-guide.md` 는 변경 0).

복원 뒤 그 경로 아래에 추적되지 않은 잔여가 남으면 `git clean -fd -- <같은 경로들>` 로 지운다.
그 명령은 그 경로 아래의 다른 추적되지 않은 파일도 함께 지우므로 먼저
`git status --porcelain -- <같은 경로들>` 로 `??` 줄을 본다. 이번 실측에서 그 줄은 **0** 이었다.

## 실측 — 버릴 clone 에서 (①~⑥)

`mktemp -d` 로 만들고 모든 git 명령에 `git -C <clone>` 를 썼다. 끝에 제거했다.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록(기계 산출) | **27 줄** — 신설 **2**(`A`) · 수정 **25**(`M`) |
| ②b 전수 ∖ in_scope | **0 줄** — 샌 경로가 없다 |
| ① 복원 명령 | exit **0** |
| ①b 복원 전·후 추적되지 않은 잔여 | `??` **0 줄** |
| ② 되돌린 집합 | `D` **2** · `M` **25** — 앞의 `A` 2 · `M` 25 와 짝이 맞는다 |
| ③ 복원 뒤 원천과의 diff | **0 줄** |
| ③b 트리 동일성 | 복원 트리 해시 == 원천 트리 해시(`write-tree` ↔ `<원천>^{tree}`) |
| ④ 컴파일(`npm run typecheck`) | exit **0** — 앱 · e2e 두 프로그램 |
| ⑤ test(`npm run test`) | exit **0** — 파일 **84** · test **2,837**(실측 HEAD 의 2,843 에서 이 slice 가 더한 **6** 이 그대로 빠진 수) |
| ⑥ 게이트 | `lint` 0 · `gate:src-tree` 0 · `gate:boundary-canary` 0 · `api:types:check` 0 |
| 내 표지 | **0** — 이름표 표 · 선택지 · 기본값 · 질의 키 함수 · 조작의 이름표 · 새 여정 spec |
| 남의 표지 | **남는다** — 앞 판의 그 문장 상수(5 자리) · 제안 묶음 이름(3) · 그 OPEN 행(1) · 되돌림 함수(2) |
| 형제 evidence | **열** |
| 캡처 | manifest 의 `head` 가 **원천의 것**으로 돌아왔다 · 16 장 |

**갈음은 트리 동일성으로만** 한다(「HEAD 가 초록이다」로 갈음하지 않는다). 동일성의 근거는
③ · ③b **둘**이다.

**표지는 어휘가 아니라 항목 집합으로 센다** — 상수 **이름**을 표지로 쓰면 앞 slice 의 것을 내 것으로
세어 복원이 덜 된 것처럼 읽힌다.

## 비활성화 — 되돌리지 않고 끄는 길

| 끄려는 것 | 길 |
| --- | --- |
| 정렬 조작 | 그 `<label>` 블록을 뗀다 — **화면 test 넷이 붉는다**(조작이 선다 · 기본 인자 없음 · 고른 값이 실린다 · 읽는 중 얼굴). 앞 판의 진술 한 줄로 되돌리려면 그 상수도 되살려야 한다(이 걸음이 걷었다) |
| 금액 순 둘(기본만 남김) | 표에서 그 두 키를 뺀다 — **컴파일이 깨진다**(`Record` 가 열거의 전수를 요구한다). 어휘를 줄이는 것은 서버의 일이고 화면이 혼자 할 수 없다 — 그것이 이 표의 요점이다 |
| 질의 키의 차례 칸 | 키를 상수로 되돌린다 — 고른 값이 실린다는 단언과 읽는 중 얼굴의 단언이 붉는다. 끄는 길이 아니라 **D-8 을 여는 길**이다 |
| 여정의 그 spec | spec 을 걷고 등록부에서 그 줄을 뺀다(**둘을 함께** — 한쪽만 하면 그 게이트가 붉는다) |
| 이름표의 문면 | 글자를 바꾼다 — **방향의 낱말**을 어기면 단위 둘이, 운영자가 보는 글자가 거동과 갈리면 여정이 붉는다 |

## 되돌린 뒤에 남는 것

복원이 닿지 않는 자리는 **없다** — 이 slice 는 `web/**` · `docs/usecase/captures/**` ·
`docs/discovery/capability-map.md` · 제 evidence 밖을 만지지 않았다(서버 production 0 · openapi 0 ·
생성 타입 0 · DB 마이그레이션 0 · 운영 설정 0 · 의존 명세 0 — 전부 명령 계수다). 서버의 요청 ·
응답 · 전이 · 라우팅이 모두 무변경이고, 화면이 부를 수 있는 operation 집합도 그대로다 — **이미
있던 operation 에 이미 있던 인자를 싣게 됐을 뿐**이다.
