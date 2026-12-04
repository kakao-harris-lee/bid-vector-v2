import { describe, expect, it } from 'vitest';

import type { BranchFreshness, DataFreshness } from '../api/queries';

import {
  branchFreshnessTextOf,
  COLLECTION_BRANCH_LABEL,
  FRESHNESS_VERDICT_DISPLAY,
  noticeBranchOf,
  suggestionEvaluationTextOf,
  suggestionsEmptyDisplayOf,
} from './freshnessDisplay';
import { SUGGESTIONS_RESULT_STATE_DISPLAY } from './noticeDisplay';

function branchOf(overrides: Partial<BranchFreshness> = {}): BranchFreshness {
  return {
    branch: 'NOTICE_LIST',
    coveredThrough: '2026-12-03',
    lastRunAt: '2026-12-04T00:30:00Z',
    verdict: 'FRESH',
    ...overrides,
  };
}

/**
 * 신선도 표시층(M17/17C) — **서버 판정을 문면으로 옮기는 자리**이고 판정을 다시 하지 않는다.
 *
 * 여기서 잠그는 것: 갈래 한 줄이 **덮인 날짜**를 보인다 · 날짜가 없는 상태를 빈 글자로 접지
 * 않는다 · 빈 제안의 뜻이 **판정으로 갈린다** · 판정 밖의 값이 조용히 옛 문면이 되지 않는다.
 */
describe('수집 신선도 표시', () => {
  it('갈래 한 줄은 이름·판정·덮인 날짜를 싣는다', () => {
    expect(branchFreshnessTextOf(branchOf())).toBe('공고 수집 최신 · 2026-12-03까지');
  });

  /** 날짜가 없는 상태는 **빈 글자가 아니다** — 빈 글자는 「없다」를 말하지 않는다. */
  it('수집 전 갈래는 날짜 자리에 없음을 적는다', () => {
    const text = branchFreshnessTextOf(
      branchOf({ coveredThrough: null, lastRunAt: null, verdict: 'NEVER_COLLECTED' }),
    );

    expect(text).toBe('공고 수집 수집 전 · 없음까지');
    expect(text).not.toContain('null');
  });

  it('개찰 갈래는 자기 이름으로 나온다 — 계약 어휘를 그대로 보이지 않는다', () => {
    const text = branchFreshnessTextOf(branchOf({ branch: 'OPENING_RESULT_LIST' }));

    expect(text).toContain(COLLECTION_BRANCH_LABEL.OPENING_RESULT_LIST);
    expect(text).not.toContain('OPENING_RESULT_LIST');
  });

  /** 판정 전수에 문면이 있다 — 표가 비면 화면이 아무 말도 하지 않는다. */
  it('판정 셋이 서로 다른 어조를 갖는다', () => {
    const tones = Object.values(FRESHNESS_VERDICT_DISPLAY).map((one) => one.tone);

    expect(new Set(tones).size).toBe(tones.length);
  });

  it('제안 평가 시각은 원값이 아니라 읽을 수 있는 시각이다', () => {
    const text = suggestionEvaluationTextOf({ computedAt: '2026-12-04T01:00:00Z' });

    expect(text).toContain('2026-12-04 10:00');
    expect(text).not.toContain('T01:00:00Z');
  });

  describe('빈 제안의 뜻', () => {
    it('감시 조건 미설정은 신선도와 무관하다 — 수집이 멈춰도 같은 답이다', () => {
      const stale = suggestionsEmptyDisplayOf('WATCH_NOT_CONFIGURED', branchOf({ verdict: 'STALE' }));

      expect(stale).toStrictEqual(SUGGESTIONS_RESULT_STATE_DISPLAY.WATCH_NOT_CONFIGURED);
    });

    it('신선하면 열린 공고 없음의 문면이 그대로다', () => {
      expect(suggestionsEmptyDisplayOf('NO_OPEN_NOTICES', branchOf())).toStrictEqual(
        SUGGESTIONS_RESULT_STATE_DISPLAY.NO_OPEN_NOTICES,
      );
    });

    it('수집 전과 지연은 서로 다른 답이고 둘 다 조건 탓이 아니라고 말한다', () => {
      const never = suggestionsEmptyDisplayOf(
        'NO_OPEN_NOTICES',
        branchOf({ coveredThrough: null, lastRunAt: null, verdict: 'NEVER_COLLECTED' }),
      );
      const stale = suggestionsEmptyDisplayOf(
        'NO_OPEN_NOTICES',
        branchOf({ coveredThrough: '2026-11-30', verdict: 'STALE' }),
      );

      expect(never.label).not.toBe(stale.label);
      expect(never.why).toContain('조건이 좁은 것이 아닙니다');
      expect(stale.why).toContain('조건이 좁은 것이 아닙니다');
      expect(stale.why).toContain('2026-11-30');
    });

    /** 신선도를 못 읽었으면 **앞 판의 답**이다 — 모르는 것을 지연으로도 신선으로도 말하지 않는다. */
    it('갈래가 없으면 상태만으로 답한다', () => {
      expect(suggestionsEmptyDisplayOf('NO_OPEN_NOTICES', undefined)).toStrictEqual(
        SUGGESTIONS_RESULT_STATE_DISPLAY.NO_OPEN_NOTICES,
      );
    });

    /**
     * **판정 표 밖의 값**은 보이게 낸다(배포 비틀림). 옛 문면을 내면 「모르는데 열린 공고가
     * 없다고 말하는」 자리가 된다.
     */
    it('모르는 판정은 그 코드를 보이고 판정 미완으로 둔다', () => {
      const unknown = suggestionsEmptyDisplayOf(
        'NO_OPEN_NOTICES',
        branchOf({ verdict: 'FUTURE_VERDICT' as BranchFreshness['verdict'] }),
      );

      expect(unknown.label).toContain('FUTURE_VERDICT');
      expect(unknown.tone).toBe('unjudged');
    });

    /** 프로토타입 키로 표를 읽는 길 — 표가 아닌 값이 문면으로 서지 않는다. */
    it('프로토타입 이름은 판정으로 읽히지 않는다', () => {
      const probe = suggestionsEmptyDisplayOf(
        'NO_OPEN_NOTICES',
        branchOf({ verdict: 'constructor' as BranchFreshness['verdict'] }),
      );

      expect(probe.tone).toBe('unjudged');
      expect(probe.label).toContain('constructor');
    });
  });

  describe('공고 갈래 고르기', () => {
    const freshness: DataFreshness = {
      branches: [branchOf({ branch: 'OPENING_RESULT_LIST' }), branchOf()],
      notificationEvaluationUnavailableReason: 'RUN_LEDGER_ABSENT',
      supportedBusinessDivisions: ['SERVICE'],
      judgedQualificationAxes: ['QUAL_02_LICENSE'],
      unjudgedQualificationAxes: ['QUAL_08_REGION'],
      awardMethodScope: 'PUBLISHED_FLOOR_REQUIRED',
    };

    it('차례와 무관하게 공고 갈래를 고른다', () => {
      expect(noticeBranchOf(freshness)?.branch).toBe('NOTICE_LIST');
    });

    it('응답이 없거나 갈래가 없으면 없음이다', () => {
      expect(noticeBranchOf(undefined)).toBeUndefined();
      expect(noticeBranchOf({ ...freshness, branches: [] })).toBeUndefined();
    });
  });
});
