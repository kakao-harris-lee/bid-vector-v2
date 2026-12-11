// ADR 0011 D-3 — **번들의 입력 그래프**에 걸는 경계(verifier r1 H-1).
//
// 왜 이 자리인가: 7A 가 처음 세운 게이트는 전부 **TS 프로그램**에 걸려 있었는데 번들의 입력은
// **Vite/Rollup 모듈 그래프**다. 두 그래프가 다르므로, tsc 가 보지 못하는 경로로 web 밖 파일이
// 번들에 들어갔다(실측: `import.meta.glob` · `?raw` · `?worker` · `resolve.alias` + `declare
// module` · `index.html` 의 `<script src="../">` 전부 게이트 넷 exit 0 · dist 에 밖 파일 실재).
// 열거(금지 경로 목록 · `import.meta.glob` 금지 린트)로 막으면 다음 접미·플러그인 하나로 다시
// 열린다. 그래서 **그래프 자체**를 단언한다 — 빌드가 실제로 읽은 모듈 전부가 허용 뿌리 안인가.
//
// 이 플러그인이 `vite.config.ts` 에 등재돼 있는지는 W-4(`check-src-tree.mjs`)가 AST 로 본다 —
// 조용히 떼어내면 게이트가 멈춘다. 아래 순수 함수들은 `*.test.mjs` 가 직접 잠근다(W-6).
import { existsSync, readFileSync, realpathSync } from 'node:fs';
import { dirname, join, resolve, sep } from 'node:path';

import {
  FONT_ASSET_DIR,
  FONT_ASSET_EXTENSION,
  FONT_PACKAGE,
  FONT_STYLESHEET_PATH,
  builtDocumentShape,
  cssOutsideFindings,
  declaredFontAssetCount,
  documentShapeOf,
  htmlOutsideFindings,
  inlineScriptOrStyleText,
  layerOrderOffender,
  remoteCssOffenders,
} from './shipped-origins.mjs';
import {
  NOTICES_FILE_NAME,
  NOTICES_POINTER,
  closureVerdict,
  missingSections,
  runtimeClosureOf,
  sectionNamesOf,
} from './third-party-notices.mjs';

/** `?raw`·`?worker`·`?html-proxy` 같은 접미를 떼어 파일 경로만 남긴다. */
export function stripQuery(id) {
  const index = id.indexOf('?');
  return index === -1 ? id : id.slice(0, index);
}

/**
 * 파일이 아닌 id — Rollup 가상 모듈(`\0…`)과 절대 경로가 아닌 bare specifier.
 * legacy 파일은 Rollup 이 **절대 경로로 해석한 뒤** 그래프에 넣으므로, 이 둘을 건너뛰어도
 * 파일로 들어오는 경로는 전부 남는다(플러그인이 내용을 직접 공급하는 가상 모듈은
 * `vite.config.ts` 의 영역이고 diff 에 남는다).
 */
export function isAbsoluteFilePath(path) {
  return path.startsWith(sep) || path.startsWith('/') || /^[A-Za-z]:[\\/]/.test(path);
}

/**
 * 모듈 id 를 세 갈래로 가른다(code-review r2 G-5 — 기본 방향이 **열림**이면 안 된다).
 *
 * - `file`: 디스크의 파일(절대 경로). Rollup 의 가상 접두 `\0` 가 붙은 실파일 id
 *   (`\0/abs/x.js?commonjs-exports` 같은 commonjs 변환 모듈)도 여기다 — realpath 로 경계를 잰다.
 * - `relative`: 해석되지 않은 상대 경로. Rollup 은 보통 절대 경로로 해석해 넣으므로 이 갈래가
 *   나오면 **모르는 것**이고, 모르는 것은 통과시키지 않는다(위반으로 센다).
 * - `virtual`: 뒤에 파일이 없는 플러그인 공급 모듈(`\0commonjsHelpers.js` ·
 *   `\0vite/modulepreload-polyfill.js` — 깨끗한 빌드에서 실측된 둘). 내용이 `vite.config.ts` 의
 *   플러그인에서 오므로 legacy **파일**을 실어 올 수 없고 그 플러그인은 diff 에 남는다.
 *
 * 이전 판은 「절대 경로가 아니면 건너뛴다」여서 Windows 드라이브 형 id 와 상대 경로가 모두
 * 건너뛰기 바구니에 들어갔다 — 게이트가 공허하게 통과할 수 있는 형태였다.
 */
export function classifyModuleId(rawId) {
  const noQuery = stripQuery(rawId);
  const path = noQuery.startsWith('\0') ? noQuery.slice(1) : noQuery;
  if (isAbsoluteFilePath(path)) {
    return { kind: 'file', path };
  }
  if (path === '.' || path === '..' || path.startsWith('./') || path.startsWith('../')) {
    return { kind: 'relative', path };
  }
  return { kind: 'virtual', path };
}

/**
 * 번들 그래프에 들어와도 되는 **모듈 종류**(v M-4). 앞 판은 데이터 확장자를 **열거**했고
 * (`json|json5|ya?ml|csv|xml`), 같은 JSON 을 `rows.txt?raw` 로 들이면 그 열거를 비켜 갔다(실측).
 * 그래서 술어를 **뒤집는다** — 아는 종류만 받고 **모르는 종류는 위반**이다.
 *
 * 코드와 스타일만 번들의 입력이다. 이미지·폰트 같은 자산이 필요해지면 이 목록에 한 줄을
 * 더해야 하고, 그 변경은 diff 에 남는다(열거를 늘리는 쪽과 달리 **빠뜨림이 조용하지 않다**).
 *
 * 왜 이 층에도 두는가: TS 쪽은 `resolveJsonModule` 을 꺼서 `import x from './a.json'` 이
 * TS2732 로 막히고 W-4 가 `src` 안 데이터 파일 0 과 쿼리 접미 import 0 을 센다. 그러나 그 둘은
 * **`node_modules` 안의 데이터**를 보지 못한다 — 그 자리를 이 층이 받는다.
 */
const ALLOWED_MODULE_EXTENSIONS = new Set(['ts', 'tsx', 'mts', 'cts', 'js', 'jsx', 'mjs', 'cjs', 'css', 'html']);

export function isAllowedModuleKind(path) {
  const match = /\.([A-Za-z0-9]+)$/.exec(path);
  if (match === null) {
    // 확장자가 없는 파일은 종류를 알 수 없다 — 모르는 것은 통과시키지 않는다.
    return false;
  }
  return ALLOWED_MODULE_EXTENSIONS.has(match[1].toLowerCase());
}

export function isInsideRoot(candidate, root) {
  return candidate === root || candidate.startsWith(root + sep);
}

/** 허용 뿌리 어디에도 속하지 않으면 위반. 비교는 realpath 끼리 한다(심볼릭 링크 무력화). */
export function violatesBoundary(realPath, allowedRoots) {
  return !allowedRoots.some((root) => isInsideRoot(realPath, root));
}

/**
 * 생성 타입 클라이언트 패키지와 그 **승인된 사용처**(ADR 0011 D-2·D-3).
 *
 * 이 게이트가 증명하는 범위: 「클라이언트 패키지(정체 기준)를 끌어오는 자리 == 이 한 자리」.
 * 「서버를 부르는 경로가 그것 하나뿐」은 **증명하지 않는다** — 브라우저가 HTTP 를 낼 길은
 * 전역·다른 의존·외부 URL·`index.html` 처럼 여럿이고, 그 주장은 보조 lint 와 리뷰 소관이다
 * (7A 검토 r5 · checklist 의 알려진 제한).
 */
export const API_CLIENT_PACKAGE = 'openapi-fetch';
export const API_CALL_SITE = 'src/api/client.ts';

/**
 * 클라이언트 패키지의 모듈을 **패키지 밖에서** 끌어오는 importer 가 승인된 호출 자리인가.
 * 패키지 내부끼리의 import 는 세지 않는다(그 패키지의 자기 구현이다).
 *
 * 왜 이 층에도 두는가(verifier r3 M-7): W-4 의 TS 쪽 집합 등식은 `ts.resolveModuleName` 이
 * 해석하지 못하는 지정자 — `resolve.alias` 로 붙인 이름 + `src` 안 주변 선언
 * (`declare module '@oa'`) — 을 세지 못한다. 그 별칭을 실제로 해석하는 것은 **Vite** 뿐이므로
 * Vite 의 그래프에서 같은 등식을 한 번 더 센다. 별칭이든 접미 지정자든 같은 술어에 걸린다.
 *
 * 방향은 하나뿐이다 — 「승인 자리 밖에서 끌어오지 않는다」. 반대 방향(「승인 자리가 끌어온다」)은
 * 이 층에서 셀 수 없다: 7A 의 `apiClient` 는 아직 아무도 쓰지 않아 트리셰이킹으로 그래프에
 * 들어오지 않는다. 그 방향은 W-4 의 TS 쪽 등식이 진다.
 */
/**
 * 그래프에서 이 모듈을 끌어온 자리 전부 — **정적 간선과 동적 간선의 합집합**(verifier r4 M-8).
 * Rollup 의 `importers` 는 정적 간선만 담고 동적 `import()` 는 `dynamicImporters` 에 따로 있다.
 * 정적만 세던 동안, TS 가 보지 않는 파일(`src/*.js` · `index.html` 인라인 스크립트)의 동적
 * `import('openapi-fetch')` 가 다섯 게이트를 모두 지났다(실측).
 */
export function graphImporters(info) {
  return [...(info?.importers ?? []), ...(info?.dynamicImporters ?? [])];
}

/**
 * 그 파일이 속한 **패키지의 이름** — 위로 올라가며 `name` 이 있는 첫 `package.json` 을 읽는다
 * (패키지 안쪽의 `dist/package.json` 처럼 `name` 없는 것은 지나친다).
 *
 * 왜 이름인가(verifier r4 M-9): 디렉터리 이름으로 식별하면 npm 별칭 의존
 * (`"of2": "npm:openapi-fetch@^0.17.0"`)이 **같은 코드**를 `node_modules/of2` 에 설치해 두 층이
 * 모두 그것을 클라이언트 패키지로 보지 못했다(실측: 다섯 게이트 0 · dist 에 손 경로). 정체는
 * 디렉터리 이름이 아니라 그 패키지가 선언한 이름이다.
 */
export function packageOf(filePath, { stopAt, readJson } = {}) {
  let current = dirname(filePath);
  const limit = stopAt ?? sep;
  for (let depth = 0; depth < 64; depth += 1) {
    const manifest = join(current, 'package.json');
    const parsed = readJson ? readJson(manifest) : readManifest(manifest);
    if (parsed !== undefined && typeof parsed.name === 'string' && parsed.name.length > 0) {
      return { dir: current, name: parsed.name };
    }
    const parent = dirname(current);
    if (parent === current || current === limit) {
      return undefined;
    }
    current = parent;
  }
  return undefined;
}

/** 이름만 필요한 자리를 위한 얇은 포장. */
export function packageNameOf(filePath, options) {
  return packageOf(filePath, options)?.name;
}

function readManifest(manifestPath) {
  try {
    return JSON.parse(readFileSync(manifestPath, 'utf8'));
  } catch {
    return undefined;
  }
}

export function apiImporterViolation(importerRealPath, { apiPackageDir, callSitePath }) {
  if (apiPackageDir !== undefined && isInsideRoot(importerRealPath, apiPackageDir)) {
    return undefined;
  }
  if (importerRealPath === callSitePath) {
    return undefined;
  }
  return importerRealPath;
}

/**
 * 허용 뿌리 — **집합 등식으로 `module-graph-boundary.test.mjs` 가 잠근다**(code-review r3 H-1).
 * 여기 한 줄을 더하면 경계의 **범위**가 조용히 넓어지고 다른 층은 그것을 보지 못한다(실측:
 * legacy 뿌리 한 줄 + `?raw` import → 다섯 층 전부 초록 · dist 에 원문). 그래서 이 함수의
 * 반환 집합 자체가 test 의 단언 대상이다.
 */
export function boundaryRoots(webRootReal) {
  const roots = [resolve(webRootReal, 'src'), resolve(webRootReal, 'index.html')];
  const nodeModules = resolve(webRootReal, 'node_modules');
  if (existsSync(nodeModules)) {
    roots.push(realpathSync(nodeModules));
  }
  return roots;
}

/**
 * 빌드가 **내보내는 자산**(v r2 M-2 · r4 M-2). 모듈 그래프 술어는 `new URL(…, import.meta.url)`
 * 로 실린 파일을 보지 못한다 — 그것은 모듈 id 가 아니라 **자산**이다(실측: `rows.txt` 가
 * `dist/assets/` 로 나갔고 다섯 층이 초록이었다). 내보내는 쪽에서 같은 술어를 한 번 더 건다.
 *
 * **종류 허용 목록에서 `css` 를 걷었다**(v r4 M-2): `.css` 는 허용 종류였고 데이터 판정을 하지
 * 않았으므로, 이미 그래프에 있는 CSS 가 `url('./rows.css')` 로 12KB JSON 을 가리키면 그것이
 * `dist/assets/rows-*.css` 로 나갔다(실측). 이제 CSS 자산은 **어느 chunk든 `importedCss` 로
 * 가져온 것**만 받는다 — 그 밖의 CSS 는 종류와 무관하게 위반이다.
 *
 * 문면을 구현만큼으로 적는다(CR r5 L-3 · v r5 L-2): 「진입 chunk 만」이 아니라 **chunk 전수의
 * 합집합**이다. 지연 chunk 의 CSS 도 이 층은 받아 주고, 그 자리는 하네스의 산출물 모양
 * 단언(`{js 1 · css 1}`)이 먼저 멈춘다 — 두 층이 겹쳐 닫는다(오늘 지연 chunk 는 0 이다).
 */
const ALLOWED_ASSET_EXTENSIONS = new Set(['js', 'mjs', 'map', 'html', 'ico']);

/**
 * **이름으로** 받는 자산 — 종류로 넓히지 않는다(M18/18R-2 · 계약 D-12′).
 *
 * 서드파티 고지는 글 파일이고, 그 종류(`txt`)를 허용 목록에 넣으면 「글 파일이면 아무거나」가
 * 된다. 받는 것은 **그 이름 하나**이고, 그 파일이 무엇을 담아야 하는지는 아래 고지 검사가 든다.
 */
const ALLOWED_ASSET_NAMES = new Set([NOTICES_FILE_NAME]);

export function isAllowedAssetKind(fileName) {
  if (ALLOWED_ASSET_NAMES.has(fileName)) {
    return true;
  }
  const match = /\.([A-Za-z0-9]+)$/.exec(fileName);
  return match !== null && ALLOWED_ASSET_EXTENSIONS.has(match[1].toLowerCase());
}

/** **모든** chunk 가 가져온 CSS 의 합집합 — Vite 가 chunk 마다 그 집합을 적는다. */
export function importedCssOf(bundle) {
  const names = new Set();
  for (const one of Object.values(bundle)) {
    if (one.type !== 'chunk') {
      continue;
    }
    for (const css of one.viteMetadata?.importedCss ?? []) {
      names.add(css);
    }
  }
  return names;
}

/** 서체 자산인가 — 종류는 **하나**다(이미지·스크립트가 같은 길로 들어오지 않는다). */
export function isFontAsset(fileName) {
  return fileName.toLowerCase().endsWith(`.${FONT_ASSET_EXTENSION}`);
}

/**
 * 번들이 내보내는 자산 가운데 **받지 않는 것**. CSS 는 어느 chunk든 가져온 것만, 서체는 아래
 * [fontAssetFindings] 가 원천과 수로 따로 보고, 그 밖은 종류 허용 목록으로 가린다.
 */
export function assetOffenders(bundle) {
  const imported = importedCssOf(bundle);
  return Object.values(bundle)
    .filter((one) => one.type === 'asset')
    .filter((one) => {
      const name = one.fileName.toLowerCase();
      if (name.endsWith('.css')) {
        return !imported.has(one.fileName);
      }
      if (isFontAsset(name)) {
        return false;
      }
      return !isAllowedAssetKind(one.fileName);
    })
    .map((one) => one.fileName);
}

/**
 * 서체 자산의 **원천과 수**(D-1 설계 검토 2·3행).
 *
 * 종류만 허용하면 「서체 파일이면 아무거나」가 되고, 수를 손으로 적으면 부분집합이 늘거나 줄 때
 * 아무도 붉지 않는다. 그래서 축이 둘이다: 자산 전수가 **그 패키지의 그 디렉터리**에서 왔는가 ·
 * 그 수가 **그 패키지의 스타일시트가 선언한 수**와 같은가(부르는 자리가 그 수를 디스크에서
 * 읽는다 — 이 함수는 세기만 한다).
 *
 * 원천은 번들러가 자산에 적어 주는 목록(`originalFileNames`)으로 본다. 그것이 **비어 있으면
 * 위반**이다: 원천을 모르는 자산은 분류할 수 없고, 모르는 것을 통과시키지 않는다.
 *
 * **프로젝트 뿌리에서 푼 절대 경로로 잰다**(cr r1 L-1 → cr r2 L-9). 판이 둘 틀렸다: ①처음에는
 * 「원천 이름에 그 디렉터리 이름이 들어 있는가」라 **우리 트리에 같은 이름의 디렉터리**를 만들면
 * 통과했고, ②다음에는 「접두로 시작하거나 `/접두`를 포함」이라 **한 칸 깊은 중첩**
 * (`src/vendor/node_modules/<패키지>/…`)이 통과했다 — 이 저장소의 무시 목록은 그 이름을 `/web/`
 * 로 앵커하므로 그런 경로는 커밋될 수 있다.
 *
 * 이제 같은 파일의 경계 술어와 **같은 꼴**이다: 원천을 프로젝트 뿌리에서 풀어 설치본의 그
 * 디렉터리 **아래인가**를 본다. 글자가 아니라 경로다.
 */
export function fontOriginDir(webRootReal, assetDir = FONT_ASSET_DIR) {
  return resolve(webRootReal, 'node_modules', FONT_PACKAGE, assetDir);
}

export function fontAssetFindings(bundle, { assetDir = FONT_ASSET_DIR, webRootReal } = {}) {
  const fonts = Object.values(bundle).filter((one) => one.type === 'asset' && isFontAsset(one.fileName));
  const root = webRootReal ?? realpathSync(process.cwd());
  const expected = fontOriginDir(root, assetDir) + sep;
  const fromPackage = (name) => {
    const path = resolve(root, name.replaceAll('\\', '/'));
    return path.startsWith(expected);
  };
  const offenders = fonts
    .filter((one) => {
      const origins = one.originalFileNames ?? [];
      return origins.length === 0 || !origins.every(fromPackage);
    })
    .map((one) => `${one.fileName} ← ${(one.originalFileNames ?? []).join(' · ') || '(원천 없음)'}`);
  return { offenders, count: fonts.length };
}

/** 자산의 원문 — 번들러가 글자로도 바이트로도 준다(한쪽만 읽으면 그 자산을 못 본다). */
function assetText(one) {
  return typeof one.source === 'string' ? one.source : Buffer.from(one.source).toString('utf8');
}

function cssAssetsOf(bundle) {
  return Object.values(bundle).filter(
    (one) => one.type === 'asset' && one.fileName.toLowerCase().endsWith('.css'),
  );
}

/**
 * 출하 CSS 가 바깥을 가리키는 자리. 출하물에서 재는 이유는 원문 쪽 술어가 **번들러의 처분**을
 * 보지 못하기 때문이다 — 앞 판의 CDN 한 줄은 원문에도 있었지만, 그것이 출하 CSS 의 첫 바이트에
 * **그대로 남는다**는 사실은 산출물에서만 보인다.
 */
export function remoteCssAssetOffenders(bundle) {
  const offenders = [];
  for (const one of cssAssetsOf(bundle)) {
    const text = assetText(one);
    // **해석과 글자의 합집합**(cr r2 verifier F-1 · D-26) — 글자 술어만으로는 프로토콜 상대의
    // IP 가 지나갔다(출하 CSS 에 그대로 실렸다). 같은 출처를 두 술어가 함께 들면 한 번만 든다.
    const reported = remoteCssOffenders(text);
    for (const found of [...reported, ...cssOutsideFindings(text, { reported })]) {
      offenders.push(`${one.fileName} → ${found}`);
    }
  }
  return offenders;
}

/** 출하된 진입 문서의 세 단언 — 꼴 · 인라인 글자 · 속성값의 출처(D-27 ① · D-28). */
export function builtDocumentFindings(html) {
  const findings = [];
  const shape = documentShapeOf(html);
  const expected = builtDocumentShape();
  if (JSON.stringify(shape) !== JSON.stringify(expected)) {
    findings.push(`문서의 꼴이 정본과 다르다 — 산출물 ${JSON.stringify(shape)} · 정본 ${JSON.stringify(expected)}`);
  }
  const inline = inlineScriptOrStyleText(html);
  if (inline !== '') {
    findings.push(`인라인 스크립트·스타일의 글자가 있다: ${inline.slice(0, 120)}`);
  }
  findings.push(...htmlOutsideFindings(html));
  return findings;
}

/**
 * 출하 CSS 의 **레이어 차례**. 사유는 위와 하나다(바깥을 가리키는 at-rule 이 차례를 뒤집었다) —
 * 그 한 줄이 되돌아오면 이 단언이 함께 붉는다.
 */
export function cssLayerOrderOffenders(bundle) {
  const offenders = [];
  for (const one of cssAssetsOf(bundle)) {
    const found = layerOrderOffender(assetText(one));
    if (found !== undefined) {
      offenders.push(`${one.fileName} → ${found}`);
    }
  }
  return offenders;
}

/**
 * 그 패키지가 선언한 서체 자산의 수 — **디스크에서 읽는다**(손으로 적지 않는다). 읽지 못하면
 * 던진다: 설치본이 없는 빌드를 「선언 0」으로 세면 자산 0 과 맞아떨어져 조용히 통과한다.
 */
function declaredFontAssetCountOf(webRootReal) {
  const stylesheet = resolve(webRootReal, 'node_modules', FONT_PACKAGE, FONT_STYLESHEET_PATH);
  let text;
  try {
    text = readFileSync(stylesheet, 'utf8');
  } catch {
    throw new Error(`서체 스타일시트를 읽지 못했다: ${stylesheet} — 설치본이 없으면 수 등식을 세울 수 없다`);
  }
  return declaredFontAssetCount(text);
}

export function moduleGraphBoundary({ webRoot = process.cwd() } = {}) {
  return {
    name: 'bidvector:module-graph-boundary',
    /**
     * 진입 문서는 **`generateBundle` 때 아직 없다**(실측: 그 자리의 bundle 키에 `index.html` 이
     * 없다 — 틀이 더 늦게 낸다). 그래서 파일이 다 나온 뒤인 이 자리에서 잰다. 여기서 던지면
     * 빌드가 실패한다.
     */
    writeBundle(_options, bundle) {
      const entry = bundle['index.html'];
      if (entry === undefined) {
        this.error('출하 번들에 진입 문서가 없다 — 이 게이트가 잴 것을 잃었다(틀의 판이 바뀌었는가).');
      }
      const findings = builtDocumentFindings(assetText(entry));
      if (findings.length > 0) {
        this.error(
          `출하된 **진입 문서**가 정본과 어긋난다 — 연결 힌트 한 줄은 요청을 내지 않아 여정의 ` +
            `감시가 보지 못하므로, 문서의 꼴을 여기서 잠근다:\n` + findings.map((line) => `  - ${line}`).join('\n'),
        );
      }
    },

    /*
      **마지막에 본다**(`order: 'post'` — M18/18R-2). 이 훅은 산출물을 **재는** 자리이므로 다른
      플러그인이 자기 자산을 낸 **뒤에** 돌아야 한다(차례를 배열 순서에 기대면 등재 줄을 옮기는
      편집이 그 전제를 조용히 깬다 — 실측: 고지 플러그인보다 먼저 돌아 「고지가 없다」로 붉었다).
    */
    generateBundle: {
      order: 'post',
      handler(_options, bundle) {
      const offenders = assetOffenders(bundle);
      if (offenders.length > 0) {
        this.error(
          `번들이 **받지 않는 자산**을 내보낸다 — 데이터 모양은 V2 계약에서만 온다 ` +
            `(ADR 0011 D-2). new URL(…, import.meta.url) 로 실린 파일과 CSS url() 이 가리킨 ` +
              `데이터가 이 자리에 나타난다:\n` +
              offenders.map((line) => `  - ${line}`).join('\n'),
          );
        }

        const remote = remoteCssAssetOffenders(bundle);
        if (remote.length > 0) {
          this.error(
            `출하 CSS 가 **바깥 출처**를 가리킨다 — 적재마다 제3자에게 흔적이 남고 그 꼴에는 ` +
              `무결성 핀을 걸 수 없다. 서체·아이콘은 패키지로 들여 번들이 자산을 함께 내게 한다:\n` +
              remote.map((line) => `  - ${line}`).join('\n'),
          );
        }

        const layers = cssLayerOrderOffenders(bundle);
        if (layers.length > 0) {
          this.error(
            `출하 CSS 의 **레이어 차례**가 어긋났다 — 그 차례가 뒤집히면 스타일시트에 적힌 여백· ` +
              `테두리가 뿌리 되돌림에 져서 **선언만 남고 출하되지 않는다**(리디자인이 그 상태로 ` +
              `들어왔다):\n` + layers.map((line) => `  - ${line}`).join('\n'),
          );
        }

        /*
          **고지가 출하물과 함께 나간다**(M18/18R-2 · 계약 D-12′ · D-16). 만드는 자리는 다른
          플러그인이고, 여기서는 **다른 입력에서** 집합을 유도해 그 산출물을 검사한다.

          앞 판은 두 쪽이 **같은 함수를 같은 입력으로** 불렀다(같은 Rollup 그래프 · 같은 번들) —
          이름 유도가 한 패키지를 놓치면 두 쪽이 똑같이 놓치고 그 패키지에 대한 검사는 공허했다
          (cr r1 M-1). 지금 재는 쪽의 입력은 **자물쇠 파일의 실행 의존 닫힘**이다: 번들러가 무엇을
          했든 그 집합은 움직이지 않는다. 타입만 담아 실행 코드가 없는 패키지는 **재서** 받는다
          (진입 모듈에 주석과 공백밖에 없으면 번들에 들지 않는다 — 허용을 선언으로 두지 않는다).

          스타일시트를 내는 빌드만 이 의무를 진다(워커는 패키지를 하나도 싣지 않는다). 가름을 설정
          인자가 아니라 **산출물의 사실**로 두는 이유는 아래 서체 수 등식과 같다.
        */
        if (importedCssOf(bundle).size > 0) {
          const notices = bundle[NOTICES_FILE_NAME];
          if (notices === undefined || notices.type !== 'asset') {
            this.error(
              `출하물에 서드파티 고지가 없다 — 실행 코드가 브라우저로 나가면 고지도 함께 나가야 ` +
                `한다. 이름이 고정된 그 파일은 ${NOTICES_FILE_NAME} 다`,
            );
          }
          const closure = runtimeClosureOf(readFileSync(resolve(webRoot, 'package-lock.json'), 'utf8'));
          if (closure.length === 0) {
            this.error('자물쇠 파일에서 실행 의존 닫힘을 읽지 못했다 — 고지 검사가 공허해진다');
          }
          const text =
            typeof notices.source === 'string' ? notices.source : Buffer.from(notices.source).toString('utf8');
          const sections = sectionNamesOf(text);
          if (sections.length === 0) {
            this.error('고지 글에서 절을 하나도 읽지 못했다 — 고지 검사가 공허해진다');
          }
          const { missing, invented } = closureVerdict({ closure, sections, webRoot });
          if (missing.length > 0) {
            this.error(
              `서드파티 고지에 빠진 절이 있다 — 자물쇠 파일의 실행 의존마다 라이선스 원문이 있어야 ` +
                `한다(실행 의존 닫힘 ${closure.length} · 절 ${sections.length}):\n` +
                missing.map((name) => `  - ${name}: 절이 없다`).join('\n'),
            );
          }
          if (invented.length > 0) {
            this.error(
              `서드파티 고지에 실행 의존이 아닌 절이 있다 — 만드는 쪽의 이름 유도가 어긋났다:\n` +
                invented.map((name) => `  - ${name}`).join('\n'),
            );
          }
          // **번들만 받은 쪽도 자리를 안다** — 진입 덩이의 머리에 포인터 한 줄(cr r1 L-7).
          //    여기서 보는 것은 축약이 끝난 출하 바이트다.
          const entries = Object.values(bundle).filter((one) => one.type === 'chunk' && one.isEntry);
          if (entries.length === 0) {
            this.error('진입 덩이가 없다 — 고지 포인터 검사가 공허해진다');
          }
          const unpointed = entries.filter((one) => !one.code.includes(NOTICES_POINTER));
          if (unpointed.length > 0) {
            this.error(
              `출하 스크립트에 고지 포인터가 없다 — 번들 파일만 받은 쪽이 고지의 자리를 알 길이 ` +
                `없다:\n` + unpointed.map((one) => `  - ${one.fileName}`).join('\n'),
            );
          }

          // 절의 **몸통**까지 본다 — 머리만 있고 원문이 빈 절이 지나가지 않게.
          const empty = missingSections(text, sections);
          if (empty.length > 0) {
            this.error(
              `서드파티 고지의 절이 비었다 — 라이선스 원문이 있어야 한다:\n` +
                empty.map((line) => `  - ${line}`).join('\n'),
            );
          }
        }

        const fonts = fontAssetFindings(bundle, { webRootReal: realpathSync(webRoot) });
        if (fonts.offenders.length > 0) {
          this.error(
            `번들의 서체 자산이 **${FONT_PACKAGE} 의 ${FONT_ASSET_DIR}** 밖에서 왔다 — 자산의 ` +
              `원천은 고른 패키지 하나다:\n` + fonts.offenders.map((line) => `  - ${line}`).join('\n'),
          );
        }

        /*
          **스타일시트를 내는 빌드만** 서체 수를 진다. 워커는 별도 Rollup 빌드이고 CSS 를 하나도
          내지 않으므로, 그 빌드에 같은 등식을 걸면 「자산 0 ≠ 선언 92」로 늘 붉는다. 가름을
          설정 인자가 아니라 **산출물의 사실**로 두는 이유: 인자는 한 자리에서 꺼지고, 이 사실은
          「CSS 를 내는 빌드가 서체도 낸다」는 그 의무 자체다. CSS 가 통째로 사라지는 꼴은
          하네스의 산출물 모양 단언(`css 1`)이 따로 센다.
        */
        if (importedCssOf(bundle).size > 0) {
          const declared = declaredFontAssetCountOf(realpathSync(webRoot));
          if (fonts.count !== declared) {
            this.error(
              `번들의 서체 자산 수가 패키지가 선언한 수와 다르다 — 번들 ${fonts.count} · ` +
                `${FONT_PACKAGE} 의 스타일시트 선언 ${declared}. 부분집합이 바뀌었으면 그 사실이 ` +
                `이 자리에서 드러나야 한다(수를 손으로 적지 않는다)`,
            );
          }
        }
      },
    },
    buildEnd() {
      const webRootReal = realpathSync(webRoot);
      const allowedRoots = boundaryRoots(webRootReal);
      const offenders = [];

      // 집합 등식(ADR 0011 D-2)을 이 그래프에서도 센다 — 메인·워커 각각의 하위 빌드에서.
      // 식별은 디렉터리 이름이 아니라 **패키지 이름**이다(r4 M-9).
      const callSitePath = resolve(webRootReal, API_CALL_SITE);
      const apiOffenders = [];
      const dataOffenders = [];

      for (const rawId of this.getModuleIds()) {
        const { kind, path } = classifyModuleId(rawId);
        if (kind === 'virtual') {
          continue;
        }
        if (kind === 'relative') {
          offenders.push(`${rawId} → 해석되지 않은 상대 경로(어느 파일인지 알 수 없다)`);
          continue;
        }
        let realPath;
        try {
          realPath = realpathSync(path);
        } catch {
          // 절대 경로인데 디스크에 없다 — 분류할 수 없으므로 통과시키지 않는다(fail-closed).
          offenders.push(`${rawId} → 디스크에 없는 절대 경로(분류 불가)`);
          continue;
        }
        if (violatesBoundary(realPath, allowedRoots)) {
          offenders.push(`${rawId} → ${realPath}`);
          continue;
        }
        if (!isAllowedModuleKind(realPath)) {
          dataOffenders.push(`${rawId} → ${realPath}`);
          continue;
        }

        // 이 모듈이 클라이언트 패키지 안이면, 그것을 **패키지 밖에서** 끌어온 자리를 전수로 본다.
        const owningPackage = packageOf(realPath, { stopAt: webRootReal });
        if (owningPackage?.name === API_CLIENT_PACKAGE) {
          const apiPackageDir = owningPackage.dir;
          for (const importer of graphImporters(this.getModuleInfo(rawId))) {
            const importerClass = classifyModuleId(importer);
            let importerReal;
            if (importerClass.kind === 'file') {
              try {
                importerReal = realpathSync(importerClass.path);
              } catch {
                importerReal = undefined;
              }
            }
            if (importerReal === undefined) {
              apiOffenders.push(`${importer} → 해석 불가(어느 파일인지 알 수 없다)`);
              continue;
            }
            const violation = apiImporterViolation(importerReal, { apiPackageDir, callSitePath });
            if (violation !== undefined) {
              apiOffenders.push(`${violation} → ${rawId}`);
            }
          }
        }
      }

      if (offenders.length > 0) {
        this.error(
          `번들 모듈 그래프가 web/src·web/node_modules·index.html 밖 파일을 담았다 (ADR 0011 D-3):\n` +
            offenders.map((line) => `  - ${line}`).join('\n'),
        );
      }

      if (dataOffenders.length > 0) {
        this.error(
          `번들 모듈 그래프가 **아는 종류가 아닌 모듈**을 담았다 — 코드·스타일만 번들의 입력이고 ` +
            `데이터 모양은 V2 계약에서만 온다(ADR 0011 D-2). 경로가 node_modules 안이면 의존성 ` +
            `올림을 먼저 보라(그 패키지가 데이터를 import 한다):\n` +
            dataOffenders.map((line) => `  - ${line}`).join('\n'),
        );
      }

      if (apiOffenders.length > 0) {
        this.error(
          `번들 모듈 그래프에서 ${API_CLIENT_PACKAGE} 를 호출 자리(${API_CALL_SITE}) 밖에서 끌어온다 ` +
            `— 집합 등식이 깨졌다 (ADR 0011 D-2):\n` +
            apiOffenders.map((line) => `  - ${line}`).join('\n'),
        );
      }
    },
  };
}
