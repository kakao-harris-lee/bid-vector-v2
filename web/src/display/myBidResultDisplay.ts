import type { MyBidAggregate, MyBidCase } from '../api/queries';

import { amountTextOf } from './moneyDisplay';
import { OPENING_ABSENCE_WHY } from './openingResultDisplay';
import type { StateDisplay } from './stateDisplay';

/**
 * 내 입찰 결과의 표시(M7/7E-3b, SET-01 표시 절반).
 *
 * **서버가 판정하고 화면은 고른 문면을 붙일 뿐이다.** 비율도 계수도 차이도 서버 값이고, 이
 * 파일에 산술이 없다 — 있는 것은 「어떤 값에 어떤 말을 붙이는가」와 「어떤 칸이 어느 축에
 * 속하는가」뿐이다.
 *
 * 어휘 표는 전부 `satisfies Record<Enum, StateDisplay>` 다. 계약에 값이 늘면 `tsc` 가 그
 * 자리에서 멈추므로 새 값이 조용히 폴백 문면으로 떨어지지 않는다.
 */
export type ReconciledOutcome = MyBidCase['reconciledOutcome'];
export type ReconciliationBlocker = NonNullable<MyBidCase['reconciliationBlocker']>;
export type OutcomeAgreement = MyBidCase['outcomeAgreement'];
export type GapState = MyBidCase['gapState'];
export type SubmittedAmountOrigin = MyBidCase['submittedAmountOrigin'];
export type AwardRateState = MyBidAggregate['recordedRateState'];

/**
 * 서버 대사의 결말 다섯. **판정 불가는 패찰이 아니다** — 어조가 그 사실을 나른다(`unjudged`
 * 이지 `bad` 가 아니다). 낙찰·패찰을 `good`/`bad` 로 두는 것은 가치 판단이 아니라 운영자가
 * 기대한 결과인지를 한눈에 가르는 것이고, 유찰·재입찰은 **자기 결말**이라 중립이다.
 */
export const RECONCILED_OUTCOME_DISPLAY = {
  WON: { label: '낙찰(자동 대조)', why: '내 상호가 낙찰자와 맞았습니다', tone: 'good' },
  LOST: { label: '패찰(자동 대조)', why: '낙찰자가 내가 아닙니다', tone: 'bad' },
  FAILED_BID: { label: '유찰', why: '낙찰자 없이 끝났습니다. 판정하지 못한 것과 다릅니다', tone: 'neutral' },
  REBID: { label: '재입찰', why: '재공고는 새 공고라 새 건이 됩니다', tone: 'neutral' },
  UNDECIDABLE: {
    label: '아직 판정 못 함',
    why: '견줄 상호나 개찰 결과가 아직 없습니다. 패찰이 아닙니다',
    tone: 'unjudged',
  },
} as const satisfies Record<ReconciledOutcome, StateDisplay>;

/**
 * 판정이 서지 않은 사유 **열**(D-7C5B-11). 개찰 축 여섯은 「판정할 거리가 아직 없다」이고
 * 커널 축 넷은 「거리는 있는데 견줄 상호가 없다」다.
 *
 * 둘을 접지 않는 이유는 **운영자가 할 일이 다르기 때문**이다: 전자는 기다리면 풀리고, 운영자
 * 상호 축 둘은 프로필을 고치면 풀린다. 「판정 불가」 하나로 뭉치면 그 구별이 화면에서 사라진다.
 */
export const RECONCILIATION_BLOCKER_DISPLAY = {
  NOTICE_ABSENT: { label: '공고를 모름', why: OPENING_ABSENCE_WHY.NOTICE_ABSENT, tone: 'absent' },
  NOT_OPENED_YET: { label: '아직 개찰 전', why: '개찰이 지나야 견줄 결과가 생깁니다', tone: 'neutral' },
  NOT_COLLECTED: { label: '개찰 자료 없음', why: OPENING_ABSENCE_WHY.NOT_COLLECTED, tone: 'absent' },
  OBSERVED_NOT_PROMOTED: {
    label: '원문만 적재됨',
    why: OPENING_ABSENCE_WHY.OBSERVED_NOT_PROMOTED,
    tone: 'unjudged',
  },
  PROGRESS_UNRECOGNIZED: {
    label: '진행구분 미등재',
    why: OPENING_ABSENCE_WHY.PROGRESS_UNRECOGNIZED,
    tone: 'unjudged',
  },
  PROGRESS_ABSENT: {
    label: '진행구분 없음',
    why: OPENING_ABSENCE_WHY.PROGRESS_ABSENT,
    tone: 'unjudged',
  },
  OPERATOR_NAME_NOT_DECLARED: {
    label: '내 상호 입력 전',
    why: '설정에서 상호를 적으면 이 사유는 풀립니다',
    tone: 'unjudged',
  },
  OPERATOR_NAME_NORMALIZES_TO_EMPTY: {
    label: '내 상호에 이름 없음',
    why: '「주식회사」 같은 법인 표기만 남아 견줄 이름이 없습니다. 설정에서 고칠 수 있습니다',
    tone: 'unjudged',
  },
  WINNER_NAME_NOT_PUBLISHED: {
    label: '낙찰자 상호 미공개',
    why: '낙찰자가 아니라는 뜻이 아닙니다. 견줄 이름이 아직 공개되지 않았습니다',
    tone: 'absent',
  },
  WINNER_NAME_NORMALIZES_TO_EMPTY: {
    label: '낙찰자 상호에 이름 없음',
    why: '공개된 이름이 「주식회사」 같은 법인 표기뿐이라 견줄 수 없습니다',
    tone: 'absent',
  },
} as const satisfies Record<ReconciliationBlocker, StateDisplay>;

/**
 * 운영자 기록과 서버 대사의 관계 셋. **어긋남은 사실이지 판정이 아니다**(D-7C5B-3) — 어느
 * 쪽이 틀렸다고 읽히면 안 되므로 `bad` 를 쓰지 않는다.
 */
export const OUTCOME_AGREEMENT_DISPLAY = {
  AGREE: { label: '내 기록과 같음', tone: 'good' },
  DISAGREE: {
    label: '내 기록과 다름',
    why: '어느 쪽이 틀렸다는 판정이 아닙니다. 둘이 다르다는 사실입니다',
    tone: 'unjudged',
  },
  NOT_COMPARABLE: {
    label: '견줄 수 없음',
    why: '한쪽이 아직 확정이 아닙니다. 없는 어긋남을 만들지 않습니다',
    tone: 'unjudged',
  },
} as const satisfies Record<OutcomeAgreement, StateDisplay>;

/** 차이의 상태 둘 — 「확정 낙찰가가 없다」와 「차이가 0 이다」는 다른 값이다(계약). */
export const GAP_STATE_DISPLAY = {
  COMPUTED: { label: '차이 있음', tone: 'neutral' },
  AWARD_ABSENT: {
    label: '확정 낙찰가가 없어 뺄 수 없음',
    why: '잠정 금액으로 채우지 않습니다',
    tone: 'absent',
  },
} as const satisfies Record<GapState, StateDisplay>;

/**
 * 비율의 상태 셋. **분모 0 은 0% 가 아니다** — 두 부재가 서로 다른 사실이라 문면도 다르다:
 * 「셀 것이 없다」와 「셌는데 분모에 드는 것이 없다」.
 */
export const AWARD_RATE_STATE_DISPLAY = {
  MEASURED: { label: '잰 값', tone: 'neutral' },
  ABSENT_NO_RECORDED_BIDS: {
    label: '셀 것이 없음',
    why: '투찰을 기록한 실제 투찰이 아직 없습니다',
    tone: 'absent',
  },
  ABSENT_NO_DECIDED_CASES: {
    label: '분모에 드는 건이 없음',
    why: '표본은 있으나 전부 분모 밖입니다(유찰·재입찰 · 판정 불가 · 미확정)',
    tone: 'absent',
  },
} as const satisfies Record<AwardRateState, StateDisplay>;

/**
 * 투찰 금액의 출처 둘. `PRICE_MENU` 는 **오늘 도달 불가**다(D-7C5B-10 ①) — 투찰가 메뉴가 출하
 * 경로에 없다. 칸을 두되 그 사실이 **상태로** 보이게 한다(빈칸이면 운영자가 「기록을 잃었다」로
 * 읽는다).
 */
export const SUBMITTED_AMOUNT_ORIGIN_DISPLAY = {
  OPERATOR_ENTERED: { label: '직접 입력', why: '메뉴에서 고른 것이 아닙니다', tone: 'neutral' },
  PRICE_MENU: { label: '추천 메뉴에서 고름', tone: 'neutral' },
} as const satisfies Record<SubmittedAmountOrigin, StateDisplay>;

/**
 * 집계의 표본이 **화면의 카드 수가 아님**을 말하는 문면(D-7E3b-7 ⒟).
 *
 * 실측에서 표본 3 · 카드 2 였다: 집계는 「투찰 기록이 있는 실투찰 건 전부」를 세고 카드는
 * 「결과 단계 일곱」만 선다. 이 말이 없으면 운영자가 카드를 세어 검산하다 어긋난다.
 */
export const SAMPLE_NOTE =
  '투찰 기록이 있는 실투찰 건 전부를 센 수입니다 — 이 화면의 건 카드 수(결과 단계만)와 다를 수 있습니다';

/**
 * 차이의 읽기 — **상태가 답일 때 숫자를 그리지 않는다.**
 *
 * `gapWon` 을 참/거짓으로 보면 차이 0 이 부재로 접힌다. 그래서 갈래를 **서버가 준 상태**로
 * 가르고, `COMPUTED` 인데 칸이 비어 있으면 그것은 계약 위반이라 진단(`INCOMPLETE`)으로 낸다.
 */
export type GapReading =
  | { readonly kind: 'COMPUTED'; readonly differenceWon: number; readonly currency: string }
  /** 상태 자신이 답이다 — 뺄 것이 없다. */
  | { readonly kind: 'ABSENT'; readonly state: GapState }
  | { readonly kind: 'INCOMPLETE'; readonly missing: readonly string[] };

/** `gapState` 와 `gap*` 두 칸만 본다 — 투찰 금액·확정 낙찰가의 칸 이름이 본문에 없다. */
export function awardGapReading(one: {
  readonly gapState: GapState;
  readonly gapWon?: number | null;
  readonly gapCurrency?: string | null;
}): GapReading {
  switch (one.gapState) {
    case 'COMPUTED': {
      const missing = (
        [
          ['gapWon', one.gapWon],
          ['gapCurrency', one.gapCurrency],
        ] as const
      )
        .filter(([, value]) => value === null || value === undefined)
        .map(([name]) => name);
      if (missing.length > 0) {
        return { kind: 'INCOMPLETE', missing };
      }
      return { kind: 'COMPUTED', differenceWon: one.gapWon!, currency: one.gapCurrency! };
    }
    case 'AWARD_ABSENT':
      return { kind: 'ABSENT', state: one.gapState };
    default: {
      const unreachable: never = one.gapState;
      throw new Error(`모르는 차이 상태: ${String(unreachable)}`);
    }
  }
}

/**
 * 건별 결과를 **`caseId` 로** 찾을 수 있게 접는다.
 *
 * 순서로 짝지으면 어긋난다(실측): `cases[]` 는 확인 시각 내림차순이고 화면의 카드는
 * `listBidCases` 의 차례다. 두 목록의 **길이도 다르다** — `cases[]` 는 「투찰 기록이 있는
 * 실투찰 건 전부」이고 카드는 「결과 단계 일곱」이다.
 */
export function caseResultsById(cases: readonly MyBidCase[]): ReadonlyMap<number, readonly MyBidCase[]> {
  const grouped = new Map<number, MyBidCase[]>();
  for (const one of cases) {
    const rows = grouped.get(one.caseId);
    if (rows === undefined) {
      grouped.set(one.caseId, [one]);
    } else {
      // **행을 버리지 않는다**(CR r1 L-4): `new Map(...)` 이면 뒤의 것만 남아 중복이 조용히
      // 사라진다. 세어 두면 부르는 자리가 그 사실을 답으로 낼 수 있다.
      rows.push(one);
    }
  }
  return grouped;
}

/**
 * 카드 하나가 받는 결과 조회의 답 — **넷이 서로 다른 사실이다.**
 *
 * 「아직 안 왔다」·「못 읽었다」·「조회에 그 건이 없다」를 한 값(`undefined`)으로 접으면 카드가
 * 적재 중에도 「이 건이 없습니다」를 적는다. 그 말은 **거짓**이고, 운영자는 자기 기록이 사라진
 * 줄 안다.
 */
export type CaseResult =
  | { readonly kind: 'LOADING' }
  /** 얼굴은 화면이 하나로 그린다 — 카드는 조용하다(7E-3a r3 CR L-1 과 같은 자리). */
  | { readonly kind: 'FAILED' }
  | { readonly kind: 'FOUND'; readonly result: MyBidCase }
  /** 조회는 성공했는데 이 건이 없다 — 투찰 기록이 없는 건이다. */
  | { readonly kind: 'MISSING' }
  /**
   * 한 건에 행이 둘 이상이다 — **계약 위반**이다(건 식별자는 유일해야 한다). 하나를 골라
   * 그리면 운영자는 **어느 쪽인지 모른 채** 값을 믿는다. 이 slice 의 다른 자리와 같은 처리다
   * (`awardGapReading` 의 `INCOMPLETE` — 계약이 깨지면 숫자가 아니라 진단을 낸다).
   */
  | { readonly kind: 'AMBIGUOUS'; readonly count: number };

/**
 * 요약 한 줄의 칸 — **한 축에서 온다**(M18/18R-1 · 사후 리뷰 M-5).
 *
 * 앞 판은 네 칸 가운데 셋이 집계였고 넷째는 **화면이 목록을 세어 만든 수**였다. 모집단이 달라
 * 네 수가 더해지지 않았는데, 한 줄에 선 수는 **더해 보라는 초대**다 — 어긋나는 사유는 화면에
 * 없었다. 그 셈 자체가 「계약에 없는 정의를 화면이 만드는」 꼴(D-7E-4)이기도 하다.
 *
 * 이제 넷이 전부 기록 축의 서버 값이고 **합이 표본과 같다** — 그것은 서버의 불변식이다(집계의
 * 표본 수는 네 칸의 합으로 **파생**되고, 두 축의 표본이 전체와 같은지를 조립 시점에 단언한다).
 * 「개찰 대기」는 사라졌다: 그 수를 내는 칸이 계약에 없고, 화면이 세는 것이 이 결함이었다.
 */
export interface RecordedTallyCell {
  readonly id: string;
  readonly label: string;
  readonly value: number;
  /** 눈에 띄게 그릴 칸인가 — 어조가 아니라 강조의 축이다. */
  readonly accent: boolean;
}

/** 표본 수를 말하는 자리의 이름 — 절 머리로 올라갔다(타일 한 칸을 차지하지 않는다). */
export const SAMPLE_HEAD_LABEL = '투찰 기록';

/**
 * 요약 아래의 **보이는 한 줄** — 두 문장이다.
 *
 * 첫 문장은 네 칸과 표본의 등식이다(서버의 불변식이라 참이고, 그래서 운영자가 더해 보는 것이
 * 옳은 일이 된다). 둘째 문장은 넷째 칸이 **무엇을 품는가**인데, 이름이 이미 말하는 쪽은 빼고
 * **이름만으로는 모르는 쪽**만 든다 — 문구 지침 §5 가 「설명이 지표의 소개보다 길어지면 접는다」
 * 라 적고, 이 자리의 주 폭은 390px 이다(cr r2 L-11).
 *
 * **M18/18R-3 — 이름이 「개찰」을 말하게 되면서 가르는 자리가 옮겨졌다**(계약 D-6). 그 칸이 품는
 * 건은 다섯 상태다(제출함 · 개찰 대기 · 개찰 뒤 잠정 1위 · 순위 밖 · 적격심사 중). 앞의 둘은
 * **이름이 이미 말하고**(개찰을 기다리는 건이다), 모르는 쪽은 **뒤의 셋**이다 — 개찰은 났는데
 * 결과가 아직 기록되지 않은 건.
 *
 * 낱말은 **셋 모두에서 참인 것**만 쓴다. 「개찰 뒤」는 셋의 공통 사실이고, 「기록되지 않은」은
 * 누가 적는가도(운영자인가 자동 대조인가) 결과가 이미 났는가도 말하지 않는다 — 적격심사 중인
 * 건은 결과가 아직 **없고** 순위 밖인 건은 결과가 **있는데** 적히지 않았다. 앞 판의 「결과를
 * 아직 적지 않은」은 뒤쪽만 참이라 쓰지 않는다.
 *
 * **툴팁 속성에 두지 않는다**(수정 라운드 1 — cr r1 L-2). 이 저장소는 2026-11-18 에 툴팁 속성을
 * 걷었다 — 손가락과 마우스가 같은 길을 쓰므로 할 일이 없고, 같은 문면이 세 곳에 사는 꼴을 없앤
 * 판정이다. 이 화면의 주 폭은 390px 이고 거기서 그 글자는 **볼 길이 없다**.
 */
export const TALLY_SUM_NOTE =
  `네 칸의 합이 ${SAMPLE_HEAD_LABEL} 수입니다. ` + '결과(개찰) 대기에는 개찰 뒤 결과가 아직 기록되지 않은 건도 듭니다.';

/**
 * 낙찰 도장의 **보이는 글자**와 **보조기기가 받는 이름**(M18/18R-2 · 계약 D-9 · 사후 리뷰 L-11).
 *
 * 보이는 글자는 낱말 안에 공백을 둔다 — 도장의 글자 간격이 그 꼴이다. 그 공백 때문에 스크린리더가
 * **두 음절로** 읽으므로, 도장 전체를 그림 한 자리로 두고 이름을 따로 준다. 글자를 **한 자리**에
 * 두는 이유는 짝 단언이 같은 글자를 읽어야 하기 때문이다.
 */
export const WINNING_STAMP_FACE = '낙 찰';

export const winningStampNameOf = (count: number): string => `낙찰 ${count}건`;

export function recordedTallyCellsOf(
  aggregate: MyBidAggregate,
): readonly [RecordedTallyCell, RecordedTallyCell, RecordedTallyCell, RecordedTallyCell] {
  return [
    { id: 'tile-won', label: '낙찰', value: aggregate.recordedWonCount, accent: true },
    { id: 'tile-lost', label: '패찰', value: aggregate.recordedLostCount, accent: false },
    { id: 'tile-failed', label: '유찰·재입찰', value: aggregate.recordedFailedOrRebidCount, accent: false },
    {
      /*
        **「결과(개찰) 대기」다**(M18/18R-3 · 계약 D-6 — 운영자의 문면 그대로). 이 칸은 **결과가
        아직 있을 수 없는 건**(제출함 · 개찰 대기)과 **있는데 아직 적지 않은 건**(개찰 뒤 잠정 1위 ·
        순위 밖 · 적격심사 중)을 함께 품는다 — 표본이 「투찰 기록이 있는 실투찰 건」이므로 담기만
        한 건과 건너뛴 건은 애초에 들어오지 않는다(서버의 질의와 전이 표를 읽어 확인했다).

        이름이 **무엇의 결과인지**를 말한다: 앞 이름(「결과 입력 전」)은 뒤쪽만 말해 「내가 할 일」로
        읽혔고, 그 뒤의 「결과 대기」는 무엇의 결과인지가 서지 않았다. 무엇을 품는지는 아래
        [TALLY_SUM_NOTE] 의 둘째 문장이 **보이는 글자**로 말한다.

        **「개찰 대기」가 건의 상태 이름으로도 쓰이는 겹침은 그대로 둔다**(계약 D-6): 운영자의
        문면이고, 이 칸이 그 상태보다 **넓다**(다섯 상태를 품는다)는 사실은 그 둘째 문장이 진다.
      */
      id: 'tile-undecided',
      label: '결과(개찰) 대기',
      value: aggregate.recordedUndecidedCount,
      accent: false,
    },
  ];
}

/** 집계 한 축 — 응답의 접두사를 벗긴 꼴. */
export interface RateAxis {
  readonly id: 'recorded' | 'reconciled';
  readonly label: string;
  /** 이 축이 **무엇을 세는가** — 두 축을 나란히 두면 그 차이가 질문이 된다. */
  readonly why: string;
  readonly state: AwardRateState;
  /** 서버가 준 **문자열 그대로**(D-7E3b-8) — 숫자로 바꾸면 소수 자리를 잃는다. */
  readonly rate: string | null;
  readonly wonCount: number;
  readonly lostCount: number;
  readonly denominator: number;
  readonly failedOrRebidCount: number;
  readonly undecidedCount: number;
}

/**
 * 집계를 두 축으로 편다 — **이 함수가 접두사를 아는 유일한 자리**다.
 *
 * 축마다 JSX 를 따로 두면 한쪽만 고쳐지는 길이 생기므로 화면은 같은 컴포넌트에 이 값을 두 번
 * 넘긴다. 반환이 **길이 둘의 튜플**이라 축 하나를 빠뜨리면 컴파일에서 멈춘다.
 */
export function rateAxesOf(aggregate: MyBidAggregate): readonly [RateAxis, RateAxis] {
  return [
    {
      id: 'recorded',
      label: '내가 적은 결과 기준',
      why: '입찰함에 기록한 상태를 셉니다',
      state: aggregate.recordedRateState,
      rate: aggregate.recordedAwardRate,
      wonCount: aggregate.recordedWonCount,
      lostCount: aggregate.recordedLostCount,
      denominator: aggregate.recordedDenominator,
      failedOrRebidCount: aggregate.recordedFailedOrRebidCount,
      undecidedCount: aggregate.recordedUndecidedCount,
    },
    {
      id: 'reconciled',
      label: '자동 대조 기준',
      why: '공개된 낙찰 결과와 내 상호를 견준 판정을 셉니다',
      state: aggregate.reconciledRateState,
      rate: aggregate.reconciledAwardRate,
      wonCount: aggregate.reconciledWonCount,
      lostCount: aggregate.reconciledLostCount,
      denominator: aggregate.reconciledDenominator,
      failedOrRebidCount: aggregate.reconciledFailedOrRebidCount,
      undecidedCount: aggregate.reconciledUndecidedCount,
    },
  ];
}

/**
 * 건 → **내 투찰 금액의 보이는 글자**(M14/14D · 와이어프레임 D 카드의 둘째 줄).
 *
 * 입찰함의 `BidCase` 에는 금액 칸이 없다 — 투찰 기록이 있는 건만 결과 조회가 낸다. 그래서 그
 * 응답에서 **읽기만** 해서 접는다(새 operation 0 · 쓰기 0).
 *
 * **한 건에 행이 여럿이면 고르지 않는다**([caseResultsById] 와 같은 규율): 어느 쪽인지 모른 채
 * 금액 하나를 보이면 운영자가 그것을 자기 투찰가로 읽는다. 그런 건은 자리를 **비운다** — 그
 * 모호함을 진단으로 펼치는 것은 결과 화면의 일이고, 입찰함 카드는 그 자리를 갖지 않는다.
 *
 * 글자를 **짓지 않고** 금액 표시의 한 자리(`amountTextOf`)에서 받는다 — 자릿점·단위 규칙이
 * 자리마다 갈리지 않는다. 통화 코드는 응답의 것이고, 모르는 코드는 그 함수가 띄워 보인다.
 */
export function submittedAmountTextById(cases: readonly MyBidCase[]): ReadonlyMap<number, string> {
  const text = new Map<number, string>();
  for (const [caseId, rows] of caseResultsById(cases)) {
    const only = rows.length === 1 ? rows[0] : undefined;
    if (only !== undefined) {
      text.set(caseId, amountTextOf(only.submittedAmountWon, only.submittedAmountCurrency));
    }
  }
  return text;
}
