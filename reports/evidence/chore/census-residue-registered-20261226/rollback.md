실측 HEAD: 7ceabdb410f3c94bd241d41e14a90cef7d00e9b9

# chore/census-residue-registered-20261226 — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 목록은 기계 산출이고 라운드마다 다시
산출한다(파일이 늘면 이 절차를 처음부터 다시 돌린다).

## 자리와 전제

- **실측 HEAD**: 위 첫 줄 — 이 브랜치가 **main 을 병합한 커밋**(부모 둘 — 이 slice 의 계약 갱신 커밋과
  main 의 `58cf36f3c…`)이다. 앞 라운드의 자리는 마지막 산출물 커밋이었으나 그 뒤에 병합이 왔으므로
  자리를 옮겨 **거기서 다시 쟀다**(앞 라운드의 수를 옮기지 않았다). 뒤에 병합을 **더 두지 않는다**.
- **대조하는 것**은 실측 HEAD 와 판정 SHA 가 같은가가 아니라 **그 사이에 되돌림 대상이 움직였는가**이고,
  움직이는 경로는 **전부 이 slice 의 evidence 디렉터리 아래**다. 원천에 그 디렉터리는 없으므로(단언 ②)
  움직인 경로는 **원천에 없는 신설 파일**이다 — 2026-11-11 의 유일한 예외. 전칭식만 여기 적고, 열거와
  원천 부재 확인은 verifier 가 한다.
- **복원 원천은 옮겼다**: 착수 base 가 아니라 **병합된 main 커밋 `58cf36f3cd986561fb3f71fd01b5c4cfbbbbfe1a`**
  (고정 SHA — 움직이는 `origin/main` 이 아니다). 원천을 옮겼으므로 **셋째 단언**을 쟀다(아래).
- **전제: 이 slice 는 아직 main 에 없다.** 머지 **뒤**의 되돌림은 이 복원이 아니라 그 PR 의 머지 커밋
  revert 다 — 같은 복원은 머지 순간 아무것도 지우지 않으면서 exit 0 을 낸다.
- 하네스 레인(`CLAUDE.md`·`.claude/**`) 변경은 **되돌리지 않는다** — 병합 뒤에 다시 세도 이 range 에
  **없다**(원천에서 HEAD 까지 커밋 0).

### 단언 셋

```
$ git merge-base --is-ancestor 58cf36f3c… HEAD                              → exit 0
$ git merge-base --is-ancestor <이 slice 의 첫 산출물 커밋> 58cf36f3c…        → exit 1 (포함하지 않는다)
$ git ls-tree -r --name-only 58cf36f3c… -- <이 slice 의 evidence 디렉터리> | grep -c ''   → 0
$ <복원 대상 M · D 경로마다> git rev-parse -q --verify <착수 base>:<경로> 와 58cf36f3c…:<경로> 비교
                                                                            → 다른 줄 0
```

① 원천이 HEAD 의 조상이다. ② 원천에 이 slice 의 첫 산출물 커밋이 없고 산출물 파일도 없다 — main 의
끝이라 남의 줄을 떨어뜨릴 수 없다. ③ 복원 대상 세 경로의 blob 이 **착수 base 와 새 원천에서 같다** —
원천을 옮겨도 되돌아가는 내용이 바뀌지 않았다는 뜻이고, 그래서 아래 계수를 새 원천 기준으로 다시 세는
것으로 충분하다.

공유 파일(모듈 build script · 게이트 등재 목록)은 이 slice 가 **하나도 만지지 않았다** — 되돌릴 목록
여섯이 전부 이 slice 의 파일이다(아래 ②b). 그래서 경로 단위 복원이 남의 줄을 떨어뜨리지 않고, 커밋
해시 hunk 격리가 필요 없다. 병합이 가져온 main 쪽 파일은 복원 목록 **밖**이라 그대로 남는다(아래 남의
표지).

## 되돌리는 명령

```
git restore --source=58cf36f3cd986561fb3f71fd01b5c4cfbbbbfe1a --staged --worktree -- \
  tools/census/recollection-residue-origin-census.sql \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RecollectionResidueOriginCensusTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RecollectionResidueOriginCensusSupport.kt \
  reports/evidence/chore/census-residue-registered-20261226/
```

경로는 **개별 인자**다(하나로 묶지 않는다). 원천에 없는 신설 파일은 `--worktree` 가 스스로 지우므로
`git rm` 이 따로 필요 없다. 복원 뒤 그 경로 아래 추적되지 않은 잔여가 남으면
`git status --porcelain -- <같은 경로들>` 의 `??` 줄을 먼저 보고 `git clean -fd -- <같은 경로들>` 을
쓴다 — 이번 실측에서 그 줄은 복원 **전·후 모두 0** 이었다.

운영에는 아무것도 배선되지 않는다 — 이 slice 는 `*/src/main/**` 을 한 줄도 만지지 않았고 질의는
**사람이 손으로 돌리는 읽기 전용 파일**이다. 그래서 「끄는 길」은 그 파일을 돌리지 않는 것이고,
되돌리지 않고 **축 둘만 끄는 길은 없다**(그 축을 내는 절을 지우는 것이 곧 이 복원이다).

## 실측 — 버릴 clone 에서 (①~⑥)

실측은 위 **실측 HEAD** 에서 돌았다. 모든 git 명령에 `git -C <clone>` 를 썼다(cd 로 들어가면 clone
실패 뒤 판정 worktree 에서 복원이 도는 사고가 있다). clone 은 scratchpad 아래에 만들었다.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록(기계 산출 · 양끝을 함께 옮겼다) | **6 줄** — 신설 `A` **3** · 수정 `M` **3** · 삭제 `D` **0** |
| ②b 목록 ↔ in_scope | 전수 diff 에서 in_scope 를 뺀 나머지 **0 줄**(`comm -23`) |
| ① 복원 명령 | exit **0** |
| ①b 복원 전·후 추적되지 않은 잔여 | `??` **0 줄** · **0 줄** |
| ② 되돌린 집합 | `D` **3** · `M` **3** — 앞의 `A` 3 · `M` 3 과 짝이 맞는다 |
| ③ 복원 뒤 원천과의 diff | **0 줄** |
| ④⑤⑥ **트리 동일성으로 갈음** | 되돌린 트리 `git write-tree` = `c0712c6d61585212ce20fdfd9664cd57ec079770` · `git rev-parse 58cf36f3c…^{tree}` = **같은 해시**. 트리가 그 SHA 와 한 글자도 다르지 않으므로 컴파일·test·게이트의 증인은 **그 SHA 의 main `ci` run** 이다 — 2026-12-26 09:10 KST 관측으로 `ci` **진행 중**(`in_progress`) · `vuln-scan` **success** 이고, 끝난 결과는 **머지 전에 팀장이 확인한다**. 앞 라운드에 실제로 돌린 ④⑤⑥(컴파일 exit 0 · `:adapters:test` 1,809 · 게이트 exit 0)도 산출물이 병합 앞뒤로 한 글자도 바뀌지 않았으므로 그대로 서지만, **이 라운드의 증인은 트리 동일성과 그 run** 이다 |
| 내 표지 | **0** — 이 slice 의 네 이름(축 이름 · 새 CTE 이름 · 하네스 상수 이름 · 이 디렉터리 이름)을 담은 파일이 트리 전체에서 0(실측 HEAD 에서는 **4**) |
| 남의 표지 | **남는다** — 질의의 ⓐ ~ ⓖ 절 표지 **10 / 10**(서로 다른 이름 열) · `tools/census` 의 질의 **17**(줄지 않았다) · `reports/evidence/chore` 아래 형제 디렉터리 **30**(실측 HEAD 의 31 에서 내 하나만 빠진 수) · 병합이 가져온 main 쪽 파일은 원천과 **0 줄 차이**(복원이 건드리지 않았다) |
