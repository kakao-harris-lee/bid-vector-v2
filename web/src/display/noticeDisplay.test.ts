import { describe, expect, it } from 'vitest';

import { absenceTextOf } from './absence';
import {
  NOTICES_RESULT_STATE_DISPLAY,
  NOTICE_STATUS_DISPLAY,
  SUGGESTIONS_RESULT_STATE_DISPLAY,
  SEARCH_LICENSE_NOT_JUDGED_TEXT,
  SUGGESTIONS_ORDER_TEXT,
  SUGGESTION_LICENSE_UNCERTAIN_REASON_DISPLAY,
  SUGGESTION_LICENSE_VERDICT_DISPLAY,
  amountDisplayOf,
  commonUnjudgedAxesOf,
  noticeStatusDisplayOf,
  unjudgedAxesBeyond,
} from './noticeDisplay';
import { displayOrUnknown } from './stateDisplay';
import {
  LICENSE_UNCERTAIN_REASON_DISPLAY,
  LICENSE_VERDICT_DISPLAY,
} from './worksheetDisplay';

describe('화면 B 상태 표시 표 — 계약 enum 전수', () => {
  it('공고 검색의 빈 결과 두 뜻이 다른 문면이다', () => {
    expect(Object.keys(NOTICES_RESULT_STATE_DISPLAY).sort()).toStrictEqual(
      ['MATCHED', 'NOTHING_COLLECTED', 'NO_MATCH'].sort(),
    );
    expect(displayOrUnknown(NOTICES_RESULT_STATE_DISPLAY, 'NOTHING_COLLECTED').label).not.toBe(
      displayOrUnknown(NOTICES_RESULT_STATE_DISPLAY, 'NO_MATCH').label,
    );
  });

  /** D-7E-9 — 제안 목록의 「감시 조건 미설정」은 **API 상태**이고 화면이 추론하지 않는다. */
  it('제안 목록의 네 상태가 전부 표에 있다', () => {
    expect(Object.keys(SUGGESTIONS_RESULT_STATE_DISPLAY).sort()).toStrictEqual(
      ['MATCHED', 'NO_OPEN_NOTICES', 'WATCH_NOT_CONFIGURED', 'NO_MATCH'].sort(),
    );
    expect(displayOrUnknown(SUGGESTIONS_RESULT_STATE_DISPLAY, 'WATCH_NOT_CONFIGURED').label).toContain('감시 조건');
  });

  /**
   * **M18/18A D-10 — 표가 하나다.** 앞 판은 제안 쪽에 사본을 두어 같은 알약이 두 화면에서 갈릴
   * 수 있었고, 실제로 갈렸다. 이제 이 자리는 넓은 표(워크시트 응답)를 **제 좁은 키 타입으로**
   * 읽을 뿐이다 — 그래서 런타임 키 집합은 넓은 쪽이고, 좁음은 **타입**이 든다.
   *
   * 읽는 두 값의 거동은 그대로 잠근다: 제안 응답이 실을 수 있는 둘이 표에 있고, 판정 불가가
   * 미달의 어조를 쓰지 않는다.
   */
  it('제안 카드의 면허 판정이 워크시트와 같은 표에서 나온다', () => {
    expect(SUGGESTION_LICENSE_VERDICT_DISPLAY).toBe(LICENSE_VERDICT_DISPLAY);
    expect(SUGGESTION_LICENSE_UNCERTAIN_REASON_DISPLAY).toBe(LICENSE_UNCERTAIN_REASON_DISPLAY);
    for (const verdict of ['ELIGIBLE', 'UNCERTAIN'] as const) {
      expect(Object.hasOwn(SUGGESTION_LICENSE_VERDICT_DISPLAY, verdict), verdict).toBe(true);
    }
    expect(displayOrUnknown(SUGGESTION_LICENSE_VERDICT_DISPLAY, 'UNCERTAIN').tone).toBe('unjudged');
    expect(displayOrUnknown(SUGGESTION_LICENSE_VERDICT_DISPLAY, 'ELIGIBLE').tone).not.toBe('unjudged');
  });

  /**
   * **D-5 · D-16 — 고를 수 없는 자리에 고르는 표지를 두지 않는다.** 이 상수는 차례를 말하는
   * 문장이고, 드롭다운 표지(「▾」)가 붙지 않는다. 화면 쪽 등식은 `TodayNoticesScreen.test` 가 든다.
   */
  it('정렬 안내가 문장이고 드롭다운 표지를 달지 않는다', () => {
    expect(SUGGESTIONS_ORDER_TEXT).toBe('마감이 가까운 공고부터 보입니다');
    expect(SUGGESTIONS_ORDER_TEXT).not.toContain('▾');
  });

  /**
   * **U-3 — 이 목록은 면허 판정을 싣지 않는다.** `NoticeSummary` 에 `licenseVerdict` 칸이 아예
   * 없으므로 「판정 보류」는 사실이 아니었고, 물음표는 곧 풀릴 것처럼 읽혔다(지침 §3).
   */
  it('검색 결과 카드의 자격 문면이 보류라고 말하지 않는다', () => {
    expect(SEARCH_LICENSE_NOT_JUDGED_TEXT).toBe('이 목록은 면허 판정을 싣지 않습니다');
    expect(SEARCH_LICENSE_NOT_JUDGED_TEXT).not.toContain('보류');
    expect(SEARCH_LICENSE_NOT_JUDGED_TEXT).not.toContain('?');
  });
});

/**
 * **공고 상태는 계약이 enum 으로 적지 않는다**(`NoticeSummary.status` 가 `type: string`) —
 * 그래서 이 축만 `tsc` 가 전수를 보장하지 못한다. 알려진 값에는 문면을 주고, **모르는 값은
 * 서버가 준 코드를 그대로** 보인다(문면을 지어내지 않는다). 알려진 제한으로 등재한다.
 */
describe('공고 상태 — 계약이 enum 이 아닌 축', () => {
  it('알려진 값에는 문면이 있다', () => {
    expect(noticeStatusDisplayOf('Open').label).toBe('입찰 중');
    expect(Object.keys(NOTICE_STATUS_DISPLAY)).toContain('Closed');
  });

  /**
   * **상태에 부재 어조를 쓰지 않는다**(M18/18R-1 · 사후 리뷰 M-24). 어조 다섯은 **사실의
   * 종류**를 가르는 축이고 취소는 서버가 준 확정된 상태다 — 부재 어조를 상태에 쓰면 「없음」과
   * 「아직 판정하지 않음」이 「미달」로 읽히지 않게 색을 가른 그 규율이 무너진다.
   *
   * 전수로 센다: 취소 하나만 보면 다음 상태가 같은 길로 들어온다.
   */
  it('상태 표의 어느 값도 부재 어조를 쓰지 않는다', () => {
    const absent = Object.entries(NOTICE_STATUS_DISPLAY).filter(([, display]) => display.tone === 'absent');

    expect(Object.keys(NOTICE_STATUS_DISPLAY).length, '표가 비면 아래가 공허하다').toBeGreaterThan(3);
    expect(absent.map(([status]) => status)).toStrictEqual([]);
  });

  /**
   * v r2 L-8 — 모르는 코드를 **중립 배지**로 내면 아는 라벨처럼 보인다. 미지 상태의 관례를
   * `unknownStateDisplay` 하나로 모았으므로 코드를 싣되 어조가 「아직 판정하지 않음」이다.
   */
  it('모르는 값은 서버가 준 코드를 싣고 미지 어조로 보인다', () => {
    const unknown = noticeStatusDisplayOf('SomeFutureStatus');

    expect(unknown.label).toContain('SomeFutureStatus');
    expect(unknown.tone).toBe('unjudged');
  });
});

/** 「값이 없으면 빈 자리(가짜 기본값 금지)」 — §6.5. 0 원도, 「미정」도 지어내지 않는다. */
describe('기초금액 표시', () => {
  it('금액과 basis·과세·provenance 가 함께 보인다', () => {
    const shown = amountDisplayOf({
      baseAmountWon: 1_200_000_000,
      baseAmountCurrency: 'KRW',
      baseAmountBasis: 'BASE_AMOUNT',
      baseAmountVatTreatment: 'UNKNOWN',
      baseAmountProvenance: 'PUBLISHED',
    });

    expect(shown.present).toBe(true);
    expect(shown.amount).toBe('1,200,000,000원');
    // 부속 세 칸은 **표의 문면**이다(M9 D-3) — 통화는 금액 글자가 이미 들었으므로 여기 없다.
    expect(shown.provenance).toBe('기초금액 · 과세 구분 모름 · 공고 게시값');
    for (const token of ['BASE_AMOUNT', 'UNKNOWN', 'PUBLISHED']) {
      expect(shown.provenance, `${token} 이 화면 문면에 남았다`).not.toContain(token);
    }
  });

  it('금액이 없으면 0 이 아니라 부재 어휘다', () => {
    const shown = amountDisplayOf({
      baseAmountWon: null,
      baseAmountCurrency: null,
      baseAmountBasis: null,
      baseAmountVatTreatment: null,
      baseAmountProvenance: null,
    });

    expect(shown.present).toBe(false);
    expect(shown.amount).toBe(absenceTextOf('notSent'));
    expect(shown.amount).not.toMatch(/0/);
  });
});

// D-day 의 test 는 **`timeDisplay.test.ts` 로 옮겼다**(M9 D-1·D-2) — 판정 함수가 그 모듈로
// 갔으므로 단언도 함께 간다(여기 남기면 두 자리가 같은 주장을 하고 한쪽이 먼저 낡는다).

/**
 * **미판정 축의 교집합·차집합**(M18/18B D-6′).
 *
 * 화면이 「카드마다 같은가」를 **묻지 않는다**: 공통을 머리에, 그 밖을 카드에 두면 전부 같은
 * 오늘과 갈리는 날 모두에서 계약의 두 문장이 참이다. 그 술어를 여기서 잠근다.
 */
describe('미판정 축 — 공통과 그 밖 (D-6′)', () => {
  const row = (axes: readonly string[]) => ({ unjudgedAxes: axes });

  it('전부 같으면 공통이 그 전부다 — 서버가 준 차례 그대로', () => {
    const axes = ['QUAL_08_REGION', 'QUAL_10_PERFORMANCE', 'QUAL_11_CONSTRUCTION_CAPACITY'];

    expect(commonUnjudgedAxesOf([row(axes), row(axes), row(axes)])).toStrictEqual(axes);
  });

  /** **정렬하지 않는다** — 계약이 「선언 순서를 유지한다」고 적은 축을 화면이 흔들지 않는다. */
  it('차례를 다시 정하지 않는다', () => {
    const axes = ['QUAL_11_CONSTRUCTION_CAPACITY', 'QUAL_08_REGION'];

    expect(commonUnjudgedAxesOf([row(axes), row(axes)])).toStrictEqual(axes);
  });

  it('갈리면 공통은 교집합이다', () => {
    expect(
      commonUnjudgedAxesOf([
        row(['QUAL_08_REGION', 'QUAL_10_PERFORMANCE']),
        row(['QUAL_08_REGION', 'QUAL_11_CONSTRUCTION_CAPACITY']),
      ]),
    ).toStrictEqual(['QUAL_08_REGION']);
  });

  it('겹치는 것이 없으면 공통이 비어 있다', () => {
    expect(commonUnjudgedAxesOf([row(['QUAL_08_REGION']), row(['QUAL_10_PERFORMANCE'])])).toStrictEqual([]);
  });

  /**
   * **카드가 없으면 공통도 없다.** 공집합의 교집합을 「전부」로 두면 목록이 빈 자리에서 머리가
   * 축 셋을 말한다 — 그 공고들이 있지도 않다.
   */
  it('카드가 없으면 공통이 비어 있다', () => {
    expect(commonUnjudgedAxesOf([])).toStrictEqual([]);
  });

  it('한 장이면 그 장의 전부가 공통이다', () => {
    expect(commonUnjudgedAxesOf([row(['QUAL_08_REGION'])])).toStrictEqual(['QUAL_08_REGION']);
  });

  it('그 밖의 축은 공통을 뺀 것이고 차례를 지킨다', () => {
    expect(
      unjudgedAxesBeyond(['QUAL_08_REGION'], ['QUAL_11_CONSTRUCTION_CAPACITY', 'QUAL_08_REGION', 'QUAL_10_PERFORMANCE']),
    ).toStrictEqual(['QUAL_11_CONSTRUCTION_CAPACITY', 'QUAL_10_PERFORMANCE']);
  });

  /**
   * **두 자리를 합치면 그 카드의 전수다** — 옮기면서 **잃는 축이 없다**는 것이 이 묶음의 요점이고,
   * 교집합을 한 축이라도 빠뜨리는 변이가 이 자리에서 붉는다.
   */
  it('머리와 카드를 합치면 그 카드가 받은 전수다', () => {
    const rows = [
      row(['QUAL_08_REGION', 'QUAL_10_PERFORMANCE']),
      row(['QUAL_08_REGION', 'QUAL_11_CONSTRUCTION_CAPACITY']),
    ];
    const common = commonUnjudgedAxesOf(rows);

    for (const one of rows) {
      expect([...common, ...unjudgedAxesBeyond(common, one.unjudgedAxes)].sort()).toStrictEqual(
        [...one.unjudgedAxes].sort(),
      );
    }
  });
});
