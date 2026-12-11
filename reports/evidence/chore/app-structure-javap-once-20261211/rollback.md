# rollback — chore/app-structure-javap-once-20261211

실측 HEAD: d31a7305c0e5c5232669b6dfad5af0a211a9a903

복원 원천: 착수 base `a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b`(main, PR #248 머지 커밋). 이 브랜치는 원천을
한 번도 옮기지 않았다 — main 을 병합하지 않았고, 그래서 「복원 원천 이동」의 셋째 단언은 해당 없음이다.
**전제: 이 slice 는 아직 main 에 없다.** 머지 뒤의 되돌림은 아래가 아니라 그 PR 머지 커밋의 revert 다
(머지 순간부터 아래 복원은 아무것도 지우지 않으면서 exit 0 을 낸다).

## 목록 (기계 산출 — 라운드마다 다시 돌린다)

```
git diff --name-status a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b..<실측 HEAD>
```

`M` 은 원천으로 복원하고 `A` 는 지운다. 오늘 그 출력은 두 test 파일(M)과 이 evidence 디렉터리(A)다.
수정 라운드가 파일을 더하면 이 명령을 다시 돌려 아래 인자를 갱신한다.

## 절차

```
# ① 원천으로 복원 (M)
git restore --source=a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b --staged --worktree -- \
  app/src/test/kotlin/bidvector/app/http/AccountCarrierStructureTest.kt \
  app/src/test/kotlin/bidvector/app/http/AccountBindingStructureTest.kt

# ② 원천에 없는 신설 디렉터리 삭제 (A)
git rm -r -- reports/evidence/chore/app-structure-javap-once-20261211/
```

하네스 경로(`CLAUDE.md` · `.claude/**`)는 **되돌리지 않는다** — 이 브랜치에는 그 경로의 커밋이 없다
(`git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 빈 출력).

공유 파일 절차(커밋 해시별 hunk 역적용)는 해당 없다. 이 slice 가 만지는 파일에 다른 slice 의 줄이 없다 —
두 test 파일은 이 브랜치의 산출물 커밋 하나만 만졌고, evidence 디렉터리는 이 slice 가 만들었다.

예상 복구 시간: 두 명령, 1 분 미만. 되돌리면 구조 test 는 앞 판의 되풀이 읽기로 돌아간다(느려질 뿐,
재는 것은 그대로다 — 이 slice 는 술어를 바꾸지 않았다).

## 실측 (임시 clone, 실측 HEAD 에서 · `mktemp -d` + `git -C`)

| | 잰 것 | 결과 |
|---|---|---|
| ① | 두 명령의 종료 코드 | 둘 다 0 |
| ② | 상태 수 (`git status --porcelain` 의 첫 칸) | M 2 · D 1 |
| ③ | `git diff <원천> -- <in_scope 경로들>` | 빈 출력 |
| ④⑤⑥ | 되돌린 트리 == 원천 트리 | `git write-tree` 가 `<원천>^{tree}` 와 **같은 해시** |

④(compile) · ⑤(test) · ⑥(게이트)는 **트리 동일성으로 갈음한다** — 되돌린 트리가 착수 base 의 트리와 바이트
단위로 같고, 그 커밋은 main 이다. 「HEAD 가 초록이다」가 아니라 트리가 같다는 사실이 근거다.

②의 D 수는 evidence 파일이 늘면 함께 는다. 그러나 ④⑤⑥ 의 근거인 트리 동일성은 **뒤 커밋에서도 그대로**
성립한다 — 이 브랜치는 in_scope 밖을 한 번도 만지지 않으므로 어느 커밋에서 복원해도 결과 트리가 원천 트리다.
판정 SHA 에서 한 명령으로 다시 잰다:

```
git write-tree   # 위 ①②를 그 SHA 의 clone 에서 돌린 뒤
```

## 실측의 유효성 (§4)

되돌림 대상 경로에 대해 `git diff --name-only <실측 HEAD>..<판정 SHA> -- <복원 목록>` 은 비지 않는다 —
evidence 커밋이 실측 뒤에 오기 때문이다. **그 출력에 나오는 경로는 모두 복원 원천에 없는 신설 파일이므로
실측은 유효하다**(복원이 그 파일을 내용과 무관하게 지운다). 경로 열거와 경로별 원천 부재 확인
(`git cat-file -e <원천>:<경로>` 가 실패하는가)은 verifier 가 판정 SHA 에서 한다 — 여기 열거하면 이 문서
자신과 그 뒤 evidence 커밋이 목록에 들어가 자기 참조가 된다. 예외를 쓰므로 ②의 D 수도 판정 SHA 에서 다시
센다. 함께 `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인지 본다(비지 않으면 실측 자리는 그
병합 커밋이다).
