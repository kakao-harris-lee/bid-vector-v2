import { describe, expect, it } from 'vitest';

import { BID_CASES_PATH, CASE_STATE_QUERY_KEY, isBidBoxListUrl } from './bid-box-list-url.mjs';

/**
 * **여정의 기다림이 가르는 것**(M19 후속 — 계약 D-4 ⓐ). 술어가 주소 문자열 하나로 판정되므로
 * 브라우저도 서버도 없이 여기서 잰다.
 *
 * 세 꼴에서 답이 갈려야 이 술어가 뜻을 가진다: 상태를 고르지 않은 건 목록(입찰함) · 상태를 고른
 * 건 목록(뺀 건) · 건 목록이 **아닌** 주소. 셋째에는 **건 하나의 하위 경로**가 든다 — 앞 판의
 * 글자 포함 술어가 그 꼴을 가르지 못하던 축이다.
 */
const ORIGIN = 'http://127.0.0.1:4174';

describe('입찰함 안의 건 목록 주소', () => {
  it('상태를 고르지 않은 건 목록이다 — 질의 키의 차례와 수가 달라도 같은 답이다', () => {
    for (const url of [
      `${ORIGIN}${BID_CASES_PATH}?kind=REAL`,
      `${ORIGIN}${BID_CASES_PATH}?kind=PAPER`,
      // 차례가 바뀌어도 · 모르는 키가 더 붙어도 같다(글자 포함 술어가 흔들리던 축이다).
      `${ORIGIN}${BID_CASES_PATH}?page=0&kind=REAL`,
      `${ORIGIN}${BID_CASES_PATH}?kind=REAL&page=0`,
      // 질의가 아예 없는 꼴도 「상태를 고르지 않았다」이다.
      `${ORIGIN}${BID_CASES_PATH}`,
      // 경로만 적은 상대 주소도 같은 답이다.
      `${BID_CASES_PATH}?kind=REAL`,
    ]) {
      expect(isBidBoxListUrl(url), url).toBe(true);
    }
  });

  it('상태를 **고른** 건 목록은 입찰함이 아니다 — 값이 무엇이든 그렇다', () => {
    // 값의 글자를 술어가 모르는 것이 요점이다: 어느 값이든 「고른 읽기」로 가른다.
    for (const value of ['REMOVED_FROM_BID_BOX', 'WATCHING', 'SYN-NOT-A-STATE', '']) {
      const url = `${ORIGIN}${BID_CASES_PATH}?kind=REAL&${CASE_STATE_QUERY_KEY}=${value}`;

      expect(isBidBoxListUrl(url), url).toBe(false);
    }
    // 차례가 앞이어도 같다.
    expect(isBidBoxListUrl(`${ORIGIN}${BID_CASES_PATH}?${CASE_STATE_QUERY_KEY}=WATCHING&kind=REAL`)).toBe(false);
  });

  it('건 목록이 아닌 주소는 그 조각을 담아도 아니다 — 건 하나의 하위 경로가 그 꼴이다', () => {
    for (const url of [
      // **하위 경로** — 앞 판의 `includes('/api/bid-cases?')` 는 물음표가 붙은 꼴만 봤고,
      // 경로를 **같은가**로 묻지 않아 이 축이 열려 있었다.
      `${ORIGIN}${BID_CASES_PATH}/7/timeline?kind=REAL`,
      `${ORIGIN}${BID_CASES_PATH}/7/draft`,
      `${ORIGIN}${BID_CASES_PATH}/7`,
      // 접두가 같은 다른 경로.
      `${ORIGIN}${BID_CASES_PATH}-summary?kind=REAL`,
      // 아예 다른 operation.
      `${ORIGIN}/api/notices?q=SYN`,
      `${ORIGIN}/api/bid-results?kind=REAL`,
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
      isBidBoxListUrl(`${ORIGIN}${BID_CASES_PATH}?kind=REAL`),
      isBidBoxListUrl(`${ORIGIN}${BID_CASES_PATH}?kind=REAL&${CASE_STATE_QUERY_KEY}=REMOVED_FROM_BID_BOX`),
      isBidBoxListUrl(`${ORIGIN}${BID_CASES_PATH}/7/timeline`),
    ];

    expect(answers).toStrictEqual([true, false, false]);
  });
});
