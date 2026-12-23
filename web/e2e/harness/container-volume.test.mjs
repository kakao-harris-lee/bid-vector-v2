import { describe, expect, it } from 'vitest';

import {
  ownVolumeNames,
  readOwnVolumeNames,
  remainingVolumeNames,
  removeContainerArgs,
  volumeVerdictProblem,
} from './container-volume.mjs';

/**
 * **버릴 컨테이너의 익명 볼륨이 run 마다 남는가**(chore/journey-volume-leak).
 *
 * 왜 단위 test 인가: docker 를 부르는 자리는 여정 run 에서만 돌고 그 run 은 초록이든 붉든
 * **볼륨 하나를 남긴 채** 끝났다 — 거둠이 완전한지가 run 의 판정에 들어 있지 않았다. 인자와
 * 판정을 값으로 가르면 그 축이 여기서 선다. 거동 쪽은 하네스의 종료 걸음이 남기는 판정을
 * 여정 레인 게이트가 읽어 잠근다.
 *
 * 선례: 같은 디렉터리의 `container-marker.test.mjs` 가 파괴적 경로의 술어를 같은 방식으로 잠근다.
 */
const VOLUME_NAME = '230b647803be5928543d874f05724344e52b5e384c2b94f191d4430dc83a9447';
const MOUNTS = JSON.stringify([
  {
    Type: 'volume',
    Name: VOLUME_NAME,
    Destination: '/var/lib/postgresql/data',
    RW: true,
  },
]);

describe('컨테이너를 거두는 인자', () => {
  it('익명 볼륨까지 지운다 — `-v` 가 든다', () => {
    expect(removeContainerArgs(['bidvector-7e1-journey-0b2b919e'])).toStrictEqual([
      'rm',
      '-f',
      '-v',
      'bidvector-7e1-journey-0b2b919e',
    ]);
  });

  it('여러 대상을 한 번에 받는다 — 묵은 락 수거가 id 목록을 넘긴다', () => {
    expect(removeContainerArgs(['abc123', 'def456'])).toStrictEqual(['rm', '-f', '-v', 'abc123', 'def456']);
  });
});

describe('붙어 있는 볼륨 이름 읽기', () => {
  it('volume 마운트의 이름을 든다', () => {
    expect(ownVolumeNames(MOUNTS)).toStrictEqual([VOLUME_NAME]);
  });

  /**
   * **빈 목록은 답이 아니다**(D-3). 여기서 조용히 `[]` 를 돌려주면 아래 거둠 판정이 「센 볼륨
   * 0 · 남은 볼륨 0」 으로 **늘 초록**이 된다 — 방어 부재와 미측정이 같은 값이 되는 꼴이다.
   */
  it('빈 목록을 「볼륨 없음」으로 넘기지 않는다', () => {
    expect(() => ownVolumeNames('[]')).toThrow(/볼륨이 하나도 없다/u);
  });

  it('bind 마운트뿐이면 실패를 말한다 — 그것은 익명 볼륨이 아니다', () => {
    const binds = JSON.stringify([{ Type: 'bind', Source: '/etc/hosts', Destination: '/etc/hosts' }]);
    expect(() => ownVolumeNames(binds)).toThrow(/볼륨이 하나도 없다/u);
  });

  it('이름이 빈 볼륨 칸도 세지 않는다', () => {
    expect(() => ownVolumeNames(JSON.stringify([{ Type: 'volume', Name: '' }]))).toThrow(
      /볼륨이 하나도 없다/u,
    );
  });

  it('배열이 아니면 실패를 말한다', () => {
    expect(() => ownVolumeNames('{"Type":"volume"}')).toThrow(/배열이 아니다/u);
  });

  it('JSON 이 아니면 실패를 말한다', () => {
    expect(() => ownVolumeNames('<no value>')).toThrow(/읽지 못했다/u);
  });

  it('docker 가 실패하면 해석하지 않고 실패를 말한다', () => {
    const run = () => ({ status: 1, stdout: '', stderr: 'No such object: gone\n' });
    expect(() => readOwnVolumeNames('gone', { run })).toThrow(/마운트를 묻지 못했다\(exit=1\)/u);
  });

  it('성공하면 그 출력을 해석한다', () => {
    const run = () => ({ status: 0, stdout: `${MOUNTS}\n`, stderr: '' });
    expect(readOwnVolumeNames('bidvector-7e1-journey-0b2b919e', { run })).toStrictEqual([VOLUME_NAME]);
  });
});

describe('거둔 뒤 남은 볼륨', () => {
  it('docker 가 아직 아는 것만 센다', () => {
    const asked = [];
    const run = (bin, args) => {
      asked.push([bin, ...args]);
      return { status: args.at(-1) === '남은것' ? 0 : 1 };
    };

    expect(remainingVolumeNames(['사라진것', '남은것'], { run })).toStrictEqual(['남은것']);
    expect(asked).toStrictEqual([
      ['docker', 'volume', 'inspect', '사라진것'],
      ['docker', 'volume', 'inspect', '남은것'],
    ]);
  });
});

describe('여정 레인 게이트가 읽는 거둠 판정', () => {
  const verdict = (fields) => JSON.stringify({ container: 'bidvector-7e1-journey-0b2b919e', ...fields });

  it('판정이 없으면 통과가 아니다', () => {
    expect(volumeVerdictProblem(null)).toContain('남기지 않았다');
  });

  it('읽을 수 없으면 통과가 아니다', () => {
    expect(volumeVerdictProblem('{')).toContain('읽지 못했다');
  });

  it('칸이 빠지면 통과가 아니다', () => {
    expect(volumeVerdictProblem('{"container":"c"}')).toContain('꼴이 아니다');
  });

  it('센 볼륨이 0 이면 공허하다고 말한다', () => {
    expect(volumeVerdictProblem(verdict({ volumes: [], remaining: [] }))).toContain('판정이 공허하다');
  });

  it('남은 볼륨이 있으면 그 이름을 말한다', () => {
    const problem = volumeVerdictProblem(verdict({ volumes: [VOLUME_NAME], remaining: [VOLUME_NAME] }));
    expect(problem).toContain(VOLUME_NAME);
    expect(problem).toContain('1개가 남았다');
  });

  it('하나도 남지 않았으면 문제가 없다', () => {
    expect(volumeVerdictProblem(verdict({ volumes: [VOLUME_NAME], remaining: [] }))).toBeNull();
  });
});
