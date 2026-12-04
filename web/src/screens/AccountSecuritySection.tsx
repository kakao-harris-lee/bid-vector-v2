import { useState } from 'react';
import { useNavigate } from 'react-router';

import { revokeAllSessions } from '../api/queries';
import { Button } from '../components/Button';
import { WriteFailureFace } from '../components/WriteFailure';
import { endSessionLocally } from '../session/endSession';

/**
 * 계정 보안 절(M17/17E) — 이 slice 가 여는 것은 **전체 세션 종료** 하나다. 비밀번호 변경과
 * 탈퇴는 서버 쪽 새 열·권한을 기다린다(계약 걸음 절).
 *
 * **두 걸음으로 누르게 한다.** 현재 세션까지 끊기므로(계약 D-17E-9) 한 번 누름으로 끝내면 「다른
 * 기기를 정리하려다 자기가 쫓겨나는」 일이 생긴다. 재확인은 화면의 일이고 **방어가 아니다** —
 * 서버는 세션과 CSRF 만 보고, 그것이 경계다.
 */
export function AccountSecuritySection() {
  const navigate = useNavigate();
  const [asking, setAsking] = useState(false);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  async function run(): Promise<void> {
    setRunning(true);
    setFailure(null);
    try {
      await revokeAllSessions();
    } catch (error) {
      // **삼키지 않는다** — 끊기지 않았는데 끊긴 것처럼 보이면 살아 있는 세션을 남긴 채 떠난다.
      // 실패하면 자리를 옮기지도, 기억한 값을 버리지도 않는다(`AppShell` 의 로그아웃과 같은 규율).
      setFailure(error);
      return;
    } finally {
      setRunning(false);
    }
    await endSessionLocally((to) => navigate(to));
  }

  return (
    <section data-testid="settings-account-security" className="flex flex-col gap-2">
      <h3 className="text-base font-semibold">계정 보안</h3>
      <div className="rounded-md border border-line p-3">
        <p className="text-sm">모든 기기에서 로그아웃</p>
        <p className="mt-1 text-xs text-ink-soft">
          이 계정의 모든 세션이 끊깁니다 — <strong>지금 쓰는 기기도 포함</strong>입니다. 끝나면 로그인 화면으로
          돌아갑니다.
        </p>
        {failure === null ? null : (
          <div className="mt-3">
            <WriteFailureFace what="모든 기기에서 로그아웃하지" error={failure} onRetry={() => void run()} />
          </div>
        )}
        {asking ? (
          <div className="mt-3 flex flex-wrap items-center gap-2">
            <p className="text-xs">지금 쓰는 기기까지 끊고 로그인 화면으로 돌아갑니다. 계속하시겠습니까?</p>
            <Button tone="danger" onClick={() => void run()} disabled={running} testId="revoke-all-confirm">
              모두 로그아웃
            </Button>
            <Button tone="secondary" onClick={() => setAsking(false)} disabled={running} testId="revoke-all-cancel">
              그만두기
            </Button>
          </div>
        ) : (
          <div className="mt-3">
            <Button tone="secondary" onClick={() => setAsking(true)} testId="revoke-all">
              모든 기기에서 로그아웃
            </Button>
          </div>
        )}
      </div>
    </section>
  );
}
