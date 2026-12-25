"""`ml_engine.app.fit_diagnosis_inputs` — 진단·측정 CLI 가 **같은 길로** 입력을 읽는 자리.

16G 의 진단 CLI 와 16H 의 배치 측정 CLI 는 같은 스냅숏과 같은 정책 파일을 받는다. 그 판독을
두 자리에 적으면 두 도구가 같은 인자로 다른 모집단을 읽는 날이 온다 — Q-1 이 견주는 것은
바로 「같은 것을 읽었는가」이므로, 그 판독이 갈리면 관문이 재는 뜻이 사라진다.

거절 어휘도 함께 둔다. 사유 이름이 두 도구에서 달라지면 운영 로그의 같은 실패가 두 이름으로
남는다. 문면에는 경로를 싣지 않고 **인자 차례**로만 말한다.
"""

from __future__ import annotations

from collections.abc import Sequence
from enum import StrEnum
from pathlib import Path
from typing import NoReturn

from ml_engine.adapters.snapshot_files import SnapshotUnreadable, read_snapshot_files
from ml_engine.evaluation.backtest.combine import (
    DuplicateSnapshotId,
    ScoringSnapshot,
    SnapshotOverlap,
    combine_snapshots,
)
from ml_engine.evaluation.backtest.observations import LoadedSnapshot
from ml_engine.evaluation.backtest.policy import (
    StrategyBacktestPolicy,
    load_strategy_backtest_policy,
)
from ml_engine.evaluation.backtest.snapshot import load_snapshot


class InputRefusal(StrEnum):
    """두 CLI 가 **같은 이름으로** 내는 거절 — 스냅숏과 정책 파일의 사유다."""

    SNAPSHOT_NOT_A_DIRECTORY = "SNAPSHOT_NOT_A_DIRECTORY"
    SNAPSHOT_UNREADABLE = "SNAPSHOT_UNREADABLE"
    SNAPSHOT_REJECTED = "SNAPSHOT_REJECTED"
    SNAPSHOT_SAMPLE_OVERLAP = "SNAPSHOT_SAMPLE_OVERLAP"
    SNAPSHOT_ID_DUPLICATE = "SNAPSHOT_ID_DUPLICATE"
    POLICY_REJECTED = "POLICY_REJECTED"


def refuse(reason: StrEnum, detail: str) -> NoReturn:
    """`REFUSED <사유> <덧말>` 로 멈춘다 — 두 CLI 가 자기 어휘로도 이 함수를 쓴다.

    사유는 **닫힌 어휘**만 받는다(`str` 로 넓히면 날 문자열 오타가 타입 검사를 지난다)."""
    raise SystemExit(f"REFUSED {reason} {detail}")


def read_policy(path: Path) -> StrategyBacktestPolicy:
    policy = load_strategy_backtest_policy(path)
    if not isinstance(policy, StrategyBacktestPolicy):
        # 로더의 `detail` 에는 파일 경로가 들어 있다 — 사유 어휘만 낸다.
        refuse(InputRefusal.POLICY_REJECTED, str(policy.reason))
    return policy


def read_snapshots(directories: Sequence[Path]) -> ScoringSnapshot:
    loaded: list[LoadedSnapshot] = []
    for position, directory in enumerate(directories):
        place = f"snapshot[{position}]"
        if not directory.is_dir():
            refuse(InputRefusal.SNAPSHOT_NOT_A_DIRECTORY, place)
        loaded.append(_loaded(directory, place))
    return _combined(loaded)


def _loaded(directory: Path, place: str) -> LoadedSnapshot:
    """디렉터리 경로를 `file://` URI 로 바꿔 지금의 판독기를 그대로 지난다 — 실패 문면은
    **인자 차례**로만 말한다(경로가 호스트의 디렉터리 구조를 나르지 않는다)."""
    files = read_snapshot_files(directory.as_uri())
    if isinstance(files, SnapshotUnreadable):
        refuse(InputRefusal.SNAPSHOT_UNREADABLE, f"{place} {files.reason}")
    snapshot = load_snapshot(
        files.manifest_bytes, files.rows_bytes, files.sample_list_bytes
    )
    if not isinstance(snapshot, LoadedSnapshot):
        refuse(
            InputRefusal.SNAPSHOT_REJECTED,
            f"{place} {snapshot.reason}: {snapshot.detail}",
        )
    return snapshot


def _combined(loaded: Sequence[LoadedSnapshot]) -> ScoringSnapshot:
    combined = combine_snapshots(*loaded)
    if isinstance(combined, SnapshotOverlap):
        refuse(InputRefusal.SNAPSHOT_SAMPLE_OVERLAP, str(combined.shared_key_count))
    if isinstance(combined, DuplicateSnapshotId):
        refuse(InputRefusal.SNAPSHOT_ID_DUPLICATE, str(combined.count))
    return combined
