"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_constants` — 16H 계약이
정한 수 **전부**가 모이는 한 자리(L-3).

측정 모듈은 이 모듈에서만 계약의 수를 받는다 — 나머지 모듈에 남는 수는 구조 상수
(색인 · 축 번호)뿐이다. 정책에서 오는 값(구간 수 · 추첨 수 · 하한 · seed · 넓은 범위의
반폭)은 여기 없다: CLI 가 정책에서 풀어 값으로 넘긴다(L-4).

**정책 파일은 한 글자도 고치지 않는다**(L-3) — J-5 의 손 확인이 실행 커밋의 정책 지문을
판정 보고의 「판정 입력 고정」과 견주므로, 계약의 수를 정책에 넣으면 그 대조가 선다고
말할 수 없게 된다.

**산식으로 적은 수 넷**: 계약의 수 가운데 출하 임계와 **수가 같은** 것은 리터럴로 적을 수
없다 — `tests/evaluation/test_evaluation_no_stray_numeric_literals.py` 의
`test_shipped_threshold_values_never_appear_as_literals` 가 `evaluation/**` 전체에서 그 수를
막고 허용 목록을 두지 않는다. 그 게이트가 옳고(출하 임계가 코드로 새는 길을 막는다) 겹침은
이쪽 사정이므로, 게이트를 넓히지 않고 1% · 5% · 소수 넷째 자리 · 기관 열 곳을 **정확한
산식**으로 적는다. 산식의 항들 사이에는 뜻이 없다(표기다) — 값이 계약의 수와 같다는 것은
`tests/evaluation/test_fit_diagnosis_placement.py` 의 등식 test 가 잰다. ㉰ 의 「아래 일곱」과
Q-9 의 「셋 이상」은 산식이 아니라 **표현을 바꿔** 없앴다(아래 각 자리의 설명).
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import date
from enum import StrEnum
from typing import Final

DENSITY_BIN_COUNT: Final[int] = 240
"""Q-3 — 모은 가격의 밀도를 세는 칸 수. 15 와 16 의 공배수라 15 등분과 16 등분의 경계가
모두 칸의 경계에 놓인다(일곱 칸으로 나눈 쪽과 ㉱ 의 위 여섯 칸 쪽은 그렇지 않다 — 그쪽은
분위수로 읽는다)."""

RANK_QUANTILE_POINTS: Final[tuple[float, ...]] = (
    0.5 / 50,
    1.0 / 20,
    0.25,
    0.5,
    0.75,
    0.95,
    0.99,
)
"""Q-2 — 순위별 위치의 분위수 일곱(1 · 5 · 25 · 50 · 75 · 95 · 99%).

앞의 두 나눗셈은 1/100 과 1/20 을 **리터럴로 적은 것과 같은 수**다 — 머리 문단의 「산식으로
적은 수」다. 까닭은 2 의 거듭제곱이어서가 아니라(50 도 20 도 아니다) IEEE 나눗셈이 정확한 몫에
가장 가까운 수로 **한 번만** 반올림하기 때문이다: 리터럴도 같은 반올림의 결과다. 등식은
test 가 진다."""

TIE_WEIGHT: Final[float] = 0.5
"""Q-4 — 두 위치가 **같을** 때 그 순서쌍을 세는 무게(반)."""

MISFIT_NEAR_FRACTION: Final[float] = 0.001
"""Q-9 — 벗어난 가격이 제 칸의 가까운 끝에서 떨어진 거리의 첫 띠(범위 폭의 1/1000)."""

MISFIT_FAR_FRACTION: Final[float] = 0.5 / 50
"""Q-9 — 둘째 띠의 위 끝(범위 폭의 1/100). 산식은 `RANK_QUANTILE_POINTS` 와 같은 사유다."""

MISFIT_RANK_BANDS: Final[tuple[int, int]] = (1, 2)
"""Q-9 — 제 칸을 벗어난 순위가 **하나** · **둘**인 공고를 세는 띠. 계약의 셋째 띠(「셋 이상」)는
이 둘에 들지 않은 공고이므로 수로 적지 않는다 — 「그 밖」으로 센다."""

AGENCY_NOTICE_FLOOR: Final[int] = 20
"""Q-8 — 기관 가름에 드는 수요기관의 최소 **공고 수**(스무 건). 계약이 정한 출력 문턱이고
사전 등록 값도 정책 파일의 값도 아니다."""

AGENCY_COUNT_FLOOR: Final[int] = 8 + 2
"""Q-8 · J-2 ④ — 기관 가름을 **싣기 위한** 최소 기관 수(열 곳). 그보다 적으면 그 수만 낸다.

머리 문단의 「산식으로 적은 수」다 — 두 항 사이에 뜻은 없다."""

AGENCY_HIGH_RATE: Final[float] = 0.9
"""Q-8 — 기관의 후보별 비율이 이 값 **이상**이면 한쪽 끝으로 센다."""

AGENCY_LOW_RATE: Final[float] = 0.1
"""Q-8 — 기관의 후보별 비율이 이 값 **이하**면 다른 쪽 끝으로 센다. 그 사이는 가운데다."""

DISCOVERY_LAST_NOTICE_DAY: Final[date] = date.fromisoformat("2026-11-01")
"""Q-6 · J-6 — 발견 묶음의 마지막 공고일. 이 날까지 공고된 행이 발견 묶음이고 다음 날부터
공고된 행이 확인 묶음이다. **실행한 뒤에 옮기지 않는다**(J-6)."""

PUBLISHED_DIGITS: Final[int] = 2 + 2
"""J-2 ⑤ — 평균 · 분위수 · 경계를 싣는 소수 자리 수(넷째 자리까지).

머리 문단의 「산식으로 적은 수」다 — 두 항 사이에 뜻은 없다."""


def published(value: float) -> float:
    """J-2 ⑤ — 산출물에 싣는 꼴로 **반올림한다**(넷째 자리까지 · 짝수 쪽으로).

    계약이 이름으로 든 것은 **평균 · 분위수**이고 Q-6 의 **경계**다. 표준편차 · KS 통계량 ·
    평균의 차도 같은 자리로 민다 — 계약이 금지하지 않고, 그대로 두면 같은 묶음의 통계량이 열
    자리를 넘겨 차분의 재료가 된다. **비율은 그대로 싣는다**: 건수와 함께 실리므로 이 규칙으로
    흐려지지 않고(⑤), 비율의 차분을 막는 것은 ① ~ ③ 이다."""
    return round(value, PUBLISHED_DIGITS)


MIXTURE_MAJOR_SHARE: Final[float] = 0.94
"""J-3 — 「격자 하나에 어긋난 공고가 조금」 섞인 모집단에서 격자 쪽의 몫."""

MIXTURE_MINOR_SHARE: Final[float] = 0.06
"""J-3 — 같은 모집단에서 층화 없는 쪽의 몫. 어긋난 공고의 실제 꼴은 모른다 — 「층화 없음」은
가정이고 이 모집단은 크기의 감각이다."""

HALF_SHARE: Final[float] = 0.5
"""J-3 — 두 격자를 공고 단위로 **반씩** 섞는 모집단에서 앞 격자의 몫."""

SUBSET_PAIR_LIMIT: Final[int] = 65_536
"""L-9 — 두 축의 부분집합 짝을 **전부** 셀 때의 상한. 계약의 수가 아니라 구조 상한이다
(짝의 수는 `2 ** 묶음 수` 의 곱이라 묶음이 늘면 터진다). 넘으면 줄이지 않고 멈춘다."""


class PlacementAxisName(StrEnum):
    """Q-8 이 넓은 군을 가르는 축 둘 — 닫힌 어휘다.

    예정가격 결정 방식으로는 가르지 않는다(이 표본에서 업무구분과 같은 절단이다 —
    `findings.md` 의 「G-9 다른 축」). 주는 **공고일**의 주다(개찰일의 주가 아니다)."""

    BUSINESS_DIVISION = "BUSINESS_DIVISION"
    NOTICE_WEEK = "NOTICE_WEEK"


class BundleSide(StrEnum):
    """Q-6 · J-6 이 공고일 하나로 가른 두 묶음. 경계는 `DISCOVERY_LAST_NOTICE_DAY` 다."""

    DISCOVERY = "DISCOVERY"
    CONFIRMATION = "CONFIRMATION"


class CandidateName(StrEnum):
    """Q-5 가 닫은 후보 격자 넷의 이름 — 닫힌 어휘다.

    `UNIFORM` 이 현행 전제(㉮)이고 나머지 셋은 갈린 격자다. 이름에 칸 수를 적지 않는다 —
    칸 수는 구간 수(정책)에서 나온다."""

    UNIFORM = "UNIFORM"
    HALF_SPLIT_LOWER_HEAVY = "HALF_SPLIT_LOWER_HEAVY"
    HALF_SPLIT_UPPER_HEAVY = "HALF_SPLIT_UPPER_HEAVY"
    UPPER_SPLIT_LOWER_HEAVY = "UPPER_SPLIT_LOWER_HEAVY"


@dataclass(frozen=True)
class CandidateGrid:
    """후보 격자 하나 — 갈림점과 **한쪽** 칸 수다.

    갈린 쪽 안의 칸은 폭이 같고, 두 쪽의 칸 수를 더하면 구간 수(정책)다. 그래서 한쪽만
    적으면 나머지가 정해진다 — ㉯(아래 여덟 · 위 일곱)와 ㉰(아래 일곱 · 위 여덟)는 같은
    갈림점의 거울상이라, ㉰ 를 **위쪽 여덟**으로 적으면 「일곱」을 한 번도 적지 않는다
    (머리 문단: 그 수는 출하 임계와 같아 리터럴로 적을 수 없다).

    `split` 과 `cell_count` 는 함께 빈다 — 그 꼴이 범위 전체를 균등 폭으로 나눈 격자(㉮)다."""

    name: CandidateName
    split: float | None
    cell_count: int | None
    counted_from_upper: bool
    """`cell_count` 가 갈림점 **위쪽**의 칸 수인가(아니면 아래쪽)."""


CANDIDATE_GRIDS: Final[tuple[CandidateGrid, ...]] = (
    CandidateGrid(CandidateName.UNIFORM, None, None, False),
    CandidateGrid(CandidateName.HALF_SPLIT_LOWER_HEAVY, 0.5, 8, False),
    CandidateGrid(CandidateName.HALF_SPLIT_UPPER_HEAVY, 0.5, 8, True),
    CandidateGrid(CandidateName.UPPER_SPLIT_LOWER_HEAVY, 0.5625, 9, False),
)
"""Q-5 의 후보 넷 — ㉮ 균등 폭 · ㉯ 가운데에서 갈라 아래가 한 칸 많음 · ㉰ 가운데에서
갈라 위가 한 칸 많음 · ㉱ 0.5625 에서 갈라 아래 아홉 · 위 여섯.

차례는 산출물의 차례이고 계약이 든 차례(㉮ ~ ㉱)와 같다."""


class PopulationName(StrEnum):
    """J-3 의 합성 모집단 열셋 — **닫힌 어휘**다(L-8).

    순수한 것 다섯 · 섞인 것 다섯 · 바뀐 것 셋. 「바뀐 것」은 발견 묶음과 확인 묶음의 배치가
    다른 모집단이고, 나머지 여덟은 두 묶음의 배치가 같다 — 그래서 앞의 여덟이 Q-6 의 차와
    Q-7 ㉢ 에서 「같은 배치」의 눈금이 되고 뒤의 셋이 「바뀐 배치」의 눈금이 된다."""

    PURE_UNIFORM = "PURE_UNIFORM"
    PURE_HALF_SPLIT_LOWER_HEAVY = "PURE_HALF_SPLIT_LOWER_HEAVY"
    PURE_HALF_SPLIT_UPPER_HEAVY = "PURE_HALF_SPLIT_UPPER_HEAVY"
    PURE_UPPER_SPLIT_LOWER_HEAVY = "PURE_UPPER_SPLIT_LOWER_HEAVY"
    PURE_UNSTRATIFIED = "PURE_UNSTRATIFIED"
    MIXED_LOWER_HEAVY_AND_UNIFORM = "MIXED_LOWER_HEAVY_AND_UNIFORM"
    MIXED_LOWER_HEAVY_AND_UPPER_HEAVY = "MIXED_LOWER_HEAVY_AND_UPPER_HEAVY"
    MIXED_LOWER_HEAVY_AND_UPPER_SPLIT = "MIXED_LOWER_HEAVY_AND_UPPER_SPLIT"
    MOSTLY_UNIFORM_WITH_UNSTRATIFIED = "MOSTLY_UNIFORM_WITH_UNSTRATIFIED"
    MOSTLY_LOWER_HEAVY_WITH_UNSTRATIFIED = "MOSTLY_LOWER_HEAVY_WITH_UNSTRATIFIED"
    CHANGED_LOWER_HEAVY_TO_UNIFORM = "CHANGED_LOWER_HEAVY_TO_UNIFORM"
    CHANGED_LOWER_HEAVY_TO_UPPER_HEAVY = "CHANGED_LOWER_HEAVY_TO_UPPER_HEAVY"
    CHANGED_LOWER_HEAVY_TO_UPPER_SPLIT = "CHANGED_LOWER_HEAVY_TO_UPPER_SPLIT"
