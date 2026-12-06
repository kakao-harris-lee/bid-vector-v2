import { useQuery } from '@tanstack/react-query';

import { isUnauthorized } from '../api/apiError';
import { rememberCsrf } from '../api/client';
import { readSession, type SessionResponse } from '../api/queries';

/**
 * 「지금 쓰기를 보낼 수 있는가」 — **세 갈래**다(M17/17e-csrf-ready D-2·D-4).
 *
 * · `pending` — 조회가 아직 끝나지 않았다. 값이 없을 뿐이고 곧 생길 수 있다.
 * · `ready` — 값을 **기억한 뒤**다. **조회가 캐시에 닿는 길에서는** 이 값인 렌더에서
 *   `hasCsrf()` 가 거짓일 수 없다(그 범위의 예외는 scope.md 「계약 갱신」이 든다 — 세션을
 *   끝내는 뒤처리가 값을 먼저 버리고 캐시를 나중에 비우는 찰나다).
 * · `unavailable` — 세션이 없거나 조회가 실패로 끝났다. 기다려도 열리지 않는다.
 *
 * `pending` 과 `unavailable` 을 한 값으로 접지 않는 이유는 화면이 둘을 **다른 얼굴**로 내야
 * 하기 때문이다 — 접으면 「잠깐 기다리는 중」과 「영영 안 열림」이 같은 침묵이 된다.
 */
export type SessionCsrfState = 'pending' | 'ready' | 'unavailable';

const SESSION_QUERY_KEY = ['session'] as const;

/**
 * 쓰기를 하는 화면이 **새로고침 뒤에도 CSRF 값을 쥐게** 한다(M7/7E-1 — 7A 가 알려진 제한으로
 * 남긴 cr r2 L-1).
 *
 * CSRF 값은 메모리에만 있어 새로고침하면 사라진다. 서버는 `GET /api/session` 으로 쥔 쿠키에서
 * 그 값을 다시 유도해 주고 읽기는 CSRF 면제다.
 *
 * **「세션 없음」의 답은 브라우저에서 401 이다**(D-6). 그 경로는 서버의 무인증 허용 목록 밖이라
 * 쿠키가 없거나 폐기된 요청을 인증 필터가 끊는다 — 컨트롤러의 404 는 운영자 자격 헤더로 인증을
 * 지난 경우뿐이고 화면은 그 헤더를 보내지 않는다. 그 401 을 **오류로 둔 채 여기서 유도한다**:
 * 성공 `null` 로 바꾸면 그 답이 캐시에 **data 로** 남고, 로그인 자리는 캐시를 비우지 않으므로
 * 방금 로그인한 사람의 다음 화면이 그 묵은 답을 먼저 본다(실측으로 그 얼굴이 섰다). data 없는
 * 오류는 다시 걸리는 순간 `pending` 으로 돌아가므로 그 자리가 생기지 않는다.
 *
 * 세션이 없으면 **값을 기억하지 않는다**(fail-closed — 서버가 쓰기를 거부한다). 401 에서는 조회
 * 함수가 기억에 닿기 전에 던지므로 **메모리를 건드리지 않는다**: 쥔 값을 그 답으로 지우는 것은
 * 이 훅의 일이 아니고(세션을 끝내는 뒤처리가 그 자리다), 값이 남아도 그 쓰기는 서버가 거부한다.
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
    queryKey: SESSION_QUERY_KEY,
    queryFn: async ({ client }): Promise<SessionResponse | null> => {
      const cache = client.getQueryCache();
      const mine = cache.find({ queryKey: SESSION_QUERY_KEY, exact: true });
      const read = await readSession();
      if (mine === undefined || cache.find({ queryKey: SESSION_QUERY_KEY, exact: true }) !== mine) {
        // **버려진 조회의 늦은 응답은 기억하지 않는다**(D-7). 세션을 끝내는 뒤처리가 캐시를
        // 비우고 나면 이 조회의 항목은 사라진다 — 그 뒤에 닿은 응답이 기억까지 하면 그 사이에
        // 새로 로그인한 사람이 쥔 값을 지우거나 옛 값으로 덮는다. 캐시는 그 기억을 막지
        // 못하므로(기억이 캐시 반영보다 앞선다) 이 자리가 막는다.
        //
        // 항목의 **동일성**으로 본다 — 관찰자가 남아 다음 조회가 새 항목을 세우는 판에서는
        // 「있는가」만 보면 지나간다.
        return read;
      }
      rememberCsrf(read === null ? null : read.csrf);
      return read;
    },
  });

  if (session.data === undefined) {
    if (!session.isError) {
      return { signedIn: null, csrf: 'pending' };
    }
    // 실패로 끝난 조회는 **기다려도 열리지 않는다** — `pending` 에 두면 그 절이 조용히 영영
    // 잠긴다(D-4). 그 가운데 401 만 「세션 없음」이고(D-6), 나머지는 「읽지 못했다」다.
    return { signedIn: isUnauthorized(session.error) ? false : null, csrf: 'unavailable' };
  }
  // 세션이 없으면 **값을 기억하지 않았다**(fail-closed) — 그래서 `ready` 도 아니다.
  return { signedIn: session.data !== null, csrf: session.data === null ? 'unavailable' : 'ready' };
}
