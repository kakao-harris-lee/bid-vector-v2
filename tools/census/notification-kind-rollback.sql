-- M19/19D — 되돌림 전 **공고 취소 알림의 잔재**를 센다(읽기 전용 · 쓰기 0).
-- 수 한 줄을 내고 그 수가 곧 판정이다.
-- 실행: bash tools/census/run-readonly.sh tools/census/notification-kind-rollback.sql (HEAD 에 커밋된 파일).

-- 그 종류의 행 수 — **이것이 판정이다**. 0 이 아니면 옛 판은 그 계정의 알림함 목록 질의에서
-- 종류를 복원하지 못하고 예외로 실패한다(훑기와 relay 는 알림 표의 종류를 읽지 않아 멈추지 않는다).
SELECT count(*) FROM notification_inbox WHERE kind = 'NOTICE_CANCELLED';
