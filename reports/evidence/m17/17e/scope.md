# M17 / 17E — 계정 복구와 탈퇴·파기 (인증 경로 · 데이터 파기)

```yaml
milestone: M17
slice: 17e-account-recovery-withdrawal
base_sha: 01bc01c30   # main, PR #235(17H) 머지 커밋
head_sha: TBD         # 마지막 산출물 커밋(= rollback 실측 자리) — 걸음 2 이후 확정
in_scope:
  # --- 인증 쓰기 셋 (비밀번호 변경 · 전체 세션 종료 · 탈퇴 요청)
  - workflow/src/main/kotlin/bidvector/workflow/access/
  - workflow/src/test/kotlin/bidvector/workflow/access/
  - adapters/src/main/kotlin/bidvector/adapters/access/
  - adapters/src/test/kotlin/bidvector/adapters/access/
  - app/src/main/kotlin/bidvector/app/http/        # 새 controller · AccountScopedRoutes · audit 주체
  - app/src/main/kotlin/bidvector/app/wiring/      # BrowserAccessWiring · 새 파기 레인 배선
  - app/src/test/kotlin/bidvector/app/
  # --- 파기 레인 + 분류 레지스트리 + 게이트
  - workflow/src/main/kotlin/bidvector/workflow/retention/      # deletionOrderOf 재사용 · 새 파기 use case
  - workflow/src/test/kotlin/bidvector/workflow/retention/
  - adapters/src/main/kotlin/bidvector/adapters/retention/      # ACCOUNT_ERASURE_RULES · 카탈로그 술어
  - adapters/src/test/kotlin/bidvector/adapters/retention/
  - adapters/src/test/kotlin/bidvector/adapters/persistence/    # clean-migration 등재 · fixture 전수 심기
  # --- V33 (17D 의 V32 머지 뒤에 선다 — 번호 게이트)
  - adapters/src/main/resources/db/migration/V33__account_closure.sql
  # --- 계약 · web
  - openapi/bidvector-operator-api.yaml
  - web/src/api/                                   # queries · approvedOperations · generated(바이트 등식 게이트)
  - web/src/screens/                               # 설정 화면의 계정 보안 절 + 그 test(같은 디렉터리 관례)
  - web/src/AppShell.tsx                           # 공통 종료 정리(rememberCsrf(null) · queryClient.clear())를 나눠 쓸 때만
  - web/e2e/journey/                               # 여정 — 탈퇴 뒤 401
  # --- 게이트 등재 · 문서
  - config/quality/gate-tests.properties           # 새 test 클래스는 만드는 커밋에서 같이 등재
  - config/quality/architecture-policy.properties  # 새 배선 클래스는 tier + EXPECTED_EXEMPT_COUNT 두 자리
  - docs/runbook/m6-6b3-retention.md               # 분류 표 현재화 + 탈퇴 파기 절
  - docs/runbook/m7-7f-production.md               # 운영자 재설정 절차 · 낡은 「가입 endpoint 없음」 문면
  - docs/discovery/capability-map.md               # OPEN 행의 상태
  - milestone-17.md                                # 17E 결과 한 문단
  - reports/evidence/m17/17e/
out_of_scope:
  - 실제 전자우편 발송 0 — 발송 통로는 열린 결정 ②가 「M17 에 들이지 않는다」로 닫았다(운영자 승인 2026-12-01).
  - 비밀번호 찾기의 재설정 토큰 표면·수명 정책 0 (계약 D-17E-7) — 전달할 수 없는 토큰을 발급하는 공개 API 를 짓지 않는다.
  - 새 공개(미인증) 경로 0 — `RequestAuthentication.OPEN_ROUTES` 는 **불변**이다(그 집합 등식 test 가 증인).
  - 운영 DB 쓰기 0 · 운영 postgres `docker exec` 0 · sudo·systemd 0 · 운영 타이머 설치 0(파기 레인의 설치는 반입 뒤 운영자 걸음).
  - 결제·구독·organization·팀·역할 0 (마일스톤 범위 밖).
  - 계정 복구(닫은 계정을 되살리는) 경로 0 — 소유자 개입뿐이고 기능으로 짓지 않는다.
  - 백업 사본의 파기 0 — 보관 기간이 그 노출 창이고 17L 의 결정이다.
  - 약관·개인정보처리방침의 **문면** 0 (운영자·법무). 싣는 자리와 동의 기록의 범위는 팀장 결정 2(아래) 대기.
# CI 워크플로 job 의 명령 **그대로**(`.github/workflows/ci.yml`). 줄일 수 있는 단위는 job 뿐이고,
# 인증 경계 slice 라 셋을 다 돈다(15A 의 교훈 — 여정·container 스모크가 자격으로 출하 API 를 친다).
acceptance_commands:
  # --- job `check`
  - ./gradlew --no-daemon check
  - ./gradlew --no-daemon qualityBaseline
  - python3 tools/duplication-ratchet.py
  - ./tools/one-command-check.sh
  # --- job `web` (cwd: web/)
  - npm run lint                       # W-2
  - npm run typecheck                  # W-3
  - npm run gate:src-tree              # W-4
  - npm run api:types:check            # W-5 — OpenAPI 생성 타입 바이트 등식
  - npm run test                       # W-6 vitest
  - npm run gate:tests                 # W-7
  - npm run build                      # W-8
  - npm run gate:boundary-canary       # W-9
  - npm run test:e2e                   # W-11
  - ./gradlew --no-daemon :app:bootJar # W-12 — 여정 e2e 의 입력
  - npm run test:e2e:journey           # W-13 — 탈퇴 뒤 401 여정
  # --- job `container` — **전건 PR CI**. 로컬에서 도는 축: 이미지 빌드 + 위생 게이트 + compose 스모크.
  #     일회성 DB·운영자 자격 값을 job 이 만들므로 그 step 들은 CI 가 정본이다.
  - docker build -f docker/app.Dockerfile -t bidvector/app:local .
  - ./tools/image-hygiene-check.sh bidvector/app:local config/quality/image-hygiene-policy-app.properties
  - ./tools/local-tls-build.sh
rollback: reports/evidence/m17/17e/rollback.md
review_lane: verifier ∥ code-reviewer(sonnet) + **Codex 대체 sonnet 독립 통합 리뷰**
  # 되돌리기 어려운 경로(인증 · 데이터 파기 · 마이그레이션) — milestone-17 「리뷰 경로」.
  # PR 코멘트에 「Codex 대체」로 적는다(운영자 결정 2026-11-25).
```

- rollback: 공통 규율대로(원천 = 병합된 main 커밋 SHA 고정, 내 커밋만, 결과 트리 동일성).
  **파기된 행은 rollback 이 되돌리지 못한다** — 적용된 V33 의 되돌림은 파일 삭제가 아니라 새 V34 다
  (m9 ops-migrations 의 「되돌림 리허설 두 갈래」 선례). 전문은 `01_design-proposal.md` §2.13.
- **하네스 레인 변경: 없음.** 계약이 명시한 것 외 `.claude/**` 를 만지지 않는다.
- **DB 마이그레이션 slice** — 번호는 **V33** 이고 **17D(V32) 머지 뒤**에 선다. `migrationOrderGate` 의
  등식은 `읽어낸 version 다중집합 == (1..max ∖ 은퇴{10,11})` 이므로 순서가 뒤집히면 V32 가 결번이
  되어 붉는다(처방은 은퇴 등재가 아니라 뒤에 오는 레인이 번호를 당기는 것).

## 무엇을 닫는가

`milestone-17.md` 17E · 완료 조건 5(「사용자가 자기 계정을 스스로 닫고 그 계정의 행이 파기된다」).
지금 사용자는 비밀번호를 **스스로 바꿀 수 없고**(운영자 `ROTATE` 만 있다), 모든 세션을 끊을 수 없고,
계정을 닫을 수 없다. 보존 분류의 `ExemptReason.ACCOUNT_IDENTITY`·`ACCOUNT_SETTING` 이 이미 이 slice 를
가리킨다 — 「파기 경로는 계정과 함께 열린다 — 탈퇴 파기는 R-2 의 후속이 연다」.

## 착수 실측 (걸음 1 — 전문은 `_workspace/m17-17e/01_design-proposal.md`)

- **계정 소유 표 14**(= `account_id` 를 가진 13 + `account`). 17D 머지 뒤 `evaluation_snapshot` 이
  더해져 **15**.
- **append-only 트리거가 DELETE 까지 막는 계정 소유 표는 셋**: `bid_case_transition`·`bid_draft`·
  `bid_record`(전부 V21). `ml_shadow_prediction`·`evaluation_snapshot` 은 UPDATE 만 막는다.
- **파기를 실행하는 역할**: `bidvector_app` 의 DELETE 권한은 표 셋뿐이고(`notice_requirement`·
  `notice_requirement_row`·`account_construction_capacity`) 계정 소유 15 가운데 **하나**만 겹친다.
  출하 조립에는 파기 능력도 소유자 연결도 **빈으로 없다**(`RetentionWiring` 의 선언된 경계).
- 계정 식별자가 FK 없이 남는 자리 넷: `api_request_audit.subject` · `outbox.idempotency_key` ·
  `outbox.actor_detail` · `inbox.idempotency_key`.
- `account` 에 **전자우편 열이 없다**(열 일곱).

## 결정

| ID | 결정 | 상태 |
| --- | --- | --- |
| D-17E-1 | 탈퇴는 두 단계 — 요청이 닫고(`closed_at` + `revokeAllOf`, 앱 역할), 일회성 소유자 레인이 지운다. 출하 프로세스에 파기 능력을 두지 않는다 | 추천(팀장 확정 대기) |
| D-17E-2 | V33 은 입찰 이력 셋의 트리거를 「DELETE 는 표 소유자만」으로 좁힌다 — V18 의 카탈로그 allow-list 꼴(`pg_has_role(current_user, relowner, 'USAGE')`). **GRANT 는 넓히지 않는다** | 추천 |
| D-17E-3 | `account.closed_at` 은 NULL → 값으로 **한 번만** 간다(트리거) — 열 단위 GRANT 만으로는 되돌림이 열린다 | 추천 |
| D-17E-4 | 「계정 소유 표 전수」를 **술어 셋**으로 닫는다 — ① 레지스트리 ↔ `information_schema` 분할 등식 ② 카탈로그 FK(`readForeignKeyEdges`)의 `account` 참조 집합 ⊆ 파기 분류 ③ fixture 전수 심기 + 파기 뒤 계수. **열 이름 grep 0** | 추천 |
| D-17E-5 | 간접 참조 셋(`api_request_audit`·`outbox`·`inbox`)은 `Retain` — 시간 축이 지운다. `Deidentify` 분기는 짓지 않는다. 단 **탈퇴 요청 자신의 audit 주체**는 비계정 어휘로 | 추천 |
| D-17E-6 | 입찰 이력 넷도 파기 대상이다 — R-5 는 계정이 있는 동안의 규칙이고, 결제·제출확인서 저장소가 범위 밖이라 법정 보존 대상이 없다 | **운영자·법무 올림** |
| D-17E-7 | 비밀번호 찾기는 **표면도 토큰 수명도 짓지 않는다** — 기존 `AccountProvisioning.rotate` 를 쓰는 운영자 재설정 절차를 runbook 에 둔다(새 코드 0) | 추천 |
| D-17E-8 | 비밀번호 변경은 운영 명령(`rotate`)이 아니라 좁은 포트. `SIGN_UP_POLICY` 적용 · 현재 비밀번호 재확인(실패는 로그인과 같은 계수·잠금) · 성공 시 전체 폐기 + 재발급(`JdbcSignInCompletion.complete` 재사용) | 추천 |
| D-17E-9 | 전체 세션 종료는 **현재 세션도 끊는다** | 추천 |
| D-17E-10 | 같은 `login_name` 재가입은 파기 뒤에 열린다(닫힌 계정이 그 이름을 쥔다) — 화면 문면에 적고 test 로 잠근다 | 추천 |
| D-17E-11 | 약관·개인정보처리방침은 **싣는 자리 + 동의 기록**(`account_agreement`)만. 문면은 placeholder 이고 「운영 단계 전환」의 선행 조건 | **팀장 결정 2 대기(쪼갤 것을 추천)** |
| D-17E-12 | 걸음 2 는 우회 ⑨·⑫ 실측으로 시작한다 — 미발송 `outbox` 가 탈퇴 뒤 발송되는지 · 진행 중 run 과의 경합. 그 둘이 설계를 바꿀 수 있는 유일한 미결 | 추천 |

## 하네스 레인 변경

없음. 계약·evidence·구현만 만지고 `.claude/**` 는 건드리지 않는다.

## 걸음

**걸음 1(이 커밋)** — 실측 · 설계 제안 · 계약 초안. 코드 0 · 무거운 빌드 0. 보고하고 턴을 끝낸다.

**걸음 2 이후** — 팀장이 D-17E-1·D-17E-11 과 걸음 순서를 확정한 뒤. 17D 머지 전에는 V33 과 닿지 않는
것부터: 우회 ⑨·⑫ 실측 → 인증 쓰기 셋(RED 먼저) → 레지스트리·게이트 술어 셋 → V33(17D 머지 뒤) →
파기 레인 → web. 각 걸음은 `git add <in_scope 경로> && git commit -m … -- <같은 경로들>`.
