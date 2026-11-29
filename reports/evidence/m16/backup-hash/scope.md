# M16 / backup-hash — 백업 manifest 의 표 내용 해시가 표 크기에서 죽는다 (반입 차단 수선)

```yaml
milestone: M16
slice: backup-hash
base_sha: 10339dfd5314b17fc216e25524ce79a1c8859f0a   # main, PR #214 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - tools/db-backup.sh                  # 표 내용 해시의 계산 꼴
  - tools/db-restore.sh                 # manifest 형식 단언·비교가 새 꼴을 알아야 하면
  - tools/db-rehearsal.sh               # 위와 같은 사유로만
  - tools/prod-guards-check.sh          # 거동 단언(가짜 앞) — 해당 절이 있으면
  - docs/runbook/                       # 백업·복원 절의 그 문장(해시의 뜻이 바뀌면)
  - docs/discovery/capability-map.md
  - reports/evidence/m16/backup-hash/
out_of_scope:
  - 덤프 자체(`pg_dump`·`roles.sql`)와 복원 절차의 거동 — 바꾸지 않는다. 바뀌는 것은 **대조에 쓰는 지문의 계산법**뿐이다.
  - 운영 DB·운영 백업 디렉터리(`/var/lib/bidvector-v2/backups/**`) — 읽지도 쓰지도 않는다. 실측은 버릴 postgres 와
    16A0 예행 사본(`m16-16a0-pg-subset` — 읽기 질의만)에서.
  - 앱 코드 · 마이그레이션 · /etc · sudo · 조달청 호출.
acceptance_commands:
  - bash -n tools/db-backup.sh tools/db-restore.sh tools/db-rehearsal.sh
  - ./tools/prod-guards-check.sh
  - ./gradlew check                     # evidence·runbook 을 훑는 게이트
  - (CI) container job 의 백업·복원 예행 step(`tools/db-rehearsal.sh` 를 부르는 그 step) — 명령은 ci.yml 그대로
  - (실행 증거) 아래 완료 기준 1~3
rollback: reports/evidence/m16/backup-hash/rollback.md
```

## 무엇이 깨졌는가 (2026-11-29 23:26 운영 실측)

`rel-10339dfd5314` 반입이 **직전 DB 백업에서 멈췄다**(반입 0 · 운영은 `rel-79873c552931` 그대로 · `/srv` 는 그 커밋으로
되돌렸다). 문면: `ERROR: out of memory — Cannot enlarge string buffer containing 1073735384 bytes` → `manifest 조립 실패`.
`db-backup.sh` 의 표별 지문이 `sha256(string_agg(r::text, chr(10) order by r::text))` — **표 전체를 한 문자열로 모은다**.
PostgreSQL 의 문자열 한도는 1 GB 이고 16A0 이 원문 3,151,982 행을 옮긴 뒤 `raw_observation` 이 그것을 넘는다. 16A0 의
`prod-backup` 은 반입 **전**이라 섰다. 지금은 **어떤 백업도 뜰 수 없고**, 반입·되돌림이 모두 그 백업에 걸려 있다.

## 결정

- **D-1 지문을 「행 지문들의 지문」으로 바꾼다.** 행마다 고정 길이 지문을 내고 그것들을 정렬해 모은 것의 sha256.
  문자열 한도는 표 **바이트**가 아니라 **행 수 × 지문 길이**의 함수가 된다. 그 한도(약 1 GB ÷ 지문 길이)에도 닿지
  않게 **묶음으로 접는 꼴**(예: 행 지문의 앞자리로 가른 묶음마다 지문 → 묶음 지문들의 지문)을 쓰고, 한 묶음이
  한도에 닿기 전에 스스로 멈추는 상한 단언을 둔다. 꼴은 레인이 고르되 **결정적**(행 순서·물리 배치·병렬 계획과
  무관)이어야 한다.
- **D-2 지문의 꼴을 manifest 가 이름으로 싣는다.** 옛 백업의 manifest 는 옛 꼴이다. 비교는 **양변이 같은 꼴일 때만**
  등식으로 판정하고, 꼴이 다르면 「어긋남」이 아니라 **「비교 불가 — 꼴이 다르다」**로 가른다(그 표의 행 수 등식은
  그대로 잰다). 복원본의 측정은 지금처럼 같은 스크립트가 다시 재므로 새 백업 ↔ 새 복원은 언제나 같은 꼴이다.
  **옛 꼴의 백업을 새 스크립트로 복원해 대조하는 길**(지금 운영에 있는 백업들이 그것이다)이 서야 한다 — 행 수와
  나머지 축(스키마·권한·제약·덤프 바이트 해시)은 그대로 등식이고, 내용 지문만 「옛 꼴이라 재지 않았다」로 공시한다.
- **D-3 판정력을 잃지 않는다.** 한 행의 한 칸을 바꾸면 지문이 달라진다(음성 대조). 행 하나를 지우거나 더하면
  달라진다. 같은 내용을 다른 물리 순서로 넣어도 같다.
- **D-4 소요·메모리를 잰다.** 예행 사본의 `raw_observation`(3.15M 행)에서 벽시계와 서버 메모리. 운영 반입의
  wait-timeout 과 부딪치지 않는지 본다(백업은 반입 **앞** 단계다).

## 위협 모델 경계

방어하는 것: 백업이 뜨지 않는 것 · 떴는데 복원본과의 대조가 공허한 것(다른 내용인데 같은 지문 / 꼴이 달라 조용히
건너뜀). 방어하지 않는 것: sha256 의 충돌 · 백업 디렉터리를 쥔 운영자.

## 완료 기준

1. 1 GB 를 넘는 표를 가진 DB 에서 백업이 선다 — 예행 사본(읽기 질의만: 스크립트의 지문 질의를 그 사본에 돌려
   값이 나온다)과, 버릴 postgres 에 그 크기를 **합성으로** 만들어 `db-backup.sh` → `db-restore.sh` 왕복 한 번.
2. 음성 대조 셋(D-3)과 「옛 꼴 manifest ↔ 새 스크립트」 한 판(D-2 — 비교 불가로 가르고 종료 코드·문면이 어긋남과 다르다).
3. 기존 예행(CI container job 의 그 step)이 그대로 초록.

## 리뷰 경로

데이터 백업·복원은 되돌리기 어려운 경로다 → verifier ∥ code-reviewer + **Codex 대체 sonnet 통합 리뷰**.

## 하네스 레인 변경

(없음.)

## 계약 갱신 ① (2026-11-30 — 후속 PR, 브랜치 `fix/db-backup-golden-probe-breadth` · base `daefb66d3`)

#217 은 verifier r2 `ready-for-review` 에서 머지됐다(운영이 어떤 백업도 뜰 수 없는 상태였다). 그 판정이 넘긴 둘을
이 후속이 닫는다. 지문 **계산은 바꾸지 않는다**(값 불변이 조건이다).

- 골든 탐침의 폭: 탐침 행이 짧은 ASCII 뿐이라, 그 밖(NULL · 빈 문자열 · 인용 · 개행 · 넓은 행 · 별칭과 같은 이름의
  열)에서만 틀리는 계산 변이 다섯이 리허설을 초록으로 지났다. 탐침에 그 축들을 넣고 골든 유도가 그 값들의 텍스트
  꼴을 **서버에 묻지 않고** 낸다. 다섯 변이가 붉어야 한다.
- 「아는 꼴만」의 문면: 꼴 칸이 없거나 비객체이거나 옛 이름을 적으면 여전히 옛 꼴로 접힌다 — 「닫았다」는 과장이다.
  옛 꼴 판정에 표별 칸의 이름을 함께 요구하는 구조 수선은 **진짜 옛 백업의 복원이 그대로 서는 것**을 먼저 재현한
  뒤에만 한다.
