import type { components } from '../api/generated/operator-api';

import {
  GROUNDS_CHECK_NAME,
  GROUNDS_CHECKED_STATE_NAME,
  GROUNDS_CHECKED_COMMAND_NAME,
} from './featureNames';
import { noticeStatusDisplayOf } from './noticeDisplay';
import { displayOrUnknown, type StateDisplay } from './stateDisplay';

type BidCase = components['schemas']['BidCase'];
export type BidCaseState = BidCase['state'];

/**
 * 입찰 건의 상태 어휘(§6.1). **「보류」는 어휘에 없다** — 「나중에」와 「건너뜀」으로 갈렸고,
 * 그 갈림이 표의 두 행으로 서 있다.
 */
export const BID_CASE_STATE_DISPLAY = {
  WATCHING: { label: '관심', why: '입찰함에 담았습니다', tone: 'neutral' },
  DEFERRED: { label: '나중에', why: '다시 볼 시각을 적어 두었습니다', tone: 'neutral' },
  // 계약 갱신 ① — 이 상태는 **그 확인을 마친 건**이다. 글자는 사전에서 오고 입찰함 탭이 같은
  // 것을 읽는다. wire 의 토큰(`PRICE_RECEIVED`)은 그대로다.
  PRICE_RECEIVED: { label: GROUNDS_CHECKED_STATE_NAME, tone: 'neutral' },
  BID_PLANNED: { label: '투찰 예정', why: '초안이 있고 아직 제출 기록이 없습니다', tone: 'neutral' },
  BID_RECORDED: { label: '투찰 기록됨', tone: 'good' },
  AWAITING_OPENING: { label: '개찰 대기', tone: 'neutral' },
  // **잠정 1위는 낙찰이 아니다** — 와이어프레임의 「상태 뜻」이 말하는 가장 비싼 오해이고,
  // 그 문장이 서는 자리는 레일이 아니라 **이 표**다(M14/14D). 레일은 이 `why` 를 읽을 뿐이라
  // 같은 말이 두 곳에 살지 않는다.
  OPENED_PROVISIONAL_FIRST: { label: '잠정 1위', why: '적격심사가 끝나야 낙찰로 확정됩니다', tone: 'good' },
  OPENED_OUT_OF_RANK: { label: '순위 밖', tone: 'neutral' },
  UNDER_QUALIFICATION_REVIEW: { label: '적격심사 중', tone: 'neutral' },
  WON: { label: '낙찰', tone: 'good' },
  LOST: { label: '패찰', tone: 'neutral' },
  FAILED_OR_REBID: { label: '유찰·재공고', tone: 'neutral' },
  SKIPPED: { label: '건너뜀', why: '건너뛴 사유를 적어 두었습니다', tone: 'neutral' },
  // M18/18E — **되돌릴 수 있는 행동의 결과**라 어조가 중립이다(위험 색이 아니다). 건너뜀과 가르는
  // 것이 이 `why` 다: 사유가 없고 다시 담을 수 있다.
  //
  // **돌아온 뒤의 상태를 약속하지 않는다**(화면 걸음 D-12 ⓐ). 앞 판은 「다시 담으면 **관심으로**
  // 돌아옵니다」였는데, 빼 둔 사이에 공고의 마감이 지났으면 그 건은 되살아난 **뒤** 곧 「마감
  // 지남」이 된다(되살림이 마감 판정보다 먼저다) — 그 갈래에서 거짓이었다. 받은 상태를 말하는
  // 것은 조작의 답 쪽이다(`addedNoticeTextOf`).
  REMOVED_FROM_BID_BOX: {
    label: '뺀 건',
    why: '입찰함에서 뺐습니다. 다시 담을 수 있습니다.',
    tone: 'neutral',
  },
  DEADLINE_PASSED_UNRECORDED: {
    label: '마감 지남(미확인)',
    why: '마감이 지났어도 투찰했는지 기록할 수 있습니다',
    tone: 'bad',
  },
} as const satisfies Record<BidCaseState, StateDisplay>;

/**
 * **자유 문자열이 닿는 상태 조회의 한 자리**다 — 표를 읽는 자리 전부가 아니다(cr r1 LOW). 키가
 * 계약 유니온으로 좁혀진 자리는 표 밖 값이 올 수 없어 `displayOrUnknown` 을 그대로 쓴다(건 머리의
 * 배지가 그 꼴이다).
 *
 * 인자를 `string` 으로 받는다 — 계약이 어휘를 닫은 뒤에도 **번들이 아직 모르는 값**이 닿을 수
 * 있고(계약이 늘었는데 배포가 비틀린 경우), 그때 서버가 준 코드를 문면인 척 내면 화면이 계약에
 * 없는 상태를 **아는 것처럼** 보인다. 표 밖 값은 `displayOrUnknown` 이 보이게 낸다
 * (`commandDisplayOf`·`noticeStatusDisplayOf` 와 같은 관례).
 *
 * **M11/11B 전에는 타임라인만 자기 조회를 적었다** — 표를 `Record<string, …>` 으로 단언해 **맨
 * 색인**으로 읽고 폴백으로 서버가 준 코드를 그대로 냈다(`OPEN-M10-TIMELINE-STATE-OPENAPI-ENUM`
 * 이 그 우회를 함께 적었다). 맨 색인은 프로토타입 키에서 표 밖 값을 **답으로** 내는 자리이기도
 * 하고, 그 성질은 `displayOf` 가 닫는다.
 */
export function stateDisplayOf(state: string): StateDisplay {
  return displayOrUnknown<string>(BID_CASE_STATE_DISPLAY, state);
}

/**
 * 보이는 글자가 있는가 — 집 안 원시 요소(`KeyValueRow`)와 **같은 술어**다
 * (cr LOW). `=== null` 하나로는 `''`·공백뿐인 값이 지나가고, 그 값은 닿을 수 있다:
 * 기관명 칸에는 공백류 CHECK 가 없다(제목 칸만 그것을 진다).
 */
export function shownText(value: string | null | undefined): string | undefined {
  return value === null || value === undefined || value.trim() === '' ? undefined : value;
}

/**
 * 공고 행이 **없을 때**의 문면 — `noticeKnown` 이 거짓인 자리의 한 자리다(M14/14D).
 *
 * 이것은 **부재 어휘가 아니다**: 「주어지지 않음」은 응답이 그 칸을 싣지 않았다는 말이고, 이쪽은
 * 서버가 「그 공고 행이 저장소에 없다」고 **적극적으로** 답한 것이다. 보존 기한이 지나 파기됐는지
 * 아직 수집되지 않았는지는 서버도 가르지 않는다(묘비를 남기지 않으므로) — 그래서 문면도 가르지
 * 않는다. `noticeKnown` 이 참인데 제목이 `null` 인 것은 **다른 사실**이고 그 자리는 부재 어휘다.
 *
 * 알림함과 입찰함이 같은 사실을 말하므로 글자가 **한 자리**에 산다.
 */
export const NOTICE_ROW_ABSENT_TEXT = '공고를 모름 — 파기됐거나 아직 수집되지 않았습니다';

/**
 * 담은 건이 **그 공고에 대해** 보이는 것(M19/19C) — 건의 상태와 **다른 축**이다. 받는 타입이
 * `state` 를 담지 않는 것이 그 사실의 구조적 자리다: 이 판정이 건의 상태를 읽게 하려면 서명부터
 * 넓혀야 한다. 상태가 답을 바꾸지 않는다는 **거동**은 짝 test 의 상태 전수 루프가 잰다.
 */
export interface NoticeSignals {
  /**
   * 취소 배지의 문면 — 세울 자리가 없으면 `null`. 문면을 이 slice 가 **짓지 않는다**: 공고 상태
   * 표의 글자를 그대로 가져오고, 그래서 공고 카드와 워크시트가 말하는 것과 한 글자다.
   */
  readonly cancelledDisplay: StateDisplay | null;
  /** 더 높은 차수가 **있을 때만** 그 차수 — 비교는 서버가 했고 화면이 다시 견주지 않는다. */
  readonly higherRound: string | null;
}

/**
 * 취소 상태의 **코드**. 다른 종료 상태(마감 · 낙찰자 결정 · 유찰)는 취소가 아니다 — 판정을
 * 「열림이 아니면」으로 넓히면 정상 종료된 공고가 전부 취소로 그려진다.
 */
const CANCELLED_NOTICE_STATUS = 'Cancelled';

/**
 * 표시 판정 **한 자리**(M19/19C). 카드 둘과 워크시트가 이 함수 하나를 부른다 — 세 자리가 각자
 * 비교하면 한 자리만 고쳐도 아무것도 붉지 않는다.
 *
 * 두 칸이 `null` 인 것은 「취소가 아니다」·「새 차수가 없다」가 아니라 **그 공고를 모른다**는
 * 뜻이고, 그 갈래에서 두 표시가 모두 서지 않는다.
 */
export function noticeSignalsOf(bidCase: Pick<BidCase, 'noticeStatus' | 'higherNoticeRound'>): NoticeSignals {
  return {
    cancelledDisplay:
      bidCase.noticeStatus === CANCELLED_NOTICE_STATUS ? noticeStatusDisplayOf(bidCase.noticeStatus) : null,
    higherRound: bidCase.higherNoticeRound,
  };
}

/**
 * 더 높은 차수가 수집됐다는 **사실 한 문장**(M19/19C). 「정정 공고」라고 부르지 않는다 — 차수가
 * 오른 사유(정정인지 재공고인지)를 이 slice 는 가르지 않는다. 사용자가 무엇을 해야 하는지도
 * 말하지 않는다: 그 문장은 선행 상태마다 참·거짓이 갈린다.
 */
export const HIGHER_NOTICE_ROUND_TEXT = '이 공고의 새 차수가 있습니다.';

/** 그 차수의 워크시트로 가는 길의 글자 — 어느 차수로 가는지를 **글자가** 말한다. */
export function higherNoticeRoundLinkTextOf(round: string): string {
  return `차수 ${round} 보기`;
}

/**
 * 다음 확인 시점 — **「없음」은 빈 값이 아니라 답이다**(§6.1). 시각 하나로 접으면 화면이
 * 「아직 안 정했다」와 「없는 것이 맞다」를 구별할 수 없다.
 */
export const NEXT_CHECKPOINT_DISPLAY = {
  DEADLINE: { label: '투찰 마감', tone: 'neutral' },
  OPENING: { label: '개찰', tone: 'neutral' },
  DOCUMENT_DUE: { label: '서류 기한', tone: 'neutral' },
  NOTICE_EXPECTED: { label: '통보 예정', tone: 'neutral' },
  REMINDER: { label: '리마인드', tone: 'neutral' },
  NONE: { label: '없음', tone: 'absent' },
} as const satisfies Record<BidCase['nextCheckpointKind'], StateDisplay>;

/** 페이퍼와 실투찰은 같은 상태 어휘를 쓰되 **같은 목록에 섞이지 않는다**(SET-03). */
export const BID_KIND_DISPLAY = {
  REAL: { label: '실투찰', tone: 'neutral' },
  PAPER: { label: '페이퍼(가상)', why: '실제 투찰과 섞지 않습니다', tone: 'neutral' },
} as const satisfies Record<BidCase['bidKind'], StateDisplay>;

export const TIMELINE_ACTOR_DISPLAY = {
  USER: { label: '나', tone: 'neutral' },
  SYSTEM: { label: '시스템', why: '사람이 아니라 자동 처리가 남긴 기록입니다', tone: 'neutral' },
} as const satisfies Record<components['schemas']['BidTimelineEntry']['actorKind'], StateDisplay>;

/**
 * 타임라인에 남는 **명령 어휘**(`OPEN-M9-TIMELINE-COMMAND-WORDING`). 앞 판은 이 칸만 서버가 준
 * 토큰 원문이었다 — 상태·주체·부가 사실은 이미 표를 지났고 명령이 마지막 원문 축이었다.
 *
 * **유니온을 손으로 적지 않는다**(M10/10B — `OPEN-M9-COMMAND-OPENAPI-ENUM`). 그 앞 판은 계약이 이
 * 칸을 `string` 으로 선언해서 리터럴 전부를 여기 적었고, 그 손 유니온은 **표와 유니온을 함께
 * 줄이는** 변이를 지나갔다 — 그래서 Kotlin 원문을 텍스트로 파싱하는 교차언어 게이트가 그 공백을
 * 임시로 메웠다. 계약이 그 칸을 `enum` 으로 올린 뒤로 전수성의 출처는 **생성 타입**이고, 형제 칸
 * `actorKind` 와 같은 자리가 됐다 — Kotlin 어휘와의 등식은 계약 test 층이 든다.
 *
 * 어휘는 전이표의 열 키 전부 + **건을 여는 명령 하나**다(수는 산문에 적지 않는다 — 유니온이 그
 * 전수이고 M18/18E 가 둘을 더했다). 여는 명령은 출발 상태가 없어 전이표의 행이 될 수 없고,
 * 타임라인에는 `fromState = null` 인 생성 전이로 남는다. **되살림은 여는 명령이 아니다** —
 * 출발 상태가 있는 평범한 전이라 그 규칙이 그대로 선다.
 */
export type BidCommandToken = components['schemas']['BidTimelineEntry']['command'];

export const BID_COMMAND_DISPLAY = {
  ADD_TO_BID_BOX: { label: '입찰함에 담음', why: '입찰함에 처음 담은 기록입니다', tone: 'neutral' },
  DEFER: { label: '나중에로 미룸', tone: 'neutral' },
  RESUME: { label: '나중에 해제', tone: 'neutral' },
  // 계약 갱신 ① — 같은 기능의 과거형이다. 토큰(`RECEIVE_PRICE_MENU`)은 계약 enum 이라 그대로다.
  RECEIVE_PRICE_MENU: { label: GROUNDS_CHECKED_COMMAND_NAME, tone: 'neutral' },
  // 도메인이 명령을 **상태별로 쪼개지 않는다** — 초안 만들기와 수정이 한 명령이고, 무엇이
  // 달랐는지는 같은 줄의 출발 상태가 적는다. 그 사실을 아래층에 둔다.
  DRAFT_BID: { label: '투찰 예정 초안', why: '초안을 새로 쓰거나 고친 기록입니다', tone: 'neutral' },
  RECORD_BID: {
    label: '투찰 기록',
    why: '「제출함」 확인 · 기록 갱신 · 뒤늦은 기록이 모두 이 하나입니다',
    tone: 'neutral',
  },
  AWAIT_OPENING: { label: '개찰 대기로 넘김', tone: 'neutral' },
  // 잠정 1위와 순위 밖을 한 문구로 접지 않는다(SET-02 와 같은 축).
  RECORD_OPENING_FIRST: { label: '개찰 결과 기록 — 잠정 1위', tone: 'neutral' },
  RECORD_OPENING_OUT_OF_RANK: { label: '개찰 결과 기록 — 순위 밖', tone: 'neutral' },
  ENTER_QUALIFICATION_REVIEW: { label: '적격심사 진입', tone: 'neutral' },
  RECORD_OUTCOME: { label: '결과 기록', tone: 'neutral' },
  CORRECT_OUTCOME: { label: '결과 정정', why: '원본을 덮지 않습니다. 이전 결과도 기록에 남습니다', tone: 'neutral' },
  SKIP: { label: '건너뜀 처리', tone: 'neutral' },
  // M18/18E — 여는 명령(`ADD_TO_BID_BOX` 「입찰함에 담음」)과 **짝이 맞는 두 낱말**이다. 타임라인이
  // 담음 → 뺌 → 다시 담음 으로 읽힌다.
  REMOVE_FROM_BID_BOX: { label: '입찰함에서 뺌', why: '사유를 묻지 않습니다', tone: 'neutral' },
  RESTORE_TO_BID_BOX: { label: '입찰함에 다시 담음', tone: 'neutral' },
  MARK_DEADLINE_PASSED: { label: '마감 지남 표시', why: '마감 시각이 지나 자동으로 기록했습니다', tone: 'neutral' },
  REVOKE_DEADLINE_PASSED: {
    label: '마감 지남 판정 거둠',
    why: '마감이 미뤄져 자동으로 거뒀습니다',
    tone: 'neutral',
  },
} as const satisfies Record<BidCommandToken, StateDisplay>;

/**
 * 명령 칸을 읽는 **한 자리**. 인자를 `string` 으로 받는다 — 계약이 어휘를 닫은 뒤에도 **번들이
 * 아직 모르는 값**이 닿을 수 있고(계약이 늘었는데 배포가 비틀린 경우), 그때 조용한 빈 자리는
 * 「서버가 안 보낸 것」으로 읽힌다. 표 밖 값은 `displayOrUnknown` 이 **보이게** 낸다
 * (`moneyDisplay` 의 네 조회와 같은 관례).
 */
export function commandDisplayOf(token: string): StateDisplay {
  return displayOrUnknown<string>(BID_COMMAND_DISPLAY, token);
}

/** 다음 행동 하나의 종류 — 화면이 어느 전이를 부를지 고르는 자리다. */
export type NextActionKind = 'REQUEST_PRICE' | 'DRAFT_BID' | 'RECORD_BID' | 'RESUME';

export interface NextAction {
  readonly label: string;
  readonly kind: NextActionKind;
}

/**
 * 이름은 **사전에서 온다**(M17/17A D-1·D-3) — 같은 기능을 알림 종류·전략 칸·워크시트 사유가
 * 함께 부르므로 글자를 여기 적으면 사본이 넷이 된다. `kind` 는 전이의 신원이라 그대로다:
 * 화면이 어느 operation 을 부르는지는 이름이 바뀌어도 같다(거동 0).
 */
const REQUEST_PRICE: NextAction = { label: GROUNDS_CHECK_NAME, kind: 'REQUEST_PRICE' };
const DRAFT_BID: NextAction = { label: '투찰 예정 초안', kind: 'DRAFT_BID' };
const RECORD_BID: NextAction = { label: '제출함', kind: 'RECORD_BID' };
const RESUME: NextAction = { label: '다시 보기', kind: 'RESUME' };

/** 투찰가 결과를 **지금 손에 쥐고 있는가** — 같은 상태에서 다음 행동을 가르는 둘째 축이다. */
interface NextActionRow {
  readonly withoutPrice: NextAction | null;
  readonly withPrice: NextAction | null;
}

/**
 * §6.5 「다음 행동 하나가 화면을 지배한다」 — primary 버튼은 **그 상태의 다음 전이**다.
 *
 * **왜 축이 둘인가**(Phase 1 실측): 자격·하한 근거 확인은 건의 상태를 바꾸지 않는다(요청 뒤에도
 * `WATCHING` 이다 — 그 요청의 종착점은 알림함 기록이고 그 포트는 아직 서지 않았다). 그래서
 * 「요청했는가」는 계약에 적히는 사실이 아니라 **이 화면이 쥔 결과**이고, 그 둘째 축을 상태와
 * 함께 표의 열로 둔다. 분기로 적으면 상태마다 예외가 늘어난다.
 *
 * 표이므로 「어느 상태에서 어느 버튼」이 **데이터**이고 상태가 늘면 `satisfies` 가 이 자리에서
 * 멈춘다. `null` 은 「이 slice 가 그 전이를 만들지 않는다」이고 화면은 그때 primary 버튼을
 * **두지 않는다**(「준비 중」 버튼을 지어내지 않는다).
 */
const NEXT_ACTION = {
  WATCHING: { withoutPrice: REQUEST_PRICE, withPrice: DRAFT_BID },
  DEFERRED: { withoutPrice: RESUME, withPrice: RESUME },
  PRICE_RECEIVED: { withoutPrice: DRAFT_BID, withPrice: DRAFT_BID },
  BID_PLANNED: { withoutPrice: RECORD_BID, withPrice: RECORD_BID },
  BID_RECORDED: { withoutPrice: null, withPrice: null },
  AWAITING_OPENING: { withoutPrice: null, withPrice: null },
  OPENED_PROVISIONAL_FIRST: { withoutPrice: null, withPrice: null },
  OPENED_OUT_OF_RANK: { withoutPrice: null, withPrice: null },
  UNDER_QUALIFICATION_REVIEW: { withoutPrice: null, withPrice: null },
  WON: { withoutPrice: null, withPrice: null },
  LOST: { withoutPrice: null, withPrice: null },
  FAILED_OR_REBID: { withoutPrice: null, withPrice: null },
  SKIPPED: { withoutPrice: null, withPrice: null },
  // M18/18E — **다음 행동이 없다**(건너뜀 행의 꼴). 「다시 담기」가 서는 것은 화면 걸음이다 —
  // 눌러도 아무 일이 없는 버튼을 미리 세우지 않는다(계약 갱신 ① D-19).
  REMOVED_FROM_BID_BOX: { withoutPrice: null, withPrice: null },
  DEADLINE_PASSED_UNRECORDED: { withoutPrice: null, withPrice: null },
} as const satisfies Record<BidCaseState, NextActionRow>;

export function nextActionOf(state: BidCaseState, priceInHand = false): NextAction | null {
  return NEXT_ACTION[state][priceInHand ? 'withPrice' : 'withoutPrice'];
}
