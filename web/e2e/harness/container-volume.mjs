// 버릴 컨테이너를 **거두는 인자 한 자리**와, 그 컨테이너에 붙어 있던 익명 볼륨이 실제로
// 사라졌는지의 판정.
//
// `docker rm -f` 는 **`-v` 없이는 익명 볼륨을 지우지 않는다** — postgres 이미지가 데이터
// 디렉터리를 볼륨으로 선언하므로 run 마다 하나씩(약 52MB) 쌓인다. 인자 배열이 호출부마다
// 따로 살면 한 자리만 옛 꼴로 돌아가도 조용하므로 그 배열은 이 함수 하나가 든다.
//
// 인자 등식만으로는 닫히지 않는다(계약 D-2): 호출부가 배열을 직접 쓰면 이 함수는 그대로다.
// 그래서 **종료 걸음이 거둔 뒤 볼륨을 세어 판정을 남기고**, 여정 레인 게이트가 그것을 읽는다.
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * docker 호출 하나의 상한. 종료 걸음은 Playwright 의 유예(`gracefulShutdown.timeout`) 안에서
 * 끝나야 하고 넘기면 프로세스 그룹이 SIGKILL 이라 판정을 남길 자리가 없다 — 그 예산보다 작다.
 */
export const DOCKER_CALL_TIMEOUT_MS = 10_000;

export function removeContainerArgs(targets) {
  return ['rm', '-f', '-v', ...targets];
}

/**
 * 붙어 있는 볼륨의 이름 — **거두기 전에** 읽어야 한다(거둔 뒤에는 읽을 자리가 없다).
 *
 * 빈 목록을 조용히 「볼륨 없음」으로 넘기지 않는다(D-3): 이 이미지는 볼륨을 선언하므로 0 은
 * 「없다」가 아니라 **읽기가 깨졌다**는 뜻이고, 그대로 넘기면 아래 판정이 공허해진다.
 */
export function ownVolumeNames(inspectOutput) {
  let mounts;
  try {
    mounts = JSON.parse(inspectOutput);
  } catch (cause) {
    throw new Error(`컨테이너 마운트 목록을 읽지 못했다: ${inspectOutput}`, { cause });
  }
  if (!Array.isArray(mounts)) {
    throw new Error(`컨테이너 마운트 목록이 배열이 아니다: ${inspectOutput}`);
  }
  const names = mounts
    .filter((mount) => mount?.Type === 'volume' && typeof mount?.Name === 'string' && mount.Name !== '')
    .map((mount) => mount.Name);
  if (names.length === 0) {
    throw new Error(`컨테이너에 붙은 볼륨이 하나도 없다 — 읽기가 깨졌다: ${inspectOutput}`);
  }
  return names;
}

export function readOwnVolumeNames(container, { run = spawnSync } = {}) {
  const inspected = run('docker', ['inspect', container, '--format', '{{json .Mounts}}'], {
    encoding: 'utf8',
    timeout: DOCKER_CALL_TIMEOUT_MS,
  });
  if (inspected.status !== 0) {
    throw new Error(
      `${container} 의 마운트를 묻지 못했다(exit=${inspected.status}): ${(inspected.stderr ?? '').toString().trim()}`,
    );
  }
  return ownVolumeNames((inspected.stdout ?? '').trim());
}

/**
 * 거둔 뒤의 잔존 — **「사라짐」은 docker 의 성공한 답에서만 나온다**(D-5).
 *
 * 앞 판은 이름마다 `docker volume inspect` 의 종료 코드로 부재를 읽었다. 그 코드는 「없다」와
 * 「daemon 에 닿지 못했다」를 가르지 않고, `spawnSync` 가 실행조차 못 하면 `status` 가 `null` 이다 —
 * 종료 순간에 docker 가 답하지 않으면 남은 볼륨이 **전부 사라진 것으로** 세어졌다(실측).
 * 그래서 묻는 꼴을 바꾼다: 성공해야만 답이 되는 목록 질의 하나를 받아 **이름의 정확 일치**로
 * 센다. 세지 못한 것은 셋째 답으로 남아 게이트가 붉는다.
 *
 * 종료 코드만으로는 모자란다: 상한을 넘겨 `spawnSync` 가 끊은 호출도 **0 으로 끝날 수 있다**
 * (SIGTERM 을 받고도 0 을 내는 docker). 그 호출의 `stdout` 은 끝까지 간 목록이 아니므로
 * `error` 가 있으면 세지 못한 것이다.
 */
export function volumeResidue(names, { run = spawnSync } = {}) {
  const listed = run('docker', ['volume', 'ls', '--format', '{{.Name}}'], {
    encoding: 'utf8',
    timeout: DOCKER_CALL_TIMEOUT_MS,
  });
  if (listed.error) {
    return {
      remaining: null,
      undecided: `볼륨 목록을 묻다 멈췄다(${listed.error.message}, signal=${listed.signal})`,
    };
  }
  if (listed.status !== 0) {
    return {
      remaining: null,
      undecided: `볼륨 목록을 묻지 못했다(exit=${listed.status}): ${(listed.stderr ?? '').toString().trim()}`,
    };
  }
  const present = new Set(
    (listed.stdout ?? '')
      .toString()
      .split('\n')
      .map((one) => one.trim())
      .filter((one) => one !== ''),
  );
  return { remaining: names.filter((name) => present.has(name)), undecided: null };
}

/**
 * 판정 자리는 **checkout 마다 다르다**(D-6). `tmpdir` 의 고정 이름이면 같은 호스트의 다른
 * checkout 이 앞 실행의 「쓰기 ~ 읽기」 사이에 자기 판정을 그 자리에 써서 남의 판정을 뒤집는다.
 */
export function verdictPathFor(harnessDir, temporaryDir) {
  const mark = createHash('sha256').update(harnessDir).digest('hex').slice(0, 12);
  return resolve(temporaryDir, `bidvector-7e1-journey-volume-verdict-${mark}.json`);
}

/**
 * 하네스가 쓰고 여정 레인 게이트가 읽는다. Playwright 가 실행 시작에 비우는 `test-results/`
 * **밖**이어야 한다 — 그 안에 쓰면 webServer 기동 뒤 오는 비우기가 지운다.
 */
export const VOLUME_VERDICT_PATH = verdictPathFor(dirname(fileURLToPath(import.meta.url)), tmpdir());

export function writeVolumeVerdict(verdict, { path = VOLUME_VERDICT_PATH, now = Date.now } = {}) {
  writeFileSync(path, `${JSON.stringify({ ...verdict, writtenAt: now() })}\n`, { mode: 0o600 });
}

/**
 * 게이트의 판정 — **없는 것도, 지난 실행의 것도 통과가 아니다**(D-6). 문제가 없으면 `problem`
 * 이 `null` 이고 `summary` 가 **센 수**를 말한다(상수 문면이면 공허한 판정과 구별되지 않는다).
 *
 * 기준 시각을 **리포트에서 꺼내는 일까지 여기서 한다**: 게이트 스크립트가 그 값을 계산하면 그
 * 계산은 어느 test 도 보지 않는 자리에 남는다(`0` 으로 되돌려도 unit 이 전부 초록이었다 — 실측).
 */
export function judgeVolumeVerdict(raw, { report }) {
  const fail = (problem) => ({ problem, summary: null });
  const runStartedAt = Date.parse(report?.stats?.startTime);
  if (!Number.isFinite(runStartedAt)) {
    return fail(`이 실행의 시작 시각을 읽지 못해 판정이 이 실행의 것인지 가를 수 없다(${runStartedAt})`);
  }
  if (raw === null) {
    return fail('하네스가 거둠 판정을 남기지 않았다 — 종료 걸음이 돌지 않았거나 그 확인이 사라졌다');
  }
  let verdict;
  try {
    verdict = JSON.parse(raw);
  } catch (failure) {
    return fail(`거둠 판정을 읽지 못했다(${failure.message}): ${raw}`);
  }
  const { container, volumes, remaining, undecided, writtenAt } = verdict ?? {};
  const counted = Array.isArray(remaining) && undecided === null;
  const uncounted = remaining === null && typeof undecided === 'string';
  if (
    typeof container !== 'string' ||
    !Array.isArray(volumes) ||
    !Number.isFinite(writtenAt) ||
    counted === uncounted
  ) {
    return fail(`거둠 판정의 꼴이 아니다: ${raw}`);
  }
  if (writtenAt < runStartedAt) {
    return fail(`${container} 의 판정이 이 실행보다 앞서 쓰였다 — 지난 실행의 것이다`);
  }
  if (volumes.length === 0) {
    return fail(`${container} 에 붙은 볼륨을 하나도 세지 않았다 — 판정이 공허하다`);
  }
  if (uncounted) {
    return fail(`${container} 를 거둔 뒤의 볼륨을 **세지 못했다** — ${undecided}`);
  }
  if (remaining.length > 0) {
    return fail(`${container} 를 거둔 뒤에도 볼륨 ${remaining.length}개가 남았다(${remaining.join(', ')})`);
  }
  return { problem: null, summary: `거둔 볼륨 ${volumes.length} · 남은 것 ${remaining.length}` };
}
