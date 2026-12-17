# commands — worktree 루트에서 · 이미지 빌드와 trivy 는 로컬에서 돌리지 않았다(끝 실행의 증인은 이 PR 의 `vuln-scan` run)

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| `./tools/vuln-scan-workflow-check.sh` | 0 | 통과 줄 하나 · 자기 음성 대조 전부 기대 코드(수는 게이트의 상수 한 자리가 들고 출력이 찍는다) |
| `./tools/workflow-step-refs-check.sh .github/workflows` | 0 | 매달린 step 참조 0 — 새 조건식이 가리키는 id 가 전부 있다 |
| `./tools/workflow-action-pins-check.sh .github/workflows` | 0 | 액션 집합 등식 — 새 워크플로가 새 액션을 들이지 않았다 |
| `cd ml-engine && uv run --no-sync python ../tools/workflow-action-pins-parity.py ../.github/workflows` | 0 | 두 수집기의 다중집합 등식(구현 레인 · 환경 동기화 뒤) |
| `python3 tools/one-command-parity.py .github/workflows/ci.yml tools/one-command-check.sh` | 0 | 등식 게이트가 견주는 세 job 무변경 |
| `./tools/pulse-workflow-check.sh` · `./tools/prod-guards-check.sh`(전경) · `python3 tools/duplication-ratchet.py` | 0 · 0 · 0 | 예약 감시 구조 · 운영 가드(주석 한 줄 뒤) · 셸 중복 한도 안 |
| `~/.local/bin/bv-build.sh ./gradlew --no-daemon check` | 0 | 구현 레인 — 계약 갱신 앞의 트리에서 19 분 48 초. **마지막 HEAD 의 결과는 PR 의 조치 코멘트가 정본이다** |

**`ci.yml` 이 잃은 것은 여섯 step 뿐이다**(파서로 base 와 견줌): `container` 에서 빠진 step 여섯(trivy 설치 · 스캔 넷 · SBOM 보관) ·
더해진 step 하나(새 게이트) · 남은 step 의 차례와 내용 동일 · 다른 job 과 뿌리 키 동일.

**독립 변이**(버릴 사본 · 적용 직후 diff 줄 수 확인 · 원본 통제군 0):

| 심은 편집 | 판정 | 붉은 단언 |
|---|---|---|
| 앱 스캔의 조건식을 언제나 거짓으로 | 1 | kind 의 든 조건식과 다름 |
| job 의 시간 상한 삭제 | 1 | 양의 정수가 아님 |
| 앱 스캔 step 에 셸 키를 더함(팀장) | 1 | 받는 키 집합 — 남는 키 |
| 뿌리에 환경 값을 더함(팀장) | 1 | 받는 키 집합 — 남는 키 |
| 앱 스캔 step 에 trivy 환경 값 · 뿌리에 기본값(구현 레인) | 1 · 1 | 받는 키 집합 |
| **D-10** 앱 이미지 빌드 step 에 「언제나 거짓」 조건(팀장 · 한 줄) | **구판 0 → 1** | 그 step 에 받지 않는 키 |
| **D-10** push 에 경로 제외 키(팀장 · 한 줄) | **구판 0 → 1** | push 의 키는 가지 하나 |
| **D-10** trivy 설치 step 에 실패 삼킴 키(팀장 · 한 줄) | **구판 0 → 1** | 그 step 에 받지 않는 키 |

D-10 의 세 행은 **앞 판의 게이트(산출물 커밋 `79131f9a7` 의 것)에서 0 이었다** — 같은 사본을 두 판에 넣어 쟀다(원본 통제군은 두 판 다 0).

**알려진 제한**: 계약의 「막지 않는 것」 그대로다. 로컬에서 스캔을 끝까지 돌리지 않았다 — 새 자리에서 이미지 넷을
짓고 스캔이 끝까지 도는가는 이 PR 의 `vuln-scan` run 이 잰다(이 PR 이 그 워크플로를 만지므로 경로 필터에 걸린다).
머지 뒤 한 주의 예약 실행 수는 PR 코멘트로 남긴다.
