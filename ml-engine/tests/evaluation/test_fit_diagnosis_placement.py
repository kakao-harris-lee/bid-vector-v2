"""M16/16H — 예비가격 배치 측정의 test.

**기대값은 계약과 합성 모집단에서 온다.** 16G 산출물이나 판정 JSON 의 값을 옮겨 적지 않고,
운영 스냅숏을 읽지 않는다 — 이 파일의 모든 행렬은 seed 고정 난수로 여기서 만든다.

J-4 의 양성 대조는 **심은 것을 되찾는가**를 묻는다. 그래서 같은 함수로 심고 같은 함수로
되찾으면 헛돈다 — 격자를 심을 때는 `candidate_cell_edges` 를 쓰되, 되찾는 쪽은 관측 `u` 의
**분위수**(`cell_boundaries`)이므로 두 길이 다르다. 격자가 어긋난 판(층화 없음 · 섞인 것)을
같은 단언에 붙여 음성 대조로 둔다.
"""

from __future__ import annotations

import dataclasses
import json
import tomllib
from collections.abc import Sequence
from datetime import date, timedelta
from enum import StrEnum
from math import ceil
from pathlib import Path
from typing import Any, Final, get_args, get_origin, get_type_hints

import numpy as np
import pytest

from ml_engine.evaluation.backtest.exclusions import admit_rows
from ml_engine.evaluation.backtest.fit import (
    institutional_reference_sample,
    normalized_assessment_ratios,
)
from ml_engine.evaluation.backtest.fit_diagnosis import DiagnosisConstants, GroupKind
from ml_engine.evaluation.backtest.fit_diagnosis_axes import (
    opening_week as iso_week_label,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement import (
    MEASURED_GROUPS,
    RECORD_TYPES,
    PlacementMeasurement,
    PlacementRequest,
    canonical_placement_bytes,
    measure_placement,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_buckets import (
    OTHER_BUCKET_VALUE,
    AxisWithholdReason,
    BucketMembers,
    PlacementBucket,
    agency_spread,
    axis_members,
    contingency_table,
    fold_buckets,
    subset_pair_verdict,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_candidates import (
    candidate_matches,
    candidate_partition,
    candidate_rates,
    read_grid,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    AGENCY_COUNT_FLOOR,
    AGENCY_HIGH_RATE,
    AGENCY_LOW_RATE,
    AGENCY_NOTICE_FLOOR,
    CANDIDATE_GRIDS,
    DENSITY_BIN_COUNT,
    DISCOVERY_LAST_NOTICE_DAY,
    HALF_SHARE,
    MISFIT_FAR_FRACTION,
    MISFIT_NEAR_FRACTION,
    MISFIT_RANK_BANDS,
    MIXTURE_MAJOR_SHARE,
    MIXTURE_MINOR_SHARE,
    PUBLISHED_DIGITS,
    RANK_QUANTILE_POINTS,
    TIE_WEIGHT,
    BundleSide,
    CandidateGrid,
    CandidateName,
    PlacementAxisName,
    PopulationName,
    published,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_grids import (
    candidate_cell_edges,
    cell_hits,
    position_frame,
    won_frame,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_group import (
    GroupInput,
    GroupPlacement,
    group_input,
    group_placement,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_metrics import (
    cell_boundaries,
    neighbour_overlap,
    price_density,
    rank_positions,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_misfits import (
    narrow_misfits,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_references import (
    ReferenceAbsenceReason,
    ReferenceKind,
    candidate_reference_sample,
    combination_reference_sample,
    reference_distance,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_synthetic import (
    SyntheticPopulation,
    build_population,
    population_names,
    population_stream,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import (
    MATCH_TOLERANCE_WON,
    bin_index,
    diagnose_prices,
    one_price_per_bin,
    price_positions,
    read_price_rows,
)
from ml_engine.evaluation.backtest.observations import LoadedSnapshot
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
    strategy_backtest_policy_checksum,
)
from ml_engine.evaluation.backtest.snapshot import load_snapshot
from tests.evaluation._backtest_support import (
    SHIPPED_BACKTEST_POLICY_PATH,
    manifest_bytes,
    row_payload,
    rows_bytes,
    sample_list_bytes,
    scoring_snapshot,
)

_BASE_AMOUNT: Final[int] = 1_000_000_000
_RESERVE_PRICE_COUNT: Final[int] = 15
_DRAW_COUNT: Final[int] = 4
_NARROW_HALF_WIDTH: Final[float] = 0.02
_WIDE_HALF_WIDTH: Final[float] = 0.05
_SEED: Final[int] = 20_260_812
_POPULATION_COUNT: Final[int] = 240

_Field = tuple[str, str]
"""`(레코드 이름, 칸 이름)` — 출력 트리의 칸을 가리키는 키."""

_DIVISIONS: Final[tuple[str, ...]] = ("SERVICE", "GOODS")
"""업무구분 묶음을 가르는 데 쓰는 값 — 공사는 뺐다. 공사 공고는 A 값이 있어야 승인을 지나고,
그 자리를 합성으로 채우면 이 test 가 재려는 축(묶음 가르기) 대신 승인 규칙을 재게 된다."""


@pytest.fixture(scope="module")
def policy() -> StrategyBacktestPolicy:
    loaded = load_strategy_backtest_policy(SHIPPED_BACKTEST_POLICY_PATH)
    assert isinstance(loaded, StrategyBacktestPolicy), loaded
    return loaded


def _constants(min_sample_count: int = 8) -> DiagnosisConstants:
    """test 의 하한은 **출하 하한이 아니다** — 하한 자체를 재는 test 는 따로 있고, 배치의
    산식을 재는 쪽은 작은 표본으로 돌려야 한다(16G test 와 같은 규율)."""
    return DiagnosisConstants(
        reserve_price_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        min_sample_count=min_sample_count,
        fit_seed=_SEED,
        wide_reserve_half_width=0.025,
    )


# ── 합성 위치 행렬 ─────────────────────────────────────────────────────────


def _grid_of(name: CandidateName) -> CandidateGrid:
    return next(grid for grid in CANDIDATE_GRIDS if grid.name is name)


def _placed(
    name: CandidateName | None, *, count: int, rng: np.random.Generator
) -> np.ndarray:
    """격자 `name` 의 칸마다 하나씩 놓은 위치 행렬. `None` 이면 층화 없이 고르게 뽑는다."""
    if name is None:
        return np.sort(rng.random((count, _RESERVE_PRICE_COUNT)), axis=1)
    edges = candidate_cell_edges(_grid_of(name), bin_count=_RESERVE_PRICE_COUNT)
    widths = np.diff(edges)
    return np.asarray(edges[:-1] + rng.random((count, _RESERVE_PRICE_COUNT)) * widths)


def _rng(label: str) -> np.random.Generator:
    return np.random.default_rng([_SEED, *label.encode("utf-8")])


# ── 합성 공고 ──────────────────────────────────────────────────────────────


def _prices(row: Sequence[float], *, half_width: float) -> list[int]:
    low = _BASE_AMOUNT * (1.0 - half_width)
    span = _BASE_AMOUNT * 2.0 * half_width
    return [int(low + span * float(value)) for value in row]


def _payloads(
    label: str,
    positions: np.ndarray,
    *,
    half_width: float,
    divisions: Sequence[str] | None = None,
    agencies: Sequence[str] | None = None,
    days: Sequence[date] | None = None,
) -> list[dict[str, Any]]:
    payloads: list[dict[str, Any]] = []
    for index, row in enumerate(positions):
        day = _DEFAULT_NOTICE_DAY if days is None else days[index % len(days)]
        payloads.append(
            row_payload(
                f"{label}-{index}",
                notice_category=(
                    _DIVISIONS[0] if divisions is None else divisions[index]
                ),
                notice_demand_agency_code=(
                    "A0001" if agencies is None else agencies[index]
                ),
                notice_noticed_on=day.isoformat(),
                notice_bid_close_at=f"{(day + timedelta(days=9)).isoformat()}T10:00:00+09:00",
                notice_base_amount_disclosed_at=(
                    f"{(day + timedelta(days=4)).isoformat()}T09:00:00+09:00"
                ),
                notice_reserve_range_begin_rate=-half_width,
                notice_reserve_range_end_rate=half_width,
                outcome_opened_on=(day + timedelta(days=14)).isoformat(),
                outcome_prices=[
                    float(value) for value in _prices(row, half_width=half_width)
                ],
            )
        )
    return payloads


_DEFAULT_NOTICE_DAY: Final[date] = DISCOVERY_LAST_NOTICE_DAY - timedelta(days=7)
_CONFIRMATION_DAY: Final[date] = DISCOVERY_LAST_NOTICE_DAY + timedelta(days=7)


def _loaded(payloads: Sequence[dict[str, Any]]) -> LoadedSnapshot:
    rows = rows_bytes(list(payloads))
    listing = sample_list_bytes(rows)
    snapshot = load_snapshot(manifest_bytes(rows, sample_list=listing), rows, listing)
    assert isinstance(snapshot, LoadedSnapshot), snapshot
    return snapshot


def _group(
    payloads: Sequence[dict[str, Any]],
    policy: StrategyBacktestPolicy,
    *,
    kind: GroupKind = GroupKind.WIDE,
) -> Any:
    admission = admit_rows(_loaded(payloads).rows, policy)
    assert admission.admitted, admission.excluded
    assert len(admission.admitted) == len(payloads), admission.excluded
    return group_input(
        kind, admission.admitted, reserve_price_count=_RESERVE_PRICE_COUNT
    )


def _placement(
    payloads: Sequence[dict[str, Any]],
    policy: StrategyBacktestPolicy,
    *,
    kind: GroupKind = GroupKind.WIDE,
    min_sample_count: int = 8,
) -> GroupPlacement:
    return group_placement(
        _group(payloads, policy, kind=kind),
        policy=policy,
        constants=_constants(min_sample_count),
    )


def _rate(placement: GroupPlacement, name: CandidateName) -> float:
    assert placement.candidate_rates is not None
    return next(
        item.rate for item in placement.candidate_rates if item.candidate is name
    )


# ── J-4 ① 경계를 되찾는다 ──────────────────────────────────────────────────


@pytest.mark.parametrize("name", [grid.name for grid in CANDIDATE_GRIDS])
def test_the_read_grid_recovers_the_planted_cell_edges(name: CandidateName) -> None:
    """J-4 ① — 관측 `u` 의 `j/15` 분위수가 심은 격자의 경계를 되찾는다.

    심는 길(`candidate_cell_edges`)과 되찾는 길(분위수)이 달라야 단언이 선다. 칸 안에서
    고르게 뽑으므로 분위수는 경계로 수렴한다 — 240 건이면 칸마다 평균 16 개다."""
    planted = candidate_cell_edges(_grid_of(name), bin_count=_RESERVE_PRICE_COUNT)
    positions = _placed(name, count=_POPULATION_COUNT, rng=_rng(f"edges-{name}"))
    read = cell_boundaries(positions, bin_count=_RESERVE_PRICE_COUNT)
    assert read.shape == (_RESERVE_PRICE_COUNT - 1,)
    assert np.allclose(read, planted[1:-1], atol=0.01)


def test_the_cell_boundaries_interpolate_between_order_statistics() -> None:
    """J-1 — 분위수 방식은 16G 의 것(선형 보간)이다.

    보간하지 않는 방식(`lower` 등)으로 바꾸면 경계가 **관측값 하나에 붙는다** — 그때 Q-6 이
    싣는 경계가 어느 공고의 가격 그 자체가 되어, 집계만 싣는다는 규칙(J-2)이 경계 칸에서
    깨진다. 그래서 이 축은 fidelity 가 아니라 출력 규칙의 문제이기도 하다.

    네 값과 네 칸으로 잰다 — 두 방식의 답이 세 경계 가운데 둘에서 갈리는 가장 작은 판이다."""
    positions = np.asarray([[0.0, 0.5, 0.5, 1.0]])
    read = cell_boundaries(positions, bin_count=4)
    assert read.tolist() == [0.375, 0.5, 0.625]
    assert np.quantile(
        positions.reshape(-1), [0.25, 0.5, 0.75], method="lower"
    ).tolist() == [
        0.0,
        0.5,
        0.5,
    ], "통제군 — 두 방식이 갈리지 않는 판이면 이 단언은 방식을 재지 못한다"


def test_the_read_grid_does_not_recover_a_grid_that_was_not_planted() -> None:
    """위 단언의 음성 대조 — 층화 없는 모집단의 분위수는 **고른 격자**이므로, 갈린 격자의
    경계와는 멀다(단언이 어느 격자에나 맞는 것이 아니다)."""
    positions = _placed(None, count=_POPULATION_COUNT, rng=_rng("edges-none"))
    read = cell_boundaries(positions, bin_count=_RESERVE_PRICE_COUNT)
    other = candidate_cell_edges(
        _grid_of(CandidateName.UPPER_SPLIT_LOWER_HEAVY),
        bin_count=_RESERVE_PRICE_COUNT,
    )
    assert not np.allclose(read, other[1:-1], atol=0.01)


# ── J-4 ② 이웃 겹침 ────────────────────────────────────────────────────────


def test_neighbour_overlap_is_one_when_every_notice_has_one_price_per_cell() -> None:
    """J-4 ② 앞쪽 — 칸마다 하나면 어떤 두 공고를 보아도 k 번째가 k+1 번째보다 작다."""
    positions = _placed(CandidateName.UNIFORM, count=60, rng=_rng("overlap-stratified"))
    assert neighbour_overlap(positions) == (1.0,) * (_RESERVE_PRICE_COUNT - 1)


def test_neighbour_overlap_is_small_without_stratification() -> None:
    """J-4 ② 뒤쪽 — 층화가 없으면 이웃 순위가 자주 뒤집힌다. 눈금은 「1 보다 작다」가
    아니라 **순수한 격자와의 거리**다(계약 「읽는 법」: 크기는 대조로 읽는다)."""
    values = neighbour_overlap(
        _placed(None, count=60, rng=_rng("overlap-unstratified"))
    )
    pure = neighbour_overlap(
        _placed(CandidateName.UNIFORM, count=60, rng=_rng("overlap-pure"))
    )
    assert max(values) < 1.0
    assert sum(values) / len(values) < sum(pure) / len(pure)


def test_neighbour_overlap_equals_the_brute_force_pair_count() -> None:
    """L-6 — 벡터 산식을 **짝을 다 세는 순진한 셈**과 맞댄다. 자기 자신과의 짝은 빼고,
    같은 값은 반으로 센다."""
    positions = np.sort(_rng("overlap-brute").random((24, 4)), axis=1)
    expected: list[float] = []
    for rank in range(positions.shape[1] - 1):
        lower, upper = positions[:, rank], positions[:, rank + 1]
        total = 0.0
        for left in range(positions.shape[0]):
            for right in range(positions.shape[0]):
                if left == right:
                    continue
                if lower[left] < upper[right]:
                    total += 1.0
                elif lower[left] == upper[right]:
                    total += TIE_WEIGHT
        count = positions.shape[0]
        expected.append(total / float(count * (count - 1)))
    measured = neighbour_overlap(positions)
    assert measured == tuple(expected)
    assert any(value != published(value) for value in measured), (
        "비율을 넷째 자리로 잘랐다 — J-2 ⑤ 가 자르는 것은 평균·분위수다"
    )


def test_neighbour_overlap_counts_ties_as_half_and_excludes_self_pairs() -> None:
    """같은 값만으로 이루어진 판 — 자기 짝을 세면 1 이, 같은 값을 온전히 세면 1 이,
    계약대로 세면 **반**이 나온다(세 답이 갈리는 자리다)."""
    positions = np.full((4, 2), 0.5)
    assert neighbour_overlap(positions) == (TIE_WEIGHT,)


# ── J-4 ③ 후보별 비율 ──────────────────────────────────────────────────────


@pytest.mark.parametrize("name", [grid.name for grid in CANDIDATE_GRIDS])
def test_candidate_rates_are_one_for_the_planted_grid(
    name: CandidateName, policy: StrategyBacktestPolicy
) -> None:
    """J-4 ③ — 심은 후보에서 1 이고 다른 후보에서는 그보다 낮다."""
    positions = _placed(name, count=40, rng=_rng(f"rate-{name}"))
    placement = _placement(
        _payloads(f"rate-{name}", positions, half_width=_WIDE_HALF_WIDTH), policy
    )
    assert _rate(placement, name) == 1.0
    for grid in CANDIDATE_GRIDS:
        if grid.name is not name:
            assert _rate(placement, grid.name) < 1.0


def test_the_one_won_rule_admits_a_price_one_won_below_the_cell_edge() -> None:
    """Q-5 의 1 원 규칙 — 칸 경계에서 **정확히 1 원** 아래인 가격도 그 칸 안이다.

    규칙이 없으면 반올림 하나가 비율을 떨어뜨린다. **너무 넓지도** 않다는 것은 둘째 판이
    진다(열 배를 벗어나면 맞지 않는다). 원 단위에서 재므로 경계값이 뒤집히지 않는다 —
    위치 공간에서 재면 나눗셈의 오차 하나가 이 판을 뒤집는다(`CellFrame` 머리 문단)."""
    low = _BASE_AMOUNT * (1.0 - _WIDE_HALF_WIDTH)
    span = _BASE_AMOUNT * 2.0 * _WIDE_HALF_WIDTH
    edges = candidate_cell_edges(
        _grid_of(CandidateName.UNIFORM), bin_count=_RESERVE_PRICE_COUNT
    )
    cells = low + span * edges
    for multiple, expected in ((1.0, True), (10.0, False)):
        prices = cells[:-1].copy()
        prices[1:] -= multiple * MATCH_TOLERANCE_WON
        frame = won_frame(
            prices[None, :],
            low=np.full((1, 1), low),
            high=np.full((1, 1), low + span),
        )
        assert bool(cell_hits(frame, edges=edges).all()) is expected, multiple


def _edge_hugging_prices(*, half_width: float) -> list[int]:
    """칸의 아래 끝에 **원 단위로 붙은** 가격 열다섯 — 1 원 규칙이 없으면 앞 칸으로 떨어진다.

    순위 k 의 가격은 그 칸의 아래 경계보다 1 원 미만 **아래**다(첫 칸만 범위의 끝 그대로).
    금액이 정수라 경계가 정수가 아닌 칸에서는 내림이 그 자리를 만들고, 경계가 정수인 칸
    (k=3 · 6 · 9 · 12)에서는 정확히 1 원 아래가 되어 허용 폭의 **경계값**을 올라탄다."""
    low = _BASE_AMOUNT * (1.0 - half_width)
    span = _BASE_AMOUNT * 2.0 * half_width
    edges = candidate_cell_edges(
        _grid_of(CandidateName.UNIFORM), bin_count=_RESERVE_PRICE_COUNT
    )
    prices = [int(low)]
    for position in range(1, _RESERVE_PRICE_COUNT):
        exact = low + span * float(edges[position])
        prices.append(ceil(exact) - 1)
    return prices


def test_the_one_won_rule_holds_the_real_reading_path(
    policy: StrategyBacktestPolicy,
) -> None:
    """Q-5 의 1 원 규칙이 **실제 판독 경로**에서 선다.

    `cell_hits` 만 재면 허용 폭을 어디서 받는지가 빠진다 — 공고별 허용 폭을 0 으로 바꾸면
    `cell_hits` 의 단언은 그대로 초록이고 이 단언만 붉어진다(변이 M2 가 그 사각을 드러냈다)."""
    prices = _edge_hugging_prices(half_width=_WIDE_HALF_WIDTH)
    positions = np.asarray(
        [
            [
                (value - _BASE_AMOUNT * (1.0 - _WIDE_HALF_WIDTH))
                / (_BASE_AMOUNT * 2.0 * _WIDE_HALF_WIDTH)
                for value in prices
            ]
        ]
        * 12
    )
    payloads = _payloads("edge", positions, half_width=_WIDE_HALF_WIDTH)
    for payload in payloads:
        payload["outcome"]["reserve_prices"] = list(prices)
    placement = _placement(payloads, policy)
    assert _rate(placement, CandidateName.UNIFORM) == 1.0
    group = _group(payloads, policy)
    assert group.frame.tolerance == MATCH_TOLERANCE_WON, (
        "허용 폭이 1 원이 아니면 이 판은 계약의 규칙을 재지 않는다"
    )
    without = cell_hits(
        dataclasses.replace(group.frame, tolerance=0.0),
        edges=candidate_cell_edges(
            _grid_of(CandidateName.UNIFORM), bin_count=_RESERVE_PRICE_COUNT
        ),
    )
    assert not without.all(), "허용 폭 없이도 전부 제 칸이면 경계에 붙지 않은 판이다"


# ── J-4 ④ ⑤ 섞인 격자 ─────────────────────────────────────────────────────


def _mixed(first: CandidateName, second: CandidateName, label: str) -> np.ndarray:
    rng = _rng(label)
    half = _POPULATION_COUNT // 2
    return np.concatenate(
        (_placed(first, count=half, rng=rng), _placed(second, count=half, rng=rng))
    )


def _minimum_overlap(positions: np.ndarray) -> float:
    return min(neighbour_overlap(positions))


_LOWER_HEAVY: Final[CandidateName] = CandidateName.HALF_SPLIT_LOWER_HEAVY


def test_a_far_pair_lowers_the_minimum_overlap_below_a_pure_grid() -> None:
    """J-4 ④ — 갈림점이 같고 무게가 반대인 두 격자(㉯ + ㉰)를 섞으면 어긋남이 가장 크다."""
    pure = _placed(_LOWER_HEAVY, count=_POPULATION_COUNT, rng=_rng("pure-lower"))
    far = _mixed(_LOWER_HEAVY, CandidateName.HALF_SPLIT_UPPER_HEAVY, "far-pair")
    assert _minimum_overlap(pure) == 1.0
    assert _minimum_overlap(far) < 1.0


def test_a_near_pair_keeps_the_minimum_overlap_above_the_far_pair() -> None:
    """J-4 ⑤ 앞쪽 — 갈림점이 가까운 두 격자(㉯ + ㉱)는 칸이 비슷해 덜 어긋난다."""
    far = _mixed(_LOWER_HEAVY, CandidateName.HALF_SPLIT_UPPER_HEAVY, "far-pair")
    near = _mixed(_LOWER_HEAVY, CandidateName.UPPER_SPLIT_LOWER_HEAVY, "near-pair")
    assert _minimum_overlap(near) > _minimum_overlap(far)


@pytest.mark.parametrize(
    ("second", "label"),
    [
        (CandidateName.HALF_SPLIT_UPPER_HEAVY, "far-pair"),
        (CandidateName.UPPER_SPLIT_LOWER_HEAVY, "near-pair"),
    ],
)
def test_a_mixed_pair_splits_the_candidate_rates_and_lowers_the_read_rate(
    second: CandidateName, label: str, policy: StrategyBacktestPolicy
) -> None:
    """J-4 ④ ⑤ 뒤쪽 — 섞인 판에서는 ㉯ 의 비율이 순수한 판의 1 보다 낮고, 발견 묶음에서
    읽은 격자가 확인 묶음을 받아들이는 비율(Q-6)도 1 보다 낮다.

    가까운 짝도 **갈린다**는 것이 ⑤ 의 요지다 — 이웃 겹침만 보면 가까운 짝은 순수한 판과
    닮았는데, 후보별 비율과 읽은 격자는 그 둘을 가른다."""
    positions = _mixed(_LOWER_HEAVY, second, label)
    days = (_DEFAULT_NOTICE_DAY, _CONFIRMATION_DAY)
    payloads = _payloads(label, positions, half_width=_WIDE_HALF_WIDTH, days=days)
    placement = _placement(payloads, policy)
    assert _rate(placement, _LOWER_HEAVY) < 1.0
    assert placement.read_grid is not None
    assert placement.read_grid.confirmation_rate < 1.0

    pure = _placed(_LOWER_HEAVY, count=_POPULATION_COUNT, rng=_rng("pure-read"))
    reference = _placement(
        _payloads("pure-read", pure, half_width=_WIDE_HALF_WIDTH, days=days), policy
    )
    assert reference.read_grid is not None
    assert reference.read_grid.confirmation_rate > (
        placement.read_grid.confirmation_rate
    )


# ── J-4 ⑥ ⑩ 기관 가름 ─────────────────────────────────────────────────────


def _agency_payloads(agency_count: int, label: str) -> list[dict[str, Any]]:
    """기관마다 격자가 ㉯ 이거나 ㉰ 인 모집단 — 기관 안에서는 **한결같다**."""
    rng = _rng(label)
    rows: list[np.ndarray] = []
    agencies: list[str] = []
    for index in range(agency_count):
        name = _LOWER_HEAVY if index % 2 == 0 else CandidateName.HALF_SPLIT_UPPER_HEAVY
        rows.append(_placed(name, count=AGENCY_NOTICE_FLOOR, rng=rng))
        agencies.extend([f"A{index:04d}"] * AGENCY_NOTICE_FLOOR)
    return _payloads(
        label,
        np.concatenate(rows),
        half_width=_WIDE_HALF_WIDTH,
        agencies=agencies,
    )


def test_per_agency_grids_split_the_agency_bands_to_the_extremes(
    policy: StrategyBacktestPolicy,
) -> None:
    """J-4 ⑥ — ㉯ 와 ㉰ 의 비율에서 기관이 양 끝으로 갈린다(㉱ 의 비율은 단언하지 않는다 —
    ㉱ 는 ㉯ 와 칸이 겹쳐 어느 쪽으로도 설 수 있고, 계약도 그 칸을 비워 두었다)."""
    placement = _placement(_agency_payloads(AGENCY_COUNT_FLOOR, "agency-split"), policy)
    spread = placement.agencies
    assert spread is not None
    assert spread.qualifying_agency_count == AGENCY_COUNT_FLOOR
    halves = AGENCY_COUNT_FLOOR // 2
    splits = {item.candidate: item for item in spread.candidates}
    for name in (_LOWER_HEAVY, CandidateName.HALF_SPLIT_UPPER_HEAVY):
        assert splits[name].high_count == halves, name
        assert splits[name].low_count == halves, name
        assert splits[name].middle_count == 0, name


def test_fewer_than_ten_qualifying_agencies_yields_no_splits(
    policy: StrategyBacktestPolicy,
) -> None:
    """J-4 ⑩ — 기관이 문턱에 못 미치면 갈래의 수를 내지 않는다(기관 수만 남는다)."""
    placement = _placement(
        _agency_payloads(AGENCY_COUNT_FLOOR - 1, "agency-few"), policy
    )
    spread = placement.agencies
    assert spread is not None
    assert spread.qualifying_agency_count == AGENCY_COUNT_FLOOR - 1
    assert spread.candidates == ()
    assert spread.notice_count is None


def test_an_agency_below_the_notice_floor_is_not_counted() -> None:
    """L-24 — 공고 수 문턱에 못 미치는 기관은 세지 않는다.

    위 두 판은 기관마다 **꼭 문턱만큼**을 두어 문턱을 0 으로 내려도 같은 수가 나오고, 코드가
    없는 판은 문턱 앞에서 걸러진다 — 재검증이 그 틈으로 문턱을 0 으로 내리고 초록을 받았다.
    이 판은 문턱 미만인 기관을 하나 더 두어 그 기관이 세어지지 않는 것을 잰다."""
    codes = ["A0000"] * AGENCY_NOTICE_FLOOR + ["A0001"] * (AGENCY_NOTICE_FLOOR - 1)
    assert len(set(codes)) == 2, "기관이 둘이 아니면 이 판은 문턱을 재지 않는다"
    matches = np.ones((len(CANDIDATE_GRIDS), len(codes)), dtype=bool)
    spread = agency_spread(codes, matches=matches)
    assert spread.qualifying_agency_count == 1


def test_the_agency_notice_count_counts_only_the_qualifying_agencies() -> None:
    """L-27 — 기관 가름의 공고 수는 **기준에 든 기관의 것만** 센다.

    산출물에 실리는 수다. 문턱 미만 기관의 공고까지 더하면 그 수에서 기준 밖 기관의 건수가
    빠져 나온다 — 기준에 든 기관 수와 함께 읽으면 그렇다."""
    short = AGENCY_NOTICE_FLOOR - 1
    codes = [
        f"A{index:04d}"
        for index in range(AGENCY_COUNT_FLOOR)
        for _ in range(AGENCY_NOTICE_FLOOR)
    ] + ["B0000"] * short
    matches = np.ones((len(CANDIDATE_GRIDS), len(codes)), dtype=bool)
    spread = agency_spread(codes, matches=matches)
    assert spread.qualifying_agency_count == AGENCY_COUNT_FLOOR
    assert spread.notice_count == AGENCY_COUNT_FLOOR * AGENCY_NOTICE_FLOOR
    assert len(codes) > AGENCY_COUNT_FLOOR * AGENCY_NOTICE_FLOOR, (
        "기준 밖 공고가 없으면 이 판은 세는 자리를 가르지 못한다"
    )


def test_the_agency_bands_are_the_rates_the_contract_fixed() -> None:
    """위 두 단언이 읽는 띠가 계약의 수다 — 0.9 위가 높음, 0.1 아래가 낮음."""
    assert (AGENCY_HIGH_RATE, AGENCY_LOW_RATE) == (0.9, 0.1)


def test_the_agency_measure_ignores_notices_without_an_agency_code() -> None:
    """코드가 없는 공고를 한 묶음으로 모으면 서로 다른 기관이 한 기관이 되어 공고 수
    문턱을 거짓으로 넘는다 — 세지 않는 쪽을 단언한다.

    `matches` 는 **(후보, 공고)** 다(`candidate_matches`: 행이 후보). 뒤집어 적으면 지금은
    문턱 가지가 먼저 돌아 지나가지만, 가지가 바뀌는 날 이 판은 다른 것을 센다."""
    matches = np.ones((len(CANDIDATE_GRIDS), AGENCY_NOTICE_FLOOR), dtype=bool)
    spread = agency_spread([None] * AGENCY_NOTICE_FLOOR, matches=matches)
    assert spread.qualifying_agency_count == 0


# ── J-4 ⑦ Q-1 관문 ─────────────────────────────────────────────────────────


def _document(
    placement_rate: float | None,
    *,
    notice_count: int,
    edge_touching_count: int,
    policy: StrategyBacktestPolicy,
    anchors: Sequence[tuple[str, int, str, str]],
    narrow: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """16G 산출물을 **흉내 낸 문서** — 실제 산출물을 읽지 않는다(하드 경계)."""
    groups = [
        {
            "kind": str(GroupKind.WIDE),
            "notice_count": notice_count,
            "placement": {
                "one_per_bin_rate": placement_rate,
                "edge_touching_count": edge_touching_count,
            },
        }
    ]
    if narrow is not None:
        groups.append(narrow)
    return {
        "policy_version": policy.version,
        "policy_checksum": strategy_backtest_policy_checksum(policy),
        "snapshots": [
            {
                "snapshot_id": anchor[0],
                "row_count": anchor[1],
                "rows_sha256": anchor[2],
                "sample_list_sha256": anchor[3],
            }
            for anchor in anchors
        ],
        "groups": groups,
    }


def _request(
    payloads: Sequence[dict[str, Any]],
    policy: StrategyBacktestPolicy,
    *,
    mutate: float | None = None,
) -> PlacementRequest:
    snapshot = scoring_snapshot(_loaded(payloads))
    constants = _constants()
    admission = admit_rows(snapshot.rows, policy)
    wide = tuple(
        item
        for item in admission.admitted
        if (item.reserve_range_end_rate - item.reserve_range_begin_rate) / 2.0
        > constants.wide_reserve_half_width
    )
    narrow = tuple(item for item in admission.admitted if item not in wide)
    placement = diagnose_prices(
        wide,
        reserve_price_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        min_sample_count=constants.min_sample_count,
    ).placement
    narrow_placement = diagnose_prices(
        narrow,
        reserve_price_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        min_sample_count=constants.min_sample_count,
    ).placement
    rate = placement.one_per_bin_rate if mutate is None else mutate
    anchors = tuple(
        (
            anchor.snapshot_id,
            anchor.row_count,
            anchor.rows_sha256,
            anchor.sample_list_sha256,
        )
        for anchor in snapshot.anchors
    )
    return PlacementRequest(
        snapshot=snapshot,
        policy=policy,
        constants=constants,
        policy_version=policy.version,
        policy_checksum=strategy_backtest_policy_checksum(policy),
        diagnosis_document=_document(
            rate,
            notice_count=len(wide),
            edge_touching_count=placement.edge_touching_count,
            policy=policy,
            anchors=anchors,
            narrow={
                "kind": str(GroupKind.NARROW),
                "notice_count": len(narrow),
                "placement": {
                    "one_per_bin_rate": narrow_placement.one_per_bin_rate,
                    "edge_touching_count": narrow_placement.edge_touching_count,
                },
            },
        ),
    )


def _mixed_group_payloads(label: str) -> list[dict[str, Any]]:
    """군 둘이 다 서는 판 — 좁은 군과 넓은 군, 그리고 **두 묶음**(발견 · 확인)이 다 있다.

    묶음이 한쪽뿐이면 Q-6 · Q-7 · J-3 이 통째로 비어, 관문이 초록이어도 측정이 아무것도
    재지 않은 판이 된다."""
    wide = _placed(_LOWER_HEAVY, count=20, rng=_rng(f"{label}-wide"))
    narrow = _placed(CandidateName.UNIFORM, count=20, rng=_rng(f"{label}-narrow"))
    days = (_DEFAULT_NOTICE_DAY, _CONFIRMATION_DAY)
    return [
        *_payloads(f"{label}-w", wide, half_width=_WIDE_HALF_WIDTH, days=days),
        *_payloads(f"{label}-n", narrow, half_width=_NARROW_HALF_WIDTH, days=days),
    ]


def test_the_measurement_runs_when_the_recorded_values_match(
    policy: StrategyBacktestPolicy,
) -> None:
    measurement = measure_placement(_request(_mixed_group_payloads("gate"), policy))
    assert measurement.comparison.matches
    assert tuple(group.kind for group in measurement.groups) == MEASURED_GROUPS


def test_a_recorded_value_mismatch_stops_the_measurement(
    policy: StrategyBacktestPolicy,
) -> None:
    """J-4 ⑦ — 산출물의 값을 한 칸 흔들면 관문이 서고 **집계가 나오지 않는다**."""
    measurement = measure_placement(
        _request(_mixed_group_payloads("gate"), policy, mutate=0.5)
    )
    assert not measurement.comparison.matches
    assert measurement.groups == ()


def test_the_comparison_names_the_group_whose_value_differs(
    policy: StrategyBacktestPolicy,
) -> None:
    """관문이 **무엇이 달랐는지** 말한다 — 「다르다」만 내면 재실행이 추측이 된다."""
    measurement = measure_placement(
        _request(_mixed_group_payloads("gate"), policy, mutate=0.5)
    )
    failing = [
        group.kind for group in measurement.comparison.groups if group.issue is not None
    ]
    assert failing == [GroupKind.WIDE]


def test_a_policy_fingerprint_mismatch_stops_the_measurement(
    policy: StrategyBacktestPolicy,
) -> None:
    """Q-1 이 견주는 것은 값 셋만이 아니다 — 정책 지문이 다르면 같은 수라도 다른 판이다."""
    request = _request(_mixed_group_payloads("gate"), policy)
    document = dict(request.diagnosis_document)  # type: ignore[arg-type]
    document["policy_checksum"] = "0" * len(str(document["policy_checksum"]))
    measurement = measure_placement(
        dataclasses.replace(request, diagnosis_document=document)
    )
    assert not measurement.comparison.policy_checksum_matches
    assert not measurement.comparison.matches


def test_a_policy_version_mismatch_stops_the_measurement(
    policy: StrategyBacktestPolicy,
) -> None:
    """Q-1 — 지문 둘 가운데 **version** 만 달라도 멈춘다.

    지문 대조가 체크섬 하나뿐이면 같은 파일의 다른 판(version 을 올린 판)이 조용히 지난다 —
    산출물의 version 은 보고서가 인용하는 값이다."""
    request = _request(_mixed_group_payloads("gate"), policy)
    document = dict(request.diagnosis_document)  # type: ignore[arg-type]
    document["policy_version"] = f"{document['policy_version']}-other"
    measurement = measure_placement(
        dataclasses.replace(request, diagnosis_document=document)
    )
    assert not measurement.comparison.policy_version_matches
    assert measurement.comparison.policy_checksum_matches
    assert not measurement.comparison.matches


def test_a_snapshot_anchor_mismatch_stops_the_measurement(
    policy: StrategyBacktestPolicy,
) -> None:
    """닻이 다르면 다른 스냅숏을 읽은 것이다 — 값이 우연히 같아도 멈춘다."""
    request = _request(_mixed_group_payloads("gate"), policy)
    document = dict(request.diagnosis_document)  # type: ignore[arg-type]
    document["snapshots"] = []
    measurement = measure_placement(
        dataclasses.replace(request, diagnosis_document=document)
    )
    assert not measurement.comparison.snapshot_anchors_match
    assert not measurement.comparison.matches


def test_a_missing_group_entry_stops_the_measurement(
    policy: StrategyBacktestPolicy,
) -> None:
    """산출물에 군이 없으면 「같다」가 아니라 **판정 불가**다 — 조용히 통과하지 않는다."""
    request = _request(_mixed_group_payloads("gate"), policy)
    document = dict(request.diagnosis_document)  # type: ignore[arg-type]
    document["groups"] = []
    measurement = measure_placement(
        dataclasses.replace(request, diagnosis_document=document)
    )
    assert not measurement.comparison.matches
    assert all(group.issue is not None for group in measurement.comparison.groups)


# ── J-1 같은 길을 읽는다 ───────────────────────────────────────────────────


@pytest.mark.parametrize(
    ("fitted", "stray", "truncates"), [(12, 12, False), (17, 7, True)]
)
def test_the_derived_cell_flags_reproduce_the_16g_placement_rate(
    policy: StrategyBacktestPolicy, fitted: int, stray: int, truncates: bool
) -> None:
    """J-1 — 16H 가 쓰는 위치·색인으로 센 「구간마다 하나」가 16G 가 낸 비율과 같다.

    등식은 **자르지 않은 값**으로 맞댄다(cr M-2). 앞 판은 측정 쪽만 넷째 자리로 자르고 비율이
    정확히 반인 판 하나만 보여, 5e-5 미만의 어긋남과 「자르기가 무동작인 판」을 함께 놓쳤다 —
    그래서 비율이 반이 아닌 판을 하나 더 둔다.

    test 는 「`k` 번째 가격이 `k` 번 칸」으로 적고 제품은 「칸마다 가격 하나」로 적는다 —
    두 철자가 행마다 같은 답을 낸다는 것까지 함께 단언한다(정렬 전제가 그 등가를 만든다)."""
    payloads = [
        *_payloads(
            "equality-a",
            _placed(CandidateName.UNIFORM, count=fitted, rng=_rng("equality-a")),
            half_width=_WIDE_HALF_WIDTH,
        ),
        *_payloads(
            "equality-b",
            _placed(None, count=stray, rng=_rng("equality-b")),
            half_width=_WIDE_HALF_WIDTH,
        ),
    ]
    admission = admit_rows(_loaded(payloads).rows, policy)
    rows = read_price_rows(admission.admitted, reserve_price_count=_RESERVE_PRICE_COUNT)
    sorted_positions = np.sort(
        price_positions(rows.prices, low=rows.low, high=rows.high), axis=1
    )
    one_per_bin = (
        bin_index(sorted_positions, bin_count=_RESERVE_PRICE_COUNT)
        == np.arange(_RESERVE_PRICE_COUNT)
    ).all(axis=1)
    assert np.array_equal(
        one_per_bin, one_price_per_bin(sorted_positions, bin_count=_RESERVE_PRICE_COUNT)
    ), "두 철자가 다른 공고를 센다"
    expected = diagnose_prices(
        admission.admitted,
        reserve_price_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        min_sample_count=1,
    ).placement.one_per_bin_rate
    assert expected is not None
    assert float(one_per_bin.mean()) == expected
    assert 0.0 < expected < 1.0, "두 갈래를 섞었는데 비율이 끝에 붙었다 — 판이 헛돈다"
    assert (published(expected) != expected) is truncates, (
        "자르기가 무동작인 판만 있으면 자르지 않은 등식이 아무것도 말하지 않는다"
    )


# ── Q-3 칸 규칙 ────────────────────────────────────────────────────────────


def test_the_density_bins_are_lower_closed_and_put_position_one_in_the_last_bin() -> (
    None
):
    """Q-3 — 아래는 닫히고 위는 열린다. 위치 1 은 마지막 칸으로 센다(열린 위 끝 탓에
    자기 칸이 없는 유일한 값이다)."""
    boundaries = np.linspace(0.0, 1.0, _RESERVE_PRICE_COUNT + 1)[1:-1]
    edge = 1.0 / DENSITY_BIN_COUNT
    positions = np.asarray([[0.0, edge, 1.0]])
    summary = price_density(positions, boundaries=boundaries)
    assert summary.price_count == 3
    assert summary.outside_range_price_count == 0
    counts = np.asarray(summary.bin_proportions) * summary.price_count
    assert counts[0] == 1.0, "아래 끝은 첫 칸에 닫혀 있다"
    assert counts[1] == 1.0, "칸 경계는 위쪽 칸에 든다"
    assert counts[-1] == 1.0, "위치 1 은 마지막 칸이다"


def test_out_of_range_prices_land_in_the_end_bins_and_are_counted() -> None:
    """Q-3 — 범위 밖 가격은 버리지 않고 첫 칸·마지막 칸으로 몰되 **따로도 센다**."""
    boundaries = np.linspace(0.0, 1.0, _RESERVE_PRICE_COUNT + 1)[1:-1]
    positions = np.asarray([[-0.5, 0.5, 1.5]])
    summary = price_density(positions, boundaries=boundaries)
    assert summary.outside_range_price_count == 2
    counts = np.asarray(summary.bin_proportions) * summary.price_count
    assert counts[0] == 1.0
    assert counts[-1] == 1.0
    assert sum(counts) == summary.price_count


def test_the_density_proportions_are_not_rounded_to_the_published_digits() -> None:
    """J-2 ⑤ 는 평균·분위수·경계·통계량만 자른다 — 240 칸의 비율을 넷째 자리로 자르면
    칸 하나의 몫(약 0.0042)이 해상도를 잃는다."""
    positions = _placed(None, count=_POPULATION_COUNT, rng=_rng("density"))
    boundaries = cell_boundaries(positions, bin_count=_RESERVE_PRICE_COUNT)
    summary = price_density(positions, boundaries=boundaries)
    assert len(summary.bin_proportions) == DENSITY_BIN_COUNT
    assert any(value != published(value) for value in summary.bin_proportions if value)
    assert summary.cell_boundaries == tuple(
        published(float(value)) for value in boundaries
    )


def test_the_rank_positions_carry_the_quantile_points_the_contract_fixed() -> None:
    """Q-2 — 평균 · 표준편차 · 분위수 일곱."""
    positions = _placed(None, count=40, rng=_rng("ranks"))
    reports = rank_positions(positions)
    assert len(reports) == _RESERVE_PRICE_COUNT
    assert [item.rank for item in reports] == list(range(1, _RESERVE_PRICE_COUNT + 1))
    assert all(len(item.quantiles) == len(RANK_QUANTILE_POINTS) for item in reports)
    assert RANK_QUANTILE_POINTS == (0.01, 0.05, 0.25, 0.5, 0.75, 0.95, 0.99), (
        "산식으로 적은 두 점이 리터럴과 다른 수가 됐다 — 상수 모듈이 든 까닭이 그 등식이다"
    )
    assert all(item.mean == published(item.mean) for item in reports)
    column = positions[:, 0]
    assert reports[0].quantiles == tuple(
        published(float(value)) for value in np.quantile(column, RANK_QUANTILE_POINTS)
    ), "J-1 — 분위수는 16G 와 같은 방식(선형 보간)이다"
    assert not np.array_equal(
        np.quantile(column, RANK_QUANTILE_POINTS),
        np.quantile(column, RANK_QUANTILE_POINTS, method="lower"),
    ), "이 표본에서 두 방식이 같으면 앞 단언은 방식을 재지 않는다"


# ── Q-6 묶음 가르기 ────────────────────────────────────────────────────────


def test_the_bundle_split_follows_the_notice_day_the_contract_fixed(
    policy: StrategyBacktestPolicy,
) -> None:
    """Q-6 · J-6 — 발견과 확인을 가르는 것은 **공고일**이고 그 날은 고정이다."""
    positions = _placed(CandidateName.UNIFORM, count=20, rng=_rng("split"))
    days = (DISCOVERY_LAST_NOTICE_DAY, DISCOVERY_LAST_NOTICE_DAY + timedelta(days=1))
    group = _group(
        _payloads("split", positions, half_width=_WIDE_HALF_WIDTH, days=days), policy
    )
    assert int(group.discovery.sum()) == 10
    assert int((~group.discovery).sum()) == 10
    assert iso_week_label(DISCOVERY_LAST_NOTICE_DAY) != iso_week_label(
        DISCOVERY_LAST_NOTICE_DAY + timedelta(days=1)
    ), "계약이 고른 날이 주 경계 위에 있어야 주 단위 묶음이 쪼개지지 않는다"


def test_a_group_below_the_floor_carries_counts_only(
    policy: StrategyBacktestPolicy,
) -> None:
    """계약 머리 문단 — 하한 아래 군은 값 칸을 전부 비운다."""
    positions = _placed(CandidateName.UNIFORM, count=4, rng=_rng("floor"))
    placement = _placement(
        _payloads("floor", positions, half_width=_WIDE_HALF_WIDTH),
        policy,
        min_sample_count=200,
    )
    assert placement.notice_count == 4
    assert placement.rank_positions is None
    assert placement.density is None
    assert placement.candidate_rates is None
    assert placement.axes == ()


# ── J-2 ② 접기 ────────────────────────────────────────────────────────────


def _members(sizes: Sequence[int]) -> list[BucketMembers]:
    start = 0
    members: list[BucketMembers] = []
    for index, size in enumerate(sizes):
        members.append(
            BucketMembers(
                value=f"V{index}", side=None, rows=tuple(range(start, start + size))
            )
        )
        start += size
    return members


def test_folding_lifts_the_other_bucket_above_the_floor() -> None:
    """J-4 ⑧ — 「그 밖」이 하한에 못 미치면 **가장 작은 묶음을 더 합친다**."""
    folded = fold_buckets(_members([30, 9, 8, 7]), min_sample_count=20)
    assert folded.other is not None
    assert len(folded.other.rows) >= 20
    assert [item.value for item in folded.kept] == ["V0"]
    assert folded.folded_bucket_count == 3


def test_folding_leaves_a_bucket_above_the_floor_alone() -> None:
    """음성 대조 — 합칠 까닭이 없으면 합치지 않는다(언제나 합치는 것이 아니다)."""
    folded = fold_buckets(_members([30, 25]), min_sample_count=20)
    assert folded.other is None
    assert [item.value for item in folded.kept] == ["V0", "V1"]
    assert folded.folded_bucket_count == 0


def test_folding_repeats_until_the_other_bucket_clears_the_floor() -> None:
    """J-2 ② 는 「그 밖」이 하한 이상이 **될 때까지** 되풀이한다 — 작은 묶음들만으로 하한을
    못 넘으면 큰 묶음까지 합쳐 축이 묶음 하나가 된다.

    그 자리가 거친 것은 사실이나(업무구분 신호가 사라진다), 하한 아래 묶음을 싣는 것보다
    거친 쪽을 고른 것이 계약의 선택이다. 그 선택을 test 로 고정해 둔다 — 「작은 것만 합친다」로
    고치면 하한 아래 「그 밖」이 실린다."""
    folded = fold_buckets(_members([30, 3, 2]), min_sample_count=20)
    assert folded.other is not None
    assert len(folded.other.rows) == 35
    assert folded.kept == ()
    assert folded.folded_bucket_count == 3


def test_the_other_bucket_is_named_without_any_axis_value() -> None:
    """접힌 묶음의 이름이 축 값을 나르면 작은 묶음의 정체가 실린다."""
    folded = fold_buckets(_members([30, 9, 8, 7]), min_sample_count=20)
    assert folded.other is not None
    assert folded.other.value == OTHER_BUCKET_VALUE


# ── J-2 ③ 두 축의 부분집합 ────────────────────────────────────────────────


def test_a_nested_pair_withholds_the_division_axis() -> None:
    """J-4 ⑨ 앞쪽 — 한 묶음이 다른 묶음에 한 건 차이로 들어 있으면 빼기로 그 한 건의 값이
    드러난다. 축을 걷는다."""
    rows = [BucketMembers("R0", None, tuple(range(21)))]
    columns = [
        BucketMembers("C0", None, tuple(range(20))),
        BucketMembers("C1", None, (20,)),
    ]
    table = contingency_table(rows, columns)
    assert subset_pair_verdict(table, min_sample_count=20) is (
        AxisWithholdReason.SYMMETRIC_DIFFERENCE
    )


def test_a_mutually_one_off_pair_withholds_the_division_axis() -> None:
    """J-4 ⑨ 뒤쪽 — 서로 한 건씩 어긋난 짝도 같다. 대칭차가 작으면 포갬이 아니어도
    차분이 선다(`|A| + |B| - 2 * 교집합` 이 1 보다 크고 하한보다 작다)."""
    rows = [BucketMembers("R0", None, tuple(range(20)))]
    columns = [
        BucketMembers("C0", None, (*range(19), 20)),
        BucketMembers("C1", None, (19, 21)),
    ]
    table = contingency_table(rows, columns)
    assert subset_pair_verdict(table, min_sample_count=20) is (
        AxisWithholdReason.SYMMETRIC_DIFFERENCE
    )


def test_well_separated_buckets_keep_the_division_axis() -> None:
    """음성 대조 — 서로 멀면 걷지 않는다(언제나 걷는 게이트가 아니다)."""
    rows = [
        BucketMembers("R0", None, tuple(range(40))),
        BucketMembers("R1", None, tuple(range(40, 80))),
    ]
    columns = [
        BucketMembers("C0", None, tuple(range(0, 80, 2))),
        BucketMembers("C1", None, tuple(range(1, 80, 2))),
    ]
    table = contingency_table(rows, columns)
    assert subset_pair_verdict(table, min_sample_count=20) is None


def test_the_division_axis_is_withheld_in_the_measured_group(
    policy: StrategyBacktestPolicy,
) -> None:
    """같은 사실을 군 전체에서 — 업무구분 묶음 하나가 주 묶음 하나와 한 건 차이로 포개지면
    축이 **통째로** 빠진다(묶음만 빠지는 것이 아니다).

    묶음은 둘 다 하한 이상이어야 한다 — 하한 아래면 ② 가 먼저 합쳐 포갬이 사라지고, 그러면
    이 test 가 ③ 이 아니라 ② 를 재게 된다."""
    floor = 8
    positions = _placed(CandidateName.UNIFORM, count=20, rng=_rng("nested"))
    divisions = [_DIVISIONS[0]] * 10 + [_DIVISIONS[1]] * 10
    early = DISCOVERY_LAST_NOTICE_DAY - timedelta(days=14)
    late = DISCOVERY_LAST_NOTICE_DAY - timedelta(days=7)
    days = [early] * 9 + [late] * 11
    placement = _placement(
        _payloads(
            "nested",
            positions,
            half_width=_WIDE_HALF_WIDTH,
            divisions=divisions,
            days=days,
        ),
        policy,
        min_sample_count=floor,
    )
    axes = {axis.axis: axis for axis in placement.axes}
    division = axes[PlacementAxisName.BUSINESS_DIVISION]
    assert division.withheld is AxisWithholdReason.SYMMETRIC_DIFFERENCE
    assert division.buckets == ()
    week = axes[PlacementAxisName.NOTICE_WEEK]
    assert week.withheld is None, "걷는 것은 업무구분 축뿐이다(③)"
    assert [bucket.notice_count for bucket in week.buckets] == [9, 11]


def test_the_week_axis_is_folded_per_bundle_side(
    policy: StrategyBacktestPolicy,
) -> None:
    """J-2 ① — 주 축은 **쪽마다** 접는다. 두 쪽의 주를 한 번에 접으면 묶음 하나가 발견과
    확인에 걸쳐 Q-6 의 가름이 흐려진다."""
    positions = _placed(CandidateName.UNIFORM, count=80, rng=_rng("weeks"))
    days = (
        DISCOVERY_LAST_NOTICE_DAY - timedelta(days=7),
        DISCOVERY_LAST_NOTICE_DAY,
        DISCOVERY_LAST_NOTICE_DAY + timedelta(days=1),
        DISCOVERY_LAST_NOTICE_DAY + timedelta(days=8),
    )
    placement = _placement(
        _payloads("weeks", positions, half_width=_WIDE_HALF_WIDTH, days=days),
        policy,
        min_sample_count=8,
    )
    axes = {axis.axis: axis for axis in placement.axes}
    week = axes[PlacementAxisName.NOTICE_WEEK]
    sides = {bucket.side for bucket in week.buckets}
    assert sides == {BundleSide.DISCOVERY, BundleSide.CONFIRMATION}
    assert all(bucket.side is not None for bucket in week.buckets)


def test_a_bundle_side_below_the_floor_withholds_the_week_axis(
    policy: StrategyBacktestPolicy,
) -> None:
    """L-12(vr M-1) — 한 쪽 전체가 0 보다 크면서 하한에 못 미치면 공고일 주 축을 싣지 않는다.

    ② 의 되풀이는 그 쪽에 더 합칠 묶음이 없어 하한에 이르지 못한다. 주 축을 그대로 실으면
    군 전체의 비율에 건수를 곱한 수에서 다른 쪽 주들의 같은 수를 빼 그 쪽 한 건의 후보별
    일치가 남는다 — 검증 레인이 산출물만으로 되살린 꼴이다. 두 쪽의 건수와 사유는 싣는다.

    통제군은 같은 판에서 확인 쪽만 하한 위로 올린 것이다 — 그때는 주 축이 두 쪽 다 실린다
    (걷기가 늘 일어나면 이 단언은 아무것도 말하지 않는다)."""
    floor = 8
    weeks = [
        DISCOVERY_LAST_NOTICE_DAY - timedelta(days=7 * step) for step in (4, 3, 2, 1)
    ]
    short = _week_blocks(weeks, block=10, confirmation=1)
    placement = _placement(
        _payloads(
            "short-side",
            _placed(
                CandidateName.HALF_SPLIT_UPPER_HEAVY,
                count=len(short),
                rng=_rng("short-side"),
            ),
            half_width=_WIDE_HALF_WIDTH,
            days=short,
        ),
        policy,
        min_sample_count=floor,
    )
    week = {axis.axis: axis for axis in placement.axes}[PlacementAxisName.NOTICE_WEEK]
    assert week.withheld is AxisWithholdReason.BUNDLE_SIDE_BELOW_FLOOR
    assert week.buckets == ()
    assert (placement.discovery_count, placement.confirmation_count) == (40, 1)
    assert all(
        bucket.side is None for axis in placement.axes for bucket in axis.buckets
    ), "쪽을 가진 묶음이 실리면 그 쪽의 값을 빼기로 낼 재료가 남는다"


def test_both_bundle_sides_above_the_floor_keep_the_week_axis(
    policy: StrategyBacktestPolicy,
) -> None:
    """위 단언의 통제군 — 확인 쪽이 하한을 넘으면 주 축이 두 쪽 다 실린다."""
    floor = 8
    weeks = [
        DISCOVERY_LAST_NOTICE_DAY - timedelta(days=7 * step) for step in (4, 3, 2, 1)
    ]
    whole = _week_blocks(weeks, block=10, confirmation=10)
    placement = _placement(
        _payloads(
            "whole-side",
            _placed(
                CandidateName.HALF_SPLIT_UPPER_HEAVY,
                count=len(whole),
                rng=_rng("whole-side"),
            ),
            half_width=_WIDE_HALF_WIDTH,
            days=whole,
        ),
        policy,
        min_sample_count=floor,
    )
    week = {axis.axis: axis for axis in placement.axes}[PlacementAxisName.NOTICE_WEEK]
    assert week.withheld is None
    assert {bucket.side for bucket in week.buckets} == set(BundleSide)


def test_a_short_discovery_side_withholds_the_week_axis_too(
    policy: StrategyBacktestPolicy,
) -> None:
    """L-24 — 걷기는 **두 쪽을 다** 본다. 확인 쪽만 보면 발견 쪽이 짧은 판이 그대로 실린다.

    위 두 판은 확인 쪽이 짧았다. 차분의 재료는 쪽을 가리지 않는다 — 짧은 쪽이 발견이어도
    다른 쪽의 주들을 빼면 그 쪽의 후보별 일치가 남는다."""
    floor = 8
    short = _week_blocks([DISCOVERY_LAST_NOTICE_DAY], block=1, confirmation=40)
    placement = _placement(
        _payloads(
            "short-discovery",
            _placed(
                CandidateName.HALF_SPLIT_UPPER_HEAVY,
                count=len(short),
                rng=_rng("short-discovery"),
            ),
            half_width=_WIDE_HALF_WIDTH,
            days=short,
        ),
        policy,
        min_sample_count=floor,
    )
    week = {axis.axis: axis for axis in placement.axes}[PlacementAxisName.NOTICE_WEEK]
    assert (placement.discovery_count, placement.confirmation_count) == (1, 40)
    assert week.withheld is AxisWithholdReason.BUNDLE_SIDE_BELOW_FLOOR
    assert week.buckets == ()


def test_a_side_of_exactly_the_floor_keeps_the_week_axis(
    policy: StrategyBacktestPolicy,
) -> None:
    """L-24 — 하한과 **꼭 같은** 쪽은 짧지 않다(② 의 되풀이가 그 쪽에서 이미 이뤘다).

    등호를 걷는 쪽으로 옮기면 이 판의 축이 사라진다 — 하한 이상을 「값을 실어도 되는 크기」로
    정한 계약과 어긋난다."""
    floor = 8
    weeks = [
        DISCOVERY_LAST_NOTICE_DAY - timedelta(days=7 * step) for step in (4, 3, 2, 1)
    ]
    exact = _week_blocks(weeks, block=2, confirmation=10)
    placement = _placement(
        _payloads(
            "exact-side",
            _placed(
                CandidateName.HALF_SPLIT_UPPER_HEAVY,
                count=len(exact),
                rng=_rng("exact-side"),
            ),
            half_width=_WIDE_HALF_WIDTH,
            days=exact,
        ),
        policy,
        min_sample_count=floor,
    )
    week = {axis.axis: axis for axis in placement.axes}[PlacementAxisName.NOTICE_WEEK]
    assert (placement.discovery_count, placement.confirmation_count) == (floor, 10)
    assert week.withheld is None
    assert {bucket.side for bucket in week.buckets} == set(BundleSide)


def _week_blocks(weeks: Sequence[date], *, block: int, confirmation: int) -> list[date]:
    """주마다 `block` 건씩 발견 쪽에 두고 확인 쪽에 `confirmation` 건을 둔 공고일 목록."""
    return [day for day in weeks for _ in range(block)] + [
        _CONFIRMATION_DAY
    ] * confirmation


def test_axis_members_flattens_both_sides() -> None:
    """두 쪽을 접은 결과가 한 줄로 펴져야 분할표의 행·열이 선다."""
    first = fold_buckets(_members([30, 25]), min_sample_count=20)
    second = fold_buckets(_members([30, 25]), min_sample_count=20)
    assert len(axis_members([first, second])) == 4


# ── Q-9 좁은 군의 어긋남 ──────────────────────────────────────────────────


def test_the_narrow_group_carries_misfit_counts_only(
    policy: StrategyBacktestPolicy,
) -> None:
    """Q-9 — 좁은 군에서만 나고, 값이 아니라 **수**만 낸다."""
    positions = np.concatenate(
        (
            _placed(CandidateName.UNIFORM, count=12, rng=_rng("misfit-a")),
            _placed(None, count=12, rng=_rng("misfit-b")),
        )
    )
    placement = _placement(
        _payloads("misfit", positions, half_width=_NARROW_HALF_WIDTH),
        policy,
        kind=GroupKind.NARROW,
    )
    misfits = placement.misfits
    assert misfits is not None
    assert misfits.notice_count > 0
    bands = (
        misfits.one_stray_rank_count,
        misfits.two_stray_rank_count,
        misfits.many_stray_rank_count,
    )
    assert sum(bands) == misfits.notice_count
    distances = (
        misfits.distance_near_price_count,
        misfits.distance_middle_price_count,
        misfits.distance_far_price_count,
    )
    assert sum(distances) > 0
    assert MISFIT_NEAR_FRACTION < MISFIT_FAR_FRACTION


def test_an_out_of_range_notice_is_a_misfit_with_no_stray_rank(
    policy: StrategyBacktestPolicy,
) -> None:
    """Q-9 — 띠 셋의 합이 건수보다 **작을 수 있다**(`MisfitSummary` 의 머리 문단).

    선언 범위 밖으로 나간 가격은 끝 칸으로 절단되어 제 칸이 되므로, 벗어난 순위가 하나도 없는
    채로 모집단에 든다(Q-1 의 정의가 범위 **안**인 것을 요구한다). 그 차이가 「범위 칸이 실제와
    다른 공고」다 — 위 test 의 판은 범위 안뿐이라 그 틈을 밟지 않는다."""
    edges = candidate_cell_edges(
        _grid_of(CandidateName.UNIFORM), bin_count=_RESERVE_PRICE_COUNT
    )
    centres = [
        (float(edges[rank]) + float(edges[rank + 1])) / 2.0
        for rank in range(_RESERVE_PRICE_COUNT)
    ]
    positions = np.asarray([centres] * 9)
    positions[:, -1] = 1.1
    placement = _placement(
        _payloads("out-of-range", positions, half_width=_NARROW_HALF_WIDTH),
        policy,
        kind=GroupKind.NARROW,
    )
    misfits = placement.misfits
    assert misfits is not None
    assert misfits.notice_count == len(positions)
    bands = (
        misfits.one_stray_rank_count,
        misfits.two_stray_rank_count,
        misfits.many_stray_rank_count,
    )
    assert sum(bands) < misfits.notice_count
    assert bands == (0, 0, 0)


def test_the_reference_reason_fills_exactly_when_the_distances_are_absent(
    policy: StrategyBacktestPolicy,
) -> None:
    """L-15 — 거리가 실리면 사유가 비고, 비면 사유가 찬다(둘 다 비는 칸이 없다).

    산출물만 읽는 쪽이 「하한에 못 미쳐 내지 않음」과 「정규화가 서지 않음」을 가려야 한다
    (완료 조건 2 의 「재지 못한 것은 사유와 함께」)."""
    days = (_DEFAULT_NOTICE_DAY, _CONFIRMATION_DAY)
    whole = _placement(
        _payloads(
            "reason-whole",
            _placed(CandidateName.UNIFORM, count=20, rng=_rng("reason-whole")),
            half_width=_WIDE_HALF_WIDTH,
            days=days,
        ),
        policy,
    )
    assert whole.references is not None
    assert whole.references_absent_reason is None
    one_sided = _placement(
        _payloads(
            "reason-one-sided",
            _placed(CandidateName.UNIFORM, count=20, rng=_rng("reason-one-sided")),
            half_width=_WIDE_HALF_WIDTH,
        ),
        policy,
    )
    assert one_sided.references is None
    assert (
        one_sided.references_absent_reason
        is ReferenceAbsenceReason.BUNDLE_SIDE_BELOW_FLOOR
    )
    below = _placement(
        _payloads(
            "reason-below",
            _placed(CandidateName.UNIFORM, count=4, rng=_rng("reason-below")),
            half_width=_WIDE_HALF_WIDTH,
        ),
        policy,
    )
    assert below.references is None
    assert below.references_absent_reason is ReferenceAbsenceReason.GROUP_BELOW_FLOOR


def test_a_degenerate_assessment_range_names_the_reason(
    policy: StrategyBacktestPolicy,
) -> None:
    """L-15 — 사정률의 정규화가 서지 않으면 그 사유를 싣는다.

    **승인이 그 꼴을 먼저 거른다**(`end <= begin` 이면 `RESERVE_PRICE_RANGE_ABSENT`) — 리뷰가
    든 「범위 폭 0 인 행이 승인을 지나면」은 전제가 틀렸고 아래 첫 단언이 그것을 고정한다.
    그래서 승인된 공고의 범위를 **직접 퇴화시켜** 재고, 사유 칸은 그 자리에 대한 방어로
    남는다(거동이 아니라 어휘의 완결성이다)."""
    flat = _payloads(
        "degenerate-raw",
        _placed(CandidateName.UNIFORM, count=4, rng=_rng("degenerate-raw")),
        half_width=0.0,
    )
    assert not admit_rows(_loaded(flat).rows, policy).admitted, (
        "승인이 퇴화한 범위를 들이면 이 test 의 전제가 바뀐다"
    )
    admitted = admit_rows(
        _loaded(
            _payloads(
                "degenerate",
                _placed(CandidateName.UNIFORM, count=20, rng=_rng("degenerate")),
                half_width=_WIDE_HALF_WIDTH,
                days=(_DEFAULT_NOTICE_DAY, _CONFIRMATION_DAY),
            )
        ).rows,
        policy,
    ).admitted
    flattened = tuple(
        dataclasses.replace(
            item,
            reserve_range_begin_rate=_WIDE_HALF_WIDTH,
            reserve_range_end_rate=_WIDE_HALF_WIDTH,
        )
        for item in admitted
    )
    placement = group_placement(
        group_input(
            GroupKind.WIDE, flattened, reserve_price_count=_RESERVE_PRICE_COUNT
        ),
        policy=policy,
        constants=_constants(),
    )
    assert placement.references is None
    assert (
        placement.references_absent_reason
        is ReferenceAbsenceReason.DEGENERATE_ASSESSMENT_RANGE
    )


def test_the_wide_group_carries_no_misfit_summary(
    policy: StrategyBacktestPolicy,
) -> None:
    """음성 대조 — 어긋남 요약은 넓은 군에 붙지 않는다(Q-9 는 좁은 군의 눈금이다)."""
    positions = _placed(None, count=20, rng=_rng("misfit-wide"))
    placement = _placement(
        _payloads("misfit-wide", positions, half_width=_WIDE_HALF_WIDTH), policy
    )
    assert placement.misfits is None
    assert placement.agencies is not None


# ── J-3 합성 눈금 ─────────────────────────────────────────────────────────


def test_the_synthetic_populations_are_the_thirteen_the_contract_named() -> None:
    assert len(population_names()) == 13
    assert set(population_names()) == set(PopulationName)


def test_each_synthetic_population_draws_from_its_own_stream() -> None:
    """L-8 — 같은 seed 로도 모집단마다 다른 흐름이다. 한 흐름을 이어 쓰면 앞 모집단의
    건수를 바꾸는 것만으로 뒤 모집단이 전부 달라진다."""

    def _built(names: Sequence[PopulationName]) -> dict[PopulationName, np.ndarray]:
        return {
            name: build_population(
                name,
                discovery_count=12,
                confirmation_count=12,
                bin_count=_RESERVE_PRICE_COUNT,
                draw_count=_DRAW_COUNT,
                seed=_SEED,
            ).discovery
            for name in names
        }

    forward = _built(population_names())
    backward = _built(tuple(reversed(population_names())))
    for name in population_names():
        assert np.array_equal(forward[name], backward[name]), name
    rows = [tuple(matrix.reshape(-1).tolist()) for matrix in forward.values()]
    assert len(set(rows)) == len(rows), "두 모집단이 같은 행렬이다 — 흐름이 겹친다"


def test_the_stream_is_named_by_the_population_not_by_its_position() -> None:
    """L-8 — 흐름의 재료는 **이름의 바이트**다(차례 번호가 아니다).

    차례에서 뽑으면 모집단을 하나 더하거나 차례를 고치는 것만으로 앞 모집단들의 행렬이 전부
    바뀐다. 그 꼴은 위 test 로는 보이지 않는다 — 닫힌 어휘의 차례에서 뽑으면 부르는 차례를
    뒤집어도 같은 번호가 나오고, 모집단마다 번호가 달라 서로 다른 행렬이 된다(vr M-4)."""
    for name in population_names():
        named = np.random.default_rng([_SEED, *name.encode("utf-8")])
        assert population_stream(name, seed=_SEED).random(4).tolist() == (
            named.random(4).tolist()
        ), name
    draws = {
        tuple(population_stream(name, seed=_SEED).random(2).tolist())
        for name in population_names()
    }
    assert len(draws) == len(population_names()), "이름이 달라도 같은 흐름이다"


@pytest.mark.parametrize(
    "name",
    [
        PopulationName.PURE_UNIFORM,
        PopulationName.PURE_HALF_SPLIT_LOWER_HEAVY,
        PopulationName.PURE_HALF_SPLIT_UPPER_HEAVY,
        PopulationName.PURE_UPPER_SPLIT_LOWER_HEAVY,
    ],
)
def test_a_pure_population_matches_its_own_candidate(name: PopulationName) -> None:
    """눈금이 눈금 노릇을 하는가 — 순수한 모집단은 제 격자에서 1 이다."""
    population = build_population(
        name,
        discovery_count=40,
        confirmation_count=40,
        bin_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        seed=_SEED,
    )
    matches = candidate_matches(
        position_frame(population.discovery), bin_count=_RESERVE_PRICE_COUNT
    )
    planted = next(
        grid.name for grid in CANDIDATE_GRIDS if grid.name.value in name.value
    )
    rates = {item.candidate: item.rate for item in candidate_rates(matches)}
    assert rates[planted] == 1.0


def test_the_measured_group_carries_a_calibration_row_for_every_population(
    policy: StrategyBacktestPolicy,
) -> None:
    """J-3 — 산출물은 모집단 열셋을 **같은 자리에** 싣는다(크기를 읽는 눈금이다)."""
    positions = _placed(CandidateName.UNIFORM, count=40, rng=_rng("calibration"))
    days = (_DEFAULT_NOTICE_DAY, _CONFIRMATION_DAY)
    placement = _placement(
        _payloads("calibration", positions, half_width=_WIDE_HALF_WIDTH, days=days),
        policy,
    )
    assert tuple(item.population for item in placement.calibration) == (
        population_names()
    )
    assert all(item.position_tolerance == 0.0 for item in placement.calibration)


def test_a_changed_population_reads_a_lower_confirmation_rate_than_a_pure_one(
    policy: StrategyBacktestPolicy,
) -> None:
    """J-3 의 「바뀐 것」이 Q-6 의 눈금을 만든다 — 발견 묶음에서 읽은 격자가 확인 묶음을
    덜 받아들인다."""
    rows = {item.population: item for item in _calibration_of(policy, "changed")}
    pure = rows[PopulationName.PURE_HALF_SPLIT_LOWER_HEAVY]
    changed = rows[PopulationName.CHANGED_LOWER_HEAVY_TO_UPPER_HEAVY]
    assert changed.read_grid.confirmation_rate < pure.read_grid.confirmation_rate
    assert pure.read_grid.discovery_rate == 1.0, (
        "발견 묶음은 자기 분위수로 읽은 격자에 들어야 한다 — 1 이 아니면 읽기가 헛돈다"
    )


_MIXED_POPULATIONS: Final[dict[PopulationName, tuple[CandidateName, CandidateName]]] = {
    PopulationName.MIXED_LOWER_HEAVY_AND_UNIFORM: (
        CandidateName.HALF_SPLIT_LOWER_HEAVY,
        CandidateName.UNIFORM,
    ),
    PopulationName.MIXED_LOWER_HEAVY_AND_UPPER_HEAVY: (
        CandidateName.HALF_SPLIT_LOWER_HEAVY,
        CandidateName.HALF_SPLIT_UPPER_HEAVY,
    ),
    PopulationName.MIXED_LOWER_HEAVY_AND_UPPER_SPLIT: (
        CandidateName.HALF_SPLIT_LOWER_HEAVY,
        CandidateName.UPPER_SPLIT_LOWER_HEAVY,
    ),
}
"""이름이 두 격자를 말하는 모집단 — 계약이 고정한 짝이다(J-3)."""

_CHANGED_POPULATIONS: Final[
    dict[PopulationName, tuple[CandidateName, CandidateName]]
] = {
    PopulationName.CHANGED_LOWER_HEAVY_TO_UNIFORM: (
        CandidateName.HALF_SPLIT_LOWER_HEAVY,
        CandidateName.UNIFORM,
    ),
    PopulationName.CHANGED_LOWER_HEAVY_TO_UPPER_HEAVY: (
        CandidateName.HALF_SPLIT_LOWER_HEAVY,
        CandidateName.HALF_SPLIT_UPPER_HEAVY,
    ),
    PopulationName.CHANGED_LOWER_HEAVY_TO_UPPER_SPLIT: (
        CandidateName.HALF_SPLIT_LOWER_HEAVY,
        CandidateName.UPPER_SPLIT_LOWER_HEAVY,
    ),
}
"""「바뀐 것」 셋 — `(발견 쪽 격자, 확인 쪽 격자)`."""


def _built(name: PopulationName, *, count: int = 24) -> SyntheticPopulation:
    return build_population(
        name,
        discovery_count=count,
        confirmation_count=count,
        bin_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        seed=_SEED,
    )


def _grid_rates(positions: np.ndarray) -> dict[CandidateName, float]:
    matches = candidate_matches(
        position_frame(positions), bin_count=_RESERVE_PRICE_COUNT
    )
    return {item.candidate: item.rate for item in candidate_rates(matches)}


@pytest.mark.parametrize(("name", "sources"), sorted(_MIXED_POPULATIONS.items()))
def test_a_mixed_population_draws_from_both_grids_its_name_says(
    name: PopulationName, sources: tuple[CandidateName, CandidateName]
) -> None:
    """J-3 — 섞인 모집단은 **이름이 말하는 두 격자**에서 반씩 나온다.

    갈래 하나를 다른 격자로 바꿔도 「섞였다」는 사실은 그대로라, 비율을 격자마다 보지 않으면
    보이지 않는다 — 보고서는 이 눈금으로 실제 군의 섞임을 읽는다."""
    rates = _grid_rates(_built(name).discovery)
    for source in sources:
        assert rates[source] >= HALF_SHARE, (name, source, rates)


@pytest.mark.parametrize(("name", "sources"), sorted(_CHANGED_POPULATIONS.items()))
def test_a_changed_population_changes_its_confirmation_bundle(
    name: PopulationName, sources: tuple[CandidateName, CandidateName]
) -> None:
    """J-3 — 「바뀐 것」은 확인 묶음의 격자가 **다르다**.

    확인 쪽을 발견 쪽과 같게 두면 이 눈금이 「순수」와 같아지고, 보고서는 바뀜의 크기를 0 으로
    읽는다(그때도 Q-6 의 두 비율은 그럴듯하게 나온다)."""
    population = _built(name)
    discovery_source, confirmation_source = sources
    assert _grid_rates(population.discovery)[discovery_source] == 1.0
    confirmation = _grid_rates(population.confirmation)
    assert confirmation[confirmation_source] == 1.0
    assert confirmation[discovery_source] < 1.0, (
        "확인 묶음이 발견 쪽 격자에도 전부 맞는다 — 두 격자가 가까워 이 판이 바뀜을 못 가른다"
    )


_MOSTLY_POPULATIONS: Final[dict[PopulationName, CandidateName]] = {
    PopulationName.MOSTLY_UNIFORM_WITH_UNSTRATIFIED: CandidateName.UNIFORM,
    PopulationName.MOSTLY_LOWER_HEAVY_WITH_UNSTRATIFIED: (
        CandidateName.HALF_SPLIT_LOWER_HEAVY
    ),
}
"""94% 가 한 격자이고 나머지가 층이 없는 모집단 — 이름이 말하는 그 격자다(J-3)."""


@pytest.mark.parametrize(("name", "major"), sorted(_MOSTLY_POPULATIONS.items()))
def test_a_mostly_population_carries_the_contract_share(
    name: PopulationName, major: CandidateName
) -> None:
    """L-24 · J-3 — 「거의」는 계약의 몫(94%)이다. 몫을 바꾸면 이 눈금이 다른 섞임을 말한다.

    건수를 몫이 정수로 떨어지는 50 으로 잡아 비율이 몫과 **글자까지** 같다 — 그래야 몫을
    옮기는 변이가 어림 안에 숨지 않는다.

    **두 묶음을 다** 본다(L-27) — 발견 쪽만 보면 확인 쪽의 몫만 바꾸는 변이가 초록이고, 그때
    Q-6 · Q-7 의 눈금이 다른 섞임을 말한다."""
    population = _built(name, count=50)
    for side, positions in (
        (BundleSide.DISCOVERY, population.discovery),
        (BundleSide.CONFIRMATION, population.confirmation),
    ):
        rates = _grid_rates(positions)
        assert rates[major] == MIXTURE_MAJOR_SHARE, (name, side, rates)


def test_the_calibration_reference_reads_the_discovery_bundle(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """L-24 · J-3 ㉢ — 눈금의 조합 기준은 **발견 묶음**에서 나온다.

    확인 묶음에서 내면 관측이 제 조합과 맞대어져 바뀜의 크기가 줄고, 보고서는 실제 군의
    바뀜을 그 눈금으로 읽는다. 같은 판에서 두 기준이 다른 값을 낸다는 것을 함께 잰다."""
    _, placement = wiring
    name = PopulationName.CHANGED_LOWER_HEAVY_TO_UPPER_HEAVY
    row = next(item for item in placement.calibration if item.population == name)
    population = build_population(
        name,
        discovery_count=row.discovery_count,
        confirmation_count=row.confirmation_count,
        bin_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        seed=_SEED,
    )
    from_discovery = reference_distance(
        population.confirmation_ratios,
        combination_reference_sample(population.discovery, draw_count=_DRAW_COUNT),
        kind=ReferenceKind.DISCOVERY_COMBINATIONS,
        candidate=None,
    )
    from_confirmation = reference_distance(
        population.confirmation_ratios,
        combination_reference_sample(population.confirmation, draw_count=_DRAW_COUNT),
        kind=ReferenceKind.DISCOVERY_COMBINATIONS,
        candidate=None,
    )
    assert row.combination_reference == from_discovery
    assert from_discovery != from_confirmation, (
        "두 묶음이 같은 값을 내면 이 판은 어느 묶음을 읽는지 가르지 못한다"
    )


def test_the_synthetic_draw_takes_ranks_from_the_whole_notice() -> None:
    """L-24 · J-3 — 합성 모집단의 `u` 도 **칸 전체**에서 뽑는다(앞 넷이 아니다).

    행마다 독립으로 뽑으므로 가짓수로는 가르지 못한다 — 가르는 것은 자리다. 순위가 오름차순
    이라 앞 넷만 고르면 평균이 아래로 몰린다."""
    population = _built(PopulationName.PURE_UNIFORM, count=40)
    confirmation = population.confirmation
    assert bool(np.all(np.diff(confirmation, axis=1) > 0)), (
        "한 공고 안의 위치가 오름차순이 아니면 앞 넷이 가장 낮은 넷이 아니다"
    )
    whole = float(confirmation.mean())
    lowest = float(confirmation[:, :_DRAW_COUNT].mean())
    observed = float(population.confirmation_ratios.mean())
    assert abs(observed - whole) < abs(lowest - whole) / 4.0


def _calibration_of(policy: StrategyBacktestPolicy, label: str) -> Sequence[Any]:
    positions = _placed(CandidateName.UNIFORM, count=40, rng=_rng(label))
    days = (_DEFAULT_NOTICE_DAY, _CONFIRMATION_DAY)
    placement = _placement(
        _payloads(label, positions, half_width=_WIDE_HALF_WIDTH, days=days), policy
    )
    return placement.calibration


# ── L-19 군 집계의 배선 ────────────────────────────────────────────────────

_WIRING_BLOCKS: Final[tuple[tuple[int, int], ...]] = (
    (13, -28),
    (12, -21),
    (10, 7),
    (9, 14),
)
"""(건수, 가름 날로부터의 날 수) — 발견 쪽 둘 · 확인 쪽 둘.

날이 네 주 떨어져 있어야 **개찰일의 주**(공고일 2 주 뒤)가 다른 블록의 공고일 주와 겹치지
않는다 — 겹치면 주 축을 개찰일에 거는 변이가 같은 표지를 내 보이지 않는다.

가장 작은 묶음이 9 인 사유: 8(하한)이면 J-2 ③ 의 경계를 바꾸는 변이가 이 판의 축까지 걷어
두 test 가 엉킨다(축 전체에서 묶음 하나를 뺀 짝의 대칭차가 그 묶음의 크기다)."""


def _wiring_days() -> list[date]:
    return [
        DISCOVERY_LAST_NOTICE_DAY + timedelta(days=offset)
        for count, offset in _WIRING_BLOCKS
        for _ in range(count)
    ]


def _wiring_payloads() -> list[dict[str, Any]]:
    """발견과 확인의 **배치가 다른** 넓은 군 하나 — 배선을 재는 판이다(L-19 · vr M-3).

    - 발견 쪽은 균등 격자에 칸마다 하나, 확인 쪽은 층화 없이 → Q-6 의 두 비율이 크게 다르다.
    - 두 쪽의 건수가 다르다(25 · 19) → J-3 이 두 건수를 뒤바꾸면 보인다.
    - 쪽마다 주가 둘이고 개찰일은 공고일 2 주 뒤다 → 주 축을 개찰일에 걸면 표지가 달라진다.
    """
    days = _wiring_days()
    discovery = sum(count for count, offset in _WIRING_BLOCKS if offset < 0)
    positions = np.concatenate(
        (
            _placed(
                CandidateName.UNIFORM, count=discovery, rng=_rng("wiring-discovery")
            ),
            _placed(None, count=len(days) - discovery, rng=_rng("wiring-confirmation")),
        )
    )
    return _payloads(
        "wiring",
        positions,
        half_width=_WIDE_HALF_WIDTH,
        divisions=[_DIVISIONS[index % len(_DIVISIONS)] for index in range(len(days))],
        days=days,
    )


@pytest.fixture(scope="module")
def wiring(policy: StrategyBacktestPolicy) -> tuple[GroupInput, GroupPlacement]:
    """그 군을 **통째로** 한 번 잰다 — 배선 test 들이 같은 산출물을 읽는다."""
    group = _group(_wiring_payloads(), policy)
    return group, group_placement(group, policy=policy, constants=_constants())


def test_the_read_grid_reads_its_boundaries_from_the_discovery_bundle(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """Q-6 — 격자는 **발견 묶음**에서 읽는다. 군 전체에서 읽으면 확인 쪽이 자기 격자로
    자기를 재게 되어 두 비율의 차가 줄어든다."""
    group, placement = wiring
    assert placement.read_grid is not None
    discovery = group.positions[group.discovery]
    assert placement.read_grid.boundaries == tuple(
        published(float(value))
        for value in cell_boundaries(discovery, bin_count=_RESERVE_PRICE_COUNT)
    )
    assert placement.read_grid.boundaries != tuple(
        published(float(value))
        for value in cell_boundaries(group.positions, bin_count=_RESERVE_PRICE_COUNT)
    ), "두 경계가 같다 — 이 판이 격자의 출처를 가르지 못한다"


def test_the_two_read_rates_are_not_swapped(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """Q-6 — 발견 쪽 비율과 확인 쪽 비율을 뒤바꾸면 보인다.

    이 판은 발견 쪽만 격자에 맞게 지었으므로 두 값이 양 끝에 선다. 같은 함수를 test 에서 다시
    부르면 안쪽에서 뒤바뀐 꼴은 함께 뒤바뀌므로, **어느 쪽이 높은가**를 따로 단언한다."""
    group, placement = wiring
    assert placement.read_grid is not None
    expected = read_grid(
        boundaries=cell_boundaries(
            group.positions[group.discovery], bin_count=_RESERVE_PRICE_COUNT
        ),
        discovery=group.frame.rows(group.discovery),
        confirmation=group.frame.rows(~group.discovery),
    )
    assert (
        placement.read_grid.discovery_rate,
        placement.read_grid.confirmation_rate,
    ) == (expected.discovery_rate, expected.confirmation_rate)
    assert placement.read_grid.discovery_rate > 0.5
    assert placement.read_grid.confirmation_rate < 0.5


def test_the_reference_observation_comes_from_the_confirmation_bundle(
    wiring: tuple[GroupInput, GroupPlacement], policy: StrategyBacktestPolicy
) -> None:
    """Q-7 — 관측 `u` 는 **확인 묶음**의 것이다(㉠ 과의 거리로 잰다).

    평균의 차가 `관측 빼기 기준` 이라는 것도 함께 단언한다 — 부호를 뒤집는 변이는 같은 함수를
    다시 부르는 비교로는 보이지 않으므로, 두 평균의 대소로 따로 잰다."""
    group, placement = wiring
    assert placement.references is not None
    bundles = {
        side: tuple(
            item
            for item, flag in zip(group.priced, group.discovery, strict=True)
            if bool(flag) is wanted
        )
        for side, wanted in (
            (BundleSide.DISCOVERY, True),
            (BundleSide.CONFIRMATION, False),
        )
    }
    observed = normalized_assessment_ratios(bundles[BundleSide.CONFIRMATION])
    assert isinstance(observed, np.ndarray)
    current = institutional_reference_sample(policy, _SEED)
    found = next(
        item for item in placement.references if item.reference is ReferenceKind.CURRENT
    )
    assert found == reference_distance(
        observed, current, kind=ReferenceKind.CURRENT, candidate=None
    )
    from_discovery = normalized_assessment_ratios(bundles[BundleSide.DISCOVERY])
    assert isinstance(from_discovery, np.ndarray)
    assert found != reference_distance(
        from_discovery, current, kind=ReferenceKind.CURRENT, candidate=None
    ), "두 묶음의 관측이 같은 값을 낸다 — 이 판이 묶음을 가르지 못한다"
    assert (found.mean_difference > 0.0) is (
        float(observed.mean()) > float(current.mean())
    )
    assert found.mean_difference != 0.0


def test_the_combination_reference_comes_from_the_discovery_bundle(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """Q-7 ㉢ — 조합 기준의 재료는 **발견 묶음의 가격**이다. 확인 묶음에서 뽑으면 자기와 자기를
    견주게 되어 거리가 늘 작게 나온다."""
    group, placement = wiring
    assert placement.references is not None
    found = next(
        item
        for item in placement.references
        if item.reference is ReferenceKind.DISCOVERY_COMBINATIONS
    )
    observed = normalized_assessment_ratios(
        tuple(
            item
            for item, flag in zip(group.priced, group.discovery, strict=True)
            if not flag
        )
    )
    assert isinstance(observed, np.ndarray)
    assert found == reference_distance(
        observed,
        combination_reference_sample(
            group.positions[group.discovery], draw_count=_DRAW_COUNT
        ),
        kind=ReferenceKind.DISCOVERY_COMBINATIONS,
        candidate=None,
    )
    assert found != reference_distance(
        observed,
        combination_reference_sample(
            group.positions[~group.discovery], draw_count=_DRAW_COUNT
        ),
        kind=ReferenceKind.DISCOVERY_COMBINATIONS,
        candidate=None,
    ), "두 묶음의 조합 기준이 같다 — 이 판이 재료를 가르지 못한다"


def test_the_candidate_reference_draws_across_the_whole_grid() -> None:
    """Q-7 ㉡ — 추첨은 칸 **전체**에서 번호를 뽑는다(앞 넷이 아니다).

    행마다 칸 안의 가격이 따로 뽑히므로 「늘 앞 넷」도 행마다 다른 평균을 낸다 — 가짓수로는
    가르지 못한다. 가르는 것은 **자리**다: 전체에서 뽑으면 평균이 격자의 복판에 서고, 앞 넷만
    뽑으면 앞 넷의 복판에 선다. 문턱은 절대값이 아니라 그 두 자리의 거리로 든다."""
    grid = _grid_of(CandidateName.UNIFORM)
    sample = candidate_reference_sample(
        grid,
        bin_count=_RESERVE_PRICE_COUNT,
        draw_count=_DRAW_COUNT,
        count=256,
        seed=_SEED,
    )
    edges = candidate_cell_edges(grid, bin_count=_RESERVE_PRICE_COUNT)
    centres = (edges[:-1] + edges[1:]) / 2.0
    whole = float(centres.mean())
    lowest = float(centres[:_DRAW_COUNT].mean())
    assert abs(float(sample.mean()) - whole) < abs(lowest - whole) / 4.0
    assert np.unique(sample).size == sample.size, "행마다 따로 뽑는다"


def test_the_week_axis_is_labelled_by_the_notice_week(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """Q-8 — 주 축은 **공고일**의 주다(16G 의 개찰일 축과 다른 축이다).

    이 판의 개찰일은 공고일 2 주 뒤라 두 축의 표지가 겹치지 않는다."""
    group, placement = wiring
    axis = next(
        item for item in placement.axes if item.axis is PlacementAxisName.NOTICE_WEEK
    )
    assert axis.withheld is None
    labels = {bucket.value for bucket in axis.buckets}
    assert labels == {iso_week_label(day) for day in _wiring_days()}
    assert labels.isdisjoint(
        {iso_week_label(item.opened_on) for item in group.priced}
    ), "개찰일의 주가 공고일의 주와 같아 이 판이 두 축을 가르지 못한다"
    assert {(bucket.side, bucket.notice_count) for bucket in axis.buckets} == {
        (
            BundleSide.DISCOVERY if offset < 0 else BundleSide.CONFIRMATION,
            count,
        )
        for count, offset in _WIRING_BLOCKS
    }


def test_the_division_axis_covers_the_group_once(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """Q-8 — 업무구분 축은 군을 한 번 덮는다(쪽마다 나누지 않는다 — 나누는 것은 주 축이다)."""
    _, placement = wiring
    axis = next(
        item
        for item in placement.axes
        if item.axis is PlacementAxisName.BUSINESS_DIVISION
    )
    assert axis.withheld is None, (
        "이 판에서 업무구분 축이 걷혔다 — 묶음 크기를 J-2 ③ 의 하한 위로 두어야 한다"
    )
    assert sum(bucket.notice_count for bucket in axis.buckets) == len(_wiring_days())
    assert {bucket.side for bucket in axis.buckets} == {None}


def test_the_calibration_counts_follow_the_two_bundles(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """J-3 — 눈금의 두 건수는 그 군의 두 묶음 건수다(뒤바꾸면 보인다 — 이 판은 25 와 19 다)."""
    group, placement = wiring
    discovery = int(group.discovery.sum())
    confirmation = int((~group.discovery).sum())
    assert discovery != confirmation, "두 건수가 같으면 뒤바꿈이 보이지 않는다"
    assert {
        (row.discovery_count, row.confirmation_count) for row in placement.calibration
    } == {(discovery, confirmation)}


def test_the_rank_standard_deviation_uses_the_sample_degrees_of_freedom(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """Q-2 — 표준편차의 자유도는 `n` 에서 하나 뺀 수다(표본이지 모집단이 아니다)."""
    group, placement = wiring
    assert placement.rank_positions is not None
    column = group.positions[:, 0]
    assert placement.rank_positions[0].standard_deviation == published(
        float(column.std(ddof=1))
    )
    assert published(float(column.std(ddof=0))) != published(float(column.std(ddof=1)))


def test_the_bucket_overlap_is_the_minimum_of_the_fourteen(
    wiring: tuple[GroupInput, GroupPlacement],
) -> None:
    """Q-8 — 묶음이 싣는 겹침은 열넷의 **최솟값**이다(최댓값으로 바꾸면 보인다).

    묶음의 행은 산출물에 없으므로 공고의 공고일에서 되찾는다 — 스냅숏이 행을 키 차례로 들여
    적재 차례가 넣은 차례와 다르다(블록 차례로 자르면 다른 공고를 센다)."""
    group, placement = wiring
    axis = next(
        item for item in placement.axes if item.axis is PlacementAxisName.NOTICE_WEEK
    )
    spread: list[tuple[float, float]] = []
    for count, offset in _WIRING_BLOCKS:
        label = iso_week_label(DISCOVERY_LAST_NOTICE_DAY + timedelta(days=offset))
        bucket = next(item for item in axis.buckets if item.value == label)
        rows = [
            index
            for index, item in enumerate(group.priced)
            if iso_week_label(item.noticed_on) == label
        ]
        overlap = neighbour_overlap(group.positions[rows])
        assert bucket.notice_count == count == len(rows)
        assert bucket.minimum_neighbour_overlap == min(overlap)
        spread.append((min(overlap), max(overlap)))
    assert any(low != high for low, high in spread), (
        "어느 묶음에서도 열넷이 갈리지 않는다 — 최솟값과 최댓값이 같은 판이다"
    )


# ── Q-8 ④ 기관 띠의 경계 ───────────────────────────────────────────────────


def test_the_agency_bands_include_the_rates_on_their_boundaries() -> None:
    """Q-8 ④ — 띠는 양 끝을 **품는다**(0.9 이상 · 0.1 이하).

    경계를 초과 · 미만으로 바꾸면 이 판에서 양 끝의 수가 하나씩 준다. 비율이 정확히 경계인
    기관을 두려면 건수가 그 분모여야 하므로, 기관마다 문턱만큼의 공고를 둔다."""
    high_hits = round(AGENCY_HIGH_RATE * AGENCY_NOTICE_FLOOR)
    low_hits = round(AGENCY_LOW_RATE * AGENCY_NOTICE_FLOOR)
    codes: list[str] = []
    row = np.zeros(AGENCY_COUNT_FLOOR * AGENCY_NOTICE_FLOOR, dtype=bool)
    for index in range(AGENCY_COUNT_FLOOR):
        start = index * AGENCY_NOTICE_FLOOR
        codes.extend([f"A{index:04d}"] * AGENCY_NOTICE_FLOOR)
        hits = (
            high_hits
            if index == 0
            else low_hits
            if index == 1
            else AGENCY_NOTICE_FLOOR // 2
        )
        row[start : start + hits] = True
    matches = np.asarray([row] * len(CANDIDATE_GRIDS))
    spread = agency_spread(codes, matches=matches)
    assert spread.qualifying_agency_count == AGENCY_COUNT_FLOOR
    assert high_hits / AGENCY_NOTICE_FLOOR == AGENCY_HIGH_RATE
    assert low_hits / AGENCY_NOTICE_FLOOR == AGENCY_LOW_RATE
    for split in spread.candidates:
        assert (split.high_count, split.low_count) == (1, 1), split


# ── J-2 ② ③ 하한과 같은 수 ────────────────────────────────────────────────


def test_a_bucket_of_exactly_the_floor_is_kept() -> None:
    """② — 하한과 **같은 수**의 묶음은 접지 않는다(「이상」이다).

    접는 쪽이 「초과」가 되면 하한에 꼭 맞는 묶음들이 통째로 「그 밖」이 되어, 값을 내야 할
    묶음이 건수만 내게 된다."""
    folded = fold_buckets(_members([8, 8]), min_sample_count=8)
    assert [len(item.rows) for item in folded.kept] == [8, 8]
    assert folded.other is None
    assert folded.folded_bucket_count == 0


def test_a_table_too_wide_to_count_withholds_the_axis() -> None:
    """③ — 짝을 **전부** 셀 수 없으면 줄이지 않고 그 사실을 낸다(L-9 · 계약 갱신 L-13).

    이 표본의 묶음 수로는 상한에 한참 못 미치므로(공고주 일곱 + 업무구분 둘) 상한이 걸리는
    자리는 분할표를 직접 만들어 잰다. 산출물을 내지 않는 쪽은 CLI test 가 진다."""
    wide = np.zeros((9, 9), dtype=np.int64)
    assert (
        subset_pair_verdict(wide, min_sample_count=8)
        is AxisWithholdReason.SUBSET_PAIR_LIMIT_EXCEEDED
    )
    assert subset_pair_verdict(wide[:8, :8], min_sample_count=8) is None, (
        "상한 바로 아래 꼴도 걷히면 이 판은 상한이 아니라 다른 것을 잰다"
    )


def test_a_symmetric_difference_of_exactly_the_floor_keeps_the_axis() -> None:
    """③ — 대칭차가 하한과 **같은 수**면 걷지 않는다(「하한보다 작은」 짝만 걷는다).

    그 경계가 「이하」가 되면 이 판에서 축이 걷힌다. 짝은 (한 묶음, 빈 묶음)이고 대칭차는 그
    묶음의 크기다 — 그래서 하한과 같은 크기의 묶음 하나가 경계를 올라탄다."""
    table = np.asarray([[8, 0], [0, 20]], dtype=np.int64)
    assert subset_pair_verdict(table, min_sample_count=8) is None
    assert (
        subset_pair_verdict(table, min_sample_count=9)
        is AxisWithholdReason.SYMMETRIC_DIFFERENCE
    )


# ── Q-9 띠와 넓힌 규칙 ─────────────────────────────────────────────────────


def test_the_misfit_distance_bands_split_at_the_contract_fractions() -> None:
    """Q-9 — 거리 띠 셋은 계약의 두 몫으로 갈린다. 띠마다 안쪽 값 하나로 가른다.

    경계값 자체는 다음 test 가 잰다(이 칸 수에서는 거리가 두 몫과 정확히 같은 위치가 없다)."""
    own = np.arange(_RESERVE_PRICE_COUNT) / float(_RESERVE_PRICE_COUNT)
    positions = own + 0.5 / float(_RESERVE_PRICE_COUNT)
    for rank, distance in (
        (1, MISFIT_NEAR_FRACTION / 2.0),
        (2, (MISFIT_NEAR_FRACTION + MISFIT_FAR_FRACTION) / 2.0),
        (3, MISFIT_FAR_FRACTION * 2.0),
    ):
        positions[rank] = own[rank] - distance
    summary = narrow_misfits(
        positions[None, :],
        fitted=np.zeros(1, dtype=bool),
        widened_match=np.zeros(1, dtype=bool),
        other_candidate_match=np.zeros(1, dtype=bool),
        bin_count=_RESERVE_PRICE_COUNT,
    )
    assert summary.notice_count == 1
    assert summary.many_stray_rank_count == 1
    assert (
        summary.distance_near_price_count,
        summary.distance_middle_price_count,
        summary.distance_far_price_count,
    ) == (1, 1, 1)


def test_a_distance_exactly_at_the_near_edge_is_near() -> None:
    """Q-9 — 가까운 띠는 몫 **이하**다(미만이 아니다).

    거리는 「제 칸의 가까운 끝 빼기 위치」라 몫과 정확히 같은 거리를 내려면 그 뺄셈이 자리를
    잃지 않아야 한다. 칸 125 의 순위 1 이 그런 자리다 — 측정이 쓰는 칸 수에서는 없어서, 이
    경계만 다른 칸 수로 잰다(술어는 칸 수를 모른다)."""
    bin_count = 125
    own = np.arange(bin_count) / float(bin_count)
    positions = own + 0.5 / float(bin_count)
    positions[1] = own[1] - MISFIT_NEAR_FRACTION
    assert own[1] - positions[1] == MISFIT_NEAR_FRACTION, (
        "이 자리가 부동소수에서 정확하지 않으면 이 판은 경계를 재지 않는다"
    )
    summary = narrow_misfits(
        positions[None, :],
        fitted=np.zeros(1, dtype=bool),
        widened_match=np.zeros(1, dtype=bool),
        other_candidate_match=np.zeros(1, dtype=bool),
        bin_count=bin_count,
    )
    assert summary.one_stray_rank_count == 1
    assert (
        summary.distance_near_price_count,
        summary.distance_middle_price_count,
        summary.distance_far_price_count,
    ) == (1, 0, 0)


def test_a_distance_exactly_at_the_far_edge_is_middle() -> None:
    """L-24 · Q-9 — 가운데 띠는 먼 몫 **이하**다(가까운 띠와 같은 꼴이다).

    칸 50 의 순위 1 이 그 뺄셈에서 자리를 잃지 않는 자리다 — 측정이 쓰는 칸 수에는 그런
    자리가 없어 이 경계만 다른 칸 수로 잰다(술어는 칸 수를 모른다)."""
    bin_count = 50
    own = np.arange(bin_count) / float(bin_count)
    positions = own + 0.5 / float(bin_count)
    positions[1] = own[1] - MISFIT_FAR_FRACTION
    assert own[1] - positions[1] == MISFIT_FAR_FRACTION, (
        "이 자리가 부동소수에서 정확하지 않으면 이 판은 경계를 재지 않는다"
    )
    summary = narrow_misfits(
        positions[None, :],
        fitted=np.zeros(1, dtype=bool),
        widened_match=np.zeros(1, dtype=bool),
        other_candidate_match=np.zeros(1, dtype=bool),
        bin_count=bin_count,
    )
    assert summary.one_stray_rank_count == 1
    assert (
        summary.distance_near_price_count,
        summary.distance_middle_price_count,
        summary.distance_far_price_count,
    ) == (0, 1, 0)


def test_the_widened_and_other_candidate_counts_see_only_the_misfits() -> None:
    """Q-9 — 넓힌 규칙에 맞는 수와 다른 후보에 맞는 수는 **그 모집단 안에서** 센다.

    군 전체에서 세면 맞는 공고까지 들어와 두 수가 모집단보다 커진다."""
    summary = narrow_misfits(
        np.full((3, _RESERVE_PRICE_COUNT), 0.5),
        fitted=np.asarray([True, False, False]),
        widened_match=np.asarray([True, True, False]),
        other_candidate_match=np.asarray([True, False, True]),
        bin_count=_RESERVE_PRICE_COUNT,
    )
    assert summary.notice_count == 2
    assert summary.widened_match_count == 1
    assert summary.other_candidate_match_count == 1


def _uniform_only_misfit_prices() -> list[int]:
    """㉮ 에만 맞으면서 Q-1 의 정의로는 **맞지 않는** 가격 열다섯(원 단위).

    - 순위 2 는 제 칸의 아래 끝보다 1 원 아래다 → 1 원 규칙으로 ㉮ 에는 맞고, 절단은 앞 칸을
      돌려주므로 「구간마다 하나」가 아니다(Q-9 의 모집단에 든다).
    - 순위 0 은 0.065, 순위 1 은 0.07 — ㉮ 의 칸 안이지만 ㉯ · ㉱ 의 첫 칸(0.0625 까지)과
      ㉰ 의 첫 칸(0.0714 까지)을 각각 벗어난다. 네 격자의 칸 끝이 가까워, 끝에 붙이는 것만으로는
      다른 후보에도 전부 맞는다.
    - 나머지는 ㉮ 의 칸 가운데다."""
    low = _BASE_AMOUNT * (1.0 - _NARROW_HALF_WIDTH)
    span = _BASE_AMOUNT * 2.0 * _NARROW_HALF_WIDTH
    edges = candidate_cell_edges(
        _grid_of(CandidateName.UNIFORM), bin_count=_RESERVE_PRICE_COUNT
    )
    middles = [
        (float(edges[rank]) + float(edges[rank + 1])) / 2.0
        for rank in range(_RESERVE_PRICE_COUNT)
    ]
    prices = [int(low + span * value) for value in [0.065, 0.07, *middles[2:]]]
    prices[2] = ceil(low + span * float(edges[2])) - 1
    return prices


def test_the_other_candidate_count_excludes_the_widened_candidate(
    policy: StrategyBacktestPolicy,
) -> None:
    """Q-9 — 「다른 후보」에 ㉮(균등)는 들지 않는다 — 그것이 넓힌 규칙으로 세는 쪽이다.

    이 판의 공고는 ㉮ 에만 맞고 모집단에 든다. ㉮ 를 「다른 후보」에 넣으면 그 수가 0 에서
    모집단 전체로 뛴다."""
    prices = _uniform_only_misfit_prices()
    low = _BASE_AMOUNT * (1.0 - _NARROW_HALF_WIDTH)
    span = _BASE_AMOUNT * 2.0 * _NARROW_HALF_WIDTH
    positions = np.asarray([[(float(value) - low) / span for value in prices]] * 12)
    payloads = _payloads("misfit-edge", positions, half_width=_NARROW_HALF_WIDTH)
    for payload in payloads:
        payload["outcome"]["reserve_prices"] = list(prices)
    placement = _placement(payloads, policy, kind=GroupKind.NARROW)
    assert placement.misfits is not None
    assert _rate(placement, CandidateName.UNIFORM) == 1.0, (
        "㉮ 에 맞지 않으면 넓힌 규칙의 수를 재는 판이 아니다"
    )
    assert placement.misfits.notice_count == len(payloads)
    assert placement.misfits.one_stray_rank_count == len(payloads)
    assert placement.misfits.widened_match_count == len(payloads)
    assert placement.misfits.other_candidate_match_count == 0


# ── 출력의 모양 ───────────────────────────────────────────────────────────


def _flattened(annotation: object) -> list[object]:
    """annotation 과 그 안의 인자 전부 — `tuple[X, ...] | None` 같은 꼴을 풀어 놓는다."""
    found = [annotation]
    for argument in get_args(annotation):
        found.extend(_flattened(argument))
    return found


def _nested_records(annotation: object) -> list[type]:
    """annotation 에서 **실제 dataclass 타입**을 꺼낸다(L-17).

    앞 판은 `RECORD_TYPES` 가운데 이름이 annotation 의 문자열에 든 것을 골랐다. 그래서 둘이
    샜다 — 등재하지 않은 레코드는 애초에 찾아지지 않아 전수가 그 가지를 통째로 못 보고
    (cr H-1), 이름이 서로의 부분문자열인 두 타입이 겹쳐 잡혔다(cr L-7). annotation 을 실제
    타입으로 풀면 모집단이 등재 목록에서 **떨어져 나온다**."""
    return [
        part
        for part in _flattened(annotation)
        if isinstance(part, type) and dataclasses.is_dataclass(part)
    ]


def _reachable_records(root: type) -> set[type]:
    """`root` 에서 칸을 타고 닿는 dataclass 전부."""
    seen = {root}
    pending = [root]
    while pending:
        for annotation in get_type_hints(pending.pop()).values():
            for inner in _nested_records(annotation):
                if inner not in seen:
                    seen.add(inner)
                    pending.append(inner)
    return seen


def _output_fields(root: type) -> frozenset[_Field]:
    """출력 트리에 닿는 레코드의 `(레코드, 칸)` **전부**(L-21).

    꼴을 열거하지 않는다. 앞 판은 문자열 칸과 묶음 칸 두 바구니였고, 그래서 금지 이름의
    다수인 스칼라(금액 · 날)가 그 축의 눈 밖에 났다. 매핑 · 집합 · 느슨한 annotation 의 칸도
    두 바구니 밖이었다. 전 칸을 닫힌 목록과 등식으로 맞대면 **칸이 하나 생기는 순간** 붉고,
    그 칸이 집계인지 건별 값인지 사람이 한 번 보게 된다."""
    return frozenset(
        (record.__name__, name)
        for record in _reachable_records(root)
        for name in get_type_hints(record)
    )


_OUTPUT_FIELDS: Final[frozenset[_Field]] = frozenset(
    {
        ("AgencyCandidateSplit", "candidate"),
        ("AgencyCandidateSplit", "high_count"),
        ("AgencyCandidateSplit", "low_count"),
        ("AgencyCandidateSplit", "middle_count"),
        ("AgencySpread", "candidates"),
        ("AgencySpread", "notice_count"),
        ("AgencySpread", "qualifying_agency_count"),
        ("Calibration", "candidate_partition"),
        ("Calibration", "candidate_rates"),
        ("Calibration", "combination_reference"),
        ("Calibration", "confirmation_count"),
        ("Calibration", "discovery_count"),
        ("Calibration", "neighbour_overlap"),
        ("Calibration", "population"),
        ("Calibration", "position_tolerance"),
        ("Calibration", "read_grid"),
        ("CandidatePartition", "multiple_match_count"),
        ("CandidatePartition", "no_match_count"),
        ("CandidatePartition", "single_match_counts"),
        ("CandidateRate", "candidate"),
        ("CandidateRate", "rate"),
        ("Comparison", "groups"),
        ("Comparison", "matches"),
        ("Comparison", "policy_checksum_matches"),
        ("Comparison", "policy_version_matches"),
        ("Comparison", "snapshot_anchors_match"),
        ("DensitySummary", "bin_proportions"),
        ("DensitySummary", "cell_boundaries"),
        ("DensitySummary", "outside_range_price_count"),
        ("DensitySummary", "price_count"),
        ("GroupComparison", "issue"),
        ("GroupComparison", "kind"),
        ("GroupComparison", "measured"),
        ("GroupComparison", "recorded"),
        ("GroupPlacement", "absent_count"),
        ("GroupPlacement", "agencies"),
        ("GroupPlacement", "axes"),
        ("GroupPlacement", "calibration"),
        ("GroupPlacement", "candidate_partition"),
        ("GroupPlacement", "candidate_rates"),
        ("GroupPlacement", "confirmation_count"),
        ("GroupPlacement", "density"),
        ("GroupPlacement", "discovery_count"),
        ("GroupPlacement", "kind"),
        ("GroupPlacement", "misfits"),
        ("GroupPlacement", "neighbour_overlap"),
        ("GroupPlacement", "notice_count"),
        ("GroupPlacement", "price_count_mismatch_count"),
        ("GroupPlacement", "rank_positions"),
        ("GroupPlacement", "read_grid"),
        ("GroupPlacement", "references"),
        ("GroupPlacement", "references_absent_reason"),
        ("MisfitSummary", "distance_far_price_count"),
        ("MisfitSummary", "distance_middle_price_count"),
        ("MisfitSummary", "distance_near_price_count"),
        ("MisfitSummary", "many_stray_rank_count"),
        ("MisfitSummary", "notice_count"),
        ("MisfitSummary", "one_stray_rank_count"),
        ("MisfitSummary", "other_candidate_match_count"),
        ("MisfitSummary", "two_stray_rank_count"),
        ("MisfitSummary", "widened_match_count"),
        ("PlacementAxis", "axis"),
        ("PlacementAxis", "buckets"),
        ("PlacementAxis", "withheld"),
        ("PlacementBucket", "candidate_rates"),
        ("PlacementBucket", "folded_bucket_count"),
        ("PlacementBucket", "minimum_neighbour_overlap"),
        ("PlacementBucket", "notice_count"),
        ("PlacementBucket", "side"),
        ("PlacementBucket", "value"),
        ("PlacementMeasurement", "admitted_count"),
        ("PlacementMeasurement", "comparison"),
        ("PlacementMeasurement", "discovery_last_notice_day"),
        ("PlacementMeasurement", "excluded_count"),
        ("PlacementMeasurement", "groups"),
        ("PlacementMeasurement", "match_tolerance_won"),
        ("PlacementMeasurement", "period_end"),
        ("PlacementMeasurement", "period_start"),
        ("PlacementMeasurement", "policy_checksum"),
        ("PlacementMeasurement", "policy_version"),
        ("PlacementMeasurement", "schema_version"),
        ("PlacementMeasurement", "snapshots"),
        ("PlacementValues", "edge_touching_count"),
        ("PlacementValues", "notice_count"),
        ("PlacementValues", "one_per_bin_rate"),
        ("RankPosition", "mean"),
        ("RankPosition", "quantiles"),
        ("RankPosition", "rank"),
        ("RankPosition", "standard_deviation"),
        ("ReadGrid", "boundaries"),
        ("ReadGrid", "confirmation_rate"),
        ("ReadGrid", "discovery_rate"),
        ("ReferenceDistance", "candidate"),
        ("ReferenceDistance", "ks_statistic"),
        ("ReferenceDistance", "mean_difference"),
        ("ReferenceDistance", "reference"),
        ("SnapshotAnchor", "row_count"),
        ("SnapshotAnchor", "rows_sha256"),
        ("SnapshotAnchor", "sample_list_sha256"),
        ("SnapshotAnchor", "snapshot_id"),
    }
)
"""산출물 트리의 칸 **전부**. 이 목록이 L-10 · L-21 의 등식 한쪽이고, 금지 이름 축의 모집단도
이것이다.

세 가지가 이 목록을 읽으면 선다. 공고 키 해시 · 수요기관 코드 · 상호 · 금액 · 날을 나르는 칸이
**없다**(문자열 칸은 닫힌 어휘이거나 실행의 지문이거나 묶음의 축 값이고, 축 값은 업무구분
코드이거나 주 표지이며 실리는 묶음은 하한 이상이다). 묶음 칸의 길이는 계약 · 정책의 수(분위수
일곱 · 후보 넷 · 모집단 열셋 · 기준 여섯 · 등분 칸)이거나 자료의 수(군 둘 · 스냅숏 · 축 둘 ·
묶음 수)이고 공고 수가 아니다. 나머지는 수와 비율이며 넷째 자리로 싣는다."""


def _per_notice_names() -> frozenset[str]:
    """공고 하나를 나르는 타입의 칸 이름 **전부** — 금지 집합은 열거가 아니라 생성이다."""
    from ml_engine.evaluation.backtest.exclusions import AdmittedNotice
    from ml_engine.evaluation.backtest.observations import (
        NoticeObservation,
        OpeningOutcome,
    )

    return (
        frozenset(info.name for info in dataclasses.fields(AdmittedNotice))
        | frozenset(info.name for info in dataclasses.fields(NoticeObservation))
        | frozenset(info.name for info in dataclasses.fields(OpeningOutcome))
    ) - {"notice_count"}


def test_the_output_records_have_no_per_notice_field() -> None:
    """L-10 — 금지 이름은 **열거가 아니라 생성**이다. 공고 하나를 나르는 타입의 칸 전부가
    출력 레코드 트리에 없어야 한다."""
    forbidden = _per_notice_names()
    names = {name for _, name in _output_fields(PlacementMeasurement)}
    assert names, "필드를 하나도 찾지 못했다 — 전수가 헛돈다"
    assert not (names & forbidden), sorted(names & forbidden)
    assert "planned_price" in forbidden, (
        "금지 집합이 금액 칸을 잃으면 아래 양성 대조가 공허해진다"
    )


def test_the_output_fields_are_the_fields_the_contract_allows() -> None:
    """L-21 — 출력 트리의 칸 **전수**가 닫힌 목록과 같다(들어 있는지가 아니라 같은지).

    꼴로 가르지 않는다 — 스칼라 · 매핑 · 집합 · 느슨한 annotation 의 칸도 같은 등식에
    든다(cr H-1' · M-1')."""
    fields = _output_fields(PlacementMeasurement)
    assert fields == _OUTPUT_FIELDS, sorted(fields ^ _OUTPUT_FIELDS)


def test_the_record_census_covers_every_output_dataclass() -> None:
    """`RECORD_TYPES` 가 레코드 전수인가 — 빠진 타입이 있으면 위 전수가 그 가지를 안 본다.

    모집단은 **출력 트리에 닿는 dataclass**이고(입력 타입과 중간 표현은 트리 도달로 빠진다),
    등재 목록은 그 집합과 맞대는 쪽이지 모집단이 아니다(cr H-1)."""
    assert _reachable_records(PlacementMeasurement) == set(RECORD_TYPES)


@dataclasses.dataclass(frozen=True)
class _PlantedRecord:
    """양성 대조용 — 등재되지 않은 레코드이고 건별 값을 네 꼴로 나른다.

    꼴마다 다른 축이 잡아야 한다: 문자열 · 묶음은 앞 판도 보았고, **금지 이름의 스칼라**와
    **매핑**이 앞 판의 눈 밖이던 둘이다(cr H-1' · M-1')."""

    top_agency: str
    member_rows: tuple[int, ...]
    planned_price: float
    member_rows_by_rank: dict[int, int]


@dataclasses.dataclass(frozen=True)
class _PlantedMeasurement:
    """위 레코드를 출력 트리에 붙인 꼴 — 산출물 타입은 건드리지 않는다."""

    groups: tuple[_PlantedRecord, ...]


def test_the_census_sees_a_planted_record_on_every_axis() -> None:
    """양성 대조 — 트리에 붙었는데 등재되지 않은 레코드와 그 네 칸이 **각 축에서** 보인다.

    앞 판은 (ⓐ) 모집단이 등재 목록 자신이라 레코드 축이 통째로 초록이었고(cr H-1), 그 다음
    판은 (ⓑ) 칸 축의 모집단이 두 꼴뿐이라 금액 이름의 스칼라와 매핑이 샜다(cr H-1' · M-1')."""
    planted = _reachable_records(_PlantedMeasurement)
    assert _PlantedRecord in planted
    assert planted - set(RECORD_TYPES) == {_PlantedMeasurement, _PlantedRecord}

    fields = _output_fields(_PlantedMeasurement)
    assert fields - _OUTPUT_FIELDS == {
        ("_PlantedMeasurement", "groups"),
        ("_PlantedRecord", "top_agency"),
        ("_PlantedRecord", "member_rows"),
        ("_PlantedRecord", "planned_price"),
        ("_PlantedRecord", "member_rows_by_rank"),
    }, "칸 축이 네 꼴 가운데 하나라도 놓치면 그 꼴이 등식을 지난다"

    assert "planned_price" in _per_notice_names() & {name for _, name in fields}, (
        "금지 이름 축의 모집단이 스칼라 칸을 보지 못하면 금액이 그 축 밖이다"
    )


_JSON_SCALARS: Final[tuple[type, ...]] = (bool, int, float, str)
"""산출물의 잎이 될 수 있는 타입 **전부**. 매핑 · 집합 · 느슨한 annotation 은 잎이 아니다."""


@dataclasses.dataclass
class _WalkResult:
    """걸은 결과 — 어긋남과 **들른 레코드의 수**(비공허 단언의 재료다)."""

    mismatches: list[str] = dataclasses.field(default_factory=list)
    records: dict[str, int] = dataclasses.field(default_factory=dict)


def document_mismatches(
    value: object,
    annotation: object,
    *,
    path: str = "$",
    result: _WalkResult | None = None,
) -> _WalkResult:
    """산출물 JSON 을 **레코드의 타입 트리와 나란히** 걸으며 어긋남을 모은다(L-26).

    칸 전수 등식(L-21)은 타입을 재고 **바이트를 재지 않는다** — annotation 을 지키는 하위 타입의
    값 · 직렬화가 더한 키 · CLI 가 바이트에 덧붙인 키 · 느슨한 annotation 뒤의 매핑이 그 등식을
    지난다(재검증의 변이 넷). 그래서 객체마다 **키 집합 == 그 레코드의 칸 집합**을 재고, 잎은
    닫힌 스칼라 타입만 받는다(그 밖의 annotation 은 그 자리에서 어긋남이다)."""
    found = _WalkResult() if result is None else result
    if dataclasses.is_dataclass(annotation) and isinstance(annotation, type):
        name = annotation.__name__
        found.records[name] = found.records.get(name, 0) + 1
        if not isinstance(value, dict):
            found.mismatches.append(f"{path}: {name} 자리에 객체가 아닌 것")
            return found
        hints = get_type_hints(annotation)
        if set(value) != set(hints):
            found.mismatches.append(
                f"{path}: {name} 의 키 집합이 칸 집합과 다르다 "
                f"{sorted(set(value) ^ set(hints))}"
            )
        for key, inner in hints.items():
            if key in value:
                document_mismatches(
                    value[key], inner, path=f"{path}.{key}", result=found
                )
        return found
    arguments = get_args(annotation)
    if arguments and type(None) in arguments:
        inner = tuple(item for item in arguments if item is not type(None))
        if len(inner) != 1:
            found.mismatches.append(f"{path}: 선택 칸의 갈래가 하나가 아니다")
        elif value is not None:
            document_mismatches(value, inner[0], path=path, result=found)
        return found
    if get_origin(annotation) is tuple:
        if not isinstance(value, list):
            found.mismatches.append(f"{path}: 묶음 자리에 목록이 아닌 것")
            return found
        for index, item in enumerate(value):
            document_mismatches(
                item, arguments[0], path=f"{path}[{index}]", result=found
            )
        return found
    if isinstance(annotation, type) and issubclass(annotation, StrEnum):
        if not isinstance(value, str) or value not in {
            str(member) for member in annotation
        }:
            found.mismatches.append(f"{path}: 닫힌 어휘 밖의 값")
        return found
    if annotation is float:
        if not isinstance(value, float):
            found.mismatches.append(f"{path}: 수가 아닌 것")
        return found
    if annotation in _JSON_SCALARS:
        if not isinstance(value, annotation) or (
            annotation is int and isinstance(value, bool)
        ):
            found.mismatches.append(f"{path}: {annotation.__name__} 자리의 다른 꼴")
        return found
    found.mismatches.append(f"{path}: 닫힌 잎 밖의 annotation({annotation!r})")
    return found


@dataclasses.dataclass(frozen=True)
class _PlantedBucket(PlacementBucket):
    """양성 대조 ⓐ — annotation 을 지키는 **하위 타입**. 칸 하나를 더 나른다."""

    member_rows: tuple[int, ...] = ()


@dataclasses.dataclass(frozen=True)
class _PlantedHolder:
    """그 하위 타입을 declared annotation 자리에 담은 꼴."""

    bucket: PlacementBucket


@dataclasses.dataclass(frozen=True)
class _LooseHolder:
    """양성 대조 ⓓ — 느슨한 annotation 뒤에 매핑이 실린 꼴."""

    value: object


def test_the_walk_catches_a_subtype_value_under_a_declared_annotation() -> None:
    """양성 대조 ⓐ — 타입 검사도 칸 전수 등식도 지나는 꼴이다(검증 레인의 초록).

    `asdict` 는 **실제 인스턴스**의 칸을 쓰므로 하위 타입의 칸이 바이트에 실린다 — 걸으며
    키 집합을 재는 쪽만 그것을 본다."""
    planted = _PlantedHolder(
        bucket=_PlantedBucket(
            value="A",
            side=None,
            notice_count=1,
            folded_bucket_count=0,
            candidate_rates=None,
            minimum_neighbour_overlap=None,
            member_rows=(3, 7),
        )
    )
    document = json.loads(json.dumps(dataclasses.asdict(planted)))
    result = document_mismatches(document, _PlantedHolder)
    assert len(result.mismatches) == 1, result.mismatches
    assert "member_rows" in result.mismatches[0]

    clean = _PlantedHolder(
        bucket=PlacementBucket(
            value="A",
            side=None,
            notice_count=1,
            folded_bucket_count=0,
            candidate_rates=None,
            minimum_neighbour_overlap=None,
        )
    )
    assert (
        document_mismatches(
            json.loads(json.dumps(dataclasses.asdict(clean))), _PlantedHolder
        ).mismatches
        == []
    ), "통제군이 붉으면 위 단언은 어느 꼴에 대한 것인지 말하지 않는다"


def test_the_walk_catches_a_mapping_behind_a_loose_annotation() -> None:
    """양성 대조 ⓓ — 이미 있는 칸을 `object` 로 바꾸고 기관별 건수를 실은 꼴."""
    result = document_mismatches({"value": {"A0001": 3}}, _LooseHolder)
    assert len(result.mismatches) == 1, result.mismatches
    assert "닫힌 잎 밖" in result.mismatches[0]


def test_the_walk_covers_the_whole_output_tree(
    policy: StrategyBacktestPolicy,
) -> None:
    """측정 산출물을 그대로 걸어 어긋남 0 — 그리고 **트리를 정말 걸었다**.

    CLI 가 쓴 파일을 거는 판은 CLI test 쪽에 있다(그 쪽이 직렬화와 쓰기까지 지난다). 이 판은
    같은 기계가 측정 산출물 전수를 덮는지 본다 — 들르지 못한 레코드가 **하나뿐**이고 그것이
    기관 갈래라는 것까지 단언한다(이 표본의 기준에 드는 기관이 문턱보다 적어 그 묶음이 비고,
    그 사실이 바뀌면 이 판이 붉어 사람이 한 번 본다)."""
    measurement = measure_placement(_request(_mixed_group_payloads("walk"), policy))
    document = json.loads(canonical_placement_bytes(measurement))
    result = document_mismatches(document, PlacementMeasurement)
    assert result.mismatches == []
    missing = {record.__name__ for record in RECORD_TYPES} - set(result.records)
    assert missing == {"AgencyCandidateSplit"}, sorted(missing)
    assert result.records["GroupPlacement"] == 2


def test_no_published_sequence_is_as_long_as_the_notice_count(
    policy: StrategyBacktestPolicy,
) -> None:
    """같은 사실을 **값에서** — 산출물의 어느 묶음도 그 군의 공고 수만큼 길지 않다.

    꼴의 등식(위)은 칸이 생기는 것을 잡고, 이 단언은 이미 있는 칸이 공고마다 한 줄로 자라는
    것을 잡는다."""
    measurement = measure_placement(_request(_mixed_group_payloads("lengths"), policy))
    document = json.loads(canonical_placement_bytes(measurement))
    for group in document["groups"]:
        lengths = _sequence_lengths(group)
        assert lengths, "묶음을 하나도 찾지 못했다 — 단언이 헛돈다"
        assert group["notice_count"] not in lengths, sorted(lengths)


def _sequence_lengths(value: object) -> set[int]:
    """문서 안의 모든 배열의 길이."""
    if isinstance(value, list):
        return {len(value)}.union(*(_sequence_lengths(item) for item in value), set())
    if isinstance(value, dict):
        return set().union(*(_sequence_lengths(item) for item in value.values()), set())
    return set()


def test_the_output_json_carries_no_synthetic_identifier(
    policy: StrategyBacktestPolicy,
) -> None:
    """같은 사실을 **바이트에서** 본다 — 합성 행의 키 해시 · 기관 코드 · 금액이 나오지
    않는다(타입 단언의 양성 대조 쪽)."""
    payloads = _mixed_group_payloads("bytes")
    measurement = measure_placement(_request(payloads, policy))
    document = canonical_placement_bytes(measurement).decode("utf-8")
    for payload in payloads:
        assert payload["notice"]["notice_key_hash"] not in document
    assert "A0001" not in document
    assert str(_BASE_AMOUNT) not in document


def test_the_output_is_byte_identical_for_the_same_input(
    policy: StrategyBacktestPolicy,
) -> None:
    payloads = _mixed_group_payloads("determinism")
    first = canonical_placement_bytes(measure_placement(_request(payloads, policy)))
    second = canonical_placement_bytes(measure_placement(_request(payloads, policy)))
    assert first == second
    assert json.loads(first)["schema_version"]


def test_the_measurement_carries_the_tolerance_and_split_day_it_used() -> None:
    """읽는 쪽이 문서만 보고 1 원 규칙과 묶음 가름을 알 수 있어야 한다."""
    names = {info.name for info in dataclasses.fields(PlacementMeasurement)}
    assert {"match_tolerance_won", "discovery_last_notice_day"} <= names


# ── 계약의 수 ─────────────────────────────────────────────────────────────


def test_the_contract_numbers_are_the_values_the_contract_fixed() -> None:
    """L-3 — 상수 한 자리에 모인 값이 계약의 수와 같은가. 산식으로 적은 넷(1% · 5% ·
    소수 넷째 자리 · 기관 열 곳)이 **뜻대로 풀리는지**가 요지다."""
    assert DENSITY_BIN_COUNT == 240
    assert AGENCY_NOTICE_FLOOR == 20
    assert AGENCY_COUNT_FLOOR == 10
    assert PUBLISHED_DIGITS == 4
    assert MISFIT_NEAR_FRACTION == 0.001
    assert MISFIT_FAR_FRACTION == 0.01
    assert TIE_WEIGHT == 0.5
    assert MIXTURE_MAJOR_SHARE == 0.94
    assert MIXTURE_MINOR_SHARE == 0.06
    assert HALF_SHARE == 0.5
    assert MISFIT_RANK_BANDS == (1, 2)
    assert DISCOVERY_LAST_NOTICE_DAY.isoformat() == "2026-11-01"


def test_the_candidate_grids_are_the_four_the_contract_fixed() -> None:
    """Q-5 — 고정 후보 넷의 칸 수와 갈림점."""
    shapes = {
        grid.name: candidate_cell_edges(grid, bin_count=_RESERVE_PRICE_COUNT)
        for grid in CANDIDATE_GRIDS
    }
    assert len(shapes) == 4
    uniform = shapes[CandidateName.UNIFORM]
    assert np.allclose(np.diff(uniform), 1.0 / _RESERVE_PRICE_COUNT)
    lower = shapes[CandidateName.HALF_SPLIT_LOWER_HEAVY]
    assert int(np.searchsorted(lower, 0.5)) == 8
    upper = shapes[CandidateName.HALF_SPLIT_UPPER_HEAVY]
    assert int(np.searchsorted(upper, 0.5)) == 7
    split = shapes[CandidateName.UPPER_SPLIT_LOWER_HEAVY]
    assert int(np.searchsorted(split, 0.5625)) == 9
    for name, edges in shapes.items():
        assert edges[0] == 0.0 and edges[-1] == 1.0, name
        assert len(edges) == _RESERVE_PRICE_COUNT + 1, name


def test_published_values_carry_the_digits_the_contract_fixed() -> None:
    assert published(1 / 3) == 0.3333
    assert published(0.123456) == 0.1235


def test_the_candidate_partition_covers_every_notice() -> None:
    """Q-5 의 가름 셋은 서로소이고 합치면 모집단이다 — 비는 칸이 없다."""
    positions = np.concatenate(
        (
            _placed(CandidateName.UNIFORM, count=10, rng=_rng("partition-a")),
            _placed(None, count=10, rng=_rng("partition-b")),
        )
    )
    matches = candidate_matches(
        position_frame(positions), bin_count=_RESERVE_PRICE_COUNT
    )
    partition = candidate_partition(matches)
    assert (
        partition.no_match_count
        + sum(partition.single_match_counts)
        + partition.multiple_match_count
        == positions.shape[0]
    )
    assert len(partition.single_match_counts) == len(CANDIDATE_GRIDS)


def test_the_read_grid_publishes_boundaries_at_the_contract_digits() -> None:
    """Q-6 — 발견 묶음에서 읽은 경계는 넷째 자리로 싣는다."""
    discovery = _placed(CandidateName.UNIFORM, count=40, rng=_rng("read-a"))
    confirmation = _placed(CandidateName.UNIFORM, count=40, rng=_rng("read-b"))
    boundaries = cell_boundaries(discovery, bin_count=_RESERVE_PRICE_COUNT)
    grid = read_grid(
        boundaries=boundaries,
        discovery=position_frame(discovery),
        confirmation=position_frame(confirmation),
    )
    assert grid.boundaries == tuple(published(float(value)) for value in boundaries)
    assert len(grid.boundaries) == _RESERVE_PRICE_COUNT - 1


# ── 하드 경계 ─────────────────────────────────────────────────────────────

_FORBIDDEN_PATH_PARTS: Final[tuple[tuple[str, str], ...]] = (
    ("/var", "/lib/"),
    ("/home", "/deploy/"),
    ("/srv", "/"),
)
"""금지어를 **두 토막으로** 적는다 — 한 조각으로 적으면 이 파일 자신이 걸려, 전수에서 자기를
빼야 하고 그러면 test 가 자기 자신은 못 보게 된다(자기 검사 하네스의 사각).

금지어는 **호스트 경로의 뿌리**다 — 운영 스냅숏 · 판정 산출물 · 실행 기록이 사는 자리를 측정
코드가 알면 안 된다. 산출물 **이름**(인자로 받는 파일)은 금지어가 아니다: 이름을 금지하면
CLI 가 자기 인자를 설명할 수 없고, 경계가 막으려는 것은 이름이 아니라 「코드가 그 자리를
스스로 찾아간다」는 것이다."""


def import_contract() -> dict[str, Any]:
    """진단·측정 모듈의 import 계약 — `pyproject.toml` 이 단일 출처다(test 에 다시 적지 않는다).

    계약의 목록이 진단 모듈 **전수**와 같다는 것은 16G 쪽 등식 test 가 진다. 그래서 이 목록을
    모집단으로 쓰면 「새 모듈이 생겼는데 어느 전수에서 빠졌다」가 두 자리 모두에서 닫힌다."""
    root = Path(__file__).resolve().parents[2]
    data = tomllib.loads((root / "pyproject.toml").read_text(encoding="utf-8"))
    found = [
        item
        for item in data["tool"]["importlinter"]["contracts"]
        if "fit_diagnosis" in " ".join(item.get("source_modules", []))
    ]
    assert len(found) == 1, [item.get("name") for item in found]
    return found[0]


def contract_module_paths() -> tuple[Path, ...]:
    """계약이 든 모듈의 소스 경로 전부 — 하드 경계와 import 전수의 **모집단**이다(L-17).

    glob 으로 모으면 이름의 꼴이 다른 모듈이 조용히 빠진다: 이 slice 가 새로 만든
    `app/fit_diagnosis_inputs.py` 가 바로 스냅숏 디렉터리와 정책 파일을 **실제로 여는**
    자리인데 `fit_diagnosis_placement*` glob 밖이었다(cr M-5)."""
    root = Path(__file__).resolve().parents[2] / "src"
    return tuple(
        root / Path(*name.split(".")).with_suffix(".py")
        for name in import_contract()["source_modules"]
    )


def test_no_real_data_path_appears_in_the_measurement_modules() -> None:
    """하드 경계 — 계약이 든 모듈 전부와 이 test 는 호스트의 자료 자리를 한 글자도 적지
    않는다."""
    paths = [*contract_module_paths(), Path(__file__).resolve()]
    assert len(paths) > 1
    for path in paths:
        source = path.read_text(encoding="utf-8")
        for left, right in _FORBIDDEN_PATH_PARTS:
            assert left + right not in source, (path.name, left + right)


def test_the_module_census_covers_the_module_that_opens_the_inputs() -> None:
    """모집단이 실제로 넓어졌는가 — 입력을 여는 모듈이 전수에 든다(cr M-5).

    헛돌지 않는 확인이다: 위 test 가 초록인 것은 경로가 없어서일 수도, 그 파일을 안 봐서일
    수도 있다."""
    names = {path.name for path in contract_module_paths()}
    assert {"fit_diagnosis_inputs.py", "fit_diagnosis_placement_cli.py"} <= names
    for path in contract_module_paths():
        assert path.is_file(), path
