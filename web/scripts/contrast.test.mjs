import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import { describe, expect, it } from 'vitest';

import { PILL_TONE_CLASS } from '../src/components/StatusPill';

import {
  flattenedAtRules,
  importedStylesheetsOf,
  literalOffenders,
  nonTokenOffenders,
  pairingOf,
  readStylesheet,
  resolvedHexOf,
  effectOffenders,
  rulesOf,
  stylesheetPathsOf,
  tokenDefinitionOffenders,
} from './stylesheet-colors.mjs';

import {
  CARD_SEPARATION_FLOOR,
  NUMERIC_FIGURE_TOKEN,
  NON_TEXT_RATIO,
  TEXT_RATIO,
  contrastOf,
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

/** 팔레트 파일 — 이 층이 쌍의 값을 읽는 그 파일이다(위 경로와 한 자리에서 온다 · 계약 D-27′). */
const PALETTE_SHEET = 'index.css';


/**
 * **면 토큰 밖에서 서는 쌍의 수**(M18/18R-3 · 계약 D-20 · cr r1 L-4). `pairsOf` 가 `*-skin` 전수에서
 * 짝을 유도한 **뒤에** 더하는 것이 이 여덟이다: 면 둘 × 글자 둘(바탕·카드 × 본문·부드러운 글자) ·
 * 강조 짝 · 컨트롤 선 둘(바탕·카드) · 카드와 바탕의 면 차이.
 *
 * 수를 여기 둔 까닭은 그것이 **그 함수의 구조**라서다 — 그 함수가 더하는 쌍이 늘거나 줄면 아래
 * 등식이 **그 자리에서** 붉어 이 수를 다시 읽게 한다(열거를 이 주석에 두었으므로 세어 고칠 수
 * 있다). 쌍 이름을 베끼지 않는다.
 */
const FIXED_PAIRS = 8;

/**
 * 쌍 계수의 **하한**. 등식(아래)이 잡지 못하는 꼴이 하나 있어 둘을 함께 둔다: `-skin`/`-ink`
 * **짝을 통째로** 지우면 등식의 양변이 **함께** 줄어 조용하다(cr r1 L-4 가 가리킨 자리 — 앞 판은
 * 하한이 실측보다 하나 낮아 그 꼴이 하한에도 걸리지 않았다). 하한은 **올리기만** 한다.
 */
const MIN_PAIRS = 15;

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

  /**
   * **쌍 계수를 눈금에서 유도한다**(M18/18R-3 · 계약 D-20). 하한 하나만 두면 두 꼴이 조용하다:
   * ⓐ 면 토큰이 늘었는데 `pairsOf` 가 그 짝을 유도하지 못하는 꼴(계수가 하한 위에 머문다) ·
   * ⓑ 그 함수가 더하는 고정 쌍이 줄어든 꼴. 등식은 그 둘을 **그 자리에서** 잡는다.
   *
   * **하한을 대신하지는 못한다** — `-skin`/`-ink` 짝을 통째로 지우면 양변이 함께 줄어 이 등식은
   * 참이다. 그 꼴은 위 하한이 든다. 둘이 서로 다른 것을 보므로 둘 다 둔다.
   *
   * 수를 손으로 적지 않는다: 면 토큰은 **그 파일에서** 세고 고정 쌍은 한 상수다.
   */
  it('쌍 계수가 면 토큰 수에서 유도된다 — 두 판 모두', () => {
    const palette = readPalette(cssPath);

    for (const [mode, tokens] of Object.entries(palette)) {
      const skins = [...tokens.keys()].filter((one) => one.endsWith('-skin'));

      // 비공허가 비교 앞에 선다 — 면 토큰을 못 읽었으면 아래 등식이 고정 쌍 수만 재게 된다.
      expect(skins.length, `${mode}: 면 토큰을 하나도 읽지 못했다`).toBeGreaterThan(0);
      expect(pairsOf(tokens).length, `${mode}: 쌍 계수가 면 ${skins.length} + 고정 ${FIXED_PAIRS} 와 다르다`).toBe(
        skins.length + FIXED_PAIRS,
      );
    }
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
 * **스타일시트 층의 선언 표**(M18/18R-2 · 계약 D-3′ⓐ · D-3a).
 *
 * 18R-1 은 쌍 **둘**을 직접 적었고 계약이 그것을 임시라 적었다(D-18). 이제 쌍은 스타일시트에서
 * **유도한다** — 같은 규칙의 전경·배경, 자손 선택자, 같은 요소의 수식자. 이 표가 드는 것은 기계가
 * 유도하지 못하는 자리뿐이고, **표 밖에 설명되지 않은 색 선언이 남으면 붉는다**(그것이 이 층의
 * 힘이다: 새 규칙이 색을 들고 조용히 모집단을 벗어나지 못한다).
 *
 * 행에 **값을 적지 않는다** — 자리(선택자·속성)만 적고 색은 스타일시트에서 읽는다. 값을 베끼면
 * 그 단언은 「이 두 값의 대비가 기준을 넘는다」만 말하고 **규칙이 그 색을 쓰는가**는 말하지 않는다.
 *
 * 축 셋의 뜻:
 *   · `surface-edge` — 내용을 **묶는** 테두리(카드 · 도장). 측정 밖이다 — 「선이 둘이다」는 팀장
 *     판정(2026-11-20)의 적용이고, 그 근거는 `index.css` 가 든다. 컨트롤의 경계만 3:1 로 잰다.
 *   · `decoration` — 면의 「아래」를 말하는 장식. 글자도 컨트롤의 경계도 아니다.
 *   · `surface` — 면만 선언한 자리. 반투명하면 **뒷면**을 함께 선언한다(그래야 값이 선다).
 */
const STYLESHEET_TABLE = {
  'index.css': [
    {
      selector: ':focus-visible',
      property: 'outline',
      axis: 'non-text',
      against: [{ token: 'page' }, { token: 'card' }],
      why: '포커스 테두리는 **컨트롤의 경계**다 — 두 면 위에 선다',
    },
  ],
  'redesign.css': [
    { selector: '.bv-mcard', property: 'box-shadow', axis: 'decoration', why: '카드 아래의 그림자' },
    { selector: '.bv-ddstamp', property: 'border', axis: 'surface-edge', why: '도장을 묶는 선' },
    { selector: '.bv-ddstamp.is-soon', property: 'border-color', axis: 'surface-edge', why: '같은 도장의 다른 상태' },
    { selector: '.bv-ddstamp.is-calm', property: 'border-color', axis: 'surface-edge', why: '같은 도장의 다른 상태' },
    { selector: '.bv-count', property: 'border', axis: 'surface-edge', why: '카운트다운 카드를 묶는 선' },
    { selector: '.bv-res-stamp', property: 'border', axis: 'surface-edge', why: '도장을 묶는 선' },
    {
      selector: '.bv-obanner small',
      property: 'color',
      backdrop: { selector: '.bv-obanner', property: 'background' },
      why: '알파로 가라앉힌 글자 — 뒤집힌 띠의 면 위에서 값이 선다',
    },
    {
      selector: '.bv-track',
      property: 'background',
      axis: 'surface',
      backdrop: { selector: '.bv-obanner', property: 'background' },
      why: '띠는 그 면 위에 산다 — 선택자가 묶지 않는다(JSX 가 묶는다)',
    },
    {
      selector: '.bv-track > span',
      property: 'background',
      against: [{ selector: '.bv-track', property: 'background' }],
      why: '진행률 채움은 **띠 위의 비텍스트 전경**이다(18R-1 은 뒷면을 띠의 면이 아니라 그 아래 면으로 근사했다)',
    },
    {
      selector: '.bv-tabbar',
      property: 'background',
      axis: 'surface',
      backdrop: { token: 'page' },
      why: '탭바는 바탕 위에 떠 있다',
    },
    {
      selector: '.bv-tabbar',
      property: 'backdrop-filter',
      axis: 'decoration',
      why: '고정 띠가 뒤를 흐린다 — **이 층도 둘째 층도 그 뒷면을 모른다**(화면에서 그 뒤에 놓인 것은 DOM 조상이 아니다). 재지 않는 자리임을 표가 들어 둔다(r1 H-2 · 알려진 제한)',
    },
    {
      selector: '.bv-res-grid .l',
      property: 'color',
      against: [{ token: 'card' }],
      why: '격자는 카드 안에 산다 — 그 면은 유틸리티가 나르므로 CSS 에서 읽을 수 없다(둘째 층이 실제로 잰다)',
    },
  ],
};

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

describe('스타일시트 층 — 색이 토큰에서 오고 쌍이 유도된다 (M18/18R-2)', () => {
  const palette = readPalette(cssPath);
  const srcDir = resolve(dirname(fileURLToPath(import.meta.url)), '..', 'src');
  const sheets = stylesheetPathsOf(srcDir);

  /**
   * **모집단은 파일 이름 하나가 아니다**(사후 리뷰 M-25 — 리디자인이 색을 다른 파일에 두어 게이트의
   * 손이 닿지 않았다). `src` 아래 스타일시트를 훑고, 그 집합이 **진입 모듈이 들이는 집합**과 같은지
   * 본다 — 훑기만 하면 들이지 않는 파일을 재고, 들이는 것만 보면 훑기가 빠뜨린 파일을 놓친다.
   */
  it('훑은 스타일시트 집합 == 진입 모듈이 들이는 집합', () => {
    const imported = importedStylesheetsOf(readFileSync(resolve(srcDir, 'main.tsx'), 'utf8'));

    expect(sheets.length, '스타일시트를 하나도 찾지 못했다').toBeGreaterThan(1);
    expect([...sheets].sort()).toStrictEqual([...imported].sort());
  });

  /**
   * **네 축의 모집단도 그 유도다**(계약 D-28 · verifier M-2). 앞 판은 넷이 파일 이름 둘의
   * 열거였다 — 새 시트가 들어오면 붉기는 했으나 사유가 「표에 그 키가 없다」는 `TypeError` 였고,
   * 그 오류를 보고 표에 **빈 행**을 더하는 것이 계약이 안내하는 길이었다. 그러면 그 시트의
   * 리터럴 · 이름 색 · 효과가 전부 초록이었다(실측).
   *
   * 표는 **설명된 예외만** 든다: 키가 없는 시트는 예외가 없는 시트이고, 그 시트의 색 선언은
   * 그대로 재어진다. 낡은 키(시트가 사라졌는데 남은 행)는 아래 단언이 따로 든다.
   */
  const exceptionsFor = (name) => STYLESHEET_TABLE[name] ?? [];

  it('예외 표의 키가 전부 실재하는 시트다 — 낡은 키는 빈 예외로 조용히 지나가지 않는다', () => {
    expect(Object.keys(STYLESHEET_TABLE).filter((one) => !sheets.includes(one))).toStrictEqual([]);
  });

  it.each(sheets)('%s — 색 리터럴이 토큰 자리 밖에 없다', (name) => {
    expect(literalOffenders(readStylesheet(srcDir, name))).toStrictEqual([]);
  });

  /**
   * **색 토큰을 정의할 수 있는 자리**(계약 D-27′ · verifier M-1). 팔레트 파일 안의 무조건 블록과
   * 어두운 판 블록뿐이고, 한 이름은 판마다 한 번이다.
   */
  it.each(sheets)('%s — 색 토큰의 정의 자리와 이름이 하나씩이다', (name) => {
    expect(tokenDefinitionOffenders(readStylesheet(srcDir, name), { isPaletteSheet: name === PALETTE_SHEET })).toStrictEqual(
      [],
    );
  });

  /** **블록을 펼쳐 넣는 at-rule 0**(계약 D-30 · verifier L-2) — 그 안의 색은 이 층이 보지 못한다. */
  it.each(sheets)('%s — 블록을 펼쳐 넣는 at-rule 이 없다', (name) => {
    expect(flattenedAtRules(readStylesheet(srcDir, name))).toStrictEqual([]);
  });

  it.each(sheets)('%s — 색을 내는 선언이 전부 토큰에서 온다', (name) => {
    expect(nonTokenOffenders(readStylesheet(srcDir, name))).toStrictEqual([]);
  });

  /** **표 밖에 남은 색 선언 0** — 이 층의 힘이 여기 있다(새 규칙이 조용히 모집단을 벗어나지 못한다). */
  /**
   * **색 속성 밖에서 보이는 색을 바꾸는 선언**도 표가 설명해야 한다(계약 D-14 · r1 H-1).
   *
   * 앞 판에서 `filter: contrast(0.25)` 를 글자 규칙에 심은 변이가 81 통과로 지났다 — 그 값은
   * 토큰도 리터럴도 아니라 두 축 모두의 눈 밖이었다. 값을 묻지 않고 **그 자리를 누가 알고
   * 두었는가**를 묻는다.
   */
  it.each(sheets)('%s — 설명되지 않은 색 효과 선언이 없다', (name) => {
    expect(effectOffenders(readStylesheet(srcDir, name), exceptionsFor(name))).toStrictEqual([]);
  });

  it.each(sheets)('%s — 설명되지 않은 색 선언이 없다', (name) => {
    expect(pairingOf(readStylesheet(srcDir, name), exceptionsFor(name)).unexplained).toStrictEqual([]);
  });

  /**
   * **비공허는 집합에서 센다** — 모집단이 유도이므로 색 없는 시트가 들어올 수 있고, 그 시트
   * 하나로 위 단언이 거짓 빨강이 되게 두지 않는다. 비는 것을 막는 자리는 여기다.
   */
  it('훑은 시트 전체에서 색 선언을 찾았다 — 위 단언이 공집합 위에 서지 않는다', () => {
    const counted = sheets.reduce(
      (total, name) => total + pairingOf(readStylesheet(srcDir, name), exceptionsFor(name)).colorDeclarations.length,
      0,
    );

    expect(counted).toBeGreaterThan(0);
  });

  it.each(['light', 'dark'])('%s — 스타일시트가 유도한 쌍이 기준을 넘는다', (mode) => {
    const tokens = palette[mode];
    const failing = [];
    let counted = 0;
    for (const name of sheets) {
      const cssText = readStylesheet(srcDir, name);
      // 읽기는 **유도한 쪽**이 준다 — 같은 선택자의 뒤 블록이 앞의 것을 덮는다(계약 D-24).
      const { pairs, declarationAt } = pairingOf(cssText, STYLESHEET_TABLE[name]);
      const backdropOf = (declaration) =>
        STYLESHEET_TABLE[name].find(
          (one) => one.selector === declaration.selector && one.property === declaration.property,
        )?.backdrop;
      const options = { tokens, declarationAt, backdropOf };
      for (const pair of pairs) {
        counted += 1;
        const floor = pair.floor === 'text' ? TEXT_RATIO : NON_TEXT_RATIO;
        const ratio = contrastOf(resolvedHexOf(pair.foreground, options), resolvedHexOf(pair.background, options));
        if (ratio < floor) {
          failing.push(`${name} ${pair.name} ${ratio.toFixed(2)} < ${floor}`);
        }
      }
    }

    // **비공허가 비교 앞에 선다** — 쌍을 하나도 세우지 못했으면 위 단언은 공집합 위에서 참이다.
    expect(counted, '유도한 쌍이 하나도 없다').toBeGreaterThan(5);
    expect(failing).toStrictEqual([]);
  });
});

describe('토큰끼리의 접힘 — 두 판에서 (18R-1)', () => {
  const palette = readPalette(cssPath);

  const tokenOf = (tokens, name, where) => {
    const value = tokens.get(name);
    expect(value, `${where}: --color-${name} 토큰이 없다`).toBeDefined();
    return value;
  };

  /**
   * 그림자의 색은 **두 판이 같은 값**이다(계약 D-3b) — 단언이 아니라 **구조**가 그 사실을 든다:
   * 선언이 하나뿐이고 그 하나가 색 구성 질의 **밖**에 있다. 어두운 판에만 짝을 더하는 편집은 이
   * 자리에서 멈춘다.
   *
   * 이 토큰이 `@theme` 가 아니라 저작 CSS 의 `:root` 에 사는 이유는 그 파일의 주석이 적는다
   * (유틸리티 팔레트의 일부가 아니고, 테마에 두면 생성기가 걷어 그림자가 죽는다 — 실측).
   */
  /**
   * **진입 문서의 껍질 색이 토큰과 같다**(M18/18R-2 · 계약 D-9 · 사후 리뷰 L-8).
   *
   * 그 자리는 생성기가 토큰을 풀어 주지 않는 자리라(문서의 `<head>`) 값이 **사본**으로 산다. 사본을
   * 두는 것 자체는 피할 수 없고, 묶지 않으면 바탕 토큰을 고치는 날 껍질만 옛 색으로 남는다 —
   * 앞 판은 어두운 짝조차 없어 어두운 화면에 밝은 띠가 붙어 있었다.
   */
  it('진입 문서의 껍질 색이 두 판의 바탕 토큰과 같다', () => {
    const html = readFileSync(resolve(dirname(fileURLToPath(import.meta.url)), '..', 'index.html'), 'utf8');
    const declared = new Map(
      [...html.matchAll(/<meta\s+name="theme-color"\s+media="\(prefers-color-scheme:\s*(light|dark)\)"\s+content="(#[0-9a-f]{6})"/gu)].map(
        (one) => [one[1], one[2]],
      ),
    );

    // **비공허가 비교 앞에 선다** — 선언을 못 읽었으면 아래 등식이 없는 값끼리 참이 된다.
    expect([...declared.keys()].sort(), '껍질 색 선언 둘을 읽지 못했다').toStrictEqual(['dark', 'light']);
    expect(declared.get('light')).toBe(palette.light.get('page'));
    expect(declared.get('dark')).toBe(palette.dark.get('page'));
  });

  /**
   * **숫자 꼴의 축은 토큰 하나가 든다**(cr r1 M-2 · 계약 D-18). L-14 가 손으로 적은 유틸리티
   * 클래스를 걷은 뒤 그 축을 재는 자리가 없었다 — 그 토큰을 지우면 `var()` 가 풀리지 않아
   * 열한 화면의 숫자 자리에서 등간 숫자가 **조용히 꺼진다**(글자 폭이 바뀐다).
   *
   * 여기서 드는 것은 「선언돼 있고 값이 비지 않았다」다. 「그 유틸리티를 입은 노드에서 실제로
   * 켜진다」는 여정 층이 든다(계산값으로 — 생성기가 내는 유틸리티는 저작 CSS 에 없다).
   */
  it('숫자 꼴 토큰이 선언돼 있고 값이 비지 않았다', () => {
    const declared = rulesOf(readFileSync(cssPath, 'utf8')).flatMap((rule) =>
      rule.declarations.filter((one) => one.property === `--${NUMERIC_FIGURE_TOKEN}`),
    );

    expect(declared, `--${NUMERIC_FIGURE_TOKEN} 토큰이 없다`).toHaveLength(1);
    expect(declared[0].value.trim()).not.toBe('');
  });

  it('그림자 토큰이 한 번만 선언되고 색 구성 질의 밖에 있다', () => {
    const cssText = readFileSync(cssPath, 'utf8');
    const declarations = [...cssText.matchAll(/^[ \t]*--color-shadow\s*:/gmu)];
    const darkAt = cssText.search(/@media[^{]*prefers-color-scheme/u);

    expect(declarations, '그림자 토큰의 선언이 하나가 아니다').toHaveLength(1);
    expect(darkAt, '어두운 판 블록을 찾지 못했다').toBeGreaterThan(-1);
    expect(declarations[0].index, '그림자 토큰이 어두운 판 블록 뒤에 선언됐다').toBeLessThan(darkAt);
    // 쌍 모집단에 들지 않는다 — 알파를 든 색이라 휘도 계산의 대상이 아니다.
    expect(pairsOf(palette.light).map((one) => one.name).join(' ')).not.toContain('shadow');
  });

  /**
   * **어두운 판에서 카드의 가장자리는 테두리가 진다**(M18/18R-3 · 계약 D-10).
   *
   * 「선이 둘이다」(팀장 판정 2026-11-20)는 그대로다 — 카드 선은 내용을 **묶는** 선이라 WCAG
   * 1.4.11 의 대상이 아니고, 그래서 유도된 쌍 모집단 밖이다(바로 위 「카드 테두리는 측정
   * 모집단에 없다」가 그 사실을 든다). 이 단언은 기준을 흉내 내는 것이 아니라 **어두운 판 하나에
   * 스스로 거는 래칫**이고, 사유는 측정이다:
   *
   *  · 어두운 판에서 그림자가 **접힌다** — 알파 3% 의 거의 검은 색을 어두운 면에 올리면 8비트
   *    바이트가 같아져 비 1.00 이다. 그러면 테두리가 카드의 **유일한** 가장자리다.
   *  · 면의 밝기 차로는 메울 수 없다 — **양쪽이 막혀 있다**: 카드 면을 올리면 알약·현재 자리의
   *    면과 접히고(실측 1.00 까지 내려간다) 바탕을 내리면 가라앉힌 면과 접힌다(1.02). 그 두 접힘은
   *    18R-1·18R-2 가 리뷰 지적으로 두 번 고친 자리이고, 아래 두 단언이 지금 그것을 지킨다.
   *
   * 밝은 판에는 걸지 않는다 — 거기서는 면 차와 그림자가 **함께** 서므로 테두리가 유일한
   * 가장자리가 아니고, 걸면 와이어프레임의 얇은 카드가 성립하지 않는다(그 사유는 `index.css` 가
   * 든다). 값을 여기 적지 않는다 — 면 이름만 적고 색은 그 파일에서 읽는다.
   */
  it('어두운 판에서 카드 테두리가 면·바탕 둘 다에 대해 비글자 하한을 넘는다', () => {
    const tokens = palette.dark;
    const line = tokenOf(tokens, 'line', '어두운 판의 카드 선');
    const surfaces = ['card', 'page'];

    // **비공허가 비교 앞에 선다** — 견줄 면이 비면 아래 전수 단언이 공집합 위에서 참이다.
    expect(surfaces, '카드 선을 견줄 면이 둘이 아니다').toHaveLength(2);
    const failing = surfaces
      .map((name) => ({ name, ratio: contrastOf(line, tokenOf(tokens, name, `카드 선 ↔ ${name}`)) }))
      .filter((one) => one.ratio < NON_TEXT_RATIO);

    expect(
      failing.map((one) => `line ↔ ${one.name} ${one.ratio.toFixed(2)} < ${NON_TEXT_RATIO}`),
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
