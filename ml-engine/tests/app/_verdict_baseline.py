"""판정 JSON 두 판을 **판정값으로** 견주는 자리 하나(M16/16F-1 D-8).

16F-1 이 일부러 바꾸는 축은 둘이다 — 형식 version 과 닻 자리. 그 둘을 뺀 canonical
바이트가 같은지로 「스냅숏 하나를 넣은 채점의 판정값이 앞 판과 같다」를 잰다.

**빼는 일은 이 함수 하나가 하고, 뺀 자리의 수를 스스로 단언한다.** 더 많이 빼고 같다고
하지 못하게 하는 자리다: 판마다의 version 과 뿌리 version 을 합쳐 넷, 닻 자리는 판마다
하나라 셋. 부르는 쪽이 **어느 꼴의 닻을 뺄지 선언**하고, 선언과 다른 꼴이 오면 `KeyError`
로 선다 — 앞 판의 세 키를 새 판의 목록 키로 착각해 「뺄 것이 없으니 통과」가 되는 길이 없다.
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
_VERSION_SITES = _ANCHOR_SITES + len(("뿌리",))
_EVERY_ANCHOR_KEY = frozenset(PRIOR_ANCHOR_KEYS) | frozenset(CURRENT_ANCHOR_KEYS)


def canonical_without_version_and_anchors(
    document: bytes, *, anchor_keys: tuple[str, ...]
) -> bytes:
    """형식 version 넷과 닻 자리 셋을 뺀 canonical 바이트.

    `anchor_keys` 는 **그 문서가 실을 닻의 꼴**이다. 그 키가 없으면 `KeyError` 로 서고,
    뺀 뒤에 다른 꼴의 닻이 남아 있어도 선다 — 두 방향을 다 닫아야 「덜 뺐다」와
    「엉뚱한 것을 뺐다」가 조용히 통과하지 않는다."""
    payload: Any = json.loads(document)
    versions = [payload.pop(_VERSION_KEY)]
    removed_keys = 0
    sites = 0
    for variant in payload[_VARIANTS_KEY]:
        versions.append(variant.pop(_VERSION_KEY))
        anchored = variant[_ANCHOR_SITE_KEY]
        for key in anchor_keys:
            anchored.pop(key)
            removed_keys += 1
        leftover = sorted(_EVERY_ANCHOR_KEY & set(anchored))
        if leftover:
            raise AssertionError(f"닻이 남았다 — 선언한 꼴 밖의 키: {leftover}")
        sites += 1
    if len(versions) != _VERSION_SITES:
        raise AssertionError(
            f"뺀 version 자리가 {_VERSION_SITES} 이 아니다: {versions}"
        )
    if sites != _ANCHOR_SITES:
        raise AssertionError(f"뺀 닻 자리가 {_ANCHOR_SITES} 이 아니다: {sites}")
    if removed_keys != sites * len(anchor_keys):
        raise AssertionError(f"뺀 닻 키 수가 자리당 선언 수와 다르다: {removed_keys}")
    return json.dumps(
        payload, sort_keys=True, separators=(",", ":"), allow_nan=False
    ).encode("utf-8")
