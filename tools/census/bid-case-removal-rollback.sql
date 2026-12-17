-- M18/18E — 되돌림 전 「입찰함에서 빼기」의 잔재 둘을 센다(읽기 전용 · 쓰기 0).
-- ① 현 상태 · ② 타임라인 차례로 수 두 줄을 내고, 판정은 둘째 수 ② 하나다.
-- 실행: bash tools/census/run-readonly.sh tools/census/bid-case-removal-rollback.sql (HEAD 에 커밋된 파일).

-- ① 현 상태의 잔재 — **피해 범위를 가른다**. 사용자 조작으로 0 이 될 수 있다
--    (그 건들을 입찰함으로 되살리면 된다). 되돌림의 조건이 아니다.
SELECT count(*) FROM bid_case WHERE state = 'REMOVED_FROM_BID_BOX';

-- ② 타임라인의 잔재 — **이것이 판정이다**. append-only 라 0 으로 만들 수 없다.
--    되살려도 줄이 하나 더 늘 뿐이고, ① 을 0 으로 만드는 조치가 이 수를 더 올린다.
SELECT count(*) FROM bid_case_transition
 WHERE 'REMOVED_FROM_BID_BOX' IN (from_state, to_state)
    OR command IN ('REMOVE_FROM_BID_BOX', 'RESTORE_TO_BID_BOX');
