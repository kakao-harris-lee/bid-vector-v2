import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent, type ReactNode } from 'react';

import {
  addBidCase,
  listBidCases,
  listSuggestions,
  type SuggestionOrder,
  readDataFreshness,
  searchNotices,
  type BidCase,
  type NoticeSearchQuery,
  type NoticeSummary,
} from '../api/queries';
import { bidCasesQueryKey, DATA_FRESHNESS_QUERY_KEY, suggestionsQueryKey } from '../api/queryKeys';
import { addedNoticeTextOf } from '../display/bidBoxDisplay';
import { Button, LinkButton } from '../components/Button';
import { PageHeader } from '../components/PageHeader';
import { EmptyFace, ErrorFace, Skeleton } from '../components/ScreenFaces';
import { ToastHost, useToast } from '../components/Toast';
import { isUnauthorized, SignedOutFace, WriteFailureFace } from '../components/WriteFailure';
import {
  branchFreshnessTextOf,
  noticeBranchOf,
  listingAsOfTextOf,
  suggestionsEmptyDisplayOf,
} from '../display/freshnessDisplay';
import {
  commonUnjudgedAxesOf,
  NOTICES_RESULT_STATE_DISPLAY,
  SUGGESTION_ORDER_CHOICES,
  SUGGESTION_ORDER_CONTROL_LABEL,
  SUGGESTION_ORDER_DEFAULT,
  SUGGESTION_ORDER_LABEL,
  SUGGESTIONS_RESULT_STATE_DISPLAY,
  SUGGESTIONS_SET_NAME,
} from '../display/noticeDisplay';
import {
  daysUntil,
  deadlineStampOf,
  instantDisplayOf,
  isPastDeadline,
  localInputToIso,
  readClock,
} from '../display/timeDisplay';
import { displayOrUnknown } from '../display/stateDisplay';
import { useSessionCsrf } from '../session/useSessionCsrf';

import { NoticeCard, SuggestionCard, UnjudgedAxes } from './NoticeCard';
import { OnboardingBanner } from './OnboardingScreen';

/**
 * 카드 목록의 격자 — **좁은 폭에서 트랙의 하한을 0 으로 둔다**(M18/18E 화면 걸음 D-31).
 *
 * 한 열일 때 `grid-template-columns` 가 없으면 트랙이 항목의 **min-content** 로 커진다. 카드는
 * `min-width: auto` 인 격자 항목이고 `overflow-wrap: break-word`(`break-words`)는 **보이는 줄만
 * 끊고 min-content 를 줄이지 않는다** — 그래서 상류 원문에 끊을 수 없는 긴 토막이 섞이면 카드가
 * 보이는 폭보다 넓어지고 문서 전체가 가로로 넘친다(실측: 390 폭에서 카드 440 · 문서 458 · 터치
 * 타깃 20 개가 뷰포트 밖). 하한을 0 으로 두면 트랙이 보이는 폭에 머물고 그 줄이 비로소 감긴다.
 *
 * 넓은 폭의 두 열은 **이미** 하한이 0 이라 무변동이다(`grid-cols-2` 가 `repeat(2, minmax(0,1fr))`).
 * 한 자리에 두는 까닭은 두 목록이 같은 선언을 쓰기 때문이다 — 사본 둘이면 한쪽만 고쳐진다.
 */
const CARD_GRID_CLASS = 'grid grid-cols-1 content-start gap-3 md:grid-cols-2';

/** 한 쪽 크기 — 계약의 상한(100) 안이다. 「더 보기」가 다음 쪽을 이어 붙인다(CR M-1). */
const PAGE_SIZE = 20;

/** 담기는 **실투찰 건**으로 연다 — 페이퍼는 별 화면이고 섞지 않는다(SET-03). */
const BID_KIND: BidCase['bidKind'] = 'REAL';

/**
 * 머리 요약 한 줄 — 지금 볼 공고 수와, 전체를 받았을 때만 오늘 마감인 수.
 *
 * **이 이름이 「자격 통과」를 말하지 않는 것이 계약의 조건이다**(「데이터」 절): 제안의 면허
 * 판정은 `ELIGIBLE | UNCERTAIN` 둘이고 **판정 불가는 미달이 아니므로**, 이 집합을 「자격 통과」로
 * 부르면 화면이 하지 않은 판정을 했다고 말하게 된다.
 *
 * **M18/18A — 앞 문장이 「이름이 「감시 조건 통과」인 것이 계약의 조건이다」였다.** 리디자인이
 * 글자를 「지금 볼 공고」로 바꾼 뒤에도 그 단언이 남아, KDoc 이 **코드가 더 이상 쓰지 않는 글자**를
 * 계약의 조건이라 말했다(사후 리뷰 M-32). 조건은 「자격 통과라고 부르지 않는다」 쪽이고 지금
 * 글자도 그것을 지킨다 — 어느 이름을 쓰느냐는 그 조건이 정하지 않는다.
 *
 * **M18/18R-2 — 그 포인터를 고쳐 적는다.** 앞 문장은 「머리에 집합의 근거를 되살리는 일과 7일 축의
 * 처분은 **18R 의 몫**」이라 적었고, 18R 은 둘 다 하지 않았다 — 머리 요약의 당일 축은 운영자의
 * 정보 구조 결정으로 보아 그대로 두었고(리디자인이 그렇게 두었고 되돌리지 않았다), 머리에 근거를
 * 되살리는 일은 **보이는 글자**를 바꾸는 일이라 문구·기능 slice(18B)의 자리다. 포인터가 거짓으로
 * 남지 않게 여기 적는다.
 *
 * **분자는 상한을 넘지 않을 때만 붙인다.** 분모는 서버가 준 `total`(표시 상한 적용 **전**)이고
 * 분자는 받은 행에서만 셀 수 있다 — 둘을 한 문장에 걸면 화면이 **보지 못한 건까지 센 척**한다.
 * 상한을 넘었다는 사실 자체는 기존 공시가 따로 말하므로(M13 잔여 ⓐ) 여기서 대신하지 않는다.
 * **분자가 둘이 된 뒤에도 같다** — 상한을 넘으면 **둘 다** 말하지 않는다.
 *
 * **M18/18R-3 — 당일 곁에 「마감 임박」이 선다**(계약 D-8). 당일 축은 **그대로**다(운영자의 정보
 * 구조 결정). 그 축은 밤늦게 볼 때 내일 아침에 닫히는 공고를 말하지 못하므로, 그것을 말하는 수를
 * 하나 더 둔다. 못 박은 것이 셋이다:
 *
 *  · **겹치지 않는다** — 오늘 닫히는 것은 「오늘 마감」만 센다. 그래서 두 수를 **더해 읽을 수
 *    있다**(한 줄에 선 수는 더해 보라는 초대다 — 성적표 네 칸과 같은 규율).
 *  · 문턱을 **다시 읽지 않는다** — 「임박」은 **마감 도장의 어조가 「곧」인 공고**이고, 그 판정을
 *    도장을 내는 함수에게 묻는다. 날 수의 상수를 여기서 다시 읽으면 어조 규칙이 바뀌는 날 머리의
 *    수와 카드의 생김새가 **갈린다** — 지금은 둘이 같은 함수를 지나므로 갈릴 자리가 없다.
 *  · 근거가 「오늘 마감」과 **같은 집합**이다 — 같은 `rows`, 같은 상한 가드. 서버 변경 0.
 */
function watchSummaryTextOf(
  listed: { readonly rows: readonly { readonly deadlineAt?: string | null }[]; readonly total: number },
  now: Date,
): string {
  const head = `${SUGGESTIONS_SET_NAME} ${listed.total}건`;
  if (listed.total !== listed.rows.length) {
    return head;
  }
  /*
    **이미 지난 건은 세지 않는다**(M18/18R-1). 달력일만 보면 아침에 끝난 공고가 저녁까지 「오늘
    마감」에 들어 운영자가 아직 할 수 있는 일로 읽는다. 「지났는가」의 술어는 표시층 한 자리이고
    카드의 어조·다음 행동이 같은 답을 쓴다 — 머리 요약이 그 둘과 다른 수를 말할 자리가 없다.
  */
  const today = listed.rows.filter(
    (row) => daysUntil(row.deadlineAt, now) === 0 && !isPastDeadline(row.deadlineAt, now),
  ).length;
  /*
    **도장의 어조를 읽는다 — 날 수를 다시 세지 않는다**(계약 D-8 ⓑ). 「곧」 어조는 그 함수 안에서
    당일도 지난 마감도 **아닌** 쪽으로만 서므로(당일은 「급함」, 지난 것은 「차분」) 위 수와 겹칠
    자리가 구성상 없다 — 그 사실을 짝 단언이 경계 넷에서 잰다.
  */
  const soon = listed.rows.filter((row) => {
    const stamp = deadlineStampOf(row.deadlineAt, now);
    return stamp.shape === 'stamp' && stamp.tone === 'soon';
  }).length;
  // 0 인 절은 **뗀다**(이 자리의 관례) — 「0건」을 그리면 없는 할 일이 머리에 선다.
  return [today === 0 ? null : `오늘 마감 ${today}건`, soon === 0 ? null : `마감 임박 ${soon}건`, head]
    .filter((one) => one !== null)
    .join(' · ');
}

/** 운영자가 적는 칸 — **서버 파라미터 이름 그대로**다(사본을 두면 둘이 갈린다). */
type FieldId = 'q' | 'agency' | 'amountMin' | 'amountMax' | 'deadlineFrom' | 'deadlineTo';
type SearchForm = Readonly<Record<FieldId, string>>;

const EMPTY_FORM: SearchForm = {
  q: '',
  agency: '',
  amountMin: '',
  amountMax: '',
  deadlineFrom: '',
  deadlineTo: '',
};

/** 칸의 모양 — 적는 방법만 다르고 뜻은 서버 파라미터가 정한다. */
type FieldKind = 'text' | 'numeric' | 'instant';

interface ChipField {
  readonly field: Exclude<FieldId, 'q'>;
  readonly label: string;
  readonly kind: FieldKind;
}

interface ChipAxis {
  readonly id: string;
  readonly label: string;
  readonly fields: readonly ChipField[];
}

/**
 * **조건은 칩이다**(§6.5 「검색 우선·필터는 칩」). 앞 판은 접힌 입력칸 셋이라 조건이 걸려
 * 있는지가 접힌 채로는 보이지 않았다 — 칩은 **적용된 조건을 자기 얼굴에** 싣는다.
 *
 * **축은 서버의 기존 파라미터뿐이다**(팀장 착수 판정 ⓒ). 구간 프리셋(「1억 미만」·「3일 내」)을
 * 두지 않는 이유가 둘이다: 그 구간 값이 화면에 사는 정책 상수가 되고, 마감일 쪽은 KST 날 경계
 * 셈을 화면이 다시 지어야 한다. 입력칸 칩은 `timeDisplay` 의 변환 한 자리로 선다.
 */
const FILTER_CHIPS = [
  {
    id: 'agency',
    label: '기관',
    fields: [{ field: 'agency', label: '기관명', kind: 'text' }],
  },
  {
    id: 'amount',
    label: '금액대',
    fields: [
      { field: 'amountMin', label: '기초금액 하한', kind: 'numeric' },
      { field: 'amountMax', label: '기초금액 상한', kind: 'numeric' },
    ],
  },
  {
    id: 'deadline',
    label: '마감일',
    fields: [
      { field: 'deadlineFrom', label: '마감일 부터', kind: 'instant' },
      { field: 'deadlineTo', label: '마감일 까지', kind: 'instant' },
    ],
  },
] as const satisfies readonly ChipAxis[];

/**
 * **수출한다**(M14/14F r1 · cr r1 LOW): 호출부가 펼치지 않고 손으로 적게 된 뒤로, 이 표가
 * 자랄 때 호출부가 뒤처져도 아무도 붉지 않는 틈이 생겼다 — 짝 test 가 **표의 칸 전수**가
 * 그려진 입력에 실리는지 재고, 그러려면 그 test 가 이 표를 읽어야 한다.
 *
 * **칸마다 `inputMode` 를 적는다**(M14/14F): 없는 칸을 `undefined` 로 적어 두면 부르는 자리가
 * 펼치지 않고 **속성을 적을 수 있다**(「암묵 레이블 위의 이름 덮어쓰기 0」 술어가 펼친 속성을
 * 증명 불가로 센다). 적지 않으면 합집합 가운데 그 칸이 없는 갈래가 생겨 접근이 서지 않는다.
 */
export const FIELD_INPUT = {
  text: { type: 'text', inputMode: undefined },
  numeric: { type: 'text', inputMode: 'numeric' },
  instant: { type: 'datetime-local', inputMode: undefined },
} as const satisfies Record<FieldKind, { readonly type: string; readonly inputMode?: 'numeric' }>;

/**
 * 숫자 칸의 **유일한 해석기**(수정 라운드 1 — 리뷰 H-1). 표시 값과 wire 값이 같은 함수에서 온다.
 *
 * 앞 판은 `Number.parseInt` 였고 그것은 **앞부분만** 읽는다 — `100,000,000` 이 `100` 이 되어
 * 칩은 「1억」을, wire 는 「100원」을 말했다. 서버 계약이 같은 자리에서 반대를 못박았다: 정수
 * 칸은 **숫자와 선택적 부호만** 받고, 형식 오류는 조용히 절삭·변환하지 않고 400 이다. 그래서
 * 화면도 **고쳐 주지 않는다** — 받지 않고 사유를 보인다(쉼표를 몰래 걷으면 그 다음은 단위와
 * 한글이고, 그때마다 운영자가 보낸 것과 보이는 것이 갈린다).
 */
function numericInputToInt(raw: string): number | null {
  const text = raw.trim();
  return /^-?\d+$/u.test(text) ? Number(text) : null;
}

/**
 * 빈 칸은 **조건이 아니다** — 빈 문자열·0 을 조건으로 보내면 서버가 다른 질문을 받는다.
 *
 * **이 함수가 「검색 중인가」의 유일한 출처이기도 하다**: 조건 집합이 비면 기본 화면(제안)이고,
 * 하나라도 있으면 그 결과가 목록을 대신한다. 두 판정을 따로 적으면 「조건이 있는데 제안이
 * 보인다」 같은 틈이 생긴다.
 */
function conditionsOf(form: SearchForm): Omit<NoticeSearchQuery, 'page' | 'size'> {
  const amountMin = numericInputToInt(form.amountMin);
  const amountMax = numericInputToInt(form.amountMax);
  // 운영자가 적은 지역 시각 → wire 의 순간. 그 변환은 `timeDisplay` 한 자리다(M9 D-1).
  const deadlineFrom = localInputToIso(form.deadlineFrom);
  const deadlineTo = localInputToIso(form.deadlineTo);
  return {
    ...(form.q.trim() === '' ? {} : { q: form.q.trim() }),
    ...(form.agency.trim() === '' ? {} : { agency: form.agency.trim() }),
    ...(amountMin === null ? {} : { amountMin }),
    ...(amountMax === null ? {} : { amountMax }),
    ...(deadlineFrom === null ? {} : { deadlineFrom }),
    ...(deadlineTo === null ? {} : { deadlineTo }),
  };
}

/**
 * 보내기 전에 **화면이 먼저 아는 것**(수정 라운드 1 — 리뷰 M-1). 서버가 400 으로 못박은 조합을
 * 그대로 보내면, 그 400 은 **어느 입력이 틀렸는지 싣지 않으므로** 운영자가 받는 것은 영원히
 * 실패하는 「다시 시도」 하나다. 규칙을 한 벌 더 적는 것이 아니라 **같은 계약을 읽는 것**이다 —
 * 값(0 이상 · 역전 금지)은 서버 schema 의 조건 그대로다.
 */
interface FilterProblem {
  readonly axis: string;
  readonly message: string;
}

function problemsOf(form: SearchForm): readonly FilterProblem[] {
  const problems: FilterProblem[] = [];
  for (const axis of FILTER_CHIPS) {
    for (const field of axis.fields) {
      const raw = form[field.field].trim();
      if (raw === '') {
        continue;
      }
      if (field.kind === 'numeric' && numericInputToInt(raw) === null) {
        problems.push({ axis: axis.label, message: `${field.label}: 숫자만 적어 주세요` });
      }
      if (field.kind === 'instant' && localInputToIso(raw) === null) {
        problems.push({ axis: axis.label, message: `${field.label}: 날짜와 시각을 다 적어 주세요` });
      }
    }
  }
  const amountMin = numericInputToInt(form.amountMin);
  const amountMax = numericInputToInt(form.amountMax);
  for (const [label, value] of [
    ['기초금액 하한', amountMin],
    ['기초금액 상한', amountMax],
  ] as const) {
    if (value !== null && value < 0) {
      problems.push({ axis: '금액대', message: `${label}: 0 이상만 받습니다` });
    }
  }
  if (amountMin !== null && amountMax !== null && amountMin > amountMax) {
    problems.push({ axis: '금액대', message: '하한이 상한보다 큽니다' });
  }
  const deadlineFrom = localInputToIso(form.deadlineFrom);
  const deadlineTo = localInputToIso(form.deadlineTo);
  if (deadlineFrom !== null && deadlineTo !== null && deadlineFrom > deadlineTo) {
    problems.push({ axis: '마감일', message: '시작이 끝보다 늦습니다' });
  }
  return problems;
}

function queryOf(form: SearchForm, page: number): NoticeSearchQuery {
  return { page, size: PAGE_SIZE, ...conditionsOf(form) };
}

function hasConditions(form: SearchForm): boolean {
  return Object.keys(conditionsOf(form)).length > 0;
}

/** 그 칸들을 비운 폼 — 칩 하나를 지우는 일이 다른 조건을 건드리지 않는다. */
function withCleared(form: SearchForm, axis: ChipAxis): SearchForm {
  return { ...form, ...Object.fromEntries(axis.fields.map((one) => [one.field, ''])) };
}

/**
 * 조건 하나의 **보이는 값**. 시각은 **표시층의 문면**으로 낸다 — 운영자가 적은 벽시계를 그대로
 * 되비추면 이 저장소가 금지한 원문 자리가 하나 더 생긴다(M9 D-1 · D-4).
 */
function conditionTextOf(field: ChipField, value: string | number | undefined): string | null {
  if (value === undefined) {
    return null;
  }
  return field.kind === 'instant' ? instantDisplayOf(String(value)).text : String(value);
}

/**
 * 칩에 보이는 요약 — **보내는 조건 그 자체**에서 유도한다(수정 라운드 1 — 리뷰 H-1 장면 ⓑ).
 *
 * 앞 판은 **적용된 폼의 원문**을 읽었고, 그래서 「조건이 되는가」와 「칩이 값을 보이는가」가 서로
 * 다른 술어였다(숫자 축에서만 어긋났다). 제출 차단이 선 뒤에는 그 엄격함이 **도달할 수 없는
 * 방어**가 되어 느슨하게 되돌리는 변이가 초록이었다 — 그래서 술어를 하나 더 두는 대신 구조를
 * 바꿨다. 칩은 `conditionsOf` 가 낸 조건 객체를 그리므로 **칩이 말하는 것과 wire 로 나가는 것이
 * 같은 객체**다(빈 칸과 「조건 아님」이 그 객체에서만 갈린다).
 */
function chipSummaryOf(axis: ChipAxis, applied: SearchForm): string | null {
  const conditions = conditionsOf(applied);
  const parts = axis.fields
    .map((one) => conditionTextOf(one, conditions[one.field]))
    .filter((one): one is string => one !== null);
  return parts.length === 0 ? null : parts.join(' ~ ');
}

/**
 * 빈 화면의 **다음 걸음**(받는 항목 7). 상태마다 운영자가 할 수 있는 일이 다르고, **없는
 * 상태도 있다** — 「아직 수집 전」·「열린 공고가 없다」에 버튼을 두면 가짜 걸음이 된다.
 *
 * 전수는 표시 표의 키에서 받는다(그 표가 계약 enum 전수를 `satisfies` 로 들고 있다) — 상태가
 * 늘면 이 표가 컴파일에서 멈춘다.
 */
type NextStep =
  | { readonly kind: 'link'; readonly to: string; readonly label: string }
  | { readonly kind: 'clear'; readonly label: string };

const SUGGESTIONS_NEXT_STEP = {
  MATCHED: null,
  // 열린 공고 자체가 없다 — 조건을 넓혀도 통과할 후보가 없으므로 걸음을 지어내지 않는다.
  NO_OPEN_NOTICES: null,
  WATCH_NOT_CONFIGURED: { kind: 'link', to: '/settings', label: '설정에서 감시 조건 세우기' },
  NO_MATCH: { kind: 'link', to: '/settings', label: '설정에서 감시 조건 넓히기' },
} as const satisfies Record<keyof typeof SUGGESTIONS_RESULT_STATE_DISPLAY, NextStep | null>;

const NOTICES_NEXT_STEP = {
  MATCHED: null,
  NO_MATCH: { kind: 'clear', label: '조건 지우고 제안 보기' },
  // 수집 전은 **조건이 좁은 것이 아니다** — 조건을 지워도 나올 것이 없다.
  NOTHING_COLLECTED: null,
} as const satisfies Record<keyof typeof NOTICES_RESULT_STATE_DISPLAY, NextStep | null>;

function nextStepNode(step: NextStep | null, onClear: () => void): ReactNode {
  if (step === null) {
    return undefined;
  }
  switch (step.kind) {
    case 'link':
      return <LinkButton to={step.to}>{step.label}</LinkButton>;
    case 'clear':
      return <Button onClick={onClear}>{step.label}</Button>;
    default: {
      const unreachable: never = step;
      throw new Error(`모르는 다음 걸음: ${JSON.stringify(unreachable)}`);
    }
  }
}

/** 칩 하나의 펼침 칸 id — 버튼과 칸이 **다른 자리에 서므로** 이름을 한 함수가 짓는다. */
function chipPanelIdOf(axis: ChipAxis): string {
  return `chip-panel-${axis.id}`;
}

/**
 * 조건 칩의 **버튼 묶음** — 누르면 자기 칸이 펼쳐지고, 값이 서면 그 값과 지우기를 보인다.
 *
 * **펼침 칸은 이 안에 없다**(M18/18R-1). 앞 판은 칸을 자기 자식으로 그렸고 그 묶음이 가로 스크롤
 * 상자 **안**에 있어서, 펼친 칸의 오른쪽이 보이는 상자 밖으로 26~98px 나갔다(실측 — 마감일 칩은
 * 입력칸의 42%가 잘렸고, 스크롤바를 숨겨 두어 밀 수 있다는 표지도 없었다). 조건 입력칸은 이
 * 화면의 검색 경로이고, 그것이 잘리는 것은 스타일이 아니라 기능의 상실이다. 입찰함 탭이 이미
 * 같은 모양이다 — 탭 줄만 스크롤 상자이고 패널은 그 **형제**다.
 */
function FilterChipButton({
  axis,
  applied,
  expanded,
  onToggle,
  onClear,
}: {
  readonly axis: ChipAxis;
  readonly applied: SearchForm;
  readonly expanded: boolean;
  readonly onToggle: () => void;
  readonly onClear: () => void;
}) {
  const summary = chipSummaryOf(axis, applied);
  return (
    <span className="inline-flex shrink-0 items-center gap-1 rounded-full border border-line bg-card px-1">
      <button
        type="button"
        data-testid={`chip-${axis.id}`}
        aria-expanded={expanded}
        aria-controls={chipPanelIdOf(axis)}
        onClick={onToggle}
        className="inline-flex min-h-9 items-center px-3 text-13 font-semibold text-ink-soft"
      >
        {summary === null ? axis.label : `${axis.label} ${summary}`}
      </button>
      {summary === null ? null : (
        <button
          type="button"
          data-testid={`chip-clear-${axis.id}`}
          aria-label={`${axis.label} 조건 지우기`}
          onClick={onClear}
          className="inline-flex min-h-9 min-w-9 items-center justify-center px-2 text-sm"
        >
          ×
        </button>
      )}
    </span>
  );
}

/**
 * 조건 칩의 **펼침 칸** — 칩 줄의 형제로 선다(위 KDoc).
 *
 * 접힌 칸은 **DOM 에 두고 숨긴다**. 지우면 `aria-controls` 가 없는 자리를 가리켜 보조기기가
 * 「무엇을 펼치는 버튼인지」를 잃는다. 숨기는 수단이 `hidden` **속성**인 것이 요점이다 — 전역
 * CSS 가 그 속성에 `display:none` 을 `!important` 로 걸어 두어 이 칸의 `flex` 가 그것을 덮지
 * 못하고(실측), 그래서 접힌 칸은 터치 타깃 모집단에서도 빠진다.
 */
function FilterChipPanel({
  axis,
  form,
  expanded,
  onEdit,
}: {
  readonly axis: ChipAxis;
  readonly form: SearchForm;
  readonly expanded: boolean;
  readonly onEdit: (field: FieldId, value: string) => void;
}) {
  const panelId = chipPanelIdOf(axis);
  return (
    <span
      id={panelId}
      data-testid={panelId}
      hidden={!expanded}
      className="flex flex-col gap-2 rounded-md border border-line p-2"
    >
      {axis.fields.map((one) => (
          /*
            레이블이 터치 타깃 하한을 **자기도** 든다(13B 의 레이블 축). 그 게이트는 입력의
            종류를 **증명하지 못하면** 체크박스·라디오와 같은 의무를 씌우는데, 여기서 종류는
            위 표에서 오므로 원문에 리터럴이 없다 — 표를 풀어 쓰는 대신 의무를 채운다.
          */
          <label key={one.field} className="flex min-h-11 flex-col gap-1">
            <span className="text-xs text-ink-soft">{one.label}</span>
            {/*
              **펼치지 않고 칸을 적는다**(M14/14F). 「암묵 레이블 위의 이름 덮어쓰기 0」 술어는
              펼친 속성을 **증명 불가**로 센다(볼 수 없는 것을 통과시키지 않는 쪽이 그 축의
              방향이다). 이 표가 나르는 것은 `type` 과 `inputMode` 둘뿐이라 적어 두면 그 자리가
              증명되고, 값의 출처는 그대로 표 하나다.
            */}
            <input
              type={FIELD_INPUT[one.kind].type}
              inputMode={FIELD_INPUT[one.kind].inputMode}
              name={one.field}
              value={form[one.field]}
              onChange={(event) => onEdit(one.field, event.target.value)}
              className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm"
            />
          </label>
        ))}
    </span>
  );
}

/**
 * 화면 B — 오늘의 공고(§6.2 B).
 *
 * **기본 목록은 제안이다**(M13/13E, 받는 항목 8): 서버가 「마감 임박 × 자격 통과」 차례로 주는
 * 그 목록이 운영자가 매일 보는 것이고, 앞 판은 **검색 결과가 그 위**에 와서 제안이 아래로
 * 밀렸다(조건 없는 검색은 전체 목록이다). 검색하면 그 결과가 **제안 자리를 대신한다** — 두
 * 목록이 함께 서면 어느 쪽이 답인지 알 수 없다.
 *
 * 화면은 `/api/notices`·`/api/suggestions`·`/api/bid-cases` 만 부른다(계약의 operation 목록).
 * 빈 결과의 뜻·제안 목록이 빈 이유는 **서버 상태 값**에서 오고 화면이 추론하지 않는다(D-7E-4).
 * **정렬은 요청의 인자로만 바뀌고 화면은 받은 차례 그대로 그린다**(M18/18C 화면 걸음) — 제안에
 * 쪽 파라미터는 없고 정렬 인자는 18C 가 세웠다. 받은 뒤 다시 줄 세우지 않는 까닭은 서버의
 * 정렬이 **표시 상한 앞**에서 돌기 때문이다(상한 안에서 다시 세우면 「전체에서 큰 것」이 아니다).
 */
export function TodayNoticesScreen() {
  const queryClient = useQueryClient();
  // 쓰기를 하는 화면이다 — 새로고침 뒤에도 CSRF 값을 쥐게 한다(7A 알려진 제한 L-1).
  const { signedIn } = useSessionCsrf();
  const { toast, show, dismiss } = useToast();
  const [form, setForm] = useState<SearchForm>(EMPTY_FORM);
  const [submitted, setSubmitted] = useState<SearchForm>(EMPTY_FORM);
  const [openChip, setOpenChip] = useState<string | null>(null);
  /*
    **고른 차례는 이 방문의 화면 상태다**(계약 D-6) — 계정에 저장하지 않고, 이 화면의 다른 조건
    (검색 폼 · 열린 칩)이 사는 **같은 자리**에 둔다. 이 화면은 주소를 쓰지 않으므로(그 import 가
    없다) 어휘 밖의 글자가 요청에 실릴 길이 주소에 없다 — 값은 조작의 선택지에서만 오고 그
    선택지는 표에서 난다.
  */
  const [order, setOrder] = useState<SuggestionOrder>(SUGGESTION_ORDER_DEFAULT);
  // **한 번 읽고 내린다**(M9 D-1) — 카드마다 다시 읽으면 같은 목록의 두 카드가 서로 다른
  // 「지금」으로 남은 날을 센다. 벽시계를 읽는 자리는 `timeDisplay` 하나다.
  const [now] = useState(readClock);
  const searching = hasConditions(submitted);
  const problems = problemsOf(form);

  /**
   * CR M-1 — 앞 판은 첫 쪽만 불러 **전체 42건**을 보이면서 카드 20장만 냈다(나머지로 가는 길이
   * 없었다). 「더 보기」가 다음 쪽을 이어 붙인다 — 다음 쪽의 유무는 **헤더의 전체 건수**와
   * 지금까지 받은 수로 정한다.
   */
  const notices = useInfiniteQuery({
    queryKey: ['notices', submitted],
    queryFn: ({ pageParam }) => searchNotices(queryOf(submitted, pageParam)),
    initialPageParam: 0,
    // **조건이 없으면 묻지 않는다** — 조건 없는 검색은 전체 목록이고, 그것은 이 화면이 답하려는
    // 질문이 아니다(그 질문의 답은 제안이다).
    enabled: searching,
    getNextPageParam: (lastPage, allPages) => {
      const loaded = allPages.reduce((count, page) => count + page.rows.length, 0);
      // CR r2 L-10 — 빈 쪽을 받으면 더 받을 것이 없다. 계수와 행이 갈리는 상황에서 「더 보기」가
      // **아무것도 더하지 않으면서** 남는 자리를 막는다.
      if (lastPage.rows.length === 0) {
        return undefined;
      }
      return loaded < lastPage.total ? allPages.length : undefined;
    },
  });
  const noticePages = notices.data?.pages;
  const noticeRows = noticePages?.flatMap((page) => page.rows);
  const noticeSummary = noticePages?.[0];
  /*
    **차례는 질의 키에 든다**(계약 D-3) — 다른 차례의 응답이 같은 캐시 칸에 앉지 않는다. 그리고 그
    덕에 **D-8 이 거저 선다**: 앞 차례의 목록이 새 차례인 것처럼 보이는 창이 **없다**. 키와 캐시의
    관계는 그 키를 짓는 자리가 말한다(`suggestionsQueryKey` 의 문단) — **처음 가는 길과 되돌아가는
    길이 다르고**, 같은 주장을 길게 두 번 적지 않는다.

    기본일 때는 인자를 싣지 않는다 — 키에는 기본값이 들지만 **요청은 앞 판과 같다**.

    `queryFn` 을 **감싼다**: 참조를 그대로 넘기면 질의 라이브러리의 context 가 첫 인자로 들어와 그
    객체가 `sort` 가 된다(18C 가 남긴 사실 — 그래서 인자 추가와 이 감싸기가 같은 커밋이다).
  */
  const suggestions = useQuery({
    queryKey: suggestionsQueryKey(order),
    queryFn: () => listSuggestions(order === SUGGESTION_ORDER_DEFAULT ? undefined : order),
    enabled: !searching,
  });
  /**
   * **한 번 선 조작은 이 방문 동안 남는다**(계약 D-13 ⓐ · verifier V-2 · cr L-3).
   *
   * 두 까닭 중 하나면 선다. **줄이 있거나**(첫 읽기가 제안을 받았다) — **이미 골랐거나**(사람이
   * 이 방문에서 차례를 바꿨다). 뒤엣것을 **고르는 그 순간**에 기억하는 것이 요점이다: 차례는
   * 질의 키의 칸이라 바꾸는 순간 그 칸에 장이 없고, 줄만 보고 세우면 그 사이 조작이 사라진다.
   *
   * 「기본이 아닌 차례인가」로 갈음해 봤지만 **되돌아가는 길에 구멍이 있었다**: 이 저장소의
   * 질의 클라이언트는 쓰지 않는 칸을 5 분 뒤 버리므로(라이브러리 기본), 다른 차례로 5 분을
   * 넘긴 뒤 기본으로 돌아오면 그 칸이 비어 조작이 다시 사라진다. 고른 사실 자체를 든다.
   *
   * 기억을 **조작의 손잡이**에 두는 까닭은 이 저장소의 lint 가 다른 두 꼴을 막기 때문이다 —
   * 효과 안의 setState 도, 그릴 때의 ref 접근도. 손잡이에서의 setState 는 그 규칙 밖이고,
   * 무엇보다 **그 자리가 사실이 생기는 자리**다(사람이 고른 순간).
   */
  const [choseOrder, setChoseOrder] = useState(false);
  const sawSuggestions = choseOrder || (suggestions.data?.rows.length ?? 0) > 0;

  /**
   * **표에 없는 글자는 요청에 실리지 않는다**(계약 D-14). 조작의 값은 글자라 타입 단언으로
   * 넘기면 어휘 밖 글자가 그대로 질의 키와 요청에 닿는다 — **표의 키에서 찾아** 좁히고, 없으면
   * **아무 일도 하지 않는다**(조용히 기본으로 바꾸지 않는다 — 그 폴백이 곧 어휘를 지어내는 길이다).
   */
  const chooseOrder = (raw: string): void => {
    const found = SUGGESTION_ORDER_CHOICES.find((choice) => choice === raw);
    if (found !== undefined) {
      setOrder(found);
      setChoseOrder(true);
    }
  };
  /**
   * 카드들이 **공통으로** 든 미판정 축(M18/18B D-6′) — 목록 머리가 드는 집합이다.
   *
   * 목록이 **한 번** 센다: 카드마다 세면 같은 목록의 카드들이 서로 다른 교집합을 볼 수 있다
   * (「지금」을 한 번 읽어 내리는 것과 같은 규율이다).
   */
  const commonUnjudgedAxes = commonUnjudgedAxesOf(suggestions.data?.rows ?? []);
  /**
   * 신선도(M17/17C) — **검색 중에도 읽는다**. 「지금 보는 목록이 언제 것인가」는 제안이든 검색
   * 결과든 같은 사실이고, 수집이 멈춘 날 검색 결과 0 건을 「조건이 좁다」로 읽는 것이 이 slice 가
   * 고치려는 자리다.
   */
  const freshness = useQuery({ queryKey: DATA_FRESHNESS_QUERY_KEY, queryFn: readDataFreshness });
  const cases = useQuery({ queryKey: bidCasesQueryKey(BID_KIND), queryFn: () => listBidCases(BID_KIND) });

  const add = useMutation({
    mutationFn: (notice: NoticeSummary) =>
      addBidCase({ noticeNumber: notice.noticeNumber, noticeRound: notice.noticeRound, bidKind: BID_KIND }),
    onSuccess: async (opened) => {
      // 담기의 **역전이는 계약에 없다** — 그래서 토스트에 실행 취소를 두지 않는다(D-7E-5).
      //
      // **답은 응답의 상태가 정한다**(M18 후속 묶음 D-7′). 앞 판은 고정 문장이라, 이미 마감이
      // 지난 공고를 담으면 「담았습니다」만 서고 그 건이 곧 「마감 지남」인 것을 말하지 않았다 —
      // 담기의 문이 **새로 담은 건도 그 판정을 지나게** 하므로 첫 담기에도 생긴다.
      show({ text: addedNoticeTextOf('added', opened.state) });
      await queryClient.invalidateQueries({ queryKey: bidCasesQueryKey(BID_KIND) });
    },
    // 실패는 **서버 상태를 다시 읽고** 얼굴을 낸다(CR H-2) — 카드가 계속 「담기」를 보이면
    // 운영자는 다시 누르고, 그 사이 실제로 담겼는지는 아무도 모른다.
    onError: async () => {
      dismiss();
      await queryClient.invalidateQueries({ queryKey: bidCasesQueryKey(BID_KIND) });
    },
  });

  /**
   * **사유가 있으면 보내지 않는다**(리뷰 M-1). 서버가 400 으로 돌려줄 조합을 보내 봐야 운영자는
   * 어느 칩을 고쳐야 하는지 알 수 없다 — 그 400 은 틀린 입력을 싣지 않는다.
   */
  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (problems.length > 0) {
      return;
    }
    setSubmitted(form);
  }

  /** 조건을 모두 지운다 — **제안으로 돌아가는 길**이다(검색은 되돌릴 수 있어야 한다). */
  function clearAll(): void {
    setForm(EMPTY_FORM);
    setSubmitted(EMPTY_FORM);
    setOpenChip(null);
  }

  /** 칩 하나만 지운다 — 적용된 조건에서 그 칸들만 뺀다(나머지 조건은 그대로다). */
  function clearChip(axis: ChipAxis): void {
    setForm(withCleared(form, axis));
    setSubmitted(withCleared(submitted, axis));
  }

  const inBox = new Set((cases.data ?? []).map((row) => `${row.noticeNumber}\u0000${row.noticeRound}`));

  /** 카드의 **다음 행동 하나**(§6.5) — 검색 결과와 제안이 같은 버튼을 쓴다(§6.2 B). */
  function actionFor(notice: NoticeSummary): ReactNode {
    /*
      **취소 공고에는 다음 행동을 그리지 않는다 — 리디자인이 그렇게 두었고 이 slice 는 되돌리지
      않았다**(M18/18R-2 · 사후 리뷰 M-23). 승인으로 읽지 말 것.

      사실 둘을 적어 둔다. ⓐ **서버는 막지 않는다**: 건을 여는 operation 의 계약에 취소 공고를
      거부하는 선언이 없고, 서버 쪽에 공고의 그 상태를 보는 자리도 없다(이 slice 가 읽어 확인했다).
      그러니까 화면이 **서버가 허용하는 일**을 막고 있고, 막힌 사유를 말하는 글자도 없다(버튼이
      그냥 없다). ⓑ 이 노드가 사라지므로 그 testId 를 쓰는 여정이 취소 공고를 만나면 아무것도
      집지 못한다(오늘 fixture 에 취소 공고가 없어 드러나지 않는다).

      되돌리거나 사유를 말하게 하는 것은 **할 수 있는 일을 바꾸는 결정**이라 운영자가 정한다.
    */
    if (notice.status === 'Cancelled') {
      return null;
    }
    if (inBox.has(`${notice.noticeNumber}\u0000${notice.noticeRound}`)) {
      return (
        <LinkButton to="/bids" fullWidth>
          입찰함에서 보기
        </LinkButton>
      );
    }
    /*
      **지난 마감은 급한 건이 아니다**(M18/18R-1). 앞 판은 달력일만 보아서, 아침에 끝난 공고가
      저녁까지 붉은 「입찰함에 담기」를 달고 있었다 — 그 시점에 투찰할 수 없는 건이다. 어조와
      도장이 **같은 술어**를 쓴다.
    */
    const dueToday = daysUntil(notice.deadlineAt, now) === 0 && !isPastDeadline(notice.deadlineAt, now);
    return (
      <Button
        tone={dueToday ? 'emphasis' : 'primary'}
        fullWidth
        disabled={add.isPending}
        onClick={() => add.mutate(notice)}
        ariaLabel={`${notice.title ?? notice.noticeNumber} 입찰함에 담기`}
      >
        {dueToday ? '입찰함에 담기' : '담기'}
      </Button>
    );
  }

  // CR M-2 — 세션이 없다는 **서버의 답**을 소비한다. 재시도로 풀리지 않으므로 일시 장애와
  // 같은 얼굴을 내지 않는다.
  // CR r2 L-6 — 마운트 시점의 `signedIn` 뿐 아니라 **읽기 401**(떠 있는 화면에서 세션이
  // 끝난 경우)도 같은 답이다. 그 재시도는 영원히 실패한다.
  // `??` 연쇄는 **첫 오류 하나**만 봤다(CR r3 L-2) — 공고 읽기가 500 이고 건 목록이 401 이면
  // 로그인 얼굴로 가지 않았다. 셋 가운데 **하나라도** 401 이면 그 답이다.
  if (signedIn === false || [notices.error, suggestions.error, cases.error].some(isUnauthorized)) {
    return (
      <section data-testid="screen-home" className="mx-auto max-w-3xl p-4">
        <SignedOutFace />
      </section>
    );
  }

  return (
    <section data-testid="screen-home" className="mx-auto flex max-w-6xl flex-col gap-5 p-4 sm:p-6">
      {/*
        머리는 **한 자리**다(M14/14A 의 원시 요소). 요약은 **기본 상태에서만** 선다 — 검색 중에는
        그 자리의 답이 제안 수가 아니라 결과 건수이고, 그것은 목록 위의 공시가 말한다. 빈 자리로
        읽히는 값은 `PageHeader` 가 **그리지 않는다**.
      */}
      <PageHeader
        testId="home-header"
        title="오늘의 공고"
        summary={searching || suggestions.data === undefined ? undefined : watchSummaryTextOf(suggestions.data, now)}
      />

      {/*
        **「언제 것인가」 한 줄**(M17/17C · 리뷰 §7.4). 목록 **위**에 선다 — 아래 두면 0 건일 때
        운영자가 빈 자리를 먼저 읽고 조건을 의심한다.

        읽기가 아직 끝나지 않았거나 실패하면 **아무 줄도 그리지 않는다**: 「최신」도 「지연」도
        지어낼 수 없고, 알 수 없는 것을 신선으로 보이는 쪽이 훨씬 나쁘다. 제안 평가 시각은
        제안 목록이 있을 때만 — 그 값이 그 응답의 헤더다.
      */}
      {freshness.data === undefined ? null : (
        // `role="status"`(= `aria-live="polite"`)다(수정 r1 · cr L-8): 이 줄은 **조회로 늦게
        // 도착하고 다시 바뀐다** — 조용히 바뀌면 화면을 보지 않는 사람에게는 바뀌지 않은 것과
        // 같다. `polite` 라 입력을 끊지 않는다.
        <p data-testid="data-freshness" role="status" className="text-xs text-ink-soft">
          {freshness.data.branches.map(branchFreshnessTextOf).join(' · ')}
          {suggestions.data === undefined ? '' : ` · ${listingAsOfTextOf(suggestions.data)}`}
        </p>
      )}

      {/* 시작하기로 가는 **진입 하나**(M7/7E-2b, D-7E2b-4) — 서버의 미완이 0 이면 뜨지 않는다. */}
      <OnboardingBanner />

      <form onSubmit={submit} className="flex flex-col gap-2">
        <label className="flex flex-col gap-1">
          <span className="text-xs text-ink-soft">공고명·공고번호</span>
          <input
            name="q"
            value={form.q}
            onChange={(event) => setForm({ ...form, q: event.target.value })}
            className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm"
          />
        </label>
        <div className="bv-chips flex items-start gap-2 overflow-x-auto pb-1">
          {/*
            **「전체」 칩**(M14/14B · 팀장 판정 ②) — 와이어프레임 칩 줄의 맨 왼쪽이고, 뜻은 이미
            있는 `clearAll` 이다. 새 질의 인자도 새 정책 상수도 없다.

            `aria-pressed` 다: 이 칩은 **지금 조건이 없다는 상태**를 말하는 토글이고, 펼칠 묶음을
            가리키지 않으므로 `aria-expanded` 는 거짓이 된다(상태 배지·용어 줄과 같은 판단).
          */}
          <button
            type="button"
            data-testid="chip-all"
            aria-pressed={!searching}
            onClick={clearAll}
            /*
              **바탕을 분기마다 하나만 준다**(M18/18R-2 · 계약 D-6 · 사후 리뷰 M-20). 앞 판은 기본
              클래스에 `bg-card` 를 두고 켜진 분기에 `bg-ink` 를 더해, 한 요소에 `bg-*` 둘이 붙었다 —
              승부는 class 속성의 차례가 아니라 **생성된 CSS 의 차례**가 가르고 그 차례는 토큰 선언
              순서를 따른다. 오늘은 맞지만 `index.css` 의 두 토큰 순서를 바꾸면 **활성 칩이 조용히
              흰색이 된다**. 입찰함 탭이 이미 배타적인 꼴이다.
            */
            className={`inline-flex min-h-9 shrink-0 items-center rounded-full border border-control-line px-4 text-13 ${
              searching ? 'bg-card text-ink-soft' : 'bg-ink font-semibold text-card'
            }`}
          >
            전체
          </button>
          {FILTER_CHIPS.map((axis) => (
            <FilterChipButton
              key={axis.id}
              axis={axis}
              applied={submitted}
              expanded={openChip === axis.id}
              onToggle={() => setOpenChip(openChip === axis.id ? null : axis.id)}
              onClear={() => clearChip(axis)}
            />
          ))}
        </div>
        {/*
          **펼침 칸은 칩 줄의 형제다**(M18/18R-1 — 입찰함 탭이 이미 그 모양이다). 스크롤 상자 안에
          두면 펼친 칸의 오른쪽이 잘리고, 그 상자는 스크롤바를 숨겨 두어 잘렸다는 표지도 없다.
          칸은 **늘 그린다** — 접힌 동안 `hidden` 이라 접근성 트리와 포커스 순서에서 함께 빠지고,
          `aria-controls` 가 가리키는 자리는 사라지지 않는다.
        */}
        {FILTER_CHIPS.map((axis) => (
          <FilterChipPanel
            key={axis.id}
            axis={axis}
            form={form}
            expanded={openChip === axis.id}
            onEdit={(field, value) => setForm({ ...form, [field]: value })}
          />
        ))}
        {/*
          적은 것이 **사라지는 것보다 사라졌다고 말하는 쪽**이 낫다 — 조용히 걷거나 절삭하지
          않고 그대로 두고 사유를 보인다(서버 계약과 같은 방향).
        */}
        {problems.length === 0 ? null : (
          <ul data-testid="filter-problems" role="alert" className="flex flex-col gap-1 text-xs text-bad-ink">
            {problems.map((problem) => (
              <li key={`${problem.axis}/${problem.message}`}>
                {problem.axis} — {problem.message}
              </li>
            ))}
          </ul>
        )}
        <div className="flex flex-wrap gap-2">
          <Button type="submit" tone="primary">
            검색
          </Button>
          {/* 지울 조건이 없으면 **버튼도 없다** — 누를 때 아무 일도 없는 자리를 두지 않는다. */}
          {searching ? (
            <Button testId="search-clear" onClick={clearAll}>
              조건 지우기
            </Button>
          ) : null}
        </div>
      </form>

      {add.isError ? (
        <WriteFailureFace
          what="입찰함에 담지"
          error={add.error}
          onRetry={() => {
            if (add.variables !== undefined) {
              add.mutate(add.variables);
            }
          }}
        />
      ) : null}

      {searching ? (
        <div className="flex flex-col gap-3">
          {notices.isPending ? <Skeleton testId="notices-loading" /> : null}
          {notices.isError ? <ErrorFace testId="notices-error" onRetry={() => void notices.refetch()} /> : null}
          {noticeSummary === undefined || noticeRows === undefined ? null : (
            <>
              <p data-testid="notice-total" className="text-xs text-ink-soft">
                전체 {noticeSummary.total}건 · 지금 {noticeRows.length}장
              </p>
              {noticeRows.length === 0 ? (
                <EmptyFace
                  testId="notices-empty"
                  display={displayOrUnknown(NOTICES_RESULT_STATE_DISPLAY, noticeSummary.resultState)}
                  action={nextStepNode(NOTICES_NEXT_STEP[noticeSummary.resultState] ?? null, clearAll)}
                />
              ) : (
                <ul className={CARD_GRID_CLASS}>
                  {noticeRows.map((notice) => (
                    <NoticeCard
                      key={`${notice.noticeNumber}/${notice.noticeRound}`}
                      notice={notice}
                      now={now}
                      action={actionFor(notice)}
                    />
                  ))}
                </ul>
              )}
              {notices.hasNextPage ? (
                <div className="self-start">
                  <Button
                    testId="notices-more"
                    disabled={notices.isFetchingNextPage}
                    onClick={() => void notices.fetchNextPage()}
                  >
                    더 보기
                  </Button>
                </div>
              ) : null}
            </>
          )}
        </div>
      ) : (
        <div className="flex flex-col gap-3">
          <h3 className="text-sm font-bold">{SUGGESTIONS_SET_NAME}</h3>
          {/*
            **차례를 고른다**(M18/18C 화면 걸음 · 계약 D-4). 앞 판의 이 자리는 「마감이 가까운
            공고부터 보입니다」라는 **진술 한 줄**이었다 — 그때는 그 operation 이 정렬 인자를
            받지 않아 고를 수 있는 것이 없었고, 18A 가 드롭다운 표지를 걷어 평범한 줄로 두었다.
            18C 가 서버에 그 인자를 세웠고, 이제 **진짜 조작**이 그 자리에 선다.

            꼴은 **저장소의 고르는 조작 그대로**다(새 컴포넌트를 짓지 않는다) — `<label>` 이
            이름표를 묶어 보조기기에 닿는다. **터치 크기와 좁은 폭의 넘침은 이 걸음의 여정이
            잰다**(계약 D-12): 그 화면의 기존 터치 게이트들은 감시 조건이 없는 계정으로 돌아
            제안이 비고, 그러면 이 조작이 서지 않아 **아무것도 재지 못한다**(조작을 손톱만 하게
            줄여도 그 게이트들이 전부 초록이었다).

            **한 번 서면 이 방문 동안 남는다**(계약 D-13). 앞 판은 목록의 가지 안에 있어 차례를
            바꾸는 순간 사라졌다 — 키보드로 고르던 사람의 포커스가 떨어지고, 새 차례의 읽기가
            실패하면 **조작 없는 실패 얼굴**만 남아 다른 차례로 돌아갈 길이 없었다. 그래서 얼굴들
            **위**에 서고, 읽는 중 · 실패의 얼굴이 그 아래에 선다.

            **서지 않는 자리는 그대로다**: 검색 결과(고를 수 없다) · 제안이 **정말 없는** 빈 얼굴 ·
            **첫 읽기가 끝나기 전**(빈 목록으로 끝나면 깜빡인다). 그 셋을 [sawSuggestions] 가 가른다.

            선택지의 이름은 **표**에서 온다(어휘의 출처는 생성 타입 한 자리 · 손 목록 금지).
          */}
          {sawSuggestions ? (
            <label className="flex flex-col gap-1 self-start">
              <span className="text-xs text-ink-soft">{SUGGESTION_ORDER_CONTROL_LABEL}</span>
              <select
                data-testid="suggestion-order"
                name="suggestionOrder"
                value={order}
                onChange={(event) => chooseOrder(event.target.value)}
                className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm"
              >
                {SUGGESTION_ORDER_CHOICES.map((choice) => (
                  <option key={choice} value={choice}>
                    {SUGGESTION_ORDER_LABEL[choice]}
                  </option>
                ))}
              </select>
            </label>
          ) : null}
          {suggestions.isPending ? <Skeleton testId="suggestions-loading" rows={2} /> : null}
          {suggestions.isError ? (
            <ErrorFace testId="suggestions-error" onRetry={() => void suggestions.refetch()} />
          ) : null}
          {suggestions.data === undefined ? null : suggestions.data.rows.length === 0 ? (
            <EmptyFace
              testId="suggestions-empty"
              display={suggestionsEmptyDisplayOf(suggestions.data.resultState, noticeBranchOf(freshness.data))}
              action={nextStepNode(SUGGESTIONS_NEXT_STEP[suggestions.data.resultState] ?? null, clearAll)}
            />
          ) : (
            <>
              {/*
                **표시 상한 초과를 말한다**(팀장 착수 판정 ⓐ). `GET /api/suggestions` 에는 쪽
                인자가 없어 상한 초과분에 가는 길이 **없다** — 그 사실을 숨기면 운영자는 통과한
                건을 다 본 줄 안다. 상한은 전략의 값이므로 다음 걸음은 설정이다.
              */}
              {suggestions.data.total > suggestions.data.rows.length ? (
                <div className="flex flex-wrap items-center gap-2">
                  <p data-testid="suggestion-total" className="text-xs text-ink-soft">
                    통과 {suggestions.data.total}건 · 지금 {suggestions.data.rows.length}장
                  </p>
                  <LinkButton to="/settings">설정에서 표시 상한 넓히기</LinkButton>
                </div>
              ) : null}
              {/*
                **되풀이되던 줄을 머리 하나로**(M18/18B D-6′). 계약은 그 목록을 카드마다 싣고
                오늘의 서버는 공고의 값과 무관한 상수에서 내므로 **구조상 카드마다 같다**.

                그런데 화면이 「같은가」를 **묻지 않는다**: 교집합이 머리에 서고 그 밖이 카드에
                선다. 그러면 전부 같은 오늘은 머리만 서고, 갈리는 날에도 **공통은 머리 · 차이는
                그 카드에서만** 선다 — 계약의 두 문장이 한 술어에서 참이다.

                표제가 **보이는 줄**이다: 계약이 이 목록을 내는 목적이 「면허만 보면 끝」으로
                읽히지 않게 하는 것이고, 표제를 시각 은폐로 내리면 남는 글자는 조건 이름 셋뿐이다
                (사후 리뷰가 HIGH 로 잡은 자리의 형제다).
              */}
              <UnjudgedAxes axes={commonUnjudgedAxes} testId="suggestions-unjudged" />
              <ul className={CARD_GRID_CLASS}>
                {suggestions.data.rows.map((suggestion) => (
                  <SuggestionCard
                    key={`${suggestion.noticeNumber}/${suggestion.noticeRound}`}
                    suggestion={suggestion}
                    now={now}
                    action={actionFor(suggestion)}
                    commonUnjudgedAxes={commonUnjudgedAxes}
                  />
                ))}
              </ul>
            </>
          )}
        </div>
      )}

      <ToastHost toast={toast} onDismiss={dismiss} />
    </section>
  );
}
