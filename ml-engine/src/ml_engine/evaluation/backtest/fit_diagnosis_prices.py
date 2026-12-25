"""`ml_engine.evaluation.backtest.fit_diagnosis_prices` — 예비가격의 배치와 추첨
(16G G-4 · G-5 · G-7).

복수예비가격의 전제는 「예가 범위를 `reserve_price_count` 구간으로 나눠 구간마다 하나씩
놓고, 그 가운데 `draw_count` 개의 산술평균이 예정가격」이다. 여기서 재는 것은 셋이다 —
가격이 그렇게 놓였는가(G-4) · 예정가격이 실제로 그 평균인가(G-5) · 예정가격이 조합
전부의 평균 가운데 어디에 놓이는가(G-7).

**두 축의 모집단을 가른다**(계약 갱신 ②): 가격 배치는 가격이 온전한 행 전부로 재고,
추첨 번호의 결함은 추첨 축(G-5 · G-7)의 분모만 줄인다. 앞 판은 번호가 어긋난 행을 가격
행렬에서 통째로 빼서 「구간마다 하나인 비율」의 분모가 가격과 무관한 사유로 줄었다.

값 칸은 **모집단이 하한 이상일 때만** 낸다(계약 「재는 것」 머리 문단) — 한둘짜리 모집단의
비율·분위수는 건별 값이다(H-2). 하한 아래에서는 계수만 남는다.

출력은 집계뿐이다(16G H-2) — 산출물 레코드에는 건별 값을 담을 칸이 없다. 건별 금액을 담은
행렬은 **진단 안에서만** 산다: 16H 가 같은 판독 규칙으로 배치를 재므로 `read_price_rows` ·
`price_positions` · `range_judgement` · `bin_index` 가 공개다(16H L-2 의 거동 0 추출). 그
행렬을 받는 쪽도 집계만 싣는다는 것은 그쪽의 출력 타입 전수 test 가 진다.
"""

from __future__ import annotations

from collections import Counter
from collections.abc import Sequence
from dataclasses import dataclass, field
from enum import StrEnum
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

MATCH_TOLERANCE_WON: Final[float] = 1.0
"""원 단위로 「같다」고 보는 차의 상한(원). **두 축이 이 하나를 쓴다.**

① G-5 — 추첨된 가격들의 평균과 예정가격의 차가 이 값 이하면 맞음이다. 원문의 예정가격은
원 단위 정수라 평균의 소수부가 잘린다; 그 절사까지 불일치로 세면 제도대로인 공고가 전부
불일치가 된다. ② G-4 — 선언 범위의 끝에서 이 값 안에 놓인 가격은 「범위 밖」으로 세지
않고 끝 구간에 넣는다(금액이 원 단위라 그 안의 차는 표현의 오차다).

산출물이 이 값을 싣는다(`Diagnosis.match_tolerance_won`) — 이 문턱이 G-7 의 모집단까지
정하므로, 읽는 쪽이 문서만 보고 「맞음의 뜻」을 알 수 있어야 한다."""


class _DrawDefect(StrEnum):
    """추첨 번호를 쓸 수 없게 하는 사유 — 사유마다 따로 센다(계약 G-5)."""

    COUNT = "COUNT"
    UNRESOLVED = "UNRESOLVED"
    REPEATED = "REPEATED"


@dataclass(frozen=True)
class PlacementSummary:
    """G-4 — 가격이 구간마다 하나씩 놓였는가, 선언한 범위 안인가.

    모집단은 **가격이 온전한 행 전부**다. 이 레코드 하나로 분모가 닫힌다 —
    `notice_count` 에 `absent_count` 와 `price_count_mismatch_count` 를 더하면 군의
    건수다. 그 둘은 **구조상 0 이다**:
    승인 규칙 ⑤(`RESERVE_DRAW_INCOMPLETE`)가 예비가격이 없거나 수가 정책 값과 다른 행을
    먼저 뺀다 — 관측이 아니라 그 귀결로 읽어야 한다.

    `edge_touching_count` 는 선언 범위의 끝에서 1 원 안에 놓인 가격이 있는 공고 수다.
    정규화한 위치로 「범위 밖」을 가르면 그런 가격이 부동소수 오차로 밖이 되고 「구간마다
    하나」까지 함께 거짓이 된다 — 「범위 칸이 실제와 다르다」로 잘못 읽히는 길이라 원 단위로
    가르고 그 수를 따로 낸다."""

    notice_count: int
    absent_count: int
    price_count_mismatch_count: int
    edge_touching_count: int
    outside_range_rate: float | None
    one_per_bin_rate: float | None
    min_position_quartiles: tuple[float, ...] | None
    max_position_quartiles: tuple[float, ...] | None


@dataclass(frozen=True)
class DrawSummary:
    """G-5 — 예정가격이 추첨된 가격들의 평균인가.

    모집단은 가격이 온전하고 추첨 번호도 쓸 수 있는 행이다. 쓸 수 없는 행은 사유마다
    센다 — 수가 `draw_count` 와 다름(번호가 아예 없는 행도 여기다: 0 개는 `draw_count` 가
    아니다) · 번호가 `[1, reserve_price_count]` 밖 · 같은 번호가 두 번. 마지막 것은 같은
    가격을 두 번 집어 차가 벌어지므로, 세지 않으면 자료의 결함이 「정규화의 전제가 다르다」
    로 둔갑한다.

    `draw_count_mismatch_count` 는 **구조상 0 이다** — 승인 규칙 ⑤ 가 번호 수가 정책 값과
    다른 행(번호가 아예 없는 행도 여기다)을 먼저 뺀다. 관측이 아니라 그 귀결로 읽어야 한다.

    `difference_quartiles` 는 **맞지 않은 공고**의 차(원)이고, 그 수가 하한에 못 미치면
    내지 않는다 — 한 건이면 그 분위수가 그 공고의 금액 차다(H-2)."""

    notice_count: int
    draw_count_mismatch_count: int
    unresolved_count: int
    repeated_serial_count: int
    matched_rate: float | None
    difference_quartiles: tuple[float, ...] | None


@dataclass(frozen=True)
class UniformitySummary:
    """G-7 — 예정가격이 조합 전부의 평균 가운데 놓인 순위의 분포.

    추첨이 설계대로면 순위는 `[0, 1]` 균등이다. 추첨 평균과 맞지 않는 공고
    (G-5 불일치)는 순위가 뜻을 잃으므로 빼고 세며, 뺀 수를 따로 낸다."""

    notice_count: int
    unmatched_count: int
    ks_statistic: float | None
    decile_proportions: tuple[float, ...] | None


@dataclass(frozen=True)
class PriceDiagnosis:
    placement: PlacementSummary
    draws: DrawSummary
    uniformity: UniformitySummary


@dataclass(frozen=True)
class PriceRows:
    """가격이 온전한 행의 **원 단위 행렬**과 선언 범위의 끝 금액.

    예비가격이 없거나 수가 정책 값과 다른 행은 빠지고 그 수만 남는다(승인 규칙 ⑤ 가 먼저
    빼므로 둘은 구조상 0 이다). `kept` 는 **입력 차례의 색인**이라 부르는 쪽이 공고로 돌아갈
    수 있다 — 가격을 묶는 축(공고일 · 업무구분 · 수요기관)이 필요한 자리의 길이다.

    판독 규칙이 **이 한 자리**에 있어야 가격을 읽는 두 번째 벌이 생기지 않는다(16H J-1)."""

    kept: tuple[int, ...]
    prices: np.ndarray
    low: np.ndarray
    high: np.ndarray
    absent_count: int
    price_count_mismatch_count: int


@dataclass
class _Rows:
    """적재 중인 **추첨 축**의 행 묶음 — 가격이 온전한 행만 들어온다(`drawn` 은 쓸 수 있는
    행만). 가격 쪽은 `PriceRows` 가 든다."""

    planned: list[float] = field(default_factory=list)
    drawn: list[list[int]] = field(default_factory=list)
    usable: list[bool] = field(default_factory=list)
    defects: Counter[_DrawDefect] = field(default_factory=Counter)


@dataclass(frozen=True)
class _Arrays:
    """가격 축과 추첨 축의 행렬. `draw_*` 는 추첨 번호를 쓸 수 있는 행만 담는다."""

    positions: np.ndarray
    prices: np.ndarray
    low: np.ndarray
    high: np.ndarray
    draw_prices: np.ndarray
    draw_planned: np.ndarray
    drawn: np.ndarray
    absent_count: int
    price_count_mismatch_count: int
    draw_count_mismatch_count: int
    unresolved_count: int
    repeated_serial_count: int


def diagnose_prices(
    notices: Sequence[AdmittedNotice],
    *,
    reserve_price_count: int,
    draw_count: int,
    min_sample_count: int,
) -> PriceDiagnosis:
    arrays = _arrays(
        notices, reserve_price_count=reserve_price_count, draw_count=draw_count
    )
    difference = _draw_difference(arrays)
    matched = difference <= MATCH_TOLERANCE_WON
    return PriceDiagnosis(
        placement=_placement(
            arrays, bin_count=reserve_price_count, min_sample_count=min_sample_count
        ),
        draws=_draws(
            arrays,
            difference=difference,
            matched=matched,
            min_sample_count=min_sample_count,
        ),
        uniformity=_uniformity(
            arrays,
            matched=matched,
            reserve_price_count=reserve_price_count,
            draw_count=draw_count,
            min_sample_count=min_sample_count,
        ),
    )


def read_price_rows(
    notices: Sequence[AdmittedNotice], *, reserve_price_count: int
) -> PriceRows:
    """예비가격 행렬과 선언 범위의 끝 금액을 읽는다 — **원 단위**다.

    끝 금액은 투찰 시점 기초금액에 시작률·종료률을 건 값이다(비율로 두 번 나누지 않는
    `price_positions` 의 전제)."""
    kept: list[int] = []
    prices: list[list[float]] = []
    bases: list[float] = []
    begins: list[float] = []
    ends: list[float] = []
    absent = 0
    mismatch = 0
    for position, item in enumerate(notices):
        values = item.row.outcome.reserve_prices
        if values is None:
            absent += 1
            continue
        if len(values) != reserve_price_count:
            mismatch += 1
            continue
        kept.append(position)
        prices.append([float(value) for value in values])
        bases.append(item.opening_base_amount)
        begins.append(item.reserve_range_begin_rate)
        ends.append(item.reserve_range_end_rate)
    base = np.asarray(bases, dtype=np.float64)[:, None]
    return PriceRows(
        kept=tuple(kept),
        prices=np.asarray(prices, dtype=np.float64),
        low=base * (1.0 + np.asarray(begins, dtype=np.float64)[:, None]),
        high=base * (1.0 + np.asarray(ends, dtype=np.float64)[:, None]),
        absent_count=absent,
        price_count_mismatch_count=mismatch,
    )


def _collect(
    notices: Sequence[AdmittedNotice],
    read: PriceRows,
    *,
    reserve_price_count: int,
    draw_count: int,
) -> _Rows:
    rows = _Rows()
    for position in read.kept:
        item = notices[position]
        defect = _draw_defect(
            item.row.outcome.drawn_serial_numbers,
            reserve_price_count=reserve_price_count,
            draw_count=draw_count,
        )
        rows.planned.append(item.planned_price)
        rows.usable.append(defect is None)
        if defect is not None:
            rows.defects[defect] += 1
            continue
        # 스냅숏의 추첨 번호는 **1-기반 순번**이다(6G 스냅숏 스키마 §「개찰결과」) —
        # 가격 배열의 색인으로 쓰려면 하나를 뺀다.
        rows.drawn.append(
            [number - 1 for number in item.row.outcome.drawn_serial_numbers or ()]
        )
    return rows


def _draw_defect(
    numbers: Sequence[int] | None, *, reserve_price_count: int, draw_count: int
) -> _DrawDefect | None:
    if numbers is None or len(numbers) != draw_count:
        return _DrawDefect.COUNT
    if any(number < 1 or number > reserve_price_count for number in numbers):
        return _DrawDefect.UNRESOLVED
    if len(set(numbers)) != len(numbers):
        return _DrawDefect.REPEATED
    return None


def _arrays(
    notices: Sequence[AdmittedNotice], *, reserve_price_count: int, draw_count: int
) -> _Arrays:
    read = read_price_rows(notices, reserve_price_count=reserve_price_count)
    rows = _collect(
        notices,
        read,
        reserve_price_count=reserve_price_count,
        draw_count=draw_count,
    )
    frame = read.prices
    usable = np.asarray(rows.usable, dtype=bool)
    planned = np.asarray(rows.planned, dtype=np.float64)
    return _Arrays(
        positions=price_positions(frame, low=read.low, high=read.high),
        prices=frame,
        low=read.low,
        high=read.high,
        draw_prices=frame[usable] if frame.size else frame,
        draw_planned=planned[usable] if planned.size else planned,
        drawn=np.asarray(rows.drawn, dtype=np.int64),
        absent_count=read.absent_count,
        price_count_mismatch_count=read.price_count_mismatch_count,
        draw_count_mismatch_count=rows.defects[_DrawDefect.COUNT],
        unresolved_count=rows.defects[_DrawDefect.UNRESOLVED],
        repeated_serial_count=rows.defects[_DrawDefect.REPEATED],
    )


def price_positions(
    prices: np.ndarray, *, low: np.ndarray, high: np.ndarray
) -> np.ndarray:
    """가격을 예가 범위 안 위치 `[0, 1]` 로 — 사정률과 같은 변환이다(분자만 가격이다).

    끝 금액으로 나눠 적는다(`(가격 - 하한) / (상한 - 하한)`) — 끝에 **정확히** 놓인 가격이
    1.0 로 떨어진다(비율로 두 번 나누면 마지막 자리가 어긋나 범위 밖이 됐다)."""
    if prices.size == 0:
        return prices
    return np.asarray((prices - low) / (high - low))


def range_judgement(
    prices: np.ndarray, *, low: np.ndarray, high: np.ndarray
) -> tuple[np.ndarray, np.ndarray]:
    """공고마다 「범위 안인가」와 「끝에 닿았는가」 — **원 단위**로 가른다."""
    if prices.size == 0:
        empty = np.zeros(0, dtype=bool)
        return empty, empty
    below = prices < low - MATCH_TOLERANCE_WON
    above = prices > high + MATCH_TOLERANCE_WON
    touching = (np.abs(prices - low) <= MATCH_TOLERANCE_WON) | (
        np.abs(prices - high) <= MATCH_TOLERANCE_WON
    )
    return ~(below | above).any(axis=1), touching.any(axis=1)


def bin_index(positions: np.ndarray, *, bin_count: int) -> np.ndarray:
    """위치를 균등 폭 구간의 **색인**으로 — G-4 가 쓰는 그 변환이다.

    절단(아래 끝을 품고 위 끝을 품지 않는다)과 양 끝 `clip`(위치 1 은 마지막 구간) 둘이
    여기 있고, 「구간마다 하나」도 이 색인에서 나온다 — 색인을 다시 만드는 쪽은 같은 이름으로
    다른 것을 세게 된다."""
    return np.clip((positions * bin_count).astype(np.int64), 0, bin_count - 1)


def one_price_per_bin(positions: np.ndarray, *, bin_count: int) -> np.ndarray:
    """공고마다 「구간마다 정확히 하나」인가 — G-4 가 쓰는 그 술어다.

    색인은 `bin_index` 에서 나오고 **정렬을 전제하지 않는다**(칸마다 가격 수를 세는 꼴이다).
    가격이 공고마다 오름차순이면 「`k` 번째 가격이 `k` 번 칸」과 서로를 함의하지만, 그 전제가
    어긋나는 날 두 식은 다른 모집단을 센다 — Q-9 의 모집단이 「Q-1 의 정의로 구간마다 하나가
    아닌 공고」이므로 두 자리가 **같은 함수**를 부른다(16H J-1 · L-18)."""
    index = bin_index(positions, bin_count=bin_count)
    per_bin = (index[:, :, None] == np.arange(bin_count)).sum(axis=1)
    return np.asarray((per_bin == 1).all(axis=1))


def _placement(
    arrays: _Arrays, *, bin_count: int, min_sample_count: int
) -> PlacementSummary:
    inside, touching = range_judgement(arrays.prices, low=arrays.low, high=arrays.high)
    count = int(arrays.positions.shape[0]) if arrays.positions.size else 0
    absent_count = arrays.absent_count
    price_count_mismatch_count = arrays.price_count_mismatch_count
    edge_touching_count = int(touching.sum())
    if count < min_sample_count or count == 0:
        return PlacementSummary(
            notice_count=count,
            absent_count=absent_count,
            price_count_mismatch_count=price_count_mismatch_count,
            edge_touching_count=edge_touching_count,
            outside_range_rate=None,
            one_per_bin_rate=None,
            min_position_quartiles=None,
            max_position_quartiles=None,
        )
    return PlacementSummary(
        notice_count=count,
        absent_count=absent_count,
        price_count_mismatch_count=price_count_mismatch_count,
        edge_touching_count=edge_touching_count,
        outside_range_rate=float((~inside).mean()),
        one_per_bin_rate=float(
            (inside & one_price_per_bin(arrays.positions, bin_count=bin_count)).mean()
        ),
        min_position_quartiles=_quartiles(arrays.positions.min(axis=1)),
        max_position_quartiles=_quartiles(arrays.positions.max(axis=1)),
    )


def _draws(
    arrays: _Arrays,
    *,
    difference: np.ndarray,
    matched: np.ndarray,
    min_sample_count: int,
) -> DrawSummary:
    count = int(difference.size)
    unmatched = int((~matched).sum())
    return DrawSummary(
        notice_count=count,
        draw_count_mismatch_count=arrays.draw_count_mismatch_count,
        unresolved_count=arrays.unresolved_count,
        repeated_serial_count=arrays.repeated_serial_count,
        matched_rate=_rate(matched, count=count, min_sample_count=min_sample_count),
        difference_quartiles=(
            _quartiles(difference[~matched]) if unmatched >= min_sample_count else None
        ),
    )


def _uniformity(
    arrays: _Arrays,
    *,
    matched: np.ndarray,
    reserve_price_count: int,
    draw_count: int,
    min_sample_count: int,
) -> UniformitySummary:
    count = int(matched.sum())
    unmatched = int((~matched).sum())
    if count == 0 or count < min_sample_count:
        return UniformitySummary(count, unmatched, None, None)
    index = np.asarray(
        list(combinations(range(reserve_price_count), draw_count)), dtype=np.int64
    )
    ranks = _ranks(arrays.draw_prices[matched], arrays.draw_planned[matched], index)
    position = (ranks + 0.5) / float(index.shape[0])
    edges = np.linspace(0.0, 1.0, _DECILE_EDGE_COUNT)
    histogram, _ = np.histogram(position, bins=edges)
    return UniformitySummary(
        notice_count=int(position.size),
        unmatched_count=unmatched,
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
    if arrays.drawn.size == 0:
        return np.asarray([], dtype=np.float64)
    drawn_prices = np.take_along_axis(arrays.draw_prices, arrays.drawn, axis=1)
    return np.asarray(
        np.abs(drawn_prices.mean(axis=1) - arrays.draw_planned), dtype=np.float64
    )


def _rate(flags: np.ndarray, *, count: int, min_sample_count: int) -> float | None:
    """비율은 **분모 모집단이 하한 이상일 때만** 낸다(계약 「재는 것」 머리 문단)."""
    if count == 0 or count < min_sample_count:
        return None
    return float(flags.mean())


def _quartiles(values: np.ndarray) -> tuple[float, ...]:
    if values.size == 0:
        return ()
    return tuple(float(item) for item in np.quantile(values, _QUARTILES))
