"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_grids` — 격자의 칸 경계와
「`k` 번째 가격이 `k` 번째 칸에 있는가」(16H Q-5 · Q-6).

격자는 두 가지로 온다 — 계약이 고정한 후보 넷(Q-5)과 자료에서 읽은 경계 열넷(Q-6). 둘 다
**위치 공간**의 경계 배열 하나로 환원되므로 맞춰 보는 술어는 한 자리다.

1 원 규칙은 **칸의 양 끝**에 걸린다(Q-5) — 범위의 양 끝에만 거는 16G 의 정의(G-4)와 다르고,
그래서 ㉮ 의 비율이 Q-1 의 값과 다를 수 있다. 허용 폭은 공고마다 다르다(범위 폭이 다르다).
"""

from __future__ import annotations

from dataclasses import dataclass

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


@dataclass(frozen=True)
class CellFrame:
    """칸 판정에 드는 값과 **그 값의 단위** — 1 원 규칙을 원 단위에서 재기 위한 꼴이다.

    실제 공고에서는 `values` 가 공고마다 오름차순으로 놓인 **원 단위 가격**이고 `low` · `span`
    이 그 공고의 선언 범위(열이 하나인 행렬), `tolerance` 가 1 원이다. 합성 모집단에서는
    `values` 가 위치이고 `low` 가 0 · `span` 이 1 · `tolerance` 가 0 이다(L-8).

    **위치 공간에서 재지 않는 사유**: 위치는 `(가격 - 아래끝) / 범위폭` 이라 나눗셈의 반올림이
    1 원의 1e-9 쯤 되는 오차를 남긴다. 칸 경계에서 정확히 1 원 아래인 가격은 그 오차 하나로
    「밖」이 된다 — 1 원 규칙이 있는 자리가 바로 그 경계이므로, 16G 가 하듯(`MATCH_TOLERANCE_WON`
    과 `difference <=`) **원 단위에서** 비교한다. 1e9 쯤의 두 수를 빼는 것은 정확하다."""

    values: np.ndarray
    low: np.ndarray
    span: np.ndarray
    tolerance: float

    def rows(self, selector: np.ndarray) -> CellFrame:
        """행을 고른 같은 꼴 — 발견 · 확인 묶음을 가르는 자리에서 쓴다."""
        return CellFrame(
            values=self.values[selector],
            low=self.low[selector],
            span=self.span[selector],
            tolerance=self.tolerance,
        )


def won_frame(prices: np.ndarray, *, low: np.ndarray, high: np.ndarray) -> CellFrame:
    """실제 공고의 칸 판정 꼴 — 가격을 공고마다 오름차순으로 놓는다.

    가격의 오름차순은 위치의 오름차순과 같다(위치는 가격의 단조 변환이다). 그래서 `positions`
    를 따로 정렬한 것과 순위가 어긋나지 않는다."""
    return CellFrame(
        values=np.sort(prices, axis=1),
        low=low,
        span=high - low,
        tolerance=MATCH_TOLERANCE_WON,
    )


def position_frame(positions: np.ndarray) -> CellFrame:
    """합성 모집단의 칸 판정 꼴 — 원 단위가 없으므로 허용 폭이 0 이다(L-8)."""
    rows = positions.shape[0]
    return CellFrame(
        values=positions,
        low=np.zeros((rows, 1)),
        span=np.ones((rows, 1)),
        tolerance=0.0,
    )


def cell_hits(frame: CellFrame, *, edges: np.ndarray) -> np.ndarray:
    """공고마다 순위마다 「그 가격이 **제 칸** 안에 있는가」.

    칸 경계를 `frame` 의 단위로 옮겨(`low + span * edges`) 그 자리에서 견준다. 칸의 양 끝에서
    허용 폭 안의 가격은 그 칸 안으로 센다 — 그래서 이웃한 두 칸에 함께 드는 가격이 있을 수
    있고, 「모든 순위가 제 칸」은 그래도 의미를 지킨다(가격 하나가 두 칸에 들어도 그 순위의
    칸은 하나다)."""
    cells = frame.low + frame.span * edges
    return np.asarray(
        (frame.values >= cells[:, :-1] - frame.tolerance)
        & (frame.values <= cells[:, 1:] + frame.tolerance)
    )
