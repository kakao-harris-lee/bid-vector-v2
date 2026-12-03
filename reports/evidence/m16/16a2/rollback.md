# M16 / 16A2 — 되돌림

실측 HEAD: `10d9572546334f12e934fd0ab434ec5176df57df`(17B main 병합 커밋 — 그 뒤 커밋은 evidence 뿐이다)
**복원 원천: `9f154069d5338d1af4c175a90323a6d725cbb491`**(이 브랜치가 **마지막으로** 병합한 main 커밋 —
PR #228/17B 의 머지 커밋이다. 앞 라운드의 `9099ab64d`(#230)를 이 SHA 로 **옮겼다**)

**원천을 base 에서 그 SHA 로 바꿨다.** 이 브랜치는 PR #230 머지 뒤 main 을 병합했고, 공유 파일을 **착수
base** 로 되돌리면 그 사이 main 에 들어온 남의 줄을 함께 걷는다. 원천은 **고정 SHA** 로 적는다 —
`origin/main` 은 움직이므로 쓰지 않는다. **전제는 둘이고 둘 다 쟀다.**

- **그 SHA 에 이 slice 가 없다** — `git merge-base --is-ancestor <첫 산출물 커밋> 9099ab64d` 가 **거짓**이다.
- **셋째 단언: 복원 대상 blob 이 앞 원천(`9099ab64d`)과 새 원천(`9f154069d`)에서 같은가** — 여덟 수정
  경로 가운데 **여섯은 같고 둘은 다르다**: `docs/runbook/m7-7f-production.md` ·
  `docs/discovery/capability-map.md` 를 17B 가 함께 만졌다. **다르므로 계수를 새 원천 기준으로 다시
  쟀다**(그 규율의 요구 그대로). 두 신설 경로(`tools/prod-award-collection.sh` ·
  `reports/evidence/m16/16a2`)는 양쪽에 모두 없다.
- **남의 표지가 보존된다는 것을 그 둘에서 직접 쟀다** — 복원 전·후로 17B 표지가 runbook **10**,
  capability-map **6** 으로 **같다**(앞 원천으로 되돌렸다면 그 줄들이 함께 걷혔을 자리다).

**머지 뒤의 되돌림은 이 절차가 아니라 그 PR 의 머지 커밋 revert** 다 — 머지 순간 같은 복원은 아무것도
지우지 않으면서 exit 0 을 낸다(의미가 뒤집힌다).

## 운영에서 거동을 되돌리는 법 — 코드를 되돌리기 전에

**이 slice 가 운영에 더하는 거동은 전부 새 unit 하나에서 온다.** 저장소를 되돌리지 않고 끄는 길이 둘이다
(정본은 `docs/runbook/m7-7f-production.md` §16.7).

| 끄는 것 | 방법 | 예상 복구 시간 |
|---|---|---|
| 낙찰 수집 주기 | `sudo systemctl disable --now bidvector-award-collection.timer` | 즉시 |
| **재승격 주기**(수정 라운드 1) | `sudo systemctl disable --now bidvector-opening-repromote.timer` | 즉시 — **평시 승격은 그대로 돈다**(두 unit 이 독립이고 평시 갈래의 줄이 바뀌지 않았다) |
| 재승격 갈래만 끄고 unit 은 남기기 | 그 `ExecStart` 에서 `--repromote` 와 `--award-cover-weeks` 를 지우면 그 순간부터 **평시 갈래**다(argv 가 §15.3 의 것과 같아진다) | 다음 run 부터 |
| 그 러너 자체 | 래퍼를 돌리지 않는 것이 곧 그것이다 — `bidvector.award-collection.mode` 는 래퍼만 준다 | 즉시 |

**끄면 잃는 것은 낙찰 **원문**의 그 뒤 적재뿐이다.** 적재된 원문도, 개찰 갈래의 표본·표식·진도도 바뀌지
않는다 — 이 래퍼는 `<root>/opening/` 을 **읽기만** 하고(가드가 그 자리의 지문을 run 앞뒤로 맞댄다)
canonical 에는 쓰지 않는다(승격이 그 일을 하고 이 slice 는 승격을 건드리지 않았다). 이미 적재된 원문을
지우는 절차는 `docs/runbook/m9-award-collection.md` §6 이다(원문 표는 append-only 라 운영자 승인과 별도
절차다 — 이 slice 의 rollback 범위 밖).

**`/etc` 와 systemd 는 이 slice 가 만지지 않았다** — unit 문면은 runbook 의 **문서**이고 설치는 운영자다.
그래서 반입 전 되돌림은 저장소 쪽만 보면 된다.

## 복원 목록 — 기계 산출

목록은 손으로 쓰지 않는다. **라운드마다 이 절차를 다시 돌린다**(파일이 늘면 목록이 낡는 것이 이 결함의
실제 원인이다).

```bash
SRC=9099ab64dc1d61c6701bd98493b7756f501cca8d
git diff --name-status "$SRC"..HEAD
```

`A` = 삭제 대상(`--source` 에 없는 경로는 `git restore` 가 지운다 — 별도 `git rm` 이 필요 없다) ·
`M` = base 로 복원. **`git checkout <base> -- <경로>` 를 쓰지 않는다**(base 에 없는 경로마다 pathspec
오류로 exit 1 이고 아무것도 적용되지 않는다).

**그 목록이 in_scope 안인가도 기계로 센다** — 수정 라운드가 만드는 새 파일이 계약 밖으로 새는 자리다.

```bash
git diff --name-only "$SRC"..HEAD | LC_ALL=C sort > changed.txt
# scope.md 의 in_scope 접두 집합과 대조해 in_scope 밖 경로를 센다
```

- 실측: **in_scope 밖 경로 0**.

## 복원 명령 — in_scope 경로 한정, 개별 인자

범위 revert(`git revert <base>..HEAD`)를 쓰지 않는다. 이 range 의 하네스 레인 커밋까지 되돌린다.
(이 slice 의 하네스 레인 변경은 **없다** — `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가 빈
출력이다. 그래도 복원 범위를 in_scope 로 묶는 규율은 그대로다.)

```bash
SRC=9099ab64dc1d61c6701bd98493b7756f501cca8d
git restore --source="$SRC" --staged --worktree -- \
  config/quality/runbook-koneps-env-lines.txt \
  config/quality/runbook-prod-path-lines.txt \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  milestone-16.md \
  reports/evidence/m16/16a2 \
  tools/prod-award-collection.sh \
  tools/prod-guards-check.sh \
  tools/prod-opening-promote.sh \
  adapters/src/test/kotlin/bidvector/adapters/persistence/OpeningPromotionRepositoryTest.kt
```

**그 test 파일은 승인 전 일괄 정리가 더한 경로다**(계약 갱신 ② — verifier r2 R2-3). 복원은 그 파일을
원천 판으로 되돌려 재승격 회귀 test 둘을 걷는다 — `adapters/src/main` 은 **무변경**이라 되돌릴 것이 없다.

**`tools/prod-opening-promote.sh` 는 수정 라운드 1 이 더한 경로다**(계약 갱신 ① — verifier F-1). 복원은
그 파일을 **원천 판으로** 되돌리므로 재승격 갈래가 통째로 없어지고 평시 승격은 그대로 남는다 — 평시 줄을
한 글자도 바꾸지 않은 것이 그 복원을 안전하게 만든다(복원 뒤 그 파일의 blob 이 원천과 같다).

**경로는 개별 인자다** — 목록을 변수 하나에 담으면 pathspec 이 하나가 되어 아무것도 매치하지 않고
「결과 없음·exit 0」이 된다(더러운 트리와 구별되지 않는다).

**되돌리지 않는 것**: `CLAUDE.md` · `.claude/**`(하네스 경로 — 이 slice 는 건드리지 않았다) ·
`tools/prod-opening-*.sh`·`tools/prod-env.sh`·`tools/policy-file.sh`·`tools/duplication-ratchet.py`·`app/**`
(이 slice 가 **변경 0** 이다 — 뒤의 둘은 병합이 들여온 남의 신설 파일이고, 복원 목록에 넣으면 그 PR 의
산출물을 지운다).

## 공유 파일 — 「내 표지 0 · 남의 표지 보존」

`docs/runbook/m7-7f-production.md` · `docs/discovery/capability-map.md` · `milestone-16.md` ·
`config/quality/*` · `tools/prod-guards-check.sh` · `tools/prod-opening-promote.sh` 는 **다른 slice 도
만지는 파일**이다. 그러나 이 range
안에서 그 파일들을 만진 커밋은 **전부 이 slice 의 것**이다 — 확인:

```bash
git log --oneline "$SRC"..HEAD -- docs/runbook/m7-7f-production.md docs/discovery/capability-map.md \
  milestone-16.md config/quality/ tools/prod-guards-check.sh tools/prod-opening-promote.sh
```

그래서 hunk 격리(`git diff <sha>~1..<sha> | git apply -R`)가 필요 없고 **원천으로의 전체 복원이 남의
줄을 떨어뜨리지 않는다**(원천은 main 의 병합 커밋이고 그 위의 다른 slice 커밋이 이 브랜치에 없다).
**병합 커밋의 충돌 해소 줄도 없다** — 이 병합은 충돌 0 이었다.

완료 판정은 종료 코드가 아니라 **계수**다. 복원 뒤 둘을 **함께** 센다 — 하나만 재면 이 결함이 안 보인다.
**표지는 어휘 grep 이 아니라 항목 집합으로 센다**(상류가 그 이름을 채택하면 어휘 grep 이 조용히 공허해진다).

| 표지 | 세는 것 | 기대 |
|---|---|---|
| **내 표지** | 새 절·새 행·새 등재본 줄의 **항목 집합** — runbook 의 `^## 16\.`·`^### 16\.9 ` 절 · OPEN 표의 `OPEN-16A2-*` 행 · 등재본 둘의 `prod-award-collection` 줄과 `--repromote` 줄 · milestone 의 `^### 16A2 ` 절 · 가드의 `낙찰수집`·`재승격` 단언 · 승격 래퍼의 `--repromote` 가지 · test 의 `VR16A2` 넷 | 복원 뒤 **전부 0**(복원 전에는 전부 0 이 아니다) |
| **남의 표지** | runbook 의 `^## (8|14|15)\.` 절 수 · milestone 의 `^### 16A1b ` · OPEN 표의 `OPEN-16A1B-*` 행 수 · 등재본 둘의 **`prod-opening`·`prod-collection` 줄 수** | 복원 전·후 **같다** |

**등재본의 「데이터 줄 수」는 남의 표지가 아니다**(실측에서 바로잡았다). 그 수는 복원에서 **내가 더한
줄만큼** 줄어든다 — 그러니 그것은 내 표지이고, 남의 표지로 쓰면 「줄었다」가 거짓 빨강이 된다.
남의 표지로 쓸 수 있는 것은 **다른 래퍼를 가리키는 줄 수**다(위 표의 마지막 칸).

## 목록이 자기를 담지 않는다

이 파일을 쓰는 커밋은 **evidence 경로만** 만진다(공유 파일을 함께 만지지 않는다). 그래서 목록이 자기
커밋만큼 낡는 일이 없다 — 공유 파일을 만지는 문서 편집과 목록 갱신은 이미 다른 커밋이다.

## 실측 — 버릴 clone 에서

실측은 **그 slice 의 마지막 산출물 커밋**에서 돌고, 그 SHA 를 이 문서 첫머리에 적는다. 앞 라운드의
실측을 옮기지 않는다. 버릴 clone(`git clone --no-hardlinks` · 실측 HEAD 를 detach 체크아웃)에서 위 복원
명령을 **그대로** 돌렸다.

| # | 재는 것 | 결과 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | **0** |
| ② | `git diff --name-status <원천>..<실측 HEAD>` 의 A/M 수 | 복원 뒤 `git status --porcelain` 의 **D 수 = 그 A 수 · M 수 = 그 M 수**(수를 적지 않는 것은 라운드마다 신설 파일이 늘어 낡기 때문이다 — 등식은 늘어도 선다) |
| ③ | 복원 뒤 `git diff <원천> -- <복원 경로들>` | **0 줄**(비어 있다) |
| ④⑤⑥ | 복원 트리의 compile·test·게이트 | **트리 동일성으로 갈음한다**(17B 병합 뒤 다시 쟀다 — `D 4 · M 8` 이고 복원 트리가 새 원천의 트리 `0d0704c77` 과 **같은 해시**다) — 복원 뒤 `git add -A && git write-tree` 가 `git rev-parse <원천>^{tree}` 와 **같은 해시**다. 즉 되돌린 트리는 병합된 main 의 트리와 **바이트로 같고**, 남은 차이는 추적되지 않는 파일뿐이다. 그 SHA 는 PR #230 의 머지 커밋이고 그 트리에서 CI 가 초록이었다. 갈음의 유일한 허용 근거가 트리 동일성이고(「HEAD 가 초록이다」도 Gradle 의 `FROM-CACHE` 도 근거가 아니다) 여기서는 그 조건이 선다 |

**가장 센 증인은 트리 동일성이다.** **라운드마다 다시 재는 것은 ①②③ 이다** — 산출물 커밋이 늘면
되돌릴 것이 늘기 때문이다. ④⑤⑥ 은 그 세 걸음이 **같은 해시의 트리**를 내는 한 다시 돌리지 않고,
그 일치가 깨지는 라운드에서는 다시 돌린다.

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
evidence 만 만진다 — `reports/evidence/m16/16a2/` 는 복원 원천에 **디렉터리 자체가 없다**). 경로 열거와
경로별 원천 부재 확인(`git cat-file -e <base>:<경로>` 가 실패)은 **verifier 가 판정 SHA 에서** 한다 —
여기 열거하면 그 목록에 이 파일 자신이 들어가 자기 참조가 된다. 그 예외를 쓸 때 ② 의 **D 수는 판정
SHA 에서 다시 센다**(그 사이 신설 파일이 늘면 D 가 그만큼 달라진다).
