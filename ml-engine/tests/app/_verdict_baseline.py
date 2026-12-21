"""판정 JSON 두 판을 **판정값으로** 견주는 자리 하나(M16/16F-1 D-8).

16F-1 이 일부러 바꾸는 축은 둘이다 — 형식 version 과 닻 자리. 그 둘을 뺀 canonical
바이트가 같은지로 「스냅숏 하나를 넣은 채점의 판정값이 앞 판과 같다」를 잰다.

**더 많이 빼고 같다고 하지 못한다.** 그것을 세는 것으로도(계수는 빼는 코드와 같은 자리에서
늘어 항등식이 된다 — vr r1 F-2), 자리마다 키 집합을 견주는 것으로도(자리의 **깊이**만큼만
닫힌다 — vr r2 R-1 · cr r2 R2-M-1: `variant["sampling"].pop(…)` 과 `variant["strategies"]
= []` 가 그 가드를 지나갔다) 지지 않는다. 그래서 가드가 **두 쪽**이다.

⑴ **덜 뺐는가** — 선언한 키가 선언한 자리에서 실제로 없어졌는가(version 넷 · 닻 자리 셋),
   그리고 선언하지 않은 꼴의 닻이 남아 있지 않은가.
⑵ **더 뺐거나 바꿨는가** — 결과의 깊은 사본에 **선언한 키만 원문에서 도로 꽂아** 원문과
   `==` 로 견준다. 어느 **깊이**에서 무엇이 빠지거나 더해지거나 값이 바뀌어도 그 등식이
   깨진다.

⑵ 는 빼는 코드를 읽지 않는다 — 선언(이 모듈의 키 상수와 부르는 쪽이 준 `anchor_keys`)만
읽어 되돌린다. 그래서 빼는 줄이 어디에 더해지든 재는 쪽이 함께 늘지 않는다.

부르는 쪽이 **어느 꼴의 닻을 뺄지 선언**하고, 선언과 다른 꼴이 오면 `KeyError` 로 선다 —
앞 판의 세 키를 새 판의 목록 키로 착각해 「뺄 것이 없으니 통과」가 되는 길이 없다.
"""

from __future__ import annotations

import copy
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
    「엉뚱한 것을 뺐다」가 조용히 통과하지 않는다.

    **가드는 돌려줄 바이트를 다시 읽은 것에 건다**(vr r2 L-2). 직렬화 앞의 객체에 걸면
    가드와 `json.dumps` 사이에 끼어든 줄이 그 가드를 지나 결과에만 실린다. `sort_keys`
    canonical 의 왕복은 같은 값이라 고정본과의 바이트 등식은 그대로다.

    **그래도 틈이 아주 사라지지는 않는다**(vr r2 L-1) — 가드와 `return` **사이**에서 반환값을
    고치는 줄은 이 함수 안에서 여전히 지나간다. 그 부류는 함수 **밖**에서 든다:
    `test_the_public_exit_still_satisfies_the_guard` 가 돌려받은 바이트에 같은 가드를 다시 건다."""
    original: Any = json.loads(document)
    payload: Any = json.loads(document)
    _drop_version_and_anchors(payload, anchor_keys)
    result = json.dumps(
        payload, sort_keys=True, separators=(",", ":"), allow_nan=False
    ).encode("utf-8")
    _only_the_declared_keys_went(original, json.loads(result), anchor_keys)
    return result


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
    """가드 두 쪽 — 모듈 docstring 의 ⑴ 과 ⑵."""
    sites = [("뿌리", filtered), *_variant_sites(filtered)]
    if len(sites) != _VERSION_SITES:
        raise AssertionError(
            f"version 을 싣는 자리가 {_VERSION_SITES} 이 아니다: {len(sites)}"
        )
    for where, site in sites:
        _gone(site, _VERSION_KEY, where)
    for where, variant in _variant_sites(filtered):
        anchored = variant[_ANCHOR_SITE_KEY]
        for key in anchor_keys:
            _gone(anchored, key, f"{where} 의 닻 자리")
        leftover = sorted(_EVERY_ANCHOR_KEY & set(anchored))
        if leftover:
            raise AssertionError(f"닻이 남았다 — 선언한 꼴 밖의 키: {leftover}")
    if _with_the_declared_keys_back(original, filtered, anchor_keys) != original:
        raise AssertionError(
            "선언한 키를 원문에서 도로 꽂아도 원문과 같지 않다 — 필터가 그 밖의 자리를 "
            "건드렸다(어느 깊이든 여기서 선다)"
        )


def _variant_sites(document: Any) -> list[tuple[str, Any]]:
    return [(f"판 {index}", item) for index, item in enumerate(document[_VARIANTS_KEY])]


def _gone(site: Any, key: str, where: str) -> None:
    if key in site:
        raise AssertionError(f"{where} 에서 {key} 가 빠지지 않았다")


def _with_the_declared_keys_back(
    original: Any, filtered: Any, anchor_keys: tuple[str, ...]
) -> Any:
    """결과의 깊은 사본에 **선언한 키만** 원문에서 도로 꽂은 문서.

    빼는 코드를 읽지 않고 선언만 읽는다 — 그래서 빼는 줄이 늘어도 이 함수는 늘지 않고,
    그 차이가 원문과의 `==` 에서 드러난다."""
    restored: Any = copy.deepcopy(filtered)
    restored[_VERSION_KEY] = original[_VERSION_KEY]
    pairs = zip(original[_VARIANTS_KEY], restored[_VARIANTS_KEY], strict=True)
    for before, after in pairs:
        after[_VERSION_KEY] = before[_VERSION_KEY]
        for key in anchor_keys:
            after[_ANCHOR_SITE_KEY][key] = before[_ANCHOR_SITE_KEY][key]
    return restored
