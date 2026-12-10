import { createElement, type ReactNode } from 'react';

/**
 * 공유 카드(M13/13B) — 테두리·모서리·바탕·여백 **한 자리**다.
 *
 * 앞 판은 같은 네 유틸리티가 열세 파일에 복제돼 있었고(착수 실측: `rounded-lg border border-line`
 * 꼴 21곳 / 13 파일), 한 자리를 고치면 나머지가 갈렸다.
 *
 * **요소를 닫힌 유니온으로 받는다.** 목록 안의 카드는 `li` 여야 하고(그러지 않으면 `ul` 의 내용
 * 모형이 깨진다) 화면 절은 `section` 이다. 다형 `as` 를 임의 컴포넌트로 열지 않는 이유는 그
 * 순간 props 가 합집합이 되어 타입이 흐려지기 때문이다 — 여기서 여는 것은 **내장 태그 넷**뿐이다.
 *
 * **표시층을 들여오지 않는다.** 들여오는 순간 이 파일이 어휘 게이트의 **의무**가 되고
 * `GATE_MOUNTED_CARDS` 등식이 붉는다 — 그 등식이 이 규율의 측정 자리다(설계 검토 §2b).
 */
export const CARD_ELEMENTS = ['li', 'div', 'section', 'article'] as const;

export type CardElement = (typeof CARD_ELEMENTS)[number];

/** 안쪽 여백 — 카드가 **줄**이면 좁고(`sm`), 묶음이면 보통(`md`), 얼굴이면 넓다(`lg`). */
export const CARD_PADDINGS = ['sm', 'md', 'lg'] as const;

export type CardPadding = (typeof CARD_PADDINGS)[number];

const PADDING_CLASS = {
  sm: 'p-3',
  md: 'p-4',
  // 얼굴(빈·오류·세션 없음)처럼 **가운데 정렬된 한 덩어리**가 쓰는 넓은 여백. 앞 판은 그 자리가
  // `cardClass()` 에 `p-6` 을 덧붙여 **`p-4` 와 `p-6` 이 한 요소에** 섰고, 어느 쪽이 이기는지는
  // Tailwind 의 출력 순서에 달려 있었다(클래스 문자열 순서가 아니다 — cr L-3).
  lg: 'p-6',
} as const satisfies Record<CardPadding, string>;

const BASE_CLASS = 'bv-mcard rounded-2xl border border-line';

/**
 * 카드의 **면**(M18/18R-1). 앞 판은 가라앉힌 카드를 `opacity-60` 으로 흐렸고, 그러면 그 안의
 * 글자가 바탕과 **합성**되어 운영자가 반드시 읽어야 하는 배지가 2.78:1 까지 내려갔다(토큰에서
 * 계산 — 밝은 판 2.78 · 어두운 판 4.00, 둘 다 본문 기준 미달). 불투명도는 토큰이 아니라서 대비
 * 게이트의 쌍 모집단 밖이고, 그래서 CI 는 초록이었다.
 *
 * 가라앉히는 축을 **면 한 겹**으로 옮긴다 — 글자는 제 토큰을 그대로 쓰고 카드가 다른 면이라는
 * 사실만 보인다.
 *
 * **그 면은 알약의 면과 접히지 않는다**(수정 라운드 1 — cr r1 M-1). 첫 판은 중립 어조의 면을
 * 빌렸는데 중립·부재 알약의 바탕이 같은 토큰이라, 취소 카드 위의 「취소된 공고」 배지와 부재 값
 * 배지가 바탕과 한 면이 되어 **알약이라는 사실**이 사라졌다. 전용 토큰으로 두고 접힘을 대비
 * test 가 두 판에서 센다 — 그 단언의 모집단은 **어조 표 전부**다(라운드 2 — M-4: 손으로 고른
 * 둘만 보던 판에서 어두운 판의 적합 알약이 1.001 로 접혀 있었다).
 *
 * **바탕을 배타적으로 준다**: 한 요소에 `bg-*` 둘을 붙이면 승부가 생성된 CSS 의 차례에 달리고,
 * 그 차례는 토큰 선언 순서를 따른다 — 이 저장소가 이미 한 번 밟은 자리다.
 */
const SURFACE_CLASS = { card: 'bg-card', muted: 'bg-card-muted' } as const;

type CardSurface = keyof typeof SURFACE_CLASS;

/**
 * 카드 한 장의 클래스 — `Card` 가 받을 수 없는 자리(자기 포커스 배선을 쥔 행)가 같은 표를 쓴다.
 */
export function cardClass(padding: CardPadding = 'md', surface: CardSurface = 'card'): string {
  return `${BASE_CLASS} ${SURFACE_CLASS[surface]} ${PADDING_CLASS[padding]}`;
}

export function Card({
  as,
  children,
  testId,
  padding = 'md',
  muted = false,
}: {
  readonly as: CardElement;
  readonly children: ReactNode;
  readonly testId?: string;
  readonly padding?: CardPadding;
  /** 가라앉힌 카드인가 — 흐리는 것이 아니라 **다른 면**에 선다(위 표). */
  readonly muted?: boolean;
}) {
  // `createElement` 로 그린다 — 내장 태그 **유니온**을 JSX 태그 자리에 그대로 둘 수 없고,
  // 분기 넷으로 펴면 같은 본문이 네 번 선다(그 사본이 갈리는 자리다).
  return createElement(
    as,
    { 'data-testid': testId, className: cardClass(padding, muted ? 'muted' : 'card') },
    children,
  );
}
