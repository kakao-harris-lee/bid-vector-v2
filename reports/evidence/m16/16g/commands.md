# M16 / 16G-1 — acceptance 실행

실측 HEAD: `4d63a62a1` (산출물 마지막 커밋). 명령은 CI 의 Python `ml-engine` job 이 도는 것 그대로이고, 차례도
같다. 작업 디렉터리는 `ml-engine/`.

Kotlin `check` 는 이 레인에서 돌리지 않았다 — 이 호스트는 같은 시각 운영 release 빌드를 돌리므로 Gradle 을 띄우지
않는다(레인 지시). 그 job 의 증인은 PR 의 CI 다. evidence 를 쓰는 slice 라 `leakPatternGate` 가 걸리므로, 바꾼
파일마다 참조형 스캔(`command grep -cniE -f config/quality/leak-patterns.txt` 의 주석 제거 꼴)을 돌려 전부 0 인
것을 먼저 확인했다.

| 단계 | 명령 | exit | 핵심 결과 |
| --- | --- | --- | --- |
| S-1 | `uv sync --frozen --all-extras` | 0 | lock 그대로 설치 |
| S-1b | serving extras 분리 확인(워크플로의 셸 블록 그대로) | 0 | 금지 패키지 다섯 전부 import 불가 |
| S-2 | `uv run ruff check .` | 0 | All checks passed |
| S-2 | `uv run ruff format --check .` | 0 | 256 파일 전부 꼴대로 |
| S-3 | `uv run mypy --strict src/ml_engine` | 0 | 110 파일 오류 0 |
| S-4 | `uv run lint-imports` | 0 | 계약 9 건 전부 KEPT(신설 1 건 포함) |
| S-5 | `uv run python -m pytest tests -q` | 0 | 1829 passed (앞 base 1799 → 신설 30) |
| S-6 | `uv run python tools/design_ratchet.py --check` | 0 | 위반 0 |
| S-7 | 재활용 출처 두 자리 대조 + 양성 대조 | 0 | 양성 대조가 기대대로 실패 |
| S-9 | Python 버전 두 자리 대조 | 0 | 3.12 등식 |
| S-11 | wheel 빌드 + 설치본 재수출 | 0 | 1 passed |
| S-12 | 워크플로 액션 핀 등식 | 0 | uses 28 건 다중집합 등식 |
| — | one-command 전건 등식 | 0 | 45 줄이 세 job 과 세 절에서 같은 열 |

마지막 `ruff check` 는 `--no-cache` 로 한 번 더 돌렸다(exit 0) — 모듈보다 test 를 먼저 쓴 라운드에서 import 분류가
캐시에 낡는 일이 있었다.

## 범위 밖이지만 함께 잰 것

- 중복 래칫의 Python 축: 함수 본문 군 **1**(한도 1, 제자리). 신설 모듈이 만든 군은 없다. 같은 도구의 Kotlin 축은
  `./gradlew` 가 남긴 CPD 리포트를 요구해 이 레인에서 돌지 않는다(exit 2 는 리포트 부재이고 판정이 아니다).

## 변이 확인

산출물 마지막 커밋 위에서, 깨끗한 트리(`git status --porcelain` 빈 출력)를 확인하고 **한 줄을 바꿔치운 뒤**
(`git diff --numstat` 이 1/1) 신설 test 둘을 돌렸다. 셋 다 되돌렸고 트리는 다시 깨끗하다.

| 변이 | 바꾼 것 | 결과 |
| --- | --- | --- |
| ① G-4 의 「구간마다 하나」 판정을 뒤집는다 | 구간별 계수 비교를 같음에서 다름으로 | RED 1건(전제대로 지은 모집단의 비율 1 단언) |
| ② G-1 의 등식을 늘 참으로 | 재현 비교의 결과를 무조건 「같음」으로 | RED 1건(값 하나를 바꾼 판정 JSON 의 차단 단언) |
| ③ 「그 밖」 하한 비교를 뒤집는다 | 접는 조건을 미만에서 이하로 | RED 1건(건수 == 하한 경계의 단언) |

## 다음 걸음이 쓸 명령

16G-2 는 이 커밋에서 다음 한 줄을 손으로 돌린다(스냅숏 일곱 · 판정 JSON · 산출 자리는 저장소 밖).

```
uv run python -m ml_engine.app.fit_diagnosis_cli \
  --snapshot-dir <주1> … --snapshot-dir <주7> \
  --backtest-policy policy/strategy-backtest-v2.yaml \
  --verdict <판정 JSON> --output-dir <저장소 밖 자리>
```
