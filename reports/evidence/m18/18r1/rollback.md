# M18 / 18r1-redesign-regressions — rollback

**되돌리는 방법은 하나다**: in_scope 경로를 **착수 base 의 blob 으로 복원**한다. range revert 가
아니다 — 이 브랜치의 커밋 집합은 range 가 아니라 in_scope 경로의 변경이다.

```
실측 HEAD: 3ef74dc66ff7a7d70f37e49f675c507cdd3e366f
복원 원천: ca5656b17774a6bb7011219c3662a1237c7f90d1
```

**실측 HEAD 는 이 slice 의 마지막 산출물 커밋이다.** evidence 커밋은 언제나 그 뒤에 오므로 실측
HEAD 와 판정 SHA 는 같을 수 없다. 위 값은 `git rev-parse HEAD` 의 출력 그대로이고, 그것이 이
저장소의 객체인지를 `commands.md` 의 실재 확인 줄이 `git cat-file -t` 로 잰다 — 앞 라운드에
손으로 옮긴 값이 **없는 객체**였고(앞 아홉 자만 맞았다), 그 한 줄은 장식이 아니라 아래 두 명령의
인자다(cr r2 M-5). verifier 가 볼 것은 **그 사이에 되돌림 대상이 움직였는가**다:

```sh
git diff --name-only <실측 HEAD>..<판정 SHA> -- <아래 복원 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

앞의 출력에 나오는 경로는 **전부 원천에 없는 신설 파일**이어야 한다(그 전칭식만 여기 적는다 —
열거와 원천 부재 확인은 verifier 가 한다). 뒤의 출력은 비어 있어야 한다.

**18A 가 main 에 들면 복원 원천을 그 병합 커밋으로 옮긴다**(계약의 머리말). 그때 **셋째 단언**을
잰다: 복원 대상 blob 이 착수 base 와 새 원천에서 같은가 — 다르면 새 원천 기준으로 다시 센다.

## 복원 경로 (기계 산출 · 라운드마다 재산출)

```sh
git diff --name-status ca5656b17774a6bb7011219c3662a1237c7f90d1..<실측 HEAD> -- \
  docs/discovery/redesign-postreview-2026-12-08.md \
  web/src/ web/e2e/ web/scripts/ web/config/ \
  web/package.json web/package-lock.json web/THIRD_PARTY_NOTICES.md \
  docker/web.Dockerfile \
  reports/evidence/m18/18r1/
```

그 목록과 아래 복원이 **같은 경로 인자**를 쓴다 — 목록을 손으로 적지 않는다. 산출한 집합과
복원이 되돌린 집합을 `comm -23`·`comm -13` 으로 양쪽에서 맞대 **둘 다 빈 출력**임을 실측했다.

## 복원

```sh
git restore --source=ca5656b17774a6bb7011219c3662a1237c7f90d1 --staged --worktree -- <위 경로들>
```

## 실측 (버릴 clone · 실측 HEAD 에서)

여섯 자리를 순서대로 쟀다. 판정은 **종료 코드**이고, ②는 집합의 등식이다.

| # | 무엇 | 결과 |
| --- | --- | --- |
| ① | 복원 명령 | exit 0 (산출 목록 40 줄 — `A` 8 · `M` 32) |
| ② | 되돌려진 집합 == 산출 목록 | `comm` 양방향 **빈 출력** · 상태별 `D` 8 · `M` 32(원천에 없는 신설 파일이 `D`) |
| ③ | in_scope 경로가 원천과 같은가 | `git diff <원천> --name-only -- <경로들>` 이 **0 줄** |
| ④ | 컴파일 | `npm run typecheck` exit 0 |
| ⑤ | test | `npm run test` exit 0 · **2337 통과**(착수 때의 수) |
| ⑥ | 게이트 | `lint` · `gate:src-tree` · `gate:tests` · `api:types:check` · `build` · `gate:boundary-canary` 전부 exit 0 |

⑤의 수가 지금 트리(2415)와 다른 것이 **되돌림이 실제로 일어났다는 증거**다 — 이 slice 가 더한
단언이 그 차이이고, 되돌린 트리에서는 그만큼 사라진다.

**라운드마다 다시 쟀다.** 실측 HEAD 는 그 라운드의 마지막 산출물 커밋으로 옮긴다. 신설 파일이
5 → 8 이 된 것은 수정 라운드 1 에서다 — 착수 라운드의 실측이 evidence 세 파일(`commands.md` ·
`checklist.md` · `rollback.md`)이 **생기기 전**의 커밋에서 돌았기 때문이고, 계약 문서는 그때도
이미 있었다. 수정 라운드 2 는 신설 파일을 만들지 않아 수가 그대로다. 나머지 다섯 자리의 판정도
세 라운드 모두 같다.

⑥의 `build` 가 초록인 것은 특히 중요하다: 되돌린 트리에는 서체 패키지가 설치본에 **남아 있지만**
스타일시트가 그것을 들이지 않으므로 번들에 자산이 0 이고, 번들 게이트도 함께 되돌아가 그 수를
요구하지 않는다. 즉 **게이트와 화면이 같은 커밋 집합 안에 있다**.

## 설치본

`npm ci` 의 산출물(`web/node_modules`)은 추적 대상이 아니므로 복원 목록에 없다. 되돌린 뒤
`package-lock.json` 이 원천의 것이므로 **다시 `npm ci` 를 돌리면** 서체 패키지가 빠진다 — 위
④~⑥ 은 그 설치를 다시 하지 않고(원본의 설치본을 빌려) 돌렸고, 그래도 초록이다(들이지 않는 패키지가
설치본에 남아 있는 것은 빌드에 영향이 없다).
