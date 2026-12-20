"""RED — M16/16F-1 D-3 ~ D-6. **스냅숏 여럿을 합치는 한 자리.**

여기서 재는 것 다섯:

1. **스냅숏이 하나여도 그 자리를 지난다** — `if len == 1` 갈래가 없다. 합친 값의 칸
   전부가 원본과 같고(행 차례 포함), 닻 목록이 한 항목이다.
2. **겹침은 확정 표본 목록의 키로 잰다** — 행의 키로 재면 「양쪽 다 행이 없는 표본」이
   지나간다. 그 꼴을 전용 판으로 세운다.
3. **합친 값** — 행은 공고 키 해시 오름차순, 표본 크기는 목록 합집합의 크기, 결측 셋은
   합, 업무는 합집합(정렬·중복 없음), 기간은 시작의 최소와 끝의 최대.
4. **닫힌 항등식이 합친 값에서 선다** — 행 수 + 결측 셋 = 표본 크기.
5. **받은 차례가 값에 닿지 않는다.**

합치기의 결과는 판독 결과와 **다른 타입**이다 — 그래서 판독만 하고 합치기를 건너뛴
값으로는 채점을 시작할 수 없다(N=1 을 합치기 밖으로 빼는 갈래가 타입으로 막힌다).
"""

from __future__ import annotations

import dataclasses
from collections.abc import Sequence
from datetime import date
from typing import Any, get_type_hints

from ml_engine.evaluation.backtest.combine import (
    DuplicateSnapshotId,
    ScoringSnapshot,
    SnapshotAnchor,
    SnapshotOverlap,
    combine_snapshots,
)
from ml_engine.evaluation.backtest.observations import LoadedSnapshot
from ml_engine.evaluation.backtest.records import BacktestRequest
from ml_engine.evaluation.backtest.snapshot import load_snapshot
from tests.evaluation._backtest_support import (
    manifest_bytes,
    notice_key_hash,
    row_payload,
    rows_bytes,
    sample_list_bytes,
)

_SHARED_SAMPLE_KEY = notice_key_hash("16f1-shared-sample")


def _loaded(
    labels: Sequence[str],
    *,
    snapshot_id: str,
    opened: Sequence[str] = ("2026-06-15",),
    extra_keys: tuple[str, ...] = (),
    division: str = "SERVICE",
    category: str = "SERVICE",
    sampled_without_detail: int = 0,
    sampled_without_notice: int = 0,
    incomplete_axis: int = 0,
) -> LoadedSnapshot:
    """합성 스냅숏 하나를 **판독까지 지나** 돌려준다 — 합치기는 판독을 지난 값만 받는다."""
    payloads: list[dict[str, Any]] = [
        row_payload(
            label,
            notice_category=category,
            outcome_opened_on=opened[index % len(opened)],
        )
        for index, label in enumerate(labels)
    ]
    rows = rows_bytes(payloads)
    listing = sample_list_bytes(rows, extra_keys=extra_keys, division=division)
    manifest = manifest_bytes(
        rows,
        snapshot_id=snapshot_id,
        sample_list=listing,
        sampled_without_detail=sampled_without_detail,
        sampled_without_notice=sampled_without_notice,
        incomplete_axis=incomplete_axis,
    )
    loaded = load_snapshot(manifest, rows, listing)
    assert isinstance(loaded, LoadedSnapshot), loaded
    return loaded


def _combined(*snapshots: LoadedSnapshot) -> ScoringSnapshot:
    combined = combine_snapshots(*snapshots)
    assert isinstance(combined, ScoringSnapshot), combined
    return combined


def _keys(snapshot: LoadedSnapshot) -> set[str]:
    return set(snapshot.sample_keys)


def test_the_scoring_input_is_a_different_type_from_a_read_snapshot() -> None:
    """D-3 의 구조 — 채점이 받는 것은 **합친 값**이고 판독 결과가 아니다.

    이 등식이 서야 「스냅숏이 하나일 때 합치기를 건너뛴다」가 타입 오류가 된다 —
    약속이 주석이 아니라 서명에 있다."""
    assert get_type_hints(BacktestRequest)["snapshot"] is ScoringSnapshot
    assert ScoringSnapshot is not LoadedSnapshot


def test_the_combined_shape_is_the_read_shape_minus_the_single_anchor() -> None:
    """합치기가 **빠뜨린 칸**이 생기지 않는다 — 판독 결과에 칸을 더하고 합치기를 고치지
    않으면 여기서 RED 다."""
    read_fields = {field.name for field in dataclasses.fields(LoadedSnapshot)}
    combined_fields = {field.name for field in dataclasses.fields(ScoringSnapshot)}
    singular = {"snapshot_id", "rows_sha256", "sample_list_sha256", "sample_keys"}
    assert combined_fields == (read_fields - singular) | {"anchors"}


def test_one_snapshot_passes_through_the_same_seam() -> None:
    """D-3 — 스냅숏이 하나여도 합치기를 지나고, 지난 값의 칸 전부가 원본과 같다."""
    loaded = _loaded(["a-1", "a-2", "a-3"], snapshot_id="only")
    combined = _combined(loaded)

    shared = {field.name for field in dataclasses.fields(ScoringSnapshot)} - {"anchors"}
    assert shared, "견줄 칸이 없다 — 이 단언이 공허하다"
    for name in sorted(shared):
        assert getattr(combined, name) == getattr(loaded, name), name
    assert combined.rows == loaded.rows
    assert combined.anchors == (
        SnapshotAnchor(
            snapshot_id=loaded.snapshot_id,
            row_count=len(loaded.rows),
            rows_sha256=loaded.rows_sha256,
            sample_list_sha256=loaded.sample_list_sha256,
        ),
    )


def test_rows_are_reordered_by_notice_key_across_snapshots() -> None:
    """D-5 — 이어 붙인 뒤 공고 키 해시 오름차순으로 **다시** 센다(판독이 세우는 차례)."""
    left = _loaded(["a-1", "a-2"], snapshot_id="left")
    right = _loaded(["b-1", "b-2"], snapshot_id="right")
    combined = _combined(left, right)
    keys = [row.notice.notice_key_hash for row in combined.rows]
    assert keys == sorted(keys)
    assert set(keys) == {
        row.notice.notice_key_hash for row in (*left.rows, *right.rows)
    }
    # 이어 붙이기만 한 판과 **실제로 다르다** — 아니면 이 단언이 공허하다.
    assert keys != [row.notice.notice_key_hash for row in (*left.rows, *right.rows)]


def test_the_combined_value_does_not_depend_on_the_given_order() -> None:
    """D-6 — 같은 스냅숏들을 다른 차례로 주면 합친 값이 같다(닻 목록의 차례까지)."""
    left = _loaded(["a-1", "a-2"], snapshot_id="left", opened=("2026-06-10",))
    right = _loaded(["b-1", "b-2", "b-3"], snapshot_id="right", opened=("2026-06-20",))
    assert _combined(left, right) == _combined(right, left)
    assert [anchor.snapshot_id for anchor in _combined(right, left).anchors] == [
        "left",
        "right",
    ]


def test_counts_ranges_and_divisions_are_the_sum_the_envelope_and_the_union() -> None:
    """D-5 — 결측 셋이 **서로 다른** 두 스냅숏으로 잰다. 같은 값이면 한 항을 빠뜨려도
    초록이라 아무것도 잠기지 않는다."""
    left = _loaded(
        ["a-1", "a-2", "a-3", "a-4"],
        snapshot_id="left",
        opened=("2026-06-10", "2026-06-18"),
        extra_keys=tuple(notice_key_hash(f"left-missing-{n}") for n in "xyz"),
        sampled_without_detail=1,
        sampled_without_notice=1,
        incomplete_axis=1,
    )
    right = _loaded(
        ["b-1", "b-2", "b-3", "b-4", "b-5"],
        snapshot_id="right",
        opened=("2026-06-12", "2026-06-25"),
        extra_keys=tuple(notice_key_hash(f"right-missing-{n}") for n in "abcdefghi"),
        division="GOODS",
        category="GOODS",
        sampled_without_detail=2,
        sampled_without_notice=3,
        incomplete_axis=4,
    )
    combined = _combined(left, right)

    assert combined.sample_size == len(_keys(left) | _keys(right))
    assert combined.sampled_without_detail == 3
    assert combined.sampled_without_notice == 4
    assert combined.incomplete_axis == 5
    assert (combined.period_start, combined.period_end) == (
        date(2026, 6, 10),
        date(2026, 6, 25),
    )
    assert combined.sample_divisions == ("GOODS", "SERVICE")
    assert combined.sample_scope_divisions == ("GOODS", "SERVICE")
    assert combined.notice_observed_count == combined.sample_size - 4
    assert dict(combined.division_row_counts) == {"GOODS": 5, "SERVICE": 4}


def test_the_period_envelope_comes_from_whichever_snapshot_holds_it() -> None:
    """D-5 — 기간은 **시작의 최소와 끝의 최대**다. 닻 차례(id 순)의 처음도 끝도 아닌
    스냅숏이 양끝을 **둘 다** 쥔 판으로 잰다.

    위 판에서는 id 가 가장 작은 스냅숏이 시작일도 가장 일러, 「첫 것의 시작일을 그대로
    쓴다」는 변이가 살아남았다(vr r1 F-3 — 동치가 아니라 **방어 부재**였다). 여기서는
    차례의 첫·끝 어느 쪽에서 베껴도 네 값이 전부 달라진다."""
    inside_first = _loaded(
        ["a-1", "a-2"], snapshot_id="a-inside", opened=("2026-06-12", "2026-06-18")
    )
    holder = _loaded(
        ["b-1", "b-2"], snapshot_id="b-envelope", opened=("2026-06-10", "2026-06-25")
    )
    inside_last = _loaded(
        ["c-1", "c-2"], snapshot_id="c-inside", opened=("2026-06-14", "2026-06-20")
    )
    combined = _combined(inside_last, inside_first, holder)

    assert [anchor.snapshot_id for anchor in combined.anchors] == [
        "a-inside",
        "b-envelope",
        "c-inside",
    ]
    assert (combined.period_start, combined.period_end) == (
        date(2026, 6, 10),
        date(2026, 6, 25),
    )
    # 차례의 **첫·끝 어느 쪽에서 베껴도** 네 값이 다르다 — 그래서 이 단언이 「최소·최대」를
    # 재는 것이지 「첫 것을 쓴다」를 재는 것이 아니다.
    for edge in (inside_first, inside_last):
        assert edge.period_start != combined.period_start
        assert edge.period_end != combined.period_end


def test_the_closed_identity_holds_on_the_combined_value() -> None:
    """D-5 — 행 수 + 결측 셋 = 표본 크기. 표본 하나하나가 행이 되었거나 사유로 계수된다."""
    left = _loaded(
        ["a-1", "a-2"],
        snapshot_id="left",
        extra_keys=(notice_key_hash("left-missing"),),
        sampled_without_detail=1,
    )
    right = _loaded(
        ["b-1", "b-2", "b-3"],
        snapshot_id="right",
        extra_keys=(
            notice_key_hash("right-missing-1"),
            notice_key_hash("right-missing-2"),
        ),
        sampled_without_notice=1,
        incomplete_axis=1,
    )
    combined = _combined(left, right)
    assert (
        len(combined.rows)
        + sum(
            (
                combined.sampled_without_detail,
                combined.sampled_without_notice,
                combined.incomplete_axis,
            )
        )
        == combined.sample_size
    )


def test_disjoint_snapshots_are_accepted() -> None:
    """음성 대조 — 겹치지 않고 id 도 다르면 받는다.

    **거절 술어 둘의 공통 음성 대조다**(cr r2 R2-N-1): 표본이 서로소이고 id 가 다른 판을
    받는다는 것이 `_first_overlap` 과 `_duplicate_id` 어느 쪽도 서로소인 입력 전부를
    막고 있지 않음을 든다. 둘을 따로 재는 음성 대조를 두면 같은 입력 부류를 두 번 재게
    된다."""
    left = _loaded(["a-1"], snapshot_id="left")
    right = _loaded(["b-1"], snapshot_id="right")
    assert not _keys(left) & _keys(right)
    assert left.snapshot_id != right.snapshot_id
    assert isinstance(combine_snapshots(left, right), ScoringSnapshot)


def test_the_same_snapshot_twice_is_refused_as_an_overlap_not_a_duplicate_id() -> None:
    """우회 ① — 같은 디렉터리를 두 번 주는 것은 표본 전체가 겹친다.

    그 입력은 **id 중복이기도 하다**. 거절의 차례를 여기서 고정한다: 더 가까운 사유가
    겹침이다(vr r1 F-4 를 받으며 생긴 두 사유의 순서)."""
    loaded = _loaded(["a-1", "a-2"], snapshot_id="twice")
    overlap = combine_snapshots(loaded, loaded)
    assert isinstance(overlap, SnapshotOverlap), overlap
    assert overlap.shared_key_count == len(_keys(loaded))
    assert (overlap.left, overlap.right) == ("twice", "twice")


def test_the_same_snapshot_id_on_disjoint_samples_is_refused() -> None:
    """vr r1 F-4 — 표본이 서로소여도 **id 가 같으면** 거절한다.

    닻은 id 로 읽힌다: 판정 보고가 닻 목록과 추출 래퍼의 목록을 id 로 견준다. 같은 id 가
    둘 실리면 「어느 주가 들어갔는가」가 그 대조에서 갈리지 않는다."""
    left = _loaded(["a-1", "a-2"], snapshot_id="same-id")
    right = _loaded(["b-1", "b-2"], snapshot_id="same-id")
    assert not _keys(left) & _keys(right), "표본이 겹치면 이 판이 겨눈 자리를 못 본다"

    repeated = combine_snapshots(left, right)
    assert isinstance(repeated, DuplicateSnapshotId), repeated
    assert repeated.snapshot_id == "same-id"
    assert repeated.count == 2
    assert combine_snapshots(right, left) == repeated


def test_a_duplicate_id_that_is_not_the_smallest_is_refused() -> None:
    """vr r2 R-2 — 되풀이되는 id 가 **가장 작은 id 가 아닌** 판.

    앞 판의 fixture 는 중복이 곧 가장 작은 id 라, 검사를 「첫 id 와 같은가」로 좁히는
    변이가 살아남았다(동치가 아니라 방어 부재). 여기서는 `a-first` 가 가장 작고 되풀이는
    `zz` 다 — 좁힌 술어는 이 판을 받아 버린다.

    같은 입력을 **첫째와 셋째**가 같은 차례로도 준다: 되풀이의 탐지가 인자 차례와
    무관함을 그 등식이 든다."""
    first = _loaded(["a-1", "a-2"], snapshot_id="a-first")
    early = _loaded(["b-1", "b-2"], snapshot_id="zz")
    late = _loaded(["c-1", "c-2"], snapshot_id="zz")

    repeated = combine_snapshots(first, early, late)
    assert isinstance(repeated, DuplicateSnapshotId), repeated
    assert repeated.snapshot_id == "zz"
    assert repeated.count == 2
    assert min(("a-first", "zz")) != repeated.snapshot_id, (
        "되풀이가 가장 작은 id 면 이 판이 겨눈 자리를 못 본다"
    )
    # 인자 차례에서 **첫째와 셋째**만 같은 판 — 값이 같다.
    assert combine_snapshots(early, first, late) == repeated


def test_a_copy_with_fewer_rows_is_refused_by_the_sample_keys() -> None:
    """우회 ② — 원본과 **행을 덜어낸 사본**(표본 목록은 같다). 행 키는 서로소가 아니지만
    그 사실에 기대지 않는다 — 표본 키가 겹치므로 거절이다."""
    full = _loaded(["a-1", "a-2", "a-3"], snapshot_id="full")
    shrunk = _loaded(
        ["a-1"],
        snapshot_id="shrunk",
        extra_keys=(notice_key_hash("a-2"), notice_key_hash("a-3")),
        sampled_without_detail=2,
    )
    assert _keys(full) == _keys(shrunk)
    overlap = combine_snapshots(full, shrunk)
    assert isinstance(overlap, SnapshotOverlap), overlap
    assert overlap.shared_key_count == len(_keys(full))


def test_an_overlap_with_no_row_on_either_side_is_refused() -> None:
    """우회 ③ — 겹치는 표본이 **양쪽 다 행이 되지 못한** 꼴. 행의 키로 재면 지나간다.

    이 판이 겹침 술어의 축을 가른다: 행 키 집합은 서로소이고 표본 키 집합만 겹친다."""
    left = _loaded(
        ["a-1", "a-2"],
        snapshot_id="left",
        extra_keys=(_SHARED_SAMPLE_KEY,),
        sampled_without_detail=1,
    )
    right = _loaded(
        ["b-1", "b-2"],
        snapshot_id="right",
        extra_keys=(_SHARED_SAMPLE_KEY,),
        sampled_without_notice=1,
    )
    left_rows = {row.notice.notice_key_hash for row in left.rows}
    right_rows = {row.notice.notice_key_hash for row in right.rows}
    assert not left_rows & right_rows, "행 키가 겹치면 이 판이 겨눈 자리를 못 본다"
    assert _keys(left) & _keys(right) == {_SHARED_SAMPLE_KEY}

    overlap = combine_snapshots(left, right)
    assert isinstance(overlap, SnapshotOverlap), overlap
    assert overlap.shared_key_count == 1
    assert {overlap.left, overlap.right} == {"left", "right"}


def test_the_overlap_value_carries_no_sample_key() -> None:
    """거절 값은 **수와 id 만** 나른다 — 겹친 키를 쏟지 않는다."""
    left = _loaded(
        ["a-1"],
        snapshot_id="left",
        extra_keys=(_SHARED_SAMPLE_KEY,),
        sampled_without_detail=1,
    )
    right = _loaded(
        ["b-1"],
        snapshot_id="right",
        extra_keys=(_SHARED_SAMPLE_KEY,),
        sampled_without_notice=1,
    )
    overlap = combine_snapshots(left, right)
    assert isinstance(overlap, SnapshotOverlap), overlap
    rendered = repr(overlap)
    assert _SHARED_SAMPLE_KEY not in rendered
    for row in (*left.rows, *right.rows):
        assert row.notice.notice_key_hash not in rendered
