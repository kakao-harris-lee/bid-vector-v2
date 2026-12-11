// 문면 게이트의 **소스 층**(M13/13A) — 운영자가 보는 글자에 개발 코드가 있는지 `src/**` 전수에서
// 센다. 렌더 층(`src/screens/screenCopy.test.tsx`)이 못 보는 자리를 이 층이 받고, 그 반대도 참이다:
// 이 층은 **런타임 조립**을 보지 못하고 렌더 층은 **그리지 않는 자리**를 보지 못한다.
//
// 다섯 축이 여기 있다.
//  · **판정** — `src/**` 비-test 전수의 문자열 리터럴·템플릿 조각·JSX 텍스트에 금지 꼴이 0 인가.
//    모집단은 디렉터리 **전수 걷기**(`screenFilesIn`)이고 차감이 **하나뿐**이다(`*.test.*`).
//    차감을 늘리지 않는 것이 설계다 — 차감은 그 자체가 우회로이고, 오늘 차감 없이도 적중이
//    세 자리뿐이다(착수 실측).
//  · **걷어 낸 문구 판정**(M17/17A r1 cr ④ · r2 vr M-1) — 같은 모집단에 `RETIRED_COPY` 가 0 인가.
//    금지 꼴이 두 층을 나눠 쓰듯 이 목록도 그렇게 쓴다. 선언이 **출하 모듈**에 살아 그 파일이
//    모집단 안이므로 차감이 하나 더 있는데, 그 단위는 파일이 아니라 **금지 목록 배열의 원소
//    노드**다 — 파일이면 같은 파일의 새 렌더 문자열까지 함께 빠진다(변이 N9). 차감이 조용하지
//    않도록 「빠진 조각 == 그 목록」과 「그 파일의 다른 글자는 남는다」를 함께 단언한다.
//  · **포함 단언** — capability map 이 선언한 ID 전수가 그 꼴들에 걸리는가. 금지 판정은 꼴이
//    하고 등록부는 이 단언에만 쓴다(계약 「등록부 ∪ 꼴」을 좁힌 근거는 설계 검토 (1)).
//  · **라우트 경계** — 던진 값의 원문을 쥐는 자리가 0 인가. 이 축은 13A 전에 **1** 이다.
//  · **등식 둘** — 렌더 층이 표시층 모듈 전수를 들고 있는가 · 카드 의무 전수를 그리는가.
//    렌더 층의 모집단이 조용히 뒤처지는 자리를 이 층이 센다.
import { readFileSync } from 'node:fs';
import { basename, resolve } from 'node:path';

import ts from 'typescript';
import { describe, expect, it } from 'vitest';

import { collectScreenVocabulary, screenFilesIn } from './screen-card-coverage.mjs';

const webRoot = resolve(import.meta.dirname, '..');
const repoRoot = resolve(webRoot, '..');
const srcDir = resolve(webRoot, 'src');
const RENDER_LAYER = 'screens/screenCopy.test.tsx';
/**
 * 걷어 낸 문구의 **선언이 사는 자리**(M17/17A r1 cr ④). 금지 꼴과 달리 이 목록은 출하 모듈에
 * 살 수 있어 거기 두었고, 그래서 이 층이 그 파일을 AST 로 읽는다. 아래 판정의 **유일한 차감**
 * 이기도 하다 — 선언 자신이 모집단 안이기 때문이고, 그 차감이 공허하지 않은지는 같은 자리에서
 * 잰다.
 */
const RETIRED_DECLARATION = 'display/featureNames.ts';

/** 장부의 **이름** — 선언을 찾는 자리와 D-39 의 참조 등식이 같은 글자를 쓴다. */
const RETIRED_COPY_NAME = 'RETIRED_COPY';

/* ── 금지 꼴 — 두 층이 읽는 한 자리 ───────────────────────────────────────────── */

/**
 * 금지 꼴·문체 꼴을 **렌더 층의 선언에서** 읽는다(AST — 문자열 grep 은 주석 한 줄로 열린다).
 * 정본이 그 파일에 있는 이유는 경계다: `src` 의 TS 프로그램에는 node 타입이 없어 그 층이 데이터
 * 파일을 읽을 수 없다. 사본을 두는 대신 **한 선언을 두 층이 나눠 쓴다**.
 *
 * **reader 는 한 벌이다**(cr r3 LOW 2). 앞 판은 이 함수가 「선언 찾기 → `as` 벗기기 → 원소 순회 →
 * 키 읽기 → 비면 던지기」를 [objectLiteralsOf] 와 같은 모양으로 **다시 썼다** — 「로직이 두 벌」을
 * 고치던 라운드가 세 벌째를 더한 꼴이었다. 필수 키·선택 키를 인자로 받는 하나로 접었고, 이
 * 함수는 그 호출의 이름만 남는다(비면 그쪽이 던진다).
 */
/**
 * 리터럴 하나의 글자 — **폴백을 두지 않는다**(cr r2 LOW B). `String.raw` 태그 템플릿에서
 * `rawText` 가 없으면 이스케이프가 해석된 `text` 로 **조용히 약해진다**(`\\s` 가 `s` 가 된다).
 * 그 자리를 던지게 둔다.
 */
function literalTextOf(value, where) {
  if (ts.isStringLiteral(value) || ts.isNoSubstitutionTemplateLiteral(value)) {
    return value.text;
  }
  if (ts.isTaggedTemplateExpression(value) && ts.isNoSubstitutionTemplateLiteral(value.template)) {
    if (value.template.rawText === undefined) {
      throw new Error(`${where} 의 태그 템플릿에서 rawText 를 읽지 못했다 — 해석된 글자로 갈음하지 않는다`);
    }
    return value.template.rawText;
  }
  throw new Error(`${where} 가 리터럴이 아니다`);
}

/**
 * 선언 하나의 **객체 리터럴 배열**을 읽는다. 금지 꼴 · 문체 꼴 · 표본 표가 같은 자리를 쓴다.
 * **비면 던진다** — 빈 집합은 모든 판정을 공허하게 만들고 그 상태에서 게이트는 초록을 보고한다.
 */
export function objectLiteralsOf(text, name, required, optional = []) {
  const source = sourceOf(RENDER_LAYER, text);
  let found = null;
  ts.forEachChild(source, (node) => {
    if (!ts.isVariableStatement(node)) {
      return;
    }
    for (const declaration of node.declarationList.declarations) {
      if (!ts.isIdentifier(declaration.name) || declaration.name.text !== name || declaration.initializer === undefined) {
        continue;
      }
      const array = ts.isAsExpression(declaration.initializer) ? declaration.initializer.expression : declaration.initializer;
      if (!ts.isArrayLiteralExpression(array)) {
        continue;
      }
      found = array.elements.map((element) => {
        if (!ts.isObjectLiteralExpression(element)) {
          throw new Error(`${name} 선언의 원소가 객체 리터럴이 아니다`);
        }
        const read = (key, isOptional) => {
          const property = element.properties.find(
            (one) => ts.isPropertyAssignment(one) && one.name.getText(source) === key,
          );
          if (property === undefined || !ts.isPropertyAssignment(property)) {
            if (isOptional) {
              return undefined;
            }
            throw new Error(`${name} 선언에 ${key} 가 없다`);
          }
          return literalTextOf(property.initializer, `${name}.${key}`);
        };
        const record = {};
        for (const key of required) {
          record[key] = read(key, false);
        }
        for (const key of optional) {
          record[key] = read(key, true);
        }
        return record;
      });
    }
  });
  if (found === null || found.length === 0) {
    throw new Error(`렌더 층에서 선언(${name})을 읽지 못했다`);
  }
  return found;
}

export function shapesOf(text, name = 'COPY_FORBIDDEN_SHAPES') {
  return objectLiteralsOf(text, name, ['name', 'source'], ['exceptLike']);
}

/**
 * 걷어 낸 문구 선언의 **원소를 노드 단위로** 읽는다(M17/17A r1 cr ④ · r2 vr M-1).
 * 사본을 두지 않는 것이 요점이다: 목록이 늘어도 이 층이 자동으로 따라온다.
 *
 * **값과 함께 자리(`pos`)를 낸다.** 앞 판은 값만 냈고 그래서 차감의 단위가 **파일**이었다 —
 * 선언이 사는 출하 모듈에 옛 이름을 담은 **새 상수**를 더하면 그것도 함께 판정 밖이었다
 * (변이 N9: 그 상수를 설정 화면이 그리는데 전건이 초록). 자리를 함께 내면 차감이 **그 원소
 * 노드들**로 좁혀지고, 같은 파일의 다른 글자는 모집단에 남는다.
 *
 * **비면 던진다** — 빈 집합은 아래 판정을 공허하게 만들고, 그 상태에서 게이트는 초록을 보고한다.
 */
export function retiredDeclarationElementsOf(text, path = RETIRED_DECLARATION) {
  const source = sourceOf(path, text);
  let found = null;
  ts.forEachChild(source, (node) => {
    if (!ts.isVariableStatement(node)) {
      return;
    }
    for (const declaration of node.declarationList.declarations) {
      if (
        !ts.isIdentifier(declaration.name) ||
        declaration.name.text !== RETIRED_COPY_NAME ||
        declaration.initializer === undefined
      ) {
        continue;
      }
      const array = ts.isAsExpression(declaration.initializer)
        ? declaration.initializer.expression
        : declaration.initializer;
      if (!ts.isArrayLiteralExpression(array)) {
        continue;
      }
      found = array.elements.map((element) => {
        if (!ts.isStringLiteral(element) && !ts.isNoSubstitutionTemplateLiteral(element)) {
          throw new Error(`걷어 낸 문구 선언의 원소가 리터럴이 아니다: ${element.getText(source)}`);
        }
        return { value: element.text, pos: element.getStart(source) };
      });
    }
  });
  if (found === null || found.length === 0) {
    throw new Error(`${path} 에서 걷어 낸 문구 선언(RETIRED_COPY)을 읽지 못했다`);
  }
  return found;
}

/** 판정이 쓰는 글자 전수 — 위 노드 읽기에서 **유도한다**(목록과 차감이 한 출처다). */
export function retiredCopyOf(text, path = RETIRED_DECLARATION) {
  return retiredDeclarationElementsOf(text, path).map((one) => one.value);
}

/** 한 글자에서 걸린 꼴의 이름 — **전수**를 돌린다(첫 적중에서 멈추지 않는다: 진단이 흐려진다). */
export function forbiddenIn(value, shapes) {
  const found = [];
  for (const shape of shapes) {
    const re = new RegExp(shape.source, 'gu');
    const hits = value.match(re);
    if (hits !== null) {
      found.push({ name: shape.name, hits: [...new Set(hits)] });
    }
  }
  return found;
}

/**
 * 문장을 **끊는 꼴과 끝에서 깎는 꼴**의 원문 — 정본은 렌더 층의 선언 하나다(D-14 · D-27).
 * 사본을 두면 한 층의 기호 추가가 다른 층에 닿지 않고, 두 층이 서로 다른 문장 집합을 재면서
 * **한 층이 조용해진다**. **비면 던진다.**
 */
export function sentencePatternOf(text, name) {
  const source = sourceOf(RENDER_LAYER, text);
  let found = null;
  ts.forEachChild(source, (node) => {
    if (!ts.isVariableStatement(node)) {
      return;
    }
    for (const declaration of node.declarationList.declarations) {
      if (!ts.isIdentifier(declaration.name) || declaration.name.text !== name || declaration.initializer === undefined) {
        continue;
      }
      found = literalTextOf(declaration.initializer, name);
    }
  });
  if (found === null || found === '') {
    throw new Error(`렌더 층에서 문장 꼴(${name})을 읽지 못했다`);
  }
  return found;
}

/**
 * 한 조각의 문장들 — 소스 층의 조각은 **노드 단위**라 치환 자리가 이미 갈려 있다(템플릿의
 * head·middle·tail 이 각자 조각이다). 그래서 이 층에는 데이터 경계가 없다: 리터럴은 전부 이
 * 제품이 쓴 글자다.
 */
export function sentencesOf(value, breakSource, trimSource) {
  return value
    .split(new RegExp(breakSource, 'u'))
    .map((one) => one.replace(new RegExp(trimSource, 'u'), '').trim())
    .filter((one) => /[\uac00-\ud7a3]/u.test(one));
}

/**
 * 한글 음절의 **종성 색인** — 렌더 층과 같은 산술이다(D-25). 받침을 가진 음절을 열거하지
 * 않는 것이 요점이다: 열거는 그 자체가 우회 축이고 낱말 열거는 다음 낱말을 지나보낸다.
 */
const HANGUL_SYLLABLE_BASE = 0xac00;
const HANGUL_JONGSEONG_COUNT = 28;
const HANGUL_SYLLABLE_COUNT = 11172;

function jongseongOf(syllable) {
  const code = syllable === undefined ? undefined : syllable.codePointAt(0);
  if (code === undefined) {
    return null;
  }
  const offset = code - HANGUL_SYLLABLE_BASE;
  return offset < 0 || offset >= HANGUL_SYLLABLE_COUNT ? null : offset % HANGUL_JONGSEONG_COUNT;
}

/** 꼴의 예외에 걸리는가 — 꼬리가 같고 **그 앞 글자의 받침**이 표본과 같을 때만 참이다. */
function matchesExcept(sentence, exceptLike) {
  const tail = exceptLike.slice(1);
  if (!sentence.endsWith(tail) || sentence.length <= tail.length) {
    return false;
  }
  const sample = jongseongOf(exceptLike);
  const actual = jongseongOf(sentence.at(-(tail.length + 1)));
  return sample !== null && actual !== null && sample === actual;
}

/** 한 조각에서 걸린 문체 술어 전수 — 첫 적중에서 멈추지 않는다. */
export function styleHitsIn(value, styleShapes, breakSource, trimSource) {
  return sentencesOf(value, breakSource, trimSource).flatMap((sentence) =>
    styleShapes
      .filter(
        (shape) =>
          new RegExp(shape.source, 'u').test(sentence) &&
          !(shape.exceptLike !== undefined && matchesExcept(sentence, shape.exceptLike)),
      )
      .map((shape) => `[${shape.name}] ${sentence}`),
  );
}

/* ── 등록부의 유도 — capability map §0.6 ──────────────────────────────────────── */

/**
 * ID 전수를 **문서 자신의 표**에서 유도한다. 단순 토큰 훑기를 쓰지 않는 근거는 실측이다: 그
 * 문서는 리뷰 지적 ID(`M-1`·`L-2`)와 조사 노트 행 ID(`A-01`·`B-01`)도 담고, 그 가운데 둘이
 * 계약이 **음성 대조로 지명한** D-day 문면과 글자가 같다. 접두사 표로 좁히면 그 충돌이 사라진다.
 */
export function derivedIdsOf(root = repoRoot) {
  const text = readFileSync(resolve(root, 'docs/discovery/capability-map.md'), 'utf8');
  const after = text.split('\n### 0.6 ')[1];
  if (after === undefined) {
    throw new Error('capability map 의 접두사 표 절(§0.6)을 찾지 못했다');
  }
  const prefixes = [];
  for (const line of after.split('\n### ')[0].split('\n')) {
    if (!line.startsWith('|')) {
      continue;
    }
    const cell = line.split('|').map((one) => one.trim())[2] ?? '';
    const matched = /^`([A-Z]{2,})`$/u.exec(cell);
    if (matched !== null) {
      prefixes.push(matched[1]);
    }
  }
  if (prefixes.length < 2) {
    throw new Error(`접두사 표에서 접두사를 ${prefixes.length} 개만 얻었다 — 표의 모양이 바뀌었다`);
  }
  const open = [...new Set(text.match(/OPEN-[A-Z0-9][A-Z0-9-]*/gu) ?? [])];
  // **넓게** 유도한다(팀장 판정 2026-11-18): 번호가 붙은 것만 담으면 번호 없는 ID 토막이 유도
  // 집합 밖이라 포함 단언이 그 잔여를 보지 못했다. 전칭이 성립하려면 유도가 먼저 전수여야 한다.
  const capability = [
    ...new Set(text.match(new RegExp(`\\b(?:${prefixes.join('|')})-[A-Z0-9][A-Z0-9-]*\\b`, 'gu')) ?? []),
  ];
  if (open.length === 0 || capability.length === 0) {
    throw new Error('유도 집합이 비었다 — 훑기가 문서의 꼴을 따라가지 못한다');
  }
  return { prefixes, open, capability };
}

/**
 * 렌더 층의 「등록부 접두 ID」 꼴에 **박힌** 접두사 집합. 정규식 안의 교대를 꺼내는 좁은 추출이고,
 * 꼴의 모양이 바뀌면 **던진다** — 조용히 빈 집합을 돌려주면 아래 등식이 공허해진다.
 */
export function shapePrefixesOf(shapes) {
  const shape = shapes.find((one) => one.name === '등록부 접두 ID');
  if (shape === undefined) {
    throw new Error('렌더 층에 「등록부 접두 ID」 꼴이 없다');
  }
  const alternation = /\(\?:([A-Z|]+)\)/u.exec(shape.source);
  if (alternation === null) {
    throw new Error(`「등록부 접두 ID」 꼴에서 접두사 교대를 꺼내지 못했다: ${shape.source}`);
  }
  return alternation[1].split('|').filter((one) => one !== '');
}

/* ── 모집단 — DOM 에 닿을 수 있는 문자열 전수 ────────────────────────────────── */

const literalOf = (node) => {
  if (ts.isStringLiteral(node) || ts.isNoSubstitutionTemplateLiteral(node)) {
    return node.text;
  }
  if (ts.isTemplateHead(node) || ts.isTemplateMiddle(node) || ts.isTemplateTail(node)) {
    return node.text;
  }
  if (ts.isJsxText(node)) {
    return node.text;
  }
  return undefined;
};

const sourceOf = (path, text) =>
  ts.createSourceFile(path, text, ts.ScriptTarget.ESNext, true, path.endsWith('.tsx') ? ts.ScriptKind.TSX : ts.ScriptKind.TS);

/**
 * JSX 의 **문자 참조**(`&이름;` · `&#수;` · `&#x수;`). 계약 갱신 ⑦ D-36.
 *
 * 왜 해석하지 않고 **금지**하는가: 해석하려면 이름 표를 들여야 하고 그 표가 또 하나의 열거다 —
 * 표에 없는 이름마다 틈이 하나씩 난다. 금지는 표가 없다.
 *
 * 왜 이 두 자리뿐인가: 문자 참조가 **글자로 풀리는** 곳이 거기다. JSX 글자(`<p>…&nbsp;</p>`)와
 * JSX 속성의 문자열(`title="…&hellip;"`)은 브라우저가 참조를 푼다. 같은 글자가 JS 식 안의
 * 문자열(`{'…&nbsp;'}`)에 있으면 **풀리지 않고 그대로 보인다** — 그것은 문체가 아니라 오타이고
 * 이 게이트의 일이 아니다.
 *
 * 왜 필요한가: TS AST 는 `JsxText.text` 에 참조를 **푼 적 없는 채로** 담는다(실측). 그래서 문장
 * 끝의 `&nbsp;` 가 「다」를 끝에서 밀어내 문체 술어가 조용해졌다 — 렌더 층이 마운트하지 않는
 * 화면 넷에서 두 층이 모두 초록이었다. 같은 추출을 쓰는 금지 꼴·걷은 문구 판정의 같은 틈도
 * 이 금지로 함께 닫힌다.
 */
const CHARACTER_REFERENCE = /&(?:[A-Za-z][A-Za-z0-9]*|#[0-9]+|#[xX][0-9A-Fa-f]+);/gu;

export function characterReferencesOf(root = srcDir, extra = new Map()) {
  const found = [];
  const files = [
    ...screenFilesIn(root).map((relative) => [relative, readFileSync(resolve(root, relative), 'utf8')]),
    ...extra,
  ];
  for (const [path, text] of files) {
    const source = sourceOf(path, text);
    const visit = (node) => {
      // 두 자리만 본다. JSX 속성의 값이 중괄호 식이면 그 안의 문자열은 풀리지 않으므로 뺀다.
      const where = ts.isJsxText(node)
        ? 'JSX 글자'
        : ts.isStringLiteral(node) && node.parent !== undefined && ts.isJsxAttribute(node.parent)
          ? 'JSX 속성'
          : undefined;
      if (where !== undefined) {
        for (const hit of node.text.matchAll(CHARACTER_REFERENCE)) {
          found.push({
            file: path,
            line: source.getLineAndCharacterOfPosition(node.getStart(source)).line + 1,
            where,
            value: hit[0],
          });
        }
      }
      ts.forEachChild(node, visit);
    };
    visit(source);
  }
  return found;
}

/**
 * `src/**` 전수의 문자열. `extra` 는 **합성 원문**을 같은 추출 경로로 흘려보내는 자리다(양성
 * 대조가 정규식만이 아니라 **모집단까지** 지나게 하려는 것 — `screenProgram` 의 오버레이 관례).
 */
export function domReachableStringsOf(root = srcDir, extra = new Map()) {
  const found = [];
  const files = [
    ...screenFilesIn(root).map((relative) => [relative, readFileSync(resolve(root, relative), 'utf8')]),
    ...extra,
  ];
  for (const [path, text] of files) {
    const source = sourceOf(path, text);
    const visit = (node) => {
      const value = literalOf(node);
      if (value !== undefined && value.trim() !== '') {
        const pos = node.getStart(source);
        // `pos` 는 **노드의 자리**다(r2 vr M-1) — 걷어 낸 문구 판정이 차감을 파일이 아니라
        // 선언의 원소 노드로 좁히는 데 쓴다. 줄 번호로는 한 줄에 둘이 서면 갈리지 않는다.
        found.push({
          file: path,
          line: source.getLineAndCharacterOfPosition(pos).line + 1,
          pos,
          value,
        });
      }
      ts.forEachChild(node, visit);
    };
    visit(source);
  }
  return found;
}

/* ── 라우트 경계 — 던진 값의 원문을 쥐는 자리 ────────────────────────────────── */

/**
 * 「오류 원문을 그리지 않는다」를 **소스에서** 재는 축. 앵커는 이름이 아니라 **그 훅의 호출**이다:
 * `useRouteError()` 를 부르는 파일은 던진 값을 쥔 파일이고, 그 안에서 `.message` 접근이나
 * `String(…)` 변환은 원문을 글자로 바꾸는 유일한 두 꼴이다.
 *
 * **경계를 적어 둔다**(v L-2 로 정정). 이 축이 세는 것은 그 **두 꼴뿐**이고 `const { message } =
 * useRouteError()` · 템플릿 변환 · `toString()` 은 보지 못한다 — 앞 판의 주석이 그 둘을 「원문을
 * 글자로 바꾸는 유일한 두 꼴」이라고 적었는데 **거짓이다**. 구조분해 꼴은 **렌더 층의 경계
 * test 가 잡는다**(verifier 실측) — 두 층 방어가 그 자리를 든다. 오류 값을 다른 파일로 넘겨
 * 그리는 길도 이 축 밖이다(오늘 0). 이 축은 그 파일 안의 `.message` 를 **쓰임과 무관하게**
 * 문다 — 보수적인 방향이고, 그 값을 쥐어야 하는 날 축을 어디서 재는지는 그때의 결정이다.
 */
export function routeErrorRawUsesOf(root = srcDir, extra = new Map()) {
  const found = [];
  const files = [
    ...screenFilesIn(root).map((relative) => [relative, readFileSync(resolve(root, relative), 'utf8')]),
    ...extra,
  ];
  for (const [path, text] of files) {
    const source = sourceOf(path, text);
    let anchored = false;
    const anchor = (node) => {
      if (ts.isCallExpression(node) && ts.isIdentifier(node.expression) && node.expression.text === 'useRouteError') {
        anchored = true;
      }
      ts.forEachChild(node, anchor);
    };
    anchor(source);
    if (!anchored) {
      continue;
    }
    const visit = (node) => {
      if (ts.isPropertyAccessExpression(node) && node.name.text === 'message') {
        found.push({ file: path, kind: '원문 속성 접근' });
      }
      if (ts.isCallExpression(node) && ts.isIdentifier(node.expression) && node.expression.text === 'String') {
        found.push({ file: path, kind: '원문 문자열 변환' });
      }
      ts.forEachChild(node, visit);
    };
    visit(source);
  }
  return found;
}

/* ── 렌더 층을 읽는다 — 등식 둘 ──────────────────────────────────────────────── */

/** 렌더 층이 import 한 표시층 모듈의 basename. 문자열 grep 이 아니라 import 선언을 읽는다. */
export function displayModulesOf(text, path = RENDER_LAYER) {
  const source = sourceOf(path, text);
  const found = new Set();
  ts.forEachChild(source, (node) => {
    if (!ts.isImportDeclaration(node) || !ts.isStringLiteral(node.moduleSpecifier)) {
      return;
    }
    const specifier = node.moduleSpecifier.text;
    if (specifier.includes('/display/')) {
      found.add(`${basename(specifier)}.ts`);
    }
  });
  return found;
}

/** 렌더 층이 **실제로 그리는** JSX 요소 이름. 선언 목록이 아니라 코드 자신을 읽는다. */
export function renderedElementsOf(text, path = RENDER_LAYER) {
  const source = sourceOf(path, text);
  const found = new Set();
  const visit = (node) => {
    if (ts.isJsxSelfClosingElement(node) || ts.isJsxOpeningElement(node)) {
      const name = node.tagName.getText(source);
      if (/^[A-Z]/u.test(name)) {
        found.add(name);
      }
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  return found;
}

/* ── 단언 ─────────────────────────────────────────────────────────────────────── */

const renderLayer = readFileSync(resolve(srcDir, RENDER_LAYER), 'utf8');
const shapes = shapesOf(renderLayer);
const styleShapes = shapesOf(renderLayer, 'COPY_STYLE_SHAPES');
const sentenceBreak = sentencePatternOf(renderLayer, 'COPY_SENTENCE_BREAK');
const sentenceTrim = sentencePatternOf(renderLayer, 'COPY_SENTENCE_TRIM');
const styleSamples = objectLiteralsOf(renderLayer, 'COPY_STYLE_SAMPLES', ['text', 'shapes']);
const retiredDeclaration = retiredDeclarationElementsOf(readFileSync(resolve(srcDir, RETIRED_DECLARATION), 'utf8'));
const retired = retiredDeclaration.map((one) => one.value);
// **모듈 꼭대기에서 부른다**(선례 `screen-card-coverage.test.mjs` 와 같은 자리). 이 호출은 TS
// 프로그램과 타입 검사기를 세우므로, `it` 안에 두면 전체 suite 의 병렬 아래에서 5s 기본 상한을
// 넘는다(실측: 단독 2.1s · 전건 5.8s 타임아웃).
const { obligations } = collectScreenVocabulary(webRoot);
const derived = derivedIdsOf();
const corpus = domReachableStringsOf();

describe('문면 게이트 — 모집단과 금지 집합이 비지 않았다', () => {
  it('금지 꼴 · 접두사 · OPEN ID · 문자열 모집단의 하한', () => {
    // 하한은 **오늘 실측의 바닥**이다(수를 박지 않는다 — 늘어나는 쪽은 자유다).
    expect(shapes.length).toBeGreaterThanOrEqual(5);
    expect(derived.prefixes.length).toBeGreaterThanOrEqual(5);
    expect(derived.open.length).toBeGreaterThanOrEqual(100);
    expect(derived.capability.length).toBeGreaterThanOrEqual(50);
    expect(corpus.length).toBeGreaterThanOrEqual(1500);
  });
});

describe('문면 게이트 — 포함 단언(금지 판정이 등록부를 덮는다)', () => {
  /**
   * **전칭이다**(팀장 판정 2026-11-18): 「잔여가 오늘 몇 개」가 아니라 「유도 집합 ⊂ 금지 판정」.
   * 유도를 번호 없는 ID 토막까지 넓혔으므로 이 단언이 그 잔여까지 든다.
   */
  it('capability map 이 선언한 ID 전수가 금지 판정에 걸린다', () => {
    const uncovered = [...derived.open, ...derived.capability].filter((id) => forbiddenIn(id, shapes).length === 0);
    expect(uncovered).toEqual([]);
  });

  /** 접두 꼴의 접두사 집합 == §0.6 의 표. 사본이 아니라 등식이다(양방향). */
  it('접두 꼴에 박힌 접두사가 등록부의 표와 같다', () => {
    const inShape = [...shapePrefixesOf(shapes)].sort();
    const inTable = [...derived.prefixes].sort();
    expect(inShape).toEqual(inTable);
    expect(inShape.length).toBeGreaterThanOrEqual(5);
  });

  /** 그 잔여가 **오늘 화면에 닿는 자리**는 0 이다(위 판정이 그것을 센다 — 여기서는 수를 적는다). */
  it('번호 없는 ID 토막이 DOM 에 닿는 자리가 0 이다', () => {
    const bare = derived.capability.filter((id) => !/-\d+$/u.test(id));
    expect(bare.length).toBeGreaterThan(0);
    const reached = corpus.filter((one) => bare.some((id) => one.value.includes(id)));
    expect(reached.map((one) => `${one.file}:${one.line}`)).toEqual([]);
  });
});

describe('문면 게이트 — 소스 층 판정', () => {
  it('src 전수의 DOM 에 닿을 수 있는 문자열에 개발 코드가 0 이다', () => {
    const hits = corpus
      .flatMap((one) => forbiddenIn(one.value, shapes).map((found) => `${one.file}:${one.line} [${found.name}] ${found.hits.join(' ')}`))
      .sort();
    expect(hits).toEqual([]);
  });
});

/* ── 걷어 낸 문구 — 같은 모집단, 선언은 출하 모듈 ──────────────────────────────── */

/**
 * 선언의 **원소 노드**만 뺀 모집단(r2 vr M-1).
 *
 * 앞 판은 `one.file !== RETIRED_DECLARATION` 이었다 — 차감의 단위가 파일이라 선언이 사는 출하
 * 모듈에 **새로 더해지는 렌더 문자열**도 함께 판정 밖이었다(변이 N9). 자리로 좁히면 그 파일의
 * 다른 글자(사전의 이름씨 넷)는 모집단에 남고, 빠지는 것은 금지 목록 자신뿐이다.
 */
const declarationPositions = new Set(retiredDeclaration.map((one) => one.pos));
const scanned = corpus.filter(
  (one) => one.file !== RETIRED_DECLARATION || !declarationPositions.has(one.pos),
);

describe('문면 게이트 — 걷어 낸 문구가 화면에 돌아오지 않는다 (17A r1 cr ④)', () => {
  it('걷어 낸 문구 집합이 비지 않았다 — 비면 아래 판정이 공허하다', () => {
    expect(retired.length).toBeGreaterThanOrEqual(5);
    expect(retired.filter((one) => one.trim() === '')).toEqual([]);
  });

  /**
   * **전수 판정**. 렌더 층은 `renderAll()` 이 마운트하는 카드·표·자리 표만 보므로 화면 전수가
   * 아니다 — 그래서 「다음 화면이 그 이름을 다시 쓸 때 `npm run test` 가 초록」인 구멍이 있었다.
   * 이 층이 그 구멍을 닫는다(오늘 적중 0 이라 전칭이 비용 없이 선다).
   */
  it('src 전수의 DOM 에 닿을 수 있는 문자열에 걷어 낸 문구가 0 이다', () => {
    const hits = scanned
      .flatMap((one) => retired.filter((old) => one.value.includes(old)).map((old) => `${one.file}:${one.line} ${old}`))
      .sort();
    expect(hits).toEqual([]);
  });

  /**
   * **차감이 금지 목록 자신뿐이다**(r2 vr M-1 · cr ⑦).
   *
   * 앞 판의 단언은 「차감한 수 == 선언 파일의 조각 수」였는데 그 둘은 **같은 술어의 여집합과
   * 집합**이라 항등식이었다 — 차감이 넓은 것을 어느 줄도 잡지 못했다. 이제 기준이 **금지 목록의
   * 길이**다: 차감이 파일로 되돌아가면(그 파일에 다른 글자가 있으므로) 수가 어긋나 붉는다.
   *
   * 그리고 **빠진 조각이 곧 그 목록**임을 값으로도 맞댄다 — 수만 맞고 다른 조각이 빠지는 꼴을
   * 막는다.
   */
  it('차감한 조각이 금지 목록 자신과 같다', () => {
    const dropped = corpus.filter((one) => !scanned.includes(one));
    expect(dropped.length, '차감한 조각 수가 금지 목록 길이와 다르다').toBe(retired.length);
    expect(dropped.map((one) => one.value).sort()).toEqual([...retired].sort());
    expect(dropped.every((one) => one.file === RETIRED_DECLARATION), '선언 밖 조각이 빠졌다').toBe(true);
  });

  /**
   * **선언 파일의 다른 글자는 모집단에 남는다**(변이 N9 이 지나간 자리).
   *
   * 그 파일은 사전이 사는 **출하 모듈**이라 렌더되는 이름씨가 함께 산다. 차감이 파일이던 동안은
   * 거기 새 상수를 더해 렌더 층이 마운트하지 않는 화면에서 그리면 두 층 모두 못 봤다.
   */
  it('선언 파일의 금지 목록 밖 글자는 판정 안에 남는다', () => {
    const kept = scanned.filter((one) => one.file === RETIRED_DECLARATION);
    expect(kept.length, '선언 파일이 통째로 빠졌다 — 차감이 파일 단위다').toBeGreaterThan(0);
    // 비공허: 남은 것 가운데 적어도 하나가 **렌더되는 사전 값**이다.
    expect(kept.map((one) => one.value)).toContain('자격·하한 근거 확인');
  });
});

describe('문체 게이트 — src 전수가 한 문체로 선다 (M18/18A D-8 · D-13)', () => {
  /**
   * **모집단이 전수다**(D-13). 빼는 것은 걷어 낸 문구 장부의 **선언 하나**뿐이고(그 차감은 위
   * 절이 파일 아닌 **원소 노드**로 좁혀 두었다 — 같은 `scanned` 를 쓴다), 그 밖의 차감을 하나 더
   * 두면 그것이 곧 우회 축이 된다.
   *
   * **`throw` 의 문면도 모집단 안이다.** 지침 §1 끝이 개발 오류 문면에도 같은 문체를 요구하는
   * 이유가 이것이다: 게이트가 「화면에 닿지 않는 문장」을 따로 가르면 그 가름이 우회로가 된다
   * (문장을 `throw` 안으로 옮기면 지나간다).
   */
  it('src 전수의 DOM 에 닿을 수 있는 문장이 지침의 문체를 벗어나지 않는다', () => {
    const hits = scanned
      .flatMap((one) =>
        styleHitsIn(one.value, styleShapes, sentenceBreak, sentenceTrim).map((found) => `${one.file}:${one.line} ${found}`),
      )
      .sort();
    expect(hits).toEqual([]);
  });

  /** 술어와 **끊어 낸 문장**의 하한 — 0 이면 위 판정이 공허하다(늘어나는 쪽은 자유다). */
  it('술어 셋 · 끊는 자리 · 다듬기 집합 · 끊어 낸 문장의 하한', () => {
    expect(styleShapes.length).toBe(3);
    // 끊는 자리와 다듬기 집합이 **한 선언에서** 온다(D-27) — 비면 읽는 자리가 던진다.
    for (const mark of ['—', ',', ';', ':', '(']) {
      expect(sentenceBreak, `끊는 자리에 ${mark} 가 없다`).toContain(mark);
    }
    expect(sentenceTrim.length).toBeGreaterThan(0);
    const sentences = scanned.flatMap((one) => sentencesOf(one.value, sentenceBreak, sentenceTrim));
    expect(sentences.length).toBeGreaterThanOrEqual(700);
  });

  /**
   * **문자 참조는 쓰지 않는다**(D-36). 필요한 글자는 글자 그대로 적는다 — 그래야 AST 가 보는 값과
   * 브라우저가 그리는 글자가 같고, 문체 술어가 문장 끝을 제대로 본다.
   */
  it('JSX 글자·속성에 문자 참조가 없다', () => {
    expect(characterReferencesOf().map((one) => `${one.file}:${one.line} [${one.where}] ${one.value}`)).toEqual([]);
  });

  /**
   * **걷은 문구 장부는 화면이 읽지 않는다**(D-39 · vr L-3). 장부의 원소는 문체 판정에서 빠지므로
   * (차감이 선언의 원소 노드로 좁혀 있다), 화면이 장부를 읽을 수 있으면 그 예외가 **문장을 숨기는
   * 자리**가 된다 — 새 문장을 장부에 넣고 색인으로 그리면 두 층이 초록이다.
   *
   * 경계 절의 「게이트와 그 설정을 고치는 저자」에 속하는 길이지만 값이 싸서 실측으로 세운다:
   * 그 이름은 **선언 파일에서 선언 하나**, 그 밖의 test 아닌 `src` 파일에서 **0** 이다.
   */
  it('걷은 문구 장부를 화면이 읽지 않는다', () => {
    const swept = screenFilesIn(srcDir);
    // **모집단의 하한**(필수) — 훑는 자리를 선언 파일 하나로 좁히면 이 판정이 공허해진다.
    // 좁히는 변이가 그때도 초록이었다(실측). 그래서 넓이를 먼저 단언한다.
    expect(swept.length).toBeGreaterThanOrEqual(40);
    expect(swept).toContain(RETIRED_DECLARATION);
    const referrers = [];
    for (const relative of swept) {
      const source = sourceOf(relative, readFileSync(resolve(srcDir, relative), 'utf8'));
      const visit = (node) => {
        if (ts.isIdentifier(node) && node.text === RETIRED_COPY_NAME) {
          referrers.push(relative);
        }
        ts.forEachChild(node, visit);
      };
      visit(source);
    }
    expect([...new Set(referrers)]).toEqual([RETIRED_DECLARATION]);
    expect(referrers.filter((one) => one === RETIRED_DECLARATION)).toHaveLength(1);
  });
});

describe('문체 게이트 — 양성·음성 대조 (소스 층)', () => {
  /**
   * 심은 세 줄이 **모집단을 지나** 붉는다 — 정규식만 재는 대조가 아니다(합성 원문이 같은 추출
   * 경로를 지난다). `throw` 안의 평서형도 같은 모집단이라는 것을 넷째 조각이 든다(D-13).
   */
  it('심은 네 줄이 모집단을 지나 붉는다', () => {
    const planted = new Map([
      [
        '__style_probe__.tsx',
        'export const A = () => <p>판정하지 않는다</p>;\n' +
          'export const B = () => <p>정보를 채우면 더 정확히 골라드려요</p>;\n' +
          'export const C = () => <p>금액을 직접 입력하십시오.</p>;\n' +
          'export function D() {\n  throw new Error("시각을 읽지 못했다");\n}\n',
      ],
    ]);
    const probed = domReachableStringsOf(srcDir, planted).filter((one) => one.file.includes('probe'));
    expect(probed.length, '합성 원문이 모집단을 지나지 못했다').toBeGreaterThanOrEqual(4);
    const names = new Set(
      probed.flatMap((one) =>
        styleHitsIn(one.value, styleShapes, sentenceBreak, sentenceTrim).map((found) => /^\[([^\]]+)\]/u.exec(found)?.[1] ?? ''),
      ),
    );
    expect([...names].sort()).toEqual(['「십시오」·「하세요」', '평서형 서술', '해요체 서술'].sort());
    // `throw` 의 문면이 **같은 모집단**이다 — 그 조각 하나가 평서형으로 걸린다.
    const inThrow = probed.filter((one) => one.value.includes('시각을 읽지 못했다'));
    expect(inThrow.length).toBe(1);
    expect(styleHitsIn(inThrow[0].value, styleShapes, sentenceBreak, sentenceTrim).length).toBeGreaterThan(0);
  });

  /**
   * **끊긴 앞 절도 본다**(D-14 · D-26) — 마지막 절만 고친 줄이 지나가지 않는다. 기호 다섯을
   * 한 줄씩 먹인다: 줄표가 닫은 틈의 형제가 쉼표·쌍점·쌍반점·여는 괄호다.
   */
  it.each([
    ['줄표', '낙찰자가 없다 — 판정하지 못한 것과 다릅니다'],
    ['쉼표', '낙찰자가 없다, 판정하지 못한 것과 다릅니다'],
    ['쌍점', '낙찰자가 없다: 판정하지 못한 것과 다릅니다'],
    ['쌍반점', '낙찰자가 없다; 판정하지 못한 것과 다릅니다'],
    ['여는 괄호', '낙찰자가 없다(판정하지 못한 것과 다릅니다)'],
  ])('마지막 절만 고친 줄이 붉는다 — %s', (_mark, planted) => {
    const hits = styleHitsIn(planted, styleShapes, sentenceBreak, sentenceTrim);
    expect(hits).toHaveLength(1);
    expect(hits[0]).toContain('[평서형 서술]');
    expect(hits[0]).toContain('낙찰자가 없다');
  });

  /**
   * **표본 전수가 선언의 판정과 같다**(D-32 · cr r2 LOW B). 렌더 층이 **같은 선언**을 두고 같은
   * 주장을 들므로, 이 등식이 「두 층이 같은 표본에 같은 판정을 낸다」를 묶는다 — 로직은 두 벌이고
   * 합칠 수 없다(`src` 밖 모듈은 TS 프로그램에 들지 않아 그 import 가 **`typecheck` 에서**
   * 멈춘다 — W-4 는 그 불변식을 단언하는 쪽이다).
   *
   * 표본에는 **다듬기 집합이 없으면 조용해지는 둘**이 있다(낫표로 끝나는 절 · 괄호로 싼 절).
   */
  it.each(styleSamples)('표본의 판정이 선언과 같다 — $text', ({ text, shapes }) => {
    const expected = shapes === '' ? [] : shapes.split(' · ');
    const names = styleHitsIn(text, styleShapes, sentenceBreak, sentenceTrim).map(
      (one) => /^\[([^\]]+)\]/u.exec(one)?.[1] ?? '',
    );
    expect([...new Set(names)].sort()).toEqual([...expected].sort());
  });

  it('표본에 걸리는 것과 걸리지 않는 것이 함께 있다', () => {
    const hit = styleSamples.filter((one) => one.shapes !== '');
    expect(hit.length).toBeGreaterThanOrEqual(10);
    expect(styleSamples.filter((one) => one.shapes === '').length).toBeGreaterThanOrEqual(4);
    for (const shape of styleShapes) {
      expect(hit.some((one) => one.shapes.includes(shape.name)), shape.name).toBe(true);
    }
  });

  /**
   * **다듬기 집합이 일을 한다**(D-32 · cr r2 MEDIUM A). 「비면 던진다」는 비공허이고 옳음이
   * 아니다 — 그 집합을 공백만 깎는 꼴로 바꿔치우면 이 넷이 조용해진다(변이로 실측).
   */
  it.each([
    '값이 없다」',
    '(판정하지 않는다)',
    '판정하지 않는다…',
    '값이 없다~',
    // 열거를 성질로 바꾼 뒤 함께 닫히는 셋(D-37 · vr L-1) — 앞 판은 이 셋에서 조용했다.
    '값이 없다”',
    '값이 없다*',
    '값이 없다⋯',
  ])(
    '끝 기호를 깎아야 서는 문장이 붉는다 — %s',
    (planted) => {
      const hits = styleHitsIn(planted, styleShapes, sentenceBreak, sentenceTrim);
      expect(hits.length).toBeGreaterThan(0);
      expect(hits[0]).toContain('[평서형 서술]');
    },
  );

  /** 지침이 쓰라고 한 꼴과 **데이터가 아닌 식별자**는 걸리지 않는다 — 넓어지는 변이를 잡는다. */
  it('지침의 꼴과 코드 토막이 걸리지 않는다', () => {
    const kept = [
      '아직 받지 못했습니다',
      '금액을 직접 입력해 주세요',
      '로그아웃하시겠습니까?',
      // 「죠」 가 아니라 **명사**로 끝나는 말 — 술어가 꼬리 글자 하나로 넓어지지 않는다(D-38).
      '담기 · 수동 · 맞춤법 교정 대조',
      '담기 · 다시 불러오기 · 판정 보류',
      'REQUIREMENT_DATA_ABSENT',
      'suggestion-order',
      'flex min-h-12 items-center',
    ];
    expect(kept.filter((one) => styleHitsIn(one, styleShapes, sentenceBreak, sentenceTrim).length > 0)).toEqual([]);
  });
});

describe('문자 참조 게이트 — 양성·음성 대조 (소스 층)', () => {
  /**
   * **심은 문자 참조가 모집단을 지나 붉는다**(D-36 · vr B1b–e). 세 꼴을 한 줄씩 먹인다 — 이름 ·
   * 십진 · 열여섯진. 렌더 층이 마운트하지 않는 화면이라도 이 층이 받는다.
   */
  it.each([
    ['이름', '<p>시작할 수 있다&nbsp;</p>'],
    ['십진', '<p>시작할 수 있다&#46;</p>'],
    ['열여섯진', '<p>시작할 수 있다&#x2026;</p>'],
    ['속성', '<p title="시작할 수 있다&hellip;">값</p>'],
  ])('심은 문자 참조가 붉는다 — %s', (_kind, body) => {
    const planted = new Map([['__entity_probe__.tsx', `export const P = () => (${body});\n`]]);
    const hits = characterReferencesOf(srcDir, planted).filter((one) => one.file.includes('probe'));
    expect(hits.length, '합성 원문이 모집단을 지나지 못했다').toBeGreaterThan(0);
  });

  /**
   * **풀리지 않는 자리는 물지 않는다**(음성 대조). JS 식 안의 문자열은 브라우저가 참조를 풀지
   * 않으므로 같은 글자가 화면에 그대로 보인다 — 문체가 아니라 오타이고 이 게이트의 일이 아니다.
   * 참조가 아닌 `&`(「A & B」 · 속성의 중괄호 식)도 물지 않는다.
   */
  it.each([
    ['JS 식 안의 문자열', `export const P = () => <p>{'시작할 수 있다&nbsp;'}</p>;\n`],
    ['홑 앰퍼샌드', 'export const P = () => <p>수집 &amp 저장</p>;\n'],
    ['중괄호 속성', 'export const P = () => <p title={"값&nbsp;"}>값</p>;\n'],
  ])('참조가 아닌 자리는 물지 않는다 — %s', (_kind, body) => {
    const planted = new Map([['__entity_quiet__.tsx', body]]);
    expect(characterReferencesOf(srcDir, planted).filter((one) => one.file.includes('quiet'))).toEqual([]);
  });

  /** 문자 참조가 **문체 술어를 조용하게 만든다**는 사실 자체를 적어 둔다 — 그래서 금지한다. */
  it('문장 끝의 문자 참조는 문체 술어를 지나간다', () => {
    expect(styleHitsIn('시작할 수 있다&nbsp;', styleShapes, sentenceBreak, sentenceTrim)).toEqual([]);
    expect(styleHitsIn('시작할 수 있다', styleShapes, sentenceBreak, sentenceTrim).length).toBeGreaterThan(0);
  });
});

describe('문면 게이트 — 걷어 낸 문구의 양성·음성 대조', () => {
  it('심은 옛 문구가 모집단을 지나 붉는다', () => {
    const planted = new Map([
      ['__retired_probe__.tsx', 'export const P = () => <p>담으면 투찰가를 요청하고 기록할 수 있습니다.</p>;\n'],
    ]);
    const probed = domReachableStringsOf(srcDir, planted).filter((one) => one.file.includes('probe'));
    expect(probed.length, '합성 원문이 모집단을 지나지 못했다').toBeGreaterThan(0);
    expect(probed.flatMap((one) => retired.filter((old) => one.value.includes(old))).length).toBeGreaterThan(0);
  });

  /** 남겨 두기로 한 어휘를 물지 않는다 — 목록이 넓어지는 변이는 이쪽이 잡는다. */
  it('남겨 둔 어휘가 걸리지 않는다', () => {
    const kept = ['투찰가', '투찰가 3안', '잠정 1위 투찰가', '내 투찰가', '현재 진행 중인 투찰 건수'];
    expect(kept.filter((one) => retired.some((old) => one.includes(old)))).toEqual([]);
  });
});

describe('문면 게이트 — 양성·음성 대조', () => {
  it('심은 문면 하나가 모집단을 지나 붉는다', () => {
    // 합성 원문이 **같은 추출 경로**를 지난다 — 정규식만 재는 대조가 아니다.
    const planted = new Map([['__copy_gate_probe__.tsx', 'export const P = () => <p>사유는 SET-03 이다</p>;\n']]);
    const probed = domReachableStringsOf(srcDir, planted).filter((one) => one.file.includes('probe'));
    expect(probed.length).toBeGreaterThan(0);
    expect(probed.flatMap((one) => forbiddenIn(one.value, shapes)).length).toBeGreaterThan(0);
  });

  it('계약이 지명한 음성 대조가 걸리지 않는다', () => {
    const negatives = ['D-0', 'D-1', 'D-14', 'D+3', 'SYN-M9-0', 'SYN-M9-CASE', 'policy-values.md §1.2', 'UNSUPPORTED_SCHEMA', '2026-11-18'];
    const flagged = negatives.filter((one) => forbiddenIn(one, shapes).length > 0);
    expect(flagged).toEqual([]);
  });

  it('상류 하네스 공고번호는 **양성**이다 — 렌더되면 붉어야 한다', () => {
    expect(forbiddenIn('SYN-M9-OPEN-REBID', shapes).length).toBeGreaterThan(0);
  });

  it('음수 금액이 이어 붙은 글자는 가짜 ID 를 만든다 — 그래서 렌더 층이 노드 단위로 읽는다', () => {
    expect(forbiddenIn('차이 금액 R-4,000원', shapes).length).toBeGreaterThan(0);
    expect(forbiddenIn('차이 금액 R\u0001-4,000원', shapes)).toEqual([]);
  });
});

describe('문면 게이트 — 라우트 경계가 던진 값의 원문을 쥐지 않는다', () => {
  it('출하 코드에 그 자리가 0 이다', () => {
    expect(routeErrorRawUsesOf()).toEqual([]);
  });

  it('그 축이 공허하지 않다 — 심은 자리 하나가 붉는다', () => {
    const planted = new Map([
      [
        '__route_probe__.tsx',
        'import { useRouteError } from "react-router";\n' +
          'export function P() {\n  const e = useRouteError();\n  return <p>{e instanceof Error ? e.message : String(e)}</p>;\n}\n',
      ],
    ]);
    const found = routeErrorRawUsesOf(srcDir, planted).filter((one) => one.file.includes('probe'));
    expect(found.length).toBeGreaterThanOrEqual(2);
  });
});

describe('문면 게이트 — 렌더 층의 모집단이 뒤처지지 않는다', () => {
  it('표시층 모듈 전수를 렌더 층이 든다', () => {
    const onDisk = new Set(screenFilesIn(resolve(srcDir, 'display')));
    const held = displayModulesOf(renderLayer);
    expect([...onDisk].filter((one) => !held.has(one)).sort()).toEqual([]);
  });

  it('카드 의무 전수를 렌더 층이 그린다', () => {
    const drawn = renderedElementsOf(renderLayer);
    expect(obligations.map((one) => one.name).filter((name) => !drawn.has(name)).sort()).toEqual([]);
  });
});
