# M17 / 17m-public-on — acceptance 실행

판정은 **종료 코드**로 한다. 이 slice 의 입력이 닿는 걸음은 `container`·`check` 두 job 에 나뉘어 있고,
레인은 그 가운데 이미지 빌드가 필요 없는 것을 미리 쟀다.

## 팀장 측정 — 선행 조건(운영 host · 2026-12-07 15:1x KST)

레인은 운영 host 에 닿지 않는다. 아래는 팀장이 host 안에서 잰 것을 그대로 옮긴 것이다.

- 명령(두 경로 각각 여덟 번): `curl -sS -o /dev/null -w "%{http_code} " --resolve bidvector.kr:443:127.0.0.1 https://bidvector.kr<경로>`
- `/api/public/data-freshness` → `401 401 401 401 401 429 429 429` — 1 + 버스트 4 뒤로 **상한이 끊는다**
- 대조 `/api/notices` → `401` 여덟 번 — **상한 응답 0**(상한이 그 경로에만 걸려 있다)
- 조각 교체·reload: journal 의 nginx reload **15:02:46** · 깔린 조각은 준비한 새 판과 **바이트로 같다**(`cmp`)

이 확인이 선행이다. 상한이 서기 전에 이 PR 이 반입되면 그 경로가 상한 없는 `location /` 로 전달된다.

## acceptance

| # | 명령 | exit | 핵심 결과 한 줄 |
|---|---|---:|---|
| 1 | `./tools/prod-env-keys-check.sh` | **0** | `등식 — 키 18개 (템플릿 == compose 세 파일)` |
| 2 | `./tools/prod-guards-check.sh` (전경) | **0** | `통과 1981 · 어긋남 0` — 착수 기준선 1973 + 이 slice 의 단언 여덟 |
| 3 | `bash -n tools/prod-env.sh` · `bash -n tools/prod-guards-check.sh` | **0** · **0** | — |
| 4 | `npm run api:types` → `npm run api:types:check` (web) | **0** · **0** | 생성 타입이 공개 API 계약과 **바이트까지 같다** |
| 5 | `./tools/one-command-check.sh` · `python3 tools/duplication-ratchet.py` | — | **판정 SHA 의 결과는 CI 의 job `check` 와 verifier·PR 조치 코멘트가 든다** |

2 는 **전경**으로 돌렸다(`nohup` 아래에서는 HUP 가드 단언이 뒤집힌다). 호스트 점검 셋은 무거운 호출
앞에서 **별도 호출로** 먼저 쟀다. 4 는 `node_modules` 를 옆 체크아웃에서 **하드링크 사본**으로 들였다.
**셸 중복 래칫의 셸 축만 따로**: `shell_clone_groups()` 를 직접 불러 **묶음 수 == 한도**, 더한 묶음
**0**. **안 돌린 것**은 `prod-proxy-sites-check.sh`·`prod-nginx-check.sh`·`local-tls-smoke.sh` 셋이다
(이미지 빌드가 전제 — 안 돌린 게이트는 아무것도 막지 못하므로 **그 바이트를 고치지 않았다**).

## RED — 고치기 전 트리

**① 단언의 네 경우.** 가드 경우를 먼저 세우고 **켜기 전 트리에서** 돌렸다: `공개 신선도 변종의 그 키
값이 원본과 같다(치환 0 회) — 판정 불가` (**exit 2**). 기준선 자체가 꺼짐이라 **꺼짐 변종을 지을 수
없다** — 그 트리에서 이 경우가 재는 것이 없다는 실측이다. (앞선 판은 대조를 파일 바이트로 했고 「꺼짐
값을 받아들인다(exit 0 ≠ 1)」가 직접 떴다. `jq` 재출력 탓에 그 대조는 언제나 참이라 공허하므로 **그
키의 값** 대조로 옮겼다.)

**② 운영 compose 에서 그 줄을 지운 판.** 운영 조립은 `BIDVECTOR_PROD_COMPOSE_FILES` 순서로 싣고
**가운데 파일이 같은 키를 참으로 둔다** — 그 줄을 지워도 해석값이 바뀌지 않는다(실 compose 를
`docker compose … config` 로 해석해 쟀다).

| 판 | 해석된 app 환경의 그 키 | 운영 env 키 등식 | 운영 가드(좁히기 전) |
| --- | --- | ---: | ---: |
| 지금 판 | `true` | **0** | **0** |
| **그 줄 삭제**(numstat `0 1`) | **`true`** — 앞 파일의 값이 남는다 | **0** | **0** |
| 통제군: 값만 거짓(`1 1`) | `false` | **0** | **0** |

**삭제 축만 열려 있었다.** 통제군이 그 측정을 받친다 — 해석이 운영 compose 를 **실제로 읽는데도**
삭제는 보이지 않는다. 값 축은 `tools/prod-proxy-sites-check.sh` 가 매 PR 에 그 해석에 같은 술어를 걸어
이미 잡으므로, 이 라운드는 등식을 다시 짓지 않고 삭제 축 하나만 세웠다.

## 변이 음성 대조 — 바꿔치운다

커밋 뒤에 돌렸고 사본 복원으로 되돌렸다(`git checkout --` 금지). 되돌린 뒤 porcelain 빈 출력.

| 변이 | `numstat` | 결과 |
| --- | --- | --- |
| 단언 값만 꺼짐 쪽으로 | `1 1` | 네 경우 블록 **BAD 3** 뒤 **exit 2** — 모든 래퍼 양성 대조가 같은 축에서 먼저 죽는다 |
| 그 단언 블록을 통째로 삭제 | `0 4` | **BAD 4**(꺼짐 rc·문면 · 빈 값 rc·문면) · 「키 부재」는 **초록** |
| **운영 compose 에서 그 줄 삭제** | `0 1` | 새 블록 **BAD 1**(`통과 1980 · 어긋남 1`) — 좁히기 전 같은 변이는 **전부 초록**이었다 |
| 운영 compose 만 거짓 | `1 1` | 이 파일은 **보지 않는다**(설계) — 해석값이 `false` 가 되어 실 compose 를 보는 걸음이 잡는다 |

첫 변이는 **fixture 의 case 와 단언이 함께 움직여야 한다**를(16E 재현), 둘째는 **네 경우가 한 축에 얹혀 있지 않다**를 잰다. 셋째가 이 라운드가 닫은 축이다.

## 값 획득 축 — 값이 닿는 길 (D-2)

| 고리 | 무엇이 드는가 |
| --- | --- |
| 운영 compose 파일이 그 키를 **든다** | 이 라운드의 새 블록(YAML 파서로 읽는다 · 파서 없으면 exit 2) |
| 그 리터럴 → 해석된 app 환경의 값 | `tools/prod-proxy-sites-check.sh` 가 매 PR 에 **실 compose 를 해석해** `_prod_config_surface_ok` 를 부른다 + 반입 preflight 의 같은 술어. 가드의 네 경우는 그 술어 자체를 양방향으로 든다 |
| 해석된 env 키 → 앱 설정 → 열린 경로 집합 | 로컬 조립이 **같은 키·같은 값**으로 뜨고 `tools/local-tls-smoke.sh` 의 공개 신선도 걸음이 프록시를 지나 그 경로의 200 과 본문을 끝에서 끝까지 잰다(`container` job). 이름의 대응도 확인했다 — 17M 의 test 가 주는 속성과 앱의 `@ConfigurationProperties` prefix·필드가 **같고**(`bidvector.public-freshness` + `enabled`) 운영 compose 의 키는 relaxed binding 으로 그 이름에 대응한다 |

## 거동 변화 (D-3) · 누출 · clean-tree

운영 조립에서 **인증 없이 200 을 내는 경로가 하나 생긴다**. 그 밖의 무인증 표면은 그대로다 — `app/` 를
한 바이트도 건드리지 않았다(`git diff --name-status <base>..<실측 HEAD>` 에 그 경로가 없다). 질의 인자
0 · 도메인 쓰기 0 이고 요청마다 감사 행 하나를 남긴다(17M 의 계약 그대로). 누출은 참조형으로 돌렸다
(`command grep -rniE -f config/quality/leak-patterns.txt …`): evidence 는 **매치 없음**(exit 1), 산출물
여덟은 **base 와 매치 수가 같다**(파일마다 `git show <base>:<파일>` 과 head 를 대조). 판정 SHA 의
`leakPatternGate` 결과는 CI 와 PR 조치 코멘트가 든다. clean-tree 는 in_scope 경로를 **개별 인자**로 준
`git status --porcelain` 빈 출력이고, **양성 대조**로 한 줄을 심어 ` M` 이 잡히는 것을 본 뒤 원래 줄
수로 **비파괴 절삭**해 걷었다(`git checkout --` 금지).

## 크기 게이트 — 두 수를 명령으로 적는다

```
EX=':(exclude)reports/evidence/m17/17m-public-on/'
git diff --numstat <base>..<실측 HEAD> -- . "$EX" | awk '{a+=$1;d+=$2} END {print a" 추가 / "d" 삭제"}'
git diff <base>..<실측 HEAD> -- . "$EX" | grep '^+' | grep -v '^+++ ' | sed 's/^+//' | wc -c
wc -c -l reports/evidence/m17/17m-public-on/*.md | tail -1
```

라운드 이력 절과 출력 전문은 두지 않았고 수정 라운드마다 더 줄였다 — 두 수는 위 명령이 낸다.

## 알려진 제한

1. **조각 없는 host 로의 반입을 막는 구조가 없다**(vr L-5). `tools/prod-deploy.sh` 에 nginx 어휘가
   없고 막는 것은 문서뿐이다(runbook §9.7 ① · §4). 이 PR 뒤로는 그 창을 닫던 **옛 거짓 리터럴**도
   없으므로 조각이 아직 없는 host 에서는 ①을 먼저 끝낸 뒤에 반입한다. 계약 밖이라 **등재만 한다**.
2. **급히 닫는 host 쪽 처방은 생성 파일을 고치는 것이라 다음 렌더·설치에 덮인다.** 그 사실을 runbook
   「급히 닫는 법」이 적는다. 템플릿 쪽 스위치는 새 결정이고 이 slice 밖이다.
3. **두 「키 부재」는 다른 축이다.** 가드 fixture 의 키 부재는 **해석된** config 의 상태이고 키 집합
   등식이 잡는다. 운영 compose 에서 줄을 지우는 것은 해석값을 바꾸지 않아 그 경우와 **대응하지
   않는다** — 그 축은 이 라운드의 새 블록이 따로 든다.
4. **운영 조립 자체를 띄워 재는 자리는 반입 뒤 200 확인이다**(runbook §9.7 ③). CI 가 끝에서 끝까지
   재는 것은 **로컬 조립**이고, 두 조립의 차이는 그 키를 **어느 덧쓰기 파일이 쓰는가** 하나다.
