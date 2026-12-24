"""`ml_engine.evaluation.backtest.fit_diagnosis_positions` — 정규화 위치의 요약과
기준 분포 대조(16G G-3 · G-8).

적합도가 보는 축을 **그대로** 쓴다(`fit.normalized_bin_proportions` ·
`fit.empirical_cdf_difference` · `fit.two_sample_ks`). 축을 여기서 다시 만들면 진단이
적합도와 다른 것을 재고도 같은 이름으로 말하게 된다.

정책 값을 하나도 읽지 않는다 — 구간 수는 인자로 받는다(16G H-1 · 쓰임 명단은 판정
경로만 잰다).
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from ml_engine.evaluation.backtest.fit import (
    empirical_cdf_difference,
    normalized_bin_proportions,
    two_sample_ks,
)


@dataclass(frozen=True)
class PositionSummary:
    """정규화 위치 한 묶음의 요약 — **집계만** 담는다(16G H-2: 건별 값을 실을 칸이 없다).

    `ks_statistic` 이하 넷은 기준 표본과 견준 값이라, 기준을 주지 않은 묶음에서는
    `None` 이다(하한에 못 미치는 묶음에서 KS 를 재지 않는 자리)."""

    count: int
    mean: float | None
    standard_deviation: float | None
    below_range_rate: float | None
    above_range_rate: float | None
    bin_proportions: tuple[float, ...]
    ks_statistic: float | None
    ks_p_value: float | None
    max_deviation_position: float | None
    max_deviation_signed: float | None


@dataclass(frozen=True)
class ReferenceComparison:
    """두 기준 분포 가운데 어느 쪽이 관측에 가까운가(16G G-8).

    ㉠ 은 현행 적합도의 기준(구간마다 하나), ㉡ 은 층화 없이 범위 전체에 균등하게 놓은
    기준이다. ㉡ 쪽 KS 가 작으면 「가격을 놓는 방식이 전제와 다르다」 쪽이다."""

    stratified_ks_statistic: float
    unstratified_ks_statistic: float


def summarize_positions(
    values: np.ndarray, reference: np.ndarray | None, *, bin_count: int
) -> PositionSummary:
    """위치 묶음 하나의 요약. `reference` 가 `None` 이면 기준 대조 없이 모양만 낸다."""
    if values.size == 0:
        return PositionSummary(0, None, None, None, None, (), None, None, None, None)
    comparison = None if reference is None else two_sample_ks(values, reference)
    deviation = None if reference is None else _max_deviation(values, reference)
    return PositionSummary(
        count=int(values.size),
        mean=float(values.mean()),
        standard_deviation=float(values.std(ddof=1)) if values.size > 1 else None,
        below_range_rate=float((values < 0.0).mean()),
        above_range_rate=float((values > 1.0).mean()),
        bin_proportions=tuple(
            float(item)
            for item in normalized_bin_proportions(values, bin_count=bin_count)
        ),
        ks_statistic=None if comparison is None else comparison[0],
        ks_p_value=None if comparison is None else comparison[1],
        max_deviation_position=None if deviation is None else deviation[0],
        max_deviation_signed=None if deviation is None else deviation[1],
    )


def compare_references(
    values: np.ndarray, *, stratified: np.ndarray, unstratified: np.ndarray
) -> ReferenceComparison:
    return ReferenceComparison(
        stratified_ks_statistic=two_sample_ks(values, stratified)[0],
        unstratified_ks_statistic=two_sample_ks(values, unstratified)[0],
    )


def uniform_ks_statistic(values: np.ndarray) -> float:
    """`[0, 1]` 균등 분포와의 단일표본 KS 통계량.

    기준이 표본이 아니라 **닫힌 식**이라(순위는 설계상 균등이다) 몬테카를로 기준을 두지
    않는다 — 새 의존성도, seed 도 필요 없다."""
    ordered = np.sort(values)
    count = float(ordered.size)
    upper = np.arange(1, ordered.size + 1, dtype=np.float64) / count
    return float(max((upper - ordered).max(), (ordered - (upper - 1.0 / count)).max()))


def _max_deviation(values: np.ndarray, reference: np.ndarray) -> tuple[float, float]:
    """최대 편차가 선 **위치**와 그 **부호** — 부호가 양수면 관측의 누적이 기준보다
    앞선다(위치가 아래쪽에 몰렸다)."""
    grid, difference = empirical_cdf_difference(values, reference)
    index = int(np.abs(difference).argmax())
    return float(grid[index]), float(difference[index])
