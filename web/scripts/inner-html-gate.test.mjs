import { readFileSync, readdirSync } from 'node:fs';
import { join, relative, resolve } from 'node:path';

import ts from 'typescript';
import { describe, expect, it } from 'vitest';

/**
 * **HTML 을 그대로 꽂는 자리는 없다**(M18/18R-2 · 계약 D-25 — 18A 의 D-42 가 넘긴 것).
 *
 * `dangerouslySetInnerHTML` 에 적힌 문자열은 브라우저가 **문자 참조와 태그를 푼다**. 그래서 그
 * 자리를 지나는 문면은 문체 게이트(문자 참조 금지 · 끝 다듬기)도, 화면 test 의 글자 단언도 보지
 * 못한다 — 둘 다 **원문 그대로**를 본다. 오늘 `src` 의 사용은 0 이고, 그 0 을 소스 층에서 잠근다.
 *
 * **글자가 아니라 구조로 센다**: 속성 꼴(`<div dangerouslySetInnerHTML={…} />`)과 객체의 키 꼴
 * (`createElement(…, { dangerouslySetInnerHTML: … })` · 속성 전개로 넘기는 객체)이 **둘 다** 서면
 * 걸린다. grep 한 줄로 닫으면 줄바꿈 하나로 열린다.
 *
 * **lint 규칙을 새로 들이지 않는다** — flat config 는 뒤 블록이 앞 블록의 같은 규칙 옵션을
 * 덮어쓰고(이 호스트의 등재된 함정), 그 사고는 규칙을 더하는 쪽에서 났다.
 */
const PROPERTY = 'dangerouslySetInnerHTML';
const webRoot = resolve(import.meta.dirname, '..');
const srcDir = resolve(webRoot, 'src');

/** `src/**` 전수 — 디렉터리 걷기로 든다(열거하면 새 파일이 조용히 빠진다). test 도 센다. */
function sourceFilesIn(dir) {
  const found = [];
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.isDirectory()) {
      for (const nested of sourceFilesIn(resolve(dir, entry.name))) {
        found.push(join(entry.name, nested));
      }
      continue;
    }
    if (/\.tsx?$/u.test(entry.name)) {
      found.push(entry.name);
    }
  }
  return found.sort();
}

/**
 * DOM 에 HTML 글자를 꽂는 **이름들** — 그 이름이 `src` 의 구문 트리에 **서면** 위반이다
 * (M18/18R-3 · 계약 D-28 · 18B D-30 이 넘긴 것).
 *
 * **왜 모양이 아니라 이름인가.** 앞 판은 「그 속성에 **대입하는** 꼴」을 열거했다. verifier 가 탐침
 * 열을 세웠고 그 가운데 여덟이 **0 검출로** 지나갔다 — 문자열 원소 접근 · 괄호 · 구조분해 둘 ·
 * `for…of` 의 대상 · `Object.assign` · `Reflect.set` · 그리고 열거에 없던 `setHTMLUnsafe`. 모양을
 * 더하는 길은 끝이 없다(다음 모양이 또 있다). 축을 바꾼다: **그 이름이 서는가**.
 *
 * **읽기도 센다.** 앞 판은 「읽기는 꽂는 것이 아니다」를 음성 대조로 두었다 — 그 단언을 **뒤집는다**.
 * 사유 둘이다: ⓐ 게이트에서는 오탐이 미탐보다 싸다(오탐은 저자가 그 자리에서 보고 다른 표지로
 * 바꾸면 끝이고, 미탐은 아무도 모른다) ⓑ 「쓰는 자리인가」를 가르는 술어가 **곧 그 모양의 열거**라서,
 * 가르는 순간 위의 구멍이 되돌아온다. 그래서 **예외 0** 이 이 게이트의 꼴이다.
 *
 * **주석은 세지 않는다** — 구문 트리의 토큰을 보지 글자를 보지 않는다. 조각을 이어 이름을 만드는
 * 꼴(`'inner' + 'HTML'`)은 이 게이트의 위협 모델 밖이다: 규약을 지키는 저자의 실수를 막는 자리이고,
 * 일부러 피해 가는 저자는 리뷰가 본다.
 *
 * **모집단은 `src/**` 전수**다. `e2e/` 의 측정용 합성 페이지는 제품 코드가 아니라 모집단 밖이다 —
 * 그 자리는 브라우저에 붙여 **재는** 하네스이고 운영자에게 가지 않는다.
 */
const HTML_SINK_NAMES = [
  'innerHTML',
  'outerHTML',
  'insertAdjacentHTML',
  'setHTMLUnsafe',
  'appendHTMLUnsafe',
  'prependHTMLUnsafe',
  'afterHTMLUnsafe',
  'beforeHTMLUnsafe',
  'replaceWithHTMLUnsafe',
  'srcdoc',
  'srcDoc',
  'execCommand',
];

/**
 * **집합의 출처**(계약 D-32) — 이름을 눈대중으로 늘리지 않고 문서에서 받아 적는다.
 *
 * 원천은 **MDN 「Trusted Types API」의 「Injection sink interfaces」 아래 TrustedHTML 목록**이다
 * (2026-12-12 에 읽음). **「MDN 의 목록」**이라고만 부른다 — W3C 명세의 싱크 절이 같은 목록을
 * 싣는지는 확인하지 못했으므로 「명세의 목록」이라 적지 않는다. **항목 수도 적지 않는다**(세어야
 * 하면 위 배열에서 센다).
 *
 * 그 목록의 이름을 **둘로 가른다**:
 *
 *  · **살아 있는 노드·문서에 바로 꽂는 것** — 위 배열이 그것이고, 이름이 일반 낱말인 `write` ·
 *    `writeln` 만 아래 `document` 축이 따로 받는다.
 *  · **떼어낸 문서·조각을 돌려주는 것** — `parseFromString` · `createContextualFragment` ·
 *    `parseHTMLUnsafe`. [DETACHED_PARSE_NAMES] 가 받는다(계약 D-33).
 *
 * **그 가름은 이 계약의 판단이지 MDN 의 분류가 아니다** — MDN 은 어느 싱크에도 「살아 있는 문서에
 * 꽂는가/떼어낸 것을 돌려주는가」를 적지 않는다. 가른 근거는 **DOM 이 선언하는 돌려주는 값**이고
 * 그 출처는 이 저장소가 쓰는 `lib.dom.d.ts` 다: 셋의 반환형이 `Document` · `DocumentFragment` ·
 * `Document` 이고, 마지막 것의 설명문은 **「a new Document instance」를 만드는 정적 메서드**라고
 * 적는다. 셋 다 받는 쪽이 그것을 문서로 **옮겨 넣어야** 무엇이 일어난다.
 *
 * **이름 축이라 인터페이스를 가리지 않는다.** MDN 이 `Element` · `ShadowRoot` · `CharacterData` 에
 * 나누어 싣는 같은 이름들이 여기서는 한 자리이고, 탐침도 **이름마다** 하나다.
 *
 * 집합에 **그 목록 밖에서 온 하나**가 있다:
 *
 *  · `srcDoc` 은 DOM 의 이름이 아니라 **React(틀)의 JSX 속성 이름**이다. DOM 의 속성은 소문자
 *    `srcdoc` 이고 내용 속성도 같다 — 화면을 JSX 로 쓰므로 **두 표기를 함께** 받는다.
 *
 * **교차 확인한 것과 못 한 것**을 갈라 둔다. `srcdoc` · `execCommand` · `setHTMLUnsafe` ·
 * `insertAdjacentHTML` · `writeln` 과 떼어낸 셋은 `lib.dom.d.ts` 에 선언이 있다(이름과 표기를
 * 거기서 확인했다). `appendHTMLUnsafe` · `prependHTMLUnsafe` · `afterHTMLUnsafe` ·
 * `beforeHTMLUnsafe` · `replaceWithHTMLUnsafe` **다섯은 이 저장소가 쓰는 판의 그 선언 파일에
 * 없다** — 근거가 MDN 하나뿐이라는 뜻이다. 이 게이트는 타입이 아니라 **구문 트리의 이름**을 보므로
 * 선언이 없어도 돌고, 선언이 들어오기 전에 먼저 서 있는 쪽이 늦는 쪽보다 낫다.
 *
 * **막지 않는 것 — 대문자로 적은 맨 식별자 키.** 속성 이름을 **문자열**로 적는 자리는 접어서
 * 견주므로(대소문자를 가리지 않는 HTML 의 규칙) 문자열 키도 계산된 키도 걸린다. 걸리지 않는 것은
 * 객체 글자의 **맨 식별자 키**다 — 실측으로 가른 꼴은 이렇다.
 *
 *  · `{ SRCDOC: s }`(맨 식별자 키) → **빈 집합**. 이 자리가 그 구멍이다.
 *  · `{ [K]: s }`(계산된 키에 그 글자를 담은 상수) · `{ ["SRCDOC"]: s }` · `{ "SRCDOC": s }` →
 *    **걸린다**(계산된 키는 그 안의 글자를 보고, 문자열 키는 접어서 견준다).
 *  · `{ srcdoc: s }`(맨 식별자 키지만 이름이 그대로) → 걸린다(이름 축의 정확 일치).
 *
 * 식별자 가지를 접는 것은 **술어를 한 번 더 바꾸는 일**이고(프로퍼티 이름은 대소문자를 가리므로
 * 접으면 없는 프로퍼티까지 싱크로 센다), 그 값은 이 자리가 드는 값보다 크다. 그래서 막지 않고
 * **적어 둔다** — 리뷰가 볼 자리다.
 */
const SINK_SET_SOURCE = 'MDN Trusted Types API — Injection sink interfaces (TrustedHTML) · 2026-12-12';

/**
 * 떼어낸 문서·조각으로 **해석만** 하는 셋 — 살아 있는 문서에 꽂지 않는다(계약 D-33).
 *
 * 금지가 아니라 **자리를 가른다**: 18R-2 가 test 의 표본을 세우는 길로 이 해석기를 골랐으므로
 * **test 파일에서는 설 수 있고**, 제품 코드에서는 0 이다 — 제품 코드가 해석한 노드를 살아 있는
 * 문서로 옮기면 **이름 붙은 싱크 없이** 같은 일이 일어나기 때문이다.
 */
const DETACHED_PARSE_NAMES = ['parseFromString', 'createContextualFragment', 'parseHTMLUnsafe'];

/**
 * test 파일 판정은 **한 자리**에서 — 저장소가 이미 쓰는 규약이다. `vite.config.ts` 가 그 꼴로
 * 수집하고 `check-src-tree.mjs` 가 같은 꼴로 가른다. 글자를 새로 짓지 않고 그 규약을 따른다.
 */
const isTestFile = (fileName) => /\.test\.tsx?$/u.test(fileName);

/**
 * **이 하나만 모양으로 센다** — 이름이 일반 낱말이라서다(`write` 는 어디에나 선다). `document` 를
 * 받는 멤버 접근일 때만 그 둘을 센다. 그 사실을 여기 적어 둔다: 이름 축의 예외가 아니라 **이름이
 * 고유하지 않은 자리의 다른 축**이다.
 */
const DOCUMENT_SINK_NAMES = ['write', 'writeln'];

/**
 * **속성 이름은 대소문자를 가리지 않는다**(M18 후속 묶음 · 계약 D-15′ — #255 R2-L2).
 *
 * `n.srcdoc = s` 의 **프로퍼티** 이름은 가리지만, `setAttribute('SRCDOC', s)` 의 **속성** 이름은
 * 가리지 않는다 — HTML 이 그렇다. 앞 판은 둘을 똑같이 가려 비교해 대문자로 적은 글자가
 * 지나갔다. 그래서 **문자열로 적힌 자리에서만** 접어서 견준다(식별자 쪽을 접으면 `innerHtml`
 * 같은 **없는 프로퍼티**를 싱크로 세는 오탐이 된다).
 *
 * **접힘은 ASCII 로만** 한다. 유니코드 접기를 쓰면 켈빈 기호(K) 같은 글자가 `k` 로 접혀 **속성
 * 이름이 아닌 글자**가 집합에 들어온다 — 같은 함정을 이 저장소가 한 번 겪었다.
 */
const foldAscii = (text) => text.replace(/[A-Z]/gu, (one) => one.toLowerCase());

/** 그 노드가 **문자열로 적힌** 이름인가 — 접어서 견줄 자리를 가른다. */
const isAttributeNameText = (node) =>
  ts.isStringLiteral(node) || ts.isNoSubstitutionTemplateLiteral(node);

/**
 * 집합의 멤버인 싱크 이름을 돌려준다(아니면 `null`). 문자열로 적힌 자리는 접어서 견주고,
 * 돌려주는 것은 **집합에 든 정본 이름**이라 표지가 흔들리지 않는다.
 */
const sinkNameOf = (text, folded) => {
  const exact = HTML_SINK_NAMES.find((one) => one === text);
  if (exact !== undefined) {
    return exact;
  }
  return folded ? (HTML_SINK_NAMES.find((one) => foldAscii(one) === foldAscii(text)) ?? null) : null;
};

const nameTextOf = (node) => {
  if (node === undefined || node === null) {
    return null;
  }
  if (ts.isIdentifier(node) || ts.isStringLiteral(node) || ts.isNoSubstitutionTemplateLiteral(node)) {
    return node.text;
  }
  // 계산된 키(`{ ["이름"]: … }`)는 조각내기가 아니라 **표기 하나**다 — 같은 자리로 센다.
  return ts.isComputedPropertyName(node) ? nameTextOf(node.expression) : null;
};

/** 괄호 · 단언(`as` · `<T>`) · non-null(`!`)을 벗긴다 — 표기만 바꾼 같은 식이다. */
const unwrap = (node) => {
  let here = node;
  while (
    ts.isParenthesizedExpression(here) ||
    ts.isAsExpression(here) ||
    ts.isTypeAssertionExpression(here) ||
    ts.isNonNullExpression(here) ||
    ts.isSatisfiesExpression(here)
  ) {
    here = here.expression;
  }
  return here;
};

/**
 * 식의 **끝 이름**(계약 D-34) — `document` · `window.document` · `window['document']` 가 모두
 * `document` 로 읽힌다. 수신자를 이 이름으로 보므로 표기를 바꾸는 길로는 빠져나갈 수 없다.
 */
const endNameOf = (node) => {
  const here = unwrap(node);
  if (ts.isIdentifier(here)) {
    return here.text;
  }
  if (ts.isPropertyAccessExpression(here)) {
    return here.name.text;
  }
  return ts.isElementAccessExpression(here) ? nameTextOf(here.argumentExpression) : null;
};

/** 멤버의 이름 — 점 접근(`d.write`)이든 문자열 원소 접근(`d['write']`)이든 같은 자리다. */
const memberNameOf = (node) => {
  if (ts.isPropertyAccessExpression(node)) {
    return node.name.text;
  }
  return ts.isElementAccessExpression(node) ? nameTextOf(node.argumentExpression) : null;
};

/**
 * HTML 을 그대로 꽂는 **부류**가 선 자리(계약 D-28 · D-31 · verifier L-4).
 *
 * 축이 둘이다:
 *
 *  · **틀의 속성**(`dangerouslySetInnerHTML`) — 속성 꼴 · 객체의 키 꼴 · 그 이름과 같은 문자열
 *    리터럴(계산된 키를 포함해 어디서든).
 *  · **DOM 의 싱크 이름** — 그 이름이 식별자로든 문자열 리터럴로든 **서면** 걸린다. 대입이든
 *    읽기든 가리지 않는다(위 [HTML_SINK_NAMES] 의 주석이 그 사유를 든다).
 *
 * 그리고 이름이 고유하지 않은 자리 하나(`document.write`·`writeln`)만 **모양**으로 센다.
 */
export function innerHtmlSites(sourceText, fileName = 'anonymous.tsx') {
  const source = ts.createSourceFile(fileName, sourceText, ts.ScriptTarget.ESNext, true, ts.ScriptKind.TSX);
  const sites = [];
  const named = (node) => nameTextOf(node) === PROPERTY;
  const visit = (node) => {
    if (ts.isJsxAttribute(node) && named(node.name)) {
      sites.push('속성');
    } else if (
      (ts.isPropertyAssignment(node) || ts.isPropertySignature(node) || ts.isShorthandPropertyAssignment(node)) &&
      named(node.name)
    ) {
      sites.push('객체의 키');
    } else if (ts.isStringLiteral(node) && node.text === PROPERTY) {
      // 키 꼴의 글자도 여기 들어온다 — 같은 자리를 두 번 세도 **0 등식**은 그대로다(수가 아니라
      // 「비었는가」를 묻는 단언이다). 두 번 세는 쪽이 놓치는 쪽보다 낫다.
      sites.push('문자열 리터럴');
    }

    /*
      **이름이 서면 걸린다** — 식별자든 문자열 리터럴이든, 어느 자리든. 대입의 모양을 묻지
      않으므로 모양을 바꾸는 길로는 빠져나갈 수 없다. `document` 의 둘은 이름이 일반 낱말이라
      바로 아래에서 **그 객체를 받는 멤버 접근**으로만 센다.
    */
    const standing = nameTextOf(node);
    const standingSink = standing === null ? null : sinkNameOf(standing, isAttributeNameText(node));
    if (standingSink !== null) {
      sites.push(`${standingSink} 이름`);
    } else if (standing !== null && DETACHED_PARSE_NAMES.includes(standing) && !isTestFile(fileName)) {
      // **떼어낸 해석기는 test 파일에만 선다**(계약 D-33). 제품 코드에서만 센다 — 금지가 아니라
      // 자리를 가르는 축이므로, 같은 글자가 test 파일이면 지나간다.
      sites.push(`${standing} 이름(제품 코드)`);
    } else if (
      (ts.isPropertyAccessExpression(node) || ts.isElementAccessExpression(node)) &&
      DOCUMENT_SINK_NAMES.includes(memberNameOf(node) ?? '') &&
      endNameOf(node.expression) === 'document'
    ) {
      sites.push(`document.${memberNameOf(node)}`);
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  return sites;
}

describe('HTML 의 싱크 이름이 src 에 서는 자리 (D-28)', () => {
  const files = sourceFilesIn(srcDir);

  /**
   * **모집단은 등식으로 잠근다**(계약 D-35 — verifier 가 실측한 구멍).
   *
   * 파일 수의 **하한만으로는** 걷기가 디렉터리 하나를 통째로 건너뛰어도 초록이다(남은 수가 아직
   * 하한을 넘기 때문). 그래서 손으로 짠 걷기의 집합을 **다른 구현**(런타임의 재귀 목록)과 견준다 —
   * 두 구현이 같은 실수를 하지 않는 한, 걷기가 한 자리라도 빠뜨리면 이 등식이 붉는다.
   *
   * 저장소의 **추적 목록에 기대지 않는다** — 추적 전의 새 파일이 모집단에서 조용히 빠진다.
   * `src` 에 TS 아닌 스크립트가 서지 못한다는 것은 컴파일 경계 게이트(`gate:src-tree` 의
   * 「`src` 안 비 TS 스크립트」)가 이미 보므로, 확장자 축은 그쪽이 쥐고 여기서는 **같은 확장자로
   * 거른 두 집합이 같은가**만 묻는다.
   */
  it('걷기의 집합이 다른 구현의 재귀 목록과 같다', () => {
    const byRuntime = readdirSync(srcDir, { recursive: true, withFileTypes: true })
      .filter((entry) => entry.isFile() && /\.tsx?$/u.test(entry.name))
      .map((entry) => join(relative(srcDir, entry.parentPath), entry.name))
      .sort();

    // 비공허 가드 — 두 집합이 **함께** 비면 등식은 참이 된다.
    expect(byRuntime.length, '재귀 목록이 비었다 — 아래 등식이 공허하다').toBeGreaterThan(50);
    expect(files).toStrictEqual(byRuntime);
  });

  /** **양성 대조** — 부류의 꼴마다 하나씩(0 이 술어의 눈이 먼 탓이 아니라는 증인이다). */
  it('부류의 꼴이 다 걸린다 — 속성 · 객체의 키 · 문자열 리터럴 · 두 싱크', () => {
    expect(innerHtmlSites(`export const A = () => <div ${PROPERTY}={{ __html: x }} />;\n`)).toStrictEqual(['속성']);
    expect(innerHtmlSites(`export const props = { ${PROPERTY}: { __html: x } };\n`)).toStrictEqual(['객체의 키']);
    // 계산된 키에 문자열 하나 — 표기만 바꾼 같은 자리다(verifier L-4).
    expect(innerHtmlSites(`export const props = { ["${PROPERTY}"]: { __html: x } };\n`).length).toBeGreaterThan(0);
    expect(innerHtmlSites(`export const name = "${PROPERTY}";\n`)).toStrictEqual(['문자열 리터럴']);
    expect(innerHtmlSites('export const f = (n: HTMLElement, s: string) => { n.innerHTML = s; };\n')).toStrictEqual([
      'innerHTML 이름',
    ]);
    expect(innerHtmlSites('export const f = (n: HTMLElement, s: string) => { n.outerHTML = s; };\n')).toStrictEqual([
      'outerHTML 이름',
    ]);
    expect(
      innerHtmlSites("export const f = (n: HTMLElement, s: string) => { n.insertAdjacentHTML('beforeend', s); };\n"),
    ).toStrictEqual(['insertAdjacentHTML 이름']);
    expect(innerHtmlSites('export const f = (n: HTMLElement, s: string) => { n.setHTMLUnsafe(s); };\n')).toStrictEqual([
      'setHTMLUnsafe 이름',
    ]);
    expect(innerHtmlSites('export const f = (s: string) => { document.write(s); };\n')).toStrictEqual([
      'document.write',
    ]);
    expect(innerHtmlSites('export const f = (s: string) => { document.writeln(s); };\n')).toStrictEqual([
      'document.writeln',
    ]);
  });

  /**
   * **대입은 `=` 하나가 아니다**(M18/18B D-25 · 18R-2 의 verifier 가 넘긴 것).
   *
   * 덧붙이는 대입도 같은 자리에 같은 글자를 꽂는데 앞 판은 **지나갔다**. 연산자를 열거하지 않고
   * 「대입」 구간 전부를 받으므로, 아래 셋은 그 구간의 서로 다른 끝을 짚는 표본이다.
   */
  it.each([
    { 연산자: '+=', 글자: 'n.innerHTML += s', 표지: 'innerHTML 이름' },
    { 연산자: '||=', 글자: 'n.innerHTML ||= s', 표지: 'innerHTML 이름' },
    { 연산자: '??=', 글자: 'n.outerHTML ??= s', 표지: 'outerHTML 이름' },
  ])('복합 대입도 걸린다 — $연산자', ({ 글자, 표지 }) => {
    // 계수가 아니라 **표지 등식**이다(계약 D-36 · code-review low 1) — 수만 보면 다른 이유로 선
    // 자리가 같은 수를 채워도 초록이다.
    expect(innerHtmlSites(`export const f = (n: HTMLElement, s: string) => { ${글자}; };\n`)).toStrictEqual([표지]);
  });

  /**
   * **읽기도 센다 — 앞 판의 음성 대조를 뒤집는다**(M18/18R-3 · 계약 D-28).
   *
   * 앞 판은 「견주기는 꽂는 것이 아니다」와 「읽기는 세지 않는다」를 음성 대조로 두었다. 그 가름이
   * 바로 **모양의 열거**이고, 가르는 순간 위의 구멍 여덟이 되돌아온다(쓰는 자리를 가리려면 대입의
   * 모양을 다시 세야 한다). 게이트에서는 **오탐이 미탐보다 싸다**: 오탐은 저자가 그 자리에서 보고
   * 다른 표지로 바꾸면 끝이고(이 slice 가 `src` 의 두 자리에 실제로 한 일이다), 미탐은 아무도
   * 모른다. 그래서 **예외 0** 이 이 게이트의 꼴이다.
   */
  it.each([
    { 꼴: '견주기', 글자: 'n.innerHTML === s' },
    { 꼴: '읽어 돌려주기', 글자: 'return n.innerHTML' },
    { 꼴: '읽어 넘기기', 글자: 'console.info(n.outerHTML)' },
  ])('읽기도 센다 — $꼴', ({ 글자 }) => {
    expect(innerHtmlSites(`export const f = (n: HTMLElement, s: string) => { ${글자}; };\n`).length).toBeGreaterThan(0);
  });

  /**
   * **대입의 모양을 열거하면 그 열거 밖으로 지나간다**(M18/18R-3 · 계약 D-28 · 18B D-30 이 넘긴 것).
   *
   * verifier 가 탐침 열을 세웠고 앞 술어는 그 가운데 여덟을 **0 검출로** 지나보냈다. 모양을 더하는
   * 길은 끝이 없다 — 그래서 축을 바꾼다: **그 이름이 `src` 에 서는가**.
   *
   * 표지까지 못박는다(계수만 보지 않는다 — 18B 가 넘긴 low ⓐ 가 그 자리다).
   */
  it.each([
    { 꼴: '문자열 원소 접근', 글자: "n['innerHTML'] = s", 표지: 'innerHTML 이름' },
    { 꼴: '문자열 원소 복합 대입', 글자: "n['innerHTML'] += s", 표지: 'innerHTML 이름' },
    { 꼴: '괄호', 글자: '(n.innerHTML) = s', 표지: 'innerHTML 이름' },
    { 꼴: '배열 구조분해', 글자: '[n.innerHTML] = [s]', 표지: 'innerHTML 이름' },
    { 꼴: '객체 구조분해', 글자: '({ a: n.innerHTML } = { a: s })', 표지: 'innerHTML 이름' },
    { 꼴: 'for…of 의 대상', 글자: 'for (n.innerHTML of [s]) { break; }', 표지: 'innerHTML 이름' },
    { 꼴: 'Object.assign', 글자: 'Object.assign(n, { innerHTML: s })', 표지: 'innerHTML 이름' },
    { 꼴: 'Reflect.set', 글자: "Reflect.set(n, 'innerHTML', s)", 표지: 'innerHTML 이름' },
    { 꼴: 'setHTMLUnsafe', 글자: 'n.setHTMLUnsafe(s)', 표지: 'setHTMLUnsafe 이름' },
    { 꼴: 'document.write', 글자: 'document.write(s)', 표지: 'document.write' },
  ])('모양을 바꿔도 걸린다 — $꼴', ({ 글자, 표지 }) => {
    const sites = innerHtmlSites(`export const f = (n: HTMLElement, s: string) => { ${글자}; };\n`);

    expect(sites, `${글자} 가 지나갔다`).toContain(표지);
  });

  /**
   * **음성 대조** — **닮은 이름**은 세지 않는다. 이 축이 비면 게이트가 모든 것을 걸어 아무것도
   * 말하지 않게 되므로, 「이름이 서면 걸린다」가 **그 이름들에 한해서**임을 이 자리가 든다.
   *
   * `document` 의 둘은 **모양**으로만 세므로 다른 객체의 같은 이름은 빠진다(그 축의 음성 대조다).
   * 주석 속의 이름도 빠진다 — 구문 트리의 토큰을 보지 글자를 보지 않는다.
   */
  it('닮은 자리는 세지 않는다 — 다른 이름 · 다른 객체 · 주석', () => {
    expect(innerHtmlSites('export const props = { className: "a" };\n')).toStrictEqual([]);
    expect(innerHtmlSites('export const f = (n: HTMLElement, s: string) => { n.textContent = s; };\n')).toStrictEqual(
      [],
    );
    // `dangerouslySetInnerHTML` 은 제 단언이 따로 있다 — 그 이름을 담은 **다른** 이름은 세지 않는다.
    expect(innerHtmlSites('export const f = (o: { safeInnerHTMLish: string }) => o.safeInnerHTMLish;\n')).toStrictEqual(
      [],
    );
    // `document` 가 아닌 객체의 `write` 는 이 게이트의 자리가 아니다.
    expect(innerHtmlSites('export const f = (log: { write: (s: string) => void }) => log.write("a");\n')).toStrictEqual(
      [],
    );
    expect(innerHtmlSites('// n.innerHTML = s — 주석 속의 이름\nexport const a = 1;\n')).toStrictEqual([]);
  });

  /** 모집단은 `src/**` 전수다 — `e2e/` 의 측정용 합성 페이지는 제품 코드가 아니라 밖이다. */
  it('src 전수에서 그 이름이 선 자리가 없다', () => {
    const found = files.flatMap((one) => {
      const name = join('src', one);
      return innerHtmlSites(readFileSync(resolve(srcDir, one), 'utf8'), name).map((kind) => `${name} — ${kind}`);
    });

    expect(found, `싱크 이름의 출처: ${SINK_SET_SOURCE}`).toStrictEqual([]);
  });
});

describe('계약 갱신 ⑥ 의 새 가지 (D-32~D-36)', () => {
  const asProduct = (body) => innerHtmlSites(body, 'src/screens/Probe.tsx');
  const asTest = (body) => innerHtmlSites(body, 'src/screens/Probe.test.tsx');

  /** **D-32** — 살아 있는 문서에 바로 꽂는 이름이 더 있었다(틀의 `srcDoc` 이 0 검출로 지나갔다). */
  it.each([
    { 꼴: '틀의 속성(React)', 글자: 'export const A = () => <iframe srcDoc={s} />;', 표지: 'srcDoc 이름' },
    { 꼴: 'DOM 속성 대입', 글자: 'export const f = (n: HTMLIFrameElement, s: string) => { n.srcdoc = s; };', 표지: 'srcdoc 이름' },
    { 꼴: '속성 이름 문자열', 글자: "export const f = (n: Element, s: string) => n.setAttribute('srcdoc', s);", 표지: 'srcdoc 이름' },
    // **속성 이름은 대소문자를 가리지 않는다**(M18 후속 묶음 — #255 R2-L2). 앞 판은 이 꼴이
    // 지나갔다. 표지는 **집합의 정본 이름**이라 적힌 글자가 어떻든 흔들리지 않는다.
    { 꼴: '속성 이름 문자열(대문자)', 글자: "export const f = (n: Element, s: string) => n.setAttribute('SRCDOC', s);", 표지: 'srcdoc 이름' },
    { 꼴: '속성 이름 문자열(섞인 대소문자)', 글자: "export const f = (n: Element, s: string) => n.setAttribute('SrcDoc', s);", 표지: 'srcdoc 이름' },
    { 꼴: 'execCommand', 글자: "export const f = (s: string) => { document.execCommand('insertHTML', false, s); };", 표지: 'execCommand 이름' },
  ])('D-32 살아 있는 싱크가 다 걸린다 — $꼴', ({ 글자, 표지 }) => {
    expect(asProduct(`${글자}\n`)).toContain(표지);
  });

  /**
   * **접힘은 ASCII 로만**(계약 D-15′). 유니코드 접기를 쓰면 켈빈 기호 같은 글자가 라틴 글자로
   * 접혀 **속성 이름이 아닌 글자**가 집합에 들어온다. 이 음성 대조가 그 과잉을 막는다.
   */
  it.each([
    { 꼴: '켈빈 기호', 이름: 'sr\u212Adoc' },
    { 꼴: '전각', 이름: 'ｓｒｃｄｏｃ' },
  ])('속성 이름의 접힘이 ASCII 밖으로 번지지 않는다 — $꼴', ({ 이름 }) => {
    const body = `export const f = (n: Element, s: string) => n.setAttribute('${이름}', s);\n`;

    expect(asProduct(body)).toStrictEqual([]);
  });

  /**
   * **프로퍼티 이름은 접지 않는다** — JS 의 프로퍼티는 대소문자를 가린다. 접으면 `innerHtml`
   * 처럼 **없는 프로퍼티**에 쓰는 코드가 싱크로 세어져 오탐이 된다.
   */
  it('식별자 꼴은 접지 않는다 — 대소문자가 다른 프로퍼티는 싱크가 아니다', () => {
    const body = 'export const f = (n: Element, s: string) => { (n as never as { innerHtml: string }).innerHtml = s; };\n';

    expect(asProduct(body)).toStrictEqual([]);
  });

  /**
   * **MDN 의 목록이 같은 갈래로 싣는 나머지 이름들**(계약 갱신 ⑥). 술어가 **이름 축**이라 꼴마다가
   * 아니라 **이름마다** 하나면 된다 — 같은 이름이 `Element` · `ShadowRoot` · `CharacterData` 에
   * 나뉘어 실려도 이 게이트에는 한 자리다.
   */
  it.each([
    'appendHTMLUnsafe',
    'prependHTMLUnsafe',
    'afterHTMLUnsafe',
    'beforeHTMLUnsafe',
    'replaceWithHTMLUnsafe',
  ])('D-32 같은 갈래의 이름도 걸린다 — %s', (이름) => {
    expect(asProduct(`export const f = (n: Element, s: string) => { n.${이름}(s); };\n`)).toContain(`${이름} 이름`);
  });

  /**
   * **D-33** — 떼어낸 문서로 해석하는 셋은 **test 파일에만** 선다.
   *
   * **계수가 아니라 표지로 센다**(M18 후속 묶음 · 계약 D-15′ — #255 R2-L4). 계수만 보면 **다른
   * 사유로 선 표지**가 같은 수를 채워도 초록이다 — 이 slice 가 복합 대입에서 이미 걷은 꼴이다.
   */
  it.each([
    { 꼴: 'parseFromString', 글자: "new DOMParser().parseFromString(s, 'text/html')", 이름: 'parseFromString' },
    { 꼴: 'createContextualFragment', 글자: 'r.createContextualFragment(s)', 이름: 'createContextualFragment' },
    { 꼴: 'parseHTMLUnsafe', 글자: 'Document.parseHTMLUnsafe(s)', 이름: 'parseHTMLUnsafe' },
  ])('D-33 제품 코드에서는 걸린다 — $꼴', ({ 글자, 이름 }) => {
    expect(asProduct(`export const f = (s: string, r: Range) => ${글자};\n`)).toContain(`${이름} 이름(제품 코드)`);
  });

  it.each([
    { 꼴: 'parseFromString', 글자: "new DOMParser().parseFromString(s, 'text/html')" },
    { 꼴: 'createContextualFragment', 글자: 'r.createContextualFragment(s)' },
    { 꼴: 'parseHTMLUnsafe', 글자: 'Document.parseHTMLUnsafe(s)' },
  ])('D-33 같은 글자가 test 파일이면 초록이다 — $꼴', ({ 글자 }) => {
    expect(asTest(`export const f = (s: string, r: Range) => ${글자};\n`)).toStrictEqual([]);
  });

  /** **D-34** — `document` 축은 수신자의 **끝 이름**으로 센다. */
  it.each([
    { 꼴: '문자열 원소 접근 멤버', 글자: "document['write'](s)", 표지: 'document.write' },
    { 꼴: 'window 를 거친다', 글자: 'window.document.write(s)', 표지: 'document.write' },
    { 꼴: 'globalThis 를 거친다', 글자: 'globalThis.document.writeln(s)', 표지: 'document.writeln' },
    { 꼴: '괄호', 글자: '(document).write(s)', 표지: 'document.write' },
    { 꼴: '양쪽 다 문자열 원소 접근', 글자: "window['document']['write'](s)", 표지: 'document.write' },
  ])('D-34 수신자의 꼴을 바꿔도 걸린다 — $꼴', ({ 글자, 표지 }) => {
    // **계수가 아니라 표지로**(계약 D-15′) — 다른 사유로 선 표지가 같은 수를 채워도 초록이던 자리다.
    expect(asProduct(`export const f = (s: string) => { ${글자}; };\n`)).toContain(표지);
  });

  it.each([
    { 꼴: '다른 객체의 write', 글자: 'stream.write(s)' },
    { 꼴: '닮은 이름의 객체', 글자: 'documentish.write(s)' },
    { 꼴: 'document 가 끝 이름이 아니다', 글자: 'doc.document.title' },
  ])('D-34 음성 — $꼴', ({ 글자 }) => {
    expect(asProduct(`export const f = (s: string, stream: any, documentish: any, doc: any) => { ${글자}; };\n`)).toStrictEqual([]);
  });
});
