import type { BidCaseState } from './caseDisplay';

/**
 * 화면 E 결과 확인의 두 표(M7/7E-3a).
 *
 * **E 는 읽기 화면이다**(D-7E3a-8) — 그래서 D 의 `bidBoxDisplay` 와 달리 여기에 전이 표가
 * 없다. 있는 것은 「어느 상태가 이 화면의 묶음인가」와 「어느 자리가 아직 비어 있는가」뿐이다.
 */

/**
 * 상태 14 → 결과 단계인가. **계약 문면(「화면 E 건별」)이 든 일곱**이 참이다.
 *
 * `BID_RECORDED`(제출함)가 거짓인 이유: 그 건의 다음 행동은 개찰 대기로 넘기는 것이고 그
 * 전이는 D 가 든다 — 결과를 기다리는 단계에 아직 들어가지 않았다. `SKIPPED` ·
 * `DEADLINE_PASSED_UNRECORDED` 도 거짓이다(결과가 날 건이 아니다).
 *
 * `satisfies` 가 전수를 들므로 계약에 상태가 늘면 이 자리가 컴파일에서 멈춘다 — 새 상태가
 * 조용히 「E 에 안 보임」으로 떨어지지 않는다.
 */
export const RESULT_STAGE = {
  WATCHING: false,
  DEFERRED: false,
  PRICE_RECEIVED: false,
  BID_PLANNED: false,
  BID_RECORDED: false,
  AWAITING_OPENING: true,
  OPENED_PROVISIONAL_FIRST: true,
  OPENED_OUT_OF_RANK: true,
  UNDER_QUALIFICATION_REVIEW: true,
  WON: true,
  LOST: true,
  FAILED_OR_REBID: true,
  SKIPPED: false,
  // M18/18E — 뺀 건은 담기를 취소한 건이라 결과가 날 건이 아니다(입찰 기록을 가진 적이 없다).
  REMOVED_FROM_BID_BOX: false,
  DEADLINE_PASSED_UNRECORDED: false,
} as const satisfies Record<BidCaseState, boolean>;

/** 표 조회의 **유일한 자리** — 상태 문자열을 들여다보는 추론이 없다. */
export function isResultStage(state: BidCaseState): boolean {
  return RESULT_STAGE[state];
}

/**
 * 채우지 않은 자리. **뒤에 오는 것(`LATER`)과 지금 없는 것(`PERMANENT`)을 가른다** —
 * 운영자가 기다릴지 말지가 그것으로 갈린다(배지 문면이 2026-11-20 에 「지금은 없음」으로
 * 옮겨 간 뒤로 이 축의 뜻도 그쪽이다 — 아래 [PENDING_BADGE] 의 KDoc).
 *
 * 표로 둔 덕에 **M7/7E-3b 의 일이 줄을 지우는 diff 로 끝났다**: 「준비 중」이던 다섯(내
 * 투찰가 · 차이 · 고른 안 · 자동 대사 · 낙찰률)은 `readMyBidResults` 가 서면서 화면이 받았다.
 * 그 자리를 표에 남겨 두면 이미 그린 값 옆에 「준비 중」이 함께 서고, 운영자는 그 칸이 아직
 * 안 되는 것으로 읽는다.
 *
 * 지금 표의 **넷은 모두 「지금 없는 것」**이다(M17/17A — 요약 타일에서 둘이 내려왔다).
 * `kind` 를 남겨 두는 이유는 그 구별이 이 표의 요점이기 때문이고, 새 `LATER` 가 생기면 그때도
 * 같은 자리가 받는다.
 *
 * **사유 넷이 한 틀이다**(r1 cr ⑤ · r2 cr ②③④) — 「무엇인지 — 지금은 …지 않습니다」.
 * 앞 판은 제목·배지·사유 셋이 한 말을 했고(17A 가 제목을 걷었다), 그다음 판은 되풀이를 피하려
 * 사유에서 부재를 빼다가 **틀이 둘로 갈렸다**(앞 둘은 자리·조건 · 뒤 둘은 값 정의). 부재를 사유
 * **안에서** 말하면 옅은 회색 배지에 기대지 않고, 머리 쪽이 그 자리가 무엇인지를 말하므로
 * 되풀이도 아니다.
 *
 * **아직 내지 않는 지표의 정의를 한 축으로 못박지 않는다**(r2 cr ④): 그 지표를 세우는 slice 가
 * 다른 축으로 정의하면 이 글자가 조용히 틀린 말이 되고 어느 게이트도 그것을 잡지 못한다.
 */
export interface PendingSlot {
  readonly id: string;
  readonly label: string;
  /** 왜 비어 있는가 — 배지만 적지 않는다. */
  readonly why: string;
  readonly kind: 'LATER' | 'PERMANENT';
}

/**
 * 자리의 분류 → **배지 문면**(M14/14D — 13A OPEN ⓖ 를 닫는 자리).
 *
 * 앞 판은 한 카드에서 두 말을 했다. 배지는 「다루지 않음」(영영 오지 않는다), 사유는 「지금은
 * 제공하지 않습니다」(지금은 아니다). 갈림의 뿌리는 **기록된 결정이 채택 장부보다 낡은 것**이다 —
 * M7 결정이 역산·추천 오차를 영구 빈 자리로 분류했고, 그 뒤 2026-11-14 에 페이퍼 투찰 정산이
 * **채택**됐다(구현 대기). 13A 는 **사유만** 장부에 맞췄고 배지는 낡은 결정 쪽에 남았다.
 *
 * 팀장 판정(2026-11-20): 추천은 장부 쪽이므로 **배지를 사유와 맞는 문면으로** 옮기고, `kind` 는
 * 그 기능 마일스톤이 값을 낼 때 정한다. 그래서 이 slice 가 움직이는 것은 **문면 한 칸**이고
 * 분류 축은 그대로다 — 「뒤에 오는 것」과 「지금 없는 것」의 구별이 여전히 둘을 가른다.
 */
const PENDING_BADGE = {
  LATER: '준비 중',
  // 「다루지 않음」이 아니다 — 그 말은 영영 오지 않는다는 주장이고, 사유의 「지금은」과 어긋난다.
  PERMANENT: '지금은 없음',
} as const satisfies Record<PendingSlot['kind'], string>;

/** 배지 조회의 **유일한 자리** — 화면이 분류를 보고 글자를 고르지 않는다. */
export function pendingBadgeOf(kind: PendingSlot['kind']): string {
  return PENDING_BADGE[kind];
}

export const RESULT_PENDING_SLOTS: readonly PendingSlot[] = [
  {
    id: 'back-calculation',
    label: '다른 금액이었다면',
    why: '다른 금액으로 냈다면 어땠을지 되짚어 보는 자리 — 지금은 되짚지 않습니다',
    kind: 'PERMANENT',
  },
  {
    id: 'recommendation-error',
    label: '추천 오차',
    why: '추천 값과 실제 결과의 차이 — 추천 값이 먼저 서야 해서 지금은 재지 않습니다',
    kind: 'PERMANENT',
  },
  /*
    **요약 타일에서 내려온 둘**(M17/17A D-4 · 리뷰 §7.7). 와이어프레임은 요약을 타일 넷으로
    두었는데 그 가운데 둘이 숫자 대신 사유였다 — 기본 요약의 절반이 「없다」를 말하면 운영자가
    먼저 보는 것이 결과가 아니라 부재가 된다. 자리를 **지우지 않고** 이 패널로 모은다: 어느
    지표를 아직 내지 않는지는 여전히 말해야 하고(리뷰 §7.2 의 3 — 판매 고지와 같은 원천),
    그 말이 서는 자리가 데이터 범위다.

    「서버가 …을 내지 않습니다」는 걷었다(D-2): 운영자에게 서버는 보이지 않는다. 그 자리에
    **그 지표가 무엇인지**를 적고 **부재를 같은 문장 안에서** 말한다(r1 cr ⑤ · r2 cr ②).

    적격을 「낙찰하한가 이상」이라는 **금액 축**으로 적지 않는다(r2 cr ④) — 그 지표를 세우는
    slice 가 율 축(투찰율 ≥ 하한율)으로 정의하면 이 글자가 조용히 틀린 말이 된다. 「하한을
    넘겨 적격이었던」은 어느 축으로 세우든 참이다.
  */
  {
    id: 'eligible-count',
    label: '적격 (하한 이상)',
    why: '하한을 넘겨 적격이었던 건수 — 지금은 집계하지 않습니다',
    kind: 'PERMANENT',
  },
  {
    id: 'floor-position-median',
    label: '하한 대비 위치 중앙값',
    why: '내 투찰가가 하한에서 얼마나 떨어졌는지의 중앙값 — 지금은 집계하지 않습니다',
    kind: 'PERMANENT',
  },
];

/** 데이터 범위 패널의 제목 — **이 블록이 무엇에 답하는 자리인지**를 말한다(M17/17A D-4). */
export const DATA_SCOPE_HEADING = '데이터 범위';

/**
 * 접힌 요약의 **한 줄**(M18/18B D-7′) — 지침 §3 의 「서비스가 아직 하지 않는 일」 틀이다.
 *
 * 왜 접는가: 자리 넷이 전부 같은 분류라 배지도 같고, 여덟 줄이 **한 사실을 네 번** 되풀이한다
 * (지침 §5 — 설명이 지표의 소개보다 길어지면 접는다). 결과 화면에서 먼저 읽을 것은 결과이고,
 * 「아직 없는 것」의 목록은 그 뒤다.
 *
 * **접어서 문제를 숨기지 않는다**: 요약이 **수를 말하므로** 접힌 채로도 「아직 없는 것이 있다」는
 * 사실이 선다. 수는 [RESULT_PENDING_SLOTS] 의 길이에서 나온다 — 손으로 적으면 자리를 더하거나
 * 빼는 날 둘이 갈린다.
 *
 * **수를 인자로 받지 않는다**(cr r1 L-6) — 그 표가 **같은 모듈**에 있으므로 길이를 여기서
 * 읽으면 호출부가 틀린 수를 넣을 자리가 사라진다(앞 판은 호출부와 짝 test 가 같은 식을 적어
 * 막고 있었다 — 그 둘이 갈리는 날이 오면 화면이 틀린 수를 말한다).
 *
 * **배지를 요약으로 올리지 않는다**: 넷이 같은 분류인 것은 오늘의 우연이고 분류는 둘이다
 * ([pendingBadgeOf]). 요약에 하나를 세우면 분류가 섞이는 날 그 글자가 거짓이 된다.
 */
export function dataScopeSummaryTextOf(): string {
  return `아직 지원하지 않는 지표가 ${RESULT_PENDING_SLOTS.length}개 있습니다`;
}
