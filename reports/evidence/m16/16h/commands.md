# M16 / 16H-1 — acceptance 실행

실측 HEAD: `4a4db0f5c` — 이 slice 의 **마지막 산출물 커밋**이다. 그 앞 커밋이 main(`435c300ff`) 병합이므로 이 수는
병합된 트리의 것이다. 명령은 CI 의 Python `ml-engine` job 이 도는 것 그대로이고 차례도 같다. 작업 디렉터리는
`ml-engine/`.

Kotlin `check` 전건은 이 레인에서 돌리지 않았다 — 그 job 의 증인은 PR 의 CI 다. evidence 를 쓰는 slice 라
`leakPatternGate` 가 걸리므로, 병합한 main 커밋 대비 바뀐 파일 **전수 24 건**(= rollback 의 복원 목록)에 참조형 스캔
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
| S-5 | `uv run python -m pytest tests -q` | 0 | 2009 passed (607.03s) |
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

`/tmp` 의 clone 에서 실측 HEAD 를 체크아웃해 돌렸다. 표적은 이 slice 의 test 둘(아래 표의 통제군이 그 수다)이고,
수 리터럴 게이트 · 16G test · 정책 test 는 그 축의 변이에만 더했다. 변이는 **더하기가 아니라 바꿔치우기**이고(스물여덟 —
나머지 다섯은 축의 꼴이 더하기나 지우기다: 칸을 더하는 셋 · 인자를 더하는 하나 · 멈춤을 지우는 하나), 라운드마다
`git diff --numstat` 으로 적용을 확인하고 `git checkout --` 로 되돌린 뒤 통제군을 다시 쟀다.

| 변이 | 바꾼 것 | 결과 |
| --- | --- | --- |
| 01 | Q-6 경계를 군 전체에서 읽음 | 2 failed |
| 02 | Q-6 두 비율 뒤바꿈 | 1 failed |
| 03 | J-6 확인 쪽 하한을 안 봄 | 2 failed |
| 04 | Q-7 관측 `u` 를 발견 묶음에서 | 2 failed |
| 05 | Q-7 ㉢ 을 확인 묶음에서 | 1 failed |
| 06 | Q-7 ㉡ 추첨이 늘 앞 넷 | 1 failed |
| 07 | Q-7 평균의 차 부호 | 1 failed |
| 08 | Q-8 주를 개찰일로 | 2 failed |
| 09 | Q-8 겹침의 최솟값을 최댓값으로 | 1 failed |
| 10 | Q-8 0.9 이상을 초과로 | 1 failed |
| 11 | Q-8 0.1 이하를 미만으로 | 1 failed |
| 12 | Q-9 가까운 띠 경계 | 1 failed |
| 13 | Q-9 넓힌 1 원 수를 군 전체에서 | 1 failed |
| 14 | Q-9 다른 후보에 ㉮ 포함 | 1 failed |
| 15 | Q-2 표준편차 자유도 | 1 failed |
| 16 | J-2 ② 하한과 같은 수의 경계 | 1 failed |
| 17 | J-2 ③ 하한과 같은 수의 경계 | 1 failed |
| 18 | J-3 섞임의 갈래 틀림 | 1 failed |
| 19 | J-3 바뀐 것의 확인을 안 바꿈 | 1 failed |
| 20 | J-3 두 건수 뒤바꿈 | 1 failed |
| 21 | L-8 스트림을 차례 번호로 | 1 failed |
| 22 | L-10 `top_agency` 칸 | 2 failed |
| 23 | L-10 `member_rows` 칸 | 2 failed |
| 24 | CLI 에 다른 이름의 판정 인자 | 1 failed |
| 25 | Q-1 정책 version 을 안 봄 | 1 failed |
| 26 | CLI 배타 생성을 덮어쓰기로 | 1 failed |
| 27 | 두 축 짝 상한의 멈춤을 없앰 | 1 failed |
| 28 | 같은 값의 반을 `/ 2` 로 | **초록** |
| 29 | 정책 하한을 201 로 | **초록** |
| 30 | Q-4 같은 값을 온전히 센다 | 1 failed |
| 31 | Q-2 분위수를 보간 없는 방식으로 | 1 failed |
| 32 | 16G `bin_index` 의 절단 제거 | 11 failed |
| 33 | 출력 트리에 등재 없는 레코드 하나 | 1 failed |
| 통제군 | 변이 없음 | 129 passed |

**초록 둘은 게이트의 알려진 한계이고 거동 변화가 아니다.** 28 은 이미 등재된 수로 계약의 수를 바꿔 적는 꼴이라 수
리터럴 게이트의 허용 키((파일, 값))를 지난다 — 값이 같으므로 산출물도 같고, 계약의 수 자체는 등식 test 가 든다.
29 는 정책 파일의 하한이고 이 slice 의 정책 변경은 0 이다 — 실행 때는 16G 산출물의 정책 지문 대조가 막는다.

27 · 31 · 33 은 이 라운드가 세운 자리를 되묻는 변이다(상한 멈춤 · 분위수 방식 · 등재 없는 레코드). 22 · 23 · 24 ·
33 은 **더하기만** 하는 변이인데 붉다 — 게이트가 집합 등식이라 새 칸 · 새 인자 · 새 레코드가 등식을 깬다.

표의 모집단은 **지금 코드에서 살아 있을 수 있는 축**이다. 변이가 붉은지는 생산 코드와 **그 축의 표적 test 둘 다**에
달려 있으므로, 더 앞선 측정에서 붉었던 축 가운데 **둘 중 하나라도 뒤에 바뀐 것**은 다시 쟀다 — 30 · 31 · 32 는
생산 코드가 바뀌어서(같은 값의 반 · 분위수 방식 · 공유 함수가 된 `bin_index`), 아래 표의 22 · 23 · 24 · 26 · 33 ·
B8 은 표적 test 가 바뀌어서다. 그 밖의 행은 둘 다 그대로여서 다시 재지 않았다.

옛 코드에서 붉은 것도 한 번 쟀다: 생산 코드 둘(`_group` · `_buckets`)을 착수 base 로 되돌리고 새 test 를 돌리면
`4 failed, 123 passed` 다 — 하한 미만 쪽의 주 축을 걷는 재현 test, Q-7 을 내지 못한 사유 둘, 출력 칸의 꼴 등식이다.

### 리뷰 라운드 2 가 세운 축과 표적 test 가 바뀐 축 (실측 HEAD 에서 전수)

꼴 축은 **칸을 실제로 채운** 변이다(기본값을 가진 칸 하나). 앞선 측정에서 이 가운데 둘(`dict[int, int]` ·
`float` 한 칸)은 두 꼴만 보는 등식을 지났고 넷(`list[int]` · `Sequence[int]` · `object` · 인자 없는 `tuple`)과
둘(`Any` · 하위 클래스)은 길이 test 에서만 붉었다 — 전수 등식이 그 여덟을 같은 자리에서 잡는다.

| 변이 | 바꾼 것 | 결과 |
| --- | --- | --- |
| F1 | 출력 레코드에 `dict[int, int]` 칸 | 1 failed |
| F2 | 출력 레코드에 `float` 한 칸 | 1 failed |
| F3 | 출력 레코드에 `list[int]` 칸 | 1 failed |
| F4 | 출력 레코드에 `Sequence[int]` 칸 | 1 failed |
| F5 | 출력 레코드에 `object` 칸 | 1 failed |
| F6 | 출력 레코드에 인자 없는 `tuple` 칸 | 1 failed |
| F7 | 출력 레코드에 `Any` 칸 | 1 failed |
| F8 | 하위 클래스에 숨긴 칸(출력 트리의 annotation 을 그 하위 클래스로) | 2 failed |
| F9 | 출력 레코드에 금지 이름의 스칼라 칸(`planned_price`) | 2 failed |
| C1 | CLI 에 위치 인자 | 1 failed |
| C2 | 인자 해석 함수 안에서 인자 하나 더함 | 1 failed |
| B1 | 주 축 걷기가 확인 쪽만 봄 | 1 failed |
| B2 | 주 축 걷기가 하한과 같아도 걷음 | 1 failed |
| B3 | 산출 자리를 잡지 못한 실패를 거절로 안 바꿈 | 1 failed |
| B4 | Q-9 먼 띠의 등호를 옮김 | 1 failed |
| B5 | J-3 의 94% 몫을 반으로 | 1 failed |
| B6 | J-3 ㉢ 의 기준을 확인 묶음에서 | 1 failed |
| B7 | J-3 의 추첨이 늘 앞 넷 | 1 failed |
| B8 | 기관 공고 수 문턱을 0 으로 | 1 failed |
| 22 | L-10 `top_agency` 칸 | 2 failed |
| 23 | L-10 `member_rows` 칸 | 2 failed |
| 24 | CLI 에 다른 이름의 판정 인자 | 1 failed |
| 26 | CLI 배타 생성을 덮어쓰기로 | 1 failed |
| 33 | 출력 트리에 등재 없는 레코드 하나 | 2 failed |
| 통제군 | 변이 없음 | 139 passed |

B8 은 **처음 재었을 때 초록**이었다(143 passed). 앞 판들이 기관마다 꼭 문턱만큼을 두어 문턱을 0 으로 내려도 같은
수가 나왔고, 코드 없는 공고를 세지 않는 판은 문턱 앞에서 걸러진다. 문턱 미만인 기관을 하나 더 둔 판을 더해 닫았고,
위 수는 그 뒤의 것이다.

## 16G 의 거동 0 (L-18 뒤 재측정)

`one_price_per_bin` 을 16G 쪽으로 옮긴 뒤 같은 합성 스냅숏에서 진단 CLI 를 다시 돌렸다. 착수 base 와 마지막
산출물 커밋의 `fit-diagnosis.json` 이 **`cmp` 로 같다**(11,533 바이트 · sha256 앞자리 `f23f6cd5`).
