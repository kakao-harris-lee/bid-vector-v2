"""`ml_engine.evaluation.backtest.fit_diagnosis_prices` — 예비가격의 배치와 추첨
(16G G-4 · G-5 · G-7).

복수예비가격의 전제는 「예가 범위를 `reserve_price_count` 구간으로 나눠 구간마다 하나씩
놓고, 그 가운데 `draw_count` 개의 산술평균이 예정가격」이다. 여기서 재는 것은 셋이다 —
가격이 그렇게 놓였는가(G-4) · 예정가격이 실제로 그 평균인가(G-5) · 예정가격이 조합
전부의 평균 가운데 어디에 놓이는가(G-7).

출력은 집계뿐이다(16G H-2). 건별 금액을 담은 행렬은 이 모듈 **안에서만** 산다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from itertools import combinations
from typing import Final

import numpy as np

from ml_engine.evaluation.backtest.exclusions import AdmittedNotice
from ml_engine.evaluation.backtest.fit_diagnosis_positions import uniform_ks_statistic

_QUARTILES: Final[tuple[float, float, float]] = (0.25, 0.5, 0.75)
_RANK_CHUNK_ROWS: Final[int] = 512
"""순위를 한 번에 재는 행 수 — 조합이 공고마다 수천 개라 전부 한 행렬에 올리면 수 GB 가
된다. 값 자체는 임계가 아니라 메모리 상한이다(결과는 쪼개는 수와 무관하다)."""

_DECILE_EDGE_COUNT: Final[int] = 11
"""십분위의 **경계** 수(구간 수 + 1) — `np.linspace` 에 주는 점의 수다."""

_MATCH_TOLERANCE: Final[float] = 1.0
"""추첨 평균과 예정가격이 「맞다」고 보는 차의 상한(원).

원문의 예정가격은 원 단위 정수라 평균의 소수부가 잘린다 — 그 절사까지 불일치로 세면
제도대로인 공고가 전부 불일치가 된다."""


@dataclass(frozen=True)
class PlacementSummary:
    """G-4 — 가격이 구간마다 하나씩 놓였는가, 선언한 범위 안인가."""

    notice_count: int
    absent_count: int
    price_count_mismatch_count: int
    outside_range_rate: float | None
    one_per_bin_rate: float | None
    min_position_quartiles: tuple[float, ...]
    max_position_quartiles: tuple[float, ...]


@dataclass(frozen=True)
class DrawSummary:
    """G-5 — 예정가격이 추첨된 가격들의 평균인가."""

    notice_count: int
    draw_count_mismatch_count: int
    unresolved_count: int
    matched_rate: float | None
    difference_quartiles: tuple[float, ...]


@dataclass(frozen=True)
class UniformitySummary:
    """G-7 — 예정가격이 조합 전부의 평균 가운데 놓인 순위의 분포.

    추첨이 설계대로면 순위는 `[0, 1]` 균등이다. 추첨 평균과 맞지 않는 공고
    (G-5 불일치)는 순위가 뜻을 잃으므로 빼고 세며, 뺀 수를 따로 낸다."""

    notice_count: int
    unmatched_count: int
    ks_statistic: float | None
    decile_proportions: tuple[float, ...]


@dataclass(frozen=True)
class PriceDiagnosis:
    placement: PlacementSummary
    draws: DrawSummary
    uniformity: UniformitySummary


@dataclass(frozen=True)
class _Arrays:
    """가격·추첨을 온전히 실은 공고만 모은 행렬과, 빠진 공고의 계수."""

    positions: np.ndarray
    prices: np.ndarray
    planned: np.ndarray
    drawn: np.ndarray
    absent_count: int
    price_count_mismatch_count: int
    draw_count_mismatch_count: int
    unresolved_count: int


def diagnose_prices(
    notices: Sequence[AdmittedNotice], *, reserve_price_count: int, draw_count: int
) -> PriceDiagnosis:
    arrays = _arrays(
        notices, reserve_price_count=reserve_price_count, draw_count=draw_count
    )
    difference = _draw_difference(arrays)
    matched = difference <= _MATCH_TOLERANCE
    return PriceDiagnosis(
        placement=_placement(arrays, bin_count=reserve_price_count),
        draws=_draws(arrays, difference=difference, matched=matched),
        uniformity=_uniformity(
            arrays,
            matched=matched,
            reserve_price_count=reserve_price_count,
            draw_count=draw_count,
        ),
    )


def _arrays(
    notices: Sequence[AdmittedNotice], *, reserve_price_count: int, draw_count: int
) -> _Arrays:
    prices: list[list[float]] = []
    planned: list[float] = []
    drawn: list[list[int]] = []
    bases: list[float] = []
    begins: list[float] = []
    ends: list[float] = []
    absent = price_mismatch = draw_mismatch = unresolved = 0
    for item in notices:
        values = item.row.outcome.reserve_prices
        numbers = item.row.outcome.drawn_serial_numbers
        if values is None or numbers is None:
            absent += 1
            continue
        if len(values) != reserve_price_count:
            price_mismatch += 1
            continue
        if len(numbers) != draw_count:
            draw_mismatch += 1
            continue
        if any(number < 1 or number > reserve_price_count for number in numbers):
            unresolved += 1
            continue
        prices.append([float(value) for value in values])
        planned.append(item.planned_price)
        # 스냅숏의 추첨 번호는 **1-기반 순번**이다(6G 스냅숏 스키마 §「개찰결과」) —
        # 가격 배열의 색인으로 쓰려면 하나를 뺀다.
        drawn.append([number - 1 for number in numbers])
        bases.append(item.opening_base_amount)
        begins.append(item.reserve_range_begin_rate)
        ends.append(item.reserve_range_end_rate)
    frame = np.asarray(prices, dtype=np.float64)
    return _Arrays(
        positions=_positions(frame, bases=bases, begins=begins, ends=ends),
        prices=frame,
        planned=np.asarray(planned, dtype=np.float64),
        drawn=np.asarray(drawn, dtype=np.int64),
        absent_count=absent,
        price_count_mismatch_count=price_mismatch,
        draw_count_mismatch_count=draw_mismatch,
        unresolved_count=unresolved,
    )


def _positions(
    prices: np.ndarray,
    *,
    bases: Sequence[float],
    begins: Sequence[float],
    ends: Sequence[float],
) -> np.ndarray:
    """가격을 예가 범위 안 위치 `[0, 1]` 로 — 사정률과 같은 변환이다(분자만 가격이다)."""
    if prices.size == 0:
        return prices
    base = np.asarray(bases, dtype=np.float64)[:, None]
    begin = np.asarray(begins, dtype=np.float64)[:, None]
    end = np.asarray(ends, dtype=np.float64)[:, None]
    return np.asarray((prices / base - (1.0 + begin)) / (end - begin))


def _placement(arrays: _Arrays, *, bin_count: int) -> PlacementSummary:
    positions = arrays.positions
    if positions.size == 0:
        return PlacementSummary(
            0,
            arrays.absent_count,
            arrays.price_count_mismatch_count,
            None,
            None,
            (),
            (),
        )
    inside = (positions >= 0.0) & (positions <= 1.0)
    row_inside = inside.all(axis=1)
    index = np.clip((positions * bin_count).astype(np.int64), 0, bin_count - 1)
    per_bin = (index[:, :, None] == np.arange(bin_count)).sum(axis=1)
    return PlacementSummary(
        notice_count=int(positions.shape[0]),
        absent_count=arrays.absent_count,
        price_count_mismatch_count=arrays.price_count_mismatch_count,
        outside_range_rate=float((~row_inside).mean()),
        one_per_bin_rate=float((row_inside & (per_bin == 1).all(axis=1)).mean()),
        min_position_quartiles=_quartiles(positions.min(axis=1)),
        max_position_quartiles=_quartiles(positions.max(axis=1)),
    )


def _draws(
    arrays: _Arrays, *, difference: np.ndarray, matched: np.ndarray
) -> DrawSummary:
    if difference.size == 0:
        return DrawSummary(
            0,
            arrays.draw_count_mismatch_count,
            arrays.unresolved_count,
            None,
            (),
        )
    return DrawSummary(
        notice_count=int(difference.size),
        draw_count_mismatch_count=arrays.draw_count_mismatch_count,
        unresolved_count=arrays.unresolved_count,
        matched_rate=float(matched.mean()),
        difference_quartiles=_quartiles(difference[~matched]),
    )


def _uniformity(
    arrays: _Arrays, *, matched: np.ndarray, reserve_price_count: int, draw_count: int
) -> UniformitySummary:
    if arrays.prices.size == 0 or not bool(matched.any()):
        return UniformitySummary(0, int((~matched).sum()), None, ())
    index = np.asarray(
        list(combinations(range(reserve_price_count), draw_count)), dtype=np.int64
    )
    ranks = _ranks(arrays.prices[matched], arrays.planned[matched], index)
    position = (ranks + 0.5) / float(index.shape[0])
    edges = np.linspace(0.0, 1.0, _DECILE_EDGE_COUNT)
    histogram, _ = np.histogram(position, bins=edges)
    return UniformitySummary(
        notice_count=int(position.size),
        unmatched_count=int((~matched).sum()),
        ks_statistic=uniform_ks_statistic(position),
        decile_proportions=tuple(
            float(item) for item in histogram / float(position.size)
        ),
    )


def _ranks(prices: np.ndarray, planned: np.ndarray, index: np.ndarray) -> np.ndarray:
    """예정가격보다 **작은** 조합 평균의 수 — 조합 전부에서 예정가격이 놓인 자리."""
    ranks = np.empty(prices.shape[0], dtype=np.int64)
    for start in range(0, prices.shape[0], _RANK_CHUNK_ROWS):
        stop = start + _RANK_CHUNK_ROWS
        means = prices[start:stop][:, index].mean(axis=2)
        ranks[start:stop] = (means < planned[start:stop, None]).sum(axis=1)
    return ranks


def _draw_difference(arrays: _Arrays) -> np.ndarray:
    """추첨된 가격들의 평균과 예정가격의 차(절대값)."""
    if arrays.prices.size == 0:
        return np.asarray([], dtype=np.float64)
    drawn_prices = np.take_along_axis(arrays.prices, arrays.drawn, axis=1)
    return np.asarray(
        np.abs(drawn_prices.mean(axis=1) - arrays.planned), dtype=np.float64
    )


def _quartiles(values: np.ndarray) -> tuple[float, ...]:
    if values.size == 0:
        return ()
    return tuple(float(item) for item in np.quantile(values, _QUARTILES))
