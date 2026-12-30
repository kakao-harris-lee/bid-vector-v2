import { expect, test, type Page } from '@playwright/test';

import { shippedAddresses } from '../railMeasure';

import { JOURNEY_SCREENS } from './screens';
import { signIn } from './shared';

/**
 * **시작하기 배너가 서는 화면의 집합**(M18/18R-4 · 계약 D-4 · E-3).
 *
 * 화면 안에서의 차례는 화면마다의 단위 test 가 들고, 여기서 재는 것은 **어느 화면에 서는가**다.
 * 그것을 등식으로 두는 까닭은 하한(`>= 4`)으로 두면 다섯째 화면에 샌 배너를 아무도 보지 못하고,
 * 포함으로 두면 한 화면에서 사라진 배너가 초록으로 지나기 때문이다.
 *
 * **기대는 자리 표에서 온다**(손 목록이 아니다): 주 탭에 서는 자리가 그 표의 `nav` 칸이고, 주 탭이
 * 하나 늘면 그 화면이 배너를 받을 때까지 이 등식이 붉다. 모집단은 **셸이 그리는 주소 전부**이고
 * 자리 표 밖의 둘(로그인 · 없는 주소)도 돈다 — 배너는 세션 밖에서도 서지 않아야 한다.
 *
 * **가입 화면은 모집단 밖이다**(계약 E-4). 그 라우트의 경로가 상수라 자리 표를 AST 로 읽는 술어가
 * 주소를 내지 못하고, 그 자리를 들이면 같은 술어를 쓰는 전수 넷(화면 표 · 쓰기 도달 · 레일 · 터치)이
 * 모두 가입 화면을 재게 된다. 그 자리의 방어는 논증이다 — 셸이 자리 표에서만 링크를 만들고
 * 배너는 화면이 그리므로, 자리 표 밖의 화면이 배너를 그리려면 그 화면 파일이 그것을 수입해야 한다.
 */

/** 그 자리가 **섰다**는 표지 — 여정 화면 표가 자리마다 적어 둔 값이다(여기서 이름 규약을 짓지 않는다). */
function readyMarkerOf(slotId: string): string {
  const row = JOURNEY_SCREENS.find((one) => one.slotId === slotId);
  // 짝이 없으면 **미측정**이다 — 임의의 표지로 갈음하면 「서지 않았다」와 「배너가 없다」가 같은 값이 된다.
  expect(row, `여정 화면 표에 ${slotId} 가 없다 — 자리 표와 짝이 맞지 않는다`).toBeDefined();
  return row!.ready;
}

/** 그 자리에 **들어가는** 주소 — 상태를 가진 주소는 여정 화면 표가 든다(모집단은 자리 표가 든다). */
function addressOf(slotId: string): string {
  const row = JOURNEY_SCREENS.find((one) => one.slotId === slotId);
  return row!.path;
}

async function standAt(page: Page, slotId: string): Promise<void> {
  await page.goto(addressOf(slotId));
  await expect(page.getByTestId(readyMarkerOf(slotId)), `${slotId}: 화면이 서지 않았다`).toBeVisible();
}

test('배너가 서는 화면의 집합 == 자리 표에서 주 탭인 자리', async ({ page }) => {
  await signIn(page);

  /*
    **전제: 이 계정에 미완이 있다.** 미완이 0 이면 배너는 어디에도 서지 않고, 그때 이 등식은
    「빈 집합끼리 같다」가 아니라 **기대가 비지 않은 채 관측만 비어** 붉는다 — 그래도 붉은 까닭이
    「배너가 사라졌다」로 읽히면 안 되므로 그 사실을 먼저 말한다. 이 spec 은 계정을 **바꾸지
    않는다**(읽기 하나뿐이다) — 전건의 차례에서 이 자리보다 앞서 도는 spec 가운데 미완을 0 으로
    만드는 것은 없다(마법사를 끝까지 걷는 여정은 `onboarding.spec.ts` 이고 파일 이름순으로 뒤다).
  */
  const checklist = await page.request.get('/api/onboarding-checklist');
  expect(checklist.status(), '체크리스트 조회').toBe(200);
  const { pending } = (await checklist.json()) as { readonly pending: readonly string[] };
  expect(
    pending.length,
    '이 spec 의 전제가 깨졌다 — 계정의 미완이 0 이라 배너가 설 자리가 없다(앞 여정이 마법사를 끝냈는가)',
  ).toBeGreaterThan(0);

  const slots = shippedAddresses();
  // 모집단과 여정 화면 표가 **같은 자리를 안다** — 짝이 안 맞으면 아래 루프가 엉뚱한 주소를 돈다.
  expect(
    [...slots].map((one) => one.id).sort(),
    '자리 표와 여정 화면 표의 자리 집합',
  ).toStrictEqual([...JOURNEY_SCREENS].map((one) => one.slotId).sort());

  const expected = slots.filter((one) => one.nav === 'primary').map((one) => one.id);
  // **기대가 비면 등식이 공허하다** — 자리 표를 못 읽었거나 `nav` 가 사라진 날이 그 자리다.
  expect(expected.length, '주 탭인 자리가 하나도 없다').toBeGreaterThan(1);

  const stood: string[] = [];
  for (const { id, nav } of slots) {
    await standAt(page, id);
    if (nav === 'primary') {
      /*
        **기다림이 판정이다**: 배너는 체크리스트 응답이 닿아야 그려지므로, 화면이 섰다는 것만으로
        세면 「없다」가 응답 전의 참으로 읽힌다. 기대하는 자리에서는 **보일 때까지** 기다린다.
      */
      await expect(page.getByTestId(readyMarkerOf(id)).getByTestId('onboarding-banner')).toHaveCount(1);
      // **화면 안이다**: 셸이나 포털에 그리면 위 계수는 1 이어도 이 계수가 둘이 된다.
      await expect(page.getByTestId('onboarding-banner'), `${id}: 화면 밖에도 배너가 있다`).toHaveCount(1);
      stood.push(id);
      continue;
    }
    /*
      기대하지 않는 자리에는 **기다릴 응답이 없다**(세션 밖 화면에는 그 읽기가 나가지도 않는다).
      그래서 화면이 서고 **네트워크가 잦아든 뒤** 한 번 센다 — 여정의 기존 관례와 같은 꼴이다.
    */
    await page.waitForLoadState('networkidle');
    await expect(page.getByTestId('onboarding-banner'), `${id}: 배너가 설 자리가 아니다`).toHaveCount(0);
  }

  expect(stood.sort(), '배너가 선 화면의 집합').toStrictEqual([...expected].sort());
});
