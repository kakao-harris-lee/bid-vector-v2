"""M16/16A1 D-16A1-5 — 수집 사전 거르기(Kotlin)와 사전 등록 규칙 표(이 모듈)의 **어휘 등식**.

둘은 다른 언어에 살고 규칙 표 코드는 고정이다(M8 의 판정 입력이 그 커밋을 가리킨다). 그래서
가운데 중립 파일 `config/quality/award-method-prefilter.properties` 를 두고 **양쪽이 값을 읽어**
맞댄다 — 문자열 grep 이 아니다. Kotlin 쪽 짝은 `app` 의 `AwardMethodPrefilterParityTest` 가
같은 파일을 읽어 출하 정책 표와 맞댄다. 한쪽만 바뀌면 그쪽이 붉다.

이 파일은 규칙 표를 **읽기만** 한다(무변경). 선례는 `serving/test_policy_kotlin_parity.py` 다.
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

from ml_engine.evaluation.backtest.observations import (
    BusinessCategory,
    NoticeObservation,
    OpeningOutcome,
    SnapshotRow,
)
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
)
from ml_engine.evaluation.backtest.reasons import ExclusionReason
from ml_engine.evaluation.backtest.rules import (
    _QUALIFICATION_SCREENING_MARKERS,
    _SHIP_MANUFACTURING_CLASS_CODES,
    _SHIP_MANUFACTURING_MARKERS,
    _SMALL_SUM_QUOTE_MARKERS,
    _SME_COMPETITION_MARKERS,
    EXCLUSION_RULE_ORDER,
    structural_reason,
)

_REPO_ROOT = Path(__file__).resolve().parents[3]
_PREFILTER_PATH = (
    _REPO_ROOT / "config" / "quality" / "award-method-prefilter.properties"
)
_SHIPPED_POLICY = _REPO_ROOT / "ml-engine" / "policy" / "strategy-backtest-v2.yaml"

_PREFIX = "award-method-prefilter."
_EVERY_DIVISION = "every"

# 중립 파일이 드는 네 사유의 규칙 표 상수 — **값**으로 맞댄다(이름이 아니다).
_MARKERS_IN_RULE_TABLE: dict[str, frozenset[str]] = {
    ExclusionReason.SMALL_SUM_QUOTE: _SMALL_SUM_QUOTE_MARKERS,
    ExclusionReason.SME_COMPETITION_SCREENING: _SME_COMPETITION_MARKERS,
    ExclusionReason.SHIP_MANUFACTURING: _SHIP_MANUFACTURING_MARKERS,
    ExclusionReason.NOT_QUALIFICATION_SCREENING: _QUALIFICATION_SCREENING_MARKERS,
}


@dataclass(frozen=True)
class _FileRule:
    exclusion: str
    markers: tuple[str, ...]
    divisions: str
    negated: bool


def _properties() -> dict[str, str]:
    values: dict[str, str] = {}
    for line in _PREFILTER_PATH.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        key, _, value = stripped.partition("=")
        values[key.strip()] = value.strip()
    return values


def _file_rules() -> tuple[_FileRule, ...]:
    values = _properties()
    order = tuple(values[f"{_PREFIX}order"].split(","))
    negated = frozenset(values[f"{_PREFIX}negated"].split(","))
    rules = []
    for exclusion in order:
        rules.append(
            _FileRule(
                exclusion=exclusion,
                markers=tuple(values[f"{_PREFIX}markers.{exclusion}"].split(",")),
                divisions=values[f"{_PREFIX}divisions.{exclusion}"],
                negated=exclusion in negated,
            )
        )
    return tuple(rules)


def _policy() -> StrategyBacktestPolicy:
    policy = load_strategy_backtest_policy(_SHIPPED_POLICY)
    assert isinstance(policy, StrategyBacktestPolicy), (
        f"출하 정책 로드 실패: {policy!r}"
    )
    return policy


def _row(method_name: str | None, category: BusinessCategory) -> SnapshotRow:
    """방법명 규칙까지만 가는 최소 행 — 네 규칙은 규칙 표의 앞쪽이라 뒤 칸이 비어도 그 전에 걸린다."""
    return SnapshotRow(
        notice=NoticeObservation(
            notice_key_hash="0" * 64,
            category=category,
            noticed_on=None,
            bid_close_at=None,
            base_amount=None,
            base_amount_disclosed_at=None,
            floor_rate=None,
            reserve_range_begin_rate=None,
            reserve_range_end_rate=None,
            a_value=None,
            successful_bid_method_code=None,
            successful_bid_method_name=method_name,
            prearranged_price_decision_method=None,
            notice_ordinal=0,
            procurement_class_code=None,
            demand_agency_code=None,
            bid_price_formula_a_applicable=None,
            pure_construction_cost=None,
            has_award_method_application_standard=False,
            has_application_basis_content=False,
        ),
        outcome=OpeningOutcome(
            opened_on=None,
            planned_price=None,
            progress_division=None,
            opening_base_amount=None,
            reserve_prices=None,
            drawn_serial_numbers=None,
            participant_count=None,
            bidder_rows=(),
        ),
    )


def _prefilter_exclusion(
    rules: tuple[_FileRule, ...], method_name: str, category: BusinessCategory
) -> str | None:
    """중립 파일의 표로 거르면 어느 사유인가 — Kotlin 술어의 미러다(순서·부분 문자열·업무 제한).

    공백뿐인 방법명은 **거르지 않는다** — Kotlin 쪽은 그 값이 「값」 갈래에 들어올 수 없게 타입이 막고
    (`Named` 생성자), 이 미러는 같은 자리에서 같은 답을 낸다."""
    if not method_name.strip():
        return None
    for rule in rules:
        if (
            rule.divisions != _EVERY_DIVISION
            and category.value not in rule.divisions.split(",")
        ):
            continue
        has_marker = any(marker in method_name for marker in rule.markers)
        if has_marker != rule.negated:
            return rule.exclusion
    return None


def test_file_markers_match_rule_table_constants() -> None:
    """표지는 **값**으로 같아야 한다 — 규칙 표 상수를 import 해 집합으로 맞댄다."""
    for rule in _file_rules():
        assert frozenset(rule.markers) == _MARKERS_IN_RULE_TABLE[rule.exclusion], (
            f"{rule.exclusion} 표지가 규칙 표와 다르다"
        )


def test_file_order_matches_rule_table_order() -> None:
    """순서도 계약이다 — 규칙 표의 순서를 네 사유로 좁힌 것과 같아야 한다(우회 ⓑ)."""
    four = {rule.exclusion for rule in _file_rules()}
    in_rule_table = tuple(
        reason.value for reason in EXCLUSION_RULE_ORDER if reason.value in four
    )
    assert tuple(rule.exclusion for rule in _file_rules()) == in_rule_table


def test_file_covers_exactly_the_four_award_method_reasons() -> None:
    """넷뿐이다 — 규칙 표의 다른 사유가 중립 파일에 들어오면 사전 거르기가 규칙 표보다 넓어진다."""
    assert {rule.exclusion for rule in _file_rules()} == {
        reason for reason in _MARKERS_IN_RULE_TABLE
    }


def test_only_the_qualification_rule_is_negated() -> None:
    """부정 규칙 하나 — 규칙 표에서 「표지가 없을 때 제외」인 것은 적격심사 축뿐이다."""
    assert [rule.exclusion for rule in _file_rules() if rule.negated] == [
        ExclusionReason.NOT_QUALIFICATION_SCREENING
    ]


def test_ship_rule_is_restricted_to_goods_in_both_sides() -> None:
    """⑧ 은 분류 코드 공간이 비어 있어 **물품에서 방법명 표지로만** 발화한다 — 중립 파일도 그래야 한다."""
    assert not _SHIP_MANUFACTURING_CLASS_CODES, (
        "분류 코드 집합이 채워졌다 — 사전 거르기의 ⑧ 축을 다시 봐야 한다"
    )
    ship = next(
        rule
        for rule in _file_rules()
        if rule.exclusion == ExclusionReason.SHIP_MANUFACTURING
    )
    assert ship.divisions.split(",") == [BusinessCategory.GOODS.value]
    policy = _policy()
    marker = next(iter(_SHIP_MANUFACTURING_MARKERS))
    for category in (BusinessCategory.CONSTRUCTION, BusinessCategory.SERVICE):
        name = f"{marker} {next(iter(_QUALIFICATION_SCREENING_MARKERS))}"
        assert (
            structural_reason(_row(name, category), policy)
            is not ExclusionReason.SHIP_MANUFACTURING
        )


def test_file_table_reproduces_rule_table_on_probe_names() -> None:
    """거동 등식 — 중립 파일의 표로 거른 사유가 규칙 표의 첫 사유와 같다(방법명이 있는 공고에서).

    표지를 조합한 탐침으로 순서·부정·업무 제한을 한꺼번에 잰다. 방법명이 **없는** 공고는 규칙 표가
    `BID_METHOD_ABSENT` 로 먼저 거르고 사전 거르기는 거르지 않는다 — 그것이 「그보다 좁게만」이고
    아래 짝 test 가 그 한 방향을 잠근다."""
    rules = _file_rules()
    policy = _policy()
    small = next(iter(_SMALL_SUM_QUOTE_MARKERS))
    sme = next(iter(_SME_COMPETITION_MARKERS))
    ship = next(iter(_SHIP_MANUFACTURING_MARKERS))
    screening = sorted(_QUALIFICATION_SCREENING_MARKERS)
    probes = [
        small,
        sme,
        ship,
        *screening,
        f"{small} {screening[0]}",
        f"{sme} {screening[0]}",
        f"{ship} {screening[0]}",
        f"{small}{sme}",
        "협상에 의한 계약",
        f"{screening[0]}제-추정가격이 4억원 미만",
    ]
    four = frozenset(_MARKERS_IN_RULE_TABLE)
    for category in BusinessCategory:
        for probe in probes:
            first = structural_reason(_row(probe, category), policy)
            # 규칙 표의 첫 사유가 **네 사유 가운데 하나일 때만** 사전 거르기가 거른다. 그 밖의
            # 사유(값 결측 등)는 상세를 받아야 비로소 서는 것이라 거르기의 자리가 아니다.
            expected = first.value if first in four else None
            actual = _prefilter_exclusion(rules, probe, category)
            assert actual == expected, f"사유가 갈린다 — 업무 {category.value}"


def test_prefilter_abstains_where_the_rule_table_calls_the_method_absent() -> None:
    """방법명이 없으면 사전 거르기는 **거르지 않는다**(fail-open) — 규칙 표는 그 공고를 제외한다.

    사전 거르기가 규칙 표보다 **좁다**는 것의 한 방향이고, 거르기가 그 사유를 사칭하면 표본을 조용히
    깎는다(공고 목록을 아직 받지 못한 주가 통째로 사라진다)."""
    policy = _policy()
    for category in BusinessCategory:
        assert (
            structural_reason(_row(None, category), policy)
            is ExclusionReason.BID_METHOD_ABSENT
        )
        assert _prefilter_exclusion(_file_rules(), "", category) is None
