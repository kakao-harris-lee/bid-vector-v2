# M17 / 17J — 정기 백업 타이머 (운영 래퍼 · 보관 · 복원 점검 스크립트)

```yaml
milestone: M17
slice: 17j-backup-timer
base_sha: 523aa121bbb3d9e76658655e09c817ccf66626ea   # main, PR #225(17G) 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - tools/prod-backup.sh                 # 신설 — 정기 백업 래퍼(잠금 · 반입 트리 · 보관 · 종료 코드)
  - tools/prod-restore-check.sh          # 신설 — runbook §8.1 의 복원 점검 블록을 스크립트로(아래 D-6)
  - tools/prod-env.sh                    # 공유 술어를 더 뽑을 때만(거동 무변경 — 가드 계수로 증명)
  - tools/prod-guards-check.sh           # 새 거동의 단언
  - tools/db-backup.sh tools/db-restore.sh   # 래퍼가 필요로 하는 표면이 없을 때만(거동 변경은 계약 갱신 뒤)
  - docs/runbook/m7-7f-production.md     # §8 — unit·timer·drop-in 문면 · 활성화 · 보관 · 끄는 법
  - config/quality/                      # runbook 줄 등재본
  - docs/discovery/capability-map.md     # OPEN-17G-NO-BACKUP-TIMER 의 상태 · 새 OPEN
  - milestone-17.md                      # 17J 결과 한 문단
  - reports/evidence/m17/17j/
out_of_scope:
  - /etc · systemd 의 실제 설치 · sudo — slice 안에서는 0. 설치·활성화는 머지·반입 뒤 runbook 단계(운영자).
  - 운영 DB·운영 볼륨·운영 백업 디렉터리에 대한 쓰기 0 — 실측은 가짜 `docker`·임시 디렉터리·버릴 사본에서.
  - host 밖 사본(17L) · 미실행 경보(17K) · 앱 코드·마이그레이션.
  - runbook §2·§14·§15 의 넘겨받은 문면 셋(빌드 전 점검 술어 · 종료 코드 표기 · 「4~6 일」) — 팀장의 별도 문서 PR.
acceptance_commands:
  - ./tools/prod-guards-check.sh
  - for f in tools/prod-backup.sh tools/prod-restore-check.sh tools/prod-env.sh tools/prod-guards-check.sh tools/db-backup.sh tools/db-restore.sh; do bash -n "$f" || exit 1; done
  - ./gradlew check
rollback: reports/evidence/m17/17j/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17J · `OPEN-17G-NO-BACKUP-TIMER`. 백업은 release 반입 때만 뜬다 — 장애 때 잃는 구간이
「마지막 반입 이후 전부」이고 상한이 없다(17G 실측: 최근 간격 0.1~61.8 시간, 그 앞에 452 시간). runbook §8 은
「정기 백업을 host 타이머로」라고 적었으나 unit 문면도 래퍼도 없었다.

## 실측한 사실 (17G · 2026-12-01)

- 백업 한 벌은 약 387 MB 이고 데이터와 함께 자란다(앞 여덟 벌은 빈 DB 라 256~276 KB — 그 수로 보관을 잡지 않는다).
- 복원 + 등식 점검은 2~4 분. 지금 보관 디렉터리에 반입 백업 열하나가 있고 `index` 가 release 와 경로를 잇는다.
- 주기 unit 은 일곱이고 실패 경보(`OnFailure`)는 service 여섯에 걸려 있다(runbook §9.5 의 통로).

## 결정

- **D-1 래퍼는 15U·16A 의 꼴을 따른다.** 잠금 둘 · manifest · 반입 트리 단언 · 신호 trap · 값 없는 플래그 = 3 ·
  종료 코드 번역. 그 술어는 `tools/prod-env.sh` 의 것을 **공유**한다(사본을 만들지 않는다 — 공유로 뽑으면 기존
  래퍼의 가드 단언 수가 그대로임을 보인다). 실제 덤프는 `tools/db-backup.sh` 가 뜬다(두 번째 구현 없음).
  **수집·평가 run 과 겹쳐도 서는가**를 정한다: 백업은 읽기라 막지 않되, 반입(`prod-deploy`)과는 잠금으로
  직렬이다.
- **D-2 정기 백업은 자기 이름 꼴을 갖는다.** 반입 백업(`<시각>-pre-rel-<id>` · `index` 에 등재)과 **이름으로
  갈리게** 하고(예: `<KST 시각>-scheduled`) 그 꼴을 한 곳에서 정의한다. 보관 정리는 **그 꼴만** 본다.
- **D-3 보관은 래퍼가 닫는다 — 둘로 묶는다.** ⓐ 최근 N 벌(인자 · 기본값 없음 — 미설정이면 기동 실패)
  ⓑ 뜨기 **전에** 여유 공간 하한(인자)을 재서 모자라면 뜨지 않고 실패한다(디스크를 채워 운영 DB 를 멈추는
  백업은 백업이 아니다). 정리는 **새 벌이 성한 것을 확인한 뒤에만** 돈다(새 벌이 깨졌는데 옛 벌을 지우지
  않는다). 지우기 전에 대상을 열거하고, 대상 가운데 하나라도 정기 꼴이 아니거나 `index` 에 등재돼 있거나
  보관 디렉터리 밖(심링크 포함)이면 **아무것도 지우지 않고 멈춘다**.
- **D-4 뜬 것이 읽히는지 그 자리에서 본다.** 덤프가 끝까지 쓰였는가(`pg_restore --list` 류의 읽기 점검 —
  **운영 postgres 컨테이너의 이미지 참조로 띄운 버릴 컨테이너에서**. 계약의 처음 문면은 「컨테이너
  안에서」였고 수정 라운드 1 이 그 자리를 운영 cgroup 밖으로 옮겼다 — cr r1 M-5) · manifest 의 표 수·행 수가 직전 정기 벌과 견줘 **줄지 않았는가**(줄면 경보 — 표가 통째로
  사라지는 사고를 조용히 넘기지 않는다. 문턱은 인자). 복원 리허설을 매번 돌리지는 않는다.
- **D-5 값(테스트 단계 위임 — 레인이 제안하고 팀장이 확정).** 주기 하루 한 번 · 시각은 개찰 승격(05:30)과
  아침 사슬(07:10~07:40) **사이**에서, 실측 소요(덤프 + 지문)에 여유를 둔 값. 보관 벌 수는 387 MB × N 과
  디스크 여유에서. 실패 경보는 기존 `OnFailure` 통로. 「가장 최근 정기 백업의 나이」를 한 줄로 읽는 명령을
  runbook 에 둔다(17K 가 그 원천을 읽는다).
- **D-6 §8.1 의 복원 점검 블록을 스크립트로 옮긴다**(17G verifier r4 권고 · 팀장 채택). 그 블록은 네 라운드
  동안 셸 거동으로 매번 새 구멍을 냈고(`ps -q` · 텍스트 추출 · 대화형 `:?`) runbook 산문 안에서는 가드가
  줄 문자열의 등식만 잡는다. `tools/prod-restore-check.sh`(`set -euo pipefail`)가 이미지 참조의 네 갈래
  (도는 중 / 멈춤 / 컨테이너 없음 → compose 의 digest 핀 / 둘 다 없음 → 사유와 함께 종료) · 사본 격리 단언 ·
  라벨 조건부 치움을 갖고, **네 갈래와 치움을 가드의 셸 test 가 가짜 `docker` 앞에서 잠근다.** runbook 에는
  호출 한 줄과 읽는 법만 남긴다. 17G r4 의 low 셋(보간 꼴 image 값 · 변이 표의 한 칸 · rc 표기)이 여기서 닫힌다.
  **거동은 17G 가 실측한 것과 같아야 한다** — 같은 백업에서 등식 10 가지가 같은 결과를 내는지 버릴 사본으로 잰다.
- **D-7 정기 백업의 대상을 반입 백업도 쓴다면** 그것은 이 slice 가 아니다 — `prod-deploy.sh` 의 백업 단계는
  건드리지 않는다(되돌림의 원천이다).

## 하네스 레인 변경

**없음.** 리뷰 요청 시점에 재확인했다 — `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가
**0 건**이다. 그래서 rollback 이 되돌리지 않는 하네스 경로가 없고, `base..HEAD` 의 커밋 집합이
곧 in_scope 경로의 변경이다.

## 계약 갱신 (리뷰 요청 시점)

- **`tools/prod-env.sh`·`tools/db-backup.sh`·`tools/db-restore.sh` 를 건드리지 않았다.** in_scope 가
  「공유 술어를 더 뽑을 때만」·「래퍼가 필요로 하는 표면이 없을 때만」으로 허락한 셋인데 그 조건이
  서지 않았다 — 보관 정리 술어의 호출자는 하나이고, 두 DB 스크립트의 표면은 그대로 충분했다.
  세 파일의 diff 가 **0 줄**이다(거동 무변경의 증명이 가드 계수가 아니라 빈 diff 다).
- **D-5 의 값 넷은 제안이다**(계약 그대로 — 레인이 제안하고 팀장이 확정한다). runbook §8.7 의 「값을
  어디서 가져왔는가」 표에 제안값과 유도를 넣었고 구현 보고가 같은 표를 든다.
- **설계 판단 둘을 함께 확정해야 한다**(값이 아니라 배선이다): ⓐ `10-defer.conf` 를 두지 않아 **미룸이
  운다**(다른 여섯 갈래와 반대 — 하루 한 번인 갈래의 미룸은 그날 백업이 없는 날이다) ⓑ `After=` 를
  두지 않는다(백업은 읽기라 사슬의 어느 쪽에 서도 옳다).
- **읽기 점검이 걸음 둘이 됐다.** D-4 의 「덤프가 끝까지 쓰였는가」를 실측이 둘로 갈랐다 — `--list` 는
  TOC 만 읽어 데이터 구간의 절삭을 보지 못한다(실측). `pg_restore -f /dev/null` 전수 읽기를 더했다.
- **`--prune-only` 를 더했다**(계약에 없던 공개 표면 하나). 사유와 그것이 허락하는 것은 구현 보고의
  「새 public 표면」 절에 있다 — 운영 필요이고 지우는 술어를 늘리지 않는다.

### 수정 라운드 2 가 더하는 갱신 초안 (팀장 확정 대상)

verifier r2 low 9 가 지적한 「보고·계약에 없는 새 공개 표면」과 팀장 결정 다섯이 만드는 계약 변경이다.
**운영자가 보거나 만들 수 있는 자리**만 적는다 — 가드 안의 fixture 는 공개 표면이 아니다.

- **새 공개 표면 ① 배제 잠금 파일** `/run/lock/bidvector-v2/prod.restore-check.excl.lock`.
  `tools/prod-restore-check.sh` 가 쥐고 `tools/prod-backup.sh` 의 보관 정리가 **비차단으로** 시험한다.
  tmpfs · 0 바이트 · 재부팅에 사라진다. **어느 래퍼도 이 파일을 지우지 않는다**(지우면 상호 배제가
  inode 로 갈린다). 이름의 **점**이 compose 프로젝트 이름 공간과의 가름이다. runbook §8.1 의 고아
  판별 절차가 이 경로를 쓴다.
- **새 공개 표면 ② 읽기 점검의 버릴 컨테이너.** 백업 run 마다 **두 번** 뜬다(`--list` · 전수 읽기).
  `--rm --network none --security-opt no-new-privileges:true --label bidvector.readcheck=<KST 시각>
  --memory 1g --cpus 2 --entrypoint pg_restore <운영 postgres 의 이미지 참조>`. 이름은 주지 않는다
  (한 run 에 둘이라 고정 이름은 충돌한다) — **라벨이 잔존을 찾는 축**이고, `--rm` 이 신호에 발화하지
  않는다는 것을 2026-12-02 에 실측했다(docker 29.5.1 · client TERM 뒤 컨테이너가 계속 돈다).
- **종료 코드 `2` 를 더했다**(`--prune-only` 가 한 줄도 못 돌렸다 = 미룸). 백업 표에서 비어 있던 수이고
  복원 점검의 `2` 와 같은 뜻이다. **정기 run 의 같은 상황은 `0`** 으로 남긴다(팀장 결정 2) — 그 대가
  (그 사실이 경보 경로에 오지 않는다)를 runbook §8.7 알려진 제한 11 에 적었다.
- **acceptance 를 고쳤다**(vr r2 low 1): `bash -n f1 f2 …` 는 **첫 파일만** 본다(실측 — 깨진 파일을
  둘째로 두면 rc 0, 단독으로 두면 rc 2). 파일마다 한 번 도는 꼴로 바꿨다. **계약 줄로 둔다**: 이
  저장소에서 `bash -n` 을 acceptance 로 쓰는 자리는 파일마다 한 호출이다.
- **가드가 이 host 의 공유 잠금 자리를 쓰지 않는다**(팀장 결정 1 · vr r2 M-3 · cr r2 M-5). `$T` 아래
  가짜 트리의 `prod-env.sh` **사본 한 줄**로 잠금 자리를 옮겼다 — `tools/prod-env.sh` 는 **고치지
  않았다**(D-7 · diff 0 유지). 남은 것 하나를 팀장 판단으로 올린다: 가드의 **프로젝트 잠금**
  (`prod.bv-guards-check-<pid>.lock`)은 **여전히 진짜 자리**에 만들어진다. 그것은 M9 부터의 설계이고
  (가드 머리말이 「세 스크립트가 고정 절대 경로를 쓰는 것이 설계다」라고 적는다) PID 로 고유해 **고정
  이름을 공유하지 않으므로** 이 라운드의 지적 축(공유 고정 이름)이 아니다. 그 자리까지 옮기려면 1000
  여 단언의 모집단과 `_require_lock_dir` 의 설계를 함께 바꿔야 해서 이 slice 의 범위로 보지 않았다.
