# M17 / 17C — rollback

```yaml
착수 base:  a0b4e50054ea76418342364fd841e016f007d726
복원 원천:  642c214143057260f5fc0561af90d21ddcf09d0d   # 이 브랜치가 병합한 main(PR #236 머지 커밋)
실측 HEAD:  5bdbc69a7aed7d1e3977764e727ce1166117794b   # 둘째 main 병합 커밋(규율 — 병합이 마지막 산출물 커밋 뒤에 왔다)
```

## 복원 원천이 착수 base 가 아닌 사유

이 브랜치는 수정 라운드에서 **main 을 두 번 병합했다**(각각 고정 SHA 로 한 번). 그래서 착수 base
에서 복원하면 그 병합이 들여온 **남의 일까지 지운다**. 원천은 첫 병합의 main 커밋
(`642c21414`)이고, 움직이는 `origin/main` 이 아니다.

**둘째 병합(`e0c87cc3a` — PR #239)은 원천을 옮기게 하지 않는다.** 머지가 「head branch is not up
to date」로 막혀 한 번 더 병합했고, 들여온 것은 하네스 문서 **셋**뿐이다
(`.claude/skills/codex-review-gate/SKILL.md` · `CLAUDE.md` · `docs/harness/change-history.md`).
그 셋이 복원 목록·`in_scope` 와 **서로소**임을 명령으로 쟀다:

```bash
git diff --name-only <원천> <e0c87cc3a>                       # 3 — 들여온 파일 전부
comm -12 in.txt incoming.txt                                  # 빈 출력 = 교집합 0
git diff --name-only <원천> <e0c87cc3a> -- <복원 경로들>       # 0 — 복원 대상의 blob 이 둘에서 같다
```

마지막 줄이 **0** 이므로 원천을 `e0c87cc3a` 로 옮기는 것과 `642c21414` 로 두는 것이 복원 결과에서
**같다** — 그래서 옮기지 않았고(셋째 단언도 13 그대로다), 들여온 셋은 복원 목록 밖이라 복원 뒤에도
남는다(아래 「남의 표지 보존」이 그 셋을 센다).

**셋째 단언 — 원천을 바꿨으므로 센다.** 복원 대상 중 착수 base 와 새 원천에서 **blob 이 다른** 것이
몇인가:

```bash
git diff --name-only <착수 base> <복원 원천> -- <복원 경로들>      # 13 줄
```

**13 줄**이다 — 즉 이 등식은 공허하지 않고, 착수 base 를 원천으로 두었다면 그 13 개 파일에서 다른
레인의 변경이 사라졌을 것이다. 그래서 계수는 **새 원천 기준으로 다시 셌다**(아래 「복원 목록」).

**머지 뒤에는 이 명령이 아니라 PR revert 로 되돌린다.** 머지 순간 main 에는 또 다른 레인의 같은 파일
변경이 들어와 있고, 그때 이 원천에서 복원하면 그것까지 지운다.

## 되돌리는 명령 — in_scope 경로 한정

range revert 가 아니다. 경로는 **개별 인자**로 준다(계약 `in_scope` 그대로 · 갱신 ①②⑤ 반영).

```bash
git restore --source=642c214143057260f5fc0561af90d21ddcf09d0d --staged --worktree -- \
  procurement/src/main/kotlin/bidvector/procurement/ procurement/src/test/kotlin/bidvector/procurement/ \
  workflow/src/main/kotlin/bidvector/workflow/freshness/ workflow/src/test/kotlin/bidvector/workflow/freshness/ \
  adapters/src/main/kotlin/bidvector/adapters/persistence/ adapters/src/test/kotlin/bidvector/adapters/persistence/ \
  app/src/main/kotlin/bidvector/app/http/ app/src/main/kotlin/bidvector/app/wiring/ \
  app/src/test/kotlin/bidvector/app/http/ app/src/test/kotlin/bidvector/app/architecture/ \
  app/src/test/kotlin/bidvector/app/policy/ app/build.gradle.kts \
  openapi/bidvector-operator-api.yaml \
  web/src/api/ web/src/display/ web/src/screens/ web/e2e/ web/config/ \
  web/scripts/screen-vocabulary-registry.mjs \
  config/quality/ tools/prod-guards-check.sh docs/runbook/m7-7f-production.md \
  docs/discovery/capability-map.md milestone-17.md reports/evidence/m17/17c/
```

`workflow/.../freshness/` 와 `app/src/test/.../policy/CollectionFreshnessPrescriptionTest.kt` ·
`adapters/.../CollectionCoverageSql.kt` 는 **이 slice 가 만든 것**이다 — 복원은 그것들을 지운다
(원천에 없다). `app/src/test/.../policy/` 디렉터리 자체는 원천에 있다(다른 대조 게이트가 산다).

## 복원 목록 — 기계 산출

목록은 손으로 적지 않는다. 산출 명령과 그 결과의 **계수**만 남긴다(라운드마다 재산출한다).

```bash
git diff --name-status <원천>..<실측 HEAD>                                # A 21 · M 25
git diff --name-only  <원천>..<실측 HEAD> | LC_ALL=C sort > all.txt       # 46
git diff --name-only  <원천>..<실측 HEAD> -- <위 경로들> | LC_ALL=C sort > in.txt
comm -23 all.txt in.txt                                                   # 빈 출력 = in_scope 밖 변경 0
```

실측: 복원 목록 **46**(A 21 · M 25).

`comm -23` 은 이제 **세 줄**을 낸다 — 둘째 병합이 들여온 하네스 문서 셋이다(`all` 49 · `in` 46).
그 셋은 **내 산출물이 아니다**: 앞 판정 SHA(`b2204f92f`)에서 그 셋의 blob 이 원천과 **같고**
(내 커밋이 만진 적이 0), 병합 뒤에는 `e0c87cc3a` 와 **같다**(둘 다 명령으로 쟀다). 즉 이 등식의
빈 출력은 「in_scope 밖에 **내** 변경이 없다」로 읽는다 — 병합이 들여온 남의 변경은 복원이 지우지
않아야 하는 쪽이다.

**이 등식은 공허하지 않다.** 수정 r1 이 만든 파일 둘(처방 대조 게이트 · 그 게이트의 선언 입력을
붙인 빌드 스크립트)은 착수 목록 밖이었고, 그 둘을 등재하기 전에 같은 명령을 돌리면 `comm -23` 이
**두 줄**을 낸다(계약 갱신 ⑤ 가 그것을 고쳤다). 즉 「내가 목록을 고치지 않았어도 빈 출력」인 판이
아니다.

**수정 r2 는 목록을 바꾸지 않았다** — 그 라운드의 변경은 전부 `M`(신설 0)이고 이미 목록 안에 있던
파일이다(`git diff --name-status <r1 실측 HEAD>..<r2 실측 HEAD>` 에 `A` 가 없음을 확인했다).

**수정 r3 은 신설 하나를 더했다** — 바의 값 test(`procurement/src/test/.../RequiredSlotsTest.kt`)다.
그 경로는 계약 `in_scope` 에 **이미 있던 디렉터리**라 목록만 한 줄 늘었고(45 → 46) 계약 갱신은 필요
없었다. 이 라운드의 **음성 대조**: 그 디렉터리를 복원 경로에서 빼고 같은 명령을 돌리면 `comm -23` 이
바로 그 한 줄을 낸다 — 즉 이 라운드의 빈 출력도 공허하지 않다.

**수정 r4·r5 도 목록을 바꾸지 않았다** — 문면 정정 · 특성 test 하나 · 이름과 가드 꼴 수정뿐이고
신설이 없다(`git diff --name-status <앞 라운드 실측 HEAD>..<새 실측 HEAD>` 의 `A` 가 라운드마다
**0**). 목록은 46 그대로다.

계수는 라운드마다 **새 실측 HEAD 에서 다시 산출했고** 앞 라운드의 수를 옮기지 않았다.

## 실측 ①~⑥ — 버릴 clone

clone 은 저장소 밖(세션 scratchpad)에서 `--no-hardlinks` 로 떴고 `실측 HEAD` 를 checkout 했다.

| | 재는 것 | 실측 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | `0` |
| ② | 되돌린 항목의 종류별 계수 | `D 21 · M 25`(합 46 = 복원 목록의 항목 수) |
| ③ | in_scope 가 원천과 같은가 | `git diff <원천> -- <경로들>` **빈 출력** |
| ③b | 셋째 단언(원천 교체) | 복원 대상 중 착수 base 와 원천이 **다른 것 13** — 계수를 그 원천 기준으로 셌다. 둘째 병합 뒤 재측정도 **13**(원천을 옮기지 않았다) |
| ④⑤⑥ | 컴파일 · test · 게이트 | **트리 동일성으로 갈음**(아래) |

**④⑤⑥ 을 트리 동일성으로 갈음한다.** 복원 뒤 전체 트리가 **`e0c87cc3a`(main, PR #239 머지 커밋)와
바이트로 같다**(`git diff --quiet e0c87cc3a` 가 빈 출력 · 미추적 잔존 0). 원천(`642c21414`) 기준으로
재면 차이가 **셋**이고 그 셋은 둘째 병합이 들여온 하네스 문서다 — 즉 되돌린 트리는 「원천 + #239」
이고 그것이 바로 `e0c87cc3a` 다(둘의 차이가 그 셋뿐임을 위에서 쟀다). 그 커밋은 main 이고 CI 가
초록이었다. 「HEAD 초록」으로 갈음하지 않는다(그것은 다른 트리의 사실이다) — 갈음의 근거는 **같은
트리**다.

**완료는 종료 코드가 아니라 계수로 본다.** 「내 표지 0」: 이 slice 가 만든 자리를 복원 뒤 트리에서
세면 **0**(갈라낸 커널 패키지의 파일 수 · 덮임 질의 파일 · r3 의 바 값 test — 셋 다 0). 「남의 표지
보존」: 병합이 들여온 복원 대상(위 13)을 복원 뒤 원천과 맞대면 **다른 것 0**이고, 다른 레인이 더한
OPEN 행도 그대로 있다(`OPEN-17J`·`OPEN-17F` 계수 **4**). **둘째 병합이 들여온 하네스 문서 셋도
남는다** — 복원 뒤 그 셋을 `e0c87cc3a` 와 맞대면 **0 줄 차이**다(복원 목록 밖이므로 손대지 않는다).
즉 복원이 남의 일을 지우지 않았다.

## 끄는 법 — 되돌리지 않고

- **표면**: `app/src/main/kotlin/bidvector/app/wiring/DataFreshnessWiring.kt` 의 `@Configuration` 을
  빼면 신선도 경로 전체가 사라진다(컨트롤러가 그 use case 를 요구하므로 기동이 **실패한다** — 조용히
  빈 응답을 내는 자리가 없다). 되돌리는 자리가 하나다.
- **화면**: 신선도 질의가 실패하거나 응답이 없으면 그 줄을 **그리지 않는다**. 빈 제안의 문면은 그때
  「없다」를 단정하지 않는 쪽으로 간다(수정 r1) — 즉 서버 쪽만 끄면 화면은 「확인하지 못했다」를
  말하고, web 을 따로 되돌릴 필요가 없다.

둘 다 **쓰기 0 인 읽기 경로**라 끄는 것으로 잃는 데이터가 없다.

## 실측 뒤 움직인 것 — verifier 가 대조할 전칭식

`실측 HEAD` 뒤의 커밋은 **evidence 뿐**이다(전부 `reports/evidence/m17/17c/`). 그래서

```bash
git diff --name-only <실측 HEAD>..<판정 SHA> -- <복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

의 첫 명령이 내는 경로는 **전부 `reports/evidence/m17/17c/` 아래이고, 그 전부가 복원 원천에 없는
신설 파일**이다(그 디렉터리는 `642c21414` 에 존재하지 않는다). 둘째 명령은 **빈 출력**이다 — 이
브랜치의 유일한 병합은 `실측 HEAD` **앞**에 있다(그래서 실측 자리가 그 병합 뒤다). 열거와 원천 부재
확인은 verifier 가 한다. 둘째 병합 뒤 자리를 **그 병합 커밋**으로 옮겼다 — 규율대로다(병합이 마지막
산출물 커밋 뒤에 왔으므로 실측 자리는 그 병합이다). 그 커밋 뒤의 변경은 이 파일 · `commands.md` ·
`scope.md` 뿐이고 셋 다 원천에 없는 신설이며, 그 사이 **병합은 없다**(`rev-list --merges` 빈 출력 —
병합 자신은 범위의 시작이라 들어오지 않는다). `scope.md` 의 `head_sha` 는 이 값과 **같다**
(cr r3 R3-3 — 같은 pack 이 그 자리를 둘로 말하지 않는다).
