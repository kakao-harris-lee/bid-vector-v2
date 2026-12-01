# M17 / 17G — 명령과 결과

base `a59114d35e3cfd805f5a6d966f987fc371810755` · 산출물 마지막 `f34c1aee87068cb8f7866f327aa86f3ed5e6b6a1`
리허설 2026-12-01 저녁 KST · 수정 라운드 1 의 추가 실측은 같은 날 밤 — 운영 타이머 창
(13:10 · 00:30 · 05:30 · 07:10~07:40) 밖이다.

## 착수 전 host · 격리 단언

`df -h` 457G(백업 387 MB 의 두 배를 크게 넘는다) · available 17,401 MB · swap free 5,888 MB ·
RSS 상위에 다른 레인의 큰 JVM 없음 → 문턱(6 GB · 2 GB) 통과.

띄우기 **전에** 여섯을 물었다 — 이름 공간 · 운영 접두(`bidvector-v2-prod`) · `com.docker.compose.project`
라벨 · 볼륨 이름 · 네트워크 · `-p` 부재 → **겹침 0**(라운드 둘 다). 사본은 `--network none` ·
`bidvector.rehearsal=<실행 표식>` 라벨. 띄운 뒤 재단언 `Ports={}` · `Networks=none`.

## 재기 (D-2)

| # | 명령 | 결과 |
|---|---|---|
| A | `docker run`(사본 postgres) → 접속 | 2.56 초 |
| B | `./tools/db-restore.sh <백업> <사본> <이미지> <새 DB> <표식>` | **exit 0 · 「측정 10가지 전부 일치」** · 110.42 초 |
| C | `./tools/db-backup.sh <사본> <임시> <새 DB>` | 62.11 초 → B−C = **순수 복원 48.31 초**(유도값) |
| D | 앱(`--network container:<사본>`) → readiness 200 | 5.13 초 · 앱 자신 4.069 초 |
| D' | 앱 로그 | Flyway `validate` 29 통과 · 판 31 · 「up to date」 |
| E2 | 기동 전 대 기동 후 `--compare` | exit 0 — 기동이 바꾼 측정 **0** |
| E3 | 운영 백업 manifest 대 기동 후 `--compare` | exit 0 — **기동 뒤에도 등식이 선다** |
| E5 | 한 칸 변이(`provenance_authority` boolean 뒤집기) 뒤 `--compare` | **exit 1 · `tables / provenance_authority / contentDigest`** |
| E6 | 변이 전·후 두 열 | 행 수 **6 = 6** · 지문 `b671ef41…` → `2ab20bc5…` |

재료: 백업 디렉터리 387 MB · `db.dump` 404,636,269 바이트 · 표 28 · 행 3,414,292 · 복원본 2,656 MB.
**E5 가 음성 대조다** — 더하기가 아니라 바꿔치움이라 행 수가 불변이고, 그래서 붉은 축이 내용 지문 하나로
떨어진다.

**복원 시간의 띠는 세 실측이다**(runbook §8.2 가 정본): 113 초(조용한 host — 위 A+B) · 149 초(Gradle 빌드
둘이 도는 동안 · §8.1 문면 그대로) · **231.65 초**(복원 시작 직후 다른 레인 Gradle 겹침 — **verifier 레인의
실측**이고 내 수가 아니다). 같은 명령이 두 배까지 벌어진다.

## 평가 한 번 (milestone 17G · cr M-5)

사본을 새로 복원한 뒤(그 복원도 **exit 0 · 측정 10가지 전부 일치**) 평가 커밋 러너를 한 번 돌렸다.
사본 postgres 가 `--network none` 이고 러너가 그 netns 를 공유하므로 **외부 호출이 구조적으로 0**이다
(설정이 아니라 배선으로 닫힌다). 이미지는 운영 postgres 의 `.Config.Image` 를 조회해 **digest 핀 그대로**.

| 후보 상한 | 결과 |
|---|---|
| 3,000(2026-12-01 14:24 **이전**의 운영 설정) | **exit 2 · `CandidateCapExceededException`** · 7.69 초 · accounts=0 skipped=1 failed=1 · 알림함 0 |
| 20,000(그 뒤의 운영 설정 — 임시 처방) | **exit 0** · 5.71 초 · accounts=1 · candidates=3,856 · reached=373 · notReached=3,483 · bidNow=0 · 알림함 0 |

**상한은 `prod.env` 의 값이고 DB 에 실리지 않는다** — 그래서 위 두 상한은 **리허설이 인자로 준 것**이고
사본이 재현하는 것은 백업 시점의 DB 뿐이다. 이 표는 「복원했더니 터졌다」가 아니라 **「그 DB 의 후보
3,856 에 상한이 얼마면 서는가」**를 두 점으로 잰다. 운영 쪽 사실(팀장 제공): **14:24 에 운영자가 그 키를
3,000 → 20,000 으로 바꿨다.** 그 앞의 타이머 run 둘(07:35 · 13:35)이 상한 3,000 에서 같은 예외로 실패하며
`Triggering OnFailure=` 를 띄운 것은 journal 로 확인했고, 14:26 run 은 **그 새 설정으로** 섰다(일회
override 가 아니다). 지금 운영 설정은 20,000 이다. 그 변경이 **처방이 아니라는 것**은
`OPEN-M15-CANDIDATE-QUERY-SCOPE` 가 미리 적어 두었고 받는 자리는 **M17/17B** 다 — 17G 는 고치지 않는다.

## RPO (④) · 메우기 추정 (⑤) · 「미실행」 (D-3)

수·가름·판정의 정본은 **runbook §8.4·§8.5·§8.6** 과 두 OPEN 행이다. 출처만 적는다.

- 정기 백업 타이머 **부재** — `systemctl list-unit-files 'bidvector-*'` 의 bidvector unit 열다섯에 백업이
  없고, 사용자 crontab 에도 없고, `db-backup.sh` 호출자는 반입·6G 반입·리허설·복원뿐이다.
  → `OPEN-17G-NO-BACKUP-TIMER`.
- 반입 간격은 `/var/lib/bidvector-v2/history` 의 시각에서 기계 산출(반입 11 회 사이의 간격 **10 개**).
- 메우기 재료는 **사본의 `collection_run`** 질의다(운영 DB 를 질의하지 않았다). 「쪽」의 뜻은 소스로
  확인했다 — 목록 봉투마다 하나씩 세므로 **목록 호출 하나 = 쪽 하나**이고 이 갈래는 상세를 부르지 않는다.
  개찰 갈래 수는 §15 머리말 ③(꺼짐 실측)·⑤⑦(켜짐 5.4 배 추정). **조달청 호출 0.**
- 경보 전수: `systemctl show` 로 `.service` 일곱 가운데 **여섯**에 `OnFailure` 가 있고 `cert-check` 에는
  **없다**. `.timer` **일곱** 모두 `OnFailure` 빈 값이고 `Persistent=yes`. 통로 자체는 성하다(13:35 발송
  HTTP 200). → 실패는 **여섯 갈래만** 울고, 미실행은 어느 갈래도 울지 않는다.

## 치움 (D-5)

지울 대상을 **라벨로** 골랐다(라운드 셋 전부). 잔존 실측: 라벨 컨테이너 **0** · 이름 재조회
(`bv-17g-*` · `bv-restore-check` · `bv-17g-eval-*`) **전부 0** · 적어 둔 익명 볼륨 **0 남음**(지우기 **전에**
이름을 받아 두었다 — `rm -v` 뒤에는 물을 수 없다) · scratchpad 의 임시 덤프 삭제. 운영 넷은 그대로
healthy 이고 최신 백업 `db.dump` 의 mtime 이 전후로 같다(**읽기만 했다**).

## acceptance

| 명령 | 결과 |
|---|---|
| `./tools/prod-guards-check.sh` | **exit 0 · 통과 1015 · 어긋남 0**(base 와 같은 수 — 단언을 더하지 않고 한 집합의 내용만 바꿨다) |
| `bash -n tools/db-restore.sh tools/db-backup.sh tools/prod-guards-check.sh` | **exit 0** |
| `./gradlew --no-daemon check` | **exit 0 · `BUILD SUCCESSFUL`** — 라운드 0 에서 433 중 278 실행, 라운드 1 에서 433 중 35 실행 · 398 up-to-date. 그 사이 바뀐 것은 `.md` 넷과 등재본 하나뿐이고 **gradle 입력이 없음을 `git diff --name-only` 로 확인**했다 |

`db-restore.sh`·`db-backup.sh` 는 **거동을 바꾸지 않았다**(그 둘 porcelain 빈 출력). 등재본은 §8.1 의
이미지 인자가 바뀌어 그 한 줄이 함께 바뀌었다 — **게이트 자신의 추출 파이프라인으로 뽑아** 갈아 넣었다
(걷은 줄 1 · 더한 줄 1). 누출 스캔은 참조형(`command grep -rniE -f config/quality/leak-patterns.txt`) —
적중 수가 base 와 **같다**(늘린 것 0).

clean-tree: in_scope 개별 인자 porcelain 빈 출력. 양성 대조 1 회 — 변경 파일 하나의 끝 줄을 비파괴로
절삭하자 그 파일만 `M` 으로 떴고 되돌리자 다시 비었다(`checkout --` 을 쓰지 않았다).

**알려진 제한 — evidence 크기 게이트.** 라운드 0 에서 evidence 가 산출물을 1,233 바이트 넘었다(그 사실은
그때 커밋 메시지에만 있었다 — cr 이 자리를 지적했고 여기가 그 자리다). 라운드 1 은 vr L-1 이 지목한 네
자리의 중복 서술을 걷었고 산출물이 늘어 게이트가 **선다**(실측 수는 `05_fix_r1.md`).
