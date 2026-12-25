"""M16/16H — 배치 측정 CLI 와 **Q-1 관문**.

관문의 양쪽을 잰다: 같은 스냅숏 · 같은 정책으로 낸 16G 산출물과는 값이 같아 측정이 돌고(통과),
그 산출물의 값 하나를 바꾸면 비교 결과만 내고 0 이 아닌 코드로 멈추며 **산출물을 쓰지
않는다**(차단). 스냅숏은 합성 fixture 뿐이고 운영 자리를 읽지 않는다.

「정책을 읽는 자리는 CLI 하나」(L-4)도 여기서 잰다 — CLI 를 포함한 측정 표면 **전수**에
대한 등식이라 계산 모듈만으로는 말할 수 없다.
"""

from __future__ import annotations

import argparse
import dataclasses
import json
from dataclasses import fields
from pathlib import Path
from typing import Any, Final

import numpy as np
import pytest

import ml_engine.app.fit_diagnosis_placement_cli as cli_module
import ml_engine.evaluation.backtest.fit_diagnosis_placement_buckets as buckets_module
from ml_engine.app.fit_diagnosis_cli import main as diagnosis_main
from ml_engine.app.fit_diagnosis_placement_cli import main
from ml_engine.evaluation.backtest.exclusions import admit_rows
from ml_engine.evaluation.backtest.fit_diagnosis import DiagnosisConstants, GroupKind
from ml_engine.evaluation.backtest.fit_diagnosis_placement import (
    PLACEMENT_SCHEMA_VERSION,
    PlacementMeasurement,
    measure_placement,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_constants import (
    CandidateName,
)
from ml_engine.evaluation.backtest.fit_diagnosis_prices import diagnose_prices
from ml_engine.evaluation.backtest.observations import LoadedSnapshot
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
    strategy_backtest_policy_checksum,
)
from ml_engine.evaluation.backtest.snapshot import load_snapshot
from tests.app.test_fit_diagnosis_cli import (
    _TEST_OVERRIDES as _DIAGNOSIS_TEST_OVERRIDES,
)
from tests.app.test_fit_diagnosis_cli import (
    _arguments as _diagnosis_arguments,
)
from tests.app.test_fit_diagnosis_cli import (
    _snapshot as _board_snapshot,
)
from tests.app.test_fit_diagnosis_cli import (
    _verdict_bytes,
)
from tests.evaluation._backtest_support import (
    SHIPPED_BACKTEST_POLICY_PATH,
    manifest_bytes,
    policy_value,
    rows_bytes,
    sample_list_bytes,
    scan_source_for_uses,
    write_snapshot_dir,
)
from tests.evaluation.test_fit_diagnosis_placement import (
    _mixed_group_payloads,
    _request,
    contract_module_paths,
    document_mismatches,
    import_contract,
)

_MEASUREMENT_FILE_NAME: Final[str] = "placement-measurement.json"
_DIAGNOSIS_FILE_NAME: Final[str] = "fit-diagnosis-stand-in.json"
"""16G 산출물의 자리에 넣는 **합성 문서**의 이름. 실제 산출물을 읽지 않는다 — 이름을
출하 이름과 다르게 두어, 이 test 가 어쩌다 실제 파일을 집는 일이 없게 한다."""

_TEST_OVERRIDES: Final[dict[str, str]] = {"fit.min_sample_count": "8"}
"""표본 크기 축 하나만 낮춘다(16G CLI test 와 같은 허용 목록). 측정은 정책을 **읽기만**
하므로 이 완화가 측정의 산식을 바꾸지 않는다 — 바꾸는 것은 값 칸을 내는 하한뿐이다."""


@pytest.fixture(scope="module")
def shipped_policy() -> StrategyBacktestPolicy:
    loaded = load_strategy_backtest_policy(SHIPPED_BACKTEST_POLICY_PATH)
    assert isinstance(loaded, StrategyBacktestPolicy), loaded
    return loaded


def _policy_file(tmp_path: Path, overrides: dict[str, str] = _TEST_OVERRIDES) -> Path:
    lines = []
    for line in SHIPPED_BACKTEST_POLICY_PATH.read_text(encoding="utf-8").splitlines():
        key = line.split(":", 1)[0]
        lines.append(f"{key}: {overrides[key]}" if key in overrides else line)
    path = tmp_path / "strategy-backtest-test.yaml"
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return path


def _policy(tmp_path: Path) -> tuple[Path, StrategyBacktestPolicy]:
    path = _policy_file(tmp_path)
    loaded = load_strategy_backtest_policy(path)
    assert isinstance(loaded, StrategyBacktestPolicy), loaded
    return path, loaded


def _payloads() -> list[dict[str, Any]]:
    return _mixed_group_payloads("cli")


def _diagnosis_document(
    payloads: list[dict[str, Any]],
    policy: StrategyBacktestPolicy,
    *,
    snapshot_dir: Path,
    mutate: float | None = None,
    extra_kinds: bool = False,
) -> dict[str, Any]:
    """16G 산출물의 꼴을 **16G 의 레코드 정의에서** 따라 만든 합성 문서."""
    rows = rows_bytes(payloads)
    listing = sample_list_bytes(rows)
    manifest = manifest_bytes(rows, sample_list=listing)
    snapshot = load_snapshot(manifest, rows, listing)
    assert isinstance(snapshot, LoadedSnapshot), snapshot
    admission = admit_rows(snapshot.rows, policy)
    limit = policy.sensitivity.wide_reserve_half_width
    narrow = tuple(
        item
        for item in admission.admitted
        if (item.reserve_range_end_rate - item.reserve_range_begin_rate) / 2.0 <= limit
    )
    wide = tuple(item for item in admission.admitted if item not in narrow)
    groups = []
    for kind, notices in ((GroupKind.NARROW, narrow), (GroupKind.WIDE, wide)):
        placement = diagnose_prices(
            notices,
            reserve_price_count=policy.institution.reserve_price_count,
            draw_count=policy.institution.draw_count,
            min_sample_count=policy.fit.min_sample_count,
        ).placement
        rate = placement.one_per_bin_rate
        if mutate is not None and kind is GroupKind.WIDE:
            rate = mutate
        groups.append(
            {
                "kind": str(kind),
                "notice_count": len(notices),
                "placement": {
                    "one_per_bin_rate": rate,
                    "edge_touching_count": placement.edge_touching_count,
                },
            }
        )
    if extra_kinds:
        groups.extend(_other_kind_entries())
    del snapshot_dir
    return {
        "policy_version": policy.version,
        "policy_checksum": strategy_backtest_policy_checksum(policy),
        "snapshots": [
            {
                "snapshot_id": json.loads(manifest)["snapshot_id"],
                "row_count": json.loads(manifest)["row_count"],
                "rows_sha256": json.loads(manifest)["rows_sha256"],
                "sample_list_sha256": json.loads(manifest)["sample_list_sha256"],
            }
        ],
        "groups": groups,
    }


def _other_kind_entries() -> list[dict[str, Any]]:
    """16G 산출물이 실제로 싣는 **다른 갈래** 군들(cr L-8).

    관문이 읽는 것은 `NARROW` · `WIDE` 둘뿐이므로, 이름으로 집지 않고 차례로 집는 구현은 이
    판에서 다른 군의 수를 비교하게 된다. 값은 관문이 통과하는 판의 값과 **어긋나게** 둔다 —
    집는 자리가 틀리면 비교가 어긋나야 한다."""
    return [
        {
            "kind": str(kind),
            "notice_count": 1,
            "placement": {"one_per_bin_rate": 0.125, "edge_touching_count": 7},
        }
        for kind in (
            GroupKind.ALL,
            GroupKind.RANGE_PAIR,
            GroupKind.RANGE_PAIR,
            GroupKind.OTHER_RANGE_PAIRS,
        )
    ]


def _laid_out(
    tmp_path: Path, *, mutate: float | None = None, extra_kinds: bool = False
) -> tuple[list[str], Path, StrategyBacktestPolicy]:
    policy_path, policy = _policy(tmp_path)
    payloads = _payloads()
    snapshot_dir = write_snapshot_dir(tmp_path / "snapshot", payloads)
    diagnosis = tmp_path / _DIAGNOSIS_FILE_NAME
    diagnosis.write_text(
        json.dumps(
            _diagnosis_document(
                payloads,
                policy,
                snapshot_dir=snapshot_dir,
                mutate=mutate,
                extra_kinds=extra_kinds,
            )
        ),
        encoding="utf-8",
    )
    output = tmp_path / "out"
    output.mkdir()
    argv = [
        "--snapshot-dir",
        str(snapshot_dir),
        "--backtest-policy",
        str(policy_path),
        "--diagnosis",
        str(diagnosis),
        "--output-dir",
        str(output),
    ]
    return argv, output, policy


def _refusal(excinfo: pytest.ExceptionInfo[SystemExit]) -> str:
    message = str(excinfo.value)
    assert message.startswith("REFUSED "), message
    return message


# ── 관문의 두 쪽 ──────────────────────────────────────────────────────────


def test_the_cli_writes_the_measurement_when_the_recorded_values_match(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    argv, output, _ = _laid_out(tmp_path)
    main(argv)
    target = output / _MEASUREMENT_FILE_NAME
    document = json.loads(target.read_bytes())
    assert document["schema_version"] == PLACEMENT_SCHEMA_VERSION
    assert document["comparison"]["matches"] is True
    assert [group["kind"] for group in document["groups"]] == [
        str(GroupKind.NARROW),
        str(GroupKind.WIDE),
    ]
    assert _MEASUREMENT_FILE_NAME in capsys.readouterr().out


def test_the_written_bytes_carry_exactly_the_record_fields(tmp_path: Path) -> None:
    """L-26 — **CLI 가 쓴 파일**을 레코드의 타입 트리와 나란히 걸어 어긋남 0.

    칸 전수 등식(L-21)은 타입을 재고 바이트를 재지 않는다 — 직렬화가 더한 키와 CLI 가 바이트에
    덧붙인 키는 그 등식을 지나고 이 판에서만 선다. 그래서 측정 객체가 아니라 **쓰인 파일**을
    읽는다."""
    argv, output, _ = _laid_out(tmp_path)
    main(argv)
    document = json.loads((output / _MEASUREMENT_FILE_NAME).read_bytes())
    result = document_mismatches(document, PlacementMeasurement)
    assert result.mismatches == []
    assert result.records["GroupPlacement"] == 2, (
        "군을 들르지 않았으면 이 걸음은 트리를 걸은 것이 아니다"
    )

    top_added = dict(document) | {"planned_price": 1.0}
    assert document_mismatches(top_added, PlacementMeasurement).mismatches, (
        "양성 대조 — 직렬화가 최상위에 키를 더한 꼴"
    )

    group_added = json.loads(json.dumps(document))
    group_added["groups"][0]["member_rows"] = [3, 7]
    assert document_mismatches(group_added, PlacementMeasurement).mismatches, (
        "양성 대조 — 군마다 키가 더해진 꼴(CLI 가 바이트에 덧붙인 꼴도 같다)"
    )


def test_a_recorded_value_mismatch_exits_non_zero_and_writes_nothing(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    """Q-1 · L-5 — 비교 결과만 내고 측정 산출물을 쓰지 않는다."""
    argv, output, _ = _laid_out(tmp_path, mutate=0.5)
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "COMPARISON_MISMATCH" in _refusal(excinfo)
    assert not (output / _MEASUREMENT_FILE_NAME).exists()
    printed = json.loads(capsys.readouterr().out.strip())
    assert printed["matches"] is False
    assert "groups" in printed


def test_the_comparison_printed_on_refusal_carries_no_notice_identifier(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    """멈출 때 내는 비교 결과도 산출물과 같은 규칙을 지킨다 — 건별 값이 없다."""
    argv, _, _ = _laid_out(tmp_path, mutate=0.5)
    with pytest.raises(SystemExit):
        main(argv)
    printed = capsys.readouterr().out
    for payload in _payloads():
        assert payload["notice"]["notice_key_hash"] not in printed
    assert "A0001" not in printed


def test_the_gate_reads_its_two_groups_among_the_other_kinds(
    tmp_path: Path,
) -> None:
    """cr L-8 — 16G 산출물은 군 갈래 다섯을 싣는다. 관문이 읽는 둘을 **이름으로** 집는다.

    차례로 집는 구현은 이 판에서 다른 갈래의 수를 비교해 어긋난다(다른 갈래의 값을 통과하는
    판과 다르게 두었다)."""
    argv, output, _ = _laid_out(tmp_path, extra_kinds=True)
    main(argv)
    document = json.loads((output / _MEASUREMENT_FILE_NAME).read_bytes())
    assert document["comparison"]["matches"] is True
    assert [group["kind"] for group in document["groups"]] == [
        str(GroupKind.NARROW),
        str(GroupKind.WIDE),
    ]


# ── 왕복: 16G 가 **실제로 낸** 문서를 읽는다 ──────────────────────────────


_ROUND_TRIP_OVERRIDES: Final[dict[str, str]] = {
    **_DIAGNOSIS_TEST_OVERRIDES,
    "fit.min_sample_count": "8",
}
"""왕복 판의 정책 — 16G CLI test 의 허용 목록에 이 test 의 표본 하한을 얹는다.

창 축(`verdict.min_window_*`)을 그 목록대로 낮춰야 채점이 **판정에 이르고** 판정 JSON 에
적합도가 실린다(출하값으로는 적합도 칸이 비어 16G 의 G-1 관문이 먼저 멈춘다). 하한 8 은 두
군이 값 칸을 내게 한다 — 50 이면 양쪽 비율이 `None` 이라 관문이 `None == None` 만 보고
지난다."""


@dataclasses.dataclass(frozen=True)
class _RoundTrip:
    """16G CLI 가 같은 스냅숏·같은 정책으로 낸 산출물 한 벌 — **module 단위로 한 번**
    돈다(채점 한 번이 붙는다)."""

    snapshot: Path
    policy: Path
    diagnosis: Path


@pytest.fixture(scope="module")
def round_trip(tmp_path_factory: pytest.TempPathFactory) -> _RoundTrip:
    """L-16 · cr L-8 — 16G CLI 를 실제로 돌려 `fit-diagnosis.json` 을 만든다.

    손으로 지은 대역 문서는 「내가 생각한 꼴」만 재므로, 한 판은 **16G 의 직렬화를 지난
    문서**로 잰다(16G CLI test 가 멈춤 꼴에 같은 사유로 세운 판과 같은 규율이다)."""
    root = tmp_path_factory.mktemp("round-trip")
    policy_path = _policy_file(root, _ROUND_TRIP_OVERRIDES)
    snapshot_dir = _board_snapshot(root)
    verdict = root / "verdict.json"
    verdict.write_bytes(_verdict_bytes(snapshot_dir, policy_path))
    diagnosis_out = root / "diagnosis-out"
    diagnosis_out.mkdir()
    diagnosis_main(
        _diagnosis_arguments(snapshot_dir, policy_path, verdict, diagnosis_out)
    )
    return _RoundTrip(snapshot_dir, policy_path, diagnosis_out / "fit-diagnosis.json")


def test_the_measurement_reads_the_document_the_16g_cli_wrote(
    round_trip: _RoundTrip, tmp_path: Path
) -> None:
    """L-16 — 왕복: 16G 산출물 → 관문 통과 → 측정 산출물.

    대역 문서가 아닌 실제 산출물이라 군 갈래가 다섯(`ALL` · `NARROW` · `WIDE` ·
    `RANGE_PAIR` 들 · `OTHER_RANGE_PAIRS`)이고, 관문이 읽는 둘을 그 가운데서 집어야 한다."""
    output = tmp_path / "out"
    output.mkdir()
    main(
        [
            "--snapshot-dir",
            str(round_trip.snapshot),
            "--backtest-policy",
            str(round_trip.policy),
            "--diagnosis",
            str(round_trip.diagnosis),
            "--output-dir",
            str(output),
        ]
    )
    recorded = json.loads(round_trip.diagnosis.read_bytes())
    assert {str(GroupKind.ALL), str(GroupKind.RANGE_PAIR)} <= {
        group["kind"] for group in recorded["groups"]
    }, "16G 산출물의 군 갈래가 둘뿐이면 이 판은 대역 문서와 다르지 않다"
    compared = {
        group["kind"]: group["placement"]["one_per_bin_rate"]
        for group in recorded["groups"]
        if group["kind"] in {str(GroupKind.NARROW), str(GroupKind.WIDE)}
    }
    assert all(rate is not None for rate in compared.values()), (
        f"관문이 `None == None` 만 보고 지났다 — 표본 하한을 낮춰야 한다: {compared}"
    )
    document = json.loads((output / _MEASUREMENT_FILE_NAME).read_bytes())
    assert document["comparison"]["matches"] is True
    assert [group["kind"] for group in document["groups"]] == [
        str(GroupKind.NARROW),
        str(GroupKind.WIDE),
    ]
    assert all(group["rank_positions"] is not None for group in document["groups"]), (
        "측정이 값 칸을 내지 못했다 — 왕복이 빈 산출물로 지난다"
    )


# ── 산출 자리 ─────────────────────────────────────────────────────────────


def test_an_existing_measurement_is_not_overwritten(tmp_path: Path) -> None:
    """배타 생성 — 한 번 낸 산출물을 덮지 않는다(J-5 의 「한 번」을 파일 수준에서 받친다)."""
    argv, output, _ = _laid_out(tmp_path)
    (output / _MEASUREMENT_FILE_NAME).write_bytes(b"{}")
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "MEASUREMENT_EXISTS" in _refusal(excinfo)
    assert (output / _MEASUREMENT_FILE_NAME).read_bytes() == b"{}"


def test_the_write_itself_does_not_overwrite_an_existing_measurement(
    tmp_path: Path,
) -> None:
    """L-14 — 「덮지 않는다」를 지는 것은 **마지막 쓰기**의 배타 생성이다.

    위의 `main` 경로는 앞선 존재 확인에서 먼저 막히므로, 배타 생성을 덮어쓰기로 바꿔도 그
    test 는 초록이다 — 쓰기 함수를 바로 불러 그 자리를 잰다."""
    target = tmp_path / _MEASUREMENT_FILE_NAME
    target.write_bytes(b"{}")
    sibling = target.with_name(target.name + cli_module._PARTIAL_SUFFIX)
    sibling.write_bytes(b"not mine")
    with pytest.raises(SystemExit) as excinfo:
        cli_module._write(target, b'{"a":1}')
    assert "MEASUREMENT_EXISTS" in _refusal(excinfo)
    assert target.read_bytes() == b"{}"
    assert sibling.read_bytes() == b"not mine", (
        "L-27 — 이 가지는 자리를 잡지 못했으므로 거둘 제 것이 없다"
        " · 형제 이름은 남의 것이다"
    )


def test_the_write_leaves_no_sibling_behind(tmp_path: Path) -> None:
    """L-14 — 산출 자리에 파일은 하나다(형제 임시 이름이 남지 않는다)."""
    target = tmp_path / _MEASUREMENT_FILE_NAME
    cli_module._write(target, b'{"a":1}')
    assert target.read_bytes() == b'{"a":1}'
    assert [item.name for item in tmp_path.iterdir()] == [_MEASUREMENT_FILE_NAME]


def test_a_failed_move_refuses_and_leaves_nothing_behind(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """L-14 · L-23 — 옮기기가 실패하면 닫힌 어휘로 멈추고 **제 것을 거둔다**.

    실패를 이 자리로 한정한다(cr L-3'): 진짜 `os.replace` 를 감싸 이 판의 산출 자리로 가는
    호출만 실패시킨다. 전역을 통째로 바꾸면 그 동안 같은 프로세스의 모든 옮기기가 실패한다."""
    real = cli_module.os.replace

    def _fail(source: Any, destination: Any) -> None:
        if Path(destination).parent == tmp_path:
            raise OSError("disk")
        real(source, destination)

    monkeypatch.setattr(cli_module.os, "replace", _fail)
    with pytest.raises(SystemExit) as excinfo:
        cli_module._write(tmp_path / _MEASUREMENT_FILE_NAME, b'{"a":1}')
    assert "MEASUREMENT_WRITE_FAILED" in _refusal(excinfo)
    assert list(tmp_path.iterdir()) == [], "실패한 실행이 제가 만든 것을 남겼다"


def test_a_failed_write_refuses_and_leaves_nothing_behind(tmp_path: Path) -> None:
    """L-23 — 쓰다 실패한 판도 같다. monkeypatch 없이 형제 이름을 **디렉터리로** 만들어
    `write_bytes` 가 실패하게 한다 — 그러면 그 이름은 거둘 수 없고 자리만 거둔다.

    남는 것(형제 이름의 디렉터리)은 제가 만든 것이 아니다. 산출 자리에 빈 파일이 남지 않는
    것이 이 판의 단언이다."""
    target = tmp_path / _MEASUREMENT_FILE_NAME
    blocker = target.with_name(target.name + cli_module._PARTIAL_SUFFIX)
    blocker.mkdir()
    with pytest.raises(SystemExit) as excinfo:
        cli_module._write(target, b'{"a":1}')
    assert "MEASUREMENT_WRITE_FAILED" in _refusal(excinfo)
    assert [item.name for item in tmp_path.iterdir()] == [blocker.name]
    assert blocker.is_dir()


def test_a_claim_that_cannot_be_made_refuses(tmp_path: Path) -> None:
    """L-23 — 산출 자리를 **잡지 못하는** 판도 닫힌 어휘로 멈춘다(검증 레인의 초록).

    「이미 있다」와 **다른 가지**다. `main` 은 출력 디렉터리를 먼저 확인하므로 이 가지는 그
    확인과 쓰기 사이에 자리가 사라진 판을 받는다 — 여기서는 없는 디렉터리 아래를 가리켜
    배타 생성이 `FileExistsError` 가 아닌 `OSError` 로 서게 한다."""
    target = tmp_path / "gone" / _MEASUREMENT_FILE_NAME
    with pytest.raises(SystemExit) as excinfo:
        cli_module._write(target, b'{"a":1}')
    assert "MEASUREMENT_WRITE_FAILED" in _refusal(excinfo)
    assert not target.parent.exists()


def test_a_non_finite_value_refuses_instead_of_raising(
    shipped_policy: StrategyBacktestPolicy,
) -> None:
    """L-14 · cr L-1 — 비유한 값은 직렬화의 `ValueError` 가 아니라 닫힌 사유로 나온다.

    리뷰가 든 「범위 폭 0 인 행이 승인을 지나면 이 값이 생긴다」는 전제가 틀렸다 — 승인이 그
    행을 먼저 제외한다(`RESERVE_PRICE_RANGE_ABSENT`). 그래서 값을 **직접 심어** 직렬화의
    거부가 사유로 바뀌는지만 잰다."""
    measurement = measure_placement(
        _request(_mixed_group_payloads("not-finite"), shipped_policy)
    )
    with pytest.raises(SystemExit) as excinfo:
        cli_module._payload(
            dataclasses.replace(measurement, match_tolerance_won=float("nan"))
        )
    assert "MEASUREMENT_NOT_FINITE" in _refusal(excinfo)


def test_the_measurement_stops_when_the_bucket_pairs_cannot_all_be_counted(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """L-9 — 두 축의 부분집합 짝을 전부 세지 못하면 **산출물을 내지 않는다**.

    ③ 이 걸려 축을 걷는 것은 계약이 정한 출력 규칙이지만, 짝을 세지 못한 것은 규칙을 적용하지
    못한 것이다. 상한은 묶음 수에 따라 터지므로 이 판에서는 상한을 낮춰 그 자리를 만든다."""
    monkeypatch.setattr(buckets_module, "SUBSET_PAIR_LIMIT", 1)
    argv, output, _ = _laid_out(tmp_path)
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "SUBSET_PAIR_LIMIT_EXCEEDED" in _refusal(excinfo)
    assert not (output / _MEASUREMENT_FILE_NAME).exists()


def test_the_output_directory_may_not_be_inside_a_snapshot(tmp_path: Path) -> None:
    """스냅숏 안에 쓰면 다음 판독이 자기 산출물을 입력으로 본다."""
    argv, _, _ = _laid_out(tmp_path)
    inside = tmp_path / "snapshot" / "out"
    inside.mkdir()
    argv[-1] = str(inside)
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "OUTPUT_INSIDE_SNAPSHOT" in _refusal(excinfo)
    assert not (inside / _MEASUREMENT_FILE_NAME).exists()


def test_a_missing_output_directory_is_refused(tmp_path: Path) -> None:
    argv, _, _ = _laid_out(tmp_path)
    argv[-1] = str(tmp_path / "absent")
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "OUTPUT_NOT_A_DIRECTORY" in _refusal(excinfo)


# ── 입력의 거절 ───────────────────────────────────────────────────────────


def test_a_missing_snapshot_directory_is_refused(tmp_path: Path) -> None:
    argv, _, _ = _laid_out(tmp_path)
    argv[1] = str(tmp_path / "absent")
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "SNAPSHOT_NOT_A_DIRECTORY" in _refusal(excinfo)


def test_a_malformed_diagnosis_document_is_refused(tmp_path: Path) -> None:
    argv, output, _ = _laid_out(tmp_path)
    Path(argv[5]).write_text("not json", encoding="utf-8")
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "DIAGNOSIS_MALFORMED" in _refusal(excinfo)
    assert not (output / _MEASUREMENT_FILE_NAME).exists()


def test_a_non_finite_value_in_the_diagnosis_document_is_refused(
    tmp_path: Path,
) -> None:
    """`NaN` 이 섞이면 비교가 조용히 거짓이 된다 — 판독기의 같은 거절을 쓴다."""
    argv, _, _ = _laid_out(tmp_path)
    Path(argv[5]).write_text('{"groups": NaN}', encoding="utf-8")
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "DIAGNOSIS_MALFORMED" in _refusal(excinfo)


def test_a_missing_diagnosis_document_is_refused(tmp_path: Path) -> None:
    argv, _, _ = _laid_out(tmp_path)
    Path(argv[5]).unlink()
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "DIAGNOSIS_UNREADABLE" in _refusal(excinfo)


def test_a_rejected_policy_file_is_refused(tmp_path: Path) -> None:
    argv, _, _ = _laid_out(tmp_path)
    Path(argv[3]).write_text("institution.reserve_price_count: 0\n", encoding="utf-8")
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    assert "POLICY_REJECTED" in _refusal(excinfo)


def test_no_refusal_message_carries_a_path(tmp_path: Path) -> None:
    """닫힌 어휘 — 거절 문면에 경로가 들어가면 호스트의 디렉터리 구조가 로그로 샌다.

    경로를 **만들어 넣고** 그 조각이 문면에 없음을 본다(어휘 열거가 아니라 값 대조)."""
    marked = tmp_path / "a-telltale-directory-name"
    marked.mkdir()
    argv, _, _ = _laid_out(tmp_path)
    argv[1] = str(marked)
    with pytest.raises(SystemExit) as excinfo:
        main(argv)
    message = _refusal(excinfo)
    assert "a-telltale-directory-name" not in message
    assert str(tmp_path) not in message


# ── 판정 JSON 을 읽지 않는다 ───────────────────────────────────────────────


_DECLARED_ARGUMENTS: Final[frozenset[str]] = frozenset(
    {
        "snapshot_dir",
        "backtest_policy",
        "diagnosis",
        "output_dir",
    }
)
"""측정 CLI 의 인자 해석이 돌려주는 칸 **전부**. `diagnosis` 는 16G 산출물이고 판정 산출물을
받는 자리는 없다(L-5).

**결과와 선언을 둘 다 잰다**(계약 갱신 L-22 · L-25). 결과만 재면 기본값을 숨긴 인자와 `dest`
를 겹친 인자가 눈 밖에 나고, 선언만 재면 해석 함수 안에서 더한 인자가 밖에 선다. 둘을
갈음하지 않는 사유다 — 검증 레인이 라운드마다 한쪽씩 통과시켰다."""


_ARGV_FOR_PARSING: Final[tuple[str, ...]] = (
    "--snapshot-dir",
    "snapshot",
    "--backtest-policy",
    "policy.yaml",
    "--diagnosis",
    "fit-diagnosis.json",
    "--output-dir",
    "out",
)
"""해석만 재는 판이 넘기는 명령줄 — 경로는 열지 않는다(해석은 파일을 보지 않는다)."""


_DECLARED_FLAGS: Final[frozenset[tuple[str, ...]]] = frozenset(
    {
        ("-h", "--help"),
        ("--snapshot-dir",),
        ("--backtest-policy",),
        ("--diagnosis",),
        ("--output-dir",),
    }
)
"""인자 해석기에 **선언된** 인자 전수 — 한 줄이 `add_argument` 한 번이다. `-h/--help` 는
`argparse` 가 스스로 단다.

결과만 재면 기본값을 숨긴 선택 인자(`default=SUPPRESS`)와 `dest` 를 다른 칸에 겹친 선택
인자가 눈 밖에 난다(계약 갱신 L-25). 그 둘은 결과의 칸을 늘리지 않으면서 **명령줄에서 값을
받는다** — 판정 산출물이 들어오는 길이다. 위치 인자는 두 등식 모두에서 잡힌다."""


def test_the_cli_declares_exactly_the_arguments_the_contract_fixes(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """L-25 — **선언**의 전수도 닫힌 목록과 같다(결과 등식과 짝이다).

    해석기를 돌려주는 자리를 만들지 않고 `add_argument` 호출을 그 자리에서 받는다 — 공개
    표면을 늘리지 않고 선언을 세는 길이다."""
    declared: list[tuple[str, ...]] = []
    real = argparse.ArgumentParser.add_argument

    def _record(
        parser: argparse.ArgumentParser, *names: Any, **options: Any
    ) -> argparse.Action:
        declared.append(tuple(str(name) for name in names))
        return real(parser, *names, **options)

    monkeypatch.setattr(argparse.ArgumentParser, "add_argument", _record)
    cli_module._parse(_ARGV_FOR_PARSING)
    assert frozenset(declared) == _DECLARED_FLAGS, sorted(
        frozenset(declared) ^ _DECLARED_FLAGS
    )
    assert len(declared) == len(_DECLARED_FLAGS), "같은 인자를 두 번 선언했다"


def test_an_argument_the_contract_does_not_declare_is_refused() -> None:
    """L-25 — 모르는 인자는 **거절로 끝난다**(조용히 버려지지 않는다).

    모르는 인자를 버리고 지나가는 해석은 두 등식을 모두 지난다 — 그때 판정 산출물의 경로가
    명령줄에 서고도 아무 자리에서 붉지 않는다."""
    with pytest.raises(SystemExit) as excinfo:
        cli_module._parse([*_ARGV_FOR_PARSING, "--judgement", "verdict.json"])
    assert excinfo.value.code == 2


def test_the_cli_parses_exactly_the_declared_arguments() -> None:
    """L-5 · L-22 — 인자 해석의 **결과**가 닫힌 목록과 같다.

    금지 이름을 열거하면 세지 않은 이름으로 판정 산출물이 들어온다 — 검증 레인이
    `--judgement` 를 더해 통과시켰다(vr 변이 표)."""
    parsed = cli_module._parse(_ARGV_FOR_PARSING)
    fields = frozenset(vars(parsed))
    assert fields == _DECLARED_ARGUMENTS, sorted(fields ^ _DECLARED_ARGUMENTS)
    assert parsed.snapshot_dir == ["snapshot"], (
        "해석 결과를 쓰지 않으면 이 등식은 빈 namespace 에도 참이다"
    )


# ── 정책을 읽는 자리는 CLI 하나 ───────────────────────────────────────────

_CONSTANT_KEYS: Final[dict[str, str]] = {
    "reserve_price_count": "institution.reserve_price_count",
    "draw_count": "institution.draw_count",
    "min_sample_count": "fit.min_sample_count",
    "fit_seed": "stability_seeds.0",
    "wide_reserve_half_width": "sensitivity.wide_reserve_half_width",
}
"""`DiagnosisConstants` 의 칸 -> 그 칸에 들어가야 하는 정책 키.

**칸마다** 재는 자리다 — 키 집합만 재면 두 칸이 뒤바뀐 꼴이 지나가고, 그때 Q-3 의 칸 수와
Q-5 의 격자가 같은 값을 다른 뜻으로 받는다."""

_DECLARED_POLICY_KEYS: Final[frozenset[str]] = frozenset(
    {"version", *_CONSTANT_KEYS.values()}
)
"""L-4 — 측정 CLI 가 정책에서 **직접 읽는** 값 전수. 계산 모듈은 하나도 읽지 않는다 — 그
전수는 16G 쪽 단언이 같은 기계로 진다(그 glob 이 `fit_diagnosis*` 이라 측정 모듈도 같은
모집단이다)."""


def test_the_cli_reads_exactly_the_declared_policy_values(
    shipped_policy: StrategyBacktestPolicy,
) -> None:
    source = Path(cli_module.__file__).resolve().read_text(encoding="utf-8")
    found = scan_source_for_uses(
        shipped_policy, source, module="fit_diagnosis_placement_cli"
    )
    assert {use.key for use in found} == _DECLARED_POLICY_KEYS, sorted(
        {use.key for use in found}
    )


def test_every_constant_equals_the_policy_value_it_claims(tmp_path: Path) -> None:
    """공시 칸이 상수가 되지 않았는가 — 기대값을 적지 않고 **정책 객체에서** 뽑아 맞댄다.

    칸 목록은 타입에서 생성한다 — 칸을 더하고 대응을 적지 않으면 여기서 붉어진다."""
    _, policy = _policy(tmp_path)
    constants = cli_module._constants(policy)
    names = {info.name for info in fields(DiagnosisConstants)}
    assert names == set(_CONSTANT_KEYS), sorted(names ^ set(_CONSTANT_KEYS))
    for name, key in _CONSTANT_KEYS.items():
        assert getattr(constants, name) == policy_value(policy, key), name


# ── import 계약 ───────────────────────────────────────────────────────────


def test_the_import_contract_lists_the_measurement_modules() -> None:
    """등재되지 않은 모듈은 계약 밖이다 — 전수 등식은 16G CLI test 가 지고, 여기서는
    **이 slice 가 더한 모듈**이 그 목록에 있다는 것을 본다."""
    listed = set(import_contract()["source_modules"])
    root = Path(cli_module.__file__).resolve().parents[1]
    added = {
        f"ml_engine.evaluation.backtest.{path.stem}"
        for path in (root / "evaluation" / "backtest").glob(
            "fit_diagnosis_placement*.py"
        )
    } | {
        "ml_engine.app.fit_diagnosis_placement_cli",
        "ml_engine.app.fit_diagnosis_inputs",
    }
    assert added <= listed, sorted(added - listed)


def test_the_measurement_modules_import_no_scoring_module() -> None:
    """같은 사실을 **거동으로** — 금지 모듈 이름이 계약이 든 모듈 전부의 import 에 없다.

    모집단은 계약의 목록에서 나온다(L-17) — glob 으로 모으면 입력을 여는 모듈이 빠진다
    (cr M-5)."""
    forbidden = set(import_contract()["forbidden_modules"])
    paths = contract_module_paths()
    assert paths
    for path in paths:
        source = path.read_text(encoding="utf-8")
        for name in forbidden:
            assert f"import {name}" not in source, (path.name, name)


# ── 합성 fixture 만 쓴다 ──────────────────────────────────────────────────


def test_the_measurement_reaches_the_candidate_grids(tmp_path: Path) -> None:
    """양성 대조 — 위의 거절 test 들이 전부 초록이어도 측정이 **아무것도 재지 않으면**
    뜻이 없다. 산출물에 후보 넷의 비율이 실렸는지 본다."""
    argv, output, _ = _laid_out(tmp_path)
    main(argv)
    document = json.loads((output / _MEASUREMENT_FILE_NAME).read_bytes())
    wide = next(
        group for group in document["groups"] if group["kind"] == str(GroupKind.WIDE)
    )
    rates = {item["candidate"] for item in wide["candidate_rates"]}
    assert rates == {str(name) for name in CandidateName}
    assert wide["density"]["price_count"] > 0
    assert len(wide["calibration"]) == 13
    assert np.isfinite([item["rate"] for item in wide["candidate_rates"]]).all()
