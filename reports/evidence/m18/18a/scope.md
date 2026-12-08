# M18 / 18A — 사실과 문체를 맞춘다 (web · 서버 거동 0)

```yaml
milestone: M18
slice: 18a-copy-facts
base_sha: 7e6b623d573b90e2089141b4f7a88da4d5b13bdb   # main, web 리디자인 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - docs/usecase/copy-guide.md   # 문구 지침(세션 모델 저작 · 레인은 고치지 않는다)
  - web/src/display/             # 문구의 사전
  - web/src/screens/             # 사전을 읽는 화면 · 화면에 박힌 문구
  - web/src/AppShell.tsx         # 로그아웃 실패 문구 등 셸의 문구
  - web/src/LoginScreen.tsx      # 문체
  - web/src/SignUpScreen.tsx     # 문체
  - web/src/RouteError.tsx       # 문체
  - web/src/ScreenPlaceholder.tsx # 문체
  - web/src/session/             # 세션 종료 안내 문구
  - web/src/components/          # 컴포넌트에 박힌 문구가 있을 때만
  - web/e2e/                     # 문구에 묶인 locator
  - web/scripts/                 # 문구 게이트(소스 층)
  - web/config/                  # 새 test 파일의 등재
  - docs/usecase/captures/       # 캡처와 manifest
  - reports/evidence/m18/18a/
out_of_scope:
  - openapi/** 와 web/src/api/generated/** — 계약 설명의 낡은 문장은 18C 가 고친다
  - 서버(app · workflow · adapters · 그 밖의 Kotlin 모듈)
  - 화면의 구조·배치·조작 — 18B 의 일이다. 예외는 「새로 만든 어긋남」을 고치는 데 드는 최소뿐이다(D-3 · D-5)
  - 기능 이름 사전의 이름과 화면 이름(지침 §4 「그대로 두는 말」)
acceptance_commands:   # CI `web` job 의 명령 그대로
  - (web) npm ci && npm run lint && npm run typecheck && npm run gate:src-tree && npm run api:types:check
  - (web) npm run test && npm run gate:tests && npm run build && npm run gate:boundary-canary
  - (web) npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar && (web) npm run test:e2e:journey   # 빌드 래퍼로
rollback: reports/evidence/m18/18a/rollback.md
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 무엇을 닫는가

`milestone-18.md` 18A. 리디자인 커밋(`7e6b623d5`)이 리뷰의 문구 지적을 여럿 닫았지만 넷을 새로 어긋나게 했고,
평서형 설명이 사전 곳곳에 남았으며 문체가 셋으로 늘었다. 이 slice 는 **문구가 사실과 맞고 한 문체로 서게** 한다.

## 결정

- **D-1 지침이 정본이다.** `docs/usecase/copy-guide.md` 의 문체(§1) · 약속의 규칙(§2) · 「모름」의 넷(§3) ·
  낱말(§4)을 따른다. 지침이 답하지 않는 문구는 레인이 지어내지 않고 **목록에 「미정」으로 올린다** — 팀장이 정한다.
- **D-2 판정 보류는 사유마다 제 문구다.** 응답의 `licenseUncertainReason` 값 전부에 문구를 둔다(값 집합은 생성
  타입에서 끌어온다 — 손으로 적지 않는다. 값이 늘면 컴파일이 멈춰야 한다). 제안 카드와 워크시트가 **한 표**를
  쓴다. 입력으로 가는 길은 「면허를 입력하지 않음」 사유에만 붙는다. 사유가 응답에 없을 때의 문구는 약속하지
  않는 쪽이다.
- **D-3 미판정 축 셋은 「지원하지 않음」의 틀이다**(지침 §3 셋째 줄). 물음표 표지를 떼고, 「아직 확인 전」처럼
  곧 풀릴 듯한 말을 쓰지 않는다. 카드에서의 **자리**는 옮기지 않는다(18B 의 일) — 문구와 표지만 바꾼다.
- **D-4 배너는 세는 것을 그대로 말한다.** 「자격 판정에 필요한 정보 N개」가 아니라 「아직 입력하지 않은 항목이
  N개」다. 「더 정확히 골라드려요」 같은 약속은 걷는다.
- **D-5 정렬 표지의 「▾」를 걷는다.** 고를 수 없는 자리에 고르는 표지를 두지 않는다(정렬은 18C 가 연다).
- **D-6 진행 중 건수 줄은 「이 서비스에 기록한 투찰만 셉니다」로 말한다.** 거동(서버 계수 읽기 전용)은 그대로다.
- **D-7 문구는 사전에서 나온다.** 화면에 박힌 문구는 사전으로 모으고, 같은 문구의 두 벌은 하나로 접는다(17A D-3).
  test 는 기대값을 사전에서 가져오되 `표[k] ?? k` 로 뽑지 않는다(없으면 throw).
- **D-8 게이트는 술어 셋이다**(지침 §1 끝). 기존 문구 게이트 둘(소스 층 · 렌더 층) 곁에 세운다. 대상은
  **이 제품이 쓴 문장**이다 — 공고 제목·기관명·사용자가 적은 메모 같은 **데이터**는 대상이 아니다(그 경계를
  게이트가 구조로 갖는다: 사전의 문자열과, 데이터 자리를 뺀 렌더 결과). 평서형 한 줄 · 해요체 한 줄 ·
  「십시오」 한 줄을 각각 심어 붉어지는지 잰다(변이는 바꿔치우기 — 버릴 clone 에서). 걷은 문구는 기존
  되돌림 목록(`RETIRED_COPY`)에 넣는다.
- **D-9 거동 0.** 요청·응답·상태 전이·라우팅·testId 무변경. 증인은 여정 e2e 와 앞·뒤 캡처다. 문구에 묶인
  locator 는 testId 로 옮긴다.

## 걸음

1. **목록(구현 전).** 화면에 닿는 문구 전수 — 사전의 label·why · 화면과 컴포넌트에 박힌 문장 · 오류·토스트·
   확인 문구 — 를 기계로 뽑아 `_workspace/m18-18a/01_inventory.md` 에 표로 낸다(자리 · 지금 문면 · 지침의 어느
   규칙에 걸리는가 · 제안 문면 · 「미정」 여부). 판정 보류 사유의 값 집합과 지금 화면이 그 사유를 쓰는지도 적는다.
   **여기서 멈추고 보고한다** — 제안 문면은 팀장이 확정한다.
2. **적용.** 확정된 문면으로 옮기고 게이트·test·캡처·evidence 를 닫는다.

## 값 획득 축

새 공개 표면이 없다. 화면의 문자열과 test, 게이트 술어가 바뀐다.

## 하네스 레인 변경

없음(착수 시점). `docs/usecase/copy-guide.md` 와 이 계약은 팀장이 이 브랜치에 직접 커밋했다.
