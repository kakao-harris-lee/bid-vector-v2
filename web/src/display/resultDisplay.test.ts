import { describe, expect, it } from 'vitest';

import { BID_CASE_STATE_DISPLAY, type BidCaseState } from './caseDisplay';
import { RESULT_PENDING_SLOTS, RESULT_STAGE, isResultStage, pendingBadgeOf } from './resultDisplay';

const CONTRACT_STATES = Object.keys(BID_CASE_STATE_DISPLAY) as readonly BidCaseState[];

describe('화면 E 가 보이는 상태의 묶음', () => {
  it('표의 키 집합이 계약 상태 전수와 같다 — 폴백이 없다', () => {
    expect(Object.keys(RESULT_STAGE).sort()).toStrictEqual([...CONTRACT_STATES].sort());
  });

  /**
   * 계약 문면(「화면 E 건별」)이 든 일곱이다. 「제출함」(`BID_RECORDED`)은 **아직 결과 단계가
   * 아니다** — 그 건의 다음 행동은 개찰 대기로 넘기는 것이고 그 전이는 D 가 든다.
   */
  it('결과 단계는 일곱이고 계약이 든 이름과 같다', () => {
    const shown = CONTRACT_STATES.filter((state) => RESULT_STAGE[state]);

    expect([...shown].sort()).toStrictEqual(
      [
        'AWAITING_OPENING',
        'OPENED_PROVISIONAL_FIRST',
        'OPENED_OUT_OF_RANK',
        'UNDER_QUALIFICATION_REVIEW',
        'WON',
        'LOST',
        'FAILED_OR_REBID',
      ].sort(),
    );
  });

  it('담기 뒤·종료 가지는 E 가 보이지 않는다', () => {
    for (const state of ['WATCHING', 'DEFERRED', 'PRICE_RECEIVED', 'BID_PLANNED', 'BID_RECORDED', 'SKIPPED', 'DEADLINE_PASSED_UNRECORDED'] as const) {
      expect(isResultStage(state), `${state} 가 E 에 들어왔다`).toBe(false);
    }
  });

  it('조회 자리가 표를 그대로 낸다 — 추론이 없다', () => {
    for (const state of CONTRACT_STATES) {
      expect(isResultStage(state)).toBe(RESULT_STAGE[state]);
    }
  });
});

describe('E 의 데이터 범위 자리 (D-7E3a-3 → M7/7E-3b → M17/17A)', () => {
  /**
   * 빈 자리를 **표로** 둔 덕에 7E-3b 의 일이 **줄을 지우는 diff** 로 끝났다: 「준비 중」이던
   * 다섯(내 투찰가 · 차이 · 고른 안 · 자동 대사 · 낙찰률)은 이제 화면에 서므로 표에서 사라졌다.
   *
   * **M17/17A 가 둘을 더했다**(D-4 · 리뷰 §7.7): 요약 타일 넷 가운데 숫자 대신 사유를 들고
   * 있던 둘이 이 표로 내려왔다. 기본 요약의 절반이 「없다」를 말하지 않게 하되 그 사실 자체는
   * 지우지 않는 것이 그 결정이고, 이 목록이 그 사실이 사는 **한 자리**다.
   */
  it('넷이고 id 가 중복되지 않는다', () => {
    const ids = RESULT_PENDING_SLOTS.map((one) => one.id);

    expect(ids).toStrictEqual([
      'back-calculation',
      'recommendation-error',
      'eligible-count',
      'floor-position-median',
    ]);
    expect(new Set(ids).size).toBe(ids.length);
  });

  /**
   * **「준비 중」이 남아 있으면 안 된다.** 7E-3b 가 채운 자리를 표에 남겨 두면 화면이 이미 그린
   * 값 옆에 「준비 중」이 함께 서고, 운영자는 그 칸이 아직 안 되는 것으로 읽는다.
   */
  it('뒤에 오는 자리(LATER)가 0 이다 — 다섯은 화면이 받았다', () => {
    const later = RESULT_PENDING_SLOTS.filter((one) => one.kind === 'LATER');

    expect(later, `아직 「준비 중」인 자리가 남았다: ${later.map((one) => one.id).join(' · ')}`).toStrictEqual(
      [],
    );
  });

  /**
   * **`kind` 축은 그대로다**(팀장 판정 2026-11-20 · 13A OPEN ⓖ). 장부가 2026-11-14 에 페이퍼
   * 투찰 정산을 **채택**했으므로 「영영 오지 않는다」는 말은 낡았고, 그래서 배지 문면이
   * 「지금은 없음」으로 옮겨 갔다. 그 뒤로 이 분류가 말하는 것은 **뒤에 오는 것 ↔ 지금 없는 것**
   * 이다.
   *
   * M17/17A 가 더한 둘도 같은 쪽이다 — 적격 계수와 하한 대비 위치는 응답에 칸이 없어 **지금**
   * 내지 못하는 값이고, 언제 올지는 이 slice 가 정하지 않는다.
   */
  it('자리 넷이 전부 「지금 없는 것」이다', () => {
    const permanent = RESULT_PENDING_SLOTS.filter((one) => one.kind === 'PERMANENT').map((one) => one.id);

    expect(permanent).toStrictEqual([
      'back-calculation',
      'recommendation-error',
      'eligible-count',
      'floor-position-median',
    ]);
  });

  it('자리마다 사유가 있다 — 배지만 적지 않는다', () => {
    for (const slot of RESULT_PENDING_SLOTS) {
      expect(slot.why.length, `${slot.id} 에 사유가 없다`).toBeGreaterThan(0);
    }
  });

  /**
   * **배지가 사유와 같은 말을 한다**(13A OPEN ⓖ 를 닫는 자리).
   *
   * 앞 판은 한 카드에서 두 말을 했다 — 배지는 「다루지 않음」(영영 오지 않는다), 사유는
   * 「지금은 제공하지 않습니다」(지금은 아니다). 13A 가 **사유만** 장부에 맞췄고 배지는 낡은
   * 결정 쪽에 남았다. 추천은 장부 쪽이므로 배지를 옮긴다.
   *
   * **M17/17A r1 cr ⑤ 로 축이 갈렸다.** 사유가 「지금은 제공하지 않습니다」를 되풀이하던 동안은
   * 배지와 사유가 **같은 시간을 말하는지**를 그 글자로 잴 수 있었다. 이제 사유는 그 자리가
   * 무엇인지를 말하므로 시간 축은 **배지 쪽에서만** 선다 — 배지가 「지금은」을 말하고 영구를
   * 주장하지 않는가. 사유 쪽은 아래 단언이 「되풀이하지 않는가」로 받는다(둘이 짝이다).
   */
  it('배지가 영구를 주장하지 않는다', () => {
    const permanent = RESULT_PENDING_SLOTS.filter((one) => one.kind === 'PERMANENT');

    expect(permanent.length, '영구 자리가 0 이면 이 단언이 공허하다').toBeGreaterThan(0);
    expect(pendingBadgeOf('PERMANENT'), '배지가 「지금은」을 말하지 않는다').toContain('지금은');
    for (const claim of ['영영', '다루지 않음']) {
      expect(pendingBadgeOf('PERMANENT'), `배지가 「${claim}」을 주장한다`).not.toContain(claim);
    }
  });

  /**
   * **사유 넷이 한 틀이다**(M17/17A r1 cr ⑤ · r2 cr ②③④ · vr L-1).
   *
   * r1 은 되풀이(제목·배지·사유가 한 말)를 걷으려고 사유에서 부재를 **빼** 그 자리가 무엇인지만
   * 말하게 했다. 그러자 틀이 둘로 갈렸다 — 앞 둘은 자리·조건을 말하고 뒤 둘은 값을 정의해서,
   * 배지를 놓친 눈에는 **값이 있는 지표의 설명**으로 읽혔다.
   *
   * r2 의 틀은 **「무엇인지 — 지금은 …지 않습니다」** 하나다. 부재를 사유 **안에서** 말하므로
   * 옅은 회색 배지에 기대지 않고, 머리 쪽이 그 자리가 무엇인지를 말하므로 되풀이도 아니다.
   * 머리에 「지금은」이 없다는 단언이 「배지 문장을 통째로 베끼는」 되돌림을 막는다.
   */
  it('사유 넷이 한 틀이다 — 무엇인지 말하고 그 안에서 부재를 말한다', () => {
    expect(RESULT_PENDING_SLOTS.length, '자리가 0 이면 이 단언이 공허하다').toBeGreaterThan(0);
    for (const slot of RESULT_PENDING_SLOTS) {
      const parts = slot.why.split(' — ');
      expect(parts.length, `${slot.id}: 사유가 「무엇인지 — 부재」 두 쪽이 아니다`).toBe(2);
      const [what, absence] = parts as [string, string];
      expect(what.trim().length, `${slot.id}: 그 자리가 무엇인지 말하지 않는다`).toBeGreaterThan(0);
      expect(what, `${slot.id}: 머리가 배지의 말을 되풀이한다`).not.toContain('지금은');
      expect(absence, `${slot.id}: 사유 안에서 부재를 말하지 않는다`).toContain('지금은');
      expect(absence, `${slot.id}: 부재를 「…지 않습니다」로 맺지 않는다`).toMatch(/지 않습니다$/u);
    }
  });

  /**
   * 한 행의 라벨과 사유가 같은 개념을 **두 낱말**로 부르지 않는다(r2 cr ③).
   *
   * **낱말은 「중앙값」이다**(팀장 결정 2026-12-01): 목표 디자인이 와이어프레임(D-UX-4)이고 그
   * 어휘가 그쪽이다. cr ③ 이 요구한 것은 **한 낱말로 통일**이지 어느 쪽인지가 아니었다.
   */
  it('라벨과 사유가 같은 낱말을 쓴다 — 중앙값', () => {
    const slot = RESULT_PENDING_SLOTS.find((one) => one.id === 'floor-position-median');
    expect(slot, '그 자리가 없다 — 이 단언이 공허하다').toBeDefined();
    expect(slot!.label).toContain('중앙값');
    expect(slot!.why).toContain('중앙값');
    for (const other of RESULT_PENDING_SLOTS) {
      expect(`${other.label} ${other.why}`, `${other.id}: 「가운뎃값」이 섞였다`).not.toContain('가운뎃값');
    }
  });

  it('뒤에 오는 자리와 지금 없는 자리의 배지가 서로 다르다 — 분류가 문면으로 산다', () => {
    expect(pendingBadgeOf('LATER')).not.toBe(pendingBadgeOf('PERMANENT'));
    expect(pendingBadgeOf('LATER').length).toBeGreaterThan(0);
    expect(pendingBadgeOf('PERMANENT').length).toBeGreaterThan(0);
  });
});
