# rollback — chore/app-structure-javap-once-20261211

실측 HEAD: 38bf07d7424c217d5c07ee69720bf4cafd3c84c6

복원 원천: **`38e76272ce481686cf45700b8daf9ca06fe5f746`**(main, PR #253 머지 커밋). 착수 base
`a249f3c35485a5ea47ec88bae3ddef8c6b6e8b7b` 에서 **옮겼다** — 이 브랜치가 main 의 지금 판을 품도록 그 SHA 를
병합했기 때문이다(`scope.md` 「계약 갱신 ① — main 따라잡기」). 움직이는 ref(`origin/main`)가 아니라 고정 SHA 다.
`scope.md` yaml 의 `rollback:` 줄은 **착수 base 를 그대로 둔다** — 계약의 착수 기록이고, 지금 실행할 원천은
이 문서가 든다.

**전제: 이 slice 는 아직 main 에 없다.** 머지 뒤의 되돌림은 아래가 아니라 그 PR 머지 커밋의 revert 다
(머지 순간부터 아래 복원은 아무것도 지우지 않으면서 exit 0 을 낸다).

## 원천을 옮기며 잰 단언 셋

| | 잰 것 | 결과 |
|---|---|---|
| 1 | 새 원천이 HEAD 의 조상 (`merge-base --is-ancestor <새 원천> HEAD`) | exit 0 = 참 |
| 2 | 새 원천이 **첫 산출물 커밋**(`d31a7305c`)을 품지 않음 | exit 1 = 안 품는다 |
| 3 | 복원 대상(M 경로 둘)의 blob 이 옛 원천과 새 원천에서 **같은가** | 「다름」 출력 없음 |

단언 3 은 복원 대상의 **순변화가 0** 이라는 뜻이다 — 그래서 원천을 옮겨도 되돌린 결과가 착수 base 기준 결과와
같고, 첫 병합이므로 병합 커밋에 그 경로의 손 해소 줄이 없다. A 경로(이 evidence 디렉터리)는 두 원천 어디에도
없어 대조할 것이 없다. 단언 3 이 한 줄이라도 냈으면 그 경로는 공유 파일 절차로 가고 ①~⑥ 을 전부 새 원천
기준으로 다시 냈을 것이다 — 아래 ①~⑥ 은 **새 원천 기준으로 새로 낸 실측**이고 앞 라운드 수치를 옮기지 않았다.

## 목록 (기계 산출 — 라운드마다 다시 돌린다)

```
git diff --name-status 38e76272ce481686cf45700b8daf9ca06fe5f746..<실측 HEAD>
```

원천을 옮겼으므로 **양끝을 함께 옮겼다**(한쪽 끝에 옛 base 를 남기면 명령은 exit 0 인데 목록이 틀린다).
`M` 은 원천으로 복원하고 `A` 는 지운다. 오늘 그 출력은 두 test 파일(M)과 이 evidence 디렉터리(A)다.
수정 라운드가 파일을 더하면 이 명령을 다시 돌려 아래 인자를 갱신한다.

## 절차

```
# ① 원천으로 복원 (M)
git restore --source=38e76272ce481686cf45700b8daf9ca06fe5f746 --staged --worktree -- \
  app/src/test/kotlin/bidvector/app/http/AccountCarrierStructureTest.kt \
  app/src/test/kotlin/bidvector/app/http/AccountBindingStructureTest.kt

# ② 원천에 없는 신설 디렉터리 삭제 (A)
git rm -r -- reports/evidence/chore/app-structure-javap-once-20261211/
```

하네스 경로(`CLAUDE.md` · `.claude/**`)는 **되돌리지 않는다** — 이 브랜치에는 그 경로의 커밋이 없다
(`git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 빈 출력).

공유 파일 절차(커밋 해시별 hunk 역적용)는 해당 없다. 이 slice 가 만지는 파일에 다른 slice 의 줄이 없다 —
두 test 파일은 이 브랜치의 산출물 커밋 하나만 만졌고(병합은 그 둘을 건드리지 않았다), evidence 디렉터리는
이 slice 가 만들었다. main 이 그 사이 바꾼 경로와 이 slice 가 바꾼 경로의 **겹침은 0** 이다(`comm -12` 빈 출력).

예상 복구 시간: 두 명령, 1 분 미만. 되돌리면 구조 test 는 앞 판의 되풀이 읽기로 돌아간다(느려질 뿐,
재는 것은 그대로다 — 이 slice 는 술어를 바꾸지 않았다).

## 실측 (임시 clone, 실측 HEAD 에서 · `mktemp -d` + `git -C`)

| | 잰 것 | 결과 |
|---|---|---|
| ① | 두 명령의 종료 코드 | 둘 다 0 |
| ② | 상태 수 (`git status --porcelain` 의 첫 칸) | M 2 · D 3 |
| ③ | `git diff <새 원천> -- <in_scope 경로들>` | 빈 출력 |
| ④⑤⑥ | 되돌린 트리 == 새 원천 트리 | `git write-tree` 가 `<새 원천>^{tree}` 와 **같은 해시** |

④(compile) · ⑤(test) · ⑥(게이트)는 **트리 동일성으로 갈음한다** — 되돌린 트리가 복원 원천의 트리와 바이트
단위로 같고, 그 커밋은 main 이다. 「HEAD 가 초록이다」가 아니라 트리가 같다는 사실이 근거다.

②의 D 수는 evidence 파일이 늘면 함께 는다. 그러나 ④⑤⑥ 의 근거인 트리 동일성은 **뒤 커밋에서도 그대로**
성립한다 — 이 브랜치는 in_scope 밖을 한 번도 만지지 않으므로 어느 커밋에서 복원해도 결과 트리가 원천 트리다.
판정 SHA 의 clone 에서 위 ①② 를 돌린 뒤 `git write-tree` 한 번으로 다시 잰다.

## 실측의 유효성 (§4)

실측 자리는 **병합 커밋**이다 — main 병합이 마지막 산출물 커밋(`d31a7305c`) 뒤에 왔으므로, 되돌림이 적용될
트리는 병합 커밋의 트리다. 그 앞 커밋을 재면 main 변경이 없는 트리를 재게 된다.

되돌림 대상 경로에 대해 `git diff --name-only <실측 HEAD>..<판정 SHA> -- <복원 목록>` 은 비지 않는다 —
evidence 커밋이 실측 뒤에 오기 때문이다. **그 출력에 나오는 경로는 모두 복원 원천에 없는 신설 파일이므로
실측은 유효하다**(복원이 그 파일을 내용과 무관하게 지운다). 경로 열거와 경로별 원천 부재 확인
(`git cat-file -e <원천>:<경로>` 가 실패하는가)은 verifier 가 판정 SHA 에서 한다 — 여기 열거하면 이 문서
자신과 그 뒤 evidence 커밋이 목록에 들어가 자기 참조가 된다. 예외를 쓰므로 ②의 D 수도 판정 SHA 에서 다시
센다. 함께 `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인지 본다 — 이 술어는 §4 가 잡지 못하는
「실측 뒤의 병합」을 잡는다. 또 병합이 들어오면 실측 자리는 그 병합 커밋으로 옮기고 ①~⑥ 을 다시 낸다.
