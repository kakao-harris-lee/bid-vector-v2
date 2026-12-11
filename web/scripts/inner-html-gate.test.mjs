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

/** DOM 에 HTML 글자를 **직접 꽂는** 속성 — 그 자리에 대입하는 꼴을 센다. */
const HTML_SINK_PROPERTIES = ['innerHTML', 'outerHTML'];

/** 인접 자리에 HTML 글자를 **끼워 넣는** 호출. */
const HTML_SINK_CALLS = ['insertAdjacentHTML'];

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
 * HTML 을 그대로 꽂는 **부류**가 선 자리(계약 D-31 — D-25 를 넓혀 읽는다 · verifier L-4).
 *
 * 넷을 함께 센다: 틀의 속성 꼴 · 객체의 키 꼴 · 그 이름과 같은 **문자열 리터럴**(계산된 키를
 * 포함해 어디서든 — 표기 하나로 열리던 길이다) · DOM 에 직접 꽂는 두 길(요소의 HTML 속성에
 * 대입 · 인접 HTML 삽입 호출). 글자 술어가 아니라 **구조**로 센다.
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
    } else if (
      ts.isBinaryExpression(node) &&
      node.operatorToken.kind === ts.SyntaxKind.EqualsToken &&
      ts.isPropertyAccessExpression(node.left) &&
      HTML_SINK_PROPERTIES.includes(node.left.name.text)
    ) {
      sites.push(`${node.left.name.text} 대입`);
    } else if (
      ts.isCallExpression(node) &&
      ts.isPropertyAccessExpression(node.expression) &&
      HTML_SINK_CALLS.includes(node.expression.name.text)
    ) {
      sites.push(`${node.expression.name.text} 호출`);
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  return sites;
}

describe('HTML 을 그대로 꽂는 자리 (D-25)', () => {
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
      'innerHTML 대입',
    ]);
    expect(innerHtmlSites('export const f = (n: HTMLElement, s: string) => { n.outerHTML = s; };\n')).toStrictEqual([
      'outerHTML 대입',
    ]);
    expect(
      innerHtmlSites("export const f = (n: HTMLElement, s: string) => { n.insertAdjacentHTML('beforeend', s); };\n"),
    ).toStrictEqual(['insertAdjacentHTML 호출']);
  });

  /** **음성 대조** — 이름이 닮았거나 읽기만 하는 자리는 세지 않는다. */
  it('닮은 자리는 세지 않는다 — 읽기 · 다른 이름', () => {
    expect(innerHtmlSites('export const props = { className: "a" };\n')).toStrictEqual([]);
    expect(innerHtmlSites('export const read = (n: HTMLElement) => n.innerHTML;\n')).toStrictEqual([]);
    expect(innerHtmlSites('export const f = (n: HTMLElement, s: string) => { n.textContent = s; };\n')).toStrictEqual(
      [],
    );
  });

  it('src 전수에서 그 이름이 선 자리가 없다', () => {
    const found = files.flatMap((one) => {
      const name = join('src', one);
      return innerHtmlSites(readFileSync(resolve(srcDir, one), 'utf8'), name).map((kind) => `${name} — ${kind}`);
    });

    expect(found).toStrictEqual([]);
  });
});
