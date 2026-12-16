import type { NoticeSummary } from '../api/queries';
import { cardClass } from '../components/Card';
import { controlClass } from '../components/Button';
import {
  AWARD_METHOD_LABEL,
  BRIEFING_AT_LABEL,
  BRIEFING_PLACE_LABEL,
  NOTICE_SUMMARY_ELSEWHERE_TEXT,
  NOTICE_SUMMARY_LINK_TEXT,
  NOTICE_SUMMARY_NOT_RECEIVED_TEXT,
  NOTICE_SUMMARY_TITLE,
  NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT,
  noticeFactsReceived,
  noticeLinkOf,
  type NoticeLink,
} from '../display/noticeDisplay';
import { instantDisplayOf } from '../display/timeDisplay';

/**
 * 공고 원문으로 가는 자리 — **세 갈래를 소진한다**(계약 D-15). 갈래가 늘면 이 `switch` 가
 * 컴파일에서 깨진다(`never` 받이).
 */
function NoticeOriginLink({ link }: { readonly link: NoticeLink }) {
  switch (link.kind) {
    case 'received':
    case 'assembled':
      return (
        <a
          data-testid="notice-summary-link"
          href={link.href}
          target="_blank"
          rel="noopener noreferrer"
          className={controlClass('secondary', 'md')}
        >
          {NOTICE_SUMMARY_LINK_TEXT}
        </a>
      );
    case 'unavailable':
      return (
        <p data-testid="notice-summary-link-absent" className="text-xs text-ink-soft">
          {NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT}
        </p>
      );
    default: {
      const exhausted: never = link;
      return exhausted;
    }
  }
}

/** 값이 있는 줄만 선다 — 빈 칸을 부재 값으로 그리지 않는다(계약 D-13 ⓑ). */
function SummaryRow({ label, value, testId }: { readonly label: string; readonly value: string; readonly testId: string }) {
  return (
    <div className="flex flex-wrap gap-x-2">
      <dt className="text-xs text-ink-soft">{label}</dt>
      <dd data-testid={testId} className="break-words text-sm">
        {value}
      </dd>
    </div>
  );
}

/**
 * **공고 요약** — 18D 가 응답에 실은 공고 사실을 워크시트가 그리는 자리(계약 D-12 ⓑ · D-13).
 *
 * **머리의 용어 격자에 끼우지 않는다**: 그 블록은 격자를 하나만 둔다는 규율이 살아 있다. 그래서
 * 독립 카드이고 자리는 머리 바로 아래 · 자격과 가격 카드 위다(판단 재료가 판단보다 먼저 온다).
 *
 * **게시 하한율은 여기 다시 그리지 않는다**(계약 D-11). 그 값은 근거 절이 수치와 상태로 이미
 * 보이고 투찰 기록이 비교의 한 항으로 또 쓴다 — 셋째 자리는 상태를 말할 자리가 없는 「덜 말하는
 * 중복」이 되고, 그 값은 이 응답이 아니라 가격 쪽 응답의 것이라 요약이 두 응답을 섞게 된다.
 *
 * **두 거짓을 만들지 않는다.** 모르는 것을 「없음」이라 말하지 않고(값이 있는 줄만 그린다), 받지
 * 않은 주소를 지어내지 않는다(쓸 수 없으면 사유 한 줄이고 조립으로 메우지 않는다).
 *
 * 현장설명 일시는 **절대 꼴**(날짜와 시각)로만 그린다 — 지났는지 · 며칠 남았는지를 말하지 않는다.
 * 읽을 수 없는 값은 그 사실을 그대로 보인다(그럴듯한 틀린 시각을 세우지 않는 것이 시각 모듈의
 * 존재 이유다). 받지 못한 값은 줄을 그리지 않는다.
 */
export function WorksheetNoticeSummary({ notice }: { readonly notice: NoticeSummary }) {
  const link = noticeLinkOf(notice);
  const received = noticeFactsReceived(notice);
  const briefing = instantDisplayOf(notice.briefingAt);

  return (
    <section data-testid="worksheet-notice-summary" className={cardClass()}>
      <h3 className="text-sm font-semibold">{NOTICE_SUMMARY_TITLE}</h3>
      {received ? (
        <>
          <dl className="mt-2 flex flex-col gap-1">
            {notice.awardMethodName === null || notice.awardMethodName === undefined ? null : (
              <SummaryRow
                label={AWARD_METHOD_LABEL}
                value={notice.awardMethodName}
                testId="notice-summary-award-method"
              />
            )}
            {briefing.kind === 'absent' ? null : (
              <SummaryRow label={BRIEFING_AT_LABEL} value={briefing.text} testId="notice-summary-briefing-at" />
            )}
            {notice.briefingPlace === null || notice.briefingPlace === undefined ? null : (
              <SummaryRow
                label={BRIEFING_PLACE_LABEL}
                value={notice.briefingPlace}
                testId="notice-summary-briefing-place"
              />
            )}
          </dl>
          <div className="mt-3">
            <NoticeOriginLink link={link} />
          </div>
          <p data-testid="notice-summary-elsewhere" className="mt-2 text-xs text-ink-soft">
            {NOTICE_SUMMARY_ELSEWHERE_TEXT}
          </p>
        </>
      ) : (
        <>
          <p data-testid="notice-summary-not-received" className="mt-2 text-sm">
            {NOTICE_SUMMARY_NOT_RECEIVED_TEXT}
          </p>
          {/* 문장이 원문을 가리키므로 **갈 길이 그 자리에 있어야 한다**(계약 D-13 ⓐ · D-4 ⓒ). */}
          <div className="mt-3">
            <NoticeOriginLink link={link} />
          </div>
        </>
      )}
    </section>
  );
}
