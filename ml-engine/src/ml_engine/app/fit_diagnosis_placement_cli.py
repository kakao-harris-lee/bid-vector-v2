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
import os
from collections.abc import Sequence
from enum import StrEnum
from pathlib import Path
from typing import Final

from ml_engine.app.fit_diagnosis_inputs import (
    read_policy,
    read_snapshots,
    refuse,
)
from ml_engine.evaluation.backtest.fit_diagnosis import DiagnosisConstants
from ml_engine.evaluation.backtest.fit_diagnosis_placement import (
    PlacementMeasurement,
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
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    strategy_backtest_policy_checksum,
)
from ml_engine.registry.artifact import JsonValue

_MEASUREMENT_FILE_NAME: Final[str] = "placement-measurement.json"

_PARTIAL_SUFFIX: Final[str] = ".partial"
"""산출물을 다 쓰기 전에 쓰는 **형제 임시 이름**의 접미(L-14). 산출 자리에 바로 쓰면 쓰다
말았을 때 잘린 JSON 이 남는다."""


class _Refusal(StrEnum):
    """이 도구에만 있는 거절 — 스냅숏·정책 파일의 사유는 `InputRefusal` 이 든다."""

    DIAGNOSIS_UNREADABLE = "DIAGNOSIS_UNREADABLE"
    DIAGNOSIS_MALFORMED = "DIAGNOSIS_MALFORMED"
    OUTPUT_INSIDE_SNAPSHOT = "OUTPUT_INSIDE_SNAPSHOT"
    OUTPUT_NOT_A_DIRECTORY = "OUTPUT_NOT_A_DIRECTORY"
    MEASUREMENT_EXISTS = "MEASUREMENT_EXISTS"
    MEASUREMENT_WRITE_FAILED = "MEASUREMENT_WRITE_FAILED"
    MEASUREMENT_NOT_FINITE = "MEASUREMENT_NOT_FINITE"
    COMPARISON_MISMATCH = "COMPARISON_MISMATCH"
    SUBSET_PAIR_LIMIT_EXCEEDED = "SUBSET_PAIR_LIMIT_EXCEEDED"


def main(argv: Sequence[str] | None = None) -> None:
    arguments = _parse(argv)
    directories = tuple(Path(item).resolve() for item in arguments.snapshot_dir)
    output = Path(arguments.output_dir).resolve()
    target = _output_target(output, directories)
    policy = read_policy(Path(arguments.backtest_policy))
    snapshot = read_snapshots(directories)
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
        refuse(_Refusal.COMPARISON_MISMATCH, "16G 산출물의 값과 다르다")
    _check_bucket_pairs(measurement.groups)
    payload = _payload(measurement)
    _write(target, payload)
    print(f"{_MEASUREMENT_FILE_NAME} {len(payload)}")


def _payload(measurement: PlacementMeasurement) -> bytes:
    """직렬화는 비유한 값을 거부한다(`allow_nan=False`) — 그 거부를 닫힌 사유로 바꾼다(L-14).

    그대로 두면 측정이 다 돈 뒤에 역추적이 찍히고, 거절 어휘 밖이라 운영 로그에서 다른 실패와
    같은 꼴로 읽히지 않는다. 범위 폭이 0 인 행이 승인을 지나면 위치의 나눗셈이 그 값을
    만든다(16G 도 같은 노출이고 실제 표본에는 없다)."""
    try:
        return canonical_placement_bytes(measurement)
    except ValueError:
        refuse(_Refusal.MEASUREMENT_NOT_FINITE, "산출물에 유한하지 않은 값이 있다")


def _write(target: Path, payload: bytes) -> None:
    """**자리를 먼저 잡고**(배타 생성) 형제 임시 이름에 쓴 뒤 제자리로 옮긴다(L-14).

    차례가 이 순서인 사유 둘. ① 배타 생성이 마지막 쓰기가 아니면 이미 있는 산출물을 덮을 수
    있다 — 앞선 존재 확인은 긴 계산을 아끼는 것이지 그 틈을 닫지 않는다. ② 산출물 자리에 바로
    쓰면 쓰다 말았을 때 **잘린 JSON** 이 남고, 다음 실행은 그 파일 때문에 「이미 있다」로
    막힌다.

    쓰기나 옮기기가 실패하면 **제가 만든 둘을 거둔다**(L-23) — 잡아 둔 빈 자리와 형제 임시
    이름이다. 거두지 못하면(형제 이름이 디렉터리인 판 등) 그대로 거절한다: 그때 남는 것은
    `scope.md` 의 「알려진 제한」에 있다. 임시 이름은 배타 생성을 걸지 않는다 — 자리를 이미
    잡았으므로 그 이름의 찌꺼기는 끊긴 실행의 것이고 덮어도 잃을 것이 없다."""
    try:
        with target.open("xb"):
            pass
    except FileExistsError:
        refuse(_Refusal.MEASUREMENT_EXISTS, "산출물이 이미 있다")
    except OSError:
        refuse(_Refusal.MEASUREMENT_WRITE_FAILED, "산출 자리를 잡지 못했다")
    partial = target.with_name(target.name + _PARTIAL_SUFFIX)
    try:
        partial.write_bytes(payload)
        os.replace(partial, target)
    except OSError:
        _discard(partial, target)
        refuse(_Refusal.MEASUREMENT_WRITE_FAILED, "산출물을 쓰지 못했다")


def _discard(*paths: Path) -> None:
    """실패한 쓰기가 남긴 제 것을 지운다 — 지우기의 실패는 삼킨다(L-23).

    거절은 지우기의 성패와 무관하게 선다. 지우다 또 실패해서 역추적을 찍으면 거절 어휘가
    가려진다."""
    for path in paths:
        try:
            path.unlink(missing_ok=True)
        except OSError:
            continue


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
        refuse(_Refusal.SUBSET_PAIR_LIMIT_EXCEEDED, "두 축의 짝을 전부 세지 못했다")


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
    """인자 선언 한 자리 — **해석 결과**의 칸 집합을 test 가 등식으로 잰다(L-22).

    금지 이름을 열거하면 세지 않은 이름(`--judgement` 같은 것)으로 판정 산출물이 들어온다.
    선언한 선택 인자의 이름만 재면 위치 인자와 이 함수 안에서 더한 인자가 그 집합 밖에 선다."""
    built = argparse.ArgumentParser(
        prog="fit-diagnosis-placement", description="예비가격 배치 측정(M16/16H)"
    )
    built.add_argument("--snapshot-dir", action="append", required=True)
    built.add_argument("--backtest-policy", required=True)
    built.add_argument("--diagnosis", required=True)
    built.add_argument("--output-dir", required=True)
    return built.parse_args(argv)


def _output_target(output: Path, directories: Sequence[Path]) -> Path:
    """산출 자리는 스냅숏 **밖**이어야 하고, 이미 있는 산출물을 덮지 않는다.

    여기의 존재 확인은 **긴 계산 앞에서 멈추려는 것**이다 — 덮지 않는다는 것을 지는 것은
    `_write` 의 배타 생성이다(그 사이에 파일이 생기는 틈은 이 확인으로 닫히지 않는다)."""
    if any(output == item or output.is_relative_to(item) for item in directories):
        refuse(_Refusal.OUTPUT_INSIDE_SNAPSHOT, "산출 자리가 스냅숏 안이다")
    if not output.is_dir():
        refuse(_Refusal.OUTPUT_NOT_A_DIRECTORY, "산출 자리가 디렉터리가 아니다")
    target = output / _MEASUREMENT_FILE_NAME
    if target.exists():
        refuse(_Refusal.MEASUREMENT_EXISTS, "산출물이 이미 있다")
    return target


def _document(path: Path) -> JsonValue:
    """16G 산출물을 읽는다. 비유한 상수(`NaN` 등)는 판독기의 같은 거절을 쓴다 — 비교하는
    칸에 `NaN` 이 섞이면 대조가 조용히 거짓이 된다."""
    try:
        raw = path.read_bytes()
    except OSError:
        refuse(_Refusal.DIAGNOSIS_UNREADABLE, "16G 산출물을 읽지 못했다")
    try:
        document: JsonValue = json.loads(raw, parse_constant=reject_non_finite_constant)
    except (ValueError, RowReadError):
        refuse(_Refusal.DIAGNOSIS_MALFORMED, "16G 산출물이 JSON 이 아니다")
    return document


if __name__ == "__main__":  # pragma: no cover
    main()
