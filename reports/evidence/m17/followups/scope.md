```yaml
milestone: M17
slice: followups
base_sha: a0b4e50054ea76418342364fd841e016f007d726
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - milestone-17.md
  - docs/runbook/m7-7f-production.md
  - docs/discovery/capability-map.md
  - docs/discovery/policy-pack-census-2026-12.md
  - config/quality/architecture-policy.properties
  - config/quality/duplication-ratchet.toml
  - tools/prod-guards-check.sh
  - tools/census/run-readonly.sh
  - tools/census/sample-window-coverage.sql
  - adapters/src/main/kotlin/bidvector/adapters/koneps/KonepsJson.kt
  - adapters/src/main/kotlin/bidvector/adapters/snapshot/SnapshotJson.kt
  - adapters/src/test/kotlin/bidvector/adapters/persistence/OpeningPromotionRepositoryTest.kt
  - adapters/src/test/kotlin/bidvector/adapters/evaluation/NoticeWatchSubjectPortTest.kt
  - reports/evidence/m17/17b/rollback.md
  - reports/evidence/m17/17g/commands.md
  - reports/evidence/m6/6e2b/checklist.md   # 수정 라운드 1 에서 들어왔다 — #230 cr-shell r1 M-7
  - reports/evidence/m17/followups/
out_of_scope:
  - docker/web.Dockerfile · docker/proxy.Dockerfile · config/quality/vuln-allowlist.properties ·
    config/quality/image-hygiene-policy.properties · .github/workflows/ci.yml ·
    tools/one-command-check.sh — 아래 「acceptance 가 덮지 않는 자리」
  - tools/prod-backup.sh · tools/prod-restore-check.sh · tools/prod-env.sh · tools/duplication-ratchet.py
    의 실행 줄 — 거동
  - config/quality/duplication-ratchet.toml 의 한도 **값** — 래칫 결정은 팀장 자리
  - adapters/.../evaluation/PrefilterProbeSupport.kt · JdbcRequirementStoreTest.kt ·
    StoredRequirementLicenseGateTest.kt · NotificationInboxTestSupport.kt — 구조·진행 레인
  - 새 test · 새 가드 단언 · 새 게이트 술어 — 전부 거동
acceptance_commands:
  - ~/.local/bin/bv-build.sh ./gradlew --no-daemon check
  - ~/.local/bin/bv-build.sh ./gradlew --no-daemon qualityBaseline
  - python3 tools/duplication-ratchet.py
  - ./tools/prod-guards-check.sh
  - bash -n tools/prod-guards-check.sh && bash -n tools/census/run-readonly.sh
rollback: >
  이 slice 는 코드 거동을 0 으로 두는 문면 PR 이라 비활성화할 wiring 이 없다.
  되돌림은 in_scope 경로 한정 복원이다 — 아래 「rollback」 절.
```

## 무엇을 받는가

여러 PR 의 리뷰가 **「후속으로 넘김」으로 남긴 low/medium 문면 지적**과 **운영자 결정의 문서 반영**을
한 PR 로 모은다. 받는 자리의 원문은 각 PR 의 판정·조치 코멘트와 레인 노트(`_workspace/`, 저장소 밖)다.

항목별 처분은 `disposition.md` 가 정본이다.

## 거동 변경 0 이 이 slice 의 계약이다

- 고치는 것은 **산문·주석·KDoc·stderr 문면·장부 등재**뿐이다. 실행 줄·술어·단언·기대값·한도 값은
  건드리지 않는다.
- 항목의 처방이 그 경계를 넘으면 고치지 않고 `disposition.md` 에 **「별도 slice 필요」**로 적는다.
  처방이 둘(문면 / 거동)인 항목은 문면 쪽만 받고, 거동 쪽을 같은 행에 남긴다.
- `tools/census/run-readonly.sh` 의 한 줄은 주석이 아니라 **stderr 문자열**이다. 바꾸는 것은 그
  문자열뿐이고 **줄의 자리·분기·종료 코드는 그대로**다(지적의 둘째 처방 「전송 직전으로 옮긴다」가
  거동이므로 받지 않았다).

## acceptance 가 덮지 않는 자리 — 이 PR 이 비켜 간 넷

`out_of_scope` 첫 항목의 사유다. 이 저장소의 규율은 **줄일 수 있는 단위가 게이트가 아니라 job** 이고,
아래 파일을 읽는 job 은 이 레인이 로컬에서 돌릴 수 없다. 돌리지 않은 게이트는 **안 돌린 것과 같게**
취급해야 하므로, 고치지 않고 넘긴다.

| 자리 | 그 바이트를 읽는 job | 이 레인이 못 돌리는 이유 |
|---|---|---|
| `docker/web.Dockerfile` · `docker/proxy.Dockerfile` | `container` | 이미지 빌드 넷 + 망 취약점 DB |
| `config/quality/vuln-allowlist.properties` | `container`(`vuln-scan-check.sh`) | 같음 |
| `config/quality/image-hygiene-policy.properties` | `container`(`image-hygiene-check.sh`) | 같음 |
| `.github/workflows/ci.yml` | `container`(워크플로 텍스트 검사 둘) · `ml-engine`(핀 대조) | 같음 |
| `tools/one-command-check.sh` | `check`(그 스크립트 자신이 한 step) | `web/node_modules` 부재 — `npm ci` 와 여정 33 이 선행한다 |

## 하네스 레인 변경

리뷰 요청 시점의 `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 로 등재한다.
**현재: 없음.** 이 slice 는 `CLAUDE.md`·`.claude/**` 를 만지지 않는다.

## rollback

되돌림은 range revert 가 아니라 **in_scope 경로 한정 복원**이다.

```
git diff --name-status a0b4e50054ea76418342364fd841e016f007d726..<판정 SHA>   # 목록 기계 산출
git restore --source=a0b4e50054ea76418342364fd841e016f007d726 --staged --worktree -- <그 경로들 개별 인자>
```

- 복원 원천은 **착수 base 고정 SHA** 다(움직이는 `origin/main` 을 쓰지 않는다). 전제: 그 SHA 에 이
  slice 가 없다 — 첫 산출물 커밋을 포함하지 않는다. 머지 뒤의 되돌림은 그 PR 의 머지 커밋 revert 다.
- 목록은 **라운드마다 재산출**한다. 공유 파일(`capability-map.md`·`m7-7f-production.md`·
  `milestone-17.md`·`architecture-policy.properties`·`duplication-ratchet.toml`·`prod-guards-check.sh`)
  은 다른 slice 의 줄을 담으므로, main 을 병합하면 원천을 **병합한 main 의 고정 SHA** 로 옮기고
  셋째 단언(복원 대상 blob 이 두 원천에서 같은가)을 함께 잰다.
- 실측(①~⑥)과 `실측 HEAD` 는 이 slice 의 **마지막 산출물 커밋**에서 돌려 `rollback.md` 에 적는다.
