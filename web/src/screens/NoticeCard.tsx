import { useId, type ReactNode } from 'react';
import { Link } from 'react-router';

import type { NoticeSummary, SuggestedNotice } from '../api/queries';
import { AbsentValue } from '../components/AbsentValue';
import { Card } from '../components/Card';
import { useTermHint } from '../components/KeyValueRow';
import { StateBadge } from '../components/StateBadge';
import { shownText } from '../display/caseDisplay';
import { BASE_AMOUNT_TERM_HINT, compactAmountTextOf } from '../display/moneyDisplay';
import {
  amountDisplayOf,
  CANCELLED_NOTICE_STATUS,
  NOTICE_AGENCY_LABEL,
  NOTICE_SITE_REGION_LABEL,
  noticeStatusDisplayOf,
  SEARCH_LICENSE_NOT_JUDGED_TEXT,
  unjudgedAxesBeyond,
} from '../display/noticeDisplay';
import { displayOrUnknown } from '../display/stateDisplay';
import { deadlineStampOf } from '../display/timeDisplay';
import {
  licenseVerdictDisplayOf,
  UNJUDGED_AXES_HEADING,
  UNJUDGED_AXIS_DISPLAY,
} from '../display/worksheetDisplay';

export function worksheetPathOf(notice: Pick<NoticeSummary, 'noticeNumber' | 'noticeRound'>): string {
  return `/notices/${encodeURIComponent(notice.noticeNumber)}/${encodeURIComponent(notice.noticeRound)}`;
}

/**
 * 마감 도장 — **갈래가 둘**이다(M18/18R-1).
 *
 * 마감이 없거나 읽히지 않으면 도장 꼴을 쓰지 않는다: 도장의 큰 글자는 D-day 를 말하는 자리이고,
 * 앞 판은 그 자리에 「마감」을 세워 **그 공고가 마감되었다**고 읽히게 했다(실측에서 마감을 받지
 * 못한 공고가 「마감 / 아직 입력 전」이라 적혔다). 문면은 표시층의 사전에서 오고 이 카드가 고르지
 * 않는다.
 */
function DeadlineStamp({ notice, now }: { readonly notice: NoticeSummary; readonly now: Date }) {
  const display = deadlineStampOf(notice.deadlineAt, now);
  if (display.shape === 'line') {
    return (
      <span data-testid="notice-deadline" className="shrink-0 text-right text-11 text-ink-soft">
        {display.text}
      </span>
    );
  }
  const toneClass = display.tone === 'urgent' ? '' : display.tone === 'soon' ? ' is-soon' : ' is-calm';
  /*
    **D-day 의 뜻을 말하는 아래층을 되살리지 않는다 — 곁의 작은 글자로 갈음한다**
    (M18/18R-2 · 계약 D-9 · 사후 리뷰 L-20).

    앞선 리뷰가 세운 아래층(「마감일까지의 KST 달력일 차」)이 리디자인과 함께 사라져, 「D-2」·
    「오늘」이 달력일 차인지 남은 시간인지 말하는 글자가 카드에서 없어졌다. 되살리지 않는 판단의
    근거: 이 도장의 **작은 글자가 이미 절대 시각을 든다**(당일이면 「HH:mm 마감」, 그 밖이면
    「MM-DD HH:mm」) — 그 수와 큰 글자를 나란히 보면 큰 글자가 날을 센다는 것이 읽힌다.

    아래층을 되살리면 도장이 **누를 수 있는 자리**가 되어 터치 하한·접근 이름 축이 함께 움직인다 —
    그것은 조작을 더하는 일이고 이 slice 의 범위 밖이다. 뜻을 글자로 말하는 쪽이 필요하면 그 결정은
    문구·기능 slice 의 자리다.
  */
  return (
    <time
      data-testid="notice-deadline"
      dateTime={display.machine}
      className={`bv-ddstamp${toneClass}`}
      aria-label={`${display.day} ${display.time}`}
    >
      <strong>{display.day}</strong>
      <span>{display.time}</span>
    </time>
  );
}

/**
 * 현장 지역 한 줄 — **값이 있을 때만 선다**(M18/18D 화면 걸음 · 계약 D-12 ⓐ).
 *
 * 값이 없으면 **줄 자체를 그리지 않는다**. 부재 값으로 그리면 「이번 답에 빠졌다」로 읽히는데,
 * 그 빈 칸은 원문에 없었거나 **있었으나 검증을 지나지 못해 버려졌다** — 줄 단위로는 가를 수 없다.
 * 받았는가(갈래 칸)와 무관하게 **값의 유무**만 본다: 갈래가 「아직 받지 못함」이면 값도 없다.
 *
 * 값은 **받은 글자 그대로**다(낱말을 다듬거나 지역 이름으로 바꾸지 않는다). 긴 값이 좁은 폭에서
 * 넘치지 않는 것은 사실 줄의 `break-words` 가 들고, 자기 표본이 긴 값을 실어 그것을 잰다.
 *
 * **빈 글자는 가드하지 않는다**(계약 D-28): 서버의 값 객체가 앞뒤 공백을 걷고 **빈 것을 `null` 로**
 * 만들어, 공백뿐인 값이 응답의 그 칸에 서지 못한다(그 함수를 코드에서 확인했다). 여기서 또 보면
 * 같은 규칙이 두 자리가 되고, 그 가드를 지키는 test 행은 **서버가 낼 수 없는 입력**을 잰다.
 */
function SiteRegion({ notice }: { readonly notice: NoticeSummary }) {
  const region = notice.constructionSiteRegion;
  if (region === null || region === undefined) {
    return null;
  }
  return (
    <p data-testid="notice-site-region" className="mb-1 break-words text-12p5 text-ink-soft">
      <span className="sr-only">{NOTICE_SITE_REGION_LABEL} </span>
      {region}
    </p>
  );
}

function Amount({ notice }: { readonly notice: NoticeSummary }) {
  const amount = amountDisplayOf(notice);
  const won = notice.baseAmountWon;
  const compact = won === null || won === undefined ? null : compactAmountTextOf(won, notice.baseAmountCurrency);
  const compactHint = useTermHint(compact === null ? undefined : amount.amount, { testId: 'notice-amount-compact' });
  const amountHint = useTermHint(BASE_AMOUNT_TERM_HINT, { testId: 'notice-amount' });
  return (
    <div className="mt-3">
      <div data-testid="notice-amount-compact-box" className="bv-mamt flex flex-wrap items-baseline gap-x-2 gap-y-1">
        {/*
          **금액의 축 이름이 눈에 보인다**(M18/18R-1 — 앞선 리뷰가 고친 자리의 복귀를 되돌린다).
          앞 판은 이 라벨을 `sr-only` 로 내려, 카드에 보이는 것이 수 둘뿐이었다(실측: 상자 1×1px).
          기초금액과 추정가격을 혼동하면 **투찰 금액이 틀린다** — 그 혼동의 비용이 이 한 줄의
          이유다. 짝 단언은 「보이는가」를 잰다(글자만 재면 다시 내려가도 초록이다).
        */}
        <span data-testid="notice-amount-compact-label" className="text-11p5 text-ink-soft">
          기초금액
        </span>
        <strong className="text-21 font-extrabold tracking-tight">
          {!amount.present ? (
            <AbsentValue reason="notSent" testId="notice-amount-compact-absent" />
          ) : compact === null ? (
            <span data-testid="notice-amount-compact-raw">{amount.amount}</span>
          ) : (
            compactHint.termNode(compact)
          )}
        </strong>
        {compactHint.hintNode}
        <span className="text-11p5 text-ink-soft">
          {amountHint.termNode(amount.amount)}
          {amountHint.hintNode}
        </span>
      </div>
      {amount.provenance === null ? null : (
        <p data-testid="notice-amount-provenance" className="mt-1 text-11 text-ink-soft">
          {amount.provenance}
        </p>
      )}
    </div>
  );
}

function NoticeCardBody({
  notice,
  now,
  action,
  verdict,
  footer,
}: {
  readonly notice: NoticeSummary;
  readonly now: Date;
  readonly action: ReactNode;
  readonly verdict: ReactNode;
  readonly footer?: ReactNode;
}) {
  const cancelled = notice.status === CANCELLED_NOTICE_STATUS;
  const agency = shownText(notice.demandAgencyName) ?? shownText(notice.noticeAgencyName);
  const status = noticeStatusDisplayOf(notice.status);
  return (
    <>
      <div className="row1 flex items-start justify-between gap-3">
        <div className="min-w-0 flex-1">
          {/*
            **판정 슬롯은 취소 공고에서도 선다**(M18/18R-1). 앞 판은 그 자리를 비웠고, 빈 자리는
            「판정했는데 통과」로 읽힌다 — 그 자리를 비워 두지 않는 것이 이 슬롯의 존재 이유다.
            취소라고 서버가 준 면허 판정이 사라지지는 않는다. 가라앉히는 일은 카드의 **면**이
            한다(`muted`).
          */}
          <div className="flex flex-wrap items-center gap-1.5">
            {verdict}
            <StateBadge display={status} testId="notice-status" />
          </div>
          <Link
            to={worksheetPathOf(notice)}
            className="mt-1 flex min-h-11 min-w-0 items-center rounded-md hover:underline"
          >
            <span data-testid="notice-title" className="bv-mtitle break-words">
              {notice.title ?? notice.noticeNumber}
            </span>
          </Link>
          {/*
            발주기관은 **값만** 보인다(와이어프레임의 사실 줄) — 라벨은 보조기기에만 남긴다.
            앞 판은 그 라벨까지 걷어, 스크린리더가 제목 다음 기관명을 **아무 설명 없이** 읽었다.
          */}
          <p data-testid="notice-agency" className="mt-1 break-words text-12p5 text-ink-soft">
            <span className="sr-only">{NOTICE_AGENCY_LABEL} </span>
            {agency ?? <AbsentValue reason="notSent" />}
          </p>
        </div>
        <DeadlineStamp notice={notice} now={now} />
      </div>
      <div data-testid="notice-facts">
        <SiteRegion notice={notice} />
        <Amount notice={notice} />
      </div>
      {footer}
      {cancelled ? null : <div data-testid="notice-aside" className="mt-4 flex items-center gap-2">{action}</div>}
    </>
  );
}

export function NoticeCard({
  notice,
  now,
  action,
}: {
  readonly notice: NoticeSummary;
  readonly now: Date;
  readonly action: ReactNode;
}) {
  return (
    <Card as="li" testId={`notice-card-${notice.noticeNumber}`} muted={notice.status === CANCELLED_NOTICE_STATUS}>
      <NoticeCardBody
        notice={notice}
        now={now}
        action={action}
        verdict={
          <span data-testid="notice-qualification" className="text-xs font-semibold text-unjudged-ink">
            {SEARCH_LICENSE_NOT_JUDGED_TEXT}
          </span>
        }
      />
    </Card>
  );
}

/**
 * 아직 지원하지 않는 조건의 줄 — **표제가 보이고 축이 알약이다**(M18/18R-1).
 *
 * 앞 판은 표제를 `sr-only` 로 내리고 알약을 맨 글자로 바꿨다(실측: 표제 상자 1×1px). 그러면 보는
 * 사람에게 남는 것은 조건 이름 셋뿐이고, 그것이 「확인했고 통과」인지 「아예 보지 않는 축」인지
 * 말하는 글자가 화면에 **없다** — 계약이 이 목록을 내는 목적이 바로 그 오독을 막는 것이다.
 * 워크시트와 설정이 이미 같은 표제를 보이는 줄로 단다.
 *
 * 알약으로 되돌리면 어조·`aria-pressed` 배선·터치 하한·설명의 펼침이 함께 돌아온다 — 앞 판은
 * 그 컴포넌트를 우회해 설명이 `sr-only` 로 들어가 손가락이 갈 곳이 없었다.
 */
export function UnjudgedAxes({
  axes,
  testId,
}: {
  readonly axes: readonly string[];
  /**
   * 그 묶음의 표지 — **자리마다 다르다**(M18/18B D-6′). 목록 머리(`suggestions-…`)와 카드
   * (`suggestion-…`)가 **같은 렌더러**를 쓰고 표지로 갈린다: 같은 표지를 두 번 그리면 여정의
   * `getByTestId` 가 strict 에서 모호해진다(셸의 로그아웃 둘과 같은 처방).
   */
  readonly testId: string;
}) {
  const labelId = useId();
  /*
    **빈 묶음은 그리지 않는다**(D-6′) — 교집합이 전부를 가져가면 카드의 차집합이 빈다. 빈 표제는
    「지원하지 않는 조건이 있다」고 말하면서 아무것도 보이지 않는 자리가 되고, 그 사실의 0 은
    프로필 절의 제 문면이 따로 든다.
  */
  if (axes.length === 0) {
    return null;
  }
  return (
    <div className="mt-3">
      <span id={labelId} data-testid={`${testId}-label`} className="text-xs font-semibold text-ink-soft">
        {UNJUDGED_AXES_HEADING}
      </span>
      <p role="group" aria-labelledby={labelId} data-testid={testId} className="bv-qline mt-1">
        {axes.map((axis) => (
          <StateBadge key={axis} display={displayOrUnknown(UNJUDGED_AXIS_DISPLAY, axis)} />
        ))}
      </p>
    </div>
  );
}

export function SuggestionCard({
  suggestion,
  now,
  action,
  commonUnjudgedAxes,
}: {
  readonly suggestion: SuggestedNotice;
  readonly now: Date;
  readonly action: ReactNode;
  /**
   * 목록 머리가 이미 말한 축(M18/18B D-6′) — 이 카드는 **그 밖의 것**만 보인다.
   *
   * 목록이 내려 주는 이유: 교집합은 **목록 전체의 성질**이라 카드가 혼자 알 수 없다. 카드가
   * 하는 일은 그 집합과 자기 목록의 차를 그리는 것뿐이고, 머리가 없는 자리(워크시트·검색
   * 결과)는 이 카드를 쓰지 않는다.
   */
  readonly commonUnjudgedAxes: readonly string[];
}) {
  return (
    <Card as="li" testId={`suggestion-card-${suggestion.noticeNumber}`} muted={suggestion.status === CANCELLED_NOTICE_STATUS}>
      <NoticeCardBody
        notice={suggestion}
        now={now}
        action={action}
        /*
          **보류 알약의 설명이 사유의 설명이다**(M18/18A D-11). 응답에 `licenseUncertainReason`
          칸이 이미 있는데 앞 판은 읽지 않고 모든 카드에 같은 약속 한 줄을 보였다 — 운영의 전건
          보류는 공고 쪽 사유라 사용자가 무엇을 넣어도 풀리지 않는다.

          입력으로 가는 링크는 **여기 서지 않는다**: 목록에서 카드마다 되풀이되고, 목록 머리의
          배너가 이미 그 길이다. 그 링크는 워크시트의 자격 카드 하나에만 선다.
        */
        verdict={
          <StateBadge
            display={licenseVerdictDisplayOf(suggestion.licenseVerdict, suggestion.licenseUncertainReason)}
            testId="suggestion-license"
          />
        }
        /*
          **공통은 머리 · 차이는 카드**(D-6′). 전부 같은 오늘의 응답에서는 이 자리가 비고(그러면
          줄이 서지 않는다), 갈리는 날에는 그 카드에만 있는 축이 여기 선다.
        */
        footer={
          <UnjudgedAxes
            axes={unjudgedAxesBeyond(commonUnjudgedAxes, suggestion.unjudgedAxes)}
            testId="suggestion-unjudged"
          />
        }
      />
    </Card>
  );
}
