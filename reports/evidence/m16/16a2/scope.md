# M16 / 16A2 — 낙찰 갈래의 운영 주기 수집

```yaml
milestone: M16
slice: 16a2-award-collection
base_sha: fbce377417bb2d690c2cd6c4548ebf445c561507   # main, PR #231 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - tools/prod-award-collection.sh        # 신설 — 낙찰 갈래 래퍼
  - tools/prod-env.sh                     # 공유 술어를 더 뽑을 때만
  - tools/prod-guards-check.sh
  - tools/one-command-check.sh            # 여정이 그 러너를 태우면
  - docs/runbook/m7-7f-production.md      # 낙찰 갈래 절(unit·timer 문면 · 활성화 · 측정 · 처방)
  - config/quality/
  - app/src/main/kotlin/bidvector/app/    # 러너에 운영 주기용 인자가 **없어서 서지 않을 때만**(착수 실측이 가른다)
  - app/src/test/kotlin/bidvector/app/
  - docs/discovery/capability-map.md
  - milestone-16.md
  - reports/evidence/m16/16a2/
out_of_scope:
  - 낙찰 수집·대사의 도메인 거동(`workflow/**`·`adapters/**`·`procurement/**`·`settlement/**`) — 바꾸지 않는다.
    바꿔야 서면 멈추고 보고한다.
  - 개찰 갈래 래퍼의 거동(`tools/prod-opening-*.sh`) — 무변경(가드 계수로 증명).
  - 마이그레이션 0 · `contracts/**` · /etc · systemd 의 실제 설치 · 조달청 실호출 · 운영 DB — slice 안에서는 0.
acceptance_commands:
  - ./tools/prod-guards-check.sh
  - bash -n tools/prod-award-collection.sh tools/prod-env.sh tools/prod-guards-check.sh
  - ./gradlew check
  - tools/one-command-check.sh
rollback: reports/evidence/m16/16a2/rollback.md
```

## 무엇을 닫는가

`milestone-16.md` 「16A」의 가름 — 개찰 수집 + 승격은 16A 가 했고 **낙찰 갈래**가 남았다. 낙찰 목록은
canonical 의 낙찰자 칸을 채우는 보강이다(표본 시계를 돌리지는 않는다). 15U 가 공고 목록 갈래에, 16A 가 개찰
갈래에 한 것(래퍼 · runbook 절 · unit·timer 문면 · 가드 단언)을 낙찰 갈래에 한다.

## 결정

- **D-1 술어를 공유한다 — 사본을 셋으로 늘리지 않는다.** 잠금 둘 · manifest · 트리 · 둘째 env · 실행 상태 두
  층 · 종료 코드 번역은 `tools/prod-env.sh` 와 앞 두 래퍼가 든 것을 쓴다. PR #230 이 그 파일들을 정리 중이다 —
  `../bid-vector-v2-pr230` 을 **읽기 전용으로** 보고 그 뒤의 꼴에 맞춰 쓰고, #230 이 머지되면 main 을 병합한
  뒤 마지막 전건을 돈다. 새 래퍼가 중복 래칫(#230 의 `tools/duplication-ratchet.py`)에 걸리지 않아야 한다.
- **D-2 운영 주기의 꼴은 착수 실측이 고른다.** 낙찰 갈래가 창을 미는 꼴(공고 목록 갈래)인지 캠페인 꼴(개찰
  갈래)인지를 러너·6G 의 실 수집 기록에서 읽고, 가까운 쪽 래퍼의 꼴을 따른다. 추천은 **개찰 갈래가 끝낸 주를
  뒤따르는 주 단위**다(낙찰자는 개찰 뒤에 난다 — 완결 표식이 선 주만 받으면 성숙 지연을 다시 세지 않는다).
  실측이 그 꼴을 막으면 대안과 함께 보고한다.
- **D-3 호출 상한(테스트 단계 값).** 낙찰정보서비스 operation 별 포털 한도 1,000/일을 개찰 갈래와 **나눠
  쓰는지 따로인지**를 실측(operation 이름)으로 가른다. 따로면 하루 800 · 같으면 개찰 갈래의 몫을 줄이지
  않는 선에서 남는 것(둘 다 인자로 — 운영계정 승인 뒤 내가 올린다). 누적 상한은 하루치의 10 배.
- **D-4 timer 는 개찰 승격 뒤.** 문면의 시각은 06:30 KST(승격 05:30 · 16B 계기판 06:10 뒤). 설치는 운영자다.
- **D-5 종료 코드.** 러너의 코드가 쿼터·예산·차단을 가르지 않으면 16A 가 한 번역(멈춤 줄에서 차단을 읽어 8,
  예산 소진은 정상 결말)을 **같은 함수로** 쓴다. `SuccessExitStatus` 는 그 번역에서 내려온다.
- **D-6 값이 wire 에 닿는가.** 래퍼가 러너에 넘기는 argv 를 가드가 등식으로 잰다(가짜 러너 앞에서 — 호출 0 회
  대조 포함). 실호출은 0 이다.

## 착수 실측 (구현 전에 재고 `_workspace/m16-16a2/01_survey.md` 에 적는다)

1. 낙찰 수집 러너의 이름·인자·종료 코드·실행 상태 디렉터리 꼴. **러너가 아예 없으면 거기서 멈추고 보고한다**
   (그러면 이 slice 는 래퍼가 아니라 러너 slice 가 되고 계약을 다시 쓴다).
2. 6G 의 낙찰 수집 기록(dev runbook `m6-6g-real-collection.md`) — 창·호출 수·소요.
3. 낙찰 목록이 canonical 의 어느 칸을 채우는가, 그 경로가 승격 단계를 따로 요구하는가.
4. operation 한도가 개찰 갈래와 겹치는가.

## 알려진 제한 · rollback

구현 뒤 `rollback.md` 와 함께 채운다.

## 하네스 레인 변경

없음(착수 시점).
