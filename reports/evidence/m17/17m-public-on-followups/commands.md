# M17 / 17m-public-on-followups — acceptance 실행

판정은 **종료 코드**로 한다. 운영 host 에 닿는 측정은 없다 — 이 slice 는 게이트 술어와 문면이다.

## acceptance

| # | 명령 | exit | 핵심 결과 한 줄 |
|---|---|---:|---|
| 1 | `./tools/prod-guards-check.sh` (전경) | **0** | `통과 1981 · 어긋남 0` · 새 블록 `ok — 운영 compose 가 그 켜기 값을 정한다` |
| 2 | `./tools/prod-env-keys-check.sh` | **0** | `등식 — 키 18개 (템플릿 == compose 세 파일)` |
| 3 | `bash -n` 셋(`prod-guards-check` · `prod-env` · `prod-proxy-sites-check`) | **0** | — |
| 4 | `bv-build.sh ./gradlew --no-daemon :app:detekt :app:ktlintCheck` | **0** | `BUILD SUCCESSFUL` — ⓔ 가 만진 모듈의 정적 게이트 |
| 5 | `./tools/one-command-check.sh` · `python3 tools/duplication-ratchet.py` | — | **판정 SHA 의 결과는 CI 의 job `check` 와 verifier·PR 조치 코멘트가 든다** |

1 은 **전경**으로 돌렸다(`nohup` 아래에서는 HUP 가드 단언이 뒤집힌다). Gradle 은 ⓔ 와 4 에만 들었고
둘 다 빌드 래퍼로 감쌌다(호스트 점검 셋은 **별도 호출로** 먼저). **셸 중복 래칫의 셸 축만 따로**:
`shell_clone_groups()` 를 직접 불러 **묶음 수 == 한도**, 더한 묶음 **0**. **안 돌린 것**은 이미지 빌드가
전제인 `prod-proxy-sites-check.sh`·`prod-nginx-check.sh`·`local-tls-smoke.sh` 셋이다.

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
없음**(exit 1), 산출물 일곱은 **base 와 매치 수가 같다**. clean-tree 는 in_scope 경로를 **개별 인자**로
준 `git status --porcelain` 빈 출력이다. 크기는 아래 명령이 낸다.

```
EX=':(exclude)reports/evidence/m17/17m-public-on-followups/'
git diff --numstat <base>..<실측 HEAD> -- . "$EX" | awk '{a+=$1;d+=$2} END {print a" 추가 / "d" 삭제"}'
git diff <base>..<실측 HEAD> -- . "$EX" | grep '^+' | grep -v '^+++ ' | sed 's/^+//' | wc -c
wc -c -l reports/evidence/m17/17m-public-on-followups/*.md | tail -1
```

**이 시점의 evidence 는 줄에서 산출물을 넘는다**(바이트로는 아래다). 산출물 diff 가 작은 쪽이라
그렇고, 계약 문서가 evidence 합계의 절반을 쓴다. 줄이려고 변이 표나 제한 절을 깎지 않았다 — main 병합
걸음에서 산출물이 늘면 그때 다시 센다. 두 수는 위 명령이 낸다.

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
