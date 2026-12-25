"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_comparison` — 재현 대조
(16H Q-1 · L-5).

**맨 먼저 서고, 다르면 멈춘다.** 두 군의 건수 · 구간마다 하나인 공고의 비율 · 범위 끝에 닿은
공고 수를 16G 산출물의 값과 견준다. 다르면 다른 모집단을 읽은 것이므로 나머지 수를 내지
않는다 — 허용 오차를 두지 않는다.

세 수는 16G 가 쓰는 **그 함수**(`diagnose_prices`)로 다시 센다(J-1) — 같은 규칙을 다시 적지
않으므로, 이 대조가 보는 것은 「산식이 같은가」가 아니라 **「같은 모집단과 같은 입력 고정을
읽었는가」**다. 그래서 정책 version · 정책 지문 · 스냅숏 닻도 함께 견준다(L-5) — J-5 의 손
확인을 대신하지 않고 겹친다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from enum import StrEnum

from ml_engine.evaluation.backtest.combine import SnapshotAnchor
from ml_engine.evaluation.backtest.fit_diagnosis import GroupKind
from ml_engine.registry.artifact import JsonValue


class ComparisonIssue(StrEnum):
    """대조가 멈추는 사유 — 닫힌 어휘다."""

    GROUP_ABSENT = "GROUP_ABSENT"
    GROUP_DUPLICATE = "GROUP_DUPLICATE"
    PLACEMENT_ABSENT = "PLACEMENT_ABSENT"
    PLACEMENT_MALFORMED = "PLACEMENT_MALFORMED"
    VALUE_MISMATCH = "VALUE_MISMATCH"


@dataclass(frozen=True)
class PlacementValues:
    """Q-1 이 견주는 세 수 — 군의 건수 · 구간마다 하나인 비율 · 끝에 닿은 공고 수."""

    notice_count: int
    one_per_bin_rate: float | None
    edge_touching_count: int


@dataclass(frozen=True)
class GroupComparison:
    kind: GroupKind
    measured: PlacementValues
    recorded: PlacementValues | None
    issue: ComparisonIssue | None


@dataclass(frozen=True)
class Comparison:
    """Q-1 과 L-5 의 대조 전부. `matches` 가 거짓이면 측정 산출물을 쓰지 않는다."""

    matches: bool
    policy_version_matches: bool
    policy_checksum_matches: bool
    snapshot_anchors_match: bool
    groups: tuple[GroupComparison, ...]


def compare(
    document: JsonValue,
    measured: Sequence[tuple[GroupKind, PlacementValues]],
    *,
    policy_version: str,
    policy_checksum: str,
    anchors: Sequence[SnapshotAnchor],
) -> Comparison:
    """16G 산출물과 이 실행을 견준다."""
    groups = tuple(_group(kind, values, document) for kind, values in measured)
    version_matches = _text(document, "policy_version") == policy_version
    checksum_matches = _text(document, "policy_checksum") == policy_checksum
    anchors_match = _anchors(document) == tuple(
        (item.snapshot_id, item.row_count, item.rows_sha256, item.sample_list_sha256)
        for item in anchors
    )
    return Comparison(
        matches=(
            version_matches
            and checksum_matches
            and anchors_match
            and all(item.issue is None for item in groups)
        ),
        policy_version_matches=version_matches,
        policy_checksum_matches=checksum_matches,
        snapshot_anchors_match=anchors_match,
        groups=groups,
    )


def _group(
    kind: GroupKind, measured: PlacementValues, document: JsonValue
) -> GroupComparison:
    recorded = _recorded_of(kind, document)
    if isinstance(recorded, ComparisonIssue):
        return GroupComparison(kind, measured, None, recorded)
    issue = None if recorded == measured else ComparisonIssue.VALUE_MISMATCH
    return GroupComparison(kind, measured, recorded, issue)


def _recorded_of(
    kind: GroupKind, document: JsonValue
) -> PlacementValues | ComparisonIssue:
    """그 군의 기록 — 없으면 부재, **둘이면 멈춤**이다(어느 쪽이 참인지 도구가 고를 일이
    아니다)."""
    listed = document.get("groups") if isinstance(document, dict) else None
    if not isinstance(listed, list):
        return ComparisonIssue.GROUP_ABSENT
    found = [
        entry
        for entry in listed
        if isinstance(entry, dict) and entry.get("kind") == str(kind)
    ]
    if not found:
        return ComparisonIssue.GROUP_ABSENT
    head, *rest = found
    if rest:
        return ComparisonIssue.GROUP_DUPLICATE
    return _recorded(head)


def _recorded(entry: JsonValue) -> PlacementValues | ComparisonIssue:
    if not isinstance(entry, dict):
        return ComparisonIssue.PLACEMENT_MALFORMED
    count = entry.get("notice_count")
    placement = entry.get("placement")
    if placement is None:
        # 16G 가 하한에 못 미쳐 접은 군이다 — 「없음」은 「같음」이 아니다.
        return ComparisonIssue.PLACEMENT_ABSENT
    if not isinstance(placement, dict) or isinstance(count, bool):
        return ComparisonIssue.PLACEMENT_MALFORMED
    if not isinstance(count, int):
        return ComparisonIssue.PLACEMENT_MALFORMED
    rate = placement.get("one_per_bin_rate")
    touching = placement.get("edge_touching_count")
    if isinstance(touching, bool) or not isinstance(touching, int):
        return ComparisonIssue.PLACEMENT_MALFORMED
    if isinstance(rate, bool) or not isinstance(rate, int | float | None):
        return ComparisonIssue.PLACEMENT_MALFORMED
    return PlacementValues(count, None if rate is None else float(rate), touching)


def _text(document: JsonValue, key: str) -> str | None:
    value = document.get(key) if isinstance(document, dict) else None
    return value if isinstance(value, str) else None


def _anchors(document: JsonValue) -> tuple[tuple[str, int, str, str], ...] | None:
    """산출물의 스냅숏 닻 — 네 칸이 모두 제 꼴일 때만 읽는다(꼴이 다르면 `None` 이라
    이 실행의 닻과 같을 수 없다)."""
    listed = document.get("snapshots") if isinstance(document, dict) else None
    if not isinstance(listed, list):
        return None
    read: list[tuple[str, int, str, str]] = []
    for entry in listed:
        if not isinstance(entry, dict):
            return None
        identifier = entry.get("snapshot_id")
        count = entry.get("row_count")
        rows = entry.get("rows_sha256")
        sample = entry.get("sample_list_sha256")
        if isinstance(count, bool) or not isinstance(count, int):
            return None
        if not isinstance(identifier, str) or not isinstance(rows, str):
            return None
        if not isinstance(sample, str):
            return None
        read.append((identifier, count, rows, sample))
    return tuple(read)
