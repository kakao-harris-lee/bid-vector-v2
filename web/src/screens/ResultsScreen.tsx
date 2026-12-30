import { useQueries, useQuery } from '@tanstack/react-query';

import { isUnauthorized as isSessionGone } from '../api/apiError';
import {
  listBidCases,
  readMyBidResults,
  readOpeningResult,
  type BidCase,
  type MyBidAggregate,
} from '../api/queries';
import { bidCasesQueryKey, MY_BID_RESULTS_QUERY_KEY, openingResultQueryKey } from '../api/queryKeys';
import { AbsentValue } from '../components/AbsentValue';
import { CARD_GRID_CLASS } from '../components/twoColumnShape';
import { LinkButton } from '../components/Button';
import { Card } from '../components/Card';
import { PageHeader } from '../components/PageHeader';
import { EmptyFace, ErrorFace, Skeleton } from '../components/ScreenFaces';
import { StatusPill } from '../components/StatusPill';
import { isUnauthorized, SignedOutFace } from '../components/WriteFailure';
import { BID_CASE_STATE_DISPLAY, NOTICE_ROW_ABSENT_TEXT } from '../display/caseDisplay';
import {
  caseResultsById,
  recordedTallyCellsOf,
  SAMPLE_HEAD_LABEL,
  TALLY_SUM_NOTE,
  WINNING_STAMP_FACE,
  winningStampNameOf,
  type CaseResult,
} from '../display/myBidResultDisplay';
import {
  DATA_SCOPE_HEADING,
  dataScopeSummaryTextOf,
  RESULT_PENDING_SLOTS,
  isResultStage,
  pendingBadgeOf,
} from '../display/resultDisplay';
import { useSessionCsrf } from '../session/useSessionCsrf';

import { OnboardingBanner } from './OnboardingBanner';
import { FreshnessLine } from './FreshnessLine';
import { DisclosureMarker, SECTION_SUMMARY_CLASS } from './WorksheetGrounds';
import { ResultCard } from './ResultCard';
import { ResultsAggregate } from './ResultsAggregate';

/** E 도 **실투찰**만 보인다 — 페이퍼 탭은 SET-03 이 `근거 부족` 이라 만들지 않는다. */
const BID_KIND: BidCase['bidKind'] = 'REAL';

const QUERY_KEY = bidCasesQueryKey(BID_KIND);

/**
 * 결과 단계 건이 하나도 없을 때의 문면. **「결과가 없다」로 접지 않는다** — 결과가 없는
 * 것이 아니라 **결과를 기다리는 건이 아직 없다**(제출 전이거나 담기 전이다).
 */
/**
 * 빈 얼굴은 **다음 걸음을 준다** — 그래서 그 걸음이 사실이어야 한다(사후 리뷰 M-7).
 *
 * 리디자인은 「개찰 대기로 넘기면」을 지우고 「투찰을 기록하면」만 남겼는데, `RESULT_STAGE` 는
 * `BID_RECORDED: false` · `AWAITING_OPENING: true` 다 — **기록만으로는 이 화면에 서지 않는다.**
 * 운영자가 기록을 하고 돌아와도 화면이 여전히 비어 있었다. 짝 test 가 이 문면을 그 표에서
 * 유도한 사실과 맞댄다(문구가 표와 갈리면 붉는다).
 */
const EMPTY_DISPLAY = {
  label: '아직 확인할 결과가 없습니다',
  why: '입찰함에서 투찰을 기록하고 개찰 대기로 넘기면 여기에서 결과를 확인할 수 있습니다',
  tone: 'absent',
} as const;

/**
 * **데이터 범위** — 이 화면이 지금 내는 것과 내지 않는 것. 자리마다 사유가 붙고 입력칸·버튼이
 * 없다(D-7E3a-3 · D-7E-5 「범위 밖 기능은 빈 자리뿐」).
 *
 * 7E-3a 가 「준비 중」으로 둔 다섯은 M7/7E-3b 에서 화면이 받아 이 목록에서 사라졌다.
 *
 * **제목이 「아직 없는 자리」가 아니다**(M17/17A D-4 · 리뷰 §7.7 · §7.8). 같은 사실을 제목
 * (「아직 없는」) · 배지(「지금은 없음」) · 사유(「지금은 제공하지 않습니다」) **셋**이 되풀이해
 * 말하고 있었다. 제목은 이제 이 블록이 **무엇에 답하는 자리인지**를 말한다 — 「이 화면의
 * 데이터가 어디까지인가」이고, 요약 타일에서 내려온 둘도 같은 물음의 답이다. **사유 쪽 반복도
 * 걷혔다**(r1 cr ⑤) — 사유는 이제 그 자리가 무엇인지를 말하고 부재는 배지가 든다.
 *
 * **표지는 `results-pending` 그대로다** — e2e 와 단위 test 가 그 id 로 집고 있어 이름만 바꾸면
 * 거동 0 의 증인이 함께 움직인다(r1 cr ⑨).
 */
function DataScope() {
  return (
    /*
      **한 줄과 접힌 도움말로 줄였다**(M18/18B D-7′ · 지침 §5). 자리 넷이 전부 같은 분류라
      배지도 같고, 여덟 줄이 한 사실을 네 번 되풀이했다 — 결과 화면에서 먼저 읽을 것은 결과다.

      꼴은 워크시트의 점진적 공개와 **같은 관례**다(`details`/`summary` + 장식 표지). 그 자리의
      규율도 함께 온다: **요약이 핵심 상태를 든다**(접기가 사실을 숨기면 은폐다) — 여기서는
      그 **수**가 그 상태이고, 수는 표의 길이에서 나온다.

      **표지는 `results-pending` 그대로다** — e2e 와 단위 test 가 그 id 로 집고 있어 이름만
      바꾸면 거동 0 의 증인이 함께 움직인다(17A r1 cr ⑨ 의 처방).
    */
    <details data-testid="results-pending" className="group rounded-lg border border-dashed border-line p-4">
      <summary data-testid="results-pending-summary" className={SECTION_SUMMARY_CLASS}>
        {/* **이미 있는 것을 쓴다**(M18/18B D-18). 앞 판은 그 class 를 베끼면서 굵기 하나를
            다르게 적었다(`font-medium`) — 같은 관례를 따른다고 적은 두 자리가 서로 다른 굵기로
            섰다. 상수로 맞추면서 이 요약 줄의 굵기가 **한 단 올라간다**(보이는 변화 하나). */}
        <DisclosureMarker />
        <span>{DATA_SCOPE_HEADING}</span>
        <span data-testid="results-pending-count" className="text-xs font-normal text-ink-soft">
          {dataScopeSummaryTextOf()}
        </span>
      </summary>
      <dl className="mt-3 grid gap-2 sm:grid-cols-2">
        {RESULT_PENDING_SLOTS.map((slot) => (
          <div key={slot.id} data-testid={`pending-${slot.id}`} className="flex flex-col gap-0.5">
            <dt className="text-xs font-medium">
              {slot.label}
              {/* 배지 문면은 **표 한 자리**에서 온다(M14/14D — 13A OPEN ⓖ). 화면이 분류를 보고
                  글자를 고르던 앞 판은 배지가 「다루지 않음」이라 사유의 「지금은」과 어긋났다. */}
              <span className="ml-1 text-absent-ink">{pendingBadgeOf(slot.kind)}</span>
            </dt>
            {/* 사유를 **함께** 적는다 — 배지만 적으면 무엇이 막고 있는지 말하지 않는다. */}
            <dd className="text-xs text-ink-soft">{slot.why}</dd>
          </div>
        ))}
      </dl>
    </details>
  );
}

/**
 * 요약 한 줄 — **기록 축 네 칸**이다(M18/18R-1 · 사후 리뷰 M-5).
 *
 * 표본 수는 **절 머리로** 올라갔다: 한 줄에 선 네 수는 더해 보라는 초대이고, 표본은 그 합이지
 * 그 가운데 하나가 아니다. 칸과 글자는 표시층의 표 하나에서 오고 이 화면이 세거나 고르지 않는다.
 */
function SummaryTiles({ aggregate }: { readonly aggregate: MyBidAggregate }) {
  const cells = recordedTallyCellsOf(aggregate);
  return (
    <section className="rounded-2xl border border-line bg-card p-4">
      <div className="flex flex-wrap items-baseline gap-2">
        <h3 className="text-sm font-bold">내가 기록한 결과</h3>
        <span className="text-xs text-ink-soft">
          {SAMPLE_HEAD_LABEL}{' '}
          <span data-testid="results-sample-size" className="font-numeric">
            {aggregate.sampleSize}
          </span>
          건
        </span>
      </div>
      <div data-testid="results-tiles" className="bv-res-grid mt-3">
        {cells.map((cell) => (
          <div key={cell.id} data-testid={cell.id}>
            <div data-testid={`${cell.id}-value`} className={`n ${cell.accent ? 'text-accent' : ''}`}>
              {cell.value}
            </div>
            <div className="l">{cell.label}</div>
          </div>
        ))}
      </div>
      <p data-testid="results-tally-note" className="mt-3 border-t border-dashed border-line pt-3 text-xs text-ink-soft">
        {TALLY_SUM_NOTE}
      </p>
    </section>
  );
}

/**
 * 낙찰 도장 — **요약 칸과 같은 축**을 본다(M18/18R-1 · 사후 리뷰 M-6).
 *
 * 앞 판은 타일이 기록 축이고 도장이 **대사 축**이었다. 둘이 다를 때 같은 화면에 「낙찰 0」 옆에
 * 큰 도장이 서거나 그 반대가 섰다. 그리고 도장은 **첫 건 하나**를 집어 공고명을 그렸다 — 낙찰이
 * 둘 이상이면 어느 것인지 임의였고, 목록을 못 읽은 동안에는 공고번호 원문이 그 자리에 섰다.
 * 이제 **세어서 말한다**: 집계의 수 하나를 읽으므로 고를 것이 없다. 축의 이름은 바로 아래 절의
 * 제목이 든다.
 */
function WinningStamp({ aggregate }: { readonly aggregate: MyBidAggregate }) {
  if (aggregate.recordedWonCount <= 0) {
    return null;
  }
  return (
    /*
      **도장은 그림 한 자리다**(M18/18R-2 · 사후 리뷰 L-11). 큰 글자는 낱말 안에 공백을 두어 —
      도장의 글자 간격이 그 꼴이다 — 스크린리더가 **두 음절로** 읽었다. 보이는 글자는 그대로 두고
      묶음에 이름을 주면 그 낭독이 한 낱말이 된다. 수도 그 이름에 든다(안의 글자는 가려진다).
    */
    <div
      data-testid="winning-stamp"
      role="img"
      aria-label={winningStampNameOf(aggregate.recordedWonCount)}
      className="bv-res-stamp mx-auto mt-2"
    >
      <strong>{WINNING_STAMP_FACE}</strong>
      <span data-testid="winning-stamp-count">{aggregate.recordedWonCount}건</span>
    </div>
  );
}

/**
 * 잠정 1위 경고 카드(와이어프레임 E). **잠정 1위는 낙찰이 아니다** — 그 문장은 상태 표의
 * `why` 에서 오고 이 카드가 자기 글을 따로 들지 않는다.
 *
 * 목록에 그 상태의 건이 없으면 **카드가 서지 않는다**(경고할 것이 없다).
 */
function ProvisionalFirstWarning({ cases }: { readonly cases: readonly BidCase[] }) {
  const shown = cases.filter((one) => one.state === 'OPENED_PROVISIONAL_FIRST');
  if (shown.length === 0) {
    return null;
  }
  const display: { readonly label: string; readonly why?: string } =
    BID_CASE_STATE_DISPLAY.OPENED_PROVISIONAL_FIRST;

  return (
    <Card as="section" testId="provisional-first-warning">
      <div className="flex flex-wrap items-baseline gap-2">
        <StatusPill tone="good" label={display.label} />
        <h3 className="text-sm font-semibold">낙찰로 확정되지 않았습니다</h3>
      </div>
      {display.why === undefined ? null : <p className="mt-1 text-xs text-ink-soft">{display.why}</p>}
      <ul className="mt-2 flex flex-col gap-1">
        {shown.map((one) => (
          <li key={one.caseId} data-testid={`provisional-first-${one.caseId}`} className="text-xs">
            {/* 제목은 14E 투영이다 — 공고 행이 없으면 그 사실을 말한다(빈 칸으로 접지 않는다). */}
            {one.noticeKnown ? (
              (one.noticeTitle ?? <AbsentValue reason="notSent" />)
            ) : (
              <span className="text-absent-ink">{NOTICE_ROW_ABSENT_TEXT}</span>
            )}
          </li>
        ))}
      </ul>
    </Card>
  );
}

/**
 * 화면 E — 결과 확인(§6.2 E, M7/7E-3a).
 *
 * **읽기 화면이다**(D-7E3a-8): 부르는 operation 은 목록 읽기 하나와 건마다의 개찰 결과 읽기
 * 하나뿐이고, 결과 기록 전이는 그것을 가진 화면 D 로 보낸다.
 *
 * 보이는 값은 전부 서버가 준 것이다 — 상태·다음 확인 시점은 `GET /api/bid-cases` 가, 개찰
 * 결과의 아홉 갈래와 두 금액 축은 `GET /api/opening-results` 가 준다. 개찰 대기 수는 목록의
 * 서버 상태만 센 것이고, 낙찰률처럼 서버가 내지 않은 집계를 새로 만들지는 않는다.
 */
export function ResultsScreen() {
  const { signedIn } = useSessionCsrf();
  const cases = useQuery({ queryKey: QUERY_KEY, queryFn: () => listBidCases(BID_KIND) });

  /**
   * 결과 조회는 **화면이 한 번** 부른다(M7/7E-3b) — 건별과 집계가 한 응답이라 카드마다 부를
   * 것이 없고, 그래서 화면이 띄운 목록과 집계가 어긋날 수 없다.
   */
  const results = useQuery({ queryKey: MY_BID_RESULTS_QUERY_KEY, queryFn: readMyBidResults });

  const shown = (cases.data ?? []).filter((row) => isResultStage(row.state));

  /**
   * 카드 하나가 받는 답. **「아직 안 왔다」·「못 읽었다」·「없다」를 한 값으로 접지 않는다** —
   * 접으면 적재 중에도 카드가 「이 건이 없습니다」를 적고, 그것은 거짓이다.
   */
  const byId = caseResultsById(results.data?.cases ?? []);
  const resultOf = (caseId: number): CaseResult => {
    if (results.isPending) {
      return { kind: 'LOADING' };
    }
    if (!results.isSuccess) {
      return { kind: 'FAILED' };
    }
    const rows = byId.get(caseId);
    if (rows === undefined) {
      return { kind: 'MISSING' };
    }
    // 둘 이상이면 **고르지 않는다** — 어느 쪽인지 모른 채 믿게 하는 것보다 진단이 낫다.
    return rows.length === 1 ? { kind: 'FOUND', result: rows[0]! } : { kind: 'AMBIGUOUS', count: rows.length };
  };

  /**
   * 개찰 조회를 **화면이 든다**(r3 CR L-1). 카드마다 질의를 두면 401 일 때 `SignedOutFace` 가
   * 카드 수만큼 서고 — 같은 `role="alert"`·같은 testId 가 N 개 — 보조기술이 같은 문장을 N 번
   * 읽고 `getByTestId('signed-out')` 가 strict 에서 모호해진다. 화면이 들면 그 얼굴이 **하나**다.
   */
  const openings = useQueries({
    queries: shown.map((row) => ({
      queryKey: openingResultQueryKey(row.noticeNumber, row.noticeRound),
      queryFn: () => readOpeningResult(row.noticeNumber, row.noticeRound),
    })),
  });

  /** 건별 개찰 읽기나 결과 조회가 401 이면 **세션이 없는 것**이다 — 목록이 캐시로 살아 있어도 그렇다. */
  const sessionGone = openings.some((one) => isSessionGone(one.error)) || isSessionGone(results.error);

  // 세션이 없다는 **서버의 답**은 재시도로 풀리지 않는다 — 일시 장애와 같은 얼굴을 내지 않는다.
  // **이 분기는 모든 hook 뒤에 온다** — 위의 `useQueries` 를 건너뛰면 렌더마다 hook 수가 달라진다.
  if (signedIn === false || isUnauthorized(cases.error)) {
    return (
      <section data-testid="screen-results" className="mx-auto max-w-3xl p-4">
        <SignedOutFace />
      </section>
    );
  }


  return (
    <section data-testid="screen-results" className="mx-auto flex max-w-6xl flex-col gap-4 p-4 sm:p-6">
      <PageHeader
        /* **화면의 이름을 쓴다**(사후 리뷰 L-18 · 지침 §4 「그대로 두는 말」). 탐색 라벨이
           「결과」로 짧아졌는데 머리글만 「결과 확인」으로 남아 같은 화면이 두 이름을 가졌다.
           정본은 라우트 표의 `label` 이다(그 표를 import 하면 화면 → 표 → 화면 고리가 생겨
           글자로 적는다 — 두 자리를 묶는 단언은 아직 없다). */
        title="결과"
        summary="실측만 셉니다. 페이퍼(가상)는 섞지 않습니다."
        testId="results-header"
      />

      {/*
        **「개찰 결과가 어디까지 반영됐는가」**(M18/18B D-2′) — 머리 바로 아래 · 목록 **위**다.
        아래 두면 빈 목록을 먼저 읽고 운영자가 자기 기록을 의심한다. 그 까닭이 수집인 날
        이 줄이 그 답이다.
      */}
      <FreshnessLine testId="results-freshness" />

      {/* 시작하기로 가는 **진입 하나**(M18/18R-4 · 계약 D-4) — 주 탭 화면마다 선다. 자리는
          머리와 첫 내용 사이이고, 서버의 미완이 0 이면 뜨지 않는다. */}
      <OnboardingBanner />

      {/* 도장과 요약이 **같은 값**을 읽으므로 둘의 전제가 하나다 — 집계가 손에 있는가. 앞 판은
          요약만 건 목록을 더 기다렸고, 그래서 둘이 서는 시점이 달랐다. */}
      {results.isSuccess ? <WinningStamp aggregate={results.data.aggregate} /> : null}
      {results.isSuccess ? <SummaryTiles aggregate={results.data.aggregate} /> : null}

      {/* 잠정 1위 경고는 **목록이 선 뒤**다. 그 상태의 건이 없으면 카드 자체가 없다. */}
      {cases.isSuccess ? <ProvisionalFirstWarning cases={shown} /> : null}

      {cases.isPending ? <Skeleton testId="results-loading" /> : null}
      {cases.isError && !isUnauthorized(cases.error) ? (
        <ErrorFace testId="results-error" onRetry={() => void cases.refetch()} />
      ) : null}
      {cases.isSuccess && shown.length === 0 ? (
        /* 빈 얼굴이 **다음 걸음을 준다**(항목 7). 사유는 이미 문면에 있다 — 없던 것은 그
           걸음을 걷는 자리로 가는 길이고, 그 자리가 입찰함이다. */
        <EmptyFace
          display={EMPTY_DISPLAY}
          testId="results-empty"
          action={
            <LinkButton to="/bids" tone="primary" testId="results-empty-action">
              입찰함 열기
            </LinkButton>
          }
        />
      ) : null}

      {sessionGone ? <SignedOutFace /> : null}

      {shown.length === 0 ? null : (
        <ul data-testid="results-card-list" className={CARD_GRID_CLASS}>
          {shown.map((row, index) => (
            <ResultCard
              key={row.caseId}
              bidCase={row}
              opening={openings[index]!}
              result={resultOf(row.caseId)}
            />
          ))}
        </ul>
      )}

      {/* 결과 조회의 **얼굴은 화면이 하나로** 그린다 — 카드마다 그리면 같은 alert 이 N 개 선다. */}
      {results.isError && !isSessionGone(results.error) ? (
        <ErrorFace testId="my-bid-results-error" onRetry={() => void results.refetch()} />
      ) : null}
      {results.isPending ? <Skeleton testId="aggregate-loading" rows={3} /> : null}
      {results.isSuccess ? <ResultsAggregate aggregate={results.data.aggregate} /> : null}

      <DataScope />
    </section>
  );
}
