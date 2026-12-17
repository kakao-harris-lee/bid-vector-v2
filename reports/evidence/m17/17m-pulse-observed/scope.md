# fix — 밖 감시(pulse)의 문면과 든 값을 관측대로

운영자 결정 2026-12-17(M18 종결 「운영자 걸음」 5): 감시는 그대로 두고 **문서와 임계를 관측대로** 고친다.
관측(조사 `_workspace/fix-pulse-observed-cadence/01_survey.md` · 2026-12-17 13:27 KST): 예약 실행은 매시간을 청하지만
PR #256 머지 뒤 10 회 · 하루 1.43 회 · 가장 긴 공백 20 시간 40 분이다. 문서는 네 자리에서 「대개 6 시간 안에」라 적는다.

```yaml
base_sha: fdeebf0216addc49995c9a9dd0f4e7a78098baf9   # main
in_scope:
  - docs/runbook/m7-7f-production.md         # 「대개 6 시간 안에」 네 자리와 「왜 매시간인가」의 유도 · 제한 문장
  - tools/pulse-workflow-contract.py         # 든 값 둘(보장 시간 · 창 안 예약 수)과 그 설명
  - .github/workflows/pulse.yml              # 주석만(cron 과 구조는 그대로)
  - deploy/nginx/zz-bidvector_kr.conf.template   # 주석 한 줄(「6 시간에 1 회」 — 거동 0)
  - milestone-17.md · milestone-18.md        # 그 문장 둘(팀장이 고친다)
  - reports/evidence/m17/17m-pulse-observed/
out_of_scope:
  - cron(`37 * * * *`) · 서버의 낡음 문턱(하루) · 인증서 남은 일수(30) — 한 글자도 바꾸지 않는다
  - 앞 slice 의 evidence(그때의 결정 기록이다) · 운영 nginx 의 반영(주석뿐이라 다시 깔 일이 없다)
acceptance_commands:
  - ./tools/pulse-workflow-check.sh · ./tools/pulse-check-guard.sh · ./tools/prod-guards-check.sh (전경) · ./tools/prod-nginx-check.sh
  - job `container` 의 워크플로를 읽는 것(step 참조 · 액션 핀) · ./gradlew --no-daemon check
rollback: rollback.md
```

결정: 문면은 「**대개 24 시간 안에**」(머지 뒤 최장 공백 20 시간 40 분을 덮는 가장 작은 하루 단위 · 「반드시」가 아니라는
말은 그대로) · 든 값은 보장 24 시간 · 창 안 예약 24 회(파생되는 cron 간격 상한 1 시간은 그대로 — 음성 대조가 그대로
붉어야 한다) · **늦게 알아차린다는 사실을 적는다**(host 정지 · 수집 정지 · 인증서 — 다음 실제 실행까지 모른다 · 실행되지
않은 감시는 실패 통지를 내지 않는다) · 관측의 수(10 회 · 1.43 회/일 · 20 시간 40 분 · 재는 명령)를 runbook 에 적는다.
