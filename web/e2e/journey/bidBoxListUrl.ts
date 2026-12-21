import type { operations, paths } from '../../src/api/generated/operator-api';

// **「입찰함 안의 건 목록 읽기」를 가리는 술어**(M19 후속 — 여정의 기다림 경합 · 계약 D-1 · D-2).
//
// 왜 필요한가: 건 목록 operation 은 읽기가 **둘**이다. 입찰함 **안**의 건(질의에 상태가 없다)과
// **뺀 건**(질의가 상태를 명시로 고른다 — 공고의 워크시트가 기본 읽기에서 그 건을 못 찾았을 때
// 낸다). 여정의 기다림이 「`/api/bid-cases?` 를 담은 200 GET」으로 짜여 있어 그 둘을 가르지
// 못했고, 워크시트를 지난 직후 입찰함을 여는 여정에서 **뺀 건 목록의 응답이 먼저 잡혔다** — 되살린
// 뒤라 그 목록이 비어 있어 여정은 「담은 건이 입찰함에 없다」로 졌다(main `ddafd9a8e` 의 `check`
// job · 같은 커밋의 `web` job 은 통과 — 커밋이 아니라 경합이다).
//
// **앞 판이 열어 둔 축은 상태 키 하나였다**(cr M-1 — 앞 판 술어를 꼴마다 직접 돌려 실측했다).
// 글자 포함은 질의 키의 **차례와 추가 키에는 흔들리지 않았고**(두 판의 답이 같다), 하위 경로
// (`/api/bid-cases/{caseId}/…`)와 접두를 공유하는 경로는 리터럴에 붙은 `?` 가 **이미 닫고
// 있었다**. 경로를 **같은가**로 묻는 것은 그 닫힘을 **구조로 옮겨 두는** 몫이다 — 하위 경로와
// 접두 공유 경로가 리터럴의 우연이 아니라 한 술어 안에서 닫힌다. 두 판의 답이 **갈리는** 꼴은
// 상태 키 말고 하나 더 있다: **질의가 없는** `/api/bid-cases`(앞 판은 거짓 · 이 판은 참)다 —
// 주소 축은 그것을 참으로 **두고**, 가르는 일은 아래 [isBidBoxListRead] 의 GET 조건이 한다.
//
// **상태 값의 글자를 적지 않는다**(D-2). 「어느 상태를 고르는가」가 아니라 「고르는가」만 보므로,
// 상태를 고르는 읽기가 늘어도 이 술어는 그대로 선다.
//
// 이 모듈이 **순수**한 것이 증인의 전제다 — Playwright 를 들이지 않고 값 셋(메서드 · 상태 코드 ·
// 주소)만 받으므로 브라우저도 서버도 없이 `e2e/harness/bid-box-list-url.test.mjs` 가 꼴마다 답을
// 잰다. 여정 쪽 접합은 `shared.ts` 의 `isBidBoxListResponse` 한 줄이다.

/**
 * 건 목록 operation 의 경로. `satisfies keyof paths` 가 **생성 타입에 묶는다** — 서버의 경로가
 * 바뀌면 `typecheck` 가 이 줄에서 붉는다(cr M-2 · verifier F-1 의 「그 값이 wire 에 닿는가」 축).
 */
const BID_CASES_PATH = '/api/bid-cases' satisfies keyof paths;

/**
 * 상태를 **고르는** 질의 키. 값이 아니라 키의 유무만 본다.
 *
 * `satisfies keyof …['query']` 가 그 이름을 **계약의 질의 인자에 묶는다**: 서버가 이 키를 다른
 * 이름으로 바꾸면 여기서 컴파일이 멈춘다. 앞 판은 이 이름이 글자로만 서 있어, 어긋나면 술어가
 * 조용히 앞 판의 거동으로 되돌아갔다(단위도 여정도 초록인 채 — verifier F-1 의 실측).
 */
const CASE_STATE_QUERY_KEY = 'state' satisfies keyof operations['listBidCases']['parameters']['query'];

/**
 * 이 술어가 보는 읽기의 꼴 — 값 셋이 전부다(Playwright 의 `Response` 를 알지 않는다).
 *
 * **수출하지 않는다**(cr r2 N-3): 부르는 두 자리(`shared.ts` 의 접합 · 단위 증인)는 객체 리터럴을
 * 넘기므로 구조 타이핑으로 족하고 이름이 필요 없다. 이름은 아래 서명의 가독을 위해서만 둔다.
 */
interface BidCaseRead {
  readonly method: string;
  readonly status: number;
  readonly url: string;
}

/**
 * 입찰함 **안**의 건 목록 주소인가.
 *
 * 상대 주소도 받는다 — 기준의 **origin 은 답에 들어가지 않는다**(다른 origin 의 같은 경로도
 * 참이다). 보는 것은 경로와 질의뿐이다.
 */
export function isBidBoxListUrl(url: string): boolean {
  const parsed = new URL(url, 'http://127.0.0.1');
  return parsed.pathname === BID_CASES_PATH && !parsed.searchParams.has(CASE_STATE_QUERY_KEY);
}

/**
 * **입찰함 안의 건 목록을 낸 읽기인가** — 주소에 더해 읽기의 꼴(GET · 200)까지 본다.
 *
 * 꼴을 이 모듈로 내린 까닭(verifier F-2): 주소 술어는 **질의가 없는** `/api/bid-cases` 도 참으로
 * 두므로, 같은 경로로 가는 **담기 POST** 를 가르는 것이 이제 GET 조건 하나다(앞 판에서는 리터럴의
 * `?` 가 그 일을 겹쳐 했다). 꼴이 `shared.ts` 에만 있으면 그 조건에 증인이 없다 — 여기 두면
 * 단위 증인이 POST 와 200 아닌 응답을 함께 잰다.
 */
export function isBidBoxListRead(read: BidCaseRead): boolean {
  return read.method === 'GET' && read.status === 200 && isBidBoxListUrl(read.url);
}
