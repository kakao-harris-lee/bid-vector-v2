"""`ml_engine.evaluation.backtest.variants` — 표본 **판 이름**의 어휘.

산출물의 모양(`records`)에서 떼어 낸 이유는 하나다: 판 이름은 채점만의 것이 아니라
**진단(16G)도 같은 이름으로** 판을 가리켜야 하는데, `records` 는 판정 조립
(`verdict` · `strategies`)을 끌어온다. 어휘가 거기 있으면 「진단은 판정을 내지 않는다」를
간접 import 까지 잠글 수 없고(계약이 간접을 세면 어휘를 빌리는 길이 함께 닫힌다), 어휘를
두 벌 두면 판 이름이 갈리는 날 G-1 이 조용히 다른 판을 견준다.

`records` 가 이 이름을 다시 내보낸다 — 채점 쪽 호출부는 그대로다.
"""

from __future__ import annotations

from enum import StrEnum


class SampleVariant(StrEnum):
    """표본 판 셋(D-6G-21). 주 판정은 지자체를 **가르지 못한 채로** 내고, 보조 민감도
    둘을 함께 낸다 — 세 판의 판정 부호가 다르면 판정문에 그대로 적는다."""

    MAIN = "MAIN"
    EXCLUDE_WIDE_RESERVE_RANGE = "EXCLUDE_WIDE_RESERVE_RANGE"
    EXCLUDE_ESTIMATED_LOCAL_GOVERNMENT = "EXCLUDE_ESTIMATED_LOCAL_GOVERNMENT"
