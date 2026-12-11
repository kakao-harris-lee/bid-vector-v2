import type { components } from '../api/generated/operator-api';

import { displayOf, displayOrUnknown, unknownStateDisplay, type StateDisplay } from './stateDisplay';

/**
 * 화면 C(공고 워크시트)가 소비하는 상태 축의 표시 표(D-7E-4 · G2 13 행).
 *
 * 타입은 **생성 타입에서만** 온다 — 계약이 상태 값을 늘리면 `satisfies` 가 컴파일에서
 * 멈춘다(예: 진행 중인 7C②-b 가 `floorRateGroundsState` 에 `IMPLAUSIBLE` 을 더하면 이
 * 파일이 붉어진다). 문면은 **표면이 짓는다**(계약은 코드만 나른다) — 계산이 바뀐 뒤에도
 * 옛 문구가 남는 것을 막으려고 계약이 문장을 싣지 않기 때문이다.
 */
type Response = components['schemas']['BidPriceRequestResponse'];

/** `null` 가능한 칸은 값이 있을 때만 표를 본다 — `null` 은 「그 칸이 없다」이고 상태가 아니다. */
type Present<T> = Exclude<T, null | undefined>;

export const OUTCOME_DISPLAY = {
  REACHED: { label: '판정까지 갔음', tone: 'neutral' },
  NOT_REACHED: { label: '판정 전에 멈춤', why: '어디서 왜 멈췄는지는 아래 단계·사유가 말합니다', tone: 'neutral' },
} as const satisfies Record<Response['outcome'], StateDisplay>;

/**
 * DEC-05 · DEC-02 — **3안 자리**. 계약에 금액 칸이 없고 상태와 사유만 있다. 「빈 배열」이
 * 아니라 「이유 있는 상태」라는 것이 이 표의 요점이다.
 */
export const BID_PRICE_MENU_DISPLAY = {
  NOT_COMPUTED: {
    label: '아직 산출 안 함',
    why: '추천 투찰가는 아직 지원하지 않습니다. 금액을 직접 입력해 주세요',
    tone: 'absent',
  },
} as const satisfies Record<Response['bidPriceMenuState'], StateDisplay>;

export const BID_PRICE_MENU_REASON_DISPLAY = {
  MENU_PATH_NOT_WIRED: {
    label: '아직 산출하지 않는 자리',
    why: '계산을 해 보고 실패한 것이 아니라, 아직 계산하지 않습니다',
    tone: 'absent',
  },
} as const satisfies Record<Response['bidPriceMenuNotComputedReason'], StateDisplay>;

/**
 * DEC-10 — 근거가 되지 못하는 사유를 **갈라서** 말한다: 없다 · 게시값이 아니다 · 게시값이지만
 * 개연 범위 밖이다. 셋을 한 문구로 접으면 운영자가 원문 품질과 출처 문제를 구별할 수 없다.
 *
 * `IMPLAUSIBLE` 이 생긴 경위가 D-7E-4 의 설계 그대로다(7C②-b, 나중 머지 쪽이 더한다) — 계약이
 * 상태를 늘린 순간 생성 타입이 바뀌고 `satisfies` 가 **컴파일에서** 이 파일을 멈춰 세웠다.
 */
export const FLOOR_RATE_GROUNDS_DISPLAY = {
  USABLE: { label: '게시 하한율', why: '공고가 게시한 값이라 근거로 씁니다', tone: 'neutral' },
  ABSENT: { label: '게시 하한율 없음', why: '공고에 그 값이 없습니다', tone: 'absent' },
  IMPLAUSIBLE: {
    label: '게시 하한율이 개연 범위 밖',
    why: '게시값이지만 하한으로 성립하는 범위를 벗어나 근거로 쓰지 않습니다. 값을 고치지도 않습니다',
    tone: 'absent',
  },
  ORIGIN_NOT_PUBLISHED: {
    label: '게시값이 아님',
    why: '값은 있으나 출처가 게시값이 아니라 근거로 쓰지 않습니다',
    tone: 'absent',
  },
} as const satisfies Record<Response['floorRateGroundsState'], StateDisplay>;

export const FLOOR_RATE_ORIGIN_DISPLAY = {
  NOTICE_VALUE: { label: '공고 게시값', tone: 'neutral' },
  STATUTORY_TABLE: { label: '법정 표', tone: 'neutral' },
} as const satisfies Record<Present<Response['publishedFloorRateOrigin']>, StateDisplay>;

/** DEC-04 — 「재려 했으나 재지 못했다」와 다른 어휘다. 표본을 보지 않았으므로 표본 수를 적지 않는다. */
export const FLOOR_SHORTFALL_STATE_DISPLAY = {
  NOT_COMPUTED: { label: '재지 못함', tone: 'absent' },
} as const satisfies Record<Response['floorShortfallState'], StateDisplay>;

export const FLOOR_SHORTFALL_REASON_DISPLAY = {
  SHORTFALL_POLICY_NOT_PUBLISHED: {
    label: '하한 미달 정책 표가 아직 출하되지 않음',
    tone: 'absent',
  },
} as const satisfies Record<Response['floorShortfallNotComputedReason'], StateDisplay>;

export const ML_ANALYSIS_STATE_DISPLAY = {
  ANALYZED: { label: '분석함', tone: 'neutral' },
  UNAVAILABLE: { label: '분석 미가용', why: '분석 단계까지 갔으나 쓸 수 없었습니다', tone: 'absent' },
  SIMILARITY_PROJECTION_NOT_READY: { label: '유사 공고 투영이 준비되지 않음', tone: 'absent' },
  NOT_REACHED: { label: '분석 단계까지 가지 않음', why: '앞 단계에서 멈췄습니다. 분석을 쓸 수 없었던 것과 다릅니다', tone: 'absent' },
} as const satisfies Record<Response['mlAnalysisState'], StateDisplay>;

export const ML_UNAVAILABLE_REASON_DISPLAY = {
  SCORE_NOT_PROVIDED: { label: '점수 제공자가 없음', tone: 'absent' },
  DEADLINE_EXCEEDED: { label: '분석 기한 초과', tone: 'absent' },
  CIRCUIT_OPEN: { label: '분석 회로 차단', tone: 'absent' },
  RETRY_BUDGET_EXHAUSTED: { label: '재시도 예산 소진', tone: 'absent' },
  TRANSPORT_FAILED: { label: '전송 실패', tone: 'absent' },
  MODEL_NOT_READY: { label: '모델이 준비되지 않음', tone: 'absent' },
  RELEASE_MISMATCH: { label: '릴리스가 맞지 않음', tone: 'absent' },
  CONTRACT_VIOLATION: { label: '분석 응답 오류', tone: 'absent' },
  UNSUPPORTED_SCHEMA: { label: '지원하지 않는 자료 형식', tone: 'absent' },
  UNSUPPORTED_RELEASE: { label: '지원하지 않는 릴리스', tone: 'absent' },
  INVALID_REQUEST: { label: '요청이 유효하지 않음', tone: 'absent' },
} as const satisfies Record<Present<Response['mlUnavailableReason']>, StateDisplay>;

/** ML-03 — 값이 서는 날에도 그것은 **가격 적합도이고 확률이 아니다**. 이 문면은 확률 어휘를 쓰지 않는다. */
export const CONFIDENCE_STATE_DISPLAY = {
  NOT_AVAILABLE: { label: '신뢰도 없음', tone: 'absent' },
} as const satisfies Record<Response['confidenceState'], StateDisplay>;

export const CONFIDENCE_REASON_DISPLAY = {
  ML_SCORE_NOT_PROVIDED: { label: '분석 점수가 제공되지 않음', tone: 'absent' },
  ML_UNAVAILABLE: { label: '분석이 미가용', tone: 'absent' },
  SIMILARITY_PROJECTION_NOT_READY: { label: '유사 공고 투영이 준비되지 않음', tone: 'absent' },
  EVALUATION_NOT_REACHED_ML_STAGE: { label: '분석 단계까지 가지 않음', tone: 'absent' },
} as const satisfies Record<Response['confidenceNotAvailableReason'], StateDisplay>;

/** 보류인데 사유 칸이 비었을 때 — **약속하지 않는 쪽**이다(D-2 마지막 문장). */
export const LICENSE_VERDICT_WITHOUT_REASON_WHY = '면허 판정을 하지 못했습니다';

/**
 * 미판정 축 셋이 **같은 한 문장**을 쓴다(D-3) — 지침 §3 의 「서비스가 아직 하지 않는 일」 틀이고
 * 뒤에 직접 확인할 곳이 붙는다. 셋이 같은 사실이므로 사본을 만들지 않는다.
 */
export const UNJUDGED_AXIS_WHY = '아직 지원하지 않습니다. 공고문에서 직접 확인해 주세요';

/**
 * QUAL-01 · 03 — **판정 불가는 미달이 아니다**. 두 값이 같은 어조를 쓰지 않는다.
 *
 * **면허 판정의 표는 이것 하나다**(M18/18A D-10). 제안 카드는 같은 표를 제 좁은 키 타입으로
 * 읽는다(`noticeDisplay.SUGGESTION_LICENSE_VERDICT_DISPLAY`) — 표를 넓은 쪽(워크시트 응답)에
 * 매므로 제안 쪽 값 집합이 이 표 밖으로 늘면 **읽는 자리에서** 컴파일이 멈춘다.
 */
export const LICENSE_VERDICT_DISPLAY = {
  ELIGIBLE: { glyph: '✓', label: '면허 적합', tone: 'good' },
  INELIGIBLE: { glyph: '✕', label: '조건 미달', tone: 'bad' },
  UNCERTAIN: { glyph: '?', label: '판정 보류', why: LICENSE_VERDICT_WITHOUT_REASON_WHY, tone: 'unjudged' },
} as const satisfies Record<Response['licenseVerdict'], StateDisplay>;

/** 사유 행은 **설명이 필수**다 — 보류 알약이 그 설명을 그대로 쓰므로 빈 칸은 조용한 자리가 된다. */
interface ReasonDisplay extends StateDisplay {
  readonly why: string;
}

/**
 * COL-04 — 보류의 **사유마다 제 문구**다(M18/18A D-2). 사유 표도 하나이고, 제안 쪽 값 집합이
 * 같다는 사실은 `noticeDisplay` 의 읽는 자리가 타입으로 잠근다.
 *
 * 「면허를 입력하면 판정합니다」를 쓰지 않는다 — 입력 뒤에도 결합 규칙 사유가 남을 수 있어
 * **약속**이 된다(지침 §2). `REQUIREMENT_DATA_ABSENT` 에 「아직 받지 못했습니다」도 쓰지 않는다:
 * 커널은 저장된 요건 행이 0 일 때 이 값을 내고 「받기 전」과 「공고에 없음」을 가르지 못한다.
 *
 * **다섯 다 「판정하지 못했습니다」의 틀이다**(D-30 · cr r1 MEDIUM 5). 결합 규칙 사유에 「아직
 * 지원하지 않습니다」를 달면 그 설명을 쓰는 알약의 라벨이 「? 판정 보류」라서 **한 알약이 두
 * 「모름」을 말한다**(지침 §3 — 물음표는 확인하려다 보류된 것에만 쓰고, 한 알약은 한 사실만
 * 말한다). 이 사유도 **그 공고를 두고 판정을 시도했고 결론을 내지 못한** 자리다.
 */
export const LICENSE_UNCERTAIN_REASON_DISPLAY = {
  REQUIREMENT_DATA_ABSENT: {
    label: '요건 정보 없음',
    why: '이 공고의 면허 요건 정보가 없어 판정하지 못했습니다. 공고문에서 직접 확인해 주세요',
    tone: 'unjudged',
  },
  REQUIREMENT_UNPARSABLE: {
    label: '요건을 읽지 못함',
    why: '이 공고의 면허 요건을 읽지 못했습니다. 공고문에서 직접 확인해 주세요',
    tone: 'unjudged',
  },
  OPERATOR_LICENSES_NOT_DECLARED: {
    label: '내 면허 입력 전',
    why: '내 면허를 입력하지 않아 판정하지 못했습니다',
    tone: 'unjudged',
  },
  COLLECTION_FAILED: {
    label: '요건 수집 실패',
    why: '이 공고의 면허 요건을 받아 오지 못했습니다. 공고문에서 직접 확인해 주세요',
    tone: 'unjudged',
  },
  PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED: {
    label: '복수 업종 요건',
    why: '여러 업종이 함께 걸린 요건이라 판정하지 못했습니다. 공고문에서 직접 확인해 주세요',
    tone: 'unjudged',
  },
} as const satisfies Record<Present<Response['licenseUncertainReason']>, ReasonDisplay>;

/** 입력으로 가는 길이 서는 **유일한 사유**(D-2 · U-1) — 화면이 이 값을 손으로 적지 않는다. */
export const LICENSE_REASON_SOLVED_BY_INPUT = 'OPERATOR_LICENSES_NOT_DECLARED' as const;

/**
 * 보류 알약의 **설명은 사유의 설명**이다(D-2 · D-11) — 제안 카드와 워크시트가 같은 조립자를
 * 쓰므로 두 화면의 문면이 갈릴 자리가 없다.
 *
 * 사유가 표 밖 값이면 **보이는** 미지 상태의 라벨을 쓴다(`stateDisplay` 의 규율) — 어느 갈래에서도
 * 글자가 서므로 이 선택이 사실을 뒤집지 않는다.
 */
export function licenseVerdictDisplayOf(
  verdict: Response['licenseVerdict'],
  reason: Response['licenseUncertainReason'],
): StateDisplay {
  const base = displayOrUnknown(LICENSE_VERDICT_DISPLAY, verdict);
  if (verdict !== 'UNCERTAIN' || reason === null || reason === undefined) {
    return base;
  }
  const row = displayOf(LICENSE_UNCERTAIN_REASON_DISPLAY, reason);
  return { ...base, why: row === undefined ? unknownStateDisplay(reason).label : row.why };
}

export const LICENSE_MISSING_DETAIL_DISPLAY = {
  NOT_APPLICABLE: { label: '해당 없음', tone: 'neutral' },
  SINGLE_GROUP: { label: '한 그룹의 미보유 면허', tone: 'neutral' },
  MULTIPLE_GROUPS_NOT_FLATTENED: {
    label: '미충족 그룹이 여럿',
    why: '그룹끼리는 어느 하나만 맞으면 되므로 합쳐 적으면 전부 필요한 것처럼 읽힙니다',
    tone: 'neutral',
  },
} as const satisfies Record<Response['licenseMissingDetailState'], StateDisplay>;

/** QUAL-02 — 유효기간을 보지 않는다는 사실이 판정 결과에 드러나야 한다. */
export const LICENSE_VALIDITY_DISPLAY = {
  NOT_VERIFIED: { label: '유효기간 미검증', why: '면허 유효기간 확인은 아직 지원하지 않습니다', tone: 'unjudged' },
} as const satisfies Record<Response['licenseValidity'], StateDisplay>;

/**
 * QUAL-08 · QUAL-10 · QUAL-11 — 「판정했고 통과」와 「판정하지 않음」을 가른다.
 *
 * **미판정 축의 표도 이것 하나다**(M18/18A D-12). 프로필 절은 같은 표를 제 키 타입으로
 * 읽는다(`profileDisplay.UNJUDGED_AXIS_DISPLAY`) — 두 값 집합이 갈리면 그 줄이 컴파일에서 멈춘다.
 *
 * **물음표 표지를 떼었다**(D-3): 이 셋은 확인하려다 보류된 것이 아니라 **아직 지원하지 않는**
 * 일이고, 물음표는 곧 풀릴 것처럼 읽힌다(지침 §3).
 */
export const UNJUDGED_AXIS_DISPLAY = {
  QUAL_08_REGION: { label: '지역', why: UNJUDGED_AXIS_WHY, tone: 'unjudged' },
  QUAL_10_PERFORMANCE: { label: '실적', why: UNJUDGED_AXIS_WHY, tone: 'unjudged' },
  QUAL_11_CONSTRUCTION_CAPACITY: { label: '시평액', why: UNJUDGED_AXIS_WHY, tone: 'unjudged' },
} as const satisfies Record<Response['unjudgedAxes'][number], StateDisplay>;

/** 미판정 축 줄의 **머리말** — 화면 셋이 같은 글자를 쓰므로 사전에 둔다(D-7). */
export const UNJUDGED_AXES_HEADING = '아직 지원하지 않는 조건';

/**
 * 미판정 축이 **빈** 자리 — 0 을 0 이라고 쓴다(지침 §3).
 *
 * 계약은 이 목록을 **늘 싣는다**(「입력이 있든 없든 V2 에 판정이 없는 축」 셋) — 그래서 목록이
 * 비는 날은 그 조건에 판정이 생긴 날이고 이 문장이 참이다.
 */
export const UNJUDGED_AXES_EMPTY_TEXT = '지원하지 않는 조건은 없습니다.';

/** DEC-01 — 기초금액이 **어떻게 정해졌나**. 파생이 원본을 덮지 않는다는 사실이 이 칸으로 보인다. */
export const BASE_AMOUNT_RESOLUTION_DISPLAY = {
  DIRECT: { label: '게시값 그대로', tone: 'neutral' },
  FALLBACK_FROM_BUDGET: { label: '예산 키에서 폴백', tone: 'neutral' },
  DERIVED_FROM_OPENING: { label: '개찰 결과로 계산', tone: 'neutral' },
} as const satisfies Record<Present<Response['baseAmountResolution']>, StateDisplay>;

/**
 * 진행 중 건수 줄(M18/18A D-6) — **세는 것을 그대로 말한다**. 서버는 이 서비스에 기록된 투찰만
 * 세고, 화면은 그 수를 읽기 전용으로 쓴다(입력 요소가 없다). 앞 판의 「서버가 센 수로 남은 투찰
 * 여력을 계산합니다」는 주어가 내부의 말이었고 「여력」을 계산한다고 과장했다.
 */
export const ACTIVE_BIDS_COUNT_NOTE = '이 서비스에 기록한 투찰만 셉니다.';

/**
 * R-4 — 채널 발송은 없고 **알림함 기록까지**다. 「처음 적혔다」와 「이미 있던 항목을 갱신했다」를
 * 가른다: 후자는 중복 억제가 작동해 항목이 늘지 않았다는 뜻이고, 같은 공고를 다시 물은 운영자가
 * 알림함이 쌓이지 않는 이유를 그 자리에서 본다.
 */
export const INBOX_RECORD_STATE_DISPLAY = {
  RECORDED_NEW: { label: '알림함에 적음', tone: 'neutral' },
  RECORDED_UPDATED: { label: '알림함의 기존 항목을 갱신', tone: 'neutral' },
  NOT_RECORDED: { label: '적지 않음', tone: 'absent' },
} as const satisfies Record<Response['inboxRecordState'], StateDisplay>;

/** 적지 않은 사유 둘 — 처방이 다르다(앞은 부르는 방식, 뒤는 저장 실패다). */
export const INBOX_RECORD_REASON_DISPLAY = {
  NO_ACCOUNT_SUBJECT: { label: '이 요청에 계정 주체가 없음(세션으로 부르면 적힙니다)', tone: 'absent' },
  INBOX_WRITE_FAILED: { label: '알림함 저장이 실패함(평가 결과는 유효합니다)', tone: 'absent' },
} as const satisfies Record<Present<Response['inboxRecordNotRecordedReason']>, StateDisplay>;

/**
 * **고지 넷은 늘 전수가 실린다.** 계약은 코드만 나르고 문장은 여기서 짓는다 — DEC-03 의
 * 「법정 하한율 미해석」이 이 표의 한 행이다.
 */
export const DISCLOSURE_SENTENCE = {
  YEGA_DRAWN_PRIVATELY: {
    label: '예정가격은 개찰 전 비공개 추첨으로 정해져 정확한 낙찰하한을 보장할 수 없습니다.',
    tone: 'neutral',
  },
  NOT_AUTO_SUBMITTED: {
    label: '이 화면은 투찰을 대신 제출하지 않습니다. 제출은 나라장터에서 직접 해 주세요.',
    tone: 'neutral',
  },
  STATUTORY_FLOOR_RATE_NOT_INTERPRETED: {
    label: '법정 하한율은 해석하지 않습니다. 근거로 쓰는 것은 공고가 게시한 하한율뿐입니다.',
    tone: 'neutral',
  },
  PRICE_FITNESS_IS_NOT_PROBABILITY: {
    label: '가격 적합도는 낙찰 확률이 아닙니다.',
    tone: 'neutral',
  },
} as const satisfies Record<Response['disclosures'][number], StateDisplay>;
