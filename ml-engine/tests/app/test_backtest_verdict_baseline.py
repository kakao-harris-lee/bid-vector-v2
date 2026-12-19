"""RED — M16/16F-1 D-8. **스냅숏 하나의 판정값은 앞 판과 같다.**

16F-1 은 판정 JSON 의 형식을 바꾼다(형식 version 을 올리고 닻이 스냅숏마다 한 항목인
목록이 된다). 그래서 전문 바이트 등식은 성립하지 않는다 — 대신 **그 두 축을 뺀**
canonical 바이트가 같은지를 잰다. 앞 판의 바이트는 착수 base 코드가 낸 것이고
`fixtures/verdict-baseline/` 에 입력(정책 두 벌)과 함께 고정돼 있다(그 디렉터리의
`README.md` 가 출처와 갱신 규칙을 든다).

정책을 그 디렉터리의 **사본**으로 읽는 이유: 출하 파일에서 파생시키면 출하 정책이 바뀌는
날 이 등식이 「판정의 뜻이 바뀌었다」가 아니라 「입력이 바뀌었다」로 붉는다.
"""

from __future__ import annotations

import json
from typing import Any

from ml_engine.app.backtest_job import JobCompleted, run_backtest_job
from ml_engine.evaluation.backtest.records import SampleVariant
from ml_engine.evaluation.backtest.report import VERDICT_SCHEMA_VERSION
from tests.app._verdict_baseline import (
    BASELINE_BACKTEST_POLICY,
    BASELINE_INFERENCE_POLICY,
    BASELINE_VERDICT,
    CURRENT_ANCHOR_KEYS,
    PRIOR_ANCHOR_KEYS,
    canonical_without_version_and_anchors,
)
from tests.evaluation._backtest_fixture import fixture_dir


def _current_verdict_bytes() -> bytes:
    outcome = run_backtest_job(
        snapshot_uris=(fixture_dir().as_uri(),),
        backtest_policy_path=BASELINE_BACKTEST_POLICY,
        inference_policy_path=BASELINE_INFERENCE_POLICY,
    )
    assert isinstance(outcome, JobCompleted), outcome
    return outcome.verdict_bytes


def _mutated_baseline() -> bytes:
    """고정본에서 **판정값 한 칸**만 바꾼 문서 — 필터의 자기 측정용."""
    payload: Any = json.loads(BASELINE_VERDICT.read_bytes())
    variant = payload["variants"][0]
    variant["scored_notice_count"] = variant["scored_notice_count"] + 1
    return json.dumps(payload, sort_keys=True, separators=(",", ":")).encode("utf-8")


def test_the_pinned_baseline_is_three_verdicts_not_three_stops() -> None:
    """등식이 공허하지 않다 — 멈춘 판만 담긴 고정본이면 판정값을 아무것도 재지 않는다."""
    payload: Any = json.loads(BASELINE_VERDICT.read_bytes())
    variants = payload["variants"]
    assert len(variants) == len(SampleVariant)
    assert all("stopped" not in variant for variant in variants), [
        variant.get("stopped") for variant in variants
    ]
    assert all(variant["strategies"] for variant in variants)


def test_a_single_snapshot_keeps_the_prior_verdict_values() -> None:
    """D-8 — 형식 version 넷과 닻 자리 셋을 뺀 canonical 바이트가 앞 판과 같다."""
    prior = canonical_without_version_and_anchors(
        BASELINE_VERDICT.read_bytes(), anchor_keys=PRIOR_ANCHOR_KEYS
    )
    current = canonical_without_version_and_anchors(
        _current_verdict_bytes(), anchor_keys=CURRENT_ANCHOR_KEYS
    )
    assert current == prior


def test_the_filter_refuses_a_document_whose_anchor_shape_was_misdeclared() -> None:
    """필터가 **선언한 꼴만** 뺀다 — 앞 판 문서에서 새 판의 목록 키를 빼려 하면 선다.

    이 방향이 닫혀 있지 않으면 「뺄 것이 없어 조용히 통과」가 등식을 공허하게 만든다."""
    baseline = BASELINE_VERDICT.read_bytes()
    try:
        canonical_without_version_and_anchors(baseline, anchor_keys=CURRENT_ANCHOR_KEYS)
    except KeyError:
        pass
    else:
        raise AssertionError("앞 판 문서가 새 판의 닻 꼴로 통과했다")

    current = _current_verdict_bytes()
    try:
        canonical_without_version_and_anchors(current, anchor_keys=PRIOR_ANCHOR_KEYS)
    except KeyError:
        pass
    else:
        raise AssertionError("새 판 문서가 앞 판의 닻 꼴로 통과했다")


def test_the_filter_still_sees_a_changed_verdict_value() -> None:
    """자기 측정 — 판정값 한 칸을 바꾼 문서는 그 필터를 지나도 **다르다**."""
    baseline = BASELINE_VERDICT.read_bytes()
    kept = canonical_without_version_and_anchors(
        baseline, anchor_keys=PRIOR_ANCHOR_KEYS
    )
    changed = canonical_without_version_and_anchors(
        _mutated_baseline(), anchor_keys=PRIOR_ANCHOR_KEYS
    )
    assert changed != kept


def test_the_format_version_was_raised_and_is_declared_in_one_place() -> None:
    """D-7 — 닻이 목록이 되는 것은 형식 변경이므로 version 을 올려 공시한다.

    문서 안의 version 문자열 **넷**(뿌리 하나 + 판 셋)이 전부 한 상수에서 온다."""
    prior: Any = json.loads(BASELINE_VERDICT.read_bytes())
    current: Any = json.loads(_current_verdict_bytes())
    assert prior["schema_version"] != VERDICT_SCHEMA_VERSION
    declared = [current["schema_version"]] + [
        variant["schema_version"] for variant in current["variants"]
    ]
    assert declared == [VERDICT_SCHEMA_VERSION] * (len(SampleVariant) + 1)
