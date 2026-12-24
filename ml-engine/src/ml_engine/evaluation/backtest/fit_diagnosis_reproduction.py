"""`ml_engine.evaluation.backtest.fit_diagnosis_reproduction` — 판정 JSON 의 적합도
칸을 다시 계산해 **같은가**를 본다(16G G-1).

이 대조가 진단의 관문이다. 다시 계산한 값이 판정 JSON 과 하나라도 다르면 뒤의 집계는
「무엇의 까닭」인지 모르는 수가 된다 — 그래서 허용 오차를 두지 않고, 다르면 그 사실만
내고 멈춘다.

판정 JSON 은 판 셋을 담은 문서(`variants`)일 수도, 판 하나의 문서일 수도 있다. 멈춤
산출물은 `variant` 가 문자열이고 판정은 객체다(`report._variant`) — 둘 다 받는다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from enum import StrEnum
from typing import Final

from ml_engine.evaluation.backtest.fit import FitResult
from ml_engine.registry.artifact import JsonValue

_RATIO_FIELDS: Final[tuple[str, str, str]] = (
    "ks_statistic",
    "p_value",
    "max_bin_deviation",
)
"""판정 JSON 의 적합도 칸 가운데 비율·통계량 셋 — 표본 수는 형이 달라 따로 본다."""


class ReproductionIssue(StrEnum):
    VARIANT_ABSENT = "VARIANT_ABSENT"
    FIT_ABSENT = "FIT_ABSENT"
    FIT_MALFORMED = "FIT_MALFORMED"
    VALUE_MISMATCH = "VALUE_MISMATCH"


@dataclass(frozen=True)
class FitValues:
    """적합도의 네 칸 — 판정 JSON 이 싣는 이름 그대로다."""

    sample_count: int
    ks_statistic: float
    p_value: float
    max_bin_deviation: float


@dataclass(frozen=True)
class BoardReproduction:
    variant: str
    recomputed: FitValues
    recorded: FitValues | None
    issue: ReproductionIssue | None


@dataclass(frozen=True)
class Reproduction:
    matches: bool
    boards: tuple[BoardReproduction, ...]


def fit_values(result: FitResult) -> FitValues:
    return FitValues(
        sample_count=result.sample_count,
        ks_statistic=result.ks_statistic,
        p_value=result.p_value,
        max_bin_deviation=result.max_bin_deviation,
    )


def reproduce(
    document: JsonValue, boards: Sequence[tuple[str, FitResult]]
) -> Reproduction:
    """판마다 다시 계산한 적합도를 문서의 같은 판과 견준다."""
    entries = _entries(document)
    reproductions = tuple(
        _board(variant, fit_values(result), entries) for variant, result in boards
    )
    return Reproduction(
        matches=all(item.issue is None for item in reproductions),
        boards=reproductions,
    )


def _board(
    variant: str, recomputed: FitValues, entries: Sequence[JsonValue]
) -> BoardReproduction:
    entry = _entry_of(variant, entries)
    if entry is None:
        return BoardReproduction(
            variant, recomputed, None, ReproductionIssue.VARIANT_ABSENT
        )
    recorded = _recorded(entry)
    if isinstance(recorded, ReproductionIssue):
        return BoardReproduction(variant, recomputed, None, recorded)
    issue = None if recorded == recomputed else ReproductionIssue.VALUE_MISMATCH
    return BoardReproduction(variant, recomputed, recorded, issue)


def _entries(document: JsonValue) -> tuple[JsonValue, ...]:
    if not isinstance(document, dict):
        return ()
    listed = document.get("variants")
    if isinstance(listed, list):
        return tuple(listed)
    return (document,)


def _entry_of(variant: str, entries: Sequence[JsonValue]) -> JsonValue | None:
    for entry in entries:
        if isinstance(entry, dict) and _label(entry.get("variant")) == variant:
            return entry
    return None


def _label(value: JsonValue) -> str | None:
    if isinstance(value, str):
        return value
    if isinstance(value, dict):
        inner = value.get("variant")
        return inner if isinstance(inner, str) else None
    return None


def _recorded(entry: JsonValue) -> FitValues | ReproductionIssue:
    fit = entry.get("distribution_fit") if isinstance(entry, dict) else None
    if fit is None:
        return ReproductionIssue.FIT_ABSENT
    if not isinstance(fit, dict):
        return ReproductionIssue.FIT_MALFORMED
    count = fit.get("sample_count")
    if isinstance(count, bool) or not isinstance(count, int):
        return ReproductionIssue.FIT_MALFORMED
    numbers: list[float] = []
    for name in _RATIO_FIELDS:
        value = fit.get(name)
        if isinstance(value, bool) or not isinstance(value, int | float):
            return ReproductionIssue.FIT_MALFORMED
        numbers.append(float(value))
    statistic, probability, deviation = numbers
    return FitValues(count, statistic, probability, deviation)
