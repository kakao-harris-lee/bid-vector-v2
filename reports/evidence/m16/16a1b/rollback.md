# M16 / 16A1b — 되돌림

실측 HEAD: `a8ebf2ff1` (문서·장부 일괄 뒤의 마지막 산출물 커밋 — 그 뒤 커밋은 evidence 뿐이다)
복원 원천(base): `ccc94276ce786659d59bd442d4af626bd5b4c08b`

**전제: 이 slice 는 아직 main 에 없다.** 그래서 복원 원천은 **착수 base** 다(병합한 main SHA 가 아니다 —
이 브랜치에 main 을 병합한 적이 없고, `git rev-list --merges <base>..HEAD` 가 빈 출력이다). **머지 뒤의
되돌림은 이 절차가 아니라 그 PR 의 머지 커밋 revert** 다 — 머지 순간 같은 복원은 아무것도 지우지 않으면서
exit 0 을 낸다(의미가 뒤집힌다).

## 운영에서 거동을 되돌리는 법 — 코드를 되돌리기 전에

**이 slice 가 운영에 더하는 거동은 전부 unit 의 `ExecStart` 한 줄에서 온다.** 저장소를 되돌리지 않고
끄는 길이 셋이다(정본은 `docs/runbook/m7-7f-production.md` §15.8).

| 끄는 것 | 방법 | 예상 복구 시간 |
|---|---|---|
| 상세 전 거르기(+ 선행 공고 목록) | `ExecStart` 에서 `--detail-prefilter` 를 지우고 `daemon-reload` | 다음 run 부터 — 분 단위 |
| 여러 주 순회 | `--deadline` 을 앞으로 당긴다(예 `01:30`) — 남은 몫이 그 창에 들지 않으면 둘째 주를 시작하지 않는다 | 같음 |
| 개찰 수집 전부 | `sudo systemctl disable --now bidvector-opening-collection.timer` | 즉시 |

거르기를 끄면 **걸렀던 공고를 다음 실행이 다시 부른다** — 건너뜀을 원장에 영속하지 않기 때문이다
(16A1 계약 갱신 ①). 표본·표본틀은 어느 쪽에서도 바뀌지 않는다.

## 복원 목록 — 기계 산출

목록은 손으로 쓰지 않는다. **라운드마다 이 절차를 다시 돌린다**(파일이 늘면 목록이 낡는 것이 이 결함의
실제 원인이다).

```bash
BASE=ccc94276ce786659d59bd442d4af626bd5b4c08b
git diff --name-status "$BASE"..HEAD
```

`A` = 삭제 대상(`--source` 에 없는 경로는 `git restore` 가 지운다 — 별도 `git rm` 이 필요 없다) ·
`M` = base 로 복원. **`git checkout <base> -- <경로>` 를 쓰지 않는다**(base 에 없는 경로마다 pathspec
오류로 exit 1 이고 아무것도 적용되지 않는다).

## 복원 명령 — in_scope 경로 한정, 개별 인자

범위 revert(`git revert <base>..HEAD`)를 쓰지 않는다. 이 range 의 하네스 레인 커밋까지 되돌린다.
(이 slice 의 하네스 레인 변경은 **없다** — `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가 빈
출력이다. 그래도 복원 범위를 in_scope 로 묶는 규율은 그대로다.)

```bash
BASE=ccc94276ce786659d59bd442d4af626bd5b4c08b
git restore --source="$BASE" --staged --worktree -- \
  tools/prod-opening-collection.sh \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  config/quality/award-method-prefilter.properties \
  config/quality/runbook-prod-path-lines.txt \
  config/quality/runbook-koneps-env-lines.txt \
  app/src/test/kotlin/bidvector/app/collection/AwardMethodPrefilterParityTest.kt \
  ml-engine/tests/evaluation/test_award_method_prefilter_parity.py \
  docs/runbook/m7-7f-production.md \
  docs/runbook/m6-6g-real-collection.md \
  docs/discovery/capability-map.md \
  milestone-16.md \
  reports/evidence/m16/16a1b
```

**경로는 개별 인자다** — 목록을 변수 하나에 담으면 pathspec 이 하나가 되어 아무것도 매치하지 않고
「결과 없음·exit 0」이 된다(더러운 트리와 구별되지 않는다).

**되돌리지 않는 것**: `CLAUDE.md` · `.claude/**`(하네스 경로 — 이 slice 는 건드리지 않았다) ·
`docs/discovery/commercialization-ux-review-2026-11-27.md`(다른 레인의 미추적 파일).

## 공유 파일 — 「내 표지 0 · 남의 표지 보존」

`docs/runbook/m7-7f-production.md` · `docs/runbook/m6-6g-real-collection.md` ·
`docs/discovery/capability-map.md` · `milestone-16.md` · `config/quality/*` 는 **다른 slice 도 만지는
파일**이다. 그러나 이 range 안에서 그 파일들을 만진 커밋은 **전부 이 slice 의 것**이다 — 확인:

```bash
git log --oneline "$BASE"..HEAD -- docs/runbook/m7-7f-production.md docs/runbook/m6-6g-real-collection.md \
  docs/discovery/capability-map.md milestone-16.md config/quality/
```

그래서 hunk 격리(`git diff <sha>~1..<sha> | git apply -R`)가 필요 없고 **base 로의 전체 복원이
남의 줄을 떨어뜨리지 않는다**(base 는 main 의 병합 커밋이고 그 위의 다른 slice 커밋이 이 브랜치에 없다).

완료 판정은 종료 코드가 아니라 **계수**다. 복원 뒤 둘을 **함께** 센다 — 하나만 재면 이 결함이 안 보인다.

| 표지 | 세는 명령 | 기대 | 실측 |
|---|---|---|---|
| **내 표지**(16A1b) | `command grep -c '16A1b' milestone-16.md docs/discovery/capability-map.md docs/runbook/m7-7f-production.md docs/runbook/m6-6g-real-collection.md` | 네 파일 모두 **0** | 네 파일 모두 **0**(복원 전에는 네 파일 모두 비어 있지 않다) |
| **남의 표지**(16A0 종결) | `command grep -c '16A0' milestone-16.md` | 복원 전과 **같다**(0 이 아니다) | 복원 전·후 **같다** |
| **남의 표지**(16A1 절) | `command grep -c '### 16A1 ' milestone-16.md` | 복원 전과 같다 | 복원 전·후 **같다** |
| **남의 표지**(§14·§15 본문) | `command grep -cE '^## 14\.|^## 15\.' docs/runbook/m7-7f-production.md` | 복원 전과 같다(절 자체는 16A 의 것이다) | 복원 전·후 **같다** |

16A verifier r3 **H2** 가 가른 자리가 이것이다 — 16A 의 복원 절차는 base 가 팀장의 16A0 종결 문단보다
이르러 그 문단을 조용히 걷었다. 이 slice 의 base(`ccc94276c`)는 그 문단보다 **뒤**라 같은 복원이 그것을
지우지 않는다. 그래도 위 표를 둔다 — 전제가 바뀌는 날(base 를 옮기거나 main 을 병합하는 날)에 그 사실이
계수로 드러나야 한다.

## 목록이 자기를 담지 않는다

이 파일을 쓰는 커밋은 **evidence 경로만** 만진다(공유 파일을 함께 만지지 않는다). 그래서 목록이 자기
커밋만큼 낡는 일이 없다 — 공유 파일을 만지는 문서 편집과 목록 갱신은 이미 다른 커밋이다.

## 실측 — 버릴 clone 에서 ①~⑥

실측은 **그 slice 의 마지막 산출물 커밋**에서 돌고, 그 SHA 를 이 문서 첫머리에 적는다. 앞 라운드의
실측을 옮기지 않는다.

버릴 clone(`git clone --no-hardlinks` · 실측 HEAD 체크아웃)에서 위 명령을 **그대로** 돌렸다.

| # | 재는 것 | 결과 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | **0** |
| ② | `git diff --name-status <base>..<실측 HEAD>` 의 A/M 수 | 복원 뒤 `git status --porcelain` 의 **D 수 = 그 A 수 · M 수 = 그 M 수**(수를 적지 않는 것은 라운드마다 신설 파일이 늘어 낡기 때문이다 — 등식은 늘어도 선다) |
| ③ | 복원 뒤 `git diff <base> -- <복원 경로들>` | **0 줄**(비어 있다) |
| ④⑤⑥ | 복원 트리의 compile·test·게이트 | **트리 동일성으로 갈음한다** — 복원 트리의 `git write-tree` 가 `git rev-parse <base>^{tree}` 와 **같은 해시**이고, 그 트리에서 `./gradlew --no-daemon --continue check`(`BUILD SUCCESSFUL` · 433 중 278 **실행**)와 `./tools/prod-guards-check.sh`(**exit 0 · 어긋남 0 · 통과 수가 16A 판 그대로** — 이 slice 가 더한 단언이 하나도 남지 않았다는 뜻이다)를 **직접 돌린 것**이 그 해시의 트리다. 갈음의 유일한 허용 근거가 트리 동일성이고(「HEAD 가 초록이다」도 `FROM-CACHE` 도 근거가 아니다) 여기서는 그 조건이 선다. 가드의 두 수는 손으로 적지 않는다(`commands.md` 의 두 실행 결과의 차가 이 slice 가 더한 수다) |

**가장 센 증인은 트리 동일성이다**: 복원 뒤 `git write-tree` 가 `git rev-parse <base>^{tree}` 와
**같은 해시**다. 즉 되돌린 트리는 base 의 트리와 **바이트로 같고**, 남은 차이는 추적되지 않는 파일뿐이다.
**라운드마다 다시 재는 것은 ①②③ 이다** — 산출물 커밋이 늘면 되돌릴 것이 늘기 때문이다. ④⑤⑥ 은
그 세 걸음이 **같은 해시의 트리**를 내는 한 다시 돌리지 않는다. 그 트리에서 `check` 와 가드를 **직접
돌린** 라운드가 있고(위 433 중 278 이 실제 실행이다), 트리가 바이트로 같으면 결과도 같다. 「HEAD 가
초록이다」는 갈음 근거가 아니고 Gradle 의 `FROM-CACHE` 도 실행의 증거가 아니다 — 갈음을 여는 것은
**트리 해시의 일치 하나뿐**이고, 그 일치가 깨지는 라운드에서는 ④⑤⑥ 을 다시 돌린다.

복원 트리에서 `ml-engine` 의 test 를 따로 돌리지 않은 사유는 **그 하위 트리가 base 의 것과 해시로
같다**는 것이다(전체 트리 동일성의 부분). 그 자리는 갈음이 허용되는 유일한 꼴이다.

## §4 술어 — 실측이 아직 유효한가

```bash
git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

첫 명령이 **빈 출력**이면 실측이 유효하다. 둘째도 빈 출력이어야 한다(실측 뒤에 병합이 있었으면 적용될
트리가 다르다).

**빈 출력이 아닐 때 유효로 읽는 예외는 하나뿐이다**: 나온 경로가 **전부 복원 원천(`base`)에 없는 신설
파일**일 때다. 복원이 그 파일을 내용과 무관하게 지우므로 그 사이의 편집이 되돌린 트리를 바꾸지 못한다.
이 slice 에서 그 자리에 올 수 있는 것은 **이 evidence 디렉터리의 파일들**뿐이다(실측 HEAD 뒤의 커밋은
evidence 만 만진다). 경로 열거와 경로별 원천 부재 확인(`git cat-file -e <base>:<경로>` 가 실패)은
**verifier 가 판정 SHA 에서** 한다 — 여기 열거하면 그 목록에 이 파일 자신이 들어가 자기 참조가 된다.
그 예외를 쓸 때 ③ 의 **D 수는 판정 SHA 에서 다시 센다**(그 사이 신설 파일이 늘면 D 가 그만큼 달라진다).
