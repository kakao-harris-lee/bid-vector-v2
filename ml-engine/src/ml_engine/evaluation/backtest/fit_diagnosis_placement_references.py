"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_references` — `u` 의 기준
후보 셋과 그 거리(16H Q-7).

**기술 통계다.** 통계량을 문턱에 대어 「맞다 · 아니다」를 적지 않고, 어느 기준을 채택하자는
값도 아니다 — 크기를 읽는 눈금은 같은 산출물에 함께 싣는 합성 모집단(J-3)이다.

기준 셋:
- ㉠ 현행 — 16G 가 쓰는 기준 표본 **그대로**(`fit.institutional_reference_sample`, L-7).
- ㉡ 후보 격자마다 — 칸 안에 균등하게 하나씩 놓고 추첨 수만큼의 평균. ㉠ 과 같은 표본 크기 ·
  같은 seed 다(네 후보가 같은 난수를 쓰므로 후보 사이의 차에 표본오차가 덜 섞인다).
- ㉢ 발견 묶음의 실제 가격에서 공고마다 추첨 수만큼 고르는 **조합 전부**의 평균을 모은 분포.
  배치의 규칙을 몰라도 서는 기준이고, 배치가 주 사이에 같으면 작게 나온다 — 서로 가까운 배치
  사이의 바뀜은 잘 보이지 않는다.
"""

from __future__ import annotations

from dataclasses import dataclass
from enum import StrEnum
from itertools import combinations
from typing import Final

import numpy as np

from ml_engine.evaluation.backtest.fit import two_sample_ks
from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    CandidateGrid,
    CandidateName,
    published,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_grids import (
    candidate_cell_edges,
)

_COMBINATION_CHUNK_ROWS: Final[int] = 512
"""조합 평균을 한 번에 내는 행 수 — 공고마다 조합이 천 개를 넘어 전부 한 행렬에 올리면 수 GB
가 된다. 값 자체는 임계가 아니라 메모리 상한이고, 결과는 쪼개는 수와 무관하다."""


class ReferenceKind(StrEnum):
    """Q-7 의 기준 세 갈래 — 닫힌 어휘다."""

    CURRENT = "CURRENT"
    CANDIDATE_GRID = "CANDIDATE_GRID"
    DISCOVERY_COMBINATIONS = "DISCOVERY_COMBINATIONS"


class ReferenceAbsenceReason(StrEnum):
    """Q-7 을 **내지 못한** 사유 — 닫힌 어휘다(계약 갱신 L-15 · 완료 조건 2).

    거리 칸이 비는 꼴이 셋이고 산출물만 읽는 쪽이 셋을 구별해야 한다 — 보고서는 산출물을
    읽는다. `GROUP_BELOW_FLOOR` 는 군이 하한에 못 미친 것, `BUNDLE_SIDE_BELOW_FLOOR` 는
    발견 · 확인 한쪽이 못 미친 것(J-6), `DEGENERATE_ASSESSMENT_RANGE` 는 사정률의 정규화가
    서지 않은 것이다(범위 폭 0)."""

    GROUP_BELOW_FLOOR = "GROUP_BELOW_FLOOR"
    BUNDLE_SIDE_BELOW_FLOOR = "BUNDLE_SIDE_BELOW_FLOOR"
    DEGENERATE_ASSESSMENT_RANGE = "DEGENERATE_ASSESSMENT_RANGE"


@dataclass(frozen=True)
class ReferenceDistance:
    """확인 묶음의 관측 `u` 와 기준 하나 사이의 거리 — KS 통계량과 평균의 차다.

    `candidate` 는 ㉡ 에서만 채워진다(어느 후보 격자인가)."""

    reference: ReferenceKind
    candidate: CandidateName | None
    ks_statistic: float
    mean_difference: float


def candidate_reference_sample(
    grid: CandidateGrid, *, bin_count: int, draw_count: int, count: int, seed: int
) -> np.ndarray:
    """㉡ — 후보 격자의 칸마다 균등 난수 하나를 놓고 `draw_count` 개의 평균을 `count` 개.

    추첨은 **번호**를 뽑는 것이고 번호와 가격의 대응이 무작위라, 행마다 독립적인 무작위 순열의
    앞쪽을 쓰는 것과 같다(`institution.sample_assessment_ratios` 와 같은 꼴이다 — 그 함수는
    균등 폭 격자만 알아서 그대로 쓰지 못한다. 채점이 부르는 함수라 일반화하지 않는다)."""
    rng = np.random.default_rng(seed)
    edges = candidate_cell_edges(grid, bin_count=bin_count)
    prices = edges[:-1] + rng.random((count, bin_count)) * np.diff(edges)
    order = np.argsort(rng.random((count, bin_count)), axis=1)
    picked = np.take_along_axis(prices, order[:, :draw_count], axis=1)
    return np.asarray(picked.mean(axis=1), dtype=np.float64)


def combination_reference_sample(
    positions: np.ndarray, *, draw_count: int
) -> np.ndarray:
    """㉢ — 공고마다 `draw_count` 개를 고르는 조합 **전부**의 평균을 모은다(표본 추출이
    아니다, L-7)."""
    index = np.asarray(
        list(combinations(range(positions.shape[1]), draw_count)), dtype=np.int64
    )
    chunks = [
        positions[start : start + _COMBINATION_CHUNK_ROWS][:, index]
        .mean(axis=2)
        .reshape(-1)
        for start in range(0, positions.shape[0], _COMBINATION_CHUNK_ROWS)
    ]
    return np.concatenate(chunks) if chunks else np.zeros(0, dtype=np.float64)


def reference_distance(
    observed: np.ndarray,
    reference: np.ndarray,
    *,
    kind: ReferenceKind,
    candidate: CandidateName | None,
) -> ReferenceDistance:
    """관측과 기준 하나의 거리. KS 통계량은 16G 와 같은 함수에서 나온다(J-1)."""
    statistic, _ = two_sample_ks(observed, reference)
    return ReferenceDistance(
        reference=kind,
        candidate=candidate,
        ks_statistic=published(statistic),
        mean_difference=published(float(observed.mean() - reference.mean())),
    )
