# M17 / 17C — rollback

```yaml
착수 base:  a0b4e50054ea76418342364fd841e016f007d726
복원 원천:  a0b4e50054ea76418342364fd841e016f007d726   # = 착수 base
실측 HEAD:  04f92ffcc1a319d21db5780d2438c0753322c119   # 이 slice 의 마지막 산출물 커밋
```

## 복원 원천이 착수 base 인 사유

이 브랜치는 main 을 **한 번도 병합하지 않았다** — `git rev-list --merges <base>..<실측 HEAD>` 가 빈
출력이다. 그래서 착수 base 에서 복원하는 것이 **남의 일을 지우지 않는다**(병합이 있었다면 그 병합
main 커밋의 고정 SHA 가 원천이어야 한다). 공유 파일 넷(`docs/discovery/capability-map.md` ·
`milestone-17.md` · `docs/runbook/m7-7f-production.md` · `tools/prod-guards-check.sh` · `config/quality/`)
도 이 브랜치에서는 base 이후 **이 slice 만** 건드렸다.

**머지 뒤에는 이 명령이 아니라 PR revert 로 되돌린다.** 머지 순간 main 에는 다른 레인의 같은 파일
변경이 들어와 있고, 그때 base 에서 복원하면 그것까지 지운다.

## 되돌리는 명령 — in_scope 경로 한정

range revert 가 아니다. 경로는 **개별 인자**로 준다(계약 `in_scope` 그대로 · 갱신 ①② 반영).

```bash
git restore --source=a0b4e50054ea76418342364fd841e016f007d726 --staged --worktree -- \
  procurement/src/main/kotlin/bidvector/procurement/ procurement/src/test/kotlin/bidvector/procurement/ \
  workflow/src/main/kotlin/bidvector/workflow/freshness/ workflow/src/test/kotlin/bidvector/workflow/freshness/ \
  adapters/src/main/kotlin/bidvector/adapters/persistence/ adapters/src/test/kotlin/bidvector/adapters/persistence/ \
  app/src/main/kotlin/bidvector/app/http/ app/src/main/kotlin/bidvector/app/wiring/ \
  app/src/test/kotlin/bidvector/app/http/ app/src/test/kotlin/bidvector/app/architecture/ \
  openapi/bidvector-operator-api.yaml \
  web/src/api/ web/src/display/ web/src/screens/ web/e2e/ web/config/ \
  web/scripts/screen-vocabulary-registry.mjs \
  config/quality/ tools/prod-guards-check.sh docs/runbook/m7-7f-production.md \
  docs/discovery/capability-map.md milestone-17.md reports/evidence/m17/17c/
```

`workflow/.../freshness/` 는 **이 slice 가 만든 디렉터리**다 — 복원은 그것을 지운다(원천에 없다).

## 복원 목록 — 기계 산출

목록은 손으로 적지 않는다. 산출 명령과 그 결과의 **계수**만 남긴다(라운드마다 재산출한다).

```bash
git diff --name-status <원천>..<실측 HEAD>                                # A 16 · M 23
git diff --name-only  <원천>..<실측 HEAD> | LC_ALL=C sort > all.txt       # 39
git diff --name-only  <원천>..<실측 HEAD> -- <위 경로들> | LC_ALL=C sort > in.txt
comm -23 all.txt in.txt                                                   # 빈 출력 = in_scope 밖 변경 0
```

실측: 복원 목록 **39**(A 16 · M 23) · `comm -23` **빈 출력**.

**이 등식은 공허하지 않다.** 갱신 전 목록으로 같은 명령을 돌리면 `comm -23` 이 **다섯 줄**을
낸다 — 어휘 등록부 하나와 패키지가 옮겨진 `freshness/` 의 넷(계약 갱신 ①② 가 그 둘을 고쳤다).
즉 「내가 목록을 고치지 않았어도 빈 출력」인 판이 아니다.

## 실측 ①~⑥ — 버릴 clone

clone 은 저장소 밖(세션 scratchpad)에서 `--no-hardlinks` 로 떴고 `실측 HEAD` 를 checkout 했다.

| | 재는 것 | 실측 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | `0` |
| ② | 되돌린 항목의 종류별 계수 | `D 16 · M 23`(합 39 = 복원 목록의 항목 수) |
| ③ | in_scope 가 원천과 같은가 | `git diff <원천> -- <경로들>` **빈 출력** |
| ③b | 셋째 단언(원천 교체) | **해당 없음** — 원천이 착수 base 다 |
| ④⑤⑥ | 컴파일 · test · 게이트 | **트리 동일성으로 갈음**(아래) |

**④⑤⑥ 을 트리 동일성으로 갈음한다.** 복원 뒤 `git diff --quiet <원천>` 이 **전체 트리에서** 빈
출력이고 미추적 잔존도 0 이다 — 되돌린 트리가 `a0b4e5005`(main, PR #234 머지 커밋)와 **바이트로**
같다. 그 커밋의 CI 는 초록이었다. 「HEAD 초록」으로 갈음하지 않는다(그것은 다른 트리의 사실이다) —
갈음의 근거는 **같은 트리**다.

## 끄는 법 — 되돌리지 않고

- **표면**: `app/src/main/kotlin/bidvector/app/wiring/DataFreshnessWiring.kt` 의 `@Configuration` 을
  빼면 신선도 경로 전체가 사라진다(컨트롤러가 그 use case 를 요구하므로 기동이 **실패한다** — 조용히
  빈 응답을 내는 자리가 없다). 되돌리는 자리가 하나다.
- **화면**: 신선도 질의가 실패하거나 응답이 없으면 그 줄을 **그리지 않고** 빈 제안의 문면이 앞 판
  그대로다. 즉 서버 쪽만 끄면 화면은 17B 의 거동으로 돌아간다 — web 을 따로 되돌릴 필요가 없다.

둘 다 **쓰기 0 인 읽기 경로**라 끄는 것으로 잃는 데이터가 없다.

## 실측 뒤 움직인 것 — verifier 가 대조할 전칭식

`실측 HEAD` 뒤의 커밋은 **evidence 뿐**이다(전부 `reports/evidence/m17/17c/`). 그래서

```bash
git diff --name-only <실측 HEAD>..<판정 SHA> -- <복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

의 첫 명령이 내는 경로는 **전부 `reports/evidence/m17/17c/` 아래이고, 그 전부가 복원 원천에 없는
신설 파일**이다(그 디렉터리는 `a0b4e5005` 에 존재하지 않는다). 둘째 명령은 **빈 출력**이다 — 이
브랜치에 병합이 하나도 없다. 열거와 원천 부재 확인은 verifier 가 한다.
