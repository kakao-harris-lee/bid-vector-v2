import { expect, test, type Page } from '@playwright/test';

import { cancelEditSessionQuietly, expectNoHorizontalOverflow } from './journey/shared';

/**
 * **여정 도우미를 합성 입력으로 잰다**(M18 후속 묶음 · 계약 D-1 · D-5).
 *
 * 이 둘의 성질은 **여정이 지나지 않는 자리**에 있다 — 하나는 넘침이 음수인 판, 다른 하나는
 * 뒷정리의 실패 경로다. 그래서 여정을 아무리 돌려도 증인이 서지 않았고, 실제로 둘 다 바꿔치워도
 * 아무것도 붉지 않았다(실측). 재는 함수에 **값을 직접 먹이면** 몇 줄로 선다.
 *
 * 자리가 스모크 레인인 까닭: 브라우저도 하네스도 필요 없고(순수 함수와 가짜 요청 하나), 그
 * 레인은 등록부와 양방향 등식이라 **파일을 두면 실제로 돈다**. 같은 길의 선례가 터치 측정의
 * 합성 페이지 spec 이다.
 */

test('넘침 단언은 음수를 통과시키고 양수에서 던진다 (D-1)', () => {
  /*
    **비교가 `<= 0` 이어야 하는 까닭**: 이 값은 음수가 될 수 있다 — 스크롤바가 자리를 차지하면
    문서의 폭이 뷰포트보다 **좁게** 잡힌다. `=== 0` 으로 적으면 그 판에서 **거짓으로** 붉는다
    (그 지적이 이 묶음의 첫 항목이다).
  */
  expect(() => expectNoHorizontalOverflow(-3, '스크롤바가 자리를 차지한 판')).not.toThrow();
  expect(() => expectNoHorizontalOverflow(0, '딱 맞는 판')).not.toThrow();

  // **비공허** — 넘치는 값에서는 실제로 던진다(위 둘만 두면 늘 통과하는 함수도 지난다).
  expect(() => expectNoHorizontalOverflow(1, '1px 넘치는 판')).toThrow();
  expect(() => expectNoHorizontalOverflow(120, '많이 넘치는 판')).toThrow();
});

test('세션 치움은 요청이 던져도 다시 던지지 않는다 (D-5)', async () => {
  /*
    **치우다 던지지 않는다**: 이 호출이 실패하는 자리는 이미 무언가 잘못된 뒤다 — 거기서 던지면
    **원래 실패가 이 실패로 덮인다**(진단이 한 칸 밀린다).

    가짜는 **그 도우미가 실제로 쓰는 한 가지**(`page.request.post`)만 세운다 — 공유 타입을 넓히지
    않으려고 그 자리만 갖춘 객체를 쓴다.
  */
  let called = 0;
  let settled = false;
  const throwingPage = {
    request: {
      /*
        **다음 매크로태스크에 끝나고 거부한다**(M18 후속 묶음 · 계약 D-20).
        마이크로태스크로 세운 앞 판은 **기다림을 가르지 못했다**(실측): `await 도우미(…)` 가
        마이크로태스크 큐를 비우는 동안 그 계속이 **같은 드레인에서** 돌아, 도우미가 기다리지
        않아도 표지가 참이 됐다. 실제 요청은 네트워크를 지나므로 그 꼴이 아니다 — 가짜도
        **한 드레인으로는 닿지 못하는 자리**에 끝을 둬야 그 자리를 잰다.
      */
      post: () =>
        new Promise((_resolve, reject) => {
          called += 1;
          setTimeout(() => {
            settled = true;
            reject(new Error('연결이 끊겼다'));
          }, 0);
        }),
    },
  } as unknown as Page;

  await expect(
    cancelEditSessionQuietly(throwingPage, 'session-1', { 'X-Operator-Csrf': 'c' }, 'cmd-1'),
  ).resolves.toBeUndefined();

  // **비공허** — 삼키는 것이 「부르지 않는 것」이 아니다. 실제로 그 요청을 걸고 나서 삼킨다.
  expect(called, '치움이 요청을 걸지 않았다 — 삼킴이 아니라 생략이다').toBe(1);
  /*
    **기다렸는가**(계약 D-20). 「던지지 않는다」만으로는 모자랐다 — 기다림을 걷는 변이가 **살아
    남았다**(실측): 기다리지 않으면 그 거절은 아무도 받지 않는 거절이 되어 로그에만 남고 도우미는
    그 전에 조용히 돌아온다. 그래서 **돌아온 시점에 그 요청이 이미 끝나 있었는가**를 잰다.
  */
  expect(settled, '치움이 요청을 기다리지 않고 돌아왔다').toBe(true);
});
