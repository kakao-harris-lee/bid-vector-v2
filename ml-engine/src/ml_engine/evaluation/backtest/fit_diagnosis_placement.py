"""`ml_engine.evaluation.backtest.fit_diagnosis_placement` — 넓은 범위 군의 예비가격
배치를 재는 측정(M16/16H, 계약 Q-1 ~ Q-9 · J-1 ~ J-6).

**판정하지 않는다.** 채점을 다시 돌리지 않고 전략 비교도 하지 않는다 — 16F-3 의 판정 · 판정
보고 · 판정 JSON 과 16G 의 보고 · 산출물은 그대로다. 통계량은 기술 통계이고 문턱에 대어
「맞다 · 아니다」를 적지 않는다. 크기를 읽는 눈금은 문턱이 아니라 같은 산출물에 함께 싣는
대조다 — 좁은 군과 합성 모집단 열셋(J-3)이다.

**읽는 길은 16G 의 것이다**(J-1): 판독 · 합치기 · 승인 · 판 술어 · 위치의 정규화 · 1 원 규칙 ·
분위수 방식을 그 함수 그대로 부른다. 채점 조율 · 전략 · 판정 조립은 import 하지 않고, 그
사실은 import 계약과 AST test 가 잠근다(16G 와 같은 계약의 대상이다).

**정책 값을 읽지 않는다** — 구간 수 · 추첨 수 · 하한 · seed · 넓은 범위의 반폭은 CLI 가 풀어
넘기고(L-4), 정책 **객체 자체**는 기준 표본과 승인에 그대로 건네진다(그 함수들이 자기 값을
읽는다). 계약이 정한 수는 `fit_diagnosis_placement_constants` 한 자리에 모인다(L-3).

출력은 집계뿐이고 **차분으로도 건별 값이 나오지 않아야 한다**(J-2) — 공고 키 해시 · 수요기관
코드 · 금액 · 건별 값을 실을 칸이 타입에 없고(L-10), 겹치는 묶음의 규칙 다섯이 하한 미만
묶음의 값을 빼기로 얻는 길을 막는다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import asdict, dataclass
from json import dumps
from typing import Final

from ml_engine.evaluation.backtest.combine import ScoringSnapshot, SnapshotAnchor
from ml_engine.evaluation.backtest.exclusions import (
    AdmittedNotice,
    admit_rows,
    is_narrow_reserve_range,
)
from ml_engine.evaluation.backtest.fit_diagnosis import DiagnosisConstants, GroupKind
from ml_engine.evaluation.backtest.fit_diagnosis_placement_buckets import (
    AgencyCandidateSplit,
    AgencySpread,
    PlacementAxis,
    PlacementBucket,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_candidates import (
    CandidatePartition,
    CandidateRate,
    ReadGrid,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_comparison import (
    Comparison,
    GroupComparison,
    PlacementValues,
    compare,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    DISCOVERY_LAST_NOTICE_DAY,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_group import (
    Calibration,
    GroupPlacement,
    group_input,
    group_placement,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_metrics import (
    DensitySummary,
    RankPosition,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_misfits import MisfitSummary
from ml_engine.evaluation.backtest.fit_diagnosis_placement_references import (
    ReferenceDistance,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import (
    MATCH_TOLERANCE_WON,
    diagnose_prices,
)
from ml_engine.evaluation.backtest.policy import StrategyBacktestPolicy
from ml_engine.registry.artifact import JsonValue

PLACEMENT_SCHEMA_VERSION: Final[str] = "fit-diagnosis-placement-v1"

MEASURED_GROUPS: Final[tuple[GroupKind, ...]] = (GroupKind.NARROW, GroupKind.WIDE)
"""계약이 고정한 군 **둘** — 좁은 군과 넓은 군이고 서로소다. 전체와 범위 쌍은 내지 않는다
(「재는 것」 머리 문단 · J-2 ①)."""


@dataclass(frozen=True)
class PlacementRequest:
    snapshot: ScoringSnapshot
    policy: StrategyBacktestPolicy
    constants: DiagnosisConstants
    policy_version: str
    policy_checksum: str
    diagnosis_document: JsonValue
    """16G 산출물(`fit-diagnosis.json`)을 읽은 것. 판정 JSON 은 읽지 않는다(L-5)."""


@dataclass(frozen=True)
class PlacementMeasurement:
    schema_version: str
    policy_version: str
    policy_checksum: str
    snapshots: tuple[SnapshotAnchor, ...]
    period_start: str
    period_end: str
    admitted_count: int
    excluded_count: int
    match_tolerance_won: float
    """원 단위 판정의 허용 폭(원) — Q-5 의 「칸 안」과 Q-1 의 「끝에 닿음」이 이 값으로 갈린다.
    읽는 쪽이 문서만 보고 그 뜻을 알아야 하므로 집계와 같은 자리에 싣는다(16G 와 같은 사유)."""
    discovery_last_notice_day: str
    """Q-6 · J-6 이 발견과 확인을 가르는 공고일 — 실행한 뒤에 옮기지 않았다는 것을 산출물이
    스스로 든다."""
    comparison: Comparison
    groups: tuple[GroupPlacement, ...]


RECORD_TYPES: Final[tuple[type, ...]] = (
    PlacementMeasurement,
    SnapshotAnchor,
    Comparison,
    GroupComparison,
    PlacementValues,
    GroupPlacement,
    RankPosition,
    DensitySummary,
    CandidateRate,
    CandidatePartition,
    ReadGrid,
    ReferenceDistance,
    PlacementAxis,
    PlacementBucket,
    AgencySpread,
    AgencyCandidateSplit,
    MisfitSummary,
    Calibration,
)
"""출력 레코드 전부 — 「식별 칸이 없다」를 **타입 트리 전수**로 재는 test 의 모집단이다
(열거가 아니라 이 상수가 유일 출처이므로, 레코드를 더하면 여기에도 더해야 한다, L-10)."""


def measure_placement(request: PlacementRequest) -> PlacementMeasurement:
    """측정 한 번. 승인 → 군 가르기 → Q-1 관문 → 군마다 집계.

    Q-1 이 서지 않으면 군의 집계를 **내지 않는다** — 다른 모집단을 읽은 것이므로 뒤의 수는
    「무엇의 배치」인지 모르는 수다."""
    admission = admit_rows(request.snapshot.rows, request.policy)
    groups = _groups(admission.admitted, request.constants)
    comparison = compare(
        request.diagnosis_document,
        tuple(
            (kind, _measured(notices, request.constants))
            for kind, notices in groups.items()
        ),
        policy_version=request.policy_version,
        policy_checksum=request.policy_checksum,
        anchors=request.snapshot.anchors,
    )
    return PlacementMeasurement(
        schema_version=PLACEMENT_SCHEMA_VERSION,
        policy_version=request.policy_version,
        policy_checksum=request.policy_checksum,
        snapshots=request.snapshot.anchors,
        period_start=request.snapshot.period_start.isoformat(),
        period_end=request.snapshot.period_end.isoformat(),
        admitted_count=len(admission.admitted),
        excluded_count=len(admission.excluded),
        match_tolerance_won=MATCH_TOLERANCE_WON,
        discovery_last_notice_day=DISCOVERY_LAST_NOTICE_DAY.isoformat(),
        comparison=comparison,
        groups=(
            ()
            if not comparison.matches
            else tuple(
                group_placement(
                    group_input(
                        kind,
                        notices,
                        reserve_price_count=request.constants.reserve_price_count,
                    ),
                    policy=request.policy,
                    constants=request.constants,
                )
                for kind, notices in groups.items()
            )
        ),
    )


def canonical_placement_bytes(measurement: PlacementMeasurement) -> bytes:
    """키 정렬 · 구분자 고정 · `allow_nan=False` — 같은 입력이면 같은 바이트다.

    출력 JSON 은 레코드를 그대로 직렬화한 것이라, 타입에 없는 칸은 JSON 에도 없다."""
    return dumps(
        asdict(measurement), sort_keys=True, separators=(",", ":"), allow_nan=False
    ).encode("utf-8")


def canonical_comparison_bytes(comparison: Comparison) -> bytes:
    """Q-1 관문이 멈출 때 내는 비교 결과 — 같은 규칙으로 직렬화한다."""
    return dumps(
        asdict(comparison), sort_keys=True, separators=(",", ":"), allow_nan=False
    ).encode("utf-8")


def _groups(
    admitted: Sequence[AdmittedNotice], constants: DiagnosisConstants
) -> dict[GroupKind, tuple[AdmittedNotice, ...]]:
    """민감도 a 의 술어로 가른 군 둘 — 서로소이고 합치면 승인 표본이다."""
    limit = constants.wide_reserve_half_width
    narrow = tuple(item for item in admitted if is_narrow_reserve_range(item, limit))
    wide = tuple(item for item in admitted if not is_narrow_reserve_range(item, limit))
    return dict(zip(MEASURED_GROUPS, (narrow, wide), strict=True))


def _measured(
    notices: Sequence[AdmittedNotice], constants: DiagnosisConstants
) -> PlacementValues:
    """Q-1 이 견주는 세 수를 **16G 의 그 함수**로 다시 센다(J-1)."""
    placement = diagnose_prices(
        notices,
        reserve_price_count=constants.reserve_price_count,
        draw_count=constants.draw_count,
        min_sample_count=constants.min_sample_count,
    ).placement
    return PlacementValues(
        notice_count=len(notices),
        one_per_bin_rate=placement.one_per_bin_rate,
        edge_touching_count=placement.edge_touching_count,
    )
