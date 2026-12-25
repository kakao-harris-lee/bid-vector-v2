"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_metrics` — 순위별 위치 ·
모은 가격의 밀도 · 이웃 순위의 겹침(16H Q-2 · Q-3 · Q-4).

셋 다 **정렬된 위치 행렬 하나**만 받는다 — 공고가 열다섯 개의 위치로 줄어든 뒤의 집계라
공고 식별자도 금액도 들어오지 않는다. 분위수는 16G 와 같은 방식이다(이웃한 두 값 사이의
선형 보간 — `np.quantile` 의 기본값, J-1).
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    DENSITY_BIN_COUNT,
    RANK_QUANTILE_POINTS,
    TIE_WEIGHT,
    published,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import bin_index


@dataclass(frozen=True)
class RankPosition:
    """Q-2 — 순위 하나의 요약. 최솟값과 최댓값은 내지 않는다(한 공고의 값이다)."""

    rank: int
    mean: float
    standard_deviation: float | None
    quantiles: tuple[float, ...]


@dataclass(frozen=True)
class DensitySummary:
    """Q-3 — 모은 가격의 밀도와 경계.

    `bin_proportions` 의 칸은 아래 끝을 품고 위 끝을 품지 않으며, 위치가 1 인 가격은 마지막
    칸에 든다. 범위 밖의 가격은 첫 칸과 마지막 칸에 세고 그 수를 따로 낸다 — 16G 는 그 수를
    0 으로 셌다.

    `cell_boundaries` 는 모은 가격의 `j / bin_count` 분위수 열넷이다. 가격이 어떤 공통
    격자에 칸마다 하나씩 놓였다면 `j` 번째 칸까지에 전체의 `j / bin_count` 가 들어 있으므로,
    이 값들은 칸과 칸 **사이**에 놓인다(경계의 추정값이고 칸 안의 분포를 가정하지 않는다)."""

    price_count: int
    outside_range_price_count: int
    bin_proportions: tuple[float, ...]
    cell_boundaries: tuple[float, ...]


def rank_positions(positions: np.ndarray) -> tuple[RankPosition, ...]:
    """Q-2 — 순위 1 부터 마지막까지, 군에 걸친 위치의 평균 · 표준편차 · 분위수 일곱."""
    reports: list[RankPosition] = []
    for rank in range(positions.shape[1]):
        column = positions[:, rank]
        reports.append(
            RankPosition(
                rank=rank + 1,
                mean=published(float(column.mean())),
                standard_deviation=(
                    published(float(column.std(ddof=1))) if column.size > 1 else None
                ),
                quantiles=tuple(
                    published(float(value))
                    for value in np.quantile(column, RANK_QUANTILE_POINTS)
                ),
            )
        )
    return tuple(reports)


def price_density(positions: np.ndarray, *, boundaries: np.ndarray) -> DensitySummary:
    """Q-3 — 군의 가격 전부(공고마다 구간 수만큼)를 범위의 등분 칸에 센다.

    칸 색인은 16G 의 `bin_index` 를 **부른다**(J-1 · L-18) — 절단과 양 끝 `clip` 이 그 함수에
    있고, 색인을 다시 적는 쪽은 같은 이름으로 다른 것을 세게 된다. 칸 수만 다르다(Q-3 은
    240 등분, G-4 는 구간 수).

    경계는 `cell_boundaries` 가 잰 값을 받는다 — Q-6 이 격자로 쓰는 것과 **같은 값**이어야
    하므로 두 번 재지 않는다."""
    pooled = positions.reshape(-1)
    index = bin_index(pooled, bin_count=DENSITY_BIN_COUNT)
    counts = np.bincount(index, minlength=DENSITY_BIN_COUNT).astype(np.float64)
    return DensitySummary(
        price_count=int(pooled.size),
        outside_range_price_count=int(((pooled < 0.0) | (pooled > 1.0)).sum()),
        bin_proportions=tuple(float(value) for value in counts / float(pooled.size)),
        cell_boundaries=tuple(published(float(value)) for value in boundaries),
    )


def cell_boundaries(positions: np.ndarray, *, bin_count: int) -> np.ndarray:
    """Q-6 이 격자로 삼는 경계 열넷 — **자르지 않은** 값이다.

    산출물에 싣는 것은 넷째 자리로 자른 값이지만(J-2 ⑤) 격자는 잰 값 그대로 쓴다. 자른 값을
    격자로 쓰면 1 원 허용 폭보다 큰 자리(5e-5)가 움직여 Q-6 의 비율이 **자르는 규칙에**
    달리게 된다 — 그 대가로 산출물만으로는 비율을 그대로 재현하지 못하고, 그 사실은 보고가
    적는다."""
    points = np.arange(1, bin_count, dtype=np.float64) / float(bin_count)
    return np.asarray(np.quantile(positions.reshape(-1), points))


def neighbour_overlap(positions: np.ndarray) -> tuple[float, ...]:
    """Q-4 — 순위 `k` 와 `k + 1` 사이의 겹침(`k` 는 1 부터 마지막 앞까지).

    서로 다른 두 공고의 순서쌍 `(A, B)` **전부**(`n(n-1)` 쌍)에서 `A` 의 `k` 번째 가격의
    위치가 `B` 의 `k+1` 번째 가격의 위치보다 작은 쌍의 비율이고, 두 위치가 같으면 반으로
    센다. 공통 격자에 칸마다 하나면 전부 1 이고, 층화 없이 범위 전체에 놓이면 1 보다 뚜렷이
    작다 — 다만 서로 **가까운** 두 격자가 섞인 모집단에서는 거의 내려가지 않는다.

    쌍을 늘어놓지 않는다(공고가 수천이면 수천만 쌍이다). 정렬 + 이분 탐색으로 같은 수를
    **정확히** 센다 — 표본 추출이 아니다(L-6). 자기 자신과의 쌍은 뺀다: 한 공고 안에서
    `k` 번째는 `k+1` 번째보다 크지 않으므로, 빼지 않으면 열넷이 모두 위로 치우친다."""
    count = int(positions.shape[0])
    if count < 2:
        return ()
    pairs = float(count * (count - 1))
    values: list[float] = []
    for rank in range(positions.shape[1] - 1):
        lower = positions[:, rank]
        upper = positions[:, rank + 1]
        ordered = np.sort(lower)
        left = np.searchsorted(ordered, upper, side="left")
        right = np.searchsorted(ordered, upper, side="right")
        less = int(left.sum()) - int((lower < upper).sum())
        equal = int(right.sum()) - int(left.sum()) - int((lower == upper).sum())
        values.append((less + TIE_WEIGHT * equal) / pairs)
    return tuple(values)
