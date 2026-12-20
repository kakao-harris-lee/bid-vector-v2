"""RED — M16/16F-1 D-1 · D-2 · D-4 · D-6 · D-7 · D-9. **채점이 스냅숏 여럿을 받는다.**

job 과 CLI 자리에서 재는 것:

1. 스냅숏 둘이 **한 표본으로** 채점되고, 어느 쪽도 혼자서는 채점되지 않는다(합치는
   자리가 실제로 일을 한다 — 운영의 주 캠페인이 이 모양이다).
2. 판정 JSON 의 닻이 **스냅숏마다 한 항목인 목록**이고, 항목의 해시 둘과 행 수가 각
   manifest 와 같다. **멈춘 판에서도** 같은 목록이 실린다.
3. 받은 차례가 판정 바이트에 닿지 않는다(job 하나 · CLI 하나).
4. 표본이 겹치면 **판정을 내지 않고** 거절한다 — job 의 새 실패 사유 하나다.
5. 하나라도 읽지 못하면 실패하고, 설명이 **어느 스냅숏인지**를 말한다(경로가 아니라
   인자 차례 — 실패 문면은 호스트의 디렉터리 구조를 나르지 않는다).
6. 출력 디렉터리가 **어느 스냅숏 안이라도** 거부된다(지금은 하나만 봤다).
7. 합친 뒤의 표본 결정식 — 예산 초과와 최소 미달 둘 다 **판정 대신 멈춤**이다(D-9:
   값은 그대로 두고, 합친 입력이 그 식을 넘는지만 본다).

비싼 판(판정까지 가는 채점)은 **하나**다. 나머지는 표본 결정식이나 거절에서 서는 작은
판이라 전략을 돌지 않는다 — 판 하나가 약 10초라 그 구분이 스위트 시간을 정한다.
"""

from __future__ import annotations

import json
import subprocess
import sys
from collections.abc import Sequence
from pathlib import Path
from typing import Any

import pytest

from ml_engine.app.backtest_job import (
    JobCompleted,
    JobFailed,
    JobFailureReason,
    run_backtest_job,
)
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
)
from ml_engine.evaluation.backtest.records import SampleVariant
from tests.app.test_backtest_job import _INFERENCE_POLICY, _derived_policy
from tests.evaluation._backtest_fixture import build_rows
from tests.evaluation._backtest_support import (
    manifest_bytes,
    row_payload,
    rows_bytes,
    sample_list_bytes,
)

_MODULE = "ml_engine.app.backtest_cli"


def _write_snapshot(
    directory: Path,
    payloads: Sequence[dict[str, Any]],
    *,
    snapshot_id: str,
    division: str = "SERVICE",
) -> str:
    directory.mkdir(parents=True, exist_ok=True)
    rows = rows_bytes(list(payloads))
    listing = sample_list_bytes(rows, division=division)
    (directory / "rows.jsonl").write_bytes(rows)
    (directory / "sample-list.tsv").write_bytes(listing)
    (directory / "manifest.json").write_bytes(
        manifest_bytes(rows, snapshot_id=snapshot_id, sample_list=listing)
    )
    return directory.as_uri()


def _small_snapshot(
    directory: Path,
    *,
    snapshot_id: str,
    prefix: str,
    category: str = "SERVICE",
    division: str = "SERVICE",
    count: int = 20,
) -> str:
    """표본 결정식에서 서는 작은 판 — 전략을 돌지 않으므로 싸다."""
    payloads = [
        row_payload(f"{prefix}-{index}", notice_category=category)
        for index in range(count)
    ]
    return _write_snapshot(
        directory, payloads, snapshot_id=snapshot_id, division=division
    )


def _fixture_halves(tmp_path: Path) -> tuple[str, str]:
    """고정 fixture 의 네 블록을 둘로 가른 **두 스냅숏**.

    어느 쪽도 혼자서는 창 최소 수를 채우지 못하고, 합치면 채운다 — 운영의 주 캠페인이
    주마다 한 디렉터리를 쓰는 모양 그대로다."""
    rows = build_rows()
    half = len(rows) // 2
    first = _write_snapshot(
        tmp_path / "part-a", rows[:half], snapshot_id="m6-6g-part-a"
    )
    second = _write_snapshot(
        tmp_path / "part-b", rows[half:], snapshot_id="m6-6g-part-b"
    )
    return first, second


def _loaded_policy(policy_path: Path) -> StrategyBacktestPolicy:
    """창 규칙의 값은 **그 판이 쓰는 정책에서** 읽는다 — 다른 모듈의 override 를 상수로
    베껴 오면 그 사본이 조용히 낡는다(cr r1 L-5)."""
    policy = load_strategy_backtest_policy(policy_path)
    assert isinstance(policy, StrategyBacktestPolicy), policy
    return policy


def _run(
    uris: Sequence[str], policy_path: Path, *, inference: Path = _INFERENCE_POLICY
) -> JobCompleted:
    outcome = run_backtest_job(
        snapshot_uris=tuple(uris),
        backtest_policy_path=policy_path,
        inference_policy_path=inference,
    )
    assert isinstance(outcome, JobCompleted), outcome
    return outcome


def _variants(payload_bytes: bytes) -> list[dict[str, Any]]:
    variants: list[dict[str, Any]] = json.loads(payload_bytes)["variants"]
    assert len(variants) == len(SampleVariant), variants
    return variants


def _manifest_anchor(uri: str) -> dict[str, Any]:
    directory = Path(uri.removeprefix("file://"))
    manifest = json.loads((directory / "manifest.json").read_text(encoding="utf-8"))
    return {
        "snapshot_id": manifest["snapshot_id"],
        "row_count": manifest["row_count"],
        "rows_sha256": manifest["rows_sha256"],
        "sample_list_sha256": manifest["sample_list_sha256"],
    }


def _anchors(variant: dict[str, Any]) -> list[dict[str, Any]]:
    anchors: list[dict[str, Any]] = variant["snapshot"]["snapshots"]
    return anchors


def _cli(*args: str, cwd: Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, "-m", _MODULE, *args],
        capture_output=True,
        text=True,
        cwd=cwd,
        check=False,
    )


def _argv(
    *, snapshots: Sequence[str], backtest_policy: Path, output_dir: Path
) -> list[str]:
    argv: list[str] = []
    for uri in snapshots:
        argv += ["--snapshot-uri", uri]
    return [
        *argv,
        "--backtest-policy",
        str(backtest_policy),
        "--inference-policy",
        str(_INFERENCE_POLICY),
        "--output-dir",
        str(output_dir),
    ]


def test_two_snapshots_score_as_one_sample_that_neither_reaches_alone(
    tmp_path: Path,
) -> None:
    """D-3 · D-7 — 합친 표본이 판정까지 가고 닻이 **둘**이다. 어느 쪽도 혼자서는 못 간다.

    「혼자서는 못 간다」가 이 slice 의 존재 이유다 — 합치기가 거동을 실제로 바꾼다는
    것을 수가 아니라 결과로 보인다."""
    policy_path = _derived_policy(tmp_path / "policy")
    policy = _loaded_policy(policy_path)
    first, second = _fixture_halves(tmp_path)

    for alone in (first, second):
        lone = _variants(_run([alone], policy_path).verdict_bytes)[0]
        assert lone["stopped"] == "INSUFFICIENT_WINDOWS", lone.get("stopped")
        assert len(_anchors(lone)) == 1

    variants = _variants(_run([first, second], policy_path).verdict_bytes)
    main = variants[0]
    assert "stopped" not in main, main.get("stopped")
    assert main["distribution_fit"]["accepted"] is True
    assert len(main["selected_windows"]) >= policy.verdict.min_window_count

    expected = sorted(
        (_manifest_anchor(first), _manifest_anchor(second)),
        key=lambda anchor: str(anchor["snapshot_id"]),
    )
    for variant in variants:
        assert _anchors(variant) == expected
    assert main["sampling"]["row_count"] == sum(
        int(anchor["row_count"]) for anchor in expected
    )
    assert main["snapshot"]["sample_size"] == main["sampling"]["row_count"]


def test_the_given_order_does_not_reach_the_verdict_bytes(tmp_path: Path) -> None:
    """D-6(job 자리) — 같은 스냅숏들을 다른 차례로 주면 판정 바이트가 같다."""
    policy_path = _derived_policy(tmp_path / "policy")
    first, second = _fixture_halves(tmp_path)
    forward = _run([first, second], policy_path)
    backward = _run([second, first], policy_path)
    assert forward.verdict_bytes == backward.verdict_bytes
    assert forward.checksum == backward.checksum


def test_overlapping_sample_lists_are_refused_without_a_verdict(
    tmp_path: Path,
) -> None:
    """D-4 — 같은 디렉터리를 두 번 주면 **판정을 내지 않는다**. 사유는 job 의 새 하나다."""
    uri = _small_snapshot(tmp_path / "s", snapshot_id="twice", prefix="t")
    outcome = run_backtest_job(
        snapshot_uris=(uri, uri),
        backtest_policy_path=_derived_policy(tmp_path / "policy"),
        inference_policy_path=_INFERENCE_POLICY,
    )
    assert isinstance(outcome, JobFailed), outcome
    assert outcome.reason is JobFailureReason.SNAPSHOT_SAMPLE_OVERLAP
    assert "twice" in outcome.detail
    assert "20" in outcome.detail, outcome.detail


def test_the_same_snapshot_id_on_disjoint_samples_is_refused_without_a_verdict(
    tmp_path: Path,
) -> None:
    """vr r1 F-4 — 표본이 서로소여도 **스냅숏 id 가 같으면** 거절한다.

    닻 목록에 같은 id 가 둘 실리면 판정 보고가 추출 래퍼의 목록과 id 로 견줄 때 모호해진다
    — 그래서 받지 않는다."""
    first = _small_snapshot(tmp_path / "a", snapshot_id="same-id", prefix="ia")
    second = _small_snapshot(tmp_path / "b", snapshot_id="same-id", prefix="ib")
    outcome = run_backtest_job(
        snapshot_uris=(first, second),
        backtest_policy_path=_derived_policy(tmp_path / "policy"),
        inference_policy_path=_INFERENCE_POLICY,
    )
    assert isinstance(outcome, JobFailed), outcome
    assert outcome.reason is JobFailureReason.SNAPSHOT_ID_DUPLICATE
    assert "same-id" in outcome.detail, outcome.detail


def test_a_snapshot_that_cannot_be_read_names_its_place_among_the_arguments(
    tmp_path: Path,
) -> None:
    """D-2 — 하나라도 거절되면 job 이 실패하고, 설명이 **어느 스냅숏인지**를 말한다.

    경로를 싣지 않는다(실패 문면이 호스트의 디렉터리 구조를 나르지 않는다) — 자리는
    `--snapshot-uri` 인자의 차례로 말한다."""
    good = _small_snapshot(tmp_path / "good", snapshot_id="good", prefix="g")
    broken = _small_snapshot(tmp_path / "broken", snapshot_id="broken", prefix="b")
    rows = Path(broken.removeprefix("file://")) / "rows.jsonl"
    rows.write_bytes(rows.read_bytes() + b"\n")

    outcome = run_backtest_job(
        snapshot_uris=(good, broken),
        backtest_policy_path=_derived_policy(tmp_path / "policy"),
        inference_policy_path=_INFERENCE_POLICY,
    )
    assert isinstance(outcome, JobFailed), outcome
    assert outcome.reason is JobFailureReason.SNAPSHOT_REJECTED
    assert "snapshot[1]" in outcome.detail, outcome.detail
    assert str(tmp_path) not in outcome.detail, outcome.detail


def test_the_combined_call_count_stops_on_the_sampling_budget(tmp_path: Path) -> None:
    """우회 ⑧ 예산 축 — 혼자서는 예산 안인 둘이 합치면 넘는다. **판정 대신 멈춤**이고
    멈춘 판도 닻 목록을 싣는다(D-9: 식과 값을 고치지 않는다)."""
    policy_path = _derived_policy(
        tmp_path / "policy", {"sampling.max_total_calls": "700"}
    )
    first = _small_snapshot(tmp_path / "a", snapshot_id="budget-a", prefix="ba")
    second = _small_snapshot(tmp_path / "b", snapshot_id="budget-b", prefix="bb")

    lone = _variants(_run([first], policy_path).verdict_bytes)[0]
    assert lone["sampling"]["within_budget"] is True

    variants = _variants(_run([first, second], policy_path).verdict_bytes)
    for variant in variants:
        assert variant["stopped"] == "SAMPLING_BUDGET_EXCEEDED", variant["stopped"]
        assert variant["sampling"]["within_budget"] is False
        assert len(_anchors(variant)) == 2
    assert variants[0]["sampling"]["total_calls"] > lone["sampling"]["total_calls"]


def test_a_wider_business_scope_raises_the_minimum_sample_threshold(
    tmp_path: Path,
) -> None:
    """우회 ⑧ 최소 미달 축 — 업무 범위가 다른 둘을 합치면 문턱이 **합집합의 업무 수**로
    선다(알려진 제한). 한쪽 범위에서 세면 통과할 행 수에서 멈춘다."""
    policy_path = _derived_policy(tmp_path / "policy")
    policy = _loaded_policy(policy_path)
    first = _small_snapshot(tmp_path / "a", snapshot_id="scope-a", prefix="sa")
    second = _small_snapshot(
        tmp_path / "b",
        snapshot_id="scope-b",
        prefix="sb",
        category="GOODS",
        division="GOODS",
    )

    def _minimum(category_count: int) -> int:
        return policy.sampling.minimum_required_sample(
            rows_per_window=policy.verdict.min_window_rows,
            window_count=policy.verdict.min_window_count,
            category_count=category_count,
        )

    variant = _variants(_run([first, second], policy_path).verdict_bytes)[0]
    sampling = variant["sampling"]
    assert variant["snapshot"]["sample_scope_divisions"] == ["GOODS", "SERVICE"]
    assert sampling["minimum_required_sample"] == _minimum(2)
    # 한쪽 범위(업무 하나)에서 셌다면 이 행 수는 문턱을 **넘는다** — 그래서 이 멈춤이
    # 합집합에서 왔다는 것이 보인다.
    assert _minimum(1) <= sampling["row_count"] < _minimum(2)
    assert sampling["meets_minimum"] is False
    assert variant["stopped"] == "SAMPLE_SIZE_BELOW_MINIMUM"


def test_the_cli_refuses_to_run_without_a_snapshot(tmp_path: Path) -> None:
    """D-1 — **하나 이상이 필수**다. 합치는 자리의 서명이 빈 입력을 받지 않으므로, 그
    전제를 세우는 자리가 여기다(argparse 가 먼저 선다, 종료 코드 2)."""
    result = _cli(
        "--backtest-policy",
        str(_derived_policy(tmp_path / "policy")),
        "--inference-policy",
        str(_INFERENCE_POLICY),
        "--output-dir",
        str(tmp_path / "out"),
        cwd=tmp_path,
    )
    assert result.returncode == 2, (result.stdout, result.stderr)
    assert "--snapshot-uri" in result.stderr, result.stderr
    assert not (tmp_path / "out").exists()


def test_the_cli_takes_the_flag_more_than_once_and_the_order_does_not_reach_the_file(
    tmp_path: Path,
) -> None:
    """D-1 · D-6(CLI 자리) — `--snapshot-uri` 를 여러 번 받고, 차례를 바꿔도 쓰인
    바이트가 같다."""
    policy_path = _derived_policy(tmp_path / "policy")
    first = _small_snapshot(tmp_path / "a", snapshot_id="cli-a", prefix="ca")
    second = _small_snapshot(tmp_path / "b", snapshot_id="cli-b", prefix="cb")

    written: list[bytes] = []
    for name, order in (("forward", (first, second)), ("backward", (second, first))):
        output_dir = tmp_path / "out" / name
        result = _cli(
            *_argv(
                snapshots=order,
                backtest_policy=policy_path,
                output_dir=output_dir,
            ),
            cwd=tmp_path,
        )
        assert result.returncode == 0, (result.stdout, result.stderr)
        written.append((output_dir / "verdict.json").read_bytes())
    assert written[0] == written[1]
    assert len(_anchors(_variants(written[0])[0])) == 2


@pytest.mark.parametrize("position", [0, 1, 2])
def test_an_output_dir_inside_any_snapshot_is_refused(
    tmp_path: Path, position: int
) -> None:
    """우회 ⑦ — 포함 검사가 **모든** 스냅숏 디렉터리를 본다(앞 판은 하나만 봤다)."""
    uris = [
        _small_snapshot(
            tmp_path / f"s{index}",
            snapshot_id=f"s{index}",
            prefix=f"p{index}",
            count=2,
        )
        for index in range(3)
    ]
    inside = Path(uris[position].removeprefix("file://")) / "verdicts"
    result = _cli(
        *_argv(
            snapshots=uris,
            backtest_policy=_derived_policy(tmp_path / "policy"),
            output_dir=inside,
        ),
        cwd=tmp_path,
    )
    assert result.returncode == 1, (result.stdout, result.stderr)
    assert "REFUSED OUTPUT_INSIDE_SNAPSHOT" in result.stdout + result.stderr
    assert not inside.exists(), "거부된 실행이 출력 자리를 만들었다"
