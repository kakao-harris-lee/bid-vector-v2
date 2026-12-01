# M16 / 16A1b — 실행 명령과 종료 코드

출력 전문은 붙이지 않는다(감사자는 명령을 다시 돌린다). 핵심 결과는 한 줄이다.
**마지막 HEAD 의 게이트 결과 정본은 이 파일이 아니라 verifier 리포트와 PR 조치 코멘트다** — evidence 는
자기 마지막 커밋의 post-state 를 담을 수 없다(그 줄을 적으려면 커밋이 하나 더 필요하고 그 커밋이 다시
같은 줄을 요구한다). 아래 표는 **마지막 산출물 커밋 `152bbedd5`** 까지를 담는다.

`differential.json` · `golden-manifest.json` — **N/A**. 이 slice 는 fixture 를 하나도 바꾸지 않고
(`fixtures/**` 무변경) Python/V2 거동 차이를 판정하지 않는다. 바꾼 검증 입력은
`config/quality/award-method-corpus.tsv` 의 **핀**뿐이고, 그 핀의 산출 명령과 입력 꼴은 짝 파일
(`config/quality/award-method-prefilter.properties`)의 주석이 든다.

---

## 착수 조사 (구현 전)

- cmd: `bash flocktest.sh`(scratchpad — 부모가 쥔 잠금에 자식이 **새 fd** 로 `flock -n`)
- exit: 0
- 핵심 결과: 새 fd 는 경합 코드, 상속 fd 는 0 — 공고 래퍼를 자식으로 부르면 미룸(4)이다.

- cmd: `find ~/.local/bid-vector-run-state -name attempts.jsonl -printf '%m %u:%g %s %p\n'`
- exit: 0
- 핵심 결과: 로컬 6G 원장이 `644` 다(`FileChannel.open(CREATE,…)` 은 0666 & ~umask).

## corpus 핀 — 값 산출 (손으로 적지 않는다)

- cmd: `command grep -vE '^#|^[[:space:]]*$' config/quality/award-method-corpus.tsv | cut -f1 | sed 's/^.//; s/.$//' | command grep -c ''`
- exit: 0
- 핵심 결과: 이 출력이 `award-method-corpus.rows` 다.

- cmd: 같은 파이프에 `| sha256sum`
- exit: 0
- 핵심 결과: 이 출력이 `award-method-corpus.names-sha256` 이다(앞뒤 공백이 있는 이름 둘이 보존된다).

## 가드 — RED 먼저

- cmd: `./tools/prod-guards-check.sh` (단언만 쓰고 래퍼는 그대로 — **RED**)
- exit: 1
- 핵심 결과: 어긋남 다수 + `--deadline` 미지원으로 `-e` 집합 추출 파이프라인이 끊겨 중단 — 기대 거동이
  아직 구현되지 않았다는 것을 실행으로 확인했다.

- cmd: `./tools/prod-guards-check.sh` (래퍼 구현 뒤)
- exit: 0
- 핵심 결과: 통과 974 · 어긋남 0(앞 판 828 에 신설 146).

## 변이 — corpus 핀이 F-9 를 닫는가 (바꿔치우기 · **커밋 뒤**)

되돌림은 사본 복사다 — `git checkout --` 을 쓰지 않는다(같은 파일의 미커밋 편집을 함께 지운다).

- cmd: `cd ml-engine && uv run --no-sync python -m pytest tests/evaluation/test_award_method_prefilter_parity.py -q` (통제군)
- exit: 0
- 핵심 결과: 11 passed(앞 판 10 에 핀 test 하나).

- cmd: 같은 명령 — 변이 **C2**(corpus 를 「다섯 답」을 처음 밟는 최소 행으로 축소 · `git diff --numstat` `0 192`)
- exit: 1
- 핵심 결과: 핀 test 가 붉다 — **앞 판에서는 같은 축소가 전부 초록이었다**(16A1 vr r2 F-9).

- cmd: 같은 명령 — 변이 **C5**(이름 **하나**만 변형 · 사유 열 불변 · `numstat` `1 1`)
- exit: 1
- 핵심 결과: 다이제스트 단언이 붉다 — 핀이 행 수뿐 아니라 **내용**을 든다.

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :app:test --tests 'bidvector.app.collection.AwardMethodPrefilterParityTest' --rerun` — 변이 **C2**
- exit: 1
- 핵심 결과: `corpus 의 행 수와 이름 다이제스트가 핀과 같다` FAILED(XML `failures="1"`). `--rerun` 이라
  cache 적중이 아니라 실제 실행이다.

- cmd: 같은 명령 — 복원 뒤 통제군
- exit: 0
- 핵심 결과: XML `tests="10" skipped="0" failures="0" errors="0"`.

## acceptance (계약의 명령 그대로 · 판정 자리 `152bbedd5`)

- cmd: `./tools/prod-guards-check.sh`
- exit: 0
- 핵심 결과: 통과 974 · 어긋남 0.

- cmd: `bash -n tools/prod-opening-collection.sh tools/prod-collection.sh tools/prod-env.sh tools/prod-guards-check.sh`
- exit: 0
- 핵심 결과: 통과.

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon :app:test --tests …ParityTest --tests …OpeningPrefilterE2ETest --tests …OpeningCollectionE2ETest` (전건 **앞**의 표적)
- exit: 0
- 핵심 결과: XML 로 10·0 / 5·0 / 5·0.

- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon --continue check` (CI `check` job)
- exit: 0
- 핵심 결과: `BUILD SUCCESSFUL in 37m 21s` · 424 actionable tasks(54 executed) · 로그의 `FAILED` 0.

- cmd: `~/.local/bin/bv-build.sh ./tools/one-command-check.sh` (CI `ml-engine` job 전 단계 + `web` job 전 단계 + Kotlin 전건)
- exit: 0
- 핵심 결과: `OCC_RC=0` · 단계 표지 27 · ml-engine pytest 1762 passed · vitest 2094 passed ·
  셸 스모크 39(flaky 0 · spec 4/4) · 여정 33(flaky 0 · 건너뜀 0 · spec 10/10).

ml-engine job 의 명령을 따로 돌리지 않은 사유: 위 OCC 가 그 job 의 S-1~S-12 를 **같은 명령으로** 전부
돈다(단계 목록이 로그에 있다). 첫 OCC 실행이 `ruff` 에서 붉었고(`Found 1 error`) 그 수정이
`152bbedd5` 다 — **Kotlin `check` 와 표적 pytest 로는 보이지 않는 축**이다(두 job 의 소스가 겹치지
않는다고 워크플로가 선언한다).

## 비밀값 스캔

- cmd: `grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들> reports/evidence/m16/16a1b/`
- exit: 0(매치 있음 — 전부 **base 에 이미 있던 줄**이다)
- 핵심 결과: 매치한 줄은 이 slice 가 더한 것이 아니고, 그 줄들은 base 의 baseline 이 이미 든다
  (전건 `check` 의 그 게이트가 초록인 것이 증인이다).

- cmd: 같은 패턴 파일로 **이 slice 가 더한 줄만** 스캔(`git diff <base>..HEAD` 의 `+` 줄)
- exit: 1
- 핵심 결과: 더한 줄 1441 에서 매치 **0**. Telegram id·사업자 정보는 패턴으로 못 잡으므로 육안 확인을
  병기한다 — 이 slice 의 산출물은 셸·문서·properties·test 이고 운영 값은 한 자리도 들어가지 않는다
  (값은 `/etc` 의 env 파일에 있고 이 slice 는 그 파일을 읽지 않았다).

## clean-tree

- cmd: `git status --porcelain -- <in_scope 경로 개별 인자>` (evidence 커밋 `274e89b44` 뒤)
- exit: 0
- 핵심 결과: **빈 출력**. 경로는 개별 인자로 넘겼다 — 목록을 변수 하나에 담으면 pathspec 이 하나가 되어
  아무것도 매치하지 않고 「결과 없음·exit 0」이 된다(더러운 트리와 구별되지 않는다).

- cmd: 양성 대조 — in_scope 파일 하나(`config/quality/award-method-prefilter.properties`)에 주석 한 줄을
  더하고 같은 명령을 돌린 뒤 `head -n <원래 줄 수>` 로 절삭
- exit: 0
- 핵심 결과: 더한 동안 그 파일이 `M` 으로 **잡히고**, 절삭 뒤 다시 빈 출력이다 — 위 음성이 공허하지 않다.
  되돌림에 `git checkout --` 을 쓰지 않았다(그 파일의 미커밋 편집 전부를 되돌린다).

## 수정 라운드 1 — 재현과 실측

- cmd: `command grep -n 'date +%s' tools/prod-opening-collection.sh` (cr HIGH · vr F-1 재현)
- exit: 0
- 핵심 결과: **한 줄**(순회 루프 앞) — 판정이 시계를 다시 읽지 않는다는 지적이 참이다.

- cmd: base 의 `ExecStart` 인자열 그대로 래퍼 실행 (cr M-3 재현 — 그 지적은 「미재현」이었다)
- exit: 3
- 핵심 결과: 사용법 거절 — 반입과 unit 교체 사이의 창이 실재한다.

- cmd: `./tools/prod-guards-check.sh` (이 라운드의 단언을 쓰고 **구현 전**)
- exit: 1
- 핵심 결과: 어긋남이 넷 축에서 선다(경과 시간 · base unit 인자열 · 주입 흔적 · 순회 종료).

- cmd: `./tools/prod-guards-check.sh` (고친 뒤)
- exit: 0
- 핵심 결과: 통과 1005 · 어긋남 0.

- cmd: 변이 여섯(바꿔치우기 · 각 `git diff --numstat` 1/1) 뒤 같은 가드
- exit: 1(여섯 모두)
- 핵심 결과: 개찰 누적 제거 · 선행 누적 제거 · 남은 몫 정지절 둘 · 선행 이름 충돌 검사 제거 ·
  찢어진 끝 줄 보정 제거가 **각각** 붉다. 앞 판에서는 그 여섯이 전부 초록이었다(vr F-2·F-4·F-6).
  되돌린 뒤 통제군은 1005 · 0.

- cmd: `bash -n tools/prod-opening-collection.sh tools/prod-collection.sh tools/prod-env.sh tools/prod-guards-check.sh`
- exit: 0
- 핵심 결과: 통과.

- cmd: `~/.local/bin/bv-build.sh ./tools/one-command-check.sh`
- exit: 0
- 핵심 결과: `OCC_RC=0` · 단계 27 · vitest 2094 · 셸 스모크 39(spec 4/4) · 여정 33(flaky 0 · spec 10/10).
  이 명령이 Kotlin `check` 전건과 `ml-engine` job 전 단계를 함께 돈다.

- cmd: 같은 패턴 파일로 **이 slice 가 더한 줄만** 스캔
- exit: 1
- 핵심 결과: 더한 줄 1937 에서 매치 **0**.

## 수정 라운드 2 — 재현과 실측

- cmd: 가드의 「base unit 인자열」 단언에 `SHIM_RUN_LEDGER_SEQ` 를 줘 **원장이 읽히는** 갈래를 더하고 실행
  (vr r2 F-1 재현)
- exit: 1
- 핵심 결과: 그 갈래에서 개찰 run 이 **하나가 아니다** — 앞 판은 한 주로 끝나는데 새 래퍼는 주가
  `COMPLETE` 될 때마다 다음 성숙 주로 가고 마감이 없어 시간 판정도 없다. 지적이 참이다.

- cmd: `./tools/prod-guards-check.sh` (순회를 마감과 묶은 뒤)
- exit: 0
- 핵심 결과: 통과 1010 · 어긋남 0.

- cmd: `./tools/prod-guards-check.sh` (F-3·L-1·L-2 단언을 더하고 **L-2 구현 전**)
- exit: 1
- 핵심 결과: 남은 몫 0 + 마감 경과에서 **마감 갈래**로 가 음수 분이 든 문면을 낸다.

- cmd: `./tools/prod-guards-check.sh` (L-2 를 고친 뒤 · 이 라운드 최종)
- exit: 0
- 핵심 결과: 통과 1015 · 어긋남 0.

- cmd: `bash -n tools/prod-opening-collection.sh tools/prod-collection.sh tools/prod-env.sh tools/prod-guards-check.sh`
- exit: 0
- 핵심 결과: 통과.

- cmd: `~/.local/bin/bv-build.sh ./tools/one-command-check.sh`
- exit: 0
- 핵심 결과: `OCC_RC=0` · 단계 27 · vitest 2094 · 셸 스모크 39(spec 4/4) · 여정 33(flaky 0 · spec 10/10).

- cmd: 패턴 파일 참조형으로 **이 slice 가 더한 줄만** 스캔
- exit: 1
- 핵심 결과: 더한 줄 2055 에서 매치 **0**.

## 주석·문서 일괄 — 재현과 「거동 0」

- cmd: journald 꼴 10 줄 표본(래퍼 6 · 러너 3 · 무관 1)에 §15.5 ③ 의 **지금** 정규식을 대고, 잡힌 줄
  가운데 래퍼 줄(`opening-collection:`)을 센다
- exit: 0
- 핵심 결과: 잡은 3 줄이 **전부 러너 줄**이고 래퍼 줄은 **0**. 러너는 `opening-collection start|halted|
  finished` 로 공백을 두고, 래퍼는 콜론으로 잇는다 — 정규식이 공백을 요구해 래퍼를 한 줄도 못 잡는다.
- cmd: 같은 표본에 **고친** 정규식(`opening-collection(:| (start|halted|finished))`)
- exit: 0
- 핵심 결과: **9 줄**(래퍼 6 + 러너 3)을 잡고 무관한 줄은 잡지 않는다. 처방을 문서에 적기 전에 명령으로
  확인했다.

- cmd: 이 묶음의 두 셸 파일 diff 에서 **주석 줄이 아닌** 변경 줄을 센다
  (`git diff <앞 커밋> HEAD -- <파일>` 의 `+`/`-` 가운데 `^[+-]\s*#` 이 아닌 것)
- exit: 1(매치 0)
- 핵심 결과: 래퍼 **0** · 가드 **0** — 바뀐 줄이 전부 통짜 주석이다.
- cmd: 통짜 주석과 빈 줄을 걷은 본문을 앞 커밋과 `diff`
- exit: 0
- 핵심 결과: 둘 다 **차이 없음**(거동 0). 음성 대조로 **거동을 바꾼 앞 커밋**에 같은 방법을 대면 1 줄이
  나온다 — 위 「차이 없음」이 공허하지 않다.

- cmd: `bash -n tools/prod-opening-collection.sh tools/prod-guards-check.sh`
- exit: 0
- 핵심 결과: 통과.
- cmd: `./tools/prod-guards-check.sh` (전건)
- exit: 0
- 핵심 결과: 통과 1015 · 어긋남 0 — **앞 라운드 끝과 같은 수다**(주석만 바뀌었으니 같아야 한다).

- cmd: 패턴 파일 참조형으로 **이 묶음이 더한 줄만** 스캔
- exit: 1
- 핵심 결과: 더한 줄 18 에서 매치 **0**. 양성 대조로 패턴에서 뽑은 키 한 줄을 그 입력에 붙이면 1 건이
  잡힌다 — 음성이 공허하지 않다.

## rollback 실측

`rollback.md` 의 ①~⑥ 과 표지 계수가 정본이다. 요약: 복원 뒤 트리가 **base 의 트리와 해시로 같다**.
라운드마다 다시 재는 것은 ①②③ 이고, ④⑤⑥ 은 그 트리 해시가 일치하는 한 갈음한다.
