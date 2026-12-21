import { expect, test, type Locator, type Page } from '@playwright/test';

import { NOTICE_STATUS_LABEL, ensureInBidBox, isBidBoxListResponse, search, signIn, type BidCaseRow } from './shared';

/**
 * **담은 건이 그 공고의 새 차수와 취소를 말한다**(M19/19C D-6).
 *
 * 브라우저에서만 설 수 있는 것을 든다: 「옛 차수를 담는 길이 **실제로 서는가**」와 「카드가 낸
 * 링크가 **새 차수의 워크시트를 여는가**」다. 둘 다 수집이 같은 번호로 차수 둘을 세워야 성립하고
 * (vitest 는 응답을 짓는다), 링크가 여는 화면은 라우터가 정한다.
 *
 * **자기 공고 둘을 쓴다**(`SYN-19C-ROUNDS` · `SYN-19C-CANCELLED`) — 다른 여정의 공고는 전부 차수
 * 하나뿐이고, 남의 공고를 담으면 그 여정이 자기 출발 상태를 잃는다.
 *
 * 단언의 규율은 이 레인의 것 그대로다: **DOM 에서 읽은 값을 같은 실행의 API 응답과 대조한다.**
 *
 * **전역에 남기는 것을 0 으로** 끝낸다 — 담은 건 둘을 입찰함에서 빼고 끝낸다(뺀 건은 여력의
 * 진행 중 수를 차지하지 않는다 — `case-removal.spec.ts` 가 같은 판단에 닿았다).
 */
const ROUNDS_NOTICE = 'SYN-19C-ROUNDS';
const OLD_ROUND = '000';
const NEW_ROUND = '001';
const CANCELLED_NOTICE = 'SYN-19C-CANCELLED';

/** 제안·검색 화면으로 — **셸의 자리 표가 만든 링크**로 간다(주소를 손으로 적지 않는다). */
async function openNotices(page: Page): Promise<void> {
  const toNotices = page.getByRole('navigation', { name: '화면' }).getByRole('link', { name: '오늘', exact: true });
  await expect(toNotices, '탐색 링크가 하나로 풀리지 않는다 — 라벨 문면이 바뀌었는지 보라').toHaveCount(1);
  await toNotices.click();
  await expect(page.getByTestId('screen-home')).toBeVisible();
}

/** 입찰함으로 가서 **그 응답**을 받는다. */
async function openBidBox(page: Page): Promise<readonly BidCaseRow[]> {
  const toBidBox = page.getByRole('navigation', { name: '화면' }).getByRole('link', { name: /입찰함/u });
  await expect(toBidBox, '탐색 링크가 하나로 풀리지 않는다 — 라벨 문면이 바뀌었는지 보라').toHaveCount(1);
  const listed = page.waitForResponse(isBidBoxListResponse);
  await toBidBox.click();
  await expect(page.getByTestId('screen-bid-box')).toBeVisible();
  return (await (await listed).json()) as BidCaseRow[];
}

/** 그 카드에서 담고 **그 응답**을 받는다. */
async function addFrom(page: Page, card: Locator): Promise<BidCaseRow> {
  const sent = page.waitForResponse((one) => one.url().endsWith('/api/bid-cases') && one.request().method() === 'POST');
  const added = await ensureInBidBox(page, card);
  expect(added, '카드가 담기를 보이지 않았다 — 이미 입찰함에 있다').toBe(true);
  const response = await sent;

  expect(response.status(), '담기가 200·201 이 아니다').toBeLessThan(300);
  return (await response.json()) as BidCaseRow;
}

/**
 * 건 목록을 같은 세션으로 **직접** 읽는다(M19 후속 — W-4).
 *
 * **화면이 낸 응답을 가로채지 않는다.** 앞 판의 [openBidBox] 는 `/api/bid-cases?` 를 담은 GET 을
 * 모두 받아 워크시트가 함께 내는 **뺀 건 목록**을 집었고, 실측에서 그 응답(1 행)이 잡혀 수 등식이
 * `-1` 을 기대했다. 그 포착은 이제 `isBidBoxListResponse` 로 갈래를 가리지만(M19 후속 — 계약 D-1),
 * **수를 세는 자리는 여전히 질의를 스스로 짓는다** — 어느 응답이 먼저 오느냐에 수가 걸리지 않는
 * 쪽이 더 좁다. 상태도 함께 본다: 200 이 아니면 아래 단언들이 빈 몸으로 참이 된다.
 */
async function bidCasesWhere(page: Page, where: { readonly state?: string }): Promise<readonly BidCaseRow[]> {
  const response = await page.request.get('/api/bid-cases', { params: { kind: 'REAL', ...where } });

  expect(response.status(), `건 목록 읽기(${JSON.stringify(where)})가 200 이 아니다`).toBe(200);
  return (await response.json()) as readonly BidCaseRow[];
}

/** 입찰함 **안**의 건 — 상태를 고르지 않는 기본 읽기다. */
const realBidCases = (page: Page): Promise<readonly BidCaseRow[]> => bidCasesWhere(page, {});

/**
 * **뺀 건** — 입찰함 밖이라 기본 읽기에 서지 않고, 상태를 명시로 골라야 나온다. 상태 값은 화면이
 * 쓰는 것 그대로다(`src/api/queries.ts` 의 `listRemovedBidCases`).
 */
const removedBidCases = (page: Page): Promise<readonly BidCaseRow[]> =>
  bidCasesWhere(page, { state: 'REMOVED_FROM_BID_BOX' });

/** 입찰함 카드에서 빼서 전역 상태를 되돌린다 — 그 카드가 목록에서 사라지는 것까지 본다. */
async function removeFromBidBox(page: Page, caseId: number): Promise<void> {
  const sent = page.waitForResponse((one) => one.url().includes('/removal') && one.request().method() === 'POST');
  await page.getByTestId(`bid-case-${caseId}`).getByTestId(`exit-REMOVE_FROM_BID_BOX-${caseId}`).click();

  expect((await sent).status(), '빼기가 200 이 아니다').toBe(200);
  await expect(page.getByTestId(`bid-case-${caseId}`), '뺀 건이 목록에 남아 있다').toHaveCount(0);
}

test('여정 — 담은 건이 그 공고의 새 차수와 취소를 말한다', async ({ page }) => {
  await signIn(page);

  /*
    **시작 수를 걸음 ① 앞에서 쥔다**(M19 후속 r1 — cr M-1). 끝에서 재는 것은 「둘이 줄었다」가
    아니라 **「시작으로 돌아왔다」**다. 빼기 직전의 수만 기준으로 삼으면 담는 걸음이 건을 하나
    **더** 열어도 빼는 것이 둘인 한 등식이 초록이고, 남은 그 건이 공유 입찰함에 남아 뒤에 도는
    여정의 출발 상태를 흔든다 — 이 spec 머리말의 「전역에 남기는 것을 0 으로」가 바로 그 성질이다.
    선례 `case-removal.spec.ts` 가 재는 것도 그 복귀다.
  */
  const started = await realBidCases(page);

  /*
    ① **검색이 차수마다 카드를 낸다** — 옛 차수를 담는 길이 거기 있다. 제안 목록 쪽은 아니다:
    유효 차수 규칙(M18/18C)이 더 높은 차수가 있는 옛 차수를 제안에서 뺀다.

    카드의 표지는 **공고번호뿐**이라 차수 둘이 같은 표지로 선다(계약의 out_of_scope 「공고 검색의
    차수 중복」). 그래서 **그 차수의 워크시트로 가는 링크**로 옛 차수의 카드를 가린다 — 차례에
    기대면 마감 정렬이 바뀌는 날 조용히 다른 차수를 담는다.
  */
  const rows = await search(page, ROUNDS_NOTICE);
  const served = rows.filter((one) => one.noticeNumber === ROUNDS_NOTICE).map((one) => one.noticeRound);
  expect([...served].sort(), `검색이 ${ROUNDS_NOTICE} 의 차수 둘을 내지 않았다`).toStrictEqual([OLD_ROUND, NEW_ROUND]);

  const oldCard = page
    .getByTestId(`notice-card-${ROUNDS_NOTICE}`)
    .filter({ has: page.locator(`a[href="/notices/${ROUNDS_NOTICE}/${OLD_ROUND}"]`) });
  await expect(oldCard, '옛 차수의 카드가 하나로 풀리지 않는다').toHaveCount(1);

  const opened = await addFrom(page, oldCard);
  expect(opened.noticeRound, '담긴 것이 옛 차수가 아니다').toBe(OLD_ROUND);

  /* ② 입찰함 카드가 **새 차수를 말한다** — 비교는 서버가 했고 그 값이 응답에 실려 왔다. */
  const inBox = await openBidBox(page);
  expect(inBox.map((one) => one.caseId), '담은 건이 입찰함에 없다').toContain(opened.caseId);
  const card = page.getByTestId(`bid-case-${opened.caseId}`);
  const line = card.getByTestId(`higher-round-${opened.caseId}-text`);
  await expect(line, '옛 차수를 담았는데 카드가 새 차수를 말하지 않는다').toBeVisible();
  expect((await line.textContent()) ?? '', '새 차수 줄이 비었다').not.toBe('');

  /*
    ③ **그 링크가 새 차수의 워크시트를 연다** — 옛 차수로 돌아가면 지금 보던 그 공고를 다시 연다.
    열린 화면이 **새 차수의 것**인지는 그 화면이 보이는 식별 줄로 본다.
  */
  const link = card.getByTestId(`higher-round-${opened.caseId}-link`);
  await expect(link).toHaveAttribute('href', `/notices/${ROUNDS_NOTICE}/${NEW_ROUND}`);
  await link.click();
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
  const identity = (await page.getByTestId('worksheet-number').textContent()) ?? '';
  expect(identity, '열린 워크시트가 새 차수의 것이 아니다').toContain(NEW_ROUND);
  expect(identity, '열린 워크시트가 그 공고의 것이 아니다').toContain(ROUNDS_NOTICE);

  /*
    ④ **취소공고를 담는 길은 검색 카드가 아니라 워크시트다.**

    검색 목록은 상태로 거르지 않아 취소된 공고도 거기 선다. 그런데 **그 카드에는 다음 행동이
    없다** — 리디자인(M18/18R-2 사후 리뷰 M-23)이 취소 공고의 행동 노드를 비워 두었고 이 slice 는
    그 결정을 되돌리지 않는다. 그 자리의 주석이 「오늘 fixture 에 취소 공고가 없어 드러나지
    않는다」고 적어 둔 갈래를 이 여정이 처음 밟는다 — 그래서 **없다는 것을 단언**하고, 담는 길은
    그 카드의 제목이 가리키는 워크시트에서 연다(서버는 막지 않는다).

    기대 문면은 **응답이 준 상태**에서 표로 찾는다(spec 이 글자를 지어내지 않는다).
  */
  await openNotices(page);
  const cancelledRows = await search(page, CANCELLED_NOTICE);
  const cancelled = cancelledRows.find((one) => one.noticeNumber === CANCELLED_NOTICE);
  expect(cancelled, `검색이 ${CANCELLED_NOTICE} 를 내지 않았다`).toBeDefined();
  // **씨앗이 실제로 취소 상태를 낳았는가**(cr NIT) — `ntceKindNm` 이 수집에서 전이를 일으키지
  // 못하면 아래가 전부 「열림」인 공고를 재게 되고, 그래도 라벨 대조는 초록이다.
  expect(cancelled!.status, '씨앗의 취소공고가 취소 상태로 서지 않았다 — 수집이 그 키를 읽지 못했다').toBe(
    'Cancelled',
  );
  const expectedLabel = NOTICE_STATUS_LABEL[cancelled!.status];
  expect(expectedLabel, `${cancelled!.status}: 여정 라벨 표에 그 상태의 문면이 없다`).toBeDefined();

  const cancelledCard = page.getByTestId(`notice-card-${CANCELLED_NOTICE}`);
  await expect(cancelledCard.getByTestId('notice-status')).toHaveText(expectedLabel!);
  await expect(
    cancelledCard.getByRole('button', { name: /담기/u }),
    '취소 공고의 검색 카드에 담기가 섰다 — 18R-2 의 결정이 바뀌었다',
  ).toHaveCount(0);

  const opening = page.waitForResponse(
    (one) => one.url().endsWith('/api/bid-cases') && one.request().method() === 'POST',
  );
  await cancelledCard.getByTestId('notice-title').click();
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
  await page.getByTestId('worksheet-add-case').click();
  const cancelledCase = (await (await opening).json()) as BidCaseRow;
  expect(cancelledCase.noticeNumber, '담긴 것이 그 취소 공고가 아니다').toBe(CANCELLED_NOTICE);

  await openBidBox(page);
  const cancelledInBox = page.getByTestId(`bid-case-${cancelledCase.caseId}`);
  await expect(
    cancelledInBox.getByTestId(`notice-cancelled-${cancelledCase.caseId}`),
    '취소된 공고를 담았는데 카드가 그 사실을 말하지 않는다',
  ).toHaveText(expectedLabel!);
  // 그 공고에는 더 높은 차수가 없다 — 과잉으로 서지 않는 것도 함께 센다.
  await expect(cancelledInBox.getByTestId(`higher-round-${cancelledCase.caseId}-text`)).toHaveCount(0);

  /*
    ⑤ **전역 상태를 되돌린다** — 담은 건 둘을 빼고 끝낸다(여력의 진행 중 수에 0 을 남긴다).

    **서버의 지금 값을 같은 세션으로 직접 읽는다**(case-removal 의 타임라인과 같은 처방). 여기서
    화면을 다시 열어 그 응답을 가로채려 들면, 이미 서 있는 그 화면으로의 이동이 **요청을 만들지
    않아** 기다림이 영원하다 — 앞 실행이 그 자리에서 120 초를 기다리다 죽었다(실측).

    **「없다」 둘만으로는 공허하다**(M19 후속 — W-4): 그 읽기가 200 빈 배열이면 두 단언이 그대로
    참이다. 세 수를 **같은 질의**([realBidCases])로 재어 그 자리를 메운다 — 담은 것이 정확히 둘이고
    (`before == started + 2`) 끝에서 **시작으로 돌아왔다**(`cleared == started`). 여정은
    `workers: 1 · fullyParallel: false` 라 그 사이에 다른 여정이 이 수를 흔들지 않는다.

    **수 등식만으로는 아직 모자라다**(M19 후속 r1 — vr M-1). 입찰함이 **원래 비어 있으면**
    (이 spec 만 단독으로 돌리는 꼴) `started` 가 0 이라 끝 읽기가 빈 배열이어도 `0 == 0` 이 참이다 —
    빈 응답과 참인 답이 그 수에서 구별되지 않는다. 그래서 **비어 있으면 붉는 증인**을 끝에 둔다:
    뺀 두 건은 **뺀 건 질의에 있어야 한다**. 그 읽기가 무엇 때문이든 빈 배열이면 이 단언이 붉고,
    그 판정은 입찰함에 남의 건이 있든 없든 똑같이 선다.
  */
  const before = await realBidCases(page);
  expect(before.length, '이 여정이 연 건이 둘이 아니다 — 담는 걸음이 건을 더 열었다').toBe(started.length + 2);
  await removeFromBidBox(page, cancelledCase.caseId);
  await removeFromBidBox(page, opened.caseId);
  const cleared = await realBidCases(page);
  const left = cleared.map((one) => one.caseId);
  expect(left, '취소 공고의 건이 입찰함에 남았다').not.toContain(cancelledCase.caseId);
  expect(left, '옛 차수의 건이 입찰함에 남았다').not.toContain(opened.caseId);
  expect(cleared.length, '여정이 입찰함에 건을 남겼다 — 시작 수로 돌아오지 않았다').toBe(started.length);

  const removed = (await removedBidCases(page)).map((one) => one.caseId);
  expect(removed, '뺀 취소 공고의 건이 뺀 건 질의에 없다 — 빈 응답이면 여기서 붉는다').toContain(
    cancelledCase.caseId,
  );
  expect(removed, '뺀 옛 차수의 건이 뺀 건 질의에 없다 — 빈 응답이면 여기서 붉는다').toContain(opened.caseId);
});
