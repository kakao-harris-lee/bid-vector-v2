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

/**
 * 갈래가 **모으는 것**의 이름(M18/18B D-2′) — 갈래 이름이 아니라 그 **대상**이다.
 *
 * 왜 둘째 이름이 필요한가: 갈래 이름에 「수집」이 들어 있어서 수집 전 상태의 줄이 「공고 수집
 * **수집 전**」이 됐다(개찰 쪽은 「개찰 결과 수집 수집 전」). 이 slice 가 같은 표시 함수를 두
 * 화면 더 쓰게 하므로 그 꼴을 **여기서 고친다** — 오늘의 공고의 그 줄도 함께 바뀐다.
 *
 * 쓰는 자리는 **수집 전 줄 하나**다(아래 꼴 표). 다른 판정의 줄은 갈래 이름이 맞는 자리다 —
 * 「공고 수집 최신」은 **그 수집이** 최신이라는 말이고, 「공고를 아직 받지 못했습니다」는 **그
 * 대상을** 받지 못했다는 말이다(지침 §3 의 「서비스가 아직 받지 못했다」 틀).
 */
export const COLLECTION_BRANCH_SUBJECT = {
  NOTICE_LIST: '공고',
  OPENING_RESULT_LIST: '개찰 결과',
} as const satisfies Record<BranchFreshness['branch'], string>;

/**
 * 판정의 **낱말** — 머리 줄이 쓰는 한 자리다.
 *
 * 어조·사유 칸을 **두지 않는다**(수정 r1 · cr M-3). 앞 판은 `StateDisplay` 꼴로 `tone`·`why` 를
 * 실었지만 이 줄을 그리는 자리는 한 줄 문면(`text-xs`)이고 색도 아랫단도 그릴 자리가 없었다 —
 * 아무도 읽지 않는 칸은 「쓰이고 있다」는 착각을 만든다. 어조가 필요한 자리는 빈 제안 패널이고
 * 그 표([NO_OPEN_NOTICES_BY_FRESHNESS])가 자기 어조를 든다. 머리 줄에서 **판정을 구별하는 것은
 * 낱말**이고, 판정하지 않는 갈래는 아래 꼴 표에서 그 낱말을 아예 쓰지 않는다.
 */
export const FRESHNESS_VERDICT_LABEL = {
  FRESH: '최신',
  STALE: '지연',
  NEVER_COLLECTED: '수집 전',
  NOT_JUDGED: '모으는 중',
} as const satisfies Record<FreshnessVerdict, string>;

/** 날짜 칸이 없을 때의 문면 — 빈 문자열을 쓰면 화면이 아무 말도 하지 않는다. */
const ABSENT_DAY = '없음';

/**
 * 줄을 만드는 조각 — **날짜는 없을 수 있다**(수정 r2 · cr N-1).
 *
 * 앞 판은 호출 자리에서 `?? '없음'` 으로 메워 넘겼고, 그래서 꼴을 고르는 쪽은 「날짜가 있는가」를
 * 더 볼 수 없었다. 날짜 절을 쓸지 **판정마다** 고르려면 그 사실이 여기까지 와야 한다.
 */
interface BranchLineParts {
  readonly name: string;
  readonly label: string;
  readonly day: string | null;
  /** 갈래가 모으는 것의 이름 — 수집 전 줄만 쓴다(D-2′). 표 밖 판정에서는 `null` 이다. */
  readonly subject: string | null;
}

/**
 * 판정을 **날짜로 잰** 갈래의 줄. 날짜 없는 `FRESH`·`STALE` 은 커널이 내지 않지만(날짜가 없는 갈래
 * 는 `NEVER_COLLECTED` 다) 그 값이 와도 접지 않고 「없음」을 말한다.
 */
const judgedBranchLine = ({ name, label, day }: BranchLineParts) => `${name} ${label} · ${day ?? ABSENT_DAY}까지`;

/**
 * 줄의 **꼴**이 판정마다 다르다(수정 r1 · vr F1 · cr H-1).
 *
 * 앞 판은 한 꼴이었고(`<갈래> <판정> · <날짜>까지`) 그래서 ⓐ 성숙 지연 캠페인 갈래가 「지연」이라는
 * **거짓 진술**을 매 로드마다 냈고 ⓑ 날짜가 없는 갈래가 「없음까지」라고 말했다. 판정마다 **말할 수
 * 있는 것**이 다르다 — 판정하지 않는 갈래에는 판정 낱말이 없고, 수집 전 갈래에는 날짜가 없다.
 *
 * ⓑ 는 수정 r1 이 `NEVER_COLLECTED` 에서만 걷었고 **판정 부재 쪽에 남아 있었다**(수정 r2 · cr N-1)
 * — 그 갈래에 바를 넘은 조회일이 없으면 wire 가 `coveredThrough: null` 을 싣고, 그때 화면이
 * 「없음까지 모았습니다」라고 말했다. 날짜가 없으면 **모았다고 말하지 않는다**.
 *
 * 표가 판정 전수를 키로 가지므로 계약에 판정이 늘면 `tsc` 가 이 자리에서 멈춘다.
 */
const BRANCH_LINE_BY_VERDICT = {
  FRESH: judgedBranchLine,
  STALE: judgedBranchLine,
  /*
    **갈래 이름이 아니라 그 대상을 말한다**(M18/18B D-2′). 앞 판은 `${name} ${label}` 이라
    「공고 수집 **수집 전**」이 섰다 — 「수집」이 두 번이다. 지침 §3 의 「서비스가 아직 받지
    못했다」 틀로 옮기면 그 겹침이 사라지고 **같은 사실**을 말한다.

    대상 이름이 없으면(표 밖 판정에서 온 호출) 앞 판의 꼴로 돌아간다 — 지어낼 이름이 없다.
  */
  NEVER_COLLECTED: ({ name, label, subject }: BranchLineParts) =>
    subject === null ? `${name} ${label}` : `${subject}를 아직 받지 못했습니다`,
  // 판정 낱말을 **쓰지 않는다** — 「최신」도 「지연」도 말하지 않고 어디까지 모았는지만 말한다.
  // 날짜가 없는 날은 그 낱말이 **유일하게 말할 수 있는 것**이라 그때만 쓴다.
  NOT_JUDGED: ({ name, label, day }: BranchLineParts) =>
    day === null ? `${name} ${label}` : `${name} ${day}까지 모았습니다`,
} as const satisfies Record<FreshnessVerdict, (parts: BranchLineParts) => string>;

/**
 * 표 밖 판정의 꼴(수정 r1 · vr F4 · cr H-2 · kimi MEDIUM) — **날짜 절을 쓰지 않는다.**
 *
 * 앞 판의 머리 줄은 표를 맨 색인으로 읽었다. 그래서 ⓐ 서버가 판정을 먼저 배포하면
 * `undefined.label` 로 화면이 오류 경계에 가고 ⓑ `constructor` 같은 프로토타입 이름이 오면
 * 프로토타입의 값이 문면 자리에 섰다. 모르는 판정에서는 덮인 날짜의 뜻도 모르므로(「…까지」가
 * 참인지 알 수 없다) 코드만 보인다 — 빈 제안 패널의 [unknownStateDisplay] 와 같은 관례다.
 */
const UNKNOWN_VERDICT_LINE = ({ name, label }: BranchLineParts) => `${name} ${label}`;

/**
 * 신선도를 **읽지 못했을 때**의 한 줄(M18/18B D-2′) — 결과와 입찰함에서 선다.
 *
 * **이름에 갈래가 들어 있다**(cr r1 L-7) — 이 문면은 개찰 갈래 **전용**이다(글자가 그 갈래를
 * 말한다). 갈래 일반 이름으로 두면 그 줄이 공고 갈래를 받게 되는 날 조용히 거짓이 된다.
 *
 * 오늘의 공고는 그 자리에서 **아무 줄도 그리지 않는다**(그 화면의 사유는 그 자리의 주석이 든다 —
 * 목록 자체가 「언제 것인가」의 답을 들고 있고, 모르는 것을 신선으로 보이는 쪽이 더 나쁘다).
 * 이 두 화면은 다르다: 결과가 비어 있는 **까닭**이 이 줄이라, 침묵이 곧 「반영이 끝났다」로
 * 읽힌다. 그래서 지침 §3 의 「서비스가 아직 받지 못했다」 틀로 **말한다**.
 */
export const OPENING_FRESHNESS_UNKNOWN_TEXT = '개찰 결과 수집 상태를 확인하지 못했습니다. 잠시 뒤 다시 확인해 주세요';

/**
 * 「그 갈래가 언제 것인가」 한 줄(M17/17C D-9 · 리뷰 §7.4).
 *
 * 싣는 것은 **덮인 마지막 대상일**이고 「마지막으로 돈 시각」이 아니다 — 과거를 되걷는 갈래가
 * 같은 기록을 쓰므로 그 시각은 일일 수집이 멈춘 날에도 방금이 된다(계약의 `lastRunAt` 설명).
 */
export function branchFreshnessTextOf(branch: BranchFreshness): string {
  const name = Object.hasOwn(COLLECTION_BRANCH_LABEL, branch.branch)
    ? COLLECTION_BRANCH_LABEL[branch.branch]
    : `알 수 없는 수집(${branch.branch})`;
  const known = Object.hasOwn(FRESHNESS_VERDICT_LABEL, branch.verdict);
  const label = known ? FRESHNESS_VERDICT_LABEL[branch.verdict] : unknownStateDisplay(branch.verdict).label;
  const line = known ? BRANCH_LINE_BY_VERDICT[branch.verdict] : UNKNOWN_VERDICT_LINE;
  // 대상 이름도 **표에 있을 때만** 쓴다(갈래 이름과 같은 관례) — 모르는 갈래의 대상을 지어내지 않는다.
  const subject = Object.hasOwn(COLLECTION_BRANCH_SUBJECT, branch.branch)
    ? COLLECTION_BRANCH_SUBJECT[branch.branch]
    : null;
  return line({ name, label, day: branch.coveredThrough ?? null, subject });
}

/**
 * 「이 목록이 언제 것인가」(리뷰 §7.4) — 제안 목록은 **조회가 곧 계산**이라 그 목록을 받은
 * 시각이 곧 기준 시각이다.
 *
 * 문면이 **「평가」가 아니다**(수정 r1 · cr M-2). 앞 판은 「내 제안 평가 10:00」이었고, 그 값은
 * 거의 `now()` 라서 운영자는 「내 조건 평가가 10:00 에 돌았다」로 읽었다 — 서버는 바로 그
 * 사실의 원천이 없다고 판단해 시각을 지어내지 않고 사유(`RUN_LEDGER_ABSENT`)를 실었는데, 화면이
 * 그 사유를 보이지 않고 다른 값에 그 라벨을 붙이면 **없는 사실을 말하는 것**이 된다. 알림을
 * 낳는 평가 run 의 계정별 시각은 이 줄이 **대신하지 않는다**.
 */
export function listingAsOfTextOf(suggestions: ComputedListing): string {
  return `이 목록은 ${instantDisplayOf(suggestions.computedAt).text} 기준`;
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
  // 공고 갈래가 **판정 대상이 아닌** 날은 오지 않는다(일일 갈래는 날짜로 잰다). 그래도 표는 판정
  // 전수를 요구하므로 자리를 비우지 않고, 그 날이 오면 「없다」를 단정하지 않는 쪽으로 간다.
  NOT_JUDGED: () => ({
    label: '조건에 맞는 열린 공고가 없습니다',
    why: '이 수집이 최신인지는 날짜로 확인하지 않습니다',
    tone: 'neutral' as const,
  }),
} as const satisfies Record<FreshnessVerdict, (coveredThrough: CoveredThrough) => StateDisplay>;

/**
 * 신선도를 **모를 때**의 빈 제안 문면(수정 r1 · kimi HIGH ⅱ) — 「없다」가 아니라 「확인하지
 * 못했다」다. 어조는 `unjudged` 다: 통과(없음이 사실)로도 미달(수집 사고)로도 읽히면 안 된다.
 */
const UNKNOWN_FRESHNESS_EMPTY: StateDisplay = {
  label: '조건에 맞는 공고를 찾지 못했습니다',
  why: '수집 상태를 확인하지 못해 공고가 없다고 단정하지 않습니다. 잠시 뒤 다시 확인해 주세요',
  tone: 'unjudged',
};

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
  if (state !== 'NO_OPEN_NOTICES') {
    return displayOrUnknown(SUGGESTIONS_RESULT_STATE_DISPLAY, state);
  }
  // **신선도를 모르면 「없다」를 단정하지 않는다**(수정 r1 · kimi HIGH ⅱ). 갈래가 없는 경로는
  // 셋이다: 신선도를 아직 읽는 중 · 읽기가 실패했다 · 응답에 공고 갈래가 없다(배포 비틀림).
  // 앞 판은 그 셋 모두에서 「입찰 가능한 열린 공고가 없습니다」로 돌아갔다 — 수집이 멈춘 계정이
  // 바로 그 문면을 보는 자리이고, 그것이 이 slice 가 고치려던 거짓 진술이다.
  if (noticeBranch === undefined) {
    return UNKNOWN_FRESHNESS_EMPTY;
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
 * 갈래 하나를 고른다 — 없으면 `undefined` 다. 계약이 갈래 전수를 싣지만 **화면은 자기 갈래만**
 * 보고, 없는 응답을 지어내지 않는다(배포 비틀림으로 갈래가 바뀌는 날의 모양이다).
 *
 * **고르는 자리가 하나다**(M18/18B D-2′): 갈래가 둘인데 `find` 를 두 번 적으면 한쪽만 고쳐지는
 * 날이 온다. 내보내는 것은 아래 두 이름뿐이고 이 함수는 그 둘의 몸통이다 — 화면이 갈래 어휘를
 * 인자로 받으면 「아무 갈래나 고르는」 자리가 생긴다.
 */
function branchOf(
  freshness: DataFreshness | undefined,
  branch: BranchFreshness['branch'],
): BranchFreshness | undefined {
  return freshness?.branches.find((one) => one.branch === branch);
}

/** 공고 목록 갈래 — 빈 제안의 뜻을 가르는 자리가 쓴다. */
export function noticeBranchOf(freshness: DataFreshness | undefined): BranchFreshness | undefined {
  return branchOf(freshness, 'NOTICE_LIST');
}

/**
 * 개찰 결과 수집 갈래 — **결과와 입찰함의 한 줄**이 쓴다(M18/18B D-2′).
 *
 * 그 두 화면이 보는 데이터가 개찰 축이라 공고 갈래를 함께 그리지 않는다 — 결과 화면이 답하지
 * 않는 물음에 답하는 자리가 된다.
 */
export function openingBranchOf(freshness: DataFreshness | undefined): BranchFreshness | undefined {
  return branchOf(freshness, 'OPENING_RESULT_LIST');
}
