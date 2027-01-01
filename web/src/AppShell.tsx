import { QueryClientProvider, useQuery } from '@tanstack/react-query';
import { Fragment, useEffect, useRef, useState } from 'react';
import { NavLink, Outlet, useLocation, useMatches, useNavigate } from 'react-router';

import { listBidCases, listNotifications, readProfile, signOut } from './api/queries';
import { bidCasesQueryKey, notificationsUnreadQueryKey, PROFILE_QUERY_KEY } from './api/queryKeys';
import { openCaseCountOf } from './display/bidBoxDisplay';
import { AbsentValue } from './components/AbsentValue';
import { Button } from './components/Button';
import { queryClient } from './queryClient';
import { notFoundSlot, PRE_SESSION_PATHS, screenSlots, type ScreenSlot } from './routes';
import { endSessionLocally } from './session/endSession';

/** 셸의 이름 — 머리글도 문서 제목도 이 한 자리를 쓴다(둘이 갈리지 않는다). */
const APP_NAME = 'bid-vector';

/**
 * 머리글이 그리는 조각들 — **상수를 쪼갠다**(M18/18R-2 · 계약 D-6 · 사후 리뷰 M-16).
 *
 * 리디자인은 머리글에 `bid<span>-</span>vector` 를 **리터럴로** 적었고, 그 위의 KDoc 은 여전히
 * 「문서 제목도 이 한 자리를 쓴다」고 단언했다 — 한 자리 불변식이 깨졌는데 짝 test 는 이어 붙인
 * 글자를 재서 통과했다(갈림이 생기는 순간을 잡는 자리가 없었다). 이름을 바꾸는 다음 사람이 두
 * 자리를 찾아야 하는 상태였다.
 *
 * 가름표는 **강조색**을 입는다 — 그래서 조각과 가름표를 따로 그린다. 조각이 하나뿐이면(이름에
 * 가름표가 없으면) 가름표도 서지 않는다.
 */
const APP_NAME_PARTS = APP_NAME.split('-');

/** 하단 주 탭과 설정 패널의 자리 — 분류는 자리 표가 든다. */
const PRIMARY_SLOTS = screenSlots.filter((slot) => slot.nav === 'primary');
const MORE_SLOTS = screenSlots.filter((slot) => slot.nav === 'more');

/**
 * 넓은 화면의 **왼쪽 사이드바**(M14/14A · 와이어프레임의 공통 셸). 좁은 화면에서 둘로 갈리는
 * 것이 같은 집합의 **배치**일 뿐임을 보인다 — 앞 판은 같은 집합이 상단 한 줄이었다.
 *
 * 주 화면을 먼저 두고 시작하기·설정을 뒤에 둔다.
 */
const SIDEBAR_SLOTS = [...PRIMARY_SLOTS, ...MORE_SLOTS];

/**
 * 문서 제목이 읽는 자리 전수. 자리 표 밖의 「없는 주소」도 라벨이 있으므로 함께 든다 —
 * 로그인만 라벨이 없고 그 자리는 앱 이름만 쓴다(알려진 제한).
 */
const TITLE_SLOTS: readonly ScreenSlot[] = [...screenSlots, notFoundSlot];

/** 알림 자리는 읽지 않은 수를 배지로 보인다. */
const INBOX_SLOT_ID = 'inbox';

/**
 * 입찰함 자리의 배지(M14/14A · 와이어프레임). 세는 것은 **실투찰(REAL)** 뿐이다 — 목록
 * operation 이 `kind` 를 필수로 받고 계약이 두 종류를 한 응답에 섞지 않는다(§6.1). 페이퍼는
 * 따로 보기이고, 그래서 이 배지는 서버 변경 없이 선다.
 */
const BID_BOX_SLOT_ID = 'bid-box';

/**
 * **탐색에 서는 자리의 아이콘** — 자리 표에 매고 폴백을 걷는다(M18/18R-2 · 계약 D-6 · 사후 리뷰
 * M-26 · L-10).
 *
 * 앞 판은 키 타입이 `string` 이고 모르는 자리에 **조용히 톱니바퀴**(설정 아이콘)를 돌려줬다 —
 * 자리 표에 자리를 더하면 이 표도 고쳐야 하는데 그것을 묶는 등식이 없었고, 컴파일도 멈추지 않았다.
 * 이 저장소는 「새 배선이 두 자리를 요구하는」 같은 모양의 함정을 이미 겪었다.
 *
 * 이제 키가 **탐색에 서는 자리의 이름**이고 `satisfies` 가 전수를 든다 — 자리 표에 탐색 자리를
 * 더하면 **여기서 컴파일이 멈춘다**. 폴백이 없으므로 조용히 틀린 아이콘이 서지 않는다.
 *
 * 표는 **모듈 수준**이다(렌더마다 다시 짓지 않는다 — L-10).
 */
type NavSlotId = (typeof PRIMARY_SLOTS)[number]['id'] | (typeof MORE_SLOTS)[number]['id'];

const SCREEN_ICON_PATHS = {
  home: 'M4 5h16v15H4zM8 3v4M16 3v4M4 10h16',
  'bid-box': 'M3 8h18v12H3zM8 8V5a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v3',
  results: 'M4 20V4M4 20h17M8 15l4-4 3 2 5-7',
  inbox: 'M18 9a6 6 0 0 0-12 0c0 6-3 8-3 8h18s-3-2-3-8M10 21h4',
  settings: 'M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8M12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M19 5l-2 2M7 17l-2 2',
  onboarding: 'M5 4h14v16H5zM8 9l2 2 4-4M8 16h8',
} as const satisfies Record<NavSlotId, string>;

function ScreenIcon({ slotId }: { readonly slotId: NavSlotId }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
      <path d={SCREEN_ICON_PATHS[slotId]} />
    </svg>
  );
}

/** 사이드바가 세는 종류 — 입찰함 화면과 **같은 질의 키**라 담기·전이의 무효화가 배지에 닿는다. */
const BADGE_BID_KIND = 'REAL';

/**
 * 로그아웃이 서는 **두 자리**(M18/18B D-4′) — 넓은 폭의 사이드바 발치와 좁은 폭의 탐색 패널.
 *
 * 어휘를 닫는 이유: 확인 단계의 상태가 **자리**이고, 표지도 자리에서 나온다. 자리를 늘리면
 * 아래 표가 `satisfies` 로 멈춰 표지를 함께 적게 된다.
 */
type SignOutPlace = 'sidebar' | 'more';

/**
 * 자리별 표지 — 같은 `testId` 를 두 번 그리면 여정의 `getByTestId` 가 strict 에서 모호해진다
 * (cr L-1 의 처방 그대로). 확인·취소의 표지는 이 값에서 **유도한다**(사본 0).
 */
const SIGN_OUT_TEST_ID = {
  sidebar: 'sign-out',
  more: 'sign-out-more',
} as const satisfies Record<SignOutPlace, string>;

/** 로그아웃의 이름 — 첫 누름의 버튼과 확인 버튼이 **같은 행동**이라 한 자리에서 온다. */
const SIGN_OUT_LABEL = '로그아웃';

/**
 * 확인 단계의 **설명 한 줄**(계약 D-4′).
 *
 * 둘째 문장은 실측이다: 그 명령은 **쥔 세션 하나**를 폐기하고(`BrowserAccessWorkflow.signOut` 이
 * 세션 키의 지문으로 그 행만 거둔다), 계정의 모든 세션을 끊는 길은 설정의 다른 자리다. 그래서
 * 「다른 기기의 로그인은 그대로」가 참이다.
 */
export const SIGN_OUT_CONFIRM_EXPLAIN = '이 기기에서 로그아웃합니다. 다른 기기의 로그인은 그대로입니다';

function navLinkClass({ isActive }: { readonly isActive: boolean }): string {
  const tone = isActive ? 'bg-neutral-skin font-medium text-neutral-ink' : 'text-ink-soft hover:bg-neutral-skin';
  return `inline-flex min-h-11 shrink-0 items-center gap-2 rounded-md px-3 text-sm ${tone}`;
}

/** 사이드바의 한 줄 — 한 단이라 가로를 다 쓰고, 배지는 오른쪽 끝으로 밀린다. */
function sidebarLinkClass({ isActive }: { readonly isActive: boolean }): string {
  // 선택 어조는 상태 어조 다섯과 **다른 축**이다 — 무엇인지가 아니라 어디에 서 있는지를 말한다.
  const tone = isActive ? 'bg-selected-skin font-medium text-selected-ink' : 'text-ink-soft hover:bg-neutral-skin';
  return `flex min-h-11 w-full items-center gap-2 rounded-md px-3 text-sm ${tone}`;
}

function tabLinkClass({ isActive }: { readonly isActive: boolean }): string {
  const tone = isActive ? 'font-bold text-ink' : 'font-medium text-ink-soft';
  return `bv-tab flex min-h-12 w-full flex-col items-center justify-center gap-1 rounded-md px-1 text-10 ${tone}`;
}

/**
 * 배지의 어조 — **두 종류의 사실을 같은 얼굴로 그리지 않는다**(cr M-2).
 *
 * 알림함의 「3」은 **읽을 것이 셋 남았다**는 요구이고 0 이 되는 날이 온다. 입찰함의 수는
 * **지금 들여다볼 건이 몇인가**라는 사실이고 요구가 아니다. 앞 판은 둘 다 경보 어조(옅은 빨강
 * 면에 빨강 글자)로 그려서, 아무것도 요구하지 않는 수가 영구히 빨강으로 박혀 있었다.
 */
const BADGE_TONE_CLASS = {
  alarm: 'bg-bad-skin text-bad-ink',
  neutral: 'bg-neutral-skin text-neutral-ink',
} as const;

type BadgeTone = keyof typeof BADGE_TONE_CLASS;

/**
 * 탐색 배지 — **0 이면 그리지 않는다**(0 을 보이면 「있다」와 「다 읽었다·비었다」가 같은 모양이
 * 된다). 읽지 못했을 때도 그리지 않는다: 배지는 **서버가 센 값**만 보인다.
 *
 * 「아직 받지 못했다」를 글자로 말하지 않고 **아무 말도 하지 않는** 것이 여기서는 정직한 쪽이다 —
 * 배지는 한 자리 수를 담는 칸이라 사유가 들어갈 자리가 아니고, 없는 배지는 아무것도 주장하지
 * 않는다. 사유를 말해야 하는 자리(알림함 화면의 배지)는 자기 자리에서 그렇게 한다.
 */
function CountBadge({
  count,
  testId,
  tone,
  placeClass,
}: {
  readonly count: number;
  readonly testId: string;
  readonly tone: BadgeTone;
  readonly placeClass: string;
}) {
  if (count <= 0) {
    return null;
  }
  return (
    <span
      data-testid={testId}
      className={`${placeClass} inline-flex min-w-5 items-center justify-center rounded-full text-xs font-medium ${BADGE_TONE_CLASS[tone]}`}
    >
      {count}
    </span>
  );
}

/**
 * 배지가 서는 **자리 셋**. 어휘를 닫는 이유는 로그아웃의 자리와 같다 — 자리를 늘리면 아래 표가
 * `satisfies` 로 멈춰 그 자리의 배치를 함께 적게 된다.
 */
type BadgePlace = 'nav' | 'nav-tab' | 'nav-more';

/**
 * 자리별 배치(M18/18R-5). 한 단 목록(사이드바 · 펼침 패널)에서는 배지를 **오른쪽 끝**으로 밀고,
 * 하단 탭에서는 흐름에서 빼 **아이콘의 오른쪽 위 모서리**에 건다(기하는 `redesign.css` 의
 * `.bv-tab-badge`).
 *
 * **같은 클래스가 두 자리에서 다른 뜻이었다**: `ml-auto` 는 한 줄 묶음에서 「오른쪽 끝」이지만
 * 세로 묶음에서는 교차축 끝, 곧 칸의 **오른쪽 아래 구석**을 뜻했다. 그래서 자리가 배치를 고른다.
 *
 * 좌우 안쪽 여백도 자리의 것이다. 하단 탭의 배지는 **칸 안에 들어가야 하고**(폭 360 이면 칸이
 * 72px 다) 아이콘 오른끝에서 시작하므로, 세 자리 수가 칸을 넘지 않으려면 한 단 목록보다 좁아야
 * 한다. 한 단 목록에는 그 제약이 없다 — 줄을 통째로 쓴다.
 */
const BADGE_PLACE_CLASS = {
  nav: 'ml-auto px-1.5',
  'nav-tab': 'bv-tab-badge px-1',
  // 펼침 패널에는 **지금 배지가 서지 않는다**(cr L-7): 그 자리에 드는 것은 시작하기와 설정뿐이고
  // 배지는 알림·입찰함에서만 난다. 어휘가 요구해 두는 값이라 한 번도 실측되지 않았다 — 그 자리에
  // 배지가 서는 날 한 단 목록의 값이다.
  'nav-more': 'ml-auto px-1.5',
} as const satisfies Record<BadgePlace, string>;

/** 자리 하나가 다는 배지 — 어느 자리가 무엇을 세는지는 **이 함수 하나**가 안다. */
function SlotBadge({
  slotId,
  unread,
  bidBox,
  place,
}: {
  readonly slotId: string;
  readonly unread: number;
  readonly bidBox: number;
  /** 같은 자리가 두 탐색에 서므로 표지를 자리별로 가른다(여정의 strict mode). */
  readonly place: BadgePlace;
}) {
  const placeClass = BADGE_PLACE_CLASS[place];
  if (slotId === INBOX_SLOT_ID) {
    return <CountBadge count={unread} testId={`${place}-unread`} tone="alarm" placeClass={placeClass} />;
  }
  if (slotId === BID_BOX_SLOT_ID) {
    return <CountBadge count={bidBox} testId={`${place}-bid-box`} tone="neutral" placeClass={placeClass} />;
  }
  return null;
}

/**
 * 공통 셸 — **모바일 우선 반응형 하나**다(§6.5).
 *
 * 탐색이 폭에 따라 두 모양이다: `md` 미만은 주 화면 넷과 설정 탭, 이상은 좌측 사이드바다.
 * 둘을 함께 그리고 CSS 로 가린다 — 숨는 쪽은 `display:none` 이라 접근성 트리에서도
 * 빠지고(같은 이름이 둘로 겹치지 않는다) 미디어 질의를 JS 가 읽지 않으므로 첫 렌더가 흔들리지
 * 않는다.
 *
 * 색은 전부 토큰(`index.css`)이라 시스템 테마가 바뀌면 함께 바뀐다 — 컴포넌트에 색 리터럴이 없다.
 *
 * 서버 상태 provider 가 **여기** 있다(M7/7E-1) — 라우트 트리가 그것을 품으므로 「화면이 질의를
 * 걸 수 있는 자리」와 「셸이 뜨는 자리」가 같아지고, 라우트를 렌더하는 test 가 provider 를 따로
 * 세우지 않는다. 셸 자신도 질의를 걸므로(안 읽음 배지) 그 몸통은 provider **안**에 있다.
 */
export function AppShell() {
  return (
    <QueryClientProvider client={queryClient}>
      <ShellFrame />
    </QueryClientProvider>
  );
}

function ShellFrame() {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const matches = useMatches();
  /**
   * 「더 보기」의 펼침 — **마지막으로 본 자리**와 함께 둔다.
   *
   * 앞 판은 `open && at === pathname` 으로 **접어 읽기만** 했다. 그러면 「닫혔다」가 상태에 남지
   * 않아서, 펼친 자리를 떠났다가 **돌아오면 저절로 다시 펼쳐졌다**(cr M-1 — 펼침 → 패널 링크로
   * 이동 → 하단 탭으로 복귀 → `aria-expanded` 가 참). 자리가 바뀌는 **순간** 값을 갱신해 그 기억을
   * 지운다 — effect 가 아니라 렌더에서 하므로 한 번의 렌더로 끝나고 중간 상태가 그려지지 않는다.
   */
  const [more, setMore] = useState<{ readonly open: boolean; readonly at: string }>({ open: false, at: '' });
  const [signOutFailed, setSignOutFailed] = useState(false);
  const [signingOut, setSigningOut] = useState(false);
  /**
   * 로그아웃을 **그 자리에서 한 번 더 확인하는 단계**(M18/18B D-4′) — 어느 **자리**가 열렸는가다.
   *
   * **자리별인 이유**: 로그아웃은 두 자리에 있고(사이드바 발치 · 「더 보기」 패널) CSS 로 배타적
   * 이지만 **jsdom test 는 CSS 가 없어 둘 다 그려진다**. 상태가 하나면 두 자리의 확인이 동시에
   * 열리고 `getByTestId` 가 strict 에서 모호해진다 — 버튼의 표지를 자리로 가른 그 사유의 형제다.
   *
   * 모달이 아니다: 포커스 덫을 두지 않고 바깥 자리도 계속 쓸 수 있다(「더 보기」와 같은 꼴).
   */
  const [confirmingAt, setConfirmingAt] = useState<SignOutPlace | null>(null);
  const mainRef = useRef<HTMLElement | null>(null);
  const moreButtonRef = useRef<HTMLButtonElement | null>(null);
  const firstRender = useRef(true);
  /** 확인 묶음의 상자 — **바깥을 눌렀는가**를 그 상자로 가른다(열린 것은 하나라 ref 도 하나다). */
  const confirmBoxRef = useRef<HTMLDivElement | null>(null);
  /**
   * 마지막으로 열렸던 자리 — 닫힌 **뒤에** 포커스를 돌려보낼 곳이다.
   *
   * 상태로 두지 않는 이유: 이 값이 바뀌어 다시 그려질 일이 없다(포커스는 커밋 뒤의 부수효과다).
   */
  const lastConfirmPlace = useRef<SignOutPlace | null>(null);

  // **세션 전 자리**에는 탐색을 그리지 않는다 — 로그인과 가입 둘이고, 그 화면에서 전역 탐색으로
  // 갈 수 있는 곳이 없다(M15/15B 가 가입을 더하면서 술어를 집합으로 바꿨다 — 「로그인이면」이라는
  // 술어는 자리가 둘이 된 순간 가입 화면에서 조용히 틀린다).
  const atLogin = PRE_SESSION_PATHS.has(pathname);
  if (more.at !== pathname) {
    // 렌더 중 갱신 — React 가 커밋 없이 곧바로 다시 렌더한다(「props 가 바뀔 때 state 를 맞추는」
    // 표준 꼴). 자리를 옮기면 펼침이 **값으로** 풀린다.
    setMore({ open: false, at: pathname });
    // 실패 알림도 그 자리의 것이다 — 남겨 두면 다른 화면까지 따라간다(cr L-7).
    setSignOutFailed(false);
    // 확인 단계도 **그 자리의 것**이다(D-4′ · 위 둘과 같은 사유) — 자리를 옮기면 값으로 풀린다.
    setConfirmingAt(null);
  }
  const moreOpen = more.open;
  const setMoreOpen = (open: boolean): void => {
    setMore({ open, at: pathname });
  };

  /**
   * 안 읽음 전수는 **헤더 값**이다(`X-Unread-Count`) — 목록 필터·쪽 꼴과 무관하다. 한 행만
   * 받아 오는 이유는 화면이 그 본문을 쓰지 않기 때문이다(배지가 읽는 것은 헤더뿐이다).
   */
  const unread = useQuery({
    queryKey: notificationsUnreadQueryKey(),
    queryFn: () => listNotifications({ size: 1 }),
    enabled: !atLogin,
  });
  const unreadCount = unread.data?.unread ?? 0;

  /**
   * 입찰함 배지와 사업자명(M14/14A). **둘 다 이미 승인된 읽기**이고 새 operation 이 0 이라
   * 승인 쌍 등식이 움직이지 않는다.
   *
   * 입찰함 키는 **화면 D 와 같은 자리**다(`bidCasesQueryKey`) — 담기·전이가 거는 무효화가
   * 배지까지 닿는 것이 배선이 아니라 구조로 선다. 그 operation 에는 쪽 인자가 없고 `state` 를
   * 빼면 전 상태를 내므로 **계수는 받은 배열의 길이**다(화면이 상태로 거르지 않는다).
   */
  const bidCases = useQuery({
    queryKey: bidCasesQueryKey(BADGE_BID_KIND),
    queryFn: () => listBidCases(BADGE_BID_KIND),
    enabled: !atLogin,
  });
  /**
   * **종단 건은 세지 않는다**(cr M-2 · 팀장 판정 2026-11-20). 와이어프레임의 「내 입찰함 9」는
   * 「전체 9」이고 「종료 12」는 **따로 선 탭**이다 — 배지가 세는 것은 평생 누적이 아니라 **지금
   * 들여다볼 건**이다. 앞 판은 받은 배열의 길이라, 1년간 40건을 돌린 운영자에게 0 이 되는 날이
   * 없는 수가 박혀 있었다.
   *
   * **셈이 표시층 한 자리에 산다**(M14/14D cr M-2). 입찰함 레일의 문장이 이 배지에 대해
   * 주장하므로, 셸과 그 문장과 짝 test 가 같은 자리를 읽어야 셈이 바뀌는 날 함께 움직인다.
   */
  const bidBoxCount = openCaseCountOf(bidCases.data);

  const profile = useQuery({ queryKey: PROFILE_QUERY_KEY, queryFn: readProfile, enabled: !atLogin });

  /** 화면마다 문서 제목 — 라벨은 자리 표가 든다(사본을 만들지 않는다). */
  const leafId = matches[matches.length - 1]?.id ?? '';
  useEffect(() => {
    const slot = TITLE_SLOTS.find((one) => one.id === leafId);
    document.title = slot === undefined ? APP_NAME : `${slot.label} · ${APP_NAME}`;
  }, [leafId]);

  /**
   * 이동 뒤 **본문 머리**로 포커스를 옮긴다(§6.5 키보드 접근). 키는 `pathname` **하나**다 —
   * 질의 문자열까지 보면 입찰함의 `?tab=` 이동과 홈의 검색이 포커스를 빼앗는다(그 둘은 같은
   * 화면 안의 상태 변화다). 첫 렌더에서는 옮기지 않는다: 그때 포커스는 아직 사용자의 것이다.
   */
  useEffect(() => {
    if (firstRender.current) {
      firstRender.current = false;
      return;
    }
    mainRef.current?.focus();
  }, [pathname]);

  /**
   * Escape 로 닫고 포커스를 **연 버튼으로** 돌린다. 이것은 modal 이 아니라 disclosure 라 포커스
   * 덫을 두지 않는다(바깥 자리도 계속 쓸 수 있는 것이 이 꼴의 뜻이다).
   */
  useEffect(() => {
    if (!moreOpen) {
      return undefined;
    }
    const onKeyDown = (event: KeyboardEvent): void => {
      if (event.key === 'Escape') {
        /*
          **확인 단계가 먼저 닫힌다**(M18/18B D-4′). 좁은 폭의 확인 묶음은 이 패널 **안**에
          서므로, 가드가 없으면 Escape 한 번이 **둘을 함께** 닫는다 — 확인을 그만두려 누른
          키가 패널째 치우고, 운영자는 어디로 갔는지 모른다. 안쪽이 열려 있으면 이 핸들러는
          아무것도 하지 않고 아래 확인 쪽 핸들러가 받는다.
        */
        if (confirmingAt !== null) {
          return;
        }
        setMore({ open: false, at: pathname });
        moreButtonRef.current?.focus();
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [moreOpen, pathname, confirmingAt]);

  /**
   * 확인 단계를 닫는다 — **포커스를 연 버튼으로 돌린다**(「더 보기」와 같은 처방).
   *
   * 첫 누름의 버튼은 확인 묶음으로 바뀌어 사라지므로, 돌려보내지 않으면 포커스가 문서 몸통에
   * 떨어진다(키보드 운영자가 자리를 잃는다).
   */
  const closeSignOutConfirm = (): void => {
    setConfirmingAt(null);
  };

  /**
   * 확인 단계의 **포커스 두 방향**(D-4′) — 열면 확인 버튼으로, 닫으면 연 버튼으로.
   *
   * 효과로 두는 까닭은 **시점**이다: 어느 쪽이든 그 버튼은 이 렌더가 커밋된 **뒤에** 서므로,
   * 누름 처리 안에서 찾으면 아직 없는 노드를 찾는다. 열림·닫힘을 한 효과가 들어 두 방향이 서로
   * 어긋날 자리가 없다.
   *
   * 자리를 **표지로** 찾는다(`ActionForm` 이 첫 입력칸을 찾는 관례와 같다) — 공유 버튼에 ref
   * 인자를 더하면 그 컴포넌트의 공개 표면이 호출부 백여 곳을 향해 넓어진다.
   */
  useEffect(() => {
    if (confirmingAt !== null) {
      lastConfirmPlace.current = confirmingAt;
      // DOM 차례의 첫 버튼이 확인이다(그 다음이 취소) — 묶음 안에서만 찾으므로 자리가 섞이지 않는다.
      confirmBoxRef.current?.querySelector<HTMLElement>('button')?.focus();
      return;
    }
    const place = lastConfirmPlace.current;
    if (place === null) {
      return;
    }
    lastConfirmPlace.current = null;
    document.querySelector<HTMLElement>(`[data-testid="${SIGN_OUT_TEST_ID[place]}"]`)?.focus();
  }, [confirmingAt]);

  /**
   * **Escape 와 바깥 누름으로 닫는다**(D-4′ — 계약의 「다른 곳을 누르거나 취소하면 닫힌다」).
   *
   * 바깥 누름은 이 저장소의 **새 꼴**이다(「더 보기」도 그렇게 닫지 않는다). 리스너를 셸 한
   * 자리에 두는 이유는 상태가 여기 있기 때문이고, 자리가 둘이어도 열린 것은 하나다.
   *
   * `pointerdown` 이다 — `click` 으로 두면 눌렀다 바깥에서 뗀 동작이 닫지 못하고, 터치에서
   * 특히 흔한 꼴이다. 모달이 아니라 **포커스를 가두지 않는다**: 바깥 자리도 계속 쓸 수 있는
   * 것이 disclosure 의 뜻이다.
   */
  useEffect(() => {
    if (confirmingAt === null) {
      return undefined;
    }
    const onKeyDown = (event: KeyboardEvent): void => {
      if (event.key === 'Escape') {
        closeSignOutConfirm();
      }
    };
    const onPointerDown = (event: PointerEvent): void => {
      const box = confirmBoxRef.current;
      // 상자 **안**의 누름은 그 묶음의 일이다 — 확인·취소 버튼이 자기 일을 하기 전에 닫지 않는다.
      if (box !== null && event.target instanceof Node && box.contains(event.target)) {
        return;
      }
      closeSignOutConfirm();
    };
    document.addEventListener('keydown', onKeyDown);
    document.addEventListener('pointerdown', onPointerDown);
    return () => {
      document.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('pointerdown', onPointerDown);
    };
  }, [confirmingAt]);

  async function runSignOut(): Promise<void> {
    setSigningOut(true);
    setSignOutFailed(false);
    try {
      await signOut();
    } catch {
      // **삼키지 않는다** — 폐기되지 않았는데 로그아웃된 것처럼 보이면 운영자가 세션을 남긴 채
      // 떠난다. 실패하면 자리를 옮기지도, 기억한 값을 버리지도 않는다.
      setSignOutFailed(true);
      return;
    } finally {
      setSigningOut(false);
    }
    // 정리는 **한 자리**다(M17/17E) — 설정의 전체 세션 종료가 같은 정리를 쓴다(그쪽도 현재
    // 세션을 끊는다). 순서와 `finally` 의 사유는 그 함수의 KDoc 이 든다.
    await endSessionLocally(navigate, 'signed-out');
  }

  const moreActive = MORE_SLOTS.some((slot) => slot.path === pathname);
  /**
   * 로그아웃은 **두 자리**에 있다(사이드바 · 설정 패널). 같은 `testId` 를 두 번 그리면
   * 여정이 `getByTestId('sign-out')` 를 쓰는 순간 strict mode 위반이다(cr L-1) — 자리로 가른다.
   *
   * **첫 누름은 요청을 내지 않는다**(M18/18B D-4′): 그 자리에서 확인 단계를 열 뿐이다. 까닭은
   * 좁은 폭에서 이 버튼이 탐색 패널 안에 있어 **지나는 손가락**에 닿기 때문이다. 모달을 띄우지
   * 않는다 — 같은 자리가 묶음으로 바뀐다.
   *
   * **M18/18R-3 — 앞 문장은 「세션을 끊는 것은 되돌릴 수 없는 일이고」였고 그것이 거짓이다**
   * (계약 D-9). 다시 로그인하면 된다 — 되돌릴 수 없는 것은 탈퇴와 건너뜀이고, 확인 단계를 둔
   * 까닭은 **오조작**이다(지나는 손가락). 그 어긋남이 어조 선택까지 끌고 갔으므로 함께 고친다.
   */
  const signOutAt = (place: SignOutPlace) => {
    const testId = SIGN_OUT_TEST_ID[place];
    if (confirmingAt !== place) {
      return (
        <Button
          tone="secondary"
          onClick={() => setConfirmingAt(place)}
          disabled={signingOut}
          testId={testId}
        >
          {SIGN_OUT_LABEL}
        </Button>
      );
    }
    return (
      <div
        ref={confirmBoxRef}
        role="group"
        aria-labelledby={`${testId}-explain`}
        data-testid={`${testId}-confirm-box`}
        className="flex flex-col gap-2"
      >
        {/*
          **무엇이 일어나는지 한 줄**(계약 D-4′). 물음 문장을 두지 않는다 — 두면 한 줄이 둘이
          되거나 설명을 잃는다. 물음의 몫은 버튼 글자가 한다.

          둘째 문장은 **서버의 세션 종료 범위**다(실측: 그 명령은 쥔 세션 키 하나를 폐기한다 —
          계정의 모든 세션을 끊는 길은 설정의 다른 자리다).
        */}
        <p id={`${testId}-explain`} className="text-xs text-ink-soft">
          {SIGN_OUT_CONFIRM_EXPLAIN}
        </p>
        <div className="flex flex-wrap gap-2">
          {/*
            확인 버튼의 글자는 **그 행동의 이름**이다(팀장 확정) — 「확인」으로 두면 무엇을
            확인하는지 버튼만 보고 알 수 없다.

            어조는 **`emphasis`** 다(M18/18R-3 · 계약 D-9). 앞 판은 `danger` 였고, 그때 두 어조의
            색이 같아 그 선택에 보이는 결과가 없었다. 위험 어조가 제 색을 갖게 되었으므로 그 이름이
            뜻을 진다: 로그아웃은 **되돌릴 수 있다**(다시 로그인하면 된다). 위험 색의 대상은
            되돌릴 수 없는 행동을 실제로 일으키는 버튼 둘이다(탈퇴 · 건너뜀).
          */}
          <Button
            tone="emphasis"
            onClick={() => void runSignOut()}
            disabled={signingOut}
            testId={`${testId}-confirm`}
          >
            {SIGN_OUT_LABEL}
          </Button>
          {/*
            물러서는 버튼은 **낱말과 어조가 형제들과 같다**(M18/18B D-13). 같은 꼴의 확인 단계가
            이 저장소에 다섯 있고 전부 「그만두기」를 쓴다 — 「취소」로 두면 한 제품이 같은 일을
            두 낱말로 부르고, 이 화면에서 「취소」는 **공고의 상태**를 가리키는 낱말이기도 하다.

            글자를 상수로 빼지 않는다: 이 저장소는 일반 조작 낱말(「보내기」·「확인」·「고치기」·
            「적용」·「그만두기」)을 JSX 글자로 두고, 사전에 모으는 것은 **도메인 문면**이다.
            그 가운데 하나만 상수로 빼면 형제들과 어긋난다.
          */}
          <Button tone="secondary" onClick={closeSignOutConfirm} testId={`${testId}-cancel`}>
            그만두기
          </Button>
        </div>
      </div>
    );
  };
  const signOutButton = signOutAt('sidebar');
  const signOutButtonInMore = signOutAt('more');

  return (
    <div data-testid="app-shell" className="min-h-screen bg-page text-ink">
      {/* 키보드 접근(§6.5) — 첫 탭이 본문으로 건너뛸 수 있게 한다. 시각 은폐 상태라 터치 타깃
          게이트의 모집단 밖이고, **포커스됐을 때의 크기**를 그 게이트가 따로 잰다. */}
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-4 focus:z-30 focus:inline-flex focus:min-h-11 focus:items-center focus:rounded-md focus:bg-card focus:px-3 focus:text-sm"
      >
        본문으로 건너뛰기
      </a>
      {/*
        **사이드바와 본문이 나란하다**(M14/14A · 와이어프레임). `md` 미만에서는 이 묶음이 그냥
        위아래이고, 머리띠(앱 이름)만 남아 앞 판과 같은 모양이다 — 탐색은 아래 고정 탭이 든다.

        `h1` 은 **한 노드**다. 폭마다 다른 h1 을 그리면 한 문서에 머리글이 둘이 되고, 그 가운데
        하나가 CSS 로만 숨어 있어 도구마다 다르게 읽는다. 그래서 그 노드를 **사이드바 묶음
        안**에 두고 배치만 갈린다: 좁으면 위쪽 띠, 넓으면 사이드바의 머리다.
      */}
      <div className="md:flex md:min-h-screen md:items-stretch">
        <div className="flex flex-col border-b border-line md:w-54 md:shrink-0 md:border-r md:border-b-0">
          <header className="px-4 py-3 sm:px-6 md:px-4">
            <h1 className="text-base font-extrabold tracking-tight">
              {APP_NAME_PARTS.map((part, at) => (
                <Fragment key={part}>
                  {at === 0 ? null : <span className="text-accent">-</span>}
                  {part}
                </Fragment>
              ))}
            </h1>
          </header>
          {atLogin ? null : (
            <>
              <nav aria-label="화면" className="hidden flex-col gap-1 px-2 md:flex">
                {SIDEBAR_SLOTS.map((slot) => (
                  <NavLink key={slot.id} to={slot.path} end={slot.path === '/'} className={sidebarLinkClass}>
                    <ScreenIcon slotId={slot.id} />
                    {slot.label}
                    <SlotBadge slotId={slot.id} unread={unreadCount} bidBox={bidBoxCount} place="nav" />
                  </NavLink>
                ))}
              </nav>
              {/*
                **사업자명과 로그아웃은 사이드바의 발치**다(와이어프레임). 이름은 **받은 뒤에만**
                말한다 — 아직 받지 못한 동안 아무 말도 하지 않는 것이 정직한 쪽이고, 받았는데
                그 칸이 비었으면 그 사실을 사유로 말한다(운영자가 미설정을 알아야 한다).
              */}
              <div className="mt-auto hidden flex-col gap-2 px-4 py-4 md:flex">
                {profile.data === undefined ? null : (
                  <p data-testid="nav-trade-name" className="text-sm break-words text-ink-soft">
                    {profile.data.tradeName ?? <AbsentValue reason="notEntered" />}
                  </p>
                )}
                {signOutButton}
              </div>
            </>
          )}
        </div>
        <div className="flex min-w-0 flex-1 flex-col">
          {/*
            **로그아웃 실패는 폭과 무관한 자리에 선다**(cr H-1). 앞 판은 이 알림이 `md:hidden`
            하단 탐색 **안**에 있어서, 로그아웃 버튼이 머리글에 있는 데스크톱에서는 실패가
            **아무 데도 뜨지 않았다** — 숨는 쪽이 접근성 트리에서도 빠지는 성질(이 셸이 두
            탐색을 가르는 근거)이 그대로 침묵을 만들었다. jsdom test 는 CSS 가 없어 그 축에
            공허했다. 이제 로그아웃 버튼이 사이드바 발치로 갔으므로 그 사유는 그대로다.
          */}
          {signOutFailed ? (
            <p
              data-testid="sign-out-failure"
              role="alert"
              className="border-b border-line px-4 py-2 text-sm text-bad-ink sm:px-6"
            >
              로그아웃하지 못했습니다. 다시 시도해 주세요.
            </p>
          ) : null}
          {/*
            본문은 포커스를 받을 수 있는 자리다(`tabIndex={-1}`) — 이동 뒤 포커스가 머리로 간다.
            좁은 화면에서는 아래 고정 탭이 본문을 덮으므로 그만큼 바닥 여백을 둔다.
          */}
          <main id="main" ref={mainRef} tabIndex={-1} className={atLogin ? '' : 'pb-28 md:pb-0'}>
            <Outlet />
          </main>
        </div>
      </div>
      {/*
        **DOM 순서가 disclosure 의 탭 순서다**(cr M-2). 패널을 토글보다 앞에 두면, 펼친 키보드
        운영자가 Tab 을 눌렀을 때 드러난 링크가 아니라 탐색 **밖**으로 나간다(닿으려면 Shift+Tab —
        편 사람이 기대하는 반대 방향이다). 그래서 DOM 은 `목록(마지막이 토글) → 패널` 이고, 시각
        배치만 `flex-col-reverse` 로 뒤집어 패널이 탭 줄 위에 선다.

        **패널을 늘 그린다**(cr L-2). 조건부로 그리면 접힌 동안 `aria-controls` 가 **없는 id** 를
        가리킨다. `hidden` 으로 가리면 IDREF 가 늘 서고, 숨는 동안 접근성 트리와 포커스 순서에서
        함께 빠진다.
      */}
      {atLogin ? null : (
        <nav
          aria-label="화면"
          className="bv-tabbar fixed inset-x-0 bottom-0 z-20 flex flex-col-reverse border-t border-line md:hidden"
        >
          <ul className="flex items-stretch">
            {PRIMARY_SLOTS.map((slot) => (
              <li key={slot.id} className="flex flex-1 items-stretch">
                <NavLink to={slot.path} end={slot.path === '/'} className={tabLinkClass}>
                  {/*
                    배지가 **같은 자리에서** 선다 — 넓은 화면에만 수가 보이면 좁은 화면의
                    운영자는 같은 사실을 알 길이 없다.

                    **라벨 곁이 아니라 아이콘의 오른쪽 위다**(M18/18R-5). 라벨 곁에 두지 않는
                    까닭은 그대로다: 390px / 다섯 칸이면 칸당 ≈78px 인데 「내 입찰함」 다섯 자와
                    배지를 한 줄에 두면 「내 입찰 / 함」으로 꺾였고, 배지가 그려지지 않는 화면에서
                    꺾이지 않는 것이 그 **음성 대조**였다(v L-1 · cr D9). 앞 판은 그래서 배지를
                    **아래 줄**로 내렸는데, 그러자 배지가 칸의 오른쪽 아래 구석에 앉아 라벨과
                    떨어지고 칸도 자랐다 — 이제 흐름에서 빼 아이콘에 건다(`.bv-tab-badge`).
                    DOM 차례는 그대로라 링크의 이름은 **라벨 다음에 수**다. 그대로인 것은 **선언된
                    최소 상자**(`min-h-12`)와 타깃 수이고, 그려지는 칸 높이는 배지가 차지하던 줄만큼
                    내려가 이제 그 최소(48)에 붙는다.
                  */}
                  <ScreenIcon slotId={slot.id} />
                  <span>{slot.label}</span>
                  <SlotBadge slotId={slot.id} unread={unreadCount} bidBox={bidBoxCount} place="nav-tab" />
                </NavLink>
              </li>
            ))}
            <li className="flex flex-1 items-stretch">
              {/*
                설정 탭은 disclosure 다. 시작하기·설정에 있을 때 버튼도 현재로 표시한다.

                **라벨이 품은 집합의 이름이 아니다 — 리디자인이 그렇게 두었고 이 slice 는 되돌리지
                않았다**(M18/18R-2 · 사후 리뷰 M-29). 승인으로 읽지 말 것. 이 버튼이 펼치는 것은
                시작하기와 설정 **둘**이고 라벨은 그 가운데 하나의 이름이다 — 미완 계정의 첫 걸음인
                시작하기가 「설정」 뒤로 숨고, 그 자리를 찾는 길이 라벨에 없다. 라벨을 집합의 이름으로
                두거나 시작하기를 주 탭으로 되돌리는 것은 **탐색 구조의 결정**이라 운영자가 정한다.
              */}
              <button
                type="button"
                ref={moreButtonRef}
                onClick={() => setMoreOpen(!moreOpen)}
                aria-expanded={moreOpen}
                aria-controls="nav-more"
                aria-current={moreActive ? true : undefined}
                data-testid="nav-more-toggle"
                className={tabLinkClass({ isActive: moreActive })}
              >
                <ScreenIcon slotId="settings" />
                <span>설정</span>
              </button>
            </li>
          </ul>
          <div id="nav-more" data-testid="nav-more" hidden={!moreOpen} className="border-t border-line p-2">
            <ul className="flex flex-col gap-1">
              {MORE_SLOTS.map((slot) => (
                <li key={slot.id}>
                  <NavLink to={slot.path} className={navLinkClass}>
                    <ScreenIcon slotId={slot.id} />
                    {slot.label}
                    <SlotBadge slotId={slot.id} unread={unreadCount} bidBox={bidBoxCount} place="nav-more" />
                  </NavLink>
                </li>
              ))}
              <li>{signOutButtonInMore}</li>
            </ul>
          </div>
        </nav>
      )}
    </div>
  );
}
