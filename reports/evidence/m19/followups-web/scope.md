# M19 후속 묶음 — web (넘긴 지적: 여정 하네스 · 여정 · 화면 test · 접근성 이름)

> M19 의 #282(19C)가 판정 · 조치 코멘트에서 「후속 묶음으로 넘긴다」고 적은 것 가운데 **web 쪽**을 받는다. 새 기능은
> 없다 — 증인이 빈 자리에 증인을 두고, 공허해진 단언을 되살린다. 서버 · 문서 · Python 쪽은 형제 묶음
> (`reports/evidence/m19/followups-server/`)이 받는다.

```yaml
milestone: M19
slice: followups-web
base_sha: cec7fc81cbc07c8be64e60e4ae3ba94c6de02747   # main(#287 머지)
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다>
in_scope:
  - web/e2e/harness/opening-axis.test.mjs     # 하네스의 단언 셋
  - web/e2e/journey/notice-rounds.spec.ts     # 여정 끝의 서버 읽기
  - web/src/screens/                          # 화면 test 둘 · 링크의 접근성 이름
  - web/src/components/Button.tsx             # 접근성 이름 prop 의 선언 주석(계약 갱신 ②)
  - web/scripts/ · web/config/                # 등재 · 게이트가 읽는 표(닿을 때만)
  - reports/evidence/m19/followups-web/
out_of_scope:
  - 서버 코드 · openapi · 생성 타입 · 마이그레이션 · runbook
  - 보이는 화면의 변경 — 이 묶음이 바꾸는 출하 코드는 링크의 접근성 이름 하나다(보이는 글자 · 배치 · 조작 무변경)
  - 하네스의 설계 키 전제(아래 「닫지 않는 것」) · 캡처 재촬영 · 머지된 slice 의 evidence 정정
acceptance_commands:   # CI job 의 명령 그대로. 줄일 수 있는 단위는 job 뿐이다
  - (web) npm ci && npm run lint && npm run typecheck && npm run gate:src-tree && npm run api:types:check
  - (web) npm run test && npm run gate:tests && npm run build && npm run gate:boundary-canary
  - (web) npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar && (web) npm run test:e2e:journey
  - python3 tools/duplication-ratchet.py    # web 축 한도 0
  - ./gradlew --no-daemon check             # evidence 가 누출 게이트의 스캔 범위다
  - PR 의 CI 다섯 job — 닿지 않는 job 을 미리 적지 않는다
rollback: rollback.md
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 결정

각 항목의 원문은 #282 의 판정 코멘트다 — 여기는 닫는 법만 적고, 닫힌 자리는 `checklist.md` 가 든다.

- **W-1** 꼴 단언이 문자열인지도 묻는다 — 정규식만으로는 문자열이 아닌 값이 지나간다.
- **W-2** 꼴 단언을 수집 단계에서 걷는다 — `describe` 본문에서 던지면 그 파일이 「test 없음」 하나로 뭉개진다.
- **W-3** 「수집되지 않는 갈래」 단언을 차수와 무관한 번호 술어로 되살린다 — 키가 「번호/차수」가 된 뒤로 앞 술어는 언제나
  거짓이었다.
- **W-4** 여정 끝의 읽기에 비공허 짝을 둔다 — 지금의 꼴은 계약 갱신 ① · ③ 이다.
- **W-5** 오늘 화면의 취소 갈래를 화면 test 가 든다. 담기를 막는 자리 둘(화면의 분기 · 카드 본문의 분기)을 한 자리로
  줄이지 않는다 — 출하 코드 변경이 된다.
- **W-6** 더 높은 차수로 가는 링크의 접근성 이름은 「공고번호 + 보이는 링크 글자」다 — 화면 파일 안에서 잇는다(새 표시
  함수를 만들면 어휘 등재가 따라온다).

## 닫지 않는 것

- **하네스의 설계 키가 「설계 공고의 차수는 전부 같다」를 전제한다**(#282 cr r2 NIT). 빗나가면 그 자리의 단언이 시끄럽게
  실패한다.
- **워크시트에서는 접근성 이름의 공고번호가 바로 위 줄과 겹쳐 읽힌다** — 자리마다 가르려면 공유 컴포넌트의 표면이 넓어진다.

## 계약 갱신 (2026-12-21)

- **① W-4 의 수는 여정이 스스로 던진 질의로 잰다.** 이 spec 의 `openBidBox` 가 돌려주는 목록은 기준이 못 된다 — 그 기다림이
  건 목록의 읽기를 갈래 구분 없이 받아 뺀 건 목록을 집을 수 있다. 그 함수는 건드리지 않았다.
- **② `web/src/components/Button.tsx` 를 범위에 넣는다(리뷰 지적).** 접근성 이름 prop 의 선언 주석이 그 prop 을 쓰는
  자리들과 반대로 말했다. 바뀐 줄은 전부 주석이다.
- **③ W-4 의 기준은 담기 앞의 수다(리뷰 지적 둘).** 담은 뒤가 「시작 + 2」이고 끝이 「시작」이다. 입찰함이 원래 비어 있으면
  그 등식들이 빈 응답에서도 참이므로, 뺀 두 건이 **뺀 건 질의에 있다**는 단언을 끝에 둔다.

## 알려진 제한

- 오늘 화면에서 취소 공고의 담기를 막는 자리가 둘이다. **화면 쪽 분기만** 지우는 변이는 카드 본문의 분기가 가려 새 test 가
  초록이다. 카드 본문 쪽 분기만 지우는 변이와 둘을 함께 지우는 변이는 새 test 가 잡는다(W-5).
- 여정의 수 등식(W-4)은 여정이 한 줄로 돈다는 설정에 기댄다. 뺀 건 질의의 증인은 그 설정에 기대지 않는다.
- 그 여정은 같은 DB 에서 두 번 돌지 못한다(둘째 회차의 담기 걸음이 「다시 담기」를 만난다) — 하네스는 실행마다 DB 를 새로
  띄운다.

## 하네스 레인 변경

| 커밋 | 무엇 |
| --- | --- |
| `e6fc88b39` | main(#285 — 다른 slice 의 운영 래퍼) 병합 · 따라잡기 · 충돌 0. `web/` · `openapi/` 아래의 병합 차이는 0 이다 |
