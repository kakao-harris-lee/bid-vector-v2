# M17/17F — rollback

실측 HEAD: `daa89cd5bbf4dabfaef77e2a4ae587ec60b54774` (이 slice 의 마지막 산출물 커밋)

## 전제

- **머지 전이다.** `main` 에 이 slice 가 없다. 복원 원천은 착수 base
  `a59114d35e3cfd805f5a6d966f987fc371810755`(PR #222 의 main 머지 커밋)이고, 이 브랜치는 그 위에서
  갈라진 뒤 main 을 다시 병합하지 않았다. 단언 둘: 그 SHA 는 HEAD 의 조상이고, 이 slice 의 첫 산출물
  커밋을 포함하지 않는다. 복원 원천을 바꾸지 않았으므로 셋째 단언(복원 대상 blob 동등)은 해당 없다.
- **머지 뒤의 되돌림은 이 문서가 아니라 그 PR 의 머지 커밋 revert 다** — 같은 base 복원은 머지
  순간 아무것도 지우지 않으면서 exit 0 을 낸다.
- 되돌릴 거동이 없다. 이 slice 는 **읽기 전용 측정**이라 flag·route·writer 를 하나도 세우지 않았다
  (운영 DB 쓰기 0 · 조달청 호출 0 · `/etc`·systemd 무접촉). 되돌릴 것은 **파일뿐**이고 예상 복구
  시간은 명령 한 줄의 시간이다.

## 복원 목록 — 기계 산출

```
git diff --name-status a59114d35e3cfd805f5a6d966f987fc371810755..<실측 HEAD> -- \
  docs/discovery/capability-map.md docs/discovery/policy-pack-census-2026-12.md \
  tools/census reports/evidence/m17/17f
```

| 상태 | 경로 |
|---|---|
| M | `docs/discovery/capability-map.md` |
| A | `docs/discovery/policy-pack-census-2026-12.md` |
| A | `reports/evidence/m17/17f/commands.md` |
| A | `reports/evidence/m17/17f/rollback.md` |
| A | `reports/evidence/m17/17f/scope.md` |
| A | `tools/census/award-method-prefilter-reading.sh` |
| A | `tools/census/policy-pack-census.sql` |
| A | `tools/census/run-readonly.sh` |
| A | `tools/census/sample-window-coverage.sql` |

**라운드마다 파일이 늘면 이 절차를 다시 돌린다** — 목록이 낡는 것이 이 결함의 실제 원인이다.
수정 라운드 1 이 파일 하나를 늘렸고(`award-method-prefilter-reading.sh`) 라운드 2·3·4 는 늘리지
않았다(기계 산출 목록이 라운드 1 과 같다) — 그래도 실측은 **라운드마다 새 마지막 산출물 커밋에서
다시** 냈다.
`A` 는 복원 원천에 없어 삭제되고 `M` 은 base 내용으로 돌아간다.

## 명령

```bash
git restore --source=a59114d35e3cfd805f5a6d966f987fc371810755 --staged --worktree -- \
  docs/discovery/capability-map.md \
  docs/discovery/policy-pack-census-2026-12.md \
  tools/census/run-readonly.sh \
  tools/census/policy-pack-census.sql \
  tools/census/sample-window-coverage.sql \
  tools/census/award-method-prefilter-reading.sh \
  reports/evidence/m17/17f
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). 하네스 경로(`CLAUDE.md` ·
`.claude/**`)는 되돌리지 않는다 — 이 slice 는 그 경로를 한 번도 만지지 않았다(아래 ② 참고).

`docs/discovery/capability-map.md` 는 **공유 파일**이지만 hunk 역적용이 필요 없다. 복원 원천이
main 커밋이라 그 트리에는 다른 slice 의 진행 중 줄이 없고, 파일 단위 복원이 남의 줄을 떨어뜨릴 수
없다. 「내 표지 0 · 남의 표지 보존」 계수는 아래 실측에 있다.

## 임시 clone 실측

버릴 clone 에서 실측 HEAD 를 체크아웃하고 위 명령을 **끝까지 실행**했다.

| # | 무엇 | 결과 |
|---|---|---|
| ① | 복원 명령 종료 코드 | `0` |
| ② | D / M 수 | `D 8` · `M 1` — 복원 목록의 A 8 · M 1 과 같다. `CLAUDE.md`·`.claude/**` 는 한 줄도 없다 |
| ③ | `git diff <base> -- <in_scope>` | 0 줄 |
| ④⑤⑥ | compile · test · 게이트 | **트리 동일성으로 갈음한다**(아래) |
| — | 내 표지 넷(`OPEN-17F-NOTICE-STATUS-TRANSITION` · `OPEN-17F-READONLY-ROLE` · `OPEN-LEAKGATE-SCAN-SCOPE` · `OPEN-17F-NOTICE-RUN-PROVENANCE`) | `0` |
| — | 남의 표지 `OPEN-7E3A-OPENING-AXIS-HARNESS` | `2` — 보존됐다 |
| — | `tools/census` 남은 파일 수 | `0` |

**④⑤⑥ 의 갈음 근거는 트리 동일성 하나다.** 되돌린 트리의 `git write-tree` 가
`9d3bfa97254460bc20b6405c3379940bee99a0fc` 이고 이것은 base `a59114d35…` 의 트리와 **같다**. 즉 되돌린
트리는 그 main 커밋의 트리 그 자체이고, 그 SHA 의 `ci` 워크플로는 `success` 다. 「HEAD 가 초록이다」나
Gradle cache 적중을 근거로 쓰지 않았다 — 비교한 것은 트리 객체 SHA 다.

## 실측이 유효한지 보는 술어 (verifier)

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

첫 명령이 빈 출력이면 유효하다. 비어 있지 않을 때 유효로 읽는 예외는 하나다 — **나온 경로가 전부
복원 원천에 없는 신설 파일일 때**다. 복원이 그 파일을 내용과 무관하게 지우므로 그 사이의 편집이
되돌린 트리를 바꾸지 못한다. 열거와 경로별 원천 부재 확인은 verifier 가 판정 SHA 에서 한다. 그 예외를
쓰면 ② 의 D 수는 판정 SHA 에서 다시 센다. 둘째 명령은 빈 출력이어야 한다 — 실측 뒤에 main 병합이
오면 되돌림이 적용될 트리가 그 병합 커밋의 트리이고 실측 자리가 거기로 옮겨간다.
