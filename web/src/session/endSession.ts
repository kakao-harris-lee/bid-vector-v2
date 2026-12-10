import { rememberCsrf } from '../api/client';
import { LOGIN_PATH } from '../paths';
import { queryClient } from '../queryClient';

/**
 * 로그인 자리 — 세션이 끝난 뒤 돌아가는 유일한 경로다. **사본을 두지 않는다**(cr r1 LOW).
 * 이 slice 는 `AppShell` 의 사본을 없앤 라운드였는데 여기에 새 사본을 만들었었다. `paths.ts` 는
 * 아무것도 import 하지 않으므로 그 파일이 경고하는 순환이 이 import 로 생기지 않는다.
 */
export { LOGIN_PATH };

/**
 * **왜 로그인 자리로 돌아왔는가**(M17/17E) — 닫힌 어휘다.
 *
 * 자유 문자열이 아니라 키인 이유는 둘이다: ⓐ 문면을 **화면이** 정한다(보내는 쪽이 아무 문장이나
 * 밀어 넣지 못한다) ⓑ 키가 늘면 아래 표와 그 등식 test 가 함께 움직인다.
 *
 * **모르는 키에 폴백을 두지 않는다** — `표[k] ?? k` 꼴이면 표에서 빠진 키가 「화면이 틀릴 때만」
 * 맞는 단언이 된다. 모르면 아무것도 말하지 않는 쪽이 옳다.
 */
export const SESSION_END_REASONS = {
  'signed-out': '로그아웃했습니다.',
  'revoked-all': '모든 기기에서 로그아웃했습니다. 다시 로그인해 주세요.',
  'passphrase-changed': '비밀번호를 바꿨습니다. 모든 기기의 로그인이 끊겼으니 새 비밀번호로 다시 로그인해 주세요.',
  withdrawn:
    '탈퇴했습니다. 이 계정의 자료는 탈퇴 24시간이 지난 뒤 다음 파기 작업에서 삭제됩니다. 같은 아이디로는 파기가 끝난 뒤에 다시 가입할 수 있습니다.',
} as const;

export type SessionEndReason = keyof typeof SESSION_END_REASONS;

/**
 * 이동 상태에 실린 값 → 보여 줄 문장. 모르는 값이면 `null`(아무것도 말하지 않는다).
 *
 * `in` 이 아니라 [Object.hasOwn] 이다(vr r1 F-7) — `in` 은 프로토타입 사슬도 보므로
 * `toString`·`constructor`·`hasOwnProperty`·`__proto__` 가 참이 되고, 그 다음 줄이 **문자열이 아닌
 * 값**을 돌려준다. 「모르는 키에 폴백 없음」의 구멍이고, 자기 키 판정으로 닫는다.
 */
export function sessionEndMessage(reason: unknown): string | null {
  if (typeof reason !== 'string' || !Object.hasOwn(SESSION_END_REASONS, reason)) {
    return null;
  }
  return SESSION_END_REASONS[reason as SessionEndReason];
}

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
 *
 * [reason] 은 이동 **상태**로 간다 — 질의 문자열이 아니다. 그 값은 주소창에 남지도, 공유 링크에
 * 실리지도 않고, 새로고침하면 사라진다(세션이 끝난 사유는 그 한 번의 이동에만 뜻이 있다).
 */
export async function endSessionLocally(
  navigate: (to: string, options?: { readonly state?: unknown }) => Promise<void> | void,
  reason: SessionEndReason,
): Promise<void> {
  rememberCsrf(null);
  try {
    // **이동 뒤에** 비운다. 비우기가 먼저면 아직 로그인 자리가 아닌 찰나에 배지 질의가 한 번 더
    // 나가 세션 없는 401 을 받는다.
    await navigate(LOGIN_PATH, { state: { ended: reason } });
  } finally {
    // 그래도 **어떤 경우에도** 비운다 — 이동이 거부돼도 앞 사람의 서버 상태가 다음 화면에 남지
    // 않는다. 캐시는 계정의 것이다.
    queryClient.clear();
  }
}
