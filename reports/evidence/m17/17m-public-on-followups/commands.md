# M17 / 17m-public-on-followups — acceptance 실행

판정은 **종료 코드**로 한다. 운영 host 에 닿는 측정은 없다 — 이 slice 는 게이트 술어와 문면이다.

## acceptance

| # | 명령 | exit | 핵심 결과 한 줄 |
|---|---|---:|---|
| 1 | `./tools/prod-guards-check.sh` (전경) | **0** | `통과 1981 · 어긋남 0` · 새 블록 `ok — 운영 compose 가 그 켜기 값을 정한다` |
| 2 | `./tools/census/readonly-role-check.sh` | **0** | `ok=257 bad=0` — 병합으로 들어온 하네스, 고친 단언 포함 |
| 3 | `./tools/prod-env-keys-check.sh` | **0** | `등식 — 키 18개 (템플릿 == compose 세 파일)` |
| 4 | `bash -n` 다섯(위 셋 + `readonly-role-check` · `apply-readonly-role`) | **0** | — |
| 5 | `bv-build.sh ./gradlew --no-daemon :app:detekt :app:ktlintCheck` | **0** | `BUILD SUCCESSFUL` — ⓔ 가 만진 모듈의 정적 게이트 |
| 6 | `./tools/one-command-check.sh` · `python3 tools/duplication-ratchet.py` | — | **판정 SHA 의 결과는 CI 의 job `check` 와 verifier·PR 조치 코멘트가 든다** |

1·2 는 **전경**으로 돌렸다(`nohup` 아래에서는 HUP 가드 단언이 뒤집힌다). 1·2·3·4 는 **둘째 걸음의
마지막 산출물 커밋**에서 다시 돌린 값이다. **Gradle 은 다시 띄우지 않았다** — 병합한 main 이 `app/` 을
한 바이트도 만지지 않았고(`git diff --name-only <착수 base>..<원천> -- 'app/**'` 빈 출력) 그 뒤로도
`app/` 가 움직이지 않았다(`git diff --name-only 039ce0a39..HEAD -- app/` 빈 출력)므로 5 의 결과가
그대로 선다. **셸 중복 래칫의 셸 축만 따로**: `shell_clone_groups()` 를 직접 불러 **묶음 수 == 한도**,
더한 묶음 **0**. **안 돌린 것**은 이미지 빌드가 전제인 `prod-proxy-sites-check.sh`·`prod-nginx-check.sh`·
`local-tls-smoke.sh` 셋이다.

## main 병합 — 합집합인지 줄 단위로 확인했다

`git merge --no-ff <원천>`. 충돌 **0** · 부모 **둘**(`git rev-list --parents -n1`). 양쪽이 함께 만진
파일은 runbook 하나이고 자리가 겹치지 않는다. 합집합임을 **수**로 셌다 — `base..내 쪽` **9/7** +
`base..main` **146/0** = `base..병합본` **155/7**(정확히 합) · runbook 줄 수 5012 → **5160**(= 5012 + 2
+ 146). 접힘·중복 검사도 했다: 내 문장(「태그 없는 문자열」·「`!reset null` 따위」·「§4.7-5 의 평시
교체」·「main 의 운영 조립은 켜짐」)이 각각 **하나씩** 살아 있고, main 의 §20.2·§20.4 도 하나씩이며,
**중복 머리말 집합이 main 의 것과 같다**(병합이 새 중복을 만들지 않았다).

## RED — 고치기 전 트리 (착수 `085357028`)

그 줄을 `!reset null` 로 **바꿔치우고**(numstat `1 1`) 쟀다: 가드 **exit 0**(`통과 1981 · 어긋남 0`,
그 블록 `ok`) · `prod-env-keys-check` **0** · 실 compose **해석값 `true`**. 키를 든 채 값을 내려놓으면
세 걸음이 전부 조용했다 — 줄 삭제와 **같은 상태**를 다른 꼴로 만든 것이다(vr r2 N-1).

## 변이 — 바꿔치우기 (버릴 clone · 전부 `docker/compose.prod.yaml`)

판마다 `numstat` · **실 compose 해석값**(`docker compose … config`) · 가드 판정을 함께 쟀다.

| 변이 | numstat | 해석값 | 가드 | 선 자리 |
| --- | --- | --- | ---: | --- |
| (변이 없음) | `0 0` | `true` | **0** | — 양성 대조 |
| `!reset null` | `1 1` | `true` | **1** | 값을 정하지 않는다 |
| `!override "true"` | `1 1` | `true` | **1** | 값을 정하지 않는다 |
| `!!str true` | `1 1` | `true` | **1** | 값을 정하지 않는다 |
| 따옴표 없는 `true` | `1 1` | `true` | **1** | 값을 정하지 않는다 |
| 빈 값(`KEY:`) | `1 1` | **(키 없음)** | **1** | 값을 정하지 않는다 |
| 목록 값(`["true"]`) | `1 1` | `true` | **1** | 값을 정하지 않는다 |
| 별칭(`*bv-pf`) | `2 1` | `true` | **1** | 값을 정하지 않는다 |
| 병합 키(`<<: *bv-pfmap`) | `3 1` | `true` | **1** | 직접 없다 |
| 줄 삭제 | `0 1` | `true` | **1** | 직접 없다 |
| 다른 서비스로 옮김 | `2 1` | **(해석 실패)** | **1** | 직접 없다 |

**열 판 전부 붉고 양성 대조는 초록이다.** 그 가운데 여덟은 **해석값이 `true` 로 그대로** — 해석된
compose 를 보는 걸음에는 가를 것이 없고 **이 게이트가 혼자 진다**. 나머지 둘은 다르다: 빈 값은 해석에서
키가 사라지고, 다른 서비스로 옮기면 해석 자체가 실패한다.

그 가름을 **술어로 확인했다**(해석된 JSON 을 `_prod_config_surface_ok` 에 직접 먹였다 — 양성 대조
포함): 변이 없음 **PASS** · 줄 삭제 **PASS** · `!reset null` **PASS** · 빈 값 **FAIL**. 앞의 셋에서
그 술어는 조용하고 가드만 붉다.

## 둘째 걸음 — #246 의 낮은 등급 셋 (RED → GREEN)

변이는 **가드를 걷는 것**이다 — 역할 SQL 의 `IF held IS NOT NULL THEN` 을 `IF false THEN` 으로
**바꿔치웠다**(numstat `1 1`). 버릴 clone(`mktemp -d` · `git -C` 로 대상 고정)에서만 돌렸고 역할
SQL·자세 질의·통로는 저장소에서 건드리지 않았다.

**변이는 커밋해야 선다.** 첫 시도는 워킹트리만 바꿨고 하네스가 **전건 초록**(`ok=257 bad=0`)이었다 —
적용 스크립트가 보내는 바이트는 worktree 가 아니라 **커밋된 blob** 이기 때문이다. 그 초록이 그 사실을
알려 준 자리다(변이가 아무것도 바꾸지 않으면 그 위의 모든 판정이 공허하다).

| 자리 | 고치기 전(RED) | 고친 뒤(GREEN) |
| --- | --- | --- |
| 하네스 전체 | `ok=251 bad=6` | `ok=248 bad=9` — 같은 변이에서 **BAD 셋이 늘었다** |
| 탐침 정리(L-20) | **ok** — 탐침은 이미 지워졌는데(psql 이 skipping 을 알렸다) `DROP … IF EXISTS` 가 0 이라 초록 | **BAD** — `치우기 전 탐침 존재=[false]` |
| 정책 정리, 그 역할만(L-20) | **ok** — 정책은 이미 지워졌는데 같은 이유로 초록 | **BAD** — `치우기 전 정책 존재=[false]` |
| 정책 손상, 두 역할(L-21) | **ok** — 행이 남아 계수가 1 이라 손상을 못 본다 | **BAD** — `겨냥한 역할 집합이 [bidvector_app] 다(기대 [bidvector_app,bidvector_readonly])` |

양성 대조: 변이 없는 트리에서 하네스는 **`ok=257 bad=0`** 이고(고친 뒤), 역할 집합 단언이 실제 값을
문면에 싣는다(`[bidvector_readonly]` · `[bidvector_app,bidvector_readonly]`) — 공허한 초록이 아니다.
ok 계수는 고치기 전후가 같다(단언을 늘리지 않고 **민감하게** 바꿨다).

ⓐ 는 **문면만**이다 — 하네스가 거는 표지는 역할 SQL 의 `readonly-role-guard` 이고 고친 세 문자열은
어느 단언의 대상도 아니다(고친 뒤 전건 초록이 그것을 센다). ⓓ 는 capability-map 의 그 OPEN 행 한 줄이다.

## 운영자 걸음 표 — 옮긴 것과 옮기지 않은 것

팀장 메모(`_workspace/…/05_operator-steps-facts.md`)의 사실만 옮겼다. 레인은 **운영 host 에 닿지
않는다** — 확인은 팀장이 host 에서 읽기 명령으로 했다. 1·2·3·6·7 행은 쳤고 **4·5 는 아직**이다.
6 행은 **손 실행 초록까지만** 확인됐다 — 예약 실행은 한 번도 관측되지 않았고 리허설은 안 했다.
2 행도 낙찰 수집의 첫 타이머 run 이 아직 오지 않았다. 표 밖 한 줄은 계기판의 첫 run 이 관문 **추정**
통과를 냈다는 것이고, 판정은 실제 백테스트가 낸다.

## ⓔ 주석만 — 바이트코드로 잰다

한 clone 에서 앞(`202069e06`)과 뒤(`75f967de8`)를 차례로 `:app:compileKotlin`(**rc 0 · 0**)한 뒤
`PublicFreshnessProperties` 를 비교했다: `javap -c -p` **같다**(거동 0) · **통제군** `javap -l`
**다르다**(줄 번호 표가 움직였다 — 두 class 가 각자의 소스에서 나왔다는 뜻이고, 그래서 앞의 「같다」가
공허하지 않다).

## ⓐ 가 잰 것과 재지 않은 것

불리언 변환기의 바이트코드를 읽어 네 갈래를 적었다 — 값을 다듬고 대소문자를 가리지 않으며,
`1`·`yes`·`on`·`true` 는 켜짐 · `0`·`no`·`off`·`false` 는 꺼짐 · **빈 값(또는 공백뿐)은 `null` 을 낸다**
· 그 밖은 예외(기동 실패). **빈 값에서 바인딩이 생성자 기본값으로 떨어지는지는 재지 않았다** — 기존
test 에 그 경우가 없고, `app/` 에 test 를 더하는 것은 이 계약 밖이다. 단언은 어느 갈래도 받지 않으므로
그 미지가 거동에 닿지 않는다.

## 누출 · clean-tree · 크기

누출은 참조형으로 돌렸다(`command grep -rniE -f config/quality/leak-patterns.txt …`): evidence **매치
없음**(exit 1), 산출물은 **복원 원천과 매치 수가 같다**. clean-tree 는 in_scope 경로를 **개별 인자**로
준 `git status --porcelain` 빈 출력이다.

**크기의 왼쪽은 착수 base 가 아니라 복원 원천이다** — 병합이 이력에 들어왔으므로 `착수 base..HEAD` 는
main 의 수천 줄을 함께 세어 이 slice 의 산출물을 말하지 않는다. 아래 명령의 `<원천>` 은
`rollback.md` 가 고정한 그 SHA 다.

```
EX=':(exclude)reports/evidence/m17/17m-public-on-followups/'
git diff --numstat <원천>..<실측 HEAD> -- . "$EX" | awk '{a+=$1;d+=$2} END {print a" 추가 / "d" 삭제"}'
git diff <원천>..<실측 HEAD> -- . "$EX" | grep '^+' | grep -v '^+++ ' | sed 's/^+//' | wc -c
wc -c -l reports/evidence/m17/17m-public-on-followups/*.md | tail -1
```

**evidence 는 줄에서 산출물을 넘고 바이트에서는 아래다.** 산출물 diff 가 작은 쪽이라 그렇고, 계약
문서가 evidence 합계의 큰 몫을 쓴다. 줄이려고 변이 표·RED 표·제한 절을 깎지 않았다 — 두 수는 위
명령이 내므로 여기 옮겨 적지 않는다.

## 알려진 제한

1. **가운데 파일(`docker/compose.local-tls.yaml`)은 파싱하지 않는다**(D-4 — 받지 않은 제안). 게이트의
   **사유** 문면은 그 파일이 같은 키를 참으로 둔다는 사실에 기대는데, 그 사실은 측정되지 않는다. 받지
   않은 까닭: 그 파일에서 키가 사라지면 운영 compose 의 줄 삭제가 **실제로 닫으므로** 이 게이트는
   과잉 보호 쪽으로만 틀린다 — 낡는 것은 판정이 아니라 문면이다.
2. **파서 격리(`python3 -I`)의 가용 조건은 등재만 한다**(D-4). 형제 걸음(예약 감시 워크플로 검사)은
   격리 없이 같은 파서를 쓴다 — PyYAML 이 user site 에만 깔린 러너라면 이 걸음만 멈춘다(통과가 아니라
   `exit 2` 다). 이 호스트와 CI 러너에서는 그 파서가 **시스템 자리**에 있어 `-I` 아래에서도 보인다.
3. **빈 값의 바인딩 갈래는 재지 않았다**(위 ⓐ).
4. **조각 없는 host 로의 반입을 막는 구조는 여전히 없다** — #247 의 알려진 제한 그대로이고 이 slice 가
   고치지 않는다(계약 out_of_scope).
