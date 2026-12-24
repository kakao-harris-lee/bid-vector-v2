# M16/16F-3 — 실행 기록 (2026-12-24 · KST)

명령은 runbook 이 적은 그대로다 — 추출은 `docs/runbook/m7-7f-production.md` 「거는 법 — 손 실행」, 채점은
`docs/runbook/m6-6g-real-collection.md` 「백테스트 — Python, 저장소 밖 입력·출력」. 출력 전문은 싣지 않는다. 로그 · 스냅숏 ·
판정 JSON 은 저장소 밖에 있다.

## 추출 전 확인 — 11:00

- `<state>/current` 의 release 는 `rel-985574552af9` 이고 그 반입 기록의 커밋 · 반입 트리의 HEAD · 채점 트리의 HEAD 가
  `985574552af9a9776af1f241f25061ff4d5dc9e4` 로 같다(두 트리 추적 변경 0).
- 도는 `bidvector-*` unit 0 · 일회 컨테이너 잔존 0 · 출력 뿌리는 비어 있었다.
- host 여력: available 17,971 MB(문턱 16,384) · swap free 7,996 MB(문턱 2,048).
- 정책 두 파일의 sha256 을 채점 트리에서 다시 읽어 `scope.md` 3 항의 값과 같았다.

## 추출 — 11:00:45 ~ 11:16:22

- cmd: `./tools/prod-snapshot-extract.sh … --first-week 2026-W41 --extract-mem 14g --heap 12g`(runbook 의 줄 그대로 · 반입
  트리에서 · 「뽑을 주가 없다」가 날 때까지 여덟 번)
- exit: 여덟 번 다 0
- 핵심 결과: 일곱 번이 주 하나씩 뽑았고 여덟째가 「뽑을 주가 없다」로 끝났다 — 그 실행의 모집단 표가 증인이다(걸은 주
  12 · 뽑음 7 · 뺌 0 · 남음 0 · 미완결 5 · 판정 불가 0). 끝난 뒤 일회 컨테이너 잔존 0.

| 주 | 행 | 확정 표본 | 상세 없음 | 축 미완 | 표본 밖 키 | 소요(초) | 컨테이너 메모리 최대 |
|---|---|---|---|---|---|---|---|
| `2026-W41` | 656 | 3,167 | 2,511 | 0 | 118,886 | 147 | 1.82 GiB |
| `2026-W42` | 866 | 4,970 | 4,104 | 0 | 117,083 | 149 | 2.07 GiB |
| `2026-W43` | 928 | 5,031 | 4,103 | 0 | 117,022 | 126 | 1.86 GiB |
| `2026-W44` | 968 | 5,039 | 4,068 | 3 | 117,014 | 125 | 2.16 GiB |
| `2026-W45` | 1,141 | 5,302 | 4,161 | 0 | 116,751 | 127 | 2.09 GiB |
| `2026-W46` | 1,343 | 5,672 | 4,329 | 0 | 116,381 | 131 | 2.39 GiB |
| `2026-W47` | 1,606 | 6,315 | 4,708 | 1 | 115,738 | 132 | 2.44 GiB |

주마다 `행 + 상세 없음 + 축 미완 = 확정 표본` 이 닫힌다. 마침 줄의 나머지 계수 가운데 `skippedWithoutNotice` ·
`unusableRawRows` · `blankNoticeNumber` · `malformedRound` · `unknownEndpoint` · `incompleteAValues` 는 일곱 주 다 0 이다.
메모리는 `docker stats` 를 약 6 초 간격으로(읽고 5 초 쉬기를 되풀이) 읽은 표본의 최대다(표본 사이의 봉우리는 보지
못한다). 한도와 힙은 runbook 의 기본 짝을 그대로 썼다 — 낮춘 짝은 돌리지 않았다.

## 채점 전 확인 — 11:16

- 스냅숏 일곱의 파일 셋이 다 있고 읽힌다. manifest 의 `snapshot_id` 일곱이 증인 표의 「뽑음」 주와 같다.
- release 와 채점 트리의 커밋을 다시 견줘 같았다. 출력 디렉터리는 없었다(이 채점이 만든다).

## 채점 — 11:17:21 ~ 11:17:34 (한 번)

- cmd: `cd ml-engine && uv run python -m ml_engine.app.backtest_cli --snapshot-uri <출력 뿌리>/opening/2026-W41 … --snapshot-uri <출력 뿌리>/opening/2026-W47 --backtest-policy policy/strategy-backtest-v2.yaml --inference-policy policy/inference-v1.yaml --output-dir $HOME/.local/bid-vector-verdicts/m16-20261224`
- exit: 0(12.3 초 · 최대 RSS 757 MB)
- 핵심 결과: `verdict.json` sha256 `5e714e7e20171232c3260c21f08cba4502c9a35e36cdb672ed41c4b92da39d8a` · 9,963 바이트. 세 판 모두
  `stopped` — 주 판과 민감도 b 는 `DISTRIBUTION_FIT_REJECTED`, 민감도 a 는 `INSUFFICIENT_WINDOWS`. 수는 `verdict.md`.
  정책 로더는 두 파일을 거부 없이 받았다(거부면 채점이 표본을 읽기 전에 실패로 끝난다).

## 채점 뒤 대조

- 판정 JSON 의 닻 목록은 세 판이 같은 일곱이고 증인 표의 「뽑음」 주와 스냅숏 id 로 같다.
- 닻의 `rows_sha256` · `sample_list_sha256` 은 추출이 남긴 두 파일의 바이트에서 다시 계산한 값과 일곱 다 같다.
- 일곱 manifest 의 개찰일 구간(`period_start` ~ `period_end`)을 읽었다 — 공고주 하나의 구간은 25 ~ 36 일이다.

## 정책 canonical checksum — 11:46 (로더만 · 채점은 돌리지 않았다)

- cmd: 채점 트리의 `ml-engine` 에서 `.venv/bin/python -c` 로 `load_strategy_backtest_policy` · `load_inference_policy` ·
  `strategy_backtest_policy_checksum` 을 부른다(인자는 채점과 같은 두 정책 파일)
- exit: 0
- 핵심 결과: 두 로더가 정책 객체를 돌려줬다(version `strategy-backtest-v2` · `inference-v1`). canonical checksum 은
  `verdict.md` 「판정 입력 고정」. 앞뒤로 채점 트리의 추적 변경 0.

## 주 수집 타이머 — 11:57 (읽기)

- cmd: `systemctl list-timers --all --no-pager`
- exit: 0
- 핵심 결과: 개찰 수집 · 승격 타이머가 다음 실행(2026-12-25 00:30 · 05:30)을 걸고 있다.

## 문서 PR 의 게이트

evidence 는 누출 게이트의 스캔 범위다. 이 브랜치의 마지막 HEAD 에서 돈 CI job 의 결과는 PR 의 조치 코멘트가 정본이다.
