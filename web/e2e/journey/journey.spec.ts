import { expect, test, type Page, type Request } from '@playwright/test';

import { assertNoPrivateValues } from './privateValues';
import { exitTargetsOf, measureInPage } from './touchMeasure';

import {
  ABSENT,
  AGENCY_LABEL,
  AMOUNT_BASIS_LABEL,
  AMOUNT_PROVENANCE_LABEL,
  assertOnlyAllowedOperations,
  CASE_STATE_LABEL,
  CASE_TAB_LABEL,
  CHECKPOINT_LABEL,
  EXIT_ACTION_LABEL,
  driveToRecorded,
  ensureInBidBox,
  expectedKstText,
  journeyContext,
  localDateTimeInput,
  NOTICE_STATUS_LABEL,
  readsAfterWrite,
  search,
  signIn,
  UNJUDGED_LABEL,
  watchRequests,
  type BidCaseRow,
  type NoticeRow,
  type PriceBody,
  type TimelineRow,
} from './shared';

/**
 * 여정 ②③ 의 e2e(D-7E-3) — **출하 app.jar · 버릴 Postgres · loopback fake KONEPS** 위에서
 * 돈다(API 목 0). 공고는 수집 경로로 들어왔고 화면은 V2 API 만 부른다.
 *
 * 단언의 규율: **DOM 에서 읽은 값을 같은 실행의 API 응답과 대조한다.** 기대값을 spec 에 적지
 * 않는다 — 적으면 「화면이 보이는 것」과 「서버가 준 것」이 갈려도 test 가 초록일 수 있다.
 * 그래서 `?? ''`·`?? 0` 같은 **폴백 기대값을 쓰지 않는다**(v M-2 · CR M-6): null 인 축은 화면의
 * 빈 자리 문면과 대조하고 두 갈래를 각각 단언한다.
 *
 * 각 여정은 **단독으로도 선다**(v M-1) — 앞 여정이 무엇을 담았는지에 기대지 않고, 기다림은
 * 전부 조건 대기다(`isVisible()` 즉시 검사를 쓰지 않는다).
 *
 * 하네스가 적어 준 실행 맥락은 **Playwright 산출물 밖**이다(D-7E-6).
 */

/** 손가락이 닿아야 하는 최소 변(§6.5) — 터치 타깃 게이트와 같은 수다. */
const MIN_TOUCH_PX = 44;

/**
 * 그 자리에 선 내려놓기의 **기대 이름** — 그려진 **표지**에서 종류를 읽어 이 레인의 표로 옮긴다
 * (M18/18E 화면 걸음 D-7).
 *
 * 앞 판은 이름의 배열을 손으로 적었다(`['나중에','건너뜀']`) — 종류가 느는 날 그 줄이 **조용히
 * 좁은 기대**가 된다(실측: 셋째가 서자 깊은 등식이 붉었다. 한 줄 더하면 다음에 또 같은 자리다).
 * 지금은 **화면이 그린 종류마다** 그 종류의 기대 글자를 맞댄다: 종류의 출처는 DOM(표지)이고 글자의
 * 출처는 **이 레인의 표**다 — 출하 표를 자기와 비교하지 않는다. 차례는 DOM 차례 그대로다.
 *
 * 그 표가 낡는 자리(종류가 늘었는데 표에 없다)는 게이트가 **키 등식**으로 막는다.
 */
function expectedExitNames(targets: readonly { readonly testId: string }[]): readonly string[] {
  return targets.map((one) => {
    const kind = one.testId.slice(WORKSHEET_EXIT_TESTID_PREFIX.length);
    const label = EXIT_ACTION_LABEL[kind];
    expect(label, `${kind}: 여정의 내려놓기 라벨 표에 그 종류의 글자가 없다`).toBeDefined();
    return label!;
  });
}

/** 워크시트의 내려놓기 두 자리가 쓰는 testId 꼴 — 입찰함 카드의 꼴(`exit-<행동>-<건>`)과 다르다. */
const WORKSHEET_EXIT_TESTID_PREFIX = 'worksheet-exit-';

/** 카드 **전부**를 응답 행과 대조한다(v M-2 — 한 행만 보면 모든 카드가 첫 행을 보여도 초록이다). */
async function assertCardsMatch(page: Page, rows: readonly NoticeRow[]): Promise<void> {
  expect(rows.length).toBeGreaterThan(0);
  for (const row of rows) {
    const card = page.getByTestId(`notice-card-${row.noticeNumber}`);
    await expect(card).toBeVisible();
    await expect(card.getByTestId('notice-title')).toHaveText(row.title ?? row.noticeNumber);
    await expect(card.getByTestId('notice-status')).toHaveText(NOTICE_STATUS_LABEL[row.status] ?? row.status);
    // 라벨은 **보조기기에만** 남는다 — 그려진 글자는 「라벨 + 값」이고 값은 응답의 값이다.
    await expect(card.getByTestId('notice-agency')).toHaveText(
      `${AGENCY_LABEL} ${row.demandAgencyName ?? row.noticeAgencyName ?? ABSENT}`,
    );

    if (row.baseAmountWon === null) {
      await expect(card.getByTestId('notice-amount')).toHaveText(ABSENT);
      continue;
    }
    await expect(card.getByTestId('notice-amount')).toHaveText(`${row.baseAmountWon.toLocaleString('ko-KR')}원`);
    // provenance 는 **null 이 아님을 먼저 단언**한다 — `toContainText('')` 는 무조건 통과하므로
    // 그 자리를 공허하게 두지 않는다(CR M-6).
    expect(row.baseAmountBasis, 'fixture 가 basis 를 싣는다').not.toBeNull();
    expect(row.baseAmountProvenance, 'fixture 가 provenance 를 싣는다').not.toBeNull();
    // M9 D-3 — 카드는 **표의 문면**을 그린다. 어휘 밖 값이 오면 그 사실이 드러나야 하므로
    // 라벨을 찾지 못한 경우를 통과시키지 않는다(`?? 원문` 폴백을 두면 되돌림이 초록이다).
    const basisLabel = AMOUNT_BASIS_LABEL[row.baseAmountBasis!];
    const provenanceLabel = AMOUNT_PROVENANCE_LABEL[row.baseAmountProvenance!];
    expect(basisLabel, `basis ${row.baseAmountBasis} 의 문면이 라벨 표에 없다`).toBeDefined();
    expect(provenanceLabel, `provenance ${row.baseAmountProvenance} 의 문면이 라벨 표에 없다`).toBeDefined();
    const provenance = card.getByTestId('notice-amount-provenance');
    await expect(provenance).toContainText(basisLabel!);
    await expect(provenance).toContainText(provenanceLabel!);
    // 원문 토큰이 그 자리에 **남아 있지 않은 것**까지 잰다(문면만 보면 둘이 함께 있어도 통과).
    await expect(provenance).not.toContainText(row.baseAmountBasis!);
    await expect(provenance).not.toContainText(row.baseAmountProvenance!);
  }
}

/**
 * **`serial` 을 두지 않는다**(v r2 참고 · r3 H-1). `serial` 에서는 앞 여정이 실패하면 뒤 셋이
 * `did not run` 이 되어 **CI 실패 하나가 나머지 결과를 가린다**.
 *
 * 걷어도 순서는 그대로다 — 설정이 `workers: 1` 이라 한 하네스 위에서 차례로 돈다. 바뀌는 것은
 * **실패 전파**뿐이고, 넷이 서로에 기대지 않는 근거는 셋이다: 각 여정이 스스로 로그인하고,
 * 담기가 멱등이며(`ensureInBidBox`), 이미 담긴 건의 모양도 단언한다(CR r2 L-12). 단독 실행 넷이
 * 각각 초록인 것이 같은 사실의 측정이다.
 */

test('여정 ② — 로그인 → 검색 → 카드 → 담기', async ({ page }) => {
  const watched = watchRequests(page);
  await signIn(page);

  /**
   * **기본 화면은 제안이다**(M13/13E, 받는 항목 8) — 검색하기 **전에** 그 자리가 서고, 감시
   * 조건이 없으므로 그 문면은 API 상태 그대로다(D-7E-9).
   */
  const suggestions = page.getByTestId('suggestions-empty');
  await expect(suggestions).toBeVisible();
  await expect(suggestions).toContainText('감시 조건이 설정되지 않았습니다');

  const rows = await search(page, 'SYN-7E1');
  await assertCardsMatch(page, rows);

  // 검색 결과가 **그 자리를 대신한다** — 둘이 함께 서면 어느 쪽이 답인지 알 수 없다(받는 항목 8).
  await expect(suggestions, '결과가 제안을 대신하지 않고 둘이 함께 섰다').toHaveCount(0);

  const first = rows[0]!;
  const card = page.getByTestId(`notice-card-${first.noticeNumber}`);
  const added = await ensureInBidBox(page, card);

  // CR r2 L-12 — 같은 하네스에 두 번 미는 꼴(`--repeat-each`)에서는 둘째 회차에 이미 담겨 있다.
  // 그때는 토스트가 없고 카드가 「담긴 건」을 보인다 — 두 모양을 각각 단언한다.
  if (added) {
    const toast = page.getByTestId('toast');
    await expect(toast).toContainText('입찰함에 담았습니다');
    await expect(toast.getByRole('button', { name: '실행 취소' })).toHaveCount(0);
  } else {
    await expect(card).toContainText('입찰함에서 보기');
  }
  await expect(page.getByTestId('write-failure')).toHaveCount(0);

  expect(watched.outside).toStrictEqual([]);
  expect(watched.unexpectedSameOrigin, '문서·번들 자산 밖의 같은 출처 요청').toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
});

/** 타임라인 조회인가 — 요청 장부와 응답 포착이 **같은 것**을 세도록 술어가 한 자리다. */
function isTimelineRead(one: Request): boolean {
  return one.url().endsWith('/timeline') && one.method() === 'GET';
}

test('여정 ③ — 자격·하한 근거 확인 → 「아직 산출 안 함」과 근거 → 초안 → 제출함 → 타임라인', async ({ page }) => {
  const watched = watchRequests(page);
  // 타임라인 읽기의 출발 장부 — **여정 시작에** 건다(기록 전에 출발한 읽기를 하나도 놓치지
  // 않아야 그 응답을 낡은 것으로 가를 수 있다). **걷지 않는 이유**(cr LOW 가 비대칭으로 짚은
  // 자리): 장부가 이 test 끝까지 필요하고 그 뒤 곧 페이지가 닫힌다 — 헬퍼 셋은 한 여정이 여러
  // 번 부르므로 걷지만 여기는 한 번이다(`onboarding.spec.ts` 의 같은 판단).
  const timelineReads = readsAfterWrite(page, isTimelineRead);
  await signIn(page);

  const rows = await search(page, 'SYN-7E1-FLOOR-USABLE');
  const target = rows.find((row) => row.noticeNumber === 'SYN-7E1-FLOOR-USABLE')!;
  const card = page.getByTestId(`notice-card-${target.noticeNumber}`);
  await ensureInBidBox(page, card);

  // 워크시트로 — 그 화면이 스스로 공고와 건을 읽는다. 두 응답을 **이 실행에서** 받아 둔다.
  //
  // **M17/17D ③ — 공고를 키로 하나 읽는다.** 앞 판은 검색(`?q=`)을 100건 불러 그 안에서 찾아냈고,
  // 그래서 이 포착도 검색 질의를 기다렸다. 지금 기다리는 것은 단건 조회이고, 질의 인자가 공고 키
  // 둘이라 **이 공고의 응답임을 질의에서** 확인한다(목록에서 골라내지 않는다).
  const worksheetNotice = page.waitForResponse((one) => {
    const url = new URL(one.url());
    return (
      url.pathname === '/api/notices/one' &&
      url.searchParams.get('noticeNumber') === target.noticeNumber &&
      one.status() === 200
    );
  });
  const worksheetCases = page.waitForResponse(
    (one) => one.url().includes('/api/bid-cases?') && one.request().method() === 'GET' && one.status() === 200,
  );
  await card.getByTestId('notice-title').click();
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
  const notice = (await (await worksheetNotice).json()) as NoticeRow;
  const caseRows = (await (await worksheetCases).json()) as BidCaseRow[];
  const bidCase = caseRows.find((row) => row.noticeNumber === target.noticeNumber)!;

  // 머리 — **다섯 축을 전부** 응답과 대조한다(v M-2: 리터럴 다섯이 지나갔던 자리).
  await expect(page.getByTestId('worksheet-title')).toHaveText(notice.title ?? notice.noticeNumber);
  await expect(page.getByTestId('worksheet-agency')).toHaveText(
    notice.demandAgencyName ?? notice.noticeAgencyName ?? ABSENT,
  );
  await expect(page.getByTestId('worksheet-notice-status')).toHaveText(
    NOTICE_STATUS_LABEL[notice.status] ?? notice.status,
  );
  await expect(page.getByTestId('worksheet-case-state')).toHaveText(
    CASE_STATE_LABEL[bidCase.state] ?? bidCase.state,
  );
  await expect(page.getByTestId('worksheet-checkpoint')).toContainText(
    CHECKPOINT_LABEL[bidCase.nextCheckpointKind] ?? bidCase.nextCheckpointKind,
  );
  expect(notice.baseAmountWon, 'fixture 가 기초금액을 싣는다').not.toBeNull();
  await expect(page.getByTestId('worksheet-amount')).toContainText(
    notice.baseAmountWon!.toLocaleString('ko-KR'),
  );

  /**
   * **내려놓기 둘이 이 상태에서 실제로 선다**(M13/13C 머지 차례). 단위 test 는 표와 화면의
   * 집합 등식을 들지만 **상자로 재지 않는다** — 터치 타깃 게이트의 워크시트 자리는 하네스 건이
   * 종단 상태(낙찰)라 이 줄에 닿지 못한다(실측). 그래서 이 여정이 그 줄을 재는 유일한 자리다.
   */
  const measured = await page.evaluate(measureInPage);
  /**
   * **자리는 testId 로 고르고 이름은 값으로 대조한다**(M13/13E 머지 차례 — v L-1). 이름으로
   * 고르면 **상태 배지가 같은 낱말을 들 때** 그것까지 센다: 13E 가 2층 라벨을 버튼으로 만들면서
   * 「나중에」 상태의 건에서는 **배지의 이름이 그 낱말**이 됐다. 그러면 내려놓기 두 컨트롤이
   * 사라져도 배지가 그 자리를 메워 **거짓 초록**이 된다 — 고르는 축과 재는 축이 같으면 그렇게 된다.
   */
  const exitTargets = exitTargetsOf(measured.targets, WORKSHEET_EXIT_TESTID_PREFIX);
  // 앞 판은 **상수 배열을 자기와 비교**했다(v low) — 무엇도 재지 않는 줄이었다. 재는 것은
  // **화면이 실제로 낸 이름**이고, 기대 어휘는 이 spec 이 적는다(출하 표를 들여오면 같은 출처를
  // 자기와 비교하게 된다 — 이 레인의 다른 문면 단언과 같은 규율이다).
  /*
    **수와 차례도 함께 잠근다**(cr N-2). 이름 등식은 양쪽을 같은 `exitTargets` 에서 길어 올리므로
    그 축이 「하나라도 그려졌다」까지로 줄었다 — 앞 판의 손 배열은 글자뿐 아니라 **수와 차례**도
    들고 있었다. 종류의 기대는 **이 레인의 것**이다(출하 표를 들여오면 같은 출처를 자기와
    비교하게 된다). 이 자리의 건은 담은 직후의 「관심」이고, 그 상태에서 열리는 셋이 아래다.
  */
  expect(exitTargets.map((one) => one.testId.slice(WORKSHEET_EXIT_TESTID_PREFIX.length))).toStrictEqual([
    'DEFER',
    'REMOVE_FROM_BID_BOX',
    'SKIP',
  ]);
  expect(exitTargets.map((one) => one.name)).toStrictEqual(expectedExitNames(exitTargets));
  // 높이는 **게이트와 같은 함수**로 잰다(조상이 자르면 그만큼만 센다 — 맨 상자보다 보수적이다).
  expect(exitTargets.filter((one) => one.height < MIN_TOUCH_PX)).toStrictEqual([]);

  // 자격·하한 근거 확인 — 진행 중 건수를 **적어야** 간다(CR H-1). 기대 글자는 이 spec 이
  // 적는다(wire probe 라 출하 표를 들여오지 않는다 — 들여오면 같은 출처를 자기와 비교한다).
  await expect(page.getByTestId('worksheet-primary')).toHaveText('자격·하한 근거 확인');
  const activeBids = page.getByTestId('active-bids');
  await expect(activeBids).toHaveText(/^\d+건$/u);
  const declared = Number((await activeBids.textContent())!.replace('건', ''));
  const priced = page.waitForResponse(
    (one) => one.url().includes('/api/bid-price-requests') && one.request().method() === 'POST',
  );
  await page.getByTestId('worksheet-primary').click();
  const priceResponse = await priced;
  expect(priceResponse.status()).toBe(200);
  const price = (await priceResponse.json()) as PriceBody;

  /**
   * M13/13C — 근거 다섯 절이 **접힌 상태**로 선다(점진적 공개). 아래 단언은 앞 판과 **같은 값을
   * 같은 계수로** 보되, 그 전에 펼친다 — 접힌 자리는 역할 질의와 `innerText` 에서 빠지므로
   * 펼치지 않으면 단언이 조용히 공허해진다(계수 0 · 빈 글자).
   */
  for (const section of ['verdict', 'bid-price-menu', 'qualification', 'grounds-section', 'disclosures-section']) {
    await page.getByTestId(`${section}-summary`).click();
    await expect(page.getByTestId(section)).toHaveJSProperty('open', true);
  }

  // 선언한 값이 그대로 실려 되돌아오고 화면이 그것을 보인다(CR H-1).
  expect(price.currentActiveBids).toBe(declared);
  const capacity = page.getByTestId('capacity');
  await expect(capacity).toContainText(String(price.currentActiveBids));
  await expect(capacity).toContainText(String(price.maxActiveBids));

  // 「아직 산출 안 함」 — 상태는 응답에서 오고 **그 자리에 숫자가 없다**.
  expect(price.bidPriceMenuState).toBe('NOT_COMPUTED');
  await expect(page.getByTestId('bid-price-menu')).toContainText('아직 산출 안 함');
  expect(await page.getByTestId('bid-price-menu-value').innerText()).not.toMatch(/\d/u);

  // 게시 하한율 — fixture 가 게시값을 가진 공고이므로 근거로 서고 **원문 그대로** 보인다.
  expect(price.floorRateGroundsState).toBe('USABLE');
  expect(price.publishedFloorRateFraction).not.toBeNull();
  await expect(page.getByTestId('floor-rate-grounds')).toContainText('게시 하한율');
  await expect(page.getByTestId('floor-rate-grounds')).toContainText(price.publishedFloorRateFraction!);

  // 자격 — 판정 불가·유효기간 미검증·아직 판정하지 않는 축 전수.
  expect(price.licenseVerdict).toBe('UNCERTAIN');
  await expect(page.getByTestId('license-verdict')).toContainText('판정 보류');
  expect(price.licenseValidity).toBe('NOT_VERIFIED');
  await expect(page.getByTestId('license-validity')).toContainText('유효기간 미검증');
  expect(price.unjudgedAxes.length).toBeGreaterThan(0);
  for (const axis of price.unjudgedAxes) {
    await expect(page.getByTestId('unjudged-axes')).toContainText(UNJUDGED_LABEL[axis] ?? axis);
  }

  // 고지 — **응답이 준 코드 전수**가 문장으로 뜬다(법정 하한율 미해석 포함).
  expect(price.disclosures).toContain('STATUTORY_FLOOR_RATE_NOT_INTERPRETED');
  await expect(page.getByTestId('disclosures').getByRole('listitem')).toHaveCount(price.disclosures.length);
  await expect(page.getByTestId('disclosures')).toContainText('법정 하한율은 해석하지 않습니다');

  /*
   * 나라장터 이동 — 딥링크는 **공고 상세 경로**이고 공고번호·차수를 둘 다 싣는다(M17/17H D-1·D-3 ·
   * 꼴의 사유는 `konepsNoticeDetailUrl` 의 주석 한 자리에 있다). 앞 판은 공고번호가 어딘가 들어
   * 있는지만 보는 정규식이라 **경로가 틀린 주소**를 여정이 초록으로 지나갔다 — 등식으로 잠근다.
   *
   * 이 시드의 차수는 `000` 이라 **차수 축은 여기서 서지 않는다**(vr F-1) — 그 축은
   * `WorksheetScreen.test.tsx` 의 비-`000` 등식 둘이 든다.
   */
  const handoffUrl = new URL('https://www.g2b.go.kr/link/PNPE027_01/single/');
  handoffUrl.searchParams.set('bidPbancNo', target.noticeNumber);
  handoffUrl.searchParams.set('bidPbancOrd', target.noticeRound);
  await expect(page.getByTestId('koneps-deeplink')).toHaveAttribute('href', handoffUrl.toString());

  // 투찰 예정 초안 — 금액·과세를 적으면 primary 가 초안으로 바뀌어 있다.
  await page.getByTestId('record-amount').fill('1050000000');
  await page.getByTestId('record-vat').selectOption('INCLUSIVE');
  /**
   * **초안 쓰기는 거두지 않는다**(v H-1 실측 — 거뒀다가 되돌린 자리다).
   *
   * 거둠은 **재조회가 실재할 때만** 그것을 기다릴 수 있다. 이 자리에서 타임라인 질의가 아직
   * **data 없이 진행 중**이면 react-query 가 초안의 무효화를 그 fetch 에 **접고**
   * (`cancelRefetch` 는 `data !== undefined` 일 때만 끊는다), 그러면 「쓰기 뒤에 출발한 재조회」가
   * **하나도 없다**. 장부는 여정 시작에 서므로 그 진행 중 읽기는 `stale` 이고, 거둠은 **영원히
   * 닫히지 않는다**(문서화된 지연 주입 아래 2/2 · 120s 타임아웃).
   *
   * 그래서 이 자리의 늦은 재조회는 **거둠이 아니라 기록 쪽의 봉인**이 막는다 — 읽기 기다림이
   * 기록 쓰기의 응답 **뒤에야** 무장하므로 그 전에 닿는 초안 응답은 애초에 포착되지 않는다.
   * 거둠을 지워도 같은 주입 아래 붉는 것이 없다는 것을 변이로 쟀다.
   */
  const drafted = page.waitForResponse(
    (one) => one.url().endsWith('/draft') && one.request().method() === 'POST',
  );
  await expect(page.getByTestId('worksheet-primary')).toHaveText('투찰 예정 초안');
  await page.getByTestId('worksheet-primary').click();
  // M13/13C — 초안 앞에 **확인**이 선다(§6.2 C 3). 보낼 금액이 숫자와 한글로 함께 보인다.
  await expect(page.getByTestId('bid-confirm')).toContainText('이 금액으로 투찰하시겠습니까');
  await expect(page.getByTestId('bid-confirm')).toContainText('10억 5000만원');
  await page.getByTestId('bid-confirm-accept').click();
  const draftResponse = await drafted;
  expect(draftResponse.status(), '투찰 예정 초안 쓰기 응답').toBe(200);
  const draftedCase = (await draftResponse.json()) as BidCaseRow;
  await expect(page.getByTestId('worksheet-case-state')).toHaveText(
    CASE_STATE_LABEL[draftedCase.state] ?? draftedCase.state,
  );

  // 「제출함」 — 같은 입력으로 기록하고 **응답이 준 상태**를 화면이 보인다.
  await page.getByTestId('record-amount').fill('1050000000');
  await page.getByTestId('record-vat').selectOption('INCLUSIVE');
  await page.getByTestId('record-draw-numbers').fill('3, 7');
  // 타임라인은 **그 기록 응답 뒤에 출발한** 읽기로 받는다. 「경로 + 200」만 보는 포착으로는
  // 초안이 낳은 다시 읽기가 걸린다 — 쓰기 성공 경로가 건 목록을 먼저 다시 읽고 그 **다음에**
  // 타임라인을 읽으므로, 초안의 상태 칸 단언이 서는 시점에 초안의 타임라인 응답이 아직 날아오는
  // 중이다(실측 서명: 화면 3 ↔ 응답 2). 쓰기 상태 단언은 이 헬퍼가 든다(`제출함 쓰기 응답`).
  const recorded = timelineReads.afterWrite(
    (one) => one.method() === 'POST' && one.url().endsWith('/record'),
    '제출함',
  );
  await expect(page.getByTestId('worksheet-primary')).toHaveText('제출함');
  await page.getByTestId('worksheet-primary').click();
  const recordResponse = await recorded.write;
  const recordedCase = (await recordResponse.json()) as BidCaseRow;
  await expect(page.getByTestId('worksheet-case-state')).toHaveText(
    CASE_STATE_LABEL[recordedCase.state] ?? recordedCase.state,
  );
  // 기록 뒤 다음 확인 시점도 **응답이 준 값**에서 온다(「없음」도 답이다).
  await expect(page.getByTestId('worksheet-checkpoint')).toContainText(
    CHECKPOINT_LABEL[recordedCase.nextCheckpointKind] ?? recordedCase.nextCheckpointKind,
  );
  await expect(page.getByTestId('write-failure')).toHaveCount(0);

  // 타임라인 — 그 사건이 남는다. **API 가 준 개수·마지막 상태와 같다.**
  const entries = (await (await recorded.read).json()) as TimelineRow[];
  expect(entries.length, '타임라인이 비면 아래 단언이 공허해진다').toBeGreaterThan(0);
  const last = entries[entries.length - 1]!;
  // **그 응답이 그 기록을 담았다** — 출발 순서로 거른 것을 내용으로도 센다. 늦은 응답이
  // 걸리면 이 등식이 **결정적으로** 깨진다(화면 줄 수 대조만으로는 간헐이다).
  expect(last.caseVersion, '포착한 타임라인이 그 기록 뒤가 아니다').toBe(recordedCase.caseVersion);
  await expect(page.getByTestId('timeline').getByRole('listitem')).toHaveCount(entries.length);
  await expect(page.getByTestId('timeline')).toContainText(CASE_STATE_LABEL[last.toState] ?? last.toState);

  expect(watched.outside).toStrictEqual([]);
  expect(watched.unexpectedSameOrigin, '문서·번들 자산 밖의 같은 출처 요청').toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
});

/**
 * CR H-2 — 쓰기 실패가 화면에 **얼굴로** 나오는지 실제 서버 응답으로 잰다. 목을 쓰지 않는다:
 * 브라우저의 세션 쿠키를 지우면 출하 인증 경계가 그 쓰기를 401 로 거부한다(계약 선언대로).
 */
test('쓰기가 401 로 거부되면 로그인으로 가는 길이 뜬다', async ({ page }) => {
  await signIn(page);

  const rows = await search(page, 'SYN-7E1-FLOOR-ABSENT');
  const target = rows.find((row) => row.noticeNumber === 'SYN-7E1-FLOOR-ABSENT')!;
  const card = page.getByTestId(`notice-card-${target.noticeNumber}`);
  await expect(card).toBeVisible();
  const addButton = card.getByRole('button', { name: /담기/u });
  await expect(addButton).toBeVisible();

  // 세션 쿠키를 지운다 — 서버 세션은 그대로이고 **브라우저가 자격을 잃는다**.
  await page.context().clearCookies();

  const rejected = page.waitForResponse(
    (one) => one.url().endsWith('/api/bid-cases') && one.request().method() === 'POST',
  );
  await addButton.click();
  expect((await rejected).status()).toBe(401);

  /**
   * 단언은 **결과**다 — 「로그인으로 가는 길이 뜬다」. 다만 **어느 얼굴이 그것을 내는지 둘 가운데
   * 하나임을 명시한다**(CR r3 L-6): 쓰기 401 뒤 `onError` 가 서버 상태를 다시 읽고 **그 읽기도
   * 401** 이므로 화면이 로그인 얼굴로 바뀐다(CR r2 L-6 의 읽기 갈래). 그래서 이 자리에 설 수 있는
   * 얼굴은 쓰기 실패 얼굴과 로그아웃 얼굴 둘이다. 앞 판은 링크만 봐서 **쓰기 얼굴이 아예 사라져도**
   * 초록이었다 — 목 없는 유일한 층의 단언이 한 단 약해진 자리였다.
   */
  const face = page.getByTestId('write-failure').or(page.getByTestId('signed-out'));
  await expect(face).toHaveCount(1);
  await expect(face.getByRole('link', { name: /로그인/u })).toHaveAttribute('href', '/login');
  await expect(page.getByTestId('toast')).toHaveCount(0);
});

/** 카드가 보이는 세 축이 **그 응답의 값**과 같은지 — 상태·다음 확인 시점·지난 일정. */
async function assertCardMatchesCase(page: Page, row: BidCaseRow): Promise<void> {
  const card = page.getByTestId(`bid-case-${row.caseId}`);
  await expect(card).toBeVisible();
  await expect(card.getByTestId(`state-${row.caseId}`)).toHaveText(CASE_STATE_LABEL[row.state] ?? row.state);
  await expect(card.getByTestId(`checkpoint-kind-${row.caseId}`)).toHaveText(
    CHECKPOINT_LABEL[row.nextCheckpointKind] ?? row.nextCheckpointKind,
  );
  // 「없음」은 빈 값이 아니라 답이다. 값이 있으면 **그 값 자체**와 대조한다(v r1 L-3: 앞 판은
  // 「숫자가 있다」만 봐서 표시 시각을 하루 밀어도 통과했다).
  const at = card.getByTestId(`checkpoint-at-${row.caseId}`);
  if (row.nextCheckpointAt === null) {
    await expect(at).toHaveText(ABSENT);
  } else {
    // M9 D-1 — 보이는 글자는 **KST 표기**이고 기계 가독 칸이 응답 원문을 든다. 둘 다 잰다:
    // 표기만 보면 원문이 사라진 것을 모르고, 원문만 보면 서식이 틀린 것을 모른다.
    await expect(at).toHaveText(expectedKstText(row.nextCheckpointAt));
    // 질의 꼴을 화면 E 와 **하나로** 맞춘다(r1 cr LOW) — testId 가 `<time>` 자신에 붙는다.
    await expect(at).toHaveAttribute('datetime', row.nextCheckpointAt);
  }
  // 경고는 **서버의 판정 하나**를 따른다 — 있으면 1, 없으면 0 이다(화면이 시각을 비교하지 않는다).
  await expect(card.getByTestId(`overdue-${row.caseId}`)).toHaveCount(row.overdue ? 1 : 0);
}

test('여정 ④ — 내 입찰함: 상태 탭 · 다음 확인 시점 · 개찰 대기 전이', async ({ page }) => {
  const watched = watchRequests(page);
  await signIn(page);

  const recorded = await driveToRecorded(page, 'SYN-7E2-BIDBOX');

  // 셸의 전역 탐색으로 간다 — 주소를 손으로 적지 않는다(셸이 자리 표에서 링크를 만든다).
  //
  // 이 포착이 **이 클릭이 낳은 응답**을 집는 근거는 `driveToRecorded` 가 자기 기록이 낳은 건 목록
  // 다시 읽기를 **거두고 돌아온다**는 것이다(그 함수의 「거둔다」 자리). 거두지 않으면 그
  // 워크시트의 다시 읽기가 여기 걸리고, 그러면 아래 `kind` 단언이 **내 입찰함의 질의가 아니라
  // 워크시트의 질의**를 서술한다 — 내용이 같아 붉어지지 않으면서 주장이 한 단 약해지는 자리다.
  const listed = page.waitForResponse(
    (one) => one.url().includes('/api/bid-cases?') && one.request().method() === 'GET' && one.status() === 200,
  );
  // **탐색 landmark 안에서 고른다**(M14/14A). 사이드바의 입찰함 자리가 **개수 배지**를 달면서
  // 그 링크의 접근 이름이 「내 입찰함 <수>」가 됐다 — 축어 이름으로 고르던 앞 판은 배지가 서는
  // 순간 아무것도 집지 못한다(실측: 이 자리에서 timeout). 알림함 자리가 이미 쓰던 꼴을 따른다.
  await page.getByRole('navigation', { name: '화면' }).getByRole('link', { name: '입찰함' }).click();
  await expect(page.getByTestId('screen-bid-box')).toBeVisible();
  const rows = (await (await listed).json()) as BidCaseRow[];
  expect(rows.map((row) => row.noticeNumber), '내 입찰함에 이 여정의 건이 없다').toContain('SYN-7E2-BIDBOX');
  const mine = rows.find((row) => row.noticeNumber === 'SYN-7E2-BIDBOX')!;

  // 질의는 **실투찰 종류**다 — 페이퍼와 한 목록에 섞이지 않는다(계약의 모양).
  const listUrl = new URL((await listed).url());
  expect(listUrl.searchParams.get('kind')).toBe('REAL');

  if (recorded !== null) {
    expect(mine.state, '제출 직후의 상태는 응답이 말한다').toBe(recorded.state);
  }

  // 그 건이 **자기 상태의 탭**에 있다 — 탭을 고르면 카드가 뜬다.
  await page.getByRole('tab', { name: new RegExp(CASE_TAB_LABEL[mine.state]!, 'u') }).click();
  await assertCardMatchesCase(page, mine);

  // 다른 탭에서는 보이지 않는다 — 탭이 실제로 가린다(그러지 않으면 탭 표가 아무 일도 안 한다).
  const otherTab = ['관심', '종료'].find((label) => label !== CASE_TAB_LABEL[mine.state])!;
  await page.getByRole('tab', { name: new RegExp(otherTab, 'u') }).click();
  await expect(page.getByTestId(`bid-case-${mine.caseId}`)).toHaveCount(0);
  await page.getByRole('tab', { name: new RegExp(CASE_TAB_LABEL[mine.state]!, 'u') }).click();

  // 개찰 대기 전이 — 개찰 일시는 **운영자 입력**이고 지금에서 센다(시각 조작 0).
  //
  // 단언과 클릭을 **내 카드 안으로 좁힌다**: 한 하네스를 공유하므로 여정 ③ 의 건도 같은 탭에
  // 「투찰 기록됨」으로 앉아 있고, 화면 전체를 가리키면 locator 가 둘을 집어 **남의 건을 밀 수**
  // 있었다(첫 실행 실측: strict mode violation — 건 1·2 가 함께 걸렸다).
  if (mine.state === 'BID_RECORDED') {
    const card = page.getByTestId(`bid-case-${mine.caseId}`);
    await card.getByRole('button', { name: '개찰 대기로' }).click();
    await card.getByLabel('개찰 일시').fill(localDateTimeInput(3));
    const sent = page.waitForResponse(
      (one) => one.url().includes('/await-opening') && one.request().method() === 'POST',
    );
    await card.getByRole('button', { name: '보내기' }).click();
    const response = await sent;
    expect(response.status()).toBe(200);
    const moved = (await response.json()) as BidCaseRow;

    expect(moved.state).toBe('AWAITING_OPENING');
    expect(moved.nextCheckpointKind, '그 시각이 다음 확인 시점이 된다(계약)').toBe('OPENING');
    /**
     * `OPEN-7E-GATE-RESIDUAL` ⑤ — 「이미 닿았다」 가드의 전제는 **쓰기가 버전을 올린다**는 것이다.
     * 화면이 쓰는 전이에 한해 그 전제를 **실측으로** 잠근다(계약 전체의 단언은 아니다 — 그 잔여는
     * 알려진 제한에 남는다).
     */
    expect(moved.caseVersion).toBeGreaterThan(mine.caseVersion);

    // 화면이 보이는 것은 **그 응답의 값**이다 — 전이 뒤 그 건의 탭으로 따라간다.
    await assertCardMatchesCase(page, moved);
    await expect(page.getByRole('tab', { name: new RegExp(CASE_TAB_LABEL[moved.state]!, 'u') })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    await expect(page.getByTestId('toast')).toContainText('보냈습니다');
  }

  await expect(page.getByTestId('write-failure')).toHaveCount(0);

  expect(watched.outside).toStrictEqual([]);
  expect(watched.unexpectedSameOrigin, '문서·번들 자산 밖의 같은 출처 요청').toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
});

/** D-7E-6 — 화면·콘솔에 사업자번호·토큰·세션 쿠키 평문이 0 이다(술어는 `privateValues.ts`). */
test('개인정보·비밀값이 화면과 콘솔에 나오지 않는다', async ({ page }) => {
  const consoleLines: string[] = [];
  page.on('console', (message) => consoleLines.push(message.text()));
  await signIn(page);
  await search(page, 'SYN-7E1');
  await expect(page.getByTestId('notice-total')).toBeVisible();

  // 세션 쿠키는 HttpOnly 라 스크립트가 읽지 못한다 — 그 사실을 화면 쪽에서 확인한다.
  expect(await page.evaluate(() => document.cookie)).not.toContain('bidvector_session');
  expect(consoleLines.join('\n')).not.toContain(journeyContext().passphrase);
  // 비밀 문구와 사업자등록번호 꼴 — 술어는 `privateValues.ts` 한 자리다(보이는 글 + 폼 값·속성).
  await assertNoPrivateValues(page);
});
