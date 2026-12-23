실측 HEAD: 2073b09ade9cec8d00932818af60bf9ce0ad2b84

# rollback — in_scope 경로 한정 복원

머지 **전**: 아래 목록을 base 에서 복원한다. range revert 가 아니다.

```
git restore --source=985574552af9a9776af1f241f25061ff4d5dc9e4 --staged --worktree -- \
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

- 목록은 `git diff --name-status <base>..<실측 HEAD>` 기계 산출에서 이 slice 의 evidence 디렉터리를 뺀
  것이다(그 디렉터리는 산출물이 아니라 장부다). 라운드마다 재산출한다.
- **복원 원천은 base 로 고정**이고 그 SHA 가 `origin/main` 과 같음을 실측했다 — 착수 뒤 main 이 움직이지
  않았다. base 가 **첫 산출물 커밋을 담지 않음**도 `git merge-base --is-ancestor` 로 확인했다(exit 1).
  공유 파일 둘(runbook · `milestone-6.md`)의 복원이 남의 줄을 지우지 않는 근거가 이 둘이다.
- 신설 파일 **0**(목록 여덟이 전부 `M`). 그래서 「원천에 없는 신설 파일」 예외를 쓰지 않는다.
- 비활성화 경로는 없다 — 세운 것이 스위치가 아니라 단언의 **기대값 출처**라, 축을 끄려면 그 test 를
  지워야 하고 그러면 등재 등식이 붉는다.

## 실측 ①~⑥ — 버릴 clone(`git clone --shared`)에서

| 단계 | 결과 |
|---|---|
| ① 명령 exit | `restore` **0** |
| ② D/M 수 | `M` **8** · `D` **0** (HEAD 대비 여덟이 전부 되돌아갔다) |
| ③ `git diff <base> -- <경로들>` | **0 줄**(빈 출력) |
| ④⑤⑥ compile · test · 게이트 | `./gradlew --no-daemon check` exit **0** · `BUILD SUCCESSFUL in 20m 24s` · 433 actionable(278 실행 · 155 from cache) · `FAILED`/`FAILURE` 줄 **0**; `python3 tools/duplication-ratchet.py` exit **0**(셸 축은 Gradle 묶음 밖이라 따로 센다) |

④⑤⑥ 을 트리 동일성으로 갈음하지 않고 실제로 돌렸다 — 복원 뒤 트리는 base 와 `scope.md` 한 파일만큼 다르다
(evidence 디렉터리를 목록에서 뺐기 때문이다). 그래서 동일성 주장이 서지 않는다.

## 완료 계수 — 「내 표지 0 · 남의 표지 보존」

`4.1.4` 라는 글자는 **표지가 되지 못한다**: base 의 in_scope 자신이 그 글자를 여섯 번 든다(앞 slice 가
「4.1.x 의 최신은 4.1.4 다」를 산문으로 적어 두었다). 어휘 grep 대신 **항목 집합**으로 센다. 양쪽 표지는
모두 **한쪽 끝이 0 인 것**만 골랐다 — head 에서 0 이 아닌 글자를 「남의 표지」로 쓰면 그 수가 복원 전에도
참이라 아무것도 가르지 못한다(실측: 옛 test 이름들의 공통 꼬리 `보안 하한 판이다` 는 base 3 · head 1 이라
「1 이상」이 복원 전에도 참이다. 그래서 그 꼬리 대신 **이름 전문**을 센다).

아래 글자는 세는 그대로의 축어다. 각 수는 위 여덟 경로를 합산한 것이다.

- 복원 뒤 **내 표지 0**(base 에서 전부 0, head 에서 1 이상이던 일곱) — `spring-boot = "4.1.4"` ·
  `jarmode-tools-4.1.4.jar` · `한 판으로 정렬돼 있다` · `boot-4-1-4-floor-sunset` · `shouldHaveSize` ·
  `segmentCount` · `정렬된 grpc-java 채널 위에서` : **일곱 전부 0**.
- 복원 뒤 **남의 표지 보존**(head 에서 전부 0, base 에서 1 이던 열) — `spring-boot = "4.1.1"` ·
  `jarmode-tools-4.1.1.jar` · `배포물의 tomcat-embed 세 좌표가 보안 하한 판이다` ·
  `배포물의 jackson 가족이 보안 하한 판이다` · `tomcat = "11.0.30"` · `jackson2 = "2.21.7"` ·
  `jackson3 = "3.1.7"` · `platform(libs.jackson2.bom)` · `1_84_0` · `이 버전으로 강제 정렬` :
  **열 전부 정확히 1**. 「1 이상」이 아니라 1 인 것이 중요하다 — head 에서 0 이었으므로 복원 전후가 갈린다.
