import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { resolve } from 'node:path';

import { afterAll, beforeAll, describe, expect, it } from 'vitest';

import {
  DOCKER_CALL_TIMEOUT_MS,
  judgeVolumeVerdict,
  ownVolumeNames,
  readOwnVolumeNames,
  removeContainerArgs,
  verdictPathFor,
  VOLUME_VERDICT_PATH,
  volumeResidue,
  writeVolumeVerdict,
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

/** 게이트가 넘기는 것은 리포트 객체 하나다 — 이 실행의 시작 시각은 판정 함수가 거기서 꺼낸다. */
const runStartedAt = (epochMs) => ({ report: { stats: { startTime: new Date(epochMs).toISOString() } } });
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

  /**
   * **`Type` 술어가 일하는 자리**(r1 cr NIT). 이름 칸이 있는 bind 마운트도 이 컨테이너가 만든
   * 익명 볼륨이 아니다 — 그 술어를 지우면 이 단언이 붉는다.
   */
  it('이름 칸이 있는 bind 마운트도 볼륨으로 세지 않는다', () => {
    const named = JSON.stringify([{ Type: 'bind', Name: 'looks-like-a-volume', Source: '/etc/hosts' }]);
    expect(() => ownVolumeNames(named)).toThrow(/볼륨이 하나도 없다/u);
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

  /**
   * **무엇을 묻는지도 잰다**(r1 cr L-3). 형식 문자열이 바뀌면 해석이 통째로 어긋나는데, 인자를
   * 보지 않는 주입 test 는 그 변경에서 전부 초록이다. 호출 상한도 여기서 선다(r1 cr L-2).
   */
  it('마운트만 묻고 종료 예산 안의 상한을 건다', () => {
    const asked = [];
    const run = (bin, args, options) => {
      asked.push([bin, ...args, `timeout=${options?.timeout}`]);
      return { status: 0, stdout: `${MOUNTS}\n`, stderr: '' };
    };

    expect(readOwnVolumeNames('bidvector-7e1-journey-0b2b919e', { run })).toStrictEqual([VOLUME_NAME]);
    expect(asked).toStrictEqual([
      [
        'docker',
        'inspect',
        'bidvector-7e1-journey-0b2b919e',
        '--format',
        '{{json .Mounts}}',
        `timeout=${DOCKER_CALL_TIMEOUT_MS}`,
      ],
    ]);
  });
});

describe('거둔 뒤의 잔존 — 사라짐 · 남음 · 세지 못함', () => {
  const listing = (names) => ({ status: 0, stdout: `${names.join('\n')}\n`, stderr: '' });

  it('성공한 목록 질의에서 이름의 정확 일치로 센다', () => {
    const asked = [];
    const run = (bin, args, options) => {
      asked.push([bin, ...args, `timeout=${options?.timeout}`]);
      return listing(['다른볼륨', '남은것']);
    };

    expect(volumeResidue(['사라진것', '남은것'], { run })).toStrictEqual({
      remaining: ['남은것'],
      undecided: null,
    });
    expect(asked).toStrictEqual([
      ['docker', 'volume', 'ls', '--format', '{{.Name}}', `timeout=${DOCKER_CALL_TIMEOUT_MS}`],
    ]);
  });

  it('이름이 접두로 겹치는 볼륨은 남은 것이 아니다', () => {
    const run = () => listing([`${VOLUME_NAME}-복사본`]);
    expect(volumeResidue([VOLUME_NAME], { run }).remaining).toStrictEqual([]);
  });

  /**
   * **이것이 D-5 가 닫은 자리다.** 앞 판은 이름마다 `docker volume inspect` 의 종료 코드로 부재를
   * 읽어, daemon 에 닿지 못한 종료에서 **남은 볼륨을 전부 사라진 것으로** 셌다(verifier M-1 실측).
   */
  it('docker 가 답하지 않으면 「사라졌다」가 아니라 「세지 못했다」다', () => {
    const run = () => ({ status: 1, stdout: '', stderr: 'Cannot connect to the Docker daemon\n' });
    const residue = volumeResidue([VOLUME_NAME], { run });

    expect(residue.remaining).toBeNull();
    expect(residue.undecided).toContain('묻지 못했다');
  });

  /**
   * **상한을 넘긴 질의는 답이 아니다**(D-5 보정). SIGTERM 을 무시하다 0 으로 끝나는 docker 를 주면
   * 종료 코드만 보는 판정은 그 run 의 볼륨을 **전부 사라진 것으로** 센다 — `spawnSync` 가 함께
   * 돌려주는 `error` 가 그 꼴의 유일한 표지다. 아래 꼴은 그런 docker 를 실제로 물려 실측한 것이다
   * (`status` 0 · `signal` 없음 · `error` 가 `ETIMEDOUT` · `stdout` 은 끝까지 간 목록이 아니다).
   */
  it('상한을 넘기면 종료 코드가 0 이어도 「세지 못했다」다', () => {
    const run = () => ({
      status: 0,
      signal: null,
      stdout: '',
      stderr: '',
      error: new Error('spawnSync docker ETIMEDOUT'),
    });
    const residue = volumeResidue([VOLUME_NAME], { run });

    expect(residue.remaining).toBeNull();
    expect(residue.undecided).toContain('ETIMEDOUT');
  });

  it('docker 를 실행하지도 못하면(status null) 같은 답이다', () => {
    const run = () => ({ status: null, stdout: null, stderr: null, error: new Error('ENOENT') });
    expect(volumeResidue([VOLUME_NAME], { run }).remaining).toBeNull();
  });
});

describe('판정 자리는 checkout 마다 다르다', () => {
  it('하네스 디렉터리가 다르면 자리도 다르다', () => {
    const one = verdictPathFor('/home/a/web/e2e/harness', '/tmp');
    const other = verdictPathFor('/home/b/web/e2e/harness', '/tmp');

    expect(one).not.toBe(other);
    expect(verdictPathFor('/home/a/web/e2e/harness', '/tmp')).toBe(one);
  });

  it('임시 디렉터리 밑의 한 파일이다', () => {
    expect(verdictPathFor('/home/a/web/e2e/harness', '/tmp')).toMatch(
      /^\/tmp\/bidvector-7e1-journey-volume-verdict-[0-9a-f]{12}\.json$/u,
    );
  });

  // 쓰는 쪽과 읽는 쪽이 함께 보는 상수도 그 꼴이어야 한다 — 고정 이름으로 되돌리면 붉는다.
  it('기본 판정 자리가 그 꼴이다', () => {
    expect(VOLUME_VERDICT_PATH).toMatch(/-[0-9a-f]{12}\.json$/u);
  });
});

describe('판정 쓰기 ↔ 게이트 읽기의 왕복', () => {
  let dir;
  let path;

  beforeAll(() => {
    dir = mkdtempSync(resolve(tmpdir(), 'journey-volume-verdict-test-'));
    path = resolve(dir, 'verdict.json');
  });
  afterAll(() => {
    rmSync(dir, { recursive: true, force: true });
  });

  /**
   * **쓰는 쪽과 읽는 쪽이 같은 꼴을 보는가**(r1 cr M-3). 쓰기 본문을 비우거나 칸 이름을 바꾸면
   * 여기가 붉는다 — 그 전에는 비싼 여정 run 에서만 드러났다.
   */
  it('하네스가 쓴 것을 게이트가 통과로 읽는다', () => {
    writeVolumeVerdict(
      { container: 'bidvector-7e1-journey-0b2b919e', volumes: [VOLUME_NAME], remaining: [], undecided: null },
      { path },
    );

    const judged = judgeVolumeVerdict(readFileSync(path, 'utf8'), runStartedAt(Date.now() - 60_000));
    expect(judged.problem).toBeNull();
    expect(judged.summary).toBe('거둔 볼륨 1 · 남은 것 0');
  });

  it('하네스가 쓴 「세지 못했다」를 게이트가 붉게 읽는다', () => {
    writeVolumeVerdict(
      {
        container: 'bidvector-7e1-journey-0b2b919e',
        volumes: [VOLUME_NAME],
        remaining: null,
        undecided: '볼륨 목록을 묻지 못했다(exit=1)',
      },
      { path },
    );

    expect(judgeVolumeVerdict(readFileSync(path, 'utf8'), runStartedAt(0)).problem).toContain(
      '세지 못했다',
    );
  });

  it('쓴 시각이 실려 이 실행의 것인지 가를 수 있다', () => {
    writeVolumeVerdict(
      { container: 'c', volumes: [VOLUME_NAME], remaining: [], undecided: null },
      { path, now: () => 1_000 },
    );

    expect(judgeVolumeVerdict(readFileSync(path, 'utf8'), runStartedAt(2_000)).problem).toContain(
      '앞서 쓰였다',
    );
  });

  it('칸을 빠뜨린 파일은 꼴이 아니다 — 읽는 쪽이 쓰는 쪽을 믿지 않는다', () => {
    writeFileSync(path, `${JSON.stringify({ container: 'c', volumes: [VOLUME_NAME] })}\n`);
    expect(judgeVolumeVerdict(readFileSync(path, 'utf8'), runStartedAt(0)).problem).toContain(
      '꼴이 아니다',
    );
  });
});

describe('여정 레인 게이트가 읽는 거둠 판정', () => {
  const NOW = 1_700_000_000_000;
  const verdict = (fields) =>
    JSON.stringify({ container: 'bidvector-7e1-journey-0b2b919e', writtenAt: NOW, ...fields });
  const judge = (raw) => judgeVolumeVerdict(raw, runStartedAt(NOW - 1_000));

  it('판정이 없으면 통과가 아니다', () => {
    expect(judge(null).problem).toContain('남기지 않았다');
  });

  it('읽을 수 없으면 통과가 아니다', () => {
    expect(judge('{').problem).toContain('읽지 못했다');
  });

  it('칸이 빠지면 통과가 아니다', () => {
    expect(judge('{"container":"c"}').problem).toContain('꼴이 아니다');
  });

  it('남음과 세지 못함이 **둘 다** 실린 판정은 꼴이 아니다', () => {
    expect(judge(verdict({ volumes: [VOLUME_NAME], remaining: [], undecided: '왜' })).problem).toContain(
      '꼴이 아니다',
    );
  });

  it('쓴 시각이 없으면 통과가 아니다 — 이 실행의 것인지 가를 수 없다', () => {
    const noStamp = JSON.stringify({ container: 'c', volumes: [VOLUME_NAME], remaining: [], undecided: null });
    expect(judge(noStamp).problem).toContain('꼴이 아니다');
  });

  /**
   * **이 실행의 시작 시각을 모르면 판정하지 않는다**(D-6). 리포트에서 그 칸이 사라지면 비교가
   * 늘 참이 되는 쪽으로 기울 수 있으므로, 모르는 것을 통과로 세지 않는다.
   */
  it('리포트에 통계 칸이 없으면 통과가 아니다', () => {
    const judged = judgeVolumeVerdict(verdict({ volumes: [VOLUME_NAME], remaining: [], undecided: null }), {
      report: {},
    });
    expect(judged.problem).toContain('시작 시각을 읽지 못해');
  });

  it('시작 시각이 시각이 아니면 통과가 아니다', () => {
    const judged = judgeVolumeVerdict(verdict({ volumes: [VOLUME_NAME], remaining: [], undecided: null }), {
      report: { stats: { startTime: '어제쯤' } },
    });
    expect(judged.problem).toContain('시작 시각을 읽지 못해');
  });

  it('이 실행보다 앞서 쓰인 판정은 지난 실행의 것이다', () => {
    const judged = judgeVolumeVerdict(
      verdict({ volumes: [VOLUME_NAME], remaining: [], undecided: null }),
      runStartedAt(NOW + 1),
    );
    expect(judged.problem).toContain('앞서 쓰였다');
  });

  it('센 볼륨이 0 이면 공허하다고 말한다', () => {
    expect(judge(verdict({ volumes: [], remaining: [], undecided: null })).problem).toContain(
      '판정이 공허하다',
    );
  });

  it('남은 볼륨이 있으면 그 이름을 말한다', () => {
    const { problem } = judge(
      verdict({ volumes: [VOLUME_NAME], remaining: [VOLUME_NAME], undecided: null }),
    );
    expect(problem).toContain(VOLUME_NAME);
    expect(problem).toContain('1개가 남았다');
  });

  it('하나도 남지 않았으면 문제가 없고 센 수를 말한다', () => {
    const judged = judge(verdict({ volumes: [VOLUME_NAME], remaining: [], undecided: null }));
    expect(judged.problem).toBeNull();
    expect(judged.summary).toBe('거둔 볼륨 1 · 남은 것 0');
  });
});
