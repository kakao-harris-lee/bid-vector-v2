"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_group` — 군 하나의 집계
(16H Q-2 ~ Q-9 · J-3).

군은 **둘뿐**이다 — 민감도 a 의 술어로 가른 좁은 군과 넓은 군이고 서로소다. Q-2 ~ Q-7 은
군마다, Q-8 은 넓은 군에서만, Q-9 는 좁은 군에서만 낸다(계약 「재는 것」 머리 문단). 전체와
범위 쌍은 내지 않는다.

값 칸에는 16G 와 같은 하한(`fit.min_sample_count`)이 걸린다 — 군이 그 아래면 건수만 낸다.
발견 · 확인 가운데 한쪽이 하한에 못 미치면 그 군의 Q-6 · Q-7 과 눈금은 내지 않는다(J-6).
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass

import numpy as np

from ml_engine.evaluation.backtest.exclusions import AdmittedNotice
from ml_engine.evaluation.backtest.fit import (
    FitRejectionReason,
    institutional_reference_sample,
    normalized_assessment_ratios,
)
from ml_engine.evaluation.backtest.fit_diagnosis import DiagnosisConstants, GroupKind
from ml_engine.evaluation.backtest.fit_diagnosis_axes import AxisName, axis_value
from ml_engine.evaluation.backtest.fit_diagnosis_axes import (
    opening_week as iso_week_label,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_buckets import (
    AgencySpread,
    AxisWithholdReason,
    BucketMembers,
    PlacementAxis,
    agency_spread,
    axis_members,
    axis_report,
    contingency_table,
    fold_buckets,
    subset_pair_verdict,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_candidates import (
    CandidatePartition,
    CandidateRate,
    ReadGrid,
    candidate_matches,
    candidate_partition,
    candidate_rates,
    read_grid,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    CANDIDATE_GRIDS,
    DISCOVERY_LAST_NOTICE_DAY,
    BundleSide,
    CandidateName,
    PlacementAxisName,
    PopulationName,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_grids import (
    CellFrame,
    position_frame,
    won_frame,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_metrics import (
    DensitySummary,
    RankPosition,
    cell_boundaries,
    neighbour_overlap,
    price_density,
    rank_positions,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_misfits import (
    MisfitSummary,
    narrow_misfits,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_references import (
    ReferenceAbsenceReason,
    ReferenceDistance,
    ReferenceKind,
    candidate_reference_sample,
    combination_reference_sample,
    reference_distance,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_synthetic import (
    SyntheticPopulation,
    build_population,
    population_names,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import (
    one_price_per_bin,
    price_positions,
    range_judgement,
    read_price_rows,
)
from ml_engine.evaluation.backtest.policy import StrategyBacktestPolicy


@dataclass(frozen=True)
class Calibration:
    """J-3 — 합성 모집단 하나에 Q-4 · Q-5 · Q-6 · Q-7 ㉢ 을 돌린 값.

    건수는 그 군의 발견 · 확인 묶음 건수에 맞춘다 — 실제 자료에서 쓰는 것은 그 건수뿐이고
    seed 는 정책의 것이다."""

    population: PopulationName
    discovery_count: int
    confirmation_count: int
    position_tolerance: float
    neighbour_overlap: tuple[float, ...]
    candidate_rates: tuple[CandidateRate, ...]
    candidate_partition: CandidatePartition
    read_grid: ReadGrid
    combination_reference: ReferenceDistance


@dataclass(frozen=True)
class GroupPlacement:
    """군 하나의 산출물. 하한에 못 미치면 건수 칸만 차고 값 칸은 전부 비어 있다.

    `notice_count` 에 `absent_count` 와 `price_count_mismatch_count` 를 더하면 승인된 공고
    수가 아니라 **값을 잰 공고 수**가 닫힌다(둘은 승인 규칙 ⑤ 때문에 구조상 0 이다 — 16G 의
    같은 자리와 같은 사유다)."""

    kind: GroupKind
    notice_count: int
    absent_count: int
    price_count_mismatch_count: int
    discovery_count: int
    confirmation_count: int
    rank_positions: tuple[RankPosition, ...] | None
    density: DensitySummary | None
    neighbour_overlap: tuple[float, ...] | None
    candidate_rates: tuple[CandidateRate, ...] | None
    candidate_partition: CandidatePartition | None
    read_grid: ReadGrid | None
    references: tuple[ReferenceDistance, ...] | None
    references_absent_reason: ReferenceAbsenceReason | None
    """Q-7 을 내지 못한 사유 — `references` 가 비는 꼴 셋을 산출물만으로 가른다(L-15).
    거리가 실리면 비어 있고, 비어 있으면 사유가 찬다(둘 가운데 하나는 늘 `None` 이다)."""
    axes: tuple[PlacementAxis, ...]
    agencies: AgencySpread | None
    misfits: MisfitSummary | None
    calibration: tuple[Calibration, ...]


@dataclass(frozen=True)
class GroupInput:
    """군 하나의 계산 입력 — **산출물이 아니다**(공고가 그대로 들어 있다).

    `positions` 의 행은 `priced` 의 차례와 1:1 이고 열은 **순위**다(오름차순). `discovery` 는
    그 행이 발견 묶음인가를 공고일로 가른 표지다."""

    kind: GroupKind
    notice_count: int
    priced: tuple[AdmittedNotice, ...]
    positions: np.ndarray
    frame: CellFrame
    discovery: np.ndarray
    inside_range: np.ndarray
    absent_count: int
    price_count_mismatch_count: int


def group_input(
    kind: GroupKind, notices: Sequence[AdmittedNotice], *, reserve_price_count: int
) -> GroupInput:
    """판독 · 정규화 · 범위 판정은 16G 의 함수 그대로다(J-1 · L-2)."""
    rows = read_price_rows(notices, reserve_price_count=reserve_price_count)
    inside, _ = range_judgement(rows.prices, low=rows.low, high=rows.high)
    priced = tuple(notices[position] for position in rows.kept)
    return GroupInput(
        kind=kind,
        notice_count=len(notices),
        priced=priced,
        positions=np.sort(
            price_positions(rows.prices, low=rows.low, high=rows.high), axis=1
        ),
        frame=won_frame(rows.prices, low=rows.low, high=rows.high),
        discovery=np.asarray(
            [item.noticed_on <= DISCOVERY_LAST_NOTICE_DAY for item in priced],
            dtype=bool,
        ),
        inside_range=inside,
        absent_count=rows.absent_count,
        price_count_mismatch_count=rows.price_count_mismatch_count,
    )


def group_placement(
    group: GroupInput,
    *,
    policy: StrategyBacktestPolicy,
    constants: DiagnosisConstants,
) -> GroupPlacement:
    """군 하나를 잰다. 하한 아래면 건수만 낸다."""
    discovery_count = int(group.discovery.sum())
    confirmation_count = int((~group.discovery).sum())
    if group.notice_count < constants.min_sample_count:
        return _counts_only(group, discovery_count, confirmation_count)
    bins = constants.reserve_price_count
    matches = candidate_matches(group.frame, bin_count=bins)
    split = min(discovery_count, confirmation_count) >= constants.min_sample_count
    distances = (
        _references(group, policy, constants)
        if split
        else ReferenceAbsenceReason.BUNDLE_SIDE_BELOW_FLOOR
    )
    return GroupPlacement(
        kind=group.kind,
        notice_count=group.notice_count,
        absent_count=group.absent_count,
        price_count_mismatch_count=group.price_count_mismatch_count,
        discovery_count=discovery_count,
        confirmation_count=confirmation_count,
        rank_positions=rank_positions(group.positions),
        density=price_density(
            group.positions,
            boundaries=cell_boundaries(group.positions, bin_count=bins),
        ),
        neighbour_overlap=neighbour_overlap(group.positions),
        candidate_rates=candidate_rates(matches),
        candidate_partition=candidate_partition(matches),
        read_grid=_read_grid(group, bins) if split else None,
        references=None if isinstance(distances, ReferenceAbsenceReason) else distances,
        references_absent_reason=(
            distances if isinstance(distances, ReferenceAbsenceReason) else None
        ),
        axes=_axes(group, matches, constants),
        agencies=_agencies(group, matches),
        misfits=_misfits(group, matches, bins),
        calibration=_calibration(group, constants) if split else (),
    )


def _counts_only(
    group: GroupInput, discovery_count: int, confirmation_count: int
) -> GroupPlacement:
    """하한에 못 미치는 군 — 값 칸은 **전부** 비운다(비율도 분위수도 건별 값이 된다)."""
    return GroupPlacement(
        kind=group.kind,
        notice_count=group.notice_count,
        absent_count=group.absent_count,
        price_count_mismatch_count=group.price_count_mismatch_count,
        discovery_count=discovery_count,
        confirmation_count=confirmation_count,
        rank_positions=None,
        density=None,
        neighbour_overlap=None,
        candidate_rates=None,
        candidate_partition=None,
        read_grid=None,
        references=None,
        references_absent_reason=ReferenceAbsenceReason.GROUP_BELOW_FLOOR,
        axes=(),
        agencies=None,
        misfits=None,
        calibration=(),
    )


def _read_grid(group: GroupInput, bins: int) -> ReadGrid:
    discovery = group.positions[group.discovery]
    return read_grid(
        boundaries=cell_boundaries(discovery, bin_count=bins),
        discovery=group.frame.rows(group.discovery),
        confirmation=group.frame.rows(~group.discovery),
    )


def _references(
    group: GroupInput,
    policy: StrategyBacktestPolicy,
    constants: DiagnosisConstants,
) -> tuple[ReferenceDistance, ...] | ReferenceAbsenceReason:
    """Q-7 — 확인 묶음의 관측 `u` 를 기준 세 갈래(분포로는 여섯)와 견준다.

    내지 못하면 **사유를 돌려준다**(L-15) — 산출물만 읽는 쪽이 「하한에 못 미쳐 내지 않음」과
    구별해야 한다."""
    confirmation = tuple(
        item
        for item, flag in zip(group.priced, group.discovery, strict=True)
        if not flag
    )
    observed = normalized_assessment_ratios(confirmation)
    if isinstance(observed, FitRejectionReason):
        # 그 함수가 내는 거부는 범위 폭 0 하나다 — 어휘가 늘면 여기서 갈라 적는다.
        return ReferenceAbsenceReason.DEGENERATE_ASSESSMENT_RANGE
    current = institutional_reference_sample(policy, constants.fit_seed)
    distances = [
        reference_distance(
            observed, current, kind=ReferenceKind.CURRENT, candidate=None
        )
    ]
    for grid in CANDIDATE_GRIDS:
        distances.append(
            reference_distance(
                observed,
                candidate_reference_sample(
                    grid,
                    bin_count=constants.reserve_price_count,
                    draw_count=constants.draw_count,
                    count=int(current.size),
                    seed=constants.fit_seed,
                ),
                kind=ReferenceKind.CANDIDATE_GRID,
                candidate=grid.name,
            )
        )
    distances.append(
        reference_distance(
            observed,
            combination_reference_sample(
                group.positions[group.discovery], draw_count=constants.draw_count
            ),
            kind=ReferenceKind.DISCOVERY_COMBINATIONS,
            candidate=None,
        )
    )
    return tuple(distances)


def _axes(
    group: GroupInput, matches: np.ndarray, constants: DiagnosisConstants
) -> tuple[PlacementAxis, ...]:
    """Q-8 — 축을 싣는 것은 **넓은 군뿐**이다(J-2 ①)."""
    if group.kind is not GroupKind.WIDE:
        return ()
    floor = constants.min_sample_count
    division = (fold_buckets(_division_members(group), min_sample_count=floor),)
    weeks = tuple(
        fold_buckets(_week_members(group, side), min_sample_count=floor)
        for side in BundleSide
    )
    withheld = subset_pair_verdict(
        contingency_table(axis_members(division), axis_members(weeks)),
        min_sample_count=floor,
    )
    return (
        axis_report(
            PlacementAxisName.BUSINESS_DIVISION,
            division,
            positions=group.positions,
            matches=matches,
            withheld=withheld,
        ),
        axis_report(
            PlacementAxisName.NOTICE_WEEK,
            weeks,
            positions=group.positions,
            matches=matches,
            withheld=_short_bundle_side(group, floor),
        ),
    )


def _short_bundle_side(group: GroupInput, floor: int) -> AxisWithholdReason | None:
    """J-2 ② 의 2026-12-25 갱신 — 한 쪽 전체가 0 보다 크면서 하한에 못 미치면 그 군의
    공고일 주 축을 싣지 않는다.

    그 쪽에는 「그 밖」에 더 합칠 묶음이 없어 ② 의 되풀이가 하한에 이르지 못한다. 그때
    「그 밖」은 그 쪽 전체이고, 군 전체의 비율이 함께 실리므로 **다른 쪽의 주들을 빼면** 그
    쪽의 후보별 일치가 남는다. 두 쪽의 건수와 이 사실은 그대로 싣는다(건수는
    `GroupPlacement` 의 칸이고 사실은 이 사유다)."""
    counts = (int(group.discovery.sum()), int((~group.discovery).sum()))
    if any(0 < count < floor for count in counts):
        return AxisWithholdReason.BUNDLE_SIDE_BELOW_FLOOR
    return None


def _division_members(group: GroupInput) -> tuple[BucketMembers, ...]:
    buckets: dict[str, list[int]] = {}
    for position, item in enumerate(group.priced):
        buckets.setdefault(axis_value(AxisName.BUSINESS_DIVISION, item), []).append(
            position
        )
    return tuple(
        BucketMembers(value, None, tuple(rows))
        for value, rows in sorted(buckets.items())
    )


def _week_members(group: GroupInput, side: BundleSide) -> tuple[BucketMembers, ...]:
    """주 묶음은 **쪽 안에서** 만든다 — 그래야 발견과 확인이 이 축의 합으로 선다(J-2 ①).

    주 표지는 16G 의 같은 함수에서 나온다(`2026-W41` 꼴 · 0 채움). 그 함수가 개찰일에 걸리던
    것을 여기서는 **공고일**에 건다 — 축이 다른 것이지 표지의 꼴이 다른 것이 아니다."""
    wanted = side is BundleSide.DISCOVERY
    buckets: dict[str, list[int]] = {}
    for position, item in enumerate(group.priced):
        if bool(group.discovery[position]) is not wanted:
            continue
        buckets.setdefault(iso_week_label(item.noticed_on), []).append(position)
    return tuple(
        BucketMembers(value, side, tuple(rows))
        for value, rows in sorted(buckets.items())
    )


def _agencies(group: GroupInput, matches: np.ndarray) -> AgencySpread | None:
    if group.kind is not GroupKind.WIDE:
        return None
    return agency_spread(
        [item.row.notice.demand_agency_code for item in group.priced], matches=matches
    )


def _misfits(group: GroupInput, matches: np.ndarray, bins: int) -> MisfitSummary | None:
    """Q-9 — 좁은 군에서만. 모집단은 Q-1 의 정의로 구간마다 하나가 **아닌** 공고다."""
    if group.kind is not GroupKind.NARROW:
        return None
    rows = {grid.name: row for grid, row in zip(CANDIDATE_GRIDS, matches, strict=True)}
    uniform = rows.pop(CandidateName.UNIFORM)
    return narrow_misfits(
        group.positions,
        fitted=group.inside_range & one_price_per_bin(group.positions, bin_count=bins),
        widened_match=uniform,
        other_candidate_match=np.asarray(list(rows.values())).any(axis=0),
        bin_count=bins,
    )


def _calibration(
    group: GroupInput, constants: DiagnosisConstants
) -> tuple[Calibration, ...]:
    return tuple(
        _calibrated(
            build_population(
                name,
                discovery_count=int(group.discovery.sum()),
                confirmation_count=int((~group.discovery).sum()),
                bin_count=constants.reserve_price_count,
                draw_count=constants.draw_count,
                seed=constants.fit_seed,
            ),
            constants=constants,
        )
        for name in population_names()
    )


def _calibrated(
    population: SyntheticPopulation, *, constants: DiagnosisConstants
) -> Calibration:
    bins = constants.reserve_price_count
    whole = np.concatenate((population.discovery, population.confirmation))
    frame = position_frame(whole)
    matches = candidate_matches(frame, bin_count=bins)
    return Calibration(
        population=population.name,
        discovery_count=int(population.discovery.shape[0]),
        confirmation_count=int(population.confirmation.shape[0]),
        position_tolerance=frame.tolerance,
        neighbour_overlap=neighbour_overlap(whole),
        candidate_rates=candidate_rates(matches),
        candidate_partition=candidate_partition(matches),
        read_grid=read_grid(
            boundaries=cell_boundaries(population.discovery, bin_count=bins),
            discovery=position_frame(population.discovery),
            confirmation=position_frame(population.confirmation),
        ),
        combination_reference=reference_distance(
            population.confirmation_ratios,
            combination_reference_sample(
                population.discovery, draw_count=constants.draw_count
            ),
            kind=ReferenceKind.DISCOVERY_COMBINATIONS,
            candidate=None,
        ),
    )
