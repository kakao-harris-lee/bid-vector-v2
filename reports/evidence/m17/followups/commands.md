# M17/followups — acceptance 실행

`scope.md` 의 `acceptance_commands` 를 그 순서로 돌렸다. **CI 워크플로 `check` job 의 명령 그대로**이고
(`qualityBaseline` 과 래칫은 그 job 의 `check` 뒤 두 step 이다 — 래칫은 앞 step 이 남긴 관찰 CPD 리포트를
입력으로 읽으므로 **같은 자리·같은 순서**로 돌렸다), 거기에 이 PR 이 편집한 파일 종류가 부르는 가드와
문법 검사를 더했다. 판정은 **종료 코드**로 한다.

| # | 명령 | exit | 핵심 결과 한 줄 |
|---|---|---:|---|
| 1 | `~/.local/bin/bv-build.sh ./gradlew --no-daemon check` | **0** | `BUILD SUCCESSFUL` — 어느 HEAD 의 수인가는 아래 절 |
| 2 | `~/.local/bin/bv-build.sh ./gradlew --no-daemon qualityBaseline` | **0** | 35 actionable tasks 전부 up-to-date(바로 앞 1 이 같은 입력을 남겼다) |
| 3 | `python3 tools/duplication-ratchet.py` | **0** | 열세 축 전부 「실측 / 허용」이 같거나 작다 — Kotlin test CPD `adapters` 는 **실측 = 한도**(여유 0) |
| 4 | `./tools/prod-guards-check.sh` | **0** | `통과 1637 · 어긋남 0` |
| 5 | `bash -n tools/census/run-readonly.sh` | **0** | — |
| 6 | `bash -n tools/prod-guards-check.sh` | **0** | — |

1 은 전경으로 시작했고 하네스가 600 초 상한에서 배경으로 옮겼다 — 같은 프로세스가 끝까지 돌아 위 끝줄과
종료 코드를 남겼다. 2·3 은 전경이다. 호스트 점검(다른 Gradle · `free -m` · RSS 상위)은 무거운 호출
앞에서 각각 **별도 호출로** 먼저 쟀다.

### 어느 HEAD 의 수인가 (vr r2 N-3)

표의 1~3 은 **17H 병합 뒤**, 그 라운드의 마지막 커밋 `80c750608` 에서 돌았다 — 그 커밋 시각(17:38)
**뒤에** 자리를 잡은 로그(`bv-build: 자리 3 획득 17:41:49`)가 그것을 센다. r1 라운드에서 적었던 수
(「46m 44s · 433 actionable」)는 **걷었다**: 그 수를 낸 로그가 더는 남아 있지 않아 어느 커밋의 것인지
기계로 되짚을 수 없다 — 지어 적지 않는다. 4~6 은 커밋과 무관한 가드·문법 검사이고, verifier r2 가
판정 SHA 에서 4 를 다시 쟀다(exit 0).

**r3(주석 전용)은 로컬 전건을 다시 돌리지 않았다.** 되살린 주석 세 자리의 사실을 고친 라운드이므로,
`javap -c -p` 로 바이트코드 동등을 재서 거동 0 을 잠갔다(`KonepsJson*` 세 클래스 **3/3 동일**, 통제군
`javap -l` 은 다르다 — 「거동 변경 0」 절). 전경으로 돌린 것은 `ktlintCheck` · `:adapters:compileKotlin` ·
`:adapters:test --tests 'bidvector.adapters.koneps.KonepsOpenApiNoticeSourceTest' --rerun-tasks` 셋이고
모두 exit **0** 이다(그 test 클래스 **21 건 · 실패 0**, 결과 XML 이 그 자리에서 새로 쓰였다 — 초록이
UP-TO-DATE 가 아님을 센다). 현재 head 의 전건은 **CI `check` job 이 정본**이다.

**1 의 로그는 판독된다(vr r2 N-2 정정).** verifier 는 그 로그가 `> Task :check` 에서 끝나고 `BUILD` 줄이
없다고 읽었다. 로그는 완결돼 있다 — 끝의 세 줄이 `BUILD SUCCESSFUL in 48m 8s` · actionable 계수 ·
`Configuration cache entry reused.` 이고, 파일 mtime 이 자리 획득 시각 + 그 소요와 **초 단위로 맞는다**.
어긋남의 까닭은 Gradle 의 출력 버퍼다: `> Task :check`(루트 lifecycle) 뒤로는 18:29 까지 flush 가 없어,
그 사이에 읽으면 그 줄이 마지막으로 보인다(그 다음 줄들의 타임스탬프가 18:29 다). 그래도 **정본은 CI** 다
— 로컬 로그는 scratchpad 에 있어 재부팅으로 사라진다.

**`check` 의 actionable 수가 판마다 다르다 — 게이트가 조용해진 것이 아니다.** 「433 actionable」은
configuration cache 를 **새로 저장한** 판의 수이고 **재사용한** 판은 424 를 적는다(설정 시점에 풀리는
task 가 그 계수에 들지 않는다). 재사용 판에서도 `:check`·모듈별 `:check`·게이트 계열 고유 **269** 개가
로그에 있고, `reports/evidence` 를 읽는 `:leakPatternGate` 는 `--rerun` 으로 **실제 실행**까지 확인했다
(`UP-TO-DATE` 가 아니다).

## 거동 변경 0 — 기계 확인

이 slice 의 계약은 「코드 거동 변경 0」이다. 선언이 아니라 **diff 를 세서** 확인했다.

- Kotlin 네 파일의 변경 줄 가운데 주석·KDoc 이 아닌 줄 **0**. 수를 손으로 옮기지 않는다 — 이 명령이
  **빈 출력**이면 그 단언이 선다(라운드마다 재산출, r3 포함):

```
git diff <복원 원천>..HEAD -- '*.kt' | grep -E '^[+-]' | grep -vE '^(\+\+\+|---)' \
  | grep -vE '^[+-][[:space:]]*(//|\*|/\*\*)'
```

- 셸·SQL 세 파일에서 주석이 아닌 변경 줄은 **단 하나**다 — 통로 스크립트의 stderr 문면(「보낸다」→
  「고정했다」)이고, 그것이 **17F verifier r5 L-1 이 지목한 바로 그 줄**이다. 그 줄의 자리·분기·종료 코드는
  그대로다(둘째 처방인 「전송 직전으로 옮긴다」는 거동이라 받지 않았다 — `disposition.md` 2 절).
- 나머지 변경은 문서(`milestone-17.md` · runbook · capability-map · 정책 팩 census)와 설정 파일의
  **주석**, 그리고 앞 slice 의 evidence 두 건이다.
- **r3 은 바이트코드로 쟀다**(vr r2 N-1 의 주석 정정). 앞 판정 SHA 를 버릴 worktree 에서
  `:adapters:compileKotlin` 으로 빌드해 `javap -c -p` 를 떠서 레인 worktree 의 r3 빌드와 견줬다 —
  `KonepsJson*` 세 클래스가 **3/3 바이트 동일**(diff 빈 출력)이다. 통제군 `javap -l` 은 **빈 출력이
  아니고**, 그 차는 공허하지 않다: 이 라운드가 더한 주석 줄 수만큼 `checkDepth` 가 소스에서 밀렸고 그
  클래스의 `LineNumberTable` 첫 항목도 **같은 폭** 밀렸다 — 비교한 두 class 가 각자의 소스에서 나왔다는
  뜻이다.

## 크기 게이트 — 두 수를 명령으로 적는다

손으로 옮기지 않는다(vr r1 M-2 · cr r1 F-1). 마지막 산출물 커밋에서 이 넷을 돌려 읽는다.

```
# evidence (이 slice 가 만든 넷)
wc -c -l reports/evidence/m17/followups/*.md | tail -1
# 산출물 추가 바이트 (evidence 디렉터리 제외)
git diff <base>..HEAD -- . ':(exclude)reports/evidence/m17/followups/' \
  | grep '^+' | grep -v '^+++ ' | sed 's/^+//' | wc -c
# 추가·삭제 줄 — 산출물 쪽과 evidence 쪽
git diff --numstat <base>..HEAD -- . ':(exclude)reports/evidence/m17/followups/' \
  | awk '{a+=$1;d+=$2} END {print a" 추가 / "d" 삭제"}'
git diff --numstat <base>..HEAD -- reports/evidence/m17/followups/ | awk '{a+=$1} END {print a}'
```

**판정은 바이트에서 서고 줄에서 선다** — 어느 쪽인지는 `disposition.md` 「크기 게이트」 절이 사유와
함께 적는다. 두 기준이 반대 답을 내는 까닭은 산출물 쪽 추가분이 capability-map 의 **한 줄이 긴** 표
행들이라는 데 있다. 그래서 이 slice 는 **수를 적는 대신 두 기준을 모두 내보이고** 어느 쪽이 넘는지를
밝힌다.

## clean-tree 게이트

`git status --porcelain` 에 in_scope 경로를 **개별 인자**로 주어 빈 출력을 확인했다(acceptance 가 만든
`*/build/` 산출물은 in_scope 밖이라 그 술어에 들어오지 않는다).

## acceptance 가 덮지 않는 자리

`scope.md` 의 그 표가 정본이다 — 이 PR 이 비켜 간 넷(두 Dockerfile · 취약점 allowlist · 이미지 위생 정책)과
워크플로 파일·로컬 전건 스크립트는 `container` job 또는 `check` job 의 `one-command-check.sh` step 이
읽는다. 이 레인은 그 job 들을 돌릴 수 없으므로 **그 바이트를 고치지 않았다** — 안 돌린 게이트는 아무것도
막지 못한다. 그 자리의 지적 넷은 `disposition.md` 에서 「별도 slice」로 처분했다.
