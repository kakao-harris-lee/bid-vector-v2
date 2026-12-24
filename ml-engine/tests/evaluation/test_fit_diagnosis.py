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


# ── G-9 — 다른 축과 범위 군 ──────────────────────────────────────────────────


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
    early = diagnosis_module._opening_week(date(2026, 2, 2))
    late = diagnosis_module._opening_week(date(2026, 10, 8))
    assert (early, late) == ("2026-W06", "2026-W41")
    assert early < late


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
    axis = next(item for item in group.axes if item.axis is AxisName.PROCUREMENT_CLASS)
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


_MATCHED = 40
_UNMATCHED = 20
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
        planned_shift=5000.0,
    )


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
    """G-10 — 창별 행 수가 `plan_backtest_windows` 가 본 것과 같다(배제 사유 포함)."""
    payloads = _rows(
        "windows",
        placement="stratified",
        declared_half_width=0.02,
        opened_days=("2026-06-15", "2026-06-22", "2026-07-06"),
    )
    diagnosis = _diagnosis(payloads, policy)
    admitted = _admitted(payloads, policy)
    plan = plan_backtest_windows(admitted, policy)
    board = [item for item in diagnosis.windows if item.board == "MAIN"]
    assert len(board) == 1
    measured = {item.index: item.notice_count for item in board[0].windows}
    expected = {
        assignment.window.index: len(assignment.notices) for assignment in plan.selected
    } | {exclusion.window.index: exclusion.row_count for exclusion in plan.excluded}
    assert measured == expected
    reasons = {item.index: item.reason for item in board[0].windows}
    for exclusion in plan.excluded:
        assert reasons[exclusion.window.index] == str(exclusion.reason)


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
    assert "A0001" not in document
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
