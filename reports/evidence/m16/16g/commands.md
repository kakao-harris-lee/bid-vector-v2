# M16 / 16G-1 — acceptance 실행

실측 HEAD: `3e3f515a7`. 명령은 CI 의 Python `ml-engine` job 이 도는 것 그대로이고, 차례도 같다. 작업 디렉터리는
`ml-engine/`. 이 slice 의 마지막 커밋은 main 을 병합한 `9952f4faf` 이고, 그 커밋에서 이 job 의 **입력이 바이트
등식**이라 아래 표가 그대로 선다(바로 아래 절).

Kotlin `check` 는 이 레인에서 돌리지 않았다 — 이 호스트는 같은 시각 운영 release 빌드를 돌리므로 Gradle 을 띄우지
않는다(레인 지시). 그 job 의 증인은 PR 의 CI 다. evidence 를 쓰는 slice 라 `leakPatternGate` 가 걸리므로, base 대비
바뀐 파일 전수에 참조형 스캔(`command grep -cniE -f config/quality/leak-patterns.txt` 의 주석 제거 꼴)을 돌려 전부
0 인 것을 먼저 확인했다.

## 병합 커밋에서 이 job 을 다시 돌리지 않은 근거 (트리 동일성)

`ml-engine` job 의 입력을 두 커밋(`3e3f515a7` · `9952f4faf`)에서 견줬다. 같으면 같은 명령이 같은 결과를 낸다.

| 확인 | 명령 | 결과 |
| --- | --- | --- |
| `ml-engine/` 트리 | `git rev-parse <sha>:ml-engine` | 두 커밋에서 같은 트리(`5ea37a2496…`) |
| job 이 그 밖에서 읽는 입력 전수 | 워크플로의 이 job 단계를 읽어 뽑은 14 경로를 `git rev-parse <sha>:<경로>` 로 | **전부 같다** — `contracts/`(stub 생성의 단일 출처) · `.github/workflows/`(S-12) · `tools/one-command-parity.py` · `tools/one-command-check.sh` · `tools/workflow-action-pins-parity.py` · `config/quality` 의 셋 · `docs/adr` 하나 · `fixtures/` · 루트 `pyproject.toml` · `reports/evidence/m6/6g/snapshot-schema.md` · `reports/evidence/m5/`(S-7 의 기록과 승인 장부) |
| 두 커밋의 **전체** 차이 | `git diff --name-status` | 12 경로뿐이고 위 입력과 겹침 0(Kotlin test 넷 · 게이트 등록부 · census 의 SQL 둘과 evidence 둘 · 이 slice 의 evidence 셋) |
| 그 12 경로를 Python 쪽이 읽는가 | 소스·test 전수 grep | 0 — 걸린 두 줄은 경로가 아니라 함수 이름(`policy_use_census`)이다. 같은 술어가 실제 경로 문자열(`snapshot-schema` · `award-method-corpus`)은 잡는다(음성 대조) |

병합은 첫 병합이고 손 해소 줄이 없다(`git diff-tree --cc` 빈 출력 · 부모 둘). 그 커밋의 Kotlin 쪽 증인은 PR 의 CI 다.

| 단계 | 명령 | exit | 핵심 결과 |
| --- | --- | --- | --- |
| S-1 | `uv sync --frozen --all-extras` | 0 | lock 그대로 설치 |
| S-1b | serving extras 분리 확인(워크플로의 셸 블록 그대로) | 0 | 금지 패키지 다섯 전부 import 불가 |
| S-2 | `uv run ruff check .` | 0 | All checks passed |
| S-2 | `uv run ruff format --check .` | 0 | 251 파일 전부 꼴대로 |
| S-3 | `uv run mypy --strict src/ml_engine` | 0 | 112 파일 오류 0 |
| S-4 | `uv run lint-imports` | 0 | 계약 9 건 전부 KEPT |
| S-5 | `uv run python -m pytest tests -q` | 0 | 1864 passed (521.50s) |
| S-6 | `uv run python tools/design_ratchet.py --check` | 0 | 위반 0 |
| S-7 | 재활용 출처 두 자리 대조 + 양성 대조 | 0 | 양성 대조가 기대대로 실패 |
| S-9 | Python 버전 두 자리 대조 | 0 | 3.12 등식 |
| S-11 | wheel 빌드 + 설치본 재수출 | 0 | 1 passed |
| S-12 | 워크플로 액션 핀 등식 | 0 | uses 28 건 다중집합 등식 |
| — | one-command 전건 등식 | 0 | 45 줄이 세 job 과 세 절에서 같은 열 |

마지막 `ruff check` 는 `--no-cache` 로 한 번 더 돌렸다(exit 0) — 모듈보다 test 를 먼저 쓴 라운드에서 import 분류가
캐시에 낡는 일이 있었다.

## 범위 밖이지만 함께 잰 것

- 중복 래칫: 맨손 실행은 Kotlin CPD 리포트가 없어 exit 2 로 선다(리포트 부재이고 판정이 아니다). CPD 밖 세 축을
  도구의 함수로 직접 재서 **전부 한도 그대로**임을 확인했다 — Python 함수 본문 군 1/1 · 셸 반복 블록 5/5 ·
  web 반복 토큰 0/0. 신설 모듈이 만든 군은 없다.

## 거동 0 증인 — 채점은 그대로다

같은 합성 fixture(판 셋: 판정까지 간 판 · 적합도 거부 · 표본 부족)를 base `428164a74` 와 실측 HEAD 의 clone 에서
각각 채점해 판정 JSON 의 길이와 sha256 을 견줬다. 세 판 모두 **바이트 등식**이다(`diff` 차이 0). 스냅숏은
`_backtest_fixture` 가 짓는 합성 행이고 실 자료를 읽지 않는다.

## 변이 (버릴 clone · 바꿔치기 · 되돌린 뒤 트리 깨끗)

기준선은 초록이다(진단 계산 44 passed · CLI 21 passed). 변이마다 `git diff --numstat` 으로 바꿔치기인 것을 확인하고,
표적 test 를 돌린 뒤 되돌려 `git status --porcelain` 이 빈 것을 단언했다. `1/3` · `1/6` 은 여러 줄 식을 한 줄로
바꿔치운 자리다(더하기가 아니다).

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

`m0 ~ m13` 은 앞 판에서 **초록이었던** 자리다(검증자 변이 표 0 · 1 · 4 · 5 · 7 · 11 · 12 · 13). 전부 비대칭
모집단이나 닫힌 값으로 다시 잠갔다.

## import 계약의 양성 대조 셋

진단 계약에서 간접 허용을 걷고 판정 조립 모듈을 금지에 넣은 것이 실제로 무는지를 clone 에서 쟀다. 기준선과 되돌린
뒤는 `9 kept, 0 broken`(exit 0)이고, 셋 다 `8 kept, 1 broken`(exit 1)이다.

| 대조 | 심은 것 | numstat | 결과 |
| --- | --- | --- | --- |
| p1 | 판 이름 어휘를 금지 모듈에서 바로 가져오기 | 1/1 | 붉음(직접 경로) |
| p2 | 금지 모듈을 재수출하는 중계 모듈을 거치기 | 1/1 | 붉음(사슬이 중계 → 금지 모듈로 찍힌다) |
| p3 | 계산 모듈에서 판정 조립을 직접 import | 1/0 | 붉음 |

p3 만 더하기다 — 「없던 import 를 넣는다」는 변이에 바꿔치기 꼴이 없다. `importlib` 로 이름을 문자열로 부르는 길은
이 계약이 보지 않는다(알려진 제한).

## 다음 걸음이 쓸 명령

16G-2 는 이 커밋에서 다음 한 줄을 손으로 돌린다(스냅숏 일곱 · 판정 JSON · 산출 자리는 저장소 밖).

```
uv run python -m ml_engine.app.fit_diagnosis_cli \
  --snapshot-dir <주1> … --snapshot-dir <주7> \
  --backtest-policy policy/strategy-backtest-v2.yaml \
  --verdict <판정 JSON> --output-dir <저장소 밖 자리>
```
