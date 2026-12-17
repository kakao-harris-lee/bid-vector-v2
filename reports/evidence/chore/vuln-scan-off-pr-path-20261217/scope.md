# chore — 이미지 취약점 스캔을 PR 의 필수 경로에서 떼어 예약 실행 + main push 로 옮긴다 (병목 개선 C)

운영자 결정 2026-12-17 「C: 취약점 게이트 분리」. 실측(조사 `_workspace/chore-vuln-gate/01_survey.md`): 2026-12-08 ~ 12-16
의 실패 run 18 가운데 `container` 실패가 12, 그 가운데 **취약점 step 실패가 11** — 새 CVE 공시로 그 PR 과 무관하게
붉었다. 같은 게이트를 release 경로(`tools/prod-release.sh`)가 돌고 실패하면 release 가 멈춘다 — **그 자리는 그대로다.**

```yaml
base_sha: fdeebf0216addc49995c9a9dd0f4e7a78098baf9   # main
in_scope:
  - .github/workflows/ci.yml                  # `container` job 에서 trivy 설치 · 스캔 넷 · SBOM 보관을 뺀다(그 밖의 step 은 그대로)
  - .github/workflows/vuln-scan.yml           # 신설 — 이미지 넷을 짓고 같은 스캔을 돈다
  - tools/vuln-scan-workflow-check.sh         # 신설 게이트 — 새 워크플로의 구조(와 그 음성 대조). `container` job 에서 돈다
  - tools/vuln-scan-workflow-contract.py      # 신설 — 그 게이트의 판정 본문(구현이 만든 파일 · 계약 갱신 ② 에서 등재)
  - tools/prod-release.sh                     # 주석 한 줄만(D-9) — 실행 줄은 out_of_scope 그대로
  - docs/runbook/m6-6e-operations.md          # §8 의 「어디서 도는가 · 붉을 때」를 사실로
  - docs/harness/change-history.md            # 이력 한 행(팀장)
  - reports/evidence/chore/vuln-scan-off-pr-path-20261217/
out_of_scope:
  - tools/vuln-scan-check.sh · config/quality/vuln-*.properties · 스캔의 문턱과 allowlist 규칙 — 한 글자도 바꾸지 않는다
  - tools/prod-release.sh · tools/prod-deploy.sh(release 의 같은 게이트) · main 의 필수 check 집합(넷 그대로)
  - `container` job 의 나머지 step · 다른 job · tools/one-command-*(등식 게이트가 견주는 세 job 은 건드리지 않는다)
acceptance_commands:
  - job `container` 의 명령 가운데 워크플로를 읽는 것(step 참조 · 액션 핀 · 예약 감시 구조 · 새 게이트)
  - job `ml-engine` 의 워크플로를 읽는 둘(액션 핀 수집 등식 · one-command 등식)
  - ./gradlew --no-daemon check                # leakPatternGate 포함
  - PR 의 CI 다섯 job + 새 워크플로의 PR 실행(이 PR 은 그 워크플로를 만지므로 돈다 — 스캔이 새 자리에서 끝까지 도는 증인)
rollback: rollback.md
```

## 결정

- **D-1 새 워크플로 `vuln-scan.yml`.** 도는 때: 예약(하루 여러 번 청한다) · main 의 push · 손 실행 · **이미지 입력을 만지는
  PR**(경로 필터 — Dockerfile · 잠금 파일과 의존 선언 · 스캔 정책과 allowlist · 스캔 스크립트 · 이 워크플로 자신). 하는 일:
  이미지 넷을 짓고(`container` job 의 그 네 step 과 **같은 명령**) trivy 를 정책의 핀으로 깔고 스캔 넷을 돈 뒤 SBOM 을
  보관한다. 최소 권한(`contents: read`) · checkout 자격 미보존 · 액션은 지금 쓰는 것만(핀 집합 그대로).
- **D-2 `container` job 에서 뺀다** — trivy 설치 · 스캔 넷 · SBOM 보관. 그 job 의 필수 지위와 나머지 step 은 그대로다.
- **D-3 새 워크플로는 필수 check 가 아니다.** 붉으면 GitHub 의 실패 통지가 간다(예약은 저장소 주인 · push 는 민 사람 —
  밖 감시와 같은 길). PR 에서 돌 때는 보이는 비필수 check 이고, 팀장의 머지 절차는 필수만이 아니라 **뜬 check 전부**를 본다.
- **D-4 구조를 게이트가 든다**(`tools/vuln-scan-workflow-check.sh` — YAML 파서로): ⓐ 도는 때 넷이 다 있다 ⓑ 스캔 step 이
  부르는 (이미지, kind) 의 집합이 넷과 **같다**(빠져도 남아도 붉다) · 그 step 과 그 job 에 `if` · `continue-on-error` 가 없다
  ⓒ 이미지 짓는 step 넷의 `run` 값이 `ci.yml` `container` job 의 같은 이름 step 의 값과 **글자 그대로 같다**(다듬지 않는다 ·
  두 자리의 조리법이 갈리면 붉다) ⓓ 권한 · checkout 자격 ⓔ `ci.yml` 에 스캔 호출이 남아 있지 않다. 자기 음성 대조를
  표로 들고(단언마다 그 단언만 재는 행 · 든 수는 상수 한 자리) 깨진 입력은 판정 불가(2)다.
- **D-5 문면.** m6 runbook §8 의 「저장소를 건드리지 않은 PR 이 새 CVE 공시로 붉어질 수 있다」 류를 사실로 — 이제 붉는
  자리는 새 워크플로의 run 이고, **운영 반입 앞의 release 게이트는 그대로 멈춘다.** 예약의 실제 빈도는 약속하지 않는다
  (밖 감시의 관측: 청한 것보다 훨씬 드물다) — 머지 뒤 한 주의 실행 수를 재서 PR 에 남긴다(팀장).

## 경계 — 저자 모델을 먼저 적는다

저자는 **보통의 편집을 하는 사람**이다: step 을 지우고 옮기고, 조건을 걸고, 이미지나 조리법을 한쪽만 고친다. 그 편집이
스캔을 조용히 비우면 게이트가 붉어야 한다. **막지 않는 것**: ① 새 워크플로와 게이트를 함께 고치는 저자(리뷰가 본다)
② GitHub 이 예약을 돌리지 않는 날(관측을 적는다 · main 의 push 와 release 게이트가 받친다) ③ 경로 필터가 놓친
이미지 입력을 만진 PR(스캔은 머지 뒤 main 의 push 에서 돌고 release 가 멈춘다 — 알려진 제한) ④ 통지를 읽지 않는 일.
설계 검토의 나머지(우회 · 값 획득 · 과잉과 미달)는 `_workspace/chore-vuln-gate/00_design-review.md`.

## 계약 갱신 ① — 구현을 읽고 (2026-12-17 · 팀장의 계약 오류 하나)

D-4 ⓑ 가 「스캔 step 에 `if` 가 없다」고 적었다. 틀렸다 — 옮기기 전의 스캔 step 셋(앱 · web · 프록시)은 조건식을 지고
있었고 그 뜻은 **앞 스캔이 붉어도 나머지가 돈다**(한 run 에서 넷의 결과를 다 본다)였다. 조건을 걷으면 첫 붉음이 뒤 셋을
가린다. 고친다:

- **D-6 스캔 step 의 조건식은 든 글자 그대로다.** 첫 스캔(ml-serving)은 조건이 없다. 나머지 셋은 「취소되지 않았고 ·
  trivy 설치가 성공했고 · 그 이미지를 지은 step 이 성공했다」를 뜻하는 식 하나씩을 지고(옮기기 전 식에서 이 워크플로에
  없는 step — 위생 · 거부 스모크 — 의 항만 뺀 것), 게이트가 그 글자를 kind 마다 등식으로 든다. 그 밖의 조건식 ·
  `continue-on-error` · job 의 `if` 는 지금처럼 붉다. 음성 대조: 든 식을 「언제나 거짓」으로 · 다른 kind 의 식으로 바꿈 → 1.
- **D-7 job 에 시간 상한을 둔다.** 바깥 네트워크(trivy 와 그 DB)에 매인 걸음이 이 job 으로 옮겨 왔다 — `container` 가
  상한을 둔 그 까닭이다. 게이트가 「상한이 있고 양의 정수다」를 든다(값은 들지 않는다).

## 계약 갱신 ② — 게이트를 읽고 (2026-12-17 · 금지 열거를 받는 꼴로)

게이트가 스캔 step 과 job 에서 **금지할 키를 센다**(`if` · `continue-on-error`). 세지 않은 키가 열려 있다 — 붉은 스캔을
급히 끄려는 보통의 편집이 고르는 자리가 거기다(셸 · 작업 디렉터리 · 환경 값). 스캔 스크립트가 trivy 의 환경 값은 스스로
거절하지만(판정 불가로 붉다 — m6 runbook §8.2) 그 밖의 키는 받는다. 면제의 자리는 allowlist 하나여야 한다. 고친다:

- **D-8 받는 키 집합을 든다.** 워크플로의 뿌리 · 스캔 job · 스캔 step 넷의 키 집합이 든 집합과 **같다**(뿌리: 이름 ·
  도는 때 · 권한 · job · 스캔 job: 러너 · 시간 상한 · step · 스캔 step: 이름 · id · `run` + 조건을 지는 셋은 `if`).
  D-4 ⓑ · D-6 의 「금지」 단언은 이 등식이 품는다(따로 남겨도 된다). 음성 대조: 스캔 step 에 환경 값 · 셸 · 작업
  디렉터리를 더함 → 1 · job 에 환경 값을 더함 → 1 · 뿌리에 기본값 · 환경 값을 더함 → 1.
- **D-9 주석 한 줄.** `tools/prod-release.sh` 의 「CI `container` job 의 … 와 같은 대응」이 스캔 step 의 옛 자리를
  말한다 — 그 문장만 사실로 고친다(out_of_scope 의 그 줄은 **거동**을 말한다 · 실행 줄 무변경은 `git diff` 가 주석 한 줄).
- **D-10 그 닫음을 job 의 모든 step 과 도는 때로 넓힌다(리뷰 요청 앞 · 팀장이 다시 읽고).** D-8 은 스캔 step 만 닫았다.
  **이미지 짓는 step 에 조건을 걸면**(저자 모델의 「조건을 건다」) 그 `run` 은 그대로라 ⓒ 가 통과하고, 그 이미지의 스캔은
  든 조건식(「그 이미지를 지은 step 이 성공했다」)이 거짓이 되어 **조용히 건너뛴다 — job 은 초록이다.** 옮기기 전에는 뒤의
  스모크가 그 이미지를 써서 붉었다: 이 변경이 만든 구멍이다. 그래서 ① 스캔 job 의 **모든 step** 의 키가 받는 집합 안이다
  (`run` step: 이름 · id · `run` · `uses` step: 이름 · id · `uses` · `with`) ② `if` 는 든 자리(스캔 셋 · SBOM 보관)에서 든 글자로만
  선다 ③ 도는 때의 꼴도 닫는다 — 넷의 집합 등식 · push 는 main 가지 하나뿐(경로 · 가지 제외 키 없음) · 예약은 든 cron
  한 줄 · PR 은 경로 목록 하나(목록의 내용은 들지 않는다). 음성 대조: 빌드 step 에 `if` · `continue-on-error` → 1 ·
  설치 step 에 `continue-on-error` → 1 · SBOM step 의 조건을 바꿈 → 1 · push 에 경로 키 → 1 · cron 을 바꿈 → 1 ·
  도는 때에 다섯째 → 1.
- **막지 않는 것에 더한다**: ⑤ SBOM 보관 step 의 삭제(옮기기 전에도 든 게이트가 없었다 — 매달린 step
  참조만 다른 게이트가 잡는다) ⑥ 스캔 step 을 빌드 앞으로 옮김(첫 스캔이 이미지를 못 찾아 붉다 · 나머지는 조건이 거른다)
  ⑦ trivy 설치 step 본문의 변경(정책의 핀과 체크섬이 받친다).

## 계약 갱신 ③ — verifier `not-ready`(VG-H-1) · code-review `approve`(2026-12-17 · 재작업 1)

**⑥ 의 전제가 틀렸다(팀장).** 「첫 스캔이 이미지를 못 찾아 붉다」는 첫 스캔까지 옮길 때만 참이다. 조건을 진 스캔 하나만 제
빌드 앞으로 옮기면 그 조건이 가리키는 step 의 결과가 아직 비어 있어 **조용히 건너뛰고 job 은 초록**이다(verifier 실측 ·
게이트 0 · step 참조 게이트 0). D-10 이 닫은 구멍과 결과가 같고, 여는 동사는 저자 모델의 첫 낱말(「옮긴다」)이다.

- **D-11 job 의 step 열을 통째로 든다**(조건식을 읽어 색인을 견주지 않는다 — 구성으로 닫는다): ① step 의 표지 열(`run` step 은
  이름 · `uses` step 은 액션 이름)이 **차례까지** 든 열과 같다 ② 표지 → `id` 의 사상이 든 것과 같다(조건식이 가리키는 id 일곱 ·
  그 밖의 step 은 id 없음) ③ checkout 과 SBOM 보관 step 의 `with` 가 든 값과 같다. 이 등식이 **⑤(SBOM 삭제) · ⑥(자리 옮김)을
  닫고** verifier 의 low 둘(step 끼워넣기 · checkout 과 SBOM 의 `with`)과 cr 의 VC-L-2(id 개명)도 함께 닫는다. 품게 된 옛 단언은
  걷는다(VC-L-3). 음성 대조: 스캔을 제 빌드 앞으로 · 빌드를 스캔 뒤로 · SBOM 삭제 · step 끼워넣기 · id 맞바꿈 · id 옮김 ·
  checkout 에 `ref` · SBOM 의 「파일 없음」 처분 변경 → 1.
- **in_scope 에 더한다**: `tools/workflow-step-refs-check.sh` — **주석의 실측 수만**(VC-M-1: 이 변경으로 `ci.yml` 의 id · 참조 수가
  줄어 그 주석이 거짓이 됐다 · 실행 줄 무변경).
- **문면을 사실로**: D-3 의 「예약은 저장소 주인」은 정확하지 않다 — 예약 run 의 실패 통지는 **그 cron 을 마지막으로 고친
  사람**에게 가고 그 사람의 통지 설정에 매인다(VC-L-4 · runbook 과 워크플로 머리 주석 두 자리). PR 경로 목록의 죽은 두 줄을
  산 꼴로(VC-N-1) · 래퍼의 쓰지 않는 인자를 걷는다(VC-N-2) · runbook 의 열거에 손 실행(VC-N-3).
- **막지 않는 것(다시 적는다 — 위 ① ~ ⑦ 을 갈음)**: ① 새 워크플로와 게이트를 함께 고치는 저자 ② GitHub 이 예약을 돌리지 않는
  날 ③ 경로 필터가 놓친 이미지 입력(verifier 열거: 잠금 파일과 베이스 핀은 전부 걸린다 · 빠진 것은 소스와 설정) ④ 통지를
  읽지 않는 일 ⑤ trivy 설치 step 의 본문 · setup 액션의 `with` · 러너 ⑥ `ci.yml` 에 스크립트 이름을 숨겨 스캔을 되살리는
  꼴(VG-L-3 · 지어낸 꼴이고 약화가 아니라 필수 경로로의 회귀다).
- **알려진 제한에 더한다**: 새 워크플로에 `concurrency` 가 없다 — PR 을 연달아 밀면 run 이 겹친다(4 분짜리 · 뿌리 키 등식이
  그 키의 추가를 게이트 변경과 묶는다 · VC-L-1). 앞선 빌드 하나가 깨지면 설치와 스캔 넷이 모두 건너뛴다 — 옮기기 전과 같은
  거동이고 run 은 붉다(VC-N-4 · 후속 후보).
