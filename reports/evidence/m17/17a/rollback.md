# M17 / 17A — 되돌림

복원 원천: `a59114d35e3cfd805f5a6d966f987fc371810755` (착수 base = main, PR #222 머지 커밋)
실측 HEAD: `2bbcfffd958806b4450ce09b7ef538ba180dffc3`  ← 마지막 산출물 커밋(evidence 커밋은 그 뒤에 온다)

원천이 **착수 base 그대로**다 — 이 레인은 수정 라운드에서도 main 을 들이지 않았고
`git rev-list --merges <base>..HEAD` 가 빈 출력이다. 그래서 「공유 파일을 병합된 main 커밋에서
복원한다」는 갈래가 서지 않고, 셋째 단언(복원 대상 blob 이 base 와 새 원천에서 같은가)도 해당
없다. 원천에 이 slice 가 **없다**는 것은 ⓪ 로 실측했다. 머지 뒤에 되돌릴 일이 생기면 이 절차가
아니라 **PR revert** 다.

## 코드

```
git restore --source=a59114d35e3cfd805f5a6d966f987fc371810755 --staged --worktree -- \
  web/src/display/ \
  web/src/screens/ \
  web/scripts/ \
  web/e2e/ \
  docs/usecase/ \
  reports/evidence/m17/17a/
```

경로는 **개별 인자**다(묶은 glob 금지). range revert 가 아닌 이유: 이 slice 의 커밋 집합은 range 가
아니라 in_scope 경로의 변경이다. `web/scripts/` 는 **계약 갱신 ①** 이 들였다(옛 문구 회귀 게이트의
소스 층). 계약의 in_scope 가운데 `web/config/` 자리는 **이 slice 가 건드리지 않았다** — 새 test
파일을 만들지 않았고(등록부에 이미 있는 게이트 test 들을 늘렸다) 그래서 복원 목록에도 없다.

**되돌림 목록은 기계가 낸다** — 라운드마다 다시 산출한다:

```
git diff --name-status a59114d35e3cfd805f5a6d966f987fc371810755..<HEAD> -- <위 경로들>
```

## 실측 (버릴 clone, 실측 HEAD)

| 축 | 결과 |
|---|---|
| ⓪ 원천 전제 | 첫 산출물 커밋이 원천의 조상이 **아니다**(`merge-base --is-ancestor` 거짓) · `base..HEAD` 병합 커밋 **0** |
| ① 되돌림 대상 계수 | 전체 **36** · A 4 · M 32 · D 0 |
| ② `git restore` 종료 코드 | **0** |
| ③ 신설 파일 잔존 | 복원 뒤 미추적 **0 건**(저장소 전체에서도 0) — `--staged --worktree` 가 그 경로를 원천과 같게 만들어 신설 넷(`display/featureNames.ts` · 이 디렉터리의 md 셋)이 함께 사라진다. `git clean` 이 지울 것이 남지 않는다 |
| ④ 트리 동일성 | 복원 뒤 **저장소 전체**가 원천과 바이트로 같다(`git diff --name-only <원천>` 0 건) — in_scope 밖 변경이 0 이라 부분 복원이 곧 전체 동일성이다 |
| ⑤ 내 표지 0 | `featureNames` · `GROUNDS_CHECK_NAME` · `GROUNDS_CHECKED_STATE_NAME` · `GROUNDS_CHECKED_COMMAND_NAME` · `RETIRED_COPY` · `retiredDeclarationElementsOf` · `자격·하한 근거` · `근거 확인함` · `데이터 범위` · `eligible-count` · `floor-position-median` → 전부 **0 파일** |
| ⑥ 남의 표지 보존 | 옛 문구가 base 꼴로 돌아왔다(`투찰가 요청` 12 · `투찰가 받음` 5 · `투찰했나요` 2 · `중앙값` 1 파일) · 캡처 PNG **16** 장 · `web/config/gate-tests.txt` 등재 **76** 줄 · `web/src/display/*.ts` **32** 개 · `web/scripts` **59** 개 · `COPY_FORBIDDEN_SHAPES` 적중 3. 음성으로 `가운뎃값` **0 파일**(그 낱말은 base 에 없다) |

① 이 37 에서 **36** 으로 줄었다 — `b-notices-desktop.png` 가 base 와 **바이트까지 같은 값으로**
다시 촬영됐다(앞 라운드의 3 바이트 차이는 안티에일리어싱 잡음이었다).

⑤ 와 ⑥ 이 **짝**이다 — 「내 표지가 사라졌는가」만 세면 너무 많이 지운 복원도 0 을 낸다. ⑥ 은 같은
명령으로 **남아야 할 것의 수**를 센다(복원 전 display 모듈은 33 개, 복원 뒤 32 개 — 그 하나가 내
신설 파일이다. `web/scripts` 는 59 개로 **변하지 않는다** — 이 slice 는 그 디렉터리에 파일을 더하지
않고 있던 게이트 하나를 넓혔으므로, 그 축의 복원은 수가 아니라 ④ 의 트리 동일성이 든다).

**④⑤⑥ 가 compile·test·게이트 재실행을 갈음한다** — 갈음의 근거는 「HEAD 가 초록이었다」가 아니라
**트리 동일성**이다(`evidence-pack` rollback 절). 이 slice 는 in_scope 밖을 한 줄도 만지지 않아
복원 뒤 트리가 **원천과 통째로 같고**, 그 원천은 머지된 main 이다.

**실측 HEAD 와 판정 SHA 사이에 되돌림 대상이 움직였는가**는 verifier 가 이 식으로 본다 —
`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>`. 그 출력에 남는 것은 **원천에 없는
신설 파일**(이 디렉터리의 evidence 파일들)뿐이다 — 그 전칭식만 여기 적고, 열거와 원천 부재 확인은
verifier 가 한다. 그 밖의 경로가 한 줄이라도 나오면 이 실측은 미검증이다.
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력이어야 한다.

## clean-tree

`git status --porcelain -- <위 경로 개별 인자>` 가 빈 출력이고, **양성 대조 1 회**로 그 술어가 실제로
말을 하는지 봤다: 추적 파일 하나에 한 바이트를 더해 ` M` 한 줄을 받고 `truncate` 로 그 한 바이트만
도로 잘라 다시 빈 출력을 받았다(비파괴 절삭 — `git checkout --` 는 쓰지 않는다. 미커밋 산출물을
함께 지우는 선례가 이 저장소에 있다).
