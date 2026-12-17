# commands
| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| `./tools/pulse-workflow-check.sh` | 0 | 보장 24·예약 24·상한 1시간 · 음성 40 전부 붉음 · 받는 꼴 2 초록 |
| `./tools/pulse-check-guard.sh` | 0 | fixture 44 전부 코드·표지 등식 · 변이 2 · 계약 밖 값 비노출 1 |
| `./tools/prod-guards-check.sh`(전경) | 0 | 통과 1989 · 어긋남 0 |
| `./tools/prod-nginx-check.sh` | 0 | Docker가 핀된 Caddy 이미지를 받음 · 불변 3표지·N2~N10 통과 |
| `./tools/workflow-step-refs-check.sh .github/workflows`<br>`./tools/workflow-action-pins-check.sh .github/workflows` | 0 · 0 | 매달린 참조 0·변이 18 붉음 · uses 25 전부 SHA 핀 |
| `python3 tools/one-command-parity.py .github/workflows/ci.yml tools/one-command-check.sh` | 0 | 명령 45줄 등식 · 음성 19·조건 11·끝 증인 11 기대대로 |
| `~/.local/bin/bv-build.sh ./gradlew --no-daemon check` | 0 | `BUILD SUCCESSFUL in 19m 52s` · 사전 available 11463MB·swap free 5670MB |
관측 명령 `gh run list --workflow pulse.yml --limit 100 --json databaseId,event,createdAt,conclusion` — exit 0 · 2026-12-17 조회 · 반환 15 중 schedule 14 · PR #256 머지 뒤 10 · 최근 7일 하루 1.43 · 최장 공백 20시간 40분 24초.
사본의 든 값 24/6(파생 상한 4시간) — `pulse-workflow-check.sh` exit 1 · FAIL 2(`*/2`·`0-22`가 초록).
