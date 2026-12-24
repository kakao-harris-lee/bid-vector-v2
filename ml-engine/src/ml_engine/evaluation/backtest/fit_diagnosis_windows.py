"""`ml_engine.evaluation.backtest.fit_diagnosis_windows` — 판마다 창의 크기(16G G-10).

창 계획(`windows.plan_backtest_windows`)이 본 것을 **그대로** 옮긴다 — 선택된 창의 공고 수와
배제된 창의 행 수·사유를 한 목록에 둔다. 「하한을 못 넘은 창」과 「창이 아예 없었던 자리」가
같은 자리에 보여야 「표본이 모자란 것」과 「분포가 어긋난 것」을 가를 수 있다.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass

from ml_engine.evaluation.backtest.exclusions import AdmittedNotice
from ml_engine.evaluation.backtest.policy import StrategyBacktestPolicy
from ml_engine.evaluation.backtest.variants import SampleVariant
from ml_engine.evaluation.backtest.windows import WindowPlan, plan_backtest_windows


@dataclass(frozen=True)
class WindowReport:
    index: int
    start: str
    end: str
    notice_count: int
    reason: str | None


@dataclass(frozen=True)
class BoardWindows:
    board: str
    windows: tuple[WindowReport, ...]


def window_boards(
    admitted: Sequence[AdmittedNotice],
    narrow: Sequence[AdmittedNotice],
    policy: StrategyBacktestPolicy,
) -> tuple[BoardWindows, ...]:
    return (
        BoardWindows(
            str(SampleVariant.MAIN),
            _windows(plan_backtest_windows(admitted, policy)),
        ),
        BoardWindows(
            str(SampleVariant.EXCLUDE_WIDE_RESERVE_RANGE),
            _windows(plan_backtest_windows(narrow, policy)),
        ),
    )


def _windows(plan: WindowPlan) -> tuple[WindowReport, ...]:
    reports = [
        WindowReport(
            index=assignment.window.index,
            start=assignment.window.start.isoformat(),
            end=assignment.window.end.isoformat(),
            notice_count=len(assignment.notices),
            reason=None,
        )
        for assignment in plan.selected
    ]
    reports.extend(
        WindowReport(
            index=exclusion.window.index,
            start=exclusion.window.start.isoformat(),
            end=exclusion.window.end.isoformat(),
            notice_count=exclusion.row_count,
            reason=str(exclusion.reason),
        )
        for exclusion in plan.excluded
    )
    return tuple(sorted(reports, key=lambda item: item.index))
