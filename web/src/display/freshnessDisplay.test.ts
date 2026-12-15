import { describe, expect, it } from 'vitest';

import type { BranchFreshness, DataFreshness } from '../api/queries';

import {
  branchFreshnessTextOf,
  COLLECTION_BRANCH_LABEL,
  FRESHNESS_VERDICT_LABEL,
  noticeBranchOf,
  openingBranchOf,
  listingAsOfTextOf,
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

  /**
   * 날짜가 없는 상태는 **빈 글자가 아니다** — 빈 글자는 「없다」를 말하지 않는다.
   *
   * **문면이 바뀌었다**(M18/18B D-2′ — 의도한 변화). 앞 판은 `공고 수집 수집 전` 이라 「수집」이
   * 두 번이었고, 그 꼴을 이 slice 가 두 화면 더 쓰게 되는 자리에서 고쳤다. 지침 §3 의
   * 「서비스가 아직 받지 못했다」 틀이고 **겹침이 사라지면서 같은 사실**을 말한다.
   */
  it('수집 전 갈래는 날짜 절을 쓰지 않고 「수집」을 두 번 말하지 않는다', () => {
    const text = branchFreshnessTextOf(
      branchOf({ coveredThrough: null, lastRunAt: null, verdict: 'NEVER_COLLECTED' }),
    );

    expect(text).toBe('공고를 아직 받지 못했습니다');
    expect(text).not.toContain('null');
    expect(text).not.toContain('없음까지');
    // **겹침을 세어 잠근다** — 「수집」이 두 번 들면 붉는다(글자를 바꿔도 같은 꼴이 돌아오면 잡힌다).
    expect(text.split('수집').length - 1).toBeLessThanOrEqual(1);
  });

  it('개찰 갈래의 수집 전 줄도 그 대상을 말한다', () => {
    expect(
      branchFreshnessTextOf(
        branchOf({ branch: 'OPENING_RESULT_LIST', coveredThrough: null, lastRunAt: null, verdict: 'NEVER_COLLECTED' }),
      ),
    ).toBe('개찰 결과를 아직 받지 못했습니다');
  });

  /**
   * **모르는 갈래의 대상을 지어내지 않는다** — 그 자리는 앞 판의 꼴로 돌아간다(갈래 이름과 같은
   * 관례). 배포 비틀림으로 갈래가 늘었을 때의 모양이다.
   */
  it('표 밖 갈래의 수집 전 줄은 서버가 준 코드를 보인다', () => {
    const text = branchFreshnessTextOf(
      branchOf({
        branch: 'SOMETHING_NEW' as BranchFreshness['branch'],
        coveredThrough: null,
        lastRunAt: null,
        verdict: 'NEVER_COLLECTED',
      }),
    );

    expect(text).toContain('SOMETHING_NEW');
    expect(text).not.toContain('받지 못했습니다');
  });

  /** 덮인 날짜가 있는 판정의 줄은 **갈래 이름**이 맞는 자리다 — 그 수집이 최신이라는 말이다. */
  it('덮인 날짜가 있는 갈래는 갈래 이름을 그대로 쓴다', () => {
    expect(branchFreshnessTextOf(branchOf({ branch: 'OPENING_RESULT_LIST' }))).toBe(
      '개찰 결과 수집 최신 · 2026-12-03까지',
    );
  });

  /**
   * **성숙 지연 캠페인 갈래는 지연이라고 말하지 않는다**(수정 r1 · vr F1 · cr H-1).
   *
   * 꼴은 운영에서 **도달 가능한 것**이다 — `--maturity-lag 28` 아래 그 갈래의 조회일은 늘
   * 오늘-28 이하다. 앞 판은 그 줄을 「개찰 결과 수집 지연」으로 그렸다.
   */
  it('판정하지 않는 갈래는 판정 낱말 없이 덮인 날짜만 말한다', () => {
    const text = branchFreshnessTextOf(
      branchOf({
        branch: 'OPENING_RESULT_LIST',
        coveredThrough: '2026-11-06',
        verdict: 'NOT_JUDGED',
        notJudgedReason: 'MATURITY_CAMPAIGN',
      }),
    );

    expect(text).toBe('개찰 결과 수집 2026-11-06까지 모았습니다');
    expect(text).not.toContain(FRESHNESS_VERDICT_LABEL.STALE);
    expect(text).not.toContain(FRESHNESS_VERDICT_LABEL.FRESH);
  });

  /**
   * **날짜가 없는 판정 부재도 날짜 절을 쓰지 않는다**(수정 r2 · cr N-1).
   *
   * 도달 자리를 wire 가 단언한다 — 그 갈래에 바를 넘은 조회일이 아직 없으면 응답이
   * `coveredThrough: null` + `NOT_JUDGED` 다(첫 캠페인 전 환경). 앞 판은 그 응답을 「개찰 결과
   * 수집 **없음까지 모았습니다**」로 그렸다. 같은 라운드가 `NEVER_COLLECTED` 에서 걷은 꼴이고,
   * 이 자리는 판정 낱말이 **실제로 그려지는** 유일한 자리이기도 하다(cr N-3).
   */
  it('판정하지 않는 갈래가 날짜도 없으면 날짜 절 없이 낱말만 말한다', () => {
    const text = branchFreshnessTextOf(
      branchOf({
        branch: 'OPENING_RESULT_LIST',
        coveredThrough: null,
        lastRunAt: null,
        verdict: 'NOT_JUDGED',
        notJudgedReason: 'MATURITY_CAMPAIGN',
      }),
    );

    expect(text).toBe('개찰 결과 수집 모으는 중');
    expect(text).toContain(FRESHNESS_VERDICT_LABEL.NOT_JUDGED);
    expect(text).not.toContain('없음');
    expect(text).not.toContain('까지');
  });

  it('개찰 갈래는 자기 이름으로 나온다 — 계약 어휘를 그대로 보이지 않는다', () => {
    const text = branchFreshnessTextOf(branchOf({ branch: 'OPENING_RESULT_LIST' }));

    expect(text).toContain(COLLECTION_BRANCH_LABEL.OPENING_RESULT_LIST);
    expect(text).not.toContain('OPENING_RESULT_LIST');
  });

  /** 판정 전수에 **서로 다른** 낱말이 있다 — 표가 비거나 두 판정이 같은 말을 하면 머리 줄이 판정을 지운다. */
  it('판정마다 다른 낱말을 갖는다', () => {
    const labels = Object.values(FRESHNESS_VERDICT_LABEL);

    expect(new Set(labels).size).toBe(labels.length);
    expect(labels.every((one) => one.length > 0)).toBe(true);
  });

  /**
   * **모르는 판정에서 머리 줄이 깨지지 않는다**(수정 r1 · vr F4 · cr H-2 · kimi MEDIUM).
   *
   * 서버가 판정을 먼저 배포하는 날의 모양이다 — 앞 판은 표를 맨 색인으로 읽어
   * `undefined.label` 로 화면 전체를 오류 경계에 보냈다. 코드를 보이고 날짜 절은 쓰지 않는다.
   */
  it('모르는 판정은 그 코드를 보이고 날짜를 단정하지 않는다', () => {
    const text = branchFreshnessTextOf(branchOf({ verdict: 'FUTURE_VERDICT' as BranchFreshness['verdict'] }));

    expect(text).toContain('공고 수집');
    expect(text).toContain('FUTURE_VERDICT');
    expect(text).not.toContain('undefined');
    expect(text).not.toContain('까지');
  });

  /** 프로토타입 이름으로 표를 읽는 길 — 판정 자리에도 갈래 자리에도 그 값이 서지 않는다. */
  it('프로토타입 이름은 판정으로도 갈래로도 읽히지 않는다', () => {
    const verdict = branchFreshnessTextOf(branchOf({ verdict: 'constructor' as BranchFreshness['verdict'] }));
    const unknownBranch = branchFreshnessTextOf(
      branchOf({ branch: 'constructor' as BranchFreshness['branch'] }),
    );

    expect(verdict).toContain('constructor');
    expect(verdict).not.toContain('undefined');
    expect(unknownBranch).toContain('constructor');
    expect(unknownBranch).not.toContain('undefined');
    expect(unknownBranch).toContain(FRESHNESS_VERDICT_LABEL.FRESH);
  });

  /** 라벨은 **사실**이다(수정 r1 · cr M-2) — 「평가」는 서버가 원천이 없다고 말한 축이다. */
  it('목록 기준 시각은 원값이 아니고 평가라고 말하지 않는다', () => {
    const text = listingAsOfTextOf({ computedAt: '2026-12-04T01:00:00Z' });

    expect(text).toBe('이 목록은 2026-12-04 10:00 기준');
    expect(text).not.toContain('T01:00:00Z');
    expect(text).not.toContain('평가');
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

    /**
     * **신선도를 모르면 「없다」를 단정하지 않는다**(수정 r1 · kimi HIGH ⅱ).
     *
     * 갈래가 없는 경로 셋(읽는 중 · 읽기 실패 · 응답에 그 갈래가 없음)에서 앞 판은 「입찰
     * 가능한 열린 공고가 없습니다」로 돌아갔다 — 수집이 멈춘 계정이 보는 자리가 바로 거기다.
     * 어조도 통과(`neutral`)가 아니라 **아직 판정하지 않음**이다.
     */
    it('갈래가 없으면 없음을 단정하지 않는다', () => {
      const unknown = suggestionsEmptyDisplayOf('NO_OPEN_NOTICES', undefined);

      expect(unknown).not.toStrictEqual(SUGGESTIONS_RESULT_STATE_DISPLAY.NO_OPEN_NOTICES);
      expect(unknown.label).not.toContain('없습니다');
      expect(unknown.why).toContain('단정하지 않습니다');
      expect(unknown.tone).toBe('unjudged');
    });

    /** `NO_OPEN_NOTICES` 밖의 상태는 갈래가 없어도 **상태만으로** 답한다(신선도와 무관한 축이다). */
    it('다른 상태는 갈래가 없어도 상태 문면이다', () => {
      expect(suggestionsEmptyDisplayOf('WATCH_NOT_CONFIGURED', undefined)).toStrictEqual(
        SUGGESTIONS_RESULT_STATE_DISPLAY.WATCH_NOT_CONFIGURED,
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

    /**
     * **개찰 갈래를 고르는 자리**(M18/18B D-2′). 두 이름이 같은 몸통을 쓰므로 **서로 다른 갈래를
     * 고른다**는 사실이 그 몸통의 인자를 잠근다 — 둘이 같은 갈래를 내면 결과·입찰함의 줄이
     * 공고 수집을 말한다.
     */
    it('개찰 갈래를 고르고 공고 갈래와 다른 것을 낸다', () => {
      expect(openingBranchOf(freshness)?.branch).toBe('OPENING_RESULT_LIST');
      expect(openingBranchOf(freshness)).not.toBe(noticeBranchOf(freshness));
    });

    it('개찰 갈래도 응답이 없거나 그 갈래가 없으면 없음이다', () => {
      expect(openingBranchOf(undefined)).toBeUndefined();
      expect(openingBranchOf({ ...freshness, branches: [branchOf()] })).toBeUndefined();
    });
  });
});
