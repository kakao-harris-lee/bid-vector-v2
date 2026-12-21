# M19 후속 — 여정의 「입찰함 목록」 기다림이 다른 갈래의 응답을 집는다 (여정 하네스 · 출하 코드 0)

> main `ddafd9a8e`(#290 — 문서만 바뀐 커밋)의 `check` job 이 여정 하나에서 붉었다. 같은 커밋의 `web` job 은 같은 여정을
> 통과했다 — 커밋이 아니라 **기다림의 경합**이다. #288 이 같은 꼴을 한 spec 에서 만나 그 자리만 비켜 갔고(그 계약의 「계약
> 갱신」 ①) 사본은 남았다. 이 묶음이 그 술어를 한 자리로 모아 닫는다.

```yaml
milestone: M19
slice: journey-list-wait
base_sha: ddafd9a8e5746cb49fc32a172cd36d43da2e263f   # main(#290 머지)
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다>
in_scope:
  - web/e2e/journey/shared.ts                 # 술어가 사는 한 자리
  - web/e2e/journey/*.spec.ts                 # 그 술어의 사본을 든 spec 들(착수 실측이 전수한다)
  - web/e2e/harness/ · web/scripts/ · web/config/   # 술어의 단위 증인과 그 등재(닿을 때만)
  - reports/evidence/m19/journey-list-wait/
out_of_scope:
  - web/src/** (출하 코드 — diff 0 줄) · 서버 · openapi · 생성 타입
  - 여정의 재시도 수를 올리는 것(`retries` 는 0 그대로 — 경합을 덮지 않고 닫는다)
  - 기다림을 시간으로 푸는 것(`waitForTimeout` · 고정 지연)
  - 요청 장부가 세는 술어의 뜻(아래 D-3)
acceptance_commands:   # CI job 의 명령 그대로
  - (web) npm ci && npm run lint && npm run typecheck && npm run gate:src-tree && npm run api:types:check
  - (web) npm run test && npm run gate:tests && npm run build && npm run gate:boundary-canary
  - (web) npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar && (web) npm run test:e2e:journey
  - python3 tools/duplication-ratchet.py    # web 축 한도 0
  - ./gradlew --no-daemon check             # evidence 가 누출 게이트의 스캔 범위다
  - PR 의 CI 다섯 job
rollback: rollback.md
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 무엇이 틀렸는가

여정의 도우미들은 입찰함을 열 때 「`/api/bid-cases?` 를 담은 200 GET」을 기다리고 그 응답을 **입찰함의 건 목록**으로 읽는다.
그 술어는 건 목록의 읽기 둘을 가르지 않는다 — 입찰함 안의 건(질의에 상태가 없다)과 **뺀 건**(질의가 상태를 명시로 고른다 ·
공고의 워크시트가 기본 읽기에서 그 건을 못 찾았을 때 낸다). 워크시트를 지난 직후에 입찰함을 여는 여정에서는 뺀 건 목록의
응답이 기다림에 먼저 잡힐 수 있고, 그러면 여정은 그 목록(되살린 뒤라 비었다)을 입찰함으로 읽어 「담은 건이 입찰함에 없다」로
붉는다. 화면은 멀쩡하다 — 틀린 것은 증인이 읽는 응답이다.

## 결정

- **D-1 술어는 한 자리다.** 「입찰함 **안**의 건 목록 응답인가」를 `shared.ts` 의 함수 하나가 정하고, 그 응답을 입찰함으로
  읽는 자리 전부가 그것을 쓴다. 사본을 남기지 않는다(착수 실측이 자리를 전수하고, 자리마다 「입찰함으로 읽는가」를 가른다).
- **D-2 술어는 주소의 구조를 본다.** 경로가 건 목록이고 질의에 상태 키가 **없다** — 글자의 포함 여부가 아니라 주소를 풀어서
  본다(질의 키의 차례나 다른 키가 바뀌어도 같은 답이다). 상태 값의 글자를 술어에 적지 않는다(상태를 고르는 읽기가 늘어도
  같은 술어가 선다).
- **D-3 요청 장부의 술어는 뜻을 바꾸지 않는다.** 쓰기 뒤의 읽기를 세는 장부는 「건 목록의 읽기 전부」를 센다 — 그 자리가
  입찰함만 세야 하는지는 그 여정들이 재는 것에 달렸다. 착수 실측이 그 사용처들을 읽고, 바꾸지 않는 쪽이 기본이다(바꿔야
  하면 멈추고 보고한다).
- **D-4 증인 둘.** ⓐ 술어의 단위 증인 — 두 꼴의 주소(상태가 없는 것 · 있는 것)와 건 목록이 아닌 주소에서 답이 갈린다.
  ⓑ 경합의 재현 — 버릴 clone 에서 입찰함 목록의 응답을 늦춰 뺀 건 목록의 응답이 먼저 오게 하면, 앞 술어는 그 여정이 붉고
  고친 술어는 초록이다. ⓑ 는 저장소에 남기지 않는다(응답을 늦추는 장치는 하네스에 들이지 않는다) — 결과는 evidence 가 적는다.
- **D-5 여정은 같은 것을 잰다.** 고친 뒤에도 각 여정의 단언은 그대로다 — 바뀌는 것은 「어느 응답을 읽는가」뿐이다. 입찰함
  화면이 그 읽기를 내지 않게 되는 날에는 기다림이 시한으로 붉는다(조용히 다른 응답을 읽지 않는다).

## 알려진 제한

- 입찰함 안의 건 목록을 **두 갈래**(투찰 종류)가 함께 내는 화면에서는 이 술어가 그 둘을 가르지 않는다 — 착수 실측이 그런
  자리가 있는지 보고, 있으면 종류를 인자로 받는다.

## 하네스 레인 변경

없다.
