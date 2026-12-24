"""RED — M16/16G-1 적합도 거부의 까닭 조사(계약 G-2 ~ G-10 · H-1 ~ H-3).

**도구의 양성 대조가 이 파일의 중심이다**(H-3): 합성 모집단 셋을 전제대로(㉮) · 층화
없이(㉯) · 범위 칸이 실제와 다르게(㉰) 지어, 계약 「읽는 법」 표의 방향으로 값이 갈리는지
단언한다. 단언은 **방향**과 **닫힌 값**(비율 0 · 1)에만 건다 — 흔들리는 통계량에 좁은
임계를 걸면 seed 가 바뀔 때 거짓으로 붉어진다(seed 는 고정이다).

행은 전부 합성이다(`tests.evaluation._backtest_support` 의 조립기를 그대로 쓴다) —
실 스냅숏을 읽지 않는다(16G 계약 「새로 받아 오지 않는다」).
"""

from __future__ import annotations

import ast
import dataclasses
import json
from collections.abc import Sequence
from datetime import date
from pathlib import Path
from random import Random
from statistics import fmean, stdev
from typing import Any, Final

import pytest

import ml_engine.evaluation.backtest.fit_diagnosis as diagnosis_module
import ml_engine.evaluation.backtest.fit_diagnosis_axes as axes_module
from ml_engine.evaluation.backtest.exclusions import (
    AdmittedNotice,
    admit_rows,
    is_narrow_reserve_range,
)
from ml_engine.evaluation.backtest.fit_diagnosis import (
    AxisName,
    DiagnosisConstants,
    DiagnosisRequest,
    GroupKind,
    canonical_diagnosis_bytes,
    diagnose,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import diagnose_prices
from ml_engine.evaluation.backtest.observations import (
    LoadedSnapshot,
    NoticeObservation,
    OpeningOutcome,
)
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
)
from ml_engine.evaluation.backtest.snapshot import load_snapshot
from ml_engine.evaluation.backtest.variants import SampleVariant
from ml_engine.evaluation.backtest.windows import plan_backtest_windows
from tests.evaluation._backtest_support import (
    SHIPPED_BACKTEST_POLICY_PATH,
    manifest_bytes,
    row_payload,
    rows_bytes,
    sample_list_bytes,
    scan_source_for_uses,
    scoring_snapshot,
)

_BASE_AMOUNT = 1_000_000_000
_BIN_COUNT = 15
_DRAW_COUNT = 4
_SEED = 20261224
_MIN_SAMPLE_COUNT = 30
"""이 파일의 「그 밖」 하한 — 군이 실제로 측정되도록 모집단 크기(아래)보다 작게 둔다.
출하 값(200)을 쓰면 합성 모집단이 전부 「그 밖」으로 접혀 아무것도 재지 못한다."""

_POPULATION = 60
_QUARTILE_POINTS = (0.25, 0.5, 0.75)
"""분위수의 점 셋 — 「분위수가 있다」를 길이로도 보기 위해 test 쪽에 따로 적는다."""
_OPENED_DAYS = ("2026-06-15", "2026-06-16", "2026-06-17", "2026-06-18", "2026-06-19")
_DEFAULT_AGENCY_CODES: Final[tuple[str, ...]] = ("A0001",)
"""합성 행의 기본 기관 코드. 식별 금지 test 가 **이 값에서** 표지를 뽑는다 — 축어로 적으면
표지가 늘 때 그 test 만 옛 값을 보고 초록으로 남는다(cr r2 NIT)."""


@pytest.fixture(scope="module")
def policy() -> StrategyBacktestPolicy:
    loaded = load_strategy_backtest_policy(SHIPPED_BACKTEST_POLICY_PATH)
    assert isinstance(loaded, StrategyBacktestPolicy), loaded
    return loaded


def _constants(
    policy: StrategyBacktestPolicy, *, min_sample_count: int = _MIN_SAMPLE_COUNT
) -> DiagnosisConstants:
    """판 술어의 한도는 **정책에서** 가져온다 — test 에 적으면 출하값이 움직일 때
    좁은 군·넓은 군의 경계가 조용히 어긋난다(합성 행은 그 값 양쪽에 놓인다)."""
    return DiagnosisConstants(
        reserve_price_count=_BIN_COUNT,
        draw_count=_DRAW_COUNT,
        min_sample_count=min_sample_count,
        fit_seed=_SEED,
        wide_reserve_half_width=policy.sensitivity.wide_reserve_half_width,
    )


def _stratified_prices(rng: Random, half_width: float) -> list[float]:
    """전제대로 — 범위를 15구간으로 나눠 구간마다 균등 난수 하나.

    값을 **원 단위 정수**로 내리는 것은 스냅숏이 그렇기 때문이다 — 예정가격은 그 정수들의
    평균이어야 G-5 의 「1 원 이하」가 실제 자료와 같은 뜻이 된다."""
    low = _BASE_AMOUNT * (1.0 - half_width)
    step = _BASE_AMOUNT * 2.0 * half_width / _BIN_COUNT
    return [
        float(int(low + step * index + rng.random() * step))
        for index in range(_BIN_COUNT)
    ]


def _unstratified_prices(rng: Random, half_width: float) -> list[float]:
    """층화 없이 — 범위 전체에 독립 균등 15개."""
    low = _BASE_AMOUNT * (1.0 - half_width)
    span = _BASE_AMOUNT * 2.0 * half_width
    return sorted(float(int(low + rng.random() * span)) for _ in range(_BIN_COUNT))


def _rows(
    label: str,
    *,
    placement: str,
    declared_half_width: float,
    actual_half_width: float | None = None,
    count: int = _POPULATION,
    opened_days: Sequence[str] = _OPENED_DAYS,
    planned_shift: float = 0.0,
    procurement_class: str | None = None,
    drawn: Sequence[int] | None = None,
    agency_codes: Sequence[str] = _DEFAULT_AGENCY_CODES,
    ordinal: int = 0,
) -> list[dict[str, Any]]:
    """합성 행 묶음 하나. `placement` 가 가격을 놓는 방식이고 `declared_half_width` 가
    공고가 **선언한** 예가 범위 반폭이다 — 둘을 따로 두는 것이 ㉰(범위 칸이 실제와 다름)를
    짓는 자리다."""
    rng = Random(f"{label}-{placement}")
    actual = declared_half_width if actual_half_width is None else actual_half_width
    payloads: list[dict[str, Any]] = []
    for index in range(count):
        prices = (
            _stratified_prices(rng, actual)
            if placement == "stratified"
            else _unstratified_prices(rng, actual)
        )
        numbers = (
            sorted(rng.sample(range(1, _BIN_COUNT + 1), _DRAW_COUNT))
            if drawn is None
            else list(drawn)
        )
        planned = sum(prices[min(number, _BIN_COUNT) - 1] for number in numbers) / len(
            numbers
        )
        payloads.append(
            row_payload(
                f"{label}-{index}",
                notice_procurement_class_code=procurement_class,
                notice_demand_agency_code=agency_codes[index % len(agency_codes)],
                notice_notice_ordinal=ordinal,
                notice_reserve_range_begin_rate=-declared_half_width,
                notice_reserve_range_end_rate=declared_half_width,
                outcome_opened_on=opened_days[index % len(opened_days)],
                outcome_prices=prices,
                outcome_drawn=numbers,
                outcome_planned_price=planned + planned_shift,
            )
        )
    return payloads


def _snapshot(payloads: list[dict[str, Any]]) -> LoadedSnapshot:
    raw = rows_bytes(payloads)
    loaded = load_snapshot(manifest_bytes(raw), raw, sample_list_bytes(raw))
    assert isinstance(loaded, LoadedSnapshot), loaded
    return loaded


def _diagnosis(
    payloads: list[dict[str, Any]],
    policy: StrategyBacktestPolicy,
    *,
    min_sample_count: int = _MIN_SAMPLE_COUNT,
) -> Any:
    return diagnose(
        DiagnosisRequest(
            snapshot=scoring_snapshot(_snapshot(payloads)),
            policy=policy,
            constants=_constants(policy, min_sample_count=min_sample_count),
            policy_version=policy.version,
            policy_checksum="checksum-is-provenance-only",
            verdict_document=None,
        )
    )


def _group(diagnosis: Any, kind: GroupKind) -> Any:
    found = [item for item in diagnosis.groups if item.kind is kind]
    assert len(found) == 1, [item.kind for item in diagnosis.groups]
    return found[0]


def _axis(group: Any, name: AxisName) -> Any:
    found = [item for item in group.axes if item.axis is name]
    assert len(found) == 1, [item.axis for item in group.axes]
    return found[0]


def _admitted(
    payloads: list[dict[str, Any]], policy: StrategyBacktestPolicy
) -> tuple[AdmittedNotice, ...]:
    admission = admit_rows(scoring_snapshot(_snapshot(payloads)).rows, policy)
    assert admission.admitted, admission.excluded
    return admission.admitted


# ── 판 술어 한 자리 (H-1) ────────────────────────────────────────────────────


def test_the_variant_predicate_is_narrow_at_the_limit_and_wide_above(
    policy: StrategyBacktestPolicy,
) -> None:
    """민감도 a 의 술어는 **반폭이 한도 이하면 좁다** — 경계값은 좁은 쪽이다.

    채점(`run._variant_record`)이 쓰던 비교를 그대로 옮긴 것이고, 경계가 어느 쪽에 속하는지가
    바뀌면 판별 표본이 달라진다(거동 0 이어야 한다)."""
    limit = policy.sensitivity.wide_reserve_half_width
    at_limit, above = (
        _admitted(
            _rows("limit", placement="stratified", declared_half_width=limit, count=1),
            policy,
        )[0],
        _admitted(
            _rows(
                "above",
                placement="stratified",
                declared_half_width=limit * 2.0,
                count=1,
            ),
            policy,
        )[0],
    )
    assert is_narrow_reserve_range(at_limit, limit)
    assert not is_narrow_reserve_range(above, limit)


def test_the_scoring_path_and_the_diagnosis_call_the_same_predicate() -> None:
    """H-1 — 술어가 **한 자리**다. 두 자리가 같은 이름을 부르는 것을 AST 로 본다(문자열
    grep 이 아니라 호출 이름)."""
    for module_name in ("run", "fit_diagnosis"):
        path = Path(diagnosis_module.__file__).resolve().parent / f"{module_name}.py"
        tree = ast.parse(path.read_text(encoding="utf-8"))
        called = {
            node.func.id
            for node in ast.walk(tree)
            if isinstance(node, ast.Call) and isinstance(node.func, ast.Name)
        }
        assert "is_narrow_reserve_range" in called, module_name


# ── H-3 양성 대조 — 합성 모집단 셋 ────────────────────────────────────────────


def test_a_population_built_to_the_premise_reads_as_the_premise(
    policy: StrategyBacktestPolicy,
) -> None:
    """㉮ 전제대로 — 구간마다 하나인 비율 1 · 범위 밖 0 · 추첨 평균 일치 1."""
    group = _group(
        _diagnosis(
            _rows("premise", placement="stratified", declared_half_width=0.02), policy
        ),
        GroupKind.ALL,
    )
    assert group.placement.one_per_bin_rate == 1.0
    assert group.placement.outside_range_rate == 0.0
    assert group.positions.below_range_rate == 0.0
    assert group.positions.above_range_rate == 0.0
    assert group.draws.matched_rate == 1.0
    assert group.uniformity.unmatched_count == 0


def test_an_unstratified_population_reads_as_unstratified(
    policy: StrategyBacktestPolicy,
) -> None:
    """㉯ 층화 없이 — 구간마다 하나인 비율이 0 이고, ㉡(층화 없음) 쪽 KS 가 ㉠ 보다 작다.

    추첨 축은 그대로다(가격을 어떻게 놓았든 추첨은 균등하다) — 그래서 G-7 의 통계량이
    위치 축의 통계량보다 작다. 그 대비가 「가격을 놓는 방식이 전제와 다르다」를 가른다."""
    group = _group(
        _diagnosis(
            _rows("flat", placement="unstratified", declared_half_width=0.02), policy
        ),
        GroupKind.ALL,
    )
    assert group.placement.one_per_bin_rate == 0.0
    assert group.placement.outside_range_rate == 0.0
    assert group.draws.matched_rate == 1.0
    assert (
        group.references.unstratified_ks_statistic
        < group.references.stratified_ks_statistic
    )
    assert group.uniformity.ks_statistic < group.positions.ks_statistic


def test_a_mislabelled_range_population_puts_prices_outside_the_declared_range(
    policy: StrategyBacktestPolicy,
) -> None:
    """㉰ 범위 칸이 실제와 다름 — 선언은 ±1% 인데 가격은 ±3% 에 놓인다."""
    group = _group(
        _diagnosis(
            _rows(
                "mislabelled",
                placement="stratified",
                declared_half_width=0.01,
                actual_half_width=0.03,
            ),
            policy,
        ),
        GroupKind.ALL,
    )
    assert group.placement.outside_range_rate > 0.0
    assert group.placement.one_per_bin_rate == 0.0
    assert group.positions.below_range_rate + group.positions.above_range_rate > 0.0


# ── G-4 · G-5 — 가격 배치와 추첨 ──────────────────────────────────────────────


def test_a_shifted_planned_price_is_counted_as_a_draw_mismatch(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-5 — 예정가격이 추첨 평균과 맞는 행과 맞지 않는 행의 계수.

    1 원 이하를 「맞음」으로 세므로, 원문이 추첨 평균을 절사해 싣는 경우는 맞음으로
    남는다(실제 스냅숏의 예정가격은 정수다)."""
    faithful = _group(
        _diagnosis(
            _rows("faithful", placement="stratified", declared_half_width=0.02), policy
        ),
        GroupKind.ALL,
    )
    shifted = _group(
        _diagnosis(
            _rows(
                "shifted",
                placement="stratified",
                declared_half_width=0.02,
                planned_shift=5000.0,
            ),
            policy,
        ),
        GroupKind.ALL,
    )
    assert faithful.draws.matched_rate == 1.0
    assert shifted.draws.matched_rate == 0.0
    assert shifted.uniformity.unmatched_count == shifted.notice_count
    assert shifted.draws.difference_quartiles is not None


def _edge_rows(
    label: str,
    *,
    base_amount: int,
    half_width: float,
    overshoot_won: int,
    count: int = _MIN_SAMPLE_COUNT,
) -> list[dict[str, Any]]:
    """가격 둘을 선언 범위의 **끝에 정확히** 놓고, 거기서 `overshoot_won` 원 밖으로 민다.

    금액과 반폭을 원 단위로 떨어지게 골랐다 — 1 원이 뜻을 가져야 하는 자리다. 나머지
    열셋은 제 구간의 가운데에 둔다(끝 둘이 각자 제 구간에 남으므로 「구간마다 하나」가
    참이어야 한다)."""
    low = base_amount * (1.0 - half_width)
    high = base_amount * (1.0 + half_width)
    step = (high - low) / _BIN_COUNT
    prices = [
        low - overshoot_won,
        *(low + step * (index + 0.5) for index in range(1, _BIN_COUNT - 1)),
        high + overshoot_won,
    ]
    return [
        row_payload(
            f"{label}-{index}",
            notice_base_amount=base_amount,
            notice_reserve_range_begin_rate=-half_width,
            notice_reserve_range_end_rate=half_width,
            outcome_opening_base_amount=base_amount,
            outcome_prices=prices,
        )
        for index in range(count)
    ]


@pytest.mark.parametrize("base_amount", (_BASE_AMOUNT, _BASE_AMOUNT * 2))
@pytest.mark.parametrize("half_width", (0.02, 0.03))
@pytest.mark.parametrize("overshoot_won", (0, 1))
def test_a_price_within_a_won_of_the_declared_edge_is_not_outside_the_range(
    base_amount: int,
    half_width: float,
    overshoot_won: int,
    policy: StrategyBacktestPolicy,
) -> None:
    """G-4 — 끝에서 1 원 안의 가격은 범위 밖이 아니고, 끝 구간에 배정된다(계약 갱신 ②).

    정규화한 위치로 가르면 끝에 정확히 놓인 가격이 부동소수 오차로 밖이 되고
    「구간마다 하나」까지 함께 거짓이 된다 — 「범위 칸이 실제와 다르다」로 잘못 읽히는 길이다
    (vr r1 M-1: 기초금액 둘과 반폭 둘의 네 경우 전부에서 재현됐다)."""
    group = _group(
        _diagnosis(
            _edge_rows(
                f"edge-{base_amount}-{half_width}-{overshoot_won}",
                base_amount=base_amount,
                half_width=half_width,
                overshoot_won=overshoot_won,
            ),
            policy,
        ),
        GroupKind.ALL,
    )
    assert group.placement.outside_range_rate == 0.0
    assert group.placement.one_per_bin_rate == 1.0
    assert group.placement.edge_touching_count == group.placement.notice_count


@pytest.mark.parametrize("base_amount", (_BASE_AMOUNT, _BASE_AMOUNT * 2))
@pytest.mark.parametrize("half_width", (0.02, 0.03))
def test_a_price_two_won_outside_the_declared_edge_is_outside_the_range(
    base_amount: int, half_width: float, policy: StrategyBacktestPolicy
) -> None:
    """같은 자리의 반대쪽 — 2 원 밖은 범위 밖이다(허용 폭이 모든 것을 삼키지 않는다)."""
    group = _group(
        _diagnosis(
            _edge_rows(
                f"outside-{base_amount}-{half_width}",
                base_amount=base_amount,
                half_width=half_width,
                overshoot_won=2,
            ),
            policy,
        ),
        GroupKind.ALL,
    )
    assert group.placement.outside_range_rate == 1.0
    assert group.placement.one_per_bin_rate == 0.0


def test_the_draw_defects_do_not_shrink_the_price_axis(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-4 의 모집단은 **가격이 온전한 행 전부**다(계약 갱신 ②).

    추첨 번호의 결함(같은 번호가 두 번 · 범위 밖)은 가격 배치의 분모를 줄이지 않는다 —
    가격 배치는 추첨 번호를 필요로 하지 않는다. 사유마다의 계수는 추첨 쪽 레코드에 선다."""
    good = _rows("draw-good", placement="stratified", declared_half_width=0.02)
    repeated = _rows(
        "draw-repeated",
        placement="stratified",
        declared_half_width=0.02,
        count=_MIN_SAMPLE_COUNT,
        drawn=(1, 1, 4, 8),
    )
    unresolved = _rows(
        "draw-unresolved",
        placement="stratified",
        declared_half_width=0.02,
        count=_MIN_SAMPLE_COUNT,
        drawn=(1, 4, 8, _BIN_COUNT + 1),
    )
    group = _group(_diagnosis(good + repeated + unresolved, policy), GroupKind.ALL)
    assert group.notice_count == _POPULATION + _MIN_SAMPLE_COUNT * 2
    assert group.placement.notice_count == group.notice_count
    assert group.placement.one_per_bin_rate == 1.0
    assert group.draws.notice_count == _POPULATION
    assert group.draws.repeated_serial_count == _MIN_SAMPLE_COUNT
    assert group.draws.unresolved_count == _MIN_SAMPLE_COUNT
    assert group.draws.draw_count_mismatch_count == 0


def test_the_price_count_and_draw_count_mismatches_are_counted_at_zero(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-4 · G-5 의 계수 축 — 승인된 행은 제외 ⑤ 를 이미 지났으므로 **0 이어야 한다**.
    0 이 아니면 승인 단계와 진단이 다른 수를 보고 있다는 뜻이다."""
    group = _group(
        _diagnosis(
            _rows("counts", placement="stratified", declared_half_width=0.02), policy
        ),
        GroupKind.ALL,
    )
    assert group.placement.absent_count == 0
    assert group.placement.price_count_mismatch_count == 0
    assert group.draws.draw_count_mismatch_count == 0
    assert group.draws.unresolved_count == 0


# ── G-6 — 분모 ───────────────────────────────────────────────────────────────


def test_a_different_bid_time_base_amount_is_counted_and_re_summarised(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-6 — 투찰 시점 기초금액이 개찰 출처와 다른 공고의 수, 그리고 분모를 바꾼 요약."""
    payloads = _rows("denominator", placement="stratified", declared_half_width=0.02)
    for payload in payloads[:7]:
        payload["notice"]["base_amount"] = int(_BASE_AMOUNT * 1.01)
    group = _group(_diagnosis(payloads, policy), GroupKind.ALL)
    narrow = _group(_diagnosis(payloads, policy), GroupKind.NARROW)
    assert group.denominator.mismatch_count == 7
    assert narrow.denominator.bid_time_positions is not None
    assert narrow.denominator.bid_time_positions.mean != narrow.positions.mean


# ── G-2 · G-9 — 「그 밖」 하한 ────────────────────────────────────────────────


@pytest.mark.parametrize("offset", (0, 1))
def test_the_other_bucket_floor_folds_the_groups_below_it(
    offset: int, policy: StrategyBacktestPolicy
) -> None:
    """계약 「재는 것」 머리 문단 — 건수가 하한에 **못 미치는** 묶음만 「그 밖」으로
    접힌다. 경계 양쪽을 함께 재서 부등호의 방향을 잠근다: 하한이 건수와 같으면 남고(건수
    == 하한), 하한이 하나 더 크면 접힌다(건수 == 하한 하나 아래)."""
    payloads = _rows(
        "floor", placement="stratified", declared_half_width=0.02, count=_POPULATION
    )
    payloads += _rows(
        "floor-wide",
        placement="stratified",
        declared_half_width=0.03,
        count=_POPULATION,
    )
    diagnosis = _diagnosis(payloads, policy, min_sample_count=_POPULATION + offset)
    pairs = [item for item in diagnosis.groups if item.kind is GroupKind.RANGE_PAIR]
    folded = [
        item for item in diagnosis.groups if item.kind is GroupKind.OTHER_RANGE_PAIRS
    ]
    if offset == 0:
        assert len(pairs) == 2, pairs
        assert not folded
        return
    assert not pairs
    assert len(folded) == 1
    assert folded[0].notice_count == _POPULATION * 2
    assert folded[0].folded_pair_count == 2
    assert folded[0].positions is None
    assert folded[0].denominator.mismatch_count == 0
    assert folded[0].denominator.bid_time_positions is None
    assert _group(diagnosis, GroupKind.ALL).positions is not None, (
        "전체 군(120건)은 하한 61 위다 — 접기가 과하면 이 단언이 먼저 붉어진다"
    )
    for kind in (GroupKind.NARROW, GroupKind.WIDE):
        # 하한 아래의 군은 **값 칸 전부**가 빈다(cr r1 M-1 · vr r1 H-1 ②) — 앞 판은 이 셋에
        # 접기를 걸지 않아 건수 60 짜리 군이 평균 · 구간 비율 · 분위수를 그대로 냈다.
        group = _group(diagnosis, kind)
        assert group.positions is None, kind
        assert group.placement is None, kind
        assert group.draws is None, kind
        assert group.uniformity is None, kind
        assert group.references is None, kind
        assert group.axes == (), kind


# ── 값의 방향 둘째 묶음 — 한쪽만 세는 변이를 가른다(vr r2 M-1) ───────────────

_SIDE_COUNTS: Final[dict[str, int]] = {
    "inside": 20,
    "below": 3,
    "above": 7,
    "touch_low": 4,
    "touch_high": 5,
}
"""한 모집단 안의 다섯 갈래 — 아래로 벗어남 3 ≠ 위로 벗어남 7, 아래 끝에 닿음 4 ≠ 위 끝에
닿음 5. **네 수가 서로 다르므로** 한쪽을 세지 않거나 두 쪽을 맞바꾸는 변이가 전부 갈린다."""

_SIDE_OVERSHOOT_WON: Final[int] = 2
"""허용폭(1 원)보다 **큰** 밀어내기 — 「끝에 닿음」이 아니라 「범위 밖」이 되는 거리다."""


def _sided_rows(label: str) -> list[dict[str, Any]]:
    """가격 하나를 갈래마다 다른 자리에 놓은 모집단.

    나머지 열넷은 제 구간 가운데에 둔다 — 끝에 닿거나 벗어나는 것은 **갈래가 지정한 하나**
    뿐이다. 기초금액과 반폭은 원 단위로 떨어지는 값이라 2 원이 뜻을 갖는다."""
    low = float(_BASE_AMOUNT) * (1.0 - 0.02)
    high = float(_BASE_AMOUNT) * (1.0 + 0.02)
    step = (high - low) / _BIN_COUNT
    payloads: list[dict[str, Any]] = []
    for kind, count in _SIDE_COUNTS.items():
        prices = [low + step * (index + 0.5) for index in range(_BIN_COUNT)]
        if kind == "below":
            prices[0] = low - _SIDE_OVERSHOOT_WON
        elif kind == "above":
            prices[-1] = high + _SIDE_OVERSHOOT_WON
        elif kind == "touch_low":
            prices[0] = low
        elif kind == "touch_high":
            prices[-1] = high
        payloads.extend(
            row_payload(
                f"{label}-{kind}-{index}",
                notice_base_amount=_BASE_AMOUNT,
                notice_reserve_range_begin_rate=-0.02,
                notice_reserve_range_end_rate=0.02,
                outcome_opening_base_amount=_BASE_AMOUNT,
                outcome_prices=list(prices),
            )
            for index in range(count)
        )
    return payloads


def test_both_sides_of_the_range_are_counted(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-4 — 위로 벗어난 가격과 아래 끝에 닿은 가격도 센다.

    두 방향의 수를 다르게 둬서, 한쪽만 세거나(vr 변이 B · N) 두 쪽을 맞바꾸는 변이가
    등식에서 갈리게 한다. 기대값은 합성이 심은 수 그대로다."""
    total = sum(_SIDE_COUNTS.values())
    outside = _SIDE_COUNTS["below"] + _SIDE_COUNTS["above"]
    touching = _SIDE_COUNTS["touch_low"] + _SIDE_COUNTS["touch_high"]
    assert _SIDE_COUNTS["below"] != _SIDE_COUNTS["above"], "두 방향이 달라야 갈린다"
    assert _SIDE_COUNTS["touch_low"] != _SIDE_COUNTS["touch_high"]
    group = _group(_diagnosis(_sided_rows("sides"), policy), GroupKind.ALL)
    assert group.placement.notice_count == total
    assert group.placement.outside_range_rate == outside / total
    assert group.placement.edge_touching_count == touching


def test_the_p_value_cell_is_not_the_statistic(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-3 — p 값 칸과 통계량 칸은 **반대 방향으로** 움직인다.

    전제대로 지은 모집단은 통계량이 작고 p 가 크며, 한쪽에 몰아 놓은 모집단은 그 반대다.
    두 칸을 맞바꾸면 두 부등식이 동시에 거짓이 된다(vr 변이 H) — 두 모집단을 함께 재는
    까닭이다(한 모집단에서는 어느 칸이 어느 칸인지 수만으로 알 수 없다)."""
    premise = _group(
        _diagnosis(
            _rows("p-premise", placement="stratified", declared_half_width=0.02), policy
        ),
        GroupKind.ALL,
    ).positions
    crowded = _group(
        _diagnosis(
            _rows(
                "p-crowded",
                placement="stratified",
                declared_half_width=0.02,
                planned_shift=-_OUTSIDE_SHIFT / 2.0,
            ),
            policy,
        ),
        GroupKind.ALL,
    ).positions
    assert premise.ks_statistic < crowded.ks_statistic
    assert premise.ks_p_value > crowded.ks_p_value
    assert premise.ks_statistic != premise.ks_p_value
    assert crowded.ks_statistic != crowded.ks_p_value


def test_the_opening_week_axis_reads_the_opening_date(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-9 — 개찰 주 축은 **개찰일**의 ISO 주다(공고일이 아니다 · vr 변이 I).

    합성 행의 공고일은 개찰일과 다른 주에 있다 — 그 주가 축에 나타나면 틀린 칸을 읽은
    것이다. 기대값은 stdlib 의 `date.isocalendar()` 로 짓는다."""
    days = ("2026-06-15", "2026-06-22")
    expected = {
        f"{date.fromisoformat(day).isocalendar().year}"
        f"-W{date.fromisoformat(day).isocalendar().week:02d}"
        for day in days
    }
    noticed = date.fromisoformat("2026-06-01").isocalendar()
    notice_week = f"{noticed.year}-W{noticed.week:02d}"
    assert notice_week not in expected, (notice_week, expected)
    axis = _axis(
        _group(
            _diagnosis(
                _rows(
                    "weeks",
                    placement="stratified",
                    declared_half_width=0.02,
                    opened_days=days,
                ),
                policy,
            ),
            GroupKind.ALL,
        ),
        AxisName.OPENING_WEEK,
    )
    assert {bucket.value for bucket in axis.buckets} == expected
    assert axis.folded_bucket_count == 0


def test_the_price_decision_axis_reads_its_own_field(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-9 — 결정 방식 축과 분류 코드 축은 **서로 다른 칸**을 읽는다(vr 변이 J).

    분류 코드에 다른 값을 넣은 모집단이라, 결정 방식 축이 분류 코드를 읽으면 묶음 이름이
    바뀐다. 결정 방식 쪽 기대값은 합성 행에서 **직접 읽는다** — 승인 규칙이 복수예가가
    아닌 행을 먼저 거르므로(실측: 그런 모집단은 승인 0 건) 이 축의 값은 바꿀 수 없다."""
    procurement = "공사"
    payloads = _rows(
        "axis-fields",
        placement="stratified",
        declared_half_width=0.02,
        procurement_class=procurement,
    )
    method = payloads[0]["notice"]["prearranged_price_decision_method"]
    assert method != procurement
    group = _group(_diagnosis(payloads, policy), GroupKind.ALL)
    assert {
        bucket.value for bucket in _axis(group, AxisName.PRICE_DECISION_METHOD).buckets
    } == {method}
    assert {
        bucket.value for bucket in _axis(group, AxisName.PROCUREMENT_CLASS).buckets
    } == {procurement}


def test_the_excluded_count_is_not_the_admitted_count(
    policy: StrategyBacktestPolicy,
) -> None:
    """머리의 두 계수는 **다른 집합**을 센다(vr 변이 L).

    재공고 표지를 단 행은 승인 규칙이 먼저 거른다 — 그 수를 승인 수와 다르게 둬서 한쪽을
    다른 쪽으로 바꾸는 변이가 갈리게 한다."""
    admitted_rows = 40
    excluded_rows = 15
    assert admitted_rows != excluded_rows
    payloads = _rows(
        "count-admitted",
        placement="stratified",
        declared_half_width=0.02,
        count=admitted_rows,
    )
    payloads += _rows(
        "count-excluded",
        placement="stratified",
        declared_half_width=0.02,
        count=excluded_rows,
        ordinal=1,
    )
    diagnosis = _diagnosis(payloads, policy)
    assert diagnosis.admitted_count == admitted_rows
    assert diagnosis.excluded_count == excluded_rows
    assert diagnosis.admitted_count + diagnosis.excluded_count == len(payloads)


def test_the_price_axis_floors_hold_at_the_function_boundary(
    policy: StrategyBacktestPolicy,
) -> None:
    """가격 축과 추첨 축의 하한은 **공개 함수 수준**에서도 선다(vr 변이 F · G).

    지금 배선에서는 군의 하한이 먼저 걸려 이 가지에 닿지 않지만, 하한은 이 함수의 인자이고
    다른 호출자가 그 값을 따로 줄 수 있다 — 죽은 가지가 아니라 **호출 경계의 계약**이다.
    경계(하한 = 건수 · 하한 = 건수 + 1)에서 값 칸이 켜지고 꺼지는지 본다."""
    notices = _admitted(
        _rows("floor-boundary", placement="stratified", declared_half_width=0.02),
        policy,
    )
    count = len(notices)
    at_floor = diagnose_prices(
        notices,
        reserve_price_count=_BIN_COUNT,
        draw_count=_DRAW_COUNT,
        min_sample_count=count,
    )
    below_floor = diagnose_prices(
        notices,
        reserve_price_count=_BIN_COUNT,
        draw_count=_DRAW_COUNT,
        min_sample_count=count + 1,
    )
    assert at_floor.placement.outside_range_rate is not None
    assert at_floor.draws.matched_rate is not None
    assert below_floor.placement.outside_range_rate is None
    assert below_floor.placement.one_per_bin_rate is None
    assert below_floor.placement.min_position_quartiles is None
    assert below_floor.draws.matched_rate is None
    assert (
        below_floor.placement.notice_count == at_floor.placement.notice_count == count
    )


# ── 지표의 방향 — 틀리게 바꾸면 붉어야 하는 자리(vr r1 H-3) ──────────────────

_MATCHED = 40
_UNMATCHED = 20
_UNMATCHED_SHIFT = 5000.0
"""한 군 안의 두 모집단 — 맞은 공고와 맞지 않은 공고. 군의 건수(60)와 둘 다 다르게 둬서
하한이 **어느 모집단에** 걸리는지가 갈린다."""


def _mixed_rows(label: str) -> list[dict[str, Any]]:
    """같은 군(반폭 0.02) 안에서 맞은 공고와 맞지 않은 공고를 섞는다."""
    return _rows(
        f"{label}-matched",
        placement="stratified",
        declared_half_width=0.02,
        count=_MATCHED,
    ) + _rows(
        f"{label}-unmatched",
        placement="stratified",
        declared_half_width=0.02,
        count=_UNMATCHED,
        planned_shift=_UNMATCHED_SHIFT,
    )


_MIDPOINT = 0.5
"""기준 분포의 중앙 — 관측이 어느 쪽에 몰렸는지를 이 값으로 가른다(제도 분포는 범위
안에서 대칭이라 평균이 0.5 다)."""

_OUTSIDE_SHIFT = 30_000_000.0
"""예정가격을 선언 범위 **밖**으로 미는 금액 — 반폭 0.02 의 범위는 기초금액 ±2천만 원이다."""

_BELOW_COUNT = 3
_ABOVE_COUNT = 7
"""아래로 벗어난 공고와 위로 벗어난 공고의 수를 **다르게** 둔다 — 같으면 두 방향을
맞바꿔도 단언이 참이다(vr 변이 0 이 그래서 초록이었다)."""


def test_the_two_out_of_range_directions_are_counted_separately(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-3 — `u < 0` 과 `u > 1` 을 따로 센다. 비대칭 모집단으로 방향을 잠근다."""
    payloads = _rows(
        "direction-inside",
        placement="stratified",
        declared_half_width=0.02,
        count=_MIN_SAMPLE_COUNT,
    )
    payloads += _rows(
        "direction-below",
        placement="stratified",
        declared_half_width=0.02,
        count=_BELOW_COUNT,
        planned_shift=-_OUTSIDE_SHIFT,
    )
    payloads += _rows(
        "direction-above",
        placement="stratified",
        declared_half_width=0.02,
        count=_ABOVE_COUNT,
        planned_shift=_OUTSIDE_SHIFT,
    )
    expected = _expected_positions(payloads)
    total = len(expected)
    below = sum(value < 0.0 for value in expected) / total
    above = sum(value > 1.0 for value in expected) / total
    assert below != above, (below, above)
    group = _group(_diagnosis(payloads, policy), GroupKind.ALL)
    assert group.positions.below_range_rate == below
    assert group.positions.above_range_rate == above


@pytest.mark.parametrize("crowding", ("low", "high"))
def test_the_max_deviation_sign_follows_the_crowding(
    crowding: str, policy: StrategyBacktestPolicy
) -> None:
    """G-3 — 최대 편차의 **부호**는 관측이 기준의 어느 쪽에 몰렸는가를 말한다.

    아래쪽에 몰리면 관측의 누적이 기준보다 앞서므로 양수다. 두 방향을 함께 재서 부호를
    잠근다 — 한 방향만 재면 반전 변이가 그 한 자리에서만 거짓이 되고도 초록일 수 있다
    (vr 변이 1)."""
    shift = -_OUTSIDE_SHIFT / 2.0 if crowding == "low" else _OUTSIDE_SHIFT / 2.0
    payloads = _rows(
        f"crowd-{crowding}",
        placement="stratified",
        declared_half_width=0.02,
        planned_shift=shift,
    )
    expected = _expected_positions(payloads)
    assert (fmean(expected) < _MIDPOINT) == (crowding == "low"), fmean(expected)
    group = _group(_diagnosis(payloads, policy), GroupKind.ALL)
    signed = group.positions.max_deviation_signed
    assert (signed > 0.0) == (crowding == "low"), signed
    # 관측의 위 끝을 넘어서면 관측의 누적은 1 이고 기준의 누적은 오르기만 하므로 편차의
    # 크기가 줄어든다 — 최대가 서는 자리는 **관측의 위 끝 이하**다. 격자의 끝(기준 표본의
    # 위 끝)으로 바꾸는 변이가 여기서 갈린다(vr 변이 A).
    assert group.positions.max_deviation_position <= max(expected) * (1.0 + 1e-9)


def test_the_difference_quartiles_come_from_the_unmatched_notices(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-5 — 분위수는 **맞지 않은** 공고의 차다(맞은 쪽에서 뽑으면 1 원 아래가 된다).

    기대값은 합성이 심은 차 그대로다 — 원문의 예정가격이 원 단위 정수라 1 원 안에서
    흔들린다(vr 변이 4)."""
    group = _group(
        _diagnosis(_mixed_rows("quartile-source"), policy, min_sample_count=_UNMATCHED),
        GroupKind.ALL,
    )
    assert group.draws.matched_rate == pytest.approx(_MATCHED / (_MATCHED + _UNMATCHED))
    for value in group.draws.difference_quartiles:
        assert value == pytest.approx(_UNMATCHED_SHIFT, abs=1.0)


def test_the_min_and_max_position_quartiles_are_not_swapped(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-4 — 공고별 **최소** 위치와 **최대** 위치의 분위수.

    가격 둘을 범위의 양 끝에 정확히 놓은 모집단이라 최소는 0, 최대는 1 이다(닫힌 값) —
    두 칸을 맞바꾸면 바로 붉어진다(vr 변이 5)."""
    group = _group(
        _diagnosis(
            _edge_rows(
                "quartile-order",
                base_amount=_BASE_AMOUNT,
                half_width=0.02,
                overshoot_won=0,
            ),
            policy,
        ),
        GroupKind.ALL,
    )
    assert group.placement.min_position_quartiles == (0.0, 0.0, 0.0)
    assert group.placement.max_position_quartiles == (1.0, 1.0, 1.0)


@pytest.mark.parametrize("picked", ("lowest", "highest"))
def test_the_rank_position_follows_the_drawn_numbers(
    picked: str, policy: StrategyBacktestPolicy
) -> None:
    """G-7 — 예정가격이 조합 평균들 가운데 **어디에** 놓이는가.

    가장 작은 넷을 뽑으면 그 평균은 조합 전부에서 최소라 순위가 0 쪽이고, 가장 큰 넷이면
    1 쪽이다. 십분위의 양 끝이 닫힌 값(1.0)이라 방향 반전이 바로 붉어진다(vr 변이 7)."""
    numbers = (
        tuple(range(1, _DRAW_COUNT + 1))
        if picked == "lowest"
        else tuple(range(_BIN_COUNT - _DRAW_COUNT + 1, _BIN_COUNT + 1))
    )
    group = _group(
        _diagnosis(
            _rows(
                f"rank-{picked}",
                placement="stratified",
                declared_half_width=0.02,
                drawn=numbers,
            ),
            policy,
        ),
        GroupKind.ALL,
    )
    assert group.uniformity.notice_count == _POPULATION
    deciles = group.uniformity.decile_proportions
    assert deciles[0 if picked == "lowest" else -1] == 1.0, deciles


def test_the_agency_variety_counts_the_agencies_not_the_notices(
    policy: StrategyBacktestPolicy,
) -> None:
    """H-2 — 수요기관은 **가짓수**만 낸다(코드 자체는 싣지 않는다).

    가짓수를 건수와 다르게 둬서 두 수를 맞바꾸는 변이가 붉어지게 한다(vr 변이 13)."""
    codes = ("A0001", "A0002", "A0003")
    group = _group(
        _diagnosis(
            _rows(
                "agency",
                placement="stratified",
                declared_half_width=0.02,
                agency_codes=codes,
            ),
            policy,
        ),
        GroupKind.ALL,
    )
    assert group.notice_count == _POPULATION
    assert group.agency_variety == len(codes)


# ── G-9 — 다른 축과 범위 군──────────────────────────────────────────────────


def _expected_positions(payloads: Sequence[dict[str, Any]]) -> list[float]:
    """행에서 **직접** 계산한 정규화 위치 — 도구의 함수를 부르지 않는다.

    식은 계약이 적은 것이다(`u = (사정률 - (1 + 시작률)) / (종료률 - 시작률)`, 사정률은
    `예정가격 ÷ 개찰 출처 기초금액`). 기대값을 도구 출력에서 역산하면 지표를 틀리게 바꿔도
    단언이 함께 틀려 초록이 된다(vr H-3)."""
    values: list[float] = []
    for payload in payloads:
        notice, outcome = payload["notice"], payload["outcome"]
        begin = notice["reserve_range_begin_rate"]
        end = notice["reserve_range_end_rate"]
        ratio = outcome["planned_price"] / outcome["opening_base_amount"]
        values.append((ratio - (1.0 + begin)) / (end - begin))
    return values


def test_the_opening_week_label_is_zero_padded_and_sorts_by_time() -> None:
    """G-9 의 개찰 주 표지 — 운영 어휘(`2026-W41`)와 같은 꼴이고 **시간 순으로 정렬된다**.

    0 을 채우지 않으면 `2026-W6` 이 `2026-W41` 뒤로 가고, 묶음을 문자열로 정렬하는 축에서
    주 순서가 뒤집힌다(cr r1 L-2). 지금 모집단은 W41 ~ W47 이라 드러나지 않는 자리다."""
    early = axes_module.opening_week(date(2026, 2, 2))
    late = axes_module.opening_week(date(2026, 10, 8))
    assert (early, late) == ("2026-W06", "2026-W41")
    assert early < late
    # ISO 해는 달력 해와 **다를 수 있다** — 1 월 1 일이 앞 해의 마지막 주에 들고, 12 월
    # 끝의 며칠이 다음 해 첫 주에 든다. 위의 두 날은 두 해가 같아 달력 해를 적는 변이가
    # 초록이다(cr r2 LOW-2). 아래 두 날은 그 변이에서 서로 다른 주가 한 표지로 접히거나
    # 한 주가 둘로 갈린다. 기대값은 stdlib 의 `date.isocalendar()` 로 확인했다.
    assert axes_module.opening_week(date(2027, 1, 1)) == "2026-W53"
    assert axes_module.opening_week(date(2025, 12, 29)) == "2026-W01"


def test_the_axis_bucket_carries_the_mean_and_the_standard_deviation(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-9 — 하한 이상인 묶음에 `u` 의 평균 · **표준편차** · KS 통계량이 붙는다(cr r1 H-1).

    세 칸이 서로 다른 수라는 것까지 본다 — 평균 칸에 KS 를, 표준편차 칸에 평균을 넣어도
    「칸이 있다」는 단언만으로는 초록이다(vr 변이 11)."""
    measured = _rows(
        "axis-measured",
        placement="stratified",
        declared_half_width=0.02,
        count=_MIN_SAMPLE_COUNT + 10,
        procurement_class="CLASS-MEASURED",
    )
    folded = _rows(
        "axis-folded",
        placement="stratified",
        declared_half_width=0.02,
        count=_MIN_SAMPLE_COUNT - 1,
        procurement_class="CLASS-FOLDED",
    )
    group = _group(_diagnosis(measured + folded, policy), GroupKind.ALL)
    axis = _axis(group, AxisName.PROCUREMENT_CLASS)
    assert [bucket.value for bucket in axis.buckets] == ["CLASS-MEASURED"]
    assert axis.folded_bucket_count == 1
    assert axis.folded_notice_count == _MIN_SAMPLE_COUNT - 1
    expected = _expected_positions(measured)
    bucket = axis.buckets[0]
    assert bucket.notice_count == len(expected)
    assert bucket.position_mean == pytest.approx(fmean(expected), rel=1e-12)
    assert bucket.position_standard_deviation == pytest.approx(
        stdev(expected), rel=1e-12
    )
    assert bucket.ks_statistic != pytest.approx(bucket.position_mean, rel=1e-6)


@pytest.mark.parametrize("offset", (0, 1))
def test_the_draw_difference_quartiles_need_their_own_population(
    offset: int, policy: StrategyBacktestPolicy
) -> None:
    """G-5 — 차의 분위수는 **맞지 않은 공고**가 하한 이상일 때만 낸다(vr r1 H-1 ①).

    한 건이면 그 「분위수」 셋이 모두 그 공고의 원 단위 차다(H-2). 경계 양쪽을 함께 재서
    부등호의 방향을 잠근다 — 군(60건)은 두 경우 모두 하한 위다."""
    group = _group(
        _diagnosis(
            _mixed_rows(f"g5-{offset}"), policy, min_sample_count=_UNMATCHED + offset
        ),
        GroupKind.ALL,
    )
    assert group.draws.notice_count == _MATCHED + _UNMATCHED
    assert group.draws.matched_rate is not None
    if offset == 0:
        assert group.draws.difference_quartiles is not None
        assert len(group.draws.difference_quartiles) == len(_QUARTILE_POINTS)
        return
    assert group.draws.difference_quartiles is None


@pytest.mark.parametrize("offset", (0, 1))
def test_the_uniformity_needs_the_matched_population(
    offset: int, policy: StrategyBacktestPolicy
) -> None:
    """G-7 — 순위의 분포는 **맞은 공고**가 하한 이상일 때만 낸다(계약 갱신 ②).

    G-7 의 모집단은 G-5 가 맞다고 센 공고다 — 그 수가 작으면 KS 통계량과 십분위 비율이
    건별 값에 가깝다."""
    group = _group(
        _diagnosis(
            _mixed_rows(f"g7-{offset}"), policy, min_sample_count=_MATCHED + offset
        ),
        GroupKind.ALL,
    )
    assert group.uniformity.notice_count == _MATCHED
    assert group.uniformity.unmatched_count == _UNMATCHED
    if offset == 0:
        assert group.uniformity.ks_statistic is not None
        assert group.uniformity.decile_proportions is not None
        return
    assert group.uniformity.ks_statistic is None
    assert group.uniformity.decile_proportions is None


def _value_cells(record: Any) -> list[tuple[str, str, Any]]:
    """레코드 트리의 **값 칸** 전수 `(타입, 칸, 값)` — 이름을 열거하지 않고 타입에서 만든다.

    값 칸은 「없을 수 있다고 선언된 칸」(`| None`)과 「수의 tuple」이다. 계수(`_count` 로
    끝나는 칸)와 표지는 뺀다 — 접힌 군도 계수는 낸다(계약 G-6 · cr r1 L-4)."""
    cells: list[tuple[str, str, Any]] = []
    for info in dataclasses.fields(record):
        value = getattr(record, info.name)
        if dataclasses.is_dataclass(value):
            cells.extend(_value_cells(value))
            continue
        if isinstance(value, tuple) and value and dataclasses.is_dataclass(value[0]):
            for item in value:
                cells.extend(_value_cells(item))
            continue
        annotation = str(info.type)
        if info.name.endswith("_count"):
            continue
        if "None" in annotation or "tuple[float" in annotation:
            cells.append((type(record).__name__, info.name, value))
    return cells


def test_no_group_record_below_the_floor_carries_a_value(
    policy: StrategyBacktestPolicy,
) -> None:
    """하한 아래에서는 **출력 전체**에 값 칸이 없다 — 칸 목록은 타입 트리에서 생성한다.

    하한을 모집단보다 크게 둬서 군 · 범위 쌍 · 축 묶음 · 가격 축 · 추첨 축이 모두 아래로
    간다. 열거로 적으면 칸을 더하는 라운드가 그 칸을 빠뜨린다(이 slice 가 두 번 겪은 자리다)."""
    diagnosis = _diagnosis(
        _mixed_rows("floor-all"), policy, min_sample_count=_POPULATION * 10
    )
    cells = [cell for group in diagnosis.groups for cell in _value_cells(group)]
    assert cells, "값 칸을 하나도 찾지 못했다 — 전수가 헛돈다"
    filled = [cell for cell in cells if cell[2] not in (None, ())]
    assert not filled, filled


# ── G-10 — 창의 크기 ─────────────────────────────────────────────────────────


def test_the_window_rows_equal_the_window_plan(
    policy: StrategyBacktestPolicy,
) -> None:
    """G-10 — 창별 행 수가 `plan_backtest_windows` 가 본 것과 같다(배제 사유 포함).

    두 판을 **각자의 표본으로** 재는지도 함께 본다: 넓은 공고를 다른 달에 개찰시켜 두 판의
    창 구성이 달라지게 뒀다 — 민감도 a 판을 주 판으로 바꿔치는 변이가 붉어진다(vr 변이 12)."""
    payloads = _rows(
        "windows",
        placement="stratified",
        declared_half_width=0.02,
        opened_days=("2026-06-15", "2026-06-22", "2026-07-06"),
    )
    payloads += _rows(
        "windows-wide",
        placement="stratified",
        declared_half_width=0.03,
        count=_MIN_SAMPLE_COUNT,
        opened_days=("2026-08-10", "2026-08-17"),
    )
    diagnosis = _diagnosis(payloads, policy)
    admitted = _admitted(payloads, policy)
    limit = policy.sensitivity.wide_reserve_half_width
    narrow = tuple(item for item in admitted if is_narrow_reserve_range(item, limit))
    assert len(narrow) < len(admitted), "두 판의 표본이 달라야 이 test 가 둘을 가른다"
    expected_by_board = {
        str(SampleVariant.MAIN): plan_backtest_windows(admitted, policy),
        str(SampleVariant.EXCLUDE_WIDE_RESERVE_RANGE): plan_backtest_windows(
            narrow, policy
        ),
    }
    measured_by_board = {}
    for name, plan in expected_by_board.items():
        board = [item for item in diagnosis.windows if item.board == name]
        assert len(board) == 1
        measured = {item.index: item.notice_count for item in board[0].windows}
        expected = {
            assignment.window.index: len(assignment.notices)
            for assignment in plan.selected
        } | {exclusion.window.index: exclusion.row_count for exclusion in plan.excluded}
        assert measured == expected, name
        measured_by_board[name] = measured
        reasons = {item.index: item.reason for item in board[0].windows}
        for exclusion in plan.excluded:
            assert reasons[exclusion.window.index] == str(exclusion.reason)
    shapes = [tuple(sorted(item.items())) for item in measured_by_board.values()]
    assert len(set(shapes)) == len(shapes), measured_by_board


# ── H-2 — 출력에 식별 칸이 없다 ──────────────────────────────────────────────


def _field_names(annotation: object, seen: set[type]) -> set[str]:
    """레코드 트리의 필드 이름 전수 — tuple 원소 타입까지 들어간다."""
    names: set[str] = set()
    for info in dataclasses.fields(annotation):  # type: ignore[arg-type]
        names.add(info.name)
        for inner in _nested(info.type):
            if inner in seen:
                continue
            seen.add(inner)
            names |= _field_names(inner, seen)
    return names


def _nested(annotation: object) -> list[type]:
    found: list[type] = []
    for candidate in diagnosis_module.RECORD_TYPES:
        if candidate.__name__ in str(annotation):
            found.append(candidate)
    return found


_IDENTIFYING_FIELDS: Final[frozenset[str]] = (
    frozenset(info.name for info in dataclasses.fields(AdmittedNotice))
    | frozenset(info.name for info in dataclasses.fields(NoticeObservation))
    | frozenset(info.name for info in dataclasses.fields(OpeningOutcome))
)
"""금지 이름은 **열거가 아니라 생성**이다 — 공고 하나를 나르는 세 타입의 칸 전부. 그
이름이 출력 레코드에 하나라도 있으면 건별 값이 실릴 자리가 생긴 것이다(H-2)."""


def test_the_output_records_have_no_per_notice_field() -> None:
    """H-2 — **출력 타입**으로 닫는다. 출력은 레코드를 그대로 직렬화한 것이라, 타입에
    칸이 없으면 JSON 에도 없다."""
    names = _field_names(diagnosis_module.Diagnosis, set())
    assert names, "필드를 하나도 찾지 못했다 — 전수가 헛돈다"
    assert not (names & _IDENTIFYING_FIELDS), sorted(names & _IDENTIFYING_FIELDS)


def test_the_output_json_carries_no_synthetic_identifier(
    policy: StrategyBacktestPolicy,
) -> None:
    """같은 사실을 **바이트에서** 다시 본다 — 합성 행의 키 해시·기관 코드·금액이 출력에
    나타나지 않는다(타입 단언의 양성 대조 쪽)."""
    payloads = _rows("privacy", placement="stratified", declared_half_width=0.02)
    document = canonical_diagnosis_bytes(_diagnosis(payloads, policy)).decode("utf-8")
    for payload in payloads:
        assert payload["notice"]["notice_key_hash"] not in document
    for code in _DEFAULT_AGENCY_CODES:
        assert code not in document
    assert str(_BASE_AMOUNT) not in document


def test_the_output_is_byte_identical_for_the_same_input(
    policy: StrategyBacktestPolicy,
) -> None:
    """결정성 — 같은 입력이면 같은 바이트(seed 고정 · 키 정렬)."""
    payloads = _rows("determinism", placement="stratified", declared_half_width=0.02)
    first = canonical_diagnosis_bytes(_diagnosis(payloads, policy))
    second = canonical_diagnosis_bytes(_diagnosis(payloads, policy))
    assert first == second
    assert json.loads(first)["schema_version"]


# ── 정책 값은 CLI 가 풀어 넘긴다 ────────────────────────────────────────────


def test_the_diagnosis_calculation_modules_read_no_policy_value(
    policy: StrategyBacktestPolicy,
) -> None:
    """계산 모듈은 정책 **객체를 넘기기만** 한다 — 값을 꺼내 읽는 자리가 없다.

    그래서 진단은 판정 경로의 쓰임 명단에 섞이지 않고, 명단은 판정 경로만 잰다."""
    root = Path(diagnosis_module.__file__).resolve().parent
    for path in sorted(root.glob("fit_diagnosis*.py")):
        source = path.read_text(encoding="utf-8")
        found = scan_source_for_uses(policy, source, module=path.stem)
        assert found == (), (path.name, found)


_POLICY_READ_PROBE: Final[str] = """
def probe(policy):
    return consume(policy.fit.min_sample_count)
"""


def test_the_policy_read_sweep_actually_sees_a_read(
    policy: StrategyBacktestPolicy,
) -> None:
    """양성 대조 — 위 두 단언이 헛돌지 않는다."""
    found = scan_source_for_uses(policy, _POLICY_READ_PROBE, module="probe")
    assert [use.key for use in found] == ["fit.min_sample_count"]
