# M17 / 17H — 되돌림

실측 HEAD: `e61576673cf1feb541a48699e2b35751a4b74f84`

복원 원천: **착수 base** `a0b4e50054ea76418342364fd841e016f007d726`(main · PR #234 머지 커밋).
브랜치에 main 을 병합한 적이 없어 원천을 바꾸는 단언 셋째는 해당 없음. 전제: **그 SHA 에 이 slice 가
없다**(첫 산출물 커밋 `da446c553` 이 그 뒤다). **브랜치가 main 에 머지된 뒤**의 되돌림은 이 복원이
아니라 PR revert 다 — 머지 순간 같은 복원은 아무것도 지우지 않으면서 exit 0 을 낸다.

**무엇이 되돌아가는가.** flag·route·writer·마이그레이션이 없고 데이터 되돌림 0. 바꾼 것은 화면이
만드는 바깥 링크의 꼴 하나라, 되돌리면 넘김 버튼이 다시 `index.jsp?bidNtceNo=…`(포털이 홈으로 다시
쓰는 주소)를 가리킨다. 복구 시간 = 명령 하나 + 여정이 쓰는 jar 재빌드.

## 명령

목록은 `git diff --name-status <base>..HEAD` 로 낸다. **라운드마다 파일이 늘면 다시 돌린다** —
이 라운드가 실제로 그랬다(`capability-map.md` 가 들어왔다).

```bash
git restore --source=a0b4e50054ea76418342364fd841e016f007d726 --staged --worktree -- \
  docs/discovery/capability-map.md \
  docs/runbook/m17-17h-handoff-link-check.md \
  web/e2e/journey/journey.spec.ts \
  web/src/screens/WorksheetRecord.tsx \
  web/src/screens/WorksheetScreen.test.tsx \
  web/src/screens/WorksheetScreen.tsx \
  web/src/screens/screenCopy.test.tsx \
  web/src/screens/screenVocabulary.test.tsx
```

- `m17-17h-handoff-link-check.md` 가 **A**(삭제 대상), 나머지 일곱이 **M**. 이 slice 의
  evidence 는 **되돌리지 않기로 한 것**이라 목록 밖이다.
- **다른 slice 의 줄이 없다** — 각 경로를 `git log --oneline <base>..HEAD -- <경로>` 로 열거하면
  전부 이 slice 의 커밋뿐이다(`capability-map.md` 는 한 커밋). 경로 한정 단일 복원으로 끝난다.
  **main 을 이 브랜치에 병합하면** 원천을 그 병합 커밋 SHA 로 옮기고 아래 실측을 전부 다시 낸다
  (셋째 단언 포함). 브랜치가 main 에 머지된 뒤의 되돌림은 머리가 적은 PR revert 다.
- 하네스 경로와 승인 문서(`milestone-17.md`)는 편집하지 않았으므로 되돌리지 않는다.

## ①~⑥ 실측 (버릴 clone · 실측 HEAD 의 복원 트리 `3a531f4df087…`)

| 축 | 결과 |
|---|---|
| ① 명령 exit | 0 |
| ② D/M 수 | **D 1 · M 7**(목록과 같다) |
| ③ `git diff <base> -- <같은 경로 여덟>` | **빈 출력**(0 줄) |
| ④ compile | `typecheck`(tsc 둘) · `build` · `./gradlew --no-daemon :app:bootJar` 전부 0 |
| ⑤ test | `test` · `test:e2e` · `test:e2e:journey` 전부 0 |
| ⑥ 게이트 | `lint` · `gate:src-tree` · `api:types:check` · `gate:tests` · `gate:boundary-canary` 전부 0 |

⑥ 은 **이 slice 가 닿은 job 전건**이다(acceptance 가 CI `web` job). 되돌리지 않은 evidence 는 어느
게이트도 붉히지 않았다 — web job 은 `web/` 밖을 읽지 않는다.

**어느 트리에서 돌았는가**(격리 index `GIT_INDEX_FILE` 로 다시 셌다): 실측 HEAD + 목록 여덟의 복원
트리가 `3a531f4df087…` 이고, W-1~W-12 가 돈 자리(clone 의 HEAD 가 한 커밋 앞 `e23a1e6c7`)의 복원
트리도 **같은 객체**다 — 두 커밋의 차이가 runbook 파일 하나뿐이고 그 파일이 목록에 들어 양쪽에서
base 로 되돌려진다. W-13 은 실측 HEAD 에서 돌렸다. **갈음이 아니라 같은 트리다.** 라운드 1 의 복원
트리는 다른 객체(`d7f967808d09…` · 차이는 목록 밖 evidence `.md` 셋)이고 그 측정은 옮기지 않았다.

## 실측이 유효한가 (verifier 가 판정 SHA 에서 본다)

`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 명령의 같은 경로 여덟>` 이 **빈 출력이면
유효**하다 — 실측 뒤에 오는 커밋은 evidence 뿐이고 evidence 는 목록 밖이다. 한 줄이라도 나오면
미검증이고, 나온 경로가 **전부 복원 원천에 없는 신설 파일**일 때만 예외로 유효하다(그때 ② 의 D 수는
판정 SHA 에서 다시 센다). `git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력이어야 한다.

## clean-tree

`git status --porcelain -- <in_scope 개별 인자>` 가 빈 출력이다(실측). **양성 대조 1회**: 같은
명령이 `WorksheetScreen.tsx` 에 붙인 빈 줄 하나를 ` M` 으로 잡았고 `git restore --source=HEAD
--worktree -- <그 경로>` 뒤에 다시 빈 출력이 됐다 — 공허하지 않다(비파괴 · `checkout --` 0).

## 알려진 제한

되돌리면 넘김 버튼은 포털 홈으로 간다(base 의 상태). 기기 확인 절차와 OPEN 둘도 함께 사라지고, 그
runbook 을 가리키는 다른 문서가 **장부의 두 행**뿐이라 같은 복원이 고아 참조를 남기지 않는다.
