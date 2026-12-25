"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_buckets` — 어디서 갈리는가와
묶음 규칙(16H Q-8 · J-2 ① ~ ④).

이 모듈이 지는 것은 **차분으로 한 묶음의 값이 나오지 않게** 하는 일이다. 싣는 묶음들이 서로
겹치므로(군 전체 · 그 안의 발견과 확인 · 그 안의 두 축) 규칙 셋이 함께 서야 한다 —
① 한 축의 묶음은 서로소이고 합치면 군 전체다 ② 하한에 못 미치는 묶음은 「그 밖」 하나로
모으고, 그 「그 밖」도 하한에 못 미치면 가장 작은 묶음을 더 합친다 ③ 두 축의 부분집합 짝
가운데 대칭차가 0 보다 크고 하한보다 작은 짝이 하나라도 있으면 업무구분 축을 싣지 않는다.

주 축은 **쪽마다**(발견 · 확인) 따로 접는다 — 그래야 발견과 확인의 건수가 그 축의 묶음들의
합으로만 서고(①), 접힌 주가 다른 쪽으로 새지 않는다.

③ 은 **분할표**에서 센다(L-9) — 묶음이 서로소라 부분집합의 교집합 크기는 분할표의 부분합이고,
그래서 짝을 전부 세고도 공고를 다시 훑지 않는다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from enum import StrEnum
from typing import Final

import numpy as np

from ml_engine.evaluation.backtest.fit_diagnosis_placement_candidates import (
    CandidateRate,
    candidate_rates,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    AGENCY_COUNT_FLOOR,
    AGENCY_HIGH_RATE,
    AGENCY_LOW_RATE,
    AGENCY_NOTICE_FLOOR,
    CANDIDATE_GRIDS,
    SUBSET_PAIR_LIMIT,
    BundleSide,
    CandidateName,
    PlacementAxisName,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_metrics import (
    neighbour_overlap,
)

OTHER_BUCKET_VALUE: Final[str] = "OTHER"
"""「그 밖」 묶음의 이름 — 축 값의 어휘와 섞이지 않게 대문자 한 낱말로 둔다(축 값은 업무구분
코드이거나 `2026-W41` 꼴의 주 표지다)."""


class AxisWithholdReason(StrEnum):
    """축 하나를 싣지 않은 사유 — 닫힌 어휘다.

    `SYMMETRIC_DIFFERENCE` 는 ③ 이 걸려 업무구분 축을 걷은 것이고,
    `SUBSET_PAIR_LIMIT_EXCEEDED` 는 묶음이 많아 짝을 **전부** 셀 수 없어 멈춘 것이다
    (L-9: 줄이지 않는다). `BUNDLE_SIDE_BELOW_FLOOR` 는 발견 · 확인 한 쪽 전체가 0 보다
    크면서 하한에 못 미쳐 **공고일 주 축**을 걷은 것이다(J-2 ② 의 2026-12-25 갱신)."""

    SYMMETRIC_DIFFERENCE = "SYMMETRIC_DIFFERENCE"
    SUBSET_PAIR_LIMIT_EXCEEDED = "SUBSET_PAIR_LIMIT_EXCEEDED"
    BUNDLE_SIDE_BELOW_FLOOR = "BUNDLE_SIDE_BELOW_FLOOR"


@dataclass(frozen=True)
class BucketMembers:
    """묶음 하나의 **행 색인** — 산출물에 들어가지 않는다(계산 안에서만 산다)."""

    value: str
    side: BundleSide | None
    rows: tuple[int, ...]


@dataclass(frozen=True)
class FoldedAxis:
    """② 를 적용한 뒤의 한 쪽 — 싣는 묶음들과 「그 밖」 하나다."""

    kept: tuple[BucketMembers, ...]
    other: BucketMembers | None
    folded_bucket_count: int


@dataclass(frozen=True)
class PlacementBucket:
    """Q-8 — 묶음 하나의 값. 하한에 못 미쳐 접힌 「그 밖」은 건수만 낸다."""

    value: str
    side: BundleSide | None
    notice_count: int
    folded_bucket_count: int
    candidate_rates: tuple[CandidateRate, ...] | None
    minimum_neighbour_overlap: float | None


@dataclass(frozen=True)
class PlacementAxis:
    axis: PlacementAxisName
    buckets: tuple[PlacementBucket, ...]
    withheld: AxisWithholdReason | None


@dataclass(frozen=True)
class AgencyCandidateSplit:
    """Q-8 — 후보 하나에서 기관들의 비율이 양 끝과 가운데로 갈린 **수**."""

    candidate: CandidateName
    high_count: int
    low_count: int
    middle_count: int


@dataclass(frozen=True)
class AgencySpread:
    """Q-8 · J-2 ④ — 기관 단위의 한결같음.

    기관이 `AGENCY_COUNT_FLOOR` 곳에 못 미치면 그 **수만** 낸다. 갈래마다의 공고 수 · 기관
    코드 · 기관별 값은 어느 때에도 싣지 않는다 — 기관이 하나인 갈래에서 그것은 그 기관의
    값이다."""

    qualifying_agency_count: int
    notice_count: int | None
    candidates: tuple[AgencyCandidateSplit, ...]


def fold_buckets(
    members: Sequence[BucketMembers], *, min_sample_count: int
) -> FoldedAxis:
    """② — 하한에 못 미치는 묶음을 「그 밖」으로 모은다.

    「그 밖」이 0 보다 크면서 하한에 못 미치면 가장 작은 묶음을 더 합친다(같은 수면 이름이
    앞선 쪽). 더 합칠 묶음이 없으면 멈춘다 — 그때 「그 밖」이 그 쪽 전체다.

    **그 꼴은 건수만 싣는 것으로 닫히지 않는다**: 군 전체의 비율이 함께 실리므로 다른 쪽의
    묶음들을 빼면 그 쪽의 값이 남는다. 그래서 축을 싣는 쪽이 그 군의 공고일 주 축을 통째로
    걷는다(J-2 ② 의 2026-12-25 갱신 · `AxisWithholdReason.BUNDLE_SIDE_BELOW_FLOOR`).

    `members` 는 한 쪽의 묶음들이므로 「그 밖」의 쪽도 그 쪽이다."""
    kept = [item for item in members if len(item.rows) >= min_sample_count]
    folded = [item for item in members if len(item.rows) < min_sample_count]
    while folded and sum(len(item.rows) for item in folded) < min_sample_count and kept:
        kept.sort(key=lambda item: (len(item.rows), item.value))
        folded.append(kept.pop(0))
    ordered = tuple(sorted(kept, key=lambda item: item.value))
    if not folded:
        return FoldedAxis(ordered, None, 0)
    return FoldedAxis(
        kept=ordered,
        other=BucketMembers(
            OTHER_BUCKET_VALUE,
            folded[0].side,
            tuple(sorted(row for item in folded for row in item.rows)),
        ),
        folded_bucket_count=len(folded),
    )


def axis_members(parts: Sequence[FoldedAxis]) -> tuple[BucketMembers, ...]:
    """한 축의 묶음 전부(쪽마다 접은 결과를 이어 붙이고 「그 밖」도 묶음으로 센다)."""
    members: list[BucketMembers] = []
    for part in parts:
        members.extend(part.kept)
        if part.other is not None:
            members.append(part.other)
    return tuple(members)


def contingency_table(
    rows: Sequence[BucketMembers], columns: Sequence[BucketMembers]
) -> np.ndarray:
    """두 축의 묶음이 겹치는 공고 수 — ③ 이 부분집합 짝을 세는 재료다."""
    column_sets = [frozenset(column.rows) for column in columns]
    return np.asarray(
        [[len(frozenset(row.rows) & column) for column in column_sets] for row in rows],
        dtype=np.int64,
    ).reshape(len(rows), len(columns))


def subset_pair_verdict(
    table: np.ndarray, *, min_sample_count: int
) -> AxisWithholdReason | None:
    """③ — 부분집합 짝 **전부**의 대칭차를 보고, 0 보다 크고 하한보다 작은 짝이 하나라도
    있으면 업무구분 축을 걷는다.

    한쪽이 다른 쪽을 품는 짝만 보면 서로 한 건씩 어긋난 짝을 놓치므로 짝을 전부 센다. 묶음이
    서로소라 부분집합의 교집합 크기는 분할표의 부분합이고(`선택자 @ 표 @ 선택자ᵀ`),
    공집합끼리의 짝은 대칭차가 0 이라 저절로 빠진다."""
    rows, columns = table.shape
    if (1 << rows) * (1 << columns) > SUBSET_PAIR_LIMIT:
        return AxisWithholdReason.SUBSET_PAIR_LIMIT_EXCEEDED
    row_selectors = _selectors(rows)
    column_selectors = _selectors(columns)
    intersection = row_selectors @ table @ column_selectors.T
    sizes = (row_selectors @ table.sum(axis=1))[:, None] + (
        column_selectors @ table.sum(axis=0)
    )[None, :]
    difference = sizes - 2 * intersection
    violating = (difference > 0) & (difference < min_sample_count)
    return AxisWithholdReason.SYMMETRIC_DIFFERENCE if violating.any() else None


def _selectors(count: int) -> np.ndarray:
    """`count` 개의 묶음에서 고를 수 있는 부분집합 전부 — 행마다 0/1 지표다."""
    return np.asarray(
        (np.arange(1 << count)[:, None] >> np.arange(count)) & 1, dtype=np.int64
    )


def axis_report(
    axis: PlacementAxisName,
    parts: Sequence[FoldedAxis],
    *,
    positions: np.ndarray,
    matches: np.ndarray,
    withheld: AxisWithholdReason | None,
) -> PlacementAxis:
    """Q-8 — 묶음마다 건수 · 후보별 비율 · Q-4 열넷의 최솟값. 「그 밖」은 건수만 낸다."""
    if withheld is not None:
        return PlacementAxis(axis, (), withheld)
    buckets: list[PlacementBucket] = []
    for part in parts:
        buckets.extend(
            PlacementBucket(
                value=item.value,
                side=item.side,
                notice_count=len(item.rows),
                folded_bucket_count=0,
                candidate_rates=candidate_rates(matches[:, list(item.rows)]),
                minimum_neighbour_overlap=_minimum_overlap(positions[list(item.rows)]),
            )
            for item in part.kept
        )
        if part.other is None:
            continue
        buckets.append(
            PlacementBucket(
                value=part.other.value,
                side=part.other.side,
                notice_count=len(part.other.rows),
                folded_bucket_count=part.folded_bucket_count,
                candidate_rates=None,
                minimum_neighbour_overlap=None,
            )
        )
    return PlacementAxis(axis, tuple(buckets), None)


def _minimum_overlap(positions: np.ndarray) -> float | None:
    """묶음의 Q-4 열넷 가운데 최솟값 — 공고가 둘 미만이면 열넷이 서지 않는다."""
    overlap = neighbour_overlap(positions)
    return min(overlap) if overlap else None


def agency_spread(
    agency_codes: Sequence[str | None], *, matches: np.ndarray
) -> AgencySpread:
    """Q-8 · J-2 ④ — 공고가 `AGENCY_NOTICE_FLOOR` 건 이상인 수요기관을 세고, 그런 기관이
    `AGENCY_COUNT_FLOOR` 곳 이상일 때만 후보마다 비율의 양 끝과 가운데를 센다.

    코드가 없는 공고는 **기관 단위가 없으므로** 세지 않는다 — 없는 것을 한 묶음으로 모으면
    서로 다른 기관이 한 기관이 되어 공고 수 문턱을 거짓으로 넘고, 그 묶음의 비율이 「한
    기관의 한결같음」으로 읽힌다.

    기관 코드는 이 함수 **안에서만** 산다 — 돌려주는 것은 수뿐이다(L-10)."""
    groups: dict[str, list[int]] = {}
    for position, code in enumerate(agency_codes):
        if code is None:
            continue
        groups.setdefault(code, []).append(position)
    qualifying = [rows for rows in groups.values() if len(rows) >= AGENCY_NOTICE_FLOOR]
    if len(qualifying) < AGENCY_COUNT_FLOOR:
        return AgencySpread(len(qualifying), None, ())
    return AgencySpread(
        qualifying_agency_count=len(qualifying),
        notice_count=sum(len(rows) for rows in qualifying),
        candidates=tuple(
            _agency_split(grid.name, row, qualifying)
            for grid, row in zip(CANDIDATE_GRIDS, matches, strict=True)
        ),
    )


def _agency_split(
    name: CandidateName, row: np.ndarray, qualifying: Sequence[Sequence[int]]
) -> AgencyCandidateSplit:
    rates = np.asarray([row[list(rows)].mean() for rows in qualifying])
    high = int((rates >= AGENCY_HIGH_RATE).sum())
    low = int((rates <= AGENCY_LOW_RATE).sum())
    return AgencyCandidateSplit(name, high, low, len(qualifying) - high - low)
