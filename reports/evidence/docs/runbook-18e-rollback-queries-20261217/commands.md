# commands — 산출물(runbook +26 −2 · 새 SQL 13 줄)이 든 트리에서 쟀다

| 명령 | exit | 핵심 |
| --- | --- | --- |
| `./tools/prod-guards-check.sh`(전경) | 0 | 통과 1989 · 어긋남 0 — runbook 의 줄 집합 등식에 등재할 것이 없다 |
| `./tools/pulse-workflow-check.sh` · `./tools/pulse-check-guard.sh` | 0 · 0 | 변이 음성 대조 40 전부 붉음 · 경우 44 |
| `./tools/census/readonly-role-check.sh` | 0 | ok 257 · bad 0 |
| `./gradlew --no-daemon check` | 0 | BUILD SUCCESSFUL(19 분 24 초) |

SQL 블록은 `reports/evidence/m18/18e/rollback.md` 의 것과 글자 그대로 같다(SQL 파일 · runbook 둘 다 포함 검사 참).
알려진 제한: 새 질의를 운영 DB 에서 돌려 보지 않았다(운영자 걸음). 전건은 SQL 파일이 미추적일 때 돌았다 — 정본은 PR 의 CI.
