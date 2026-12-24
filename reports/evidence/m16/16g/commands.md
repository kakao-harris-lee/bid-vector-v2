# M16 / 16G-1 — acceptance 실행

실측 HEAD: `425bbc251` — 이 slice 의 **마지막 산출물 커밋**이고 main 병합 뒤다. 명령은 CI 의 Python `ml-engine` job 이
도는 것 그대로이고, 차례도 같다. 작업 디렉터리는 `ml-engine/`.

Kotlin `check` 는 이 레인에서 돌리지 않았다 — 이 호스트는 같은 시각 운영 release 빌드를 돌리므로 Gradle 을 띄우지
않는다(레인 지시). 그 job 의 증인은 PR 의 CI 다. evidence 를 쓰는 slice 라 `leakPatternGate` 가 걸리므로, base 대비
바뀐 파일 전수에 참조형 스캔(`command grep -cniE -f config/quality/leak-patterns.txt` 의 주석 제거 꼴)을 돌려 전부
0 인 것을 먼저 확인했다.

| 단계 | 명령 | exit | 핵심 결과 |
| --- | --- | --- | --- |
| S-1 | `uv sync --frozen --all-extras` | 0 | lock 그대로 설치 |
| S-1b | serving extras 분리 확인(워크플로의 셸 블록 그대로) | 0 | 금지 패키지 다섯 전부 import 불가 |
| S-2 | `uv run ruff check .` | 0 | All checks passed |
| S-2 | `uv run ruff format --check .` | 0 | 전부 꼴대로 — 파일 수는 적지 않는다(추적 파일과 작업 트리의 생성물에 따라 움직이는 수다) |
| S-3 | `uv run mypy --strict src/ml_engine` | 0 | 오류 0 |
| S-4 | `uv run lint-imports` | 0 | 계약 9 건 전부 KEPT |
| S-5 | `uv run python -m pytest tests -q` | 0 | 1870 passed (508.36s) |
| S-6 | `uv run python tools/design_ratchet.py --check` | 0 | 위반 0 |
| S-7 | 재활용 출처 두 자리 대조 + 양성 대조 | 0 | 양성 대조가 기대대로 실패 |
| S-9 | Python 버전 두 자리 대조 | 0 | 3.12 등식 |
| S-11 | wheel 빌드 + 설치본 재수출 | 0 | 1 passed |
| S-12 | 워크플로 액션 핀 등식 | 0 | uses 다중집합 등식 |
| — | one-command 전건 등식 | 0 | 세 job 과 세 절이 같은 열 |

마지막 `ruff check` 는 `--no-cache` 로 한 번 더 돌렸다(exit 0) — 모듈보다 test 를 먼저 쓴 라운드에서 import 분류가
캐시에 낡는 일이 있었다. 파일 줄 수 래칫(500)은 S-6 안에 있고, 신설 모듈 일곱은 전부 그 아래다(가장 긴 것이
`fit_diagnosis.py`).

## 범위 밖이지만 함께 잰 것

- 중복 래칫: 맨손 실행은 Kotlin CPD 리포트가 없어 exit 2 로 선다(리포트 부재이고 판정이 아니다). CPD 밖 세 축을
  도구의 함수로 직접 재서 **전부 한도 그대로**임을 확인했다 — Python 함수 본문 군 1/1 · 셸 반복 블록 5/5 ·
  web 반복 토큰 0/0. 신설 모듈이 만든 군은 없다.

## 거동 0 증인 — 채점은 그대로다

채점 쪽 다섯 파일(`exclusions.py` · `records.py` · `run.py` · `variants.py` · `institution.py`)은 `3b7ea1f6a..425bbc251`
에서 **변경 0** 이다(`git diff --name-only` 빈 출력). 그래서 `3b7ea1f6a` 에서 잰 바이트 등식이 그대로 선다 — 같은 합성
fixture(판 셋: 판정까지 간 판 · 적합도 거부 · 표본 부족)를 base `428164a74` 와 그 커밋의 clone 에서 각각 채점해 판정
JSON 의 길이와 sha256 을 견줬고, 세 판 모두 같았다(`diff` 차이 0). 스냅숏은 `_backtest_fixture` 가 짓는 합성 행이고
실 자료를 읽지 않는다.

## 변이 (버릴 clone · 바꿔치기 · 되돌린 뒤 트리 깨끗)

변이마다 `git diff --numstat` 으로 바꿔치기인 것을 확인하고, 표적 test 를 돌린 뒤 되돌려 `git status --porcelain` 이
빈 것을 단언했다. `1/3` · `1/6` 은 여러 줄 식을 한 줄로 바꿔치운 자리다(더하기가 아니다).

| # | 바꾼 것 | numstat | 결과 |
| --- | --- | --- | --- |
| m0 | G-3 범위 밖 두 방향 맞바꿈 | 2/2 | 붉음 |
| m1 | G-3 최대 편차의 부호 반전 | 1/1 | 붉음 |
| m4 | G-5 차 분위수를 일치 쪽에서 | 1/1 | 붉음 |
| m5 | G-4 최소 위치 분위수를 최대에서 | 1/1 | 붉음 |
| m7 | G-7 순위 방향 반전 | 1/1 | 붉음 |
| m11 | G-9 평균 칸에 KS | 1/1 | 붉음 |
| m12 | G-10 민감도 a 판을 주 판으로 | 1/1 | 붉음 |
| m13 | 기관 가짓수를 건수로 | 2/2 | 붉음 |
| n1 | 군 접기 부등호 반전 | 1/1 | 붉음 |
| n2 | 범위 쌍 접기 부등호 반전 | 1/1 | 붉음 |
| n3 | 축 묶음 접기 부등호 반전 | 1/1 | 붉음 |
| n4 | 원 단위 허용을 1원에서 0 으로 | 1/1 | 붉음 |
| n5 | 같은 번호 두 번 계수 무효화 | 1/1 | 붉음 |
| n8 | 표준편차 칸에 평균 | 1/3 | 붉음 |
| n6 | 거부 사유 비교 제거 | 1/1 | 붉음 |
| n7 | 셋째 판 대조 제거 | 1/6 | 붉음 |

**값의 방향 둘째 묶음** — 아래 아홉은 「한쪽만 센다 · 다른 칸을 읽는다 · 하한을 지운다」 부류다. 통제군은 초록이고
(`tests/evaluation/test_fit_diagnosis.py` 50 passed), 아홉 전부 그 파일의 표적에서 붉다.

| # | 바꾼 것 | numstat | 결과 |
| --- | --- | --- | --- |
| A | 최대 편차가 선 위치를 격자의 끝으로 | 1/1 | 붉음 |
| B | 위 끝에 닿은 가격을 안 셈 | 1/3 | 붉음 |
| F | 일치율의 하한 제거 | 1/1 | 붉음 |
| G | 가격 배치의 하한 제거 | 1/1 | 붉음 |
| H | p 값 칸에 KS | 1/1 | 붉음 |
| I | 개찰 주를 공고일로 | 1/1 | 붉음 |
| J | 결정 방식 축을 분류 코드로 | 1/1 | 붉음 |
| L | 제외 수를 승인 수로 | 1/1 | 붉음 |
| N | 위쪽 「범위 밖」을 안 셈 | 1/1 | 붉음 |

F · G 의 하한은 **죽은 가지가 아니다** — `diagnose_prices(...)` 의 인자이고, 군 하한이 먼저 서는 현행 배선 밖에서
다른 호출자가 그 값을 따로 준다. 경계(하한 = 건수 · 건수 + 1)를 그 함수 수준에서 잰다.

재현 근거(`basis`)와 개찰 주 표지의 변이 둘도 같은 자리에서 쟀다 — 근거를 맞바꾸면(`RECOMPUTED` ↔ `MIRRORED`,
2/2) 산출물 JSON 을 읽는 test 가 붉고, ISO 해를 달력 해로 바꾸면(1/1) 해가 갈리는 두 날의 단언이 붉다.

## 게이트 술어 — 「대상 목록 == 진단 모듈 전수」

술어가 세는 자리를 넓혔다(커널과 `app/` 두 자리의 `fit_diagnosis*.py` + 양쪽의 `fit_diagnosis*/` 하위 패키지).
대조는 clone 에서 쟀고, 끝난 뒤 `git status --porcelain` 이 빈 것을 단언했다.

| 대조 | 심은 것 | 결과 |
| --- | --- | --- |
| 음성 | 없음(지금 트리) | 초록 — 계약의 대상 목록을 늘리지 않는다 |
| 양성 n4 | `fit_diagnosis_extra/` 하위 패키지 둘 | 붉음 |
| 양성 n5 | `app/fit_diagnosis_score_cli.py` | 붉음 |
| 남는 제한 n2 | 접두가 다른 이름(`diagnosis_extra.py`) | 초록 — 이 술어 밖이다 |

미추적 파일은 `git ls-files` 가 아니라 **디스크 훑기**로 세므로 staging 전에도 잡힌다(n4 · n5 는 추가 상태에서 쟀고,
`__init__.py` 는 패키지 이름으로 센다).

## import 계약의 양성 대조 셋

진단 계약에서 간접 허용을 걷고 판정 조립 모듈을 금지에 넣은 것이 실제로 무는지를 clone 에서 쟀다. 기준선과 되돌린
뒤는 `9 kept, 0 broken`(exit 0)이고, 셋 다 `8 kept, 1 broken`(exit 1)이다.

| 대조 | 심은 것 | numstat | 결과 |
| --- | --- | --- | --- |
| p1 | 판 이름 어휘를 금지 모듈에서 바로 가져오기 | 1/1 | 붉음(직접 경로) |
| p2 | 금지 모듈을 재수출하는 중계 모듈을 거치기 | 1/1 | 붉음(사슬이 중계 → 금지 모듈로 찍힌다) |
| p3 | 계산 모듈에서 판정 조립을 직접 import | 1/0 | 붉음 |

p3 만 더하기다 — 「없던 import 를 넣는다」는 변이에 바꿔치기 꼴이 없다. `importlib` 로 이름을 문자열로 부르는 길은
이 계약이 보지 않는다(알려진 제한). 계약의 대상 목록 **밖**인 모듈은 `lint-imports` 도 보지 않으므로, 그 자리를 닫는
것은 위 절의 전수 등식이다(새 모듈이 같은 커밋에서 등재되게 만든다).

## 다음 걸음이 쓸 명령

16G-2 는 머지된 커밋에서 다음 한 줄을 손으로 돌린다(스냅숏 일곱 · 판정 JSON · 산출 자리는 저장소 밖).

```
uv run python -m ml_engine.app.fit_diagnosis_cli \
  --snapshot-dir <주1> … --snapshot-dir <주7> \
  --backtest-policy policy/strategy-backtest-v2.yaml \
  --verdict <판정 JSON> --output-dir <저장소 밖 자리>
```

## 16G-2 의 실행 (2026-12-24)

- 실행 전 손 확인(H-4): `sha256sum ml-engine/policy/strategy-backtest-v2.yaml` · 판정 JSON 의 `sha256sum` ·
  `git diff --name-only <채점 트리>..HEAD -- ml-engine/policy` · `git diff --name-only <16G 의 base>..HEAD --
  reports/evidence/m16/16f` — 지문 둘은 판정 보고의 값과 같고 두 diff 는 빈 출력이다. 값은 `findings.md` 「실행과 입력
  고정」에 있다.
- cmd: 위 「다음 걸음이 쓸 명령」 그대로 — `ml-engine/` 에서, 스냅숏 `opening-week-2026-W41` ~ `W47` 일곱과 16F-3 의
  판정 JSON 으로. 실행 자리는 머지 커밋의 깨끗한 체크아웃이다.
- exit: 0
- 핵심 결과: 표준 출력 한 줄(`fit-diagnosis.json 25687`) · 표준 오류 0 바이트 · 약 11 초. 재현 대조가 서서 산출물이
  쓰였다. 한 번 돌았고 다시 돌리지 않았다.
- 문서 커밋의 게이트 결과(Kotlin `check`)는 PR 의 CI 와 조치 코멘트가 정본이다.
