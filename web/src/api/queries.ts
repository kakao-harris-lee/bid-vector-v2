import type { components, operations } from './generated/operator-api';

import { ApiError } from './apiError';
import { apiClient } from './client';

/**
 * 화면이 부르는 operation 의 **한 자리**(M7/7E-1). 하는 일은 셋이다: 생성 타입 클라이언트를
 * 부르고, 계약 헤더(`X-Total-Count`·`X-Result-State`)를 읽고, 비-2xx 를 [ApiError] 로 올린다.
 *
 * **손으로 적는 미러 층이 아니다**(ADR 0011 D-2) — 경로 문자열은 생성 타입(`paths`)이 검사하고
 * 요청·응답 모양을 다시 선언하지 않는다(전부 `components['schemas'][…]` 를 그대로 내보낸다).
 * 이 자리가 있는 이유는 ⓐ 헤더를 읽는 코드가 화면마다 흩어지지 않게 하고 ⓑ 화면 test 가
 * 네트워크 전역을 건드리지 않고 이 모듈만 바꿔치울 수 있게 하는 것이다.
 *
 * **이 slice 가 부르는 operation 은 계약의 목록 안뿐이다**(scope.md 「화면 B·C 가 쓰는
 * operation」). 목록 밖을 부르려면 이 파일에 줄이 생기므로 diff 에 드러난다.
 */
export type NoticeSummary = components['schemas']['NoticeSummary'];
export type SuggestedNotice = components['schemas']['SuggestedNotice'];
export type BidCase = components['schemas']['BidCase'];
export type BidTimelineEntry = components['schemas']['BidTimelineEntry'];
export type BidPriceRequestResponse = components['schemas']['BidPriceRequestResponse'];
export type BidDraftView = components['schemas']['BidDraftView'];
export type BidRecordView = components['schemas']['BidRecordView'];
export type ActiveBidsSuggestion = components['schemas']['ActiveBidsSuggestion'];
export type SessionResponse = components['schemas']['SessionResponse'];
export type StrategyReadResponse = components['schemas']['StrategyReadResponse'];
export type EditSessionResponse = components['schemas']['EditSessionResponse'];
export type Profile = components['schemas']['Profile'];
export type ConstructionCapacity = components['schemas']['ConstructionCapacity'];
export type OnboardingChecklist = components['schemas']['OnboardingChecklist'];
export type OpeningResultView = components['schemas']['OpeningResultView'];
export type NotificationItem = components['schemas']['NotificationItem'];
export type MarkReadResult = components['schemas']['MarkNotificationReadResponse'];
export type MyBidResults = components['schemas']['MyBidResults'];
export type DataFreshness = components['schemas']['DataFreshness'];
/** 갈래 한 줄은 **응답에서 파생한다** — 따로 적으면 계약과 갈린다. */
export type BranchFreshness = DataFreshness['branches'][number];
/** 건 하나와 집계 하나는 **응답에서 파생한다** — 따로 적으면 계약과 갈린다. */
export type MyBidCase = MyBidResults['cases'][number];
export type MyBidAggregate = MyBidResults['aggregate'];

export type NotificationQuery = NonNullable<operations['listNotifications']['parameters']['query']>;

/**
 * 알림함 한 페이지 — 본문 행과 **두 계약 헤더**다. `Listed` 를 쓰지 않는 이유는 이 operation
 * 에 `X-Result-State` 가 없고 대신 `X-Unread-Count` 가 있기 때문이다(모양이 다른 것을 같은
 * 타입에 밀어 넣으면 없는 헤더를 읽는 자리가 생긴다).
 */
export interface NotificationPage {
  readonly rows: readonly NotificationItem[];
  /** 필터를 지난 전체 건수 — 페이지 길이와 다른 값이다. */
  readonly total: number;
  /** 계정의 안읽음 **전수** — 목록 필터와 무관하다(배지가 읽는 값). */
  readonly unread: number;
}

type NoticesResultState = operations['searchNotices']['responses']['200']['headers']['X-Result-State'];
type SuggestionsResultState = operations['listSuggestions']['responses']['200']['headers']['X-Result-State'];
/**
 * 제안 목록의 **차례** — 어휘의 출처는 생성 타입 **한 자리**다(M18/18C 화면 걸음 · 계약 D-2).
 *
 * 손으로 적은 값의 목록을 둘째 자리에 두지 않는다. 서버가 값을 더하면 이 타입이 넓어지고, 그
 * 값에 이름을 주지 않은 표가 **컴파일에서** 깨진다.
 */
export type SuggestionOrder = NonNullable<NonNullable<operations['listSuggestions']['parameters']['query']>['sort']>;

export type NoticeSearchQuery = NonNullable<operations['searchNotices']['parameters']['query']>;
/** 공고 키 질의 — **생성 타입에서 유도한다**(두 표면이 같은 두 칸을 받는다). */
export type NoticeKeyQuery = NonNullable<operations['readNotice']['parameters']['query']>;

const HTTP_NOT_FOUND = 404;
const HTTP_UNAUTHORIZED = 401;
/** 이 아래는 **계약이 적은 거부**이고, 이 위는 화면이 고칠 수 없는 고장이다. */
const HTTP_SERVER_ERROR = 500;

interface ErrorLike {
  readonly code?: string;
}

function raise(status: number, error: unknown): never {
  const code = typeof error === 'object' && error !== null ? ((error as ErrorLike).code ?? null) : null;
  throw new ApiError(status, code);
}

function requiredData<Data>(result: { readonly data: Data | undefined; readonly error: unknown; readonly response: Response }): Data {
  if (result.data === undefined) {
    raise(result.response.status, result.error);
  }
  return result.data;
}

/**
 * 경로 칸의 건 id — **계약이 `type: string` 으로 선언한다**(`components.parameters.BidCaseId`)
 * 반면 본문의 `BidCase.caseId` 는 int64 다. 공개 인자는 본문 쪽(number)에 맞추고 경로에 넣는
 * 자리에서만 문자열로 적는다 — 호출자가 두 어휘를 알 필요가 없다.
 */
function pathCaseId(caseId: number): string {
  return String(caseId);
}

export interface Listed<Row, State> {
  readonly rows: readonly Row[];
  readonly total: number;
  readonly resultState: State;
}

/**
 * 제안 목록 한 번 — [Listed] 에 **계산 시각**이 더해진다(M17/17C).
 *
 * `Listed` 를 넓히지 않는 이유는 공고 검색이 그 헤더를 갖지 않기 때문이다(없는 헤더를 읽는
 * 자리가 생긴다 — [NotificationPage] 를 따로 둔 것과 같은 판단).
 */
export interface SuggestionListing extends Listed<SuggestedNotice, SuggestionsResultState> {
  /** `X-Computed-At` 원값 — 「몇 분 전」 같은 표시는 화면이 한다. */
  readonly computedAt: string;
}

function headerNumber(response: Response, name: string): number {
  const raw = response.headers.get(name);
  const parsed = raw === null ? Number.NaN : Number.parseInt(raw, 10);
  // 헤더가 없거나 숫자가 아니면 **0 으로 지어내지 않는다** — 계약이 required 로 선언한 값이
  // 없다는 것은 서버가 계약을 어겼다는 뜻이고, 화면이 그것을 덮으면 사라진다.
  if (Number.isNaN(parsed)) {
    throw new ApiError(response.status, 'CONTRACT_HEADER_MISSING');
  }
  return parsed;
}

function headerState<State extends string>(response: Response, name: string): State {
  const raw = response.headers.get(name);
  if (raw === null) {
    throw new ApiError(response.status, 'CONTRACT_HEADER_MISSING');
  }
  return raw as State;
}

/**
 * 로그인 — **무인증으로 열리는 유일한 operation**(계약 선언). 실패의 **모양은 하나**다(계정
 * 부재·불일치·잠금을 가르지 않는다, 7D 규율) — 그래서 401 은 `null` 이고 호출자는 사유를
 * 알 수 없다. 이 자리가 있는 이유는 **화면이 생성 클라이언트를 직접 쥐지 않게** 하는 것이다
 * (v M-3 의 집합 등식).
 */
export async function signIn(loginName: string, passphrase: string): Promise<SessionResponse | null> {
  const { data, error, response } = await apiClient.POST('/api/session', { body: { loginName, passphrase } });
  if (data === undefined) {
    if (response.status === HTTP_UNAUTHORIZED) {
      return null;
    }
    raise(response.status, error);
  }
  return data;
}

/** 가입 거부의 **칸별 사유** — 서버가 코드로 가르고 화면이 그 코드로 문장의 자리를 고른다. */
export type SignUpRefusal =
  | 'loginName'
  | 'passphrase'
  | 'duplicate'
  | 'rateLimited'
  | 'sessionUnavailable'
  | 'unknown';

/** 가입 결과 — 성공이면 세션, 아니면 **어느 칸의 무슨 사유**인가. */
export type SignUpResult =
  | { readonly kind: 'granted'; readonly session: SessionResponse }
  | { readonly kind: 'refused'; readonly refusal: SignUpRefusal };

/**
 * 서버 코드 → 화면 사유. **표 하나**이고 화면이 상태 코드를 해석하지 않는다 — 같은 400 아래
 * 칸이 둘이라, 상태로 가르면 화면이 본문 코드를 다시 읽어야 한다.
 */
const SIGN_UP_REFUSALS: Readonly<Record<string, SignUpRefusal>> = {
  LOGIN_NAME_INVALID: 'loginName',
  PASSPHRASE_INVALID: 'passphrase',
  ACCOUNT_EXISTS: 'duplicate',
  SIGN_UP_RATE_LIMITED: 'rateLimited',
  SIGN_UP_SESSION_UNAVAILABLE: 'sessionUnavailable',
};

/**
 * 열린 가입(M15/15B) — **무인증으로 열리는 둘째 operation**(계약 선언). 성공하면 로그인과 **같은
 * 응답**이라 화면은 따로 로그인하지 않는다.
 *
 * 실패를 `null` 하나로 접지 않는 것이 로그인과 다른 점이다 — 가입 화면은 어느 칸 옆에 문장을 둘지
 * 알아야 하고, 그 규칙(길이·글자·중복)은 공개된 값이다. 표에 없는 코드는 `unknown` 으로 **떨어뜨리고
 * 지어내지 않는다** — 그 자리에서 화면은 일반 문장을 보인다.
 */
export async function signUp(loginName: string, passphrase: string): Promise<SignUpResult> {
  const { data, error, response } = await apiClient.POST('/api/accounts', { body: { loginName, passphrase } });
  if (data === undefined) {
    const code = typeof error === 'object' && error !== null ? ((error as ErrorLike).code ?? null) : null;
    const refusal = code === null ? undefined : SIGN_UP_REFUSALS[code];
    if (refusal === undefined) {
      // 계약 밖 상태(5xx·네트워크 계층 오류)는 **삼키지 않는다** — 화면이 그것을 「형식 오류」로
      // 보이면 운영자가 입력을 고치며 영영 못 들어간다.
      if (response.status >= HTTP_SERVER_ERROR) {
        raise(response.status, error);
      }
      return { kind: 'refused', refusal: 'unknown' };
    }
    return { kind: 'refused', refusal };
  }
  return { kind: 'granted', session: data };
}

/**
 * 지금 내 세션 — **새로고침 뒤 CSRF 값을 다시 받는 자리**다(7A 가 알려진 제한으로 남긴 cr r2 L-1).
 * 값은 메모리에만 있어 새로고침하면 사라지고, 이 읽기가 쥔 쿠키에서 서버가 다시 유도해 준다.
 * 세션이 없으면 404 이고 그때는 `null` 이다 — 화면은 로그인으로 보낸다(값을 지어내지 않는다).
 *
 * 쓰기 미들웨어 안에서 네트워크를 타지 않는 이유: 숨은 호출이 생기면 「어느 요청이 세션을
 * 조회하는가」가 호출자에게 보이지 않는다. 기동 때 한 번 부르는 쪽이 그 자리를 드러낸다.
 */
export async function readSession(): Promise<SessionResponse | null> {
  const { data, error, response } = await apiClient.GET('/api/session');
  if (data === undefined) {
    if (response.status === HTTP_NOT_FOUND) {
      return null;
    }
    raise(response.status, error);
  }
  return data;
}

/**
 * 로그아웃 — **서버 쪽 폐기가 본체**다(계약). 쿠키만 지우면 그 값으로 다시 통하므로 화면이
 * 쿠키를 만지지 않는다(만질 수도 없다 — `HttpOnly`).
 *
 * 응답이 **204 라 본문이 없다**. 그래서 성공을 `data` 로 판정하지 않고 상태로 본다 — 이 모듈의
 * 다른 읽기들이 쓰는 `data === undefined` 규약을 여기 그대로 쓰면 성공이 실패로 읽힌다.
 *
 * 멱등이고 사유를 가르지 않는다(쿠키가 없어도 204). 실패를 **삼키지 않는** 이유는 셸이 그것을
 * 보여야 하기 때문이다 — 폐기되지 않았는데 로그아웃된 것처럼 보이면 운영자가 세션을 남긴 채
 * 떠난다.
 */
export async function signOut(): Promise<void> {
  const { error, response } = await apiClient.DELETE('/api/session');
  if (!response.ok) {
    raise(response.status, error);
  }
}

/**
 * 전체 세션 종료(M17/17E) — **현재 세션도 끊긴다**(계약 D-17E-9). 그래서 호출부는 로그아웃과
 * 같은 정리를 돌려야 한다(`endSessionLocally`).
 *
 * 204 라 성공을 상태로 판정하는 것도, 실패를 **삼키지 않는** 것도 `signOut` 과 같은 사유다 —
 * 폐기되지 않았는데 끊긴 것처럼 보이면 사용자가 살아 있는 세션을 남긴 채 떠난다. 본문을 보내지
 * 않는다(서버가 받지 않는다 — 받을 값이 없다).
 */
export async function revokeAllSessions(): Promise<void> {
  const { error, response } = await apiClient.POST('/api/account/sessions/revoke-all');
  if (!response.ok) {
    raise(response.status, error);
  }
}

/**
 * 비밀번호 변경(M17/17E) — **현재 값을 함께 보낸다**(서버가 재확인을 요구한다). 성공하면 그
 * 계정의 세션이 전부 끊기므로 호출부는 로그아웃과 같은 뒤처리를 한다.
 *
 * 실패를 삼키지 않는 사유는 위와 같다 — 바뀌지 않았는데 바뀐 것처럼 보이면 사용자가 옛 값을
 * 버린다.
 */
export async function changePassphrase(current: string, replacement: string): Promise<void> {
  const { error, response } = await apiClient.POST('/api/account/passphrase', {
    body: { currentPassphrase: current, newPassphrase: replacement },
  });
  if (!response.ok) {
    raise(response.status, error);
  }
}

/**
 * 탈퇴 요청(M17/17E) — 계정을 **닫는다**. 되돌릴 수 없고, 남은 행은 하루 안에 파기된다.
 * 현재 비밀번호를 함께 보내는 것은 서버의 요구다(화면 확인은 방어가 아니다).
 */
export async function requestWithdrawal(passphrase: string): Promise<void> {
  const { error, response } = await apiClient.POST('/api/account/withdrawal', {
    body: { passphrase },
  });
  if (!response.ok) {
    raise(response.status, error);
  }
}

export async function searchNotices(query: NoticeSearchQuery): Promise<Listed<NoticeSummary, NoticesResultState>> {
  const { data, error, response } = await apiClient.GET('/api/notices', { params: { query } });
  return {
    rows: requiredData({ data, error, response }),
    total: headerNumber(response, 'X-Total-Count'),
    resultState: headerState<NoticesResultState>(response, 'X-Result-State'),
  };
}

/**
 * **M17/17C — 계산 시각을 함께 낸다.** 제안 목록은 조회가 곧 계산이라 `X-Computed-At` 이 곧
 * 「내 제안 평가 시각」이다(리뷰 §7.4). 계약이 required 로 선언한 헤더라 없으면 지어내지 않고
 * 던진다 — 다른 두 헤더와 같은 규율이다([headerState]).
 */
export async function listSuggestions(sort?: SuggestionOrder): Promise<SuggestionListing> {
  /*
    **기본일 때의 요청은 앞 판과 같다**(계약 D-3) — 인자를 싣지 않는다. 서버의 기본이 정본이고,
    화면이 같은 값을 다시 적으면 기본을 고르는 자리가 둘이 된다.

    호출부는 이 함수를 **감싸서** 부른다(`() => listSuggestions(order)`). 참조를 그대로 넘기면
    질의 라이브러리의 context 가 첫 인자로 들어와 그 객체가 `sort` 가 된다 — 18C 가 남긴 사실이고,
    그래서 인자 추가와 감싸기가 **같은 커밋**이다.
  */
  const { data, error, response } = await apiClient.GET('/api/suggestions', {
    params: { query: sort === undefined ? {} : { sort } },
  });
  return {
    rows: requiredData({ data, error, response }),
    total: headerNumber(response, 'X-Total-Count'),
    resultState: headerState<SuggestionsResultState>(response, 'X-Result-State'),
    computedAt: headerState(response, 'X-Computed-At'),
  };
}

/** 신선도와 지원 범위(M17/17C) — 질의 인자가 없고 헤더를 읽지 않는다(전부 본문이다). */
export async function readDataFreshness(): Promise<DataFreshness> {
  const { data, error, response } = await apiClient.GET('/api/data-freshness');
  return requiredData({ data, error, response });
}

export async function listBidCases(kind: BidCase['bidKind']): Promise<readonly BidCase[]> {
  const { data, error, response } = await apiClient.GET('/api/bid-cases', { params: { query: { kind } } });
  return requiredData({ data, error, response });
}

/**
 * **뺀 건만** 읽는다(M18/18E 화면 걸음 D-11).
 *
 * 위의 기본 읽기는 **입찰함 안의 건 전부**이고 뺀 건은 그 밖이라 서지 않는다(서버가 그렇게 둔다 —
 * 「자기 기록이므로 숨기지 않는다」가 그 다음 문장이고, 그래서 상태를 **명시로** 고르면 낸다).
 *
 * 쓰는 자리는 **하나**다: 공고의 워크시트가 기본 읽기에서 그 건을 못 찾았을 때. 담은 건의
 * 워크시트에는 이 질의가 돌지 않는다(비용 0). 상태를 인자로 열지 않은 것은 이 slice 가 여는
 * 축이 그 하나뿐이기 때문이다 — 전수를 여는 것은 그 축을 쓰는 slice 의 일이다.
 */
export async function listRemovedBidCases(kind: BidCase['bidKind']): Promise<readonly BidCase[]> {
  const { data, error, response } = await apiClient.GET('/api/bid-cases', {
    params: { query: { kind, state: 'REMOVED_FROM_BID_BOX' } },
  });
  return requiredData({ data, error, response });
}

export async function addBidCase(body: components['schemas']['AddBidCaseRequest']): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases', { body });
  return requiredData({ data, error, response });
}

export async function requestBidPrice(
  body: components['schemas']['BidPriceRequestBody'],
): Promise<BidPriceRequestResponse> {
  const { data, error, response } = await apiClient.POST('/api/bid-price-requests', { body });
  return requiredData({ data, error, response });
}

/**
 * 공고 **단건**(M17/17D ③) — 키로 찾는다. 앞 판은 검색을 `size=100` 으로 부르고 그 결과에서
 * 공고를 **찾아냈고**, 그것은 우연히 같은 페이지에 있기를 바라는 것이었다(공고가 많은 날 실패).
 *
 * 응답은 검색 행과 **같은 타입**이라 화면이 두 형태를 다루지 않는다. 없으면 `null` 이다 —
 * 404 를 예외로 올리면 「아직 수집되지 않은 공고」가 화면 전체의 실패 얼굴이 된다.
 */
export async function readNotice(key: NoticeKeyQuery): Promise<NoticeSummary | null> {
  const { data, error, response } = await apiClient.GET('/api/notices/one', { params: { query: key } });
  if (data === undefined) {
    if (response.status === HTTP_NOT_FOUND) {
      return null;
    }
    raise(response.status, error);
  }
  return data;
}

/**
 * 얼린 평가의 **복원**(M17/17D ①) — 재접속·새로고침 뒤 그때 본 근거를 그대로 받는다. 다시
 * 평가하지 않으므로 그 사이 공고·전략·정책이 바뀌어도 값이 흔들리지 않는다.
 *
 * 아직 평가한 적이 없으면 `null` 이다(404) — 그 사실이 화면의 실패가 아니라 **빈 상태**다.
 */
export async function readLatestBidPrice(key: NoticeKeyQuery): Promise<BidPriceRequestResponse | null> {
  const { data, error, response } = await apiClient.GET('/api/bid-price-requests', { params: { query: key } });
  if (data === undefined) {
    if (response.status === HTTP_NOT_FOUND) {
      return null;
    }
    raise(response.status, error);
  }
  return data;
}

/**
 * 「진행 중 투찰 건수」의 서버 **제안값**(M17/17D ④) — 화면은 이 수를 미리 채우고 운영자가
 * 확인·수정한다(리뷰 §7.5). 보낼 값은 여전히 **화면에 보이는 선언**이다.
 */
export async function suggestActiveBids(): Promise<number> {
  const { data, error, response } = await apiClient.GET('/api/bid-price-requests/active-bids-suggestion');
  return requiredData({ data, error, response }).suggestedActiveBids;
}

/**
 * 담아 둔 **초안**(M17/17D ②) — 제출 폼이 다시 채울 금액·과세 구분이 여기서 온다. 아직 담지
 * 않았거나 남의 건이면 `null` 이다(같은 404 — 존재 여부를 흘리지 않는다).
 */
export async function readBidDraft(caseId: number): Promise<BidDraftView | null> {
  const { data, error, response } = await apiClient.GET('/api/bid-cases/{caseId}/draft', {
    params: { path: { caseId: pathCaseId(caseId) } },
  });
  if (data === undefined) {
    if (response.status === HTTP_NOT_FOUND) {
      return null;
    }
    raise(response.status, error);
  }
  return data;
}

/** 적어 둔 **기록**(M17/17D ②) — 메모·추첨번호·증빙 참조가 여기서 온다. 없으면 `null`. */
export async function readBidRecord(caseId: number): Promise<BidRecordView | null> {
  const { data, error, response } = await apiClient.GET('/api/bid-cases/{caseId}/record', {
    params: { path: { caseId: pathCaseId(caseId) } },
  });
  if (data === undefined) {
    if (response.status === HTTP_NOT_FOUND) {
      return null;
    }
    raise(response.status, error);
  }
  return data;
}

export async function readTimeline(caseId: number): Promise<readonly BidTimelineEntry[]> {
  const { data, error, response } = await apiClient.GET('/api/bid-cases/{caseId}/timeline', {
    params: { path: { caseId: pathCaseId(caseId) } },
  });
  return requiredData({ data, error, response });
}

export async function draftBid(
  caseId: number,
  body: components['schemas']['DraftBidRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/draft', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function recordBid(
  caseId: number,
  body: components['schemas']['RecordBidRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/record', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

/* ── 건을 내려놓는 셋(M13/13D) ────────────────────────────────────────────────
   「나중에」·「다시 보기」·「건너뜀」이 한 축이다. 셋 다 응답이 `BidCase` 하나라 전이 뒤 상태를
   **서버가 준 값으로** 받는다.

   **인자 꼴이 다른 둘과 같다**(`caseId` + 계약 본문) — 입찰함 카드 전용 어휘를 넣지 않았으므로
   워크시트도 같은 호출을 쓴다. 어느 상태에서 이 셋이 열리는지는 계약 전이표가 정하고, 화면이
   든 그 사본은 `scripts/bid-exit-transitions.test.mjs` 가 정본과 등식으로 묶는다. */

/** 나중에 — **리마인드 시각이 필수**다(계약: 「보류」라는 상태가 없다). */
export async function deferCase(
  caseId: number,
  body: components['schemas']['DeferRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/defer', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function resumeCase(caseId: number): Promise<BidCase> {
  // 되돌림 전이는 **본문이 없다**(계약에 requestBody 가 없다) — 빈 object 를 보내면 415·400 이다.
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/resume', {
    params: { path: { caseId: pathCaseId(caseId) } },
  });
  return requiredData({ data, error, response });
}

/**
 * **입찰함에서 빼기**(M18/18E 화면 걸음) — 잘못 담은 건을 치운다. **삭제가 아니다**: 건의 행과
 * 타임라인이 남고 상태가 「뺀 건」이 된다.
 *
 * 본문이 **없다**(계약에 `requestBody` 가 없다 — 사유를 묻지 않는다). 빈 object 를 보내면
 * 415·400 이므로 「다시 보기」와 **같은 꼴**로 부른다.
 *
 * 되돌리는 길은 **담기의 그 문**이다(이 slice 가 새 조작을 만들지 않는다 — 같은 공고를 다시
 * 담으면 서버가 그 건을 되살린다). 그래서 역전이를 직접 부르는 함수가 없다.
 */
export async function removeCaseFromBidBox(caseId: number): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/removal', {
    params: { path: { caseId: pathCaseId(caseId) } },
  });
  return requiredData({ data, error, response });
}

/**
 * 건너뜀 — **유일한 종단**이고 사유가 필수다. 그 사유는 지울 수 없는 타임라인에 남으므로
 * 화면이 빈 값·상한 초과를 **보내기 전에** 거른다(그 판정은 표시 층에 있다).
 */
export async function skipCase(
  caseId: number,
  body: components['schemas']['SkipRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/skip', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

/* ── 화면 D 내 입찰함의 생애주기 전이 넷(M7/7E-2) ──────────────────────────────
   넷 다 응답이 `BidCase` 하나다 — 전이 뒤 상태를 **서버가 준 값으로** 받으므로 화면이
   「이제 이 상태일 것이다」를 지어내지 않는다. 어느 상태에서 어느 전이가 열리는지는 계약
   전이표의 몫이고 화면은 그 표와 같은 모양의 다음 행동 표를 든다. */

export async function awaitOpening(
  caseId: number,
  body: components['schemas']['AwaitOpeningRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/await-opening', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function recordOpening(
  caseId: number,
  body: components['schemas']['RecordOpeningRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/opening', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function enterQualificationReview(
  caseId: number,
  body: components['schemas']['QualificationReviewRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/qualification-review', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function recordOutcome(
  caseId: number,
  body: components['schemas']['RecordOutcomeRequest'],
): Promise<BidCase> {
  const { data, error, response } = await apiClient.POST('/api/bid-cases/{caseId}/outcome', {
    params: { path: { caseId: pathCaseId(caseId) } },
    body,
  });
  return requiredData({ data, error, response });
}

/* ── 설정: 전략과 편집 세션(M7/7E-2) ──────────────────────────────────────────
   전략을 **직접 쓰는 operation 이 계약에 없다** — 모든 쓰기가 편집 세션을 지난다. 그래서
   이 묶음은 「현재 값 읽기 하나 + 세션 여섯」이고, 확인 화면이 보이는 값은 읽기가 준 현재
   전략과 운영자가 방금 적은 값 둘뿐이다(세션 응답에 초안 값이 없다 — 계약 주석). */

export async function readStrategy(): Promise<StrategyReadResponse> {
  const { data, error, response } = await apiClient.GET('/api/strategy');
  return requiredData({ data, error, response });
}

export async function beginEditSession(
  body: components['schemas']['EditSessionBeginRequest'],
): Promise<EditSessionResponse> {
  // 세션 id 는 **서버가 만든다**(계약 C-3) — 화면이 id 를 고르는 자리가 없다.
  const { data, error, response } = await apiClient.POST('/api/strategy/edit-sessions', { body });
  return requiredData({ data, error, response });
}

/**
 * 세션 하나의 지금 상태 — **만료를 서버가 접는다**(계약 D-6A2b-11). 화면이 `expiresAt` 을
 * 지금 시각과 비교해 「만료됐다」고 판정하면 그것은 상태를 클라이언트가 추론하는 것이다
 * (D-7E-4). 그래서 확인 화면으로 돌아오는 자리가 이 읽기를 지난다.
 */
export async function readEditSession(sessionId: string): Promise<EditSessionResponse> {
  const { data, error, response } = await apiClient.GET('/api/strategy/edit-sessions/{sessionId}', {
    params: { path: { sessionId } },
  });
  return requiredData({ data, error, response });
}

export async function provideEditSessionValue(
  sessionId: string,
  body: components['schemas']['EditSessionValueRequest'],
): Promise<EditSessionResponse> {
  const { data, error, response } = await apiClient.POST('/api/strategy/edit-sessions/{sessionId}/value', {
    params: { path: { sessionId } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function confirmEditSession(
  sessionId: string,
  body: components['schemas']['EditSessionConfirmRequest'],
): Promise<EditSessionResponse> {
  const { data, error, response } = await apiClient.POST('/api/strategy/edit-sessions/{sessionId}/confirm', {
    params: { path: { sessionId } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function requestEditSessionEdit(
  sessionId: string,
  body: components['schemas']['EditSessionEditRequest'],
): Promise<EditSessionResponse> {
  const { data, error, response } = await apiClient.POST('/api/strategy/edit-sessions/{sessionId}/edit', {
    params: { path: { sessionId } },
    body,
  });
  return requiredData({ data, error, response });
}

export async function cancelEditSession(
  sessionId: string,
  body: components['schemas']['EditSessionCancelRequest'],
): Promise<EditSessionResponse> {
  const { data, error, response } = await apiClient.POST('/api/strategy/edit-sessions/{sessionId}/cancel', {
    params: { path: { sessionId } },
    body,
  });
  return requiredData({ data, error, response });
}

/* ── 설정: 프로필(M7/7E-2) ────────────────────────────────────────────────────
   자격 사실·사업 정보는 **절 단위 교체**라 응답이 프로필 한 벌이고, 시평액은 행 단위라
   응답이 **다시 읽은 목록**이다(계약). 둘 다 서버가 준 값을 그대로 화면에 싣는다. */

export async function readProfile(): Promise<Profile> {
  const { data, error, response } = await apiClient.GET('/api/profile');
  return requiredData({ data, error, response });
}

export async function replaceQualificationFacts(
  body: components['schemas']['QualificationFactsRequest'],
): Promise<Profile> {
  const { data, error, response } = await apiClient.POST('/api/profile/qualification-facts', { body });
  return requiredData({ data, error, response });
}

export async function replaceBusinessDetails(
  body: components['schemas']['BusinessDetailsRequest'],
): Promise<Profile> {
  const { data, error, response } = await apiClient.POST('/api/profile/business-details', { body });
  return requiredData({ data, error, response });
}

export async function listConstructionCapacities(): Promise<readonly ConstructionCapacity[]> {
  const { data, error, response } = await apiClient.GET('/api/profile/construction-capacities');
  return requiredData({ data, error, response });
}

export async function upsertConstructionCapacity(
  body: components['schemas']['ConstructionCapacityRequest'],
): Promise<readonly ConstructionCapacity[]> {
  const { data, error, response } = await apiClient.POST('/api/profile/construction-capacities', { body });
  return requiredData({ data, error, response });
}

export async function removeConstructionCapacity(
  body: components['schemas']['RemoveConstructionCapacityRequest'],
): Promise<readonly ConstructionCapacity[]> {
  const { data, error, response } = await apiClient.POST('/api/profile/construction-capacities/remove', { body });
  return requiredData({ data, error, response });
}

/**
 * 시작하기 체크리스트(M7/7E-2b) — **항목별 진행 상태를 서버가 판정한다**(7C④-3). 응답은 세
 * 목록이고 「해당 없음」은 그 여집합이다. 화면은 프로필·전략 값에서 완료를 추론하지 않는다.
 */
export async function readOnboardingChecklist(): Promise<OnboardingChecklist> {
  const { data, error, response } = await apiClient.GET('/api/onboarding-checklist');
  return requiredData({ data, error, response });
}

/* ── 화면 E 결과 확인 · 알림함(M7/7E-3a) ──────────────────────────────────────
   넷 다 읽기이거나 읽음 전이다 — E 는 결과 단계 전이를 부르지 않는다(D-7E3a-8). */

/**
 * 공고 하나의 개찰 결과(SET-02 표시 절반). **답은 `state` 가 가르는 아홉 갈래 중 하나**이고
 * 「모른다」도 200 이다 — 공고 부재가 404 가 아니라 `NOTICE_ABSENT` 상태다(계약 D-7C5-9).
 * 그래서 이 자리에 부재 처리가 없다.
 *
 * 번호·차수가 **둘 다 필수**다 — 차수를 기본값으로 접지 않는다.
 */
export async function readOpeningResult(
  noticeNumber: string,
  noticeRound: string,
): Promise<OpeningResultView> {
  const { data, error, response } = await apiClient.GET('/api/opening-results', {
    params: { query: { noticeNumber, noticeRound } },
  });
  return requiredData({ data, error, response });
}

/**
 * 내 입찰 결과 — 건별 대사와 투찰 대비 낙찰률을 **서버가 판정한다**(M7/7E-3b).
 *
 * **건별과 집계가 한 응답**이다(D-7C5B-9). 둘이 다른 요청이면 서로 다른 판정 패스에서 나와
 * 화면이 자기가 띄운 목록과 어긋나는 집계를 보일 수 있다 — 「화면이 목록을 세어 집계를
 * 지어내지 않는다」가 전송 층에서도 깨지지 않게 한 모양이다.
 *
 * **인자가 없다** — 주체는 세션 계정이고 계약에 질의 인자가 없다.
 */
export async function readMyBidResults(): Promise<MyBidResults> {
  const { data, error, response } = await apiClient.GET('/api/bid-results');
  return requiredData({ data, error, response });
}

/**
 * 알림함 한 페이지. **안읽음 전수는 본문이 아니라 헤더에 있다**(D-7E3a-6) — `X-Unread-Count`
 * 는 `unreadOnly` 필터와 무관한 계정 전수라 배지가 목록 필터에 흔들리지 않는다. 본문 행을
 * 세어 배지를 만들면 그 보증이 사라진다(한 페이지만 보고 전체를 말하게 된다).
 *
 * 두 헤더가 없으면 `headerNumber` 가 `CONTRACT_HEADER_MISSING` 으로 올린다 — 0 으로 지어내지
 * 않는다(계약이 required 로 선언한 값이 없다는 것은 서버가 계약을 어겼다는 뜻이다).
 */
export async function listNotifications(query: NotificationQuery = {}): Promise<NotificationPage> {
  const { data, error, response } = await apiClient.GET('/api/notifications', { params: { query } });
  return {
    rows: requiredData({ data, error, response }),
    total: headerNumber(response, 'X-Total-Count'),
    unread: headerNumber(response, 'X-Unread-Count'),
  };
}

/**
 * 항목 하나를 읽음으로. **신원은 종류와 공고 쌍**이다 — 합성 id 가 없다(계약). 멱등이고,
 * 이미 읽었거나 없거나 남의 것이면 `markedCount` 가 0 이다(셋을 가르지 않는다).
 */
export async function markNotificationRead(
  body: components['schemas']['MarkNotificationReadRequest'],
): Promise<MarkReadResult> {
  const { data, error, response } = await apiClient.POST('/api/notifications/read', { body });
  return requiredData({ data, error, response });
}

/** 한 공고 묶음의 **안읽음 전부**를 읽음으로. 단건 경로와 갈라 둔 것이 계약의 모양이다. */
export async function markNoticeNotificationsRead(
  body: components['schemas']['MarkNoticeNotificationsReadRequest'],
): Promise<MarkReadResult> {
  const { data, error, response } = await apiClient.POST('/api/notifications/read-notice', { body });
  return requiredData({ data, error, response });
}
