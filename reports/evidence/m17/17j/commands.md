# M17 / 17J — commands

base `523aa121bbb3d9e76658655e09c817ccf66626ea`. 운영 DB·운영 볼륨·운영 백업 디렉터리에 대한 쓰기 0 ·
운영 postgres 에 `docker exec` 0 · `/etc`·systemd 무접촉 · `sudo` 0 · 운영 env 파일 값 미접촉.
운영 백업은 **읽기만** 했고, 컨테이너를 만든 자리는 전부 **버릴 사본**(다른 이름 · `--network none` ·
끝에 삭제)이다.

## 설계 검토 (구현 전)

- cmd: `_workspace/m17-17j/01_design.md` 작성 — (0) 위협 모델 경계 · (1) 보관 정리 술어는 **구성** ·
  (2) 우회·오작동 일곱 · (2b) 새 공개 표면 전수 · (3) 과잉·미달
- 핵심 결과: 지울 수 있는 것을 **여섯 조건의 동시 참**으로 정의하고, app 스택 축의 전제 넷은 두지 않기로
  판단(어긋나면 「백업이 없는 날」이 되고 postgres 덤프에 닿지 않는다)

## test 먼저 — 가드 단언 RED

- cmd: `./tools/prod-guards-check.sh`(두 스크립트가 **없는** 상태)
- exit: 2
- 핵심 결과: `BAD 40` 뒤 추출 원천 부재로 게이트가 **침묵하며** 죽었다 — 그 자리에 판정 불가(`exit 2`)
  가지를 세우고 다시

## 구현 뒤 — 전건

- cmd: `./tools/prod-guards-check.sh`
- exit: 0
- 핵심 결과: `통과 1187 · 어긋남 0`(base 는 1015 — 더한 단언 172)

## 현물 실측 ① — `pg_restore` 로 뜬 것을 읽는 두 걸음

재료는 운영 보관의 2026-12-01 반입 백업 한 벌(**읽기만**). 실행 자리는 `docker run --rm -i
--network none --entrypoint pg_restore <운영과 같은 digest 핀>` — 서버를 띄우지 않고 `--rm` 이 치운다.
운영 postgres 에는 손대지 않았다.

- cmd: `--list` 를 온전한 덤프에 · stdin 으로
- exit: 0
- 핵심 결과: TOC 302 줄 — **stdin 으로 선다**(아카이브를 컨테이너 안으로 복사할 필요가 없다)

- cmd: `--list` 를 절삭 덤프 넷에(100 B · 100 KB · 1 MB · 200 MB)
- exit: 1 · 1 · **0** · **0**
- 핵심 결과: TOC 를 지난 절삭은 **rc 0 에 TOC 302 줄** — 그 걸음만으로는 데이터 구간의 절삭이 보이지 않는다

- cmd: `-f /dev/null` 을 온전한 덤프에
- exit: 0
- 핵심 결과: 6 초 — 전수 순차 읽기의 비용

- cmd: `-f /dev/null` 을 절삭 덤프 셋에(1 MB · 200 MB · **한 바이트 모자란 것**)
- exit: 1 · 1 · 1
- 핵심 결과: 절삭을 **어디서든** 잡는다 → 읽기 점검을 두 걸음으로 만든 근거

## 현물 실측 ② — compose 호출 꼴 (가드의 가짜가 흉내 내지 않는 축)

- cmd: 복원 점검의 앞 판 꼴(`-f` 셋 + `-p` · 운영 env 없음) 로 `ps -aq postgres`
- exit: 1
- 핵심 결과: `${VAR:?}` 보간에서 선다 — 가드는 초록이었다(가짜 `docker` 는 보간을 흉내 내지 않는다).
  `-p` 하나로 바꿨다

- cmd: `-p` 하나로 `ps -aq postgres`
- exit: 0
- 핵심 결과: 운영 postgres 컨테이너 ID 한 줄

- cmd: 백업 래퍼의 꼴(`-f` 셋 + `-p` + `--env-file` + release 태그 export) 로 `ps -q postgres` ·
  `config --format json | jq -r .name`. **운영 env 파일을 쓰지 않았다** — 템플릿의 키 집합에서 만든
  자리값 파일로 돌렸다
- exit: 0 · 0
- 핵심 결과: 컨테이너 ID 한 줄 · 프로젝트 이름이 운영 덧쓰기의 `name:` 과 같다

## 현물 실측 ③ — 복원 점검이 17G 의 등식 결과를 재현하는가

- cmd: `./tools/prod-restore-check.sh --backup-dir <2026-12-01 반입 백업> --project <운영 프로젝트>`
- exit: 0
- 핵심 결과: 끝 줄 「측정 10가지 전부 일치」 · 1 분 52 초(17G 의 2~4 분 띠 안) · 고른 이미지가 운영
  컨테이너의 digest 핀과 같다

- cmd: 그 뒤 리허설 라벨 컨테이너 계수 · 사본 이름 계수 · 운영 스택 health
- exit: 0
- 핵심 결과: 둘 다 **0** · 운영 네 서비스 `healthy` 그대로

## 변이 실측 (바꿔치우기 · 통제군 포함)

정본은 `_workspace/m17-17j/02_impl_report.md` 의 표다. 변이는 전부 **커밋 뒤**에 넣고
`git status --porcelain` 빈 출력을 먼저 확인했으며, 매 변이 뒤 `git checkout --` 로 되돌리고 되돌림을
porcelain 으로 다시 확인했다. 넣은 직후 `git diff --numstat` 으로 **바꿔치웠음**(더하기만이 아님)을 쟀다.

- cmd: 라운드 1 — 통제군 1 + 변이 14
- exit: 0
- 핵심 결과: 통제군 `exit 0 · BAD 0` · 변이 **11 이 붉고 셋이 초록**(M3 심링크 · M5 정리 자리 ·
  M14 `--keep` 꼴). **셋 다 단언 쪽 결함**이었다 — 그 셋을 닫은 뒤 전건이 1150 → 1187 이 됐다

- cmd: 라운드 2 — 통제군 1 + 변이 6(앞 라운드의 셋을 **바꿔치우기로** 고친 판 + 새 단언 셋)
- exit: 0
- 핵심 결과: 여섯 **전부** 통제군보다 BAD 가 늘었다(델타 +1 · +6 · +4 · +1 · +2 · +2). **절대값이
  아니라 같은 조건의 통제군과의 델타로 읽는다** — 이 라운드는 다른 레인이 전건 Gradle 을 동시에
  돌려 통제군 자체가 `BAD 28` 이었다(아래)

- cmd: 그 28 의 정체 — 호스트가 조용해진 뒤 같은 커밋에서 전건 재실행
- exit: 0
- 핵심 결과: `통과 1187 · 어긋남 0`. 28 은 전부 **신호 경로(HUP) 단언**이다

- cmd: **그 원인의 정정**(verifier r1 L-8). 「부하에 민감하다」는 틀린 진술이었다 — verifier 가
  `nohup bash tools/prod-guards-check.sh` 로 **정확히 28 · 전부 HUP 단언**을 재현하고, 자기 전건
  Gradle(load 3~7)과 겹친 가드는 1187/0 임을 쟀다. 원인은 **`nohup` 이 SIGHUP 무시를 상속시킨 것**
  이고(그 라운드의 변이 드라이버를 `nohup` 으로 띄웠다) 부하가 아니다
- exit: 0
- 핵심 결과: 이 라운드의 변이 드라이버는 **`nohup` 없이**(`setsid`) 돌렸고 통제군이 `1257 · 0` 이다 —
  같은 호스트·같은 명령에서 28 이 사라졌다(원인 진술의 확증)

## 게이트 등재본

- cmd: `config/quality/runbook-prod-path-lines.txt` 를 **게이트 자신의 추출 파이프라인**으로 재생성
  (펜스 토글 awk → 경로 필터 → 공백 정규화 → `LC_ALL=C sort`)
- exit: 0
- 핵심 결과: 66 → 72 줄(새 7 · 사라진 1) — 손으로 적은 줄 0

- cmd: 비밀값 스캔 — `grep -rniE -f config/quality/leak-patterns.txt reports/evidence/m17/17j docs/runbook/m7-7f-production.md tools/prod-backup.sh tools/prod-restore-check.sh`
- exit: 1
- 핵심 결과: 일치 0

## acceptance (계약의 셋)

- cmd: `./tools/prod-guards-check.sh`
- exit: 0
- 핵심 결과: `통과 1187 · 어긋남 0`

- cmd: `for f in <여섯 파일>; do bash -n "$f" || exit 1; done` — **파일마다 한 호출**이다.
  `bash -n f1 f2 …` 는 **첫 파일만** 본다(실측: 깨진 파일을 둘째로 두면 rc 0 · 단독으로 두면 rc 2)
- exit: 0
- 핵심 결과: 여섯 파일 구문 오류 0

- cmd: `./gradlew check`(빌드 자리 래퍼 경유 · `--no-daemon`)
- exit: 0
- 핵심 결과: `BUILD SUCCESSFUL` · 433 actionable tasks(278 executed · 155 from cache) ·
  `:leakPatternGate` 실행(UP-TO-DATE 아님) · 38m47s(다른 레인의 전건 Gradle 과 겹친 시간이다)

## rollback 실측

정본은 `rollback.md` 의 표다. 버릴 clone 에서 ①~⑥ 을 끝까지 돌렸고 **`write-tree` 가 base tree 와
같다**(바이트 동일).

- cmd: `git restore --source=<base> --staged --worktree -- <in_scope 여덟 경로>` → ①~⑥
- exit: 0
- 핵심 결과: D 3 · M 5 · base diff 0 줄 · 트리 해시 동일 · 되돌린 트리의 가드 `통과 1015 · 어긋남 0` ·
  되돌린 트리의 `./gradlew check` `BUILD SUCCESSFUL`

## 빌드 자리와 호스트 점검

- cmd: 빌드 전 **별도 호출** 셋 — `pgrep -a java | command grep -e gradle-wrapper.jar -e
  GradleWorkerMain` · `free -m` · `ps -eo pid,rss,args --sort=-rss | head`
- exit: 1 · 0 · 0
- 핵심 결과: 내 빌드 시작 시점에 다른 Gradle 0 · available 18 GB · swap free 5.1 GB(둘 다 문턱 위).
  빌드 중에 다른 레인이 자리를 하나 더 잡아 available 이 5.2 GB 까지 내려갔으나 swap free 는 4.8 GB
  로 유지됐고 OOM 은 없었다

- cmd: 빌드 뒤 잔존 확인 — `pgrep -af GradleDaemon` · `pgrep -af gradle-wrapper.jar` ·
  `docker ps -aq --filter label=bidvector.rehearsal`
- exit: 1 · 1 · 0
- 핵심 결과: 셋 다 **0** — daemon·wrapper·사본 컨테이너 잔존 없음

- cmd: 운영 타이머 창 확인 — `systemctl list-timers 'bidvector-*'`
- exit: 0
- 핵심 결과: 사본 컨테이너는 00:30 타이머가 끝난 뒤(01:58)에만 띄웠고, 두 Gradle 은 05:30 앞 20 분
  (05:10) **전에** 끝냈다(05:00)

## 술어·변이 실측

술어 하나하나를 양성·음성 대조로 재고, 가드가 그 술어를 **바꿔치웠을 때** 붉는지를 변이로 잰다.
판정 전문과 처분은 `_workspace/m17-17j/` 에 있다.

- cmd: 심링크 술어의 표준 실측(문법 정규형 `realpath -ms` == 실경로 `readlink -f`)
- exit: 0
- 핵심 결과: `link`·`link/`·`link/./`·`parent/plink/sub` 거절 · `real`·`real/`·`real/./`·`real/sub/..` 통과

- cmd: 개행 든 이름의 열거 — 옛 꼴(`-printf '%f\n'`) ↔ 새 꼴(`%f\0`)
- exit: 0
- 핵심 결과: 같은 fixture 에서 **3 항목 → 2 항목**(옛 꼴이 후보를 부풀렸다)

- cmd: 이름 꼴 술어의 양성·음성 대조(개행 둘 꼴 · 접두 · 접미 · 공백 · staging)
- exit: 0
- 핵심 결과: 정기 이름만 받고 나머지 여섯 거절. **앞 라운드의 「개행을 받는다」 실측은 거짓이었다** —
  `sed` 인용이 어긋나 정규식 추출이 **빈 값**이었고 빈 정규식은 전부 통과한다(뽑은 값의 비공허를 먼저
  보지 않은 탓 · 그 정정을 커밋 하나로 남겼다)

- cmd: `_bk_measure` 의 jq 식 양성·음성 대조(아홉 입력)
- exit: 0
- 핵심 결과: 정상 두 표 → `2 15` · 빈 tables → `0 0` · 그 밖 일곱(tables 부재 · measurements 부재 ·
  배열 · rows 비수치 · rows 부재 · 깨진 JSON · 빈 파일) **전부 판정 불가**

- cmd: 「가장 최근 정기 백업의 나이」 한 줄의 양성·음성 대조 넷
- exit: 0
- 핵심 결과: 빈 보관 → 「없다」 · 정기 벌 하나 → 시각 · **손 디렉터리가 더 새것이어도 정기 벌을 집는다**
  (옛 glob 판은 그 손 디렉터리를 집었다 — fail-open) · 최신 벌에 manifest 없음 → 「manifest 가 없다」

- cmd: SIGTERM 뒤 flock 해제(cr r1 O-2) — 프로세스 **그룹**에 TERM(systemd 의 cgroup 꼴)
- exit: 0
- 핵심 결과: 쥔 동안 경합 `200`(양성 대조) · 죽은 뒤 `rc 0` = **풀렸다**. 첫 탐침의 「남았다」는
  거짓이었다 — `exec sleep` 이 cmdline 을 바꿔 `pgrep -f` 가 못 찾았고 그 `sleep` 이 fd 를 쥐고 있었다

- cmd: **verifier r1 의 변이 여덟 재현**(A·C·D·E·F·G·H·J · 바꿔치우기 · `nohup` 없이 · 통제군 먼저)
- exit: 0
- 핵심 결과: 통제군 `1257 · 0` · **여덟 전부 붉다**(BAD 3·1·3·4·2·6·1·2). 정본 표는 `05_fix_r1.md`

- cmd: **verifier r2 의 변이 아홉 + 이 라운드의 새 술어 다섯**(바꿔치우기 · `nohup` 없이 · 통제군 먼저)
- exit: 0
- 핵심 결과: 통제군 **초록** · **열넷 전부 붉다**. 앞 라운드에 초록이던 둘(N1·N5)이 붉어졌고,
  경합 변이 N8 의 **고유** 붉음을 셌다. 정본 표는 `08_fix_r2.md`

- cmd: **가드 연속 20 회**(vr r2 H-1 — 벽시계 의존을 걷은 뒤의 결정성)
- exit: 0 (20/20)
- 핵심 결과: `rc=0 … 어긋남 0` 인 줄이 **20 줄 가운데 20** · 그 꼴이 아닌 줄 **0**. 앞 판의 비율은
  가드 15 회 중 3(20 %)이었다. 회당 153~242 초(다른 레인의 Gradle 빌드와 겹친 구간 포함)

- cmd: 가드 뒤 공유 잠금 자리의 내 파일 수(`ls -1 /run/lock/bidvector-v2/`)
- exit: 0
- 핵심 결과: **0** — 남은 것은 운영 래퍼의 `prod.bidvector-v2-prod.lock` 하나다. 이 라운드에 가드의
  백업·복원 점검 잠금을 **자기 임시 트리**로 옮겼다(`prod-env.sh` 는 고치지 않았다 — 사본 한 줄)

- cmd: `docker rm -f <없는 컨테이너>` 의 종료 코드(cr r2 O-1 · 없는 이름 둘 · `-v` 포함)
- exit: 0
- 핵심 결과: **rc 0**. stderr 에 「No such container」가 오지만 종료 코드는 0 이다 — 지적의 전제(비-0)가
  틀렸고 cr L-3 의 「스스로 사라지는 경쟁」은 `3` 을 만들지 않는다(docker 29.5.1)

- cmd: `docker run --rm` 가 **신호에** 사본을 치우는가(cr r2 O-2 · scratch 의 라벨 컨테이너 · client TERM)
- exit: 0
- 핵심 결과: **치우지 않는다** — client 가 죽어도 컨테이너는 계속 돈다(TERM 뒤 `Up 6 seconds`). 라벨이
  필요한 이유의 실측 근거다(runbook 알려진 제한 13). 탐침 컨테이너는 끝에 치웠고 잔존 0

- cmd: `bash -n f1 f2 …` 의 범위(vr r2 low 1 — 양성 대조)
- exit: 0
- 핵심 결과: 깨진 파일을 **둘째**로 두면 rc **0** · 단독으로 두면 rc **2**. acceptance 를 파일마다 한
  호출로 바꿨다

- cmd: 가드가 남기던 잠금 파일(`/run/lock` 은 레인 공유 tmpfs 다) — 치움 전·후
- exit: 0
- 핵심 결과: **12 개 → 0 개**(남는 것은 운영 래퍼들이 만드는 프로젝트 잠금 하나). 그 치움을 `flock` 을
  **이름**으로 부르던 판은 조용히 지나갔다(그 함수가 바로 위에서 `$T` 를 지워 PATH 앞의 가짜가 이미
  없다 — 절대 경로로 고쳤다)

- cmd: acceptance 셋(마지막 산출물 커밋에서 · `bash -n` 은 **파일마다 한 호출** · `check` 는 `--continue`)
- exit: 0 · 0 · 0
- 핵심 결과: 가드 `통과 1313 · 어긋남 0` · `bash -n` 여섯 파일 각각 통과 · `./gradlew check`
  `BUILD SUCCESSFUL` · 로그에 `FAILED` **0 줄**

- cmd: rollback 재실측(버릴 clone · 실측 HEAD = 마지막 산출물 커밋)
- exit: 0
- 핵심 결과: ① 0 · ② 열 줄(인자 여덟 가운데 evidence 는 디렉터리다 — 수는 그 명령이 낸다) ·
  ③ diff 0 줄 + **`write-tree` == base tree** · ⑥ 되돌린 트리의 가드 `1015 · 0`

- cmd: 라운드 중에 **운영 반입이 하나 늘었다**(다른 레인) — 읽기만 확인
- exit: 0
- 핵심 결과: `2026-12-02T07:50:32` 반입으로 `current` 가 바뀌고 반입 백업이 하나 늘었다(11 → 12).
  이 레인은 운영에 쓰기 0 이고, 그 반입과 섞인 측정은 없다(사본 컨테이너는 그보다 여섯 시간 앞이다)
