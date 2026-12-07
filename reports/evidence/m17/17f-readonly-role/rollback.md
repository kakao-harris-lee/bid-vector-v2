# M17 / 17f-readonly-role — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 병합한
**고정 main 커밋** `1bf7eb7d25333fa21b8a5394567e2cf4bd8fc897`(PR #247 머지) 다 — 움직이는
`origin/main` 이 아니다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `8a907190a` 로
  `git merge-base --is-ancestor 8a907190a 1bf7eb7d2` 가 exit **1**(조상 아님). 그러므로 이 복원이
  머지 순간 아무것도 지우지 않는다.
- **ⓑ 원천을 바꿨으므로 셋째 단언을 쟀다** — 복원 목록 여덟 가운데 **여섯**은 착수 base
  `b2e635b0e40f0f73d4ba5d11633a81e0bc397089` 와 새 원천에서 **같은 blob** 이다. **둘은 다르다**:
  `docs/runbook/m7-7f-production.md` 와 `milestone-17.md` — PR #247 이 그 둘을 고쳤다. 그래서
  **새 원천 기준으로 다시 센다**: 착수 base 에서 복원하면 #247 의 줄이 함께 지워진다. 아래 목록·수·
  실측은 전부 새 원천 기준이다.
- **삭제 목록 일곱은 새 원천에 없다**(각각 `git rev-parse <원천>:<경로>` 실패) · evidence 디렉터리도
  새 원천의 `ls-tree` 에 **빈 출력**이다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>` 의 출력이고 손으로 고치지
  않았다(라운드가 파일을 더하면 이 목록이 함께 움직인다).

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

**되돌릴 운영 변경은 없다.** 이 slice 는 마이그레이션을 만들지 않고(계약 D-2), 운영 env 키를 늘리지
않으며(D-3), 운영 DB 에 닿지 않았다. 역할을 **이미 친 뒤에** 되돌리는 세계라면 복원만으로는 클러스터의
역할이 사라지지 않는다 — 남는 역할은 `bidvector_readonly` 하나이고 **쓰기 권한이 없고 비밀번호가 없고
유효 기한이 과거**라 그대로 두어도 더 열리는 것이 없다. 지우고 싶으면 운영자가 소유자 접속으로
`DROP OWNED BY bidvector_readonly;` 와 `DROP ROLE bidvector_readonly;` 두 줄이고(앞의 것이 그 역할
앞으로 난 부여를 먼저 걷는다), 그 뒤에는 조사 질의 통로가 **옛 판으로 복원된 뒤**라 소유자 접속으로
돌아간다(그것이 이 slice 이전의 상태다).

## 복원 — 고친 파일 여덟

```bash
git restore --source=1bf7eb7d25333fa21b8a5394567e2cf4bd8fc897 --staged --worktree -- \
  .github/workflows/ci.yml \
  adapters/build.gradle.kts \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/discovery/policy-pack-census-2026-12.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  tools/census/run-readonly.sh
```

## 삭제 — 신설 일곱과 evidence 디렉터리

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
  tools/census/readonly-role-footprint.sql \
  tools/census/readonly-role-posture.sql \
  tools/census/readonly-role.sql
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 이 파일에서 그대로 추출했다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 스테이징의 D/M 수 | **D 10 · M 8** — M 은 복원 목록 그대로이고, D 는 삭제 목록이 가리키는 파일 전수(신설 일곱 + evidence 디렉터리의 셋)다 |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 남은 미추적 **0** |
| ④·⑤ 컴파일·test | **트리 동일성으로 갈음한다**(아래 ⑥) — 복원된 트리가 원천 커밋의 트리와 **같은 객체**라 그 자리에서 돌리는 컴파일·test 는 이 복원이 아니라 원천을 재는 것이다. 다시 돌리지 않았다 |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` (`c80812fd4`) |

**표지 계수 — 「내 표지 0 · 남의 표지 보존」** (종료 코드가 아니라 이 계수로 완료를 본다)

| 축 | 결과 |
| --- | --- |
| 내 표지 — 추적 파일에서 역할 이름이 나오는 파일 수 | **0** |
| 내 표지 — 추적 파일에서 slice 이름이 나오는 파일 수 | **0** |
| 남의 표지 — PR #247 의 evidence 세 파일 | **3**(그대로) |
| 남의 표지 — runbook 의 그 slice 표지 줄 | **13 줄**(그대로) |
| 남의 표지 — `milestone-17.md` 운영자 걸음 6 행 | **1 줄**(그대로) |

뒤의 셋이 **셋째 단언이 왜 필요했는지**를 보인다 — 착수 base 에서 복원했다면 뒤의 둘이 사라졌다.

**실측 HEAD**: `2ddd76152620ece85c2932a3c71bdc466dcf2960`(수정 라운드 5 의 마지막 산출물 커밋 — main 병합 뒤라 복원 원천은 위의
병합된 main 그대로다). 이 40자는 `git rev-parse --verify` 의 출력을 옮긴 것이다 — 앞 판은 손으로
적어 **없는 객체**를 가리켰다(앞 9자만 맞았다).

앞 실측 다섯(`7d4d93c95` · `3151828d9` · `94af57399` · `60aa2f421` · 병합 커밋)은 **옮기지 않았다** —
그 뒤마다 복원 목록 안의 파일이 움직였으므로 그 실측들은 무르고, 이 표는 그때마다 새 트리에서
**처음부터 다시** 잰 값이다.

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 목록의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다(전칭식: `reports/evidence/m17/17f-readonly-role/`
전체가 신설이다. 열거와 원천 부재 확인은 verifier 가 한다).
