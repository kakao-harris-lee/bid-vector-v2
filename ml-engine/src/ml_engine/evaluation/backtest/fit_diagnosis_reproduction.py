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
    VARIANT_DUPLICATE = "VARIANT_DUPLICATE"
    FIT_ABSENT = "FIT_ABSENT"
    FIT_MALFORMED = "FIT_MALFORMED"
    VALUE_MISMATCH = "VALUE_MISMATCH"


@dataclass(frozen=True)
class FitValues:
    """적합도의 칸들 — 판정 JSON 이 싣는 이름 그대로다."""

    sample_count: int
    ks_statistic: float
    p_value: float
    max_bin_deviation: float
    rejection: str | None
    """거부 사유(거부하지 않았으면 `None`).

    값 넷만 견주면 **두 판이 모두 표본 부족**일 때 0 끼리 같아 통과한다(vr r1 L-2 가 그 꼴의
    문서로 실측했다). 사유가 다르면 다른 판정이므로 함께 견준다."""


class ReproductionBasis(StrEnum):
    """그 행의 `recomputed` 가 **어디서 왔는가**. 산출물 JSON 에 실리는 표지다(cr r2 LOW-1).

    `RECOMPUTED` 는 도구가 같은 입력으로 다시 계산한 값이고, `MIRRORED` 는 다시 계산하지
    않고 **다른 판의 기록**을 가져온 값이다. 이 칸이 없으면 JSON 만 읽는 쪽에서 셋째 판도
    다시 계산해 같았다고 읽힌다 — 계약이 하지 않겠다고 적은 바로 그 주장이다."""

    RECOMPUTED = "RECOMPUTED"
    MIRRORED = "MIRRORED"


@dataclass(frozen=True)
class BoardReproduction:
    """판 하나의 대조. `recomputed` 는 도구가 다시 계산한 값이고, **기록끼리 견주는 판**
    (`mirrors`)에서는 견줄 쪽의 기록이다 — 그 쪽이 없으면 `None` 이다. 어느 쪽인지는
    `basis` 가 말한다."""

    variant: str
    basis: ReproductionBasis
    recomputed: FitValues | None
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
        rejection=None if result.rejection is None else str(result.rejection),
    )


def reproduce(
    document: JsonValue,
    boards: Sequence[tuple[str, FitResult]],
    mirrors: Sequence[tuple[str, str]] = (),
) -> Reproduction:
    """판마다 다시 계산한 적합도를 문서의 같은 판과 견준다.

    `mirrors` 는 `(판, 견줄 판)` 쌍이다 — 다시 **계산하지 않고** 두 기록이 같은지만 본다.
    셋째 판(민감도 b)의 자리다(16G 계약 갱신 ②)."""
    entries = _entries(document)
    reproductions = [
        _board(variant, fit_values(result), entries) for variant, result in boards
    ]
    reproductions.extend(
        _mirror(variant, source, entries) for variant, source in mirrors
    )
    return Reproduction(
        matches=all(item.issue is None for item in reproductions),
        boards=tuple(reproductions),
    )


def _board(
    variant: str, recomputed: FitValues, entries: Sequence[JsonValue]
) -> BoardReproduction:
    recorded = _recorded_of(variant, entries)
    if isinstance(recorded, ReproductionIssue):
        return BoardReproduction(
            variant, ReproductionBasis.RECOMPUTED, recomputed, None, recorded
        )
    issue = None if recorded == recomputed else ReproductionIssue.VALUE_MISMATCH
    return BoardReproduction(
        variant, ReproductionBasis.RECOMPUTED, recomputed, recorded, issue
    )


def _mirror(
    variant: str, source: str, entries: Sequence[JsonValue]
) -> BoardReproduction:
    """기록끼리의 등식 — 셋째 판은 추정 접두 목록이 비어 주 판과 **같은 표본**이다.

    그 전제를 계약 문면이 아니라 코드가 들게 한다(cr r1 L-3): 목록이 채워지는 날 두 기록이
    갈리고, 그러면 조용히 건너뛰는 대신 멈춘다."""
    expected = _recorded_of(source, entries)
    if isinstance(expected, ReproductionIssue):
        return BoardReproduction(
            variant, ReproductionBasis.MIRRORED, None, None, expected
        )
    recorded = _recorded_of(variant, entries)
    if isinstance(recorded, ReproductionIssue):
        return BoardReproduction(
            variant, ReproductionBasis.MIRRORED, expected, None, recorded
        )
    issue = None if recorded == expected else ReproductionIssue.VALUE_MISMATCH
    return BoardReproduction(
        variant, ReproductionBasis.MIRRORED, expected, recorded, issue
    )


def _entries(document: JsonValue) -> tuple[JsonValue, ...]:
    if not isinstance(document, dict):
        return ()
    listed = document.get("variants")
    if isinstance(listed, list):
        return tuple(listed)
    return (document,)


def _recorded_of(
    variant: str, entries: Sequence[JsonValue]
) -> FitValues | ReproductionIssue:
    """그 판의 기록 — 없으면 부재, **둘이면 멈춤**이다.

    같은 판이 두 번 든 문서는 첫 항목만 보면 뒤의 틀린 사본이 조용히 지나간다(vr r1 L-4).
    어느 쪽이 참인지 도구가 고를 일이 아니므로 멈춘다."""
    found = [
        entry
        for entry in entries
        if isinstance(entry, dict) and _label(entry.get("variant")) == variant
    ]
    if not found:
        return ReproductionIssue.VARIANT_ABSENT
    head, *rest = found
    if rest:
        return ReproductionIssue.VARIANT_DUPLICATE
    return _recorded(head)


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
    rejection = fit.get("rejection")
    if "rejection" not in fit or not isinstance(rejection, str | None):
        # 칸이 아예 없는 것도 꼴이 다른 것이다 — 출하 직렬화는 거부하지 않은 판에도 이 칸을
        # `null` 로 싣는다. 없으면 「거부하지 않았다」로 읽지 않는다(조용한 폴백 금지).
        return ReproductionIssue.FIT_MALFORMED
    numbers: list[float] = []
    for name in _RATIO_FIELDS:
        value = fit.get(name)
        if isinstance(value, bool) or not isinstance(value, int | float):
            return ReproductionIssue.FIT_MALFORMED
        numbers.append(float(value))
    statistic, probability, deviation = numbers
    return FitValues(count, statistic, probability, deviation, rejection)
