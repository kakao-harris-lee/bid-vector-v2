import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';

import { afterAll, describe, expect, it } from 'vitest';

import { EXPECTED_DIST_ROOT } from '../e2e/harness/bundle-shape.mjs';

import { isAllowedAssetKind } from './module-graph-boundary.mjs';
import { cssOutsideFindings, htmlOutsideFindings, originFindingsOf } from './shipped-origins.mjs';

import {
  NOTICES_FILE_NAME,
  NOTICES_POINTER,
  assetOriginsOf,
  bundledPackagesOf,
  closureVerdict,
  emptyRuntimeOf,
  missingSections,
  noticeOf,
  packageNameOfPath,
  renderNotices,
  runtimeClosureOf,
  sectionNamesOf,
  sectionHeadingOf,
} from './third-party-notices.mjs';

/**
 * 출하물과 **함께 나가는** 고지의 짝 test(M18/18R-2 · 계약 D-12′).
 *
 * 출하 산출물을 보는 판정은 **번들 경계 플러그인**이 든다(만드는 자리와 재는 자리를 가른다 —
 * 그쪽이 자기 눈으로 집합을 다시 유도해 이 산출물을 검사한다). 이 파일이 드는 것은 **술어 자신**
 * 이다: 집합을 어디서 뽑는가 · 재료가 없으면 던지는가 · 빈 절을 빈 것으로 세는가.
 *
 * 왜 새 도구를 들이지 않았나(조사 실측): 설정만으로 되는 길은 **배너가 있는 패키지만** 고지하고
 * 번들에 실린 일곱 가운데 넷만 맞았다. 도구 후보는 전부 `moment`·`lodash`·`@npmcli/arborist` 같은
 * 의존을 데려온다. 집합을 **번들에서 유도**하면 그 일이 짧은 걸음 하나로 끝난다.
 */
const roots = [];
const scratch = () => {
  const dir = mkdtempSync(join(tmpdir(), 'bv-notices-'));
  roots.push(dir);
  return dir;
};
afterAll(() => {
  for (const dir of roots) {
    rmSync(dir, { recursive: true, force: true });
  }
});

/** 합성 설치본 하나 — 출하 트리를 건드리지 않는다. */
function install(webRoot, name, { version = '1.0.0', license = 'MIT', licenseFile = 'LICENSE', text = 'MIT License\n\nCopyright (c) 합성\n', where = '.' } = {}) {
  const dir = join(webRoot, 'node_modules', ...name.split('/'));
  mkdirSync(join(dir, where === '.' ? '' : where), { recursive: true });
  writeFileSync(join(dir, 'package.json'), JSON.stringify({ name, version, ...(license === null ? {} : { license }) }));
  if (licenseFile !== null) {
    writeFileSync(join(dir, where === '.' ? licenseFile : join(where, licenseFile)), text);
  }
  return dir;
}

describe('집합을 어디서 뽑는가', () => {
  it.each([
    ['node_modules/react/index.js', 'react'],
    ['node_modules/@tanstack/query-core/build/x.js', '@tanstack/query-core'],
    ['./node_modules/pretendard/dist/web/a.woff2', 'pretendard'],
    ['/repo/web/node_modules/scheduler/cjs/x.js', 'scheduler'],
  ])('%s → %s', (path, expected) => {
    expect(packageNameOfPath(path)).toBe(expected);
  });

  /** 중첩 설치본은 **마지막** 자리를 읽는다 — 거기 실제로 실린 것이 그 패키지다. */
  it('중첩 설치본은 안쪽 패키지다', () => {
    expect(packageNameOfPath('node_modules/a/node_modules/b/index.js')).toBe('b');
  });

  it.each(['src/main.tsx', '/repo/web/src/api/client.ts', 'node_modules/@scope'])('%s 는 패키지가 아니다', (path) => {
    expect(packageNameOfPath(path)).toBeNull();
  });

  /**
   * **모듈과 자산 둘 다** 본다. 모듈만 보면 서체처럼 자산으로만 실리는 패키지가 빠지고(그것도
   * 배포되는 산출물이다), 자산만 보면 실행 코드가 빠진다.
   */
  it('모듈과 자산 원천을 합쳐 집합을 낸다', () => {
    expect(
      bundledPackagesOf({
        moduleIds: ['/repo/web/node_modules/react/index.js', '/repo/web/src/main.tsx'],
        assetOrigins: ['node_modules/pretendard/dist/web/a.woff2'],
      }),
    ).toStrictEqual(['pretendard', 'react']);
  });

  it('번들의 자산에서 원천을 모은다', () => {
    const bundle = {
      'assets/a.woff2': { type: 'asset', originalFileNames: ['node_modules/pretendard/dist/a.woff2'] },
      'assets/index.js': { type: 'chunk' },
      'assets/b.css': { type: 'asset' },
    };

    expect(assetOriginsOf(bundle)).toStrictEqual(['node_modules/pretendard/dist/a.woff2']);
  });
});

describe('재료 — 없으면 던진다', () => {
  it('설치본에서 판·라이선스·원문을 읽는다', () => {
    const webRoot = scratch();
    install(webRoot, 'react', { version: '19.3.0', license: 'MIT' });

    expect(noticeOf(webRoot, 'react')).toStrictEqual({
      name: 'react',
      version: '19.3.0',
      license: 'MIT',
      fileName: 'LICENSE',
      text: 'MIT License\n\nCopyright (c) 합성',
    });
  });

  /** 배포본만 내는 패키지는 원문을 그 안에 둔다(서체가 그 꼴이다). */
  it('배포 디렉터리의 원문도 찾는다', () => {
    const webRoot = scratch();
    install(webRoot, 'pretendard', { licenseFile: 'LICENSE.txt', where: 'dist', license: 'OFL-1.1' });

    expect(noticeOf(webRoot, 'pretendard').fileName).toBe('dist/LICENSE.txt');
  });

  it.each([
    ['원문 파일이 없으면', { licenseFile: null }, /원문 파일이 없다/u],
    ['라이선스 이름이 없으면', { license: null }, /라이선스 이름이 없다/u],
    ['판이 없으면', { version: '' }, /판이 없다/u],
    ['원문이 비면', { text: '   \n' }, /원문이 비어 있다/u],
  ])('%s 던진다', (_name, options, pattern) => {
    const webRoot = scratch();
    install(webRoot, 'x', options);

    expect(() => noticeOf(webRoot, 'x')).toThrow(pattern);
  });

  it('설치본이 없으면 던진다 — 모르는 것을 싣지 않는다', () => {
    expect(() => noticeOf(scratch(), 'no-such')).toThrow();
  });
});

describe('문서와 절', () => {
  const notice = (name) => ({ name, version: '1.0.0', license: 'MIT', fileName: 'LICENSE', text: `${name} 의 원문\n`.repeat(8) });

  it('패키지마다 절을 낸다', () => {
    const text = renderNotices([notice('react'), notice('scheduler')]);

    expect(text).toContain(sectionHeadingOf('react'));
    expect(text).toContain(sectionHeadingOf('scheduler'));
    expect(missingSections(text, ['react', 'scheduler'])).toStrictEqual([]);
  });

  it('빈 목록은 던진다 — 빈 고지는 「없다」와 「못 읽었다」를 같은 얼굴로 만든다', () => {
    expect(() => renderNotices([])).toThrow(/집합을 읽지 못한/u);
  });

  /** **이 층의 힘** — 절이 없거나 몸통이 비면 센다. */
  it('절이 없는 패키지를 낸다', () => {
    const text = renderNotices([notice('react')]);

    expect(missingSections(text, ['react', 'scheduler'])).toStrictEqual(['scheduler: 절이 없다']);
  });

  it('머리만 있고 원문이 빈 절을 낸다 — 「절이 있다」만 보면 지나간다', () => {
    const text = ['머리\n', sectionHeadingOf('react'), '', '판: 1.0.0', ''].join('\n');

    expect(missingSections(text, ['react'])[0]).toContain('절이 비었다');
  });

  it('파일 이름이 한 자리다 — 번들 꼴 게이트의 허용이 이 이름을 든다', () => {
    expect(NOTICES_FILE_NAME).toBe('third-party-notices.txt');
  });
});

describe('자물쇠 파일의 실행 의존 닫힘 — 재는 쪽의 입력 (D-16)', () => {
  const lock = JSON.stringify({
    packages: {
      '': { dependencies: { a: '1.0.0' }, devDependencies: { z: '1.0.0' } },
      'node_modules/a': { version: '1.0.0', dependencies: { b: '1.0.0' } },
      'node_modules/b': { version: '1.0.0' },
      'node_modules/z': { version: '1.0.0', dependencies: { y: '1.0.0' } },
      'node_modules/y': { version: '1.0.0' },
    },
  });

  it('뿌리의 실행 의존에서 타고 내려간다 — 개발 의존은 들지 않는다', () => {
    expect(runtimeClosureOf(lock)).toStrictEqual(['a', 'b']);
  });

  it('고리가 있어도 멈춘다', () => {
    const cyclic = JSON.stringify({
      packages: {
        '': { dependencies: { a: '1.0.0' } },
        'node_modules/a': { dependencies: { b: '1.0.0' } },
        'node_modules/b': { dependencies: { a: '1.0.0' } },
      },
    });

    expect(runtimeClosureOf(cyclic)).toStrictEqual(['a', 'b']);
  });

  it('뿌리 패키지가 없으면 던진다 — 빈 집합을 통과로 세지 않는다', () => {
    expect(() => runtimeClosureOf(JSON.stringify({ packages: {} }))).toThrow();
  });

  it('절 이름을 뽑는다', () => {
    expect(sectionNamesOf(['머리말', '', '## b', '원문', '## a', '원문'].join('\n'))).toStrictEqual(['a', 'b']);
  });

  it('닫힘에 있는데 절이 없으면 빠짐이다', () => {
    const verdict = closureVerdict({ closure: ['a', 'b'], sections: ['a'], webRoot: '/없는자리' });

    expect(verdict.missing).toStrictEqual(['b']);
    expect(verdict.invented).toStrictEqual([]);
  });

  it('절은 있는데 닫힘에 없으면 지어낸 절이다 — 만드는 쪽의 이름 유도가 어긋났다', () => {
    const verdict = closureVerdict({ closure: ['a'], sections: ['a', 'c'], webRoot: '/없는자리' });

    expect(verdict.missing).toStrictEqual([]);
    expect(verdict.invented).toStrictEqual(['c']);
  });

  /**
   * **허용을 선언으로 두지 않고 잰다** — 타입만 담은 패키지는 실행 진입이 주석뿐이다. 그 사실을
   * 디스크에서 읽어 받는다(지금 트리에 그런 패키지가 하나 있다 — 자물쇠 파일의 닫힘 열하나,
   * 고지의 절 열).
   */
  it('실행 진입이 비면 빠짐으로 세지 않는다', () => {
    const root = mkdtempSync(join(tmpdir(), '18r2-notices-'));
    const dir = join(root, 'node_modules', 'types-only');
    mkdirSync(dir, { recursive: true });
    writeFileSync(join(dir, 'package.json'), JSON.stringify({ name: 'types-only', main: './index.mjs' }));
    writeFileSync(join(dir, 'index.mjs'), '\n//# sourceMappingURL=index.mjs.map\n');

    expect(emptyRuntimeOf(root, 'types-only')).toBe(true);
    expect(closureVerdict({ closure: ['types-only'], sections: [], webRoot: root }).missing).toStrictEqual([]);

    writeFileSync(join(dir, 'index.mjs'), 'export const a = 1;\n');
    expect(emptyRuntimeOf(root, 'types-only')).toBe(false);
    expect(closureVerdict({ closure: ['types-only'], sections: [], webRoot: root }).missing).toStrictEqual([
      'types-only',
    ]);

    rmSync(root, { recursive: true, force: true });
  });

  it('포인터 한 줄은 법적 주석 꼴이고 고지 파일 이름을 담는다', () => {
    expect(NOTICES_POINTER.startsWith('/*!')).toBe(true);
    expect(NOTICES_POINTER).toContain(NOTICES_FILE_NAME);
  });

  /**
   * **포인터가 가리키는 자리에 그 파일이 있는가**(cr r2 N-4). 앞 판은 `./` 로 적었는데 진입 덩이는
   * `assets/` 안에서 서브되므로 그 기준의 `./` 는 `assets/` 이고 거기에는 그 파일이 없었다 —
   * 꼴 단언(`/*!` 로 열고 이름을 담는다)만으로는 그 거짓이 보이지 않는다.
   *
   * **출하물 루트의 모양을 든 상수와 묶는다** — 두 상수가 같은 이름을 들어야 포인터가 풀린다.
   */
  it('포인터의 경로가 출하물 루트의 그 파일을 가리킨다', () => {
    const [path] = /\s(\S*third-party-notices\.txt)\s/u.exec(NOTICES_POINTER)?.slice(1) ?? [];

    expect(path, '포인터에서 경로를 읽지 못했다').toBeDefined();
    // 뿌리 기준이어야 한다 — 상대 경로는 서브되는 자리(`assets/`)를 기준으로 풀린다.
    expect(path.startsWith('/'), `포인터의 경로가 뿌리 기준이 아니다: ${path}`).toBe(true);
    expect(EXPECTED_DIST_ROOT, '출하물 루트 모양에 그 이름이 없다').toContain(path.slice(1));
  });

  it('진입 모듈을 읽지 못하면 던진다 — 실행 코드 없음으로 세지 않는다', () => {
    const root = mkdtempSync(join(tmpdir(), '18r2-notices-'));
    const dir = join(root, 'node_modules', 'gone');
    mkdirSync(dir, { recursive: true });
    writeFileSync(join(dir, 'package.json'), JSON.stringify({ name: 'gone', main: './dist/index.mjs' }));

    expect(() => emptyRuntimeOf(root, 'gone')).toThrow();

    rmSync(root, { recursive: true, force: true });
  });
});

/**
 * **고지 글 파일의 제외는 좁게 선다**(계약 D-12′ · D-23).
 *
 * 18R-1 이 출처 술어를 글자에서 **해석**으로 다시 썼다(후보는 속성값 · `url()` 값과 따옴표 문자열 ·
 * 원문 리터럴). 「고지 글 파일은 출처 모집단에 들지 않는다」는 그 앞에 적은 문장이므로, 새 추출에서도
 * 참인지 여기서 잰다 — 그리고 **제외가 그 이름 하나로만** 서는지도 함께 잰다. 종류로 넓히면
 * 「글 파일이면 아무거나」가 되고, 바깥을 가리키는 이웃이 같은 자리로 조용히 나간다.
 */
describe('고지 글 파일의 제외', () => {
  const webRoot = resolve(import.meta.dirname, '..');
  const notices = renderNotices(
    runtimeClosureOf(readFileSync(resolve(webRoot, 'package-lock.json'), 'utf8')).map((name) =>
      noticeOf(webRoot, name),
    ),
  );

  it('그 글에는 새 추출이 읽는 바깥 주소가 있다 — 제외가 공허하지 않다', () => {
    expect(sectionNamesOf(notices).length, '절이 비면 아래가 공허하다').toBeGreaterThan(0);
    // 라이선스 **원문**이 적은 주소다(인용한 글자이지 우리가 가리키는 출처가 아니다) — 모집단에
    // 들었다면 이 글이 그 자리에서 붉었을 것이라는 사실을 수로 남긴다.
    expect(originFindingsOf(notices, { unreadableIsOutside: false }).length).toBeGreaterThan(0);
  });

  it('제외는 그 이름 하나로 선다 — 종류로 넓히지 않는다', () => {
    expect(isAllowedAssetKind(NOTICES_FILE_NAME)).toBe(true);
    for (const neighbour of ['notices.txt', `copy-of-${NOTICES_FILE_NAME}`, 'LICENSE.txt']) {
      expect(isAllowedAssetKind(neighbour), neighbour).toBe(false);
    }
  });

  it('같은 자리의 다른 출하 파일에 주소를 적으면 붉다', () => {
    // 출하물 루트의 이웃은 진입 문서이고 `assets/` 의 이웃은 스타일시트다 — 둘 다 모집단 안이다.
    expect(htmlOutsideFindings('<html><body><img src="https://cdn.example.test/a.png" /></body></html>')).not.toStrictEqual(
      [],
    );
    expect(cssOutsideFindings("a { background: url('https://cdn.example.test/a.png'); }")).not.toStrictEqual([]);
  });
});
