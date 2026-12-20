"""판정 JSON 두 판을 **판정값으로** 견주는 자리 하나(M16/16F-1 D-8).

16F-1 이 일부러 바꾸는 축은 둘이다 — 형식 version 과 닻 자리. 그 둘을 뺀 canonical
바이트가 같은지로 「스냅숏 하나를 넣은 채점의 판정값이 앞 판과 같다」를 잰다.

**더 많이 빼고 같다고 하지 못한다.** 그것을 세는 것으로 지지 않는다(계수는 빼는 코드와
같은 자리에서 늘어 항등식이 된다 — vr r1 F-2 실측: 판정 본문을 통째로 걷는 한 줄을 더해도
계수 단언이 전부 초록이었다). 대신 **원문을 한 벌 더 읽어 두고 자리마다 「뺀 뒤의 키 집합이
원래 키 집합에서 선언한 키만 빠진 것과 같은가」** 를 잰다 — 빼는 줄이 어디에 더해지든 그
등식이 깨진다.

자리는 넷 + 셋이다: version 은 뿌리 하나와 판 셋, 닻은 판마다 하나. 부르는 쪽이 **어느
꼴의 닻을 뺄지 선언**하고, 선언과 다른 꼴이 오면 `KeyError` 로 선다 — 앞 판의 세 키를 새
판의 목록 키로 착각해 「뺄 것이 없으니 통과」가 되는 길이 없다.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from ml_engine.evaluation.backtest.records import SampleVariant

BASELINE_DIR = Path(__file__).resolve().parent / "fixtures" / "verdict-baseline"
BASELINE_VERDICT = BASELINE_DIR / "verdict.json"
BASELINE_BACKTEST_POLICY = BASELINE_DIR / "backtest-policy.yaml"
BASELINE_INFERENCE_POLICY = BASELINE_DIR / "inference-policy.yaml"

PRIOR_ANCHOR_KEYS = ("rows_sha256", "sample_list_sha256", "snapshot_id")
"""앞 판의 닻 — 판마다 `snapshot` 블록 안의 낱개 키 셋."""

CURRENT_ANCHOR_KEYS = ("snapshots",)
"""새 판의 닻 — 판마다 `snapshot` 블록 안의 **목록 키 하나**."""

_VERSION_KEY = "schema_version"
_VARIANTS_KEY = "variants"
_ANCHOR_SITE_KEY = "snapshot"
_ANCHOR_SITES = len(SampleVariant)
# version 은 판마다 하나에 **뿌리 하나**를 더한 자리에 실린다. `tests/` 는 숫자 리터럴
# 게이트의 대상이 아니므로 그냥 `+ 1` 로 적는다(cr r1 N-1).
_VERSION_SITES = _ANCHOR_SITES + 1
_EVERY_ANCHOR_KEY = frozenset(PRIOR_ANCHOR_KEYS) | frozenset(CURRENT_ANCHOR_KEYS)


def canonical_without_version_and_anchors(
    document: bytes, *, anchor_keys: tuple[str, ...]
) -> bytes:
    """형식 version 넷과 닻 자리 셋을 뺀 canonical 바이트.

    `anchor_keys` 는 **그 문서가 실을 닻의 꼴**이다. 그 키가 없으면 `KeyError` 로 서고,
    뺀 뒤에 다른 꼴의 닻이 남아 있어도 선다 — 두 방향을 다 닫아야 「덜 뺐다」와
    「엉뚱한 것을 뺐다」가 조용히 통과하지 않는다."""
    payload: Any = json.loads(document)
    _drop_version_and_anchors(payload, anchor_keys)
    _only_the_declared_keys_went(json.loads(document), payload, anchor_keys)
    return json.dumps(
        payload, sort_keys=True, separators=(",", ":"), allow_nan=False
    ).encode("utf-8")


def _drop_version_and_anchors(payload: Any, anchor_keys: tuple[str, ...]) -> None:
    payload.pop(_VERSION_KEY)
    for variant in payload[_VARIANTS_KEY]:
        variant.pop(_VERSION_KEY)
        anchored = variant[_ANCHOR_SITE_KEY]
        for key in anchor_keys:
            anchored.pop(key)


def _only_the_declared_keys_went(
    original: Any, filtered: Any, anchor_keys: tuple[str, ...]
) -> None:
    """원문과 결과를 **자리마다** 견준다 — 선언한 키 말고는 아무것도 움직이지 않았다."""
    _keys_minus(filtered, original, {_VERSION_KEY}, "뿌리")
    variants = original[_VARIANTS_KEY]
    if len(variants) != _ANCHOR_SITES:
        raise AssertionError(f"판이 {_ANCHOR_SITES} 이 아니다: {len(variants)}")
    pairs = list(zip(variants, filtered[_VARIANTS_KEY], strict=True))
    for index, (before, after) in enumerate(pairs):
        _keys_minus(after, before, {_VERSION_KEY}, f"판 {index}")
        _keys_minus(
            after[_ANCHOR_SITE_KEY],
            before[_ANCHOR_SITE_KEY],
            set(anchor_keys),
            f"판 {index} 의 닻 자리",
        )
    dropped = sum(
        _VERSION_KEY in before and _VERSION_KEY not in after
        for before, after in [(original, filtered), *pairs]
    )
    if dropped != _VERSION_SITES:
        raise AssertionError(
            f"version 이 빠진 자리가 {_VERSION_SITES} 이 아니다: {dropped}"
        )
    leftover = sorted(
        key
        for variant in filtered[_VARIANTS_KEY]
        for key in _EVERY_ANCHOR_KEY & set(variant[_ANCHOR_SITE_KEY])
    )
    if leftover:
        raise AssertionError(f"닻이 남았다 — 선언한 꼴 밖의 키: {leftover}")


def _keys_minus(after: Any, before: Any, removed: set[str], where: str) -> None:
    expected = set(before) - removed
    if set(after) != expected:
        raise AssertionError(
            f"{where} 에서 선언 밖의 키가 움직였다 — 더 빠진 것 "
            f"{sorted(expected - set(after))} · 더 생긴 것 {sorted(set(after) - expected)}"
        )
