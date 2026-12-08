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

/** 여는 중괄호 뒤부터 짝이 맞는 닫는 중괄호까지 — 안쪽 블록에서 끊기지 않는다. */
function blockAt(text, open) {
  let depth = 0;
  for (let i = open; i < text.length; i += 1) {
    if (text[i] === '{') {
      depth += 1;
    } else if (text[i] === '}') {
      depth -= 1;
      if (depth === 0) {
        return { body: text.slice(open + 1, i), end: i };
      }
    }
  }
  return null;
}


/**
 * 규칙을 **여는** 중괄호 — 그 줄의 **마지막 글자**인 자리만 받는다.
 *
 * **주석을 걷지 않는 이유**는 짝 모듈과 같다(`contrast.mjs` 의 머리): 주석 표지를 인자로 자르는
 * 꼴은 이 저장소에서 「걷기 사본」으로 세고(Kotlin 원문 걷기의 소유 게이트가 그 표기를 잡는다),
 * 그 층을 내 편의로 느슨하게 하지 않는다. 그래서 **꼴**로 가른다: 이 저장소의 스타일시트에서 규칙을
 * 여는 중괄호는 늘 줄 끝이고(서식기가 그렇게 둔다), 주석 안에 인용된 중괄호(`*{margin:0}` 따위)는
 * 줄 가운데다.
 *
 * **알려진 제한**: 주석 줄이 중괄호로 끝나면 그 줄이 규칙 머리로 읽히고, 주석 안에서 짝이 맞지
 * 않는 중괄호는 블록 경계를 흔든다. 두 경우의 실패 모양은 **시끄러운 거짓 빨강**이다(엉뚱한
 * 선택자나 못 읽은 블록이 그 자리에서 붉는다) — 조용한 통과가 아니므로 그 자리에서 드러난다.
 */
export function openingBraceAt(text, from) {
  for (let at = text.indexOf('{', from); at !== -1; at = text.indexOf('{', at + 1)) {
    const lineEnd = text.indexOf('\n', at);
    const rest = lineEnd === -1 ? text.slice(at + 1) : text.slice(at + 1, lineEnd);
    if (rest.trim() === '') {
      return at;
    }
  }
  return -1;
}

/**
 * 규칙 전수 — at-rule 을 **펼친다**.
 *
 * `@layer`·`@media` 는 그 안의 규칙으로 들어가고, 선언을 바로 담는 at-rule(`@theme`)은 자기가 한
 * 규칙으로 선다(그 선언은 전부 사용자 정의 속성이라 토큰 자리다). 블록 없는 at-rule(`@import`·
 * `@source`·레이어 차례 선언)은 규칙이 아니다.
 */
export function rulesOf(cssText) {
  const rules = [];
  const walk = (text, within) => {
    let at = 0;
    while (at < text.length) {
      const open = openingBraceAt(text, at);
      if (open === -1) {
        return;
      }
      const block = blockAt(text, open);
      if (block === null) {
        return;
      }
      // 블록 없는 at-rule(`@import`·`@source`·레이어 차례)이 머리에 섞이므로 **마지막 `;` 뒤**를
      // 선택자로 읽는다. 주석도 걷는다 — 주석 안의 중괄호는 이 층이 보지 않는다(알려진 제한).
      // 선택자는 **앞의 것이 끝난 자리 뒤**다 — 블록 없는 at-rule(`@import`·`@source`·레이어 차례)
      // 은 `;` 로, 앞 규칙은 `}` 로, 설명 주석은 `*/` 로 끝난다. 주석을 **걷지 않고** 그 끝만
      // 찾는다(걷는 사본을 두지 않는다 — 위 [openingBraceAt] 의 사유).
      const head = text.slice(at, open);
      const after = (marker) => {
        const found = head.lastIndexOf(marker);
        return found === -1 ? 0 : found + marker.length;
      };
      const selector = head.slice(Math.max(after(';'), after('}'), after('*/'))).replace(/\s+/gu, ' ').trim();
      if (selector.startsWith('@')) {
        // 선언을 바로 담는 at-rule 인가 — 안쪽에 **규칙을 여는** 중괄호가 있으면 규칙 묶음이다.
        // `includes('{')` 로 보면 주석 안의 중괄호가 그 판정을 뒤집어 그 at-rule 이 **통째로**
        // 모집단에서 사라진다(실측: `@theme` 의 토큰 선언 전수가 조용히 빠졌다).
        if (openingBraceAt(block.body, 0) !== -1) {
          walk(block.body, [...within, selector]);
        } else {
          rules.push({ selector, body: block.body, within });
        }
      } else {
        rules.push({ selector, body: block.body, within });
      }
      at = block.end + 1;
    }
  };
  walk(cssText, []);
  return rules;
}

/**
 * 선언 전수 — **줄 머리에서만** 읽는다(`속성: 값;` 한 줄).
 *
 * 주석을 걷지 않는 이유는 위 [openingBraceAt] 와 같다. 줄 머리 규칙이면 주석 **처리한 선언**은
 * 같은 줄 앞에 표지가 있어 들어오지 않는다 — 짝 모듈의 토큰 읽기가 쓰는 그 규칙이다.
 *
 * **알려진 제한**: 여러 줄 주석 **안**에서 줄 머리에 선언 꼴을 적으면 그 줄은 읽힌다. 값이 여러
 * 줄에 걸친 선언(`--font-sans` 꼴)도 읽지 못한다 — 색을 내는 속성에는 그 꼴이 없고, 생기면 그
 * 선언이 모집단에서 빠지는 대신 **위반으로** 세는 쪽이 아니라 조용히 빠지므로 이 자리에 적는다.
 */
export function declarationsOf(body) {
  const found = [];
  for (const line of body.split('\n')) {
    const match = /^[ \t]*(--[a-z0-9-]+|[a-z-]+)\s*:\s*([^;]+);/u.exec(line);
    if (match !== null) {
      found.push({ property: match[1].toLowerCase(), value: match[2].trim() });
    }
  }
  return found;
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

/** 사용자 정의 속성의 **정의**인가(= 토큰 자리). */
const isCustomProperty = (property) => property.startsWith('--');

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
    for (const declaration of declarationsOf(rule.body)) {
      if (isCustomProperty(declaration.property) && isTokenSite) {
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
    for (const declaration of declarationsOf(rule.body)) {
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
  for (const rule of rulesOf(cssText)) {
    for (const declaration of declarationsOf(rule.body)) {
      if (isCustomProperty(declaration.property) || !COLOR_PROPERTIES.has(declaration.property)) {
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

  const stale = table
    .filter((one) => !used.has(`${one.selector}|${one.property}`))
    .map((one) => `${one.selector} { ${one.property} } — 표에 있으나 그 선언이 스타일시트에 없다`);

  return { pairs, surfaces, unexplained: [...unexplained, ...stale], colorDeclarations };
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
  const percent = /([\d.]+)%\s*$/u.exec(firstPart);
  if (percent === null) {
    return null;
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
