/**
 * KST 시각과 D-day를 일관되게 표시한다. 화면의 벽시계 접근도 이 모듈로 제한한다.
 */
import { absenceTextOf, type AbsenceReason } from './absence';

const ABSENT_INSTANT_REASON: AbsenceReason = 'notSent';

/** 없는 시각 칸의 문면 — 위 사유의 글자다. 화면 전반의 부재 어휘와 **같은 출처**다. */
export const ABSENT_INSTANT = absenceTextOf(ABSENT_INSTANT_REASON);

/**
 * 읽히지 않은 시각의 문면 — **조용한 빈칸 금지**(D-1). 원문을 그대로 내지 않는다: 보낸 값을
 * 읽지 못한 것과 보내지 않은 것이 같은 얼굴이면 운영자가 그 둘을 가릴 수 없다.
 */
export const UNREADABLE_INSTANT = '알 수 없음';

/** 시각 한 칸의 세 갈래 — 읽힌 값 · 없는 값 · 읽히지 않은 값. */
export type InstantKind = 'readable' | 'absent' | 'unreadable';

export interface InstantDisplay {
  readonly kind: InstantKind;
  /** 화면에 보이는 문면. KST `YYYY-MM-DD HH:mm`(초 이하 절삭) 또는 위 두 상수. */
  readonly text: string;
  /**
   * `<time dateTime>` 에 실을 **기계 가독 원문**. 읽히지 않았으면 `null` 이다 — 읽지 못한 값을
   * 기계 칸에 실으면 보조기기·추출기가 그 값을 시각으로 읽는다.
   */
  readonly machine: string | null;
}

/**
 * KST 는 **UTC+9 고정**이다(1988 년 이후 일광절약시간이 없다). 그래서 시간대 자료(ICU)를 타지
 * 않고 고정 오프셋 산술로 센다 — 서식 게이트가 실행 환경의 자료 판본에 달려 있으면 게이트가
 * 아니기 때문이다(Node·브라우저·CI 러너의 ICU 가 서로 다른 판본일 수 있다).
 */
const KST_OFFSET_MILLIS = 9 * 60 * 60 * 1000;

function pad2(value: number): string {
  return String(value).padStart(2, '0');
}

/**
 * 오프셋을 더한 뒤 **UTC 칸으로 읽는다** — 그러면 실행 장비의 시간대 설정이 결과에 들어오지
 * 않는다(`getHours()` 는 들어온다).
 */
/**
 * KST 표기의 **조각**(M18/18R-2 · 사후 리뷰 L-1).
 *
 * 앞 판은 조각이 필요한 자리에서 완성된 글자를 **자리로 잘랐다**(`slice(11)`·`slice(5)`) — 그 서식이
 * 바뀌면 조용히 쓰레기 글자가 선다(같은 모듈이라 오늘은 안전하지만, 안전의 근거가 「같은 파일에
 * 있다」뿐이었다). 조각을 내는 자리를 두면 그 의존이 사라진다.
 *
 * 분까지만 읽는 것이 **절삭**이다 — 초를 어림해 분을 올리면 마감 시각이 과장된다.
 */
function kstPartsOf(millis: number): {
  readonly date: string;
  readonly monthDay: string;
  readonly time: string;
} {
  const shifted = new Date(millis + KST_OFFSET_MILLIS);
  const month = pad2(shifted.getUTCMonth() + 1);
  const day = pad2(shifted.getUTCDate());
  return {
    date: `${shifted.getUTCFullYear()}-${month}-${day}`,
    monthDay: `${month}-${day}`,
    time: `${pad2(shifted.getUTCHours())}:${pad2(shifted.getUTCMinutes())}`,
  };
}

function kstText(millis: number): string {
  const parts = kstPartsOf(millis);
  return `${parts.date} ${parts.time}`;
}

/** 시각 한 칸을 읽는 **유일한 자리**. 화면은 `*At` 원문 대신 이 반환값을 그린다(D-2). */
export function instantDisplayOf(at: string | null | undefined): InstantDisplay {
  if (at === null || at === undefined) {
    return { kind: 'absent', text: ABSENT_INSTANT, machine: null };
  }
  const millis = parseInstant(at);
  if (millis === null) {
    return { kind: 'unreadable', text: UNREADABLE_INSTANT, machine: null };
  }
  return { kind: 'readable', text: kstText(millis), machine: at };
}

/**
 * **읽을 수 있는 시각인가** — 한 자리에서 판정한다(r1 cr M-3 · v L-4). `Date.parse` 혼자서는
 * 둘을 못 막는다:
 *
 * ① **오프셋 없는 date-time** 은 명세상 **장비 지역 시각**이다. 그러면 `kstText` 의 「+9h 뒤
 *    UTC 칸으로 읽어 장비 시간대를 배제」가 깨지고 「알 수 없음」이 아니라 **그럴듯한 틀린
 *    시각**이 선다 — 조용한 오답이 이 모듈이 피하려는 바로 그것이다.
 * ② **달력에 없는 날짜**(`2026-02-30`)는 NaN 이 아니라 **다음 달로 굴러간다**. 서버가 어긋난
 *    값을 보낸 사실이 사라진다.
 *
 * ① 은 꼬리의 오프셋 표기로, ② 는 **왕복 검사**로 닫는다 — 읽은 순간을 ISO 로 되돌려 입력의
 * 날짜·시각 칸과 같은지 본다(굴러간 값은 되돌리면 다른 날짜가 된다).
 *
 * 현재 wire 값은 전부 Kotlin `Instant.toString()` 이라 `Z` 가 붙는다 — 이 판정은 그 전제를
 * **코드로** 적은 것이고, 전제가 깨지는 날 조용한 오답 대신 「알 수 없음」이 선다.
 */
const OFFSET_TAIL = /(?:Z|[+-]\d{2}:?\d{2})$/u;
const DATE_TIME_HEAD = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})/u;

function parseInstant(at: string): number | null {
  if (!OFFSET_TAIL.test(at)) {
    return null;
  }
  const millis = Date.parse(at);
  if (Number.isNaN(millis)) {
    return null;
  }
  const head = DATE_TIME_HEAD.exec(at);
  if (head === null) {
    // 오프셋은 있는데 날짜·시각 꼴이 아니다 — 이 계약의 시각 칸이 아니다.
    return null;
  }
  const [, year, month, day] = head;
  return isRealDate(Number(year), Number(month), Number(day)) ? millis : null;
}

/**
 * 그 **달력 날짜가 실제로 있는가**. `Date` 는 넘치는 칸을 조용히 굴리므로(2월 30일 → 3월 2일)
 * 되돌려 읽어 같은 칸이 나오는지 본다 — 굴러간 값은 여기서 갈린다.
 *
 * 순간을 통째로 왕복시키면 안 된다: `Date.UTC(2026, 1, 30)` 도 **같이 굴러서** 차이가 0 이다
 * (첫 판의 실측). 굴림을 재려면 **굴러간 쪽의 칸**을 입력과 맞대야 한다.
 */
function isRealDate(year: number, month: number, day: number): boolean {
  const probe = new Date(Date.UTC(year, month - 1, day));
  return (
    probe.getUTCFullYear() === year && probe.getUTCMonth() === month - 1 && probe.getUTCDate() === day
  );
}

const MILLIS_PER_DAY = 86_400_000;

/** 하루의 분 — 「하루를 넘게 남았는가」의 축이다(D-8′ⓑ). 달력일과 **다른 기계**다. */
const MINUTES_PER_DAY = 24 * 60;

/**
 * 그 순간이 **KST 의 어느 달력일인가** — epoch 로부터의 날 번호다. 오프셋을 더한 뒤 날로
 * 내림하므로 [kstText] 와 **같은 기계**를 쓴다(하나가 날을 넘겼는데 다른 하나가 안 넘기는 일이
 * 없다).
 */
function kstDayNumber(millis: number): number {
  return Math.floor((millis + KST_OFFSET_MILLIS) / MILLIS_PER_DAY);
}

/**
 * 마감까지 남은 날 — 요구표가 **클라이언트 계산으로 승인한 유일한 자리**(ⓐ 행)다. 「마감됨」
 * 같은 **상태 라벨은 만들지 않는다** — 그것은 `status` 가 말한다(D-7E-4). 마감이 없으면 날 수도
 * 없다.
 *
 * **KST 달력일의 차를 센다 — 남은 시간이 아니다**(`OPEN-M9-DDAY-CALENDAR`). 앞 판은 24시간으로
 * 나눠 남은 쪽은 내림, 지난 쪽은 올림이었다. 그래서 운영자가 **달력을 보고 세는 날**과 어긋났다:
 * 23:00 에 이튿날 01:00 마감이면 달력으로 하루 뒤인데 `D-0` 이었다.
 *
 * 달력일로 세면 그 **어림의 비대칭이 필요하지 않다** — 두 날 번호의 차는 정수이고, 그래서
 * 「반 나절은 아직 오늘」도 「몇 시간 전 마감을 하루로 세지 않는다」도 **구성상** 참이다
 * (7E-1 CR L-2 가 내림으로 막으려던 것이 여기서는 자리 자체가 없다). `-0` 분기도 사라진다.
 *
 * 거울상의 귀결을 적는다: 한 시간 전 마감이 달력으로 어제면 `D+1` 이다. 그것은 하루 과장이
 * 아니라 **마감일이 어제**라는 달력 사실이다.
 */
export function daysUntil(deadlineAt: string | null | undefined, now: Date): number | null {
  if (deadlineAt === null || deadlineAt === undefined) {
    return null;
  }
  // 같은 판정을 쓴다(r1 cr M-3) — 그리지 않는 값으로 날을 세면 D-day 만 조용히 틀린다.
  const deadline = parseInstant(deadlineAt);
  if (deadline === null) {
    return null;
  }
  return kstDayNumber(deadline) - kstDayNumber(now.getTime());
}

/** 날 수의 문면 — 날 수가 **있을 때**의 글자다(부르는 자리가 수를 쥐고 있다). */
function dayText(days: number): string {
  return days >= 0 ? `D-${days}` : `D+${-days}`;
}

/** D-day 문면 — 날 수가 없으면 **자리도 없다**(`null`). 상태 말은 여기서도 만들지 않는다. */
export function dayCountText(days: number | null): string | null {
  return days === null ? null : dayText(days);
}

/**
 * 마감 정보가 **없을 때**의 문면. 「마감」 한 낱말을 큰 글자에 두면 그 공고가 마감된 것으로
 * 읽힌다 — 없는 것과 끝난 것은 다른 사실이다.
 */
export const DEADLINE_ABSENT_TEXT = '마감 정보 없음';

/** 마감을 **읽지 못했을 때**의 문면 — 받지 못한 것과 읽지 못한 것을 가른다. */
export const DEADLINE_UNREADABLE_TEXT = '마감 알 수 없음';

/**
 * 마감의 **절대 시각 칸**이 보조기기에만 드는 라벨(M18/18R-2 · 계약 D-8 · 사후 리뷰 M-31).
 *
 * 그 칸은 「투찰 마감까지」로 이름 붙은 묶음 **안**에 산다 — 제 라벨이 없으면 보조기기가 남은
 * 시간과 이어 읽어 그 시각이 남은 시간의 일부로 들린다. 눈에는 보이지 않는다(곁의 수가 이미 그
 * 자리를 말한다). 글자를 **한 자리**에 두는 이유는 짝 단언이 같은 글자를 읽어야 하기 때문이다
 * (`NOTICE_AGENCY_LABEL` 과 같은 관례).
 */
export const DEADLINE_AT_LABEL = '마감 시각';

/**
 * 마감이 **지났다** — 이것은 **시각의 사실**이고 상태의 이름이 아니다. 「마감됨」은 여전히 짓지
 * 않는다(그것은 `status` 가 말한다, D-7E-4): 이 글자는 「그 순간이 지금보다 앞이다」만 말하고,
 * 공고가 마감인지 취소인지 재공고인지는 그 배지가 든다.
 */
export const DEADLINE_PAST_TEXT = '마감 지남';

/**
 * 남은 시간이 **0 초과 60 초 미만**인 마감의 문면(M18/18B D-24).
 *
 * 내림한 분(「0분」)은 「남은 시간 없음」으로 읽힌다 — 아직 넣을 수 있는 순간에 못 넣는다고
 * 읽는 쪽이 비싼 오독이므로 그 갈래만 낱말로 말한다. 지난 마감은 [DEADLINE_PAST_TEXT] 가 따로
 * 든다(0 은 여기 오지 않는다).
 */
export const DEADLINE_UNDER_ONE_MINUTE_TEXT = '1분 미만';

/**
 * 그 마감이 **지났는가** — 술어가 한 자리인 것이 요점이다.
 *
 * 앞 판은 어조와 다음 행동이 각자 **달력일**을 보았고(`daysUntil(…) === 0`), 그래서 아침에 끝난
 * 공고가 저녁까지 「오늘·급함」으로 그려지면서 붉은 담기 버튼을 달고 있었다 — 같은 순간에 다른
 * 함수는 그것을 지났다고 말했다. 달력일은 **날을 세는** 축이고 「지났는가」는 **순간**의 축이다.
 * 두 자리가 이 함수를 함께 부르므로 그 둘이 갈릴 자리가 없다.
 *
 * 읽히지 않는 값은 **거짓**으로 센다: 읽지 못한 것을 끝난 것으로 그리면 그 공고의 다음 행동이
 * 사라진다. 읽지 못했다는 사실은 그 자리의 부재 문면이 말한다.
 */
export function isPastDeadline(deadlineAt: string | null | undefined, now: Date): boolean {
  if (deadlineAt === null || deadlineAt === undefined) {
    return false;
  }
  const deadline = parseInstant(deadlineAt);
  return deadline !== null && deadline <= now.getTime();
}

/**
 * 마감 도장 — **도장 꼴로 그릴 값**과 **한 줄로 말할 사실**이 다른 갈래다.
 *
 * 마감이 없거나 읽히지 않으면 도장을 쓰지 않는다: 도장의 큰 글자는 D-day 를 말하는 자리이고,
 * 거기 「마감」이 서면 그 공고가 **마감되었다**로 읽힌다(앞 판이 그랬다).
 */
export type DeadlineStampDisplay =
  | {
      readonly shape: 'stamp';
      readonly kind: 'readable' | 'past';
      readonly day: string;
      readonly time: string;
      readonly tone: 'urgent' | 'soon' | 'calm';
      readonly machine: string;
    }
  | {
      readonly shape: 'line';
      readonly kind: 'absent' | 'unreadable';
      readonly text: string;
      readonly machine: null;
    };

/** 급함의 경계 — 달력일로 센 사흘 안이면 눈에 띄게 그린다. */
const DEADLINE_SOON_DAYS = 3;

export function deadlineStampOf(deadlineAt: string | null | undefined, now: Date): DeadlineStampDisplay {
  if (deadlineAt === null || deadlineAt === undefined) {
    return { shape: 'line', kind: 'absent', text: DEADLINE_ABSENT_TEXT, machine: null };
  }
  const deadline = parseInstant(deadlineAt);
  if (deadline === null) {
    return { shape: 'line', kind: 'unreadable', text: DEADLINE_UNREADABLE_TEXT, machine: null };
  }
  const parts = kstPartsOf(deadline);
  const days = kstDayNumber(deadline) - kstDayNumber(now.getTime());
  if (isPastDeadline(deadlineAt, now)) {
    /*
      큰 글자는 **달력의 사실**(`D+2` · 같은 날이면 `D-0`)이고 작은 글자가 지났다고 말한다.
      같은 날 지난 마감에 「오늘」을 쓰지 않는 것이 요점이다 — 아직 할 수 있는 일로 읽힌다.
    */
    return {
      shape: 'stamp',
      kind: 'past',
      day: dayText(days),
      time: DEADLINE_PAST_TEXT,
      tone: 'calm',
      machine: deadlineAt,
    };
  }
  return {
    shape: 'stamp',
    kind: 'readable',
    day: days === 0 ? '오늘' : dayText(days),
    // 조각을 **조각 내는 자리에서** 받는다 — 완성된 글자를 자리로 자르지 않는다(L-1).
    time: days === 0 ? `${parts.time} 마감` : `${parts.monthDay} ${parts.time}`,
    tone: days === 0 ? 'urgent' : days <= DEADLINE_SOON_DAYS ? 'soon' : 'calm',
    machine: deadlineAt,
  };
}

/**
 * 남은 시간 한 칸 — **갈래를 접지 않는다**.
 *
 * 앞 판은 「보내지 않음」과 「읽지 못함」을 같은 `null` 로 접었고, 부르는 자리가 그 하나를 「아직
 * 입력 전」으로 그렸다 — 서버가 보낸 값을 읽지 못한 경우에도 그렇게 적혔고, 같은 카드의 형제
 * 칸은 같은 입력에서 「알 수 없음」을 내고 있었다(한 카드가 두 사실을 말했다). 그리고 지난
 * 마감에 **상태 라벨**(「마감됨」)을 지었는데, 그것은 이 모듈이 스스로 금지한 일이다.
 *
 * 이제 갈래가 넷이고 글자는 전부 사전에서 온다 — 부르는 자리가 문면을 고르지 않는다.
 */
export interface RemainingTimeDisplay {
  readonly kind: InstantKind | 'past';
  readonly text: string;
}

export function remainingTimeDisplayOf(deadlineAt: string | null | undefined, now: Date): RemainingTimeDisplay {
  if (deadlineAt === null || deadlineAt === undefined) {
    return { kind: 'absent', text: DEADLINE_ABSENT_TEXT };
  }
  const deadline = parseInstant(deadlineAt);
  if (deadline === null) {
    return { kind: 'unreadable', text: DEADLINE_UNREADABLE_TEXT };
  }
  if (isPastDeadline(deadlineAt, now)) {
    return { kind: 'past', text: DEADLINE_PAST_TEXT };
  }
  const remainingMinutes = Math.floor((deadline - now.getTime()) / 60_000);
  /*
    **하루를 넘기면 날과 시각으로**(M18/18B D-8′ⓑ · 사후 리뷰 L-3).

    앞 판은 달력일이 **둘 이상**일 때만 날로 말했고, 그래서 이튿날 마감이 시·분 분기로 떨어져
    「38시간 13분」이 섰다(실측). 수가 틀리지는 않지만 사람이 세는 단위가 아니다.

    술어가 **남은 시간**이지 달력일이 아니다: 달력으로 이튿날이어도 23:00 에 이튿날 00:30 이면
    90분이고 그때는 「1시간 30분」이 맞다. 24시간 축은 그 둘을 가르고, 달력일 둘 이상은 늘 이
    축에 들어온다(그래서 앞 판의 분기를 **삼킨다** — 분기가 둘에서 하나로 줄었다).

    시각은 같은 모듈의 조각 함수에서 온다(18R-2 가 `slice` 의존을 걷은 그 자리) — 날 수와 시각이
    한 기계에서 나오므로 하나가 날을 넘겼는데 다른 하나가 안 넘기는 일이 없다.
  */
  if (remainingMinutes >= MINUTES_PER_DAY) {
    const days = kstDayNumber(deadline) - kstDayNumber(now.getTime());
    return { kind: 'readable', text: `${dayText(days)} · ${kstPartsOf(deadline).time} 마감` };
  }
  /*
    **한 분이 안 남았으면 「1분 미만」이다**(M18/18B D-24 · 18R-1 의 verifier 가 넘긴 것).

    앞 판은 남은 분을 **내림**해서 0 초과 60 초 미만을 「0분」으로 냈다 — 수로는 맞지만 화면에서
    「남은 시간 없음」으로 읽힌다. 아직 넣을 수 있는 순간에 못 넣는다고 읽는 쪽이 **비싼** 오독
    이므로, 그 갈래만 낱말로 말한다.

    경계는 위의 `isPastDeadline` 이 이미 0 을 가져갔다(지난 마감) — 여기 드는 것은 **0 초과**뿐
    이고, 정확히 60 초면 `remainingMinutes` 가 1 이라 「1분」으로 간다.
  */
  if (remainingMinutes === 0) {
    return { kind: 'readable', text: DEADLINE_UNDER_ONE_MINUTE_TEXT };
  }
  const hours = Math.floor(remainingMinutes / 60);
  const minutes = remainingMinutes % 60;
  if (hours === 0) {
    return { kind: 'readable', text: `${minutes}분` };
  }
  return { kind: 'readable', text: minutes === 0 ? `${hours}시간` : `${hours}시간 ${minutes}분` };
}

/**
 * 운영자가 `datetime-local` 로 적은 **지역 시각**을 wire 의 ISO 순간으로 바꾼다.
 *
 * **여기서는 장비 시간대를 쓰는 것이 맞다** — 운영자가 자기 시계를 보고 적은 값이기 때문이다.
 * 표시 경로의 [instantDisplayOf] 가 오프셋 없는 값을 **거부**하는 것과 방향이 반대이고, 그래서
 * 자리가 다르다(한쪽은 서버가 준 순간을 읽고, 한쪽은 사람이 적은 벽시계를 순간으로 만든다).
 *
 * 읽히지 않으면 `null` 이다 — 앞 판은 `new Date(…).toISOString()` 이 **RangeError 를 던졌다**
 * (빈 값·반쯤 적은 값에서). 부르는 자리가 보내지 않는 쪽이 맞다.
 */
export function localInputToIso(value: string): string | null {
  const millis = Date.parse(value);
  return Number.isNaN(millis) ? null : new Date(millis).toISOString();
}

/**
 * 지금 — **화면이 벽시계를 읽는 유일한 입구**다. 화면은 이 값을 한 번 받아 props 로 내린다
 * (렌더마다 다시 읽으면 같은 화면의 두 카드가 서로 다른 「지금」으로 날을 센다).
 */
export function readClock(): Date {
  return new Date();
}
