# M17 / 17G — 명령과 결과

base `a59114d35e3cfd805f5a6d966f987fc371810755` · 산출물 마지막 `a12286501ee7933fc811a9f2c2c733e6101b6d6a`
리허설 2026-12-01 19:57~20:40 KST — 운영 타이머 창(13:10 · 00:30 · 05:30 · 07:10~07:40) 밖이다.

## 착수 전 host · 격리 단언

`df -h` 457G(백업 387 MB 의 두 배를 크게 넘는다) · available 17,401 MB · swap free 5,888 MB ·
RSS 상위에 다른 레인의 큰 JVM 없음 → 문턱(6 GB · 2 GB) 통과.

띄우기 **전에** 여섯을 물었다 — 이름 공간 · 운영 접두(`bidvector-v2-prod`) · `com.docker.compose.project`
라벨 · 볼륨 이름 · 네트워크 · `-p` 부재 → **겹침 0**. 사본은 `--network none` ·
`bidvector.rehearsal=<실행 표식>` 라벨. 띄운 뒤 재단언 `Ports={}` · `Networks=none`.

## 재기 (D-2)

| # | 명령 | 결과 |
|---|---|---|
| A | `docker run`(사본 postgres) → 접속 | 2.56 초 |
| B | `./tools/db-restore.sh <백업> <사본> postgres:16.4 <새 DB> <표식>` | **exit 0 · 「측정 10가지 전부 일치」** · 110.42 초 |
| C | `./tools/db-backup.sh <사본> <임시> <새 DB>` | 62.11 초 → B−C = **순수 복원 48.31 초** |
| D | 앱(`--network container:<사본>`) → readiness 200 | 5.13 초 · 앱 자신 4.069 초 |
| D' | 앱 로그 | Flyway `validate` 29 통과 · 판 31 · 「up to date」 |
| E2 | 기동 전 대 기동 후 `--compare` | exit 0 — 기동이 바꾼 측정 **0** |
| E3 | 운영 백업 manifest 대 기동 후 `--compare` | exit 0 — **기동 뒤에도 등식이 선다** |
| E5 | 한 칸 변이(`provenance_authority` boolean 뒤집기) 뒤 `--compare` | **exit 1 · `tables / provenance_authority / contentDigest`** |
| E6 | 변이 전·후 두 열 | 행 수 **6 = 6** · 지문 `b671ef41…` → `2ab20bc5…` |

재료: 백업 디렉터리 387 MB · `db.dump` 404,636,269 바이트 · 표 28 · 행 3,414,292 · 복원본 2,656 MB.
수는 전부 명령 출력에서 왔다. **E5 가 음성 대조다** — 더하기가 아니라 바꿔치움이라 행 수가 불변이고,
그래서 붉은 축이 내용 지문 하나로 떨어진다.

**runbook §8.1 의 명령은 문면 그대로 한 번 더 돌렸다**(위 A·B 는 앱이 붙도록 컨테이너를 미리 만든
변형이다 — 문서가 싣는 것은 스크립트가 **직접 만드는** 길이다). 결과 **exit 0 · 「측정 10가지 전부
일치」**, 벽시계 **148.93 초**(컨테이너 생성 포함 · Gradle 빌드 둘이 도는 동안). 같은 일이 조용한
host 에서 113 초였다 — 그 1.3 배가 §8.2 의 「2 ~ 2.5 분」 근거다. 치움도 문면 그대로 돌려 잔존 0.

## RPO (④) · 메우기 추정 (⑤)

수와 가름의 정본은 **runbook §8.4·§8.5** 다. 출처만 적는다.

- 정기 백업 타이머 **부재** — `systemctl list-unit-files 'bidvector-*'` 에 백업 unit 이 없다(타이머
  일곱은 수집·훑기·평가·relay·개찰 둘·인증서). 그래서 손실 구간에 **상한이 없다**.
- 반입 간격은 `/var/lib/bidvector-v2/history` 의 시각에서 기계 산출.
- 메우기 재료는 **사본의 `collection_run`** 질의다(운영 DB 를 읽지 않았다). 개찰 갈래 수는 §15 머리말
  ③ 의 6G 실측. **조달청 호출 0 — 돌리지 않았고 추정이라 적었다.**

## 「미실행」 경보 (D-3)

판정과 사유의 정본은 **runbook §8.6** 과 `OPEN-17G-NO-MISSED-RUN-ALERT` 다. 출처 넷:
`systemctl show <unit> -p OnFailure`(`.service` 여섯에 있고 `.timer` 여섯은 **빈 값**) ·
`-p Persistent`(여섯 모두 `yes`) · journal 의 2026-12-01 13:35 **실제 발송(HTTP 200)** ·
사본의 `collection_run`(한 run 이 reference_date **둘**을 받는다). → 실패는 잡고 **미실행은 못 잡는다**.

## 치움 (D-5)

지울 대상을 **라벨로** 골랐다(라운드 둘 다). 잔존 실측 넷: 라벨 컨테이너 **0** · 이름 재조회
(`bv-17g-*` · 둘째 라운드는 `bv-restore-check`) **둘 다 0** · 적어 둔 익명 볼륨 **0 남음**(지우기
**전에** 이름을 받아 두었다 — `rm -v` 뒤에는 물을 수 없다) · scratchpad 의 임시 덤프 삭제. 운영 넷은
그대로 healthy 이고 최신 백업 `db.dump` 의 mtime 이 전후로 같다(**읽기만 했다**).

## acceptance

| 명령 | 결과 |
|---|---|
| `./tools/prod-guards-check.sh` | **exit 0 · 통과 1015 · 어긋남 0**(base 와 같은 수 — 단언을 더하지 않고 한 집합의 내용만 바꿨다) |
| `bash -n tools/db-restore.sh tools/db-backup.sh tools/prod-guards-check.sh` | **exit 0** |
| `./gradlew --no-daemon check` | **exit 0 · `BUILD SUCCESSFUL in 39m 56s` · 433 중 278 실행**(나머지는 cache) |

`db-restore.sh`·`db-backup.sh` 는 **거동을 바꾸지 않았다**(그 둘 porcelain 빈 출력).
누출 스캔은 참조형(`command grep -rniE -f config/quality/leak-patterns.txt`) — 적중 수가 base 와 **같다**
(늘린 것 0, 일치 자리는 전부 다른 slice 의 기존 산문).

clean-tree: in_scope 개별 인자 porcelain 빈 출력. 양성 대조 1 회 — 변경 파일 하나의 끝 줄을 비파괴로
절삭하자 그 파일만 `M` 으로 떴고 되돌리자 다시 비었다(`checkout --` 을 쓰지 않았다).
