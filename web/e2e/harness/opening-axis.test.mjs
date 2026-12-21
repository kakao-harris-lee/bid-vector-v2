import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import { describe, expect, it } from 'vitest';

import {
  assertRunnerCounts,
  OPENING_AXIS_OPERATIONS,
  OPENING_PROGRESS_LABELS,
  NOTICE_ROUND,
  noticeCollectionCategories,
  openingAxisDesign,
  openingAxisRouteTable,
  promotionExpectation,
  runnerLine,
  shippedNoticeListOperations,
  shippedOpeningOperationPaths,
  shippedDetailAxisCounts,
  shippedProgressLabels,
} from './opening-axis.mjs';
// **추출 술어 자신의 대조는 커널을 직접 잰다**(M11 — 팀장 판정 (ㄱ)). 공개 입구는 받은 텍스트가
// 읽기가 내준 그것인지를 단언하므로, 합성 Kotlin 조각은 술어가 돌기 전에 거부된다. 그래서 술어를
// 재는 대조는 커널로, 출처를 재는 대조는 입구로 간다 — 아래 두 묶음이 그것이다.
import { detailAxisCountsOf, openingOperationPathsOf } from './opening-axis-extract.mjs';
import { withKotlinSource } from '../../scripts/kotlin-source.mjs';

/**
 * 개찰 축 하네스의 **게이트 술어**(M9/opening-harness) — 등식 넷을 잠근다.
 *
 * ⓐ **설계 집합 == 계약 열거 아홉**. 하네스가 「개찰 축을 다룬다」고 적는 것과 **아홉 갈래를 낳는
 *    것**은 다르다. 기대 집합을 여기 리터럴로 적으면 계약이 열을 더한 날 하네스는 조용히 여덟만
 *    낸다 — 그래서 `tsc` 가 전수를 강제하는 표의 키에서 끌어온다.
 * ⓑ **오퍼레이션 이름 == 출하 기본값**. 둘은 언어가 달라 사본이고, PR #130 이 적은 대로 그 둘을
 *    묶는 기계 등식이 없었다. 갈리면 fake 가 전부 404 를 내고 수집이 **조용히 0건**이다.
 * ⓒ **진행구분 어휘 == 출하 정책**. 라벨은 상류의 어휘이고 하네스는 그 셋을 그대로 써야 한다.
 * ⓓ **fixture 둘의 교차 등식**. 개찰 축 설계와 공고 목록 fixture 가 갈리면 설계가 선언한 갈래
 *    대신 `NOTICE_ABSENT` 가 나온다 — 그것도 아홉 중 하나라 **집합이 여전히 아홉일 수 있다**.
 *
 * 살아 있는 응답이 그 설계와 같은지는 여정 spec 이 CI 에서 잰다(이 자리는 설계만 본다).
 */
const here = dirname(fileURLToPath(import.meta.url));
const webRoot = resolve(here, '..', '..');
const repoRoot = resolve(webRoot, '..');

const read = (relative) => readFileSync(resolve(repoRoot, relative), 'utf8');

// Kotlin 정본의 **경로를 여기서 알지 않는다**(r2 — verifier r1 M-2). 경로 표와 읽기는 공유 모듈이
// 소유한다 — 원문을 쥘 수 없으면 걷기 사본도 살 수 없다.
//
// **키도 여기서 넷을 알지 않는다**(M12 — ⓐ). 입구 넷이 각자 자기 키를 쥐고 읽기에 건네므로
// 호출부가 키를 고를 자리가 없다(앞 판은 네 키를 여기 두고 호출마다 골랐다 — 잘못 고를 수 있는
// 자리였다). 남는 하나는 **커널 대조를 읽기 안에서 돌리는** 세 칸이 쓰는 키다.
/** 출하 기본값의 정본 — 개찰 축 엔드포인트 표. 커널 대조 세 칸이 이 키로 원문을 연다. */
const SHIPPED_ENDPOINTS = 'openingEndpoints';
/**
 * 계약 열거의 **런타임 운반체**. 이 표는 `satisfies Record<OpeningResultState, StateDisplay>` 라
 * 전수를 `tsc` 가 강제한다 — 계약이 열을 더하면 typecheck 가 먼저 붉어지고 이 등식이 이어 붉어진다.
 * 그 보증이 사라지면(`satisfies` 가 빠지면) 아래 추출이 **거부한다**.
 */
const STATE_DISPLAY_MODULE = 'web/src/display/openingResultDisplay.ts';

const EXHAUSTIVENESS_MARKER = 'as const satisfies Record<OpeningResultState, StateDisplay>';

/**
 * 표의 **최상위 키**를 원문에서 뽑는다. `.mjs` 에서 TS 를 import 하지 않는 것은 이 저장소의
 * 관례다(`scripts/vat-label-source.test.mjs` 와 같은 자리·같은 이유).
 */
function contractStates() {
  const source = read(STATE_DISPLAY_MODULE);
  const open = source.indexOf('export const OPENING_RESULT_STATE_DISPLAY = {');
  const close = source.indexOf(EXHAUSTIVENESS_MARKER, open);
  if (open < 0 || close < 0) {
    throw new Error(
      `${STATE_DISPLAY_MODULE} 에서 전수 보증을 찾지 못했다 — ` +
        `\`${EXHAUSTIVENESS_MARKER}\` 가 없으면 이 등식의 계약 쪽이 무엇도 보증하지 않는다`,
    );
  }
  const body = source.slice(open, close);
  return new Set([...body.matchAll(/^ {2}([A-Z][A-Z_]+):/gmu)].map((match) => match[1]));
}

const design = openingAxisDesign(
  JSON.parse(readFileSync(resolve(here, 'fixtures', 'opening-axis.json'), 'utf8')),
);
const noticeList = JSON.parse(readFileSync(resolve(here, 'fixtures', 'notice-list.json'), 'utf8'));

/** 이 하네스가 가진 fixture 전수 — 아래 모양 검사가 **둘 다** 본다. */
const FIXTURE_NAMES = ['notice-list.json', 'opening-axis.json'];

const canonicalJson = (text) => `${JSON.stringify(JSON.parse(text), null, 2)}\n`;

/**
 * 차수가 **받는 꼴**(vr F-1) — 저장 층의 CHECK 와 같은 식이다
 * (`notice_round TEXT CHECK (notice_round ~ '^[0-9]{3}$')`).
 *
 * 키를 짓기 **전에** 이것을 재는 이유: 신원을 쌍으로 넓히면 「서로 다른 쌍」은 차수 글자가
 * 달라도 성립한다 — `"0"` · `"000 "`(끝 공백) 같은 꼴이 들어와도 쌍 계수 등식은 초록이고
 * 수집이 그 행을 세우지 못하는 것은 여정에 가서야 드러난다. 받는 꼴을 여기서 닫으면 그
 * 거리가 사라진다. **꼴을 닫지 열거를 더하지 않는다** — 허용 차수를 세면 그 목록이 곧 우회 축이다.
 *
 * **문자열인지도 묻는다**(M19 후속 — W-1). `RegExp.test` 는 인자를 문자열로 바꾸므로 JSON 수
 * `100` 이 그대로 지나갔다(실측). 저장 층이 받는 것은 TEXT 이고, **JSON 수에는 앞 0 이 없어**
 * 이 칸을 수로 적는 순간 `001` 을 적을 길 자체가 사라진다 — 꼴만 재면 그 축이 닫히지 않는다.
 */
const NOTICE_ROUND_SHAPE = /^\d{3}$/u;

/**
 * 공고 키의 **꼴이 사는 한 자리**(M19 후속 r1 — cr N-3). 번호와 차수를 잇는 구분자를 손으로
 * 베끼면 한쪽만 바뀌는 날이 온다 — fixture 쪽([rawKeyOf])과 설계 쪽(`designKeyOf`)이 같은 꼴을
 * 써야 교차 등식이 선다.
 */
const pairKey = (number, round) => `${number}/${round}`;

/**
 * 꼴을 **묻지 않는** 순수 키(M19 후속 — W-2). `describe` 본문처럼 **수집 시점에** 도는 자리가
 * 이것을 쓴다 — 거기서 던지면 그 파일의 test 가 전부 「수집 실패」 하나로 뭉개져, 꼴이 틀린
 * fixture 하나가 **다른 등식 전부의 판정을 지운다**. 꼴 규칙은 `it` 안의 두 test 가 그대로 든다.
 */
const rawKeyOf = (item) => pairKey(item.fields.bidNtceNo, item.fields.bidNtceOrd);

/** 공고 항목의 신원 — 번호와 차수의 쌍이다(저장 층의 PK 와 같은 꼴). */
const noticeKeyOf = (item) => {
  const round = item.fields.bidNtceOrd;
  expect(
    typeof round === 'string' && NOTICE_ROUND_SHAPE.test(round),
    `${item.fields.bidNtceNo}: 차수가 제로패딩 세 자리의 **문자열**이 아니다(${JSON.stringify(round)}) — 저장 층 CHECK 가 그 행을 거부한다`,
  ).toBe(true);
  return rawKeyOf(item);
};

describe('ⓐ 설계 집합 == 계약 열거 아홉', () => {
  it('하네스가 낳기로 설계한 상태 집합이 계약 열거와 같다', () => {
    const contract = contractStates();

    expect(contract.size, '계약 열거 추출이 비었다 — 표의 모양이 바뀌었다').toBeGreaterThan(0);
    expect([...design.designedStates].sort()).toStrictEqual([...contract].sort());
  });

  it('갈래마다 공고가 **정확히 하나 이상** 이고 기대 상태에 중복 선언이 없다', () => {
    for (const state of design.designedStates) {
      expect(design.byState.get(state)?.length, `${state} 를 낳는 공고가 없다`).toBeGreaterThanOrEqual(1);
    }
    const numbers = design.all.map((one) => one.noticeNumber);
    expect(new Set(numbers).size, '같은 공고가 두 갈래로 선언됐다').toBe(numbers.length);
  });
});

describe('ⓑ 오퍼레이션 이름 == 출하 기본값', () => {
  it('fake 가 섬기는 개찰 축 경로가 출하 기본 표와 같다(업무 배정까지)', () => {
    expect(shippedOpeningOperationPaths()).toStrictEqual(OPENING_AXIS_OPERATIONS);
  });

  it('출하 기본값을 찾지 못하면 통과가 아니라 거부다', () => {
    expect(() => openingOperationPathsOf('val 아무것도 없다')).toThrow(/출하 기본값/u);
  });

  /**
   * **v M-1 의 재현을 못박는다.** 앞 판의 추출은 정규식 **첫 일치**를 써서, 출하 경로를 바꾸고 옛
   * 값을 바로 위 주석에 두면 그 주석을 집어 **등식이 초록으로 지나갔다**(그 축은 조용한 404 로만
   * 나타난다). 이제 주석을 걷고 일치 수가 하나임을 요구한다.
   */
  /**
   * **r3 에서 계약이 바뀌었다**(verifier r2 H-3) — 추출은 **걷힌 텍스트만** 받는다. 가리는 주석이
   * 든 원문이 걷힌 뒤의 모습은 「주석은 사라지고 실제 값만 남은 것」이므로, 재현 원문도 그 모습으로
   * 만든다. 주석이 실제 값을 가리지 못한다는 성질 자체는 **걷기 쪽**에서 잠근다
   * (`scripts/kotlin-source.test.mjs` — 가리는 선언을 걷으면 실제 값만 남는다).
   */
  it('가리는 줄이 걷힌 뒤에도 실제 값을 집는다', () => {
    // **대조를 읽기 안에서 돌린다**(M12 — ⓐ). 원문을 밖으로 빼내지 않고 넘긴 함수 안에서
    // 심은 변이를 만들어 커널에 먹인다 — 이 파일은 커널을 부를 수 있는 둘 가운데 하나다.
    withKotlinSource(SHIPPED_ENDPOINTS, (shipped) => {
      const shadowed = shipped.replace(
        'val openingCompletePath: String = "getOpengResultListInfoOpengCompt"',
        '    val openingCompletePath: String = "getOpengResultListInfoOpengCompt02"',
      );

      expect(shadowed, '재현 원문이 만들어지지 않았다').not.toBe(shipped);
      // 주석이 아니라 **실제 값**을 집는다 → 하네스 사본과 갈려 등식이 붉어질 값이다.
      expect(openingOperationPathsOf(shadowed).shared.openingCompletePath).toBe(
        'getOpengResultListInfoOpengCompt02',
      );
      expect(openingOperationPathsOf(shadowed)).not.toStrictEqual(OPENING_AXIS_OPERATIONS);
      return shadowed.length;
    });
  });

  /**
   * **주장이 바뀌었다**(M12 — ⓐ). M11 판은 입구가 **텍스트**를 받아 출처를 단언했고, 그래서
   * 「걷히지 않은 원문을 넘기면 거부된다」가 그 단언의 증거였다. 지금 입구는 텍스트를 받지
   * 않으므로 그 꼴이 **표현되지 않는다** — 거부보다 강한 자리다: 무엇을 넘겨도 **답이 바뀌지
   * 않는다**(읽기가 자기 키로 열어 커널에 먹인다).
   *
   * 커널에 손댄 텍스트를 먹이는 길은 여전히 있지만(이 파일이 허용 호출자다) 그 길은 **입구를
   * 지나지 않는다** — 허용 밖 파일이 커널을 부르면 호출자 프레임이 거부한다(그 대조의 자리는
   * `scripts/kotlin-source-ownership.test.mjs` 다).
   */
  it('입구는 텍스트를 받지 않는다 — 무엇을 넘겨도 답이 바뀌지 않는다', () => {
    const tampered = '// 가리는 줄\nval 아무것도 없다';

    expect(shippedOpeningOperationPaths(tampered)).toStrictEqual(OPENING_AXIS_OPERATIONS);
    expect(shippedDetailAxisCounts(tampered)).toStrictEqual(shippedDetailAxisCounts());
  });

  it('같은 선언이 **두 자리에** 있으면 어느 것이 정본인지 서지 않으므로 거부한다', () => {
    withKotlinSource(SHIPPED_ENDPOINTS, (shipped) => {
      const twice = shipped.replace(
        'val bidPriceFormulaAPath: String =',
        'val bidPriceFormulaAPath: String = "getBidPblancListBidPrceCalclAInfo"\n' +
          '    val bidPriceFormulaAPath: String =',
      );

      expect(twice, '재현 원문이 만들어지지 않았다').not.toBe(shipped);
      expect(() => openingOperationPathsOf(twice)).toThrow(/정확히 하나/u);
      return twice.length;
    });
  });

  /**
   * **원문이 읽기 밖으로 나가는 길을 좁힌다**(M12 — ⓐ). 입구가 텍스트를 받지 않으므로 남는
   * 길은 **항등 함수를 넘기는 것**이고, 읽기가 그 결과를 보고 거부한다. 문자열 동일성이라
   * **값이 같은 사본**까지 들지만 값이 다른 사본은 지나간다 — 그 잔여는 등재된 것이다.
   */
  it('읽기는 원문을 그대로 돌려주는 추출을 거부한다', () => {
    expect(() => withKotlinSource(SHIPPED_ENDPOINTS, (text) => text)).toThrow(/원문을 그대로/u);
    expect(() => withKotlinSource(SHIPPED_ENDPOINTS, (text) => text.slice(0))).toThrow(/원문을 그대로/u);
    expect(() => withKotlinSource(SHIPPED_ENDPOINTS, (text) => `${text}`)).toThrow(/원문을 그대로/u);
    // 값이 다른 사본은 지나간다 — 일률 거절이 아니고, 그 잔여가 등재된 자리다.
    expect(withKotlinSource(SHIPPED_ENDPOINTS, (text) => `${text} `).length).toBeGreaterThan(0);
  });

  it('문자열 안의 `//` 는 주석이 아니다 — base URL 에서 줄이 잘리면 추출이 엉뚱한 값을 본다', () => {
    // 전제(출하 파일에 base URL 리터럴이 있다)를 읽기 **안에서** 재고, 등식은 입구로 잰다.
    withKotlinSource(SHIPPED_ENDPOINTS, (shipped) => {
      expect(shipped, '출하 파일에 base URL 리터럴이 없다 — 이 대조가 공허하다').toContain('https://');
      return shipped.length;
    });

    expect(shippedOpeningOperationPaths()).toStrictEqual(OPENING_AXIS_OPERATIONS);
  });
});

describe('ⓕ 상세 축 수 == 출하 열거', () => {
  it('공사가 용역보다 많다 — A값이 공사 전용인 비대칭을 출하 본문에서 센다', () => {
    const counts = shippedDetailAxisCounts();

    // 손으로 적으면 그 비대칭이 리터럴로 굳는다(업종 목록에서 닫은 드리프트와 같은 꼴).
    expect(counts.construction).toBeGreaterThan(counts.service);
    expect(Object.keys(counts).sort()).toStrictEqual(['construction', 'service']);
  });

  it('열거 함수를 찾지 못하면 통과가 아니라 거부다', () => {
    expect(() => detailAxisCountsOf('아무것도 없다')).toThrow(/상세 축 열거/u);
  });

  it('수집 걸음의 기대가 그 수에서 나온다 — 상세 축을 **실제로 불렀는가**가 등식 안이다', () => {
    const counts = shippedDetailAxisCounts();
    const expectation = promotionExpectation(design, { detailAxesPerNotice: counts });

    for (const [division, one] of Object.entries(expectation.divisions)) {
      expect(one.detailCalls, `${division} 상세 호출 기대`).toBe(one.frame * counts[division]);
      // 연령 게이트는 오늘 구조적으로 무력이다(앵커가 늘 `NotCarriedByFrame`) — 0 을 못박아
      // 그 전제가 바뀌는 날 이 자리가 먼저 붉어지게 한다.
      expect(one.skippedAgeGate).toBe(0);
    }
  });

  it('상세 축 수를 받지 못하면 기대를 지어내지 않는다', () => {
    expect(() => promotionExpectation(design, { detailAxesPerNotice: {} })).toThrow(/상세 축 수/u);
  });
});

describe('ⓒ 진행구분 어휘 == 출하 정책', () => {
  it('하네스가 쓰는 라벨 → 상태 표가 출하 정책과 같다', () => {
    expect(shippedProgressLabels()).toStrictEqual(OPENING_PROGRESS_LABELS);
  });

  it('설계가 선언한 기대 상태는 그 라벨 표에서 유도된 값과 같다', () => {
    for (const notice of design.withAxis) {
      expect(notice.expectedOpeningState, `${notice.noticeNumber} 의 선언과 유도가 어긋난다`).toBe(
        notice.derivedOpeningState,
      );
    }
  });

  /**
   * 잠정 1위 축도 같은 꼴로 본다(cr MEDIUM-1). 유도가 `bidders` 의 순위 1 계수를 보므로 **동가
   * 1위를 만드는 변이**가 선언과 어긋나 붉어진다 — 「투찰 행 셋에 유일한 순위 1」이 왜 설계인지가
   * 그 자리에 선다.
   */
  it('잠정 1위 축의 선언도 유도와 같다 — 세 묶음 전수', () => {
    for (const notice of design.all) {
      expect(
        notice.expectedProvisionalState,
        `${notice.noticeNumber} 의 잠정 축 선언과 유도가 어긋난다`,
      ).toBe(notice.derivedProvisionalState);
    }
    // 승격된 공고는 **결정적으로** 잠정 1위가 선다(연령 게이트가 오늘 무력이므로).
    expect(
      design.withAxis.filter((one) => one.promoted).map((one) => one.expectedProvisionalState),
    ).toStrictEqual(design.withAxis.filter((one) => one.promoted).map(() => 'DETERMINED'));
  });
});

describe('ⓓ fixture 둘의 교차 등식', () => {
  /**
   * 공고 목록 fixture 가 내는 (**공고 키** → 업무 오퍼레이션).
   *
   * **번호가 아니라 쌍으로 쥔다**(cr LOW): 같은 번호의 차수 둘이 들어오면 번호 키의 `Map` 은
   * 뒤 항목으로 **조용히 덮이고**, 그 둘의 `operation` 이 다른 날 이 등식이 엉뚱한 쪽을
   * 비교한다. 개찰 축 설계는 차수를 [NOTICE_ROUND] 하나로 고정하므로 조회도 그 값을 읽는다.
   *
   * 키는 **꼴을 묻지 않는** [rawKeyOf] 로 짓는다 — 이 줄은 `describe` 본문이라 수집 시점에 돈다.
   */
  const collected = new Map(noticeList.items.map((item) => [rawKeyOf(item), item.operation]));
  const designKeyOf = (notice) => pairKey(notice.noticeNumber, NOTICE_ROUND);

  it('개찰 축을 받는 공고는 공고 목록에도 있고 **같은 업무**의 오퍼레이션으로 들어온다', () => {
    for (const notice of design.withAxis) {
      const operation = collected.get(designKeyOf(notice));
      expect(operation, `${designKeyOf(notice)} 가 공고 목록 fixture 에 없다 — NOTICE_ABSENT 가 된다`).toBeDefined();
      expect(operation, `${designKeyOf(notice)} 의 업무가 개찰 축 설계와 갈린다`).toBe(
        notice.noticeListOperation,
      );
    }
  });

  it('개찰 축 **없이** 서는 갈래의 공고는 공고 목록에만 있다', () => {
    for (const notice of design.noticeAxisOnly) {
      expect(collected.has(designKeyOf(notice)), `${designKeyOf(notice)} 가 공고 목록 fixture 에 없다`).toBe(
        true,
      );
      expect(
        design.withAxis.some((one) => one.noticeNumber === notice.noticeNumber),
        `${notice.noticeNumber} 에 개찰 축이 붙으면 그 갈래가 사라진다`,
      ).toBe(false);
    }
  });

  it('공고 목록 fixture 의 오퍼레이션이 **출하 기본 표 안**이다', () => {
    const shipped = shippedNoticeListOperations();

    // 개찰 축과 같은 사유의 등식이다 — `02` 개편이 이 이름을 바꿨을 때 fixture 는 옛 이름을
    // 들고 있었고 fake 가 404 를 내 수집이 **조용히 0건**이었다(PR #130).
    expect(new Set(Object.values(shipped)).size, '출하 기본 표가 비었다').toBeGreaterThan(0);
    for (const operation of new Set(noticeList.items.map((item) => item.operation))) {
      expect(Object.values(shipped), `${operation} 가 출하 기본 표에 없다 — fake 가 404 를 낸다`).toContain(
        operation,
      );
    }
    // 개찰 축 설계가 쓰는 업무의 공고 목록 경로도 같은 표에서 나온다.
    for (const notice of design.withAxis) {
      expect(shipped[notice.division]).toBe(notice.noticeListOperation);
    }
  });

  it('공고 축 수집이 부를 업종이 fixture 에서 나온다 — 설계가 쓰는 업무가 모두 든다', () => {
    const categories = noticeCollectionCategories(noticeList);

    // fixture 에 공고가 **있는 것**과 수집이 그 오퍼레이션을 **부르는 것**은 다르다. 리터럴로
    // 적힌 업종 목록은 fixture 가 늘어도 따라오지 않아 새 공고가 `NOTICE_ABSENT` 가 된다.
    for (const notice of design.withAxis) {
      expect(
        categories,
        `업무 ${notice.division} 를 수집이 부르지 않으면 ${notice.noticeNumber} 는 NOTICE_ABSENT 다`,
      ).toContain(notice.division);
    }
    // **음성 대조 둘.** 앞 판은 이 자리에 `…Cnstwk02` 를 썼는데 `02` 개편이 그것을 **출하 이름으로
    // 만들어** 대조가 조용히 공허해졌다(이 라운드에서 실제로 붉어져 잡혔다). 그래서 ⓐ 옛 이름
    // — 개편 뒤 미등재가 된 현실의 드리프트 — 과 ⓑ 어느 개편에서도 이름이 될 수 없는 값을 함께 둔다.
    expect(() =>
      noticeCollectionCategories({ items: [{ operation: 'getBidPblancListInfoCnstwk' }] }),
    ).toThrow(/등재 밖 오퍼레이션/u);
    expect(() =>
      noticeCollectionCategories({ items: [{ operation: 'SYN-NOT-AN-OPERATION' }] }),
    ).toThrow(/등재 밖 오퍼레이션/u);
  });

  /**
   * **차수와 무관한 번호 술어로 본다**(M19 후속 — W-3). 이 갈래는 「공고 행 자체가 없다」이므로
   * 신원이 쌍으로 넓어진 뒤에도 묻는 것은 **번호**다. 앞 판은 쌍 키의 `Map` 에 번호를 물어
   * (`collected.has('SYN-M9-OPEN-NEVER')`) 언제나 거짓이었다 — 그 공고를 공고 목록 fixture 에
   * 심어도 초록이었다(실측). 쌍으로 물으면 차수를 달리한 항목이 지나가므로 쌍으로 좁히지도 않는다.
   *
   * **모집단 둘을 먼저 센다**(M19 후속 r1 — cr L-2). `uncollected` 가 비면 `for` 가 한 번도 돌지
   * 않아 이 단언이 **다시 공허해진다** — 19C 에서 죽은 사유와 같은 꼴이다. 공고 목록 쪽도 같다:
   * 비면 「없다」가 거저 참이다. 두 수를 지역에서 세어 그 자리를 막는다(형제 test 들의 관례다).
   *
   * **견주는 자리는 둘**이다(cr N-1 — 이름을 본문에 맞췄다): 공고 목록 fixture 와, 개찰 축이
   * 붙는 갈래 · 공고 축만 서는 갈래. `design.all` 로 넓히지 않는 것은 그 집합이 **이 갈래 자신**을
   * 담아 술어가 늘 참이 되기 때문이다.
   */
  it('수집되지 않는 갈래의 공고는 공고 목록 fixture 에도 다른 갈래에도 없다', () => {
    const elsewhere = [...design.withAxis, ...design.noticeAxisOnly];

    expect(design.uncollected.length, '수집되지 않는 갈래가 비었다 — 아래가 공허하다').toBeGreaterThan(0);
    expect(noticeList.items.length, '공고 목록 fixture 가 비었다 — 아래 「없다」가 거저 참이다').toBeGreaterThan(0);
    expect(elsewhere.length, '견줄 갈래가 없다 — 아래 「없다」가 거저 참이다').toBeGreaterThan(0);

    for (const notice of design.uncollected) {
      expect(
        noticeList.items.some((item) => item.fields.bidNtceNo === notice.noticeNumber),
        `${notice.noticeNumber} 가 수집되면 그 갈래가 사라진다`,
      ).toBe(false);
      expect(
        elsewhere.some((one) => one.noticeNumber === notice.noticeNumber),
        `${notice.noticeNumber} 가 다른 갈래에도 서면 그 갈래가 사라진다`,
      ).toBe(false);
    }
  });
});

describe('ⓔ fixture 의 모양 — 병합 합집합이 접은 본문을 잡는다', () => {
  /**
   * **왕복 바이트 등식**이 중복 키를 잡는 기제: 중복 키는 `JSON.parse` 가 **조용히 접고**(뒤가
   * 이긴다) 재직렬화는 한 벌만 내므로 원본보다 짧아진다. 깊이와 무관하고 들여쓰기를 추측하지
   * 않는다 — `_provenance` 안쪽이든 어디든 잡는다.
   *
   * **배열 중복은 이 등식이 잡지 못한다**(실측으로 갈랐다 — 복제된 항목은 파싱에서 살아남아 왕복이
   * 통과한다). 그 축은 아래 계수 등식이 지고, 둘은 서로를 대신하지 못한다.
   *
   * 비용은 **정규 포맷이 래칫이 되는 것**이다 — 한 줄 객체로 손편집하면 그 자체로 붉다. 저장소
   * 선례(`api:types:check` 의 바이트 등식)와 같은 꼴이고, 처방을 실패 문면에 담는다.
   */
  it('두 fixture 가 정규 JSON 과 바이트 동일하다 — 중복 키가 여기서 멈춘다', () => {
    for (const name of FIXTURE_NAMES) {
      const raw = readFileSync(resolve(here, 'fixtures', name), 'utf8');

      expect(
        canonicalJson(raw),
        `${name} 이 정규 JSON 과 다르다 — 병합이 중복 키를 접었거나 손편집이 포맷을 벗어났다.\n` +
          '  다시 쓰기(web 에서): node -e \'const f=process.argv[1],fs=require("fs");' +
          'fs.writeFileSync(f,JSON.stringify(JSON.parse(fs.readFileSync(f,"utf8")),null,2)+"\\n")\' ' +
          `e2e/harness/fixtures/${name}`,
      ).toBe(raw);
    }
  });

  /**
   * 항목의 신원은 **번호와 차수의 쌍**이다 — 저장 층의 PK 가 그 쌍이고(`notice` 의
   * `PRIMARY KEY (notice_number, notice_round)`), 같은 번호의 다른 차수는 **다른 행**이다.
   *
   * **M19/19C 가 번호에서 쌍으로 넓혔다.** 그때까지 fixture 의 공고는 전부 차수 하나였고 번호가
   * 곧 신원이었는데, 19C 가 「같은 번호에 더 높은 차수가 수집돼 있다」를 세우려고 차수 둘을
   * 들였다. 넓힌 뒤에도 **복제된 항목은 그대로 멈춘다**(복사한 항목은 쌍까지 같다) — 그 사실은
   * 아래 자기 측정이 심은 복제로 잰다. 넓힘이 공허하지 않다는 것은 그 아래 witness 가 잰다.
   */
  it('공고 축 fixture 의 항목 수 == 서로 다른 공고 키 수 — 복제된 항목이 멈춘다', () => {
    const keys = noticeList.items.map(noticeKeyOf);

    expect(keys.length, '공고 축 fixture 가 비었다').toBeGreaterThan(0);
    expect(new Set(keys).size, `같은 공고 키가 두 항목으로 있다: ${keys.join(', ')}`).toBe(keys.length);
  });

  /**
   * **차수 꼴 술어가 계수 등식이 못 보는 것을 잡는다**(vr F-1 · 술어 자신의 측정).
   *
   * 쌍 계수 등식은 차수 **글자**를 읽지 않는다 — `"0"`·`"000 "`(끝 공백)을 심어도 쌍이 늘어
   * 계수는 그대로 같다(실측: 21/21 → 22/22 초록). 그 꼴은 저장 층 CHECK 가 거부하므로 수집이
   * 그 행을 세우지 못하고, 그 사실은 여정에 가서야 드러난다. 두 열로 적어 **각 술어가 무엇을
   * 보는지**를 못박는다: 왼쪽이 초록인데 오른쪽이 붉어야 이 열이 뜻을 가진다.
   *
   * **JSON 수가 셋째 꼴로 선 사유**(M19 후속 — W-1): `RegExp.test` 가 인자를 문자열로 바꾸므로
   * 꼴 검사만 걸려 있던 판에서 그 수는 **두 열을 모두** 지나갔다(실측). 왼쪽 열은 지금도 그
   * 심기에서 초록이므로 두 열의 뜻은 그대로다.
   */
  it('차수 꼴 술어가 계수 등식이 못 보는 세 꼴을 잡는다', () => {
    const sample = noticeList.items[0];
    expect(sample, '공고 축 fixture 가 비었다 — 아래 심기가 공허하다').toBeDefined();

    for (const malformed of ['0', '000 ', 100]) {
      const planted = { ...sample, fields: { ...sample.fields, bidNtceOrd: malformed } };
      // 왼쪽 열도 **꼴을 묻지 않는 같은 함수**로 짓는다(W-2) — 손으로 베낀 키 꼴이 여기 있었다.
      const pairs = [...noticeList.items, planted].map(rawKeyOf);

      // ① 계수 등식은 **이 꼴을 보지 못한다** — 이 줄이 붉어지면 아래 단언이 공허해진다.
      expect(
        new Set(pairs).size,
        `${JSON.stringify(malformed)}: 계수 등식이 이 꼴을 잡았다 — 두 열이 같은 것을 보고 있다`,
      ).toBe(pairs.length);

      // ② 꼴 술어가 잡는다 — **게이트가 실제로 쓰는 함수**를 부른다(사본으로 재지 않는다).
      expect(() => noticeKeyOf(planted), `${JSON.stringify(malformed)}: 꼴 술어가 이 차수를 받았다`).toThrow();
    }

    // 음성 대조 — 멀쩡한 차수는 그대로 지난다(전부를 거부하는 술어가 아니다).
    expect(noticeKeyOf(sample)).toBe(`${sample.fields.bidNtceNo}/${sample.fields.bidNtceOrd}`);
  });

  /** 넓힌 술어가 **실제로 그 쌍을 받고 있는가** — 차수 둘인 공고가 없으면 위 넓힘이 공허하다. */
  it('같은 번호의 차수 둘이 실제로 있다 — 넓힌 술어가 공허하지 않다', () => {
    const rounds = new Map();
    for (const item of noticeList.items) {
      const seen = rounds.get(item.fields.bidNtceNo) ?? new Set();
      seen.add(item.fields.bidNtceOrd);
      rounds.set(item.fields.bidNtceNo, seen);
    }
    const multiRound = [...rounds.entries()].filter(([, seen]) => seen.size > 1);

    expect(multiRound.length, '차수가 둘인 공고가 없다 — 번호 하나로 좁혀도 같은 답이다').toBeGreaterThan(0);
  });

  it('왕복 등식과 계수 등식이 **서로 다른 변이**를 잡는다(술어 자신의 측정)', () => {
    const raw = readFileSync(resolve(here, 'fixtures', 'notice-list.json'), 'utf8');

    // ① 키 중복 — 왕복이 잡고 계수는 못 잡는다.
    const dupKey = raw.replace('  "items": [', '  "_provenance": { "x": 1 },\n  "items": [');
    expect(canonicalJson(dupKey), '키 중복인데 왕복이 통과했다').not.toBe(dupKey);

    // ② 항목 복제 — 왕복은 통과하고 계수가 잡는다.
    const duplicated = JSON.parse(raw);
    duplicated.items.push(duplicated.items[0]);
    const dupItem = `${JSON.stringify(duplicated, null, 2)}\n`;
    expect(canonicalJson(dupItem), '배열 중복은 파싱에서 살아남으므로 왕복은 통과해야 한다').toBe(dupItem);
    const keys = duplicated.items.map(noticeKeyOf);
    expect(new Set(keys).size, '항목 복제인데 계수가 같다').not.toBe(keys.length);
  });
});

describe('라우팅 표와 행 생성', () => {
  const dateTime = (offsetDays) => `2026-11-0${Math.max(1, 9 + offsetDays)} 09:00:00`;
  const routes = openingAxisRouteTable(design, { dateTime });

  it('출하 기본 경로 전부에 라우트가 있고 그 밖의 경로는 없다', () => {
    const shipped = new Set(
      Object.values(OPENING_AXIS_OPERATIONS).flatMap((group) => Object.values(group)),
    );

    expect(new Set(routes.keys())).toStrictEqual(shipped);
  });

  it('개찰결과 목록은 그 업무의 공고만 내고 진행구분 부재를 **칸 부재**로 낸다', () => {
    const rows = routes.get(OPENING_AXIS_OPERATIONS.construction.openingResultListPath)(
      new URLSearchParams(),
    );
    const numbers = rows.map((row) => row.bidNtceNo);

    expect(new Set(numbers)).toStrictEqual(
      new Set(design.withAxis.filter((one) => one.division === 'construction').map((one) => one.noticeNumber)),
    );
    const absent = design.withAxis.find((one) => one.progressDivision === null);
    const row = rows.find((one) => one.bidNtceNo === absent.noticeNumber);
    expect(row, '진행구분 부재 갈래의 행이 없다').toBeDefined();
    expect('progrsDivCdNm' in row, '부재는 빈 문자열이 아니라 **칸이 없는 것**이다').toBe(false);
  });

  it('상세 축은 **요청한 공고**의 행만 낸다', () => {
    const detail = routes.get(OPENING_AXIS_OPERATIONS.shared.openingCompletePath);
    const mine = design.withAxis[0].noticeNumber;
    const rows = detail(new URLSearchParams({ bidNtceNo: mine }));

    expect(rows.length).toBeGreaterThan(0);
    expect(new Set(rows.map((row) => row.bidNtceNo))).toStrictEqual(new Set([mine]));
    expect(detail(new URLSearchParams({ bidNtceNo: 'SYN-NOT-A-NOTICE' }))).toStrictEqual([]);
  });

  it('투찰 행에 사업자등록번호·대표자명이 **없다**(D-7E-6)', () => {
    const rows = routes.get(OPENING_AXIS_OPERATIONS.shared.openingCompletePath)(
      new URLSearchParams({ bidNtceNo: design.withAxis[0].noticeNumber }),
    );

    for (const row of rows) {
      expect(Object.keys(row)).not.toContain('prcbdrBizno');
      expect(Object.keys(row)).not.toContain('prcbdrCeoNm');
    }
  });
});

describe('러너 계수 등식', () => {
  const expectation = promotionExpectation(design, {
    detailAxesPerNotice: shippedDetailAxisCounts(),
  });

  it('업무마다 표본틀·표본 크기가 설계의 공고 수와 같다', () => {
    expect(expectation.divisions.construction.frame).toBe(
      design.withAxis.filter((one) => one.division === 'construction').length,
    );
    expect(expectation.divisions.construction.sampled).toBe(expectation.divisions.construction.frame);
    // **읽은 묶음은 표본 안의 것뿐이다**(M16/16A 계약 갱신 ① — 한정이 질의에 있다). 앞 판의 기대는
    // `withAxis` 전부였고 그것이 CI 를 붉게 만든 자리다.
    const sampled = design.withAxis.filter((one) => one.promoted);
    expect(expectation.promotion.groupsRead).toBe(sampled.length);
    // **표본 밖 갈래는 구조적으로 0** 이고, 그래서 항등식이 `읽은 묶음 == 승격` 으로 좁아진다.
    expect(expectation.promotion.outsideSample, '질의가 표본 밖을 읽지 않으므로 그 갈래에 셀 것이 없다').toBe(0);
    // 앞 판의 셋째 줄은 `promoted + outsideSample == sampled.length` 라는 **합의 꼴**이었다 — 바로 위에서
    // `outsideSample` 을 0 으로 못박았으므로 그 합은 `promoted == sampled.length` 와 같고, 합의 꼴은 있지도
    // 않은 교차 대조를 암시한다(vr r2 G4). 같은 내용을 **직접** 적는다.
    //
    // 이 묶음의 세 단언이 재는 것은 「기대가 **설계에서** 유도된다」다 — 기대 함수의 내부가 아니라 설계의
    // `promoted` 표지에서 같은 규칙을 **다른 코드 경로로** 다시 세운다. 그래서 기대를 `withAxis` 전부로
    // 되돌리는 편집(CI 를 붉게 만든 그 꼴)이 여기서 선다. 러너 실측과의 대조는 여정이
    // `assertRunnerCounts` 로 한다.
    expect(expectation.promotion.promoted).toBe(sampled.length);
    // **비공허 대조** — 설계에 표본 **밖** 공고가 실제로 있다(그러지 않으면 위 0 이 「밖이 없어서 0」과
    // 구별되지 않는다). 그 공고들이 읽히지 않는 것이 이 등식의 내용이다.
    expect(
      design.withAxis.filter((one) => !one.promoted).length,
      '설계에 표본 밖 공고가 없으면 위 0 이 공허하다 — fixture 의 promotedDivisions 를 본다',
    ).toBeGreaterThan(0);
  });

  it('로그 줄의 계수가 기대와 같으면 지나가고 어긋나면 **줄 전문**과 함께 거부한다', () => {
    const line = 'opening-promote finished groupsRead=7 promoted=6 outsideSample=1 noUsableAxis=0';

    expect(() => assertRunnerCounts(line, { groupsRead: 7, promoted: 6, outsideSample: 1 }, '승격')).not.toThrow();
    expect(() => assertRunnerCounts(line, { promoted: 5 }, '승격')).toThrow(/promoted/u);
    expect(() => assertRunnerCounts(line, { promoted: 5 }, '승격')).toThrow(/groupsRead=7/u);
  });

  it('출력에서 그 줄 하나를 집는다 — 좁히지 않으면 뒤 줄의 값이 계수를 덮는다', () => {
    const output = [
      'opening-collection finished frame=6 sampled=6 detailCalls=24 exit=0',
      'opening-promote finished groupsRead=7 promoted=6 outsideSample=1',
    ].join('\n');

    expect(runnerLine(output, 'opening-collection finished', '수집')).toContain('frame=6');
    expect(() =>
      assertRunnerCounts(runnerLine(output, 'opening-collection finished', '수집'), { frame: 6 }, '수집'),
    ).not.toThrow();
    expect(() => runnerLine(output, 'snapshot finished', '추출')).toThrow(/그 자리까지 가지 못했다/u);
  });

  it('줄에 그 칸이 **없으면** 통과가 아니다', () => {
    expect(() => assertRunnerCounts('opening-promote finished promoted=6', { groupsRead: 7 }, '승격')).toThrow(
      /groupsRead/u,
    );
  });
});

/**
 * **원문 주소 칸은 이중체의 전건에 선다 — 빠지는 자리는 그 표본 하나뿐**(M18/18D 화면 걸음 · 계약 D-19).
 *
 * 실 응답은 그 칸을 **전건**에 싣는다(18D 계약의 칸 표). 이중체가 그보다 낡으면 화면 걸음 뒤
 * 기존 공고 전부가 「받음 · 주소 없음」이 되고, 주 여정이 **운영에 없을 꼴**을 재게 된다 — 실제로
 * 그렇게 돼서 여정 하나가 붉었다.
 *
 * **집합 등식으로 잠근다**(수가 아니라 집합이다): 그 칸이 없는 항목은 「주소 없음」을 재는 표본
 * **하나**여야 한다. 다음에 항목을 더하는 사람이 그 칸을 빠뜨리면 여기서 붉는다 — 여정이 아니라
 * 이 자리에서 먼저 말한다(여정은 자리를 기다려야 하고 5 분이 든다).
 */
describe('수집 이중체의 원문 주소 칸 (D-19)', () => {
  const fields = noticeList.items.map((one) => one.fields);
  const withoutUrl = fields.filter((one) => one.bidNtceDtlUrl === undefined).map((one) => one.bidNtceNo);

  it('모집단이 비지 않았다 — 아래 등식이 공허해지는 자리다', () => {
    expect(fields.length).toBeGreaterThan(10);
    expect(fields.filter((one) => one.bidNtceDtlUrl !== undefined).length).toBeGreaterThan(10);
  });

  it('그 칸이 없는 항목은 「주소 없음」 표본 하나다', () => {
    expect(withoutUrl).toStrictEqual(['SYN-18D-FACTS-NO-URL']);
  });

  /**
   * 값이 **서버의 닫힌 꼴**을 지난다 — 지나지 못하면 수집이 그 값을 버리고 화면은 주소를 모르는
   * 것과 같아진다(그 거부는 조용하지 않지만 여정에서는 「링크 0」으로만 보인다).
   */
  it('실은 값이 전부 허용 호스트의 https 주소다', () => {
    const urls = fields.map((one) => one.bidNtceDtlUrl).filter((one) => one !== undefined);

    expect(urls.length).toBe(fields.length - 1);
    for (const url of urls) {
      expect(url, url).toMatch(/^https:\/\/www\.g2b\.go\.kr[/?#]/u);
    }
  });

  /**
   * **「받은 글자 그대로」의 증인**(계약 D-21): 그 표본의 주소가 조립이 낼 글자와 **달라야** 실
   * 스택에서 둘을 가를 수 있다. 같으면 화면을 늘 조립하게 바꿔도 여정이 초록이다.
   */
  it('「주소 있음」 표본의 주소가 조립이 낼 글자와 다르다', () => {
    const full = fields.find((one) => one.bidNtceNo === 'SYN-18D-FACTS-FULL');
    const assembled =
      `https://www.g2b.go.kr/link/PNPE027_01/single/` +
      `?bidPbancNo=${full.bidNtceNo}&bidPbancOrd=${full.bidNtceOrd}`;

    expect(full.bidNtceDtlUrl).not.toBe(assembled);
    // 그런데 **같은 출처**다 — 화면의 출처 확인을 지나야 링크가 선다.
    expect(full.bidNtceDtlUrl.startsWith('https://www.g2b.go.kr/')).toBe(true);
  });
});
