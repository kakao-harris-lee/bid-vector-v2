"""`ml_engine.evaluation.backtest.fit_diagnosis_placement_synthetic` — 눈금이 되는 합성
모집단 열셋(16H J-3 · L-8).

실제 자료에서 쓰는 것은 **건수뿐**이다 — 그 군의 발견 · 확인 묶음 건수에 맞춘 수만큼 짓고,
나머지는 정책의 seed 에서 나온다. 가격은 **위치 공간(0 ~ 1)** 에서 직접 만든다: 원 단위가
없으므로 1 원 규칙이 걸리지 않고(허용 폭 0), 그 사실을 산출물에 값으로 싣는다. 그래서 1 원
규칙이 실제 자료에서 내는 차이는 눈금에 없다.

난수는 모집단의 **이름마다** 독립 스트림이다 — 모집단을 더하거나 차례를 바꿔도 다른 모집단의
값이 바뀌지 않는다. 열셋의 이름은 닫힌 어휘다(`PopulationName`).
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Final

import numpy as np

from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    CANDIDATE_GRIDS,
    HALF_SHARE,
    MIXTURE_MAJOR_SHARE,
    MIXTURE_MINOR_SHARE,
    CandidateGrid,
    CandidateName,
    PopulationName,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_grids import (
    candidate_cell_edges,
)

_WHOLE_SHARE: Final[float] = 1.0
"""한 갈래만으로 이루어진 모집단에서 그 갈래의 몫 — 구조 상수다."""

_UNSTRATIFIED: Final[None] = None
"""갈래의 출처가 격자가 아니라 **층화 없음**(범위 전체 균등)이라는 표지."""

_Mixture = tuple[tuple[CandidateName | None, float], ...]
"""한 묶음의 배치 — `(출처, 몫)` 의 나열이고 몫의 합은 1 이다. 출처가 `None` 이면 층화 없음."""


def _pure(name: CandidateName | None) -> _Mixture:
    return ((name, _WHOLE_SHARE),)


_LOWER_HEAVY: Final[CandidateName] = CandidateName.HALF_SPLIT_LOWER_HEAVY
"""섞인 것과 바뀐 것이 모두 한쪽에 두는 격자(㉯) — 계약이 그렇게 고정했다."""

_POPULATION_PLAN: Final[dict[PopulationName, tuple[_Mixture, _Mixture]]] = {
    PopulationName.PURE_UNIFORM: (
        _pure(CandidateName.UNIFORM),
        _pure(CandidateName.UNIFORM),
    ),
    PopulationName.PURE_HALF_SPLIT_LOWER_HEAVY: (
        _pure(_LOWER_HEAVY),
        _pure(_LOWER_HEAVY),
    ),
    PopulationName.PURE_HALF_SPLIT_UPPER_HEAVY: (
        _pure(CandidateName.HALF_SPLIT_UPPER_HEAVY),
        _pure(CandidateName.HALF_SPLIT_UPPER_HEAVY),
    ),
    PopulationName.PURE_UPPER_SPLIT_LOWER_HEAVY: (
        _pure(CandidateName.UPPER_SPLIT_LOWER_HEAVY),
        _pure(CandidateName.UPPER_SPLIT_LOWER_HEAVY),
    ),
    PopulationName.PURE_UNSTRATIFIED: (
        _pure(_UNSTRATIFIED),
        _pure(_UNSTRATIFIED),
    ),
    PopulationName.MIXED_LOWER_HEAVY_AND_UNIFORM: (
        ((_LOWER_HEAVY, HALF_SHARE), (CandidateName.UNIFORM, HALF_SHARE)),
        ((_LOWER_HEAVY, HALF_SHARE), (CandidateName.UNIFORM, HALF_SHARE)),
    ),
    PopulationName.MIXED_LOWER_HEAVY_AND_UPPER_HEAVY: (
        (
            (_LOWER_HEAVY, HALF_SHARE),
            (CandidateName.HALF_SPLIT_UPPER_HEAVY, HALF_SHARE),
        ),
        (
            (_LOWER_HEAVY, HALF_SHARE),
            (CandidateName.HALF_SPLIT_UPPER_HEAVY, HALF_SHARE),
        ),
    ),
    PopulationName.MIXED_LOWER_HEAVY_AND_UPPER_SPLIT: (
        (
            (_LOWER_HEAVY, HALF_SHARE),
            (CandidateName.UPPER_SPLIT_LOWER_HEAVY, HALF_SHARE),
        ),
        (
            (_LOWER_HEAVY, HALF_SHARE),
            (CandidateName.UPPER_SPLIT_LOWER_HEAVY, HALF_SHARE),
        ),
    ),
    PopulationName.MOSTLY_UNIFORM_WITH_UNSTRATIFIED: (
        (
            (CandidateName.UNIFORM, MIXTURE_MAJOR_SHARE),
            (_UNSTRATIFIED, MIXTURE_MINOR_SHARE),
        ),
        (
            (CandidateName.UNIFORM, MIXTURE_MAJOR_SHARE),
            (_UNSTRATIFIED, MIXTURE_MINOR_SHARE),
        ),
    ),
    PopulationName.MOSTLY_LOWER_HEAVY_WITH_UNSTRATIFIED: (
        ((_LOWER_HEAVY, MIXTURE_MAJOR_SHARE), (_UNSTRATIFIED, MIXTURE_MINOR_SHARE)),
        ((_LOWER_HEAVY, MIXTURE_MAJOR_SHARE), (_UNSTRATIFIED, MIXTURE_MINOR_SHARE)),
    ),
    PopulationName.CHANGED_LOWER_HEAVY_TO_UNIFORM: (
        _pure(_LOWER_HEAVY),
        _pure(CandidateName.UNIFORM),
    ),
    PopulationName.CHANGED_LOWER_HEAVY_TO_UPPER_HEAVY: (
        _pure(_LOWER_HEAVY),
        _pure(CandidateName.HALF_SPLIT_UPPER_HEAVY),
    ),
    PopulationName.CHANGED_LOWER_HEAVY_TO_UPPER_SPLIT: (
        _pure(_LOWER_HEAVY),
        _pure(CandidateName.UPPER_SPLIT_LOWER_HEAVY),
    ),
}
"""모집단 이름 -> `(발견 묶음의 배치, 확인 묶음의 배치)`.

순수한 것 다섯과 섞인 것 다섯은 두 묶음의 배치가 **같고**, 바뀐 것 셋만 다르다 — 그 가름이
Q-6 의 차와 Q-7 ㉢ 에서 「같은 배치」와 「바뀐 배치」의 눈금을 만든다."""


@dataclass(frozen=True)
class SyntheticPopulation:
    """합성 모집단 하나 — 두 묶음의 **정렬된 위치 행렬**과 확인 묶음의 `u`."""

    name: PopulationName
    discovery: np.ndarray
    confirmation: np.ndarray
    confirmation_ratios: np.ndarray


def population_names() -> tuple[PopulationName, ...]:
    """닫힌 어휘를 계약의 차례(순수 · 섞임 · 바뀜)로 — 계획의 키가 유일 출처다."""
    return tuple(_POPULATION_PLAN)


def population_stream(name: PopulationName, *, seed: int) -> np.random.Generator:
    """모집단 하나의 난수 흐름 — seed 와 **이름의 바이트**에서 나온다(L-8).

    차례 번호에서 뽑으면 모집단을 하나 더하는 것만으로 앞 모집단들의 행렬이 바뀐다(흐름을
    정하는 것이 이름이 아니라 자리이기 때문이다). 재료를 이 함수 하나로 모아, 그것이
    이름이라는 것을 test 가 바깥에서 잰다 — 차례를 뒤집는 판으로는 보이지 않는 축이다."""
    return np.random.default_rng([seed, *name.encode("utf-8")])


def build_population(
    name: PopulationName,
    *,
    discovery_count: int,
    confirmation_count: int,
    bin_count: int,
    draw_count: int,
    seed: int,
) -> SyntheticPopulation:
    """모집단 하나를 짓는다. 난수 스트림은 seed 와 **이름**에서 나온다(L-8)."""
    rng = population_stream(name, seed=seed)
    discovery_plan, confirmation_plan = _POPULATION_PLAN[name]
    discovery = _bundle(
        discovery_plan, count=discovery_count, bin_count=bin_count, rng=rng
    )
    confirmation = _bundle(
        confirmation_plan, count=confirmation_count, bin_count=bin_count, rng=rng
    )
    return SyntheticPopulation(
        name=name,
        discovery=discovery,
        confirmation=confirmation,
        confirmation_ratios=_drawn_means(confirmation, draw_count=draw_count, rng=rng),
    )


def _bundle(
    mixture: _Mixture, *, count: int, bin_count: int, rng: np.random.Generator
) -> np.ndarray:
    """한 묶음의 위치 행렬 — 갈래마다 **공고 단위**로 나눈다(몫은 계약의 것이다).

    마지막 갈래가 나머지를 받으므로 갈래별 건수의 합이 언제나 `count` 다."""
    if count == 0:
        return np.zeros((0, bin_count), dtype=np.float64)
    shares = [round(share * count) for _, share in mixture[:-1]]
    shares.append(count - sum(shares))
    parts = [
        _placed(source, count=size, bin_count=bin_count, rng=rng)
        for (source, _), size in zip(mixture, shares, strict=True)
        if size > 0
    ]
    return np.concatenate(parts)


def _placed(
    source: CandidateName | None,
    *,
    count: int,
    bin_count: int,
    rng: np.random.Generator,
) -> np.ndarray:
    """갈래 하나의 위치 행렬 — 격자면 칸마다 하나, 층화 없음이면 범위 전체에 균등하다.

    둘 다 행마다 **오름차순**이다: 칸마다 하나는 저절로 그렇고, 층화 없음은 정렬한다."""
    if source is None:
        return np.sort(rng.random((count, bin_count)), axis=1)
    edges = candidate_cell_edges(_grid(source), bin_count=bin_count)
    return np.asarray(edges[:-1] + rng.random((count, bin_count)) * np.diff(edges))


def _grid(name: CandidateName) -> CandidateGrid:
    found = [grid for grid in CANDIDATE_GRIDS if grid.name is name]
    return found[0]


def _drawn_means(
    positions: np.ndarray, *, draw_count: int, rng: np.random.Generator
) -> np.ndarray:
    """공고마다 `draw_count` 개를 무작위로 골라 평균 — 합성 모집단의 `u` 다.

    번호와 가격의 대응이 무작위이므로 행마다 독립 순열의 앞쪽을 쓴다(제도 표본기와 같은 꼴)."""
    if positions.size == 0:
        return np.zeros(0, dtype=np.float64)
    order = np.argsort(rng.random(positions.shape), axis=1)
    picked = np.take_along_axis(positions, order[:, :draw_count], axis=1)
    return np.asarray(picked.mean(axis=1), dtype=np.float64)
