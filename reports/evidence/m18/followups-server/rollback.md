# M18 후속 묶음(서버) — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 고정 main 커밋
`fa1c27fb604cf72b194a5e75d70915de609464d5` 다(종결 PR #266 이 머지된 자리 — 이 브랜치가 그것을
품었다). 움직이는 `origin/main` 이 아니다.

- **ⓐ 그 SHA 에 이 묶음이 없다** — 첫 산출물 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>`
  이 rc **1**(조상 아님). 그러므로 이 복원이 머지 순간 아무것도 지우지 않는다.
- **ⓑ 셋째 단언 — 비교 상대를 밝혀 센다.** 복원 목록 **20** 가운데 **다른 blob 은 0** 이다 —
  비교 상대는 **착수 base**(`09e27bb24`)와 **이번 원천**(`fa1c27fb6`)이고, 그 사이의 종결 PR 이 이
  묶음의 경로를 하나도 건드리지 않았기 때문이다(그 PR 이 들인 세 경로와 이 묶음의 경로가 `comm -12`
  **빈 출력**). 그래서 원천을 옮겨도 되돌리는 결과가 같다.
- **삭제 목록 여섯은 새 원천에 없다**(각각 `git cat-file -e <원천>:<경로>` 실패) — test 둘과 이 묶음의
  evidence 넷이다.
- **목록은 기계 산출이다** — `git diff --name-only --diff-filter=M|A <원천>..<실측 HEAD>` 의
  출력이다. `D`·`R`·`C` **0**(이름 변경 하나는 한 커밋 안에서 끝났고 원천 기준으로는 신설이다).

**되돌림은 production 거동을 건드리지 않는다.** 이 묶음은 `src/main` 을 한 줄도 바꾸지 않았다 —
되돌려도 돌아가는 것은 **test · 조사 질의의 설명 · 주석 · 장부**뿐이다. 마이그레이션 0 · 운영 env 키
0 · 운영 DB 접촉 0 · 이미지 지시문 0(주석만). 그래서 되돌림에 비대칭이 없다.

## 복원 — 고친 파일 20

```bash
git restore --source=fa1c27fb604cf72b194a5e75d70915de609464d5 --staged --worktree -- \
  adapters/build.gradle.kts \
  app/src/test/kotlin/bidvector/app/http/BidCaseEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/http/NoticeFactsCardValueTest.kt \
  app/src/test/kotlin/bidvector/app/http/NoticeSearchEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/http/SuggestionEndpointTest.kt \
  config/quality/gate-tests.properties \
  config/quality/vuln-allowlist.properties \
  docker/ml-serving.Dockerfile \
  docker/proxy.Dockerfile \
  docker/web.Dockerfile \
  docs/runbook/m7-7f-production.md \
  reports/evidence/chore/cve-go-stdlib-xnet-shadow-20261216/commands.md \
  reports/evidence/chore/cve-go-stdlib-xnet-shadow-20261216/rollback.md \
  reports/evidence/chore/cve-go-stdlib-xnet-shadow-20261216/scope.md \
  reports/evidence/m18/18c-screen/checklist.md \
  reports/evidence/m18/18d-screen/checklist.md \
  reports/evidence/m18/18d-screen/commands.md \
  reports/evidence/m18/18d-screen/rollback.md \
  reports/evidence/m18/18d-screen/scope.md \
  tools/census/effective-round-cancel-census.sql
```

되돌리는 경로에는 **다른 slice 의 evidence 와 공유 문서**가 든다 — 18c-screen · 18d-screen 의 장부
넷, CVE chore 팩의 셋, runbook 하나, Dockerfile 셋, allowlist 하나. 그 파일들은 이 묶음이 **문면만**
고쳤으므로 복원하면 그 slice 들의 판정 시점 문면으로 돌아간다(판정 이력은 그 문서들 안에 그대로 있다).

## 삭제 — 신설 둘과 이 묶음의 evidence 디렉터리

`git restore` 는 원천에 없는 파일을 지우지 않는다. 신설은 test 둘이고, evidence 는 전칭식으로 받는다:
**`reports/evidence/m18/followups-server/` 아래 전부가 신설**이다(그 디렉터리는 원천의 `ls-tree` 에
빈 출력).

**한 칸 위를 지우면 안 된다.** 원천의 `reports/evidence/m18/` 아래에는 **형제 slice 열하나**의
evidence 가 있다 — 한 칸 위를 지우면 남의 산출물까지 지워져 되돌린 트리가 원천과 달라진다. 전칭식의
범위는 **이 묶음의 디렉터리**다.

```bash
git rm -rf --quiet -- \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidateCensusParityTest.kt \
  app/src/test/kotlin/bidvector/app/http/NoticeFactsSample.kt \
  reports/evidence/m18/followups-server
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 기계 산출 목록을 그대로 넘겼다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 되돌림이 바꾼 것(index vs 실측 HEAD) | **M 20 · D 6** — 복원 목록과 삭제 목록 그대로다(여섯 가운데 **넷**은 이 묶음의 evidence 라 전칭식이 받는다) |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 남은 미추적 **0** |
| ④·⑤ 컴파일·test | **트리 동일성으로 갈음한다**(아래 ⑥) — 복원된 트리가 원천 커밋의 트리와 **같은 객체**라 그 자리에서 돌리는 컴파일·test 는 이 복원이 아니라 원천을 재는 것이다 |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` — 둘 다 `3ce13fbd4597846b5d42c40797e608cf2dace1a6` |
| ⑥ 게이트 | 같은 사유로 갈음한다. 원천은 main 의 커밋이고 그 트리의 게이트는 main 의 것이다 |

**표지 계수 — 「내 표지 0 · 남의 표지 보존」.** 표지는 **원천에 없는 어휘**에서 골랐다.

| 축 | 되돌린 트리에서 |
| --- | --- |
| 내 표지 — 등식 test 의 클래스 이름 · 그 선언 입력 프로퍼티 · 등재 줄 | 셋 다 **0** |
| 내 표지 — 겹침 단언의 이름 · 옮긴 표본 파일 | **0** · 그 파일 **없다** |
| 내 표지 — 쌍을 가르는 표본의 상태 라벨 | **0** |
| 내 표지 — 이 묶음의 evidence 디렉터리 | **없다** |
| **남의 표지 — 형제 slice 의 evidence 디렉터리** | **열하나** 그대로 |
| **남의 표지 — 종결 PR 이 들인 세 문서** | 셋 다 **있다** |
| 남의 표지 — CVE 처방의 압축 모듈 판 · 구조 test 의 전수 읽기 상수 | 압축 모듈이 **새 판** 그대로 · 전수 읽기 상수 **네 자리** 그대로 |

**실측 HEAD**: `4d74705e8c83c7784466bfea58905e4cef38128c` — 이 묶음의 **마지막 산출물 커밋**이다(수정 라운드의 네 커밋 가운데 마지막 —
복원 대상을 마지막으로 만진 자리다). 이 40자는 `git rev-parse --verify` 의 출력이고
`git cat-file -t` 가 `commit` 를 내어 **그 객체가 실재함**을 확인했다.

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 전칭식의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다.
