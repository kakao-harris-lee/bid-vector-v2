"""`ml_engine.evaluation.backtest.combine` — 판독된 스냅숏 N 개를 **채점 입력 하나**로
합치는 자리(M16/16F-1 D-3 ~ D-6).

운영 개찰 수집은 주마다 다른 실행 상태 디렉터리를 쓰고 추출도 주마다 한 번이다 — 한 주
치 스냅숏으로는 채점의 창 최소 수가 서지 않는다. 그래서 합치는 일이 **채점 쪽 한 자리**에
있다. 각 주의 확정 표본 파일은 손대지 않는다(「표본 파일이 곧 표본」, D-6G-39).

**스냅숏이 하나여도 이 자리를 지난다.** 수로 가르는 갈래를 두지 않으므로 「하나일 때 앞
판과 같다」가 갈래의 약속이 아니라 합치기의 성질로 선다. 그것이 타입으로도 서 있다:
채점이 받는 것은 `ScoringSnapshot` 이고 판독이 내는 것은 `LoadedSnapshot` 이라, 판독만
하고 이 자리를 건너뛴 값으로는 채점을 시작할 수 없다.

**정책을 읽지 않는다.** 표본 결정식은 합친 값을 읽는 지금 자리(`run`)에 그대로 있다 —
여기서 정책을 한 줄이라도 읽으면 정책 쓰임 명단의 삼중 등식이 이 모듈까지 넓어진다.

**겹침은 확정 표본 목록의 키로 잰다.** 행의 키로 재면 양쪽 다 행이 되지 못한 표본이
겹친 판을 놓친다(행 키 ⊊ 표본 키). 거절은 값으로 돌려주고 사유 문면은 조립 근이 짓는다 —
이 층은 어느 사유 어휘에도 매이지 않는다.

**스냅숏 id 가 같은 둘도 거절한다**(vr r1 F-4). 표본이 서로소여도 거절하는 이유는 닻이
**id 로 읽히기** 때문이다 — 판정 보고가 닻 목록과 추출 래퍼의 목록을 id 로 견주는데,
목록에 같은 id 가 둘 실리면 그 대조가 모호해진다. 겹침 검사가 **먼저** 선다: 같은
디렉터리를 두 번 준 입력은 id 중복이기도 하지만 더 가까운 사유가 겹침이다.
"""

from __future__ import annotations

from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from datetime import date

from ml_engine.evaluation.backtest.observations import (
    LoadedSnapshot,
    SnapshotRow,
    count_rows_by_division,
    notice_observed,
)


@dataclass(frozen=True)
class SnapshotAnchor:
    """판정 JSON 이 싣는 **스냅숏 하나의 좌표**(사전 등록 T1).

    id · 행 수 · 행 해시 · 표본 목록 해시 넷이다. 판정 보고가 이 목록과 추출 래퍼의
    목록을 견줘 「무엇이 들어갔는가」를 말한다(16F-3)."""

    snapshot_id: str
    row_count: int
    rows_sha256: str
    sample_list_sha256: str


@dataclass(frozen=True)
class SnapshotOverlap:
    """표본이 겹쳐 합칠 수 없다 — 겹친 **수**와 어느 두 스냅숏인지만 나른다.

    겹친 키 자체는 싣지 않는다(판정 경로의 문면에 공고 식별자가 나가지 않는다,
    D-6G-9). `shared_key_count` 는 `right` 의 표본 가운데 **앞선 스냅숏이 이미 가진**
    키의 수이고, `left` 는 그 가운데 가장 작은 키를 가진 스냅숏의 id 다."""

    left: str
    right: str
    shared_key_count: int


@dataclass(frozen=True)
class DuplicateSnapshotId:
    """스냅숏 id 가 같은 둘 이상이 왔다 — 표본이 서로소여도 합칠 수 없다(vr r1 F-4).

    닻은 id 로 읽힌다: 판정 보고가 닻 목록과 추출 래퍼의 목록을 id 로 견준다. 같은 id 가
    둘 실리면 「어느 주가 들어갔는가」가 그 대조에서 갈리지 않는다."""

    snapshot_id: str
    count: int


@dataclass(frozen=True)
class ScoringSnapshot:
    """채점 한 번이 받는 **합친 표본**. 만드는 자리는 `combine_snapshots` 하나다.

    `LoadedSnapshot` 과 칸이 겹치지만 같은 타입이 아니다 — 닻이 하나가 아니라 목록이고,
    그 차이가 「판독한 것」과 「채점에 들어가는 것」을 가른다."""

    anchors: tuple[SnapshotAnchor, ...]
    period_start: date
    period_end: date
    sample_size: int
    sampled_without_detail: int
    sampled_without_notice: int
    incomplete_axis: int
    sample_divisions: tuple[str, ...]
    sample_scope_divisions: tuple[str, ...]
    rows: tuple[SnapshotRow, ...]

    @property
    def notice_observed_count(self) -> int:
        return notice_observed(
            sample_size=self.sample_size,
            sampled_without_notice=self.sampled_without_notice,
        )

    @property
    def division_row_counts(self) -> tuple[tuple[str, int], ...]:
        return count_rows_by_division(self.rows, self.sample_scope_divisions)


def combine_snapshots(
    first: LoadedSnapshot, *rest: LoadedSnapshot
) -> ScoringSnapshot | SnapshotOverlap | DuplicateSnapshotId:
    """판독을 지난 스냅숏들 -> 채점 입력 하나. 거절 둘은 값으로 돌려준다.

    **받은 차례가 값에 닿지 않는다**: 첫 걸음이 닻의 세 칸(id · 행 해시 · 표본 목록
    해시)으로 세우는 것이라 닻 목록의 차례도, 거절의 문면도 차례와 무관하다. 세 칸이
    전부 같은 둘은 닻으로도 구별되지 않으므로 어느 쪽을 먼저 놓아도 값이 같다 — 그래서
    차례의 결정성이 **이 함수 안에서** 선다(cr r1 N-3: 앞 판은 그 증명이 판독기의
    checksum 대조 · 빈 스냅숏 거부 · 겹침 거절 셋에 걸쳐 있었다). 행은 이어 붙인 뒤
    공고 키 해시 오름차순으로 다시 세운다(판독 하나가 세우던 차례와 같은 차례).

    거절의 **순서가 계약이다**: 겹침이 먼저다. 같은 디렉터리를 두 번 준 입력은 id 중복
    이기도 하지만 더 가까운 사유가 겹침이고, 그 차례를 test 가 고정한다.

    서명이 「하나와 나머지」인 이유: 빈 입력이 타입에서 막힌다 — 빈 목록을 받아 놓고
    기간의 최소·최대를 짓는 갈래가 생기지 않는다."""
    ordered = sorted((first, *rest), key=_order_key)
    overlap = _first_overlap(ordered)
    if overlap is not None:
        return overlap
    repeated = _duplicate_id(ordered)
    if repeated is not None:
        return repeated
    return _assemble(ordered)


def _order_key(snapshot: LoadedSnapshot) -> tuple[str, str, str]:
    """닻의 세 칸. 이 셋이 전부 같은 둘은 **닻으로도 구별되지 않으므로** 어느 쪽을 먼저
    놓아도 합친 값이 같다 — 차례의 결정성이 여기서 닫힌다(cr r1 N-3)."""
    return (snapshot.snapshot_id, snapshot.rows_sha256, snapshot.sample_list_sha256)


def _assemble(ordered: Sequence[LoadedSnapshot]) -> ScoringSnapshot:
    """합친 값 — 거절 둘을 지난 뒤에만 부른다."""
    sampled = {key for snapshot in ordered for key in snapshot.sample_keys}
    return ScoringSnapshot(
        anchors=tuple(_anchor(snapshot) for snapshot in ordered),
        period_start=min(snapshot.period_start for snapshot in ordered),
        period_end=max(snapshot.period_end for snapshot in ordered),
        # 키가 서로소임을 부르는 쪽이 확인했으므로 합집합의 크기가 곧 표본 크기의 합이고,
        # 닫힌 항등식(행 + 결측 셋 = 표본)이 그 값 위에 다시 선다.
        sample_size=len(sampled),
        sampled_without_detail=sum(item.sampled_without_detail for item in ordered),
        sampled_without_notice=sum(item.sampled_without_notice for item in ordered),
        incomplete_axis=sum(item.incomplete_axis for item in ordered),
        sample_divisions=_union(item.sample_divisions for item in ordered),
        sample_scope_divisions=_union(item.sample_scope_divisions for item in ordered),
        rows=tuple(
            sorted(
                (row for snapshot in ordered for row in snapshot.rows),
                key=lambda row: row.notice.notice_key_hash,
            )
        ),
    )


def _first_overlap(snapshots: Sequence[LoadedSnapshot]) -> SnapshotOverlap | None:
    """표본 목록 키가 겹치는 첫 자리. 같은 디렉터리를 두 번 주는 것과 사본을 함께 주는
    것이 이 하나의 술어에 걸린다."""
    owner: dict[str, str] = {}
    for snapshot in snapshots:
        shared = [key for key in snapshot.sample_keys if key in owner]
        if shared:
            return SnapshotOverlap(
                left=owner[min(shared)],
                right=snapshot.snapshot_id,
                shared_key_count=len(shared),
            )
        owner.update(dict.fromkeys(snapshot.sample_keys, snapshot.snapshot_id))
    return None


def _duplicate_id(snapshots: Sequence[LoadedSnapshot]) -> DuplicateSnapshotId | None:
    """스냅숏 id 가 되풀이되는 첫 자리(vr r1 F-4). 겹침을 지난 뒤에만 부른다 — 표본이
    서로소인데 id 만 같은 판이 이 술어의 몫이다."""
    identifiers = [snapshot.snapshot_id for snapshot in snapshots]
    seen: set[str] = set()
    for identifier in identifiers:
        if identifier in seen:
            return DuplicateSnapshotId(
                snapshot_id=identifier, count=identifiers.count(identifier)
            )
        seen.add(identifier)
    return None


def _anchor(snapshot: LoadedSnapshot) -> SnapshotAnchor:
    return SnapshotAnchor(
        snapshot_id=snapshot.snapshot_id,
        row_count=len(snapshot.rows),
        rows_sha256=snapshot.rows_sha256,
        sample_list_sha256=snapshot.sample_list_sha256,
    )


def _union(groups: Iterable[tuple[str, ...]]) -> tuple[str, ...]:
    """업무 축의 합집합 — 정렬되고 중복이 없다(판독이 스냅숏마다 세우던 불변식을
    합치는 쪽이 다시 세운다)."""
    return tuple(sorted({value for group in groups for value in group}))
