"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_grids` — 격자의 칸 경계와
「`k` 번째 가격이 `k` 번째 칸에 있는가」(16H Q-5 · Q-6).

격자는 두 가지로 온다 — 계약이 고정한 후보 넷(Q-5)과 자료에서 읽은 경계 열넷(Q-6). 둘 다
**위치 공간**의 경계 배열 하나로 환원되므로 맞춰 보는 술어는 한 자리다.

1 원 규칙은 **칸의 양 끝**에 걸린다(Q-5) — 범위의 양 끝에만 거는 16G 의 정의(G-4)와 다르고,
그래서 ㉮ 의 비율이 Q-1 의 값과 다를 수 있다. 허용 폭은 공고마다 다르다(범위 폭이 다르다).
"""

from __future__ import annotations

import numpy as np

from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    CandidateGrid,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import MATCH_TOLERANCE_WON


def candidate_cell_edges(grid: CandidateGrid, *, bin_count: int) -> np.ndarray:
    """후보 격자의 칸 경계 `bin_count + 1` 개(위치 공간의 0 에서 1 까지).

    갈린 쪽 안의 칸은 폭이 같고 두 쪽의 칸 수를 더하면 `bin_count` 다 — 그래서 한쪽 칸 수만
    있으면 경계가 정해진다. 거울상 후보는 **위쪽** 칸 수로 적혀 있다."""
    if grid.split is None or grid.cell_count is None:
        # ㉮ — 갈림점도 칸 수도 없는 유일한 후보다(둘은 함께 비어 있다).
        return np.linspace(0.0, 1.0, bin_count + 1)
    lower = bin_count - grid.cell_count if grid.counted_from_upper else grid.cell_count
    return np.concatenate(
        (
            np.linspace(0.0, grid.split, lower + 1),
            np.linspace(grid.split, 1.0, bin_count - lower + 1)[1:],
        )
    )


def read_cell_edges(boundaries: np.ndarray) -> np.ndarray:
    """Q-6 — 자료에서 읽은 경계 열넷을 칸 경계 열여섯으로. 양 끝은 범위의 끝이다."""
    return np.concatenate((np.zeros(1), boundaries, np.ones(1)))


def position_tolerance(*, low: np.ndarray, high: np.ndarray) -> np.ndarray:
    """1 원을 **위치 공간**으로 옮긴 공고별 허용 폭 — 열이 하나인 행렬이다.

    금액이 원 단위라 칸의 끝에서 그 안의 차는 표현의 오차다(16G 의 `MATCH_TOLERANCE_WON` 과
    같은 사유이고 같은 값이다). 합성 모집단은 원 단위가 없으므로 허용 폭이 0 이다(L-8)."""
    return np.asarray(MATCH_TOLERANCE_WON / (high - low))


def cell_hits(
    positions: np.ndarray, *, edges: np.ndarray, tolerance: np.ndarray
) -> np.ndarray:
    """공고마다 순위마다 「그 가격이 **제 칸** 안에 있는가」.

    `positions` 는 공고마다 오름차순으로 놓인 위치 행렬이고(순위가 열이다), `tolerance` 는
    공고마다 한 값이다. 칸의 양 끝에서 허용 폭 안의 가격은 그 칸 안으로 센다 — 그래서 이웃한
    두 칸에 함께 드는 가격이 있을 수 있고, 「모든 순위가 제 칸」은 그래도 의미를 지킨다
    (가격 하나가 두 칸에 들어도 그 순위의 칸은 하나다)."""
    return np.asarray(
        (positions >= edges[:-1] - tolerance) & (positions <= edges[1:] + tolerance)
    )
