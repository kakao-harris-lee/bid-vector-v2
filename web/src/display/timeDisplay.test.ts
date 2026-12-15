import { describe, expect, it } from 'vitest';

import { absenceTextOf } from './absence';
import {
  ABSENT_INSTANT,
  DEADLINE_ABSENT_TEXT,
  DEADLINE_PAST_TEXT,
  DEADLINE_UNDER_ONE_MINUTE_TEXT,
  DEADLINE_UNREADABLE_TEXT,
  UNREADABLE_INSTANT,
  dayCountText,
  daysUntil,
  deadlineStampOf,
  instantDisplayOf,
  isPastDeadline,
  readClock,
  remainingTimeDisplayOf,
} from './timeDisplay';

/**
 * 시각 표기의 전수(M9/screen-display D-1). **네 갈래**가 다른 얼굴이다 — 읽힌 값 · 없는 값 ·
 * 읽히지 않은 값 · 상대 날 수.
 */
describe('절대 시각은 KST 로 보이고 초 이하를 버린다 (D-1)', () => {
  it('UTC 가 날을 넘기면 KST 의 날로 보인다 — 아홉 시간을 더해 센다', () => {
    expect(instantDisplayOf('2026-11-04T15:30:00Z').text).toBe('2026-11-05 00:30');
  });

  /** 1988 년 이후 한국에 일광절약시간이 없다 — 여름 날짜도 같은 오프셋이다. */
  it('여름 날짜에도 오프셋이 같다', () => {
    expect(instantDisplayOf('2026-07-15T15:00:00Z').text).toBe('2026-07-16 00:00');
  });

  /** **절삭이다 — 올림이 아니다.** 59.999 초가 다음 분으로 올라가면 마감 시각이 과장된다. */
  it('초 이하를 버린다 — 다음 분으로 올리지 않는다', () => {
    expect(instantDisplayOf('2026-11-05T00:30:59.999Z').text).toBe('2026-11-05 09:30');
  });

  it('오프셋을 달고 온 값도 같은 순간으로 읽는다', () => {
    expect(instantDisplayOf('2026-11-05T09:30:00+09:00').text).toBe('2026-11-05 09:30');
    expect(instantDisplayOf('2026-11-05T00:30:00Z').text).toBe('2026-11-05 09:30');
  });

  it('한 자리 수를 0 으로 채운다', () => {
    expect(instantDisplayOf('2026-01-02T00:05:00Z').text).toBe('2026-01-02 09:05');
  });

  /** 「같은 해 생략」은 하지 않는다(D-1) — 해가 빠진 날짜는 다음 해 공고와 구분되지 않는다. */
  it('해를 생략하지 않는다', () => {
    expect(instantDisplayOf('2026-11-05T00:30:00Z').text).toContain('2026');
  });

  it('자정은 00:00 이고 24:00 이 아니다', () => {
    expect(instantDisplayOf('2026-11-04T15:00:00Z').text).toBe('2026-11-05 00:00');
  });

  /** `<time dateTime>` 은 **기계 가독 원문**이다 — 거기까지 서식을 바꾸지 않는다. */
  it('읽힌 값은 원문을 기계 가독 칸에 그대로 든다', () => {
    const display = instantDisplayOf('2026-11-05T00:30:00Z');

    expect(display.kind).toBe('readable');
    expect(display.machine).toBe('2026-11-05T00:30:00Z');
  });
});

describe('없는 시각과 읽히지 않는 시각은 다른 얼굴이다 (D-1)', () => {
  it('없으면 없음 표지를 내고 기계 칸을 비운다', () => {
    for (const absent of [null, undefined]) {
      const display = instantDisplayOf(absent);

      expect(display.kind).toBe('absent');
      expect(display.text).toBe(ABSENT_INSTANT);
      expect(display.machine).toBeNull();
    }
  });

  /**
   * **문면을 축어로 적는다**(D-1 갱신 2026-11-05). 상수끼리 맞대면 글자가 바뀌어도 등식이
   * 참이다 — 그리고 이 글자는 **저장소의 다른 없음 자리와 같아야 하는 값**이라 그 사실을
   * 여기서 잠근다(시각 칸만 다른 말을 쓰면 이 slice 가 없애려는 불일치를 만든다).
   */
  it('없음 표지가 화면 전반의 부재 어휘에서 온다 — 이 모듈이 자기 글자를 들지 않는다', () => {
    expect(ABSENT_INSTANT).toBe(absenceTextOf('notSent'));
    expect(instantDisplayOf(null).text).toBe(absenceTextOf('notSent'));
    // **적재 중과 다른 글자다** — 시각 칸의 `null` 은 응답을 읽은 뒤의 사실이다(M14/14A ④).
    expect(ABSENT_INSTANT).not.toBe(absenceTextOf('notLoaded'));
  });

  /**
   * **조용한 빈칸을 만들지 않는다**(D-1). 읽히지 않은 값은 「서버가 안 보냈다」가 아니라
   * 「보낸 값을 읽지 못했다」이고, 그 둘이 같은 얼굴이면 운영자가 가릴 수 없다.
   */
  it('읽히지 않으면 보이는 표지를 내고 원문을 그대로 내지 않는다', () => {
    const display = instantDisplayOf('어제쯤');

    expect(display.kind).toBe('unreadable');
    expect(display.text).toBe(UNREADABLE_INSTANT);
    expect(display.text).not.toContain('어제쯤');
    expect(display.machine).toBeNull();
  });

  it('빈 문자열은 없는 값이 아니라 읽히지 않은 값이다', () => {
    expect(instantDisplayOf('').kind).toBe('unreadable');
  });

  /**
   * **오프셋이 없으면 읽지 않는다**(r1 cr M-3 · v L-4). `Date.parse` 는 오프셋 없는 date-time 을
   * **장비 지역 시각**으로 읽는다 — 그러면 「+9h 뒤 UTC 칸으로 읽어 장비 시간대를 배제」가
   * 깨지고, 「알 수 없음」이 아니라 **그럴듯한 틀린 시각**이 선다. 조용한 오답이 이 모듈이
   * 피하려는 바로 그것이다.
   */
  it('오프셋이 없는 값은 읽지 않는다 — 장비 시간대로 추측하지 않는다', () => {
    for (const naive of ['2026-11-13T17:28', '2026-11-13T17:28:00', '2026-11-13T17:28:00.000']) {
      expect(instantDisplayOf(naive).kind, `${naive} 을 읽어 버렸다`).toBe('unreadable');
    }
  });

  it('Z 와 숫자 오프셋은 둘 다 읽는다', () => {
    expect(instantDisplayOf('2026-11-05T00:30:00Z').kind).toBe('readable');
    expect(instantDisplayOf('2026-11-05T09:30:00+09:00').kind).toBe('readable');
    expect(instantDisplayOf('2026-11-05T09:30:00+0900').kind).toBe('readable');
    expect(instantDisplayOf('2026-11-04T19:30:00-05:00').kind).toBe('readable');
  });

  /**
   * **넘치는 날짜를 조용히 굴리지 않는다**(같은 지적). `Date.parse('2026-02-30T00:00:00Z')` 는
   * NaN 이 아니라 **3월 2일**이다 — 서버가 어긋난 값을 보낸 사실이 사라진다.
   */
  it('달력에 없는 날짜는 읽지 않는다 — 다음 달로 굴리지 않는다', () => {
    for (const invalid of ['2026-02-30T00:00:00Z', '2026-13-01T00:00:00Z', '2026-11-31T00:00:00Z']) {
      expect(instantDisplayOf(invalid).kind, `${invalid} 을 굴려 읽었다`).toBe('unreadable');
    }
  });

  it('윤년 2월 29일은 읽는다 — 왕복 검사가 참을 거부하지 않는다', () => {
    expect(instantDisplayOf('2028-02-29T00:00:00Z').kind).toBe('readable');
  });

  it('`daysUntil` 도 같은 입력을 세지 않는다', () => {
    const now = new Date('2026-10-29T00:00:00Z');

    expect(daysUntil('2026-11-13T17:28', now)).toBeNull();
    expect(daysUntil('2026-02-30T00:00:00Z', now)).toBeNull();
  });

  it('두 표지가 서로 다른 글자다', () => {
    expect(UNREADABLE_INSTANT).toBe('알 수 없음');
    expect(ABSENT_INSTANT).not.toBe(UNREADABLE_INSTANT);
  });
});

/**
 * D-day 는 요구표가 **클라이언트 계산으로 승인한 유일한 자리**(ⓐ 행)다 — 그래서 남은 날 수만
 * 계산하고 **상태 라벨은 계산하지 않는다**(마감 여부는 `status` 가 말한다, D-7E-4).
 *
 * 7E-1 때는 `noticeDisplay` 에 있었다. M9/screen-display D-1·D-2 로 **시각 축의 한 모듈**로
 * 옮겼다 — 상대 표기도 같은 모듈을 지난다.
 */
describe('마감 남은 날 — 클라이언트 계산의 경계', () => {
  const now = new Date('2026-10-29T00:00:00Z');

  it('마감이 있으면 남은 날을 센다', () => {
    expect(daysUntil('2026-10-31T00:00:00Z', now)).toBe(2);
    expect(daysUntil('2026-10-29T06:00:00Z', now)).toBe(0);
  });

  it('마감이 지났으면 음수를 내고 「마감」이라는 말을 만들지 않는다', () => {
    expect(daysUntil('2026-10-27T00:00:00Z', now)).toBe(-2);
  });

  /**
   * **같은 달력일 안의 지난 마감은 0 이다**(PR #132 cr L-1 — 주장을 고쳤다). 단언 둘은 그대로
   * 참이지만 **근거가 바뀌었다**: 앞 판은 「지난 쪽에 내림을 쓰면 몇 시간 전 마감이 하루
   * 과장된다」를 올림으로 막았고 그 기계는 이제 없다(달력일 차에는 어림이 없다). 옛 제목의
   * 명제도 **같은 달력일 안에서만** 참이다 — 바로 아래 describe 가 「한 시간 전 마감이 달력으로
   * 어제면 `D+1`」로 반례를 든다. 분기를 지울 때 test 는 남기고 **주장을 바꾼다**.
   */
  it('같은 달력일 안의 지난 마감은 0 이다', () => {
    // 2026-10-28T18:00Z 는 KST 10-29 03:00 — `now`(KST 10-29 09:00)와 같은 달력일이다.
    expect(daysUntil('2026-10-28T18:00:00Z', now)).toBe(0);
    // 달력일이 하루 앞이면 -1 이다(어림이 아니라 날짜가 다르다).
    expect(daysUntil('2026-10-27T18:00:00Z', now)).toBe(-1);
  });

  it('마감이 없으면 날 수가 없다 — 지어내지 않는다', () => {
    expect(daysUntil(null, now)).toBeNull();
    expect(daysUntil(undefined, now)).toBeNull();
  });

  it('읽히지 않는 마감으로 날을 세지 않는다', () => {
    expect(daysUntil('어제쯤', now)).toBeNull();
  });

  it('D-day 문면은 남은 쪽과 지난 쪽의 부호가 다르다', () => {
    expect(dayCountText(2)).toBe('D-2');
    expect(dayCountText(0)).toBe('D-0');
    expect(dayCountText(-2)).toBe('D+2');
  });

  it('날 수가 없으면 D-day 자리도 없다', () => {
    expect(dayCountText(null)).toBeNull();
  });
});

/**
 * **KST 달력일의 차다 — 남은 시간이 아니다**(M9/web-followups, `OPEN-M9-DDAY-CALENDAR`).
 *
 * 앞 판은 24시간으로 나눠 내림·올림했다. 그래서 운영자가 **달력을 보고 세는 날**과 어긋났다:
 * 23:00 에 이튿날 01:00 마감이면 달력으로 하루 뒤인데 `D-0` 이었다. 아래가 그 경계 전수다.
 */
describe('D-day 는 KST 달력일로 센다 (OPEN-M9-DDAY-CALENDAR)', () => {
  /** 23:00 KST(= 14:00Z) 에 **이튿날** 01:00 KST(= 16:00Z) 마감 — OPEN 이 지목한 자리다. */
  it('두 시간 뒤 마감이 달력으로 이튿날이면 D-1 이다', () => {
    const now = new Date('2026-11-06T14:00:00Z');

    expect(daysUntil('2026-11-06T16:00:00Z', now)).toBe(1);
  });

  /** 같은 달력일 안이면 **거의 하루**가 남아도 `D-0` 이다 — 오늘 마감이기 때문이다. */
  it('같은 달력일 안의 마감은 23시간 58분이 남아도 D-0 이다', () => {
    const now = new Date('2026-11-06T15:01:00Z');

    expect(daysUntil('2026-11-07T14:59:00Z', now)).toBe(0);
  });

  /** 거울상 — 한 시간 전 마감이 달력으로 **어제**면 `D+1` 이다(하루 과장이 아니라 달력 사실이다). */
  it('한 시간 전 마감이 달력으로 어제면 D+1 이다', () => {
    const now = new Date('2026-11-06T15:01:00Z');

    expect(daysUntil('2026-11-06T14:00:00Z', now)).toBe(-1);
  });

  /**
   * **자정 양쪽의 1 분**이 날을 가른다. 두 눈금이 같은 달력일/다른 달력일로 갈리는 가장 좁은
   * 자리라, 오프셋을 잘못 더하면 여기가 먼저 틀린다.
   */
  it('KST 자정 양쪽의 1 분이 날을 가른다', () => {
    const beforeMidnight = new Date('2026-11-06T14:59:00Z');
    const afterMidnight = new Date('2026-11-06T15:00:00Z');

    expect(daysUntil('2026-11-06T15:00:00Z', beforeMidnight)).toBe(1);
    expect(daysUntil('2026-11-06T15:00:00Z', afterMidnight)).toBe(0);
  });

  /** 여러 날은 **시각과 무관하게** 달력일 수로 센다 — 끝의 시·분이 날 수를 깎지 않는다. */
  it('여러 날도 달력일 수로 센다 — 시·분이 날 수를 깎지 않는다', () => {
    const now = new Date('2026-11-06T14:59:00Z');

    expect(daysUntil('2026-11-09T00:01:00Z', now)).toBe(3);
    expect(daysUntil('2026-11-03T23:59:00Z', now)).toBe(-2);
  });

  /**
   * **`-0` 자리가 없어졌다.** 앞 판은 `Math.ceil(-0.25)` 가 `-0` 이라 「지난 날」이 「남은 날」
   * 분기로 새고 표시가 `D+-0` 이 될 수 있었다. 달력일 차는 정수라 그 자리가 **구성상** 없다.
   */
  it('같은 달력일의 지난 마감도 양의 0 이다 — D+-0 꼴이 서지 않는다', () => {
    const now = new Date('2026-11-06T06:00:00Z');
    const days = daysUntil('2026-11-06T05:00:00Z', now);

    expect(days).toBe(0);
    expect(Object.is(days, -0), '-0 이 돌아왔다 — 표시가 D+-0 이 된다').toBe(false);
    expect(dayCountText(days)).toBe('D-0');
  });
});

/**
 * 벽시계를 읽는 자리가 **이 모듈 하나**다(`OPEN-7E-GATE-RESIDUAL` ⑨ 처방). 나머지
 * `src/screens`·`src/display` 는 lint 가 막는다 — 그 술어는 `eslint.config.js` 가 든다.
 */
describe('벽시계 읽기는 한 자리다', () => {
  /**
   * **이 파일도 시계 금지의 대상이다**(예외는 `timeDisplay.ts` 하나) — 그래서 기준을 `Date.now()`
   * 로 잡지 않고 **고정 시점의 파싱값**으로 잡는다. 「0 이나 고정 epoch 가 아니라 지금을 읽는다」가
   * 이 단언의 내용이다.
   */
  it('지금을 Date 로 낸다', () => {
    const read = readClock();

    expect(read).toBeInstanceOf(Date);
    expect(read.getTime()).toBeGreaterThan(Date.parse('2026-01-01T00:00:00Z'));
  });
});


describe('모바일 마감 도장과 카운트다운', () => {
  it('당일은 오늘·마감 시각·긴급 도장으로 보인다', () => {
    const display = deadlineStampOf('2026-12-08T01:00:00Z', new Date('2026-12-08T00:35:00Z'));

    expect(display).toMatchObject({ day: '오늘', time: '10:00 마감', tone: 'urgent' });
  });

  it('D-2 는 날짜·시각과 임박 도장, D-5 는 차분한 도장이다', () => {
    const now = new Date('2026-12-08T00:35:00Z');

    expect(deadlineStampOf('2026-12-10T05:00:00Z', now)).toMatchObject({
      day: 'D-2',
      time: '12-10 14:00',
      tone: 'soon',
    });
    expect(deadlineStampOf('2026-12-13T02:00:00Z', now)).toMatchObject({ shape: 'stamp', tone: 'calm' });
  });

  it('지난 달력일은 D+1 의 차분한 도장이고 작은 글자가 지났다고 말한다', () => {
    const display = deadlineStampOf('2026-12-07T01:00:00Z', new Date('2026-12-08T00:35:00Z'));

    expect(display).toMatchObject({ shape: 'stamp', kind: 'past', day: 'D+1', time: DEADLINE_PAST_TEXT, tone: 'calm' });
  });

  /**
   * **하루를 넘기면 날과 시각으로**(M18/18B D-8′ⓑ · 사후 리뷰 L-3 — 의도한 변화).
   *
   * 앞 판의 셋째 줄이 `24시간 14분` 이었다: 달력일이 **둘 이상**일 때만 날로 말했으므로 이튿날
   * 마감이 시·분 분기로 떨어졌다. 수가 틀리지는 않지만 사람이 세는 단위가 아니다.
   *
   * 술어가 **남은 시간**이지 달력일이 아니다 — 아래 마지막 두 줄이 그 구별의 증인이다: 같은
   * 달력일 차(D-1)인데 하나는 하루를 넘고 하나는 90분이다.
   */
  it('하루 안은 시·분이고 하루를 넘기면 날과 시각이다', () => {
    const now = new Date('2026-12-08T00:46:00Z');

    expect(remainingTimeDisplayOf('2026-12-08T01:00:00Z', now)).toMatchObject({ kind: 'readable', text: '14분' });
    expect(remainingTimeDisplayOf('2026-12-08T03:00:00Z', now).text).toBe('2시간 14분');
    // 24시간 14분 → 날과 시각. 시각은 **KST** 다(01:00Z = 10:00 KST).
    expect(remainingTimeDisplayOf('2026-12-09T01:00:00Z', now).text).toBe('D-1 · 10:00 마감');
    expect(remainingTimeDisplayOf('2026-12-10T01:00:00Z', now).text).toBe('D-2 · 10:00 마감');
  });

  /**
   * **한 분이 안 남은 마감은 「1분 미만」이다**(M18/18B D-24 · 18R-1 의 verifier 가 넘긴 것).
   *
   * 앞 판은 내림한 분을 그대로 써서 0 초과 60 초 미만을 **「0분」**으로 냈다 — 아직 넣을 수 있는
   * 순간에 「남은 시간 없음」으로 읽힌다. 경계 넷을 함께 잰다: 59 초 · 1 초 · 정확히 60 초 · 0.
   */
  it('한 분이 안 남으면 「1분 미만」이고, 경계 둘은 그 밖이다', () => {
    const now = new Date('2026-12-08T00:46:00Z');

    // 59초 — 「0분」이 아니라 낱말이다.
    expect(remainingTimeDisplayOf('2026-12-08T00:46:59Z', now)).toMatchObject({
      kind: 'readable',
      text: DEADLINE_UNDER_ONE_MINUTE_TEXT,
    });
    // 1초 — 같은 갈래다(그 갈래가 한 점이 아니다).
    expect(remainingTimeDisplayOf('2026-12-08T00:46:01Z', now).text).toBe(DEADLINE_UNDER_ONE_MINUTE_TEXT);
    // 정확히 60초 — 「1분」이다(이 갈래 밖).
    expect(remainingTimeDisplayOf('2026-12-08T00:47:00Z', now).text).toBe('1분');
    // 0 — 지난 마감이 가져간다(이 갈래가 그것을 삼키지 않는다).
    expect(remainingTimeDisplayOf('2026-12-08T00:46:00Z', now)).toMatchObject({
      kind: 'past',
      text: DEADLINE_PAST_TEXT,
    });
  });

  /**
   * **달력일이 아니라 남은 시간이 축이다**(D-8′ⓑ 의 음성 대조).
   *
   * 같은 달력일 차(D-1)에서 갈린다: 23:00 에 이튿날 00:30 마감은 **90분**이고 그때 「D-1」은
   * 사람이 세는 단위가 아니다. 술어를 달력일로 되돌리는 변이가 이 자리에서 붉는다.
   */
  it('이튿날이어도 하루 안이면 시·분으로 말한다', () => {
    // 23:00 KST = 14:00Z · 이튿날 00:30 KST = 15:30Z(같은 UTC 날)
    const now = new Date('2026-12-08T14:00:00Z');

    expect(remainingTimeDisplayOf('2026-12-08T15:30:00Z', now).text).toBe('1시간 30분');
    // 달력일로는 하루 뒤다 — 그 사실은 도장이 든다(이 칸의 축이 아니다).
    expect(daysUntil('2026-12-08T15:30:00Z', now)).toBe(1);
  });

  /** 경계가 **24시간 정각**이다 — 하한을 한 분 낮추거나 올리는 변이를 두 줄이 가른다. */
  it('24시간 정각부터 날과 시각이다', () => {
    const now = new Date('2026-12-08T00:00:00Z');

    expect(remainingTimeDisplayOf('2026-12-09T00:00:00Z', now).text).toBe('D-1 · 09:00 마감');
    expect(remainingTimeDisplayOf('2026-12-08T23:59:00Z', now).text).toBe('23시간 59분');
  });

  /**
   * **같은 날 이미 지난 마감**(사후 리뷰 M-1) — 앞 판은 달력일만 보아 아침에 끝난 공고를 저녁까지
   * 「오늘·긴급」으로 그렸고, 같은 순간에 카운트다운은 그것을 지났다고 말했다. 한 화면의 두 자리가
   * 서로 다른 사실을 말한 자리다.
   */
  it('당일 아침에 끝난 마감은 저녁에 급한 건으로 그리지 않는다', () => {
    const deadline = '2026-12-08T00:00:00Z'; // 09:00 KST
    const evening = new Date('2026-12-08T09:00:00Z'); // 18:00 KST

    expect(isPastDeadline(deadline, evening)).toBe(true);
    expect(deadlineStampOf(deadline, evening)).toMatchObject({
      shape: 'stamp',
      kind: 'past',
      day: 'D-0',
      time: DEADLINE_PAST_TEXT,
      tone: 'calm',
    });
    // **두 자리가 같은 답을 쓴다** — 어조와 카운트다운이 갈릴 자리가 없다.
    expect(remainingTimeDisplayOf(deadline, evening).kind).toBe('past');
  });

  it('마감이 없거나 읽히지 않으면 도장 꼴을 쓰지 않고 한 줄로 말한다', () => {
    const now = new Date('2026-12-08T00:46:00Z');

    expect(deadlineStampOf(null, now)).toStrictEqual({
      shape: 'line',
      kind: 'absent',
      text: DEADLINE_ABSENT_TEXT,
      machine: null,
    });
    expect(deadlineStampOf('어제쯤', now)).toStrictEqual({
      shape: 'line',
      kind: 'unreadable',
      text: DEADLINE_UNREADABLE_TEXT,
      machine: null,
    });
  });

  it('카운트다운이 없음·읽지 못함·지남을 서로 다른 값으로 낸다', () => {
    const now = new Date('2026-12-08T00:46:00Z');
    const read = [
      remainingTimeDisplayOf(null, now),
      remainingTimeDisplayOf('어제쯤', now),
      remainingTimeDisplayOf('2026-12-08T00:00:00Z', now),
    ];

    expect(read.map((one) => one.kind)).toStrictEqual(['absent', 'unreadable', 'past']);
    // 글자도 서로 달라야 한다 — 갈래만 가르고 같은 말을 하면 보는 사람에게는 같은 얼굴이다.
    expect(new Set(read.map((one) => one.text)).size).toBe(3);
  });

  /**
   * **표시층이 상태의 이름을 짓지 않는다**(D-7E-4 · 사후 리뷰 M-4) — 그 이름은 `status` 가 말한다.
   * 음성 대조: 어느 갈래에서도 그 낱말이 서지 않는다.
   */
  it('카운트다운이 상태 라벨을 만들지 않는다', () => {
    const now = new Date('2026-12-08T00:46:00Z');
    const texts = [
      remainingTimeDisplayOf(null, now).text,
      remainingTimeDisplayOf('어제쯤', now).text,
      remainingTimeDisplayOf('2026-12-08T00:00:00Z', now).text,
      remainingTimeDisplayOf('2026-12-08T01:00:00Z', now).text,
      remainingTimeDisplayOf('2026-12-10T01:00:00Z', now).text,
    ];

    expect(texts.filter((one) => one.includes(['마감', '됨'].join('')))).toStrictEqual([]);
  });

  it('읽지 못한 값은 지난 것으로 세지 않는다 — 다음 행동이 사라지지 않게', () => {
    const now = new Date('2026-12-08T00:46:00Z');

    expect(isPastDeadline(null, now)).toBe(false);
    expect(isPastDeadline('어제쯤', now)).toBe(false);
    expect(isPastDeadline('2026-12-10T01:00:00Z', now)).toBe(false);
  });
});
