# M17 / 17m-public-on-followups — acceptance 실행

판정은 **종료 코드**로 한다. 운영 host 에 닿는 측정은 없다. 초록의 끝 줄은 레인 로그와 CI 가 든다 — 옮긴 수는 다음 커밋에서 낡으므로 여기 적지 않는다.

## acceptance (마지막 산출물 커밋에서)

`./tools/prod-guards-check.sh`(전경 — `nohup` 아래에서는 HUP 가드 단언이 뒤집힌다) · `./tools/census/readonly-role-check.sh` ·
`./tools/prod-env-keys-check.sh` · `bash -n` 다섯(`prod-guards-check`·`prod-env`·`prod-proxy-sites-check`·`readonly-role-check`·`apply-readonly-role`)
**전부 exit 0**. `bv-build.sh ./gradlew --no-daemon :app:detekt :app:ktlintCheck` 도 **exit 0** 인데 이는 **앞 걸음의 값이고 그대로 선다** —
병합한 main 이 `app/` 을 한 바이트도 만지지 않았고 그 뒤로도 `app/` 가 움직이지 않았다(두 `git diff --name-only … -- app/` 이 빈 출력).
`one-command-check` 와 전건 중복 래칫은 **CI 가 정본**이라 안 돌렸다(셸 축만 따로 불러 **묶음 수 == 한도**, 더한 묶음 **0**). 이미지 빌드가
전제인 `prod-proxy-sites-check`·`prod-nginx-check`·`local-tls-smoke` 셋도 안 돌렸다.

**병합 둘**: 첫 병합(#246) — 충돌 **0** · 부모 **둘** · `base..내 쪽` + `base..main` 의 numstat 합이 `base..병합본` 과 **정확히 같다**
(runbook 줄 수도 그 합) · 양쪽 문장이 하나씩 · **중복 머리말 집합이 main 의 것과 같다**. 둘째 병합(web 리디자인) — 충돌 **0** · 부모 **둘** ·
**`web/` 밖 변경 0**(`git diff --name-only <앞 HEAD>..HEAD -- . ':!web'` 빈 출력 · web 47 파일). **누출**: 참조형 스캔에서 evidence **매치
없음**, 산출물은 **원천과 매치 수가 같다**. **clean-tree**: in_scope 를 개별 인자로 준 `git status --porcelain` **빈 출력**. **운영자 걸음**:
팀장 메모의 사실만 옮겼고 표는 `milestone-17.md` 가 든다(1·2·3·6·7 쳤고 4·5 는 아직).

## 첫 걸음 — RED · 변이 · 주석만

**RED**(착수 `085357028`): 그 줄을 `!reset null` 로 바꿔치우자(numstat `1 1`) 가드와 운영 env 키 등식이 **둘 다 초록**이고 실 compose
**해석값은 `true`** 였다 — 키를 든 채 값을 내려놓으면 세 걸음이 조용했다. 변이는 전부 `docker/compose.prod.yaml` 에서 바꿔치웠고(버릴
clone) 판마다 해석값을 함께 쟀다.

| 변이 | numstat | 해석값 | 가드 |
| --- | --- | --- | --- |
| (변이 없음) | `0 0` | `true` | **초록** — 양성 대조 |
| `!reset null` · `!override "true"` · `!!str true` · 따옴표 없는 `true` · 목록 값 | `1 1` | `true` | **붉다** — 값을 정하지 않는다 |
| 빈 값(`KEY:`) | `1 1` | **(키 없음)** | **붉다** — 값을 정하지 않는다 |
| 별칭(`*bv-pf`) | `2 1` | `true` | **붉다** — 값을 정하지 않는다 |
| 병합 키(`<<:`) `3 1` · 줄 삭제 `0 1` · 다른 서비스로 옮김 `2 1` | 왼쪽 | `true`·`true`·**(해석 실패)** | **붉다** — 직접 없다 |

열 판 전부 붉고 양성 대조는 초록이다. 여덟은 **해석값이 `true` 로 그대로**라 해석된 compose 를 보는 걸음에는 가를 것이 없고 **이 게이트가
혼자 진다** — 해석된 JSON 을 `_prod_config_surface_ok` 에 직접 먹여 확인했다(변이 없음·줄 삭제·`!reset null` **PASS** · 빈 값 **FAIL**).
**ⓔ 주석만**: 한 clone 에서 앞뒤를 차례로 `:app:compileKotlin`(**rc 0 · 0**)한 뒤 `javap -c -p` **같다**(거동 0) · **통제군** `javap -l`
**다르다**(두 class 가 각자의 소스에서 나왔다 — 앞의 「같다」가 공허하지 않다).

## 둘째 걸음 — #246 의 낮은 등급 셋 (RED → GREEN)

변이는 **가드를 걷는 것**(역할 SQL 의 `IF held IS NOT NULL` → `IF false`, numstat `1 1` · 버릴 clone). **변이는 커밋해야 선다** — 워킹트리만
바꾼 첫 시도는 하네스가 전건 초록이었다(적용 스크립트가 보내는 바이트는 worktree 가 아니라 **커밋된 blob**이다).

| 자리 | 고치기 전 | 고친 뒤 |
| --- | --- | --- |
| 탐침 정리(L-20) | **초록** — 탐침은 이미 지워졌는데 `DROP … IF EXISTS` 가 0 이라 | **붉다** — 치우기 전 존재가 `false` |
| 정책 정리, 그 역할만(L-20) | **초록** — 같은 이유 | **붉다** — 치우기 전 존재가 `false` |
| 정책 손상, 두 역할(L-21) | **초록** — 행이 남아 계수가 1 | **붉다** — 겨냥한 역할 집합이 하나 빠졌다 |

같은 변이에서 BAD 가 셋 늘었고 변이 없는 트리에서는 전건 초록이며 **ok 계수는 고치기 전후가 같다**(단언을 늘리지 않고 민감하게 바꿨다).
역할 집합 단언은 실제 값을 문면에 실어 공허하지 않다. **ⓐ 는 문면만**이다 — 하네스 표지는 역할 SQL 의 `readonly-role-guard` 이고 고친 세
문자열은 어느 단언의 대상도 아니다. **ⓓ** 는 capability-map 의 그 OPEN 행 한 줄이다.

## 셋째 걸음 — cr r1 의 MEDIUM 1 · LOW 6 (전부 닫았다)

**LOW 1 은 구조로 받았다.** RED(판정 SHA `5a6179b1b` 의 파이썬을 그대로 추출해 합성 입력에 돌림): `K: "true"` 뒤에 `K: !reset null` →
**rc 0 초록** · 순서를 뒤집으면 rc 7 · 최상위 `services` 를 둘 두면 **rc 0 초록**. 술어가 본 것은 「값을 정하는 항목」이 아니라 「그 이름의
**첫** 항목」이었다. GREEN(같은 입력): **7 · 7 · 5**, 실 파일은 **rc 0** 그대로. 일치를 **전부 모아** 하나가 아니면 서고, 경로 걸음은 **5** ·
타깃 키는 **7** 이며 두 문면이 「같은 키가 둘 이상」을 든다. `docker compose config` 의 중복 키 거부를 **전제로 삼지 않았다**.
**하네스에 그 경우를 넣었다** — 합성 입력 넷(받는 꼴 **0** · 같은 키 둘 두 판 **7** · 경로 걸음 둘 **5**)이 매 run 에서 돈다.

**LOW 2**: 첫 읽기의 `UnicodeDecodeError` 가 가름 밖이라 **traceback + rc 1** 로 빠져나가 셸의 `*)` 가지가 엉뚱한 사유를 찍었다(실측) —
`yaml.YAMLError` 와 함께 **8** 로 받고, 둘째 `open` 도 첫 번째와 같은 `OSError → 6` 으로 감쌌다. 고친 뒤: 비-UTF8 입력 **rc 8 · 출력 0
바이트** · 없는 파일 **rc 6**. **LOW 3**: 별칭 거절의 사유를 「이 노드가 공유됐다」로 고쳤다(앵커가 이 자리에 있어도 선다 — 거동은 더 엄격한
쪽으로만 틀린다). **LOW 4**: 측정 세 줄을 `|| true` 로 받고 **DROP 을 `&&` 뒤에서 꺼냈다**(거기 두면 측정이 거짓인 판에서 정리가
건너뛰어져 다음 경우의 `CREATE` 가 죽는다) · 고정물을 세우는 두 줄도 `_rc` 로 감쌌다(ok 계수는 늘리지 않았다). **LOW 5**: `_policy_roles`
표지를 둘로(정책 없음 / 겨냥 역할 없음). **LOW 6**: 예약 실행 문장 둘을 메모의 새 절대로 고치고 runbook §9.7 「알려진 제한」 2 를 가리킨다.
**MEDIUM**: runbook §9.7 ②·⑤ 의 상태 문장 둘(반입됐다 · 다시 켰다 — 아래는 다음 번의 절차다).

## 크기 게이트 — 왼쪽은 착수 base 가 아니라 복원 원천이다(병합이 이력에 들어와 base 기준 diff 는 main 의 몫을 함께 센다)

```
EX=':(exclude)reports/evidence/m17/17m-public-on-followups/'   # <원천> 은 rollback.md 의 SHA
git diff --numstat <원천>..<실측 HEAD> -- . "$EX" | awk '{a+=$1;d+=$2} END {print a" 추가 / "d" 삭제"}'
git diff <원천>..<실측 HEAD> -- . "$EX" | grep '^+' | grep -v '^+++ ' | sed 's/^+//' | wc -c
wc -c -l reports/evidence/m17/17m-public-on-followups/*.md | tail -1
```

## 알려진 제한

| 제한 | 사유·범위 |
| --- | --- |
| 가운데 파일(`docker/compose.local-tls.yaml`)을 **파싱하지 않는다**(D-4 — 받지 않은 제안) | 게이트의 사유 문면이 그 파일에 기대는데 그 사실은 측정되지 않는다. 거기서 키가 사라지면 삭제가 실제로 닫으므로 게이트는 **과잉 보호 쪽으로만** 틀린다 — 낡는 것은 판정이 아니라 문면이다 |
| 파서 격리(`python3 -I`)의 **가용 조건은 등재만**(D-4) | 형제 걸음은 격리 없이 같은 파서를 쓴다 — PyYAML 이 user site 에만 깔린 러너라면 이 걸음만 멈춘다(통과가 아니라 `exit 2`). 이 호스트와 CI 러너에서는 **시스템 자리**라 `-I` 아래에서도 보인다 |
| **빈 값의 바인딩 갈래는 재지 않았다** | 변환기 바이트코드로 네 갈래를 적었다(켜짐 `1·yes·on·true` · 꺼짐 `0·no·off·false` · **빈 값은 `null`** · 그 밖은 기동 실패). 빈 값에서 생성자 기본값으로 떨어지는지는 기존 test 에 경우가 없어 재지 않았고, 단언이 어느 갈래도 받지 않아 거동에 닿지 않는다 |
| 조각 없는 host 로의 반입을 **막는 구조는 여전히 없다** | #247 의 알려진 제한 그대로이고 이 slice 가 고치지 않는다(계약 out_of_scope) |
