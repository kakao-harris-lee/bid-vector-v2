import { rememberCsrf } from '../api/client';
import { queryClient } from '../queryClient';

/** 로그인 자리 — 세션이 끝난 뒤 돌아가는 유일한 경로다. */
export const LOGIN_PATH = '/login';

/**
 * 세션이 끝난 뒤의 **클라이언트 정리 한 자리**(M17/17E).
 *
 * 왜 한 자리인가: 세션을 끝내는 자리가 둘이 됐다 — 셸의 로그아웃과 설정의 **전체 세션 종료**다
 * (후자는 현재 세션도 끊는다, 계약 D-17E-9). 정리를 양쪽에 적으면 한쪽만 고쳐지는 날이 오고,
 * 그때 남는 것은 **앞 사람의 서버 상태를 든 캐시**다. 그 사고의 모양은 이 함수가 품은 두 주석이
 * 이미 말한다(순서와 `finally`) — 사본이 그 둘을 함께 옮기지 못한다.
 *
 * 순서가 정해져 있다: ⓐ 기억한 CSRF 를 버린다 ⓑ 로그인 자리로 옮긴다 ⓒ **어떤 경우에도** 캐시를
 * 비운다.
 */
export async function endSessionLocally(navigate: (to: string) => Promise<void> | void): Promise<void> {
  rememberCsrf(null);
  try {
    // **이동 뒤에** 비운다. 비우기가 먼저면 아직 로그인 자리가 아닌 찰나에 배지 질의가 한 번 더
    // 나가 세션 없는 401 을 받는다.
    await navigate(LOGIN_PATH);
  } finally {
    // 그래도 **어떤 경우에도** 비운다 — 이동이 거부돼도 앞 사람의 서버 상태가 다음 화면에 남지
    // 않는다. 캐시는 계정의 것이다.
    queryClient.clear();
  }
}
