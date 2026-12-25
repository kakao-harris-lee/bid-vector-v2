"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_misfits` — 좁은 군에서
현행 전제에 맞지 않는 공고를 센다(16H Q-9 · `findings.md` 의 물음 5).

**건수만** 낸다 — 모집단이 하한 아래일 수 있는 축이라 비율도 분위수도 내지 않는다(J-2).
모집단은 「Q-1 의 정의로 구간마다 하나가 아닌 공고」이고, 제 칸은 균등 폭 구간이며 칸의
안쪽 경계에는 1 원 규칙을 걸지 않는다(그 규칙을 넓히면 맞게 되는 공고는 따로 센다).
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    MISFIT_FAR_FRACTION,
    MISFIT_NEAR_FRACTION,
    MISFIT_RANK_BANDS,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import bin_index


@dataclass(frozen=True)
class MisfitSummary:
    """Q-9 — 맞지 않는 공고의 계수.

    순위 띠 셋은 `notice_count` 를 **덮지 않는다**: 가격이 선언 범위 밖으로 나간 공고는
    구간마다 하나가 아니면서도(Q-1 의 정의가 범위 안인 것을 요구한다) 제 칸을 벗어난 순위가
    하나도 없을 수 있다(범위 밖의 위치가 끝 칸으로 `clip` 되고 그 칸이 제 칸이다). 그래서 셋의
    합이 건수보다 작을 수 있고, 그 차이가 「범위 칸이 실제와 다른 공고」다.

    `distance_*_price_count` 셋은 **가격**의 수이고(공고의 수가 아니다) 제 칸을 벗어난 가격만
    센다. 거리는 제 칸의 가까운 끝에서 잰 위치 공간의 거리다 — 범위 폭의 몫이므로 공고마다
    범위가 달라도 같은 자로 잰 값이다."""

    notice_count: int
    one_stray_rank_count: int
    two_stray_rank_count: int
    many_stray_rank_count: int
    distance_near_price_count: int
    distance_middle_price_count: int
    distance_far_price_count: int
    widened_match_count: int
    other_candidate_match_count: int


def narrow_misfits(
    positions: np.ndarray,
    *,
    fitted: np.ndarray,
    widened_match: np.ndarray,
    other_candidate_match: np.ndarray,
    bin_count: int,
) -> MisfitSummary:
    """Q-9 — `fitted` 가 Q-1 의 「구간마다 하나」이고, 그 밖의 공고를 센다."""
    selected = ~fitted
    subset = positions[selected]
    own = np.arange(bin_count)
    stray = bin_index(subset, bin_count=bin_count) != own
    stray_counts = stray.sum(axis=1)
    lower = own / float(bin_count)
    upper = (own + 1) / float(bin_count)
    distance = np.where(subset < lower, lower - subset, subset - upper)[stray]
    one_band, two_band = MISFIT_RANK_BANDS
    return MisfitSummary(
        notice_count=int(selected.sum()),
        one_stray_rank_count=int((stray_counts == one_band).sum()),
        two_stray_rank_count=int((stray_counts == two_band).sum()),
        many_stray_rank_count=int((stray_counts > two_band).sum()),
        distance_near_price_count=int((distance <= MISFIT_NEAR_FRACTION).sum()),
        distance_middle_price_count=int(
            (
                (distance > MISFIT_NEAR_FRACTION) & (distance <= MISFIT_FAR_FRACTION)
            ).sum()
        ),
        distance_far_price_count=int((distance > MISFIT_FAR_FRACTION).sum()),
        widened_match_count=int((selected & widened_match).sum()),
        other_candidate_match_count=int((selected & other_candidate_match).sum()),
    )
