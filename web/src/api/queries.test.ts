import { afterEach, describe, expect, it } from 'vitest';

import { SUGGESTION_ORDER_DEFAULT } from '../display/noticeDisplay';
import { apiClient } from './client';
import { listSuggestions } from './queries';

/**
 * **고른 차례가 요청에 실리는 자리**(M18/18C 화면 걸음 · 계약 D-16 · verifier V-3).
 *
 * 화면 쪽 test 는 그 함수를 이중체로 바꿔 놓고 「무엇으로 불렸는가」만 본다 — 그래서 **그 인자가
 * 실제로 질의 문자열이 되는지**는 아무 데서도 재지 않았다(그 함수가 인자를 버려도 전건이 초록).
 * 이 자리는 그 한 구간을 잰다: 인자 → `GET /api/suggestions` 의 질의 문자열.
 *
 * 응답의 몸은 이 단언의 관심이 아니므로 최소로 돌려준다 — 보는 것은 **나간 주소**다.
 */
const EMPTY_LISTING = {
  'X-Total-Count': '0',
  'X-Result-State': 'MATCHED',
  'X-Computed-At': '2026-12-16T00:00:00Z',
};

let middleware: Parameters<typeof apiClient.use>[0] | null = null;

function recordRequests(): { readonly urls: string[] } {
  const urls: string[] = [];
  /*
    **질의 라이브러리의 미들웨어로 가로챈다** — 전역 `fetch` 를 바꿔도 소용이 없다. 그 클라이언트는
    만들어질 때 `fetch` 를 쥐고, 이 모듈이 import 되는 순간 이미 만들어져 있다(그렇게 해 보고
    404 를 받았다). 미들웨어는 그 클라이언트가 **요청을 보내기 직전**에 서므로 나간 주소를 그대로
    볼 수 있고, 응답을 대신 돌려주어 바깥으로 나가지 않는다.
  */
  middleware = {
    onRequest({ request }: { readonly request: Request }) {
      urls.push(request.url);
      return new Response('[]', { status: 200, headers: EMPTY_LISTING });
    },
  };
  apiClient.use(middleware);
  return { urls };
}

afterEach(() => {
  if (middleware !== null) {
    apiClient.eject(middleware);
    middleware = null;
  }
});

describe('제안 목록의 차례가 요청에 실린다 (D-16)', () => {
  it('고른 값이 질의 문자열의 그 칸이 된다', async () => {
    const stub = recordRequests();

    await listSuggestions('BASE_AMOUNT_DESC');

    expect(stub.urls).toHaveLength(1);
    expect(new URL(stub.urls[0]!, 'http://localhost').searchParams.get('sort')).toBe('BASE_AMOUNT_DESC');
  });

  /**
   * **기본이면 싣지 않는다**(계약 D-3) — 서버의 기본이 정본이고, 화면이 같은 값을 다시 적으면
   * 기본을 고르는 자리가 둘이 된다. 「인자가 없다」를 `null` 로 못박는다(빈 글자가 아니다).
   */
  it('고르지 않으면 그 칸이 아예 없다', async () => {
    const stub = recordRequests();

    await listSuggestions();

    // **비공허 가드가 먼저다**(형제 단언과 같은 줄): 배열이 비면 `new URL(undefined, …)` 가
    // `…/undefined` 로 풀려 `has('sort')` 가 거짓이 되고 **요청이 안 나갔는데 초록**이 된다.
    expect(stub.urls).toHaveLength(1);
    expect(new URL(stub.urls[0]!, 'http://localhost').searchParams.has('sort')).toBe(false);
  });

  /**
   * **화면의 기본이 서버 계약의 기본과 같은 값이다**(계약 D-14 · verifier V-7).
   *
   * 표의 **차례**에 기대는 간접 잠금(첫 키가 기본이다)만 두면, 표의 줄을 옮기는 것만으로 기본이
   * 조용히 바뀐다. 그 이름을 여기서 못박는다 — 서버의 그 열거가 바뀌면 이 자리가 먼저 말한다.
   */
  it('화면의 기본이 그 이름이다', () => {
    expect(SUGGESTION_ORDER_DEFAULT).toBe('DEADLINE_SOON');
  });
});
