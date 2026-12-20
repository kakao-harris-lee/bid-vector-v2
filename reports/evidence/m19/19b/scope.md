# M19 / 19B — 요건 수집의 후보를 살아 있는 유효 차수로 좁힌다 (후보 질의 · 조사 질의 · runbook)

> 계약의 정본은 `milestone-19.md` 「19B」다. 이 문서는 그 slice 의 범위와 결정을 고정한다. 설계 검토는 구현 전에 세션
> 모델이 직접 했다 — 결정은 아래 「결정」이 옮긴다.

```yaml
milestone: M19
slice: 19b-requirement-candidate-narrowing
base_sha: 2a6c7502e9a6cebec3927077a0807f5ba6cf83cf   # main(#283 머지)
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다>
in_scope:
  - adapters/src/main/kotlin/bidvector/adapters/persistence/CandidateSql.kt   # 모집단 술어의 셋째 보간 자리(창 쪽 질의)
  - adapters/src/main/kotlin/bidvector/adapters/evaluation/                   # 그 질의를 도는 읽기 클래스 하나(신설)
  - app/src/main/kotlin/bidvector/app/collection/RequirementCollectionCandidates.kt
  - app/src/main/kotlin/bidvector/app/wiring/RequirementCollectionWiring.kt   # 후보 빈의 조립
  - workflow/src/main/kotlin/bidvector/workflow/collection/                   # 거짓이 되는 KDoc 문면만 — 거동 줄 0
  - adapters/src/test/ · app/src/test/                                        # 위 자리의 test
  - config/quality/                                                           # 새 test 클래스의 등재 · runbook 줄 등록부(닿을 때만)
  - tools/census/                                                             # 조사 질의 하나(읽기 전용 · 신설)
  - tools/prod-guards-check.sh                                                # runbook 펜스를 바꾼 것이 요구할 때만
  - docs/runbook/m7-7f-production.md                                          # §19 머리말 · §19.6 계수 표의 한 행
  - docs/discovery/capability-map.md                                          # OPEN 행
  - reports/evidence/m19/19b/
out_of_scope:
  - 공고 검색의 계약과 구현 — `workflow.notice` · `adapters.notice`(diff 0 줄 · 18C D-14)
  - 쪽 걷기와 끝 술어 · 마침 줄의 꼴 — `CollectRequirementsUseCase` 의 거동 · `RequirementCollectionRunner`(diff 0 줄)
  - 래퍼와 argv — `tools/prod-requirement-collection.sh` · `RequirementCollectionProperties`(diff 0 줄)
  - 층 정책의 허용 뿌리 값(`source.scoped-allowed-roots.*` — 한 값도 넓히지 않는다) · 마이그레이션(없다) · contracts/**
  - 실패 헤더를 다시 후보로 돌리는 길(D-9) · 전략으로 좁히기(`OPEN-17I-CANDIDATE-NARROWING`) · 업종제한 칸 읽기
    (`OPEN-17I-RESTRICTION-FLAG-READ`) · 걷기 지시 표의 이름(`OPEN-17I-HALT-TABLE-NAMING`) · 낡은 차수에 이미 적힌 요건 행
  - 저장된 상태가 취소를 반영하지 않은 옛 행(`OPEN-18C-STORED-CANCELLED-ROUNDS`)
acceptance_commands:
  - ./gradlew --no-daemon check                      # Kotlin `check` job
  - ./tools/prod-guards-check.sh                     # runbook 을 고친다 — `container` job 의 운영 가드 단계(전경)
  - python3 tools/duplication-ratchet.py
  - PR 의 CI 다섯 job — 닿지 않는 job 을 미리 적지 않는다
rollback: rollback.md
```

## 방어하는 것 · 방어하지 않는 것

방어하는 것은 둘이다. 요건 수집이 **입찰할 수 없는 상태의 공고와 낡은 차수**에 조달청 서브콜을 내는 것, 그리고 걸러진
공고가 뭉쳐 올 때 **걷기가 창 끝에 닿기 전에 끊기는 것**이다. 판정의 기준은 평가 후보의 술어 하나다 — 요건 수집이 걸러
낸 공고는 평가에도 서지 않고, 평가에 서는 창 안의 공고는 요건 수집의 후보다.

방어하지 않는 것: 저장된 상태가 사실과 다른 행(반입 전에 「열림」으로 든 취소 차수는 여전히 후보다) · 후보를 읽은 뒤
호출 사이에 취소되는 공고(읽은 시각의 사실로 부른다) · 걷는 동안 모집단이 줄어 생기는 쪽 밀림(D-8) · 「수집 실패」로
적힌 공고가 다시 후보가 되지 않는 것(D-9) · 전략으로 좁히는 것. `milestone-19.md` 「19B」의 요구(평가 후보와 같은 성질
· 끝 술어 · 조사 질의 · runbook 문장)는 줄이지 않는다.

## 결정

- **D-1 셋 가운데 ⓐ — 거르기를 질의로 내린다.** 쪽이 빽빽하게 오므로 「빈 쪽이 끝」이 그대로 참이고, 걷기와 포트의
  서명과 마침 줄의 꼴이 한 줄도 움직이지 않는다. ⓑ(원 쪽이 비었을 때 끝)는 쪽 안에서 차수를 가르려면 「그 번호의
  가장 높은 차수」를 묻는 **둘째 질의**가 들고, 그것은 유효 차수 규칙의 둘째 문면이다 — 두 문면의 등치를 지켜야 하는
  자리를 새로 만든다. ⓒ 는 쪽 수의 뜻을 포트 안으로 숨기고 결국 ⓑ 의 서명 변경으로 온다.
- **D-2 술어는 평가 후보의 그 상수다.** 창 쪽 질의는 `CandidateSql.OPEN_CANDIDATE_PREDICATE` 를 **그대로 한 번 더
  보간**하고 마감 상한 하나를 더한다. 상태 집합은 `biddableStatuses()` 를 바인드한다 — 상태 글자를 SQL 에 적지 않는다.
  유효 차수의 부분질의를 다시 쓰지 않는다. `app` · `workflow` 는 후보를 가르려고 `isBiddable` 을 부르거나 차수를
  비교하지 않는다(규칙의 문면은 한 자리다).
- **D-3 집은 `bidvector.adapters.evaluation` 이다.** 그 상수(`adapters.persistence` 의 모듈 `internal`)와 상태 집합
  함수(`adapters.evaluation` 의 `internal`)를 둘 다 이름으로 부를 수 있는 패키지가 거기 하나다. 새 클래스는 공고
  식별자의 목록만 돌려준다(`procurement` 타입) — `workflow.collection` 을 이름으로 부르지 않는다. 포트로 옮기는 일은
  `app` 이 한다. 허용 뿌리 값은 넓히지 않는다(`adapters.requirement` 에 `adapters.persistence` 가 없는 것이 그 축의
  주장이다).
- **D-4 창의 두 끝.** 하한은 그 상수의 것이다 — `마감 > 기준 시각`(반개구간). 지금의 `>=` 에서 한 점이 빠진다: 마감이
  기준 시각과 **정확히 같은** 공고는 입찰할 수 없다(`isBiddable` 이 그렇게 말한다). 상한은 지금 그대로 `마감 <= 기준
  시각 + 창`(끝 포함)이다. 기준 시각은 지금처럼 **인스턴스가 생길 때 한 번** 읽는다(한 run 은 한 시각을 본다).
- **D-5 차례와 쪽.** `마감 오름 · 공고번호 오름 · 차수 오름`(결정적 — 하루 몫이 마감이 가까운 쪽부터 쓰이는 것이
  유지된다). 쪽은 지금처럼 질의마다 한 쪽이다(`LIMIT` · `OFFSET`) — 포트의 KDoc 이 「한 번에 전건을 펴지 않는다」고
  적는다. 쪽 번호가 음수면 거부한다. 쪽 크기의 경계는 설정 클래스가 이미 든다.
- **D-6 이 갈래는 검색 포트를 지나지 않는다.** 공고 검색의 계약(「감시 조건과 무관하게 조회」)은 건드리지 않고, 요건
  수집이 그 포트를 쓰지 않게 된다. `RequirementCollectionCandidates` 는 창 쪽을 읽는 **이음매 하나**(함수 인터페이스 ·
  `app` 안)를 받고 배선이 새 클래스를 꽂는다 — 이음매를 두는 이유는 「한 run 의 쪽들은 같은 창을 본다」를 DB 없이
  재기 위해서다.
- **D-7 마침 줄은 꼴이 그대로고 `candidates` 의 뜻이 바뀐다.** 이제 「마감 창 안의, 입찰할 수 있는 유효 차수」의 수다.
  계수를 더하지 않는다(운영 가드의 축어 한 줄과 래퍼가 움직이지 않는다). runbook §19.6 의 그 행과 §19 머리말이 새 뜻을
  적는다. `pages` 는 여전히 쪽 질의의 수다.
- **D-8 걷는 동안 모집단이 줄면 한 건이 그 run 에서 안 보일 수 있다 — 알려진 제한으로 둔다.** 좁히기 전에는 걷는 사이
  모집단에서 빠지는 행이 없었다(창의 하한이 고정이다). 이제는 병행하는 공고 수집이 취소를 적거나 더 높은 차수를 적으면
  행이 빠지고, 그 행이 이미 지난 쪽에 있으면 뒤의 행이 한 칸 당겨져 쪽 경계의 한 건을 건너뛴다. **다음 run 이 되찾는다**
  — run 은 매번 첫 쪽부터 걷고 이미 저장된 후보는 예산을 쓰지 않는다. 닫으려면 포트의 쪽 번호를 커서로 바꾸거나 식별자를
  한 번에 읽어야 하고, 둘 다 포트 계약을 바꾼다 — `OPEN-19B-CANDIDATE-PAGE-DRIFT` 로 등재한다.
- **D-9 실패 헤더의 영구성은 이 slice 가 열지 않는다 — 설계 안건의 결론이다.** 다시 후보로 돌리려면 끝없는 재시도를
  막는 축이 하나 든다: 시도 수(열 신설 = 마이그레이션) · 변환 판(열 없음) · 나이(`updated_at` 은 있으나 읽는 포트가
  없다). 어느 쪽이든 저장소의 읽기 포트와 `adapters.qualification` 이 함께 움직이고, 「실패한 공고에 하루 몫을 몇 번
  쓰는가」는 예산 정책이다. 운영에는 실패 헤더가 한 줄도 없다(요건 수집이 돈 적이 없다) — 첫 실 run 이 실패의 갈래를
  보인 뒤에 정한다. `OPEN-19B-FAILED-HEADER-PERMANENT` 로 등재하고, `OPEN-19A-MAIN-FIELD-NON-STRING` 의 「뿌리는 19B 의
  설계 안건」을 그 행을 가리키게 고친다.
- **D-10 조사 질의 하나.** `tools/census/` 에 읽기 전용 질의를 더한다(관례 — 머리 주석 넷 · `BEGIN READ ONLY` · 두
  timeout · `절표지|이름|수`). 내는 수: ㉠ 지금 조건의 후보(마감 구간 양 끝 포함 · 상태와 차수 조건 없음) ㉡ 좁힌 뒤의
  후보(출하 술어) ㉢ 빠진 수의 분해(상태 때문 · 낡은 차수 때문 · 둘 다 · 하한의 한 점)와 그 합이 ㉠ − ㉡ 임을 보이는
  잔차 0 ㉣ 좁힌 뒤 가운데 요건 헤더가 이미 있는 수와 남은 수. 머리말은 「뒤 수 ≠ 평가 후보 수」(창 상한이 남는다)와
  기준 시각이 DB `now()` 인 근사를 적는다. **운영에서 도는 것은 운영자 승인 뒤다**(읽기 전용 통로 한 번) — 그 수는 PR
  머지의 조건이 아니라 `milestone-19.md` 완료 조건 5 의 앞 · 뒤 증인이고, 출력 그대로 evidence 에 싣는다.
- **D-11 조사 질의는 출하 술어와 묶인다**(선례 `CandidateCensusParityTest`). 씨앗을 심은 DB 에서 ㉡ == 새 읽기 클래스가
  낸 전 쪽의 합 · ㉠ == 검색 포트가 같은 마감 구간에 낸 총수(「지금 조건」의 증인은 출하된 검색 포트다). 질의 문자열을
  test 가 다시 적지 않는다(파일에서 표지로 뽑아 돌리고 표지가 안 맞으면 던진다). 질의의 창 일수는 운영 래퍼의 argv 값과
  같다는 것을 같은 test 가 잰다.
- **D-12 등식이 게이트다 — 「요건 수집이 걸러 낸 공고가 평가에는 서는가」.** 실 DB test 하나가 잰다: 새 클래스가 낸 전
  쪽의 식별자 집합 == 같은 시계에서 출하 평가 포트(사전 거르기 없음)가 낸 후보 가운데 마감이 상한 이하인 것. 씨앗은
  `NoticeStatus.entries` 전부 × 차수 꼴(단독 · 둘 중 낮은 쪽 · 둘 중 높은 쪽 · **높은 쪽이 취소인데 낮은 쪽이 열림**) ×
  마감 꼴(지남 · 기준 시각과 같음 · 창 안 · 상한과 같음 · 창 밖)이다. 성질마다 빠지는 행이 한 줄 이상임을 따로
  단언한다(비공허). 쪽을 이어 붙인 것이 한 번에 읽은 차례와 같고 겹침과 빈틈이 없음을 쪽 크기 1 로 잰다(같은 마감의
  행 여럿이 쪽 경계를 넘는다).
- **D-13 걷기가 끝까지 가는 것은 러너가 잰다.** 살아 있는 후보 사이에 **쪽 크기 이상으로 이어진** 걸러질 공고(낡은 차수
  · 입찰할 수 없는 상태)를 심고 실 러너를 돌린다 — 조달청 쪽 이중체가 받은 공고 집합 == 살아 있는 집합(걸러질 공고에
  호출 0) · 마침 줄의 `candidates` == 살아 있는 수. 쪽 안에서 거르는 판으로 바꾸면 이 test 가 붉다.
- **D-14 OPEN.** `OPEN-18C-STALE-ROUND-REQUIREMENT-QUOTA` 를 닫는다(선택지 (a) — 요건 수집 쪽에만). 신설 둘(D-8 · D-9).
  `OPEN-17I-HALT-TABLE-NAMING` 은 붙이지 않는다 — 그 행은 「수집 갈래를 만지는 다음 slice」를 가리키지만 이 slice 는 걷기를
  만지지 않고, 이름 바꾸기는 개찰 쪽 소비자 둘을 함께 움직인다. 그 행에 이 사실 한 문장을 더한다.

## 설계 검토 — 우회와 값 획득 축

| 우회 | 막는 것 |
|---|---|
| 쪽 안에서 거른다(질의는 넓게) | D-13 — 걸러진 쪽 뒤의 후보가 호출되지 않아 집합 등식이 붉다 |
| 상태 집합을 글자로 다시 적는다 | D-12 의 씨앗이 `NoticeStatus.entries` 전부라 도메인 술어가 움직이면 갈린다 · 리뷰가 바인드를 읽는다 |
| 부분질의에 상태 · 마감 조건을 건다 | D-12 의 「높은 쪽이 취소 · 낮은 쪽이 열림」 — 낮은 차수가 되살아나 평가 포트와 갈린다 |
| 상한을 뺀다 · 하한을 `>=` 로 둔다 | D-12 의 창 밖 행 · 기준 시각과 같은 행 |
| 쪽마다 시계를 다시 읽는다 | 「한 run 의 쪽들은 같은 창을 본다」(이음매로 잰다 — D-6) |
| 동률 정렬을 뺀다 · `OFFSET` 을 한 칸 어긋나게 센다 | D-12 의 쪽 크기 1 이어 붙이기 |
| 배선이 여전히 검색 포트를 꽂는다 | D-13(실 배선으로 돈다) |

**값 획득 축.** 새 public 표면은 둘이다. ① `adapters.evaluation` 의 읽기 클래스 — 생성에 `DataSource` 가 들고(조립
주체만 가진다) 내는 것은 공고 식별자의 목록이다. 같은 모집단을 평가 포트가 이미 공고 전체로 낸다 — 새 권한이 아니다.
쓰기가 없다. ② `RequirementCollectionCandidates` 의 이음매 — 꽂는 주체는 배선이고, 배선은 지금도 후보 포트 전체를
갈아 끼울 수 있다(동치). 수정 라운드가 새 public 표면을 만들면 이 문단을 갱신한다.

## 계약 갱신

(없다 — 수정 라운드가 범위를 움직이면 여기에 적는다.)

## 알려진 제한

- 걷는 동안 모집단이 줄면 쪽 경계의 한 건이 그 run 에서 보이지 않을 수 있다 — 다음 run 이 되찾는다(D-8 ·
  `OPEN-19B-CANDIDATE-PAGE-DRIFT`).
- 「수집 실패」로 적힌 공고는 다시 후보가 되지 않는다 — 회복은 요건 표를 비우는 운영자 걸음뿐이다(D-9 ·
  `OPEN-19B-FAILED-HEADER-PERMANENT`).
- 반입 전에 「열림」으로 든 취소 차수는 다시 걷히기 전까지 후보다(`OPEN-18C-STORED-CANCELLED-ROUNDS`).
- 새 차수가 오면 그 차수가 후보가 되고 서브콜이 한 번 더 나간다. 옛 차수에 적힌 요건 행은 남고 읽히지 않는다.
- 후보를 읽은 뒤 호출 사이에 취소된 공고에는 호출이 나간다.
- 업종제한 선언은 여전히 「묻지 않았다」다 — 전 후보가 조회 쪽으로 간다(`OPEN-17I-RESTRICTION-FLAG-READ`).
- 좁힌 뒤의 후보 수는 평가 후보 수가 아니다(창 상한이 남고, 평가의 전략 사전 거르기는 이 갈래에 없다).
- 조사 질의의 운영 수는 운영자 승인 뒤에 잰다 — 그 전까지 runbook 은 「이 갈래의 조건으로 센 수가 아직 없다」를
  유지하고 재는 명령만 새 질의로 바꾼다.

## 하네스 레인 변경

(없다.)
