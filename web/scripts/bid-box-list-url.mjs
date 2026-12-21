// **「입찰함 안의 건 목록」 응답을 가리는 술어**(M19 후속 — 여정의 기다림 경합 · 계약 D-1 · D-2).
//
// 왜 필요한가: 건 목록 operation 은 읽기가 **둘**이다. 입찰함 **안**의 건(질의에 상태가 없다)과
// **뺀 건**(질의가 상태를 명시로 고른다 — 공고의 워크시트가 기본 읽기에서 그 건을 못 찾았을 때
// 낸다). 여정의 기다림이 「`/api/bid-cases?` 를 담은 200 GET」으로 짜여 있어 그 둘을 가르지
// 못했고, 워크시트를 지난 직후 입찰함을 여는 여정에서 **뺀 건 목록의 응답이 먼저 잡혔다** — 되살린
// 뒤라 그 목록이 비어 있어 여정은 「담은 건이 입찰함에 없다」로 졌다(main `ddafd9a8e` 의 `check`
// job · 같은 커밋의 `web` job 은 통과 — 커밋이 아니라 경합이다).
//
// **주소를 풀어서 본다**(D-2). 글자 포함(`includes`)으로 묻지 않는 까닭이 둘이다: ⓐ 질의 키의
// 차례나 다른 키가 바뀌면 같은 주소가 다른 답을 받는다 ⓑ `/api/bid-cases/{caseId}/…` 같은 **하위
// 경로**가 같은 조각을 담는다. 경로는 **같은가**로, 상태는 **키가 있는가**로 묻는다.
//
// **상태 값의 글자를 적지 않는다**(D-2). 「어느 상태를 고르는가」가 아니라 「고르는가」만 보므로,
// 상태를 고르는 읽기가 늘어도 이 술어는 그대로 선다.
//
// 이 모듈이 **순수**한 것이 증인의 전제다 — 주소 문자열 하나로 답이 정해지므로 브라우저도 서버도
// 없이 `scripts/bid-box-list-url.test.mjs` 가 세 꼴에서 답이 갈리는 것을 잰다.

/** 건 목록 operation 의 경로 — 계약의 그 경로 그대로다(`GET /api/bid-cases`). */
export const BID_CASES_PATH = '/api/bid-cases';

/** 상태를 **고르는** 질의 키. 값이 아니라 키의 유무만 본다. */
export const CASE_STATE_QUERY_KEY = 'state';

/**
 * 입찰함 **안**의 건 목록 주소인가.
 *
 * 상대 주소도 받는다(기준은 쓰이지 않는 자리 표시다) — 증인이 경로만으로 꼴을 적을 수 있게 한다.
 *
 * @param {string} url
 * @returns {boolean}
 */
export function isBidBoxListUrl(url) {
  const parsed = new URL(url, 'http://127.0.0.1');
  return parsed.pathname === BID_CASES_PATH && !parsed.searchParams.has(CASE_STATE_QUERY_KEY);
}
