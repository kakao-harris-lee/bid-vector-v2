# M17 / 17H — 되돌림

실측 HEAD: `b5d90e7a2dfc17efac36bf88301db149374d7b11`

복원 원천: **착수 base** `a0b4e50054ea76418342364fd841e016f007d726`(main · PR #234 머지 커밋).
이 slice 는 main 에 없고 브랜치에 main 을 병합한 적이 없다 — 원천을 바꾸는 단언 셋째는 해당
없음. 전제: **그 SHA 에 이 slice 가 없다**(첫 산출물 커밋 `da446c553` 이 그 뒤다). **머지 뒤**의
되돌림은 이 복원이 아니라 그 PR 의 머지 커밋 revert 다 — 머지 순간 같은 복원은 아무것도 지우지
않으면서 exit 0 을 낸다.

**무엇이 되돌아가는가.** flag·route·writer·마이그레이션이 없다. 바꾼 것은 화면이 만드는 바깥
링크의 꼴 하나이고, 되돌리면 넘김 버튼이 다시 `index.jsp?bidNtceNo=…`(포털이 홈으로 다시 쓰는
주소)를 가리킨다. 데이터 되돌림 0. 예상 복구 시간: 명령 하나 + 여정이 쓰는 jar 재빌드(실측 20s).

## 명령

목록은 손으로 쓰지 않는다 — `git diff --name-status <base>..HEAD` 로 낸다(A = 삭제 대상,
M = base 로 restore). **라운드마다 파일이 늘면 이 절차를 다시 돌린다.** 경로는 **개별 인자**다
(변수 하나로 묶으면 pathspec 이 하나가 된다). `--source` 에 없는 경로는 삭제되므로 신규 파일에
별도 `git rm` 이 필요 없다. `git checkout <base> -- <경로>` 는 쓰지 않는다.

```bash
git restore --source=a0b4e50054ea76418342364fd841e016f007d726 --staged --worktree -- \
  docs/runbook/m17-17h-handoff-link-check.md \
  web/e2e/journey/journey.spec.ts \
  web/src/screens/WorksheetRecord.tsx \
  web/src/screens/WorksheetScreen.test.tsx \
  web/src/screens/WorksheetScreen.tsx \
  web/src/screens/screenCopy.test.tsx \
  web/src/screens/screenVocabulary.test.tsx
```

- 첫 줄이 **A**(삭제 대상), 나머지 여섯이 **M**.
- 이 slice 의 evidence(`reports/evidence/m17/17h/`)는 **되돌리지 않기로 한 것**이라 목록 밖이다.
- **공유 파일이 없다** — 각 경로를 `git log --oneline <base>..HEAD -- <경로>` 로 열거하면 전부 이
  slice 의 커밋 둘(`db9c691f8` · `b5d90e7a2`)뿐이다. hunk 격리 불필요.
- 하네스 경로(`CLAUDE.md`·`.claude/**`)와 승인 문서는 되돌리지 않는다 — 편집하지 않았다.

## ①~⑥ 실측 (버릴 clone · 실측 HEAD 위)

| 축 | 결과 |
|---|---|
| ① 명령 exit | 0 |
| ② D/M 수 | **D 1 · M 6**(목록과 같다) |
| ③ `git diff <base> -- <같은 경로 일곱>` | **빈 출력**(0 줄) |
| ④ compile | `typecheck`(tsc 둘) · `build` · `./gradlew --no-daemon :app:bootJar` 전부 0 |
| ⑤ test | `test` · `test:e2e` · `test:e2e:journey` 전부 0 |
| ⑥ 게이트 | `lint` · `gate:src-tree` · `api:types:check` · `gate:tests` · `gate:boundary-canary` 전부 0 |

⑥ 은 **이 slice 가 닿은 job 전건**이다(acceptance 가 CI `web` job 이고 되돌린 트리에서 W-1~W-13
전부를 돌렸다). 되돌리지 않은 evidence 가 어느 게이트도 붉히지 않았다 — web job 의 게이트는
`web/` 밖을 읽지 않는다. **갈음은 쓰지 않았다**: 되돌린 트리는 base 의 트리와 같지 않다(목록 밖인
evidence 파일이 더 있다). 그래서 ④⑤⑥ 을 실제로 실행했다.

## 실측이 유효한가 (verifier 가 판정 SHA 에서 본다)

`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 명령의 같은 경로 일곱>` 이 **빈 출력이면
유효**하다. 실측 뒤에 오는 커밋은 evidence 뿐이고 evidence 는 목록 밖이다. 한 줄이라도 나오면
미검증 — 나온 경로가 **전부 복원 원천에 없는 신설 파일**일 때만 예외로 유효하고, 그때 ② 의 D 수는
판정 SHA 에서 다시 센다(열거와 경로별 원천 부재 확인은 verifier 가 한다).
병합이 실측 뒤에 오지 않았음도 본다 — `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력.

## clean-tree

`git status --porcelain -- <in_scope 개별 인자>` 가 빈 출력이다(실측). **양성 대조 1회**: 같은
명령이 `web/src/screens/WorksheetScreen.tsx` 에 붙인 빈 줄 하나를 ` M` 으로 잡았고,
`git restore --source=HEAD --worktree -- <그 경로>` 뒤에 다시 빈 출력이 됐다 — 술어가 공허하지
않다(비파괴 · `checkout --` 쓰지 않음).

## 알려진 제한

- 되돌리면 완료 조건 10 의 셋째 절이 다시 비고 넘김 버튼은 포털 홈으로 간다(base 의 상태다).
  runbook 절이 사라지므로 운영자 기기 확인 절차도 함께 없어진다.
- 그 문서를 가리키는 다른 문서가 없으므로 삭제가 고아 링크를 만들지 않는다.
