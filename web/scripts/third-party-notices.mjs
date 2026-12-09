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
    },
  };
}
