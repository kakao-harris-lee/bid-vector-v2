"""`ml_engine.evaluation.backtest.fit_diagnosis` — 제도 분포 적합도가 거부한 **까닭**을
재는 진단(M16/16G, 계약 G-1 ~ G-10).

판정하지 않는다. 적합도의 네 칸을 다시 계산해 판정 JSON 과 같은지 확인하고(G-1 관문),
같으면 거부의 까닭 후보를 가르는 집계를 낸다 — 판 · 예가 범위 쌍 · 다른 축 · 창마다.

**읽기 쪽만 부른다**(16G H-1): 판독 · 합치기 · 승인(`admit_rows`) · 판 술어 · 적합도 ·
창 계획이 전부다. 채점 조율(`run`) · 전략(`strategies`) · 판정 조립(`verdict`)을 import
하지 않고, 그 사실은 import 계약과 AST test 가 잠근다.

**정책 값을 읽지 않는다** — 뜻은 「정책 객체의 **속성 접근**이 없다」이다(cr r1). 구간 수 ·
추첨 수 · 「그 밖」 하한 · seed · 판 술어의 한도는 CLI 가 풀어 넘기고, 정책 **객체 자체**는
승인 · 적합도 · 창 계획에 그대로 건네진다(그 함수들이 자기 값을 읽는다). 판정 경로의 정책
쓰임 명단은 판정 경로만 재야 하고, 진단이 그 명단에 자리를 만들면 명단이 재는 것이 흐려진다.

출력은 집계뿐이다(16G H-2) — 공고 키 해시 · 수요기관 코드 · 금액 · 건별 값을 담을 칸이
타입에 없다. 수요기관은 군마다 **가짓수**만 낸다. 건수가 하한에 못 미치는 묶음은
「그 밖」으로 접고 계수만 남긴다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import asdict, dataclass, replace
from datetime import date
from enum import StrEnum
from json import dumps
from typing import Final

import numpy as np

from ml_engine.evaluation.backtest.combine import ScoringSnapshot, SnapshotAnchor
from ml_engine.evaluation.backtest.exclusions import (
    AdmittedNotice,
    admit_rows,
    is_narrow_reserve_range,
)
from ml_engine.evaluation.backtest.fit import (
    FitRejectionReason,
    FitResult,
    check_institutional_fit,
    institutional_reference_sample,
    normalized_assessment_ratios,
    normalized_unstratified_sample,
)
from ml_engine.evaluation.backtest.fit_diagnosis_positions import (
    PositionSummary,
    ReferenceComparison,
    compare_references,
    summarize_positions,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import (
    MATCH_TOLERANCE_WON,
    DrawSummary,
    PlacementSummary,
    UniformitySummary,
    diagnose_prices,
)
from ml_engine.evaluation.backtest.fit_diagnosis_reproduction import (
    BoardReproduction,
    FitValues,
    Reproduction,
    reproduce,
)
from ml_engine.evaluation.backtest.fit_diagnosis_windows import (
    BoardWindows,
    WindowReport,
    window_boards,
)
from ml_engine.evaluation.backtest.policy import StrategyBacktestPolicy
from ml_engine.evaluation.backtest.variants import SampleVariant
from ml_engine.registry.artifact import JsonValue

DIAGNOSIS_SCHEMA_VERSION: Final[str] = "fit-diagnosis-v1"


class GroupKind(StrEnum):
    """군의 종류 — 범위 쌍은 값(시작률·종료률)을 함께 싣고, 하한에 못 미쳐 접힌 쌍들은
    `OTHER_RANGE_PAIRS` 하나로 모아 계수만 남긴다."""

    ALL = "ALL"
    NARROW = "NARROW"
    WIDE = "WIDE"
    RANGE_PAIR = "RANGE_PAIR"
    OTHER_RANGE_PAIRS = "OTHER_RANGE_PAIRS"


class AxisName(StrEnum):
    BUSINESS_DIVISION = "BUSINESS_DIVISION"
    PROCUREMENT_CLASS = "PROCUREMENT_CLASS"
    PRICE_DECISION_METHOD = "PRICE_DECISION_METHOD"
    OPENING_WEEK = "OPENING_WEEK"


_MIRRORED_BOARDS: Final[tuple[tuple[str, str], ...]] = (
    (
        str(SampleVariant.EXCLUDE_ESTIMATED_LOCAL_GOVERNMENT),
        str(SampleVariant.MAIN),
    ),
)
"""`(판, 견줄 판)` — 다시 계산하지 않고 **기록끼리** 견주는 판(16G 계약 갱신 ②).

셋째 판(민감도 b)은 지자체 추정 접두 목록이 **비어 있어** 주 판과 같은 표본이다
(`records.ESTIMATED_LOCAL_AGENCY_PREFIXES`, D-6G-21). 그 전제를 계약 문면이 아니라 이
등식이 든다 — 목록이 채워지는 날(`OPEN-DEC-09`) 두 기록이 갈려 G-1 이 멈춘다."""

_WEEK_LABEL_DIGITS: Final[int] = 2
"""개찰 주 표지의 자릿수 — `2026-W05` 처럼 0 을 채운다(운영 어휘와 같은 꼴 · 문자열 정렬)."""

_ABSENT_AXIS_VALUE: Final[str] = "ABSENT"
"""축 값이 없는 공고의 자리 — 없는 것을 조용히 버리지 않고 한 묶음으로 센다."""


@dataclass(frozen=True)
class DiagnosisConstants:
    """채점이 정책에서 읽는 값 가운데 진단이 **값으로** 받는 것들."""

    reserve_price_count: int
    draw_count: int
    min_sample_count: int
    fit_seed: int
    wide_reserve_half_width: float
    """민감도 a 의 판 술어가 쓰는 한도 — 채점이 쓰는 값과 같아야 G-1 이 선다(다르면 판
    둘의 표본이 갈려 재현 대조가 멈춘다). CLI 가 정책에서 읽어 넘긴 값과 같은지는
    `tests/app/test_fit_diagnosis_cli.py` 의 칸별 등식 test 가 잠근다."""


@dataclass(frozen=True)
class DiagnosisRequest:
    snapshot: ScoringSnapshot
    policy: StrategyBacktestPolicy
    constants: DiagnosisConstants
    policy_version: str
    policy_checksum: str
    verdict_document: JsonValue


@dataclass(frozen=True)
class AxisBucket:
    """G-9 의 묶음 하나 — 계약이 적은 값 셋(`u` 의 평균 · 표준편차 · KS 통계량)을 낸다."""

    value: str
    notice_count: int
    position_mean: float | None
    position_standard_deviation: float | None
    ks_statistic: float | None


@dataclass(frozen=True)
class AxisReport:
    axis: AxisName
    buckets: tuple[AxisBucket, ...]
    folded_bucket_count: int
    folded_notice_count: int


@dataclass(frozen=True)
class DenominatorSummary:
    """G-6 — 두 출처의 기초금액이 다른 공고 수와, 분모를 투찰 시점 값으로 바꾼 요약."""

    mismatch_count: int
    bid_time_positions: PositionSummary | None


@dataclass(frozen=True)
class GroupReport:
    kind: GroupKind
    begin_rate: float | None
    end_rate: float | None
    folded_pair_count: int | None
    notice_count: int
    agency_variety: int
    positions: PositionSummary | None
    placement: PlacementSummary | None
    draws: DrawSummary | None
    uniformity: UniformitySummary | None
    denominator: DenominatorSummary | None
    references: ReferenceComparison | None
    axes: tuple[AxisReport, ...]


@dataclass(frozen=True)
class Diagnosis:
    schema_version: str
    policy_version: str
    policy_checksum: str
    snapshots: tuple[SnapshotAnchor, ...]
    period_start: str
    period_end: str
    admitted_count: int
    excluded_count: int
    match_tolerance_won: float
    """원 단위 판정의 허용 폭(원) — G-5 의 「맞음」과 G-4 의 「끝에 닿음」이 이 값으로
    갈리고, 그래서 G-7 의 모집단도 이 값이 정한다(cr r1 M-5). 읽는 쪽이 문서만 보고 그
    뜻을 알아야 하므로 집계와 같은 자리에 싣는다."""
    reproduction: Reproduction
    groups: tuple[GroupReport, ...]
    windows: tuple[BoardWindows, ...]


RECORD_TYPES: Final[tuple[type, ...]] = (
    Diagnosis,
    Reproduction,
    BoardReproduction,
    FitValues,
    SnapshotAnchor,
    GroupReport,
    PositionSummary,
    PlacementSummary,
    DrawSummary,
    UniformitySummary,
    DenominatorSummary,
    ReferenceComparison,
    AxisReport,
    AxisBucket,
    BoardWindows,
    WindowReport,
)
"""출력 레코드 전부 — 「식별 칸이 없다」를 **타입 트리 전수**로 재는 test 의 모집단이다
(열거가 아니라 이 상수가 유일 출처이므로, 레코드를 더하면 여기에도 더해야 한다)."""


@dataclass(frozen=True)
class _Context:
    policy: StrategyBacktestPolicy
    constants: DiagnosisConstants
    stratified: np.ndarray
    unstratified: np.ndarray


def diagnose(request: DiagnosisRequest) -> Diagnosis:
    """진단 한 번. 승인 → 판 가르기 → G-1 관문 → 군마다 집계 → 창."""
    admission = admit_rows(request.snapshot.rows, request.policy)
    admitted = admission.admitted
    limit = request.constants.wide_reserve_half_width
    narrow = tuple(item for item in admitted if is_narrow_reserve_range(item, limit))
    wide = tuple(item for item in admitted if not is_narrow_reserve_range(item, limit))
    context = _context(request)
    return Diagnosis(
        schema_version=DIAGNOSIS_SCHEMA_VERSION,
        policy_version=request.policy_version,
        policy_checksum=request.policy_checksum,
        snapshots=request.snapshot.anchors,
        period_start=request.snapshot.period_start.isoformat(),
        period_end=request.snapshot.period_end.isoformat(),
        admitted_count=len(admitted),
        excluded_count=len(admission.excluded),
        match_tolerance_won=MATCH_TOLERANCE_WON,
        reproduction=reproduce(
            request.verdict_document,
            _boards(admitted, narrow, context),
            _MIRRORED_BOARDS,
        ),
        groups=_groups(admitted, narrow, wide, context),
        windows=window_boards(admitted, narrow, request.policy),
    )


def canonical_diagnosis_bytes(diagnosis: Diagnosis) -> bytes:
    """키 정렬 · 구분자 고정 · `allow_nan=False` — 같은 입력이면 같은 바이트다.

    출력 JSON 은 레코드를 그대로 직렬화한 것이라, 타입에 없는 칸은 JSON 에도 없다."""
    return dumps(
        asdict(diagnosis), sort_keys=True, separators=(",", ":"), allow_nan=False
    ).encode("utf-8")


def canonical_reproduction_bytes(reproduction: Reproduction) -> bytes:
    """G-1 관문이 멈출 때 내는 비교 결과 — 같은 규칙으로 직렬화한다."""
    return dumps(
        asdict(reproduction), sort_keys=True, separators=(",", ":"), allow_nan=False
    ).encode("utf-8")


def _context(request: DiagnosisRequest) -> _Context:
    constants = request.constants
    stratified = institutional_reference_sample(request.policy, constants.fit_seed)
    return _Context(
        policy=request.policy,
        constants=constants,
        stratified=stratified,
        # 두 기준의 **분해능이 같아야** KS 비교가 기준 표본 크기 차이를 보지 않는다.
        # 같은 seed 를 주므로 둘은 같은 균등 난수에서 나온 **결합된** 표본이다(독립 표본이
        # 아니다 — 각각의 주변 분포는 옳고, 둘의 차를 볼 때는 공통 난수라 분산이 줄어드는
        # 쪽이다). 보고가 두 통계량을 나란히 낼 때 그 사실을 함께 적는다.
        unstratified=normalized_unstratified_sample(
            constants.fit_seed,
            count=int(stratified.size),
            reserve_price_count=constants.reserve_price_count,
            draw_count=constants.draw_count,
        ),
    )


def _boards(
    admitted: Sequence[AdmittedNotice],
    narrow: Sequence[AdmittedNotice],
    context: _Context,
) -> tuple[tuple[str, FitResult], ...]:
    seed = context.constants.fit_seed
    return (
        (
            str(SampleVariant.MAIN),
            check_institutional_fit(admitted, context.policy, seed=seed),
        ),
        (
            str(SampleVariant.EXCLUDE_WIDE_RESERVE_RANGE),
            check_institutional_fit(narrow, context.policy, seed=seed),
        ),
    )


def _groups(
    admitted: Sequence[AdmittedNotice],
    narrow: Sequence[AdmittedNotice],
    wide: Sequence[AdmittedNotice],
    context: _Context,
) -> tuple[GroupReport, ...]:
    reports = [
        _report(GroupKind.ALL, admitted, context),
        _report(GroupKind.NARROW, narrow, context),
        _report(GroupKind.WIDE, wide, context),
    ]
    pairs: dict[tuple[float, float], list[AdmittedNotice]] = {}
    for item in admitted:
        key = (item.reserve_range_begin_rate, item.reserve_range_end_rate)
        pairs.setdefault(key, []).append(item)
    folded: list[AdmittedNotice] = []
    folded_pairs = 0
    for (begin, end), members in sorted(pairs.items()):
        if len(members) < context.constants.min_sample_count:
            folded.extend(members)
            folded_pairs += 1
            continue
        reports.append(
            _report(
                GroupKind.RANGE_PAIR, members, context, begin_rate=begin, end_rate=end
            )
        )
    if folded:
        reports.append(
            _counts_only(
                GroupKind.OTHER_RANGE_PAIRS, folded, folded_pair_count=folded_pairs
            )
        )
    return tuple(reports)


def _counts_only(
    kind: GroupKind,
    notices: Sequence[AdmittedNotice],
    *,
    begin_rate: float | None = None,
    end_rate: float | None = None,
    folded_pair_count: int | None = None,
) -> GroupReport:
    """하한에 못 미치는 군 — **계수만** 남긴다(값을 내면 건별 값이 된다, H-2).

    G-6 의 불일치는 계수이므로 여기서도 낸다(cr r1 L-4) — 계약 G-6 의 「값이 다른 공고의
    수를 군마다 내고」는 접힌 군에도 걸린다. 비는 것은 분모를 바꾼 **요약** 쪽이다."""
    return GroupReport(
        kind=kind,
        begin_rate=begin_rate,
        end_rate=end_rate,
        folded_pair_count=folded_pair_count,
        notice_count=len(notices),
        agency_variety=_agency_variety(notices),
        positions=None,
        placement=None,
        draws=None,
        uniformity=None,
        denominator=DenominatorSummary(_mismatch(notices), None),
        references=None,
        axes=(),
    )


def _report(
    kind: GroupKind,
    notices: Sequence[AdmittedNotice],
    context: _Context,
    *,
    begin_rate: float | None = None,
    end_rate: float | None = None,
) -> GroupReport:
    if len(notices) < context.constants.min_sample_count:
        # 하한은 **값 칸 전부**에 걸린다(계약 갱신 ②) — 앞 판은 기준 대조만 껐고 평균 ·
        # 구간 비율 · 분위수는 그대로 나갔다(건수가 한둘인 군에서 그것은 건별 값이다).
        return _counts_only(kind, notices, begin_rate=begin_rate, end_rate=end_rate)
    values = _positions(notices)
    prices = diagnose_prices(
        notices,
        reserve_price_count=context.constants.reserve_price_count,
        draw_count=context.constants.draw_count,
        min_sample_count=context.constants.min_sample_count,
    )
    return GroupReport(
        kind=kind,
        begin_rate=begin_rate,
        end_rate=end_rate,
        folded_pair_count=None,
        notice_count=len(notices),
        agency_variety=_agency_variety(notices),
        positions=_summary(values, context),
        placement=prices.placement,
        draws=prices.draws,
        uniformity=prices.uniformity,
        denominator=_denominator(notices, context, kind=kind),
        references=_references(values, context),
        axes=_axes(notices, context),
    )


def _positions(notices: Sequence[AdmittedNotice]) -> np.ndarray | None:
    values = normalized_assessment_ratios(notices)
    return None if isinstance(values, FitRejectionReason) else values


def _summary(values: np.ndarray | None, context: _Context) -> PositionSummary | None:
    """요약은 **하한을 넘은 군에서만** 불린다 — 기준 대조를 끄는 갈래가 없다(계약 갱신 ②
    뒤로 하한 아래의 군은 요약 자체를 내지 않는다)."""
    if values is None:
        return None
    return summarize_positions(
        values,
        context.stratified,
        bin_count=context.constants.reserve_price_count,
    )


def _references(
    values: np.ndarray | None, context: _Context
) -> ReferenceComparison | None:
    if values is None:
        return None
    return compare_references(
        values, stratified=context.stratified, unstratified=context.unstratified
    )


def _mismatch(notices: Sequence[AdmittedNotice]) -> int:
    """두 출처의 기초금액이 다른 공고 수 — **계수**라 접힌 군에도 낸다(계약 G-6)."""
    return sum(not item.base_amount_matches for item in notices)


def _denominator(
    notices: Sequence[AdmittedNotice], context: _Context, *, kind: GroupKind
) -> DenominatorSummary:
    """분모를 **투찰 시점** 기초금액으로 바꾼 사본에 같은 정규화 함수를 다시 건다 —
    식을 두 번 적지 않는다. 바꾼 요약은 좁은 군·넓은 군에만 낸다(계약 G-6)."""
    if kind not in (GroupKind.NARROW, GroupKind.WIDE):
        return DenominatorSummary(_mismatch(notices), None)
    replaced = tuple(
        replace(item, opening_base_amount=item.base_amount) for item in notices
    )
    return DenominatorSummary(
        _mismatch(notices), _summary(_positions(replaced), context)
    )


def _axes(
    notices: Sequence[AdmittedNotice], context: _Context
) -> tuple[AxisReport, ...]:
    return tuple(_axis(name, notices, context) for name in AxisName)


def _axis(
    name: AxisName, notices: Sequence[AdmittedNotice], context: _Context
) -> AxisReport:
    buckets: dict[str, list[AdmittedNotice]] = {}
    for item in notices:
        buckets.setdefault(_axis_value(name, item), []).append(item)
    reports: list[AxisBucket] = []
    folded_buckets = 0
    folded_notices = 0
    for value, members in sorted(buckets.items()):
        if len(members) < context.constants.min_sample_count:
            folded_buckets += 1
            folded_notices += len(members)
            continue
        reports.append(_bucket(value, members, context))
    return AxisReport(name, tuple(reports), folded_buckets, folded_notices)


def _bucket(
    value: str, members: Sequence[AdmittedNotice], context: _Context
) -> AxisBucket:
    summary = _summary(_positions(members), context)
    return AxisBucket(
        value=value,
        notice_count=len(members),
        position_mean=None if summary is None else summary.mean,
        position_standard_deviation=(
            None if summary is None else summary.standard_deviation
        ),
        ks_statistic=None if summary is None else summary.ks_statistic,
    )


def _axis_value(name: AxisName, item: AdmittedNotice) -> str:
    if name is AxisName.BUSINESS_DIVISION:
        return str(item.row.notice.category)
    if name is AxisName.PROCUREMENT_CLASS:
        return _or_absent(item.row.notice.procurement_class_code)
    if name is AxisName.PRICE_DECISION_METHOD:
        return _or_absent(item.row.notice.prearranged_price_decision_method)
    return _opening_week(item.opened_on)


def _or_absent(value: str | None) -> str:
    return _ABSENT_AXIS_VALUE if value is None else value


def _opening_week(value: date) -> str:
    """`2026-W41` 꼴 — 주 번호는 **두 자리로 0 을 채운다**(cr r1 L-2).

    운영 어휘(`--first-week 2026-W41` · 스냅숏 이름 `m16-2026-W41`)와 같은 꼴이어야 하고,
    묶음을 문자열로 정렬하므로 채우지 않으면 `2026-W5` 가 `2026-W41` 뒤로 간다."""
    calendar = value.isocalendar()
    return f"{calendar.year}-W{str(calendar.week).zfill(_WEEK_LABEL_DIGITS)}"


def _agency_variety(notices: Sequence[AdmittedNotice]) -> int:
    """수요기관의 **가짓수**만 센다 — 코드 자체는 출력에 싣지 않는다(16G H-2)."""
    return len({item.row.notice.demand_agency_code for item in notices})
