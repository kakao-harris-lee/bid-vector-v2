import { describe, expect, it } from 'vitest';

import { displayOrUnknown } from './stateDisplay';
import {
  BID_PRICE_MENU_DISPLAY,
  BID_PRICE_MENU_REASON_DISPLAY,
  CONFIDENCE_REASON_DISPLAY,
  CONFIDENCE_STATE_DISPLAY,
  DISCLOSURE_SENTENCE,
  FLOOR_RATE_GROUNDS_DISPLAY,
  FLOOR_SHORTFALL_REASON_DISPLAY,
  FLOOR_SHORTFALL_STATE_DISPLAY,
  INBOX_RECORD_REASON_DISPLAY,
  INBOX_RECORD_STATE_DISPLAY,
  LICENSE_MISSING_DETAIL_DISPLAY,
  LICENSE_UNCERTAIN_REASON_DISPLAY,
  LICENSE_VALIDITY_DISPLAY,
  LICENSE_VERDICT_DISPLAY,
  ML_ANALYSIS_STATE_DISPLAY,
  OUTCOME_DISPLAY,
  UNJUDGED_AXIS_WHY,
  UNJUDGED_AXIS_DISPLAY,
} from './worksheetDisplay';

/**
 * 화면 C 가 소비하는 **계약 enum 전수**가 표에 있는지 잰다(D-7E-4). 계약에 값이 늘면
 * `satisfies Record<Enum, …>` 가 `tsc` 에서 멈추고, 행이 사라지면 아래 키 집합 단언이 RED 다
 * (두 층이 서로의 사각을 덮는다 — `tsc` 는 삭제를, 이 test 는 추가 없는 삭제를 본다).
 *
 * 키 목록을 test 가 다시 적는 것은 의도다 — 표와 test 가 같은 손에서 함께 바뀌어야 한다.
 */
describe('화면 C 상태 표시 표 — 계약 enum 전수', () => {
  it.each([
    ['outcome', OUTCOME_DISPLAY, ['REACHED', 'NOT_REACHED']],
    ['bidPriceMenuState', BID_PRICE_MENU_DISPLAY, ['NOT_COMPUTED']],
    ['bidPriceMenuNotComputedReason', BID_PRICE_MENU_REASON_DISPLAY, ['MENU_PATH_NOT_WIRED']],
    [
      'floorRateGroundsState',
      FLOOR_RATE_GROUNDS_DISPLAY,
      ['USABLE', 'ABSENT', 'IMPLAUSIBLE', 'ORIGIN_NOT_PUBLISHED'],
    ],
    ['floorShortfallState', FLOOR_SHORTFALL_STATE_DISPLAY, ['NOT_COMPUTED']],
    ['floorShortfallNotComputedReason', FLOOR_SHORTFALL_REASON_DISPLAY, ['SHORTFALL_POLICY_NOT_PUBLISHED']],
    [
      'mlAnalysisState',
      ML_ANALYSIS_STATE_DISPLAY,
      ['ANALYZED', 'UNAVAILABLE', 'SIMILARITY_PROJECTION_NOT_READY', 'NOT_REACHED'],
    ],
    ['confidenceState', CONFIDENCE_STATE_DISPLAY, ['NOT_AVAILABLE']],
    [
      'confidenceNotAvailableReason',
      CONFIDENCE_REASON_DISPLAY,
      ['ML_SCORE_NOT_PROVIDED', 'ML_UNAVAILABLE', 'SIMILARITY_PROJECTION_NOT_READY', 'EVALUATION_NOT_REACHED_ML_STAGE'],
    ],
    ['licenseVerdict', LICENSE_VERDICT_DISPLAY, ['ELIGIBLE', 'INELIGIBLE', 'UNCERTAIN']],
    [
      'licenseUncertainReason',
      LICENSE_UNCERTAIN_REASON_DISPLAY,
      [
        'REQUIREMENT_DATA_ABSENT',
        'REQUIREMENT_UNPARSABLE',
        'OPERATOR_LICENSES_NOT_DECLARED',
        'COLLECTION_FAILED',
        'PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED',
      ],
    ],
    [
      'licenseMissingDetailState',
      LICENSE_MISSING_DETAIL_DISPLAY,
      ['NOT_APPLICABLE', 'SINGLE_GROUP', 'MULTIPLE_GROUPS_NOT_FLATTENED'],
    ],
    ['licenseValidity', LICENSE_VALIDITY_DISPLAY, ['NOT_VERIFIED']],
    [
      'unjudgedAxes',
      UNJUDGED_AXIS_DISPLAY,
      ['QUAL_08_REGION', 'QUAL_10_PERFORMANCE', 'QUAL_11_CONSTRUCTION_CAPACITY'],
    ],
    [
      'inboxRecordState',
      INBOX_RECORD_STATE_DISPLAY,
      ['RECORDED_NEW', 'RECORDED_UPDATED', 'NOT_RECORDED'],
    ],
    [
      'inboxRecordNotRecordedReason',
      INBOX_RECORD_REASON_DISPLAY,
      ['NO_ACCOUNT_SUBJECT', 'INBOX_WRITE_FAILED'],
    ],
    [
      'disclosures',
      DISCLOSURE_SENTENCE,
      [
        'YEGA_DRAWN_PRIVATELY',
        'NOT_AUTO_SUBMITTED',
        'STATUTORY_FLOOR_RATE_NOT_INTERPRETED',
        'PRICE_FITNESS_IS_NOT_PROBABILITY',
      ],
    ],
  ])('%s 의 표 키 집합은 계약 enum 과 같다', (_axis, table, expected) => {
    expect(Object.keys(table).sort()).toStrictEqual([...expected].sort());
  });
});

/** G2 13 행 — 각 행이 요구하는 **문면 자체**를 잠근다(추적표가 「표시된다」로 닫는 것이 이것이다). */
describe('화면 C 의 G2 13 행 문면', () => {
  it('DEC-05 · DEC-02 — 3안 자리는 「아직 산출 안 함」이고 숫자가 없다', () => {
    const slot = displayOrUnknown(BID_PRICE_MENU_DISPLAY, 'NOT_COMPUTED');

    expect(slot.label).toBe('아직 산출 안 함');
    expect(slot.label).not.toMatch(/\d/);
    expect(displayOrUnknown(BID_PRICE_MENU_REASON_DISPLAY, 'MENU_PATH_NOT_WIRED').label).not.toMatch(/\d/);
  });

  /**
   * DEC-10(7C②-b) — 근거가 되지 못하는 사유 **셋이 서로 다른 문면**이다. 한 문구로 접으면
   * 운영자가 원문 품질(개연 범위 밖)과 출처 문제(게시값 아님)와 부재를 구별할 수 없다.
   * 개연 범위 밖 행은 **숫자를 싣지 않는다** — 계약도 그 값을 근거 칸에 싣지 않는다.
   */
  it('DEC-10 — 근거 불가 사유 셋이 다른 문면이고 개연 범위 밖 행에 숫자가 없다', () => {
    const implausible = displayOrUnknown(FLOOR_RATE_GROUNDS_DISPLAY, 'IMPLAUSIBLE');

    expect(implausible.label).toContain('개연 범위 밖');
    expect(implausible.label).not.toMatch(/\d/);
    expect(implausible.why).not.toMatch(/\d/);
    expect(implausible.tone).toBe('absent');

    const faces = (['ABSENT', 'IMPLAUSIBLE', 'ORIGIN_NOT_PUBLISHED'] as const).map(
      (state) => displayOrUnknown(FLOOR_RATE_GROUNDS_DISPLAY, state).label,
    );
    expect(new Set(faces).size).toBe(faces.length);
  });

  it('DEC-03 — 법정 하한율 미해석 고지 문장이 있다', () => {
    expect(DISCLOSURE_SENTENCE.STATUTORY_FLOOR_RATE_NOT_INTERPRETED.label).toContain('법정 하한율');
    expect(DISCLOSURE_SENTENCE.STATUTORY_FLOOR_RATE_NOT_INTERPRETED.label).toContain('해석하지 않');
  });

  it('DEC-10 — 게시 하한율의 「없다」와 「게시값이 아니다」가 다른 문면이다', () => {
    const absent = displayOrUnknown(FLOOR_RATE_GROUNDS_DISPLAY, 'ABSENT');
    const notPublished = displayOrUnknown(FLOOR_RATE_GROUNDS_DISPLAY, 'ORIGIN_NOT_PUBLISHED');

    expect(absent.label).not.toBe(notPublished.label);
    expect(displayOrUnknown(FLOOR_RATE_GROUNDS_DISPLAY, 'USABLE').tone).toBe('neutral');
  });

  it('QUAL-02 — 면허 유효기간은 「미검증」으로 표시된다(통과로 읽히지 않는다)', () => {
    const validity = displayOrUnknown(LICENSE_VALIDITY_DISPLAY, 'NOT_VERIFIED');

    expect(validity.label).toContain('미검증');
    expect(validity.tone).toBe('unjudged');
  });

  /**
   * **M18/18A D-3 — 「아직 확인 전」이 아니라 「아직 지원하지 않습니다」다.** 이 셋은 확인하려다
   * 보류된 것이 아니고, 곧 풀릴 듯한 말과 물음표 표지가 그 기대를 만들었다(지침 §3).
   *
   * 기대값을 **사전에서** 가져온다(D-7) — 폴백을 두지 않으므로 설명이 사라지면 붉어진다.
   */
  it('QUAL-08 · QUAL-11 — 지역·시평액이 「아직 지원하지 않습니다」의 틀을 쓴다', () => {
    expect(displayOrUnknown(UNJUDGED_AXIS_DISPLAY, 'QUAL_08_REGION').label).toBe('지역');
    expect(displayOrUnknown(UNJUDGED_AXIS_DISPLAY, 'QUAL_11_CONSTRUCTION_CAPACITY').label).toBe('시평액');
    expect(UNJUDGED_AXIS_WHY).toContain('아직 지원하지 않습니다');
    expect(UNJUDGED_AXIS_WHY).toContain('공고문에서 직접 확인');
    for (const [axis, display] of Object.entries(UNJUDGED_AXIS_DISPLAY)) {
      expect(display.tone, axis).toBe('unjudged');
      expect(display.why, axis).toBe(UNJUDGED_AXIS_WHY);
      // 물음표 표지는 **확인하려다 보류된 것**에만 쓴다 — 이 셋은 그것이 아니다.
      expect(display.label, axis).not.toContain('?');
      expect(display.why, axis).not.toContain('확인 전');
    }
  });

  it('COL-04 — 「요건 없음」과 「수집 실패」가 다른 문면이다', () => {
    const absent = displayOrUnknown(LICENSE_UNCERTAIN_REASON_DISPLAY, 'REQUIREMENT_DATA_ABSENT');
    const failed = displayOrUnknown(LICENSE_UNCERTAIN_REASON_DISPLAY, 'COLLECTION_FAILED');

    expect(absent.label).not.toBe(failed.label);
    expect(failed.label).toContain('수집');
  });

  it('QUAL-01 — 판정 불가는 미달이 아니다', () => {
    expect(displayOrUnknown(LICENSE_VERDICT_DISPLAY, 'UNCERTAIN').tone).toBe('unjudged');
    expect(displayOrUnknown(LICENSE_VERDICT_DISPLAY, 'INELIGIBLE').tone).toBe('bad');
  });

  it('DEC-04 — 하한 미달 빈도는 「재지 못함」이고 표본 수를 적지 않는다', () => {
    expect(displayOrUnknown(FLOOR_SHORTFALL_STATE_DISPLAY, 'NOT_COMPUTED').label).not.toMatch(/\d/);
    expect(displayOrUnknown(FLOOR_SHORTFALL_REASON_DISPLAY, 'SHORTFALL_POLICY_NOT_PUBLISHED').label).not.toMatch(/\d/);
  });

  it('ML-03 — 신뢰도는 「없음」이고 확률 어휘를 쓰지 않는다', () => {
    expect(displayOrUnknown(CONFIDENCE_STATE_DISPLAY, 'NOT_AVAILABLE').label).not.toContain('확률');
    expect(DISCLOSURE_SENTENCE.PRICE_FITNESS_IS_NOT_PROBABILITY.label).toContain('확률');
  });

  it('R-4 — 적힘과 갱신을 가르고, 적지 않은 사유는 처방을 말한다', () => {
    // 「처음 적혔다」와 「갱신했다」가 같은 문구면 중복 억제가 작동한 사실이 화면에서 사라진다.
    expect(displayOrUnknown(INBOX_RECORD_STATE_DISPLAY, 'RECORDED_NEW').label).not.toBe(
      displayOrUnknown(INBOX_RECORD_STATE_DISPLAY, 'RECORDED_UPDATED').label,
    );
    expect(displayOrUnknown(INBOX_RECORD_STATE_DISPLAY, 'RECORDED_UPDATED').label).toContain('갱신');
    // 사유 둘은 처방이 다르다 — 운영자가 무엇을 해야 하는지 문구가 말한다.
    expect(displayOrUnknown(INBOX_RECORD_REASON_DISPLAY, 'NO_ACCOUNT_SUBJECT').label).toContain('세션');
    expect(displayOrUnknown(INBOX_RECORD_REASON_DISPLAY, 'INBOX_WRITE_FAILED').label).toContain('평가 결과');
  });
});
