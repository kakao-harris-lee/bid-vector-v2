실측 HEAD: d060b2a8aad169a0123fae63a242ce540d84bc85

# rollback — in_scope 경로 한정 복원

머지 **전**: 아래 목록을 복원 원천에서 되돌린다. range revert 가 아니다.

```
git restore --source=23284351d623a8d0b8d66f71d24a36ff691ffd3e --staged --worktree -- \
  adapters/src/test/kotlin/bidvector/adapters/contract/GrpcKotlinStackSmokeTest.kt \
  app/build.gradle.kts \
  app/src/test/kotlin/bidvector/app/packaging/BootJarSecurityFloorTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  docs/runbook/m6-6e-operations.md \
  gradle/libs.versions.toml \
  milestone-6.md
```

머지 **뒤**: 그 PR 의 머지 커밋 revert. 운영 되돌림은 앞 release 로의 반입(runbook m7-7f §3).

- **복원 원천은 착수 base 가 아니라 `23284351d`**(#298 의 머지 커밋 — 이 브랜치가 병합한 main). 필수 check 가
  최신 base 를 요구해 병합했고 그래서 원천이 옮겨 갔다. 움직이는 ref 가 아니라 고정 SHA 다.
- 단언 셋을 그 원천에 대해 실측했다. ⓐ 원천이 HEAD 의 **조상**이다(`merge-base --is-ancestor` exit 0).
  ⓑ 원천이 **첫 산출물 커밋 `34d17d3cb` 을 담지 않는다**(같은 명령 exit 1). ⓒ 복원 대상 **여덟 경로의 blob 이
  착수 base 와 원천에서 같다**(경로마다 `rev-parse -q --verify <rev>:<경로>` 비교 — 다른 경로 0). 셋이 함께
  서야 공유 파일 둘(runbook · `milestone-6.md`)의 복원이 남의 줄을 지우지 않는다.
- 목록은 `git diff --name-status <원천>..<실측 HEAD>` 기계 산출에서 이 slice 의 evidence 디렉터리를 뺀
  것이다(그 디렉터리는 산출물이 아니라 장부다). 라운드마다 재산출한다.
- 실측 HEAD 와 판정 SHA 사이에 **병합이 없다**(`git rev-list --merges` 빈 출력) — 있으면 실측 자리가 그 병합
  커밋으로 옮겨 간다.
- 신설 파일 **0**(목록 여덟이 전부 `M`). 그래서 「원천에 없는 신설 파일」 예외를 쓰지 않는다.
- 비활성화 경로는 없다 — 세운 것이 스위치가 아니라 단언의 **기대값 출처**라, 축을 끄려면 그 test 를
  지워야 하고 그러면 등재 등식이 붉는다.

## 실측 ①~⑥ — 버릴 clone(`git clone --shared`)에서

| 단계 | 결과 |
|---|---|
| ① 명령 exit | `restore` **0** |
| ② D/M 수 | `M` **8** · `D` **0** (HEAD 대비 여덟이 전부 되돌아갔다) |
| ③ `git diff <원천> -- <경로들>` | **0 줄**(빈 출력) |
| ④⑤⑥ compile · test · 게이트 | `./gradlew --no-daemon check` exit **0** · `BUILD SUCCESSFUL in 19m 25s` · 433 actionable(278 실행 · 155 from cache) · `FAILED`/`FAILURE` 줄 **0**; `cpdCheckObserved --rerun` exit **0** → `python3 tools/duplication-ratchet.py` exit **0**(셸·web 축은 Gradle 묶음 밖이라 따로 센다) |

④⑤⑥ 을 트리 동일성으로 갈음하지 않고 실제로 돌렸다 — 복원 뒤 트리는 원천과 이 slice 의 evidence 디렉터리만큼 다르다
(그 디렉터리의 파일 셋을 목록에서 뺐기 때문이다). 그래서 동일성 주장이 서지 않는다.

## 완료 계수 — 「내 표지 0 · 남의 표지 정확히 1」

`4.1.4` 라는 글자는 **표지가 되지 못한다**: 원천의 in_scope 자신이 그 글자를 여섯 번 든다(앞 slice 의 산문).
어휘 grep 대신 **항목 집합**으로 세고, 양쪽 표지는 모두 **한쪽 끝이 0 인 것**만 골랐다 — head 에서 0 이 아닌
글자를 「남의 표지」로 쓰면 그 수가 복원 전에도 참이라 아무것도 가르지 못한다. 복원 **전에** 양끝을 재서 그
성질을 확인한 뒤 복원 후를 다시 쟀다. 아래 글자는 세는 그대로의 축어이고, 각 수는 여덟 경로의 합산이다.

- **내 표지**(원천에서 전부 0) — `spring-boot = "4.1.4"` · `jarmode-tools-4.1.4.jar` ·
  `한 판으로 정렬돼 있다` · `boot-4-1-4-floor-sunset` · `shouldHaveSize` · `segmentCount` ·
  `해석된 grpc-java 채널 위에서` · `grpc-bom 이 **둘** 걸린다` : head 에서 1~4 였고 복원 뒤 **여덟 전부 0**.
- **남의 표지**(head 에서 전부 0) — `spring-boot = "4.1.1"` · `jarmode-tools-4.1.1.jar` ·
  `배포물의 tomcat-embed 세 좌표가 보안 하한 판이다` · `배포물의 jackson 가족이 보안 하한 판이다` ·
  `tomcat = "11.0.30"` · `jackson2 = "2.21.7"` · `jackson3 = "3.1.7"` · `platform(libs.jackson2.bom)` ·
  `1_84_0` · `이 버전으로 강제 정렬` : 복원 뒤 **열 전부 정확히 1**. 「1 이상」이 아니라 1 인 것이 중요하다 —
  head 에서 0 이었으므로 복원 전후가 갈린다.
