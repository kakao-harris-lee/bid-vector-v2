# M17 / 17G — 복원·백필 리허설 (RTO·RPO 실측)

```yaml
milestone: M17
slice: 17g-restore-rehearsal
base_sha: a59114d35e3cfd805f5a6d966f987fc371810755   # main, PR #222 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - docs/runbook/m7-7f-production.md     # 복구 절: 실측한 수 · 순서 · 공백 메우기 판단
  - tools/prod-guards-check.sh           # runbook 문면을 무는 단언이 바뀌면
  - config/quality/                      # runbook 줄 등재본이 바뀌면
  - tools/db-restore.sh tools/db-backup.sh   # 리허설이 결함을 드러낼 때만(거동 변경은 계약 갱신 뒤)
  - docs/discovery/capability-map.md     # OPEN 이 생기면
  - reports/evidence/m17/17g/
out_of_scope:
  - 운영 DB·운영 볼륨에 대한 **쓰기 0** — 복원은 버릴 사본(다른 compose 프로젝트 이름 · 다른 볼륨)에만 한다.
  - 조달청 실호출 0 — 공백 메우기는 **실제로 돌리지 않는다**(한도를 쓴다). 소요는 이미 있는 run 기록에서 낸다.
  - /etc·systemd 무접촉 · sudo 0. 운영 host 에서 운영자가 쳐야 서는 단계는 runbook 에 절차로 적고 멈춘다.
  - 이중화·다른 host 로의 이전 · SLO 수치의 선언.
acceptance_commands:
  - ./tools/prod-guards-check.sh
  - bash -n tools/db-restore.sh tools/db-backup.sh tools/prod-guards-check.sh
  - ./gradlew check
rollback: reports/evidence/m17/17g/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17G. 백업은 매 반입마다 뜨지만 **복원에 걸리는 시간과 잃는 구간을 잰 적이 없다**(리뷰
§6.3 E · §10 「복구」). 단일 host 라 정지는 수집·제안·알림을 함께 멈춘다.

## 결정

- **D-1 복원은 가장 최근 운영 백업을 버릴 사본에 올린다.** 운영 컨테이너·볼륨·포트와 이름이 겹치지 않음을
  **올리기 전에** 단언한다(겹치면 멈춘다). 백업 파일은 읽기만 한다. 착수 전에 디스크·메모리 여유를 재고
  (host 는 22 GB · 다른 세션과 나눠 쓴다) 모자라면 시작하지 않고 보고한다.
- **D-2 재는 것.** ① 복원 명령의 벽시계 시간과 백업 크기 ② 복원 뒤 앱이 그 DB 로 서는 데까지(마이그레이션
  판 확인 · health) ③ 내용 등식 — 복원본의 표별 행 수·내용 해시가 백업 시점의 기록과 같은가(DB 시각 칸은
  빼고, 한 칸 변이 음성 대조를 붙인다) ④ **RPO** — 백업 주기와 마지막 백업 시각에서 「최악의 경우 잃는
  구간」을 내고, 그 구간에 있던 것 가운데 **다시 받을 수 있는 것**(공고·개찰 원문 — 재수집)과 **없는 것**
  (계정 행·투찰 기록·알림 기록)을 가른다 ⑤ 공백 메우기 소요 — 하루 창 run 의 기록(호출 수·시간)에서
  「N 일 공백 = 몇 run · 며칠」을 한도(operation 별 1,000/일)와 함께 **추정**으로 낸다. 추정은 추정이라 적는다.
- **D-3 장기 정지의 공백을 재현한다.** 타이머의 `Persistent=true` 가 밀린 run 을 한 번 돌려도 `--days-back 1`
  은 그 하루만 받는다 — 며칠 멈췄을 때 **무엇이 비고 그것이 화면·알림에 어떻게 보이는가**를 사본에서(수집
  기록을 읽어) 보이고, 지금 경보가 「실패」는 잡되 「미실행」을 잡는지 가른다. 못 잡으면 OPEN 으로 적는다 —
  경보를 고치는 것은 이 slice 가 아니다.
- **D-4 runbook 은 수를 든다.** 「복원 약 N 분 · 최악 손실 구간 M 시간 · 공백 D 일을 메우는 데 약 K 일」을
  실측 날짜·백업 크기와 함께. 실측하지 못한 칸은 비우고 사유를 적는다. **SLO 는 쓰지 않는다.**
- **D-5 치운다.** 사본 컨테이너·볼륨·임시 덤프는 끝에 지우고 잔존 0 을 실측으로 남긴다.

## milestone 대비 — 좁힌 것 하나

`milestone-17.md` 17G 는 「복원 → 수집 공백 메우기(§14.7) → **평가 한 번**」을 든다. 이 계약이 좁힌 것은
**메우기 하나**다(out_of_scope — 한도를 쓴다. 소요는 run 기록에서 추정으로 낸다). **평가 한 번은 좁히지
않았고 수정 라운드 1 에서 실제로 돌렸다** — 사본 DB 만 · 외부 호출 0(사본이 `--network none` 이고 러너가
그 netns 를 공유한다) · 결과는 runbook §8.3 끝. RTO 의 끝점이 readiness 200 인 것과 그 한 걸음 더가
어디서 서는지는 그 절이 적는다.

## 하네스 레인 변경

없음(착수 시점 · 수정 라운드 1 에서도 없음).
