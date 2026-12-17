# docs — 18E 되돌림의 세는 질의 둘을 runbook 에 싣는다

운영자 결정 2026-12-17(M18 종결 「운영자 걸음」 1 의 물음 · #259): runbook 「7. 되돌림」 머리의 「주의(M18/18E)」가
가리키기만 하던 질의 둘을 runbook 이 직접 싣는다. 조사: `_workspace/docs-runbook-18e/01_survey.md`.

```yaml
base_sha: fdeebf0216addc49995c9a9dd0f4e7a78098baf9   # main
in_scope:
  - docs/runbook/m7-7f-production.md                 # 「주의(M18/18E)」 바로 아래 새 소절 + 그 블록의 가리키는 문장 한 줄
  - tools/census/bid-case-removal-rollback.sql       # 신설 — 질의 둘(① 현 상태 · ② 타임라인). 읽기 통로로 돈다
  - reports/evidence/docs/runbook-18e-rollback-queries-20261217/
out_of_scope:
  - reports/evidence/m18/18e/ (닫힌 slice 의 evidence) · runbook 의 그 밖의 절 · 게이트의 기대 파일(등재가 필요해지면 멈추고 보고)
acceptance_commands:
  - ./tools/prod-guards-check.sh (전경) · ./tools/pulse-workflow-check.sh · ./tools/pulse-check-guard.sh
  - ./tools/census/readonly-role-check.sh
  - ./gradlew --no-daemon check        # runbook 원문을 :app:test 가 읽는다 · leakPatternGate 포함
rollback: rollback.md
```

결정: 질의는 evidence 의 것 **그대로**(글자를 바꾸지 않는다) · 판정은 둘째 수 하나(0 이면 코드만 되돌려도 된다 ·
0 이 아니면 그 어휘를 아는 판으로만) · 첫째 수는 피해의 크기일 뿐 조건이 아니다 · 실행은 읽기 통로 한 호출 ·
evidence 문서는 고치지 않고 runbook 의 가리키는 문장을 「실패하는 읽기의 전수」로 좁힌다.
