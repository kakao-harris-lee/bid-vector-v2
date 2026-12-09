import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

import { afterAll, describe, expect, it } from 'vitest';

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
});
