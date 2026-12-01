"""M16/16A1 D-16A1-5 — 수집 사전 거르기(Kotlin)와 사전 등록 규칙 표(이 모듈)의 **거동 등식**.

둘은 다른 언어에 살고 규칙 표 코드는 고정이다(M8 의 판정 입력이 그 커밋을 가리킨다). 그래서 가운데
중립 파일 둘을 두고 **양쪽이 자기 출하 술어를 돌려** 맞댄다.

- `award-method-prefilter.properties` — **표**(순서 · 표지 · 부정 · 적용 업무). 값 축을 닫는다.
- `award-method-corpus.tsv` — **거동**. 방법명 corpus 와 (이름, 업무) 쌍의 첫 사유 표다. 이 파일의 사유
  열은 **규칙 표를 돌린 산출**이고(아래 [render_corpus]), 이 test 가 다시 돌려 committed 바이트와
  맞댄다. Kotlin 짝(`app` 의 `AwardMethodPrefilterParityTest`)은 같은 파일을 읽어 **출하 경로**
  `decideDetailFetch` 의 답과 맞댄다.

표만 맞대면 **술어 본문의 의미**가 열린다(verifier r1 F-1·F-2 가 그 둘을 변이로 실측했다 — 상수와
표를 그대로 둔 채 양쪽 본문을 바꿔도 초록이었다). corpus 가 그 구멍을 닫는다: 한쪽 본문이 바뀌면 그쪽
test 가 붉다.

**손 미러를 두지 않는다.** 앞 판에는 이 파일 안에 Kotlin 술어를 옮긴 함수가 있었고, 그것이 Kotlin 과
따로 표류하는 길이었다(code-review r1 LOW①). 지금 이 파일이 부르는 술어는 출하 `structural_reason`
하나다.

재생성 명령(사유 열을 다시 낼 때):

    cd ml-engine && uv run --no-sync python -c \
      "from tests.evaluation.test_award_method_prefilter_parity import render_corpus; \
       import pathlib; pathlib.Path('../config/quality/award-method-corpus.tsv') \
         .write_text(render_corpus(), encoding='utf-8')"

이 파일은 규칙 표를 **읽기만** 한다(무변경). 선례는 `serving/test_policy_kotlin_parity.py` 다.
"""

from __future__ import annotations

import hashlib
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
_CORPUS_PATH = _REPO_ROOT / "config" / "quality" / "award-method-corpus.tsv"
_CORPUS_ROWS_KEY = "award-method-corpus.rows"
_CORPUS_DIGEST_KEY = "award-method-corpus.names-sha256"

# corpus 의 이름은 **구분자로 감싼다** — 실측 어휘에 앞뒤 공백이 있는 이름이 있고(1 건), 그것을 줄
# 끝·줄 머리에 두면 도구가 조용히 깎는다. 구분자는 실측 164 이름에 0 건인 문자다.
_NAME_OPEN = "|"
_NAME_CLOSE = "|"
_NONE = "NONE"

# corpus 가 도는 업무 — 규칙 표의 닫힌 셋이다. Kotlin 의 `BusinessDivision` 은 외자까지 넷이고 그
# 차이는 `OPEN-16A1-FOREIGN-DIVISION` 이 든다(물품·외자 수집이 아직 배선되지 않았다).
_CORPUS_DIVISIONS: tuple[BusinessCategory, ...] = (
    BusinessCategory.CONSTRUCTION,
    BusinessCategory.SERVICE,
    BusinessCategory.GOODS,
)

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


def _four_reasons() -> frozenset[str]:
    return frozenset(_MARKERS_IN_RULE_TABLE)


def _verdict_of(name: str, category: BusinessCategory) -> str:
    """규칙 표의 첫 사유가 **네 사유 가운데 하나일 때만** 사전 거르기가 거른다.

    그 밖의 사유(값 결측 등)는 상세를 받아야 비로소 서는 것이라 거르기의 자리가 아니다 — 거르기는
    그 공고를 통과시킨다([_NONE])."""
    first = structural_reason(_row(name, category), _policy())
    return (
        first.value if first is not None and first.value in _four_reasons() else _NONE
    )


def _corpus_lines() -> list[str]:
    return _CORPUS_PATH.read_text(encoding="utf-8").splitlines()


def _corpus_names() -> list[str]:
    """committed 파일의 **이름 열만** 읽는다 — 사유 열은 이 모듈이 다시 낸다."""
    names = []
    for line in _corpus_lines():
        if not line.strip() or line.startswith("#"):
            continue
        field = line.split("\t")[0]
        assert field.startswith(_NAME_OPEN) and field.endswith(_NAME_CLOSE), (
            f"이름 열이 구분자로 감싸이지 않았다: {field!r}"
        )
        names.append(field[len(_NAME_OPEN) : -len(_NAME_CLOSE)])
    return names


def render_corpus() -> str:
    """corpus 파일 전문 — 이름은 committed 파일에서, 사유 열은 **출하 규칙 표**에서 온다."""
    head = [line for line in _corpus_lines() if line.startswith("#")]
    rows = [
        "\t".join(
            [f"{_NAME_OPEN}{name}{_NAME_CLOSE}"]
            + [_verdict_of(name, category) for category in _CORPUS_DIVISIONS]
        )
        for name in _corpus_names()
    ]
    return "\n".join(head + rows) + "\n"


def test_corpus_verdicts_are_what_the_rule_table_says() -> None:
    """**거동 등식의 Python 쪽.** committed 사유 열 == 지금 규칙 표를 돌린 산출.

    규칙 표의 술어 **본문**이 바뀌면(상수·순서를 그대로 둔 채라도) 이 단언이 붉다 — F-1 이 지목한
    구멍이다. Kotlin 쪽 본문은 같은 파일을 읽는 Kotlin 짝이 잰다(F-2)."""
    assert _CORPUS_PATH.read_text(encoding="utf-8") == render_corpus(), (
        "corpus 의 사유 열이 규칙 표와 어긋난다 — 재생성 명령은 이 모듈 docstring 에 있다"
    )


def test_corpus_pin_matches_rows_and_name_digest() -> None:
    """**corpus 를 줄이는 편집이 붉다**(M16/16A1b D-5 · 16A1 verifier r2 F-9).

    「네 사유와 통과를 다 밟는다」는 **비움**만 막는다 — 다섯 답을 처음 밟는 5 행으로 줄이면 그 단언도,
    형식 단언도, 사유 열 등식도 전부 초록이고 그 축소본 위에서는 닫았던 구멍이 다시 열린다(실측:
    규칙 표 본문에 어휘를 인라인하는 변이가 다시 초록이 됐다).

    그래서 **행 수와 이름 열의 다이제스트**를 중립 파일에 핀하고 양쪽이 같은 핀을 단언한다. 핀이
    corpus 와 **다른 파일**에 있는 것이 처방의 핵심이다 — 같은 파일에 두면 줄이는 편집이 한 파일 안에서
    끝난다. 다이제스트의 입력 꼴과 산출 명령은 그 파일의 주석이 든다(여기서 미러를 짓지 않는다)."""
    names = _corpus_names()
    properties = _properties()
    assert str(len(names)) == properties[_CORPUS_ROWS_KEY], (
        f"corpus 의 행 수가 핀과 다르다: {len(names)} ≠ {properties[_CORPUS_ROWS_KEY]}"
    )
    digest = hashlib.sha256(
        "".join(f"{name}\n" for name in names).encode("utf-8")
    ).hexdigest()
    assert digest == properties[_CORPUS_DIGEST_KEY], (
        "corpus 이름 열의 다이제스트가 핀과 다르다 — 이름을 더하거나 줄였으면 "
        "중립 파일의 두 줄을 그 산출 명령의 출력으로 다시 적는다"
    )


def test_corpus_format_is_closed() -> None:
    """형식이 열려 있으면 등식이 조용히 비워진다 — 구분자·탭·중복·공백뿐 이름을 닫는다."""
    names = _corpus_names()
    assert names, "corpus 가 비었다"
    assert len(set(names)) == len(names), "corpus 에 같은 이름이 두 번 있다"
    for name in names:
        assert name.strip(), f"공백뿐인 이름은 corpus 에 둘 수 없다: {name!r}"
        assert _NAME_OPEN not in name and "\t" not in name, (
            f"이름이 구분자나 탭을 담는다: {name!r}"
        )
    for line in _corpus_lines():
        if not line.strip() or line.startswith("#"):
            continue
        assert len(line.split("\t")) == 1 + len(_CORPUS_DIVISIONS), (
            f"열 수가 다르다: {line!r}"
        )


def test_corpus_covers_the_four_reasons_and_the_pass_through() -> None:
    """corpus 가 **답을 다 밟는가** — 네 사유 전부와 통과가 적어도 한 번씩 나와야 등식이 공허하지 않다.

    선박은 규칙 표가 물품에서만 발화하므로 물품 열에서만 나온다."""
    seen = {
        _verdict_of(name, category)
        for name in _corpus_names()
        for category in _CORPUS_DIVISIONS
    }
    assert seen == _four_reasons() | {_NONE}, f"밟지 않은 답이 있다: {seen}"


def test_corpus_carries_no_row_values() -> None:
    """corpus 는 **방법명 문자열뿐**이다 — 공고 식별자·사업자번호·상호 접미가 섞이면 붉다."""
    import re

    for name in _corpus_names():
        assert not re.search(r"20[0-9]{7,}", name), f"공고번호 꼴이 섞였다: {name!r}"
        assert not re.search(r"[0-9]{3}-[0-9]{2}-[0-9]{5}", name), (
            f"사업자번호 꼴: {name!r}"
        )
        assert not re.search(r"\(주\)|㈜|주식회사|유한회사", name), (
            f"상호 접미: {name!r}"
        )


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
    # 그 좁음의 Kotlin 쪽 절반은 타입이 진다 — `AwardMethodAxis.Named` 가 공백뿐인 값을 거부하고
    # 셋(`NotConsulted`·`NoNoticeRow`·`NoMethodName`)이 전부 거르지 않는다. corpus 는 이름이 **있는**
    # 공고만 다루므로(형식 단언) 이 축은 corpus 밖이고, Kotlin `AwardMethodPrefilterTest` 가 잰다.
