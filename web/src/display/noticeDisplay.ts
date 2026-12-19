import type { SuggestionOrder } from '../api/queries';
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
 * 제안 목록의 차례 → **이름표**(M18/18C 화면 걸음 · 계약 D-2 · D-7).
 *
 * **어휘의 출처는 생성 타입 한 자리**이고 이 표는 그 열거의 **모든 값**에 이름을 준다 — 서버가
 * 값을 더하면 `Record` 가 그 키를 요구해 **컴파일이 깨진다**(이름 없는 값을 고를 수 없고, 표에
 * 없는 값을 보낼 수 없다). 손으로 적은 값의 목록을 둘째 자리에 두지 않는다.
 *
 * **이름표는 서버의 거동과 어긋나는 약속을 하지 않는다.** 그 정렬의 코드를 읽어 적는다:
 *
 *  · 기초금액이 **없는 건**(또는 통화가 원이 아닌 건)은 **양방향 모두 뒤**다 — 그래서 「높은 순」도
 *    「낮은 순」도 참이다(맨 앞에 서는 거동이 아니다).
 *  · 금액이 **같은 건**의 차례는 후보 원천과 **같은 축**(마감 → 공고번호 → 차수)으로 깨지므로
 *    기본 갈래와 상대 순서가 같다.
 *  · 정렬은 **표시 상한 앞**에서 돈다 — 「전체에서 금액이 큰 것」이지 「상한 안의 것을 줄 세운 것」이
 *    아니다. 그래서 **화면은 받은 차례를 그대로 그린다**(다시 줄 세우면 그 참이 깨진다 — D-1).
 *
 * 앞 판의 그 자리는 「마감이 가까운 공고부터 보입니다」라는 **진술 한 줄**이었다(18A 가 드롭다운
 * 표지를 걷은 뒤의 꼴). 이제 그 줄을 **진짜 조작**이 대신하고, 지금 고른 값은 조작 자체에서 읽힌다 —
 * 곁에 같은 사실을 말하는 문장을 따로 두지 않는다.
 */
export const SUGGESTION_ORDER_LABEL: Readonly<Record<SuggestionOrder, string>> = {
  DEADLINE_SOON: '마감 임박 순',
  BASE_AMOUNT_DESC: '기초금액 높은 순',
  BASE_AMOUNT_ASC: '기초금액 낮은 순',
};

/**
 * 조작이 내놓는 선택지 — **위 표의 키 전수**다(계약 D-2).
 *
 * 둘째 손 목록을 두지 않는다: 서버가 값을 더하면 위 표가 그 키를 요구하고(컴파일), 그러면 이
 * 목록이 **저절로** 늘어난다. 표에 없는 값은 선택지에 설 수 없다.
 *
 * `Object.keys` 는 글자 배열을 내므로 단언이 하나 든다 — 그 단언이 참인 까닭은 **이 표가 그
 * 열거의 전수**이기 때문이고, 그 사실을 짝 test 가 두 축으로 잡는다(키 == 선택지 · 비공허).
 */
export const SUGGESTION_ORDER_CHOICES = Object.keys(SUGGESTION_ORDER_LABEL) as readonly SuggestionOrder[];

/**
 * 고르지 않은 화면의 값 — **표의 첫 키**다(계약 D-3).
 *
 * 글자를 둘째 자리에 적지 않으려고 표에서 받는다. 그 자리가 서버의 기본(마감 임박)과 같아야
 * 하는데, 그 사실은 web 이 볼 수 없는 서버의 값이다 — 그래서 **짝 test 가 그 이름이 마감 축을
 * 말하는지**를 잡고, 여정이 **기본일 때의 요청이 인자를 싣지 않는 것**을 실 스택에서 잰다.
 *
 * `src/api/queries.ts` 에 두지 않는 까닭: 그 파일의 값 export 는 **함수 선언뿐**이다(컴파일 경계
 * 게이트 — 서버 호출 능력을 이름만 바꿔 내보내는 자리를 막는다). 어휘의 **타입**은 거기 있고
 * 이 값은 표시층의 것이다.
 */
export const SUGGESTION_ORDER_DEFAULT: SuggestionOrder = SUGGESTION_ORDER_CHOICES[0]!;

/** 고르는 조작의 이름표 — `<label>` 로 묶여 보조기기에 닿는다(계약 D-4). */
export const SUGGESTION_ORDER_CONTROL_LABEL = '정렬';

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
 * **취소 상태의 코드 한 자리**(M19/19C 수정 라운드 1 · cr LOW). 화면 넷이 각자 이 글자를 적고
 * 있었다 — 담은 건의 표시 판정 · 공고 카드의 가라앉힘 둘 · 공고 카드 본문 · 검색 카드의 담기
 * 분기. 어휘의 출처는 서버(`NoticeStatus`)이고 계약이 그 축을 `type: string` 으로 두어
 * **`tsc` 가 전수를 보장하지 못한다** — 그래서 글자가 흩어지면 한 자리만 고쳐도 아무것도 붉지
 * 않는다. 그 표가 사는 이 파일에 둔다.
 *
 * 이 상수를 쓰는 자리마다 **뜻이 다르다**(가라앉힘 · 배지 · 담기 분기) — 그 판단을 여기로
 * 모으지 않는다. 모으는 것은 **글자 하나**다.
 */
export const CANCELLED_NOTICE_STATUS = 'Cancelled';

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

/**
 * 현장 지역의 이름 — 카드의 **사실 줄 관례**대로 값만 보이고 이 이름은 보조기기에만 남는다
 * (발주기관 줄과 같은 꼴). 운영자 리뷰가 지역을 「1차 필터」라 불렀고, 그래서 금액보다 **위**다.
 */
export const NOTICE_SITE_REGION_LABEL = '현장 지역';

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

/**
 * 나라장터의 **출처 하나** — 이 화면이 아는 바깥 출처는 이것뿐이다.
 *
 * **한 상수를 둘이 쓴다**(M18/18D 화면 걸음 · 계약 D-14): 아래 조립 함수가 주소를 지을 때와,
 * 서버가 준 주소의 출처를 볼 때 같은 값을 본다. 새 출처를 적지 않는 것이 요점이다 — 출하물의
 * 바깥 출처 집합 등식 게이트가 **이 리터럴을 이미 잠그고** 있어서, 여기를 늘리면 그 게이트가
 * 같은 PR 에서 함께 움직여야 한다.
 */
export const KONEPS_ORIGIN = 'https://www.g2b.go.kr';

/** 그 출처의 스킴 — 출처 등식과 **따로** 본다(위 [noticeLinkOf] 의 그 줄이 사유를 든다). */
const KONEPS_SCHEME = 'https:';

/**
 * 나라장터 입찰공고 상세 — **이동만** 한다(자동 제출은 범위 밖이고 상한이 「이동 + 복사」다).
 *
 * **꼴을 지어내지 않는다**(M17/17H D-1). 조달청 입찰공고 응답은 공고마다 자기 딥링크를 싣고 그
 * 값이 이 경로와 두 칸이다. 옛 꼴이 공고 자리로 가지 않는 것과 이 경로가 가는 것의 실측은
 * `reports/evidence/m17/17h/` 와 `docs/runbook/m17-17h-handoff-link-check.md` 가 든다.
 *
 * **차수는 관측된 값이 전부 초차다**. 계약의 차수가 제로패딩 세 자리라 변환 없이 싣지만, 포털이
 * 차수가 더 큰 자리에서 같은 패딩을 요구하는지는 **재지 않았다**(그 runbook 의 그 절).
 *
 * **이 자리는 포털이 꼴을 바꾸면 낡고, 그때 붉어지는 게이트가 없다.** 이제 서버가 원천 주소를
 * 나르므로 **받은 공고는 이 조립을 쓰지 않는다**(아래 [noticeLinkOf] 의 첫 갈래) — 남는 자리는
 * 아직 받지 못한 옛 공고뿐이고, 그 갈래가 닫히는 길은 그 행들의 재수집이다.
 *
 * **호출부가 적은데 `export` 인 사유**: 리터럴 등식 test 가 이 함수를 직접 부른다 — 화면을 거치면
 * 기대값과 산출물이 같은 조립 경로를 타서 꼴 변이가 양쪽을 함께 옮긴다. 정리 라운드가 접지 않는다.
 */
export function konepsNoticeDetailUrl(noticeNumber: string, noticeRound: string): string {
  const query = new URLSearchParams({ bidPbancNo: noticeNumber, bidPbancOrd: noticeRound });
  return `${KONEPS_ORIGIN}/link/PNPE027_01/single/?${query.toString()}`;
}

/**
 * 공고 원문으로 가는 길 — **세 갈래**이고 소비하는 자리가 셋을 소진해야 한다(계약 D-15).
 *
 *  · `received` — 서버가 준 주소를 **글자 그대로** 쓴다(고치거나 덧붙이지 않는다).
 *  · `assembled` — 아직 받지 못한 공고의 조립 주소. 걷으면 지금 되는 넘김이 사라진다.
 *  · `unavailable` — 링크를 그리지 않고 사유 한 줄을 세운다. **조립으로 메우지 않는다** — 메우면
 *    포털이 꼴을 바꾼 사실을 화면이 감춘다.
 */
export type NoticeLink =
  | { readonly kind: 'received'; readonly href: string }
  | { readonly kind: 'assembled'; readonly href: string }
  | { readonly kind: 'unavailable' };

/**
 * 받은 주소의 **출처를 한 번 본다**(계약 D-14).
 *
 * 서버가 그 값을 닫힌 꼴과 허용 호스트로 이미 검증한다 — 이 술어는 그 규칙의 **사본이 아니라 더
 * 약한 상계**다. 표준 해석기로 풀어 **출처(스킴 · 호스트 · 포트)**가 [KONEPS_ORIGIN] 과 같을
 * 때만 받은 주소로 쓰고, 닫힌 꼴 · 경로 · 길이는 **다시 재지 않는다**(그것은 서버의 일이다).
 *
 * **왜 화면에도 두는가**: 받은 주소의 호스트를 보는 web 쪽 게이트가 **하나도 없다**(정적 축은
 * 런타임 값을 모집단 밖에 두고, 적재 때의 외부 요청 감시는 **링크를 누르기 전에는 부르지 않으니**
 * 보지 못한다). 서버의 검증을 지나지 않고 그 칸에 값이 닿는 길(직접 쓰기 · 앞으로의 다른 끝점)에서
 * 화면이 사용자를 임의의 주소로 보내고, 스킴에 따라서는 우리 출처에서 코드가 돈다.
 *
 * `URL` 이 던지는 경우(풀리지 않는 글자 · 상대 주소)도 **같은 갈래로 떨어뜨린다** — 모르면 쓰지
 * 않는다. 사용자 정보로 호스트를 속인 꼴(`https://www.g2b.go.kr@example.test/`)은 해석기가
 * 호스트를 `example.test` 로 풀어 이 등식이 걸러낸다.
 */
function isFromKoneps(url: string): boolean {
  try {
    const parsed = new URL(url);
    // **스킴을 따로 본다**(계약 D-26). 해석기의 출처는 `blob:https://…` 를 **안쪽 주소의 출처**로
    // 풀어, 출처만 견주면 그 꼴이 지나간다(실측: 그 입력의 출처가 이 상수와 같다). 계약의 문면은
    // 스킴 · 호스트 · 포트 셋이므로 스킴을 명시로 요구한다.
    return parsed.protocol === KONEPS_SCHEME && parsed.origin === KONEPS_ORIGIN;
  } catch {
    return false;
  }
}

/**
 * **갈래를 가르는 술어는 한 자리다**(계약 D-26). 앞 판은 링크 쪽이 `=== 'NOT_OBSERVED'` 로,
 * 요약 카드가 `=== 'OBSERVED'` 로 **반대쪽 값**을 보며 갈랐다 — 갈래 이름이 늘면 두 자리가 서로
 * 다른 쪽으로 기울고, 그 어긋남은 컴파일이 말해 주지 않는다.
 */
export const noticeFactsReceived = (notice: { readonly noticeFactsState: NoticeFactsState }): boolean =>
  notice.noticeFactsState === 'OBSERVED';

export type NoticeFactsState = 'NOT_OBSERVED' | 'OBSERVED';

export function noticeLinkOf(notice: {
  readonly noticeNumber: string;
  readonly noticeRound: string;
  readonly noticeDetailUrl?: string | null;
  readonly noticeFactsState: NoticeFactsState;
}): NoticeLink {
  if (!noticeFactsReceived(notice)) {
    return { kind: 'assembled', href: konepsNoticeDetailUrl(notice.noticeNumber, notice.noticeRound) };
  }
  const received = notice.noticeDetailUrl;
  if (received === undefined || received === null || !isFromKoneps(received)) {
    return { kind: 'unavailable' };
  }
  return { kind: 'received', href: received };
}

/**
 * 「공고 요약」의 문구 — **선행 상태 넷에서 모두 참인 낱말**만 쓴다(계약 D-13).
 *
 * 상태는 넷이다: 아직 받지 못함 / 받음·값 있음 / 받음·전부 빔 / 받음·주소만 없음.
 *
 *  · [NOTICE_SUMMARY_NOT_RECEIVED_TEXT] — 문구 지침의 틀(「아직 받지 못했습니다」)을 쓰되
 *    **「기다리면 된다」를 붙이지 않는다**: 그 공고가 수집의 창 밖이면 오지 않는다. 뒤 문장이
 *    지금 할 수 있는 일을 주므로 지침이 말하는 「뒤에 붙는 것」 자리가 비지 않는다.
 *  · [NOTICE_SUMMARY_ELSEWHERE_TEXT] — 받은 공고에서 **늘** 선다. 전부 있어도 전부 비어도 참이다
 *    (「보이지 않는 항목」이 공집합이어도 거짓이 아니다). **「없음」이라 말하지 않는** 자리가
 *    여기다 — 빈 칸은 원문에 없었거나 있었으나 버려진 것이고 줄 단위로는 가를 수 없다.
 *  · [NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT] — 없었다 · 버려졌다 · 출처 확인을 지나지 못했다,
 *    **셋 모두에서 참**이다. 「이 공고에는 주소가 없습니다」는 버려진 경우 거짓이 된다.
 *
 * 화면 글자에 관측 · 갈래 같은 낱말을 쓰지 않는다(문구 지침의 그 줄).
 */
export const NOTICE_SUMMARY_TITLE = '공고 요약';
export const NOTICE_SUMMARY_NOT_RECEIVED_TEXT =
  '이 공고의 요약 정보는 아직 받지 못했습니다. 공고 원문에서 확인해 주세요.';
export const NOTICE_SUMMARY_ELSEWHERE_TEXT = '여기에 보이지 않는 항목은 공고 원문에서 확인해 주세요.';
export const NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT =
  '원문 주소를 확인하지 못했습니다. 나라장터에서 공고번호로 찾아 주세요.';
export const NOTICE_SUMMARY_LINK_TEXT = '공고 원문 열기';
export const AWARD_METHOD_LABEL = '낙찰 방식';
export const BRIEFING_AT_LABEL = '현장설명';
export const BRIEFING_PLACE_LABEL = '현장설명 장소';
