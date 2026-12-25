"""`ml_engine.app.fit_diagnosis_placement_cli` — 예비가격 배치 측정 CLI(M16/16H).

채점을 다시 돌리지 않고 판정 JSON 도 읽지 않는다(L-5). 스냅숏 디렉터리들 · 정책 파일 ·
**16G 산출물**(`fit-diagnosis.json`)을 받아, 두 군의 세 수를 16G 의 그 함수로 다시 세어
산출물과 같은지 보고(Q-1 관문), 같을 때만 배치 집계를 파일 하나로 낸다. 하나라도 다르면
비교 결과만 내고 0 이 아닌 코드로 끝나며 측정 산출물을 쓰지 않는다.

이름이 `backtest_*` 가 아닌 사유는 16G 의 CLI 와 같다 — 판정 경로의 정책 쓰임 명단은 그
경로만 재야 하고, 진단·측정의 읽기를 그 명단에 섞으면 명단이 재는 것이 흐려진다. 대신
**이 모듈이 정책에서 읽는 값 전수**를 같은 기계로 따로 잰다
(`tests/app/test_fit_diagnosis_placement_cli.py`).

실패는 전부 `REFUSED <사유>` 로 멈춘다 — 사유 어휘는 닫혀 있고, 문면에 경로 · 공고 식별자를
싣지 않는다.
"""

from __future__ import annotations

import argparse
import json
from collections.abc import Sequence
from enum import StrEnum
from pathlib import Path
from typing import Final, NoReturn

from ml_engine.adapters.snapshot_files import SnapshotUnreadable, read_snapshot_files
from ml_engine.evaluation.backtest.combine import (
    DuplicateSnapshotId,
    ScoringSnapshot,
    SnapshotOverlap,
    combine_snapshots,
)
from ml_engine.evaluation.backtest.fit_diagnosis import DiagnosisConstants
from ml_engine.evaluation.backtest.fit_diagnosis_placement import (
    PlacementRequest,
    canonical_comparison_bytes,
    canonical_placement_bytes,
    measure_placement,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_buckets import (
    AxisWithholdReason,
)
from ml_engine.evaluation.backtest.fit_diagnosis_placement_group import GroupPlacement
from ml_engine.evaluation.backtest.jsonrow import (
    RowReadError,
    reject_non_finite_constant,
)
from ml_engine.evaluation.backtest.observations import LoadedSnapshot
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
    strategy_backtest_policy_checksum,
)
from ml_engine.evaluation.backtest.snapshot import load_snapshot
from ml_engine.registry.artifact import JsonValue

_MEASUREMENT_FILE_NAME: Final[str] = "placement-measurement.json"


class _Refusal(StrEnum):
    SNAPSHOT_NOT_A_DIRECTORY = "SNAPSHOT_NOT_A_DIRECTORY"
    SNAPSHOT_UNREADABLE = "SNAPSHOT_UNREADABLE"
    SNAPSHOT_REJECTED = "SNAPSHOT_REJECTED"
    SNAPSHOT_SAMPLE_OVERLAP = "SNAPSHOT_SAMPLE_OVERLAP"
    SNAPSHOT_ID_DUPLICATE = "SNAPSHOT_ID_DUPLICATE"
    POLICY_REJECTED = "POLICY_REJECTED"
    DIAGNOSIS_UNREADABLE = "DIAGNOSIS_UNREADABLE"
    DIAGNOSIS_MALFORMED = "DIAGNOSIS_MALFORMED"
    OUTPUT_INSIDE_SNAPSHOT = "OUTPUT_INSIDE_SNAPSHOT"
    OUTPUT_NOT_A_DIRECTORY = "OUTPUT_NOT_A_DIRECTORY"
    MEASUREMENT_EXISTS = "MEASUREMENT_EXISTS"
    COMPARISON_MISMATCH = "COMPARISON_MISMATCH"
    SUBSET_PAIR_LIMIT_EXCEEDED = "SUBSET_PAIR_LIMIT_EXCEEDED"


def main(argv: Sequence[str] | None = None) -> None:
    arguments = _parse(argv)
    directories = tuple(Path(item).resolve() for item in arguments.snapshot_dir)
    output = Path(arguments.output_dir).resolve()
    target = _output_target(output, directories)
    policy = _policy(Path(arguments.backtest_policy))
    snapshot = _snapshot(directories)
    document = _document(Path(arguments.diagnosis))
    measurement = measure_placement(
        PlacementRequest(
            snapshot=snapshot,
            policy=policy,
            constants=_constants(policy),
            policy_version=policy.version,
            policy_checksum=strategy_backtest_policy_checksum(policy),
            diagnosis_document=document,
        )
    )
    if not measurement.comparison.matches:
        # Q-1 관문 — 집계를 내지 않는다. 다른 모집단을 읽고도 낸 집계는 「무엇의 배치」인지
        # 모르는 수다.
        print(canonical_comparison_bytes(measurement.comparison).decode("utf-8"))
        _refuse(_Refusal.COMPARISON_MISMATCH, "16G 산출물의 값과 다르다")
    _check_bucket_pairs(measurement.groups)
    payload = canonical_placement_bytes(measurement)
    with target.open("xb") as handle:
        handle.write(payload)
    print(f"{_MEASUREMENT_FILE_NAME} {len(payload)}")


def _check_bucket_pairs(groups: Sequence[GroupPlacement]) -> None:
    """L-9 — 두 축의 부분집합 짝을 **전부** 셀 수 없으면 줄이지 않고 멈춘다.

    ③ 이 걸려 축을 걷는 것(`SYMMETRIC_DIFFERENCE`)은 계약이 정한 **출력 규칙**이라 산출물을
    낸다. 짝을 셀 수 없었던 것은 규칙을 적용하지 못한 것이므로 산출물을 내지 않는다."""
    exceeded = [
        axis
        for group in groups
        for axis in group.axes
        if axis.withheld is AxisWithholdReason.SUBSET_PAIR_LIMIT_EXCEEDED
    ]
    if exceeded:
        _refuse(_Refusal.SUBSET_PAIR_LIMIT_EXCEEDED, "두 축의 짝을 전부 세지 못했다")


def _constants(policy: StrategyBacktestPolicy) -> DiagnosisConstants:
    """정책에서 읽는 값 전부가 여기 모인다 — 계산 모듈은 하나도 읽지 않는다(L-4).

    타입은 16G 의 것을 그대로 쓴다. 같은 다섯 값을 같은 뜻으로 받으므로 두 벌을 두면 두 도구가
    같은 이름으로 다른 값을 받는 날이 온다."""
    return DiagnosisConstants(
        reserve_price_count=policy.institution.reserve_price_count,
        draw_count=policy.institution.draw_count,
        min_sample_count=policy.fit.min_sample_count,
        fit_seed=policy.stability_seeds[0],
        wide_reserve_half_width=policy.sensitivity.wide_reserve_half_width,
    )


def _parse(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="fit-diagnosis-placement", description="예비가격 배치 측정(M16/16H)"
    )
    parser.add_argument("--snapshot-dir", action="append", required=True)
    parser.add_argument("--backtest-policy", required=True)
    parser.add_argument("--diagnosis", required=True)
    parser.add_argument("--output-dir", required=True)
    return parser.parse_args(argv)


def _refuse(reason: _Refusal, detail: str) -> NoReturn:
    raise SystemExit(f"REFUSED {reason} {detail}")


def _output_target(output: Path, directories: Sequence[Path]) -> Path:
    """산출 자리는 스냅숏 **밖**이어야 하고, 이미 있는 산출물을 덮지 않는다."""
    if any(output == item or output.is_relative_to(item) for item in directories):
        _refuse(_Refusal.OUTPUT_INSIDE_SNAPSHOT, "산출 자리가 스냅숏 안이다")
    if not output.is_dir():
        _refuse(_Refusal.OUTPUT_NOT_A_DIRECTORY, "산출 자리가 디렉터리가 아니다")
    target = output / _MEASUREMENT_FILE_NAME
    if target.exists():
        _refuse(_Refusal.MEASUREMENT_EXISTS, "산출물이 이미 있다")
    return target


def _policy(path: Path) -> StrategyBacktestPolicy:
    policy = load_strategy_backtest_policy(path)
    if not isinstance(policy, StrategyBacktestPolicy):
        # 로더의 `detail` 에는 파일 경로가 들어 있다 — 사유 어휘만 낸다.
        _refuse(_Refusal.POLICY_REJECTED, str(policy.reason))
    return policy


def _snapshot(directories: Sequence[Path]) -> ScoringSnapshot:
    loaded: list[LoadedSnapshot] = []
    for position, directory in enumerate(directories):
        place = f"snapshot[{position}]"
        if not directory.is_dir():
            _refuse(_Refusal.SNAPSHOT_NOT_A_DIRECTORY, place)
        loaded.append(_loaded(directory, place))
    return _combined(loaded)


def _loaded(directory: Path, place: str) -> LoadedSnapshot:
    """디렉터리 경로를 `file://` URI 로 바꿔 지금의 판독기를 그대로 지난다 — 실패 문면은
    **인자 차례**로만 말한다(경로가 호스트의 디렉터리 구조를 나르지 않는다)."""
    files = read_snapshot_files(directory.as_uri())
    if isinstance(files, SnapshotUnreadable):
        _refuse(_Refusal.SNAPSHOT_UNREADABLE, f"{place} {files.reason}")
    snapshot = load_snapshot(
        files.manifest_bytes, files.rows_bytes, files.sample_list_bytes
    )
    if not isinstance(snapshot, LoadedSnapshot):
        _refuse(
            _Refusal.SNAPSHOT_REJECTED,
            f"{place} {snapshot.reason}: {snapshot.detail}",
        )
    return snapshot


def _combined(loaded: Sequence[LoadedSnapshot]) -> ScoringSnapshot:
    combined = combine_snapshots(*loaded)
    if isinstance(combined, SnapshotOverlap):
        _refuse(_Refusal.SNAPSHOT_SAMPLE_OVERLAP, str(combined.shared_key_count))
    if isinstance(combined, DuplicateSnapshotId):
        _refuse(_Refusal.SNAPSHOT_ID_DUPLICATE, str(combined.count))
    return combined


def _document(path: Path) -> JsonValue:
    """16G 산출물을 읽는다. 비유한 상수(`NaN` 등)는 판독기의 같은 거절을 쓴다 — 비교하는
    칸에 `NaN` 이 섞이면 대조가 조용히 거짓이 된다."""
    try:
        raw = path.read_bytes()
    except OSError:
        _refuse(_Refusal.DIAGNOSIS_UNREADABLE, "16G 산출물을 읽지 못했다")
    try:
        document: JsonValue = json.loads(raw, parse_constant=reject_non_finite_constant)
    except (ValueError, RowReadError):
        _refuse(_Refusal.DIAGNOSIS_MALFORMED, "16G 산출물이 JSON 이 아니다")
    return document


if __name__ == "__main__":  # pragma: no cover
    main()
