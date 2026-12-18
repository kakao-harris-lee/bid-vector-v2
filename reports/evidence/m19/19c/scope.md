# M19 / 19C — 담은 건이 공고의 취소와 더 높은 차수를 보인다 (서버 읽기 칸 둘 · 계약 · web)

> 계약의 정본은 `milestone-19.md` 「19C」다. 이 문서는 그 slice 의 범위와 결정을 고정한다. 설계 검토는 구현 전에 세션
> 모델이 직접 했다 — 결정은 아래 「결정」이 옮긴다.

```yaml
milestone: M19
slice: 19c-bid-case-notice-signals
base_sha: 8e06120e639090679946d994f83dcd8e7e52e745   # main(#280 머지)
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다>
in_scope:
  - adapters/src/main/kotlin/bidvector/adapters/bidding/        # 공고 투영 질의에 읽기 칸 둘
  - workflow/src/main/kotlin/bidvector/workflow/bidding/        # 투영 타입의 칸 둘
  - app/src/main/kotlin/bidvector/app/http/                     # 건 응답의 칸 둘
  - openapi/bidvector-operator-api.yaml                         # `BidCase` 의 칸 둘
  - web/src/api/generated/                                      # 생성 타입(다시 만든 것)
  - web/src/display/ · web/src/screens/                         # 표시 판정 한 자리 · 입찰함 카드 · 결과 카드 · 워크시트
  - web/e2e/                                                    # 씨앗 둘 · 새 여정 하나
  - adapters/src/test/ · workflow/src/test/ · app/src/test/     # 위 자리의 test 와 계약 test 의 기대값
  - config/quality/ · web/config/                               # 새 test 의 등재
  - docs/discovery/capability-map.md                            # OPEN 두 행의 갱신(표시 몫이 섰다 · 승계와 알림이 남는다)
  - reports/evidence/m19/19c/
out_of_scope:
  - 알림 훑기 · 알림 종류 · 알림함 · Telegram 문면(19D) · 마이그레이션(없다 — 읽기 열뿐이다)
  - 담은 건의 차수 승계(쓰기) · 건의 상태기계 · `bid_case` 의 권한
  - 반입 전에 「열림」으로 든 취소 차수를 닫는 것(`OPEN-18C-STORED-CANCELLED-ROUNDS`) · 공고 검색의 차수 중복
  - 활용사례 캡처 다시 찍기(수동 산출물이다 — 포털 제출본을 갱신할 때)
acceptance_commands:
  - ./gradlew --no-daemon check                      # Kotlin `check` job
  - web job 의 명령 그대로(web/ 에서): npm run lint · typecheck · gate:src-tree · api:types:check · test · gate:tests · build · gate:boundary-canary · test:e2e · (저장소 루트 기준) test:e2e:journey
  - python3 tools/duplication-ratchet.py             # web 축 한도 0 · app 축은 한도에 꽉 차 있다
  - PR 의 CI 다섯 job — 닿지 않는 job 을 미리 적지 않는다
rollback: rollback.md
```

## 결정

- **D-1 건 응답에 읽기 칸 둘.** `noticeStatus`(그 공고 행의 저장된 상태 — 알림 항목의 같은 이름 칸과 같은 어휘) 와
  `higherNoticeRound`(같은 공고번호로 수집된 가장 높은 차수가 **그 건의 차수보다 높을 때만** 그 차수 · 아니면 없음).
  「더 높은가」의 비교는 서버가 한다 — 화면이 차수를 다시 견주지 않는다. 공고 행이 없으면(`noticeKnown` 이 거짓) 둘 다
  없음이다 — 「취소 아님」이나 「새 차수 없음」으로 접지 않는다. 계약에서는 둘 다 필수 칸이고 값이 없을 수 있다.
- **D-2 질의는 바인드를 늘리지 않는다.** 공고 투영 질의의 뽑는 목록에 상태와 「그 번호의 가장 높은 차수」 둘을 더한다.
  차수는 세 자리 고정 폭이라 글자 비교가 수 비교다. 그 문장은 공고 표만 읽는다(건의 표 이름을 담지 않는다 — 담으면
  계정 축 게이트의 모집단에 끌려 들어간다).
- **D-3 표시는 건의 상태와 무관하다 — 공고의 사실이다.** 표시 판정은 한 함수가 건 응답에서 유도한다. 취소는 저장된
  상태가 취소일 때만 선다(마감 · 낙찰 · 유찰 같은 다른 상태는 그 자리에 싣지 않는다 — 건의 상태가 이미 말한다).
  더 높은 차수는 그 칸에 값이 있을 때 선다. 둘 다 건의 상태 전수에서 같은 답을 낸다는 것을 test 가 상태 전수 루프로
  든다. 문장은 사용자가 무엇을 할 수 있는지를 말하지 않는다 — 조작 곁 문구의 선행 상태 문제를 만들지 않는다.
- **D-4 문면.** 취소는 있는 공고 상태 문면(「취소된 공고」)을 그대로 쓴다 — 새 문장을 짓지 않는다. 더 높은 차수는
  「정정 공고」라고 부르지 않는다(차수가 오른 사유를 이 slice 는 가르지 않는다) — 「이 공고의 새 차수가 있습니다.」 한 문장과 그 차수의
  공고로 가는 링크 하나다. 문체 게이트 아래에서 쓴다.
- **D-5 서는 자리.** 입찰함 카드(공고번호 · 차수 줄 곁) · 결과 화면 카드(같은 줄) · 워크시트(공고 상태 배지 곁 —
  워크시트는 건 목록을 이미 읽는다). 링크는 있는 워크시트 주소(공고번호 · 차수)다 — 새 경로를 만들지 않는다.
- **D-6 여정.** 씨앗에 공고 둘을 더한다 — 차수가 둘인 공고(000 · 001)와 취소공고. 새 여정이 「옛 차수를 담으면 카드가
  새 차수를 말하고 그 링크가 새 차수의 워크시트를 연다」를 든다. 취소는 담을 수 있는 길이 씨앗으로 서면 여정으로 들고,
  서지 않으면 화면 test 가 들고 그 사유를 알려진 제한에 적는다. 여정마다 자기 공고를 쓴다.
- **D-7 OPEN.** 승계 행은 「표시가 섰다 · 승계(쓰기)는 남는다」로, 취소 알림 행은 「표시 몫이 섰다 · 알림은 19D」로
  갱신한다. 닫지 않는다.

## 알려진 제한

- 이 표시는 저장된 상태가 취소를 반영했을 때만 참이다. 18C 반입 전에 「열림」으로 든 취소 차수는 다시 걷히기 전까지
  취소로 그려지지 않는다(`milestone-19.md` 「19C」).
- 담은 건이 없는 옛 차수의 워크시트는 새 차수를 말하지 않는다 — 그 값은 건 응답에 실린다.
- 새 차수가 취소됐거나 마감이 지났어도 「새 차수가 있습니다」는 선다. 그 차수의 상태는 링크 너머의 워크시트가 말한다.

## 하네스 레인 변경

(없음 — 생기면 여기에 등재한다)
