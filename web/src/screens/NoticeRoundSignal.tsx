import { LinkButton } from '../components/Button';
import { HIGHER_NOTICE_ROUND_TEXT, higherNoticeRoundLinkTextOf } from '../display/caseDisplay';

import { worksheetPathOf } from './NoticeCard';

/**
 * 「이 공고의 새 차수가 있습니다」 줄(M19/19C) — **담은 건의 화면 셋이 같은 줄을 그린다**
 * (입찰함 카드 · 결과 카드 · 워크시트). 사본을 세 벌 두면 한 자리만 고쳐도 아무것도 붉지 않고,
 * 중복 래칫이 web 축에서 한도 0 이다.
 *
 * 링크는 **있는 워크시트 주소**다 — 새 경로를 만들지 않는다. 그 차수가 무엇 때문에 올랐는지와
 * 그 차수의 상태는 링크 너머의 워크시트가 말한다.
 */
export function NoticeRoundSignal({
  round,
  noticeNumber,
  testIdPrefix,
}: {
  readonly round: string;
  readonly noticeNumber: string;
  /** 같은 화면에 이 줄이 여럿 설 수 있어 자리마다 다른 앞머리를 받는다(카드 목록이 그 꼴이다). */
  readonly testIdPrefix: string;
}) {
  return (
    <p className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-ink-soft">
      <span data-testid={`${testIdPrefix}-text`}>{HIGHER_NOTICE_ROUND_TEXT}</span>
      {/* 주소를 손으로 짓지 않는다(cr LOW) — 워크시트 경로의 꼴은 `worksheetPathOf` 한 자리다.
          여기 싣는 차수는 **새 차수**다(이 건의 차수가 아니다). */}
      <LinkButton testId={`${testIdPrefix}-link`} to={worksheetPathOf({ noticeNumber, noticeRound: round })}>
        {higherNoticeRoundLinkTextOf(round)}
      </LinkButton>
    </p>
  );
}
