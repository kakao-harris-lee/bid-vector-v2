import type { NotificationItem } from '../api/queries';

import { GROUNDS_CHECK_NAME } from './featureNames';
import type { StateDisplay } from './stateDisplay';

/** 마감 알림 둘이 **같은 사실**을 말한다 — 사본을 두지 않는다(M18/18A D-7). */
const BID_NOT_RECORDED_WHY = '아직 투찰을 기록하지 않았습니다';

/**
 * 알림함의 표시(M7/7E-3a, NOTI-10).
 *
 * **종류와 부가 사실만 문면으로 옮긴다.** 「어느 종류가 부가 사실을 갖는가」는 저장 층의
 * CHECK 가 지는 서버의 규칙이고, 화면이 그것을 한 벌 더 적으면 두 규칙이 갈린다 — 여기서는
 * 값이 있으면 그리고 없으면 그리지 않는다.
 */
export type NotificationKind = NotificationItem['kind'];
export type NotificationDetail = NonNullable<NotificationItem['detail']>;
export type NotificationBidKind = NotificationItem['bidKind'];

export const NOTIFICATION_KIND_DISPLAY = {
  NEW_CANDIDATE: { label: '새 후보', why: '조건에 맞는 새 공고가 생겼습니다', tone: 'good' },
  BID_DEADLINE_IMMINENT: { label: '투찰 마감 D-1', why: BID_NOT_RECORDED_WHY, tone: 'bad' },
  BID_DEADLINE_TODAY: { label: '투찰 마감 당일', why: BID_NOT_RECORDED_WHY, tone: 'bad' },
  DOCUMENT_DEADLINE_IMMINENT: { label: '서류 기한 D-2', tone: 'bad' },
  OPENING_COMPLETED: { label: '개찰 완료', tone: 'neutral' },
  AWARD_DECIDED: { label: '낙찰 여부 확정', tone: 'neutral' },
  NOTICE_REVISED: { label: '공고 변경', why: '정정공고가 떴습니다', tone: 'neutral' },
  // **정정과 다른 사실이다**(M19/19D) — 앞은 할 일이 바뀐 것이고 이것은 할 일이 사라진 것이다.
  // 한 얼굴로 접으면 운영자가 「바뀌었다」로 읽고 그 건의 작업을 이어 간다.
  NOTICE_CANCELLED: { label: '공고 취소', why: '담아 둔 공고가 취소됐습니다', tone: 'bad' },
  // 이름은 **사전에서 온다**(M17/17A D-1·D-3) — 버튼과 알림이 같은 기능을 다른 이름으로
  // 부르면 운영자가 알림함에서 자기가 누른 것을 찾지 못한다.
  BID_PRICE_REQUEST_RECORDED: { label: `${GROUNDS_CHECK_NAME} 기록`, tone: 'neutral' },
} as const satisfies Record<NotificationKind, StateDisplay>;

/**
 * 부가 사실 다섯. **「1위가 아니다」와 「낙찰이 아니다」는 다른 사실이다** — 1위 ≠ 낙찰이고
 * (UX §2.4) 그 사이에 적격심사가 있다. 한 문면으로 적으면 개찰 단계의 소식과 확정 단계의
 * 소식이 같아 보인다.
 *
 * **「낙찰 아님」과 「유찰·재입찰」도 다른 사실이다**(D-M9-1): 앞은 「내가 졌다」이고 뒤는
 * 「아무도 못 땄다」다. 운영자의 다음 할 일이 갈린다 — 유찰은 재입찰 공고를 기다리는 일이다.
 */
export const NOTIFICATION_DETAIL_DISPLAY = {
  PROVISIONAL_FIRST: { label: '잠정 1위', tone: 'good' },
  NOT_PROVISIONAL_FIRST: { label: '잠정 1위 아님', tone: 'neutral' },
  AWARDED: { label: '낙찰', tone: 'good' },
  NOT_AWARDED: { label: '낙찰 아님', tone: 'neutral' },
  FAILED_OR_REBID: { label: '유찰·재입찰', tone: 'neutral' },
} as const satisfies Record<NotificationDetail, StateDisplay>;

/**
 * **투찰 종류 축**의 문면 셋(M9/paper-bid). 「서면 연습의 소식」과 「실제 투찰의 소식」이 한
 * 얼굴이면 운영자가 연습 결과를 실제로 읽는다 — 이 slice 가 항목을 갈라 놓는 이유가 화면에서
 * 보이지 않으면 갈라 놓은 뜻이 없다.
 *
 * `NONE` 은 **건이 아니라 공고에 붙은 소식**이다(자격·하한 근거 확인 기록 · 새 후보). 세 값 전부에
 * 문면을 두고 화면이 **늘 그린다** — 「어느 값에 배지를 그리는가」를 화면이 따로 정하면 그
 * 규칙이 서버의 짝 규칙과 갈릴 자리가 된다.
 */
export const NOTIFICATION_BID_KIND_DISPLAY = {
  REAL: { label: '실투찰', why: '실제로 투찰한 건의 소식', tone: 'neutral' },
  PAPER: { label: '서면 연습', why: '가상 연습이고 실제 결과가 아닙니다', tone: 'absent' },
  NONE: { label: '공고 소식', why: '건이 아니라 공고에 붙은 소식', tone: 'neutral' },
} as const satisfies Record<NotificationBidKind, StateDisplay>;

/**
 * 묶음 하나 — **한 공고 · 한 투찰 종류**다(M9/paper-bid). 표시 칸(`notice*`)은 묶음의 **첫
 * 항목**에서 온다 — 같은 공고의 항목이면 서버가 같은 값을 합쳐 싣기 때문이고, 그래서 이
 * 자리는 고르는 것이지 짓는 것이 아니다.
 *
 * **이름이 `NoticeGroup` 이 아닌 이유**: 묶음의 키가 공고만이 아니다. 같은 공고에 서면 건과
 * 실투찰 건이 있으면 묶음이 둘이고, 공고만으로 묶으면 두 연습의 소식이 한 블록에 섞여 계수도
 * 합쳐진다. `CaseGroup` 도 아닌 이유는 `NONE` 묶음이 **건이 아니라서**다.
 */
export interface NotificationGroup {
  readonly noticeNumber: string;
  readonly noticeRound: string;
  readonly bidKind: NotificationBidKind;
  /** 이 페이지에 온 항목들 — 응답 순서 그대로다. */
  readonly items: readonly NotificationItem[];
  /** 묶음 **전체** 크기(서버 값, 페이지 무관). */
  readonly itemCount: number;
  /** 묶음의 안읽음 수(서버 값). */
  readonly unreadCount: number;
  /** 묶음이 페이지 경계에 걸렸는가 — 전체 크기가 받은 수보다 크다. */
  readonly hasMoreThanShown: boolean;
  /** 그 키의 공고 행이 저장소에 있는가. `false` 면 아래 세 칸이 전부 `null` 이다(계약). */
  readonly noticeKnown: boolean;
  readonly noticeTitle: string | null;
  readonly noticeStatus: string | null;
  readonly noticeDeadlineAt: string | null;
}

/**
 * 항목 행의 `data-testid` — **신원 넷을 그대로 짓는다**(묶음 + 알림 종류).
 *
 * **이 꼴을 짓는 자리는 여기 하나다.** 화면과 여정 e2e 가 **같은 함수**를 부른다 — 앞 판은
 * 양쪽이 각자 템플릿을 적고 있었고, 이 slice 가 축을 더하면서 화면만 고쳐 여정의 정확 일치
 * 조회(`getByTestId(string)` 은 exact)가 **아무 행도 못 찾게** 됐다(v H-1). 꼴을 **단언하는**
 * 자리는 test 들이고 거기 리터럴이 남아 있는 것은 의도다 — 꼴이 바뀌면 그쪽이 붉어야 한다.
 *
 * 인자를 생성 타입이 아니라 **네 문자열 칸의 구조 타입**으로 받는 이유: 여정 e2e 는 응답을
 * 자기 손 타입으로 읽는 wire probe 이고(그 독립성이 그 test 의 요점이다) 생성 타입의 union 을
 * 요구하면 그 독립성이 깨진다.
 *
 * **재발을 막는 성질은 타입이 아니다**(cr M-1 — 앞 판 문면이 그 반대를 주장했다). 이 함수가
 * 넘어온 객체에서 **wire 칸 이름을 직접 읽으므로**, 축이 또 늘어도 그 값이 응답에 같은 이름으로
 * 있으면 e2e 는 손 타입을 고치지 않아도 맞는 id 를 짓는다. 손 타입의 칸은 **기록**이고 래칫이
 * 아니다 — TS 타입은 지워지고 `web/e2e/**` 는 `tsconfig` 의 `include`(`src`) 밖이라 타입 검사를
 * 받지 않으므로, 칸이 빠져도 오류를 낼 층이 없다.
 *
 * **남는 위험은 다음 축이 파생값일 때다**: wire 에 같은 이름으로 없는 값이 id 에 들어가면 e2e 가
 * `undefined` 를 끼워 **H-1 과 똑같이 조용히** 아무 행도 못 찾는다. 그때 고칠 자리는 손 타입이
 * 아니라 **이 함수의 인자를 짓는 자리 둘**(화면 · 여정)이다.
 */
export function notificationItemTestId(parts: NotificationTestIdParts): string {
  return `notification-${parts.kind}-${parts.noticeNumber}-${parts.noticeRound}-${parts.bidKind}`;
}

/** [notificationItemTestId] 가 읽는 칸 넷 — 항목의 신원 그대로다. */
export interface NotificationTestIdParts {
  readonly kind: string;
  readonly noticeNumber: string;
  readonly noticeRound: string;
  readonly bidKind: string;
}

/**
 * 묶음 접기 — **연속 접기이고 정렬이 아니다.** 계약이 「정렬이 묶음을 연속시키므로
 * 클라이언트가 재정렬할 필요가 없다」고 둔 자리라, 화면이 다시 정렬하면 서버가 정한 최신순이
 * 무너진다.
 *
 * 서버가 연속시키지 못한 경우에도 **말없이 합치지 않는다**: 떨어진 같은 묶음은 두 묶음으로
 * 남는다. 합치면 그 항목이 응답에서 있던 자리보다 위로 올라가고 그 이동을 아무도 보지 못한다
 * — 어긋남이 화면에 **보이는** 쪽이 낫다.
 *
 * 묶음의 키는 **셋 다**다: 번호 · 차수 · **투찰 종류**(M9/paper-bid). 번호만으로 묶으면 다른
 * 차수의 소식이 한 묶음에 들고, 투찰 종류를 빼면 **서면 연습과 실제 투찰의 소식이 한 블록에
 * 섞인다** — 계수(`noticeItemCount`·`noticeUnreadCount`)는 서버가 축별로 센 값이라, 섞인 블록은
 * 자기 항목 수와 맞지 않는 계수를 보이게 된다.
 */
export function groupNotifications(items: readonly NotificationItem[]): readonly NotificationGroup[] {
  const groups: NotificationGroup[] = [];
  let current: NotificationItem[] | null = null;

  for (const item of items) {
    const last = groups.at(-1);
    const sameGroup =
      last !== undefined &&
      last.noticeNumber === item.noticeNumber &&
      last.noticeRound === item.noticeRound &&
      last.bidKind === item.bidKind;

    if (sameGroup && current !== null) {
      current.push(item);
      continue;
    }
    current = [item];
    groups.push({
      noticeNumber: item.noticeNumber,
      noticeRound: item.noticeRound,
      bidKind: item.bidKind,
      items: current,
      // **계수는 서버 값이다**(D-7E3a-6) — 이 페이지의 행을 세면 묶음이 페이지 경계에 걸릴 때
      // 「더 있다」를 말할 수 없다.
      itemCount: item.noticeItemCount,
      unreadCount: item.noticeUnreadCount,
      // 받은 배열을 그대로 들고 있으므로 아래 getter 가 아니라 **읽는 시점**에 세야 한다 —
      // 그 자리를 `Object.defineProperty` 로 숨기지 않고 아래에서 다시 짓는다.
      hasMoreThanShown: false,
      noticeKnown: item.noticeKnown,
      noticeTitle: item.noticeTitle,
      noticeStatus: item.noticeStatus,
      noticeDeadlineAt: item.noticeDeadlineAt,
    });
  }

  // `hasMoreThanShown` 은 묶음이 다 모인 **뒤에만** 알 수 있다(접는 중에는 받은 수가 자란다).
  return groups.map((group) => ({ ...group, hasMoreThanShown: group.itemCount > group.items.length }));
}
