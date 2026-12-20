-- M19/19D — **공고 취소 알림의 잔재**를 센다(읽기 전용 · 쓰기 0).
-- 수 한 줄을 내고 그 수가 곧 판정이다.
-- 실행: bash tools/census/run-readonly.sh tools/census/notification-kind-rollback.sql (HEAD 에 커밋된 파일).

-- 그 종류의 행 수 — **이것이 판정이다**. 0 이 아닌데 그 종류를 모르는 코드가 V37 스키마 위에서
-- 돌게 되면, **그 행이 결과에 드는 알림함 목록 요청**이 종류를 복원하지 못해 실패한다. 안읽음
-- 배지(계수)와 읽음 처리, 그리고 그 행이 결과에 들지 않는 페이지·필터는 선다. 훑기 · relay ·
-- 보존 · 계정 파기는 이 표의 종류를 읽지 않는다.
SELECT count(*) FROM notification_inbox WHERE kind = 'NOTICE_CANCELLED';
