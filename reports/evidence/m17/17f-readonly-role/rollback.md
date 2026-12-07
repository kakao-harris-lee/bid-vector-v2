# M17 / 17f-readonly-role — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 착수 base
`b2e635b0e40f0f73d4ba5d11633a81e0bc397089`(PR #245 머지 커밋) 이고, 그것이 곧 이 브랜치가 갈라져
나온 **고정 main 커밋**이다 — 움직이는 `origin/main` 이 아니다. 이 브랜치는 그 뒤로 main 을 병합한
적이 없으므로 복원 원천과 착수 base 가 **같은 커밋**이고, 원천을 바꿀 때 드는 셋째 단언(복원 대상
blob 이 두 원천에서 같은가)은 해당이 없다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `8a907190a` 로
  `git merge-base --is-ancestor 8a907190a b2e635b0e4` 가 exit **1**(조상 아님). 그러므로 이 복원이
  머지 순간 아무것도 지우지 않는다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>` 의 출력이고 손으로 고치지
  않았다(라운드가 파일을 더하면 이 목록이 함께 움직인다).

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

**되돌릴 운영 변경은 없다.** 이 slice 는 마이그레이션을 만들지 않고(계약 D-2), 운영 env 키를 늘리지
않으며(D-3), 운영 DB 에 닿지 않았다. 역할을 **이미 친 뒤에** 되돌리는 세계라면 복원만으로는 클러스터의
역할이 사라지지 않는다 — 남는 역할은 `bidvector_readonly` 하나이고 **쓰기 권한이 없고 비밀번호가 없고
유효 기한이 과거**라 그대로 두어도 더 열리는 것이 없다. 지우고 싶으면 운영자가 소유자 접속으로
`DROP ROLE bidvector_readonly` 한 줄이고, 그 뒤에는 조사 질의 통로가 **옛 판으로 복원된 뒤**라
소유자 접속으로 돌아간다(그것이 이 slice 이전의 상태다).

## 복원 — 고친 파일 여덟

```bash
git restore --source=b2e635b0e40f0f73d4ba5d11633a81e0bc397089 --staged --worktree -- \
  .github/workflows/ci.yml \
  adapters/build.gradle.kts \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/discovery/policy-pack-census-2026-12.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  tools/census/run-readonly.sh
```

## 삭제 — 신설 여섯과 evidence 디렉터리

`git restore` 는 원천에 없는 파일을 지우지 않는다. 아래 목록은 `git diff --name-status` 산출이라
**아직 추적되지 않은 파일을 보지 못한다** — 이 문서 자신이 생성 시점에 그랬다. 그래서 전칭식으로
받는다: **`reports/evidence/m17/17f-readonly-role/` 아래 전부가 신설**이고(그 디렉터리는 원천에
없다) 되돌릴 때 그 디렉터리를 통째로 지운다. 열거와 「원천에 없음」 확인은 되돌리는 시점에 재산출한다.

```bash
git rm -rf --quiet -- \
  adapters/src/test/kotlin/bidvector/adapters/persistence/ReadonlyRoleTest.kt \
  reports/evidence/m17/17f-readonly-role \
  tools/census/apply-readonly-role.sh \
  tools/census/committed-blob.sh \
  tools/census/readonly-role-check.sh \
  tools/census/readonly-role-posture.sql \
  tools/census/readonly-role.sql
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 이 파일에서 그대로 추출했다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 스테이징의 D/M 수 | **D 9 · M 8** — M 은 복원 목록 그대로이고, D 는 삭제 목록이 가리키는 파일 전수(신설 여섯 + evidence 디렉터리의 셋)다 |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 남은 미추적 **0** |
| ④·⑤ 컴파일·test | **트리 동일성으로 갈음한다**(아래 ⑥) — 복원된 트리가 원천 커밋의 트리와 **같은 객체**라 그 자리에서 돌리는 컴파일·test 는 이 복원이 아니라 원천을 재는 것이다. 다시 돌리지 않았다 |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` (`bce2a35f6`) |

**표지 계수 — 「내 표지 0 · 남의 표지 보존」** (종료 코드가 아니라 이 계수로 완료를 본다)

| 축 | 결과 |
| --- | --- |
| 내 표지 — 추적 파일에서 역할 이름이 나오는 파일 수 | **0** |
| 내 표지 — 추적 파일에서 slice 이름이 나오는 파일 수 | **0** |
| 남의 표지 — 게이트 등록부의 `CleanMigrationPrivilegeTest` | **1 줄**(그대로) |
| 남의 표지 — `ci.yml` 의 `S-27e` | **4 줄**(그대로) |

**실측 HEAD**: `3151828d93d116466e0fd7153b7d549f9e8f8016`(수정 라운드 2 의 마지막 산출물 커밋).
앞 라운드의 실측(`7d4d93c95`)은 **옮기지 않았다** — 그 뒤에 복원 목록 안의 `config/quality/gate-tests.properties`
가 움직였으므로 그 실측은 무르고, 이 표는 새 트리에서 처음부터 다시 잰 값이다.

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 목록의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다(전칭식: `reports/evidence/m17/17f-readonly-role/`
전체가 신설이다. 열거와 원천 부재 확인은 verifier 가 한다).
