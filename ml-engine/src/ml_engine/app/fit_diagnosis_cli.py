"""`ml_engine.app.fit_diagnosis_cli` — 적합도 진단 CLI(M16/16G).

채점을 다시 돌리지 않는다. 스냅숏 디렉터리들과 **이미 난 판정 JSON** 을 받아, 적합도의
네 칸을 다시 계산해 판정 JSON 과 같은지 보고(G-1 관문), 같을 때만 까닭 집계를 파일
하나로 낸다. 다르면 비교 결과만 내고 0 이 아닌 코드로 끝난다.

이름이 `backtest_*` 가 아닌 이유: 판정 경로의 정책 쓰임 명단은 `app/backtest_*` 와
`evaluation/backtest/*` 를 전수로 재고 그 자리 수·소비자 수를 독립 검증이 고정했다.
진단은 그 경로가 아니다(채점 조율·전략·판정 조립을 import 하지 않는다 — import 계약과
AST test 가 잠근다). 진단의 읽기를 그 명단에 섞으면 명단이 「판정이 무엇을 읽는가」를
더는 재지 못한다. 대신 **이 모듈이 정책에서 읽는 값 전수**를 같은 기계로 따로 잰다
(`tests/evaluation/test_fit_diagnosis.py`).

실패는 전부 `REFUSED <사유>` 로 멈춘다 — 사유 어휘는 닫혀 있고, 문면에 경로·공고
식별자를 싣지 않는다.
"""

from __future__ import annotations

import argparse
import json
from collections.abc import Sequence
from enum import StrEnum
from pathlib import Path
from typing import Final

from ml_engine.app.fit_diagnosis_inputs import (
    read_policy,
    read_snapshots,
    refuse,
)
from ml_engine.evaluation.backtest.fit_diagnosis import (
    DiagnosisConstants,
    DiagnosisRequest,
    canonical_diagnosis_bytes,
    canonical_reproduction_bytes,
    diagnose,
)
from ml_engine.evaluation.backtest.jsonrow import (
    RowReadError,
    reject_non_finite_constant,
)
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    strategy_backtest_policy_checksum,
)
from ml_engine.registry.artifact import JsonValue

_DIAGNOSIS_FILE_NAME: Final[str] = "fit-diagnosis.json"


class _Refusal(StrEnum):
    """이 도구에만 있는 거절 — 스냅숏·정책 파일의 사유는 `InputRefusal` 이 든다."""

    VERDICT_UNREADABLE = "VERDICT_UNREADABLE"
    VERDICT_MALFORMED = "VERDICT_MALFORMED"
    OUTPUT_INSIDE_SNAPSHOT = "OUTPUT_INSIDE_SNAPSHOT"
    OUTPUT_NOT_A_DIRECTORY = "OUTPUT_NOT_A_DIRECTORY"
    DIAGNOSIS_EXISTS = "DIAGNOSIS_EXISTS"
    REPRODUCTION_MISMATCH = "REPRODUCTION_MISMATCH"


def main(argv: Sequence[str] | None = None) -> None:
    arguments = _parse(argv)
    directories = tuple(Path(item).resolve() for item in arguments.snapshot_dir)
    output = Path(arguments.output_dir).resolve()
    target = _output_target(output, directories)
    policy = read_policy(Path(arguments.backtest_policy))
    snapshot = read_snapshots(directories)
    document = _document(Path(arguments.verdict))
    diagnosis = diagnose(
        DiagnosisRequest(
            snapshot=snapshot,
            policy=policy,
            constants=_constants(policy),
            policy_version=policy.version,
            policy_checksum=strategy_backtest_policy_checksum(policy),
            verdict_document=document,
        )
    )
    if not diagnosis.reproduction.matches:
        # G-1 관문 — 집계를 내지 않는다. 적합도를 재현하지 못한 채로 낸 집계는
        # 「무엇의 까닭」인지 모르는 수다.
        print(canonical_reproduction_bytes(diagnosis.reproduction).decode("utf-8"))
        refuse(_Refusal.REPRODUCTION_MISMATCH, "판정 JSON 의 적합도와 다르다")
    payload = canonical_diagnosis_bytes(diagnosis)
    with target.open("xb") as handle:
        handle.write(payload)
    print(f"{_DIAGNOSIS_FILE_NAME} {len(payload)}")


def _constants(policy: StrategyBacktestPolicy) -> DiagnosisConstants:
    """정책에서 읽는 값 전부가 여기 모인다 — 계산 모듈은 하나도 읽지 않는다.

    어느 값이 어느 칸에 들어갔는지는 칸별 등식 test 가 잰다(cr r1 M-3): 키 집합만 재면
    `reserve_price_count` 와 `draw_count` 가 뒤바뀐 꼴을 보지 못한다."""
    return DiagnosisConstants(
        reserve_price_count=policy.institution.reserve_price_count,
        draw_count=policy.institution.draw_count,
        min_sample_count=policy.fit.min_sample_count,
        fit_seed=policy.stability_seeds[0],
        wide_reserve_half_width=policy.sensitivity.wide_reserve_half_width,
    )


def _parse(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="fit-diagnosis", description="적합도 거부의 까닭 조사(M16/16G)"
    )
    parser.add_argument("--snapshot-dir", action="append", required=True)
    parser.add_argument("--backtest-policy", required=True)
    parser.add_argument("--verdict", required=True)
    parser.add_argument("--output-dir", required=True)
    return parser.parse_args(argv)


def _output_target(output: Path, directories: Sequence[Path]) -> Path:
    """산출 자리는 스냅숏 **밖**이어야 하고, 이미 있는 산출물을 덮지 않는다."""
    if any(output == item or output.is_relative_to(item) for item in directories):
        refuse(_Refusal.OUTPUT_INSIDE_SNAPSHOT, "산출 자리가 스냅숏 안이다")
    if not output.is_dir():
        refuse(_Refusal.OUTPUT_NOT_A_DIRECTORY, "산출 자리가 디렉터리가 아니다")
    target = output / _DIAGNOSIS_FILE_NAME
    if target.exists():
        refuse(_Refusal.DIAGNOSIS_EXISTS, "산출물이 이미 있다")
    return target


def _document(path: Path) -> JsonValue:
    """판정 JSON 을 읽는다. 비유한 상수(`NaN` 등)는 판독기의 같은 거절을 쓴다 — 적합도
    칸에 `NaN` 이 섞이면 재현 대조가 조용히 거짓이 된다."""
    try:
        raw = path.read_bytes()
    except OSError:
        refuse(_Refusal.VERDICT_UNREADABLE, "판정 JSON 을 읽지 못했다")
    try:
        document: JsonValue = json.loads(raw, parse_constant=reject_non_finite_constant)
    except (ValueError, RowReadError):
        refuse(_Refusal.VERDICT_MALFORMED, "판정 JSON 이 JSON 이 아니다")
    return document


if __name__ == "__main__":  # pragma: no cover
    main()
