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

## 결정 — 착수 실측이 고른 것 (2026-12-03 덧적음)

실측 전문은 `_workspace/m16-16a2/01_survey.md` 다. 계약의 결정 가운데 **D-4 하나가 실측에 막혔고**
나머지는 그대로 섰다.

### D-2 → 주 단위 캠페인 · 성숙 판정은 **개찰 갈래의 완결 표식**이 대신한다

받는 주는 `<root>/opening/<주>.complete` 가 있고 `<root>/award-list/<주>.complete` 가 없는 가장 이른
주다. 창은 그 주 라벨의 월~일을 **개찰일**(`from`/`to`)로 준다. 갈래 자리는 `award-list/<주>` 이고
그 이름은 `tools/prod-env.sh` 의 갈래 배열에 **이미 등재돼 있었다**(main 에서 쓰는 자리가 없었다 —
이 slice 가 첫 사용자다). 근거 넷.

1. **창을 미는 꼴도 설 수 있었다** — 이 갈래에는 표본 동결이 없고(원문만 적재한다) 창 상한이 60일이라
   「매일 어제치」가 기동에서 막히지 않는다. 그래서 꼴을 고른 것은 러너의 제약이 아니다.
2. **앞서 걸을 이유가 없다** — canonical 의 낙찰 칸을 채우는 것은 **개찰 승격 러너**이고
   (`CollectAwardListUseCase` 는 canonical 저장소를 받지 않는다) 그 승격의 목록 축 둘 가운데 하나가 이
   갈래의 적재 축이다(`PromoteOpeningAxisClassTest`). 승격 범위는 **그 디렉터리의 확정 표본**이고
   `reference-date` 는 계약 개정 해석의 기준일일 뿐 범위 필터가 아니다 — 개찰 갈래가 끝내지 않은 주의
   낙찰 원문은 적재만 되고 올라가지 않는다.
3. **성숙 지연을 다시 세지 않는다**(D-2 의 사유 그대로) — 개찰 갈래의 표식은 「그 주 일요일 + L
   (하한 14 · 처방 28) ≤ 오늘」을 지난 뒤에만 서고, 한 주를 4~6 일에 걸쳐 받으므로 더 늦게 선다.
4. **축이 다른 것은 창의 뜻이고 표식은 일정 토큰이다** — 개찰 갈래의 주는 **공고일** 축(`inqryDiv=2`),
   이 갈래의 창은 **개찰일** 축이다. 덮임은 수렴한다(공고일 주 W 의 공고는 개찰일 주 W..W+4 에 흩어지고
   그 주들의 표식이 차례로 선다) — **한 공고의 낙찰 원문이 여러 주에 걸쳐 들어온다.** 이 사실을 래퍼
   머리말과 runbook §16 머리말이 적는다.

**순회를 두지 않았다**(16A 와 다른 한 가지). 새 표식이 닷새에 하나쯤 서므로 정상 상태에서 받을 주가
0 또는 1 이고, 순회·마감·하루 몫 넘기기가 하는 일이 없다. 시간 상한은 **하루 몫 자신**이 든다
(`800 × 2 초 = 27 분`). 설치 직후의 밀린 주는 하루 한 주씩 빠진다.

### D-3 → **따로**다. 하루 800 · 누적 8,000(둘 다 인자)

포털 한도는 **키 × operation × 일 1,000 건**이고(6G §5 실측) 두 갈래의 operation 집합이 **서로소**다 —
이 갈래는 `getScsbidListSttus{Cnstwk,Servc}`, 개찰 갈래는 `getOpengResultListInfo*`·`getBidPblancList*`,
공고 갈래는 `getBidPblancListInfo*02` 다. base 가 같은 서비스라도 한도는 operation 단위다. 그래서 D-3 의
첫 갈래이고 개찰 갈래의 몫을 줄이지 않는다. `--calls-per-day` 가 두 operation 에 걸친 **한 예산**이라
최악에도 어느 한쪽의 1,000 을 넘지 못한다. 누적은 하루치의 10 배다.

### D-4 → **실측이 막았다.** timer 는 06:30 이 아니라 **14:30 KST** 다

계약은 06:30 을 제안했다(승격 05:30 뒤). 아침에는 운영 잠금을 쥘 창이 **없다** — 실측한 세 사실이다.

| 사실 | 값 | 귀결 |
|---|---|---|
| 개찰 승격 | 05:30 + `TimeoutStartSec=1h` | **06:30** 까지 잠금을 쥘 수 있다 |
| 정기 백업(M17/17J) | 06:40 + `TimeoutStartSec=20m` | 07:00 까지 쥔다. 그 unit 의 `SuccessExitStatus=` 는 **비어 있다**(runbook §8.7 — 「미룸이 울어야 한다」) · 그 래퍼도 `_prod_project_lock` 을 잡는다. 이 갈래가 06:40 에 잠금을 쥐면 **백업이 매일 아침 경보로 운다** |
| 아침 사슬 | 수집 07:10 · 훑기 07:30 · 평가 07:35 · relay 07:40 | 07:10 까지 쥐면 그 셋이 조용히 `exit 4` 로 미뤄진다 |

**오후에는 열려 있다.** 오후 사슬의 최악 종료는 relay 13:40 + `TimeoutStartSec=15m` = **13:55** 이고,
그 뒤로 잠금을 쥘 수 있는 unit 은 **개찰 수집 00:30** 하나다(09:00 의 인증서 검사는 `_prod_project_lock`
을 부르지 않는다 — 계수 0). 14:30 은 13:55 보다 35 분 뒤이고 상한(`35m`)까지 매달려도 15:05 에 끝난다.
**이 갈래의 쿼터는 operation 별로 겹치지 않으므로**(D-3) 자정 경계에 붙을 이유도 없다. 하루 지연의 방향도
오후가 낫다 — 14:30 적재는 **이튿날 05:30** 승격이 집고, 06:30 적재였다면 같은 승격까지 23 시간이다.

### D-5 → 번역표는 16A 와 같은 값·같은 뜻이다. 다만 **「같은 함수」로는 쓸 수 없다**

러너의 종료 코드는 셋을 가르지 않는다(`haltOf` 가 예산·`QuotaExhausted`·`AccessBlocked` 를 모두 멈춤으로
보내고 `awardExitCodeOf` 는 `halted` 의 **유무**만 본다). 그래서 멈춤 줄을 읽는다 — **어휘가 개찰 갈래와
다르다**: 이 갈래는 `truncationCodeOf` 의 **닫힌 어휘 토큰**(`truncation=ACCESS_BLOCKED`)을 적고 개찰
갈래는 타입 단순 이름(`truncation=AccessBlocked`)을 적는다. 공유 자리(`tools/prod-env.sh`)에도 앞 두
래퍼에도 멈춤 줄 판독 술어가 **없고**(개찰 래퍼 안에만 있으며 그 파일은 이 slice 의 out_of_scope 다)
토큰을 인자로 받는 함수를 공유 자리에 두면 **호출자가 하나인 래퍼**가 된다(저장소 `CLAUDE.md` §2).
그래서 판독은 이 래퍼 안에 두고 번역표(0·1·2·3→5·4→6·*→7 · 차단 8 · 총 상한 9)를 한 `case` 한 자리에
적었다. 그 어휘가 러너·커널 소스와 같다는 것은 가드가 등식으로 잰다.

### D-6 → argv 항목열 등식으로 쟀다

가드가 가짜 러너 앞에서 일회 run 의 argv **전체를 항목 단위로** 맞댄다(`_op_argv_seq_check` 재사용 —
앞머리의 compose 파일 셋·프로젝트·운영 env 까지 든다). 거절 갈래마다 `_expect_no_log ' run --rm'` 으로
**호출 0 회**를 함께 센다. 실호출은 0 이다.

## 알려진 제한

1. **낙찰 갈래의 실 수집이 한 번도 실측되지 않았다** — 창·호출 수·소요의 수가 없다(6G 에 기록이 없고
   M9/award-ingest 는 unit·E2E(mock)뿐이다). 하루 몫 800 과 `TimeoutStartSec` 35m 는 **구조에서 내려온
   수**다(슬롯 = 개찰일 × 업종 · 슬롯당 최소 한 쪽 → 주 단위 바닥 호출 `7 × 업종 수` · 호출당 약 2 초는
   형제 갈래와 **같은 전송 gate**의 간격 정책). 두 수는 여유가 큰 쪽으로 틀려 있고 어긋나면 fail-closed
   다(`exit 2` → 다음 run 이 같은 주를 이어 돈다). → `OPEN-16A2-AWARD-WALK-UNMEASURED`
2. **낙찰자가 개찰 뒤 언제 원천에 실리는지 모른다.** 한 슬롯은 「원천이 말한 총수만큼 받았으면」 끝난
   것이고 그 판정은 **그 시점의 원천 장부**를 믿는다 — 적격심사처럼 낙찰자 결정이 늦는 공고가 있으면
   일찍 걷은 주가 `COMPLETE` 로 닫히고 **다시 걷지 않는다**. 완화는 성숙을 개찰 표식에 묶은 것이다
   (개찰일 주 W 를 걷는 시점은 그 주 끝에서 적어도 28 일 뒤다). 그 지연이 분포를 덮는지는 미측정이다.
   → `OPEN-16A2-AWARD-WINNER-MATURITY`
3. ~~release 문맥 블록이 인라인이다.~~ **닫혔다(2026-12-03).** PR #230 이 머지돼 main(`9099ab64d`)을
   병합하면서 그 블록 29 줄을 `_prod_release_context` 호출 **한 줄**로 바꿨다 — 술어·순서·문면이 전부
   공유 자리에서 오고 앞 세 수집 래퍼가 같은 자리를 쓴다. 중복 래칫은 병합 트리에서 **짝 5/5 ·
   이 파일이 끼는 짝 0** 이다. → `OPEN-16A2-RELEASE-CONTEXT-INLINE` 닫힘
4. **적재와 승격이 하루 벌어진다**(설계). 승격 unit 을 만들지 않았으므로 14:30 에 적재한 원문은
   이튿날 05:30 승격이 집는다. 주 단위 갈래에서 하루는 무의미하다.
5. **표본 밖 공고의 낙찰 원문은 canonical 로 올라가지 않는다** — 낙찰 목록은 창 전체를 받고 승격은
   확정 표본만 올린다(`m9-award-collection.md` §4 가 든 기존 제한이고 이 slice 가 바꾸지 않았다).
6. **첫 운영 주의 측정은 운영자 몫이다** — runbook §16.5 ⑤ 의 표가 그 자리이고 `sudo`·실호출이 필요해
   slice 안에서 돌 수 없다.

## main 병합 (2026-12-03)

PR #230(`refactor: 주석·중복 코드와 수동 JSON·통계 구현 정리`)이 머지된 뒤 `git merge --no-ff origin/main`
으로 main(`9099ab64d`)을 병합했다. **충돌 0**(그 PR 이 만진 61 파일과 이 slice 의 in_scope 가 겹치지
않는다) · 부모 둘. 병합이 바꾼 것 둘.

- **`_prod_release_context` 가 공유 자리에 왔다** — 제한 3 이 그 자리에서 닫혔다(위).
- **중복 래칫이 `tools/one-command-check.sh` 안에서 돈다** — 그래서 마지막 전건이 그 게이트를 직접
  돌린다(앞 라운드에서는 그 축을 떼어 낸 probe 로 쟀다).

**합집합 함정 확인**: `config/quality/gate-tests.properties` 중복 키 **0** · 등재본 둘의 데이터 줄 수와
중복 줄 수가 병합 전과 **같다**(그 PR 이 두 파일을 만지지 않았다) · 이 slice 의 가드가 grep 하는 어휘
셋(`ACCESS_BLOCKED` 사상 · `BudgetLimit { DAILY, TOTAL }` · 멈춤 줄 머리)이 **병합 뒤에도 각각 1 건**
이다(그 PR 이 `CollectionAttemptLedger.kt` 를 만졌으므로 따로 쟀다).

## 하네스 레인 변경

없음. `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가 빈 출력이다.

## rollback

`reports/evidence/m16/16a2/rollback.md`.
