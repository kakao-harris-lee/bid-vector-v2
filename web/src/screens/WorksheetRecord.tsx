import { useId, useState } from 'react';

import type { BidDraftView, BidRecordView } from '../api/queries';
import { AbsentValue } from '../components/AbsentValue';
import { Button, controlClass } from '../components/Button';
import { cardClass } from '../components/Card';
import { StateBadge } from '../components/StateBadge';
import {
  CRITICAL_RATE_STANDING_DISPLAY,
  FLOOR_MARGIN_REASON_DISPLAY,
  type FloorMargin,
} from '../display/floorMargin';
import {
  VAT_TREATMENT_DISPLAY,
  koreanAmountTextOf,
  savedAmountDisplayOf,
  vatTreatmentDisplayOf,
  type VatTreatment,
} from '../display/moneyDisplay';

/**
 * 나라장터 입찰공고 상세 — **이동만** 한다(D-UX-2: 자동 제출은 범위 밖이고 상한이 「이동 + 복사」다).
 *
 * **꼴을 지어내지 않는다**(M17/17H D-1). 조달청 입찰공고 응답은 공고마다 자기 딥링크를
 * `bidNtceDtlUrl`(= `bidNtceUrl`)로 싣고, 그 값이 이 경로와 두 칸이다. **옛 꼴(`index.jsp` +
 * 공고번호)이 공고 자리로 가지 않는 것**과 이 경로가 가는 것의 실측은 `reports/evidence/m17/17h/`
 * 와 `docs/runbook/m17-17h-handoff-link-check.md` 가 든다 — 이 주석은 그 자리를 가리킨다.
 *
 * **차수는 관측된 값이 전부 `000`(초차)이다**(cr M-4). 계약의 `noticeRound` 가 제로패딩 세 자리라
 * 변환 없이 싣지만, 포털이 차수 ≥ `001` 에서 같은 패딩을 요구하는지는 **재지 않았다**(runbook §4).
 *
 * **이 자리는 포털이 꼴을 바꾸면 낡고, 그때 붉어지는 게이트가 없다**(`OPEN-17H-HANDOFF-URL-SOURCE`).
 * 원천 값은 수집 payload 안에 있으나 계약·저장·응답 어느 층도 나르지 않아 화면이 조립한다(D-2).
 *
 * **호출부가 하나인데 export 인 사유**(cr L-9): 리터럴 등식 test 가 이 함수를 직접 부른다 —
 * 화면을 거치면 기대값과 산출물이 같은 조립 경로를 타서 꼴 변이가 양쪽을 함께 옮긴다.
 * 다음 정리 라운드가 호출부로 접지 않는다.
 */
export function konepsNoticeDetailUrl(noticeNumber: string, noticeRound: string): string {
  const query = new URLSearchParams({ bidPbancNo: noticeNumber, bidPbancOrd: noticeRound });
  return `https://www.g2b.go.kr/link/PNPE027_01/single/?${query.toString()}`;
}

export type { VatTreatment };

/**
 * 과세 구분은 **운영자가 고른다** — 기본값을 지어내면 화면이 그 사실을 아는 척하게 된다.
 *
 * 라벨을 **표에서 끌어온다**(M7/7E-3b r1 — CR M-1): 앞 판은 여기에 한글 라벨을 적고 결과 화면은
 * 원문 토큰을 보여, 운영자가 고른 말과 돌아오는 말이 달랐다. 목록도 표의 선언 순서를 그대로 쓴다.
 */
export const VAT_CHOICES: readonly { readonly value: VatTreatment; readonly label: string }[] = (
  Object.keys(VAT_TREATMENT_DISPLAY) as readonly VatTreatment[]
).map((value) => ({ value, label: VAT_TREATMENT_DISPLAY[value].label }));

export interface BidAmountForm {
  readonly amount: string;
  readonly vat: VatTreatment | '';
  readonly drawNumbers: string;
  readonly memo: string;
}

export const EMPTY_BID_FORM: BidAmountForm = { amount: '', vat: '', drawNumbers: '', memo: '' };

/**
 * 되살린 과세 칸을 폼의 선택지로 좁힌다(M17/17D ②) — 계약이 그 칸을 **열거로** 선언하므로
 * 좁힘은 전수 비교 하나다. 어휘 밖 값이나 없는 값은 **빈 선택**이다: 폴백으로 한쪽을 고르면
 * 화면이 적지 않은 과세 구분을 적은 것처럼 보인다.
 */
export function vatChoiceOf(wire: string | undefined): BidAmountForm['vat'] {
  return VAT_CHOICES.some((choice) => choice.value === wire) ? (wire as VatTreatment) : '';
}

/**
 * 되살린 초안·기록을 제출 폼으로 **합성한다**(M17/17D ②). 순함수인 이유: 서버 값을 상태로
 * 밀어 넣으면 늦게 도착한 읽기가 이미 적은 수를 덮을 수 있고, 그 순서를 지키려고 「한 번만」
 * 표식을 두게 된다. 합성은 그 둘이 없다 — 손대면 편집본이 이기고, 손대지 않으면 이것이 보인다.
 *
 * 금액·과세는 **기록이 있으면 기록**에서 온다(마지막으로 적은 진술이다). 추첨번호·메모는
 * **기록에만** 있는 칸이다(D-17D-15 — 메모는 제출 진술의 일부이고 초안에는 그 칸이 없다).
 */
export function restoredBidForm(
  draft: { readonly amountWon: number; readonly amountVatTreatment: string } | null,
  record:
    | {
        readonly amountWon: number;
        readonly amountVatTreatment: string;
        readonly drawNumbers: readonly number[];
        readonly memo?: string | null;
      }
    | null,
): BidAmountForm {
  const amountSource = record ?? draft;
  if (amountSource === null) {
    return EMPTY_BID_FORM;
  }
  return {
    // **닿지 못하는 수는 채우지 않는다**(vr r3-F3) — 그 칸의 글자는 이미 다른 수다.
    amount: isExactWon(amountSource.amountWon) ? String(amountSource.amountWon) : '',
    vat: vatChoiceOf(amountSource.amountVatTreatment),
    drawNumbers: record === null ? '' : record.drawNumbers.join(', '),
    memo: record?.memo ?? '',
  };
}

/**
 * 적은 금액 — **세 값**이다(`parseCount` 와 같은 처방, CR r3 L-4): 「적지 않았다」와 「이 화면이
 * 그 수에 닿지 못한다」는 운영자가 할 일이 다르다.
 *
 * `not-exact` 는 **이 화면의 한계**다(codex r3 R2). 계약의 금액 범위는 `int64` 이고 벽이 없다 —
 * 그런데 JSON 수를 IEEE 754 배정도로 읽는 브라우저는 2^53−1 밖의 정수에 닿지 못한다. 그 사실을
 * **글자와 수의 등식**으로 센다: `Number.parseInt('9007199254740993')` 은 `…992` 를 조용히 내고
 * 그 결과는 `Number.isSafeInteger` 를 **지난다**(파싱 뒤에 재면 벽이 없다).
 */
export type EnteredWon =
  | { readonly kind: 'entered'; readonly value: number }
  | { readonly kind: 'not-a-number' }
  | { readonly kind: 'not-exact' };

export function parseWon(raw: string): EnteredWon {
  const digits = raw.replaceAll(',', '').trim();
  if (!/^\d+$/.test(digits)) {
    return { kind: 'not-a-number' };
  }
  const parsed = Number.parseInt(digits, 10);
  // 두 축을 **함께** 센다(codex r4 H1). ① 이 화면이 직렬화할 수 있는 수인가 — 안전 정수 밖에도
  // 적힌 글자와 **정확히 같은** 값이 나오는 자리가 있고(그 크기의 double 간격이 128 이고 적힌 수가
  // 그 배수일 때), 그 값이 본문에 적히는 글자는 다르다. ② 글자와 수가 같은가 — 안전 정수 안에서도
  // `parseInt` 는 깎은 수를 조용히 낸다. ① 이 먼저여야 한다: `parseInt` 가 `Infinity` 를 내면
  // `BigInt(Infinity)` 가 던지고 이 판독은 렌더 중에도 불린다.
  if (!Number.isSafeInteger(parsed) || BigInt(digits) !== BigInt(parsed)) {
    return { kind: 'not-exact' };
  }
  return { kind: 'entered', value: parsed };
}

/**
 * 적힌 금액을 **이 화면이 정확히 다룰 수 있는가** — 표시와 수정 양쪽의 같은 벽이다
 * (codex r3 R2 · vr r3-F3). 닿지 못하는 수를 입력에 채우면 운영자가 **보지도 적지도 않은 금액**을
 * 그 칸에서 그대로 보내게 된다(그 전송은 원래 값을 조용히 바꾼다).
 */
export function isExactWon(won: number): boolean {
  return Number.isSafeInteger(won) && won >= 0;
}

/** 계약의 정수 범위(int32) — 넘는 선언은 서버 400 이 되므로 입력에서 가른다. */
const MAX_DECLARED_COUNT = 2_147_483_647;

/**
 * 진행 중 투찰 건수의 선언 — **0 을 기본값으로 두지 않는다**(CR H-1 · v M-5). 계약이 「호출자가
 * 선언한다, 서버가 0 으로 지어내지 않는다」로 둔 칸이고, 그 수를 **서버가 세어 주는 표면이 계약에
 * 없다**(실측: `listBidCases` 에 집계도 `X-Total-Count` 도 없다). 클라이언트가 상태를 「진행 중」
 * 으로 분류해 세는 것은 계약에 없는 정의를 화면이 만드는 것이라 D-7E-4 위반이다. 그래서 운영자가
 * 적고, 적지 않으면 요청하지 않는다.
 *
 * **왜 `null` 하나가 아닌가**(CR r3 L-4): 「적지 않았다」와 「범위를 넘었다」는 운영자가 할 일이
 * 다르다. 하나로 접으면 21자리를 적은 사람에게 「0 이상의 정수로 적으라」는 **틀린 말**을 한다.
 */
export type DeclaredCount =
  | { readonly kind: 'declared'; readonly value: number }
  | { readonly kind: 'not-declared' }
  | { readonly kind: 'out-of-range'; readonly max: number };

export function parseCount(raw: string): DeclaredCount {
  const digits = raw.trim();
  if (!/^\d+$/.test(digits)) {
    return { kind: 'not-declared' };
  }
  const parsed = Number.parseInt(digits, 10);
  if (!Number.isSafeInteger(parsed) || parsed > MAX_DECLARED_COUNT) {
    return { kind: 'out-of-range', max: MAX_DECLARED_COUNT };
  }
  return { kind: 'declared', value: parsed };
}

/** 추첨번호는 정수 여럿 — 빈 칸이면 빈 배열이고 형식이 어긋나면 `null` 이다. */
export function parseDrawNumbers(raw: string): number[] | null {
  const trimmed = raw.trim();
  if (trimmed === '') {
    return [];
  }
  const parts = trimmed.split(/[\s,]+/u);
  const parsed = parts.map((part) => (/^\d+$/.test(part) ? Number.parseInt(part, 10) : Number.NaN));
  return parsed.some(Number.isNaN) ? null : parsed;
}

/**
 * 진행 중 투찰 건수를 **적는 자리**. 확인의 전제이므로 근거 확인 버튼 옆에 둔다.
 * 기본값이 없고, 비어 있으면 그 경로가 막힌다.
 *
 * **라벨과 안내가 사용자의 말이다**(M17/17A D-2 · 리뷰 §7.8). 「(선언)」은 계약의 낱말이고
 * 운영자에게는 괄호 안의 수수께끼다 — 라벨은 무엇을 적는지 말하고, 자동으로 채우지 않는다는
 * 사실은 안내 줄이 든다. 적지 않으면 막힌다는 **거동은 그대로다**.
 *
 * 안내는 「**계산합니다**」다(r1 cr ⑪) — 계약이 「사다리의 여력 축이 이 값을 쓴다」로 둔 자리라
 * 「가늠」의 추정 뉘앙스는 **운영자가 적은 수가 판정에 그대로 들어간다**는 사실을 흐린다.
 * 어조는 같은 카드의 다른 문구와 맞춘 합쇼체다(r1 cr ②).
 */
export function ActiveBidsDeclaration({
  value,
  onChange,
  blocked,
  suggested,
}: {
  readonly value: string;
  readonly onChange: (next: string) => void;
  readonly blocked: string | null;
  /** 서버가 센 수(M17/17D ④) — 아직 받지 못했으면 `null` 이다. */
  readonly suggested: number | null;
}) {
  // CR r2 L-7 — 안내 문면을 입력에 **프로그램적으로** 묶고, 차단 상태를 `aria-invalid` 로 드러낸다.
  const generatedId = useId();
  const noteId = `active-bids-note-${generatedId}`;
  return (
    <div className="mt-3 flex flex-col gap-1">
      <label className="flex flex-col gap-1">
        <span className="text-xs text-ink-soft">
          현재 진행 중인 투찰 건수
        </span>
        <input
          data-testid="active-bids"
          name="currentActiveBids"
          inputMode="numeric"
          value={value}
          aria-describedby={noteId}
          aria-invalid={blocked === null ? undefined : true}
          onChange={(event) => onChange(event.target.value)}
          className="min-h-11 w-32 rounded-md border border-control-line bg-card px-3 font-numeric text-sm"
        />
      </label>
      <p id={noteId} className="text-xs text-ink-soft">
        {suggested === null
          ? '남은 투찰 여력을 이 수로 계산합니다. 직접 확인해 적어 주십시오.'
          : `남은 투찰 여력을 이 수로 계산합니다. 서버가 센 수는 ${String(suggested)}건입니다 — 확인하고 고쳐 주십시오.`}
      </p>
      {blocked === null ? null : (
        <p data-testid="active-bids-blocked" role="alert" className="text-xs text-bad-ink">
          {blocked}
        </p>
      )}
    </div>
  );
}

/**
 * **복사의 결과는 그 금액에 매여 있다** — 금액을 고치면 앞의 「복사했습니다」가 다른 수를
 * 가리킨다. 그래서 상태에 **복사한 금액**을 함께 담고 지금 금액과 같을 때만 보인다(지우는
 * 시점을 따로 두면 그 시점이 빠지는 자리가 생긴다).
 */
interface CopyAttempt {
  readonly amountWon: number;
  readonly copied: boolean;
}

/**
 * 나라장터 이동 카드(§6.2 C 4) — 딥링크 + 투찰 입력값(**복사 · 한글 병기 · 하한 대비 여유**) +
 * 체크리스트. 체크리스트는 **정적 안내**이고 요구표가 「클라이언트」로 판정한 자리다.
 *
 * 이 화면은 대신 제출하지 않으므로(D-UX-2 — 상한이 「이동 + 복사」다) 운영자가 금액을 손으로
 * 옮긴다. 그 길에서 나는 실수가 가이드 실측의 첫 두 줄이다 — 「0 을 하나 더/덜」과 「하한 미달
 * 즉시 실격」. 이 카드의 세 자리가 그 둘을 겨눈다.
 */
export function KonepsHandoff({
  noticeNumber,
  noticeRound,
  entered,
  margin,
  marginAbsence,
}: {
  readonly noticeNumber: string;
  /** 공고 차수(제로패딩 세 자리) — 딥링크의 절반이다(D-3). 기본값을 두지 않는다. */
  readonly noticeRound: string;
  /**
   * 입력칸의 금액 — **세 값 그대로** 받는다(codex r3 R2). 「적지 않았다」와 「이 화면이 그 수에
   * 닿지 못한다」를 `null` 하나로 접으면, 21자리를 적은 운영자에게 이 카드가 **「적지 않았다」**
   * 고 말한다(그 수는 복사도 병기도 할 수 없지만 적긴 적었다).
   */
  readonly entered: EnteredWon;
  /** 근거를 확인하기 **전에는 자리 자체가 없다** — 하한율이 아직 응답에 없다. */
  readonly margin: FloorMargin | null;
  /**
   * 여유를 **다시 잴 수 없는데** 그 자리를 비워 둘 수 없을 때의 사유(v H-1). `null` 은 「아직
   * 묻지 않았다」이고 그때는 자리 자체가 없다 — 묻지 않은 축을 「재지 못함」으로 그리면 화면이
   * 묻지 않은 것에 답한다.
   *
   * **선택 인자가 아니다**: 기본값을 두면 「사유를 고르지 않고 빈칸으로 접는」 자리가 다시
   * 생기고 그것이 정확히 H-1 이 가리킨 결함이다. 두 사실을 부르는 자리가 가려 적는다.
   */
  readonly marginAbsence: string | null;
}) {
  const [attempt, setAttempt] = useState<CopyAttempt | null>(null);
  /**
   * **다룰 수 없는 수는 그리지도 복사하지도 않는다**(cr M-5). 안전 정수 밖 값은 이미 **운영자가
   * 적은 수와 다른 수**다 — 그것을 복사해 나라장터에 붙이면 서버를 지나지 않는 경로로 틀린 금액이
   * 나간다. 판독이 그 사실을 값으로 들고 오므로(`not-exact`) 이 카드는 **다시 재지 않는다**:
   * 파싱 뒤에 `Number.isSafeInteger` 로 재면 **이미 깎인 수**가 그 검사를 지난다(codex r3 R2).
   */
  const amountWon = entered.kind === 'entered' ? entered.value : null;
  const shown = attempt !== null && attempt.amountWon === amountWon ? attempt : null;
  const korean = amountWon === null ? null : koreanAmountTextOf(amountWon);

  async function copyAmount(): Promise<void> {
    if (amountWon === null) {
      return;
    }
    // 브라우저가 클립보드를 **주지 않을 수 있다**(비보안 출처 · 권한 거부 · 구형). 선언을 넓혀 그
    // 사실을 타입으로 들고, 없으면 거부와 **같은 길**로 간다 — 조용히 아무 일도 없지 않다.
    const clipboard: Clipboard | undefined = navigator.clipboard;
    if (clipboard === undefined) {
      setAttempt({ amountWon, copied: false });
      return;
    }
    try {
      await clipboard.writeText(`${amountWon}`);
      setAttempt({ amountWon, copied: true });
    } catch {
      setAttempt({ amountWon, copied: false });
    }
  }

  return (
    <section className={cardClass()}>
      <h3 className="text-sm font-semibold">나라장터에서 투찰하기</h3>
      <p className="mt-1 text-xs text-ink-soft">이 화면은 대신 제출하지 않습니다. 아래 금액을 복사해 직접 제출하십시오.</p>
      <a
        data-testid="koneps-deeplink"
        href={konepsNoticeDetailUrl(noticeNumber, noticeRound)}
        target="_blank"
        rel="noopener noreferrer"
        className={`mt-3 ${controlClass('secondary', 'md')}`}
      >
        나라장터 열기
      </a>
      <dl className="mt-3 flex flex-col gap-1 text-sm">
        <dt className="text-xs text-ink-soft">투찰 입력값(원 단위 정수)</dt>
        <dd data-testid="handoff-amount" className="font-numeric">
          {/* **이 칸은 응답의 칸이 아니라 위 입력칸을 비추는 읽기 자리**다(v L-3). 서버 축의
              사유(「응답은 왔고 그 칸이 비었다」)를 쓰면 화면이 서버에게 없는 빚을 지우고,
              운영자는 「기다리면 온다」로 읽는다 — 할 일은 자기가 적는 것이다. */}
          {entered.kind === 'not-a-number' ? (
            <AbsentValue reason="notEntered" />
          ) : entered.kind === 'not-exact' ? (
            <span className="text-bad-ink">적은 금액이 다룰 수 없는 크기입니다 — 자리 수를 다시 보십시오</span>
          ) : (
            entered.value.toLocaleString('ko-KR')
          )}
        </dd>
        {/* 병기는 **같은 수의 다른 읽기**다 — 자리 수를 세지 않아도 0 하나가 드러난다. */}
        {korean === null ? null : (
          <dd data-testid="handoff-amount-korean" className="text-xs text-ink-soft">
            {korean}
          </dd>
        )}
      </dl>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        {/* **없는 값을 복사하지 않는다** — 금액을 적기 전에는 누를 자리가 막혀 있다. */}
        <Button
          testId="koneps-copy"
          onClick={() => {
            void copyAmount();
          }}
          disabled={amountWon === null}
        >
          금액 복사
        </Button>
        {shown === null ? null : (
          <p
            data-testid="koneps-copy-status"
            role={shown.copied ? 'status' : 'alert'}
            className={`text-xs ${shown.copied ? 'text-ink-soft' : 'text-bad-ink'}`}
          >
            {shown.copied
              ? '복사했습니다 — 나라장터 입력칸에 붙여 넣으십시오.'
              : '복사하지 못했습니다 — 아래 값을 직접 고르십시오.'}
          </p>
        )}
      </div>
      {/* 거부에는 **손으로 할 길**이 있다. 포커스가 오면 전체를 골라 둔다. */}
      {shown === null || shown.copied || amountWon === null ? null : (
        <input
          data-testid="koneps-copy-fallback"
          type="text"
          readOnly
          value={`${amountWon}`}
          aria-label="투찰 입력값 원문"
          onFocus={(event) => event.currentTarget.select()}
          className="mt-2 min-h-11 w-full rounded-md border border-control-line bg-card px-3 font-numeric text-sm"
        />
      )}
      {margin === null && marginAbsence === null ? null : (
        <dl className="mt-3 flex flex-col gap-1 text-sm">
          <dt className="text-xs text-ink-soft">하한 대비 여유</dt>
          <dd data-testid="floor-margin" className="flex flex-col gap-1">
            {margin === null ? (
              /* **다시 잴 수 없는 자리가 사유를 든다**(v H-1) — 이 줄이 통째로 없으면 「하한
                 미달 즉시 실격」 가드가 빈칸으로 접히고, 그것을 운영자가 「문제없다」로 읽는다.
                 축을 **자기 글자로** 말한다: 다른 카드를 가리키면 폭이 바뀔 때 거짓이 된다. */
              <span className="text-absent-ink">{marginAbsence}</span>
            ) : margin.kind === 'measured' ? (
              <>
                <span className="flex flex-wrap items-center gap-2">
                  <StateBadge display={CRITICAL_RATE_STANDING_DISPLAY[margin.standing]} />
                  <span className="font-numeric text-sm">
                    임계 사정률 {margin.criticalRateText} ({margin.marginPercentText}%)
                  </span>
                </span>
                {/* **율 축으로 말한다** — 금액을 곱해 하한가를 짓지 않는다(폐기된 basis 혼합이다).
                    실현 사정률이 임계보다 크면 그때 하한 아래가 된다. */}
                <span className="text-xs text-ink-soft">
                  투찰율 <span className="font-numeric">{margin.bidRateText}</span> · 게시 하한율{' '}
                  <span className="font-numeric">{margin.floorRateText}</span>
                </span>
              </>
            ) : (
              // **재지 않는 자리는 빈 자리 + 사유**다 — 0% 나 대시로 접지 않는다(계약).
              <StateBadge display={FLOOR_MARGIN_REASON_DISPLAY[margin.reason]} />
            )}
          </dd>
        </dl>
      )}
      <ul className="mt-3 flex list-inside list-disc flex-col gap-1 text-xs text-ink-soft">
        <li>인증서 두 종(서명용·암호용)을 준비하십시오.</li>
        <li>추첨번호 두 개를 적어 두십시오.</li>
        <li>제출확인서를 저장하십시오.</li>
        <li>마감 한 시간 전에 제출을 끝내십시오.</li>
      </ul>
    </section>
  );
}

/**
 * 투찰 금액 폼 — 초안과 기록이 **같은 입력**을 쓴다(§6.2 C 3·5: 기록 확인은 초안이 채워진
 * 상태로 열린다). 3안이 아직 산출되지 않으므로 금액은 운영자가 적는다.
 *
 * **기본값을 지어내지 않는다**: 계약의 `BidCase` 에 초안 금액 칸이 없어 화면이 그 값을 되읽을
 * 수 없고(알려진 제한), 과세 구분에는 안전한 기본이 없다.
 */
/**
 * 네 칸의 이름 — **쓰는 자리와 읽는 자리가 같은 글자를 쓴다**(codex r1 H1). 사본을 두면 한쪽만
 * 고쳐질 수 있고, 같은 값이 두 이름으로 불린다.
 */
const BID_FIELD_LABEL = {
  amount: '투찰 금액(원)',
  vat: '과세 구분',
  drawNumbers: '추첨번호',
  memo: '메모',
} as const;

function SavedRow({
  label,
  testId,
  children,
}: {
  readonly label: string;
  readonly testId: string;
  readonly children: React.ReactNode;
}) {
  return (
    <div className="flex flex-col gap-0.5">
      <dt className="text-xs text-ink-soft">{label}</dt>
      <dd data-testid={testId} className="font-numeric text-sm">
        {children}
      </dd>
    </div>
  );
}

/**
 * **담아 둔 한 행의 읽기 상태 — 네 값이다**(codex r2 R5·R6). 앞 판은 조회를 `data ?? null` 로
 * 접어 **「없다」와 「못 읽었다」와 「읽는 중」이 한 값**이었고, 그 접음이 두 거짓을 만들었다.
 * ① 기록 조회가 500 이거나 지연되는 동안 읽기 전용 얼굴이 「제출 기록은 없습니다」라고 단정했다
 * (그 자리에는 재시도도 없었다 — 오류 얼굴은 다음 전이가 있을 때만 섰다). ② 초안 POST 가 성공한
 * 뒤 재조회가 끝나기 전에는 쓰기 **전**의 404 가 그대로 부재의 근거로 쓰여, 「초안을 만들었습니다」
 * 와 「담아 둔 초안이 없습니다」가 함께 떴다.
 *
 * 순서가 뜻을 정한다: 실패가 먼저, 손에 든 값이 그다음, **조회가 떠 있으면 「읽는 중」**, 남은
 * 것만 부재다. 재시도는 `unreadable` 안에 들어 있어 **재시도 없는 실패 얼굴을 그릴 수 없다**.
 */
export type SavedRowState<Row> =
  | { readonly kind: 'present'; readonly row: Row }
  | { readonly kind: 'absent' }
  | { readonly kind: 'reading' }
  | { readonly kind: 'unreadable'; readonly retry: () => void };

export function savedRowStateOf<Row>(query: {
  readonly data: Row | null | undefined;
  readonly isFetching: boolean;
  readonly isError: boolean;
  readonly refetch: () => void;
}): SavedRowState<Row> {
  if (query.isError) {
    return { kind: 'unreadable', retry: query.refetch };
  }
  if (query.data !== null && query.data !== undefined) {
    return { kind: 'present', row: query.data };
  }
  return query.isFetching ? { kind: 'reading' } : { kind: 'absent' };
}

/**
 * 읽기 얼굴의 첫 줄 — 상태마다 **다른 문장**이고, 부재는 404 에서만 말한다.
 *
 * **값의 출처는 이 표가 말하지 않는다**(cr r3 M-1): 앞 판은 두 상태의 문장에 「아래는 담아 둔
 * 초안 값입니다」를 섞어 적었는데, 그 절은 **초안이 실제로 그려질 때만** 참이다 — 초안이 없는
 * 자리(소급 기록·초안 404)에서는 그 문장이 없는 값을 가리켰다. 출처는 아래 절이 따로 든다.
 */
const SAVED_RECORD_NOTE = {
  present: '제출로 기록한 값입니다.',
  absent: '제출 기록은 없습니다.',
  reading: '제출 기록을 불러오는 중입니다.',
  unreadable: '제출 기록을 불러오지 못했습니다 — 기록이 없는지는 알 수 없습니다.',
} as const satisfies Record<SavedRowState<unknown>['kind'], string>;

/**
 * 초안 축의 문장 — **읽기 상태만** 말한다. `present`·`absent` 는 기록 축 문장과 출처 절이 이미
 * 덮으므로 비운다(같은 사실을 두 번 적지 않는다).
 */
const SAVED_DRAFT_NOTE = {
  present: null,
  absent: null,
  reading: '담아 둔 초안을 불러오는 중입니다.',
  unreadable: '담아 둔 초안을 불러오지 못했습니다 — 초안이 없는지는 알 수 없습니다.',
} as const satisfies Record<SavedRowState<unknown>['kind'], string | null>;

/** 그려진 수의 **출처** — 기록이 아니라 초안이면 그렇다고 말한다(초안을 제출 기록으로 읽히지 않게). */
const SHOWN_IS_DRAFT_NOTE = '아래는 담아 둔 초안 값입니다.';

/**
 * **끝난 건의 읽는 얼굴**(codex r1 H1). 다음 전이가 없는 상태에서 입력 넷을 걷은 것은 옳고
 * (cr N-4 — 누를 자리가 없는데 보낼 칸이 서면 거짓 약속이다) 그 걷음이 **읽는 길까지** 함께
 * 걷은 것이 결함이었다: 기록을 남긴 뒤 자기가 적은 금액을 화면에서 볼 수 없다.
 *
 * 보이는 것은 **담긴 값**이다 — 편집본이 아니다. 기록이 있으면 기록(마지막으로 적은 진술),
 * 없으면 초안이고, **어느 쪽인지 밝힌다**(초안을 제출 기록으로 보이게 하지 않는다).
 * 추첨번호·메모는 기록에만 있는 칸이라 초안만 담긴 자리에서는 서지 않는다.
 *
 * **계약의 타입을 그대로 받는다**(cr r2 L-4) — 앞 판은 같은 꼴을 구조 타입으로 한 벌 더 적어,
 * 계약이 칸을 늘리거나 nullable 을 바꿀 때 이 자리가 조용히 어긋났다. 두 축 **모두** 값이 아니라
 * **읽기 상태**(`SavedRowState`)를 받는다 — 부재를 404 에서만 말하기 위해서다(R5·R6).
 *
 * **조회 상태는 값과 다른 축이다**(cr r3 M-1 · codex r3 R5). 앞 판은 그릴 값이 없으면 얼굴을
 * 통째로 반환하지 않아, 두 조회가 실패한 자리가 **실패 문장도 재시도도 없이 조용했다** — 끝난
 * 건에서 기록 조회가 5xx 한 번이면 지나는 자리이고, 도메인은 초안 없는 소급 기록도 허용한다.
 * 그래서 말하는 줄은 조기 반환 **앞**에 서고, 침묵은 **두 축이 모두 `absent` 일 때만** 한다.
 */
export function SavedBidView({
  draft,
  record,
}: {
  readonly draft: SavedRowState<BidDraftView>;
  readonly record: SavedRowState<BidRecordView>;
}) {
  const recorded = record.kind === 'present' ? record.row : null;
  const drafted = draft.kind === 'present' ? draft.row : null;
  const shown: BidRecordView | BidDraftView | null = recorded ?? drafted;
  if (shown === null && record.kind === 'absent' && draft.kind === 'absent') {
    return null;
  }
  const memo = recorded?.memo ?? null;
  // **수를 그릴 수 있는가**를 한 자리에서 판단한다(codex r2 R2 ⓐ · cr r2 L-2·L-3) — 앞 판은
  // 한글 병기만 끄고 숫자는 `toLocaleString` 으로 그려, 안전 정수 밖 값에서 **틀린 수**를 냈다.
  const savedAmount = shown === null ? null : savedAmountDisplayOf(shown.amountWon, shown.amountCurrency);
  const note = [
    SAVED_RECORD_NOTE[record.kind],
    recorded === null && drafted !== null ? SHOWN_IS_DRAFT_NOTE : null,
    SAVED_DRAFT_NOTE[draft.kind],
  ]
    .filter((one): one is string => one !== null)
    .join(' ');
  return (
    <div data-testid="saved-bid-view" className="mt-3">
      <p data-testid="saved-record-note" className="flex flex-wrap items-center gap-2 text-xs text-ink-soft">
        {note}
        {record.kind === 'unreadable' ? (
          <Button tone="secondary" testId="saved-record-retry" onClick={record.retry}>
            제출 기록 다시 불러오기
          </Button>
        ) : null}
        {draft.kind === 'unreadable' ? (
          <Button tone="secondary" testId="saved-draft-retry" onClick={draft.retry}>
            담아 둔 초안 다시 불러오기
          </Button>
        ) : null}
      </p>
      {shown === null || savedAmount === null ? null : (
      <dl className="mt-2 flex flex-col gap-2">
        {/*
          **금액 글자를 화면이 짓지 않는다.** 숫자와 단위를 한 글자로 묶는 함수는 표시층 **속**
          이라 화면이 직접 부르지 않는다(어휘 장부의 구조 의무) — 그래서 이 자리는 **폼과 같은
          꼴**이다: 단위는 칸 이름이 들고(`투찰 금액(원)`) 값은 수다. 계약의 통화가 원 하나뿐인
          오늘 그 라벨이 참이고, 늘어나는 날 폼과 이 자리가 **함께** 바뀐다.
          한글 병기를 함께 낸다 — 자릿수를 잘못 읽는 것이 이 값에서 가장 비싼 실수다(넘김 카드와
          같은 사유).
        */}
        <SavedRow label={BID_FIELD_LABEL.amount} testId="saved-amount">
          {savedAmount.kind === 'unshowable' ? (
            <span data-testid="saved-amount-unshowable" className="text-bad-ink">
              {savedAmount.why}
            </span>
          ) : (
            <>
              {savedAmount.text}
              {savedAmount.korean === null ? null : (
                <span className="ml-1 text-xs text-ink-soft">{savedAmount.korean}</span>
              )}
            </>
          )}
        </SavedRow>
        <SavedRow label={BID_FIELD_LABEL.vat} testId="saved-vat">
          {vatTreatmentDisplayOf(shown.amountVatTreatment).label}
        </SavedRow>
        {recorded === null ? null : (
          <>
            <SavedRow label={BID_FIELD_LABEL.drawNumbers} testId="saved-draw-numbers">
              {recorded.drawNumbers.length === 0 ? (
                <AbsentValue reason="notSent" className="text-sm" />
              ) : (
                recorded.drawNumbers.join(', ')
              )}
            </SavedRow>
            <SavedRow label={BID_FIELD_LABEL.memo} testId="saved-memo">
              {memo === null || memo === '' ? <AbsentValue reason="notSent" className="text-sm" /> : memo}
            </SavedRow>
          </>
        )}
      </dl>
      )}
    </div>
  );
}

export function BidAmountFields({
  form,
  onChange,
  blocked,
}: {
  readonly form: BidAmountForm;
  readonly onChange: (patch: Partial<BidAmountForm>) => void;
  readonly blocked: string | null;
}) {
  return (
    <div className="flex flex-col gap-3">
      <label className="flex flex-col gap-1">
        <span className="text-xs text-ink-soft">{BID_FIELD_LABEL.amount}</span>
        <input
          data-testid="record-amount"
          name="amountWon"
          inputMode="numeric"
          value={form.amount}
          onChange={(event) => onChange({ amount: event.target.value })}
          className="min-h-11 rounded-md border border-control-line bg-card px-3 font-numeric text-sm"
        />
      </label>
      <label className="flex flex-col gap-1">
        <span className="text-xs text-ink-soft">{BID_FIELD_LABEL.vat}</span>
        <select
          data-testid="record-vat"
          name="vatTreatment"
          value={form.vat}
          onChange={(event) => onChange({ vat: event.target.value as VatTreatment | '' })}
          className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm"
        >
          <option value="">고르십시오</option>
          {VAT_CHOICES.map((choice) => (
            <option key={choice.value} value={choice.value}>
              {choice.label}
            </option>
          ))}
        </select>
      </label>
      <label className="flex flex-col gap-1">
        <span className="text-xs text-ink-soft">{BID_FIELD_LABEL.drawNumbers}(쉼표·공백으로 구분, 선택)</span>
        <input
          data-testid="record-draw-numbers"
          name="drawNumbers"
          value={form.drawNumbers}
          onChange={(event) => onChange({ drawNumbers: event.target.value })}
          className="min-h-11 rounded-md border border-control-line bg-card px-3 font-numeric text-sm"
        />
      </label>
      <label className="flex flex-col gap-1">
        <span className="text-xs text-ink-soft">{BID_FIELD_LABEL.memo}(선택)</span>
        <textarea
          data-testid="record-memo"
          name="memo"
          value={form.memo}
          onChange={(event) => onChange({ memo: event.target.value })}
          className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm"
          rows={2}
        />
      </label>
      {blocked === null ? null : (
        <p data-testid="record-blocked" role="alert" className="text-xs text-bad-ink">
          {blocked}
        </p>
      )}
    </div>
  );
}
