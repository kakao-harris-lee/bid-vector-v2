package bidvector.adapters.retention

import bidvector.procurement.FieldConcept

/**
 * **등재 개념의 PII 축 분류** — 「어느 계약 개념이 업체 식별을 나르는가」를 **한 자리**에 선언한다
 * (D-6B3-5 ①, privacy F-6·F-7 · vr R2-F1).
 *
 * 왜 분류가 **분할**이어야 하는가: 앞 판은 지울 개념을 운영자 결정이 이름으로 부른 **열거**로 두었고,
 * 그래서 셋째 운반자(`OPENING_COMPANY_INFO`)가 조용히 남았다 — 마스킹 test 전부가 같은 두 개념에서
 * 키를 끌어왔으므로 「선언한 것은 지운다」만 재고 **「나르는 것을 다 선언했는가」**를 재지 않았다.
 * 그 사각의 대가는 비싸다: 한 번 마스킹된 행은 표지가 찍혀 **다시 마스킹할 수 없다**(V18 관문 ④).
 *
 * 그래서 [COMPANY_IDENTITY_CONCEPTS] 와 [NON_PII_CONCEPTS] 는 `FieldConcept` 전수의 **분할**이고
 * (`FieldConceptPiiAxisTest` 가 합집합 등식과 서로소를 잰다), 새 개념은 **분류 없이는 빌드를 지나지
 * 못한다**. 분류하려면 사람이 그 개념의 값 모양을 보게 되고, 그것이 이 게이트의 전부다 —
 * `notice` 열 축에 세운 등식(`NOTICE_SNAPSHOT_CLASSIFIED_COLUMNS`)과 같은 꼴이다.
 */
internal val COMPANY_IDENTITY_CONCEPTS: Set<FieldConcept> =
    setOf(
        // 투찰업체명(`prcbdrNm`) — 개찰완료 축의 투찰자 상호.
        FieldConcept.BID_COMPANY_NAME,
        // 최종낙찰업체명(`bidwinnrNm`) — 낙찰 목록의 상호.
        FieldConcept.AWARD_COMPANY_NAME,
        // 개찰결과 목록의 합성 문자열(`opengCorpInfo`) — 수집 시점 마스킹이 사업자등록번호·대표자명을
        // 버리고 **상호·투찰금액·투찰율**을 남긴다. 성분 0 이 상호이므로 이 개념도 업체 식별을 나른다.
        // 성분만 떼지 않고 **키 전체를 지운다**: 이 slice 의 fail-closed 관례이고, 보존 경로에서
        // 위치 추측은 금지다(합성 형태가 바뀌면 조용히 상호가 남는다).
        FieldConcept.OPENING_COMPANY_INFO,
    )

/**
 * PII 를 나르지 않는 개념 전수 — 분할의 다른 쪽이다. **열거라야 한다**: 「나르지 않는다」가 개념마다
 * 적혀 있지 않으면 분류 누락과 「검토해 보니 아니다」가 구별되지 않는다.
 *
 * 자연인 축(담당자 이름·전화·전자우편 · 사업자등록번호 · 대표자명)은 **계약에 등재되지 않는다**
 * (D-3H-7) — 그래서 이 목록에도, 위 목록에도 없다. 그 부재는 `FieldContractTest` 와 마스킹의
 * allow-list 반전이 함께 진다.
 *
 * **이 분류가 보지 않는 것 둘**(알려진 제한으로 등재 — runbook 17·18).
 * ① **값의 내용**: 아래 자유텍스트 개념(공고명·적용기준내용·시공능력요건·업무분류라벨 ·
 * **면허제한명·허용업종목록·주력분야**)은 상류가 쓰는 자유 문자열이다. 「그 키가 담기로 한 것」은 사람 이름도 상호도 아니지만 담겨 **들어오면**
 * 그 문자열은 영구히 남는다(`raw_observation` 은 파기 대상이 아니고 마스킹은 키로 고른다) — 측정이
 * 아니라 **가정**이고 `OPEN-6B3-FREE-TEXT-PII-AXIS` 가 운영 첫 실행 전 재확인을 건다.
 * ② **rawName 단위**: 분할은 개념 단위라, 업체 식별을 나르는 새 키가 **기존 비PII 개념 아래로**
 * 등재되면 아무것도 붉어지지 않는다(`opengCorpInfo` 가 그 꼴이었다). 오늘 그런 키는 없다.
 */
internal val NON_PII_CONCEPTS: Set<FieldConcept> =
    setOf(
        // 공고·입찰 식별자와 차수 축
        FieldConcept.NOTICE_NUMBER,
        FieldConcept.NOTICE_ROUND,
        // 공고종류명(M18/18C D-9) — 문서 열거 어휘 넷(등록·변경·취소·재공고)이라 업체를 가리키지 않는다.
        FieldConcept.NOTICE_KIND,
        FieldConcept.REBID_NUMBER,
        FieldConcept.BID_CLASSIFICATION_NUMBER,
        FieldConcept.RESERVE_PRICE_SEQUENCE,
        FieldConcept.LICENSE_LIMIT_GROUP_NUMBER,
        FieldConcept.LICENSE_LIMIT_SEQUENCE_NUMBER,
        FieldConcept.OPENING_RANK,
        FieldConcept.DRAW_NUMBER,
        FieldConcept.DRAW_FLAG,
        FieldConcept.PARTICIPANT_COUNT,
        // 공공기관 식별자 — **기관**의 이름·코드이고 자연인도 사업자 상호도 아니다. 그 값이 사는
        // `notice` 는 기한 파기 대상이고 `notice_audit` 스냅숏은 열 집합 등식이 따로 잠근다.
        FieldConcept.DEMAND_AGENCY_CODE,
        FieldConcept.DEMAND_AGENCY_NAME,
        FieldConcept.NOTICE_AGENCY_CODE,
        FieldConcept.NOTICE_AGENCY_NAME,
        // 분류·라벨·자유텍스트 — 상류 의미상 담당자 값이 아니다(privacy r2 의 전수 분류와 같은 판정).
        FieldConcept.BUSINESS_CATEGORY_CODE,
        FieldConcept.BUSINESS_CATEGORY_LABEL,
        FieldConcept.PUBLIC_PROCUREMENT_CLASS_CODE,
        FieldConcept.PUBLIC_PROCUREMENT_CLASS_NAME,
        FieldConcept.SERVICE_DIVISION,
        FieldConcept.MAIN_CONSTRUCTION_TYPE,
        FieldConcept.PROGRESS_DIVISION,
        FieldConcept.NOTICE_TITLE,
        FieldConcept.AWARD_METHOD_CODE,
        FieldConcept.AWARD_METHOD_NAME,
        FieldConcept.AWARD_METHOD_APPLICATION_STANDARD,
        // M18/18D D-1 — 공고 사실 넷. **공사 현장의 지역·설명회 장소는 발주 대상의 소재지**이고 업체의
        // 주소가 아니다(그 자리는 조달청이 정한다). 원문 주소는 공개 포털의 딥링크이고 그 호스트는 허용
        // 목록 하나다. 현장설명 일시는 시각이다. 앞 둘은 **상류 자유 문자열**이라 아래 제한 ① 의 목록에
        // 든다 — 담기로 한 것은 지역·장소지만 담겨 들어오면 그 문자열은 영구히 남는다.
        FieldConcept.CONSTRUCTION_SITE_REGION,
        FieldConcept.BRIEFING_PLACE,
        FieldConcept.NOTICE_DETAIL_URL,
        FieldConcept.APPLICATION_BASIS_CONTENT,
        FieldConcept.PLANNED_PRICE_DECISION_METHOD,
        FieldConcept.CONSTRUCTION_CAPACITY_REQUIREMENT,
        // 면허제한 축 셋(M17/17I · P-17) — **요구되는 자격의 이름**이고 그 자격을 가진 업체의 이름이
        // 아니다. 면허제한명·허용업종목록은 면허·업종 분류의 명칭이고(상류 문면도 그 둘을
        // *"면허제한코드/면허제한명"*·*"허용업종명/허용업종코드"* 로 적는다), 업종제한여부는 `Y`/`N`
        // 술어다. 다만 앞 둘은 **상류 자유 문자열**이라 아래 제한 ① 의 목록에 든다 — legacy 실측이
        // 협회 회원 자격 같은 문면을 보였고, 그것은 단체 요건이지 업체 식별이 아니다.
        FieldConcept.LICENSE_LIMIT_NAME,
        FieldConcept.PERMITTED_INDUSTRY_LIST,
        FieldConcept.INDUSTRY_RESTRICTION_FLAG,
        // M19/19A — 주력분야도 **공고가 건 제한**이지 그 제한을 만족하는 업체의 이름이 아니다. 같은
        // 사유로 비식별이고, 상류 자유 문자열이라 위 둘과 같이 제한 ① 의 목록에 든다.
        FieldConcept.INDUSTRY_MAIN_FIELD_LIST,
        // 금액·율 축
        FieldConcept.BASE_AMOUNT,
        FieldConcept.ESTIMATED_AMOUNT,
        FieldConcept.ALLOCATED_BUDGET,
        FieldConcept.AWARD_AMOUNT,
        FieldConcept.BID_AMOUNT,
        FieldConcept.BID_RATE,
        FieldConcept.WINNING_RATE,
        FieldConcept.FLOOR_RATE,
        FieldConcept.RESERVE_PRICE,
        FieldConcept.RESERVE_PRICE_PRELIMINARY,
        FieldConcept.RESERVE_PRICE_RANGE_BEGIN_RATE,
        FieldConcept.RESERVE_PRICE_RANGE_END_RATE,
        FieldConcept.PURE_CONSTRUCTION_COST,
        // A값 구성 축
        FieldConcept.A_NATIONAL_PENSION_PREMIUM,
        FieldConcept.A_HEALTH_INSURANCE_PREMIUM,
        FieldConcept.A_LONG_TERM_CARE_INSURANCE_PREMIUM,
        FieldConcept.A_RETIREMENT_MUTUAL_AID_CONTRIBUTION,
        FieldConcept.A_INDUSTRIAL_SAFETY_HEALTH_COST,
        FieldConcept.A_INDUSTRIAL_SAFETY_HEALTH_COST_GOODS,
        FieldConcept.A_SAFETY_MANAGEMENT_COST,
        FieldConcept.A_QUALITY_MANAGEMENT_COST,
        FieldConcept.A_QUALITY_MANAGEMENT_COST_APPLICABLE,
        FieldConcept.A_STANDARD_MARKET_UNIT_PRICE_AMOUNT,
        FieldConcept.A_STANDARD_MARKET_UNIT_PRICE_APPLICABLE,
        FieldConcept.BID_PRICE_FORMULA_A_APPLICABLE,
        FieldConcept.BID_PRICE_FORMULA_A_DISCLOSED_AT,
        FieldConcept.BASE_AMOUNT_DISCLOSED_AT,
        // 시각 축
        FieldConcept.NOTICE_POSTED_AT,
        FieldConcept.DEADLINE_AT,
        FieldConcept.BID_AT,
        FieldConcept.OPENING_SCHEDULED_AT,
        FieldConcept.BRIEFING_AT,
        FieldConcept.ACTUAL_OPENING_AT,
        FieldConcept.FINAL_AWARD_DATE,
    )
