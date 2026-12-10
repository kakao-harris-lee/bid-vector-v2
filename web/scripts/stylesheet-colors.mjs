// 스타일시트가 **색을 어떻게 내는가** — 대비 게이트의 첫째 층(M18/18R-2, 계약 D-3′ⓐ · D-3a).
//
// 둘째 층(여정)이 **보이는 글자**의 계산값을 재고, 이 층은 그 앞에서 **구조**를 잰다: 색이 토큰에서
// 오는가 · 어느 쌍이 서는가 · 표 밖에 설명되지 않은 색 선언이 남지 않았는가.
//
// 왜 두 층인가(사후 리뷰 M-25 · M-13 · H-6): `contrast.mjs` 의 쌍 유도는 `index.css` 의 토큰
// **선언**에서 쌍을 만들고, 리디자인은 그 유도 밖의 조합을 다른 파일에 두었다 — 강조색을 다른
// 어조의 면에, 뒤집힌 띠 위에, 불투명도로 합성해서. 그래서 CI 가 초록인 채로 넷이 기준에 못
// 미쳤다. 이 층은 그 **파일**을 모집단에 넣고, 둘째 층은 **유틸리티가 나르는 전경**까지 넣는다.
//
// **낡는 좌표를 쓰지 않는다**: 표는 선택자와 속성 이름으로 적고 색 **값**은 스타일시트에서 읽는다.
// 값을 베끼면 그 단언은 「이 두 값의 대비가 기준을 넘는다」만 말하고 **규칙이 그 색을 쓰는가**는
// 말하지 않는다 — 18R-1 이 같은 사유로 선택자·속성에서 토큰을 읽는 자리를 세웠고, 이 층이
// 그것을 **유도**로 접었다(그 함수는 쓰는 자리가 없어져 걷었다).
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, relative, resolve } from 'node:path';

import { parse } from 'postcss';

import { DARK_PALETTE_QUERY } from './contrast.mjs';

/**
 * 색을 내는 속성 — 이 집합의 선언만 「토큰이어야 한다」와 쌍 유도의 대상이다.
 *
 * **열거이지만 닫힌 열거다**: 빠진 속성의 실패 모양은 「그 선언이 모집단 밖」이므로, 아래
 * [literalOffenders] 가 **속성과 무관하게** 색 리터럴 전수를 따로 센다 — 열거가 모자라도 리터럴은
 * 그 축에서 잡힌다. 이 집합이 정하는 것은 **쌍을 어디서 세울지**다.
 */
export const COLOR_PROPERTIES = new Set([
  'color',
  'background',
  'background-color',
  'border',
  'border-color',
  'border-top-color',
  'border-right-color',
  'border-bottom-color',
  'border-left-color',
  'outline',
  'outline-color',
  'box-shadow',
  'text-shadow',
  'fill',
  'stroke',
  'caret-color',
  'accent-color',
  'text-decoration-color',
  'column-rule-color',
  // **그림 배경과 글자 칠**(r1 H-1 · H-2 ⓒ 의 실측): 둘 다 보이는 색을 내는데 앞 판의 집합 밖이라
  // `background-image: linear-gradient(white, gainsboro)` 가 조용히 지났다. 이름 색은 아래
  // [leftoverOf] 가 「남은 글자」로 받으므로 속성이 집합에 들어오는 것만으로 닫힌다.
  'background-image',
  '-webkit-text-fill-color',
  // **글자 윤곽선**(cr r2 L-f) — 칠의 바로 옆 형제이고, 흰 면 위 검은 글자에 흰 윤곽선을 두르면
  // 글자가 지워진다. 앞 판은 두 집합 어디에도 없어 두 층이 모두 조용했다.
  '-webkit-text-stroke',
  '-webkit-text-stroke-color',
  // 테두리 약식 — 색을 담을 수 있다.
  'border-top',
  'border-right',
  'border-bottom',
  'border-left',
  'text-decoration',
  'column-rule',
]);

/**
 * **색 속성 밖에서 보이는 색을 바꾸는** 선언(계약 D-14). 거르개 · 섞는 방식 · 배경 자르기는 값이
 * 토큰이 아니라 **함수·낱말**이라 위의 축으로는 재지지 않는데, 그 선언 하나가 화면의 대비를 통째로
 * 바꾼다(r1 H-1 의 변이 `filter: contrast(0.25)` 가 81 통과로 지났다).
 *
 * 그래서 이 집합의 선언은 **표가 설명해야** 한다 — 설명되지 않으면 붉는다. 값을 묻지 않는 것이
 * 요점이다: 무엇이 들었든 「이 자리가 색을 바꾼다는 것을 누가 알고 두었는가」를 묻는다.
 */
export const COLOR_EFFECT_PROPERTIES = new Set([
  'filter',
  'backdrop-filter',
  'mix-blend-mode',
  'background-blend-mode',
  'background-clip',
  'text-shadow',
]);

/** 전경·배경으로 **쌍을 세우는** 속성. */
const FOREGROUND_PROPERTIES = new Set(['color', 'fill', 'stroke']);
const BACKGROUND_PROPERTIES = new Set(['background', 'background-color']);
const BORDER_PROPERTIES = new Set([
  'border',
  'border-color',
  'border-top-color',
  'border-right-color',
  'border-bottom-color',
  'border-left-color',
  'outline',
  'outline-color',
  'column-rule-color',
]);
const DECORATION_PROPERTIES = new Set(['box-shadow', 'text-shadow']);

/**
 * 색이 아닌 낱말 — 값에서 걷어낸다. 빠진 낱말의 실패 모양은 **시끄러운 거짓 빨강**이다(색이
 * 아닌 글자가 남아 「토큰이 아니다」로 붉는다) — 조용한 통과가 아니므로 그 자리에서 드러난다.
 * 이 저장소가 게이트 술어에서 늘 고르는 쪽이다.
 */
export const ALLOWED_WORDS = new Set([
  'transparent',
  'currentcolor',
  'inherit',
  'initial',
  'unset',
  'revert',
  'none',
  'solid',
  'dashed',
  'dotted',
  'double',
  'groove',
  'ridge',
  'inset',
  'outset',
  'hidden',
  'thin',
  'medium',
  'thick',
  'in',
  'srgb',
  'oklab',
  'oklch',
  'important',
]);

/** 색 리터럴의 꼴 — 16진·색 함수. `var()` 와 `color-mix()` 는 이 꼴이 아니다. */
const COLOR_LITERAL = /#[0-9a-f]{3,8}\b|\b(?:rgba?|hsla?|hwb|lab|lch|oklab|oklch|color|light-dark)\s*\(/iu;

/**
 * 규칙 전수 — **CSS 구문으로** 읽는다(계약 D-14).
 *
 * 앞 판은 줄의 꼴에 기대어 읽었다: 규칙을 여는 중괄호는 「줄의 마지막 글자」여야 하고 선언은
 * 「줄 머리의 `속성: 값;`」이어야 했다. 그 전제를 강제하는 서식기가 이 저장소에 **없다**(의존성에
 * prettier·stylelint 0 건 · eslint 설정이 받는 확장자는 ts·tsx·mjs·js 뿐 — 실측). 그래서 세 꼴이
 * **블록째로** 모집단에서 빠졌고 변이 셋이 조용히 지났다(r1 H-1):
 *
 *  · 한 줄 규칙 — `.a { color: #d9d4cc; background: #ffffff; }`
 *  · 블록 마지막 선언의 세미콜론 생략 — 유효한 CSS 다
 *  · 값을 다음 줄에 적기
 *
 * 지금은 자물쇠 파일에 이미 있던 해석기(번들러가 끌고 오는 그것 · 명시 의존으로 올렸고 판을
 * 고정했다)가 읽는다. **해석하지 못하는 입력은 던진다** — 건너뛰지 않는다.
 *
 * 주석은 해석기가 주석 노드로 두므로 **걷어낼 필요가 없다**(앞 판의 「걷기 사본을 두지 않는다」
 * 규율을 지키면서 주석 처리한 선언이 들어오지 않는다 — 꼴에 기대지 않고).
 *
 * at-rule 은 **펼친다**: 규칙을 담은 것(`@layer`·`@media`)은 그 안으로 들어가고, 선언을 바로 담는
 * 것(`@theme`)은 자기가 한 규칙으로 선다. 블록 없는 것(`@import`·`@source`)은 규칙이 아니다.
 * 중첩 규칙의 `&` 는 부모 선택자로 풀어 쌍 유도가 그 자리를 보게 한다.
 */
export function rulesOf(cssText) {
  // 해석 실패는 `CssSyntaxError` 로 **던진다**(postcss 의 기본값) — 못 읽은 입력을 통과로 세지 않는다.
  const root = parse(cssText);
  const rules = [];
  const tidy = (text) => text.replace(/\s+/gu, ' ').trim();
  const declarationsIn = (container) =>
    (container.nodes ?? [])
      .filter((one) => one.type === 'decl')
      .map((one) => ({ property: one.prop.toLowerCase(), value: tidy(one.value) }));

  const visit = (container, within, parentSelector) => {
    for (const node of container.nodes ?? []) {
      if (node.type !== 'rule' && node.type !== 'atrule') {
        continue;
      }
      const name =
        node.type === 'rule'
          ? tidy(parentSelector === null ? node.selector : node.selector.replaceAll('&', parentSelector))
          : `@${node.name}${node.params === '' ? '' : ` ${tidy(node.params)}`}`;
      // 블록 없는 at-rule — `nodes` 가 없다.
      if (node.nodes === undefined) {
        continue;
      }
      const declarations = declarationsIn(node);
      const holdsRules = node.nodes.some((one) => one.type === 'rule' || one.type === 'atrule');
      if (declarations.length > 0 || !holdsRules) {
        rules.push({ selector: name, declarations, within });
      }
      if (holdsRules) {
        visit(node, [...within, name], node.type === 'rule' ? name : parentSelector);
      }
    }
  };
  visit(root, [], null);
  return rules;
}

/**
 * 값이 가리키는 **사용자 정의 속성 전수** — 이름공간 안이든 밖이든.
 *
 * 이름공간 밖의 참조는 색을 숨기는 길이다(계약 D-19) — 그 참조가 **색을 나르는지**는 그 속성의
 * **정의**를 읽어 가른다(아래 [outOfNamespaceColorRefs]).
 */
export function customRefsOf(value) {
  return [...value.matchAll(/var\(\s*(--[a-z0-9-]+)\s*(?:,|\))/gu)].map((one) => one[1]);
}

/**
 * 사용자 정의 속성의 **정의 표** — 이름 → 값(마지막 정의가 이긴다).
 *
 * 이 층은 한 파일을 본다. 다른 파일에서 정의한 별칭은 **읽을 수 없고**, 그것을 「색이 아니다」로
 * 받지 않는다(아래가 모르는 정의를 위반으로 센다 — 모르는 것을 통과로 세지 않는다).
 */
export function customDefinitionsOf(cssText) {
  const found = new Map();
  for (const rule of rulesOf(cssText)) {
    for (const declaration of rule.declarations) {
      if (isCustomProperty(declaration.property)) {
        found.set(declaration.property, declaration.value);
      }
    }
  }
  return found;
}

/**
 * 색을 내는 값이 쓰는 **이름공간 밖의 참조** 가운데 **색을 나를 수 있는 것**.
 *
 * 정의가 색 리터럴이나 색 함수를 담거나, **정의를 읽을 수 없으면** 센다. 길이·수만 담은 정의는
 * 색을 나르지 않으므로 세지 않는다(테두리 두께를 별칭으로 둔 자리가 그 꼴이다 — 실측).
 */
export function outOfNamespaceColorRefs(value, definitions) {
  const risky = [];
  for (const name of customRefsOf(value)) {
    if (inTokenNamespace(name)) {
      continue;
    }
    const definition = definitions.get(name);
    if (definition === undefined || COLOR_LITERAL.test(definition) || leftoverOf(definition) !== '') {
      risky.push(name);
    }
  }
  return risky;
}

/** 값이 가리키는 색 토큰 이름들 — 차례대로. */
export function colorRefsOf(value) {
  return [...value.matchAll(/var\(\s*--color-([a-z0-9-]+)\s*\)/gu)].map((one) => one[1]);
}

/**
 * 값에서 토큰·허용 낱말·수·구두점을 걷은 뒤 **남은 글자**. 비어 있지 않으면 그 선언은 색을
 * 토큰에서 가져오지 않는 것이다.
 */
export function leftoverOf(value) {
  return value
    .replace(/var\(\s*--[a-z0-9-]+\s*(?:,[^()]*)?\)/gu, ' ')
    .replace(/color-mix\s*\(/gu, ' ')
    .replace(/[-+]?\d*\.?\d+(?:px|rem|em|%|deg|s|ms|fr|vh|vw|ch|ex|pt)?/gu, ' ')
    .replace(/[(),/]/gu, ' ')
    .split(/\s+/u)
    .map((one) => one.trim().toLowerCase())
    .filter((one) => one !== '' && !ALLOWED_WORDS.has(one))
    .join(' ');
}

/**
 * **눈금의 이름공간** — 토큰 자리의 예외는 이 접두로만 받는다(계약 D-19 · cr r2 N-1).
 *
 * 앞 판은 예외가 **선택자**로만 걸렸다(`@theme` 와 어두운 판의 `:root`). 그래서 그 선택자 안에
 * 이름공간 밖의 사용자 정의 속성(`--bv-x: #d9d4cc`)을 두고 색 속성에서 `var(--bv-x)` 로 쓰면
 * 리터럴 축이 그 정의를 예외로 건너뛰고, 토큰 축은 `var()` 를 **토큰으로 읽어** 조용히 지났다.
 * 그 합성을 **넓은 폭 전용 블록**에 두면 좁은 폭만 도는 여정 층도 보지 못한다 — 그 자리는 이
 * 층이 홀로 지킨다(리뷰어 실측: 변이 셋이 88 통과 exit 0).
 */
export const TOKEN_NAMESPACES = ['--color-', '--text-', '--font-'];

/** 그 이름이 눈금의 이름공간에 드는가. */
export const inTokenNamespace = (property) => TOKEN_NAMESPACES.some((one) => property.startsWith(one));

/** 사용자 정의 속성의 **정의**인가(= 토큰 자리). */
const isCustomProperty = (property) => property.startsWith('--');

/** 색 토큰의 이름공간 — 정의 자리 술어(D-27′)가 보는 것은 **색**이다(눈금의 크기·서체가 아니다). */
const COLOR_NAMESPACE = '--color-';

/**
 * 판에 따라 갈리는 at-rule. 그 안의 색 정의는 **조건이 맞을 때만** 칠해지는데 이 층은 팔레트를
 * 한 자리에서 읽으므로, 그런 정의는 이 층의 눈 밖에서 화면의 색을 바꾼다.
 */
const CONDITIONAL_AT_RULE = /^@(media|supports|container)\b/u;

/** 토큰을 정의할 수 있는 규칙의 머리 — 테마 블록과 뿌리. */
const TOKEN_SITE_HEADS = ['@theme', ':root'];

const headOf = (selector) => selector.split(/\s+/u)[0];

/**
 * **색 토큰을 정의할 수 있는 자리**(계약 D-27′). 팔레트 파일 **안**의 무조건 블록과, 이 층이
 * 어두운 판의 값을 읽는 그 블록 하나다.
 *
 * 왜 자리를 묻는가: 앞 판의 예외는 「규칙의 머리가 `:root`」였고 파일도 맥락도 묻지 않았다. 그래서
 * 넓은 폭 전용 블록이나 둘째 시트에서 색 하나를 다시 정의하면 이 층은 **옛 값으로** 재서 초록이고,
 * 좁은 폭 한 판만 도는 여정 층은 그 블록을 보지 못했다(verifier M-1 실측 — 두 길 모두 초록).
 */
function definitionSiteOf(rule, { isPaletteSheet }) {
  const conditionals = rule.within.filter((one) => CONDITIONAL_AT_RULE.test(one));
  const isDark = conditionals.length === 1 && DARK_PALETTE_QUERY.test(conditionals[0]);
  if (!isPaletteSheet || !TOKEN_SITE_HEADS.includes(headOf(rule.selector))) {
    return null;
  }
  if (conditionals.length === 0) {
    return 'light';
  }
  return isDark ? 'dark' : null;
}

/**
 * 색 토큰의 **정의 자리와 이름의 유일성**(계약 D-27′).
 *
 * 둘을 함께 센다. ⓐ 허용된 자리 밖의 정의 ⓑ 한 판에서 **두 번** 정의된 이름 — 무조건 블록이
 * 둘이면(테마 블록과 `@layer base` 의 뿌리) 뒤 층의 것이 칠해지는데 이 층은 한 자리에서 읽으므로,
 * 같은 이름의 둘째 정의가 같은 틈을 **파일 안에서** 다시 연다.
 */
export function tokenDefinitionOffenders(cssText, { isPaletteSheet = false } = {}) {
  const offenders = [];
  const seen = { light: new Map(), dark: new Map() };
  for (const rule of rulesOf(cssText)) {
    const mode = definitionSiteOf(rule, { isPaletteSheet });
    for (const declaration of rule.declarations) {
      if (!declaration.property.startsWith(COLOR_NAMESPACE)) {
        continue;
      }
      const where = `${rule.selector} { ${declaration.property} }`;
      if (mode === null) {
        offenders.push(`${where} — 색 토큰을 정의할 수 있는 자리가 아니다`);
        continue;
      }
      const count = (seen[mode].get(declaration.property) ?? 0) + 1;
      seen[mode].set(declaration.property, count);
      if (count > 1) {
        offenders.push(`${where} — 같은 판에서 ${count} 번째 정의다(이 층은 한 자리에서 읽는다)`);
      }
    }
  }
  return offenders;
}

/**
 * **블록을 펼쳐 넣는 at-rule 의 전수**(계약 D-30). 그 안의 색은 이 층이 보지 못한다 — 규칙 읽기가
 * 블록 없는 at-rule 을 건너뛰므로 거기 적힌 임의값 색은 어느 축에도 들지 않는다(verifier L-2).
 * 오늘 사용은 0 이고 그 0 을 잠근다. 필요한 날에는 그 규칙을 **구문으로 읽게 한 뒤에** 연다.
 */
export function flattenedAtRules(cssText, { names = ['apply'] } = {}) {
  const found = [];
  const visit = (container) => {
    for (const node of container.nodes ?? []) {
      if (node.type === 'atrule' && names.includes(node.name)) {
        found.push(`@${node.name}${node.params === '' ? '' : ` ${node.params.trim()}`}`);
      }
      visit(node);
    }
  };
  visit(parse(cssText));
  return found;
}

/**
 * 색 리터럴을 든 선언 전수 — **속성과 무관하게** 센다.
 *
 * 사용자 정의 속성의 정의도 센다: 토큰 자리(`@theme` 와 어두운 판의 `:root`)만 빼고, 그 밖에서
 * 색을 정의하면 `var()` 뒤에 색을 숨기는 길이 된다(그 자리는 아래 [leftoverOf] 가 못 본다).
 */
export function literalOffenders(cssText, { tokenSelectors = ['@theme', ':root'] } = {}) {
  const offenders = [];
  for (const rule of rulesOf(cssText)) {
    // at-rule 은 **이름**으로 가른다 — `@theme static` 처럼 꾸밈말이 붙는다.
    const isTokenSite = tokenSelectors.includes(rule.selector.split(/\s+/u)[0]);
    for (const declaration of rule.declarations) {
      // **이름공간까지 묻는다**(D-19) — 토큰 자리라도 눈금 이름공간 밖의 사용자 정의 속성은
      //    예외가 아니다.
      if (isCustomProperty(declaration.property) && isTokenSite && inTokenNamespace(declaration.property)) {
        continue;
      }
      if (COLOR_LITERAL.test(declaration.value)) {
        offenders.push(`${rule.selector} { ${declaration.property}: ${declaration.value} }`);
      }
    }
  }
  return offenders;
}

/** 색을 내는 선언이 **토큰을 쓰지 않는** 자리(리터럴 축의 형제 — 낱말로 적은 색을 받는다). */
export function nonTokenOffenders(cssText) {
  const offenders = [];
  for (const rule of rulesOf(cssText)) {
    for (const declaration of rule.declarations) {
      if (isCustomProperty(declaration.property) || !COLOR_PROPERTIES.has(declaration.property)) {
        continue;
      }
      const leftover = leftoverOf(declaration.value);
      if (leftover !== '') {
        offenders.push(`${rule.selector} { ${declaration.property}: ${declaration.value} } — 남은 글자 "${leftover}"`);
      }
    }
  }
  return offenders;
}

/**
 * **색 속성 밖에서 보이는 색을 바꾸는** 선언 가운데 표가 설명하지 않은 것(계약 D-14).
 *
 * 값을 묻지 않는다 — 묻는 것은 「이 자리가 색을 바꾼다는 것을 누가 알고 두었는가」다. 표의 행은
 * 다른 축과 같은 꼴(`{ selector, property, … }`)이고, 그 행이 있으면 설명된 것이다.
 */
export function effectOffenders(cssText, table) {
  const offenders = [];
  for (const rule of rulesOf(cssText)) {
    for (const declaration of rule.declarations) {
      if (!COLOR_EFFECT_PROPERTIES.has(declaration.property)) {
        continue;
      }
      const explained = table.some(
        (one) => one.selector === rule.selector && one.property === declaration.property,
      );
      if (!explained) {
        offenders.push(`${rule.selector} { ${declaration.property}: ${declaration.value} }`);
      }
    }
  }
  return offenders;
}

/**
 * 선택자의 **조상 후보** — 기계가 보는 포함 관계는 둘이다.
 *
 *  · 수식자: `.a.b` → `.a` (같은 요소의 다른 상태)
 *  · 자손: `.a .b` · `.a > .b` → `.a`
 *
 * 그 밖의 꼴(쉼표로 묶은 선택자 · 형제 결합자 · 요소 이름만)은 **보지 않는다** — 보는 척하면
 * 틀린 쌍이 서고, 그러면 그 단언이 거짓이 된다. 못 보는 자리는 표가 받는다.
 */
export function ancestorSelectorOf(selector) {
  if (selector.includes(',')) {
    return null;
  }
  const descendant = /^(\S+)\s+(?:>\s*)?\S+$/u.exec(selector);
  if (descendant !== null) {
    return descendant[1];
  }
  const modifier = /^((?:[.#][A-Za-z0-9_-]+|[A-Za-z][A-Za-z0-9_-]*))(?:[.:][A-Za-z0-9_-]+)+$/u.exec(selector);
  return modifier === null ? null : modifier[1];
}

/**
 * 쌍 유도 + **설명되지 않은 선언**.
 *
 * 표(`table`)의 행은 `{ selector, property, axis?, against?, backdrop?, why }` 다 — **값은 적지
 * 않는다**(스타일시트에서 읽는다).
 *   · `axis` — `'non-text'`(비텍스트 하한으로 잰다) · `'surface-edge'`(카드·도장의 테두리, 측정
 *     밖 — D-3a) · `'decoration'`(그림자 따위, 측정 밖) · `'surface'`(면만 선언한다).
 *   · `against` — 쌍을 세울 **뒷면들**. 자리 꼴은 `{ selector, property }`(스타일시트에서 읽는다)
 *     또는 `{ token }`(면이 유틸리티·컴포넌트에서 온다 — 그 자리는 둘째 층이 실제로 잰다).
 *   · `backdrop` — 반투명한 값을 **풀기 위한** 뒷면 하나. `transparent` 를 섞은 선언은 이것이
 *     없으면 값을 모르는 것이므로 설명되지 않은 것으로 센다.
 *
 * 돌아오는 것: `pairs`(전경·뒷면·하한) · `surfaces` · `unexplained`(유도도 표도 받지 못한 색
 * 선언 — **비어 있지 않으면 붉는다**).
 */
export function pairingOf(cssText, table) {
  const byProperty = new Map();
  const colorDeclarations = [];
  const aliased = [];
  const definitions = customDefinitionsOf(cssText);
  for (const rule of rulesOf(cssText)) {
    for (const declaration of rule.declarations) {
      if (isCustomProperty(declaration.property) || !COLOR_PROPERTIES.has(declaration.property)) {
        continue;
      }
      /*
        **이름공간 밖의 참조로 색을 나르면 설명되지 않은 선언이다**(계약 D-19). 앞 판은 그 참조가
        `colorRefsOf` 에 0 으로 읽혀 **조용히 건너뛰어졌다** — 쌍도 서지 않고 위반도 아니었다.
        정의를 읽을 수 없으면(다른 파일에 있으면) 그것도 센다.
      */
      const risky = outOfNamespaceColorRefs(declaration.value, definitions);
      if (risky.length > 0) {
        aliased.push(
          `${rule.selector} { ${declaration.property}: ${declaration.value} } — 눈금 이름공간 밖의 참조로 색을 나른다(${risky.join(' · ')})`,
        );
        continue;
      }
      if (colorRefsOf(declaration.value).length === 0) {
        continue;
      }
      const entry = { ...declaration, selector: rule.selector };
      colorDeclarations.push(entry);
      byProperty.set(`${rule.selector}|${declaration.property}`, entry);
    }
  }

  const rowOf = (selector, property) => table.find((one) => one.selector === selector && one.property === property);
  const backgroundOf = (selector) => {
    for (const property of BACKGROUND_PROPERTIES) {
      const found = byProperty.get(`${selector}|${property}`);
      if (found !== undefined) {
        return found;
      }
    }
    return undefined;
  };
  /** 반투명한 값인가 — `transparent` 를 섞으면 뒷면을 알아야 값이 선다. */
  const isTranslucent = (value) => {
    const parts = mixPartsOf(value);
    return parts !== null && parts.second.trim().toLowerCase() === 'transparent';
  };

  const pairs = [];
  const surfaces = [];
  const unexplained = [];
  const used = new Set();

  for (const declaration of colorDeclarations) {
    const key = `${declaration.selector} { ${declaration.property} }`;
    const row = rowOf(declaration.selector, declaration.property);
    if (row !== undefined) {
      used.add(`${row.selector}|${row.property}`);
    }
    const against = row?.against ?? [];
    // **측정 밖 축은 값을 풀지 않는다** — 그래서 반투명한 뒷면도 요구하지 않는다.
    const outOfMeasurement = row?.axis === 'surface-edge' || row?.axis === 'decoration';
    if (!outOfMeasurement && isTranslucent(declaration.value) && row?.backdrop === undefined) {
      unexplained.push(`${key} — 반투명한 값인데 뒷면이 선언되지 않았다`);
      continue;
    }

    if (BORDER_PROPERTIES.has(declaration.property) || DECORATION_PROPERTIES.has(declaration.property)) {
      // **분류가 없으면 붉는다**(D-3a) — 테두리와 장식은 축을 선언해야 한다.
      if (row?.axis === undefined) {
        unexplained.push(`${key} — 테두리·장식의 축이 선언되지 않았다`);
        continue;
      }
      if (row.axis === 'non-text') {
        if (against.length === 0) {
          unexplained.push(`${key} — 비텍스트 축인데 견줄 뒷면이 없다`);
          continue;
        }
        for (const other of against) {
          pairs.push({ name: `${key} ↔ ${nameOf(other)}`, foreground: declaration, background: other, floor: 'non-text' });
        }
      }
      continue;
    }

    if (FOREGROUND_PROPERTIES.has(declaration.property)) {
      const derived = backgroundOf(declaration.selector) ?? inheritedBackgroundOf(declaration.selector, backgroundOf);
      const backgrounds = against.length > 0 ? against : derived === undefined ? [] : [derived];
      if (backgrounds.length === 0) {
        unexplained.push(`${key} — 전경의 뒷면을 유도하지 못했고 표에도 없다`);
        continue;
      }
      for (const other of backgrounds) {
        pairs.push({ name: `${key} ↔ ${nameOf(other)}`, foreground: declaration, background: other, floor: 'text' });
      }
      continue;
    }

    if (BACKGROUND_PROPERTIES.has(declaration.property)) {
      // 면이 **비텍스트 전경**인 자리(띠 위의 채움)는 표가 견줄 뒷면을 든다.
      if (against.length > 0) {
        for (const other of against) {
          pairs.push({ name: `${key} ↔ ${nameOf(other)}`, foreground: declaration, background: other, floor: 'non-text' });
        }
      }
      surfaces.push(declaration);
      continue;
    }

    unexplained.push(`${key} — 쌍을 세우는 속성이 아니고 축도 없다`);
  }

  // **효과 축의 행도 「쓰인 것」이다**(계약 D-14) — 그 축은 [effectOffenders] 가 재고 이 함수는
  // 쌍을 세우지 않지만, 표는 하나다. 여기서 세지 않으면 그 행이 「낡은 행」으로 붉는다.
  for (const rule of rulesOf(cssText)) {
    for (const declaration of rule.declarations) {
      if (COLOR_EFFECT_PROPERTIES.has(declaration.property)) {
        used.add(`${rule.selector}|${declaration.property}`);
      }
    }
  }

  const stale = table
    .filter((one) => !used.has(`${one.selector}|${one.property}`))
    .map((one) => `${one.selector} { ${one.property} } — 표에 있으나 그 선언이 스타일시트에 없다`);

  /*
    **한 자리의 값은 마지막 선언이다**(계약 D-24). 같은 선택자의 블록이 둘이면 브라우저가 칠하는
    것은 **뒤의 것**이다 — 읽기가 앞의 것에서 멈추면 뒤 블록이 기준 미달의 색을 써도 초록이었다
    (18R-1 의 verifier 가 그 판에서 낸 틈이고, 이 slice 가 그 자리를 다시 쓴 뒤에도 같은 변이가
    초록이었다: 실측). `byProperty` 는 나중 선언이 앞의 것을 덮으므로 그 뜻이 그대로 선다.
  */
  const declarationAt = (selector, property) => byProperty.get(`${selector}|${property}`);

  return { pairs, surfaces, unexplained: [...unexplained, ...aliased, ...stale], colorDeclarations, declarationAt };
}

function inheritedBackgroundOf(selector, backgroundOf) {
  const ancestor = ancestorSelectorOf(selector);
  return ancestor === null ? undefined : backgroundOf(ancestor);
}

const nameOf = (spec) =>
  spec.token !== undefined ? `--color-${spec.token}` : `${spec.selector} { ${spec.property} }`;

/**
 * 한 자리의 색을 **hex 로** 푼다 — 믹스는 뒷면 위에 합성한다.
 *
 * `color-mix(in srgb, A p%, transparent)` 는 알파 p 로 뒷면 위에 얹힌 색이다. 뒷면을 모르면 그 값을
 * **모르는 것**이고, 모르는 것을 통과로 세지 않는다(그 자리는 던진다).
 */
export function resolvedHexOf(spec, { tokens, declarationAt, backdropOf }) {
  const hexOf = (name) => {
    const value = tokens.get(name);
    if (value === undefined) {
      throw new Error(`쌍을 세울 토큰이 없다: --color-${name}`);
    }
    return value;
  };
  if (spec.token !== undefined) {
    return hexOf(spec.token);
  }
  const declaration = spec.value !== undefined ? spec : declarationAt(spec.selector, spec.property);
  if (declaration === undefined) {
    throw new Error(`스타일시트에 그 선언이 없다: ${spec.selector} { ${spec.property} }`);
  }
  const refs = colorRefsOf(declaration.value);
  if (refs.length === 0) {
    throw new Error(`색 토큰을 쓰지 않는 선언이다: ${nameOf(spec)} = ${declaration.value}`);
  }
  const mix = mixPartsOf(declaration.value);
  if (mix === null) {
    return hexOf(refs[0]);
  }
  const first = colorRefsOf(mix.first);
  if (first.length === 0) {
    throw new Error(`섞는 첫째 색이 토큰이 아니다: ${declaration.value}`);
  }
  const secondRefs = colorRefsOf(mix.second);
  const back =
    mix.second.trim().toLowerCase() === 'transparent'
      ? (() => {
          const behind = backdropOf(declaration);
          return behind === undefined ? null : resolvedHexOf(behind, { tokens, declarationAt, backdropOf });
        })()
      : secondRefs.length === 1
        ? hexOf(secondRefs[0])
        : null;
  if (back === null) {
    throw new Error(`섞는 뒷면을 읽지 못했다: ${declaration.value}`);
  }
  return compose(hexOf(first[0]), mix.percent, back);
}

/**
 * `color-mix(in srgb, A p%, B)` 의 조각 — **괄호를 세며** 읽는다.
 *
 * 정규식의 `[^)]` 로 읽던 앞 판은 `var(--color-x)` 의 닫는 괄호에서 끊겨 둘째 색을 반쪽으로
 * 집었다(실측: `섞는 뒷면을 읽지 못했다`로 던졌다). 맨 층의 쉼표로 가르는 것이 요점이다.
 */
export function mixPartsOf(value) {
  const open = value.indexOf('color-mix(');
  if (open === -1) {
    return null;
  }
  const from = open + 'color-mix('.length;
  let depth = 1;
  let end = -1;
  const commas = [];
  for (let i = from; i < value.length; i += 1) {
    const ch = value[i];
    if (ch === '(') {
      depth += 1;
    } else if (ch === ')') {
      depth -= 1;
      if (depth === 0) {
        end = i;
        break;
      }
    } else if (ch === ',' && depth === 1) {
      commas.push(i);
    }
  }
  if (end === -1 || commas.length < 2) {
    return null;
  }
  const space = value.slice(from, commas[0]).trim();
  const firstPart = value.slice(commas[0] + 1, commas[1]).trim();
  const second = value.slice(commas[1] + 1, end).trim();

  /*
    **섞는 공간이 이 게이트의 산술과 다르면 던진다**(계약 D-20 · cr r2 N-2). 아래 [compose] 는
    sRGB 채널로 섞는다 — `in oklab` 을 받아들이면 유도한 비가 **브라우저의 값이 아니다**(리뷰어
    실측: 그 변이가 88 통과로 지났다). 모르는 것을 통과로 세지 않는다.
  */
  if (space !== 'in srgb') {
    throw new Error(`섞는 공간이 "${space}" 다 — 이 게이트의 산술은 sRGB 로 센다(값을 알 수 없다)`);
  }

  /*
    **백분율 생략은 명세대로 50% 다.** 앞 판은 `null` 을 내어 「섞음이 아니다」로 떨어뜨렸고, 그러면
    값이 **첫 토큰 그대로**(불투명)로 풀려 반투명한 전경을 완전 불투명으로 잰다 — 뒷면도 요구하지
    않는다(리뷰어 실측: 사후 리뷰 H-6 과 같은 축).
  */
  const percent = /([\d.]+)%\s*$/u.exec(firstPart);
  if (percent === null) {
    return { space, first: firstPart, percent: 50, second };
  }
  return {
    space,
    first: firstPart.slice(0, percent.index).trim(),
    percent: Number.parseFloat(percent[1]),
    second,
  };
}

const channelsOf = (hex) => {
  const match = /^#([0-9a-f]{6})$/iu.exec(hex.trim());
  if (match === null) {
    throw new Error(`6자리 hex 가 아닌 색이다: ${hex}`);
  }
  return [0, 2, 4].map((at) => Number.parseInt(match[1].slice(at, at + 2), 16));
};

/** 앞 색을 비율만큼 뒷면 위에 얹는다(sRGB 선형 합성이 아니라 CSS `color-mix(in srgb)` 와 같은 꼴). */
export function compose(front, percent, back) {
  const a = channelsOf(front);
  const b = channelsOf(back);
  const mixed = a.map((one, at) => Math.round((one * percent) / 100 + (b[at] * (100 - percent)) / 100));
  return `#${mixed.map((one) => one.toString(16).padStart(2, '0')).join('')}`;
}

/**
 * `src` 아래 스타일시트 전수 — **파일 이름을 적지 않는다**. 모집단을 파일 하나로 적는 것이
 * 리디자인이 게이트를 지나간 길이었다(사후 리뷰 M-25).
 */
export function stylesheetPathsOf(srcDir) {
  const found = [];
  const walk = (dir) => {
    for (const entry of readdirSync(dir).sort()) {
      const path = join(dir, entry);
      if (statSync(path).isDirectory()) {
        walk(path);
      } else if (entry.toLowerCase().endsWith('.css')) {
        found.push(relative(srcDir, path).replaceAll('\\', '/'));
      }
    }
  };
  walk(srcDir);
  return found;
}

/** 진입 모듈이 **들이는** 스타일시트 — 훑은 집합과 등식이어야 한다. */
export function importedStylesheetsOf(entryText) {
  return [...entryText.matchAll(/^\s*import\s+'(\.\/[^']+\.css)';/gmu)].map((one) => one[1].replace(/^\.\//u, ''));
}

export function readStylesheet(srcDir, name) {
  return readFileSync(resolve(srcDir, name), 'utf8');
}
