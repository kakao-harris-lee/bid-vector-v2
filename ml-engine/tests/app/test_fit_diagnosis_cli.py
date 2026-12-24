"""RED — M16/16G-1 진단 CLI 와 **G-1 관문**.

관문의 양쪽을 다 잰다: 같은 스냅숏·같은 정책으로 채점한 판정 JSON 과는 네 칸이 같고(통과),
그 JSON 의 값 하나를 바꾸면 비교 결과만 내고 0 이 아닌 코드로 멈춘다(차단). 채점은
**합성 fixture** 에서만 돈다 — 실 스냅숏을 읽지 않는다.

H-1(진단이 채점 조율·전략·판정 조립을 모른다)과 「정책을 읽는 자리는 CLI 하나」도 여기서
잰다 — 둘 다 **CLI 를 포함한 진단 표면 전수**에 대한 등식이라, 계산 모듈만으로는 말할 수
없다.
"""

from __future__ import annotations

import ast
import json
import tomllib
from dataclasses import dataclass, fields
from pathlib import Path
from typing import Any, Final

import pytest

import ml_engine.app.fit_diagnosis_cli as cli_module
import ml_engine.evaluation.backtest.fit_diagnosis as diagnosis_module
import ml_engine.evaluation.backtest.records as records_module
import ml_engine.evaluation.backtest.variants as variants_module
from ml_engine.app.backtest_job import JobCompleted, run_backtest_job
from ml_engine.app.fit_diagnosis_cli import main
from ml_engine.evaluation.backtest.fit_diagnosis import DiagnosisConstants
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
)
from ml_engine.evaluation.backtest.variants import SampleVariant
from tests.evaluation._backtest_fixture import BoardSpec, BoardWindow, build_board_rows
from tests.evaluation._backtest_support import (
    SHIPPED_BACKTEST_POLICY_PATH,
    policy_value,
    scan_source_for_uses,
    write_snapshot_dir,
)

_INFERENCE_POLICY: Final[Path] = (
    SHIPPED_BACKTEST_POLICY_PATH.parent / "inference-v1.yaml"
)
_DIAGNOSIS_FILE_NAME: Final[str] = "fit-diagnosis.json"

_TEST_OVERRIDES: Final[dict[str, str]] = {
    "verdict.min_window_rows": "10",
    "verdict.min_window_count": "3",
    "strategy.s4_iteration_count": "100",
    "strategy.s4_min_competitor_samples": "30",
    "fit.min_sample_count": "50",
    "fit.max_bin_ratio_deviation": "0.20",
}
"""출하 파일에서 낮추는 값 — 전부 표본 크기·계산량 축이다(D-6G-25 허용 목록). 판정식 축은
출하값 그대로다. 진단은 정책을 **읽기만** 하므로 이 완화가 진단의 판단을 바꾸지 않는다 —
바꾸는 것은 채점이 판정에 이르는가와 적합도를 재는 하한이다."""

_SPEC: Final[BoardSpec] = BoardSpec(
    windows=(BoardWindow(candidate_only=4, baseline_only=2, both=3, neither=3),) * 3,
    history=20,
    pad=30,
    wide_reserve_pad=30,
)
"""예가 범위가 넓은 공고 30건을 섞는다 — 주 판과 민감도 a 판의 표본이 **달라야** G-1 이
두 판을 따로 재는지 갈린다(판 하나만 재고 둘 다 맞다고 말하는 구현이 초록이 되지 않는다)."""


_REJECTING_OVERRIDES: Final[dict[str, str]] = {
    **_TEST_OVERRIDES,
    "fit.max_bin_ratio_deviation": "0.000001",
}
"""적합도가 **거부**하게 만드는 판 — 16F-3 이 실제로 읽을 문서의 꼴을 짓는다(판 셋이 모두
멈춤 · `variant` 가 문자열 · `distribution_fit` 은 있다). 거부 문턱만 낮추므로 적합도의 네
칸은 그대로이고, 달라지는 것은 `accepted` 와 `rejection` 이다."""


def _policy_file(tmp_path: Path, overrides: dict[str, str] = _TEST_OVERRIDES) -> Path:
    lines = []
    for line in SHIPPED_BACKTEST_POLICY_PATH.read_text(encoding="utf-8").splitlines():
        key = line.split(":", 1)[0]
        lines.append(f"{key}: {overrides[key]}" if key in overrides else line)
    path = tmp_path / "strategy-backtest-test.yaml"
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return path


def _snapshot(tmp_path: Path) -> Path:
    rows = build_board_rows(_SPEC)
    return write_snapshot_dir(tmp_path / "snapshot", list(rows.payloads))


def _verdict_bytes(snapshot: Path, policy: Path) -> bytes:
    outcome = run_backtest_job(
        snapshot_uris=(snapshot.as_uri(),),
        backtest_policy_path=policy,
        inference_policy_path=_INFERENCE_POLICY,
    )
    assert isinstance(outcome, JobCompleted), outcome
    return outcome.verdict_bytes


def _arguments(snapshot: Path, policy: Path, verdict: Path, output: Path) -> list[str]:
    return [
        "--snapshot-dir",
        str(snapshot),
        "--backtest-policy",
        str(policy),
        "--verdict",
        str(verdict),
        "--output-dir",
        str(output),
    ]


@dataclass(frozen=True)
class _Scored:
    """채점 한 번의 산출물 — **module 단위로 한 번만** 돈다. test 마다 돌리면 같은 판을
    아홉 번 채점한다(판정 바이트는 같은 입력에서 같다)."""

    policy: Path
    snapshot: Path
    verdict_bytes: bytes


@pytest.fixture(scope="module")
def scored(tmp_path_factory: pytest.TempPathFactory) -> _Scored:
    root = tmp_path_factory.mktemp("scored")
    policy = _policy_file(root)
    snapshot = _snapshot(root)
    return _Scored(policy, snapshot, _verdict_bytes(snapshot, policy))


@pytest.fixture(scope="module")
def stopped(tmp_path_factory: pytest.TempPathFactory) -> _Scored:
    """**멈춤 꼴** 문서 한 벌 — 같은 스냅숏을 거부 문턱으로 다시 채점한다(cr r1 M-4).

    16F-3 의 판 셋은 모두 멈췄으므로 16G-2 가 읽을 문서는 이 꼴이다. 손으로 지은 문서로
    대신하면 「내가 생각한 꼴」을 재게 되므로 실제 직렬화를 지난다."""
    root = tmp_path_factory.mktemp("stopped")
    policy = _policy_file(root, _REJECTING_OVERRIDES)
    snapshot = _snapshot(root)
    return _Scored(policy, snapshot, _verdict_bytes(snapshot, policy))


@pytest.fixture
def board(scored: _Scored, tmp_path: Path) -> dict[str, Path]:
    """test 마다 **자기** 판정 JSON 사본과 산출 자리를 받는다 — 값을 바꾸는 test 가
    옆 test 의 입력을 건드리지 않는다."""
    verdict = tmp_path / "verdict.json"
    verdict.write_bytes(scored.verdict_bytes)
    output = tmp_path / "out"
    output.mkdir()
    return {
        "policy": scored.policy,
        "snapshot": scored.snapshot,
        "verdict": verdict,
        "output": output,
    }


@pytest.fixture
def stopped_board(stopped: _Scored, tmp_path: Path) -> dict[str, Path]:
    verdict = tmp_path / "stopped-verdict.json"
    verdict.write_bytes(stopped.verdict_bytes)
    output = tmp_path / "stopped-out"
    output.mkdir()
    return {
        "policy": stopped.policy,
        "snapshot": stopped.snapshot,
        "verdict": verdict,
        "output": output,
    }


def _run(board: dict[str, Path]) -> None:
    main(
        _arguments(
            board["snapshot"], board["policy"], board["verdict"], board["output"]
        )
    )


def _document(board: dict[str, Path]) -> Any:
    return json.loads((board["output"] / _DIAGNOSIS_FILE_NAME).read_bytes())


def test_the_gate_passes_when_the_recomputed_fit_equals_the_verdict(
    board: dict[str, Path],
) -> None:
    """G-1 통과 — 판 둘의 네 칸이 판정 JSON 과 같다. 허용 오차는 없다."""
    _run(board)
    payload = _document(board)
    assert payload["reproduction"]["matches"] is True
    boards = payload["reproduction"]["boards"]
    assert [item["variant"] for item in boards] == [str(name) for name in SampleVariant]
    for item in boards:
        assert item["issue"] is None
        assert item["recorded"] == item["recomputed"]
    assert {item["variant"]: item["basis"] for item in boards} == {
        str(SampleVariant.MAIN): "RECOMPUTED",
        str(SampleVariant.EXCLUDE_WIDE_RESERVE_RANGE): "RECOMPUTED",
        str(SampleVariant.EXCLUDE_ESTIMATED_LOCAL_GOVERNMENT): "MIRRORED",
    }, (
        "셋째 판 행의 `recomputed` 는 다시 계산한 값이 아니라 주 판의 기록이다(cr r2 LOW-1)"
    )
    assert boards[0]["recomputed"] != boards[1]["recomputed"], (
        "두 판의 적합도가 같다 — 민감도 a 의 표본이 걸러지지 않았다(이 판은 넓은 공고를 섞었다)"
    )


def test_the_gate_stops_when_one_recorded_value_differs(
    board: dict[str, Path], capsys: pytest.CaptureFixture[str]
) -> None:
    """G-1 차단 — 값 **하나**를 바꾸면 집계를 내지 않고 비교 결과만 낸다."""
    document = json.loads(board["verdict"].read_bytes())
    fit = document["variants"][0]["distribution_fit"]
    fit["ks_statistic"] = fit["ks_statistic"] + 0.01
    board["verdict"].write_bytes(json.dumps(document).encode("utf-8"))
    with pytest.raises(SystemExit) as raised:
        _run(board)
    assert "REPRODUCTION_MISMATCH" in str(raised.value)
    assert raised.value.code != 0
    printed = json.loads(capsys.readouterr().out)
    assert printed["matches"] is False
    assert [item["issue"] for item in printed["boards"]] == [
        "VALUE_MISMATCH",
        None,
        # 셋째 판은 주 판의 **기록과** 견주므로 주 판을 건드리면 함께 멈춘다.
        "VALUE_MISMATCH",
    ]
    assert not (board["output"] / _DIAGNOSIS_FILE_NAME).exists(), (
        "관문이 막혔는데 집계가 나왔다"
    )


def test_the_gate_stops_when_the_verdict_has_no_fit(board: dict[str, Path]) -> None:
    """적합도 칸이 없는 문서(멈춤 산출물)도 통과가 아니다 — 「없음」은 「같음」이 아니다."""
    document = json.loads(board["verdict"].read_bytes())
    for entry in document["variants"]:
        entry["distribution_fit"] = None
    board["verdict"].write_bytes(json.dumps(document).encode("utf-8"))
    with pytest.raises(SystemExit) as raised:
        _run(board)
    assert "REPRODUCTION_MISMATCH" in str(raised.value)


def test_the_gate_stops_when_the_board_is_absent(board: dict[str, Path]) -> None:
    document = json.loads(board["verdict"].read_bytes())
    document["variants"] = document["variants"][1:]
    board["verdict"].write_bytes(json.dumps(document).encode("utf-8"))
    with pytest.raises(SystemExit) as raised:
        _run(board)
    assert "REPRODUCTION_MISMATCH" in str(raised.value)


def test_the_output_is_refused_inside_the_snapshot(board: dict[str, Path]) -> None:
    with pytest.raises(SystemExit) as raised:
        main(
            _arguments(
                board["snapshot"],
                board["policy"],
                board["verdict"],
                board["snapshot"],
            )
        )
    assert "OUTPUT_INSIDE_SNAPSHOT" in str(raised.value)


def test_an_existing_diagnosis_is_not_overwritten(board: dict[str, Path]) -> None:
    _run(board)
    first = (board["output"] / _DIAGNOSIS_FILE_NAME).read_bytes()
    with pytest.raises(SystemExit) as raised:
        _run(board)
    assert "DIAGNOSIS_EXISTS" in str(raised.value)
    assert (board["output"] / _DIAGNOSIS_FILE_NAME).read_bytes() == first


def test_a_malformed_verdict_is_refused(board: dict[str, Path]) -> None:
    board["verdict"].write_bytes(b"{")
    with pytest.raises(SystemExit) as raised:
        _run(board)
    assert "VERDICT_MALFORMED" in str(raised.value)


def test_a_missing_snapshot_directory_is_refused(board: dict[str, Path]) -> None:
    with pytest.raises(SystemExit) as raised:
        main(
            _arguments(
                board["snapshot"].parent / "absent",
                board["policy"],
                board["verdict"],
                board["output"],
            )
        )
    assert "SNAPSHOT_NOT_A_DIRECTORY" in str(raised.value)


def test_the_diagnosis_counts_the_boards_and_the_windows(
    board: dict[str, Path],
) -> None:
    """산출물의 뼈대 — 판 둘의 창 목록이 있고, 넓은 공고를 뺀 판의 건수가 더 적다."""
    _run(board)
    payload = _document(board)
    assert payload["schema_version"]
    windows = {item["board"]: item["windows"] for item in payload["windows"]}
    assert set(windows) == {"MAIN", "EXCLUDE_WIDE_RESERVE_RANGE"}
    assert windows["MAIN"], "주 판의 창이 하나도 없다"
    groups = {item["kind"]: item for item in payload["groups"]}
    assert groups["NARROW"]["notice_count"] < groups["ALL"]["notice_count"]
    assert groups["WIDE"]["notice_count"] > 0


# ── 멈춤 꼴 문서 — 16G-2 가 실제로 읽을 꼴(cr r1 M-4) ────────────────────────


def _stopped_document(board: dict[str, Path]) -> Any:
    return json.loads(board["verdict"].read_bytes())


def _write(board: dict[str, Path], document: Any) -> None:
    board["verdict"].write_bytes(json.dumps(document).encode("utf-8"))


def _expect_stop(board: dict[str, Path]) -> None:
    with pytest.raises(SystemExit) as raised:
        _run(board)
    assert "REPRODUCTION_MISMATCH" in str(raised.value)
    assert not (board["output"] / _DIAGNOSIS_FILE_NAME).exists()


def test_the_gate_passes_on_the_stopped_shape(stopped_board: dict[str, Path]) -> None:
    """멈춤 꼴에서도 관문이 선다 — `variant` 가 **문자열**이고 적합도 칸은 있다.

    꼴 판독의 결함은 「틀렸다」가 아니라 「판이 없다」로 나타나고, 그 멈춤 문구는 「다른
    모집단을 읽었다」를 뜻하므로 운영자에게 틀린 결론이 간다."""
    document = _stopped_document(stopped_board)
    variants = document["variants"]
    assert [item["variant"] for item in variants] == [
        str(name) for name in SampleVariant
    ]
    assert all(item["stopped"] for item in variants)
    assert all(item["distribution_fit"]["rejection"] for item in variants)
    _run(stopped_board)
    payload = json.loads((stopped_board["output"] / _DIAGNOSIS_FILE_NAME).read_bytes())
    assert payload["reproduction"]["matches"] is True
    boards = payload["reproduction"]["boards"]
    assert [item["variant"] for item in boards] == [str(name) for name in SampleVariant]
    assert boards[0]["recorded"]["rejection"] == boards[0]["recomputed"]["rejection"]


def test_the_gate_stops_when_only_the_rejection_reason_differs(
    stopped_board: dict[str, Path],
) -> None:
    """vr r1 L-2 — 값 넷이 같아도 **거부 사유**가 다르면 다른 판정이다."""
    document = _stopped_document(stopped_board)
    fit = document["variants"][0]["distribution_fit"]
    fit["rejection"] = f"NOT-{fit['rejection']}"
    _write(stopped_board, document)
    _expect_stop(stopped_board)


def test_the_gate_stops_when_the_third_board_differs(
    stopped_board: dict[str, Path],
) -> None:
    """셋째 판(민감도 b)은 다시 계산하지 않고 주 판의 **기록과** 견준다(계약 갱신 ②).

    접두 목록이 비어 같은 표본이라는 전제가 깨지면 멈춘다 — 조용히 건너뛰지 않는다."""
    document = _stopped_document(stopped_board)
    fit = document["variants"][-1]["distribution_fit"]
    fit["sample_count"] = fit["sample_count"] + 1
    _write(stopped_board, document)
    _expect_stop(stopped_board)


def test_the_gate_stops_when_a_board_appears_twice(
    stopped_board: dict[str, Path],
) -> None:
    """vr r1 L-4 — 같은 판이 두 번 든 문서는 첫 항목만 보면 뒤의 틀린 사본이 지나간다."""
    document = _stopped_document(stopped_board)
    duplicate = json.loads(json.dumps(document["variants"][0]))
    duplicate["distribution_fit"]["ks_statistic"] += 0.01
    document["variants"].append(duplicate)
    _write(stopped_board, document)
    _expect_stop(stopped_board)


def test_the_gate_reads_both_variant_shapes_in_one_document(
    stopped_board: dict[str, Path],
) -> None:
    """한 문서 안에 **객체 꼴**과 문자열 꼴이 섞여도 판을 찾는다.

    판정까지 간 판은 `variant` 가 객체이고 멈춘 판은 문자열이다 — 섞인 문서는 판마다
    결말이 다를 때 실제로 난다."""
    document = _stopped_document(stopped_board)
    entry = document["variants"][0]
    entry["variant"] = {
        "variant": str(SampleVariant.MAIN),
        "notice_count": entry["snapshot"]["sample_size"],
        "removed_count": 0,
        "estimate_available": True,
    }
    _write(stopped_board, document)
    _run(stopped_board)
    payload = json.loads((stopped_board["output"] / _DIAGNOSIS_FILE_NAME).read_bytes())
    assert payload["reproduction"]["matches"] is True


def test_the_gate_stops_when_the_fit_shape_is_foreign(
    stopped_board: dict[str, Path],
) -> None:
    """칸이 아예 없는 꼴은 「거부하지 않았다」로 읽지 않는다(조용한 폴백 금지)."""
    document = _stopped_document(stopped_board)
    del document["variants"][0]["distribution_fit"]["rejection"]
    _write(stopped_board, document)
    _expect_stop(stopped_board)


# ── H-1 — 진단은 채점 조율·전략·판정 조립을 모른다 ──────────────────────────


@dataclass(frozen=True)
class _ImportSite:
    module: str
    name: str


def _imported(path: Path) -> list[_ImportSite]:
    tree = ast.parse(path.read_text(encoding="utf-8"))
    sites: list[_ImportSite] = []
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            sites.extend(_ImportSite(alias.name, alias.name) for alias in node.names)
        elif isinstance(node, ast.ImportFrom):
            root = node.module or ""
            sites.extend(_ImportSite(root, alias.name) for alias in node.names)
    return sites


_CONTRACT_NAME: Final[str] = "적합도 진단은 채점 조율·전략·판정 조립을 모른다"


def _contract() -> dict[str, Any]:
    """금지·대상 목록의 유일 출처는 import 계약이다 — 여기에 다시 적으면 두 벌이 된다."""
    root = Path(cli_module.__file__).resolve().parents[3]
    data = tomllib.loads((root / "pyproject.toml").read_text(encoding="utf-8"))
    found = [
        item
        for item in data["tool"]["importlinter"]["contracts"]
        if item["name"] == _CONTRACT_NAME
    ]
    assert len(found) == 1, [item["name"] for item in data["tool"]["importlinter"]]
    return found[0]


def _diagnosis_sources() -> tuple[Path, ...]:
    """진단 모듈 전수 — 두 자리의 `fit_diagnosis*` 파일과 **그 이름의 하위 패키지 전부**다.

    앞 판은 커널 쪽 파일과 CLI **한 파일**만 셌다. 그래서 아무도 부르지 않는 새 모듈(`app/`
    의 둘째 CLI · `fit_diagnosis_*/` 하위 패키지)은 계약 밖에서 무엇이든 import 할 수
    있었다(vr r2 L-2). 남는 제한: **접두가 다른 이름**은 여전히 이 술어 밖이다."""
    root = Path(diagnosis_module.__file__).resolve().parent
    app_root = Path(cli_module.__file__).resolve().parent
    return (
        *sorted(root.glob("fit_diagnosis*.py")),
        *sorted(root.glob("fit_diagnosis*/**/*.py")),
        *sorted(app_root.glob("fit_diagnosis*.py")),
        *sorted(app_root.glob("fit_diagnosis*/**/*.py")),
    )


def _module_name(path: Path) -> str:
    parts = path.resolve().parts
    index = len(parts) - 1 - parts[::-1].index("ml_engine")
    # 패키지의 `__init__.py` 는 **그 패키지 이름**이다 — import 계약이 받는 꼴이고,
    # 하위 모듈과 겹치지도 않는다.
    stem = () if path.stem == "__init__" else (path.stem,)
    return ".".join((*parts[index:-1], *stem))


def test_the_import_contract_lists_every_diagnosis_module() -> None:
    """계약의 대상 목록 == 실제 진단 모듈 전수. 모듈을 더하면 계약도 같은 커밋에서 큰다
    (등재를 잊은 새 모듈은 계약 밖에서 무엇이든 import 할 수 있다)."""
    assert set(_contract()["source_modules"]) == {
        _module_name(path) for path in _diagnosis_sources()
    }


def test_the_diagnosis_does_not_import_the_scoring_assembly() -> None:
    """H-1 — 진단 모듈은 조율·전략·판정 조립을 import 하지 않는다.

    정본은 import 계약이다(`lint-imports` 가 **간접까지** 센다, 계약 갱신 ②). 이 층은 같은
    사실을 직접 import 에 대해 한 번 더 보는 것이고, 계약의 금지 목록을 읽어 자기 범위를
    만든다 — 두 벌의 규칙이 되지 않는다."""
    forbidden = set(_contract()["forbidden_modules"])
    offenders = [
        f"{path.name} -> {site.module}.{site.name}"
        for path in _diagnosis_sources()
        for site in _imported(path)
        if site.module in forbidden
    ]
    assert not offenders, offenders
    assert len(_diagnosis_sources()) > 1, "진단 모듈을 하나도 찾지 못했다"


def test_the_import_sweep_actually_sees_a_scoring_import(tmp_path: Path) -> None:
    """양성 대조 — 위 단언이 헛돌지 않는다. 금지 import 한 줄을 지어 넣으면 잡힌다."""
    forbidden = sorted(_contract()["forbidden_modules"])
    probe = tmp_path / "probe.py"
    probe.write_text(f"from {forbidden[0]} import something\n", encoding="utf-8")
    assert [site.module for site in _imported(probe)] == [forbidden[0]]


def test_the_variant_vocabulary_lives_outside_the_verdict_assembly() -> None:
    """판 이름 어휘는 **한 벌**이고, 그 자리는 판정 조립을 끌어오지 않는 모듈이다.

    `records` 가 같은 이름을 다시 내보내므로 채점 쪽 호출부는 그대로다 — 두 벌이면 판 이름이
    갈리는 날 G-1 이 조용히 다른 판을 견준다. 등식으로 재서 「사본을 하나 더 만들어 금지를
    피하는」 길을 막는다."""
    assert records_module.SampleVariant is SampleVariant
    assert set(SampleVariant) == set(records_module.SampleVariant)
    imported = {site.module for site in _imported(Path(variants_module.__file__))}
    assert not {name for name in imported if name.startswith("ml_engine.")}, imported


# ── 정책 값은 CLI 가 풀어 넘긴다 ─────────────────────────────────────────────


_CONSTANT_KEYS: Final[dict[str, str]] = {
    "reserve_price_count": "institution.reserve_price_count",
    "draw_count": "institution.draw_count",
    "min_sample_count": "fit.min_sample_count",
    "fit_seed": "stability_seeds.0",
    "wide_reserve_half_width": "sensitivity.wide_reserve_half_width",
}
"""`DiagnosisConstants` 의 칸 -> 그 칸에 들어가야 하는 정책 키.

칸마다의 등식을 재는 자리다(cr r1 M-3). 키 **집합**만 재면 두 칸이 뒤바뀐 꼴이 지나간다 —
`reserve_price_count` 만 정책과 다른 값이 되는 경우가 조용한 꼴이고, 그때 G-8 의 두 기준이
「층화 여부」 말고 가격 수에서도 갈린다."""

_DECLARED_POLICY_KEYS: Final[frozenset[str]] = frozenset(
    {"version", *_CONSTANT_KEYS.values()}
)
"""진단 CLI 가 정책에서 **직접 읽는** 값 전수.

판정 경로의 정책 쓰임 명단(`tests/app/test_backtest_policy_sensitivity.py`)은 판정 경로만
재고 진단은 그 범위 밖이다 — 그래서 진단 쪽의 같은 사실을 여기서 **같은 기계**로 잰다
(`scan_source_for_uses`). 계산 모듈은 하나도 읽지 않고(아래 단언), 읽는 자리는 CLI 하나뿐
이며 그 집합이 이 선언과 등식이다."""


def _source(module: Any) -> str:
    return Path(module.__file__).resolve().read_text(encoding="utf-8")


def test_the_diagnosis_cli_reads_exactly_the_declared_policy_values(
    policy: StrategyBacktestPolicy,
) -> None:
    uses = scan_source_for_uses(policy, _source(cli_module), module="fit_diagnosis_cli")
    assert {use.key for use in uses} == _DECLARED_POLICY_KEYS, sorted(
        {use.key for use in uses}
    )


def test_every_diagnosis_constant_equals_the_policy_value_it_claims(
    policy: StrategyBacktestPolicy,
) -> None:
    """cr r1 M-3 — **칸마다** 「CLI 가 만든 상수 == 정책에서 읽은 값」.

    칸 목록은 타입에서 생성한다 — 칸을 더하고 대응을 적지 않으면 여기서 붉어진다(키
    집합 등식은 그 자리를 보지 못한다)."""
    constants = cli_module._constants(policy)
    names = {info.name for info in fields(DiagnosisConstants)}
    assert names == set(_CONSTANT_KEYS), sorted(names ^ set(_CONSTANT_KEYS))
    for name, key in _CONSTANT_KEYS.items():
        assert getattr(constants, name) == policy_value(policy, key), name


@pytest.fixture(scope="module")
def policy() -> StrategyBacktestPolicy:
    loaded = load_strategy_backtest_policy(SHIPPED_BACKTEST_POLICY_PATH)
    assert isinstance(loaded, StrategyBacktestPolicy), loaded
    return loaded
