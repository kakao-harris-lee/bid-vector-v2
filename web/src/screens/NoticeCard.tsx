import { useId, type ReactNode } from 'react';
import { Link } from 'react-router';

import type { NoticeSummary, SuggestedNotice } from '../api/queries';
import { AbsentValue } from '../components/AbsentValue';
import { Card } from '../components/Card';
import { useTermHint } from '../components/KeyValueRow';
import { StateBadge } from '../components/StateBadge';
import { shownText } from '../display/caseDisplay';
import { compactAmountTextOf } from '../display/moneyDisplay';
import { amountDisplayOf, noticeStatusDisplayOf, SUGGESTION_LICENSE_VERDICT_DISPLAY } from '../display/noticeDisplay';
import { displayOrUnknown } from '../display/stateDisplay';
import { deadlineStampOf } from '../display/timeDisplay';
import { UNJUDGED_AXIS_DISPLAY } from '../display/worksheetDisplay';

export function worksheetPathOf(notice: Pick<NoticeSummary, 'noticeNumber' | 'noticeRound'>): string {
  return `/notices/${encodeURIComponent(notice.noticeNumber)}/${encodeURIComponent(notice.noticeRound)}`;
}

function DeadlineStamp({ notice, now }: { readonly notice: NoticeSummary; readonly now: Date }) {
  const display = deadlineStampOf(notice.deadlineAt, now);
  const toneClass = display.tone === 'urgent' ? '' : display.tone === 'soon' ? ' is-soon' : ' is-calm';
  return (
    <time
      data-testid="notice-deadline"
      dateTime={display.machine ?? undefined}
      className={`bv-ddstamp${toneClass}`}
      aria-label={`${display.day} ${display.time}`}
    >
      <strong>{display.day}</strong>
      <span>{display.time}</span>
    </time>
  );
}

function Amount({ notice }: { readonly notice: NoticeSummary }) {
  const amount = amountDisplayOf(notice);
  const won = notice.baseAmountWon;
  const compact = won === null || won === undefined ? null : compactAmountTextOf(won, notice.baseAmountCurrency);
  const compactHint = useTermHint(compact === null ? undefined : amount.amount, { testId: 'notice-amount-compact' });
  const amountHint = useTermHint('투찰 기준 금액. 추정가격과 다르다.', { testId: 'notice-amount' });
  return (
    <div className="mt-3">
      <div data-testid="notice-amount-compact-box" className="bv-mamt flex flex-wrap items-baseline gap-x-2 gap-y-1">
        <strong className="text-[21px] font-extrabold tracking-tight">
          {!amount.present ? (
            <AbsentValue reason="notSent" testId="notice-amount-compact-absent" />
          ) : compact === null ? (
            <span data-testid="notice-amount-compact-raw">{amount.amount}</span>
          ) : (
            compactHint.termNode(compact)
          )}
        </strong>
        {compactHint.hintNode}
        <span className="text-[11.5px] text-ink-soft">
          <span data-testid="notice-amount-compact-label" className="sr-only">
            기초금액
          </span>
          {amountHint.termNode(amount.amount)}
          {amountHint.hintNode}
        </span>
      </div>
      {amount.provenance === null ? null : (
        <p data-testid="notice-amount-provenance" className="mt-1 text-[11px] text-ink-soft">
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
  const cancelled = notice.status === 'Cancelled';
  const agency = shownText(notice.demandAgencyName) ?? shownText(notice.noticeAgencyName);
  const status = noticeStatusDisplayOf(notice.status);
  return (
    <>
      <div className="row1 flex items-start justify-between gap-3">
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-1.5">
            {cancelled ? null : verdict}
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
          <p data-testid="notice-agency" className="mt-1 break-words text-[12.5px] text-ink-soft">
            {agency ?? <AbsentValue reason="notSent" />}
          </p>
        </div>
        <DeadlineStamp notice={notice} now={now} />
      </div>
      <div data-testid="notice-facts">
        <Amount notice={notice} />
      </div>
      {footer}
      {cancelled ? null : <div data-testid="notice-aside" className="mt-4 flex items-center gap-2">{action}</div>}
    </>
  );
}

const SEARCH_QUALIFICATION_COPY = '? 판정 보류 — 제안 목록에서 확인';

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
    <Card as="li" testId={`notice-card-${notice.noticeNumber}`} muted={notice.status === 'Cancelled'}>
      <NoticeCardBody
        notice={notice}
        now={now}
        action={action}
        verdict={
          <span data-testid="notice-qualification" className="text-xs font-semibold text-unjudged-ink">
            {SEARCH_QUALIFICATION_COPY}
          </span>
        }
      />
    </Card>
  );
}

function UnjudgedAxes({ axes }: { readonly axes: readonly string[] }) {
  const labelId = useId();
  return (
    <div className="mt-3">
      <span id={labelId} data-testid="suggestion-unjudged-label" className="sr-only">
        아직 확인 전인 자격 축
      </span>
      <p role="group" aria-labelledby={labelId} data-testid="suggestion-unjudged" className="bv-qline">
        {axes.map((axis) => {
          const display = displayOrUnknown(UNJUDGED_AXIS_DISPLAY, axis);
          return (
            <span key={axis} className="text-unjudged-ink">
              {display.label}
              {display.why === undefined ? null : <span className="sr-only"> — {display.why}</span>}
            </span>
          );
        })}
      </p>
    </div>
  );
}

export function SuggestionCard({
  suggestion,
  now,
  action,
}: {
  readonly suggestion: SuggestedNotice;
  readonly now: Date;
  readonly action: ReactNode;
}) {
  return (
    <Card as="li" testId={`suggestion-card-${suggestion.noticeNumber}`} muted={suggestion.status === 'Cancelled'}>
      <NoticeCardBody
        notice={suggestion}
        now={now}
        action={action}
        verdict={
          <StateBadge
            display={displayOrUnknown(SUGGESTION_LICENSE_VERDICT_DISPLAY, suggestion.licenseVerdict)}
            testId="suggestion-license"
          />
        }
        footer={<UnjudgedAxes axes={suggestion.unjudgedAxes} />}
      />
    </Card>
  );
}
