import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import { describe, expect, it } from 'vitest';

import { PILL_TONE_CLASS } from '../src/components/StatusPill';

import {
  CARD_SEPARATION_FLOOR,
  NON_TEXT_RATIO,
  TEXT_RATIO,
  contrastOf,
  declaredTokenOf,
  failingPairs,
  pairsOf,
  paletteOf,
  readPalette,
} from './contrast.mjs';

/**
 * 대비 게이트의 짝 test(M14/14A).
 *
 * 재는 대상은 **출하 `index.css` 그 파일**이고 값을 여기 복사하지 않는다 — 복사하면 파일을
 * 고쳐도 게이트가 옛 값을 재고, 그 둘이 갈린 날 아무도 붉지 않는다.
 *
 * 0 건이 「막았다」는 뜻이려면 **쌍이 실제로 섰다**는 것이 함께 서야 한다. 그래서 라이트·다크
 * 두 블록을 찾았는지, 쌍 계수가 하한을 넘는지, 유도한 쌍마다 두 토큰이 다 있는지를 단언한다.
 */
const cssPath = resolve(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'index.css');
/** 리디자인 스타일시트 — **쓰는 토큰**을 여기서 읽는다(토큰의 값은 위 파일이 든다). */
const redesignPath = resolve(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'redesign.css');

/** 어조 여섯 + 면 둘 × 글자 둘 + 강조 + 컨트롤 선 둘 + 면 차이 = 열넷. 하한이라 늘면 따라 오른다. */
const MIN_PAIRS = 13;

describe('출하 팔레트', () => {
  it('라이트에서 기준을 넘지 못하는 쌍이 없다', () => {
    expect(failingPairs(readPalette(cssPath).light)).toStrictEqual([]);
  });

  it('다크에서 기준을 넘지 못하는 쌍이 없다', () => {
    expect(failingPairs(readPalette(cssPath).dark)).toStrictEqual([]);
  });
});

describe('비공허 — 쌍이 실제로 섰다', () => {
  it('두 블록을 **파일에서** 찾았다', () => {
    const { light, dark } = readPalette(cssPath);

    expect(light.size).toBeGreaterThan(0);
    expect(dark.size).toBeGreaterThan(0);
  });

  it('두 블록 모두 쌍 계수가 하한을 넘는다', () => {
    const { light, dark } = readPalette(cssPath);

    expect(pairsOf(light).length).toBeGreaterThanOrEqual(MIN_PAIRS);
    expect(pairsOf(dark).length).toBeGreaterThanOrEqual(MIN_PAIRS);
  });

  it('유도한 쌍마다 두 토큰이 다 선다 — 값이 비면 읽기가 던진다', () => {
    for (const tokens of Object.values(readPalette(cssPath))) {
      for (const pair of pairsOf(tokens)) {
        expect(pair.background.length).toBeGreaterThan(0);
        expect(pair.foreground.length).toBeGreaterThan(0);
      }
    }
  });

  /** 다크는 **상속을 접은 뒤** 선다 — 다크 블록이 재선언하지 않은 토큰도 쌍에 든다. */
  it('다크가 라이트의 토큰 집합을 덮는다', () => {
    const { light, dark } = readPalette(cssPath);

    for (const name of light.keys()) {
      expect(dark.has(name), name).toBe(true);
    }
  });

  /** 축이 셋이다 — 본문 글자 · 컨트롤 경계 · **면 차이**(접근성 기준이 아니라 래칫). */
  it('세 축이 서로 다른 기준을 쓴다', () => {
    const floors = new Set(pairsOf(readPalette(cssPath).light).map((one) => one.floor));

    expect(floors).toStrictEqual(new Set([TEXT_RATIO, NON_TEXT_RATIO, CARD_SEPARATION_FLOOR]));
  });

  /**
   * **카드 테두리는 측정 밖이다**(팀장 판정). 그 사실이 글로만 있지 않도록 모집단에서 그
   * 이름이 **없다는 것**을 센다 — 다시 들어오면 이 단언이 먼저 말한다.
   */
  it('카드 테두리는 측정 모집단에 없다', () => {
    const names = pairsOf(readPalette(cssPath).light).map((one) => one.name);

    expect(names.filter((one) => one.startsWith('line/'))).toStrictEqual([]);
    expect(names.filter((one) => one.startsWith('control-line/'))).toHaveLength(2);
  });
});

/** 합성 CSS — 술어 자신의 대조. 출하 트리를 건드리지 않는다. */
const synthetic = (light, dark = '') => `
@theme {
${Object.entries(light)
  .map(([name, value]) => `  --color-${name}: ${value};`)
  .join('\n')}
}
@layer base {
  @media (prefers-color-scheme: dark) {
    :root {
${Object.entries(dark)
  .map(([name, value]) => `      --color-${name}: ${value};`)
  .join('\n')}
    }
  }
}
`;

const BASE = {
  page: '#f6f5f2',
  card: '#ffffff',
  ink: '#111111',
  'ink-soft': '#444444',
  line: '#d9d6cf',
  'control-line': '#767676',
  accent: '#0f5f5a',
  'accent-ink': '#ffffff',
  'neutral-skin': '#eeeeee',
  'neutral-ink': '#333333',
};

describe('양성·음성 대조 — 술어 자신', () => {
  it('기준을 넘는 팔레트는 빈 목록이다', () => {
    expect(failingPairs(paletteOf(synthetic(BASE)).light)).toStrictEqual([]);
  });

  it('일부러 떨어뜨린 글자색이 잡힌다', () => {
    const found = failingPairs(paletteOf(synthetic({ ...BASE, 'neutral-ink': '#bbbbbb' })).light);

    expect(found).toHaveLength(1);
    expect(found[0]).toContain('neutral skin/ink');
  });

  /** 컨트롤 선은 **비텍스트 기준**이라 텍스트 기준으로 재면 붉어야 할 것이 지나거나 그 반대가 된다. */
  it('컨트롤 선이 비텍스트 기준에 못 미치면 잡힌다', () => {
    const found = failingPairs(paletteOf(synthetic({ ...BASE, 'control-line': '#e5e5e5' })).light);

    expect(found.filter((one) => one.startsWith('control-line/'))).toHaveLength(2);
  });

  it('컨트롤 선이 텍스트 기준에는 못 미쳐도 비텍스트 기준을 넘으면 지난다 — 축을 섞지 않는다', () => {
    const found = failingPairs(paletteOf(synthetic({ ...BASE, 'control-line': '#8c8c8c' })).light);

    expect(found.filter((one) => one.startsWith('control-line/'))).toStrictEqual([]);
    expect(contrastOf('#8c8c8c', '#ffffff')).toBeLessThan(TEXT_RATIO);
  });

  /** **카드 테두리는 아무리 옅어도 지난다** — 측정 밖이라는 판정이 거동으로 선다. */
  it('카드 테두리가 옅어도 붉지 않는다', () => {
    expect(failingPairs(paletteOf(synthetic({ ...BASE, line: '#fdfdfc' })).light)).toStrictEqual([]);
  });

  /** 대신 **면 차이**가 사라지면 붉는다 — 카드가 바탕에 녹는 퇴행을 그 축이 받는다. */
  it('카드와 바탕이 같은 값이면 붉는다', () => {
    const found = failingPairs(paletteOf(synthetic({ ...BASE, page: '#ffffff' })).light);

    expect(found.filter((one) => one.includes('면 차이'))).toHaveLength(1);
  });

  it('짝 없는 skin 은 던진다 — 쌍이 조용히 모집단에서 빠지지 않는다', () => {
    const withoutInk = Object.fromEntries(Object.entries(BASE).filter(([name]) => name !== 'neutral-ink'));

    expect(() => pairsOf(paletteOf(synthetic(withoutInk)).light)).toThrow(/neutral-ink/u);
  });

  it('다크 블록이 없으면 던진다', () => {
    expect(() => paletteOf('@theme { --color-page: #ffffff; }')).toThrow(/다크/u);
  });

  it('라이트 블록이 없으면 던진다', () => {
    expect(() => paletteOf('@media (prefers-color-scheme: dark) { :root { --color-page: #000000; } }')).toThrow(
      /라이트/u,
    );
  });

  it('hex 가 아닌 값은 던진다 — 읽지 못한 값을 통과로 세지 않는다', () => {
    expect(() => failingPairs(paletteOf(synthetic({ ...BASE, ink: 'var(--something)' })).light)).toThrow(/hex/u);
  });

  /**
   * 주석 **처리한 선언**이 쌍 수를 부풀리지 않는다(설계 검토 우회 C-5). 같은 줄 앞에 표지가
   * 있으면 줄 머리 규칙이 그것을 받는다 — 주석 표지를 인자로 자르지 않고도 선다.
   */
  it('주석 처리한 선언은 읽지 않는다', () => {
    const css = synthetic(BASE).replace('@theme {', '@theme {\n  /* --color-fake-skin: #000000; */');

    expect(paletteOf(css).light.has('fake-skin')).toBe(false);
  });

  /** 줄 머리가 아닌 선언도 읽지 않는다 — 값 뒤에 이어 붙인 꼴이 쌍을 만들지 않는다. */
  it('줄 가운데의 선언 꼴은 읽지 않는다', () => {
    const css = synthetic(BASE).replace('@theme {', '@theme {\n  color: red; --color-fake-skin: #000000;');

    expect(paletteOf(css).light.has('fake-skin')).toBe(false);
  });
});

/**
 * **리디자인 스타일시트가 만든 쌍 셋**(M18/18R-1 · 사후 리뷰 H-6 · M-13 · M-14 · M-15).
 *
 * 이 쌍들은 위 `pairsOf()` 의 유도 규칙 **밖**이다 — 그 규칙은 같은 어조의 `*-skin`/`*-ink`,
 * 면 둘 × 글자 둘, 강조 짝, 컨트롤 선만 세우고, 리디자인은 그 밖의 조합을 만들었다(강조색을
 * 다른 어조의 면에 · 뒤집힌 띠 위에 · 불투명도로 합성). 그래서 CI 가 초록인 채로 넷이 기준에
 * 못 미쳤다: 밝은 판 4.31 · 어두운 판 2.16 · 합성 2.78/4.00.
 *
 * **여기 직접 두는 것은 임시다**(D-18) — 모집단을 리디자인 스타일시트까지 넓히는 일은 뒤 slice 의
 * 몫이고, 그때 이 표는 유도로 접힌다. 값을 적지 않고 **토큰 이름**으로 적는 것이 그 접힘의 전제다.
 *
 * 두 판을 **함께** 잰다: 셋 가운데 하나는 밝은 판에서만, 하나는 어두운 판에서만 무너졌다 —
 * 한 판만 재면 그 가운데 하나를 지나보낸다.
 */
/**
 * **전경과 배경을 스타일시트에서 읽는다.** 쌍을 손으로 적으면 그 단언은 「이 두 토큰의 대비가
 * 기준을 넘는다」만 말하고 **규칙이 그 토큰을 쓰는가**는 말하지 않는다 — 앞 판으로 되돌리는
 * 변이가 조용히 지나간다. 자리마다 선택자와 속성을 적고, 토큰은 그 자리에서 읽어 온다.
 */
const REDESIGN_RULE_PAIRS = [
  {
    name: '카운트다운 카드의 수',
    foreground: { selector: '.bv-count .n', property: 'color' },
    background: { selector: '.bv-count {', property: 'background' },
    floor: TEXT_RATIO,
  },
  {
    name: '시작하기 띠의 진행률 채움',
    foreground: { selector: '.bv-track > span', property: 'background' },
    background: { selector: '.bv-obanner {', property: 'background' },
    floor: NON_TEXT_RATIO,
  },
];

/**
 * 가라앉힌 카드의 글자 — 전경은 유틸리티 클래스가 나르고(공유 카드와 부재의 얼굴), 배경은 카드의
 * 면 표가 나른다. 그 둘을 CSS 에서 읽을 수 없으므로 **이름으로** 적고, 「불투명도로 흐리지
 * 않는다 · 그 면을 쓴다」는 꼴은 화면 test 가 구조로 든다(두 층이 겹쳐 닫는다).
 */
const MUTED_CARD_PAIRS = [
  { name: '가라앉힌 카드의 제목', foreground: 'ink', background: 'card-muted', floor: TEXT_RATIO },
  { name: '가라앉힌 카드의 글자', foreground: 'ink-soft', background: 'card-muted', floor: TEXT_RATIO },
  { name: '가라앉힌 카드의 부재 글자', foreground: 'absent-ink', background: 'card-muted', floor: TEXT_RATIO },
];

/**
 * **가라앉힌 면이 어느 면과도 접히지 않는다**(수정 라운드 1 — cr r1 M-1 · 라운드 2 — M-4).
 *
 * 첫 판은 가라앉힌 카드에 중립 어조의 면을 빌렸는데, 중립·부재 알약의 바탕이 **같은 토큰**이라
 * 그 카드 위의 배지가 바탕과 한 면이 되어 알약의 모양이 사라졌다 — 이 slice 가 사이드바에서 닫은
 * 접힘과 같은 꼴이다. 하한과 사유는 현재 자리의 면과 같다.
 *
 * **모집단은 어조 표에서 유도한다**(라운드 2). 첫 고침은 손으로 고른 둘(중립·부재)만 보았고,
 * 그래서 어두운 판에서 **적합 알약과 1.001** 로 접힌 것을 단언이 보지 못했다 — D-2 가 취소
 * 카드에서도 판정 슬롯을 세우라 했으므로 「취소 + 면허 적합」이 바로 그 그림이다. 화면 test 가
 * 금지 클래스 집합을 유도하는 **같은 표**를 여기서도 읽어, 어조가 늘면 이 단언도 함께 는다.
 */
const PILL_SURFACE_TOKENS = [
  ...new Set(
    Object.values(PILL_TONE_CLASS)
      .flatMap((one) => one.split(' '))
      .filter((one) => one.startsWith('bg-'))
      .map((one) => one.slice('bg-'.length)),
  ),
];

/** 알약의 면 전부 + 보통 카드 · 바탕 · 현재 자리의 면. */
const MUTED_SURFACE_OTHERS = [...PILL_SURFACE_TOKENS, 'card', 'page', 'selected-skin'];

/**
 * **선택 어조는 다른 면이다**(사후 리뷰 M-15). 「지금 서 있는 자리」가 중립·부재와 같은 값이면
 * 비활성 항목에 마우스를 올린 순간 활성 항목과 **같은 면**이 되고, 보는 사람이 현재 자리를 잃는다
 * (보조기술은 `aria-current` 로 괜찮다 — 눈만 잃는다).
 *
 * 하한은 카드와 바탕을 가르는 그 하한과 같다: 3:1 을 흉내 내는 것이 아니라 **두 면이 같은 값으로
 * 접히는 퇴행**을 막는 축이다.
 */
const SELECTED_SURFACE_PAIRS = [
  { name: '현재 자리 ↔ hover 면', other: 'neutral-skin' },
  { name: '현재 자리 ↔ 부재 면', other: 'absent-skin' },
];

describe('리디자인이 만든 쌍 — 두 판에서 직접', () => {
  const palette = readPalette(cssPath);
  const redesignCss = readFileSync(redesignPath, 'utf8');

  const tokenOf = (tokens, name, where) => {
    const value = tokens.get(name);
    expect(value, `${where}: --color-${name} 토큰이 없다`).toBeDefined();
    return value;
  };

  it.each(['light', 'dark'])('%s 에서 스타일시트가 쓰는 쌍이 기준을 넘는다', (mode) => {
    const tokens = palette[mode];

    expect(REDESIGN_RULE_PAIRS.length, '표가 비면 아래가 공허하다').toBeGreaterThan(1);
    const failing = REDESIGN_RULE_PAIRS.map((pair) => {
      const foreground = declaredTokenOf(redesignCss, pair.foreground.selector, pair.foreground.property);
      const background = declaredTokenOf(redesignCss, pair.background.selector, pair.background.property);
      const ratio = contrastOf(tokenOf(tokens, foreground, pair.name), tokenOf(tokens, background, pair.name));
      return { ...pair, foreground, background, ratio };
    }).filter((pair) => pair.ratio < pair.floor);

    expect(
      failing.map((pair) => `${pair.name} ${pair.foreground}/${pair.background} ${pair.ratio.toFixed(2)} < ${pair.floor}`),
    ).toStrictEqual([]);
  });

  it.each(['light', 'dark'])('%s 에서 가라앉힌 카드의 글자가 기준을 넘는다', (mode) => {
    const tokens = palette[mode];

    expect(MUTED_CARD_PAIRS.length, '표가 비면 아래가 공허하다').toBeGreaterThan(1);
    const failing = MUTED_CARD_PAIRS.map((pair) => ({
      ...pair,
      ratio: contrastOf(tokenOf(tokens, pair.foreground, pair.name), tokenOf(tokens, pair.background, pair.name)),
    })).filter((pair) => pair.ratio < pair.floor);

    expect(failing.map((pair) => `${pair.name} ${pair.ratio.toFixed(2)} < ${pair.floor}`)).toStrictEqual([]);
  });

  it.each(['light', 'dark'])('%s 에서 가라앉힌 면이 어느 면과도 접히지 않는다', (mode) => {
    const tokens = palette[mode];
    const muted = tokenOf(tokens, 'card-muted', '가라앉힌 면');

    // **비공허 선행** — 어조 표의 행마다 면 하나를 받았는가(둘이 같은 면을 쓰면 여기서 붉는다).
    expect(PILL_SURFACE_TOKENS, '어조 표에서 면을 전부 받지 못했다').toHaveLength(
      Object.keys(PILL_TONE_CLASS).length,
    );
    const collapsed = MUTED_SURFACE_OTHERS.map((name) => {
      const other = tokenOf(tokens, name, `가라앉힌 면 ↔ ${name}`);
      return { name, value: other, ratio: contrastOf(muted, other) };
    }).filter((pair) => pair.value === muted || pair.ratio < CARD_SEPARATION_FLOOR);

    expect(collapsed.map((pair) => `${pair.name} ${pair.ratio.toFixed(3)}`)).toStrictEqual([]);
  });

  it.each(['light', 'dark'])('%s 에서 현재 자리의 면이 중립·부재와 접히지 않는다', (mode) => {
    const tokens = palette[mode];
    const selected = tokenOf(tokens, 'selected-skin', '현재 자리');

    const collapsed = SELECTED_SURFACE_PAIRS.map((pair) => {
      const other = tokenOf(tokens, pair.other, pair.name);
      return { ...pair, value: other, ratio: contrastOf(selected, other) };
    }).filter((pair) => pair.value === selected || pair.ratio < CARD_SEPARATION_FLOOR);

    expect(collapsed.map((pair) => `${pair.name} ${pair.ratio.toFixed(3)}`)).toStrictEqual([]);
  });
});
