import type { BranchFreshness, DataFreshness } from '../api/queries';

import { instantDisplayOf } from './timeDisplay';
import { displayOrUnknown, unknownStateDisplay, type StateDisplay } from './stateDisplay';

import { SUGGESTIONS_RESULT_STATE_DISPLAY } from './noticeDisplay';

type FreshnessVerdict = BranchFreshness['verdict'];
/**
 * 덮인 날짜 칸의 **계약 그대로의 모양**. 선언이 required 밖이라 `undefined` 도 온다 — 좁게
 * 적으면 호출 자리에서 `?? null` 같은 보정이 생기고, 그 보정이 「없음」과 「안 왔음」을 섞는다.
 */
type CoveredThrough = BranchFreshness['coveredThrough'];

/**
 * 계산 시각을 **싣고 있는 응답**. 원값 문자열을 받지 않는 이유는 화면 쪽 규율이다 — 화면이
 * `*At` 칸을 집어 넘기는 꼴을 두면 그 칸이 표시 함수를 지나지 않고 보간되는 길과 구분되지
 * 않는다(lint 가 그 자리를 잡는다). 응답을 그대로 받으면 화면에 원값이 나타날 자리가 없다.
 */
interface ComputedListing {
  readonly computedAt: string;
}
type SuggestionsResultState = keyof typeof SUGGESTIONS_RESULT_STATE_DISPLAY;

/** 수집 갈래의 사람 이름 — 계약 어휘(`NOTICE_LIST`)를 화면에 그대로 보이지 않는다. */
export const COLLECTION_BRANCH_LABEL = {
  NOTICE_LIST: '공고 수집',
  OPENING_RESULT_LIST: '개찰 결과 수집',
} as const satisfies Record<BranchFreshness['branch'], string>;

/** 낡음 판정의 어조 — 「낡았다」와 「아직 없다」는 다른 사실이다(둘 다 0 이 아니다). */
export const FRESHNESS_VERDICT_DISPLAY = {
  FRESH: { label: '최신', tone: 'good' },
  STALE: { label: '지연', why: '마지막으로 받은 날이 예정보다 뒤처져 있습니다', tone: 'bad' },
  NEVER_COLLECTED: { label: '수집 전', why: '아직 한 번도 받지 못했습니다', tone: 'absent' },
} as const satisfies Record<FreshnessVerdict, StateDisplay>;

/** 날짜 칸이 없을 때의 문면 — 빈 문자열을 쓰면 화면이 아무 말도 하지 않는다. */
const ABSENT_DAY = '없음';

/**
 * 「그 갈래가 언제 것인가」 한 줄(M17/17C D-9 · 리뷰 §7.4).
 *
 * 싣는 것은 **덮인 마지막 대상일**이고 「마지막으로 돈 시각」이 아니다 — 과거를 되걷는 갈래가
 * 같은 기록을 쓰므로 그 시각은 일일 수집이 멈춘 날에도 방금이 된다(계약의 `lastRunAt` 설명).
 */
export function branchFreshnessTextOf(branch: BranchFreshness): string {
  const name = COLLECTION_BRANCH_LABEL[branch.branch];
  const verdict = FRESHNESS_VERDICT_DISPLAY[branch.verdict];
  return `${name} ${verdict.label} · ${branch.coveredThrough ?? ABSENT_DAY}까지`;
}

/**
 * 「내 제안 평가 시각」(리뷰 §7.4) — 제안 목록은 **조회가 곧 계산**이라 그 목록을 받은 시각이
 * 곧 평가 시각이다. 알림을 만드는 평가 run 의 계정별 시각은 서버에 원천이 없고, 이 줄은 그
 * 자리를 **대신하지 않는다**(계약의 `notificationEvaluationUnavailableReason`).
 */
export function suggestionEvaluationTextOf(suggestions: ComputedListing): string {
  return `내 제안 평가 ${instantDisplayOf(suggestions.computedAt).text}`;
}

/**
 * 빈 제안 목록이 `NO_OPEN_NOTICES` 일 때의 문면 — **신선도가 그 뜻을 가른다**(M17/17C D-5 ·
 * 완료 조건 3).
 *
 * 앞 판은 그 상태 하나에 문면 하나였고, 그래서 수집이 한 번도 돌지 않은 계정에서도 화면이
 * 「입찰 가능한 열린 공고가 없습니다」라고 **없는 사실**을 말했다. 「조건에 맞는 공고가 없다」와
 * 「수집되지 않았다」가 그 자리에서 갈린다.
 *
 * 표는 판정 전수를 키로 갖고 `satisfies` 가 그것을 컴파일로 든다 — 폴백이 없으므로 판정이
 * 늘면 이 자리가 `tsc` 에서 멈춘다.
 */
const NO_OPEN_NOTICES_BY_FRESHNESS = {
  FRESH: () => SUGGESTIONS_RESULT_STATE_DISPLAY.NO_OPEN_NOTICES,
  STALE: (coveredThrough: CoveredThrough) => ({
    label: '아직 받지 못한 공고가 있을 수 있습니다',
    why: `공고 수집이 ${coveredThrough ?? ABSENT_DAY}까지입니다 — 조건이 좁은 것이 아닙니다`,
    tone: 'bad' as const,
  }),
  NEVER_COLLECTED: () => ({
    label: '아직 공고가 수집되지 않았습니다',
    why: '조건이 좁은 것이 아닙니다 — 첫 수집을 기다리는 중입니다',
    tone: 'absent' as const,
  }),
} as const satisfies Record<FreshnessVerdict, (coveredThrough: CoveredThrough) => StateDisplay>;

/**
 * 제안 목록이 빈 이유 — 서버의 두 판정을 **합치는 유일한 자리**다.
 *
 * `NO_OPEN_NOTICES` 밖의 세 상태는 신선도와 무관하다(감시 조건이 없거나, 열린 공고는 있는데
 * 통과가 없는 것은 수집의 일이 아니다) — 그래서 그 셋에 신선도별 칸을 만들지 않는다. 같은
 * 문면을 네 번 적으면 한 자리만 고치는 날이 온다.
 */
export function suggestionsEmptyDisplayOf(
  state: SuggestionsResultState,
  noticeBranch: BranchFreshness | undefined,
): StateDisplay {
  if (state !== 'NO_OPEN_NOTICES' || noticeBranch === undefined) {
    return displayOrUnknown(SUGGESTIONS_RESULT_STATE_DISPLAY, state);
  }
  // 표 **밖의 판정**은 배포 비틀림 하나로 온다(계약이 늘었고 번들이 아직 모른다). 그때 옛 문면을
  // 내면 「모르는데 열린 공고가 없다고 말하는」 자리가 되므로, 서버가 준 코드를 보인다.
  const byFreshness = Object.hasOwn(NO_OPEN_NOTICES_BY_FRESHNESS, noticeBranch.verdict)
    ? NO_OPEN_NOTICES_BY_FRESHNESS[noticeBranch.verdict]
    : undefined;
  return byFreshness === undefined
    ? unknownStateDisplay(noticeBranch.verdict)
    : byFreshness(noticeBranch.coveredThrough);
}

/**
 * 공고 목록 갈래 한 줄 — 없으면 `undefined` 다. 계약이 갈래 전수를 싣지만 **이 화면은 자기
 * 갈래만** 보고, 없는 응답을 지어내지 않는다(배포 비틀림으로 갈래가 바뀌는 날의 모양이다).
 */
export function noticeBranchOf(freshness: DataFreshness | undefined): BranchFreshness | undefined {
  return freshness?.branches.find((one) => one.branch === 'NOTICE_LIST');
}
