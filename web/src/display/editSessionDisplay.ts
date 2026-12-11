import type { components } from '../api/generated/operator-api';

import { GROUNDS_CHECK_VERB_STEM } from './featureNames';
import { amountQualifierTextOf, amountTextOf } from './moneyDisplay';
import type { StateDisplay } from './stateDisplay';

type EditSessionResponse = components['schemas']['EditSessionResponse'];
type ValueRequest = components['schemas']['EditSessionValueRequest'];
/** 계약의 오류 코드 어휘 — **enum 이다**(23). 아래 409 사유 표의 키를 이것으로 잠근다. */
type ErrorCode = components['schemas']['ErrorBody']['code'];

/** 편집 세션이 다루는 전략 칸 — **계약 enum 전수**(`EditSessionBeginRequest.field`). */
export type StrategyField = NonNullable<components['schemas']['EditSessionBeginRequest']['field']>;

export type EditSessionState = EditSessionResponse['state'];

/** 제외 규칙 둘이 **같은 사실**을 말한다 — 사본을 두지 않는다(M18/18A D-7). */
const EXCLUDE_WINS_WHY = '하나라도 맞으면 제외합니다';

/**
 * 설정 화면의 세 표(M7/7E-2, D-7E2-2).
 *
 * 전략을 **직접 쓰는 operation 이 계약에 없다** — 모든 쓰기가 편집 세션(begin → value → confirm)을
 * 지난다. 그래서 이 파일이 드는 것은 ⓐ 칸의 문면 ⓑ 그 칸이 값을 싣는 **요청 칸의 이름** ⓒ 세션
 * 상태와 거절 사유의 문면이다. 셋 다 `satisfies Record<계약 enum, …>` 라 계약이 어휘를 늘리면
 * `tsc` 가 그 자리에서 멈춘다.
 */
export const STRATEGY_FIELD_DISPLAY: Record<StrategyField, StateDisplay> = {
  FOCUS_CATEGORY: { label: '관심 업종', why: '분류 코드 완전일치', tone: 'neutral' },
  FOCUS_REGION: { label: '관심 지역어', why: '공고문 지역 표기의 부분문자열', tone: 'neutral' },
  EXCLUDE_REGION: { label: '제외 지역어', why: EXCLUDE_WINS_WHY, tone: 'neutral' },
  REQUIRED_KEYWORD: { label: '필수 키워드', why: '모두 맞아야 통과합니다', tone: 'neutral' },
  EXCLUDE_KEYWORD: { label: '제외 키워드', why: EXCLUDE_WINS_WHY, tone: 'neutral' },
  MIN_BUDGET: { label: '예산 하한', why: '기초금액 기준(원)', tone: 'neutral' },
  MAX_BUDGET: { label: '예산 상한', why: '기초금액 기준(원)', tone: 'neutral' },
  MINIMUM_MATCH_SCORE: { label: '최소 적합도', tone: 'neutral' },
  // ML-03 · D-ML-4 — **확률 어휘를 쓰지 않는다**. 이 값은 「적격(하한 이상)」 쪽 점수이고
  // 낙찰 확률이 아니다. 라벨이 길어도 그 구분을 지우지 않는다.
  MINIMUM_PROBABILITY_SCORE: {
    label: '최소 적격 점수',
    why: '낙찰 확률이 아닙니다. 하한 이상에 들 가능성 쪽 점수입니다',
    tone: 'neutral',
  },
  // **경계를 말하고 결과를 약속하지 않는다**(M18/18B D-5′ · 지침 §2). 「이 점수 이상이면 즉시
  // 투찰로 판정합니다」는 오늘 거짓이다 — 분석 점수가 없으면 사다리가 어느 분기도 평가하지 않고
  // 「분석 미가용」으로 내려온다. 그 사실 한 줄은 접힌 묶음의 머리가 든다.
  BID_NOW_THRESHOLD: {
    label: '즉시 투찰 기준 점수',
    why: '이 점수 이상을 즉시 투찰로 가를 경계입니다',
    tone: 'neutral',
  },
  // 사다리의 셋째 구간은 **말하지 않는다**: 그 판정의 이름이 입찰함 상태의 「건너뜀」과 겹쳐,
  // 한 글자가 두 뜻을 갖는다(새 낱말을 들이는 것은 지침의 일이다).
  REVIEW_THRESHOLD: {
    label: '검토 기준 점수',
    why: '즉시 투찰 기준과 이 점수 사이를 검토로 가를 경계입니다',
    tone: 'neutral',
  },
  CANDIDATE_LIMIT: { label: '후보 상한', why: '목록에 보이는 수의 상한입니다', tone: 'neutral' },
  // 기능 이름은 **사전에서 온다**(M17/17A D-1·D-3). 「거부된다」도 걷었다 — 운영자가 보는
  // 것은 서버의 판정이 아니라 **자기가 할 수 없는 일**이다.
  MAX_ACTIVE_BIDS: {
    label: '활성 투찰 상한',
    why: `이 값이 없으면 ${GROUNDS_CHECK_VERB_STEM}할 수 없습니다`,
    tone: 'neutral',
  },
};

/** 값이 실리는 요청 칸의 이름 — 계약이 네 칸만 두고 `field` 가 그 하나를 고른다. */
export type ValueSlot = 'terms' | 'amountWon' | 'number' | 'count';

/**
 * 칸 13 → 요청 칸 4. **계약 주석(L-3)이 적은 배정 그대로**다: 업종·지역·키워드 다섯은 `terms`,
 * 예산 둘은 `amountWon`, 임계 넷은 `number`, 후보 상한·여력 상한은 `count`.
 *
 * 표인 이유: 계약은 「`field` 가 이름하는 칸 **하나**가 필수」이고 다른 칸이 함께 오면 400 이다.
 * 분기로 적으면 칸 하나를 빠뜨린 요청이 런타임에만 드러난다.
 */
export const FIELD_VALUE_SLOT = {
  FOCUS_CATEGORY: 'terms',
  FOCUS_REGION: 'terms',
  EXCLUDE_REGION: 'terms',
  REQUIRED_KEYWORD: 'terms',
  EXCLUDE_KEYWORD: 'terms',
  MIN_BUDGET: 'amountWon',
  MAX_BUDGET: 'amountWon',
  MINIMUM_MATCH_SCORE: 'number',
  MINIMUM_PROBABILITY_SCORE: 'number',
  BID_NOW_THRESHOLD: 'number',
  REVIEW_THRESHOLD: 'number',
  CANDIDATE_LIMIT: 'count',
  MAX_ACTIVE_BIDS: 'count',
} as const satisfies Record<StrategyField, ValueSlot>;

/**
 * 그 칸에 **`null` 을 명시적 비움으로 보내도 되는가**(M9 D-1) — 계약이 받는 집합과 같아야 한다.
 *
 * 왜 표인가: 계약은 「`amountWon` 일 때만 `null`」을 스키마 형태로 말할 수 없고(평탄 게이트가
 * `oneOf` 를 막는다) 서버가 그 경계를 강제한다. 화면이 「비어 있으면 비움으로 보내자」를 칸마다
 * 분기로 적으면 받지 않는 칸에 `null` 을 보내 400 을 받고, 운영자에게는 그것이 「값 보내기가
 * 안 된다」로만 보인다. 그래서 **받는 집합을 화면 쪽에도 명시**하고, 계약이 칸을 늘리면
 * `satisfies` 가 이 자리에서 멈춘다.
 *
 * 어휘 다섯은 **`false` 다**: 그쪽을 비우는 길은 `terms: []` 이고(`termsOf('')`), `null` 은 400 이다
 * — 비우는 표기가 칸마다 다르다는 사실을 한 값으로 접지 않는다.
 *
 * `true` 는 **`amountWon` 칸을 읽는 필드에만** 둘 수 있다(아래 교집합 `satisfies`). 그래서
 * [valueBodyOf] 가 비움을 그 칸 이름으로 싣는 것이 구성상 옳다 — 다른 칸의 필드를 `true` 로
 * 돌리면 `tsc` 가 그 자리에서 멈춘다(엉뚱한 칸에 `null` 을 실어 400 을 받는 길이 없다).
 */
export const FIELD_ACCEPTS_NULL = {
  FOCUS_CATEGORY: false,
  FOCUS_REGION: false,
  EXCLUDE_REGION: false,
  REQUIRED_KEYWORD: false,
  EXCLUDE_KEYWORD: false,
  MIN_BUDGET: true,
  MAX_BUDGET: true,
  MINIMUM_MATCH_SCORE: false,
  MINIMUM_PROBABILITY_SCORE: false,
  BID_NOW_THRESHOLD: false,
  REVIEW_THRESHOLD: false,
  CANDIDATE_LIMIT: false,
  MAX_ACTIVE_BIDS: false,
} as const satisfies Record<StrategyField, boolean> & Record<Exclude<StrategyField, AmountWonField>, false>;

/** `amountWon` 칸을 읽는 필드 — [FIELD_ACCEPTS_NULL] 이 `true` 를 둘 수 있는 유일한 자리다. */
type AmountWonField = {
  [K in StrategyField]: (typeof FIELD_VALUE_SLOT)[K] extends 'amountWon' ? K : never;
}[StrategyField];

/** 세션 상태 다섯 전수 — 종단 셋과 진행 둘이 어조로 갈린다. */
export const EDIT_SESSION_STATE_DISPLAY = {
  WAITING_FOR_VALUE: { label: '값 입력 대기', tone: 'neutral' },
  WAITING_FOR_CONFIRMATION: { label: '확인 대기', tone: 'neutral' },
  APPLIED: { label: '적용됨', tone: 'good' },
  CANCELLED: { label: '취소됨', why: '다시 하려면 처음부터 시작해 주세요', tone: 'absent' },
  EXPIRED: { label: '만료됨', why: '열어 본 시점에 이미 만료였습니다', tone: 'absent' },
} as const satisfies Record<EditSessionState, StateDisplay>;

/**
 * 편집 세션의 409 거절 사유 — 계약이 `value` 아래에 적은 **여덟 코드 전수**이고 나머지 쓰기
 * 셋이 같은 목록을 가리킨다.
 *
 * 문면이 사유를 **가른다**: 「같은 명령을 다시 보냈다」와 「전략이 그동안 바뀌었다」는 운영자가
 * 할 일이 다르다. 모르는 코드는 `displayOrUnknown` 이 보이는 미지 상태로 낸다(이 표에 폴백을
 * 두지 않는다).
 *
 * **키가 계약 enum 으로 잠겨 있다**(CR r1 M-3): `ErrorBody.code` 는 `type: string` 이 아니라
 * **enum 23** 이다 — 앞 판은 7E-1 의 `NOTICE_STATUS_DISPLAY` 선례(그쪽은 `NoticeSummary.status`
 * 가 실제로 `type: string` 이다)를 이 축으로 잘못 끌어왔다. 그래서 `satisfies Partial<Record<…>>`
 * 로 **키 오타와 계약의 코드 개명이 컴파일에서 멈추게** 한다.
 *
 * 선언 타입은 `Record<string, …>` 로 남긴다 — 조회가 `displayOrUnknown` 을 지나므로 계약이 코드를
 * **늘렸을 때** 그 값을 그대로 보일 수 있어야 한다(런타임 거동은 바뀌지 않는다). `Partial` 인
 * 이유는 이 표가 **편집 세션의 사유만** 든다는 것이다(23 가운데 여덟).
 */
export const EDIT_SESSION_CONFLICT_DISPLAY: Readonly<Record<string, StateDisplay>> = {
  SESSION_EXPIRED: { label: '세션이 만료됐습니다', why: '새로 시작해 주세요', tone: 'absent' },
  IDEMPOTENCY_CONFLICT: {
    label: '같은 명령에 다른 값이 왔습니다',
    why: '앞서 보낸 명령과 값이 다릅니다',
    tone: 'bad',
  },
  ACTOR_MISMATCH: { label: '세션을 연 주체가 다릅니다', tone: 'bad' },
  SYSTEM_ACTOR_NOT_PERMITTED: { label: '시스템 주체로는 할 수 없습니다', tone: 'bad' },
  STALE_REVISION: {
    label: '그동안 전략이 바뀌었습니다',
    why: '지금 값을 다시 읽고 처음부터 고쳐 주세요',
    tone: 'bad',
  },
  INVALID_TRANSITION: { label: '지금 단계에서 할 수 없습니다', tone: 'bad' },
  SESSION_ALREADY_ACTIVE: { label: '이미 진행 중인 세션이 있습니다', tone: 'bad' },
  EDIT_SESSION_CONFLICT: { label: '동시 편집이 부딪쳤습니다', why: '다시 시도해 주세요', tone: 'bad' },
} satisfies Partial<Record<ErrorCode, StateDisplay>>;

/**
 * 값 입력이 운영자에게 묻는 꼴 — 요청 칸에서 나온다(칸마다 `if` 를 두지 않는다).
 *
 * `shape` 는 **받아들이는 문자열 전체의 모양**이다. 앞자리만 읽는 파서를 쓰지 않는 이유는
 * CR H-2 · v H-1 이다: `parseInt('1,200,000,000')` 은 **1** 이고 `Number.isFinite` 를 통과하므로
 * 「수로 읽히지 않으면 보내지 않는다」 가드를 **지나간다**. 그 결과 운영자가 적은 값과 다른 값이
 * 저장됐다(실 서버 실측: 예산 상한 `50,000,000` 입력 → 저장 `50`).
 *
 * 그래서 **문자열 전체가 그 모양일 때만** 받는다. 쉼표·단위·지수·꼬리 문자는 거부이고, 앞뒤
 * 공백만 정규화한다(그 정규화의 결과는 확인 화면이 **본문의 값**으로 보여 준다).
 */
export const SLOT_INPUT = {
  terms: { kind: 'TERMS', hint: '쉼표로 나눕니다. 비우면 그 조건을 지웁니다.', shape: null, accepts: '쉼표로 나눈 어휘' },
  // 「비우면 지웁니다」가 **이 칸에도** 선다(M9 D-1) — 이 칸을 읽는 필드 둘이 모두 비움을 받는다.
  amountWon: {
    kind: 'INTEGER',
    hint: '원 단위 정수. 비우면 그 금액대를 지웁니다.',
    shape: /^\d+$/u,
    accepts: '자리 구분 없는 원 단위 정수(예: 1200000000)',
  },
  number: { kind: 'DECIMAL', hint: '0 과 1 사이의 소수', shape: /^-?\d+(\.\d+)?$/u, accepts: '소수(예: 0.42)' },
  count: { kind: 'INTEGER', hint: '건수', shape: /^\d+$/u, accepts: '정수 건수(예: 5)' },
} as const satisfies Record<
  ValueSlot,
  {
    readonly kind: 'TERMS' | 'INTEGER' | 'DECIMAL';
    readonly hint: string;
    /** `null` 은 어휘 칸(모양 검사가 없다). */
    readonly shape: RegExp | null;
    /** 거부 얼굴이 운영자에게 말하는 「받는 모양」. */
    readonly accepts: string;
  }
>;

/**
 * 쉼표로 적은 어휘를 배열로 — **빈 원소를 보내지 않는다**(계약이 공백뿐인 원소를 400 으로
 * 거부한다). 반환이 `readonly` 가 아닌 이유는 그대로 요청 본문의 칸에 들어가기 때문이다
 * (생성 타입의 그 칸이 가변 배열이다).
 */
export function termsOf(raw: string): string[] {
  const terms = raw
    .split(',')
    .map((one) => one.trim())
    .filter((one) => one !== '');
  // **중복을 접는다**(CR r1 L-4) — 프로필 자격 사실의 세 배열은 계약이 `uniqueItems: true` 로
  // 두어 중복이 400 이다. 전략 어휘 쪽은 그 제약이 없지만 중복을 보낼 이유도 없다(같은 조건을
  // 두 번 세는 것은 운영자의 뜻이 아니다). 첫 등장 순서를 지킨다.
  return [...new Set(terms)];
}

/**
 * `value` 요청 본문 — **`field` 가 이름하는 칸 하나만** 싣는다. 다른 칸이 함께 가면 400 이고,
 * 그 선택을 표가 한다.
 *
 * **모양에 맞지 않으면 `null`** 이다 — 호출자가 보내지 않고 무엇을 받는지 말한다. 앞자리만
 * 읽어 「읽히기는 하지만 다른 수」를 보내는 일이 없다(CR H-2 · v H-1).
 */
export function valueBodyOf(field: StrategyField, commandId: string, raw: string): ValueRequest | null {
  const slot = FIELD_VALUE_SLOT[field];
  if (slot === 'terms') {
    return { commandId, field, terms: termsOf(raw) };
  }
  const normalized = raw.trim();
  /**
   * **빈 칸은 비움이다**(M9 D-1) — 어휘 칸과 같은 약속이고, 받는 칸에서만 그렇다. 받지 않는 칸은
   * 아래 모양 검사로 떨어져 `null` 이고 화면이 「받는 모양」을 말한다(앞 판과 같은 거동).
   *
   * 운영자가 실수로 지우는 자리가 아니다: 이 본문은 **값 단계**에서 가고 적용은 확인 단계의
   * 「적용」이 한다 — 그 사이에 확인 화면이 「비움 — 이 조건을 지웁니다」를 보인다.
   */
  if (normalized === '' && FIELD_ACCEPTS_NULL[field]) {
    return { commandId, field, amountWon: null };
  }
  const { shape } = SLOT_INPUT[slot];
  if (shape === null || !shape.test(normalized)) {
    return null;
  }
  const parsed = Number(normalized);
  /**
   * **안전 정수 범위를 넘으면 보내지 않는다**(v r2 L-1 · CR r2 L2R-3). `^\d+$` 를 지난
   * `'9007199254740993'` 은 `Number` 가 `…992` 로 **접고** `Number.isFinite` 는 참이다 — 실 서버
   * 실측에서 그 접힌 값이 저장됐다(확인 화면이 접힌 값을 보이므로 사슬 자체는 성립했지만, 입력과
   * 저장값이 다르고 거부도 없었다).
   *
   * 앞 판 주석은 `isFinite` 가 「아주 긴 자리 수」를 막는다고 적었는데 **틀렸다**: 그 가드가
   * 걸리는 것은 309 자리 이상뿐이다. 소수 칸은 정수가 아니므로 유한성만 본다.
   */
  if (!Number.isFinite(parsed)) {
    return null;
  }
  if (slot !== 'number' && !Number.isSafeInteger(parsed)) {
    return null;
  }
  if (slot === 'amountWon') {
    return { commandId, field, amountWon: parsed };
  }
  if (slot === 'count') {
    // 건수는 정수다 — 모양과 안전 정수 검사가 이미 지났으므로 여기서 깎이는 값이 없다.
    return { commandId, field, count: parsed };
  }
  return { commandId, field, number: parsed };
}

/**
 * 확인 화면의 「보낸 값」 — **본문에 실린 값**에서 그린다(원문이 아니다).
 *
 * 왜 본문에서 그리는가(CR H-2 ②): 원문을 보이면 운영자는 자기가 적은 것을 확인하고 「적용」을
 * 누르는데 서버로 간 값은 다를 수 있었다. 금액은 **지금 값과 같은 포맷터**를 쓰므로 둘이 다르면
 * `1,200,000,000원` ↔ `1원` 처럼 눈에 보인다.
 */
export function sentValueView(field: StrategyField, body: ValueRequest): FieldValueView {
  const slot = FIELD_VALUE_SLOT[field];
  if (slot === 'terms') {
    return termsView(body.terms ?? []);
  }
  if (slot === 'amountWon') {
    // **`0` 을 지어내지 않는다**(CR r2 L2R-4): 짝이 어긋나 그 칸이 비면 「0원」이 아니라 **값이
    // 없다**고 말한다. 확인 화면은 이 slice 가 지어낸 값을 가장 강하게 금하는 자리다.
    //
    // `null`(명시적 비움, M9 D-1)도 같은 자리로 간다 — 보낸 값이 「없음」인 것이 맞고, 패널이
    // 그 `text: null` 을 「비움 — 이 조건을 지웁니다」로 그린다(어휘 칸의 `terms: []` 와 같다).
    return body.amountWon === undefined || body.amountWon === null
      ? { text: null }
      : { text: `${body.amountWon.toLocaleString('ko-KR')}원` };
  }
  if (slot === 'count') {
    return numberView(body.count);
  }
  return numberView(body.number);
}

type Strategy = components['schemas']['StrategyReadResponse'];

export interface FieldValueView {
  /** 지금 값의 문면. `null` 은 **미설정**이고 화면은 빈 자리를 보인다(0 으로 지어내지 않는다). */
  readonly text: string | null;
  /** 금액의 basis·과세·provenance 처럼 값만으로 뜻이 서지 않는 축(R-BASIS-06). */
  readonly qualifier?: string;
}

function termsView(terms: readonly string[]): FieldValueView {
  return { text: terms.length === 0 ? null : terms.join(', ') };
}

/**
 * 금액은 **값만 싣지 않는다** — basis·통화·과세·provenance 를 함께 보인다(R-BASIS-06). 네 칸
 * 가운데 하나라도 없으면 그 사실을 적는다(짐작하지 않는다).
 */
function budgetView(
  won: number | null | undefined,
  currency: string | null | undefined,
  vat: string | null | undefined,
  provenance: string | null | undefined,
): FieldValueView {
  if (won === null || won === undefined) {
    return { text: null };
  }
  // 부속 칸은 **표의 문면**이다(M9 D-3) — 설정의 예산 칸이 화면 B·C 와 같은 말을 쓴다.
  //
  // **통화는 넘기지 않는다**(r1 CR M-1): 아래 `text` 가 이미 단위를 들었으므로 부속 칸이
  // 통화를 또 내면 `1,200,000,000원 / 원 · …` 이 된다. 같은 관례가 `noticeDisplay` 의
  // `amountDisplayOf` 에도 있다 — 거기서는 처음부터 넘기지 않았는데 이 자리만 벗었다.
  // 그래서 **통화만 있고 과세·출처가 없는 값**은 이제 아래 폴백으로 간다(그 쪽이 정직하다 —
  // 통화는 금액 글자가 이미 말했고, 적히지 않은 것은 과세와 출처다).
  const qualifier = amountQualifierTextOf({ vatTreatment: vat, provenance });
  return {
    // 단위는 **통화 표가 낸다**(r1 cr M-1 · v L-2) — 앞 판은 통화와 무관하게 「원」을 박았다.
    text: amountTextOf(won, currency),
    qualifier: qualifier ?? '단위·과세·출처 미기재',
  };
}

function numberView(value: number | null | undefined): FieldValueView {
  return { text: value === null || value === undefined ? null : String(value) };
}

/**
 * 칸 13 → **지금 값을 읽는 자리**. 전략 응답의 칸 이름이 편집 세션의 `field` 토큰과 다르므로
 * 그 대응을 표로 둔다 — 화면이 이름을 추측하지 않는다.
 *
 * 읽기만 한다: 값을 만들지 않고, 없으면 `null` 을 그대로 올린다.
 */
export const STRATEGY_FIELD_VALUE: Record<StrategyField, (strategy: Strategy) => FieldValueView> = {
  FOCUS_CATEGORY: (one) => termsView(one.focusCategories),
  FOCUS_REGION: (one) => termsView(one.focusRegionTerms),
  EXCLUDE_REGION: (one) => termsView(one.excludeRegionTerms),
  REQUIRED_KEYWORD: (one) => termsView(one.requiredKeywordTerms),
  EXCLUDE_KEYWORD: (one) => termsView(one.excludeKeywordTerms),
  MIN_BUDGET: (one) =>
    budgetView(one.minBudgetWon, one.minBudgetCurrency, one.minBudgetVatTreatment, one.minBudgetProvenance),
  MAX_BUDGET: (one) =>
    budgetView(one.maxBudgetWon, one.maxBudgetCurrency, one.maxBudgetVatTreatment, one.maxBudgetProvenance),
  MINIMUM_MATCH_SCORE: (one) => numberView(one.minimumMatchScore),
  MINIMUM_PROBABILITY_SCORE: (one) => numberView(one.minimumProbabilityScore),
  BID_NOW_THRESHOLD: (one) => numberView(one.bidNowThreshold),
  REVIEW_THRESHOLD: (one) => numberView(one.reviewThreshold),
  CANDIDATE_LIMIT: (one) => numberView(one.candidateLimit),
  MAX_ACTIVE_BIDS: (one) => numberView(one.maxActiveBids),
};

/** 화면이 칸을 그리는 순서 — 감시 조건 다섯 · 예산 둘 · 임계 넷 · 상한 둘(계약 enum 순서다). */
export const STRATEGY_FIELD_ORDER: readonly StrategyField[] = [
  'FOCUS_CATEGORY',
  'FOCUS_REGION',
  'EXCLUDE_REGION',
  'REQUIRED_KEYWORD',
  'EXCLUDE_KEYWORD',
  'MIN_BUDGET',
  'MAX_BUDGET',
  'MINIMUM_MATCH_SCORE',
  'MINIMUM_PROBABILITY_SCORE',
  'BID_NOW_THRESHOLD',
  'REVIEW_THRESHOLD',
  'CANDIDATE_LIMIT',
  'MAX_ACTIVE_BIDS',
];

/**
 * **접히는 칸**(M18/18B D-5′) — 기준 점수 둘이다.
 *
 * 왜 이 둘만인가: 이름이 「기준 점수」인 칸이 그 둘이고(지침 §4 가 「임계」를 그렇게 옮긴다),
 * 둘 다 **없으면 판정이 서지 않는** 한 쌍이다(서버가 그 둘을 함께 요구한다). 형제인 최소 적합도·
 * 최소 적격 점수는 **드롭의 문턱**이라 다른 축이다 — 접는 집합을 넓히는 것은 새 결정이다.
 *
 * 차례는 [STRATEGY_FIELD_ORDER] 가 들고, 이 목록은 **그 차례에서 빼낼 집합**이다 — 짝 단언이
 * 「남은 것 + 접힌 것 == 전수」를 센다(한쪽만 고치면 칸이 조용히 사라지거나 두 번 선다).
 */
export const ADVANCED_STRATEGY_FIELDS = [
  'BID_NOW_THRESHOLD',
  'REVIEW_THRESHOLD',
] as const satisfies readonly StrategyField[];

/** 접힌 묶음의 제목 — 명사다(지침 §1). */
export const ADVANCED_STRATEGY_HEADING = '고급';

/**
 * 접힘 **바로 위**의 그 문장을 요약과 잇는 설명 관계의 자리(M18/18B D-20).
 *
 * 왜 상수인가: 두 자리(문장의 `id` 와 요약의 `aria-describedby`)가 같은 글자를 써야 관계가
 * 선다 — 둘을 따로 적으면 한쪽만 바뀌는 날 관계가 **조용히 끊긴다**(끊긴 관계는 화면에서
 * 보이지 않는다).
 */
export const ADVANCED_STRATEGY_WHY_ID = 'strategy-advanced-why';

/**
 * 펼친 묶음의 **머리 두 줄**(D-5′).
 *
 * 첫 줄이 **오늘의 사실**이다. 두 값을 채워도 그 경계가 쓰이지 않는다 — 판정 사다리는 분석 점수가
 * 없으면 **어느 분기도 평가하지 않고** 「분석 미가용」으로 내려온다(출하 조립에서 그 점수가 늘
 * 없다). 그래서 칸의 설명도 「이 점수 이상이면 ~합니다」가 아니라 「~할 경계입니다」다(지침 §2 —
 * 약속은 그 조건이 실제로 그 결과를 열 때만 한다).
 *
 * 「추천 판정」이라 쓰지 않는다(팀장 확정) — 「추천 투찰가」와 섞인다.
 *
 * 둘째 줄은 **계약의 경계**다: 점수는 구조적으로 0 과 1 사이이고, 두 값이 다 있으면 서버가
 * 「검토 기준 ≤ 즉시 투찰 기준」을 강제한다(어기면 그 저장을 거부한다).
 */
export const ADVANCED_STRATEGY_LEAD = [
  '점수로 가르는 판정은 아직 지원하지 않습니다. 두 값은 그 판정이 설 때 쓰는 경계입니다',
  '0 과 1 사이의 수입니다. 검토 기준은 즉시 투찰 기준보다 높을 수 없습니다',
] as const;

/**
 * **접어서 문제를 숨기지 않는다**(D-5′) — 접힌 요약이 그 묶음의 상태를 든다.
 *
 * 비워 두면 공고마다 **판정 전에 멈춘다**: 서버가 그 둘을 함께 요구하고 하나라도 없으면 그
 * 후보를 「임계 미설정」 단계에서 떨군다(응답의 결말이 「판정 전에 멈춤」이다). 그 낱말을
 * 워크시트의 결말 표와 **같은 말**로 적는다 — 두 화면이 한 사실을 두 말로 하지 않는다.
 */
export const ADVANCED_STRATEGY_STATE_DISPLAY = {
  ENTERED: { label: '입력함', tone: 'neutral' },
  ABSENT: {
    label: '입력 전',
    why: '두 값이 모두 있어야 판정 단계까지 갑니다. 지금은 공고마다 판정 전에 멈춥니다',
    tone: 'absent',
  },
} as const satisfies Record<'ENTERED' | 'ABSENT', StateDisplay>;

export type AdvancedStrategyState = keyof typeof ADVANCED_STRATEGY_STATE_DISPLAY;

/**
 * 접힌 묶음의 상태 — **둘 다 있는가**다(서버가 그 둘을 함께 요구하므로 하나만으로는 서지 않는다).
 *
 * 값이 0 이어도 **입력함**이다: 「미설정」과 「값 0」은 다른 상태이고 계약이 그 구별을 `null` 로
 * 나른다(이 저장소의 관례 그대로).
 */
export function advancedStrategyStateOf(strategy: Strategy): AdvancedStrategyState {
  const present = (value: number | null | undefined): boolean => value !== null && value !== undefined;
  return present(strategy.bidNowThreshold) && present(strategy.reviewThreshold) ? 'ENTERED' : 'ABSENT';
}
