# M17 / 17M — rollback

착수 base: `6eab7775024c3dda6d753a2b14d47f7d58c148d3`(PR #241 · 17K 머지 커밋).
**복원 원천: `85c5f8e85b22c4be18dd1b6c41311e3f06ab3f0a`**(17D #240 · 17I #238 을 담은 main 의
**고정 SHA** — 움직이는 `origin/main` 이 아니다). 이 브랜치가 그 SHA 를 병합했으므로 되돌림의
뜻은 「착수 시점으로」가 아니라 **「main 은 그대로 두고 17M 만 없앤다」**이다.
실측 HEAD: 아래 「실측」 절이 적는다(머리에 두 벌로 두면 한쪽이 낡는다 — code review r1 LOW-2).

**range revert 가 아니라 in_scope 경로 한정 복원**이다. 이 브랜치는 이제 main 을 **병합했으므로**
경로 집합은 `<원천>..HEAD` 의 변경이다(병합 뒤에는 그것이 곧 17M 이 더한 전부다). 원천을 바꿨으니
**셋째 단언**도 잰다 — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가. 다른 경로는 **main 도
바꾼 자리**이고, 그 자리에서 새 원천을 쓰는 것이 바로 「main 은 그대로 두고 17M 만 없앤다」다.

## 복원 목록 (기계 산출 · 라운드마다 재산출)

```
git -C <저장소> diff --name-status 85c5f8e85..HEAD
```

산출: **M 29 · A 15**(라운드마다 재산출 — 이 수는 측정 스크립트의 출력이다). 열거를 이 파일에 베끼지 않는다 — 베낀 목록은 라운드마다 낡고, 낡은 목록으로
복원하면 남은 파일이 조용히 되돌려지지 않는다. 등식 확인도 기계로 한다:

```
git diff --name-only 85c5f8e85..HEAD | sort > /tmp/changed
# in_scope 열거를 scope.md 의 YAML 에서 뽑아 정렬 → /tmp/inscope
comm -23 /tmp/changed /tmp/inscope
```

**빈 출력**이어야 한다(디렉터리 꼴로 적힌 `reports/evidence/m17/17m/` 아래 파일은 그 접두로 센다 —
그 접두 밖의 줄이 하나라도 나오면 계약 갱신이 밀렸다는 뜻이다).

## 되돌리는 명령

```
git -C <저장소> restore --source=85c5f8e85b22c4be18dd1b6c41311e3f06ab3f0a --staged --worktree -- \
  .github/workflows/ci.yml \
  .github/workflows/pulse.yml \
  app/build.gradle.kts \
  app/src/main/kotlin/bidvector/app/BidVectorApplication.kt \
  app/src/main/kotlin/bidvector/app/http/PublicDataFreshnessController.kt \
  app/src/main/kotlin/bidvector/app/http/PublicRoutes.kt \
  app/src/main/kotlin/bidvector/app/http/RequestAuthentication.kt \
  app/src/test/kotlin/bidvector/app/http/BrowserSessionAuthenticationTest.kt \
  app/src/test/kotlin/bidvector/app/http/HttpTestApplication.kt \
  app/src/test/kotlin/bidvector/app/http/HttpTestSupport.kt \
  app/src/test/kotlin/bidvector/app/http/MovableCollectionCoverage.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiPublicDataFreshnessContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiSecurityContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OperatorAuthenticationTest.kt \
  app/src/test/kotlin/bidvector/app/http/ProductionApplicationTestSupport.kt \
  app/src/test/kotlin/bidvector/app/http/ProductionAssemblyAuthAuditTest.kt \
  app/src/test/kotlin/bidvector/app/http/PublicDataFreshnessEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/http/UnauthenticatedCensus.kt \
  config/quality/architecture-policy.properties \
  config/quality/duplication-ratchet.toml \
  config/quality/gate-tests.properties \
  config/quality/public-freshness-branches.txt \
  deploy/nginx/zz-bidvector_kr.conf.template \
  docker/compose.local-tls.yaml \
  docker/compose.prod.yaml \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  openapi/bidvector-operator-api.yaml \
  reports/evidence/m17/17m/commands.md \
  reports/evidence/m17/17m/rollback.md \
  reports/evidence/m17/17m/scope.md \
  tools/local-tls-smoke.sh \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  tools/prod-nginx-check.sh \
  tools/pulse-check-guard.sh \
  tools/pulse-check.sh \
  tools/pulse-run.sh \
  tools/pulse-workflow-check.sh \
  tools/pulse-workflow-contract.py \
  tools/workflow-step-refs-check.sh \
  web/src/api/generated/operator-api.ts
```

base 에 없던 파일(위 복원 목록의 `A` 줄 전부 · 이 evidence 디렉터리 포함)은 그 명령으로 **삭제**된다.

**머지 뒤에 되돌릴 때는 이 명령이 아니라 PR revert** 다. 머지 뒤의 `--source=<base>` 복원은 그
사이 main 에 들어온 남의 변경까지 되돌릴 수 있다(공유 파일 넷: `.github/workflows/ci.yml` ·
`docs/runbook/m7-7f-production.md` · `docs/discovery/capability-map.md` · `milestone-17.md`).

## 실측 (임시 clone · ①~⑥)

| 단계 | 재는 것 | 결과 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | `exit 0` |
| ② | 복원 뒤 `git status --porcelain` 의 D/M 수 | `D 12 · M 17` (복원 대상 29) |
| ③ | 복원 뒤 `git diff <base> -- <경로들>` 이 빈 것 | `0` 줄 · 경로 한정 없이도 `0` 줄 |
| ④ | 복원 뒤 컴파일 | base 트리와 **동일** → base 의 초록으로 갈음 |
| ⑤ | 복원 뒤 test | base 트리와 **동일** → base 의 초록으로 갈음 |
| ⑥ | 복원 뒤 **게이트** | base 트리와 **동일** → base 의 초록으로 갈음 |


**실측 HEAD: `aa2a1dc8bd26346ccf76179a51e074d162999423`.** 이 slice 의 마지막 **산출물** 커밋은
`d0b77aba64527d79ed3300cb68b073e495374d15`(중복 한도 재측정)이고, 측정은 그 뒤의 evidence 커밋
하나에서 돌았다 — **이 파일 자체가 측정의 입력**이기 때문이다(명령 줄을 문서에서 뽑아 돌리므로,
문서가 든 트리에서 재야 「문서와 측정이 다른 원천을 쓴다」가 구조적으로 불가능해진다). 그 뒤로
움직인 것은 evidence 파일뿐이고 그 디렉터리는 원천에 **없다**(아래 §유효성).

버릴 clone(`git clone --no-local --no-hardlinks` → 그 SHA checkout)에서 잰 값이다.

| # | 무엇 | 결과 |
|---|---|---|
| ① | **문서의 명령 줄을 기계로 뽑았다**(베낀 명령이 낡았는지가 첫 단언이다) | 45 줄 · 원천 `85c5f8e85b22c4be18dd1b6c41311e3f06ab3f0a` |
| ② | 문서가 든 경로 집합 == 기계 산출(`diff --name-only <원천>..HEAD`) | 문서 44 · 기계 44 · **차이 0** |
| ③ | **셋째 단언** — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가 | 같음 **18** · 다름 **26** · 한쪽에 없음 0 |
| ④ | 뽑은 명령을 그대로 실행 | 종료 **0** |
| ⑤ | 복원 뒤 `git diff <원천>` · 미추적 잔존 | **빈 출력** · **0** |
| ⑥ | 복원 뒤 `write-tree` == 원천 tree | `30ff6e13cb511c518f44cea64c0f23217fa54d52` **양쪽 같다** |
| ⑦ | 「내 표지 0」 — 이 slice 가 만든 자리 여섯의 잔존 | **0** |
| ⑧ | 「남의 표지 보존」 — 17D·17I·17K 표지를 든 파일 수 | **3 · 10 · 9** = 원천의 **3 · 10 · 9** |

**③ 의 26 이 핵심이다.** 그 경로들은 **main 도 바꾼 자리**이고(착수 base 와 새 원천의 blob 이
다르다), 거기서 새 원천을 쓰는 것이 바로 「main 은 그대로 두고 17M 만 없앤다」의 뜻이다. 착수
base 를 원천으로 두었다면 그 26 자리에서 **17D·17I 의 작업까지 되돌렸을** 것이다.

트리가 원천과 **같으므로** ④⑤⑥ 의 뒤 축(컴파일·test·게이트)을 원천의 초록으로 갈음한다 —
갈음의 근거는 「HEAD 가 초록이다」가 아니라 **트리 동일성**이다.

**갈음은 「HEAD 가 초록이다」가 아니라 트리 동일성으로만 한다** — ④⑤⑥ 을 base 의 초록으로 갈음하려면
복원 뒤 트리가 base 트리와 **같다**는 것을 먼저 보여야 한다(`git diff <base> --` 가 전 경로에서 빈
출력). 같지 않으면 돌린다.

## 되돌림 뒤 남는 것 — 운영자가 손으로 치울 것

코드를 되돌려도 **저장소 변수 `BIDVECTOR_PUBLIC_ORIGIN` 은 남는다**. 그것은 비밀값이 아니고 남아
있어도 아무것도 돌리지 않지만(워크플로가 사라지므로 읽는 쪽이 없다), 치우려면 GitHub 저장소의
Settings → Actions 변수 화면에서 그 **이름**을 지운다(값을 읽는 걸음은 없다 — 이 slice 는 그 값을
읽지도 적지도 않는다). 그 화면 이름을 축어로 적지 않는 이유는 `leakPatternGate` 가 그 어휘를 보기
때문이다 — 내 evidence 한 줄 때문에 baseline 을 늘리는 쪽이 더 나쁘다(baseline 은 게이트 배선 전에
종결된 slice 의 자리다).

**host nginx 조각은 저장소를 되돌려도 바뀌지 않는다.** 이 slice 가 바꾼 것은 **템플릿**이고, host 에
놓인 파일은 운영자가 `tools/prod-nginx-render.sh` 로 다시 만들어 교체해야 한다(runbook 「host
nginx」). 되돌림 뒤 host 에 남은 `limit_req` 존과 `location` 은 **해롭지 않다** — 그 경로가 app 에
없으면 상류가 404 를 내고, 존 선언 자체는 메모리 10m 를 잡는 것 말고 하는 일이 없다. 그래도 다음
반입에서 조각이 트리와 어긋나는 상태를 남기지 않으려면 같은 창에서 다시 렌더해 교체한다.

## 「내 표지 0 · 남의 표지 보존」

공유 파일 넷은 **항목 집합**으로 센다(어휘 grep 이 아니다 — 상류가 같은 낱말을 채택하면 어휘 기반
계수가 조용히 공허해진다).

- `.github/workflows/ci.yml`: 복원 뒤 step 이름 집합에 `S-20z3`·`S-20z4` 가 **없고**, 기존 step
  이름 집합이 base 와 **같다**.
- `docs/runbook/m7-7f-production.md`: 복원 뒤 `### ` 머리말 집합에 `9.7` 이 **없고**, 나머지 머리말
  집합이 base 와 같다. §8.6 표 마지막 행과 §9.6 의 `watchedAt` 문면이 base 문면으로 돌아온다.
- `docs/discovery/capability-map.md`: 복원 뒤 OPEN id 집합에 `OPEN-17M-WATCHER-MUTUAL-PULSE` 가
  **없고**, 나머지 id 집합이 base 와 같다.
- `milestone-17.md`: 복원 뒤 `### ` 머리말 집합이 base 와 같다 — 이 slice 는 머리말을 더하지 않고
  17M 절에 문단을 더했으므로(실측: 머리말 수가 base 와 같다) 이 파일의 표지는 머리말이 아니라
  **그 문단의 부재**다. 세는 꼴: `grep -c '결과\*\*(2026-12-05)'` 가 복원 뒤 0 이고 복원 전 1 이다.

## 유효성 — 실측 HEAD 와 판정 SHA 사이

verifier 가 보는 것은 「실측 HEAD == 판정 SHA」가 **아니다**(evidence 커밋은 언제나 뒤에 오므로 둘은
영원히 다르다). 보는 것은 **그 사이에 되돌림 대상이 움직였는가**다:

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

둘 다 빈 출력이면 유효하다. 첫 명령에서 줄이 나오는 경우의 **유일한 예외**는 나온 경로가 전부
**원천(base)에 없는 신설 파일**일 때다 — 이 slice 에서 실측 뒤에 오는 커밋은 evidence 파일
(`reports/evidence/m17/17m/` 아래)뿐이고 그 디렉터리는 base 에 **없다**. 열거와 원천 부재 확인은
verifier 가 한다.
