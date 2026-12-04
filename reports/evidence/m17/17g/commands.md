# M17 / 17G — 명령과 결과

base `a59114d35e3cfd805f5a6d966f987fc371810755` · 산출물 마지막 `341cc6d1326b0ba1194acea31448e57f6a943f4e`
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

**복원 시간의 띠는 네 실측이다**(runbook §8.2 가 정본): 113 초(조용한 host · **컨테이너를 미리 만든
변형** = 위 A+B) · 149 초(Gradle 둘 · 문면 그대로) · 178 초(조용한 host · 문면 그대로 — **verifier r2**) ·
**231.65 초**(복원 직후 Gradle 겹침 — **verifier r1**). 뒤 둘은 내 수가 아니다. 부하 순서대로 줄 세워지지
않는다.

**§8.1 의 새 토막 둘을 실측했다**(라운드 2). ⓐ **이미지 추출 네 갈래** — 사본 compose 프로젝트를 만들어
재고 운영은 조회만 했다(멈추지 않았다): A 도는 중 `ps -q`=1 `ps -aq`=1 · B 멈춤 `ps -q`=**0** `ps -aq`=1 ·
C 없음 둘 다 0 · D 둘 다 없음. 새 경로는 A·B·C 에서 **운영과 같은 digest 핀**을 내고 D 에서 `${IMAGE:?}`
가 **rc 1** 로 멈춘다. 앞 판(`ps -q`)은 **B·C 에서 빈 값**이었다 — cr 이 가리킨 막다른 길이 그 칸이다.
ⓑ **치움 술어** — 같은 이름에 **라벨 없는** 컨테이너를 두면 지우지 않고 살아남고(계수 1), 라벨을 붙인
쪽은 지워진다(계수 0). 음성·양성 대조 둘 다 섰다.

**라운드 3 — 대체 원천을 구조 추출로 바꾸고 다시 쟀다.** 사본 compose 파일에 변이 다섯을 넣어 견줬다:
파일 머리 주석의 옛 핀 · 태그만(digest 걷기) · 앞쪽 다른 서비스의 postgres digest · `image:` 바로 윗줄의
주석 처리된 옛 핀 · 따옴표 친 값. **구조 추출은 틀린 값을 내지 않는다** — 참값(주석 둘 · 따옴표 ·
**다른 서비스** — 아래 정정으로 이 칸이 D 에서 참값으로 옮겼다)이거나 **빈 값 → D**(태그만).
`grep` 추출은 그중 **셋에서 틀린 값**을 집었다.

> **「앞쪽 다른 서비스의 postgres digest」 칸을 정정한다**(17G verifier r4 L-2 · 이 PR). 그 변이의 값은
> `빈 값 → D` 가 아니라 **참값**이다 — 정형 YAML 로 다시 재면 구조 추출이 `postgres` 서비스의 핀을 그대로
> 집는다. `D` 는 그 라운드의 변이가 파일을 깨뜨렸을 때의 값으로 보인다. 결론(「구조 추출은 틀린 값을 내지
> 않는다」)은 그대로 서고, 정정은 **보수 쪽에서 참값 쪽으로** 움직이므로 판정에 걸리는 것이 없다.
> 「postgres 아닌 서비스가 적법하게 postgres 이미지를 쓰는」 꼴도 r4 에서 참값이었다.

D 갈래도 두 꼴로
쟀다: `bash -c` 는 사유를 찍고 **셸이 끝나며**(rc 127 — 파일로 실행하면 rc 1 이다, 둘 다 r4 실측) 뒤 줄이
돌지 않고, `bash -i` 는 셸이 계속 돌지만
`&&` 가 **단락시켜** 복원 줄이 돌지 않는다(둘 다 `RESTORE-WOULD-RUN` 계수 0 · 핀이 있는 대조에서는 1).
`&&` 없는 앞 판 꼴은 대화형에서 뒤 줄이 **돌았다**(계수 1) — 그것이 이 수정의 근거다. 새 블록을 runbook
에서 뽑아 **문면 그대로** A 갈래에서 돌려 digest 핀을 내는 것도 `bash`·`bash -i` 둘에서 확인했다.

## 평가 한 번 (milestone 17G · cr M-5)

사본을 새로 복원한 뒤(그 복원도 **exit 0 · 측정 10가지 전부 일치**) 평가 커밋 러너를 한 번 돌렸다.
이미지는 운영 postgres 의 `.Config.Image` 를 조회해 **digest 핀 그대로**.

띄운 꼴은 아래다(**값이 아니라 키 이름과 꼴** — 자격 둘은 이 셸이 만들어 `-e VAR` **이름만** 넘겼고
argv 에 값이 실리지 않는다). `--network container:<사본 postgres>` 가 외부 호출 0 을 닫는 자리다:
그 사본은 `--network none` 이라 netns 에 루프백만 있고, 러너가 그 netns 를 **공유**하므로 조달청·ML·
Telegram 으로 나가는 길이 **설정이 아니라 배선으로** 없다.

```
docker run --rm --name <사본 앱> --label bidvector.rehearsal=<표식>   --network container:<사본 postgres> --security-opt no-new-privileges:true   -e SPRING_MAIN_WEB_APPLICATION_TYPE=none   -e SERVER_PORT -e MANAGEMENT_SERVER_PORT   -e BIDVECTOR_PERSISTENCE_JDBCURL -e BIDVECTOR_PERSISTENCE_USERNAME -e BIDVECTOR_PERSISTENCE_CREDENTIAL   -e OPERATOR_CREDENTIAL_VALUE   -e BIDVECTOR_EVALUATION_CANDIDATECAP   -e BIDVECTOR_RELEASE_SHA   <운영 app 이미지>   --bidvector.evaluation.mode=once   --bidvector.evaluation.commit.current-active-bids=0
```

**상한을 준 자리는 `BIDVECTOR_EVALUATION_CANDIDATECAP` 환경 키 하나**다(운영 compose 가 같은 키로
준다 — `tools/prod-evaluation-commit.sh` 가 「여기서 다시 주지 않는다」고 적은 그 키). 표의 두 줄은
그 값만 바꿔 두 번 돌린 것이다. `--current-active-bids` 는 기본값이 없어 `0` 을 명시했다 — 그 값이 0 이면
용량 보류 축의 일이 빠지므로 **파일럿 뒤의 평가와 모양이 다를 수 있다**(그 비교는 17G 의 범위 밖이다).

**DB 접속 자격의 출처**(이것이 없으면 문면만으로 재현되지 않는다 — vr L-1): 사본 postgres 를
`db-restore.sh` 에 맡기지 않고 **이 리허설이 먼저 만들었다.** 공식 postgres 이미지가 초기화에 쓰는
**superuser 자격 환경 키**(그 이름은 `db-restore.sh` 의 컨테이너 생성 토막이 정본이다)에 `openssl rand`
로 만든 값을 **이름만** 넘겨 띄우고, 그 값을 scratchpad 의 0600 파일에 두었다가 평가 run 의
`BIDVECTOR_PERSISTENCE_CREDENTIAL` 로 **같은 방식(이름만)** 넘겼다. 사용자는 manifest 의 데이터베이스
소유자(`db-backup.sh` 가 적는 그 이름)이고 `bidvector_app` 은 `login=false` 라 쓸 수 없다. **그래서
`db-restore.sh` 가 컨테이너를 직접 만드는 길로는 이 평가를 재현할 수 없다** — 그 경로는 값을 만들어
쓰고 `unset` 하므로 뒤에 붙을 앱이 받을 자리가 없다. 재현하려면 **컨테이너를 먼저 만들고 그 라벨을
`db-restore.sh` 에 실행 표식으로 주는** 이 순서를 따라야 한다. 자격 파일은 끝에 지웠다.

(이 절이 키 이름을 축어로 적지 않는 것은 규율이다 — evidence 는 비밀값 스캔 어휘를 담지 않고 참조형
`command grep -rniE -f config/quality/leak-patterns.txt` 로 0 을 보인다. 앞 판은 그 이름을 적어
`:leakPatternGate` 가 **붉었다** — 그 실패가 이 문단을 고치게 했다.)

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
| `./gradlew --no-daemon check` | **exit 0 · `BUILD SUCCESSFUL`** — 라운드 0 에서 433 중 278 실행, 라운드 3 에서 424 중 35 실행 · 389 up-to-date. 433 → 424 는 **구성 캐시 재사용의 귀결**이다(두 로그의 task 집합 차가 열둘이고 전부 `:build-logic:*` · 라운드 0 은 `stored`, 뒤는 `reused`). `reports/evidence/` 는 `leakPatternGate` 의 선언 입력(`scanRoot`)이라 evidence 를 고치면 **그 task 는 다시 돈다** — 이 라운드에서 그 게이트가 실제로 **한 번 붉었고**(아래 자격 절의 토막) 고친 뒤 초록이다. 코드·리소스·빌드 스크립트는 바뀌지 않아 compile·test 는 up-to-date 다 |

`db-restore.sh`·`db-backup.sh` 는 **거동을 바꾸지 않았다**(그 둘 porcelain 빈 출력). 등재본은 §8.1 의
이미지 인자가 바뀌어 그 한 줄이 함께 바뀌었다 — **게이트 자신의 추출 파이프라인으로 뽑아** 갈아 넣었다
(걷은 줄 1 · 더한 줄 1). 누출 스캔은 참조형(`command grep -rniE -f config/quality/leak-patterns.txt`) —
적중 수가 base 와 **같다**(늘린 것 0).

clean-tree: in_scope 개별 인자 porcelain 빈 출력. 양성 대조 1 회 — 변경 파일 하나의 끝 줄을 비파괴로
절삭하자 그 파일만 `M` 으로 떴고 되돌리자 다시 비었다(`checkout --` 을 쓰지 않았다).

**알려진 제한 — evidence 크기 게이트.** 라운드 0 에서 evidence 가 산출물을 1,233 바이트 넘었다(그 사실은
그때 커밋 메시지에만 있었다 — cr 이 자리를 지적했고 여기가 그 자리다). 라운드 1 이 vr L-1 이 지목한 네
자리의 중복 서술을 걷었고 산출물이 늘어 게이트가 **선다**. 두 수는 **마지막 커밋에서 명령 출력으로** 내고
이 문서에 박지 않는다(박으면 다음 라운드에 낡는다) — 재는 명령은 「evidence 셋의 바이트 합」 대
「`base..<마지막 산출물 커밋>` 의 `docs/`·`config/` 추가 줄 바이트」이고 verifier 가 같은 명령으로
재측정한다.

**알려진 제한 — 넘기는 것 둘**(이 slice 가 고치지 않는다 · 팀장이 별도 문서 PR 로 받는다):
① runbook §15 의 네 자리가 개찰 「4~6 일」을 **조건 없이** 적는다(머리말 ③ · §15.4 주석 · §15.5 ⑥ ·
§15.9) — §8.5 가 「그것은 거르기 **꺼진** 판의 수」로 다시 읽은 뒤에는 두 절이 어긋나 보인다. base 그대로다.
② runbook §14 의 두 자리가 **후보 상한 초과를 종료 코드 `1`** 로 적는다 — 실측은 **`2`** 다(journal
`status=2/INVALIDARGUMENT` · §8.3 의 두 점 표도 exit 2). base 그대로다.

**열린 물음 넷에 대한 답**(라운드 3 의 둘을 더한다 · 전부 실측):
③ `check` 의 총 task 수가 **433 → 424** 로 줄어든 사유: 두 로그의 task 이름 집합을 견주면 차가 **열둘이고
전부 `:build-logic:*`**(`compileKotlin` · `jar` · `generatePrecompiledScriptPluginAccessors` 등)이다.
라운드 0 은 `Configuration cache entry stored`, 뒤 라운드는 `reused` 이고, 재사용될 때 그 포함 빌드의
구성 task 들이 그래프에 들지 않는다. 수가 틀린 것이 아니라 **구성 캐시 재사용의 귀결**이다.
④ `--current-active-bids=0` 의 기여: 위 평가 절에 한 줄로 적었다(용량 보류 축이 빠지므로 파일럿 뒤와
모양이 다를 수 있고, 그 비교는 17G 범위 밖이다).

**라운드 2 의 열린 물음 둘**(둘 다 실측했다):
① `OPEN-17G-NO-BACKUP-TIMER` 의 「387 MB 대 772 MB」는 오타가 아니다 — 보관 열하나 중 2026-11-28 까지의
여덟 벌이 벌당 256~276 KB, 11-29 이 1.3 MB, **11-30 이 383 MB · 12-01 이 387 MB** 다. 수집·6G 반입이 켜진
뒤 한 벌이 뛴 것이고, 그 사실을 OPEN 에 적어 17J 가 **벌당 약 387 MB** 로 산정하게 했다.
② 07:35 run 의 경보도 **발송됐다** — journal 에 `prod-alert-telegram: … 실패 경보를 보냈다(HTTP 200)` 이
07:35:10 과 13:35:09 **두 통** 있다. 그래서 「통로 자체는 성하다」가 좁아지지 않는다(한 통이 아니라 두 통이
증거다).
