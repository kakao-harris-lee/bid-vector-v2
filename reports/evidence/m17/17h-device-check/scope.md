# M17 / 17H 후속 — 기기 확인의 기록과 「로그인 한 번 더」 안내

```yaml
milestone: M17
slice: 17h-device-check
base_sha: 8d096a4d5aecbd10474f42b3d04a80a5a5c206e6   # main, PR #295 머지 커밋
in_scope:
  - web/src/screens/WorksheetRecord.tsx          # 넘김 카드의 정적 안내 목록 — 한 줄
  - web/src/screens/WorksheetScreen.test.tsx     # 그 줄을 글자로 잠그는 test(등재본 안의 파일)
  - docs/runbook/m17-17h-handoff-link-check.md   # 기대 화면 · 실측 기록 · 알려진 제한
  - docs/discovery/capability-map.md             # `OPEN-17H-DEVICE-CHECK` 를 닫는다
  - milestone-17.md                              # 완료 조건 10 · 운영자 걸음 5
  - milestone-19.md                              # 종결 절 운영자 걸음 표의 「지금」 칸 하나(계약 갱신 ①)
  - reports/evidence/m17/17h-device-check/
out_of_scope: 링크 꼴과 갈래 판정 · 공식 앱 스킴으로의 링크 교체 · 넘김 카드의 배치 · openapi/** 와 서버 · web/config/gate-tests.txt(새 test 파일 없음) · milestone-18.md 의 「운영자 걸음」 줄(그 계약의 기록) · 17H 의 지난 evidence
acceptance_commands:   # CI `web` job 의 명령 그대로(web/ 에서) + 문서 셋과 evidence 가 닿는 자리
  - npm ci && npm run lint && npm run typecheck && npm run gate:src-tree && npm run api:types:check
  - npm run test && npm run gate:tests && npm run build && npm run gate:boundary-canary
  - npx playwright install chromium && npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar && (web) npm run test:e2e:journey
  - python3 tools/duplication-ratchet.py     # web 축(한도 0)
  - ./gradlew --no-daemon check              # CI `check` job 의 명령 그대로 — 문서 게이트와 evidence 의 누출 게이트가 그 안이다
rollback: rollback.md
```

**무엇을 닫는가**: `OPEN-17H-DEVICE-CHECK`(완료 조건 10 의 셋째 절 · 운영자 걸음 5). 그 행이 적은 닫는 조건 —
「운영자가 runbook §2 를 한 번 돌고 §2.4 의 줄을 남긴다 · 차수 ≥ `001` 공고 한 건」 — 이 2026-12-22 의 운영자 보고로 섰다.

- **D-1 이 slice 는 아무것도 다시 재지 않는다.** runbook §1 의 재실행도 §2 의 기기 확인도 **운영자의 보고**다(포털 요청 0 ·
  운영 DB 접근 0 · 조달청 OpenAPI 호출 0). 문서는 그 귀속으로 적는다.
- **D-2 잰 범위를 넘겨 적지 않는다.** 기기 실측은 **한 건 · 한 기기**다(`R26BK01898411` 차수 `001`). 저장소 출처의 표본
  여덟은 그날 응답 축(§1)만 다시 돌았다. 공식 앱 전환은 **없었다** — 그것이 결과다. 그 공고를 고른 자리 · 제출 · 누른
  주소가 받은 주소였는지 조립한 주소였는지는 **보고에 없다**.
- **D-3 새 관측 — 기능을 누를 때의 재로그인.** 상세는 뜬다. 그 상세 안의 기능(보고의 예: 「입찰함에 담기」)을 누르면
  포털이 로그인을 다시 요구하고, 다시 로그인하면 보던 상세로 돌아온다. 이미 로그인한 브라우저에서도 같다. 상세 도달이
  섰으므로 **링크 결함이 아니다** — 관측으로 적고, 그 까닭(정책인지)은 판정하지 않는다(운영자의 읽기는 그 귀속으로).
- **D-4 화면의 대응은 정적 안내 한 줄이다** — 넘김 카드의 안내 목록(포털에서 할 일을 적는 자리)에, 링크의 갈래와 무관하게
  (주소가 없는 공고에서도 포털은 같은 것을 요구한다). 문면은 「나라장터에서 담기·제출 같은 기능을 누르면 로그인을 한 번 더
  요구할 수 있습니다.」 — 한 기기 · 하루의 관측이고 제출 쪽은 재지 않았으므로 **「요구할 수 있습니다」**다.
- **D-5 그 줄을 글자로 잠근다.** test 는 문면을 **리터럴**로 단언하고(상수를 가져와 비교하면 상수를 비워도 초록이다)
  링크의 **세 갈래 모두**에서 센다(갱신 ①). 변이 둘(그 줄 제거 · 문면 바꿔치우기)에서 붉어야 한다.
- **D-6 앱 전환이 없다는 사실로 OPEN 을 새로 열지 않는다.** runbook 과 닫는 행에 사실로 적는다(앱 스킴 링크는 17H 의
  out_of_scope 그대로 — 착수는 운영자 결정).

**멈추는 자리**: 넘김 카드를 세는 기존 단언이 붉어 in_scope 밖 파일을 고쳐야 한다 · 화면 어휘 게이트가 그 문면을 거부한다 —
고치지 않고 보고한다. **막지 않는 것**: 포털의 거동은 바뀐다 — 이 줄이 낡아도 붉어지는 게이트는 없고 runbook §2 를 다시 돌 때
사람이 본다.

## 계약 갱신 ① (2026-12-22 · 리뷰 r1)

- in_scope 에 `milestone-19.md` — 종결 절의 「지금」 칸 하나가 이 slice 로 거짓이 됐다(vr M-2 · cr M-2). 그 칸만 고친다.
- D-2 · D-3 · D-5 를 고쳤다: 보고에 없는 것(공고를 고른 자리 · 제출 · 재로그인의 까닭)을 사실로 적지 않는다(vr M-1 · L-2 ·
  L-3) · test 는 조립 갈래까지 세 행이다(vr L-4).
- `milestone-17.md` 완료 조건 2 의 남은 몫 칸을 같은 파일의 운영자 걸음과 맞춘다(cr M-3) · runbook 「알려진 제한」에서
  M18/18D 뒤로 거짓인 문장 하나를 고친다(vr L-5).

## 하네스 레인 변경

없다.
