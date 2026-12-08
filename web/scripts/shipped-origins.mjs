// 출하물이 **어디를 가리키는가** — 서체를 우리 출처에서 주면서 들어온 축들의 술어 한 자리.
//
// 왜 이 자리인가: 리디자인은 서체를 제3자 CDN 의 `@import` 한 줄로 들였고, 같은 커밋이 그것을
// 재던 여정의 「외부 요청 0」에 구멍을 냈다. 서체를 번들로 옮기면 그 한 줄은 사라지지만 **다음
// 한 줄이 같은 길로 들어올 수 있다** — 그래서 들어온 자리마다 술어를 둔다.
//
// 네 축이 여기 있고, 셋은 **집합 등식**이다(허용 목록이 아니다 — 목록은 늘기만 하고 등식은 줄어도
// 붉는다):
//  · 스타일시트의 `@import` 지정자 집합 == 아래 둘. 서체 패키지를 하나 더 들이거나 다른 패키지의
//    CSS 를 들이면 이 등식이 깨진다.
//  · 우리 원문이 적은 **바깥 출처** 집합 == 아래 하나(나라장터 딥링크). 서드파티 코드의 문자열은
//    모집단 밖이다 — 그쪽은 의존성 올림마다 바뀌고, 그것을 세는 게이트는 상시 붉어 아무것도
//    막지 못한다. 적재 때 **스스로 불러오는** 바깥 출처는 여정의 외부 요청 감시가 잰다.
//  · 진입 문서가 **부수자원**으로 가리키는 바깥 출처 0.
//  · 패키지의 판은 범위가 아니라 **정확한 판**이고 자물쇠 파일이 무결성 해시를 든다.
//
// **고지 글 파일은 이 세 모집단에 들지 않는다**(M18/18R-2 · 계약 D-12′). 그 파일은 서드파티
// 라이선스의 **원문**이고, 원문에는 그 프로젝트의 주소가 적혀 있다 — 그것은 우리가 가리키는
// 출처가 아니라 **인용한 글자**다. 출처 축이 재는 것은 「적재 때 무엇을 불러오는가」와 「우리
// 원문이 어디를 가리키는가」이고, 글 파일은 둘 다 아니다(브라우저가 그 파일을 불러오지 않는다).
// 그 파일이 번들에 **있어야 한다**는 것은 번들 꼴 게이트가 이름으로 든다.
//
// 그리고 수 하나를 여기서 센다: 번들이 내야 하는 **서체 자산의 수**다. 손으로 적지 않고 그
// 패키지의 스타일시트가 선언한 `url()` 수에서 읽는다 — 패키지의 판이 바뀌어 부분집합이 늘거나
// 줄면 번들 쪽 등식이 그 자리에서 붉는다.

import ts from 'typescript';

/** 서체 패키지 — 이름으로 못박는다(디렉터리 이름은 npm 별칭으로 바뀔 수 있다). */
export const FONT_PACKAGE = 'pretendard';

/** 그 패키지 **안에서 쓰는 파일 하나** — 가변 · 동적 부분집합의 스타일시트다. */
export const FONT_STYLESHEET_PATH = 'dist/web/variable/pretendardvariable-dynamic-subset.css';

/** 그 스타일시트가 가리키는 서체 파일들이 사는 디렉터리 — 번들 자산의 원천을 이 안으로 묶는다. */
export const FONT_ASSET_DIR = 'dist/web/variable/woff2-dynamic-subset';

/** 서체 자산의 종류 하나 — 이미지·스크립트가 같은 길로 들어오지 않게 종류를 못박는다. */
export const FONT_ASSET_EXTENSION = 'woff2';

/** 스타일시트가 그 패키지를 가리키는 지정자. */
export const FONT_STYLESHEET_SPECIFIER = `${FONT_PACKAGE}/${FONT_STYLESHEET_PATH}`;

/**
 * `src/**` 의 CSS 가 들여도 되는 **전부**. 틀 하나(tailwind)와 서체 하나다.
 * 늘려야 하면 이 배열을 고치는 diff 가 남는다.
 */
export const ALLOWED_CSS_IMPORTS = ['tailwindcss', FONT_STYLESHEET_SPECIFIER];

/**
 * 우리 원문이 적는 **바깥 출처 전부**. 나라장터 딥링크 하나다 — 그것은 운영자가 눌러서 가는
 * 자리이고 적재 때 불러오는 자원이 아니다(이 제품이 「대신 제출하지 않는다」는 바로 그 경계다).
 */
export const OUR_REMOTE_ORIGINS = ['https://www.g2b.go.kr'];

/** 스킴이 있는 URL — `scheme://host`. 프로토콜 상대(`//host`)는 따로 센다. */
const SCHEME_URL = /\b([a-z][a-z0-9+.-]*):\/\/([^\s'"`)\\>;,]+)/giu;

/** 프로토콜 상대 URL — 앞이 스킴의 `:` 도 아니고 또 다른 `/` 도 아닌 `//호스트`. */
const PROTOCOL_RELATIVE_URL = /(?<![:/])\/\/[a-z0-9][a-z0-9.-]*\.[a-z]{2,}/giu;

/**
 * `@import` 의 지정자 전수. 꼴 둘(`'x'` · `url('x')`)과 따옴표 없는 꼴을 함께 받는다 —
 * `@import 'tailwindcss' source(none);` 처럼 뒤에 붙는 수식은 지정자가 아니다.
 */
const CSS_IMPORT = /@import\s+(?:url\(\s*)?(?:(['"])([^'"]*)\1|([^'")\s;]+))/giu;

export function cssImportsOf(cssText) {
  const found = [];
  for (const match of cssText.matchAll(CSS_IMPORT)) {
    found.push(match[2] ?? match[3]);
  }
  return found;
}

/**
 * 그 스타일시트가 선언한 서체 파일의 수. **0 이면 던진다** — 읽지 못한 파일을 0 으로 세면
 * 번들 쪽 등식이 「자산 0」과 맞아떨어져 조용히 통과한다.
 */
export function declaredFontAssetCount(stylesheetText) {
  const declared = [...stylesheetText.matchAll(/url\(/giu)].length;
  if (declared === 0) {
    throw new Error(
      `서체 스타일시트가 선언한 자산이 0 이다 — 읽은 글자가 ${stylesheetText.length}자다. ` +
        '설치본의 경로가 바뀌었는지 먼저 보라',
    );
  }
  return declared;
}

/** 글자 안의 바깥 출처 — `scheme://host` 꼴로 접어서 센다(경로는 버린다). */
export function remoteOriginsOf(text) {
  const origins = new Set();
  for (const match of text.matchAll(SCHEME_URL)) {
    const [, scheme, rest] = match;
    origins.add(`${scheme.toLowerCase()}://${rest.split('/')[0].toLowerCase()}`);
  }
  for (const match of text.matchAll(PROTOCOL_RELATIVE_URL)) {
    origins.add(match[0].toLowerCase());
  }
  return origins;
}

/**
 * 출하 CSS 가 **바깥을 가리키는 자리**. `@import` 는 한 줄로 다음 CDN 을 들이는 그 꼴이라
 * 지정자와 무관하게 위반이다(번들러가 들인 것은 이미 펼쳐져 있어야 한다).
 *
 * **주석을 걷지 않는다.** 걷는 사본을 두면 그 자르기가 다음 우회로가 되고(대비 게이트가 같은
 * 자리에서 같은 판단을 적었다), 주석에 적힌 주소에 붉는 실패 모양은 **시끄러운 거짓 빨강**이라
 * 그 자리에서 드러난다 — 조용한 통과가 아니다.
 */
export function remoteCssOffenders(cssText) {
  const offenders = [];
  for (const specifier of cssImportsOf(cssText)) {
    offenders.push(`@import ${specifier}`);
  }
  for (const origin of remoteOriginsOf(cssText)) {
    offenders.push(origin);
  }
  return offenders;
}

/**
 * 진입 문서가 가리키는 **바깥 출처** — 문서 **전문**을 보고, 면제는 **없다**.
 *
 * 앞 판 ①은 속성 다섯과 `<link>` 의 주소만 세는 **열거**였고, 그래서 인라인 `<script>` 안의
 * 주소와 `<use>` 의 스프라이트 주소가 조용히 지나갔다(cr r1 M-2 의 변이 둘).
 *
 * 앞 판 ②는 전문을 보되 `<a href>` 의 값을 비우는 면제를 뒀는데, 그 면제가 **구문이 아니라
 * 글자**라 그 꼴로 위장한 문자열(인라인 스크립트 안 · 주석 안)이 함께 비워졌다(cr r2 L-7 의 변이
 * 둘). 면제가 하나뿐이어도 열거의 성질을 그대로 갖는다.
 *
 * **그래서 면제를 걷었다**(cr r2 D-22′). 오늘 이 문서에는 링크가 없고, 그래서 비울 것도 없다.
 * 우리 출처를 가리키는 표준 마크업(`rel="canonical"`·`og:url`)이 필요해지면 **면제를 넓히지
 * 않는다** — 원문 축이 나라장터 하나를 집합 등식으로 다루는 그 꼴로, **우리 출처의 집합**을 두고
 * 그 집합과의 등식으로 받는다. 면제는 다시 열거가 되지만 집합 등식은 그렇지 않다.
 */
export function remoteHtmlOrigins(html) {
  return [...remoteOriginsOf(html)];
}

/**
 * **주소를 조립하는 꼴**(수정 라운드 1 — cr r1 M-3). 스킴만 있고 호스트가 빈 조각이다.
 *
 * 바깥 출처의 집합 등식은 `scheme://host` 를 세는데, 템플릿 머리 조각(`` `https://${…}` ``)이나
 * 이어 붙이는 첫 토막(`'https://' + …`)은 `://` 뒤가 비어 있어 **출처로 세어지지 않았다**. 그
 * 등식이 막아야 하는 것은 「다음 한 줄로 바깥이 들어오는 것」이고 조립은 한 줄이다.
 *
 * **알려진 한계 — 부류로 적는다**(cr r2 L-8): 이 축이 보는 것은 **리터럴에 선 스킴 조각**이고,
 * 리터럴 어디에도 `://` 가 남지 않는 조립은 보지 못한다. 그런 꼴은 하나가 아니다 — 스킴을
 * 쪼개는 것(`'https:/' + '/host'`), 프로토콜 상대 조립(`'//' + host`), 인코딩해 둔 주소
 * (`atob(…)`·문자 코드), 바깥에서 받아 온 값. 그 전부를 **적재 때** 여정의 외부 요청 0 이
 * 받는다(실제로 부르는 순간에).
 *
 * 프로토콜 상대 조각(`//`)은 **일부러 세지 않는다**: 이 저장소에는 그 꼴의 정당한 리터럴이 있다
 * — 되돌아갈 주소를 거르는 가드가 `startsWith('//')` 로 **프로토콜 상대 주소를 막는다**. 그것을
 * 위반으로 세면 방어 자체가 붉는다(실측: 그 가드와 그 짝 test 의 설명 글자 둘).
 */
const SCHEME_WITHOUT_HOST = /\b([a-z][a-z0-9+.-]*):\/\/(?![a-z0-9])/giu;

export function assembledOriginFragments(text) {
  return [...text.matchAll(SCHEME_WITHOUT_HOST)].map((match) => `${match[1]}://`);
}

/**
 * TS·TSX 의 **글자 리터럴 전수**(문자열 · 템플릿 조각 · JSX 텍스트). 모집단이 글자인 것이
 * 요점이다: 주석까지 세면 이 축은 「바깥 주소를 **설명하는** 문장」에 붉고, 그 소음을 끄는 길은
 * 모집단을 줄이는 것뿐이다 — 그 줄임이 다음 우회다. 글자만 보면 설명은 자유롭고 **코드가 적은
 * 주소**만 세어진다.
 */
export function literalTextsOf(sourceText, fileName = 'anonymous.tsx') {
  const source = ts.createSourceFile(fileName, sourceText, ts.ScriptTarget.ESNext, true, ts.ScriptKind.TSX);
  const texts = [];
  const visit = (node) => {
    switch (node.kind) {
      case ts.SyntaxKind.StringLiteral:
      case ts.SyntaxKind.NoSubstitutionTemplateLiteral:
      case ts.SyntaxKind.TemplateHead:
      case ts.SyntaxKind.TemplateMiddle:
      case ts.SyntaxKind.TemplateTail:
      case ts.SyntaxKind.JsxText:
        texts.push(node.text);
        break;
      default:
        break;
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  return texts;
}

/**
 * 출하 CSS 의 **레이어 차례**. 같은 자리에 두는 이유는 사유가 하나이기 때문이다: 바깥을 가리키는
 * at-rule 이 남아 있는 동안 번들러가 레이어 선언을 그 곁으로 끌어올려 `components` 가 맨 앞에
 * 섰고, 그래서 리디자인 스타일시트의 여백·테두리가 전부 뿌리 되돌림에 졌다. 서체를 우리 출처로
 * 옮긴 것과 이 차례가 **한 줄에 묶여 있다** — 그 한 줄이 되돌아오면 이 단언이 함께 붉는다.
 *
 * 이름이 **처음 나온 자리**가 차례를 정한다(선언문이든 블록이든). 그래서 블록의 물리적 위치가
 * 아니라 첫 등장 색인을 센다.
 */
export const LAYER_ORDER = ['base', 'components', 'utilities'];

const CSS_LAYER = /@layer\s+([^{;]+)[;{]/giu;

export function layerFirstIndexOf(cssText) {
  const first = new Map();
  for (const match of cssText.matchAll(CSS_LAYER)) {
    for (const name of match[1].split(',').map((one) => one.trim())) {
      if (name.length > 0 && !first.has(name)) {
        first.set(name, match.index);
      }
    }
  }
  return first;
}

/**
 * 차례가 어긋난 자리. `undefined` 가 통과다 — 이름 하나가 **없으면 그것도 위반**이다(없는 층은
 * 차례를 말할 수 없고, 모르는 것을 통과시키지 않는다).
 */
export function layerOrderOffender(cssText) {
  const first = layerFirstIndexOf(cssText);
  const missing = LAYER_ORDER.filter((name) => !first.has(name));
  if (missing.length > 0) {
    return `출하 CSS 에 레이어 선언이 없다: ${missing.join(' · ')}`;
  }
  for (let at = 1; at < LAYER_ORDER.length; at += 1) {
    const before = LAYER_ORDER[at - 1];
    const after = LAYER_ORDER[at];
    if (first.get(before) >= first.get(after)) {
      return (
        `출하 CSS 의 레이어 차례가 어긋났다 — ${after}(${first.get(after)}) 가 ` +
        `${before}(${first.get(before)}) 보다 앞이다. 뒤에 서야 그 층의 선언이 뿌리 되돌림을 이긴다`
      );
    }
  }
  return undefined;
}

/**
 * 판이 **정확한가** — `^`·`~`·`x`·범위는 조용히 올라가는 길이다. 어긋나면 사유를 돌려준다
 * (`undefined` 가 통과다).
 */
export function versionPinViolation(spec) {
  if (typeof spec !== 'string' || spec.length === 0) {
    return '판 선언이 없다';
  }
  return /^\d+\.\d+\.\d+$/u.test(spec) ? undefined : `정확한 판이 아니다: ${spec}`;
}
