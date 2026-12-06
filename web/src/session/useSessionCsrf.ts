import { useQuery } from '@tanstack/react-query';

import { rememberCsrf } from '../api/client';
import { readSession, type SessionResponse } from '../api/queries';

/**
 * 「지금 쓰기를 보낼 수 있는가」 — **세 갈래**다(M17/17e-csrf-ready D-2·D-4).
 *
 * · `pending` — 조회가 아직 끝나지 않았다. 값이 없을 뿐이고 곧 생길 수 있다.
 * · `ready` — 값을 **기억한 뒤**다. 이 값인 렌더에서 `hasCsrf()` 는 거짓일 수 없다.
 * · `unavailable` — 세션이 없거나 조회가 실패로 끝났다. 기다려도 열리지 않는다.
 *
 * `pending` 과 `unavailable` 을 한 값으로 접지 않는 이유는 화면이 둘을 **다른 얼굴**로 내야
 * 하기 때문이다 — 접으면 「잠깐 기다리는 중」과 「영영 안 열림」이 같은 침묵이 된다.
 */
export type SessionCsrfState = 'pending' | 'ready' | 'unavailable';

/**
 * 쓰기를 하는 화면이 **새로고침 뒤에도 CSRF 값을 쥐게** 한다(M7/7E-1 — 7A 가 알려진 제한으로
 * 남긴 cr r2 L-1).
 *
 * CSRF 값은 메모리에만 있어 새로고침하면 사라진다. 서버는 `GET /api/session` 으로 쥔 쿠키에서
 * 그 값을 다시 유도해 주고 읽기는 CSRF 면제다. 세션이 없으면 `null` 이고 그때는 **값을
 * 기억하지 않는다**(fail-closed — 서버가 쓰기를 거부한다).
 *
 * 쓰기 미들웨어 안에서 네트워크를 타지 않는 이유: 숨은 호출은 「어느 요청이 세션을 조회하는가」를
 * 호출자에게서 감춘다. 화면이 뜰 때 한 번 부르는 쪽이 그 자리를 드러낸다.
 *
 * **기억은 응답을 캐시에 넣기 전에 한다**(M17/17e-csrf-ready D-2). 앞 판은 effect 에서 기억했고,
 * 그래서 `session.data` 가 닿은 렌더와 그 effect 사이에 틈이 있었다 — 그 틈에 눌린 쓰기는 헤더
 * 없이 나가 서버가 401 로 답했다(PR #244 의 `web` job 에서 탈퇴 여정이 실측). 조회 함수 안으로
 * 옮기면 **그 값이 캐시에 들어오는 순간 이미 기억된 뒤**라 틈 자체가 없다: 시간이 아니라
 * 순서로 닫은 것이고, 그래서 `csrf` 를 `session.data` 에서 그대로 유도해도 등식이 선다.
 */
export function useSessionCsrf(): {
  readonly signedIn: boolean | null;
  readonly csrf: SessionCsrfState;
} {
  const session = useQuery({
    queryKey: ['session'],
    queryFn: async (): Promise<SessionResponse | null> => {
      const read = await readSession();
      rememberCsrf(read === null ? null : read.csrf);
      return read;
    },
  });

  if (session.data === undefined) {
    // 실패로 끝난 조회는 **기다려도 열리지 않는다** — `pending` 에 두면 그 절이 조용히 영영
    // 잠긴다(D-4).
    return { signedIn: null, csrf: session.isError ? 'unavailable' : 'pending' };
  }
  // 세션이 없으면 **값을 기억하지 않았다**(fail-closed) — 그래서 `ready` 도 아니다.
  return { signedIn: session.data !== null, csrf: session.data === null ? 'unavailable' : 'ready' };
}
