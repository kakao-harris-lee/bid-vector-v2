import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import ts from 'typescript';
import { describe, expect, it } from 'vitest';

import { withKotlinSource } from './kotlin-source.mjs';

/**
 * **내려놓기 둘의 출발 상태·주체를 정본에 묶는다**(M13/13D, 설계 검토 OPEN-3).
 *
 * 등재된 사실: 응답(`BidCase`)에 **열린 명령 집합 칸이 없다.** 그래서 화면은 「어느 상태에서
 * 「나중에」·「건너뜀」이 열리는가」를 **사본**으로 들고, 그 사본이 정본과 갈리면 운영자가 버튼을
 * 눌러 409 를 본다(반대 방향은 열린 전이가 화면에 없는 것이다). 서버가 그 집합을 응답에 실으면
 * 이 게이트는 **필요 없어진다** — 그 길은 승인 경계라 지금 열거를 구조로 닫는다.
 *
 * 선례와 같은 규율이다(교차 언어 어휘 등식): node 에 Kotlin 파서가 없으므로 정본을 **텍스트로**
 * 읽고, 그래서 술어를 「꼴이 바뀌면 **던진다**」로 닫는다. 조용히 빈 집합을 내는 길 — 모든 등식이
 * 공허해지는 길 — 을 두지 않는다. 읽지 못하는 조각을 **버리지 않는다**: 이 게이트가 막으려는
 * 것이 정확히 「정본이 바뀌었는데 화면이 안 붉어진다」이므로 읽기가 그 꼴을 만들어서는 안 된다.
 *
 * **공개 표면이 0 이다.** 추출 커널은 이 파일 안 함수이고 양성·음성 대조가 합성 Kotlin 조각을
 * 그 커널에 직접 먹인다(정본 파일을 고치지 않는다). 원문은 공유 읽기가 **넘긴 함수의 매개변수
 * 하나**로만 들어오므로 이 파일에 원문을 나르는 흐름이 없다.
 *
 * 범위는 **두 명령**이다(팀장 판정). 추출 커널은 명령을 인자로 받으므로 넓히는 일은 뒷날 한 줄
 * 이지만, 기존 전이 넷까지의 확대는 범위 밖이고 OPEN 후보로 등재했다.
 */

const webRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const readWeb = (relative) => readFileSync(resolve(webRoot, relative), 'utf8');

const EXIT_MODULE = 'src/display/bidBoxDisplay.ts';
const JOURNEY_LABEL_MODULE = 'e2e/journey/shared.ts';
const STATE_MODULE = 'src/display/caseDisplay.ts';
const GENERATED_MODULE = 'src/api/generated/operator-api.ts';

/** 계약 원문 — 생성 타입이 **값으로 내주지 않는 제약**(글자 수 상한)을 읽는 자리다. */
const contractText = () => readFileSync(resolve(webRoot, '..', 'openapi', 'bidvector-operator-api.yaml'), 'utf8');

/* ── 정본(Kotlin) 쪽 추출 커널 ────────────────────────────────────────────────
   텍스트만 받는다. 공유 읽기가 키를 열고 걷어 이 함수에 먹인다. */

/**
 * `name(` 의 여는 괄호 자리에서 **균형 괄호**로 인자를 쪼갠다.
 *
 * 뒤 쉼표는 Kotlin 의 평범한 표기이고 빈 조각 하나를 낸다 — **맨 뒤의 빈 조각만** 걷고 그 밖의
 * 빈 인자는 던진다(처음 재던 판은 이 처리가 없어 인자 수가 다섯으로 읽혔다).
 */
function argsAt(text, openIndex, what) {
  let depth = 0;
  const parts = [];
  let current = '';
  for (let index = openIndex; index < text.length; index += 1) {
    const character = text[index];
    if (character === '(') {
      depth += 1;
      if (depth === 1) {
        continue;
      }
    } else if (character === ')') {
      depth -= 1;
      if (depth === 0) {
        parts.push(current);
        return withoutTrailingBlank(parts, what);
      }
    }
    if (depth === 1 && character === ',') {
      parts.push(current);
      current = '';
      continue;
    }
    current += character;
  }
  throw new Error(`${what}: 괄호가 닫히지 않았다 — 꼴이 바뀌었다`);
}

function withoutTrailingBlank(parts, what) {
  // 인자가 **하나도 없는** 호출(`listOf()`)은 빈 조각 하나로 읽힌다 — 그것은 「빈 인자」가
  // 아니라 「인자 0 개」다. 둘을 가르지 않으면 빈 열거가 엉뚱한 사유로 거부된다.
  if (parts.length === 1 && parts[0].trim() === '') {
    return [];
  }
  const kept = parts.length > 1 && parts[parts.length - 1].trim() === '' ? parts.slice(0, -1) : parts;
  if (kept.some((one) => one.trim() === '')) {
    throw new Error(`${what}: 빈 인자가 있다 — 꼴이 바뀌었다`);
  }
  return kept;
}

/** `<Prefix>.NAME` 꼴의 토큰 전수. */
function tokensOf(text, prefix) {
  return [...text.matchAll(new RegExp(String.raw`\b${prefix}\.([A-Z][A-Z0-9_]*)`, 'gu'))].map((one) => one[1]);
}

/**
 * 집합 식 하나를 토큰 배열로 — 읽는 꼴은 **둘**이다: 그 자리의 `listOf(…)`·`setOf(…)` 와,
 * **이름으로 가리킨** 같은 꼴의 선언 하나. 그 밖의 꼴(집합 연산·펼치기 등)은 **넓히지 않고
 * 던진다** — 그 꼴이 생기는 날 RED 로 사람을 부르는 쪽이 이 층의 성질이다.
 */
function membersOf(expression, clean, prefix, what) {
  const trimmed = expression.trim();
  if (/^(listOf|setOf)\s*\(/u.test(trimmed)) {
    const pieces = argsAt(trimmed, trimmed.indexOf('('), what);
    const tokens = tokensOf(trimmed, prefix);
    if (tokens.length === 0) {
      throw new Error(`${what}: 열거가 비었다`);
    }
    if (tokens.length !== pieces.length) {
      throw new Error(`${what}: 조각 ${pieces.length} 개인데 ${prefix} 토큰은 ${tokens.length} 개다`);
    }
    return tokens;
  }
  if (/^[A-Z][A-Z0-9_]*$/u.test(trimmed)) {
    return namedMembersOf(clean, trimmed, prefix);
  }
  throw new Error(`${what}: 다룰 수 없는 꼴이다 — ${trimmed.replace(/\s+/gu, ' ').slice(0, 48)}`);
}

/** 이름이 가리키는 `private val NAME = listOf(…)` 를 **정확히 하나** 찾아 푼다. */
function namedMembersOf(clean, name, prefix) {
  const declarations = [...clean.matchAll(new RegExp(String.raw`private\s+val\s+${name}\s*=`, 'gu'))];
  if (declarations.length !== 1) {
    throw new Error(`${name}: 선언이 ${declarations.length} 번이다 — 정본을 가리지 못한다`);
  }
  const rest = clean.slice(declarations[0].index);
  const open = rest.search(/\b(listOf|setOf)\s*\(/u);
  if (open < 0) {
    throw new Error(`${name}: 열거 선언이 아니다`);
  }
  return membersOf(rest.slice(open, rest.indexOf('(', open) + 1 + argsLength(rest, open)), clean, prefix, name);
}

/** 이름 선언의 열거 본문 길이 — 균형 괄호로 센다(줄바꿈 가정을 두지 않는다). */
function argsLength(rest, open) {
  const at = rest.indexOf('(', open);
  let depth = 0;
  for (let index = at; index < rest.length; index += 1) {
    if (rest[index] === '(') depth += 1;
    else if (rest[index] === ')') {
      depth -= 1;
      if (depth === 0) return index - at;
    }
  }
  throw new Error('열거 선언의 괄호가 닫히지 않았다');
}

/** 표를 **조립하는** 식이 이름하는 묶음 전수 — 묶음이 조립에 들지 않으면 그 행은 살아 있지 않다. */
function assembledGroups(clean) {
  const at = clean.indexOf('val BID_TRANSITIONS');
  if (at < 0) {
    throw new Error('정본: 전이표 선언을 찾지 못했다 — 꼴이 바뀌었다');
  }
  const end = clean.indexOf('\n\n', at);
  const groups = new Set(
    [...clean.slice(at, end < 0 ? undefined : end).matchAll(/\b([A-Z][A-Z0-9_]*_ROWS)\b/gu)].map((one) => one[1]),
  );
  if (groups.size === 0) {
    throw new Error('정본: 조립 식이 묶음을 하나도 이름하지 않는다 — 꼴이 바뀌었다');
  }
  return groups;
}

/** 그 호출을 감싼 `private val NAME =` — 호출 자리 앞의 가장 가까운 선언이다. */
function enclosingGroup(clean, index) {
  const hits = [...clean.slice(0, index).matchAll(/private\s+val\s+([A-Z][A-Z0-9_]*)\s*=/gu)];
  if (hits.length === 0) {
    throw new Error('정본: 행을 감싼 묶음 선언을 찾지 못했다');
  }
  return hits[hits.length - 1][1];
}

/**
 * 명령 하나의 **행** — 출발 상태 집합과 주체 집합.
 *
 * anchor 는 **표를 짓는 호출의 둘째 인자**다. 명령 토큰 훑기로는 안 된다(실측: 토큰 전수와 유일
 * 수가 하나 다르고, 그 하나가 표 밖의 비교문이다).
 *
 * 같은 명령의 행 묶음이 **정확히 하나**여야 한다 — 둘이면 살아 있는 집합이 넓어지는데 읽기는 한
 * 묶음만 보게 된다. 그 묶음이 **조립에 들어야** 한다 — 들지 않으면 서버는 전부 거부하는데 화면은
 * 버튼을 계속 보인다.
 */
function transitionRowOf(clean, command) {
  const groups = assembledGroups(clean);
  const rows = [];
  for (const match of clean.matchAll(/\brows\s*\(/gu)) {
    if (/private\s+fun\s+$/u.test(clean.slice(Math.max(0, match.index - 24), match.index))) {
      continue;
    }
    const what = `정본의 ${command} 행`;
    const parts = argsAt(clean, match.index + match[0].length - 1, '행 생성 호출');
    if (parts.length !== 4) {
      throw new Error(`행 생성 호출의 인자가 ${parts.length} 개다 — 꼴이 바뀌었다`);
    }
    if (parts[1].trim() !== `BidCommandTag.${command}`) {
      continue;
    }
    const group = enclosingGroup(clean, match.index);
    if (!groups.has(group)) {
      throw new Error(`${what}: 조립에 없는 묶음(${group})에 있다 — 서버는 그 전이를 받지 않는다`);
    }
    rows.push({
      group,
      /**
       * 출발 집합 — **여기서 푼다**(D-21). 읽는 길이 둘이고 **식의 글자가** 어느 쪽인지 정한다:
       * 열거(또는 이름으로 가리킨 열거)면 그대로, 이 게이트가 아는 **계산식**이면 다시 센다.
       *
       * **미루지 않는다**: 이 층의 성질은 「읽지 못하는 조각에 **그 자리에서** 던진다」이고, 푸는
       * 것을 뒤로 미루면 술어 자신의 음성 대조가 그 순간을 놓친다(실측 — 미뤘더니 그 대조 셋이
       * 조용히 초록이었다).
       *
       * 명령 이름으로 가르지 않는 것은 손 목록을 하나 더 만들지 않기 위해서다 — 커널이 다른
       * 명령을 계산식으로 바꾸는 날 그 목록이 낡는다.
       */
      from:
        COMPUTED_SET_FORMULAS[parts[0].trim()] === undefined
          ? membersOf(parts[0], clean, 'BidStateTag', `${what}의 출발`)
          : computedSetOf(clean, parts[0].trim()).computed,
      // **도착**도 읽는다 — 계산된 집합 하나를 다시 세는 데 쓴다(D-21 ⓑ). 읽는 길은 출발과 같다.
      targets: membersOf(parts[2], clean, 'BidStateTag', `${what}의 도착`),
      actors: membersOf(parts[3], clean, 'ActorKind', `${what}의 주체`),
    });
  }
  if (rows.length !== 1) {
    throw new Error(`정본의 ${command} 행이 ${rows.length} 묶음이다 — 정본을 가리지 못한다`);
  }
  return rows[0];
}

/** 정본에서 읽는다 — 원문은 **넘긴 함수의 매개변수**로만 들어온다. */
const contractRowOf = (command) => withKotlinSource('bidTransitions', transitionRowOf, command);

/**
 * 이 게이트가 아는 **계산식 하나** — 「마감 전 상태에서 초안과 기록을 낳는 전이의 도착을 뺀 것」.
 *
 * 공백을 고른 글자가 이것과 **정확히 같을 때만** 지난다. 그 밖의 꼴은 [membersOf] 가 그렇듯
 * 넓히지 않고 던진다 — 추출기의 성질(「그 꼴이 생기는 날 RED 로 사람을 부른다」)은 그대로다.
 * 배운 꼴을 **하나**로 적어 두는 것이 그 성질을 지키는 방법이다: 공식이 한 글자라도 바뀌면
 * 이 대조가 먼저 멈추고, 게이트가 조용히 낡지 않는다.
 */
const COMPUTED_SET_FORMULAS = {
  REMOVABLE_FROM: {
    formula: 'PRE_SUBMISSION - (DRAFT_ROWS + RECORD_ROWS).values.flatMap { it.allowedTargets }.toSet()',
    /** 그 식이 이름하는 밑 — 이 게이트가 **이미 읽는** 경로로 푼다(손 목록이 아니다). */
    base: 'PRE_SUBMISSION',
  },
};

/** 여는 괄호 자리에서 **균형 괄호**의 끝(닫는 괄호 다음) 자리를 돌려준다. */
function spanEndAt(text, openIndex, what) {
  let depth = 0;
  for (let index = openIndex; index < text.length; index += 1) {
    if (text[index] === '(') {
      depth += 1;
    } else if (text[index] === ')') {
      depth -= 1;
      if (depth === 0) {
        return index + 1;
      }
    }
  }
  throw new Error(`${what}: 괄호가 닫히지 않았다 — 꼴이 바뀌었다`);
}

/**
 * `private val NAME =` 의 **본문**(M18/18E 화면 걸음 D-36).
 *
 * 끝을 **줄 모양으로 자르지 않는다**: 앞 판은 「빈 줄 또는 들여쓰기 없는 줄」까지였고, 그러면
 * 0 열에서 `.` 로 이어지는 사슬(`.filter { … }`)이 본문 **밖**에 남아 글자 대조를 지난다(검증자의
 * 우회 G10 — 게이트가 27/27 초록이었다). 끝은 **다음 선언 앵커**이고, 그 앵커 앞에 `.` 로 이어지는
 * 줄이 있으면 본문에 들어와 대조가 먼저 멈춘다. 사슬임을 알아보는 자리도 따로 둔다.
 */
function declarationBodyOf(clean, name) {
  const declarations = [...clean.matchAll(new RegExp(String.raw`private\s+val\s+${name}\s*(:[^=]*)?=`, 'gu'))];
  if (declarations.length !== 1) {
    throw new Error(`${name}: 선언이 ${declarations.length} 번이다 — 정본을 가리지 못한다`);
  }
  const rest = clean.slice(declarations[0].index + declarations[0][0].length);
  const anchorAt = rest.search(/\n(?:private|internal|public|val|fun|object|class|enum|@|\/\*)/u);
  const body = anchorAt < 0 ? rest : rest.slice(0, anchorAt);
  if (/\n\s*\./u.test(body)) {
    throw new Error(`${name}: 선언이 '.' 로 이어진다 — 이 게이트가 읽는 꼴이 아니다`);
  }
  return body.trim().replace(/\s+/gu, ' ');
}

/**
 * 묶음 하나가 **실제로 든 행들의 도착**(M18/18E 화면 걸음 D-36).
 *
 * 앞 판은 빼는 항을 **명령 이름**으로 다시 셌다 — 커널이 한 행을 그 묶음으로 **옮기면** 실제 출발
 * 집합이 바뀌는데 게이트는 조용했다(검증자의 우회 G9). 공식이 이름하는 것은 명령이 아니라
 * **묶음**이므로 그 선언을 읽는다.
 *
 * 본문은 `rows(…)` 호출들의 합이어야 한다 — 그 밖의 꼴은 넓히지 않고 던진다(이 층의 성질).
 */
function groupTargetsOf(clean, group) {
  if (!assembledGroups(clean).has(group)) {
    throw new Error(`${group}: 조립에 없는 묶음이다 — 서버는 그 행들을 받지 않는다`);
  }
  const body = declarationBodyOf(clean, group);
  const targets = [];
  let at = 0;
  for (const match of body.matchAll(/\brows\s*\(/gu)) {
    const between = body.slice(at, match.index);
    if (!/^\s*\+?\s*$/u.test(between)) {
      throw new Error(`${group}: 행 생성 호출 사이에 「${between.trim().slice(0, 32)}」가 있다 — 읽는 꼴이 아니다`);
    }
    const open = match.index + match[0].length - 1;
    const parts = argsAt(body, open, `${group} 의 행 생성 호출`);
    if (parts.length !== 4) {
      throw new Error(`${group}: 행 생성 호출의 인자가 ${parts.length} 개다 — 꼴이 바뀌었다`);
    }
    targets.push(...membersOf(parts[2], clean, 'BidStateTag', `${group} 의 도착`));
    at = spanEndAt(body, open, `${group} 의 행 생성 호출`);
  }
  if (targets.length === 0) {
    throw new Error(`${group}: 행 생성 호출을 하나도 읽지 못했다`);
  }
  if (!/^\s*$/u.test(body.slice(at))) {
    throw new Error(`${group}: 마지막 호출 뒤에 「${body.slice(at).trim().slice(0, 32)}」가 있다 — 읽는 꼴이 아니다`);
  }
  return targets;
}

/**
 * 계산된 집합을 **다시 센다**(M18/18E 화면 걸음 D-21).
 *
 * ⓐ 선언의 식을 글자로 대조하고(다르면 던진다) ⓑ 게이트가 읽을 수 있는 부분에서 같은 계산을
 * 다시 하고 ⓒ 그 결과를 돌려준다. 빼는 항의 **도착**은 명령의 행에서 오므로, 커널이 그 도착을
 * 바꾸면 여기서 센 집합이 **따라 움직인다**(증인 ④).
 *
 * 묶음 이름(`DRAFT_ROWS`)이 아니라 **명령**으로 빼는 항을 가리키는 것은 이 파일의 추출이 명령을
 * anchor 로 쓰기 때문이다 — 묶음 이름으로 가리키면 추출 경로가 하나 더 생긴다.
 */
function computedSetOf(clean, name) {
  const known = COMPUTED_SET_FORMULAS[name];
  if (known === undefined) {
    throw new Error(`${name}: 이 게이트가 아는 계산식이 아니다`);
  }
  const body = declarationBodyOf(clean, name);
  if (body !== known.formula) {
    throw new Error(`${name}: 공식이 바뀌었다 — 읽은 것은 「${body.slice(0, 96)}」`);
  }
  const base = namedMembersOf(clean, known.base, 'BidStateTag');
  /*
    **빼는 항은 공식의 글자가 이름한다**(D-36) — 손 목록이 아니다. 그 이름은 묶음이고, 묶음이 든
    행들의 도착을 그 선언에서 읽는다(앞 판은 명령 이름으로 다시 세어, 행이 묶음 사이를 옮기면
    조용했다).
  */
  const groups = [...known.formula.matchAll(/\b([A-Z][A-Z0-9_]*_ROWS)\b/gu)].map((one) => one[1]);
  if (groups.length === 0) {
    throw new Error(`${name}: 공식이 묶음을 하나도 이름하지 않는다 — 읽는 꼴이 아니다`);
  }
  const removed = new Set(groups.flatMap((group) => groupTargetsOf(clean, group)));
  const computed = base.filter((one) => !removed.has(one));
  if (computed.length === 0) {
    throw new Error(`${name}: 다시 센 집합이 비었다`);
  }
  if (computed.length >= base.length) {
    throw new Error(`${name}: 뺀 것이 없다 — 진부분집합이 아니다`);
  }
  return { computed, base, removed: [...removed] };
}

/** 정본에서 계산된 집합을 읽는다 — 원문은 넘긴 함수의 매개변수로만 들어온다. */
const contractComputedSetOf = (name) => withKotlinSource('bidTransitions', computedSetOf, name);

/** 그 명령의 **출발 집합** — 읽는 길의 갈림은 [transitionRowOf] 안에서 끝난다(D-21). */
const contractStartSetOf = (command) => contractRowOf(command).from;

/* ── 화면·계약 쪽 읽기(AST·앵커) ──────────────────────────────────────────── */

const parse = (text, name) => ts.createSourceFile(name, text, ts.ScriptTarget.ESNext, true);

/** `as const` · `satisfies` 껍질을 벗긴다. */
function unwrap(node) {
  let current = node;
  while (
    current !== undefined &&
    (ts.isAsExpression(current) ||
      (typeof ts.isSatisfiesExpression === 'function' && ts.isSatisfiesExpression(current)))
  ) {
    current = current.expression;
  }
  return current;
}

const nameText = (node) =>
  ts.isIdentifier(node) || ts.isStringLiteralLike(node) ? node.text : null;

/** 그 이름의 변수 선언이 든 객체 리터럴 — **정확히 하나**여야 한다. */
function objectLiteralOf(sourceText, fileName, name) {
  const source = parse(sourceText, fileName);
  const found = [];
  const visit = (node) => {
    if (ts.isVariableDeclaration(node) && ts.isIdentifier(node.name) && node.name.text === name) {
      const initializer = unwrap(node.initializer);
      if (initializer !== undefined && ts.isObjectLiteralExpression(initializer)) {
        found.push(initializer);
      }
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  if (found.length !== 1) {
    throw new Error(`${fileName}: ${name} 의 객체 리터럴이 ${found.length} 개다 — 꼴이 바뀌었다`);
  }
  return found[0];
}

/** 그 객체 리터럴의 속성 하나 — 없거나 둘이면 던진다. */
function propertyOf(objectLiteral, key, what) {
  const hits = objectLiteral.properties.filter(
    (one) => ts.isPropertyAssignment(one) && nameText(one.name) === key,
  );
  if (hits.length !== 1) {
    throw new Error(`${what}: ${key} 속성이 ${hits.length} 개다`);
  }
  return hits[0].initializer;
}

/**
 * 그 표의 **키 집합** — 값의 꼴을 보지 않는다(표마다 값이 다르다).
 *
 * 속성 대입이 아닌 조각이 있으면 **던진다**: 전개(`...`)로 키를 섞으면 이 추출이 조용히 좁아지고
 * 그 위에 선 등식이 공허해진다.
 */
function screenTableKeys(name) {
  return objectLiteralOf(readWeb(EXIT_MODULE), EXIT_MODULE, name).properties.map((property) => {
    if (!ts.isPropertyAssignment(property)) {
      throw new Error(`${name}: 속성 대입이 아닌 조각이 있다 — 꼴이 바뀌었다`);
    }
    const key = nameText(property.name);
    if (key === null) {
      throw new Error(`${name}: 이름을 읽을 수 없는 속성이 있다`);
    }
    return key;
  });
}

/**
 * 그 표의 **값 집합** — 값이 문자열 리터럴인 표(상태→탭)에만 쓴다. 꼴이 다르면 던진다.
 */
function screenTableValues(name) {
  return objectLiteralOf(readWeb(EXIT_MODULE), EXIT_MODULE, name).properties.map((property) => {
    if (!ts.isPropertyAssignment(property)) {
      throw new Error(`${name}: 속성 대입이 아닌 조각이 있다 — 꼴이 바뀌었다`);
    }
    const value = unwrap(property.initializer);
    if (value === undefined || !ts.isStringLiteralLike(value)) {
      throw new Error(`${name}: ${nameText(property.name) ?? '(이름 없음)'} 의 값이 문자열 리터럴이 아니다`);
    }
    return value.text;
  });
}

/**
 * 그 **배열 리터럴** 안의 객체마다 한 속성을 읽는다 — 탭 줄(`[{ id, label }, …]`)이 그 꼴이다.
 *
 * 객체가 아니거나 그 키가 없으면 **던진다**(조용히 건너뛰면 집합이 좁아지고 등식이 공허해진다).
 */
function arrayObjectField(sourceText, fileName, name, field) {
  const source = parse(sourceText, fileName);
  const found = [];
  const visit = (node) => {
    if (ts.isVariableDeclaration(node) && ts.isIdentifier(node.name) && node.name.text === name) {
      const initializer = unwrap(node.initializer);
      if (initializer !== undefined && ts.isArrayLiteralExpression(initializer)) {
        found.push(initializer);
      }
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  if (found.length !== 1) {
    throw new Error(`${fileName}: ${name} 의 배열 리터럴이 ${found.length} 개다 — 꼴이 바뀌었다`);
  }
  return found[0].elements.map((element) => {
    const object = unwrap(element);
    if (object === undefined || !ts.isObjectLiteralExpression(object)) {
      throw new Error(`${name}: 객체 리터럴이 아닌 원소가 있다`);
    }
    const value = unwrap(propertyOf(object, field, name));
    if (value === undefined || !ts.isStringLiteralLike(value)) {
      throw new Error(`${name}: ${field} 가 문자열 리터럴이 아니다`);
    }
    return value.text;
  });
}

/**
 * **아래 축들이 도는 명령의 범위** — 화면이 든 내려놓기 종류에서 유도한다(D-16 ⓐ).
 *
 * 앞 판은 `['DEFER','SKIP']` 을 **세 자리에 박았다**. 종류가 늘면 키 등식 하나만 붉고 주체 축과
 * 어휘 축은 옛 둘만 조용히 돌았다 — 「새 명령이 그 표들에서 빠지면 붉게 한다」가 그 둘에서는
 * 서지 않았다. 유도로 바꾸면 새 종류가 세 축에 **저절로** 든다.
 *
 * 수집 시점: `it.each` 가 수집 단계에서 이 값을 읽는다. 그래서 이 함수는 **부수효과 없이**
 * 원문만 읽고, 읽지 못하는 꼴에는 던진다(수집이 조용히 0 개 test 를 내지 않는다).
 */
function exitCommands() {
  const kinds = Object.keys(screenExitFromStates());
  if (kinds.length === 0) {
    throw new Error(`${EXIT_MODULE}: 화면이 든 내려놓기가 0 이다`);
  }
  return kinds;
}

/** 화면이 든 내려놓기 출발 집합 — 키마다 문자열 배열이다. */
function screenExitFromStates() {
  const object = objectLiteralOf(readWeb(EXIT_MODULE), EXIT_MODULE, 'EXIT_FROM_STATES');
  const table = {};
  for (const property of object.properties) {
    if (!ts.isPropertyAssignment(property)) {
      throw new Error('화면 표에 속성 대입이 아닌 조각이 있다 — 꼴이 바뀌었다');
    }
    const key = nameText(property.name);
    const value = unwrap(property.initializer);
    if (key === null || value === undefined || !ts.isArrayLiteralExpression(value)) {
      throw new Error(`화면 표의 ${key ?? '(이름 없음)'} 가 배열 리터럴이 아니다`);
    }
    const states = value.elements.map((one) => {
      if (!ts.isStringLiteralLike(one)) {
        throw new Error(`화면 표의 ${key} 에 문자열이 아닌 원소가 있다`);
      }
      return one.text;
    });
    if (states.length === 0) {
      throw new Error(`화면 표의 ${key} 가 비었다`);
    }
    table[key] = states;
  }
  if (Object.keys(table).length === 0) {
    throw new Error('화면 표가 비었다');
  }
  return table;
}

/** 화면이 든 자유 텍스트 상한 — 입력 꼴 표의 그 행이 선언한 값이다. */
function screenSkipMaxChars() {
  const input = objectLiteralOf(readWeb(EXIT_MODULE), EXIT_MODULE, 'ACTION_INPUT');
  const skip = unwrap(propertyOf(input, 'SKIP', '입력 꼴 표'));
  if (skip === undefined || !ts.isObjectLiteralExpression(skip)) {
    throw new Error('입력 꼴 표의 건너뜀 행이 객체 리터럴이 아니다');
  }
  const declared = propertyOf(skip, 'maxChars', '건너뜀 입력 꼴');
  if (!ts.isNumericLiteral(declared)) {
    throw new Error('건너뜀 입력 꼴의 상한이 숫자 리터럴이 아니다');
  }
  return Number.parseInt(declared.text, 10);
}

/** 화면 상태 표의 키 전수 — 상태 전수 루프가 이 집합에서 나온다. */
function screenStateKeys() {
  const object = objectLiteralOf(readWeb(STATE_MODULE), STATE_MODULE, 'BID_CASE_STATE_DISPLAY');
  const keys = object.properties.map((one) => {
    if (!ts.isPropertyAssignment(one)) {
      throw new Error('상태 표에 속성 대입이 아닌 조각이 있다');
    }
    return nameText(one.name);
  });
  if (keys.some((one) => one === null) || keys.length === 0) {
    throw new Error('상태 표의 키를 읽지 못했다');
  }
  return keys;
}

/** 계약이 선언한 상태 어휘 — 생성 타입의 그 칸 유니온이다(W-5 가 문서와 바이트 등식을 든다). */
function contractStateVocabulary() {
  const source = parse(readWeb(GENERATED_MODULE), GENERATED_MODULE);
  const schema = [];
  const visit = (node) => {
    if (
      ts.isPropertySignature(node) &&
      ts.isIdentifier(node.name) &&
      node.name.text === 'BidCase' &&
      node.type !== undefined &&
      ts.isTypeLiteralNode(node.type)
    ) {
      schema.push(node.type);
    }
    ts.forEachChild(node, visit);
  };
  visit(source);
  if (schema.length !== 1) {
    throw new Error(`생성 타입: 건 스키마가 ${schema.length} 개다 — 꼴이 바뀌었다`);
  }
  const state = schema[0].members.find(
    (one) => ts.isPropertySignature(one) && ts.isIdentifier(one.name) && one.name.text === 'state',
  );
  if (state?.type === undefined || !ts.isUnionTypeNode(state.type)) {
    throw new Error('생성 타입: 상태 칸이 유니온이 아니다 — 꼴이 바뀌었다');
  }
  const values = state.type.types.map((one) =>
    ts.isLiteralTypeNode(one) && ts.isStringLiteral(one.literal) ? one.literal.text : null,
  );
  if (values.some((one) => one === null) || values.length === 0) {
    throw new Error('생성 타입: 상태 유니온에 문자열이 아닌 원소가 있다');
  }
  return values;
}

/**
 * 계약 원문의 건너뜀 사유 글자 수 상한. **생성 타입에는 값으로 오지 않는다**(설명 주석에만
 * 있고 칸의 타입은 그냥 문자열이다) — 그래서 이 한 축만 원문을 읽는다.
 *
 * 블록을 앵커로 떼고 그 안에서 **정확히 하나**를 요구한다. 그 문서에 같은 수가 여러 칸에 서므로
 * 전역 훑기로는 어느 칸의 값인지 가릴 수 없다.
 */
function contractSkipMaxLength(yamlText = contractText()) {
  const header = '\n    SkipRequest:\n';
  const at = yamlText.indexOf(header);
  if (at < 0 || yamlText.indexOf(header, at + 1) >= 0) {
    throw new Error('계약: 건너뜀 요청 블록을 하나로 찾지 못했다 — 꼴이 바뀌었다');
  }
  const rest = yamlText.slice(at + header.length);
  const end = rest.search(/\n {4}\S/u);
  const block = end < 0 ? rest : rest.slice(0, end);
  const found = [...block.matchAll(/^\s*maxLength:\s*(\d+)\s*$/gmu)];
  if (found.length !== 1) {
    throw new Error(`계약: 건너뜀 요청 블록의 상한 선언이 ${found.length} 개다 — 꼴이 바뀌었다`);
  }
  return Number.parseInt(found[0][1], 10);
}

/* ── 등식 ─────────────────────────────────────────────────────────────────── */

const sorted = (values) => [...values].sort();

describe('내려놓기 둘의 출발 집합 — 화면 표 == 계약 전이표', () => {
  /**
   * 종류마다 **정본의 출발 집합과 등식**이다 — 범위가 화면의 종류에서 유도되므로 새 종류가
   * 저절로 이 축에 든다(D-16 ⓐ). 셋 다 다른 꼴로 적혀 있어 추출이 같은 길을 쓴다: 그 자리의
   * 열거 · 이름으로 가리킨 선언 · 뺀 집합.
   */
  it.each(exitCommands().map((command) => ({ command })))('$command 의 출발 상태가 정본과 같다', ({ command }) => {
    const from = contractStartSetOf(command);
    const screen = screenExitFromStates();

    expect(from.length, `${command}: 정본의 출발 집합이 비었다 — 등식이 공허해진다`).toBeGreaterThan(0);
    expect(sorted(screen[command])).toStrictEqual(sorted(from));
  });

  /**
   * **계산된 집합 하나는 다시 세어 맞댄다**(M18/18E 화면 걸음 D-21).
   *
   * 그 명령의 출발은 커널에서 **열거가 아니라 계산식**이다(마감 전 상태에서 초안·기록을 낳는
   * 전이의 도착을 뺀 것). 위 등식은 그 이름을 열거로 풀려다 **던진다** — 그것이 추출기의 성질이고,
   * 그 꼴 하나를 배운 자리가 여기다: 식을 글자로 대조한 뒤 **게이트가 이미 읽는 경로**로 같은
   * 계산을 다시 한다.
   */
  it('계산식으로 선 출발 집합이 다시 센 것과 같다', () => {
    const { computed, base, removed } = contractComputedSetOf('REMOVABLE_FROM');
    const screen = screenExitFromStates();

    // 비공허 — 얻은 집합이 비지 않았고 **마감 전 상태의 진부분집합**이다.
    expect(computed.length, '다시 센 집합이 비었다').toBeGreaterThan(0);
    expect(base.length, '빼기 전 집합이 비었다').toBeGreaterThan(computed.length);
    expect(removed.length, '뺀 도착이 하나도 없다 — 계산이 공허하다').toBeGreaterThan(0);
    expect(computed.every((one) => base.includes(one)), '다시 센 집합이 원래 집합 밖으로 나갔다').toBe(true);

    expect(sorted(screen.REMOVE_FROM_BID_BOX)).toStrictEqual(sorted(computed));
  });

  /**
   * 화면이 든 **내려놓기 표 셋의 키가 같은가** — 앞 판은 이 자리가 `['DEFER','SKIP']` 손 목록
   * 이었다(M18/18E 화면 걸음 D-16 ⓐ).
   *
   * 손 목록을 걷은 대신 **표끼리의 등식**을 둔다: 출발 집합 · 버튼 문면 · 되돌림 문면 셋이 같은
   * 종류를 들어야 한다. `tsc` 도 그 셋을 `satisfies Record<ExitActionKind, …>` 로 묶지만, 이
   * 게이트는 **원문을 읽는 독립 패스**라 그 묶음이 풀리는 날(한 표가 그 제약을 잃는 날)을 따로
   * 본다. 아래 축 셋의 **범위도 이 키 집합에서 유도된다** — 종류가 늘면 세 축이 저절로 든다.
   */
  it('화면의 내려놓기 표 셋이 같은 종류를 든다', () => {
    const kinds = sorted(exitCommands());

    expect(kinds.length, '화면이 든 내려놓기가 0 이다 — 아래 축 셋이 공허해진다').toBeGreaterThan(0);
    expect(sorted(screenTableKeys('EXIT_ACTION')), '버튼 문면 표가 다른 종류를 든다').toStrictEqual(kinds);
    expect(sorted(screenTableKeys('EXIT_REVERSIBILITY')), '되돌림 문면 표가 다른 종류를 든다').toStrictEqual(kinds);
  });

  /**
   * **주체 축**(설계 검토 우회 ⑧) — 상태가 맞아도 그 전이가 시스템 전용이면 운영자의 요청은
   * 전부 거부된다. 같은 호출의 넷째 인자라 기계가 같다.
   */
  it('내려놓기 전수를 사용자가 낼 수 있다', () => {
    for (const command of exitCommands()) {
      const { actors } = contractRowOf(command);

      expect(actors.length, `${command}: 주체 집합이 비었다`).toBeGreaterThan(0);
      expect(actors, `${command}: 사용자가 낼 수 없는 전이를 화면이 버튼으로 낸다`).toContain('USER');
    }
  });
});

describe('어휘 축 — 읽은 상태가 계약이 아는 상태인가', () => {
  it('정본에서 읽은 출발 상태 전수가 계약 어휘에 든다', () => {
    const vocabulary = new Set(contractStateVocabulary());

    expect(vocabulary.size, '계약 어휘 추출이 비었다').toBeGreaterThan(0);
    for (const command of exitCommands()) {
      const from = contractStartSetOf(command);

      expect(from.length, `${command}: 출발 집합이 비었다`).toBeGreaterThan(0);
      expect(from.filter((one) => !vocabulary.has(one)), `${command}: 계약이 모르는 상태다`).toStrictEqual([]);
    }
  });

  /**
   * 상태 전수 루프의 **출처가 계약과 같은가.** 그 루프(카드 test)는 화면 상태 표의 키에서
   * 상태를 뽑으므로, 그 집합이 계약 어휘와 같다는 것을 **여기서 독립으로** 센다 — 루프가 자기
   * 출처를 자기 근거로 삼지 않게 하는 자리다.
   */
  it('화면 상태 표의 키 집합이 계약 어휘와 같다', () => {
    expect(sorted(screenStateKeys())).toStrictEqual(sorted(contractStateVocabulary()));
  });
});

describe('탭의 라벨 표 — 탭 식별자의 집합과 등식 (D-16 ⓑ)', () => {
  /**
   * **탭 줄과 상태→탭 표가 같은 식별자를 든다**(M18/18E 화면 걸음 D-16 ⓑ).
   *
   * `satisfies Record<BidCaseState, BidBoxTabId>` 가 「모든 상태가 **선언된** 탭으로 간다」를
   * 묶지만, 반대쪽 — **아무 상태도 가리키지 않는 탭** — 은 타입이 보지 못한다. 그 탭은 운영자에게
   * 영원히 빈 묶음이고 라벨만 선다. 두 집합의 등식이 그 자리를 닫는다.
   *
   * 「전체」는 상태 탭이 아니라 고르기의 다른 축이라 이 표에 없다(그 사실은 그 선언의 주석이
   * 든다) — 그래서 탭 줄의 식별자만 센다.
   */
  it('상태→탭 표의 값 집합이 탭 줄의 식별자와 같다', () => {
    const declared = arrayObjectField(readWeb(EXIT_MODULE), EXIT_MODULE, 'BID_BOX_TABS', 'id');
    const used = screenTableValues('STATE_TAB');

    expect(declared.length, '탭 줄이 비었다 — 아래 등식이 공허해진다').toBeGreaterThan(0);
    expect(sorted([...new Set(used)])).toStrictEqual(sorted([...new Set(declared)]));
  });

  /** 탭 줄에 **같은 식별자가 둘** 있으면 위 등식은 집합이라 잡지 못한다 — 계수로 따로 본다. */
  it('탭 줄의 식별자가 서로 다르다', () => {
    const declared = arrayObjectField(readWeb(EXIT_MODULE), EXIT_MODULE, 'BID_BOX_TABS', 'id');

    expect(new Set(declared).size).toBe(declared.length);
  });

  /*
    **라벨 축은 이 게이트가 읽지 못한다** — 탭 하나의 글자가 공유 이름 사전의 상수에서 온다
    (17A 의 결정: 한 건이 화면마다 다른 이름으로 불리지 않는다). 식별자를 풀려면 import 를 따라가야
    하고, 그 자리를 **조용히 건너뛰면** 집합이 좁아져 등식이 공허해진다(이 파일의 규율). 그래서
    라벨의 서로 다름은 여기서 재지 않고 식별자 축만 닫는다 — 그 사전의 이름이 서로 다르다는 것은
    그 사전의 자기 게이트가 든다.
  */
});

describe('여정 라벨 표의 전수 — 폴백이 숨긴 자리', () => {
  /**
   * **여정의 내려놓기 라벨 표도 화면의 종류와 등식**이다(M18/18E 화면 걸음 D-7).
   *
   * 그 표는 여정 레인의 **자기 사본**이다(출하 표를 들여오면 같은 출처를 자기와 비교한다). 사본인
   * 만큼 낡을 수 있고, 낡으면 그 spec 의 기대가 **조용히 좁아진다** — 앞 판은 그 자리가 이름의 손
   * 배열이라 종류가 느는 날 깊은 등식이 붉었다(붉는 것은 옳지만, 한 줄 더하면 다음에 또 같은
   * 자리다). 키를 화면의 종류와 묶으면 **다음 종류가 느는 날 이 게이트가 먼저** 부른다.
   */
  it('여정의 내려놓기 라벨 표가 화면의 종류와 같은 키를 든다', () => {
    const table = objectLiteralOf(readWeb(JOURNEY_LABEL_MODULE), JOURNEY_LABEL_MODULE, 'EXIT_ACTION_LABEL');
    const keys = table.properties.map((one) => {
      if (!ts.isPropertyAssignment(one)) {
        throw new Error('여정 내려놓기 라벨 표에 속성 대입이 아닌 조각이 있다');
      }
      return nameText(one.name);
    });

    expect(keys.length, '여정의 내려놓기 라벨 표가 비었다').toBeGreaterThan(0);
    expect(sorted(keys)).toStrictEqual(sorted(exitCommands()));
  });

  /**
   * 여정 spec 들은 상태 문면을 **자기 표**에서 꺼내 화면과 대조한다(화면의 표를 끌어오면 표가
   * 틀려도 초록이므로 일부러 복제한 자리다). 그 표에 상태가 **빠지면** 호출부의 폴백이 기대값을
   * wire 토큰으로 만들고, 그 단언은 **화면이 틀렸을 때만** 맞는다 — 실측으로 밟았다(이 slice 가
   * 「나중에」를 처음 만들었고 그 상태가 표에 없었다).
   *
   * 폴백을 쓰는 호출부가 남아 있어도 이 등식이 그 자리를 **구조로** 닫는다.
   */
  it('여정 라벨 표의 키 집합이 계약 어휘와 같다', () => {
    const table = objectLiteralOf(readWeb(JOURNEY_LABEL_MODULE), JOURNEY_LABEL_MODULE, 'CASE_STATE_LABEL');
    const keys = table.properties.map((one) => {
      if (!ts.isPropertyAssignment(one)) {
        throw new Error('여정 라벨 표에 속성 대입이 아닌 조각이 있다');
      }
      return nameText(one.name);
    });

    expect(keys.length, '여정 라벨 표가 비었다').toBeGreaterThan(0);
    expect(sorted(keys)).toStrictEqual(sorted(contractStateVocabulary()));
  });
});

describe('자유 텍스트 상한 — 화면 == 계약 원문', () => {
  it('건너뜀 사유의 글자 수 상한이 계약이 선 값과 같다', () => {
    const contract = contractSkipMaxLength();

    expect(contract, '계약의 상한이 양수가 아니다').toBeGreaterThan(0);
    expect(screenSkipMaxChars()).toBe(contract);
  });

  it('블록을 가리지 못하면 통과가 아니라 거부다', () => {
    expect(() => contractSkipMaxLength('components:\n  schemas:\n    Other:\n      type: object\n')).toThrow(
      /하나로 찾지 못했다/u,
    );
    const twice = '\n    SkipRequest:\n      properties:\n        a:\n          maxLength: 1\n        b:\n          maxLength: 2\n';
    expect(() => contractSkipMaxLength(twice)).toThrow(/상한 선언이 2 개다/u);
  });
});

/* ── 술어 자신의 대조 — 합성 Kotlin 조각을 커널에 직접 먹인다 ────────────────
   정본 파일을 고치지 않는다. 각 조각은 설계 검토의 우회 번호에 대응한다. */

const SYNTHETIC_HEAD = `
private val USER_ONLY = setOf(ActorKind.USER)
private val SYSTEM_ONLY = setOf(ActorKind.SYSTEM)
private val PRE = listOf(BidStateTag.WATCHING, BidStateTag.DEFERRED)
`;

/** 조립 식만 — 머리(주체·이름 선언)는 각 조각이 **한 번만** 붙인다(두 번이면 읽기가 던진다). */
const syntheticTable = (groups) => `
val BID_TRANSITIONS: Map<TransitionKey, TransitionRule> = ${groups}
`;

describe('술어 자신의 대조 — 다룰 수 없는 꼴에 던진다', () => {
  it('음성 대조 — 평범한 꼴 둘(그 자리의 열거 · 이름으로 가리킨 선언)을 읽는다', () => {
    const clean = `${SYNTHETIC_HEAD}
private val A_ROWS =
    rows(
        listOf(BidStateTag.WATCHING, BidStateTag.PRICE_RECEIVED),
        BidCommandTag.DEFER,
        setOf(BidStateTag.DEFERRED),
        USER_ONLY,
    )
private val B_ROWS = rows(PRE, BidCommandTag.SKIP, setOf(BidStateTag.SKIPPED), USER_ONLY)
${syntheticTable('A_ROWS + B_ROWS')}`;

    expect(transitionRowOf(clean, 'DEFER').from).toStrictEqual(['WATCHING', 'PRICE_RECEIVED']);
    expect(transitionRowOf(clean, 'SKIP').from).toStrictEqual(['WATCHING', 'DEFERRED']);
    expect(transitionRowOf(clean, 'DEFER').actors).toStrictEqual(['USER']);
  });

  it('우회 ③ — 같은 명령의 행 묶음이 둘이면 던진다', () => {
    const clean = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(PRE, BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
private val C_ROWS = rows(listOf(BidStateTag.BID_PLANNED), BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
${syntheticTable('A_ROWS + C_ROWS')}`;

    expect(() => transitionRowOf(clean, 'DEFER')).toThrow(/2 묶음이다/u);
  });

  it('우회 ④ — 묶음이 조립에 들지 않으면 던진다', () => {
    const clean = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(PRE, BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
private val DEAD_ROWS = rows(PRE, BidCommandTag.SKIP, setOf(BidStateTag.SKIPPED), USER_ONLY)
${syntheticTable('A_ROWS')}`;

    expect(() => transitionRowOf(clean, 'SKIP')).toThrow(/조립에 없는 묶음/u);
  });

  it('우회 ⑥ — 출발 집합이 다룰 수 없는 꼴이면 던진다', () => {
    const clean = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(PRE - BidStateTag.DEFERRED, BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
${syntheticTable('A_ROWS')}`;

    expect(() => transitionRowOf(clean, 'DEFER')).toThrow(/다룰 수 없는 꼴/u);
  });

  /**
   * **배운 계산식은 글자가 지킨다**(M18/18E 화면 걸음 D-21 ⓐ).
   *
   * 이 층의 성질(「그 밖의 꼴은 넓히지 않고 던진다」)은 꼴 하나를 배운 뒤에도 참이어야 한다 —
   * 그래서 배운 것은 **그 공식 그대로**이고, 한 글자라도 다르면 던진다.
   */
  const computedFixture = (formula) => `${SYNTHETIC_HEAD}
private val PRE_SUBMISSION = listOf(BidStateTag.WATCHING, BidStateTag.DEFERRED, BidStateTag.PRICE_RECEIVED)
private val DRAFT_ROWS = rows(PRE_SUBMISSION, BidCommandTag.DRAFT_BID, setOf(BidStateTag.DEFERRED), USER_ONLY)
private val RECORD_ROWS = rows(PRE_SUBMISSION, BidCommandTag.RECORD_BID, setOf(BidStateTag.WATCHING), USER_ONLY)
private val REMOVABLE_FROM: List<BidStateTag> =
    ${formula}
${syntheticTable('DRAFT_ROWS + RECORD_ROWS')}`;

  const SOUND_FORMULA = 'PRE_SUBMISSION - (DRAFT_ROWS + RECORD_ROWS).values.flatMap { it.allowedTargets }.toSet()';

  it('공식이 같으면 지나고 다시 센다 — 아래 음성 대조의 양성 짝', () => {
    const { computed, base, removed } = computedSetOf(computedFixture(SOUND_FORMULA), 'REMOVABLE_FROM');

    // 뺀 둘을 빼고 **남은 하나**가 나온다 — 다시 세는 길이 실제로 돌았다는 증인이다.
    expect(computed).toStrictEqual(['PRICE_RECEIVED']);
    expect(base).toHaveLength(3);
    expect(sorted(removed)).toStrictEqual(['DEFERRED', 'WATCHING']);
  });

  it('배운 계산식의 글자가 한 자라도 다르면 던진다', () => {
    // 항 하나를 뺀 꼴.
    expect(() =>
      computedSetOf(
        computedFixture('PRE_SUBMISSION - (DRAFT_ROWS).values.flatMap { it.allowedTargets }.toSet()'),
        'REMOVABLE_FROM',
      ),
    ).toThrow(/공식이 바뀌었다/u);

    // 연산 하나를 바꾼 꼴.
    expect(() =>
      computedSetOf(
        computedFixture('PRE_SUBMISSION + (DRAFT_ROWS + RECORD_ROWS).values.flatMap { it.allowedTargets }.toSet()'),
        'REMOVABLE_FROM',
      ),
    ).toThrow(/공식이 바뀌었다/u);

    // 모르는 이름 — 배운 목록 밖이다.
    expect(() => computedSetOf(computedFixture(SOUND_FORMULA), 'SOMETHING_ELSE')).toThrow(/아는 계산식이 아니다/u);
  });

  /**
   * **빼는 항은 묶음의 구성까지 읽는다**(M18/18E 화면 걸음 D-36 · verifier G9).
   *
   * 앞 판은 빼는 항을 **명령 이름**으로 다시 셌다 — 그래서 커널이 한 행을 그 묶음으로 **옮기면**
   * 실제 출발 집합이 바뀌는데 게이트가 조용했다. 묶음이 든 행 **전부**의 도착을 세는지 잰다.
   */
  it('묶음에 다른 명령의 행이 들어오면 그 도착도 빠진다', () => {
    const moved = computedFixture(SOUND_FORMULA).replace(
      'private val DRAFT_ROWS = rows(PRE_SUBMISSION, BidCommandTag.DRAFT_BID, setOf(BidStateTag.DEFERRED), USER_ONLY)',
      'private val DRAFT_ROWS = rows(PRE_SUBMISSION, BidCommandTag.DRAFT_BID, setOf(BidStateTag.DEFERRED), USER_ONLY) +\n' +
        '    rows(listOf(BidStateTag.DEFERRED), BidCommandTag.RESUME, setOf(BidStateTag.PRICE_RECEIVED), USER_ONLY)',
    );

    // 양성 짝(위)에서는 `PRICE_RECEIVED` 가 **남는** 하나였다 — 옮겨 온 행의 도착이 그것을 뺀다.
    expect(() => computedSetOf(moved, 'REMOVABLE_FROM')).toThrow(/비었다/u);
  });

  /**
   * **선언의 끝을 줄 모양으로 자르지 않는다**(D-36 · verifier G10). 0 열에서 `.` 로 이어지는 사슬은
   * 앞 판의 자르기에서 **본문 밖**이었고, 그래서 글자 대조가 그대로 지났다.
   */
  it('선언이 0 열의 사슬로 이어지면 던진다', () => {
    const chained = computedFixture(SOUND_FORMULA).replace(
      SOUND_FORMULA,
      `${SOUND_FORMULA}\n.filter { it != BidStateTag.PRICE_RECEIVED }`,
    );

    expect(() => computedSetOf(chained, 'REMOVABLE_FROM')).toThrow(/'\.' 로 이어진다/u);
  });

  /**
   * **그 가드 둘이 각각 막는 길**(M18/18E 화면 걸음 D-40 · verifier R2-L1). 묶음 본문을 읽는
   * 가지에는 가드가 둘이다 — 호출 **사이**의 글자와 **마지막 호출 뒤**의 글자. 하나씩 꺼도 전건이
   * 초록이었으므로(검증자 실측) 각자의 음성 대조를 세운다.
   */
  it('마지막 호출 뒤에 다른 식이 붙으면 던진다', () => {
    const tail = computedFixture(SOUND_FORMULA).replace(
      'private val RECORD_ROWS = rows(PRE_SUBMISSION, BidCommandTag.RECORD_BID, setOf(BidStateTag.WATCHING), USER_ONLY)',
      'private val RECORD_ROWS = rows(PRE_SUBMISSION, BidCommandTag.RECORD_BID, setOf(BidStateTag.WATCHING), USER_ONLY) + RESUME_ROW',
    );

    expect(() => computedSetOf(tail, 'REMOVABLE_FROM')).toThrow(/마지막 호출 뒤에/u);
  });

  it('행 생성 호출 사이에 다른 식이 끼면 던진다', () => {
    const between = computedFixture(SOUND_FORMULA).replace(
      'private val RECORD_ROWS = rows(PRE_SUBMISSION, BidCommandTag.RECORD_BID, setOf(BidStateTag.WATCHING), USER_ONLY)',
      'private val RECORD_ROWS = RESUME_ROW + rows(PRE_SUBMISSION, BidCommandTag.RECORD_BID, setOf(BidStateTag.WATCHING), USER_ONLY)',
    );

    expect(() => computedSetOf(between, 'REMOVABLE_FROM')).toThrow(/행 생성 호출 사이에/u);
  });

  /** 묶음의 본문이 `rows(…)` 들의 합이 아니면 던진다 — 넓히지 않는다. */
  it('묶음이 읽을 수 없는 꼴이면 던진다', () => {
    const odd = computedFixture(SOUND_FORMULA).replace(
      'private val RECORD_ROWS = rows(PRE_SUBMISSION, BidCommandTag.RECORD_BID, setOf(BidStateTag.WATCHING), USER_ONLY)',
      'private val RECORD_ROWS = somethingElse(PRE_SUBMISSION).let { rows(it, BidCommandTag.RECORD_BID, setOf(BidStateTag.WATCHING), USER_ONLY) }',
    );

    expect(() => computedSetOf(odd, 'REMOVABLE_FROM')).toThrow(/읽는 꼴이 아니다/u);
  });

  /** 다시 센 집합이 **비거나 진부분집합이 아니면** 던진다 — 조용히 빈 등식을 내지 않는다. */
  it('다시 센 집합이 비거나 진부분집합이 아니면 던진다', () => {
    const base = computedFixture(SOUND_FORMULA);

    // 마감 전 상태를 **전부** 빼는 꼴 — 남는 것이 없다.
    const empty = base.replace(
      'private val PRE_SUBMISSION = listOf(BidStateTag.WATCHING, BidStateTag.DEFERRED, BidStateTag.PRICE_RECEIVED)',
      'private val PRE_SUBMISSION = listOf(BidStateTag.WATCHING, BidStateTag.DEFERRED)',
    );
    expect(() => computedSetOf(empty, 'REMOVABLE_FROM')).toThrow(/비었다/u);

    // 아무것도 빼지 않는 꼴 — 진부분집합이 아니다.
    const nothing = base
      .replace('setOf(BidStateTag.DEFERRED), USER_ONLY)', 'setOf(BidStateTag.BID_PLANNED), USER_ONLY)')
      .replace('setOf(BidStateTag.WATCHING), USER_ONLY)', 'setOf(BidStateTag.BID_RECORDED), USER_ONLY)');
    expect(() => computedSetOf(nothing, 'REMOVABLE_FROM')).toThrow(/진부분집합이 아니다/u);
  });

  it('우회 ⑧ — 주체가 시스템 전용이면 그 사실을 그대로 낸다(단언이 그것을 붉힌다)', () => {
    const clean = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(PRE, BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), SYSTEM_ONLY)
${syntheticTable('A_ROWS')}`;

    expect(transitionRowOf(clean, 'DEFER').actors).toStrictEqual(['SYSTEM']);
  });

  it('조립 식이나 열거를 못 읽으면 던진다 — 조용히 빈 집합을 내지 않는다', () => {
    const noTable = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(PRE, BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
`;
    expect(() => transitionRowOf(noTable, 'DEFER')).toThrow(/전이표 선언을 찾지 못했다/u);

    const emptyList = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(listOf(), BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
${syntheticTable('A_ROWS')}`;
    expect(() => transitionRowOf(emptyList, 'DEFER')).toThrow(/열거가 비었다/u);
  });

  it('조각 수와 토큰 수가 다르면 던진다 — 읽지 못한 조각을 버리지 않는다', () => {
    const clean = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(listOf(BidStateTag.WATCHING, somethingElse), BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
${syntheticTable('A_ROWS')}`;

    expect(() => transitionRowOf(clean, 'DEFER')).toThrow(/토큰은 1 개다/u);
  });

  it('모르는 명령은 던진다', () => {
    const clean = `${SYNTHETIC_HEAD}
private val A_ROWS = rows(PRE, BidCommandTag.DEFER, setOf(BidStateTag.DEFERRED), USER_ONLY)
${syntheticTable('A_ROWS')}`;

    expect(() => transitionRowOf(clean, 'NOT_A_COMMAND')).toThrow(/0 묶음이다/u);
  });
});

describe('화면 쪽 읽기의 대조', () => {
  it('표를 찾지 못하면 던진다', () => {
    expect(() => objectLiteralOf('export const other = {};\n', 'x.ts', 'EXIT_FROM_STATES')).toThrow(
      /0 개다/u,
    );
  });

  it('속성이 둘이면 던진다 — 병합이 키를 접은 자리를 잡는다', () => {
    const doubled = objectLiteralOf('const T = { a: 1, a: 2 };\n', 'x.ts', 'T');

    expect(() => propertyOf(doubled, 'a', '대조')).toThrow(/2 개다/u);
  });
});
