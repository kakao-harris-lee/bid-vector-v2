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

/** 그 이름이 **선 자리**를 센다 — 속성으로 선 자리와 객체의 키로 선 자리 둘. */
export function innerHtmlSites(sourceText, fileName = 'anonymous.tsx') {
  const source = ts.createSourceFile(fileName, sourceText, ts.ScriptTarget.ESNext, true, ts.ScriptKind.TSX);
  const sites = [];
  const named = (node) =>
    node !== undefined &&
    (ts.isIdentifier(node) || ts.isStringLiteral(node)) &&
    node.text === PROPERTY;
  const visit = (node) => {
    if (ts.isJsxAttribute(node) && named(node.name)) {
      sites.push('속성');
    } else if ((ts.isPropertyAssignment(node) || ts.isPropertySignature(node)) && named(node.name)) {
      sites.push('객체의 키');
    } else if (ts.isShorthandPropertyAssignment(node) && named(node.name)) {
      sites.push('객체의 키');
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

  /** **양성 대조 하나** — 두 꼴이 다 걸린다는 증인이다(0 이 술어의 눈이 먼 탓이 아니다). */
  it('두 꼴 다 걸린다 — 속성과 객체의 키', () => {
    expect(innerHtmlSites(`export const A = () => <div ${PROPERTY}={{ __html: x }} />;\n`)).toStrictEqual(['속성']);
    expect(innerHtmlSites(`export const props = { ${PROPERTY}: { __html: x } };\n`)).toStrictEqual(['객체의 키']);
    expect(innerHtmlSites('export const props = { className: "a" };\n')).toStrictEqual([]);
  });

  it('src 전수에서 그 이름이 선 자리가 없다', () => {
    const found = files.flatMap((one) => {
      const name = join('src', one);
      return innerHtmlSites(readFileSync(resolve(srcDir, one), 'utf8'), name).map((kind) => `${name} — ${kind}`);
    });

    expect(found).toStrictEqual([]);
  });
});
