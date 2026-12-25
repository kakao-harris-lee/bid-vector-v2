# M16 / 16H-1 — acceptance 실행

실측 HEAD: `c5702cd07` — 이 slice 의 **마지막 산출물 커밋**이다. 명령은 CI 의 Python `ml-engine` job 이 도는 것
그대로이고 차례도 같다. 작업 디렉터리는 `ml-engine/`.

Kotlin `check` 전건은 이 레인에서 돌리지 않았다 — 그 job 의 증인은 PR 의 CI 다. evidence 를 쓰는 slice 라
`leakPatternGate` 가 걸리므로, base 대비 바뀐 파일 **전수 21 건**에 참조형 스캔
(`command grep -cniE -f config/quality/leak-patterns.txt` 의 주석 제거 꼴)을 돌려 계수가 0 이 아닌 파일이
하나도 없음을 먼저 확인했다.

| 단계 | 명령 | exit | 핵심 결과 |
| --- | --- | --- | --- |
| S-1 | `uv sync --frozen --all-extras` | 0 | lock 그대로 설치 |
| S-1b | serving extras 분리 확인(워크플로의 셸 블록 그대로) | 0 | 금지 패키지 다섯 전부 import 불가 |
| S-2 | `uv run ruff check .` | 0 | All checks passed |
| S-2 | `uv run ruff format --check .` | 0 | 전부 꼴대로 — 파일 수는 적지 않는다(작업 트리의 생성물에 따라 움직이는 수다) |
| S-3 | `uv run mypy --strict src/ml_engine` | 0 | 오류 0 |
| S-4 | `uv run lint-imports` | 0 | 계약 9 건 전부 KEPT |
| S-5 | `uv run python -m pytest tests -q` | 0 | 1956 passed (546.19s) |
| S-6 | `uv run python tools/design_ratchet.py --check` | 0 | 위반 0 |
| S-7 | 재활용 출처 두 자리 대조 + 양성 대조 | 0 | 양성 대조가 기대대로 실패 |
| S-9 | Python 버전 두 자리 대조 | 0 | 3.12 등식 |
| S-11 | wheel 빌드 + 설치본 재수출 | 0 | 1 passed |
| S-12 | 워크플로 액션 핀 등식 | 0 | uses 다중집합 등식 |
| — | one-command 전건 등식 | 0 | 세 job 과 세 절이 같은 열 |

마지막 `ruff check` 는 `--no-cache` 로 한 번 더 돌렸다(exit 0) — 모듈보다 test 를 먼저 쓴 라운드에서 import
분류가 캐시에 낡는 일이 있었다. 파일 줄 수 래칫(500)은 S-6 안에 있고, 신설 모듈 열셋은 전부 그 아래다.

## 중복 래칫(Gradle 묶음 밖의 셸 축)

`python3 tools/duplication-ratchet.py` 의 Python 함수 본문 짝은 이 slice 전후로 **1 로 같다**(한도 1). 중간
라운드에서 5 가 된 적이 있다 — 측정 CLI 가 진단 CLI 의 스냅숏 · 정책 판독 네 함수를 그대로 가졌을 때다. 한도를
올리지 않고 **양쪽을 옮겨** `fit_diagnosis_inputs` 한 자리로 모았다. Kotlin CPD 축은 이 레인에서 리포트를
만들지 않아 그 스크립트가 2 로 멈춘다 — 그 축의 증인은 PR 의 CI 다.

## 변이 대조 (버릴 clone, 산출물 커밋 뒤)

`/tmp` 의 clone 에서 `c5702cd07` 를 체크아웃해 돌렸다. 표적은 이 slice 의 test 둘(86 건)이다. 변이는 **더하기가
아니라 바꿔치우기**이고, 라운드마다 `git checkout --` 로 되돌린 뒤 통제군을 다시 쟀다.

| 변이 | 바꾼 것 | 결과 |
| --- | --- | --- |
| M1 | 같은 값을 반이 아니라 온전히 센다(Q-4) | 1 failed / 85 passed |
| M2 | 실제 공고의 허용 폭을 0 으로(1 원 규칙 제거) | 2 failed / 84 |
| M2b | 허용 폭을 열 배로 | 2 failed / 84 |
| M3 | 두 축 술어가 늘 「걷지 않음」(J-2 ③) | 3 failed / 83 |
| M4 | 「그 밖」 접기를 한 번만(J-2 ②) | 1 failed / 85 |
| M5 | 기관 문턱을 0 으로(Q-8) | 4 failed / 82 |
| M6 | Q-1 관문이 늘 「같음」 | 4 failed / 82 |
| M7 | 칸 경계를 값의 단위로 옮기지 않는다 | 9 failed / 77 |
| M8 | 합성 모집단에도 1 원 규칙을 건다(L-8) | 2 failed / 84 |
| M9 | 분위수를 보간 없는 방식으로(J-1) | 1 failed / 85 |
| 통제군 | 변이 없음 | 86 passed |

M2 와 M9 는 **처음에는 전부 초록이었다**. 그 둘이 이 slice 의 거동 수정 둘을 낳았다 — 1 원 규칙을 원 단위에서
재는 것(`691b6f008`)과 분위수 방식을 잠그는 test(`c5702cd07`)다. 수정 뒤 다시 잰 수가 위 표의 값이다.
