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
  # ↓ 계약 갱신 ① (레인, 2026-12-04) — 그 「나눠 쓸 때」가 왔다. 전체 세션 종료도 현재 세션을
  #   끊으므로(D-17E-9) 셸의 로그아웃과 **같은 정리**가 필요하다. 사본을 두면 한쪽만 고쳐지는 날
  #   앞 사람의 서버 상태를 든 캐시가 남고, 중복 래칫도 그 쌍을 잡는다 — 한 자리로 뽑는다.
  - web/src/session/                               # endSession.ts — 세션 종료 뒤 클라이언트 정리 한 자리
  - web/e2e/journey/                               # 여정 — 탈퇴 뒤 401
  # --- 파기 레인의 운영 래퍼 (R-1 / D-17E-13) — 선례 `tools/prod-*.sh` 일곱
  - tools/prod-account-purge.sh                    # 신설 래퍼(종료 코드 case + 통과는 exit "$rc")
  - tools/prod-guards-check.sh                     # 러너 ↔ 래퍼 case ↔ runbook 표의 코드 등식 단언
  # --- 게이트 등재 · 문서
  - config/quality/gate-tests.properties           # 새 test 클래스는 만드는 커밋에서 같이 등재
  - config/quality/architecture-policy.properties  # 새 배선 클래스는 tier + EXPECTED_EXEMPT_COUNT 두 자리.
                                                  # 새 handler 는 app.surface.api.handlers, 새 workflow 타입은
                                                  # tier2.allowed-workflow-types(등식), 새 경계 메서드는
                                                  # app.adapter.member-call-pairs
  - docs/runbook/m6-6b3-retention.md               # 분류 표 현재화 + 탈퇴 파기 절
  - docs/runbook/m7-7f-production.md               # 운영자 재설정 절차 · 낡은 「가입 endpoint 없음」 문면
  - docs/discovery/capability-map.md               # OPEN 행의 상태
  - milestone-17.md                                # 17E 결과 한 문단
  - reports/evidence/m17/17e/
  # ↓ 계약 갱신 ② (수정 라운드 1·2, 2026-12-06) — 판정 셋을 닫으며 **밖에 있던 경로**를 등재한다.
  #   in_scope 는 장식이 아니라 세 술어의 입력이다(커밋 스테이징 · clean-tree 게이트 · 「slice 의
  #   커밋 집합은 range 가 아니라 in_scope 경로의 변경」). 밖에 있는 파일은 그 게이트가 **더러움을
  #   보지 못한다** — 신설 production 파일 하나가 실제로 그 밖에 있었다.
  - app/src/main/kotlin/bidvector/app/retention/   # 신설 파기 러너(종료 코드 열거 · 마침 줄)
  - web/config/journey-specs.txt                   # 여정 등록부 — 새 spec 은 그 집합 등식이 받는다
  - adapters/src/main/kotlin/bidvector/adapters/persistence/       # 신설 LockWait.kt — 잠금 상한을 쓰는 자리가 둘이 되어 뽑았다
  - adapters/src/main/kotlin/bidvector/adapters/notificationinbox/ # R-2 질의 셋의 셋째(청중)
  - adapters/src/test/kotlin/bidvector/adapters/notificationinbox/ # 그 질의를 실 DB 로 잠그는 자리
  - adapters/src/test/kotlin/bidvector/adapters/profile/           # V33 뒤 격리 게이트의 등재 사유
  - tools/prod-env.sh                              # 공유 술어를 모은 자리(17I 의 사본 둘 → 하나)
  - tools/prod-deploy.sh                           # 그 술어의 호출부(반입) — 두 열 대조로 동등성 실측
  - tools/prod-requirement-disposal.sh             # 그 술어의 호출부(요건 처분)
  - web/src/paths.ts                               # LOGIN_PATH 한 자리(새 사본을 지웠다)
  - web/src/LoginScreen.tsx                        # 세션 종료 사유 문면(D-17E-17)
out_of_scope:
  - 실제 전자우편 발송 0 — 발송 통로는 열린 결정 ②가 「M17 에 들이지 않는다」로 닫았다(운영자 승인 2026-12-01).
  - 비밀번호 찾기의 재설정 토큰 표면·수명 정책 0 (계약 D-17E-7) — 전달할 수 없는 토큰을 발급하는 공개 API 를 짓지 않는다.
  - 새 공개(미인증) 경로 0 — `RequestAuthentication.OPEN_ROUTES` 는 **불변**이다(그 집합 등식 test 가 증인).
  - 운영 DB 쓰기 0 · 운영 postgres `docker exec` 0 · sudo·systemd 0 · 운영 타이머 설치 0(파기 레인의 설치는 반입 뒤 운영자 걸음).
  - 결제·구독·organization·팀·역할 0 (마일스톤 범위 밖).
  - 계정 복구(닫은 계정을 되살리는) 경로 0 — 소유자 개입뿐이고 기능으로 짓지 않는다.
  - 백업 사본의 파기 0 — 보관 기간이 그 노출 창이고 17L 의 결정이다.
  - **약관·개인정보처리방침의 자리와 동의 기록 전부**(`account_agreement` 표 · 가입 동의 요구 ·
    문면 자산) — 팀장이 후속 slice **`17E-2`** 로 따로 연다(설계 검토 2026-12-04). 이 slice 는 그것을
    짓지 않고 V33 에서도 빠진다. 사유: 의존이 운영자·법무 문면 하나뿐이고 인증·파기 경로와 닿지
    않는다 — 같은 PR 에 두면 되돌리기 어려운 경로의 리뷰가 문면 논의에 묶인다.
  - **파기 레인의 운영 설치 0**(unit·timer 활성화 · 운영 호스트의 첫 실행) — 설치는 반입 뒤 운영자
    걸음이다(17J·17K·17M 과 같은 꼴). 이 slice 는 래퍼·unit 문면·가드 단언과 **로컬 실측**까지다(R-1).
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
review_lane: verifier ∥ code-reviewer(sonnet) ∥ Codex(한 라운드)
  # 되돌리기 어려운 경로(인증 · 데이터 파기 · 마이그레이션) — milestone-17 「리뷰 경로」.
  # 착수 때는 「Codex 대체 sonnet 독립 통합 리뷰」로 적었다(운영자 결정 2026-11-25). 운영자가
  # 2026-12-04 에 Codex 를 다시 쓰게 해 이 slice 는 Codex 를 탔다 — 사실은 milestone-17 「M17 종결」.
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

설계 검토 2026-12-04(팀장)에서 **D-17E-1·2·3·4·5·7·8·9·10·12 가 추천안대로 확정**됐다. D-17E-6 과
파기 창은 **위임(2026-12-03 「추천으로 정해서 처리」)에 따라 팀장이 추천안으로 닫았다** — 운영자의
말로 적지 않는다. D-17E-11 은 `17E-2` 로 빠졌다(out_of_scope).

| ID | 결정 | 상태 |
| --- | --- | --- |
| D-17E-1 | 탈퇴는 두 단계 — 요청이 닫고(`closed_at` + `revokeAllOf`, 앱 역할), 일회성 소유자 레인이 지운다. 출하 프로세스에 파기 능력을 두지 않는다 | **확정** |
| D-17E-2 | V33 은 입찰 이력 셋의 트리거를 「DELETE 는 표 소유자만」으로 좁힌다 — V18 의 카탈로그 allow-list 꼴(`pg_has_role(current_user, relowner, 'USAGE')`). **GRANT 는 넓히지 않는다** | **확정** |
| D-17E-3 | `account.closed_at` 은 NULL → 값으로 **한 번만** 간다(트리거) — 열 단위 GRANT 만으로는 되돌림이 열린다 | **확정** |
| D-17E-4 | 「계정 소유 표 전수」를 **술어 셋**으로 닫는다 — ① 레지스트리 ↔ `information_schema` 분할 등식 ② 카탈로그 FK(`readForeignKeyEdges`)의 `account` 참조 집합 ⊆ 파기 분류 ③ fixture 전수 심기 + 파기 뒤 계수. **열 이름 grep 0** | **확정** |
| D-17E-5 | 간접 참조 셋(`api_request_audit`·`outbox`·`inbox`)은 `Retain` — 시간 축이 지운다. `Deidentify` 분기는 짓지 않는다. 단 **탈퇴 요청 자신의 audit 주체**는 비계정 어휘로 — **성공한 탈퇴만**이다. 거부된 시도(재확인 실패)는 계정 라벨로 남는다: 세션을 쥔 쪽의 재확인 두드리기가 장부에서 그 계정과 끊기지 않게 하려는 것이다. 그 대가로 오타 뒤 성공한 탈퇴는 「그 번호가 탈퇴를 시도했다」는 행 하나를 감사 보존 기간 동안 남긴다(알려진 제한 · cr CR3-2) | **확정** |
| D-17E-6 | 입찰 이력 넷도 파기 대상이다 — R-5 는 계정이 있는 동안의 규칙이고, 결제·제출확인서 저장소가 범위 밖이라 법정 보존 대상이 없다 | **확정 — 위임에 따라 팀장이 추천안으로 닫았다.** 법무 확인 항목 추가는 `OPEN-17E-BID-HISTORY-LEGAL-HOLD` |
| D-17E-7 | 비밀번호 찾기는 **표면도 토큰 수명도 짓지 않는다** — 기존 `AccountProvisioning.rotate` 를 쓰는 운영자 재설정 절차를 runbook 에 둔다(새 코드 0) | **확정** |
| D-17E-8 | 비밀번호 변경은 운영 명령(`rotate`)이 아니라 좁은 포트. `SIGN_UP_POLICY` 적용 · 현재 비밀번호 재확인(실패는 로그인과 같은 계수·잠금) · 성공 시 전체 폐기 + 재발급(`JdbcSignInCompletion.complete` 재사용) | **확정** |
| D-17E-9 | 전체 세션 종료는 **현재 세션도 끊는다** | **확정** |
| D-17E-10 | 같은 `login_name` 재가입은 파기 뒤에 열린다(닫힌 계정이 그 이름을 쥔다) — 화면 문면에 적고 test 로 잠근다 | **확정** |
| D-17E-11 | 약관·개인정보처리방침은 **싣는 자리 + 동의 기록**(`account_agreement`)만. → **후속 slice `17E-2`** 로 빠졌다(out_of_scope) | **이 slice 밖** |
| D-17E-12 | 걸음 2 는 우회 ⑨·⑫ 실측으로 시작한다 — 미발송 `outbox` 가 탈퇴 뒤 발송되는지 · 진행 중 run 과의 경합. 그 둘이 설계를 바꿀 수 있는 유일한 미결 | **확정 · 실측 완료**(§「우회 ⑨·⑫ 실측」) |

## 설계 검토가 지목한 다섯(R-1~R-5)의 처분

| ID | 처분 | 무엇이 막는가(걸음 2 이후의 게이트·test) |
| --- | --- | --- |
| **R-1** | **파기 레인은 독립 unit·timer 다 — 보존 레인에 얹지 않는다**(아래 D-17E-13) | 운영 타이머 11 에 보존이 없다는 실측이 근거. 래퍼 종료 코드 등식 · unit 문면 가드 단언 · 창 초과 계수 질의 |
| **R-2** | 계정을 읽는 **production 질의 셋 전수**에 처분을 건다(아래 D-17E-14) | 질의별 거동 test + 상수 축 게이트. 닫힌 계정 로그인은 기존 `SignInOutcome.Refused` 하나로 접힌다(존재 비노출) |
| **R-3** | 창 안의 같은 식별자 가입은 **거부하고 그 문면은 기존 `RefusedDuplicate` 와 같다**(D-17E-10 의 귀결) | 가입 중복 질의는 닫힌 계정도 **본다**(면제 사유로 등재). 파기 뒤 재가입 + 「새 계정이 옛 행을 하나도 보지 못한다」 test |
| **R-4** | 계정당 한 트랜잭션 · FK 위상 정렬 · fixture 전수 심기 뒤 **내 계정 0 · 남의 계정 불변** 두 계수 | 게이트 술어 셋(D-17E-4). 변이: 새 `account_id` 표를 더하고 분류를 빼먹으면 붉어야 한다(바꿔치우기 + numstat) |
| **R-5** | V33 의 트리거 좁히기를 **실 PostgreSQL 에서 양쪽 다** 잰다 | 소유자 연결 = DELETE 성공 · app 역할 = **권한 거부**(42501)와 **트리거 거부**(P0001) 둘 다. 기존 `AccessPrivilegeTest` 의 `refused(...)` 꼴을 쓴다 |

### R-1 실측 — 보존 레인은 운영에서 돌지 않는다

운영 systemd unit 전수(runbook `m7-7f-production.md`)는 **타이머 11**이고 그 목록에 **보존(retention)이
없다**: collection · opening-collection · opening-promote · opening-repromote · award-collection ·
evaluation-commit · notification-relay · notification-sweep · sample-gauge · backup · cert-check.
`docker/**` 에 `bidvector.retention.mode` 가 없다는 사실은 M9 `retention-1y` evidence 가 이미
등재했다(「운영에서 아직 한 번도 돌지 않았을 수 있다」).

**귀결:** 파기를 보존 러너에 얹으면 **「닫힌 계정이 파기되지 않은 채 남는다」가 기본 상태**가 된다.
그래서 D-17E-13 으로 독립 레인을 짓는다. **완료 조건 5 의 「파기된다」가 M17 몫인 범위**를 사실대로
적는다: 이 slice 는 ⓐ 파기 use case 와 저장소 ⓑ `mode=once` 배선 ⓒ 운영 래퍼와 unit·timer 문면
ⓓ 로컬 실 PostgreSQL 에서의 파기 실측 까지다. **운영 호스트의 설치·첫 실행은 반입 뒤 운영자
걸음**이다(17J·17K·17M 과 같은 꼴). 그 전까지 운영에서는 닫히기만 하고 파기되지 않는다 — 알려진
제한으로 등재하고, 창을 넘겨 파기되지 않은 닫힌 계정을 재는 질의 한 줄을 runbook 에 둬 **17K 가 감시
갈래로 받을 수 있게** 한다(`OPEN-17E-PURGE-LAG-WATCH`).

### R-2 실측 — `account` 를 읽는 production 질의는 셋뿐이다

| 질의 | 자리 | 처분 |
| --- | --- | --- |
| `SELECT id, passphrase_hash, locked_until FROM account WHERE login_name = ?` | `AccessSql`(로그인) | **닫힌 계정을 뺀다**. 결과는 기존 `Refused` 하나로 접히므로 존재가 노출되지 않는다(계정 부재·잠금·불일치가 이미 같은 값) |
| `SELECT EXISTS (… FROM account WHERE login_name = ?)` | `AccessSql`(가입 중복) | **닫힌 계정도 본다** — R-3. 식별자를 쥐고 있는 동안 중복이어야 한다(면제 사유로 등재) |
| `SELECT id FROM account ORDER BY id` | `JdbcNotificationAudience.SELECT_ACCOUNT_IDS`(평가 커밋 청중) | **닫힌 계정을 뺀다**. `channelHolderOf` 가 최소 계정을 고르므로 그 선택도 따라 움직인다 |

그 밖에 `account` 를 FROM 하는 production 문자열은 **0**이다(나머지 매치는 전부 test). 자격 헤더 경로
(`OperatorCredentialAuthenticator`)는 `account` 를 읽지 않고, `AccountScopedRoutes.ROOTS` 의 경로에서는
**그 주체가 애초에 거부**된다(15A). 세션 경로는 `revokeAllOf` 가 끊고, 두 겹으로 세션→계정 조회에
술어를 건다.

### 우회 ⑨·⑫ 실측 (D-17E-12)

**⑨ 미발송 `outbox` 가 탈퇴 뒤 발송되는가 — 발송된다. 받는 쪽은 사용자가 아니라 운영자다.**
`outbox`·`inbox` 에는 계정 FK 가 **없고** 둘은 `Retain` 이다(D-17E-5). relay 는 `PENDING` 을 claim 해
발송하고, 발송 대상은 **전역 Telegram 채널**이다 — `channelHolderOf(accounts)` 가 **최소 계정 하나**만
그 채널을 쥐는 꼴이라(실측) 알림이 그 계정의 것이 아니다. 실린 내용은 공고 수준이고, **탈퇴한
사용자에게 가는 것은 없다**(그 사람의 `notification_inbox` 행은 파기된다). FK 가 없으므로 파기 뒤에도
relay 가 깨지지 않는다(독 행이 생기지 않는다).
→ **처분: 그대로 둔다.** 문자열 prefix 파싱으로 그 행을 집는 설계는 쓰지 않는다(§D-17E-5). 알려진
제한으로 등재하고, **계정별 외부 채널이 생기는 날**(열린 결정 ②) `outbox` 에 명시 소유자 축이
필요해진다 — `OPEN-17E-OUTBOX-OWNER-AXIS`.

**⑫ 진행 중 run 과의 경합 — 설계가 창을 비운다.** 평가 커밋 run 은 청중을 한 번 읽고 계정마다 돈다.
파기는 **닫힌 계정만** 집고 청중 질의는 **닫힌 계정을 빼므로**(R-2), 파기가 건드릴 계정은 그 run 의
청중에 애초에 없다. run 중에 닫힌 계정은 파기 레인의 다음 run(하루 주기)까지 살아 있어 그 run 이 먼저
끝난다. 더해 계정별 실패는 이미 `try/catch` 로 묶여 `failed++` 로 세어지고 run 이 죽지 않는다(실측 —
연속 실패 상한에서만 멈춘다). 최소 계정이 파기되면 `channelHolderOf` 가 다음 계정으로 옮겨 가고,
계정이 0 이면 `channelHolder == null` 로 run 이 0 건으로 정상 종료한다(실측).
→ **처분: 설계로 닫혔다.** test 로 잠근다(닫힌 계정이 청중에 없다 · 채널 보유자 이동).

## 결정 — 설계 검토가 더한 둘

| ID | 결정 | 상태 |
| --- | --- | --- |
| D-17E-13 | 파기 레인은 **독립 `mode=once` + 독립 unit·timer** 다(보존 레인에 얹지 않는다 — R-1). 주기 = **하루**. 소유자 연결 꼴과 「빈이 하나뿐」 규율은 `RetentionWiring` 을 그대로 따른다 | **확정** |
| D-17E-14 | 닫힘의 전수성은 **R-2 의 질의 셋**에 건다 — 로그인·청중은 빼고, 가입 중복은 **본다**(면제 사유 등재). 자격 헤더 경로는 `AccountScopedRoutes` 가 이미 거부한다 | **확정** |
| D-17E-15 | 닫기→파기 창 = **하루**(정책 값). 그 값이 만드는 거동을 test 로 잠근다. 개인정보처리방침·17L 보관 기간이 **같은 값**으로 말해야 한다 — `OPEN-17E-RETENTION-PROSE-PARITY` | **확정 — 위임에 따라 팀장이 추천안으로 닫았다** |
| D-17E-16 | 인증 뒤 **자기 계정에 하는 일은 별 use case** 다(`AccountSelfService`) — 접근을 세우는 `BrowserAccessWorkflow` 에 얹지 않는다. 빌려주는 자리도 따로다(`inSelfServiceScope`, 호출자 하나로 못박음) | **확정** |
| D-17E-17 | 비밀 문구 변경은 **세션을 재발급하지 않는다** — 다시 로그인한다. D-17E-8 의 「재발급」을 좁혔다 | **확정 — 팀장 승인 2026-12-06.** 화면이 **왜 로그인으로 왔는지 말하는** 것을 test 로 잠근다 |
| D-17E-18 | 파기 레인의 repo 래퍼를 짓지 않는다 | **기각 — 팀장 2026-12-06.** R-1 / D-17E-13 그대로 **짓는다**(`tools/prod-account-purge.sh`). 내가 선례로 삼은 보존 일회 레인은 선례가 아니라 **R-1 이 실측한 그 실패 사례**다 — repo 래퍼·unit 이 없어 운영에서 한 번도 돌지 않았다 |

### D-17E-16 의 근거 — 접근을 세우는 일과 인증 뒤 자기 관리를 나눈다

전체 세션 종료를 `BrowserAccessWorkflow` 에 얹었더니 `detekt.TooManyFunctions` 가 붉었다(함수 12,
한도 11). **억제도 baseline 등재도 하지 않았고, 한도를 올리지도 않았다** — 세는 수를 낮추는 쪽이
아니라 꼴을 고쳤다. 계수는 신호였을 뿐이고 고친 이유는 셋이다.

- **값 획득 축이 좋아진다.** `AccountSelfService` 가 쥔 포트는 세션 저장소 하나다 —
  `BrowserSessionKeySource`·`SignInCompletionPort`·`AccountSignUpPort` 를 받지 않는다. 그래서
  「세션을 만드는 함수는 `signIn` 하나」가 이 표면이 늘어도 **포트 부재로** 선다(앞 판에서는 같은
  class 에 난수원이 있었고 그 단언은 함수 열거에 의존했다).
- **입력의 출처가 섞이지 않는다.** 접근을 세우는 함수는 제시된 자격·쿠키를 받고, 자기 관리 함수는
  **인증이 이미 낸** `AccountId` 를 받는다.
- **V33 이 여기에 둘 더 붙인다**(비밀 문구 변경 · 탈퇴 요청). 한 class 에 두면 그 라운드에 같은
  한도를 다시 만나고, 그때는 함수가 하나가 아니라 넷이라 쪼개는 비용이 더 크다.

선례는 `AccountProvisioning` 이다 — 운영자 명령 경로를 **다른 타입**으로 두어 요청 경로가 그것을
주입받지 못하게 한 선택이고, 빌려주는 경계의 꼴도 같다. 새 경계 메서드는 호출자가 하나로
못박힌다(`app.adapter.member-call-pairs` 에 등재, fail-closed) — 자기 관리 아닌 호출이 그 자리로
들어오려면 게이트 설정을 먼저 바꿔야 한다. 새 `workflow` 타입은 ② 층 참조 **등식**에도 등재했다
(`app.assembly.tier2.allowed-workflow-types`).

### D-17E-17 의 근거 — 재발급을 좁힌 것과 그 대가

계약 D-17E-8 은 「성공 시 전체 폐기 + **재발급**(`JdbcSignInCompletion.complete` 재사용)」이었다.
그 괄호를 따르면 자기 관리 use case 가 **세션을 만드는 포트 둘**(`BrowserSessionKeySource` ·
`SignInCompletionPort`)을 쥐어야 하고, 그러면 D-17E-16 이 세운 단언(「세션을 만드는 포트가 여기
없다」)이 그 자리에서 무너진다. 둘 다 확정이라 한쪽을 좁혔다.

좁힌 쪽이 **더 좁은 권한**이다: 자격이 바뀐 순간 그 계정의 세션이 예외 없이 끊기고, 새 세션을
내주는 경로가 자기 관리 표면에 생기지 않는다. 대가는 UX 하나 — 바꾼 사람이 다시 로그인한다.
화면이 누르기 전에 그 사실을 적는다.

**되돌리기 쉽다**: 포트 둘을 생성자에 더하고 성공 갈래에서 발급을 부르면 된다. 그래서 구현을
멈추지 않고 진행했고, 판정 자리에 올린다.

### D-17E-18 이 기각된 자리 — 「선례」가 실패 사례였다

내가 든 근거는 「가장 가까운 선례(보존 일회 레인)에 repo 래퍼가 없다」였다. **그 관찰은 맞고 추론이
틀렸다**: 그 레인에 래퍼·unit 이 없다는 사실이 바로 R-1 이 실측한 것이고, 그래서 **운영에서 한 번도
돌지 않았다**. 그 꼴을 따르면 완료 조건 5 의 「파기된다」가 운영에서 서지 않는 것이 기본 상태가
되고, 되돌릴 수 없는 삭제를 운영자가 손으로 쓴 host 스크립트에 맡기게 된다.

팀장 판정(2026-12-06)대로 계약 in_scope 그대로 짓는다 — 래퍼 · 러너 ↔ 래퍼 `case` ↔ runbook 표의
코드 등식 · unit·timer 문면(설치는 운영자 걸음) · runbook §4.5 를 래퍼 기준으로.

**얇게 갔다**: 모양은 `tools/prod-sample-gauge.sh` 를 그대로 따르고 전제는 전부 `tools/prod-env.sh`
의 공유 술어다(새 helper 0). 다른 것은 둘뿐이다 — ① 소유자 자격으로 돈다(자격 **값**은 `-e NAME`
으로 이름만 싣는다) ② 되돌릴 수 없는 삭제라 전제가 하나 더 있다(「지우려는 DB 가 이 스택이
가리키는 그 DB 인가」 — 그 술어는 **17I 가 세워 main 에 들여온다**. 사본을 짓지 않고 자리를
표시해 두었고, 그 전까지 이 레인은 운영에 설치되지 않는다).

종료 코드 등식은 **기존 공유 함수에 등재**했다(`_exit_code_equation_check`). runbook 표 쪽은
절이 보존 runbook 에 살아서 `_rb_section`·`_rb_code_table` 에 **파일 인자를 더했다**(사본 helper 를
두지 않고 기본값은 `$RB` 그대로). 세 집합이 `{0 1 2 3 4 7}` 로 같다 — 흘려보내는 러너 값은
`case` 가지 라벨에서 뽑고 잠금 값은 공유 술어에서 뽑는다(손으로 적은 수 0).

### 자격 열 UPDATE 권한의 값 획득 축 — 이미 열린 경계다

self-service 비밀번호 변경은 `GRANT UPDATE (passphrase_hash, updated_at) ON account` 를 요구한다
(`AccountProvisioning.rotate` 의 UPDATE 는 **소유자 연결**에서만 돈다 — `AccountCommandWiring` 이
`bidvector.account.mode` 일회성 레인이고 거기서 `ownerDataSource` 를 쓴다, 실측).

그 권한이 SQL 주입 위협을 **넓히지 않는다**는 것을 실측으로 적는다: 앱 역할은 이미
`GRANT SELECT ON account`(해시 읽기)와 **`GRANT SELECT, INSERT ON browser_session`** 을 가진다 —
`session_digest` 는 쿠키 원문의 SHA-256 이므로 **임의의 digest 로 세션 행을 심어 어떤 계정이든 가장할
수 있다**(오늘의 경계). 비밀번호 교체는 그보다 좁고 **사용자가 알아차리는** 경로다. 넓히는 것이 0 이고
얻는 것이 self-service 라 그 교환을 받는다 — 근본은 `OPEN-17E-SESSION-ROW-FORGERY`(RLS 부재와 같은
축이고 이 slice 가 열 수 없다).

## (2b) 값 획득 축 — 이 slice 가 더한 public 표면 전수

「밖에 무엇을 허락하는가」를 표면마다 적는다. **「경계로 처리」 행도 실측했다** — 그 문장이 참인
근거를 같은 줄에 둔다.

| 표면 | 밖에 허락하는 것 | 무엇이 막는가(실측) |
| --- | --- | --- |
| `POST /api/account/sessions/revoke-all` | 그 계정의 세션 행을 폐기한다 | 권한을 **줄이기만** 한다. 계정은 인증이 낸 `AccountId` 뿐이고 요청 값으로 그 타입을 짓는 길은 `AccountBindingGuard` 가 **짓는 층에서** 막는다. 자격 헤더 주체는 401(계정 전용 뿌리) |
| `POST /api/account/passphrase` | 자격을 바꾼다 — **이 slice 가 요청 경로에 들인 가장 큰 권한** | **행 조건**: 「지금 저장된 해시 == 검증 때 읽은 해시」일 때만 쓴다. 세션을 훔쳐도 현재 비밀 문구를 모르면 0 행(실 PostgreSQL 실측, `AccessPrivilegeTest`). 실패는 로그인과 같은 계수·잠금 |
| `POST /api/account/withdrawal` | 계정을 **되돌릴 수 없게** 닫는다 | 같은 행 조건 + V33 트리거(값 → NULL·값 → 다른 값 모두 거부, 소유자에게도). 비소유자가 닫으면 시각을 **DB 가** 찍는다(창을 미래로 못 민다) |
| `AccountSelfService`(workflow) | 인증된 계정이 자기 것에 하는 일 | 세션을 만드는 포트를 **쥐지 않는다**(`BrowserSessionKeySource`·`SignInCompletionPort`·`AccountSignUpPort` 0) — 「세션을 만드는 함수는 `signIn` 하나」가 열거가 아니라 **포트 부재**로 선다 |
| `AccountSelfWritePort`(workflow) | 자격 교체·닫기 두 쓰기 | 두 메서드 다 `verified` 를 받는다 — 조건 없는 교체(`AccountProvisioningPort.replaceHash`)는 **여전히 소유자 연결 전용**이다 |
| `AccountErasureRegistry`(adapters, `internal`) | 표마다 「지움·보존」 분류 | 카탈로그 술어 셋(스키마 분할 등식 · FK 자식 포함 · **선언 열 == 카탈로그 열**). 분류 없는 `account_id` 표가 들어오면 붉는다 — 17D 의 `evaluation_snapshot` 이 실제로 그렇게 잡혔다 |
| `accountErasureStore(dataSource)`(adapters, 공개 팩토리) | 계정 소유 행 **전수**를 지우는 능력 | 구현 class·레지스트리는 `internal`. 부르는 자리는 조건부 배선 하나이고 그 배선은 빈을 남기지 않는다. 앱 역할에는 DELETE 권한이 없고 입찰 이력 셋은 트리거가 **표 소유자만** 통과시킨다(둘 다 실측) |
| `ownerDataSource(properties, name)`(app.wiring, `internal`) | 표 소유자 자격의 연결 | 반환 타입이 **`DataSource`**(구현 타입이 아니다) — 호출자가 URL·자격을 **다시 쓰는** 표면에 닿지 못한다. 게이트 둘: 타입을 이름 부르는 class == 이 파일 하나 · **부르는 class == 등재된 배선 넷**(바이트코드 참조 · 다섯째 호출자 변이에서 붉음 실측) |
| `tools/prod-account-purge.sh`(운영 래퍼) | 운영 DB 에서 되돌릴 수 없는 삭제를 **시작**한다 | 공유 전제 묶음(잠금 둘 · 반입 기록·트리 · 설정 통로 · 일회 컨테이너 · host 여력) + **「지울 DB == 이 스택의 DB」**. 어긋나면 질의 0 회로 3. 자격 값은 `-e NAME` 으로 이름만 싣는다(argv·`set -x` 어디에도 없다). 종료 코드 세 갈래 등식(러너 ↔ `case` ↔ runbook 표) |
| `_prod_app_db_matches`(prod-env.sh, 공유 술어) | URL 전체 대조와 **자격 가림** | 17I 가 두 자리에 둔 사본을 모았다. 가림 **두 축**(`?매개변수` · `//사용자:암호@호스트`)을 가드가 잰다 — 뒤 축은 17I 때 미측정이었고(R6-7) 이 slice 가 변종 fixture 로 세웠다(그 URL 에 `?` 가 없어야 그 축이 측정된다) |

**새 무인증 표면은 0 이다** — `OPEN_ROUTES` 불변이고, 무인증 전수 세 자리(두 축 등식: 무인증 200
집합 · 401 아닌 집합)가 병합 뒤에도 초록이다. 계정 전용 뿌리라 POST 전용 경로도 405 로 새지 않는다
(필터가 디스패치 **전에** 401 을 낸다).

### 수정 라운드 1 이 더한 표면 다섯

| 표면 | 밖에 허락하는 것 | 무엇이 막는가(실측) |
| --- | --- | --- |
| `--max-accounts <N>`(래퍼 플래그) · `bidvector.purge.max-accounts`(속성) | 한 run 의 파기 제동을 **올린다** | 기본값이 정책 상수 자체라 두 벌이 아니다. 모양이 아니면 전제 실패 3(러너 예외로 흘리지 않는다). 올린 run 은 시작 줄에 그 값을 싣는다. 내릴 수는 있어도 **끄는 값이 없다**(1 미만 거절) |
| 종료 코드 `5`(`REFUSED_TOO_MANY`) | 제동이 섰다는 사실을 운영자에게 | `INCOMPLETE`(2)와 **다른 수**다 — 접으면 대량 닫힘이 평범한 실패와 같은 얼굴로 지나간다. 세 갈래 등식(enum ↔ 래퍼 `case` ↔ runbook 표)이 그 수를 함께 묶는다 |
| `SELECT_BROWSER_SESSION` 이 `account` 를 읽는다 | (밖에 허락하는 것 없음 — **빼는** 방향이다) | 닫힌 계정의 세션 행이 살아 있어도 조회가 빈다. 앱 역할은 그 표의 SELECT 를 이미 가졌다(V20) — 새 권한 0. 변이(EXISTS 제거)에서 지정 test 하나가 붉는다 |
| 탈퇴 요청의 감사 주체 고정 라벨 | (밖에 허락하는 것 없음 — 장부에 **덜 적는다**) | 인증·계정 바인딩 불변. 실제 감사 필터를 지난 저장 행으로 재고, 같은 test 의 양성 대조(변경 요청은 계정 라벨 유지)가 「탈퇴만 덮었다」를 센다 |
| 돌고 있는 app 의 연결 실측(래퍼 안) | (밖에 허락하는 것 없음 — 전제가 **하나 늘었다**) | **변수 하나만** 꺼낸다(거르기가 inspect 서식 안이다). 판정 불가 넷은 전부 3 이고 전부 컨테이너 실행 전이다 — 가드가 그 다섯을 각각 센다. 검증한 값을 `-e NAME` 으로 고정해 검사·실행 사이의 창을 닫는다 |

### 후속 등재 (이 slice 가 닫지 않는다)

- **요건 행 처분 래퍼(17I)에 같은 부류의 틈이 남는다.** `tools/prod-requirement-disposal.sh` 가
  대조하는 두 값도 같은 `compose config --env-file` 산물이라, DB 이름과 app 의 JDBC URL 이 **함께**
  바뀌면 통과한다(이 라운드가 파기 래퍼에서 닫은 바로 그 꼴). 팀장 지시로 공유 술어의 다른 두
  호출부는 건드리지 않았다 — M17 종결 PR 이 `OPEN-17I-DISPOSAL-TARGET-DB-ANCHOR` 로 올렸다.
- **xtrace 아래의 URL 자격은 반입·요건 처분 호출부에 그대로 남는다**(verifier r2 N-2 ·
  `OPEN-17I-CONFIG-JSON-CREDENTIALS-IN-XTRACE` 와 같은 계열). 공유 술어를 `bash -x` 로 부르면 그
  호출 줄과 함수 안의 지역 대입이 URL 을 축어로 찍는다 — 문면 가림은 추적 아래에서 무력하다.
  **파기 래퍼에서 닫은 것은 자격 파일과 실측 URL 몫이다**(대조와 고정이 추적 꺼진 범위 안이다 ·
  가드가 거부 경로에서 그것을 잰다). **해석값 URL 몫은 닫지 않았다** — 공유
  `_prod_release_context` 가 가림 밖에서 그 값을 대입하고 파기 래퍼의 첫 대조도 그것을 인자로
  받는다(cr CR3-1). 그 자리는 위 OPEN 이 그대로 받는다. 다른 두 호출부는 같은 지시로 건드리지
  않았다. 막는 것은 지금도 「운영 절차에 `bash -x` 가 없다」는 가드 단언 하나다.

## 하네스 레인 변경

없음. 계약·evidence·구현만 만지고 `.claude/**` 는 건드리지 않는다.

## 걸음

**걸음 1(이 커밋)** — 실측 · 설계 제안 · 계약 초안. 코드 0 · 무거운 빌드 0. 보고하고 턴을 끝낸다.

**걸음 2(설계 검토 뒤)** — V33 과 닿지 않는 것부터 갔다: 우회 ⑨·⑫ 실측 · 전체 세션 종료 전 층 ·
파기 분류 레지스트리와 술어 ①② · 운영자 재설정 절차(runbook §12.1).

**걸음 3(17D 머지 뒤, 이 판)** — main `86ec39ebf` 병합 위에서 나머지를 지었다.

- **V33** — `closed_at` 열 · 단방향 트리거(비소유자의 시각은 DB 가 찍는다) · 열 단위 GRANT 둘
  (`passphrase_hash`·`closed_at`, **`updated_at` 은 주지 않았다**) · 입찰 이력 셋의 DELETE 를 표
  소유자에게만(V18 의 카탈로그 allow-list 꼴). clean-migration 등재 넷 가운데 둘(열·트리거)이 움직였다.
- **자기 관리 쓰기 둘** — 비밀 문구 변경(D-17E-8·17) · 탈퇴 요청(D-17E-1 ①). 둘 다 **현재 값을
  행 조건으로** 요구한다(우회 ⑤).
- **R-2 질의 셋** — 로그인·청중은 닫힌 계정을 빼고, 가입 중복은 본다.
- **파기 레인** — `bidvector.purge.mode=once` 독립 배선·러너·종료 코드 셋. 빈은 하나뿐이다.
- **게이트 술어 ③** — 분류 표 **전수**에 두 계정으로 심고 파기 뒤 「내 계정 0 · 남의 계정 불변」.
- **web** — 계정 보안 절의 남은 둘.
- **runbook** — §4.5 파기 레인(실행·종료 코드·창이 만드는 사실·창 초과 계수 질의).

**걸음 3 의 뒤쪽(팀장 판정 2026-12-06 뒤)** — 래퍼 · D-17E-17 의 화면 쪽 · 여정.

- **`tools/prod-account-purge.sh`** 와 세 갈래 코드 등식, unit·timer 문면(설치는 운영자 걸음),
  runbook §4.5 재작성.
- **왜 로그인 자리로 왔는지 말한다** — 세션을 끝내는 조작 셋이 **닫힌 어휘**의 사유를 이동
  상태로 싣고 로그인 화면이 그 문장을 그린다(모르는 키에 **폴백 없음**).
- **여정 「탈퇴 뒤 401」** — `web/e2e/journey/withdrawal.spec.ts`. **자기 계정을 스스로 만들어**
  그 계정만 닫는다(공유 fixture 계정을 닫으면 되살아나지 않아 뒤 여정 전부가 깨진다). 등록부에
  등재했고 집합 등식이 선다. 전역 상태를 바꾸지 않으므로 되돌림이 없다.

각 걸음은 `git add <in_scope 경로> && git commit -m … -- <같은 경로들>`.
