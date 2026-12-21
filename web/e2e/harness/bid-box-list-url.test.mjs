import { describe, expect, it } from 'vitest';

import { isBidBoxListRead, isBidBoxListUrl } from '../journey/bidBoxListUrl.ts';

/**
 * **여정의 기다림이 가르는 것**(M19 후속 — 계약 D-4 ⓐ). 술어가 값 셋(메서드 · 상태 코드 · 주소)
 * 으로만 판정되므로 브라우저도 서버도 없이 여기서 잰다.
 *
 * 주소는 **축어로** 적는다(cr M-2 · verifier F-1). 모듈이 내보낸 상수로 주소를 지으면 그 상수를
 * 틀리게 바꾸는 변이에서 **기대값이 함께 움직여** 네 칸이 전부 초록이었다 — 재는 것이 「세 꼴에서
 * 답이 갈린다」까지이고 「그 경로·그 키가 **계약의** 것인가」는 비어 있었다. 축어로 적으면 그
 * 변이가 여기서 붉고, 계약 쪽 묶음은 모듈의 `satisfies`(생성 타입)가 컴파일로 든다 — 두 층이다.
 *
 * 꼴은 셋이다: 상태를 고르지 않은 건 목록(입찰함) · 상태를 고른 건 목록(뺀 건) · 건 목록이
 * **아닌** 주소. 그 위에 읽기의 꼴(GET · 200)을 가르는 묶음이 선다.
 */
describe('입찰함 안의 건 목록 주소', () => {
  it('상태를 고르지 않은 건 목록이다 — 질의 키의 차례와 수가 달라도 같은 답이다', () => {
    for (const url of [
      'http://127.0.0.1:4174/api/bid-cases?kind=REAL',
      'http://127.0.0.1:4174/api/bid-cases?kind=PAPER',
      // 차례가 바뀌어도 · 모르는 키가 더 붙어도 같다.
      'http://127.0.0.1:4174/api/bid-cases?page=0&kind=REAL',
      'http://127.0.0.1:4174/api/bid-cases?kind=REAL&page=0',
      // 질의가 아예 없는 꼴도 「상태를 고르지 않았다」이다 — 담기 POST 는 아래 읽기의 꼴이 가른다.
      'http://127.0.0.1:4174/api/bid-cases',
      // 경로만 적은 상대 주소도 같은 답이다(기준의 origin 은 답에 들어가지 않는다).
      '/api/bid-cases?kind=REAL',
    ]) {
      expect(isBidBoxListUrl(url), url).toBe(true);
    }
  });

  it('상태를 **고른** 건 목록은 입찰함이 아니다 — 값이 무엇이든 그렇다', () => {
    // 값의 글자를 술어가 모르는 것이 요점이다: 어느 값이든 「고른 읽기」로 가른다.
    for (const url of [
      'http://127.0.0.1:4174/api/bid-cases?kind=REAL&state=REMOVED_FROM_BID_BOX',
      'http://127.0.0.1:4174/api/bid-cases?kind=REAL&state=WATCHING',
      'http://127.0.0.1:4174/api/bid-cases?kind=REAL&state=SYN-NOT-A-STATE',
      'http://127.0.0.1:4174/api/bid-cases?kind=REAL&state=',
    ]) {
      expect(isBidBoxListUrl(url), url).toBe(false);
    }
    // 차례가 앞이어도 같다.
    expect(isBidBoxListUrl('http://127.0.0.1:4174/api/bid-cases?state=WATCHING&kind=REAL')).toBe(false);
  });

  it('건 목록이 아닌 주소는 그 조각을 담아도 아니다 — 건 하나의 하위 경로가 그 꼴이다', () => {
    for (const url of [
      // **하위 경로** · **접두 공유 경로** — 앞 판에서는 리터럴에 붙은 `?` 가 이 축을 닫고 있었다.
      // 경로를 **같은가**로 물으면 그 닫힘이 리터럴의 우연이 아니라 술어의 성질이 된다.
      'http://127.0.0.1:4174/api/bid-cases/7/timeline?kind=REAL',
      'http://127.0.0.1:4174/api/bid-cases/7/draft',
      'http://127.0.0.1:4174/api/bid-cases/7',
      'http://127.0.0.1:4174/api/bid-cases-summary?kind=REAL',
      // 아예 다른 operation.
      'http://127.0.0.1:4174/api/notices?q=SYN',
      'http://127.0.0.1:4174/api/bid-results?kind=REAL',
    ]) {
      expect(isBidBoxListUrl(url), url).toBe(false);
    }
  });

  /**
   * **세 꼴이 같은 답을 내면 이 열이 공허하다** — 위 셋이 서로 다른 답을 낸다는 것을 한 자리에서
   * 못박는다(갈리지 않는 술어는 어느 꼴에도 붉지 않는다).
   */
  it('세 꼴의 답이 실제로 갈린다', () => {
    const answers = [
      isBidBoxListUrl('http://127.0.0.1:4174/api/bid-cases?kind=REAL'),
      isBidBoxListUrl('http://127.0.0.1:4174/api/bid-cases?kind=REAL&state=REMOVED_FROM_BID_BOX'),
      isBidBoxListUrl('http://127.0.0.1:4174/api/bid-cases/7/timeline'),
    ];

    expect(answers).toStrictEqual([true, false, false]);
  });
});

/**
 * **읽기의 꼴**(verifier F-2). 주소 술어가 질의 없는 `/api/bid-cases` 를 참으로 두므로, 같은
 * 경로로 가는 **담기 POST** 를 가르는 것은 GET 조건 하나다. 200 조건도 같은 자리에서 잰다 —
 * 둘 다 뺐을 때 단위도 여정도 초록이던 자리라, 증인이 없으면 조용히 사라진다.
 */
describe('입찰함 안의 건 목록 읽기의 꼴', () => {
  const LIST_URL = 'http://127.0.0.1:4174/api/bid-cases?kind=REAL';

  it('GET 200 의 그 주소만 참이다', () => {
    expect(isBidBoxListRead({ method: 'GET', status: 200, url: LIST_URL })).toBe(true);
  });

  it('같은 경로의 담기 POST 는 아니다 — 주소 술어가 참으로 두는 그 꼴을 읽기의 꼴이 닫는다', () => {
    // 담기가 실제로 치는 주소에는 질의가 없다(`POST /api/bid-cases`).
    expect(isBidBoxListRead({ method: 'POST', status: 201, url: 'http://127.0.0.1:4174/api/bid-cases' })).toBe(
      false,
    );
    expect(isBidBoxListRead({ method: 'POST', status: 200, url: LIST_URL })).toBe(false);
  });

  it('200 이 아닌 응답은 아니다 — 목록으로 읽을 몸이 아니다', () => {
    for (const status of [204, 304, 400, 401, 404, 500]) {
      expect(isBidBoxListRead({ method: 'GET', status, url: LIST_URL }), `status=${status}`).toBe(false);
    }
  });

  it('상태를 고른 읽기는 꼴이 맞아도 아니다 — 주소 축이 그대로 선다', () => {
    expect(
      isBidBoxListRead({
        method: 'GET',
        status: 200,
        url: 'http://127.0.0.1:4174/api/bid-cases?kind=REAL&state=REMOVED_FROM_BID_BOX',
      }),
    ).toBe(false);
  });
});
