import type { components, operations } from '../api/generated/operator-api';

import { absenceTextOf } from './absence';
import { amountQualifierTextOf, amountTextOf } from './moneyDisplay';
import { unknownStateDisplay, type StateDisplay } from './stateDisplay';
import { LICENSE_UNCERTAIN_REASON_DISPLAY, LICENSE_VERDICT_DISPLAY } from './worksheetDisplay';

/** 화면 B(오늘의 공고)가 소비하는 축의 표시 표(D-7E-4 · D-7E-9). */
type NoticesResultState = operations['searchNotices']['responses']['200']['headers']['X-Result-State'];
type SuggestionsResultState = operations['listSuggestions']['responses']['200']['headers']['X-Result-State'];
type Suggestion = components['schemas']['SuggestedNotice'];

/** 빈 결과의 **두 뜻**은 서버가 가른다 — 화면이 「결과 0 건」으로 접지 않는다. */
export const NOTICES_RESULT_STATE_DISPLAY = {
  MATCHED: { label: '조건에 맞는 공고가 있습니다', tone: 'neutral' },
  NO_MATCH: { label: '조건에 맞는 공고가 없습니다', why: '수집된 공고는 있습니다. 조건을 넓혀 주세요', tone: 'absent' },
  NOTHING_COLLECTED: { label: '아직 수집된 공고가 없습니다', why: '조건이 좁은 것이 아닙니다', tone: 'absent' },
} as const satisfies Record<NoticesResultState, StateDisplay>;

/**
 * D-7E-9 — 제안 목록이 비는 세 가지 이유가 서로 다른 답이다. 「감시 조건 미설정」은
 * **API 상태**이고 화면이 전략을 읽어 추론하지 않는다.
 */
export const SUGGESTIONS_RESULT_STATE_DISPLAY = {
  MATCHED: { label: '감시 조건을 통과한 공고입니다', tone: 'neutral' },
  NO_OPEN_NOTICES: { label: '입찰 가능한 열린 공고가 없습니다', tone: 'absent' },
  WATCH_NOT_CONFIGURED: {
    label: '감시 조건이 설정되지 않았습니다',
    why: '조건이 없으면 어떤 공고도 통과하지 않습니다. 설정에서 조건을 정해 주세요',
    tone: 'absent',
  },
  NO_MATCH: { label: '열린 공고는 있으나 통과한 공고가 없습니다', tone: 'absent' },
} as const satisfies Record<SuggestionsResultState, StateDisplay>;

/**
 * 제안 목록이 **어떤 차례로 오는가**(M14/14B 수정 라운드 1 · cr M-4 · 와이어프레임 B 의 「정렬:
 * 마감 임박순」).
 *
 * **컨트롤이 아니라 사실의 진술이다.** `listSuggestions` 에는 정렬 인자가 없고(승인 경계),
 * 서버가 §6.2 B 의 차례로 준다 — 화면이 고를 수 있는 것이 없으므로 고르는 자리를 그리면
 * 가짜 affordance 다. 운영자가 알아야 하는 것은 **지금 보고 있는 차례가 무엇인가**이고,
 * 이 한 줄이 그것을 말한다.
 *
 * 문면이 **표시층 상수 하나**인 것이 요점이다: 화면이 자기 자리에서 지어내면 서버의 차례가
 * 바뀔 때 두 말이 갈린다.
 *
 * **M18/18A D-5 · D-16 — 「정렬: … ▾」을 걷었다.** 앞 판은 드롭다운 표지를 달아 고를 수 있는
 * 자리로 읽혔다(고를 것이 없다는 위 사유는 그대로인데 표지만 반대로 말했다). 지금은 차례를
 * 문장으로 말하고, 화면이 이 글자 **뒤에 아무것도 붙이지 않는다**는 사실을 그 자리의 test 가
 * 단언한다 — 표지 일반을 보는 게이트 술어는 두지 않는다(18C 가 그 자리를 진짜 조작으로 바꾼다).
 */
export const SUGGESTIONS_ORDER_TEXT = '마감이 가까운 공고부터 보입니다';

/**
 * **이 목록이 왜 이 목록인가**(M18/18B D-8′ⓒ · 사후 리뷰 M-32) — 머리 요약과 패널 소제목이
 * **한 상수**를 읽는다.
 *
 * 리디자인이 머리의 글자를 「지금 볼 공고」로 바꾸면서 **집합의 근거가 머리에서 사라졌다**.
 * 「자격 통과」로 부르지 않는다는 조건은 지켰지만(제안의 면허 판정은 적합·보류 둘이고 **보류는
 * 미달이 아니다** — 그 집합을 「자격 통과」로 부르면 거짓이다) 왜 이 목록인지도 말하지 않았다.
 *
 * **「통과」를 쓰지 않는다**: 그 낱말은 면허 판정 쪽 어휘라(「✓ 면허 적합」의 형제) 머리에서
 * 쓰면 자격 판정으로 읽힐 여지가 남는다. 「맞는」은 감시 조건과의 일치를 말하고 판정을 뜻하지
 * 않는다.
 *
 * **당일 축은 그대로다**(계약 D-8′ — 운영자의 판단으로 남긴 자리). 사후 리뷰가 지적한 7일 축은
 * **되살리지 않는다**: 머리 요약이 세는 것은 「지금 할 수 있는 일」이고, 주간 마감은 목록의 차례
 * (마감 임박 순)가 이미 말한다.
 */
export const SUGGESTIONS_SET_NAME = '감시 조건에 맞는 공고';

/**
 * **미판정 축의 공통 부분**(M18/18B D-6′) — 목록 머리가 드는 집합이다.
 *
 * 왜 교집합인가: 계약은 그 목록을 **카드마다** 싣고, 오늘의 서버는 그것을 공고의 값과 무관한
 * 모듈 상수에서 내므로 **구조상 카드마다 같다**. 그래서 카드마다 되풀이되는 그 줄을 머리 하나로
 * 올릴 수 있다.
 *
 * 그런데 화면이 「같은가」를 **묻지 않는다**. 교집합을 머리에, 그 밖을 카드에 두면
 *
 *  · 전부 같은 오늘의 응답에서는 머리만 서고 카드의 줄은 비고,
 *  · 배포 비틀림이나 서버 변경으로 갈리는 날에는 **공통은 머리 · 차이는 그 카드에서만** 선다.
 *
 * 계약이 요구한 두 문장이 **한 술어**에서 참이 된다 — 화면에 「같다」는 가정이 없다.
 *
 * 차례는 **서버가 준 차례**를 지킨다(첫 카드의 차례를 멤버십으로 거른다) — 정렬하면 계약이
 * 「갈래 선언 순서를 유지한다」고 적은 축을 화면이 흔든다.
 *
 * 카드가 **하나도 없으면 공통도 없다**: 공집합의 교집합을 「전부」로 두면 목록이 빈 자리에서
 * 머리가 축 셋을 말한다(그 공고들이 있지도 않다).
 */
export function commonUnjudgedAxesOf(
  rows: readonly { readonly unjudgedAxes: readonly string[] }[],
): readonly string[] {
  const first = rows[0];
  if (first === undefined) {
    return [];
  }
  return first.unjudgedAxes.filter((axis) => rows.every((row) => row.unjudgedAxes.includes(axis)));
}

/**
 * 이 카드에만 있는 축 — **공통 밖의 것**이다(M18/18B D-6′). 비면 그 카드에 줄이 서지 않는다.
 *
 * 차례도 그 카드가 받은 차례 그대로다.
 */
export function unjudgedAxesBeyond(
  common: readonly string[],
  axes: readonly string[],
): readonly string[] {
  return axes.filter((axis) => !common.includes(axis));
}

/**
 * 검색 결과 카드의 자격 자리 — **이 목록은 면허 판정을 싣지 않는다**.
 * `NoticeSummary` 에 `licenseVerdict` 칸이 아예 없으므로 「판정 보류」는 사실이 아니었다
 * (M18/18A U-3 · 지침 §3 — 물음표는 확인하려다 보류된 것에만 쓴다).
 */
export const SEARCH_LICENSE_NOT_JUDGED_TEXT = '이 목록은 면허 판정을 싣지 않습니다';

/**
 * 제안 카드는 **면허 축만** 판정한다 — 두 값이고 판정 불가가 미달이 아니다.
 *
 * **표는 워크시트 쪽 하나다**(M18/18A D-10). 여기서 하는 일은 그 표를 **제 좁은 키 타입으로
 * 읽는** 것뿐이다 — 제안 쪽 값 집합이 넓은 표 밖으로 늘면 이 줄이 컴파일에서 멈춘다. 문면을
 * 사본으로 두면 두 화면의 같은 알약이 갈리고, 그것이 18A 가 고치는 어긋남의 한 자리였다.
 */
export const SUGGESTION_LICENSE_VERDICT_DISPLAY: Readonly<Record<Suggestion['licenseVerdict'], StateDisplay>> =
  LICENSE_VERDICT_DISPLAY;

/**
 * 보류 사유 표도 하나다(D-10) — 같은 읽기로 **두 선언의 값 집합이 같다는 사실**을 잠근다.
 * 제안 응답에 새 사유가 생기면 이 줄이 멈추고, 워크시트 응답에 생기면 사전의 `satisfies` 가 멈춘다.
 */
export const SUGGESTION_LICENSE_UNCERTAIN_REASON_DISPLAY: Readonly<
  Record<Exclude<Suggestion['licenseUncertainReason'], null | undefined>, StateDisplay>
> = LICENSE_UNCERTAIN_REASON_DISPLAY;

/**
 * **이 축만 계약이 enum 으로 적지 않는다**(`NoticeSummary.status` 가 `type: string`) — 그래서
 * `tsc` 가 전수를 보장하지 못하는 유일한 상태 축이다(알려진 제한). 알려진 값에는 문면을 주고
 * 모르는 값은 **서버가 준 코드를 그대로** 보인다 — 문면을 지어내지 않는다는 규율은 같다.
 */
export const NOTICE_STATUS_DISPLAY: Readonly<Record<string, StateDisplay>> = {
  Open: { label: '입찰 중', tone: 'neutral' },
  Renoticed: { label: '재공고', tone: 'neutral' },
  Closed: { label: '마감', tone: 'neutral' },
  Awarded: { label: '낙찰자 결정', tone: 'neutral' },
  Failed: { label: '유찰', tone: 'neutral' },
  /*
    **취소는 부재가 아니다**(M18/18R-1). 어조 다섯은 **사실의 종류**를 가르는 축이고, 취소는
    서버가 준 **확정된 상태**다. 부재 어조를 상태에 쓰면 그 어조가 뜻을 잃고(다음 사람이
    「없음 = 흐린 것」으로 읽는다) 「없음」·「아직 판정하지 않음」이 「미달」로 읽히지 않게
    하려고 색을 가른 그 규율이 무너진다. 가라앉히는 일은 카드의 면이 한다.
  */
  Cancelled: { label: '취소된 공고', tone: 'neutral' },
};

/**
 * v r2 L-8 — 모르는 코드를 **중립 배지**로 내면 아는 라벨처럼 보인다. 미지 상태의 관례를
 * `unknownStateDisplay` 하나로 모은다(계약이 `type: string` 인 축이라 가장 자주 밟는 자리다).
 */
export function noticeStatusDisplayOf(status: string): StateDisplay {
  return NOTICE_STATUS_DISPLAY[status] ?? unknownStateDisplay(status);
}

/**
 * 발주기관 줄의 **보조기기 라벨**(M18/18R-1). 카드에는 값만 보이고(와이어프레임의 사실 줄)
 * 라벨은 보조기기에만 남는다 — 앞 판은 그 라벨까지 걷어 스크린리더가 제목 다음 기관명을 아무
 * 설명 없이 읽었다. 글자를 **한 자리**에 두는 이유는 짝 단언이 같은 글자를 읽어야 하기 때문이다.
 */
export const NOTICE_AGENCY_LABEL = '발주기관';

/** 기초금액은 **금액과 provenance 가 한 값**이다(DEC-01) — 숫자만 떼어 보여 주지 않는다. */
export interface AmountDisplay {
  readonly present: boolean;
  readonly amount: string;
  readonly provenance: string | null;
}

type AmountFields = Pick<
  components['schemas']['NoticeSummary'],
  'baseAmountWon' | 'baseAmountCurrency' | 'baseAmountBasis' | 'baseAmountVatTreatment' | 'baseAmountProvenance'
>;

/**
 * 없는 금액의 문면 — **부재 어휘 한 자리**에서 온다(M14/14A ④). 사유는 「응답이 그 칸을 싣지
 * 않았다」다: 이 함수가 도는 때는 공고 한 벌을 **이미 받아** 읽는 중이다.
 */
const ABSENT_AMOUNT = absenceTextOf('notSent');

/**
 * 값이 없으면 **빈 자리**다(§6.5 가짜 기본값 금지) — `0원`·`미정`을 지어내지 않는다. 통화가
 * 원이 아니면 숫자만 적지 않고 통화 코드를 함께 적는다(단위를 아는 척하지 않는다).
 *
 * 부속 세 칸은 **표의 문면**이다(M9 D-3) — 앞 판은 `BASE_AMOUNT · INCLUSIVE · PUBLISHED` 를
 * 그대로 이어 화면 C 안에서 같은 과세 축이 두 말로 보였다(`OPEN-7E3B-MONEY-WORDING`).
 */
export function amountDisplayOf(fields: AmountFields): AmountDisplay {
  const won = fields.baseAmountWon;
  if (won === null || won === undefined) {
    return { present: false, amount: ABSENT_AMOUNT, provenance: null };
  }
  // 단위는 **통화 표가 낸다**(r1 v L-2 · cr L-4) — 앞 판은 이 삼항이 표 밖 코드를 날것으로
  // 붙여, 통화 축을 표로 세운 이 slice 안에 같은 축의 둘째 분기가 남아 있었다.
  const amount = amountTextOf(won, fields.baseAmountCurrency);
  // 통화는 **금액 글자가 이미 들었다**(위 줄) — 부속 칸에 다시 적지 않는다.
  const provenance = amountQualifierTextOf({
    basis: fields.baseAmountBasis,
    vatTreatment: fields.baseAmountVatTreatment,
    provenance: fields.baseAmountProvenance,
  });
  return { present: true, amount, provenance };
}

// `daysUntil` 은 **`timeDisplay` 로 옮겼다**(M9 D-1·D-2) — 시각 축의 절대·상대 표기가 한
// 모듈을 지난다. 이 파일에 남기면 서식 자리가 둘이 된다.
