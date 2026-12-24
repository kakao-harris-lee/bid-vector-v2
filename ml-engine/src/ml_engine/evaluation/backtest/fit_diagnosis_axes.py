"""G-9 의 **축 어휘** — 묶음 이름과 그 값을 뽑는 자리.

계산(`fit_diagnosis`)에서 떼어 낸 잎 모듈이다. 축의 이름 · 값이 없는 자리의 표지 · 개찰 주
표지의 꼴은 산출물의 어휘이고, 묶는 일(하한 · 평균 · KS)은 계산이다 — 둘을 한 파일에 두면
파일 줄 수 래칫이 먼저 선다(수정 r1 에서 실제로 섰다).

여기에는 정책도 판정 조립도 없다. 공고 한 건에서 **문자열 하나**를 뽑는 것이 전부다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from datetime import date
from enum import StrEnum
from typing import Final

from ml_engine.evaluation.backtest.exclusions import AdmittedNotice


class AxisName(StrEnum):
    BUSINESS_DIVISION = "BUSINESS_DIVISION"
    PROCUREMENT_CLASS = "PROCUREMENT_CLASS"
    PRICE_DECISION_METHOD = "PRICE_DECISION_METHOD"
    OPENING_WEEK = "OPENING_WEEK"


_WEEK_LABEL_DIGITS: Final[int] = 2
"""개찰 주 표지의 자릿수 — `2026-W05` 처럼 0 을 채운다(운영 어휘와 같은 꼴 · 문자열 정렬)."""

_ABSENT_AXIS_VALUE: Final[str] = "ABSENT"
"""축 값이 없는 공고의 자리 — 없는 것을 조용히 버리지 않고 한 묶음으로 센다."""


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


def axis_value(name: AxisName, item: AdmittedNotice) -> str:
    if name is AxisName.BUSINESS_DIVISION:
        return str(item.row.notice.category)
    if name is AxisName.PROCUREMENT_CLASS:
        return _or_absent(item.row.notice.procurement_class_code)
    if name is AxisName.PRICE_DECISION_METHOD:
        return _or_absent(item.row.notice.prearranged_price_decision_method)
    return opening_week(item.opened_on)


def agency_variety(notices: Sequence[AdmittedNotice]) -> int:
    """수요기관의 **가짓수**만 센다 — 코드 자체는 출력에 싣지 않는다(16G H-2)."""
    return len({item.row.notice.demand_agency_code for item in notices})


def opening_week(value: date) -> str:
    """`2026-W41` 꼴 — 주 번호는 **두 자리로 0 을 채운다**(cr r1 L-2).

    운영 어휘(`--first-week 2026-W41` · 스냅숏 이름 `m16-2026-W41`)와 같은 꼴이어야 하고,
    묶음을 문자열로 정렬하므로 채우지 않으면 `2026-W5` 가 `2026-W41` 뒤로 간다."""
    calendar = value.isocalendar()
    return f"{calendar.year}-W{str(calendar.week).zfill(_WEEK_LABEL_DIGITS)}"


def _or_absent(value: str | None) -> str:
    return _ABSENT_AXIS_VALUE if value is None else value
