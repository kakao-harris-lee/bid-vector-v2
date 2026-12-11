// 출하물과 **함께 나가는** 서드파티 고지(M18/18R-2 · 계약 D-12′).
//
// 실행 코드가 브라우저로 나가므로 고지도 **함께 나가야** 한다 — 이미지 안에만 두면 번들을 받는
// 쪽에는 없는 고지다. 그래서 빌드가 **번들에 실린 패키지**의 라이선스 원문을 모아 이름이 고정된
// 글 파일 하나로 낸다. 서체도 그 파일에 든다(자산으로 실리므로 같은 의무다).
//
// **새 도구를 들이지 않는다.** 후보를 조사했고(설정만으로 되는 길은 **일곱 중 넷만** 고지한다 —
// 배너 없는 패키지는 조용히 빠진다, 실측), 도구는 전부 `moment`·`lodash`·`@npmcli/arborist` 같은
// 의존을 데려온다. 집합을 **번들에서 유도**하면 그 일이 짧은 걸음 하나로 끝난다.
//
// **수와 이름을 손으로 적지 않는다**: 집합은 모듈 그래프와 자산 원천에서 나오고, 판·라이선스는
// 설치본의 `package.json` 에서, 원문은 그 패키지의 라이선스 파일에서 읽는다. 그 가운데 하나라도
// 없으면 **던진다** — 모르는 것을 통과로 세지 않는다.
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';

/** 출하물에 싣는 **이름이 고정된** 파일. 번들 꼴 게이트의 허용이 이 이름 하나를 든다. */
export const NOTICES_FILE_NAME = 'third-party-notices.txt';

/**
 * 출하 스크립트의 머리에 두는 **고지 포인터 한 줄**(cr r1 L-7 · 계약 D-16).
 *
 * 번들 파일만 받은 쪽은 고지의 자리를 알 길이 없었다. `/*!` 로 여는 법적 주석이고, **축약이
 * 끝난 뒤**(`generateBundle`) 덧붙이므로 축약기가 걷을 기회가 없다.
 *
 * 축약기의 「법적 주석을 남긴다」 설정으로는 할 수 없었다 — 그러면 의존성이 실은 머리말까지
 * 남고, 그 가운데 출하 CSS 의 한 줄이 **바깥 출처 URL** 을 담아 출처 게이트가 붉었다(실측).
 * 보안 게이트를 넓히지 않고 이 한 줄만 둔다.
 *
 * **경로는 뿌리 기준이다**(cr r2 N-4). 앞 판은 `./` 로 적었는데 진입 덩이는 `assets/` 안에서
 * 서브되므로 그 기준의 `./` 는 `assets/` 이고 거기에는 그 파일이 **없다** — 줄의 목적(번들 파일만
 * 받은 쪽이 자리를 안다)이 바로 그 경로로 실패했다. 출하물 루트에 그 이름이 있으므로 `/` 로
 * 적는다. 짝 단언이 「루트 모양이 든 그 이름 ↔ 포인터가 가리키는 자리」를 묶는다.
 */
export const NOTICES_POINTER = `/*! 서드파티 라이선스 고지: /${NOTICES_FILE_NAME} */`;

/** 라이선스 원문 파일의 이름 꼴 — 패키지마다 관례가 다르다. */
const LICENSE_FILE = /^(?:licen[cs]e|copying|notice)(?:\.[a-z]+)?$/iu;

/**
 * 원문 파일을 찾는 자리 — **뿌리와 배포 디렉터리 둘**이다.
 *
 * 패키지마다 관례가 다르다: 대부분은 뿌리에 두지만 배포본만 내는 패키지는 그 안에 둔다(서체가
 * 그 꼴이다 — `dist/LICENSE.txt`). 열거를 더 넓히지 않는 이유는 **못 찾으면 던지기** 때문이다:
 * 새 관례를 만나면 그 자리에서 멈추고, 조용히 고지 없이 출하하지 않는다.
 */
const LICENSE_DIRS = ['.', 'dist'];

function licenseFileOf(dir) {
  for (const where of LICENSE_DIRS) {
    // **없는 자리는 자리가 아니다** — 그 자리가 없다는 것을 「원문이 없다」로 바꿔 말하면 사유가
    // 흐려진다(배포 디렉터리를 내지 않는 패키지가 대부분이다).
    const entries = existsSync(join(dir, where)) ? readdirSync(join(dir, where), { withFileTypes: true }) : [];
    const found = entries
      .filter((one) => one.isFile())
      .map((one) => one.name)
      .find((one) => LICENSE_FILE.test(one));
    if (found !== undefined) {
      return where === '.' ? found : `${where}/${found}`;
    }
  }
  return null;
}

/**
 * 경로가 가리키는 **패키지 이름** — `node_modules` 뒤의 한(또는 두) 조각.
 *
 * 중첩 설치본(`a/node_modules/b`)은 **마지막** `node_modules` 를 기준으로 읽는다 — 그 자리에 실제로
 * 실린 것이 `b` 다.
 */
export function packageNameOfPath(path) {
  const normalized = path.replaceAll('\\', '/');
  const at = normalized.lastIndexOf('node_modules/');
  if (at === -1) {
    return null;
  }
  const parts = normalized.slice(at + 'node_modules/'.length).split('/');
  if (parts.length === 0 || parts[0] === '') {
    return null;
  }
  return parts[0].startsWith('@') ? (parts.length > 1 ? `${parts[0]}/${parts[1]}` : null) : parts[0];
}

/**
 * 번들이 **실제로 싣는** 패키지 집합 — 모듈 그래프와 자산 원천 **둘 다**에서 모은다.
 *
 * 모듈만 보면 서체처럼 **자산으로만** 실리는 패키지가 빠지고(그것도 배포되는 산출물이다), 자산만
 * 보면 실행 코드가 빠진다.
 */
export function bundledPackagesOf({ moduleIds = [], assetOrigins = [] } = {}) {
  const found = new Set();
  for (const path of [...moduleIds, ...assetOrigins]) {
    const name = packageNameOfPath(path);
    if (name !== null) {
      found.add(name);
    }
  }
  return [...found].sort();
}

/** 번들의 자산들이 적어 둔 원천 경로 전수. */
export function assetOriginsOf(bundle) {
  return Object.values(bundle)
    .filter((one) => one.type === 'asset')
    .flatMap((one) => one.originalFileNames ?? []);
}

/**
 * 한 패키지의 고지 재료 — 설치본에서 읽는다. **없으면 던진다**(모르는 것을 싣지 않는다).
 */
export function noticeOf(webRoot, name) {
  const dir = resolve(webRoot, 'node_modules', name);
  const manifest = JSON.parse(readFileSync(join(dir, 'package.json'), 'utf8'));
  if (typeof manifest.version !== 'string' || manifest.version === '') {
    throw new Error(`${name}: 설치본에 판이 없다`);
  }
  const license = typeof manifest.license === 'string' ? manifest.license : null;
  if (license === null) {
    throw new Error(`${name}: 설치본에 라이선스 이름이 없다`);
  }
  const fileName = licenseFileOf(dir);
  if (fileName === null) {
    throw new Error(`${name}: 설치본에 라이선스 원문 파일이 없다(찾은 자리: ${LICENSE_DIRS.join(' · ')})`);
  }
  const text = readFileSync(join(dir, fileName), 'utf8').trimEnd();
  if (text === '') {
    throw new Error(`${name}: 라이선스 원문이 비어 있다`);
  }
  return { name, version: manifest.version, license, fileName, text };
}

/** 한 패키지의 절을 여는 줄 — 게이트가 이 꼴로 절을 찾는다. */
export const sectionHeadingOf = (name) => `## ${name}`;

/**
 * 고지 문서. 절의 꼴을 **한 자리**에 두는 이유는 짝 게이트가 같은 꼴로 절을 찾기 때문이다.
 */
export function renderNotices(notices) {
  if (notices.length === 0) {
    throw new Error('고지할 패키지가 없다 — 번들에서 집합을 읽지 못한 것이다');
  }
  const head = [
    '이 번들에 실린 서드파티 산출물의 고지입니다.',
    '',
    '각 절은 그 패키지의 이름 · 판 · 라이선스 이름과 **설치본의 라이선스 원문**을 그대로 담습니다.',
    '이 파일은 빌드가 번들의 모듈 그래프와 자산 원천에서 집합을 유도해 만듭니다 — 손으로 적는',
    '목록이 아닙니다.',
    '',
  ];
  const sections = notices.map((one) =>
    [
      sectionHeadingOf(one.name),
      '',
      `판: ${one.version}`,
      `라이선스: ${one.license}`,
      `원문 자리: node_modules/${one.name}/${one.fileName}`,
      '',
      one.text,
      '',
    ].join('\n'),
  );
  return [...head, ...sections].join('\n');
}

/**
 * 그 문서가 패키지마다 **절을 갖고 비어 있지 않은가** — 짝 게이트의 술어.
 *
 * 「절이 있다」만 보면 머리만 있고 원문이 빈 절이 지나간다. 그래서 절의 **몸통 길이**까지 본다.
 */
export function missingSections(text, packages, { minimumBodyLength = 40 } = {}) {
  const missing = [];
  for (const name of packages) {
    const heading = sectionHeadingOf(name);
    const at = text.indexOf(`\n${heading}\n`);
    if (at === -1) {
      missing.push(`${name}: 절이 없다`);
      continue;
    }
    const rest = text.slice(at + heading.length + 2);
    const next = rest.indexOf('\n## ');
    const body = (next === -1 ? rest : rest.slice(0, next)).trim();
    if (body.length < minimumBodyLength) {
      missing.push(`${name}: 절이 비었다(몸통 ${body.length}자)`);
    }
  }
  return missing;
}

/**
 * **자물쇠 파일의 실행 의존 닫힘** — 재는 쪽의 입력(계약 D-16 · cr r1 M-1).
 *
 * 앞 판은 만드는 걸음과 재는 걸음이 **같은 함수를 같은 입력으로** 불렀다(같은 Rollup 그래프 ·
 * 같은 번들). 그러면 이름 유도가 한 패키지를 놓칠 때 **두 쪽이 똑같이 놓치고** 그 패키지에 대한
 * 검사는 공허하다 — 「자기가 낸 것을 자기가 맞다고 한다」.
 *
 * 그래서 재는 쪽은 번들을 보지 않는다: 뿌리 패키지의 **실행 의존**(`dependencies`)에서 시작해
 * 자물쇠 파일의 의존 그래프를 타고 내려간 집합이다. 번들러가 무엇을 했든 이 집합은 움직이지
 * 않으므로, 만드는 쪽의 유도가 한 이름을 빠뜨리면 그 자리가 여기서 드러난다.
 */
export function runtimeClosureOf(lockText) {
  const lock = JSON.parse(lockText);
  const packages = lock.packages ?? {};
  const root = packages[''];
  if (root === undefined) {
    throw new Error('자물쇠 파일에 뿌리 패키지가 없다 — 실행 의존 닫힘을 유도할 수 없다');
  }
  const seen = new Set();
  const walk = (name) => {
    if (seen.has(name)) {
      return;
    }
    const entry = packages[`node_modules/${name}`];
    if (entry === undefined) {
      return;
    }
    seen.add(name);
    for (const dep of Object.keys(entry.dependencies ?? {})) {
      walk(dep);
    }
  };
  for (const dep of Object.keys(root.dependencies ?? {})) {
    walk(dep);
  }
  return [...seen].sort();
}

/**
 * 그 패키지의 **실행 진입이 비었는가** — 타입만 담은 패키지는 번들에 들지 않는다.
 *
 * 허용을 **선언으로** 두지 않고 **재서** 받는다: 진입 모듈에서 주석과 공백을 걷어 남는 것이 없으면
 * 실행 코드가 없는 것이다. 그런 패키지가 고지에 없는 것은 빠짐이 아니다.
 */
export function emptyRuntimeOf(webRoot, name) {
  const dir = join(webRoot, 'node_modules', name);
  let manifest;
  try {
    manifest = JSON.parse(readFileSync(join(dir, 'package.json'), 'utf8'));
  } catch {
    return false;
  }
  const candidates = [
    manifest.module,
    manifest.main,
    typeof manifest.exports?.['.'] === 'string' ? manifest.exports['.'] : manifest.exports?.['.']?.import,
  ].filter((one) => typeof one === 'string');
  for (const candidate of candidates) {
    /*
      **읽지 못한 진입을 「실행 코드 없음」으로 세지 않는다**(cr r2 L-h). 앞 판은 읽기 실패를
      건너뛰고 끝에서 후보 수만 보았으므로, 진입이 **사라진** 패키지가 고지 없이 통과했다.
      던지면 그 자리가 드러난다 — 모르는 것을 통과로 세지 않는다.
    */
    let code;
    try {
      code = readFileSync(join(dir, candidate), 'utf8');
    } catch (cause) {
      throw new Error(`${name}: 진입 모듈 "${candidate}" 을 읽지 못했다 — 실행 코드가 없다고 셀 수 없다`, {
        cause,
      });
    }
    // **주석을 걷는 사본을 두지 않는다**(이 저장소의 소유 게이트가 그 표기를 잡는다). 줄 단위로
    //    본다: 빈 줄과 줄 주석만 남은 파일이면 실행 코드가 없다. 블록 주석이 섞이면 그 줄은
    //    「실행 코드」로 세어 **허용하지 않는다** — 안전한 쪽으로 틀린다(그 패키지는 빠짐으로
    //    보고되고, 사람이 보면 된다).
    const live = code
      .split('\n')
      .map((line) => line.trim())
      .filter((line) => line !== '' && !line.startsWith('//'));
    if (live.length > 0) {
      return false;
    }
  }
  return candidates.length > 0;
}

/**
 * 재는 쪽의 판정 — **고지의 절 집합 ↔ 자물쇠 파일의 닫힘**.
 *
 * 돌아오는 것: `missing`(닫힘에 있는데 절이 없다 — 실행 코드가 비지 않은 것만) ·
 * `invented`(절은 있는데 닫힘에 없다 — 이름 유도가 틀렸거나 실행 의존이 아니다).
 */
export function closureVerdict({ closure, sections, webRoot }) {
  const missing = closure.filter((name) => !sections.includes(name) && !emptyRuntimeOf(webRoot, name));
  const invented = sections.filter((name) => !closure.includes(name));
  return { missing, invented };
}

/** 고지 글의 **절 이름 전수**. */
export function sectionNamesOf(text) {
  return text
    .split('\n')
    .filter((line) => line.startsWith('## '))
    .map((line) => line.slice(3).trim())
    .sort();
}

/**
 * 출하물에 고지를 싣는 **빌드의 걸음**.
 *
 * 판정은 이 플러그인이 하지 않는다 — 번들 경계 플러그인이 **자기 눈으로** 집합을 다시 유도해
 * 이 산출물을 검사한다(만드는 자리와 재는 자리를 가른다).
 */
export function thirdPartyNotices({ webRoot = process.cwd() } = {}) {
  return {
    name: 'bidvector:third-party-notices',
    generateBundle(_options, bundle) {
      const packages = bundledPackagesOf({
        moduleIds: [...this.getModuleIds()],
        assetOrigins: assetOriginsOf(bundle),
      });
      if (packages.length === 0) {
        // 스타일시트도 서체도 없는 하위 빌드(워커)는 고지할 것이 없다 — 그 자리에 빈 파일을
        // 내지 않는다(빈 고지는 「없다」와 「못 읽었다」를 같은 얼굴로 만든다).
        return;
      }
      this.emitFile({
        type: 'asset',
        fileName: NOTICES_FILE_NAME,
        source: renderNotices(packages.map((name) => noticeOf(webRoot, name))),
      });

      // **진입 덩이의 머리에 포인터 한 줄.** `generateBundle` 은 축약 뒤라 걷히지 않는다.
      // 덩이마다 두지 않는다 — 같은 줄이 여러 번 나간다.
      for (const chunk of Object.values(bundle)) {
        if (chunk.type === 'chunk' && chunk.isEntry) {
          chunk.code = `${NOTICES_POINTER}\n${chunk.code}`;
        }
      }
    },
  };
}
