import { useState } from 'react';
import { useNavigate } from 'react-router';

import { changePassphrase, requestWithdrawal, revokeAllSessions } from '../api/queries';
import { Button } from '../components/Button';
import { WriteFailureFace } from '../components/WriteFailure';
import { endSessionLocally, type SessionEndReason } from '../session/endSession';
import type { SessionCsrfState } from '../session/useSessionCsrf';

/**
 * 계정 보안 절(M17/17E) — 전체 세션 종료 · 비밀번호 변경 · 탈퇴 셋.
 *
 * **셋 다 끝나면 로그인 화면으로 돌아간다.** 셋 다 그 계정의 세션을 전부 끊기 때문이고, 그
 * 뒤처리는 로그아웃과 **같은 한 자리**를 쓴다(`endSessionLocally`).
 *
 * **두 걸음으로 누르게 한다.** 현재 세션까지 끊기므로(계약 D-17E-9) 한 번 누름으로 끝내면 「다른
 * 기기를 정리하려다 자기가 쫓겨나는」 일이 생긴다.
 *
 * **화면의 확인은 방어가 아니다.** 자격을 바꾸는 둘(변경·탈퇴)은 **서버가** 현재 비밀번호를
 * 요구한다 — 세션을 훔친 쪽은 이 화면을 지나지 않기 때문이다. 여기 입력 칸이 있는 이유도
 * 그것이지 확인 절차 때문이 아니다.
 *
 * **CSRF 값을 쥐기 전에는 셋 다 잠근다**(M17/17e-csrf-ready). 그 값은 메모리에만 있어
 * 새로고침하면 사라지고 `GET /api/session` 이 다시 준다 — 응답보다 먼저 눌린 쓰기는 헤더 없이
 * 나가 서버가 401 로 답한다. 잠그는 자리는 **하나**(D-3): 조작마다 조건을 달면 이 절에 조작이
 * 더해지는 날 그 조건을 잊는다. `<fieldset disabled>` 가 자손 전부를 덮고,
 * `display: contents` 라 상자가 레이아웃에 끼지 않는다(기본 테두리·여백·`min-width` 도 함께
 * 사라진다).
 */
export function AccountSecuritySection({ csrf }: { readonly csrf: SessionCsrfState }) {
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
    await endLocally('revoked-all');
  }

  /**
   * 셋이 함께 쓰는 뒤처리 — 사본을 두면 한쪽만 고쳐지는 날이 온다.
   *
   * **사유를 함께 보낸다**: 셋 다 현재 세션을 끊으므로 사용자는 로그인 자리에서 「왜 쫓겨났나」를
   * 묻게 된다. 말하지 않으면 그 자리가 결함처럼 보인다(계약 D-17E-17 의 대가를 화면이 갚는 자리).
   */
  async function endLocally(reason: SessionEndReason): Promise<void> {
    await endSessionLocally((to, options) => navigate(to, options), reason);
  }

  /**
   * 그만두기는 **확인 단계를 통째로 버린다**(cr r2 LOW — 탈퇴 블록과 **같은 꼴**이다). 앞 판은
   * `asking` 만 내려, 실패 얼굴이 카드에 남고 그 「다시 시도」가 확인 단계를 거치지 않은 채 전체
   * 세션 종료를 실행했다. 되돌릴 수 없는 조작은 아니지만, 두 걸음을 둔 이유(「다른 기기를
   * 정리하려다 자기가 쫓겨나는」)가 반만 선다.
   */
  function stopAsking(): void {
    setAsking(false);
    setFailure(null);
  }

  return (
    <section data-testid="settings-account-security" className="flex flex-col gap-2">
      <h3 className="text-base font-semibold">계정 보안</h3>
      {csrf === 'pending' ? (
        <p data-testid="account-security-waiting" role="status" className="text-xs text-ink-soft">
          세션을 확인하는 동안 잠가 둡니다 — 확인되면 열립니다.
        </p>
      ) : null}
      {/* **조용히 영영 잠기지 않는다**(D-4) — 기다려도 열리지 않는 자리는 그 사실을 말한다. */}
      {csrf === 'unavailable' ? (
        <p data-testid="account-security-unavailable" role="alert" className="text-xs text-bad-ink">
          세션 상태를 읽지 못해 계정 보안 조작을 열지 못했습니다. 새로고침한 뒤 다시 시도해 주세요.
        </p>
      ) : null}
      <fieldset disabled={csrf !== 'ready'} className="contents">
        <div className="rounded-md border border-line p-3">
          <p className="text-sm">모든 기기에서 로그아웃</p>
          <p className="mt-1 text-xs text-ink-soft">
            이 계정의 모든 세션이 끊깁니다 — <strong>지금 쓰는 기기도 포함</strong>입니다. 끝나면 로그인 화면으로
            돌아갑니다.
          </p>
          {asking ? (
            <div className="mt-3 flex flex-wrap items-center gap-2">
              <p className="text-xs">지금 쓰는 기기까지 끊고 로그인 화면으로 돌아갑니다. 계속하시겠습니까?</p>
              {/* 실패 얼굴도 **확인 단계 안**이다 — 밖에 두면 취소한 뒤에도 재시도가 남는다. */}
              {failure === null ? null : (
                <div className="w-full">
                  <WriteFailureFace what="모든 기기에서 로그아웃하지" error={failure} onRetry={() => void run()} />
                </div>
              )}
              {/*
                어조는 **`emphasis`** 다(M18/18R-3 · 계약 D-9) — 전체 세션 종료는 **되돌릴 수
                있다**(다시 로그인하면 된다). 두 걸음을 둔 까닭은 위 `stopAsking` 의 KDoc 이 적는
                대로 「다른 기기를 정리하려다 자기가 쫓겨나는」 오조작이고, 되돌림의 부재가 아니다.
                위험 색은 되돌릴 수 없는 행동을 실제로 일으키는 버튼이 입는다(이 카드에서는 탈퇴).
              */}
              <Button tone="emphasis" onClick={() => void run()} disabled={running} testId="revoke-all-confirm">
                모두 로그아웃
              </Button>
              <Button tone="secondary" onClick={stopAsking} disabled={running} testId="revoke-all-cancel">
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
        <PassphraseChangeBlock onDone={endLocally} />
        <WithdrawalBlock onDone={endLocally} />
      </fieldset>
    </section>
  );
}

/**
 * 자격을 바꾸는 두 블록이 쓰는 입력 한 칸 — 꼴이 갈리지 않게 한 자리에 둔다.
 *
 * `autoComplete` 는 **부르는 쪽이 정한다**(cr r1 LOW). 같은 칸이 「현재 비밀번호」로도 「새
 * 비밀번호」로도 쓰이므로 한 값으로 못박으면 브라우저가 새 값을 현재 값으로 저장하거나 두 칸을
 * 같은 값으로 채운다.
 */
function SecretField({
  label,
  value,
  onChange,
  testId,
  autoComplete,
}: {
  label: string;
  value: string;
  onChange: (next: string) => void;
  testId: string;
  autoComplete: 'current-password' | 'new-password';
}) {
  return (
    <label className="mt-2 flex flex-col gap-1 text-xs">
      {label}
      {/* `disabled:` 변형은 `:disabled` 가상 클래스라 **조상 `fieldset` 의 잠금에도 걸린다** —
          공유 `Button` 과 같은 쌍을 둬, 잠긴 동안 한 상자 안에서 얼굴이 갈리지 않게 한다. */}
      <input
        type="password"
        autoComplete={autoComplete}
        className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm disabled:cursor-not-allowed disabled:opacity-50"
        value={value}
        onChange={(event) => onChange(event.target.value)}
        data-testid={testId}
      />
    </label>
  );
}

/**
 * 비밀번호 변경 — 성공하면 **다시 로그인해야 한다**(계약 D-17E-17). 그 사실을 누르기 전에 적는다:
 * 적지 않으면 「바꿨더니 쫓겨났다」가 결함으로 읽힌다.
 */
function PassphraseChangeBlock({ onDone }: { onDone: (reason: SessionEndReason) => Promise<void> }) {
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [again, setAgain] = useState('');
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  // **확인 값이 같을 때만 보낸다**(cr r1 MEDIUM). 성공하면 모든 세션이 끊기는데(D-17E-17) 이
  // slice 는 비밀번호 찾기를 짓지 않았으므로(D-17E-7), 오타 하나가 곧 로그인 수단 상실이다.
  // 서버 쪽 변경은 필요 없다 — 계약도 OpenAPI 도 그대로다.
  const mismatched = again !== '' && again !== next;
  const ready = current !== '' && next !== '' && next === again;

  async function run(): Promise<void> {
    setRunning(true);
    setFailure(null);
    try {
      await changePassphrase(current, next);
    } catch (error) {
      setFailure(error);
      return;
    } finally {
      setRunning(false);
    }
    await onDone('passphrase-changed');
  }

  return (
    <div className="rounded-md border border-line p-3" data-testid="passphrase-change">
      <p className="text-sm">비밀번호 변경</p>
      <p className="mt-1 text-xs text-ink-soft">
        바꾸면 <strong>모든 기기의 로그인이 끊기고</strong> 새 비밀번호로 다시 로그인해야 합니다.
      </p>
      <SecretField
        label="현재 비밀번호"
        value={current}
        onChange={setCurrent}
        testId="passphrase-current"
        autoComplete="current-password"
      />
      <SecretField
        label="새 비밀번호"
        value={next}
        onChange={setNext}
        testId="passphrase-new"
        autoComplete="new-password"
      />
      <SecretField
        label="새 비밀번호 확인"
        value={again}
        onChange={setAgain}
        testId="passphrase-again"
        autoComplete="new-password"
      />
      {mismatched ? (
        <p className="mt-2 text-xs text-bad-ink" data-testid="passphrase-mismatch">
          새 비밀번호가 서로 다릅니다.
        </p>
      ) : null}
      {failure === null ? null : (
        <div className="mt-3">
          <WriteFailureFace what="비밀번호를 바꾸지" error={failure} onRetry={() => void run()} />
        </div>
      )}
      <div className="mt-3">
        <Button
          tone="secondary"
          onClick={() => void run()}
          disabled={running || !ready}
          testId="passphrase-change-submit"
        >
          비밀번호 바꾸기
        </Button>
      </div>
    </div>
  );
}

/**
 * 탈퇴 — **되돌릴 수 없다.** 두 걸음으로 두고, 창(하루)과 재가입 조건을 누르기 전에 적는다
 * (계약 D-17E-10: 같은 아이디의 재가입은 파기 뒤에 열린다).
 */
function WithdrawalBlock({ onDone }: { onDone: (reason: SessionEndReason) => Promise<void> }) {
  const [asking, setAsking] = useState(false);
  const [passphrase, setPassphrase] = useState('');
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  async function run(): Promise<void> {
    setRunning(true);
    setFailure(null);
    try {
      await requestWithdrawal(passphrase);
    } catch (error) {
      setFailure(error);
      return;
    } finally {
      setRunning(false);
    }
    await onDone('withdrawn');
  }

  /**
   * 그만두기는 **확인 단계를 통째로 버린다**(cr r1 MEDIUM · Codex r1 medium). 앞 판은 `asking` 만
   * 내려, 입력한 비밀번호와 실패 얼굴이 확인 영역 **밖에** 남았다 — 일시 장애가 풀린 뒤 그 「다시
   * 시도」를 누르면 사용자가 취소한 탈퇴가 확인 화면을 다시 거치지 않고 실행된다.
   */
  function stopAsking(): void {
    setAsking(false);
    setPassphrase('');
    setFailure(null);
  }

  return (
    <div className="rounded-md border border-line p-3" data-testid="withdrawal">
      <p className="text-sm">탈퇴</p>
      <p className="mt-1 text-xs text-ink-soft">
        계정을 닫습니다. <strong>되돌릴 수 없고</strong> 입찰 기록을 포함한 이 계정의 자료는 탈퇴 24시간이
        지난 뒤 다음 파기 작업에서 삭제됩니다. 같은 아이디로 다시 가입하는 것은 파기가 끝난 뒤에 됩니다.
      </p>
      {asking ? (
        <>
          <SecretField
            label="현재 비밀번호"
            value={passphrase}
            onChange={setPassphrase}
            testId="withdrawal-passphrase"
            autoComplete="current-password"
          />
          {/* 실패 얼굴도 **확인 단계 안**이다 — 밖에 두면 취소한 뒤에도 재시도가 남는다. */}
          {failure === null ? null : (
            <div className="mt-3">
              <WriteFailureFace what="탈퇴하지" error={failure} onRetry={() => void run()} />
            </div>
          )}
          <div className="mt-3 flex flex-wrap items-center gap-2">
            <Button
              tone="danger"
              onClick={() => void run()}
              disabled={running || passphrase === ''}
              testId="withdrawal-confirm"
            >
              탈퇴하기
            </Button>
            <Button tone="secondary" onClick={stopAsking} disabled={running} testId="withdrawal-cancel">
              그만두기
            </Button>
          </div>
        </>
      ) : (
        <div className="mt-3">
          <Button tone="secondary" onClick={() => setAsking(true)} testId="withdrawal-start">
            탈퇴하기
          </Button>
        </div>
      )}
    </div>
  );
}
