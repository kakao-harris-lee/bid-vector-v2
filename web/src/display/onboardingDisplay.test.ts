import { describe, expect, it } from 'vitest';

import type { OnboardingChecklist } from '../api/queries';

import {
  LICENSES_DECLARED_OFF_NOTE,
  LICENSES_DECLARED_TOGGLE_NAME,
  QUALIFICATION_STATE_DISPLAY,
} from './profileDisplay';
import { UNJUDGED_AXIS_DISPLAY } from './worksheetDisplay';

import {
  itemRowsOf,
  nextStepWithPending,
  onboardingItemPath,
  ONBOARDING_ITEM_PARAM,
  ONBOARDING_PATH,
  stepForItemParam,
  ONBOARDING_BANNER_WHY,
  ONBOARDING_ITEM_DISPLAY,
  ONBOARDING_ITEM_ORDER,
  ONBOARDING_ITEM_STEP,
  ONBOARDING_ITEM_UNJUDGED_AXIS,
  ONBOARDING_ITEMS_NARROWING_SUGGESTIONS,
  ONBOARDING_STEPS,
  progressOf,
} from './onboardingDisplay';

function checklist(overrides: Partial<OnboardingChecklist> = {}): OnboardingChecklist {
  return { completed: [], pending: [], awaiting: [], ...overrides };
}

/**
 * 지침 §3 의 「서비스가 아직 하지 않는 일」 틀 — **이 토막이 test 에만 있다**(M18/18B D-1′).
 *
 * 사전 쪽은 문장을 **온전한 리터럴**로 든다: 토막을 상수로 빼서 템플릿으로 이으면 문면 게이트의
 * 소스 층이 조각을 보게 되고, 그 층의 문체 술어는 「문장 끝」을 보므로 조각에서 **공허하게**
 * 지나간다(렌더 층만 남는다). 그래서 틀은 재는 쪽이 들고 사전은 문장을 그대로 적는다.
 */
const NOT_SUPPORTED_FRAME = '아직 지원하지 않습니다';

/**
 * **「이 항목이 목록에 하는 일」을 말하는 토막** — 조사가 그 뜻을 가른다.
 *
 * 좁히는 둘은 자기 효과를 말하므로 목록이 **대상**이다(「제안 목록**에서** 빠집니다」 · 「제안
 * 목록**에** 올라옵니다」). 「업종」은 좁히지 않고 **좁히는 항목을 가리키므로** 목록이 목적어다
 * (「제안 목록**을** 좁히는 것은 …입니다」) — 그래서 이 토막에 걸리지 않는다.
 *
 * 토막을 「제안 목록」으로 넓히면 그 구별이 사라진다(실측: 「업종」이 좁히는 집합에 들어왔다).
 * 아래 음성 대조가 그 구별을 **재는 사실**로 못박으므로, 토막을 넓히는 변이는 붉는다.
 */
const NARROWING_EFFECT = '제안 목록에';

/**
 * **항목의 설명이 사실과 갈리면 붉는다**(M18/18B D-1′).
 *
 * 걸음 1 의 전수 표가 근거다: 제안 목록을 좁히는 것은 프로필이 아니라 감시 조건의 둘, 면허 판정이
 * 읽는 것은 면허 하나, 낙찰자 이름과의 대조가 읽는 것은 상호, 그리고 **본사 소재지 · 시공능력
 * 평가액은 커널이 아직 판정하지 않는 축**이다(`OnboardingChecklist.kt` 의 열거 KDoc: 「그 값으로
 * 자격을 판정하는 경로는 아직 없다」).
 *
 * 그 사실을 **선언 둘**로 두고 설명이 그 선언과 같은 집합을 가리키는지 센다. 판정이 생기는 날
 * 커널이 그 값을 미판정 축 열거에서 지우고, 그러면 아래 대응표의 `satisfies` 가 멈춘다.
 */
describe('항목의 설명 — 사실과 같은 집합을 가리킨다 (D-1′)', () => {
  it('「아직 지원하지 않습니다」를 말하는 항목이 미판정 축 대응표의 키와 같다', () => {
    const framed = ONBOARDING_ITEM_ORDER.filter((item) =>
      ONBOARDING_ITEM_DISPLAY[item].why?.includes(NOT_SUPPORTED_FRAME),
    );

    expect([...framed].sort()).toStrictEqual(Object.keys(ONBOARDING_ITEM_UNJUDGED_AXIS).sort());
    // 비공허 — 대응표가 비면 위 등식이 공집합끼리 맞아 조용히 초록이 된다.
    expect(framed.length).toBeGreaterThan(0);
  });

  /** 대응표가 가리키는 축은 **미판정 축 표의 키**다 — 판정이 생기면 그 표에서 사라진다. */
  it('대응표의 축이 미판정 축 표에 있다', () => {
    for (const [item, axis] of Object.entries(ONBOARDING_ITEM_UNJUDGED_AXIS)) {
      expect(Object.hasOwn(UNJUDGED_AXIS_DISPLAY, axis), item).toBe(true);
    }
  });

  it('목록에 하는 일을 말하는 항목이 좁히는 항목의 선언과 같다', () => {
    const narrowing = ONBOARDING_ITEM_ORDER.filter((item) =>
      ONBOARDING_ITEM_DISPLAY[item].why?.includes(NARROWING_EFFECT),
    );

    expect([...narrowing].sort()).toStrictEqual([...ONBOARDING_ITEMS_NARROWING_SUGGESTIONS].sort());
    expect(ONBOARDING_ITEMS_NARROWING_SUGGESTIONS.length).toBeGreaterThan(0);
  });

  /**
   * **음성 대조** — 「업종」은 목록을 말하지만 좁히지 않는다. 그 구별이 재는 사실이라, 위 토막을
   * 「제안 목록」으로 넓히는 변이가 이 자리에서 붉는다(실측: 넓히면 「업종」이 좁히는 집합에 든다).
   *
   * 그리고 이 줄이 **18A 가 찾은 어긋남의 증인**이다: 앞 판의 「업종」은 「자격 판정의 입력입니다」
   * 였고 커널의 면허 판정은 그 값을 읽지 않았다.
   */
  it('「업종」은 목록을 가리키지만 좁히는 집합에 들지 않는다', () => {
    const why = ONBOARDING_ITEM_DISPLAY.BUSINESS_TYPES.why ?? '';

    expect(why).toContain('제안 목록');
    expect(why).not.toContain(NARROWING_EFFECT);
    expect(ONBOARDING_ITEMS_NARROWING_SUGGESTIONS).not.toContain('BUSINESS_TYPES');
    // 「자격 판정의 입력」이라는 앞 판의 거짓이 돌아오지 않는다 — 그 말을 **부정으로** 한다.
    expect(why).toContain('자격 판정에는 쓰지 않습니다');
  });

  /**
   * 배너와 항목별 설명이 **한 집합**을 가리킨다. 18A 가 배너에 적은 둘과 이 설명이 갈릴 자리를
   * 없앤다 — 배너는 항목의 **이름**으로 대므로 그 이름을 사전에서 뽑아 맞댄다.
   */
  it('배너가 이름으로 대는 항목이 좁히는 항목 전수다', () => {
    for (const item of ONBOARDING_ITEMS_NARROWING_SUGGESTIONS) {
      expect(ONBOARDING_BANNER_WHY, item).toContain(ONBOARDING_ITEM_DISPLAY[item].label);
    }
  });

  /**
   * **「감시 금액대」의 설명이 빠지는 것을 전부 말한다**(M18/18B D-12).
   *
   * 감시 규칙의 예산 축은 셋을 가른다: 한계 밖(실패) · 금액이 없거나 비교가 서지 않음(판정
   * 불가) · 안쪽(통과). **앞 둘이 모두 목록에서 빠진다** — 앞 판의 문장은 첫째만 말해
   * 「금액대 안의 공고는 다 남는다」로 읽힐 여지가 있었다. 그 절을 걷는 변이가 여기서 붉는다.
   */
  it('감시 금액대의 설명이 견줄 수 없는 경우까지 말한다', () => {
    const why = ONBOARDING_ITEM_DISPLAY.BUDGET_RANGE.why ?? '';

    expect(why).toContain('금액대 밖');
    expect(why).toContain('견줄 수 없는');
    // 여전히 **목록에 하는 일**을 말한다 — 좁히는 집합의 술어를 지나야 한다.
    expect(why).toContain(NARROWING_EFFECT);
  });

  /**
   * **「면허」의 설명이 화면에 있는 조작을 가리킨다**(M18/18B D-17).
   *
   * 앞 판은 「없다고 답한 것도 답입니다」였고, 그 답을 **내는 조작**을 말하지 않았다 — 가장
   * 자연스러운 조작(체크상자를 끈다)은 판정이 서지 않는 상태를 만든다. 이름을 **그 조작의
   * 글자에서** 가져오므로, 그 이름이 바뀌면 이 단언이 붉어 설명도 함께 움직인다.
   */
  it('「면허」의 설명이 그 조작의 이름을 담는다', () => {
    const why = ONBOARDING_ITEM_DISPLAY.LICENSES.why ?? '';

    expect(LICENSES_DECLARED_TOGGLE_NAME.length, '조작의 이름이 비면 아래 포함이 공허하다').toBeGreaterThan(0);
    expect(why).toContain(LICENSES_DECLARED_TOGGLE_NAME);
    // 앞 판의 문면(조작을 말하지 않는 꼴)이 돌아오지 않는다.
    expect(why).not.toContain('없다고 답한 것도');
  });

  /**
   * 끈 상태의 덧말은 **선행 상태 넷 모두에서 참인 낱말**로 적는다(D-21) — 그 덧말은 조건 없이
   * 늘 그려지므로 조건부로만 참인 낱말은 그 자리에 설 수 없다(앞 판 셋이 각자 반쪽이었다).
   *
   * 그 거동을 **재는** 자리는 본문의 목록이 비는 것을 재는 test 와 같은 곳이다(`ProfileSection`).
   * 여기서는 상수 층에서 상태의 이름이 그 표에서 오는지를 본다 — 라벨이 비면 그 포함이
   * 공허하므로 가드를 먼저 둔다.
   */
  it('끈 상태의 덧말이 그 상태의 표시와 같은 낱말을 쓴다', () => {
    const label = QUALIFICATION_STATE_DISPLAY.LICENSES_NOT_DECLARED.label;

    expect(label.length, '상태 라벨이 비면 아래 포함이 공허하다').toBeGreaterThan(0);
    expect(LICENSES_DECLARED_OFF_NOTE).toContain(label);
    // 앞 판 셋의 문면이 돌아오지 않는다 — 요청의 모양(ⓐ)도, 조건부로만 참인 낱말 둘(ⓑ·ⓒ)도.
    expect(LICENSES_DECLARED_OFF_NOTE).not.toContain('비워 보냅니다');
    expect(LICENSES_DECLARED_OFF_NOTE, '이미 적은 계정에게 거짓인 낱말이다').not.toContain('남아');
    expect(LICENSES_DECLARED_OFF_NOTE, '미신고·미설정 계정에게 거짓인 낱말이다').not.toContain('돌아가');
  });

  /** 항목 전수에 설명이 있다 — 그리는 자리가 빈 줄을 만들지 않는다. */
  it('항목 전수가 설명을 든다', () => {
    for (const item of ONBOARDING_ITEM_ORDER) {
      expect(ONBOARDING_ITEM_DISPLAY[item].why, item).toBeTruthy();
    }
  });

  /**
   * **걷은 낱말이 돌아오지 않는다**(지침 §4 — 「신고」 → 「입력」). 18A 가 그 치환을 했는데 이 사전의
   * 두 줄이 남아 있었다 — **그리지 않았기 때문이다**. D-1′ 가 설명을 보이게 하므로 그 낱말이 화면에
   * 서게 되고, 여기서 되돌림을 잡는다.
   */
  it('항목의 설명에 「신고」가 없다', () => {
    const offenders = ONBOARDING_ITEM_ORDER.filter((item) => ONBOARDING_ITEM_DISPLAY[item].why?.includes('신고'));

    expect(offenders).toStrictEqual([]);
  });
});

describe('체크리스트 어휘 — 계약 enum 전수', () => {
  /**
   * 순서 상수의 **완전성**은 단계 표에서 빌려 온다: 그 표가 `satisfies Record<OnboardingItem, …>`
   * 라 계약이 항목을 늘리면 **컴파일이** 먼저 멈춘다. 여기서는 두 상수가 같은 어휘를 드는지만 센다
   * — 한쪽만 늘면 목록에서 항목이 조용히 사라진다.
   */
  it('순서 상수가 단계 표의 어휘를 꼭 한 번씩 든다', () => {
    expect([...ONBOARDING_ITEM_ORDER].sort()).toStrictEqual(Object.keys(ONBOARDING_ITEM_STEP).sort());
    expect(new Set(ONBOARDING_ITEM_ORDER).size).toBe(ONBOARDING_ITEM_ORDER.length);
  });

  it('항목마다 문면이 있고 그 단계가 선언된 단계 가운데 하나다', () => {
    const stepIds = new Set(ONBOARDING_STEPS.map((step) => step.id));
    for (const item of ONBOARDING_ITEM_ORDER) {
      expect(ONBOARDING_ITEM_DISPLAY[item], item).toBeDefined();
      expect(stepIds.has(ONBOARDING_ITEM_STEP[item]), item).toBe(true);
    }
  });

  /** 단계는 **쓰기 단위**다(D-7E2b-7) — 빈 단계가 있으면 운영자가 할 일 없는 자리를 걷는다. */
  it('선언된 단계마다 적어도 한 항목이 걸린다', () => {
    for (const step of ONBOARDING_STEPS) {
      const items = ONBOARDING_ITEM_ORDER.filter((item) => ONBOARDING_ITEM_STEP[item] === step.id);
      expect(items.length, step.id).toBeGreaterThan(0);
    }
  });
});

describe('항목의 상태 — 서버의 세 목록과 그 여집합', () => {
  it('세 목록에 없는 항목은 해당 없음이다 — 미완으로 접지 않는다', () => {
    const rows = itemRowsOf(checklist({ completed: ['TRADE_NAME'], pending: ['BUDGET_RANGE'] }));

    const capacity = rows.find((row) => row.item === 'CONSTRUCTION_CAPACITY');
    expect(capacity?.state).toBe('NOT_APPLICABLE');
    expect(rows.filter((row) => row.state === 'PENDING').map((row) => row.item)).toStrictEqual(['BUDGET_RANGE']);
  });

  it('선행 대기는 서버가 준 선행 항목을 함께 든다', () => {
    const rows = itemRowsOf(
      checklist({ awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }] }),
    );

    const capacity = rows.find((row) => row.item === 'CONSTRUCTION_CAPACITY');
    expect(capacity?.state).toBe('AWAITING');
    expect(capacity?.prerequisite).toBe('NARA_READINESS');
  });

  it('선행 대기가 아닌 항목의 선행은 null 이다 — 자리를 지어내지 않는다', () => {
    const rows = itemRowsOf(checklist({ completed: ['TRADE_NAME'] }));

    expect(rows.find((row) => row.item === 'TRADE_NAME')?.prerequisite).toBeNull();
  });

  /** 목록이 셋이라 **전체 순서는 순서 상수**가 든다 — 응답에 실린 차례가 아니다. */
  it('행의 순서가 순서 상수 그대로다 — 세 목록이 섞여도', () => {
    const rows = itemRowsOf(
      checklist({
        completed: ['WATCH_CONDITIONS', 'TRADE_NAME'],
        pending: ['BUSINESS_TYPES'],
        awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }],
      }),
    );

    expect(rows.map((row) => row.item)).toStrictEqual([...ONBOARDING_ITEM_ORDER]);
  });

  it('항목 전수가 꼭 한 행씩이다', () => {
    const rows = itemRowsOf(checklist({ completed: ['TRADE_NAME'] }));

    expect(rows.length).toBe(ONBOARDING_ITEM_ORDER.length);
  });
});

describe('진행률 — 선행 대기도 해당 없음도 세지 않는다', () => {
  it('분모는 완료 + 미완이다', () => {
    expect(
      progressOf(
        checklist({
          completed: ['TRADE_NAME', 'NARA_READINESS'],
          pending: ['BUSINESS_TYPES'],
          awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }],
        }),
      ),
    ).toStrictEqual({ done: 2, total: 3 });
  });

  /**
   * 어휘 크기(8)로 나누면 **해당 없음이 있는 계정은 영원히 100% 가 되지 않는다** — 공사로
   * 입찰하지 않는 운영자에게 끝나지 않는 마법사를 주는 꼴이다.
   */
  it('어휘 크기로 나누지 않는다 — 해당 없음이 있어도 전부 완료가 된다', () => {
    const everyApplicable = ONBOARDING_ITEM_ORDER.filter((item) => item !== 'CONSTRUCTION_CAPACITY');

    expect(progressOf(checklist({ completed: [...everyApplicable] }))).toStrictEqual({
      done: everyApplicable.length,
      total: everyApplicable.length,
    });
  });

  it('빈 계정은 분자가 0 이다', () => {
    expect(progressOf(checklist({ pending: ['TRADE_NAME'] }))).toStrictEqual({ done: 0, total: 1 });
  });
});

describe('다음 단계 — 미완 항목이 있는 첫 단계', () => {
  it('단계 순서에서 앞선 미완이 이긴다', () => {
    expect(nextStepWithPending(checklist({ pending: ['WATCH_CONDITIONS', 'TRADE_NAME'] }), null)).toBe(
      ONBOARDING_ITEM_STEP.TRADE_NAME,
    );
  });

  it('미완이 없으면 다음 단계가 없다', () => {
    expect(
      nextStepWithPending(
        checklist({
          completed: ['TRADE_NAME'],
          awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }],
        }),
        null,
      ),
    ).toBeNull();
  });

  /** 선행 대기는 **막지도 채우지도 않는다** — 그것 때문에 단계가 열리면 할 일이 없는 자리다. */
  it('선행 대기만 있는 단계는 다음 단계가 아니다', () => {
    expect(
      nextStepWithPending(checklist({ awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }] }), null),
    ).toBeNull();
  });
});

/**
 * 저장 뒤의 걸음(CR r2 LOW) — **현재 단계 뒤**의 첫 미완이다. 늘 첫 미완으로 가면 운영자가
 * 일부러 뒷단계를 골라 저장했을 때 앞쪽으로 끌려간다.
 */
describe('다음 걸음 — 현재 단계 뒤부터 찾는다', () => {
  it('뒤에 미완이 있으면 그리로 간다 — 앞의 미완을 지나친다', () => {
    expect(
      nextStepWithPending(
        checklist({ pending: ['TRADE_NAME', 'WATCH_CONDITIONS'] }),
        ONBOARDING_ITEM_STEP.BUSINESS_TYPES,
      ),
    ).toBe(ONBOARDING_ITEM_STEP.WATCH_CONDITIONS);
  });

  it('뒤에 미완이 없으면 앞의 첫 미완으로 돌아온다', () => {
    expect(
      nextStepWithPending(checklist({ pending: ['TRADE_NAME'] }), ONBOARDING_ITEM_STEP.WATCH_CONDITIONS),
    ).toBe(ONBOARDING_ITEM_STEP.TRADE_NAME);
  });

  it('기준이 없으면 처음부터 찾는다', () => {
    // **단계 id 를 직접 단언한다**(CR r3 L-8): 앞 판은 같은 모듈의 다른 함수와 맞대어 항진이었다.
    expect(nextStepWithPending(checklist({ pending: ['BUDGET_RANGE', 'TRADE_NAME'] }), null)).toBe(
      ONBOARDING_ITEM_STEP.TRADE_NAME,
    );
  });

  it('미완이 어디에도 없으면 null 이다', () => {
    expect(
      nextStepWithPending(checklist({ completed: ['TRADE_NAME'] }), ONBOARDING_ITEM_STEP.TRADE_NAME),
    ).toBeNull();
  });

  /** 뒤에 갈 데가 있으면 자기 자리를 지나친다 — 저장했는데 같은 자리에 머무르면 걸음이 아니다. */
  it('뒤에 다른 미완이 있으면 자기 단계를 지나친다', () => {
    expect(
      nextStepWithPending(checklist({ pending: ['TRADE_NAME', 'BUDGET_RANGE'] }), ONBOARDING_ITEM_STEP.TRADE_NAME),
    ).toBe(ONBOARDING_ITEM_STEP.BUDGET_RANGE);
  });

  /**
   * **갈 데가 없으면 그 자리에 남는다**(CR r3 L-7). 한 바퀴를 돌면 기준 단계가 마지막에 다시 들어
   * 오므로 미완이 자기 단계에만 남았을 때 그 단계를 돌려준다 — 「건너뛴다」가 아니라 「뒤부터
   * 찾는다」가 이 함수의 말이다.
   */
  it('미완이 자기 단계에만 남으면 그 자리에 남는다', () => {
    expect(
      nextStepWithPending(checklist({ pending: ['TRADE_NAME', 'NARA_READINESS'] }), ONBOARDING_ITEM_STEP.TRADE_NAME),
    ).toBe(ONBOARDING_ITEM_STEP.TRADE_NAME);
  });
});

/**
 * **그 항목으로 가는 주소**(M18/18B D-8′ⓐ) — 워크시트의 「면허 입력하기」가 이 길로 온다.
 *
 * 축이 **항목**인 것이 요점이다: 어휘가 계약 enum 이라 전수가 컴파일로 서고, 부르는 쪽이 아는
 * 것도 「면허」라는 항목이다. 모르는 값은 **무시한다** — 폴백으로 다른 단계를 열면 그 값이
 * 조용히 「첫 단계」로 읽힌다.
 */
describe('시작하기 주소 — 항목 하나를 가리킨다 (D-8′ⓐ)', () => {
  it('항목 전수가 제 단계로 풀린다', () => {
    for (const item of ONBOARDING_ITEM_ORDER) {
      expect(stepForItemParam(item), item).toBe(ONBOARDING_ITEM_STEP[item]);
    }
  });

  it('주소에 항목 이름과 질의 이름이 함께 선다', () => {
    expect(onboardingItemPath('LICENSES')).toBe(`${ONBOARDING_PATH}?${ONBOARDING_ITEM_PARAM}=LICENSES`);
  });

  /** 짓는 주소를 **되읽으면 같은 단계**다 — 두 함수가 같은 질의 이름을 쓰는지 왕복으로 본다. */
  it('지은 주소를 되읽으면 그 항목의 단계다', () => {
    for (const item of ONBOARDING_ITEM_ORDER) {
      const query = new URL(onboardingItemPath(item), 'https://example.test').searchParams;
      expect(stepForItemParam(query.get(ONBOARDING_ITEM_PARAM)), item).toBe(ONBOARDING_ITEM_STEP[item]);
    }
  });

  it('질의가 없으면 가리키는 단계가 없다', () => {
    expect(stepForItemParam(null)).toBeNull();
  });

  /**
   * **어휘 밖의 값은 무시한다** — 빈 글자 · 모르는 이름 · **프로토타입 이름**까지.
   * 맨 색인이면 `constructor` 가 표 밖 값을 답으로 낸다(이 저장소의 조회 관례가 닫은 자리다).
   */
  it.each(['', 'LICENSE', 'constructor', '__proto__', 'toString', 'hasOwnProperty'])(
    '어휘 밖의 값(%s)은 아무 단계도 가리키지 않는다',
    (raw) => {
      expect(stepForItemParam(raw)).toBeNull();
    },
  );
});
