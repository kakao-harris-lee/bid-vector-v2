import { describe, expect, it } from 'vitest';

import {
  ALLOWED_WORDS,
  COLOR_PROPERTIES,
  ancestorSelectorOf,
  colorRefsOf,
  compose,
  flattenedAtRules,
  importedStylesheetsOf,
  leftoverOf,
  literalOffenders,
  mixPartsOf,
  nonTokenOffenders,
  pairingOf,
  resolvedHexOf,
  rulesOf,
  tokenDefinitionOffenders,
} from './stylesheet-colors.mjs';

/**
 * 대비 게이트 **첫째 층의 짝 test**(M18/18R-2 · 계약 D-3′ⓐ · D-3a).
 *
 * 출하 스타일시트를 보는 단언은 `contrast.test.mjs` 가 든다. 이 파일이 드는 것은 **술어 자신**이다 —
 * 심으면 찾는가 · 지우면 붉는가 · 축을 바꾸면 판정이 바뀌는가. 합성 CSS 위에서 돌므로 출하 트리를
 * 건드리지 않는다.
 *
 * 왜 이 층이 있는가: `index.css` 의 토큰 유도는 그 파일의 **선언**에서 쌍을 만들고, 리디자인은 그
 * 유도 밖의 조합을 **다른 파일**에 두었다(사후 리뷰 M-25 · M-13 · H-6). 모집단을 파일 이름 하나로
 * 적는 것이 그 사고의 길이었다.
 */
const TOKENS = new Map([
  ['page', '#faf7f2'],
  ['card', '#ffffff'],
  ['ink', '#1c1a17'],
  ['ink-soft', '#6b655c'],
  ['accent', '#c93e2e'],
  ['line', '#e9e3d8'],
]);

/**
 * 합성 스타일시트 — 술어의 **꼴 규칙**을 따른다: 규칙을 여는 중괄호는 줄 끝, 선언은 줄 머리.
 * 그 규칙의 사유는 술어 모듈의 머리가 적는다(주석을 걷지 않는다).
 */
const rule = (selector, ...declarations) => [`${selector} {`, ...declarations.map((one) => `  ${one}`), '}'].join('\n');
const sheet = (...rules) => ['@layer components {', ...rules, '}', ''].join('\n');

const optionsFor = (cssText, table) => {
  const { declarationAt } = pairingOf(cssText, table);
  return {
    tokens: TOKENS,
    declarationAt,
    backdropOf: (declaration) =>
      table.find((one) => one.selector === declaration.selector && one.property === declaration.property)?.backdrop,
  };
};

describe('규칙 읽기', () => {
  /** 이 저장소의 주석에는 코드 인용(`*{margin:0}`)이 들어 있다 — 그 중괄호가 규칙 경계를 흔든다. */
  it('주석 속 중괄호가 규칙을 만들지 않는다', () => {
    const css = `/* 되돌림은 *{margin:0;padding:0} 꼴이다 */\n${rule('.a', 'color: var(--color-ink);')}`;

    expect(rulesOf(css).map((one) => one.selector)).toStrictEqual(['.a']);
  });

  /** 블록 없는 at-rule(`@import`·`@source`)이 머리에 섞여도 선택자는 **마지막 `;` 뒤**다. */
  it('블록 없는 at-rule 이 선택자에 섞이지 않는다', () => {
    const css = `@import 'x';\n@source './**/*.ts';\n${rule('@theme', '--color-a: #000000;')}`;

    expect(rulesOf(css).map((one) => one.selector)).toStrictEqual(['@theme']);
  });

  /**
   * **at-rule 이 통째로 사라지는 꼴**(실측). 「안쪽에 블록이 있는가」를 `includes('{')` 로 보면
   * 주석 안의 중괄호가 그 판정을 뒤집어, 선언을 바로 담는 at-rule 이 **규칙 묶음으로** 읽히고 그
   * 안의 선언 전수가 모집단에서 조용히 빠진다 — 그 상태에서 리터럴 축이 0 을 보고했다.
   */
  it('주석에 중괄호가 든 at-rule 도 선언을 담은 한 규칙이다', () => {
    const css = ['@theme static {', '  /* 되돌림은 *{margin:0} 꼴이다 */', '  --color-a: #000000;', '}'].join('\n');
    const [found, ...rest] = rulesOf(css);

    expect(rest).toStrictEqual([]);
    expect(found.selector).toBe('@theme static');
    expect(found.declarations).toStrictEqual([{ property: '--color-a', value: '#000000' }]);
  });

  /**
   * 주석 처리한 선언은 들어오지 않는다 — **해석기가 주석을 주석 노드로** 두기 때문이고, 꼴(줄
   * 머리)에 기대지 않는다. 그래서 주석을 걷는 사본도 두지 않는다.
   */
  it('주석 처리한 선언을 읽지 않는다', () => {
    const [found] = rulesOf(rule('.a', '/* color: #ff0000; */\n  color: var(--color-ink);'));

    expect(found.declarations).toStrictEqual([{ property: 'color', value: 'var(--color-ink)' }]);
  });

  /**
   * **r1 H-1 의 조용한 통과 셋** — 앞 판은 이 세 꼴을 블록째로 건너뛰어 변이가 81 통과로 지났다.
   * 구문으로 읽으면 세 꼴이 모두 같은 선언으로 선다.
   */
  it('한 줄 규칙의 선언을 읽는다', () => {
    const [found] = rulesOf('.a { color: var(--color-ink); background: var(--color-card); }');

    expect(found.selector).toBe('.a');
    expect(found.declarations).toStrictEqual([
      { property: 'color', value: 'var(--color-ink)' },
      { property: 'background', value: 'var(--color-card)' },
    ]);
  });

  it('블록 마지막 선언의 세미콜론이 없어도 읽는다', () => {
    const [found] = rulesOf(['.a {', '  color: var(--color-ink);', '  background: var(--color-card)', '}'].join('\n'));

    expect(found.declarations.map((one) => one.property)).toStrictEqual(['color', 'background']);
  });

  it('값이 다음 줄에 있어도 읽는다', () => {
    const [found] = rulesOf(['.a {', '  color:', '    var(--color-ink);', '}'].join('\n'));

    expect(found.declarations).toStrictEqual([{ property: 'color', value: 'var(--color-ink)' }]);
  });

  it('해석하지 못하는 입력은 던진다 — 건너뛰지 않는다', () => {
    expect(() => rulesOf('.a { color: var(--color-ink);')).toThrow();
  });

  it('중첩 at-rule 을 펼쳐 안쪽 규칙을 낸다', () => {
    const css = ['@layer base {', '@media (prefers-color-scheme: dark) {', rule(':root', '--color-a: #000000;'), '}', '}'].join('\n');

    expect(rulesOf(css).map((one) => one.selector)).toStrictEqual([':root']);
  });

  it('선언을 속성과 값으로 가른다', () => {
    const [found] = rulesOf(rule('.a', '/* 왜 */\n  color: var(--color-ink);\n  border: 1px solid var(--color-line);'));

    expect(found.declarations).toStrictEqual([
      { property: 'color', value: 'var(--color-ink)' },
      { property: 'border', value: '1px solid var(--color-line)' },
    ]);
  });
});

describe('색 리터럴 — 양성·음성', () => {
  it('토큰만 쓰면 위반이 없다', () => {
    expect(
      literalOffenders(sheet(rule('.a', 'color: var(--color-ink);', 'background: var(--color-card);'))),
    ).toStrictEqual([]);
  });

  it.each([
    ['16진', 'box-shadow: 0 1px 0 rgb(28 26 23 / 0.03);'],
    ['색 함수', 'color: rgba(0, 0, 0, 0.5);'],
    ['짧은 16진', 'background: #fff;'],
    ['oklch', 'color: oklch(0.6 0.2 30);'],
  ])('%s 리터럴이 잡힌다', (_name, declaration) => {
    expect(literalOffenders(sheet(rule('.a', declaration)))).toHaveLength(1);
  });

  /**
   * **토큰 자리 밖의 사용자 정의 속성**도 센다 — 거기 색을 정의하면 `var()` 뒤에 색을 숨기는 길이
   * 되고, 그 자리는 남은 글자를 세는 축이 보지 못한다.
   */
  it('규칙 안에서 색을 정의한 사용자 정의 속성이 잡힌다', () => {
    expect(literalOffenders(sheet(rule('.a', '--my-color: #ff0000;', 'color: var(--my-color);')))).toHaveLength(1);
  });

  it('토큰 자리의 정의는 세지 않는다 — 거기가 값이 사는 자리다', () => {
    expect(literalOffenders(rule('@theme', '--color-a: #000000;'))).toStrictEqual([]);
    // 꾸밈말이 붙은 at-rule 도 토큰 자리다 — 이름으로 가른다.
    expect(literalOffenders(rule('@theme static', '--color-a: #000000;'))).toStrictEqual([]);
  });

  it('길이를 든 사용자 정의 속성은 색이 아니다', () => {
    expect(
      literalOffenders(sheet(rule('.a', '--bv-border: 2px;', 'border: var(--bv-border) solid var(--color-line);'))),
    ).toStrictEqual([]);
  });
});

/**
 * **색 토큰을 정의할 수 있는 자리**(계약 D-27′ · verifier M-1). 앞 판의 예외는 규칙의 머리만
 * 보았고 파일도 맥락도 묻지 않았다 — 넓은 폭 전용 블록이나 둘째 시트에서 색 하나를 다시
 * 정의하면 이 층은 옛 값으로 재서 초록이었다(두 길 모두 실측에서 초록).
 */
describe('색 토큰의 정의 자리와 이름의 유일성', () => {
  const palette = { isPaletteSheet: true };
  const dark = (...declarations) =>
    ['@layer base {', '@media (prefers-color-scheme: dark) {', rule(':root', ...declarations), '}', '}'].join('\n');

  it('팔레트 파일의 무조건 블록은 정의 자리다 — 테마 블록과 뿌리 둘 다', () => {
    expect(tokenDefinitionOffenders(rule('@theme static', '--color-a: #000000;'), palette)).toStrictEqual([]);
    expect(
      tokenDefinitionOffenders(['@layer base {', rule(':root', '--color-b: #111111;'), '}'].join('\n'), palette),
    ).toStrictEqual([]);
  });

  it('이 층이 읽는 어두운 판 블록도 정의 자리다 — 같은 이름이 판마다 한 번씩은 선다', () => {
    const css = [rule('@theme static', '--color-a: #000000;'), dark('--color-a: #ffffff;')].join('\n');

    expect(tokenDefinitionOffenders(css, palette)).toStrictEqual([]);
  });

  it('그 밖의 조건 블록 안에서는 정의할 수 없다 — 넓은 폭 전용 블록', () => {
    const css = ['@media (min-width: 1024px) {', rule(':root', '--color-a: #d9d4cc;'), '}'].join('\n');

    expect(tokenDefinitionOffenders(css, palette)).toHaveLength(1);
    expect(tokenDefinitionOffenders(css, palette)[0]).toContain('정의할 수 있는 자리가 아니다');
  });

  it('팔레트 파일이 아니면 뿌리에서도 정의할 수 없다', () => {
    expect(tokenDefinitionOffenders(rule(':root', '--color-a: #d9d4cc;'))).toHaveLength(1);
  });

  it('한 판에서 둘째 정의는 위반이다 — 무조건 블록이 둘이면 뒤 층의 것이 칠해진다', () => {
    const css = [
      rule('@theme static', '--color-a: #000000;'),
      ['@layer base {', rule(':root', '--color-a: #d9d4cc;'), '}'].join('\n'),
    ].join('\n');

    expect(tokenDefinitionOffenders(css, palette)).toHaveLength(1);
    expect(tokenDefinitionOffenders(css, palette)[0]).toContain('2 번째 정의');
  });

  it('색이 아닌 눈금 토큰은 이 축이 보지 않는다', () => {
    expect(tokenDefinitionOffenders(rule(':root', '--text-24: 1.5rem;'))).toStrictEqual([]);
  });
});

/** **블록을 펼쳐 넣는 at-rule**(계약 D-30 · verifier L-2) — 그 안의 색은 어느 축에도 들지 않는다. */
describe('펼쳐 넣는 at-rule', () => {
  it('규칙 안에 선 그것을 찾는다 — 양성 대조', () => {
    expect(flattenedAtRules(sheet(rule('.a', '@apply text-[#d9d4cc];')))).toStrictEqual(['@apply text-[#d9d4cc]']);
  });

  it('없으면 빈 목록이다 — 음성 대조', () => {
    expect(flattenedAtRules(sheet(rule('.a', 'color: var(--color-ink);')))).toStrictEqual([]);
  });
});

describe('토큰이 아닌 색 — 낱말로 적은 자리', () => {
  it('낱말로 적은 색이 잡힌다', () => {
    expect(nonTokenOffenders(sheet(rule('.a', 'color: rebeccapurple;')))).toHaveLength(1);
  });

  it('허용 낱말과 수는 남지 않는다', () => {
    expect(leftoverOf('1.5px solid var(--color-line)')).toBe('');
    expect(leftoverOf('color-mix(in srgb, var(--color-card) 20%, transparent)')).toBe('');
    expect(leftoverOf('currentColor')).toBe('');
  });

  it('허용 낱말 집합과 색 속성 집합이 비어 있지 않다', () => {
    expect(ALLOWED_WORDS.size).toBeGreaterThan(10);
    expect(COLOR_PROPERTIES.has('color')).toBe(true);
    expect(COLOR_PROPERTIES.has('box-shadow')).toBe(true);
  });
});

describe('조상 후보 — 보는 꼴과 보지 않는 꼴', () => {
  it.each([
    ['.a.b', '.a'],
    ['.a .b', '.a'],
    ['.a > .b', '.a'],
    ['.bv-ddstamp.is-soon', '.bv-ddstamp'],
    ['.bv-obanner small', '.bv-obanner'],
  ])('%s 의 조상은 %s', (selector, expected) => {
    expect(ancestorSelectorOf(selector)).toBe(expected);
  });

  /** 보는 척하면 **틀린 쌍**이 서고 그 단언이 거짓이 된다 — 못 보는 꼴은 표가 받는다. */
  it.each(['.a, .b', '.a + .b', '.a ~ .b', '.a'])('%s 는 조상을 유도하지 않는다', (selector) => {
    expect(ancestorSelectorOf(selector)).toBeNull();
  });
});

describe('쌍 유도와 설명되지 않은 선언', () => {
  it('같은 규칙의 전경·배경이 쌍이 된다', () => {
    const { pairs, unexplained } = pairingOf(
      sheet(rule('.a', 'color: var(--color-ink);', 'background: var(--color-card);')),
      [],
    );

    expect(unexplained).toStrictEqual([]);
    expect(pairs).toHaveLength(1);
    expect(pairs[0].floor).toBe('text');
  });

  it('자손·수식자의 전경이 조상의 면과 쌍이 된다', () => {
    const css = sheet(
      rule('.a', 'background: var(--color-card);'),
      rule('.a .b', 'color: var(--color-ink);'),
      rule('.a.c', 'color: var(--color-ink-soft);'),
    );
    const { pairs, unexplained } = pairingOf(css, []);

    expect(unexplained).toStrictEqual([]);
    expect(pairs).toHaveLength(2);
  });

  /** **이 층의 힘** — 표에 없고 유도도 못 하는 색 선언이 남으면 붉는다. */
  it('뒷면을 유도하지 못한 전경은 설명되지 않은 것으로 센다', () => {
    const { unexplained } = pairingOf(sheet(rule('.lonely', 'color: var(--color-ink);')), []);

    expect(unexplained).toHaveLength(1);
    expect(unexplained[0]).toContain('뒷면을 유도하지 못했고');
  });

  it('표가 뒷면을 들면 그 전경이 설명된다', () => {
    const css = sheet(rule('.lonely', 'color: var(--color-ink);'));
    const table = [{ selector: '.lonely', property: 'color', against: [{ token: 'card' }], why: '면은 유틸리티가 나른다' }];
    const { pairs, unexplained } = pairingOf(css, table);

    expect(unexplained).toStrictEqual([]);
    expect(pairs).toHaveLength(1);
  });

  /** **D-3a** — 테두리는 축을 선언해야 한다. 분류가 없으면 붉는다. */
  it('축이 없는 테두리는 설명되지 않은 것으로 센다', () => {
    const { unexplained } = pairingOf(sheet(rule('.a', 'border: 1px solid var(--color-line);')), []);

    expect(unexplained).toHaveLength(1);
    expect(unexplained[0]).toContain('축이 선언되지 않았다');
  });

  it('카드·도장의 테두리는 측정 밖이다 — 쌍을 세우지 않는다', () => {
    const css = sheet(rule('.a', 'border: 1px solid var(--color-line);'));
    const table = [{ selector: '.a', property: 'border', axis: 'surface-edge', why: '묶는 선' }];
    const { pairs, unexplained } = pairingOf(css, table);

    expect(unexplained).toStrictEqual([]);
    expect(pairs).toStrictEqual([]);
  });

  it('컨트롤의 경계는 비텍스트 하한으로 선다', () => {
    const css = sheet(rule('.a', 'outline: 2px solid var(--color-ink);'));
    const table = [
      { selector: '.a', property: 'outline', axis: 'non-text', against: [{ token: 'page' }], why: '컨트롤의 경계' },
    ];
    const { pairs } = pairingOf(css, table);

    expect(pairs).toHaveLength(1);
    expect(pairs[0].floor).toBe('non-text');
  });

  it('비텍스트 축인데 견줄 뒷면이 없으면 붉는다 — 축만 적고 지나가지 못한다', () => {
    const css = sheet(rule('.a', 'outline: 2px solid var(--color-ink);'));
    const table = [{ selector: '.a', property: 'outline', axis: 'non-text', why: '뒷면을 적지 않았다' }];

    expect(pairingOf(css, table).unexplained[0]).toContain('견줄 뒷면이 없다');
  });

  /** 반투명한 값은 **뒷면을 모르면 값을 모르는 것**이다. */
  it('뒷면 없는 반투명 면은 설명되지 않은 것으로 센다', () => {
    const css = sheet(rule('.a', 'background: color-mix(in srgb, var(--color-card) 20%, transparent);'));

    expect(pairingOf(css, []).unexplained[0]).toContain('반투명한 값인데 뒷면이');
  });

  /**
   * **같은 선택자의 뒤 블록이 앞의 것을 덮는다**(계약 D-24). 브라우저가 칠하는 것은 뒤의 것이므로
   * 읽기가 앞에서 멈추면 뒤 블록의 기준 미달이 초록으로 지나간다 — 출하 스타일시트에 그 변이를
   * 심었을 때 실제로 초록이었다. 두 값이 **갈리는** 합성 CSS 로 그 뜻을 잠근다.
   */
  it('한 자리의 값은 뒤 블록의 선언이다 — 앞 블록에서 멈추지 않는다', () => {
    const css = sheet(
      rule('.a', 'background: var(--color-card);'),
      rule('.b', 'color: var(--color-ink);'),
      rule('.a', 'background: var(--color-ink);'),
    );
    const table = [
      { selector: '.a', property: 'background', axis: 'surface', why: '앞뒤 두 블록이 있는 면' },
      { selector: '.b', property: 'color', against: [{ selector: '.a', property: 'background' }], why: '그 면 위의 글자' },
    ];
    const { declarationAt, pairs } = pairingOf(css, table);

    expect(declarationAt('.a', 'background').value).toBe('var(--color-ink)');
    // 뒤 블록의 값으로 풀면 먹색 위의 먹색이다 — 앞 블록의 값으로 풀면 지나갔을 자리다.
    const options = optionsFor(css, table);
    expect(resolvedHexOf(pairs[0].background, options)).toBe(TOKENS.get('ink'));
  });

  /** 표가 **낡으면** 붉는다 — 선언이 사라졌는데 행이 남는 쪽도 막는다. */
  it('스타일시트에 없는 행이 표에 남으면 붉는다', () => {
    const table = [{ selector: '.gone', property: 'color', against: [{ token: 'card' }], why: '사라진 자리' }];

    expect(
      pairingOf(sheet(rule('.a', 'color: var(--color-ink);', 'background: var(--color-card);')), table)
        .unexplained[0],
    ).toContain('표에 있으나');
  });
});

describe('믹스 해석', () => {
  /** 정규식의 `[^)]` 로 읽던 앞 판은 `var(--color-x)` 의 닫는 괄호에서 끊겼다. */
  it('둘째 색이 토큰이어도 끝까지 읽는다', () => {
    expect(mixPartsOf('color-mix(in srgb, var(--color-accent) 40%, var(--color-line))')).toStrictEqual({
      space: 'in srgb',
      first: 'var(--color-accent)',
      percent: 40,
      second: 'var(--color-line)',
    });
  });

  it('섞은 색을 둘째 토큰 위에 푼다', () => {
    const css = sheet(rule('.a', 'border-color: color-mix(in srgb, var(--color-accent) 40%, var(--color-line));'));
    const table = [{ selector: '.a', property: 'border-color', axis: 'surface-edge', why: '묶는 선' }];
    const options = optionsFor(css, table);

    expect(resolvedHexOf({ selector: '.a', property: 'border-color' }, options)).toBe(
      compose('#c93e2e', 40, '#e9e3d8'),
    );
  });

  it('반투명한 값을 선언된 뒷면 위에 합성한다', () => {
    const css = sheet(
      rule('.back', 'background: var(--color-ink);'),
      rule('.a', 'background: color-mix(in srgb, var(--color-card) 20%, transparent);'),
    );
    const table = [
      {
        selector: '.a',
        property: 'background',
        axis: 'surface',
        backdrop: { selector: '.back', property: 'background' },
        why: '그 면 위에 산다',
      },
    ];
    const options = optionsFor(css, table);

    expect(resolvedHexOf({ selector: '.a', property: 'background' }, options)).toBe(compose('#ffffff', 20, '#1c1a17'));
  });

  /** 모르는 것을 **통과로 세지 않는다** — 뒷면이 없으면 던진다. */
  it('뒷면 없이 반투명한 값을 풀려 하면 던진다', () => {
    const css = sheet(rule('.a', 'background: color-mix(in srgb, var(--color-card) 20%, transparent);'));
    const options = { tokens: TOKENS, declarationAt: () => ({ selector: '.a', property: 'background', value: 'color-mix(in srgb, var(--color-card) 20%, transparent)' }), backdropOf: () => undefined };

    expect(() => resolvedHexOf({ selector: '.a', property: 'background' }, options)).toThrow(/뒷면/u);
    expect(css).toContain('color-mix');
  });

  it('없는 토큰을 가리키면 던진다', () => {
    const options = { tokens: TOKENS, declarationAt: () => undefined, backdropOf: () => undefined };

    expect(() => resolvedHexOf({ token: 'no-such' }, options)).toThrow(/토큰이 없다/u);
  });

  it('합성은 비율대로 섞는다', () => {
    expect(compose('#ffffff', 100, '#000000')).toBe('#ffffff');
    expect(compose('#ffffff', 0, '#000000')).toBe('#000000');
    expect(compose('#ffffff', 50, '#000000')).toBe('#808080');
  });

  it('색 토큰 참조를 차례대로 읽는다', () => {
    expect(colorRefsOf('color-mix(in srgb, var(--color-a) 40%, var(--color-b))')).toStrictEqual(['a', 'b']);
  });
});

describe('진입 모듈이 들이는 스타일시트', () => {
  it('import 줄에서 이름을 읽는다', () => {
    expect(importedStylesheetsOf("import './index.css';\nimport './redesign.css';\nimport x from './y';")).toStrictEqual([
      'index.css',
      'redesign.css',
    ]);
  });
});
