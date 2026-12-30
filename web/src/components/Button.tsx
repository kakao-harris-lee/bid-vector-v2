import type { ReactNode } from 'react';
import { Link } from 'react-router';

/**
 * 공유 버튼(M13/13B) — **모양만** 든다. 어떤 전이를 부르는지는 화면의 일이다.
 *
 * 어조 셋과 크기 둘이 **표**다(유니온 × `Record` 전수). 화면마다 유틸리티 클래스를 적던 앞 판은
 * 같은 버튼이 네 가지 여백으로 갈렸고(착수 실측: `px-3 py-1` 24 · `px-2 py-1` 22 · `px-3 py-2` 10 ·
 * 그 밖 8), 그 가운데 **44px 을 넘는 것이 하나도 없었다**(착수 실측 101/101).
 *
 * **클래스 입력 prop 을 두지 않는다**(설계 검토 §2b). 호출자가 클래스를 덧붙일 수 있으면 크기
 * 규칙이 호출자마다 덮이고, 그때 이 표는 「권고」가 된다. 자리마다 다른 것은 `fullWidth` 하나다.
 */
export const BUTTON_TONES = ['primary', 'secondary', 'emphasis', 'danger'] as const;

/**
 * 어조는 **목록에서 유도한다** — 유니온을 따로 적으면 목록과 유니온이 갈리고, 그때 test 의
 * 「전수」가 조용히 줄어든다(돌 수 있는 것만 돈다). 표는 `Record` 라 목록이 늘면 컴파일이 멈춘다.
 */
export type ButtonTone = (typeof BUTTON_TONES)[number];

/** 크기 둘 — 최소 48px, 다음 행동은 52px다. */
export const BUTTON_SIZES = ['md', 'lg'] as const;

export type ButtonSize = (typeof BUTTON_SIZES)[number];

/**
 * **강조의 꼴 — 두 어조가 나눠 쓴다**(M18/18R-2 · 계약 D-5′ · 사후 리뷰 M-30).
 *
 * 리디자인은 이 꼴을 `danger` 한 이름에 두고 **행복 경로 여섯**에 썼다 — 근거 확인 · 나라장터 금액
 * 복사 · 시작하기로 가기 · 담기 · 다시 로그인 · 다시 시도. 어조 이름이 뜻을 잃으면 (a) 다음 사람이
 * 파괴적 행동에 무엇을 쓸지 알 수 없고 (b) **어조로 무언가를 재는 자리**가 틀린 집합을 본다
 * (터치 게이트가 어조 표에서 읽는 허용 테두리 집합이 화면의 주 CTA 전부에 걸렸다).
 *
 * 그래서 18R-2 는 **이름만 옮겼다**: 주 행동의 강조는 제 이름(`emphasis`)이 갖고, 파괴적 행동과
 * 그 확인 단계는 `danger` 에 남았다. 그때 두 어조의 계산된 색은 **서로 같았고**, 위험 행동을 다른
 * 색으로 가를지는 생김새의 결정이라 운영자에게 보고한 자리다.
 *
 * **M18/18R-3 — 운영자가 가르기로 정했다**(계약 D-9). `danger` 가 제 눈금 짝을 입는다. 대상은
 * **되돌릴 수 없는 행동을 실제로 일으키는 버튼**이고 오늘 둘이다: 탈퇴의 확인 실행 · 건너뜀의
 * 확인 실행(건너뜀이 가는 상태는 전이표의 **유일한 종단**이다 — 나가는 행이 0 이다). 로그아웃과
 * 모든 기기 로그아웃의 확인은 **대상이 아니다**(다시 로그인하면 된다) — 그 둘을 `emphasis` 로
 * 옮겼고, 두 어조의 색이 같던 동안에는 그 이름 선택에 보이는 결과가 없었다.
 *
 * **있는 붉은 눈금(`bad-*`)을 쓰지 않는 까닭**은 `index.css` 의 그 짝 주석이 든다(강조색과 1.22 —
 * 그대로 쓰면 「주 버튼과 같은 색이다」라는 지적이 남는다).
 *
 * **강조는 사본이 아니라 한 상수를 쓴다** — 그 꼴을 자리마다 적으면 한쪽만 고쳐진다.
 *
 * 테두리 한 겹은 **보이지 않는 선이 아니다**(실측: 채움 위에 1px 더 어두운 테두리가 그려진다).
 * 걷으면 그만큼 생김새가 바뀌고, 어조 표에서 경계 클래스를 **하나 이상** 읽어야 하는 터치 게이트의
 * 허용 집합도 함께 비므로 두 어조 모두 그 겹을 쥔다. `danger` 는 **제 글자색**으로 쥔다 — 강조의
 * 테두리 토큰을 빌리면 그 짝을 고치는 날 위험 버튼의 테두리가 함께 움직인다.
 */
const EMPHASIS_CLASS = 'border border-bad-ink/40 bg-accent text-accent-ink hover:opacity-90';

const TONE_CLASS = {
  primary: 'bg-ink text-card hover:opacity-90',
  secondary: 'border border-control-line bg-card text-ink hover:bg-neutral-skin',
  emphasis: EMPHASIS_CLASS,
  danger: 'border border-danger-ink/40 bg-danger-skin text-danger-ink hover:opacity-90',
} as const satisfies Record<ButtonTone, string>;

/**
 * **채운 어조인가**(M18/18R-4 · 계약 E-5) — 「한 묶음에 채운 어조 하나」를 재는 자리가 읽는 표다.
 *
 * 클래스 **글자**로는 가를 수 없다: 네 어조가 모두 바탕색을 쥐고(`bg-card` 도 바탕색이다) 셋이
 * 테두리도 쥔다. 그래서 가름은 **쓰임**이다 — 카드나 화면의 **다음 행동 하나**로 설 수 있는
 * 어조가 채운 어조다. `secondary` 는 그 곁에 서는 테두리 어조이고, `danger` 는 되돌릴 수 없는
 * 행동의 **확인 실행**에만 서는 자리라(위 짝 주석의 둘) 다음 행동으로 세지 않는다.
 *
 * `Record` 라 어조가 늘면 컴파일이 멈춘다 — 새 어조가 이 물음에 답하지 않고 들어오지 못한다.
 */
export const FILLED_TONE = {
  primary: true,
  secondary: false,
  emphasis: true,
  danger: false,
} as const satisfies Record<ButtonTone, boolean>;

/**
 * `min-h-12` 는 48px 이고 `min-h-13` 은 52px 다.
 * **상자 높이의 정본은 이 표**이고, 실제 크기는 터치 타깃 게이트가 **좁은 폭 전수**에서
 * 잰다(클래스 글자를 세는 단언은 그 축을 재지 못한다 — 폭 목록은 여정의 화면 표가 든다).
 */
const SIZE_CLASS = {
  md: 'min-h-12 px-4 py-2 text-sm',
  lg: 'min-h-13 px-5 py-3 text-base',
} as const satisfies Record<ButtonSize, string>;

const BASE_CLASS =
  'inline-flex items-center justify-center gap-2 rounded-xl font-bold disabled:cursor-not-allowed disabled:opacity-50';

/**
 * 어조·크기 한 쌍의 클래스 — **한 자리**다.
 *
 * 내보내는 이유는 `<Button>` 이 받을 수 없는 자리가 있기 때문이다: `role="tab"` 묶음처럼
 * 자기 ARIA 배선(`aria-selected`·`aria-controls`·`tabIndex`·방향키)을 쥔 버튼은 그 배선을 이
 * 컴포넌트로 옮기면 Button 이 탭 구현을 품게 된다. 그 자리는 **같은 표**를 쓰고 요소만 자기가
 * 그린다 — 사본이 생기지 않는 것이 요점이다.
 */
export function controlClass(tone: ButtonTone, size: ButtonSize): string {
  return `${BASE_CLASS} ${TONE_CLASS[tone]} ${SIZE_CLASS[size]}`;
}

interface SharedProps {
  readonly tone?: ButtonTone;
  readonly size?: ButtonSize;
  readonly children: ReactNode;
  readonly testId?: string;
  /**
   * 글자가 짧아 **뜻이 모자란** 자리에만 — 같은 글자가 여럿 서거나, 글자만으로 무엇을
   * 가리키는지 서지 않는 자리가 그것이다.
   *
   * 주는 자리에서도 **보이는 글자를 대신하지 않는다**: 이름은 그 글자를 **그대로 담고** 앞에
   * 신원·맥락만 붙인다(label-in-name). 대신하면 보는 것과 낭독이 갈리고, 보이는 글자로 조작을
   * 부르는 음성 입력이 그 자리를 집지 못한다.
   */
  readonly ariaLabel?: string;
  /**
   * 그 조작을 **설명하는 자리의 id**(M18/18E 화면 걸음 D-39) — 누르기 전에 알아야 할 것이 버튼
   * 곁에 글자로 서 있을 때, 컨트롤 단위로 옮겨 다니는 보조기기에 그 글자가 닿는 유일한 길이다.
   * 그 자리가 없으면 **주지 않는다**(없는 노드를 가리키면 설명이 조용히 사라진다).
   */
  readonly describedBy?: string;
  readonly title?: string;
  /** 모바일에서 한 줄을 다 쓰는 주 행동. 기본은 내용 폭이다. */
  readonly fullWidth?: boolean;
}

const widthClass = (fullWidth: boolean | undefined): string => (fullWidth === true ? ' w-full' : '');

export function Button({
  tone = 'secondary',
  size = 'md',
  type = 'button',
  onClick,
  disabled,
  children,
  testId,
  ariaLabel,
  describedBy,
  title,
  fullWidth,
}: SharedProps & {
  /** `submit` 은 폼이 쥔 자리에만. 기본이 `button` 인 이유는 폼 안의 버튼이 말없이 제출하지 않게 하려는 것이다. */
  readonly type?: 'button' | 'submit';
  readonly onClick?: () => void;
  readonly disabled?: boolean;
}) {
  return (
    <button
      type={type === 'submit' ? 'submit' : 'button'}
      onClick={onClick}
      disabled={disabled}
      data-testid={testId}
      aria-label={ariaLabel}
      aria-describedby={describedBy}
      title={title}
      className={`${controlClass(tone, size)}${widthClass(fullWidth)}`}
    >
      {children}
    </button>
  );
}

/**
 * 같은 모양의 **이동**(react-router `Link`). 버튼과 링크를 한 컴포넌트에 `as` 로 섞지 않는다 —
 * 섞으면 props 가 합집합이 되어 「이동인데 `onClick` 이 있다」 같은 꼴이 타입에서 선다.
 */
export function LinkButton({
  to,
  tone = 'secondary',
  size = 'md',
  children,
  testId,
  ariaLabel,
  describedBy,
  title,
  fullWidth,
}: SharedProps & { readonly to: string }) {
  return (
    <Link
      to={to}
      data-testid={testId}
      aria-label={ariaLabel}
      /*
        **받아 놓고 버리지 않는다**(M18 후속 묶음 · 계약 D-9). 앞 판은 이 꼴이 `describedBy` 를
        **props 로 받고 쓰지 않아**, 부르는 쪽은 설명을 걸었다고 믿는데 보조기기에는 닿지 않았다.
        설명이 필요한 조작이 이동인 자리는 실제로 있다(「그 항목으로 간다」 류) — 받지 않게 좁히는
        대신 **거는 쪽**을 골랐다. 링크에도 이 속성은 그대로 유효하다.
      */
      aria-describedby={describedBy}
      title={title}
      className={`${controlClass(tone, size)}${widthClass(fullWidth)}`}
    >
      {children}
    </Link>
  );
}
