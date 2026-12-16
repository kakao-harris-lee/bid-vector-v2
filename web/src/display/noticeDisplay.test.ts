import { describe, expect, it } from 'vitest';

import { absenceTextOf } from './absence';
import {
  NOTICES_RESULT_STATE_DISPLAY,
  NOTICE_STATUS_DISPLAY,
  SUGGESTIONS_RESULT_STATE_DISPLAY,
  SEARCH_LICENSE_NOT_JUDGED_TEXT,
  SUGGESTION_ORDER_CHOICES,
  SUGGESTION_ORDER_DEFAULT,
  SUGGESTION_ORDER_LABEL,
  SUGGESTION_LICENSE_UNCERTAIN_REASON_DISPLAY,
  SUGGESTION_LICENSE_VERDICT_DISPLAY,
  amountDisplayOf,
  KONEPS_ORIGIN,
  commonUnjudgedAxesOf,
  konepsNoticeDetailUrl,
  noticeLinkOf,
  noticeStatusDisplayOf,
  unjudgedAxesBeyond,
} from './noticeDisplay';
import { displayOrUnknown } from './stateDisplay';
import {
  LICENSE_UNCERTAIN_REASON_DISPLAY,
  LICENSE_VERDICT_DISPLAY,
} from './worksheetDisplay';

describe('화면 B 상태 표시 표 — 계약 enum 전수', () => {
  it('공고 검색의 빈 결과 두 뜻이 다른 문면이다', () => {
    expect(Object.keys(NOTICES_RESULT_STATE_DISPLAY).sort()).toStrictEqual(
      ['MATCHED', 'NOTHING_COLLECTED', 'NO_MATCH'].sort(),
    );
    expect(displayOrUnknown(NOTICES_RESULT_STATE_DISPLAY, 'NOTHING_COLLECTED').label).not.toBe(
      displayOrUnknown(NOTICES_RESULT_STATE_DISPLAY, 'NO_MATCH').label,
    );
  });

  /** D-7E-9 — 제안 목록의 「감시 조건 미설정」은 **API 상태**이고 화면이 추론하지 않는다. */
  it('제안 목록의 네 상태가 전부 표에 있다', () => {
    expect(Object.keys(SUGGESTIONS_RESULT_STATE_DISPLAY).sort()).toStrictEqual(
      ['MATCHED', 'NO_OPEN_NOTICES', 'WATCH_NOT_CONFIGURED', 'NO_MATCH'].sort(),
    );
    expect(displayOrUnknown(SUGGESTIONS_RESULT_STATE_DISPLAY, 'WATCH_NOT_CONFIGURED').label).toContain('감시 조건');
  });

  /**
   * **M18/18A D-10 — 표가 하나다.** 앞 판은 제안 쪽에 사본을 두어 같은 알약이 두 화면에서 갈릴
   * 수 있었고, 실제로 갈렸다. 이제 이 자리는 넓은 표(워크시트 응답)를 **제 좁은 키 타입으로**
   * 읽을 뿐이다 — 그래서 런타임 키 집합은 넓은 쪽이고, 좁음은 **타입**이 든다.
   *
   * 읽는 두 값의 거동은 그대로 잠근다: 제안 응답이 실을 수 있는 둘이 표에 있고, 판정 불가가
   * 미달의 어조를 쓰지 않는다.
   */
  it('제안 카드의 면허 판정이 워크시트와 같은 표에서 나온다', () => {
    expect(SUGGESTION_LICENSE_VERDICT_DISPLAY).toBe(LICENSE_VERDICT_DISPLAY);
    expect(SUGGESTION_LICENSE_UNCERTAIN_REASON_DISPLAY).toBe(LICENSE_UNCERTAIN_REASON_DISPLAY);
    for (const verdict of ['ELIGIBLE', 'UNCERTAIN'] as const) {
      expect(Object.hasOwn(SUGGESTION_LICENSE_VERDICT_DISPLAY, verdict), verdict).toBe(true);
    }
    expect(displayOrUnknown(SUGGESTION_LICENSE_VERDICT_DISPLAY, 'UNCERTAIN').tone).toBe('unjudged');
    expect(displayOrUnknown(SUGGESTION_LICENSE_VERDICT_DISPLAY, 'ELIGIBLE').tone).not.toBe('unjudged');
  });

  /**
   * **어휘의 출처는 한 자리이고 표가 그 전수에 이름을 준다**(M18/18C 화면 걸음 · 계약 D-2).
   *
   * 이 등식이 잠그는 것은 **둘째 손 목록이 생기지 않는다**는 사실이다: 선택지는 표의 키에서 나고,
   * 표는 생성 타입의 열거를 키로 받는다(값이 늘면 컴파일이 깨진다 — 타입 축은 test 가 아니라
   * 컴파일이 든다). 비공허 가드가 비교 앞에 선다 — 둘이 함께 비면 등식이 참이 된다.
   */
  it('선택지가 표의 키 전수와 같다', () => {
    expect(SUGGESTION_ORDER_CHOICES.length, '선택지가 비면 아래 등식이 공허하다').toBeGreaterThan(1);
    expect([...SUGGESTION_ORDER_CHOICES].sort()).toStrictEqual(Object.keys(SUGGESTION_ORDER_LABEL).sort());
  });

  /**
   * **이름표는 서버의 거동과 어긋나는 약속을 하지 않는다**(계약 D-7 — 그 정렬의 코드에서 읽었다).
   *
   * 금액이 없는 건은 **양방향 모두 뒤**이므로 「높은 순」도 「낮은 순」도 참이다. 그래서 이름표가
   * 금액의 **방향**만 말하고 「금액 없는 건은 …」 같은 약속을 덧붙이지 않는 것이 맞다 — 덧붙이면
   * 그 문장이 서버의 꼬리 규칙과 갈릴 자리가 생긴다.
   */
  /**
   * **이름표가 그 값의 방향을 말한다**(계약 D-7 · 변이 ⑥).
   *
   * 앞 판은 이름표가 **서로 다르고 비지 않는다**까지만 봤다 — 그래서 두 이름표를 **엇바꿔도**
   * 전건이 초록이었다(실측). 값마다 그 방향의 낱말을 못박는다. 이 표가 서버의 어휘에 이름을 주는
   * 자리이므로, 여기서 어긋나면 운영자가 고른 것과 받는 것이 반대가 된다.
   *
   * **끝에서 끝까지의 증인은 여정이 따로 든다** — 그 spec 은 조작을 **이름표로** 골라 응답이 그
   * 방향으로 단조인지 본다(이 단언은 글자를, 그 단언은 거동을 잡는다).
   */
  it.each([
    { 값: 'BASE_AMOUNT_DESC' as const, 방향: '높은', 반대: '낮은' },
    { 값: 'BASE_AMOUNT_ASC' as const, 방향: '낮은', 반대: '높은' },
  ])('이름표가 그 값의 방향을 말한다 — $값', ({ 값, 방향, 반대 }) => {
    expect(SUGGESTION_ORDER_LABEL[값]).toContain(방향);
    expect(SUGGESTION_ORDER_LABEL[값]).not.toContain(반대);
  });

  it('이름표가 방향만 말하고 값마다 다르다', () => {
    const labels = Object.values(SUGGESTION_ORDER_LABEL);

    expect(new Set(labels).size, '두 값이 같은 이름을 쓴다').toBe(labels.length);
    for (const label of labels) {
      expect(label, label).not.toContain('없');
      expect(label.trim(), '빈 이름표').not.toBe('');
    }
    // 기본 값의 이름이 마감 축을 말한다(그 차례가 원천의 순서 그대로라는 서버의 사실).
    expect(SUGGESTION_ORDER_LABEL[SUGGESTION_ORDER_DEFAULT]).toContain('마감');
  });

  /**
   * **U-3 — 이 목록은 면허 판정을 싣지 않는다.** `NoticeSummary` 에 `licenseVerdict` 칸이 아예
   * 없으므로 「판정 보류」는 사실이 아니었고, 물음표는 곧 풀릴 것처럼 읽혔다(지침 §3).
   */
  it('검색 결과 카드의 자격 문면이 보류라고 말하지 않는다', () => {
    expect(SEARCH_LICENSE_NOT_JUDGED_TEXT).toBe('이 목록은 면허 판정을 싣지 않습니다');
    expect(SEARCH_LICENSE_NOT_JUDGED_TEXT).not.toContain('보류');
    expect(SEARCH_LICENSE_NOT_JUDGED_TEXT).not.toContain('?');
  });
});

/**
 * **공고 상태는 계약이 enum 으로 적지 않는다**(`NoticeSummary.status` 가 `type: string`) —
 * 그래서 이 축만 `tsc` 가 전수를 보장하지 못한다. 알려진 값에는 문면을 주고, **모르는 값은
 * 서버가 준 코드를 그대로** 보인다(문면을 지어내지 않는다). 알려진 제한으로 등재한다.
 */
describe('공고 상태 — 계약이 enum 이 아닌 축', () => {
  it('알려진 값에는 문면이 있다', () => {
    expect(noticeStatusDisplayOf('Open').label).toBe('입찰 중');
    expect(Object.keys(NOTICE_STATUS_DISPLAY)).toContain('Closed');
  });

  /**
   * **상태에 부재 어조를 쓰지 않는다**(M18/18R-1 · 사후 리뷰 M-24). 어조 다섯은 **사실의
   * 종류**를 가르는 축이고 취소는 서버가 준 확정된 상태다 — 부재 어조를 상태에 쓰면 「없음」과
   * 「아직 판정하지 않음」이 「미달」로 읽히지 않게 색을 가른 그 규율이 무너진다.
   *
   * 전수로 센다: 취소 하나만 보면 다음 상태가 같은 길로 들어온다.
   */
  it('상태 표의 어느 값도 부재 어조를 쓰지 않는다', () => {
    const absent = Object.entries(NOTICE_STATUS_DISPLAY).filter(([, display]) => display.tone === 'absent');

    expect(Object.keys(NOTICE_STATUS_DISPLAY).length, '표가 비면 아래가 공허하다').toBeGreaterThan(3);
    expect(absent.map(([status]) => status)).toStrictEqual([]);
  });

  /**
   * v r2 L-8 — 모르는 코드를 **중립 배지**로 내면 아는 라벨처럼 보인다. 미지 상태의 관례를
   * `unknownStateDisplay` 하나로 모았으므로 코드를 싣되 어조가 「아직 판정하지 않음」이다.
   */
  it('모르는 값은 서버가 준 코드를 싣고 미지 어조로 보인다', () => {
    const unknown = noticeStatusDisplayOf('SomeFutureStatus');

    expect(unknown.label).toContain('SomeFutureStatus');
    expect(unknown.tone).toBe('unjudged');
  });
});

/** 「값이 없으면 빈 자리(가짜 기본값 금지)」 — §6.5. 0 원도, 「미정」도 지어내지 않는다. */
describe('기초금액 표시', () => {
  it('금액과 basis·과세·provenance 가 함께 보인다', () => {
    const shown = amountDisplayOf({
      baseAmountWon: 1_200_000_000,
      baseAmountCurrency: 'KRW',
      baseAmountBasis: 'BASE_AMOUNT',
      baseAmountVatTreatment: 'UNKNOWN',
      baseAmountProvenance: 'PUBLISHED',
    });

    expect(shown.present).toBe(true);
    expect(shown.amount).toBe('1,200,000,000원');
    // 부속 세 칸은 **표의 문면**이다(M9 D-3) — 통화는 금액 글자가 이미 들었으므로 여기 없다.
    expect(shown.provenance).toBe('기초금액 · 과세 구분 모름 · 공고 게시값');
    for (const token of ['BASE_AMOUNT', 'UNKNOWN', 'PUBLISHED']) {
      expect(shown.provenance, `${token} 이 화면 문면에 남았다`).not.toContain(token);
    }
  });

  it('금액이 없으면 0 이 아니라 부재 어휘다', () => {
    const shown = amountDisplayOf({
      baseAmountWon: null,
      baseAmountCurrency: null,
      baseAmountBasis: null,
      baseAmountVatTreatment: null,
      baseAmountProvenance: null,
    });

    expect(shown.present).toBe(false);
    expect(shown.amount).toBe(absenceTextOf('notSent'));
    expect(shown.amount).not.toMatch(/0/);
  });
});

// D-day 의 test 는 **`timeDisplay.test.ts` 로 옮겼다**(M9 D-1·D-2) — 판정 함수가 그 모듈로
// 갔으므로 단언도 함께 간다(여기 남기면 두 자리가 같은 주장을 하고 한쪽이 먼저 낡는다).

/**
 * **미판정 축의 교집합·차집합**(M18/18B D-6′).
 *
 * 화면이 「카드마다 같은가」를 **묻지 않는다**: 공통을 머리에, 그 밖을 카드에 두면 전부 같은
 * 오늘과 갈리는 날 모두에서 계약의 두 문장이 참이다. 그 술어를 여기서 잠근다.
 */
describe('미판정 축 — 공통과 그 밖 (D-6′)', () => {
  const row = (axes: readonly string[]) => ({ unjudgedAxes: axes });

  it('전부 같으면 공통이 그 전부다 — 서버가 준 차례 그대로', () => {
    const axes = ['QUAL_08_REGION', 'QUAL_10_PERFORMANCE', 'QUAL_11_CONSTRUCTION_CAPACITY'];

    expect(commonUnjudgedAxesOf([row(axes), row(axes), row(axes)])).toStrictEqual(axes);
  });

  /** **정렬하지 않는다** — 계약이 「선언 순서를 유지한다」고 적은 축을 화면이 흔들지 않는다. */
  it('차례를 다시 정하지 않는다', () => {
    const axes = ['QUAL_11_CONSTRUCTION_CAPACITY', 'QUAL_08_REGION'];

    expect(commonUnjudgedAxesOf([row(axes), row(axes)])).toStrictEqual(axes);
  });

  it('갈리면 공통은 교집합이다', () => {
    expect(
      commonUnjudgedAxesOf([
        row(['QUAL_08_REGION', 'QUAL_10_PERFORMANCE']),
        row(['QUAL_08_REGION', 'QUAL_11_CONSTRUCTION_CAPACITY']),
      ]),
    ).toStrictEqual(['QUAL_08_REGION']);
  });

  it('겹치는 것이 없으면 공통이 비어 있다', () => {
    expect(commonUnjudgedAxesOf([row(['QUAL_08_REGION']), row(['QUAL_10_PERFORMANCE'])])).toStrictEqual([]);
  });

  /**
   * **카드가 없으면 공통도 없다.** 공집합의 교집합을 「전부」로 두면 목록이 빈 자리에서 머리가
   * 축 셋을 말한다 — 그 공고들이 있지도 않다.
   */
  it('카드가 없으면 공통이 비어 있다', () => {
    expect(commonUnjudgedAxesOf([])).toStrictEqual([]);
  });

  it('한 장이면 그 장의 전부가 공통이다', () => {
    expect(commonUnjudgedAxesOf([row(['QUAL_08_REGION'])])).toStrictEqual(['QUAL_08_REGION']);
  });

  it('그 밖의 축은 공통을 뺀 것이고 차례를 지킨다', () => {
    expect(
      unjudgedAxesBeyond(['QUAL_08_REGION'], ['QUAL_11_CONSTRUCTION_CAPACITY', 'QUAL_08_REGION', 'QUAL_10_PERFORMANCE']),
    ).toStrictEqual(['QUAL_11_CONSTRUCTION_CAPACITY', 'QUAL_10_PERFORMANCE']);
  });

  /**
   * **두 자리를 합치면 그 카드의 전수다** — 옮기면서 **잃는 축이 없다**는 것이 이 묶음의 요점이고,
   * 교집합을 한 축이라도 빠뜨리는 변이가 이 자리에서 붉는다.
   */
  it('머리와 카드를 합치면 그 카드가 받은 전수다', () => {
    const rows = [
      row(['QUAL_08_REGION', 'QUAL_10_PERFORMANCE']),
      row(['QUAL_08_REGION', 'QUAL_11_CONSTRUCTION_CAPACITY']),
    ];
    const common = commonUnjudgedAxesOf(rows);

    for (const one of rows) {
      expect([...common, ...unjudgedAxesBeyond(common, one.unjudgedAxes)].sort()).toStrictEqual(
        [...one.unjudgedAxes].sort(),
      );
    }
  });
});

describe('공고 원문으로 가는 길 — 세 갈래 (D-14 · D-15)', () => {
  const observed = {
    noticeNumber: 'R26BK01662455',
    noticeRound: '000',
    noticeFactsState: 'OBSERVED',
  } as const;
  const received = `${KONEPS_ORIGIN}/link/PNPE027_01/single/?bidPbancNo=R26BK01662455&bidPbancOrd=000`;

  it('받은 공고의 주소는 글자 그대로 쓴다 — 고치거나 덧붙이지 않는다', () => {
    const link = noticeLinkOf({ ...observed, noticeDetailUrl: received });

    expect(link).toStrictEqual({ kind: 'received', href: received });
  });

  it('받은 주소가 조립 주소와 달라도 받은 쪽을 쓴다 — 화면이 조립하지 않는다', () => {
    const other = `${KONEPS_ORIGIN}/link/OTHER_01/single/?x=1`;

    const link = noticeLinkOf({ ...observed, noticeDetailUrl: other });

    expect(link).toStrictEqual({ kind: 'received', href: other });
    // 같은 공고의 조립 주소와 **다르다** — 이 단언이 없으면 「조립과 같은 값」이어도 초록이다.
    expect(other).not.toBe(konepsNoticeDetailUrl(observed.noticeNumber, observed.noticeRound));
  });

  it('아직 받지 못한 공고는 조립 주소 그대로다 — 걷으면 지금 되는 넘김이 사라진다', () => {
    const link = noticeLinkOf({
      noticeNumber: 'OLD-1',
      noticeRound: '000',
      noticeFactsState: 'NOT_OBSERVED',
      noticeDetailUrl: null,
    });

    expect(link).toStrictEqual({ kind: 'assembled', href: konepsNoticeDetailUrl('OLD-1', '000') });
  });

  it('아직 받지 못한 공고는 주소가 실려 있어도 조립을 쓴다 — 갈래가 먼저다', () => {
    const link = noticeLinkOf({
      noticeNumber: 'OLD-2',
      noticeRound: '000',
      noticeFactsState: 'NOT_OBSERVED',
      noticeDetailUrl: received,
    });

    expect(link.kind).toBe('assembled');
  });

  it.each([
    { 꼴: '주소 없음(null)', url: null },
    { 꼴: '주소 없음(undefined)', url: undefined },
  ])('받은 공고에 주소가 없으면 쓸 수 없음이다 — $꼴', ({ url }) => {
    expect(noticeLinkOf({ ...observed, noticeDetailUrl: url })).toStrictEqual({ kind: 'unavailable' });
  });

  /**
   * **출처가 다른 주소는 쓰지 않는다**(계약 D-14 의 탐침). 서버의 검증을 지나지 않고 그 칸에 값이
   * 닿는 길에서 화면이 사용자를 임의의 주소로 보내지 않게 하는 자리다.
   *
   * 사용자 정보 꼴(`…@example.test`)이 이 표의 요점이다 — 글자만 보면 우리 출처로 **시작**하지만
   * 해석기는 호스트를 `example.test` 로 푼다. 글자 비교였다면 지나갔을 자리다.
   */
  it.each([
    { 꼴: '다른 스킴', url: 'javascript:alert(1)' },
    { 꼴: '다른 호스트', url: 'https://example.test/link/PNPE027_01/single/' },
    { 꼴: '사용자 정보로 호스트를 속인 꼴', url: `${KONEPS_ORIGIN}@example.test/link/` },
    { 꼴: '끝 점이 붙은 호스트', url: 'https://www.g2b.go.kr./link/' },
    { 꼴: '포트가 붙었다', url: 'https://www.g2b.go.kr:8443/link/' },
    { 꼴: '스킴이 http', url: 'http://www.g2b.go.kr/link/' },
    { 꼴: '상대 주소', url: '/link/PNPE027_01/single/' },
    { 꼴: '빈 글자', url: '' },
    { 꼴: '풀리지 않는 글자', url: 'https://[not-a-host' },
    // **해석기의 출처는 `blob:` 을 안쪽 주소의 출처로 푼다**(계약 D-26 · verifier F6) — 출처만
    // 견주면 이 꼴이 지나간다(그 입력의 출처가 그 상수와 **같다**). 스킴을 따로 보는 축의 증인이다.
    { 꼴: 'blob 꼴', url: `blob:${KONEPS_ORIGIN}/9f1c-ab20` },
  ])('출처가 그 하나가 아니면 쓸 수 없음이다 — $꼴', ({ url }) => {
    expect(noticeLinkOf({ ...observed, noticeDetailUrl: url })).toStrictEqual({ kind: 'unavailable' });
  });

  /** **양성 대조** — 위 표의 초록이 「전부 쓸 수 없음으로 떨어뜨린다」가 아님을 잰다. */
  it('같은 출처의 다른 경로는 지난다', () => {
    expect(noticeLinkOf({ ...observed, noticeDetailUrl: `${KONEPS_ORIGIN}/` }).kind).toBe('received');
  });

  /**
   * **「받은 글자 그대로」는 정규형이 아닌 입력으로 잰다**(계약 D-26 · verifier F7).
   *
   * 앞 판의 표본은 이미 정규형이라 `href` 를 싣게 바꿔도 **같은 글자**가 나왔다 — 그래서 그 단언이
   * 「그대로」를 재지 못했다. 해석기가 **고쳐 쓰는** 입력 둘로 잰다: 기본 포트를 명시한 꼴과
   * 대문자 호스트. 둘 다 해석기를 지나면 `:443` 이 사라지고 호스트가 소문자가 된다.
   */
  it.each([
    { 꼴: '기본 포트를 명시', url: 'https://www.g2b.go.kr:443/link/PNPE027_01/single/?x=1' },
    { 꼴: '대문자 호스트', url: 'https://WWW.G2B.GO.KR/link/PNPE027_01/single/?x=1' },
  ])('받은 글자를 고치지 않는다 — $꼴', ({ url }) => {
    const link = noticeLinkOf({ ...observed, noticeDetailUrl: url });

    expect(link).toStrictEqual({ kind: 'received', href: url });
    // 해석기를 지난 글자와 **다르다** — 이 줄이 없으면 위 단언이 정규형 입력에서 늘 참이다.
    expect(new URL(url).href).not.toBe(url);
  });

  /** 조립 함수가 그 한 출처를 쓴다 — 출처가 둘이 되지 않는다. */
  it('조립 주소도 같은 출처에서 난다', () => {
    expect(konepsNoticeDetailUrl('A', '000').startsWith(`${KONEPS_ORIGIN}/`)).toBe(true);
  });
});
