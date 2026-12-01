# M17 / 17A — 문구·CTA 를 실제 기능에 맞춘다 (web)

```yaml
milestone: M17
slice: 17a-copy-alignment
base_sha: a59114d35e3cfd805f5a6d966f987fc371810755   # main, PR #222 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - web/src/display/            # 사용자 문구의 사전
  - web/src/screens/            # 사전을 읽는 화면 · 결과 화면의 요약 타일
  - web/e2e/                    # 옛 문구에 묶인 locator 가 있으면
  - docs/usecase/               # 캡처·manifest 가 바뀌면
  - web/config/ web/gate-tests.properties   # 새 test 파일의 등재가 필요하면(자리는 레인이 실측해 적는다)
  - reports/evidence/m17/17a/
out_of_scope:
  - openapi/** 와 web/src/api/generated/** — 계약의 설명 문자열에도 옛 이름이 있으나 이 slice 는 건드리지 않는다
    (계약 게이트 밖에서 닫는다). 남는 자리를 알려진 제한으로 적는다.
  - 서버(app · workflow · adapters) · 가격을 실제로 내는 일 · 새 화면·새 기능.
  - 화면의 구조·배치 변경 — 결과 화면의 미제공 타일 둘을 기본 요약에서 범위 패널로 옮기는 것 하나만 예외다.
acceptance_commands:   # CI `web` job 의 명령 그대로
  - (web) npm ci && npm run lint && npm run typecheck && npm run gate:src-tree && npm run api:types:check
  - (web) npm run test && npm run gate:tests && npm run build && npm run gate:boundary-canary
  - (web) npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar && (web) npm run test:e2e:journey
rollback: reports/evidence/m17/17a/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17A. 화면이 가격을 주지 않는 기능을 「투찰가 요청」이라 부른다(리뷰 §6.2 A). 그리고 계약
어휘가 사용자 문구로 새어 나온 자리가 있다(리뷰 §7.8 표의 「현재」 열 넷 · 「아직 없는 자리·준비 중」의 반복).

## 결정

- **D-1 새 이름은 「자격·하한 근거 확인」이다.** 버튼·제목·알림 문구·편집 세션 문구에서 같은 기능을 가리키는
  자리 전부. 가격을 실제로 내게 되는 날 이름을 다시 본다(그 일은 이 slice 가 아니다).
- **D-2 나머지 문구는 리뷰 §7.8 표의 「단기 개선」 열을 출발점으로 삼되 축어로 묶이지 않는다.** 기준은 둘 —
  사용자가 다음에 무엇을 하면 되는지 말한다 · 「계약」「표면」「서버가 ~을 내지 않는다」 같은 내부 어휘를 쓰지
  않는다. 값 없음·미판정·실패·0 의 **구분은 그대로 둔다**(그 구분이 이 제품의 강점이다 — 문구만 사람 말로).
- **D-3 문구는 한 곳에서 나온다.** 같은 문구가 화면 여러 곳에 박혀 있으면 사전으로 모은다. test 는 **옛 문구가
  렌더된 화면에 없음**과 새 문구가 사전에서 온 것임을 단언한다 — 기대값을 `표[k] ?? k` 로 뽑지 않는다(없으면
  throw).
- **D-4 결과 화면의 미제공 타일 둘은 기본 요약에서 뺀다.** 지우지 않고 데이터 범위 패널(이미 있으면 거기,
  없으면 접힌 한 블록)로 모은다. 「이 집계는 현재 제공하지 않습니다」가 요약 자리의 절반을 차지하지 않게 한다.
- **D-5 거동 0.** 요청·응답·상태 전이·라우팅 무변경. 증인은 앞·뒤 캡처 대조와 여정 e2e 다. locator 는 testId
  로 잡는다(문구에 묶인 locator 는 이 slice 에서 testId 로 옮긴다).

## 하네스 레인 변경

없음(착수 시점).
