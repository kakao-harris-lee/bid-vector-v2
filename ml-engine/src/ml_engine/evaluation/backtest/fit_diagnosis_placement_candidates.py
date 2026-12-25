"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_candidates` — 고정 후보
격자의 비율과 가름, 자료에서 읽은 격자(16H Q-5 · Q-6).

Q-5 의 후보는 **서로 겹친다** — 한 격자에 놓인 공고가 다른 후보에도 맞을 수 있다. 그래서
후보별 비율만으로는 가르지 못하고, 공고를 「어느 후보에도 맞지 않음 · 한 후보에만 맞음(후보
마다) · 둘 이상에 맞음」으로 함께 가른다. 그 수들을 J-3 의 눈금과 나란히 읽는 것이 계약의
「읽는 법」이다.
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    CANDIDATE_GRIDS,
    CandidateName,
    published,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_grids import (
    candidate_cell_edges,
    cell_hits,
    read_cell_edges,
)


@dataclass(frozen=True)
class CandidateRate:
    """Q-5 — 후보 하나에서 「`k` 번째 가격이 `k` 번째 칸에 있다」가 열다섯 순위 모두에서
    참인 공고의 비율."""

    candidate: CandidateName
    rate: float


@dataclass(frozen=True)
class CandidatePartition:
    """Q-5 의 가름 — 후보가 겹치므로 비율과 **함께** 읽는다.

    `single_matches` 는 후보마다 「그 후보에만 맞는 공고」의 수다(차례는 후보의 차례)."""

    no_match_count: int
    single_match_counts: tuple[int, ...]
    multiple_match_count: int


@dataclass(frozen=True)
class ReadGrid:
    """Q-6 — 발견 묶음에서 읽은 경계를 격자로 삼아 두 묶음에서 따로 낸 비율.

    **이 비율은 「격자에 맞는 공고의 몫」이 아니다** — 격자에 맞지 않는 공고가 섞이면 모은
    분위수가 옆 칸 안으로 밀려 맞던 공고까지 틀린 것으로 세고, 그 손실은 두 값에 함께 들어가
    차에는 보이지 않는다. 그 몫보다 낮게 나오는 값이고 크기는 J-3 의 눈금으로 읽는다.

    읽을 값은 `confirmation_rate` 다. 두 값의 차에는 경계를 같은 자료에서 읽은 몫과 주 사이의
    바뀜이 함께 들어 있다.

    `boundaries` 는 **자른 값**이고(J-2 ⑤) 비율은 자르지 않은 경계로 잰 것이다 — 그래서
    산출물만으로 비율을 그대로 재현하지는 못한다(`cell_boundaries` 의 사유)."""

    boundaries: tuple[float, ...]
    discovery_rate: float
    confirmation_rate: float


def candidate_matches(
    positions: np.ndarray, *, tolerance: np.ndarray, bin_count: int
) -> np.ndarray:
    """후보마다 공고마다 「열다섯 순위 모두 제 칸」인가 — 행이 후보, 열이 공고다."""
    return np.asarray(
        [
            cell_hits(
                positions,
                edges=candidate_cell_edges(grid, bin_count=bin_count),
                tolerance=tolerance,
            ).all(axis=1)
            for grid in CANDIDATE_GRIDS
        ]
    )


def candidate_rates(matches: np.ndarray) -> tuple[CandidateRate, ...]:
    """후보별 비율 — 차례는 `CANDIDATE_GRIDS` 의 차례(계약의 ㉮ ~ ㉱)다."""
    return tuple(
        CandidateRate(grid.name, float(row.mean()))
        for grid, row in zip(CANDIDATE_GRIDS, matches, strict=True)
    )


def candidate_partition(matches: np.ndarray) -> CandidatePartition:
    """공고를 「어느 후보에도 · 한 후보에만 · 둘 이상에」 맞는 것으로 가른다."""
    hit_count = matches.sum(axis=0)
    single = hit_count == 1
    return CandidatePartition(
        no_match_count=int((hit_count == 0).sum()),
        single_match_counts=tuple(int((row & single).sum()) for row in matches),
        multiple_match_count=int((hit_count > 1).sum()),
    )


def read_grid(
    *,
    boundaries: np.ndarray,
    discovery: np.ndarray,
    confirmation: np.ndarray,
    discovery_tolerance: np.ndarray,
    confirmation_tolerance: np.ndarray,
) -> ReadGrid:
    """Q-6 — 발견 묶음의 경계를 격자로 삼아 두 묶음의 비율을 낸다.

    두 묶음이 하한을 넘었는지는 부르는 쪽이 본다 — 한쪽이라도 못 미치면 Q-6 자체를 내지
    않는다(J-6). 확인 쪽만 적으면 그 값이 무엇과 견주는 것인지 알 수 없기 때문이다."""
    edges = read_cell_edges(boundaries)
    return ReadGrid(
        boundaries=tuple(published(float(value)) for value in boundaries),
        discovery_rate=float(
            cell_hits(discovery, edges=edges, tolerance=discovery_tolerance)
            .all(axis=1)
            .mean()
        ),
        confirmation_rate=float(
            cell_hits(confirmation, edges=edges, tolerance=confirmation_tolerance)
            .all(axis=1)
            .mean()
        ),
    )
