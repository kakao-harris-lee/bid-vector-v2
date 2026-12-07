# M17 / 17m-public-on — acceptance 실행

판정은 **종료 코드**로 한다. 이 slice 의 입력이 닿는 걸음은 CI 의 `container` job 과 `check` job 에
나뉘어 있고, 레인은 그 가운데 이미지 빌드가 필요 없는 것을 미리 쟀다.

## 팀장 측정 — 선행 조건(운영 host · 2026-12-07 15:1x KST)

레인은 운영 host 에 닿지 않는다. 아래는 팀장이 host 안에서 잰 것을 그대로 옮긴 것이다.

- 명령(두 경로 각각 여덟 번 연달아):
  `curl -sS -o /dev/null -w "%{http_code} " --resolve bidvector.kr:443:127.0.0.1 https://bidvector.kr<경로>`
- `/api/public/data-freshness` → `401 401 401 401 401 429 429 429` — 1 + 버스트 4 뒤로 **상한이 끊는다**
- 대조 `/api/notices` → `401` 여덟 번 — **상한 응답 0**(상한이 그 경로에만 걸려 있다)
- 조각 교체·reload: journal 의 nginx reload **15:02:46** · 깔린 조각은 준비한 새 판과 **바이트로 같다**(`cmp`)

이 확인이 선행이다. 상한이 서기 전에 이 PR 이 반입되면 그 경로가 상한 없는 `location /` 로 전달된다.

## acceptance

| # | 명령 | exit | 핵심 결과 한 줄 |
|---|---|---:|---|
| 1 | `./tools/prod-env-keys-check.sh` | **0** | `등식 — 키 18개 (템플릿 == compose 세 파일)` |
| 2 | `./tools/prod-guards-check.sh` (전경) | **0** | `통과 1980 · 어긋남 0` — 착수 기준선 1973 에 이 slice 의 단언 일곱이 더해진 수 |
| 3 | `bash -n tools/prod-env.sh` | **0** | — |
| 4 | `bash -n tools/prod-guards-check.sh` | **0** | — |
| 5 | `./tools/one-command-check.sh` | — | **판정 SHA 에서의 결과는 CI 의 job `check` 와 verifier·PR 조치 코멘트가 든다** |
| 6 | `python3 tools/duplication-ratchet.py` | — | 같음(5 의 앞 step 이 남긴 관찰 CPD 리포트를 읽으므로 같은 자리에서 돈다) |

2 는 **전경**으로 돌렸다 — `nohup` 아래에서는 HUP 가드 단언이 뒤집혀 무관한 BAD 가 난다. 호스트 점검
(다른 Gradle · `free -m` · RSS 상위)은 무거운 호출 앞에서 각각 **별도 호출로** 먼저 쟀다.

**셸 중복 래칫의 셸 축만 따로 쟀다**(6 은 CPD 리포트가 있어야 돈다): `shell_clone_groups()` 를 직접
불러 **묶음 수 == 한도**, 이 slice 가 더한 묶음 **0**. 새 블록의 세 음성 경우는 jq 식과 라벨이 서로
달라 8 줄 창에 걸리지 않는다.

**안 돌린 것**: `prod-proxy-sites-check.sh` · `prod-nginx-check.sh` · `local-tls-smoke.sh` — `container`
job 의 이미지 빌드가 전제다. 안 돌린 게이트는 아무것도 막지 못하므로 **그 바이트를 고치지 않았다**.

## RED — 고치기 전 트리

새 가드 경우를 먼저 세우고 **켜기 전 트리에서** 돌렸다: `prod-guards-check: 공개 신선도 변종의 그 키
값이 원본과 같다(치환 0 회) — 판정 불가` (**exit 2**). 기준선 자체가 꺼짐이라 **꺼짐 변종을 지을 수
없다** — 그것이 이 트리에서 이 경우가 재는 것이 없다는 실측이다.

그 앞의 판은 변종 대조를 **파일 바이트**로 했고 거기서는 「꺼짐 값을 받아들인다(exit 0 ≠ 1)」가 직접
떴다. 그 판을 쓰지 않았다 — `jq` 는 받은 JSON 을 다시 찍으므로 fixture 의 조밀한 꼴과 **언제나**
바이트가 달라져, 식이 엉뚱한 자리를 가리켜도 「바뀌었다」가 된다. 대조를 **그 키의 값**으로 옮겼다.

## 변이 음성 대조 — 바꿔치운다

커밋 뒤에 돌렸고 사본 복원으로 되돌렸다(`git checkout --` 을 쓰지 않는다). 되돌린 뒤
`git status --porcelain` 빈 출력.

| 변이 | `numstat` | 결과 |
| --- | --- | --- |
| `prod-env.sh` 의 단언 값만 꺼짐 쪽으로 | `1 1` | 새 블록 **BAD 3**(양성 · 꺼짐 rc · 꺼짐 문면) 뒤 **exit 2** — 모든 래퍼 양성 대조가 같은 축에서 먼저 죽는다 |
| 그 단언 블록을 통째로 삭제 | `0 4` | **BAD 4**(꺼짐 rc·문면 · 빈 값 rc·문면) · 「키 부재」는 **초록** |

첫 변이가 재는 것은 **fixture 의 case 와 단언이 함께 움직여야 한다**는 구조다(16E 사고의 재현).
둘째가 재는 것은 **네 경우가 한 축에 얹혀 있지 않다**는 것이다 — 값 단언이 사라져도 「키 부재」는
그보다 앞에 선 키 집합 등식이 잡는다. 그 분리를 단언 문면이 고정한다.

## 값 획득 축 — 값이 닿는 길 (D-2)

| 고리 | 무엇이 드는가 |
| --- | --- |
| 운영 compose 의 리터럴 → 해석된 compose 의 app 환경 | 반입 preflight 의 값 등식(`_prod_config_surface_ok`). 그 등식의 네 경우를 이 slice 가 양방향으로 세웠다 |
| 해석된 compose 의 env 키 → 앱 설정 | **CI 가 재지 않는다** — 아래 「알려진 제한」 1 |
| 앱 설정 → 열린 경로 집합 | 17M 의 test 둘이 켜짐·꺼짐 **집합 등식**으로 든다. 이 slice 는 그 test 를 건드리지 않았다 |

D-2 가 시킨 확인: 17M 의 test 가 주는 속성 이름과 앱의 `@ConfigurationProperties` prefix·필드가
**같다**(`bidvector.public-freshness` + `enabled`). 운영 compose 의 키는 Spring 의 relaxed binding
(점·붙임표 제거 + 대문자)으로 그 이름에 대응한다. 어긋난 자리는 없었다.

## 거동 변화 (D-3)

운영 조립에서 **인증 없이 200 을 내는 경로가 하나 생긴다**. 그 밖의 무인증 표면은 그대로다 — 이
slice 는 `app/` 를 한 바이트도 건드리지 않았다(`git diff --name-status <base>..HEAD` 에 그 경로가
없다). 그 경로는 질의 인자 0 · 도메인 쓰기 0 이고 요청마다 감사 행 하나를 남긴다(17M 의 계약 그대로).

## 누출 패턴 확인

참조형으로 돌렸다: `command grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들>
reports/evidence/m17/17m-public-on/`. evidence 는 **매치 없음**(exit 1). 산출물 다섯은 **base 와 매치
수가 같다** — 파일마다 `git show <base>:<파일>` 과 head 를 같은 술어로 세어 대조했다. Telegram id ·
사업자 정보 축은 이 slice 의 diff 에 해당 내용이 없다(육안 확인).

판정 SHA 에서의 `leakPatternGate` 결과는 **CI 의 job `check` 와 verifier·PR 조치 코멘트가 든다** —
evidence 는 자기 마지막 커밋의 post-state 를 담을 수 없다.

## clean-tree 게이트

`git status --porcelain` 에 in_scope 경로를 **개별 인자**로 주어 빈 출력을 확인했다. **양성 대조**:
`docker/compose.prod.yaml` 에 한 줄을 심어 ` M` 이 잡히는 것을 보고, 원래 줄 수로 **비파괴 절삭**해
걷었다(`git checkout --` 을 쓰지 않는다 — 같은 파일의 미커밋 편집을 함께 지운다). 절삭 뒤 다시 빈 출력.

## 크기 게이트 — 두 수를 명령으로 적는다

```
git diff --numstat <base>..HEAD -- . ':(exclude)reports/evidence/m17/17m-public-on/' \
  | awk '{a+=$1;d+=$2} END {print a" 추가 / "d" 삭제"}'
git diff <base>..HEAD -- . ':(exclude)reports/evidence/m17/17m-public-on/' \
  | grep '^+' | grep -v '^+++ ' | sed 's/^+//' | wc -c
wc -c -l reports/evidence/m17/17m-public-on/*.md | tail -1
```

**이 slice 의 evidence 는 산출물을 넘는다 — 줄에서도 바이트에서도.** 부푼 자리를 밝힌다: 산출물은
**값 한 줄의 교체와 그 값을 보는 주석·문면**이라 diff 가 작고, evidence 는 그 diff 가 **담지 못하는
것**을 담는다 — 운영 host 의 선행 측정(레인이 재측정할 수 없다) · RED · 변이 둘 · 값이 닿는 길 ·
알려진 제한 넷. 줄여서 없앨 수 있는 절은 없었다. 두 수는 위 명령이 내므로 여기 옮겨 적지 않는다.

## 알려진 제한

1. **`BIDVECTOR_PUBLICFRESHNESS_ENABLED` → `bidvector.public-freshness.enabled` 의 고리를 CI 가 재지
   않는다.** 이름의 대응은 확인했다(위 「값 획득 축」). 그러나 `container` job 의 컨테이너 스모크는
   `docker/compose.yaml` 만 띄우고 그 경로를 부르지 않는다 — `ci.yml` 에 `compose.prod` 도
   `data-freshness` 도 매치가 0 이다. 그 고리를 실제로 재는 자리는 **runbook §9.7 ③ 의 반입 뒤 200
   확인**이다. 고치지 않고 등재한다 — `app/` 와 워크플로는 이 slice 의 범위 밖이다.
2. **compose 리터럴 ↔ `prod-env.sh` 단언의 등식은 CI 가 아니라 반입 시점에 닫힌다.** 둘이 갈리면
   `_prod_config_surface_ok` 가 preflight 에서 멈춘다(양방향 fail-closed). CI 쪽에서 둘을 맞대는
   게이트는 없다. 다만 가드 fixture 의 case 와 그 단언은 **같은 파일 안에서** 구조적으로 묶여 있어
   한쪽만 고치면 다음 가드 run 이 통째로 선다 — 위 첫 변이가 그것을 실측했다.
3. **「키 부재」는 값 단언이 아니라 키 집합 등식이 잡는다.** 네 경우가 모두 서지만 **선 자리가 둘로
   갈린다**. 단언 문면이 그 사실을 고정하므로 두 축 가운데 하나가 사라지면 그 자리에서 붉는다 —
   둘째 변이가 그 분리를 실측했다.
4. **새 host 에서 nginx 조각을 건너뛰면 그 경로가 상한 없이 열린다.** 앱의 기본값이 닫아 주던 창이
   운영 조립에는 더는 없다(운영 compose 가 그 기본값을 덮는다). 새 host 는 runbook §4.1 이 조각을
   함께 깔므로 순서가 유지되고, 조각이 아직 없거나 갈아내는 중인 host 에서는 ①을 먼저 끝낸 뒤에
   반입한다. 이 사실을 compose 주석과 runbook 두 자리에 적었다.
