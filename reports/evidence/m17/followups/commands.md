# M17/followups — acceptance 실행

`scope.md` 의 `acceptance_commands` 를 그 순서로 돌렸다. **CI 워크플로 `check` job 의 명령 그대로**이고
(`qualityBaseline` 과 래칫은 그 job 의 `check` 뒤 두 step 이다 — 래칫은 앞 step 이 남긴 관찰 CPD 리포트를
입력으로 읽으므로 **같은 자리·같은 순서**로 돌렸다), 거기에 이 PR 이 편집한 파일 종류가 부르는 가드와
문법 검사를 더했다. 판정은 **종료 코드**로 한다.

| # | 명령 | exit | 핵심 결과 한 줄 |
|---|---|---:|---|
| 1 | `~/.local/bin/bv-build.sh ./gradlew --no-daemon check` | **0** | `BUILD SUCCESSFUL in 46m 44s` · 433 actionable tasks(287 executed · 146 from cache) |
| 2 | `~/.local/bin/bv-build.sh ./gradlew --no-daemon qualityBaseline` | **0** | 35 actionable tasks 전부 up-to-date(바로 앞 1 이 같은 입력을 남겼다) |
| 3 | `python3 tools/duplication-ratchet.py` | **0** | 열세 축 전부 「실측 / 허용」이 같거나 작다 — Kotlin test CPD `adapters` 는 **실측 = 한도**(여유 0) |
| 4 | `./tools/prod-guards-check.sh` | **0** | `통과 1637 · 어긋남 0` |
| 5 | `bash -n tools/census/run-readonly.sh` | **0** | — |
| 6 | `bash -n tools/prod-guards-check.sh` | **0** | — |

1 은 전경으로 시작했고 하네스가 600 초 상한에서 배경으로 옮겼다 — 같은 프로세스가 끝까지 돌아 위 끝줄과
종료 코드를 남겼다. 2·3 은 전경이다. 호스트 점검(다른 Gradle · `free -m` · RSS 상위)은 무거운 호출
앞에서 각각 **별도 호출로** 먼저 쟀다.

**`check` 의 actionable 수가 판마다 다르다 — 게이트가 조용해진 것이 아니다.** 「433 actionable」은
configuration cache 를 **새로 저장한** 판의 수이고 **재사용한** 판은 424 를 적는다(설정 시점에 풀리는
task 가 그 계수에 들지 않는다). 재사용 판에서도 `:check`·모듈별 `:check`·게이트 계열 고유 **269** 개가
로그에 있고, `reports/evidence` 를 읽는 `:leakPatternGate` 는 `--rerun` 으로 **실제 실행**까지 확인했다
(`UP-TO-DATE` 가 아니다).

## 거동 변경 0 — 기계 확인

이 slice 의 계약은 「코드 거동 변경 0」이다. 선언이 아니라 **diff 를 세서** 확인했다.

- Kotlin 네 파일의 변경 줄 **26**, 그 가운데 주석·KDoc 이 아닌 줄 **0**.
- 셸·SQL 세 파일에서 주석이 아닌 변경 줄은 **단 하나**다 — 통로 스크립트의 stderr 문면(「보낸다」→
  「고정했다」)이고, 그것이 **17F verifier r5 L-1 이 지목한 바로 그 줄**이다. 그 줄의 자리·분기·종료 코드는
  그대로다(둘째 처방인 「전송 직전으로 옮긴다」는 거동이라 받지 않았다 — `disposition.md` 2 절).
- 나머지 변경은 문서(`milestone-17.md` · runbook · capability-map · 정책 팩 census)와 설정 파일의
  **주석**, 그리고 앞 slice 의 evidence 두 건이다.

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
