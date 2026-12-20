# M16 / 16f1 — commands

**실측 HEAD 는 `rollback.md` 가 든다.** 판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 실측 HEAD 뒤에 오는 커밋은
이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 실 스냅숏 **0**(저장소에 없다 — fixture 만 썼다) · 정책 파일 변경 **0**.

## acceptance — CI job `ml-engine` 의 명령 열 그대로

`ml-engine/` 에서 돌렸다. 판정은 **종료 코드**다. 잰 트리는 표 아래 문단이 든다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `uv sync --frozen --all-extras` · serving extras 분리 확인 | **0** | 금지 패키지 다섯의 import 가 실패한다(기대대로) · 뒤에 전체 extras 복구 |
| `uv run ruff check --no-cache .` · `uv run ruff format --check --no-cache .` | **0** | 위반 0 — **캐시 없이** 잰다. 로컬 캐시는 모듈보다 먼저 쓴 test 의 import 분류를 낡은 채로 돌려주어 초록을 낼 수 있다(CI 러너에는 캐시가 없다) |
| `uv run mypy --strict src/ml_engine` | **0** | 위반 0 |
| `uv run lint-imports` | **0** | 계약 8 유지 · 깨짐 0 |
| `uv run python -m pytest tests -q` | **0** | 전건 통과(끝줄 `1796 passed`) |
| `uv run python tools/design_ratchet.py --check` | **0** | 위반 0 — allowlist 는 비어 있는 그대로다 |
| `uv run python tools/reuse_provenance_check.py` + 양성 대조 | **0** | 위반 0 · 양성 대조는 기대대로 실패 |
| Python 버전 두 자리 대조 · wheel 빌드 + 재수출 test | **0** | — |
| `workflow-action-pins-parity.py` · `one-command-parity.py` | **0** | 등식 성립 |

**잰 트리**: sync · ruff 둘 · mypy · lint-imports · pytest · 설계 래칫 · 재사용 출처 검사는 **실측 HEAD(병합 커밋)** 에서 쟀다.
serving extras 분리 확인 · 출처 검사의 양성 대조 · Python 버전 대조 · wheel 재수출 test · 두 parity 도구는 그 앞의 **마지막 산출물
커밋**에서 쟀다 — 두 커밋 사이에 `ml-engine/` · `.github/` · `tools/` 아래의 차이는 없다(`git diff --name-only <마지막 산출물
커밋> <실측 HEAD> -- ml-engine .github tools` 빈 출력). 병합 트리 전체의 판정은 **PR 의 CI** 다(job 다섯을 돌려서 판정한다).

Kotlin `check` 는 이 레인에서 돌리지 않았다 — 그 job 이 이 slice 에 닿는 축은 이 evidence 를 훑는 누출 게이트 하나이고
(Kotlin · 셸 · web 변경 0), 같은 패턴 파일로 네 파일을 잰 계수는 0 이다. 종말 판정은 같은 CI 다.

## 앞 판 판정값의 고정본 (D-8)

고정본은 **착수 base 의 코드**가 고정 fixture 스냅숏 하나와 고정한 정책 입력 둘로 낸 판정 JSON 이다. 만든 커밋 · 호출 ·
입력 여섯의 sha256 · 갱신 규칙은 고정본 디렉터리의 `README.md` 가 든다(여기에 옮겨 적지 않는다). 판 셋이 **전부 판정**
(멈춤 없음)이고 test 가 그 사실을 단언한다 — 멈춘 판만 담긴 고정본이면 등식이 공허하다.

## 안 잰 것

- **변이** — 이 문서는 변이의 수를 적지 않는다. 실측의 정본은 PR 의 검증 판정 코멘트다.
- 운영 스냅숏으로의 채점(16F-3) · 합친 행 수가 표본 예산의 식을 넘는가(추출해 봐야 안다).

## 새 public 표면이 밖에 허락하는 것

| 표면 | 밖에 허락하는 것 | 판정 |
| --- | --- | --- |
| 판독 결과의 표본 키 칸 | 표본 목록 파일에 이미 있는 해시 키를 메모리에서 읽는다 | 연다 — 새 사실이 아니다. 판정 JSON 에 싣지 않는다 |
| 합치는 함수 · 채점 입력 타입 · 닻 · 겹침 값 · id 중복 값 | 합치는 함수는 판독을 **지난** 값만 받는다. 채점은 채점 입력 타입만 받으므로 **판독 결과를 그대로 채점에 넣을 수 없다** | **경계로 처리** — 채점 입력 타입은 frozen dataclass 라 밖에서 손으로 지을 수 있다(판독 결과 타입도 앞 판부터 그랬다). 타입이 막는 것은 「합치기를 잊는 것」이지 「칸을 베껴 넣는 것」이 아니다 — 검증 레인의 실측 표적이다 |
| job 의 서명(스냅숏 URI 의 튜플) · 새 실패 사유 둘(겹침 · id 중복) | 호출부는 CLI 하나와 test 들. 거절 값은 수와 id 만 나른다(키 · 경로 없음) | 연다 — 사유 표의 전수 등식 test 가 어휘를 닫는다. 문자열 하나를 인자로 주면 타입 검사가 막는다 |
| 판정 JSON 의 닻 목록과 형식 version | 저장소에 판정 JSON 을 읽는 코드가 없다 | 연다 — 사람이 읽는 판정 보고는 16F-3 이 쓴다 |
