# M19 / 19A — 면허제한 실 응답의 꼴을 받는다 (변환 · 저장 · 마이그레이션 · 17I 의 후속)

> 계약의 정본은 `milestone-19.md` 「19A」다. 이 문서는 그 slice 의 범위와 결정을 고정한다. 설계 검토는 구현 전에 세션
> 모델이 직접 했다(작업 노트 — 결정은 아래 「결정」이 옮긴다).

```yaml
milestone: M19
slice: 19a-license-limit-shapes
base_sha: 8e06120e639090679946d994f83dcd8e7e52e745   # main(#280 머지)
head_sha: <판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다>
in_scope:
  - adapters/src/main/kotlin/bidvector/adapters/requirement/     # 변환(행 목록 · 중복 판정) · 원천(덧붙임을 함께 낸다)
  - adapters/src/main/kotlin/bidvector/adapters/qualification/   # 저장(자리 번호 · 주력분야 열) · 그 SQL 과 행 매핑
  - adapters/src/main/kotlin/bidvector/adapters/koneps/          # 면허제한 원천의 비문자열 가드에 새 개념
  - adapters/src/main/kotlin/bidvector/adapters/retention/       # 새 개념의 PII 축 분류
  - adapters/src/main/resources/db/migration/                    # 새 마이그레이션 하나(V36)
  - workflow/src/main/kotlin/bidvector/workflow/collection/      # 수집 포트 — 요건 목록과 나란히 가는 덧붙임
  - procurement/src/main/kotlin/bidvector/procurement/           # 필드 개념 하나 · 계약 행 하나
  - app/src/main/kotlin/bidvector/app/wiring/                    # 포트 시그니처를 따라가는 배선
  - adapters/src/test/ · workflow/src/test/ · procurement/src/test/ · app/src/test/   # 위 자리의 test 와 스키마 게이트의 기대값
  - config/quality/                                              # 새 test 의 등재 · 게이트가 요구하면 정책 파일
  - docs/runbook/m7-7f-production.md                             # §19.2 의 go/no-go · §19.6 의 예시
  - docs/discovery/capability-map.md                             # OPEN-17I-BOTH-FIELD-ROW 닫기 · OPEN-19A-MAIN-FIELD-RESTRICTION 신설
  - docs/discovery/data-dictionary.md                            # 요건 입력 집합 · 행의 정체 · 저장 칸
  - reports/evidence/m3/3a/policy-values.md                      # 승인 장부의 새 행(운영자의 답 2026-12-18)
  - reports/evidence/m19/19a/
out_of_scope:
  - qualification/**(판정 커널 — diff 0 줄이 이 slice 의 경계다) · openapi/** · web/** · contracts/**
  - 요건 수집의 후보와 쪽 걷기(19B) · 결합 규칙(OPEN-QUAL-11) · 거르기 켜기 · 주력분야의 판정 · 별칭표(OPEN-QUAL-07)
  - 사전 확인 스크립트의 저장소 반입 · tools/** · 실 응답 본문(저장소에 싣지 않는다)
acceptance_commands:
  - ./gradlew --no-daemon check          # Kotlin `check` job
  - ./tools/prod-guards-check.sh         # `container` job 이 runbook 을 읽는 단계(전경에서 돈다)
  - PR 의 CI 다섯 job(check · container · ml-engine · web · mutation) — 닿지 않는 job 을 미리 적지 않는다
rollback: rollback.md
```

## 결정

- **D-1 두 칸 공존은 요건 행 둘.** 면허제한명과 허용업종목록이 한 항목에 함께 오면 제한 면허 행과 허용업종 행이 된다 —
  같은 그룹 · 같은 순번이고 출처 필드만 다르다. 차례는 제한 면허가 먼저다. corpus 실행기가 `license-010` · `011` 을
  커널에 먹이는 값과 같아야 한다.
- **D-2 두 쪽은 따로 읽는다.** 한쪽을 못 읽으면 그쪽만 읽지 못한 행이 된다. 통째로 접지 않는다 — 읽은 쪽을 버리면 그
  요건이 그룹의 AND 집합에서 사라진다.
- **D-3 중복은 원문 항목의 (그룹, 순번)으로 판정한다.** 같은 (그룹, 순번)의 항목이 둘 이상이면 그 공고는 수집 실패다.
  그룹만 다른 같은 순번은 수집이다. 판정은 요건 행이 아니라 원문 항목에서 한다(읽지 못한 행은 그룹을 잃는다).
- **D-4 저장 키는 자리 번호.** 새 마이그레이션이 요건 행 표에 자리 번호 열을 더하고 기본 키를 (공고번호, 차수, 자리
  번호)로 바꾼다. 자리 번호는 그 공고의 요건 목록에서의 자리(1 부터)이고 저장이 매긴다. 읽기는 자리 번호 차례다.
  이미 든 행은 순번 차례로 채운다. 순번 열은 남는다.
- **D-5 주력분야는 판정 경로를 지나지 않는 둘째 짐으로 나른다.** 판정 커널의 타입은 바꾸지 않는다. 수집 포트가 요건
  목록과 **나란히 가는 덧붙임**(요건 행과 같은 차례 · 같은 길이 — 행마다 받은 글자 또는 없음)을 함께 나르고 저장이
  그것을 새 열에 적는다. 받은 글자 그대로다(원문 문자열 한 칸 — 쪼개지 않는다). 한 원문 항목에서 나온 행은 전부 같은
  값을 싣는다(읽지 못한 행도). 읽기 경로는 그 값을 돌려주지 않는다. 길이가 어긋난 덧붙임은 저장이 거절한다.
- **D-6 필드 계약.** 원문 키 `indstrytyMfrcFldList` 를 새 개념으로 등재한다(불투명 문자열 · 선택 · 면허제한 상세 축).
  PII 축은 비식별이다(공고의 제한이다). 문자열이 아닌 값이 오면 다른 요건 칸과 같이 그 항목을 떨군다. 승인 장부에
  운영자의 답(2026-12-18 「등재 + 요건 행에 저장」 — 판정에는 쓰지 않는다)을 새 행으로 옮긴다.
- **D-7 API 와 화면은 바꾸지 않는다.** 요건 출처 필드의 응답 칸은 이미 두 값을 함께 실을 수 있고, 평가 경로가 기록
  전용이라 새 값이 응답으로 나가지 않는다.
- **D-8 문서.** runbook §19.2 의 go/no-go 에서 두 축(두 칸 공존 · 공고 안의 순번 중복)을 걷고 2026-12-18 의 실측을
  적는다 — 남는 no-go 축은 「같은 (그룹, 순번)의 항목이 둘」이다. §19.6 의 예시를 고친다. OPEN 한 행을 닫고 한 행을 세운다.

## 알려진 제한

- 제한 면허는 읽었고 허용업종을 못 읽은 항목은 제한 면허만으로 평가된다(D-2) — 읽지 못한 행의 수가 그 사실을 센다.
- 되돌림은 스키마를 넘는다. 넓힌 키로 든 행(같은 순번이 둘 이상인 공고)은 앞 판의 키가 담지 못한다 — rollback.md 가
  그 공고를 세는 질의와 순서를 든다.
- 12-18 의 표본은 11 건이고 무작위가 아니다. 이 slice 가 받는 꼴은 그 표본이 보인 넷이다 — 다른 꼴은 첫 실 run 의
  마침 줄이 센다.

## 하네스 레인 변경

(없음 — 생기면 여기에 등재한다)
