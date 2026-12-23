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
import { writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { resolve } from 'node:path';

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
  });
  if (inspected.status !== 0) {
    throw new Error(
      `${container} 의 마운트를 묻지 못했다(exit=${inspected.status}): ${(inspected.stderr ?? '').trim()}`,
    );
  }
  return ownVolumeNames((inspected.stdout ?? '').trim());
}

export function remainingVolumeNames(names, { run = spawnSync } = {}) {
  return names.filter((name) => run('docker', ['volume', 'inspect', name], { stdio: 'ignore' }).status === 0);
}

/**
 * 거둠 판정의 자리 — 하네스가 쓰고 여정 레인 게이트가 읽는다.
 *
 * Playwright 가 실행 시작에 비우는 `test-results/` **밖**이어야 한다: 그 안에 쓰면 webServer
 * 기동 뒤 오는 비우기가 지운다. 지난 실행의 것은 `scripts/journey-run-begin.mjs` 가 지운다.
 */
export const VOLUME_VERDICT_PATH = resolve(tmpdir(), 'bidvector-7e1-journey-volume-verdict.json');

export function writeVolumeVerdict(verdict, { path = VOLUME_VERDICT_PATH } = {}) {
  writeFileSync(path, `${JSON.stringify(verdict)}\n`, { mode: 0o600 });
}

/** 게이트의 판정 — **없는 것은 통과가 아니다**. 문제가 없으면 `null`. */
export function volumeVerdictProblem(raw) {
  if (raw === null) {
    return '하네스가 거둠 판정을 남기지 않았다 — 종료 걸음이 돌지 않았거나 그 확인이 사라졌다';
  }
  let verdict;
  try {
    verdict = JSON.parse(raw);
  } catch (failure) {
    return `거둠 판정을 읽지 못했다(${failure.message}): ${raw}`;
  }
  const container = verdict?.container;
  const volumes = verdict?.volumes;
  const remaining = verdict?.remaining;
  if (typeof container !== 'string' || !Array.isArray(volumes) || !Array.isArray(remaining)) {
    return `거둠 판정의 꼴이 아니다: ${raw}`;
  }
  if (volumes.length === 0) {
    return `${container} 에 붙은 볼륨을 하나도 세지 않았다 — 판정이 공허하다`;
  }
  if (remaining.length > 0) {
    return `${container} 를 거둔 뒤에도 볼륨 ${remaining.length}개가 남았다(${remaining.join(', ')})`;
  }
  return null;
}
