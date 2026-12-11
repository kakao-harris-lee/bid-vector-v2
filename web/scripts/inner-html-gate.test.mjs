import { readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';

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
const HTML_SINK_NAMES = ['innerHTML', 'outerHTML', 'insertAdjacentHTML', 'setHTMLUnsafe'];

/**
 * **이 하나만 모양으로 센다** — 이름이 일반 낱말이라서다(`write` 는 어디에나 선다). `document` 를
 * 받는 멤버 접근일 때만 그 둘을 센다. 그 사실을 여기 적어 둔다: 이름 축의 예외가 아니라 **이름이
 * 고유하지 않은 자리의 다른 축**이다.
 */
const DOCUMENT_SINK_NAMES = ['write', 'writeln'];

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
    if (standing !== null && HTML_SINK_NAMES.includes(standing)) {
      sites.push(`${standing} 이름`);
    } else if (
      ts.isPropertyAccessExpression(node) &&
      DOCUMENT_SINK_NAMES.includes(node.name.text) &&
      ts.isIdentifier(node.expression) &&
      node.expression.text === 'document'
    ) {
      sites.push(`document.${node.name.text}`);
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  return sites;
}

describe('HTML 의 싱크 이름이 src 에 서는 자리 (D-28)', () => {
  const files = sourceFilesIn(srcDir);

  it('모집단이 비지 않았다 — 아래 단언이 공허해지는 자리다', () => {
    expect(files.length).toBeGreaterThan(50);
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
    { 연산자: '+=', 글자: 'n.innerHTML += s' },
    { 연산자: '||=', 글자: 'n.innerHTML ||= s' },
    { 연산자: '??=', 글자: 'n.outerHTML ??= s' },
  ])('복합 대입도 걸린다 — $연산자', ({ 글자 }) => {
    expect(innerHtmlSites(`export const f = (n: HTMLElement, s: string) => { ${글자}; };\n`).length).toBe(1);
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

    expect(found).toStrictEqual([]);
  });
});
