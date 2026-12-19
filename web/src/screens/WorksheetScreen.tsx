import { skipToken, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useId, useRef, useState } from 'react';
import { useParams } from 'react-router';

import {
  addBidCase,
  deferCase,
  draftBid,
  listBidCases,
  listRemovedBidCases,
  readBidDraft,
  readBidRecord,
  readLatestBidPrice,
  readNotice,
  readTimeline,
  recordBid,
  removeCaseFromBidBox,
  requestBidPrice,
  resumeCase,
  skipCase,
  suggestActiveBids,
  type BidCase,
  type BidPriceRequestResponse,
} from '../api/queries';
import { bidCasesQueryKey, removedCasesQueryKey } from '../api/queryKeys';
import { AbsentValue } from '../components/AbsentValue';
import { Button, LinkButton } from '../components/Button';
import { cardClass } from '../components/Card';
import { PageHeader } from '../components/PageHeader';
import { EmptyFace, ErrorFace, Skeleton } from '../components/ScreenFaces';
import { StateBadge } from '../components/StateBadge';
import { KeyValueRow } from '../components/KeyValueRow';
import { ToastHost, useToast } from '../components/Toast';
import { TwoColumn } from '../components/TwoColumn';
import { isUnauthorized, SignedOutFace, WriteFailureFace } from '../components/WriteFailure';
import {
  exitReversibilityOf,
  exitsOf,
  REMOVED_FROM_BID_BOX_TEXT,
  RESTORE_TO_BID_BOX_LABEL,
  addedNoticeTextOf,
  type BidBoxAction,
  type ExitActionKind,
} from '../display/bidBoxDisplay';
import {
  BID_CASE_STATE_DISPLAY,
  NEXT_CHECKPOINT_DISPLAY,
  nextActionOf,
  noticeSignalsOf,
  type NextActionKind,
} from '../display/caseDisplay';
import { GROUNDS_CHECK_VERB_STEM } from '../display/featureNames';
import { floorMarginOf, type FloorMargin } from '../display/floorMargin';
import { BASE_AMOUNT_TERM_HINT, koreanAmountTextOf } from '../display/moneyDisplay';
import { amountDisplayOf, noticeLinkOf, noticeStatusDisplayOf } from '../display/noticeDisplay';
import { displayOrUnknown } from '../display/stateDisplay';
import {
  DEADLINE_AT_LABEL,
  instantDisplayOf,
  localInputToIso,
  readClock,
  remainingTimeDisplayOf,
} from '../display/timeDisplay';
import { useSessionCsrf } from '../session/useSessionCsrf';

import { ActionForm, opensForm, type ActionPayload } from './BidBoxCard';
import { InstantText } from './InstantText';
import { NoticeRoundSignal } from './NoticeRoundSignal';
import { WorksheetGrounds, WorksheetQualification } from './WorksheetGrounds';
import { WorksheetNoticeSummary } from './WorksheetNoticeSummary';
import {
  ActiveBidsDeclaration,
  BidAmountFields,
  restoredBidForm,
  KonepsHandoff,
  SavedBidView,
  savedRowStateOf,
  parseDrawNumbers,
  isExactWon,
  parseWon,
  type BidAmountForm,
  type VatTreatment,
} from './WorksheetRecord';
import { CaseStateBadge, WorksheetTimeline } from './WorksheetTimeline';

const BID_KIND: BidCase['bidKind'] = 'REAL';

/**
 * 내려놓기 하나를 보낸다 — **열린 종류 전수의 `switch`** 다(`ExitActionKind` 가 13D 의 표에서
 * 유도된 타입이라, 그 표에 종류가 늘면 `never` 단언이 **여기서 컴파일을 멈춘다**).
 *
 * 쿼리도 표도 13D 의 것을 그대로 쓴다 — 이 함수가 더하는 것은 「워크시트의 두 축을 그 쿼리에
 * 잇는다」뿐이다. `datetime-local` 값의 변환 자리는 저장소에 하나(`timeDisplay`)이고, 읽히지
 * 않으면 **보내지 않는다**(쓰기 실패 얼굴이 받는다 — 오류 경계로 보내지 않는다).
 */
function sendExit(caseId: number, payload: { readonly kind: ExitActionKind; readonly value: string }): Promise<BidCase> {
  switch (payload.kind) {
    case 'DEFER': {
      const iso = localInputToIso(payload.value);
      if (iso === null) {
        throw new Error('시각을 읽지 못했습니다. 날짜와 시각을 다시 적어 주세요.');
      }
      return deferCase(caseId, { remindAt: iso });
    }
    case 'REMOVE_FROM_BID_BOX':
      // 본문이 **없다**(사유를 묻지 않는다 — 계약에 `requestBody` 가 없다).
      return removeCaseFromBidBox(caseId);
    case 'SKIP':
      // 사유는 **적힌 그대로** 싣는다 — 다듬으면 기록에 남는 말이 운영자가 본 말과 달라진다.
      // 빈 값·상한 초과는 폼이 보내기 전에 거른다(13D 의 표시 층 판정).
      return skipCase(caseId, { reason: payload.value });
    default: {
      const unreachable: never = payload.kind;
      throw new Error(`모르는 내려놓기 종류: ${JSON.stringify(unreachable)}`);
    }
  }
}

/**
 * 다음 행동 하나가 **어느 카드에 서는가**(M14/14C · 와이어프레임의 자리).
 *
 * 앞 판은 전부 머리에 섰다. 와이어프레임은 그 버튼을 **그 행동이 사는 카드**에 둔다 —
 * 근거 확인·「이 금액으로 진행」은 투찰가 카드, 「제출함」은 기록 카드다. 버튼은 그대로
 * 하나이고(§6.5) 자리만 상태를 따른다.
 *
 * **전수 표**다: 다음 행동 종류가 늘면 `satisfies` 가 여기서 컴파일을 멈춘다 — 새 종류가
 * 조용히 머리로 떨어지지 않는다.
 */
const PRIMARY_SLOT = {
  REQUEST_PRICE: 'price',
  DRAFT_BID: 'price',
  RECORD_BID: 'record',
  RESUME: 'head',
} as const satisfies Record<NextActionKind, 'head' | 'price' | 'record'>;

/**
 * **받은 근거 응답이 그 화면에서만 사는 사실**(v H-1 high · cr D14 low).
 *
 * 계약에 응답을 **다시 읽는 operation 이 없고**(`requestBidPrice` 하나다), 상태를 민 뒤에는
 * 요청 경로도 없다. 그래서 초안을 만든 날과 나라장터에 내는 날이 다르면 — 그것이 보통
 * 흐름이다 — 다시 연 화면에는 자격도 하한 여유도 없다. 앞 판은 그 자리를 **빈칸으로 접었고**,
 * 운영자는 「여유 표시가 없다」를 「문제없다」로 읽는다(해를 입는 자리가 투찰 금액이다).
 *
 * 그래서 빈 자리마다 **사유**를 세운다. 사유는 **다음 전이의 표에서 유도한다** — 상태 집합을
 * 이 화면이 한 벌 더 적지 않고, 상태가 늘면 `satisfies` 가 여기서 멈춘다.
 *
 * **전제 한 문장을 세 자리가 나눠 쓴다.** 자격 · 3안 · 하한 여유는 **서로 다른 빈 자리**이고
 * 각자 자기 축을 말해야 한다(「곁의 카드를 보라」는 폭이 바뀌면 거짓이 되는 꼴이다 — 같은
 * 리뷰가 그 꼴을 둘 지적했다). 전제가 겹치는 것은 그 셋이 한 원인을 갖기 때문이다.
 */
/**
 * **주어가 「받은 응답」이 아니다**(cr r1 LOW · v F5). 앞 판은 「**받은** … 응답은」이라
 * 적어, 응답을 한 번도 받은 적 없는 건(담아 두고 바로 「나중에」로 내려놓은 건)에서도 받았다고
 * 전제했다. 이것은 **그 표면의 성질**을 말하는 문장이라 어느 건에서나 참이다.
 *
 * 글자가 **사용자의 말**이다(M17/17A D-2) — 「응답」은 서버 쪽 낱말이고 운영자가 보는 것은
 * 자기가 확인한 근거다.
 */
const GROUNDS_ONLY_IN_SESSION = '자격·하한 근거는 확인한 화면에서만 보입니다';

/**
 * 근거를 물을 길이 **이 화면에 없을 때** — 주어가 **화면**이다(아래 표의 KDoc).
 *
 * **「다시」를 쓰지 않는다**(r2 v L1): 그 낱말은 **전에 한 번 쟀다**를 전제한다. 관심에서 바로
 * 건너뛴 건이나 마감이 지난 건은 응답을 받은 적이 없고, 화면은 **그 사실을 알 수 없다**
 * (`BidCase` 에 「응답을 받았다」는 칸이 없고, 초안이 있다는 것도 응답을 받았다는 뜻은 아니다).
 * 그래서 **받았든 아니든 참인 말**로 적는다.
 *
 * **수출한다**(r2 cr LOW): 렌더 층 문면 게이트가 이 사유를 모집단에 넣으려면 글자를 먹여야
 * 하는데, 그 글자를 손으로 적으면 **사본**이 된다(이 자리가 바뀌어도 게이트는 옛 글자를 본다).
 * 조립자를 공유하면 그 갈림이 생기지 않는다.
 */
export const cannotAskHere = (axis: string): string =>
  `${GROUNDS_ONLY_IN_SESSION} — 이 화면에서는 ${GROUNDS_CHECK_VERB_STEM}할 수 없어 ${axis}.`;

/** 다음 걸음이 아예 없는 상태 — 확인을 **하지 않는** 것이지 못 하는 것이 아니다. */
const settled = (axis: string): string =>
  `${GROUNDS_ONLY_IN_SESSION} — 이 상태에서는 ${GROUNDS_CHECK_VERB_STEM}하지 않으므로 ${axis}.`;

/**
 * 응답이 손에 없을 때 **빈 자리 셋이 각자 드는 사유**(v H-1 · cr D14 · cr r1 HIGH).
 *
 * **세 자리가 한 표에서 나온다.** 앞 판은 자격 축만 다음 행동별 표를 쓰고 나머지 둘은 한 문장을
 * 공유했다 — 그래서 「나중에」 건의 한 화면에서 윗줄이 「되돌린 뒤 요청하면 온다」고 하고 아랫줄
 * 둘이 「다시 요청할 수 없다」고 **서로를 부정했다**(cr r1 HIGH 의 실측). 세 자리가 한 원인을
 * 가지므로 **한 표**가 맞다.
 *
 * **주어를 화면으로 낮췄다.** 「이 **상태에서는** 요청할 수 없어」는 거짓일 수 있다 —
 * 「나중에 → 다시 보기」 두 걸음이 요청 경로로 데려가는 상태가 있다. 「이 **화면에서는**」은 네
 * 갈래 전부에서 참이다: 그 상태의 화면에 근거 확인 버튼이 없다는 말이고, 그것이 운영자가 지금
 * 보는 사실이다.
 *
 * **`null` 은 「이 자리에 사유를 두지 않는다」**이고 그 뜻은 둘 가운데 하나다 — 아직 묻지
 * 않았거나(요청 버튼이 이 화면에 있다), 한 걸음 뒤에 물을 수 있다(「다시 보기」가 이 화면에
 * 있다). 두 경우 모두 **자격 자리만** 다음 걸음을 말하고 나머지 둘은 자리 자체를 만들지 않는다 —
 * 묻지 않은 축을 「재지 못함」으로 그리면 화면이 묻지 않은 것에 답한다(13C 의 판단).
 */
interface PriceAbsenceCopy {
  readonly qualification: string;
  readonly price: string | null;
  readonly floorMargin: string | null;
}

const PRICE_ABSENCE = {
  REQUEST_PRICE: {
    qualification: `${GROUNDS_CHECK_VERB_STEM}하면 자격 판정이 함께 옵니다.`,
    price: null,
    floorMargin: null,
  },
  // 「다시 보기」가 **이 화면의 다음 행동**이다 — 한 번 누르면 확인 경로가 열린다.
  RESUME: {
    qualification: `다시 보기로 되돌린 뒤 ${GROUNDS_CHECK_VERB_STEM}하면 자격 판정이 함께 옵니다.`,
    price: null,
    floorMargin: null,
  },
  DRAFT_BID: {
    qualification: cannotAskHere('자격 판정을 잴 수 없습니다'),
    price: cannotAskHere('투찰가 3안과 그 근거를 볼 수 없습니다'),
    floorMargin: cannotAskHere('하한 대비 여유를 잴 수 없습니다'),
  },
  RECORD_BID: {
    qualification: cannotAskHere('자격 판정을 잴 수 없습니다'),
    price: cannotAskHere('투찰가 3안과 그 근거를 볼 수 없습니다'),
    floorMargin: cannotAskHere('하한 대비 여유를 잴 수 없습니다'),
  },
} as const satisfies Record<NextActionKind, PriceAbsenceCopy>;

/**
 * 다음 전이가 **없는** 상태의 같은 셋. 표 밖이라 따로 적는다 — 그 상태에서는 요청 경로가 아예
 * 없고 「요청하면 온다」가 거짓 안내가 된다. **세 자리가 같은 주장을 한다**(cr r1 LOW: 앞 판은
 * 자격 축만 이 갈래를 쓰고 투찰가 카드는 「확인할 수 없어」를 재사용해, 결과는 같은데
 * 주장이 갈렸다).
 */
const PRICE_RESTORE_FAILED: PriceAbsenceCopy = {
  qualification: '지난 평가를 불러오지 못해 자격 판정을 보일 수 없습니다.',
  price: '지난 평가를 불러오지 못해 투찰가 3안과 그 근거를 볼 수 없습니다.',
  floorMargin: '지난 평가를 불러오지 못해 하한 대비 여유를 잴 수 없습니다.',
};

/**
 * 되살림 조회가 **아직 도는 동안**의 같은 셋(codex r4 M3). 답이 오기 전에 부재의 사유를 세우면
 * 화면이 **묻지 않은 것에 답한다** — 「이 상태에서는 확인하지 않으므로 볼 수 없습니다」는 조회가
 * 404 로 끝났을 때의 사실이고, 도는 중에는 **아직 모른다**. 초안 축이 같은 규율을 이미 진다
 * (「답하기 전에 없다고 말하지 않는다」).
 */
const PRICE_RESTORE_READING: PriceAbsenceCopy = {
  qualification: '지난 평가를 불러오는 중입니다 — 자격 판정이 없다고는 아직 말할 수 없습니다.',
  price: '지난 평가를 불러오는 중입니다 — 투찰가 3안이 없다고는 아직 말할 수 없습니다.',
  floorMargin: '지난 평가를 불러오는 중입니다 — 하한 대비 여유는 그 뒤에 잽니다.',
};

const PRICE_ABSENCE_SETTLED: PriceAbsenceCopy = {
  qualification: settled('자격 판정을 잴 수 없습니다'),
  price: settled('투찰가 3안과 그 근거를 볼 수 없습니다'),
  floorMargin: settled('하한 대비 여유를 잴 수 없습니다'),
};

/**
 * 기록할 금액을 **다시 적어야 하는** 사실. `BidCase` 에 초안 금액 칸이 없어 화면이 그 값을
 * 되읽을 수 없다(그 알려진 제한이 지금까지 **코드 주석에만** 있었고 화면은 빈 입력 위에
 * 「초안과 기록이 같은 입력을 씁니다」를 세웠다).
 *
 * **초안이 있는 자리에서만 선다**(v F5): 다음 행동이 「제출함」이라는 것이 곧 초안이 있다는
 * 뜻이다(상태 표의 `why` — 「초안이 있고 아직 제출 기록이 없다」). 앞 판은 「다시 물을 수 없는」
 * 자리 전부에 세워, 초안을 만든 적 없는 「나중에」 건에도 「**다시** 적으십시오」라고 말했다.
 *
 * **글자는 사용자의 말이다**(M17/17A D-2 · 리뷰 §7.8). 앞 판은 「되읽는 표면이 계약에
 * 없습니다」였다 — 「표면」·「계약」은 이 저장소의 낱말이지 운영자의 낱말이 아니고, 운영자가
 * 할 일(다시 적는 것)을 문장의 뒤로 미뤘다. 사실(불러올 수 없다)과 다음 걸음(다시 적는다)은
 * 그대로 둔다.
 *
 * **어조는 합쇼체다**(r1 cr ②). 이 글자는 같은 카드의 금액 차단(「원 단위 정수로 적으십시오」)
 * 과 나란히 선다 — 한 카드에서 두 입력을 연달아 틀리면 두 문장이 다른 말투로 돌아온다. D-2 가
 * 요구한 것은 「사용자 말」이지 어조 교체가 아니고, 저장소의 부드러운 청유형 선례도 합쇼체다.
 */
/**
 * **사실이 바뀌었다**(M17/17D ②) — 앞 판은 초안을 되읽는 표면이 아예 없어 「불러올 수 없다」가
 * 사실이었다. 이제 되읽으므로 이 글자는 **읽어 봤고 없었다**를 말한다: 담지 않고 제출한 건,
 * 또는 다른 경로로 들어온 건이 그 자리다. 운영자가 할 일(직접 적는다)은 그대로다.
 */
const DRAFT_AMOUNT_NOT_FOUND = '담아 둔 초안이 없습니다. 금액을 직접 입력해 주세요.';
/**
 * **적힌 금액이 이 화면의 정수 한계 밖인 자리**(codex r3 R2 · vr r3-F3). 계약은 금액 범위를
 * `int64` 로 두고 더 좁은 벽을 세우지 않는다 — 좁히면 적법하게 적힌 금액을 **고칠 수 없게** 되고,
 * 그래도 응답은 그 수를 그대로 싣는다. 벽은 **클라이언트의 것**이다: 브라우저의 수는 2^53−1 밖의
 * 정수에 닿지 못한다.
 *
 * 그래서 이 화면에서 그 금액은 **그리지도 고치지도 못한다**. 수를 깎아 보내면 운영자가 보지도
 * 적지도 않은 금액이 장부에 들어간다 — 금액을 바꾸지 않는 걸음만 남긴다(정확한 표시·수정은
 * 문자열 금액 칸이 필요하고 그 자리는 `OPEN-17D-EXACT-AMOUNT-DISPLAY` 다).
 */
const SAVED_AMOUNT_INEXACT =
  '담아 둔 금액을 이 화면에서 정확히 표시할 수 없습니다 — 그 금액은 이 화면에서 고칠 수 없습니다.';

/** 적은 글자가 이 화면의 정수 한계를 넘는 자리 — 보낸 수가 적은 수와 **다른 수**가 된다. */
const ENTERED_AMOUNT_INEXACT =
  '적은 금액이 이 화면에서 정확히 다룰 수 있는 크기를 넘습니다 — 그대로 보내면 다른 수가 적힙니다.';

/** 내려놓기의 자리 표지 — 화면 D 의 카드와 **다른 이름**이다(한 여정이 두 화면을 지난다). */
const EXIT_TEST_ID = {
  DEFER: 'worksheet-exit-DEFER',
  REMOVE_FROM_BID_BOX: 'worksheet-exit-REMOVE_FROM_BID_BOX',
  SKIP: 'worksheet-exit-SKIP',
} as const satisfies Record<ExitActionKind, string>;

/**
 * 그 종류의 **곁줄이 서는 자리의 id**(M18/18E 화면 걸음 D-39) — 그 줄과 그 버튼이 같은 글자를
 * 쓴다. 이 화면은 건 하나를 그리므로 종류만으로 유일하다.
 */
const exitWhyId = (kind: ExitActionKind): string => `worksheet-exit-why-${kind}`;

/**
 * 그 행동이 **내려놓기인가** — 집합을 손으로 적지 않고 위 표에서 유도한다(M18/18E 화면 걸음).
 *
 * 이 술어가 거르는 것은 쓰기의 입구다. 손 목록이면 종류가 늘 때 새 종류가 조용히 거절되고,
 * 화면에는 버튼이 선 채 **눌러도 아무 일이 없다**(타입이 보지 못하는 자리다).
 */
function isExitActionKind(kind: string): kind is ExitActionKind {
  return Object.hasOwn(EXIT_TEST_ID, kind);
}

/**
 * **보내기 전 확인**(§6.2 C 3 — 「안을 고르면 확인이 뜨고, 확인하면 초안이 만들어진다」).
 *
 * 확인에 **보낼 값을 담는다**. 지금 입력을 다시 읽으면 확인한 수와 보내는 수가 갈릴 수 있고,
 * 이 화면의 축이 바로 투찰 금액이다. 입력이 바뀌면 이 확인은 **닫힌다**(다른 수를 가리키는
 * 확인을 들고 있지 않는다).
 */
interface BidConfirmation {
  readonly amountWon: number;
  readonly vat: VatTreatment;
}

/**
 * 화면 C — 공고 워크시트(§6.2 C). ②③④를 한 화면에 둔다: 머리 → 자격·근거 → 나라장터 이동 →
 * 투찰 기록 → 타임라인.
 *
 * **공고를 키로 읽는다**(M17/17D ③ — `readNotice`). 앞 판은 공고 단건 operation 이 계약에 없어
 * 검색을 `size=100` 으로 부르고 그 결과에서 번호·차수가 맞는 행을 **찾아냈다**. 그것은 우연히
 * 같은 페이지에 있기를 바라는 것이었고 공고가 많은 날에는 찾지 못했다.
 *
 * **재접속 뒤 세 가지가 되살아난다**(M17/17D, 리뷰 §8.3 과제 4). 얼린 평가(`readLatestBidPrice`) ·
 * 담아 둔 초안·적어 둔 기록(`readBidDraft`·`readBidRecord`) · 진행 중 건수의 서버 제안값
 * (`suggestActiveBids`). 되살린 값은 **그대로 보내지지 않는다** — 폼의 초기값이고, 보낼 값은
 * 여전히 화면에 보이는 입력이다(운영자가 고칠 수 있어야 한다).
 */
/**
 * 복원 읽기의 **실패 축** — 공고 행과 입찰함 건의 유무와 **무관하게** 선다(codex r3 신설 ①).
 * 스냅샷은 그때의 기록이고, 그것을 못 읽은 사실은 「담아 둔 것이 없다」와 다른 답이다.
 */
function RestoreReadFailure({ onRetry }: { readonly onRetry: () => void }) {
  return (
    <p data-testid="restore-failed" className="mt-1 flex flex-wrap items-center gap-2 text-xs text-absent-ink">
      지난 평가를 불러오지 못했습니다.
      <Button tone="secondary" testId="restore-retry" onClick={onRetry}>
        다시 불러오기
      </Button>
    </p>
  );
}

export function WorksheetScreen() {
  const params = useParams<{ noticeNumber: string; noticeRound: string }>();
  const noticeNumber = params.noticeNumber ?? '';
  const noticeRound = params.noticeRound ?? '';
  const queryClient = useQueryClient();
  // 쓰기를 하는 화면이다 — 새로고침 뒤에도 CSRF 값을 쥐게 한다(7A 알려진 제한 L-1).
  const { signedIn } = useSessionCsrf();
  const { toast, show, dismiss } = useToast();
  /**
   * 지금 떠 있는 토스트가 **실행 취소를 들었는가**(cr L-1 · 13D 가 같은 자리에 둔 예외).
   * 뒤이은 쓰기가 실패해도 **성공한 내려놓기의 되돌릴 길**은 걷지 않는다 — 되돌릴 수 있는데
   * 되돌릴 길이 화면에서 사라지는 것이 가장 비싼 손해다.
   *
   * **이 기억은 그려진 토스트에서 유도된다**(M13 잔여 §12.3 (x) ⓒ · v N-1). 앞 판은 값을
   * 올리는 자리가 하나, 내리는 자리가 하나였고 그 사이에 토스트를 내는 자리가 **여섯 더**
   * 있었다 — 실행 취소가 없는 토스트가 덮은 뒤에도 기억이 참으로 남아, 뒤이은 실패가 그 성공
   * 문면을 실패 얼굴 옆에 남겼다. 이제 **맞출 자리가 없다**: 토스트가 바뀌면 그다음 commit 에서
   * 기억이 따라오므로, 토스트를 내는 자리가 몇이든 둘이 갈리지 않는다.
   *
   * **ref 인 이유는 비동기 `onError` 가 읽기 때문**이다 — 그 자리가 보아야 하는 것은 요청을
   * 보내던 렌더의 closure 가 아니라 **지금 그려져 있는 것**이다. 쓰는 자리를 effect 하나로 둔
   * 이유도 같다: 렌더 중에 ref 를 만지면 그 값을 쥔 객체가 전부 「렌더 중 ref 접근」이 된다.
   */
  const exitUndoable = useRef(false);
  useEffect(() => {
    exitUndoable.current = toast?.undo !== undefined;
  }, [toast]);
  /**
   * 폼의 **편집본**이다 — `null` 은 「아직 손대지 않았다」이고, 그때 화면이 쓰는 값은 되살림이
   * 낸다(M17/17D ②). 서버 값을 effect 로 **밀어 넣지 않는** 이유: 그러면 늦게 도착한 읽기가
   * 이미 적은 수를 덮을 수 있고(순서 의존), 렌더 연쇄도 생긴다. 합성은 순함수라 그 둘이 없다.
   */
  /**
   * **손댄 칸만** 든다(codex r1 H8). 폼 전체를 편집본으로 들면, 조회가 끝나기 전에 한 칸을 적는
   * 순간 **빈 나머지까지** 얼어붙어 뒤늦게 도착한 초안이 그 칸을 채우지 못한다.
   */
  const [formEdit, setFormEdit] = useState<Partial<BidAmountForm>>({});
  const [blocked, setBlocked] = useState<string | null>(null);
  const [activeBidsBlocked, setActiveBidsBlocked] = useState<string | null>(null);
  const [confirming, setConfirming] = useState<BidConfirmation | null>(null);
  const confirmTitleId = `bid-confirm-title-${useId()}`;
  /** 내려놓기 폼의 자리 — 13D 의 폼이 `aria-controls` 로 쓰는 그 id 와 같은 몫이다. */
  const exitFormId = `worksheet-exit-form-${useId()}`;
  /** 카운트다운의 라벨 id — 값 노드가 `aria-labelledby` 로 그것을 든다(cr L-2). */
  const deadlineLabelId = `worksheet-deadline-label-${useId()}`;
  // 마감 카운트다운은 1분마다 갱신한다. 벽시계는 timeDisplay 한 곳에서 읽는다.
  const [now, setNow] = useState(readClock);
  useEffect(() => {
    const timer = window.setInterval(() => setNow(readClock()), 60_000);
    return () => window.clearInterval(timer);
  }, []);

  const noticeKey = { noticeNumber, noticeRound };
  const notices = useQuery({
    queryKey: ['notice', noticeNumber, noticeRound],
    queryFn: () => readNotice(noticeKey),
  });
  const cases = useQuery({ queryKey: bidCasesQueryKey(BID_KIND), queryFn: () => listBidCases(BID_KIND) });
  /** 얼린 평가 — 없으면 `null` 이고 그때 화면은 「근거 확인」 버튼만 보인다. */
  const restored = useQuery({
    queryKey: ['bid-price-latest', noticeNumber, noticeRound],
    queryFn: () => readLatestBidPrice(noticeKey),
  });
  const suggestion = useQuery({ queryKey: ['active-bids-suggestion'], queryFn: suggestActiveBids });

  const notice = notices.data ?? undefined;
  const inBidBox = (cases.data ?? []).find(
    (row) => row.noticeNumber === noticeNumber && row.noticeRound === noticeRound,
  );
  /**
   * **뺀 건은 기본 읽기에 없다 — 없을 때만 한 번 더 묻는다**(M18/18E 화면 걸음 D-11).
   *
   * 서버의 기본 읽기는 「입찰함 안의 건 전부」이고 뺀 건은 그 밖이라 서지 않는다. 그래서 앞 판의
   * 이 화면은 뺀 건에 「이 공고는 **아직** 입찰함에 없습니다」라고 말했다 — 담은 적이 있으니
   * 거짓이다. 상태를 명시로 고르면 서버가 그 건을 낸다(「자기 기록이므로 숨기지 않는다」).
   *
   * **담은 건의 워크시트에는 이 질의가 돌지 않는다**(`skipToken`) — 비용이 0 이다.
   */
  const removed = useQuery({
    queryKey: removedCasesQueryKey(BID_KIND),
    queryFn: inBidBox !== undefined || !cases.isSuccess ? skipToken : () => listRemovedBidCases(BID_KIND),
  });
  const removedCase = (removed.data ?? []).find(
    (row) => row.noticeNumber === noticeNumber && row.noticeRound === noticeRound,
  );
  /**
   * 이 화면이 아는 건 — 입찰함 안이면 그것, 아니면 뺀 건이다.
   *
   * 뺀 건에서 열리는 조작은 **「다시 담기」 하나**다(투찰로 가는 길을 세우지 않는다 — 그 표의
   * 「다음 행동 없음」과 「카드의 행동 없음」이 이미 그렇게 적혀 있고, 내려놓기 표도 그 상태를
   * 들지 않는다). 그래서 이 값을 그대로 아래에 흘려도 조작이 늘지 않는다.
   */
  const bidCase = inBidBox ?? removedCase;
  /** 지금 보고 있는 것이 **뺀 건**인가 — 담기의 답을 가르는 값이다(D-12 ⓑ). */
  const wasRemoved = inBidBox === undefined && removedCase !== undefined;
  /**
   * 더 높은 차수(M19/19C) — **건 응답이 나르는 값**이다. 담은 건이 없으면 이 화면은 그 사실을
   * 말하지 않는다(계약의 알려진 제한).
   */
  const higherRound = bidCase === undefined ? null : noticeSignalsOf(bidCase).higherRound;

  // CR L-5 — 가짜 id(`?? 0`)를 인코딩하지 않는다. 건이 정해진 분기에서 **그 값을 잡아** 넘기면
  // 「0번 건을 조회하는」 자리가 아예 없다(`enabled` 를 훗날 건드려도 그렇다).
  const caseId = bidCase?.caseId;
  const timeline = useQuery({
    queryKey: ['timeline', caseId],
    queryFn: caseId === undefined ? skipToken : () => readTimeline(caseId),
  });
  const draft = useQuery({
    queryKey: ['bid-draft', caseId],
    queryFn: caseId === undefined ? skipToken : () => readBidDraft(caseId),
  });
  const record = useQuery({
    queryKey: ['bid-record', caseId],
    queryFn: caseId === undefined ? skipToken : () => readBidRecord(caseId),
  });

  /**
   * **읽기 상태를 네 값으로 든다**(codex r2 R5·R6) — 「없다」와 「못 읽었다」와 「읽는 중」을
   * 가르는 자리가 여기 하나다. 아래 모든 부재 문장은 `absent` 에서만 선다.
   */
  const draftState = savedRowStateOf({
    data: draft.data,
    isFetching: draft.isFetching,
    isError: draft.isError,
    refetch: () => void draft.refetch(),
  });
  const recordState = savedRowStateOf({
    data: record.data,
    isFetching: record.isFetching,
    isError: record.isError,
    refetch: () => void record.refetch(),
  });
  /**
   * **복원 축도 같은 네 값이다**(codex r3 신설 ①). 이 축이 `absent` 가 아니면 **할 말이 있다** —
   * 아래 두 가드가 공고·건의 유무로 그 말을 가리면, 못 읽은 스냅샷이 「담아 둔 것이 없다」와
   * 같은 침묵이 되고 되돌릴 자리도 사라진다.
   */
  const restoredState = savedRowStateOf({
    data: restored.data,
    isFetching: restored.isFetching,
    isError: restored.isError,
    refetch: () => void restored.refetch(),
  });

  /**
   * 쓰기 뒤 **다시 읽을 것 전부**를 무효화한다(cr r1 M-1 · codex r1 H9). 초안·기록 조회는 이
   * slice 가 더한 읽기이고, 그 답이 쓰기의 **결과**다 — 무효화하지 않으면 쓰기 전의 답(`null`)이
   * 캐시에 남아 「담아 둔 초안이 없습니다」가 방금 담은 초안을 부정한다. 창 포커스 재조회도
   * 꺼져 있어(`queryClient.ts`) 그 답은 스스로 낡지 않는다.
   *
   * 키는 **접두**로 준다 — `caseId` 를 붙이면 이 화면이 보는 건 하나만 덮고, 같은 캐시에 남은
   * 다른 건의 답은 그대로 낡는다.
   */
  async function refreshCase(): Promise<void> {
    // **차례로 기다리지 않는다**(codex r3 R6). `invalidateQueries` 는 진행 중 재조회를 기다리므로,
    // 앞 축의 읽기가 멈추면 뒤 축의 무효화가 **영원히** 출발하지 못하고 쓰기 전의 `null` 이
    // 캐시에 남는다 — 「담아 둔 초안이 없습니다」가 방금 담은 초안을 부정하는 그 창이다.
    // 넷을 함께 출발시키면 각 축의 무효화는 다른 축의 응답과 무관하게 **그 즉시** 적용된다.
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['bid-draft'] }),
      queryClient.invalidateQueries({ queryKey: ['bid-record'] }),
      queryClient.invalidateQueries({ queryKey: bidCasesQueryKey(BID_KIND) }),
      // 뺀 건의 둘째 읽기도 **다시 읽을 것**이다(cr L-4) — 오늘은 질의가 꺼졌다 켜질 때 스스로
      // 다시 읽어 해가 없지만, 이 자리가 「전부」라고 적은 목록이라 빠지면 그 말이 거짓이 된다.
      queryClient.invalidateQueries({ queryKey: removedCasesQueryKey(BID_KIND) }),
      queryClient.invalidateQueries({ queryKey: ['timeline'] }),
    ]);
  }

  /**
   * 입력이 바뀌면 **열어 둔 확인은 닫는다** — 확인한 금액과 보낼 금액이 갈리지 않게 한다.
   * 어느 칸이 바뀌어도 닫는다: 과세 구분도 보낼 진술의 일부다.
   */
  function changeForm(patch: Partial<BidAmountForm>): void {
    setFormEdit((edited) => ({ ...edited, ...patch }));
    setConfirming(null);
  }

  /**
   * **그 명령이 이미 서버에 닿았는가** — 재시도의 공통 전제다(v r3 M-3).
   *
   * 하네스로 서버 거동을 직접 쟀다: `BID_RECORDED` 인 건에 같은 본문을 다시 보내면 200 이
   * 돌아오고 **기록 행이 하나 더 생긴다**(`record_seq` 0·1·2 — 금액이 달라도 받는다). 초안도
   * 같다(`draft_seq` 0·1·2). 되돌림만 서버가 409 로 막는다. 즉 **재전송은 멱등이 아니다.**
   *
   * 실패 얼굴을 내기 전에 건을 다시 읽으므로(`onError`), 그때의 `caseVersion` 이 보낼 때보다
   * 앞서 있으면 그 쓰기는 닿은 것이다 — 다시 보내지 않는다. 다른 행위자가 건을 움직인
   * 경우에도 막히는데, 그쪽이 안전한 방향이다(중복을 만들지 않고 운영자가 상태를 다시 본다).
   */
  function alreadyLanded(sentFromVersion: number | undefined): boolean {
    return sentFromVersion !== undefined && bidCase !== undefined && bidCase.caseVersion > sentFromVersion;
  }

  /** 재시도는 **보낸 그 진술**을 다시 보낸다 — 단, 이미 닿았으면 보내지 않는다. */
  function writeRetry<Sent extends { readonly fromVersion: number }>(mutation: {
    readonly variables: Sent | undefined;
    readonly mutate: (sent: Sent) => void;
    readonly reset: () => void;
  }): () => void {
    return () => {
      const sent = mutation.variables;
      if (sent === undefined) {
        return;
      }
      if (alreadyLanded(sent.fromVersion)) {
        mutation.reset();
        // 문면은 **술어가 세운 것만** 말한다(CR r4 L-4). `alreadyLanded` 는 「건이 움직였다」를
        // 세고, 그것이 내 쓰기였는지 다른 행위자였는지는 가리지 않는다 — 「이미 반영됐습니다」는
        // 운영자가 「내 기록이 남았다」로 읽을 수 있고, 이 slice 의 축이 바로 투찰 기록 장부다.
        show({
          text: '그 사이 상태가 바뀌었습니다. 중복을 막으려고 보내지 않았습니다. 아래 상태를 확인해 주세요.',
        });
        return;
      }
      mutation.mutate(sent);
    };
  }

  /**
   * 보이는 폼 — **되살린 값 위에 손댄 칸을 덮는다**. 손대지 않은 칸은 그대로 서버 값을 따라가고,
   * 손댄 칸은 늦게 도착한 답이 덮지 않는다(양방향 — 둘 다 회귀 test 가 잰다).
   */
  const form: BidAmountForm = { ...restoredBidForm(draft.data ?? null, record.data ?? null), ...formEdit };
  /**
   * **「담아 둔 값이 없다」와 「못 읽었다」가 다르다**(codex r1 H8). 조회가 실패하면 `data` 가
   * `undefined` 라 안내 문장은 서지 않지만(그건 옳다) 빈 폼만 남아 운영자는 그 둘을 가를 수 없다.
   */
  const savedFormUnreadable = draftState.kind === 'unreadable' || recordState.kind === 'unreadable';

  const askPrice = useMutation({
    // 선언된 값만 wire 에 닿는다 — 호출 자리에 리터럴이 없다(CR H-1 · v M-5).
    mutationFn: (payload: {
      readonly requestKey: string;
      readonly currentActiveBids: number;
      readonly fromVersion: number;
    }) =>
      requestBidPrice({
        requestKey: payload.requestKey,
        noticeNumber,
        noticeRound,
        currentActiveBids: payload.currentActiveBids,
      }),
    // 근거 확인은 **읽기만 하는 요청이 아니다** — 알림함에 기록을 남긴다. 실패 얼굴이 「다시
    // 읽었습니다」라고 말하므로 그 말이 사실이어야 한다(CR r3 M-2).
    //
    // **건의 상태는 오늘 움직이지 않는다**(M17/17A 실측 — 그 전이(`ReceivePriceMenu`)를 부르는
    // 출하 경로가 없다). 앞 판 주석은 「건이 `PRICE_RECEIVED` 로 간다」고 적어 그 실측과
    // 어긋났다. 그래도 다시 읽는 이유는 **이 화면이 쥔 것이 서버의 사실이어야 하기** 때문이고,
    // 그 전이가 서는 날 이 자리는 고칠 것이 없다.
    onError: async () => {
      dismiss();
      await refreshCase();
    },
  });

  /**
   * 화면이 보이는 근거 — **이번 요청의 답이 있으면 그것**이고, 없으면 **얼린 평가**다(M17/17D ①).
   * 상태로 두지 않는 이유는 위 두 합성과 같다: 두 출처 가운데 하나를 고르는 것은 순함수이고,
   * 상태로 두면 「요청이 끝났는데 아직 옛 답이 보인다」가 가능해진다.
   */
  const price: BidPriceRequestResponse | null = askPrice.data ?? restored.data ?? null;

  /**
   * 보이는 근거가 **이번 요청의 답인가 얼린 평가인가**(설계 검토 우회 8). 둘을 같은 얼굴로 내면
   * 운영자는 지난 판정을 지금 판정으로 읽는다 — 그 사이 공고·전략·정책이 바뀌었어도 그렇다.
   *
   * wire 로는 가를 수 없다(그리고 **가르지 않는 것이 설계다**): 복원 응답은 살아 있는 응답과 같은
   * 타입이고 평가 시각 칸이 없다. 가를 수 있는 것은 **어느 질의가 이겼는가**이고 그것은 화면의
   * 지역 사실이라 위 합성과 같은 자리에서 순함수로 낸다.
   */
  const groundsAreRestored = askPrice.data === undefined && price !== null;

  /**
   * 근거 확인은 **POST 인데 옛 읽기 얼굴**을 쓰고 있었다(CR r2 L-5) — 세션이 중간에 끝나면
   * 그 자리에서 영원히 재시도한다. 쓰기 넷과 같은 얼굴·같은 401 갈래로 모은다.
   */
  const priceFailure = askPrice.isError
    ? {
        what: `${GROUNDS_CHECK_VERB_STEM}하지`,
        error: askPrice.error,
        /**
         * 요청에 실린 서버 건수와 요청 키를 그대로 재시도한다.
         *
         * 자리는 **선언된 함수**다 — 이 누름이 ref 를 읽으므로(codex r2 R3 의 가드) 렌더 중에
         * 만들어지는 화살표에 담으면 `react-hooks/refs` 가 「렌더 중 ref 접근」으로 읽는다.
         */
        retry: onPriceRetry,
      }
    : null;

  const makeDraft = useMutation({
    /**
     * **시각을 payload 로 받는다**(CR r2 M-3). `mutationFn` 안에서 만들면 「다시 시도」가 같은
     * 진술을 보내지 않는다 — 네트워크가 실패했다고 운영자가 제시한 시각이 바뀔 이유가 없다.
     */
    mutationFn: (payload: {
      readonly caseId: number;
      readonly amountWon: number;
      readonly vat: 'INCLUSIVE' | 'EXCLUSIVE' | 'UNKNOWN';
      readonly at: string;
      readonly fromVersion: number;
    }) =>
      draftBid(payload.caseId, {
        amountWon: payload.amountWon,
        vatTreatment: payload.vat,
        presentedAt: payload.at,
      }),
    onSuccess: async () => {
      show({ text: '투찰 예정 초안을 만들었습니다.' });
      await refreshCase();
    },
    // 실패는 성공 토스트를 걷고 **서버 상태를 다시 읽은 뒤** 얼굴을 낸다(CR H-2).
    onError: async () => {
      dismiss();
      await refreshCase();
    },
  });

  const makeRecord = useMutation({
    mutationFn: (payload: {
      readonly caseId: number;
      readonly amountWon: number;
      readonly vat: 'INCLUSIVE' | 'EXCLUSIVE' | 'UNKNOWN';
      readonly drawNumbers: number[];
      readonly memo: string;
      readonly at: string;
      readonly fromVersion: number;
    }) =>
      recordBid(payload.caseId, {
        amountWon: payload.amountWon,
        vatTreatment: payload.vat,
        submittedAt: payload.at,
        drawNumbers: payload.drawNumbers,
        ...(payload.memo.trim() === '' ? {} : { memo: payload.memo.trim() }),
      }),
    onSuccess: async () => {
      show({ text: '투찰 기록을 남겼습니다.' });
      await refreshCase();
    },
    // 실패는 성공 토스트를 걷고 **서버 상태를 다시 읽은 뒤** 얼굴을 낸다(CR H-2).
    onError: async () => {
      dismiss();
      await refreshCase();
    },
  });

  /**
   * 열어 둔 내려놓기 폼 — **열린 집합은 표가 정한다**(화면이 상태를 보고 고르지 않는다).
   */
  const [exiting, setExiting] = useState<BidBoxAction | null>(null);
  /**
   * 쓰기가 날아가 있는가 — **동기 가드**다(13D cr MEDIUM 실측의 선례). 버튼의 `disabled` 만으로는
   * 같은 틱의 연타를 막지 못한다(`isPending` 이 올린 재렌더보다 손가락이 빠르다). 내려놓기 둘은
   * 되돌릴 수 없거나(건너뜀) 되돌리는 데 전이가 하나 더 드는 자리라(나중에) 중복이 비싸다.
   */
  const exitSending = useRef(false);

  const resume = useMutation({
    mutationFn: (payload: { readonly caseId: number; readonly fromVersion: number }) =>
      resumeCase(payload.caseId),
    onSuccess: async () => {
      show({ text: '다시 보기로 돌렸습니다.' });
      await refreshCase();
    },
    // 실패는 성공 토스트를 걷고 **서버 상태를 다시 읽은 뒤** 얼굴을 낸다(CR H-2).
    onError: async () => {
      dismiss();
      await refreshCase();
    },
  });

  /**
   * **내려놓기**(계약 받는 항목 3 의 워크시트 자리 — 13D 머지 뒤 팀장 호출로 섰다).
   *
   * 「나중에」는 역전이가 있어 **되돌릴 길을 토스트에 함께** 낸다(그 전이는 이 화면이 이미 가진
   * `resume` 이다 — 사본이 생기지 않는다). 「건너뜀」은 유일한 종단이라 실행 취소가 없고, 그 대신
   * 폼이 보내기 전에 한 번 더 묻는다(13D 의 입력 꼴 표에 그 문면이 있다).
   *
   * 실패는 **서버 상태를 다시 읽고** 쓰기 실패 얼굴을 낸다 — 다른 쓰기들과 같은 관례다.
   */
  const exit = useMutation({
    mutationFn: (payload: {
      readonly caseId: number;
      readonly kind: ExitActionKind;
      readonly value: string;
      readonly fromVersion: number;
    }) => sendExit(payload.caseId, { kind: payload.kind, value: payload.value }),
    onSuccess: async (updated, sent) => {
      // **가드를 여기서 푼다** — 실행 취소가 살아나는 시점과 같아야 한다(13D 의 그 자리와 같은 사유).
      exitSending.current = false;
      /*
       * 되돌릴 길의 **기억은 여기서 손대지 않는다**(§12.3 (x) ⓒ). 그 값은 그려진 토스트에서
       * 유도되므로 「실행 취소를 붙였는데 기억은 안 바꿨다」가 설 자리가 없다 — 앞 판은 그
       * 둘을 손으로 맞췄고, 그래서 **뒤에 오는 다른 토스트**가 기억을 묵은 참으로 남겼다.
       */
      /*
        되돌리는 자리는 **되돌릴 길이 있는 둘**이 든다(M18/18E 화면 걸음 D-14). 그 길이 서로 다르다:
        「나중에」는 **역전이**(이 화면이 이미 가진 `resume`), 「입찰함에서 빼기」는 **담기의 그 문**
        (이 화면이 이미 가진 `addCase` — 새 조작을 만들지 않는다 · D-4). 「건너뜀」은 종단이라 없다.
      */
      show(exitToastFor(sent.kind, updated));
      await refreshCase();
    },
    onSettled: () => {
      exitSending.current = false;
    },
    onError: async () => {
      // **실행 취소가 붙은 토스트는 걷지 않는다**(cr L-1): 실패는 쓰기 실패 얼굴이 따로 말하고,
      // 실행 취소가 없는 토스트만 걷는다(그것이 실패 얼굴 옆에 남으면 무엇이 성공인지 흐려진다).
      if (!exitUndoable.current) {
        dismiss();
      }
      await refreshCase();
    },
  });

  /**
   * 내려놓기로 가는 **한 입구** — 폼의 보내기와 **쓰기 실패 얼굴의 다시 시도**가 이 가드를 지난다
   * (cr M-1 — 앞 판은 다시 시도가 가드 밖이었고, 같은 틱의 두 누름이 요청 셋을 냈다. 실측:
   * 1 → 3). 입구가 둘이면 가드가 하나여도 소용이 없다.
   *
   * **토스트의 실행 취소는 이 가드 밖이다** — 그 버튼은 한 번 누르면 토스트가 닫히는 **단발
   * 입구**이고(ToastHost 가 그 자리에서 토스트를 걷는다), 그래서 같은 틱의 둘째 누름이 닿을
   * 요소가 없다. 되돌림 전이는 서버가 409 로 막는 쪽이기도 하다.
   */
  /**
   * 내려놓기 뒤의 알림 — **되돌릴 길이 있는 둘만** 그 자리를 든다(D-14).
   *
   * 분기인 것은 되돌리는 **방법이 다르기 때문**이다(역전이 ↔ 담기). 표로 접으면 「무엇을 부르는지」가
   * 그 접힘 뒤로 숨는다.
   */
  function exitToastFor(kind: ExitActionKind, updated: BidCase): Parameters<typeof show>[0] {
    if (kind === 'DEFER') {
      return {
        text: '나중에 보기로 했습니다.',
        // 되돌릴 건과 버전은 **서버가 준 응답**에서 온다 — 화면이 쥔 값이 아니다.
        undo: {
          label: '실행 취소',
          run: () => resume.mutate({ caseId: updated.caseId, fromVersion: updated.caseVersion }),
        },
      };
    }
    if (kind === 'REMOVE_FROM_BID_BOX') {
      return {
        text: REMOVED_FROM_BID_BOX_TEXT,
        undo: { label: RESTORE_TO_BID_BOX_LABEL, run: () => addCase.mutate() },
      };
    }
    return { text: '건너뛰었습니다.' };
  }

  function submitExit(caseId: number, fromVersion: number, payload: ActionPayload): void {
    if (exitSending.current) {
      return;
    }
    /*
      **내려놓기 종류만 이 입구를 지난다** — 그 집합은 표에서 유도한다(M18/18E 화면 걸음).
      앞 판은 둘을 손으로 적었고, 종류가 늘면 새 종류가 조용히 **거절**됐다(버튼은 서는데 눌러도
      아무 일이 없는 꼴 — 타입은 그 자리를 보지 못한다).
    */
    if (!isExitActionKind(payload.kind)) {
      return;
    }
    exitSending.current = true;
    setExiting(null);
    exit.mutate({ caseId, kind: payload.kind, value: payload.value, fromVersion });
  }

  /**
   * **담기**(계약 받는 항목 3·7 의 워크시트 자리) — 이 공고가 입찰함에 없으면 그 자리에서 담는다.
   * 앞 판은 「오늘의 공고에서 담으십시오」라고만 말해, 워크시트까지 온 운영자를 되돌려 보냈다.
   *
   * 서버가 같은 (공고, 종류)에 건을 **하나만** 두고 이미 담긴 건이면 그 건을 돌려주므로, 재시도가
   * 중복 행을 만들지 않는다(그래서 다른 쓰기들과 달리 버전 가드가 필요 없다).
   */
  const addCase = useMutation({
    mutationFn: () => addBidCase({ noticeNumber, noticeRound, bidKind: BID_KIND }),
    onSuccess: async (updated) => {
      /*
        **담기가 뺀 건을 되살리는 문이기도 하다**(M18/18E D-12) — 그래서 **머리말**이 둘이다.
        가르는 값은 화면이 쥔 것이 아니라 그 전에 이 화면이 알고 있던 건의 상태다.

        **두 가지가 모두 응답의 상태를 말한다**(M18 후속 묶음 D-7′ ⓒ) — 앞 판은 첫 담기 가지만
        고정 문장이라, 이미 마감이 지난 공고를 담으면 「담았습니다」가 참이 아닌 채로 섰다.
        꼬리는 한 자리에서 오고 여기서는 **어느 머리말인지만** 고른다.
      */
      show({ text: addedNoticeTextOf(wasRemoved ? 'restored' : 'added', updated.state) });
      await refreshCase();
    },
    onError: async () => {
      dismiss();
      await refreshCase();
    },
  });

  /**
   * 내려놓기의 **다시 시도** — 가드를 지나는 입구로 보낸다(cr M-1). 버전 가드는 공용 `writeRetry`
   * 를 그대로 쓰고(틱을 건넌 재전송을 막는 축) 보내는 자리만 `submitExit` 으로 바꾼다.
   *
   * 조립을 **누를 때** 하는 이유: 그 조립이 `submitExit` 을 담고 그것이 가드 ref 를 읽으므로,
   * render 중에 만들면 「render 중 ref 접근」이 된다(lint 가 그 자리를 든다).
   */
  function retryExit(): void {
    writeRetry({
      variables: exit.variables,
      reset: exit.reset,
      mutate: (sent) => submitExit(sent.caseId, sent.fromVersion, { kind: sent.kind, value: sent.value }),
    })();
  }

  /** 금액·과세가 **둘 다** 있어야 전이를 부른다 — 없으면 멈추고 무엇이 없는지 말한다. */
  function amountOrBlock(): { readonly amountWon: number; readonly vat: 'INCLUSIVE' | 'EXCLUSIVE' | 'UNKNOWN' } | null {
    // **닿지 못하는 금액이 적혀 있으면 금액을 바꾸는 걸음을 보내지 않는다**(codex r3 R2) — 보낼
    // 수 있는 어떤 수도 그 값과 다르고, 그 전송은 운영자가 고치려 하지 않은 금액을 바꾼다.
    if (savedAmountInexact) {
      setBlocked(SAVED_AMOUNT_INEXACT);
      return null;
    }
    const entered = parseWon(form.amount);
    if (entered.kind === 'not-a-number') {
      setBlocked('투찰 금액을 원 단위 정수로 적어 주세요.');
      return null;
    }
    if (entered.kind === 'not-exact') {
      setBlocked(ENTERED_AMOUNT_INEXACT);
      return null;
    }
    const amountWon = entered.value;
    if (form.vat === '') {
      setBlocked('과세 구분을 골라 주세요.');
      return null;
    }
    setBlocked(null);
    return { amountWon, vat: form.vat };
  }

  /**
   * 보낸 진술과 **그 요청의 이름**(codex r3 R3). 서버는 같은 이름의 둘째 요청을 적재하지 않고 첫
   * 결과를 그대로 내므로, 응답만 유실된 요청을 다시 보내도 평가 행과 알림함 항목이 두 번 적히지
   * 않는다(앞 판의 「상관 ID 증인」 기구는 이 키가 대신한다 — 그 기구는 복원을 읽을 수 없는
   * 자리에서 운영자에게 동의를 구해야 했고, 지금은 물을 것이 없다).
   *
   * 같은 서버 건수의 재시도는 같은 요청이고, 조회된 건수가 바뀌면 다른 요청이다. 성한 답을 받은 뒤의 **새 평가**는 이 자리가 아니라 새
   * 방문이다 — 「근거 다시 확인」은 되살린 자리에만 서고(`groundsCanBeReasked`), 그 방문의 ref 는
   * 비어 있어 새 이름을 짓는다. 그래서 이 ref 는 **모듈이 아니라 이 방문의 것**이어야 한다.
   */
  const sentRequest = useRef<{ readonly key: string; readonly declared: number } | null>(null);

  function requestKeyFor(declared: number): string {
    const sent = sentRequest.current;
    if (sent !== null && sent.declared === declared) {
      return sent.key;
    }
    // 전략 편집의 `commandId` 와 같은 처방이다.
    const key = crypto.randomUUID();
    sentRequest.current = { key, declared };
    return key;
  }

  function sendPriceRequest(): void {
    if (bidCase === undefined) {
      return;
    }
    const declared = suggestion.data;
    if (declared === undefined) {
      setActiveBidsBlocked(
        suggestion.isError
          ? '진행 중인 투찰 건수를 불러오지 못했습니다. 다시 불러온 뒤 확인해 주세요.'
          : '진행 중인 투찰 건수를 확인하는 중입니다. 잠시만 기다려 주세요.',
      );
      return;
    }
    setActiveBidsBlocked(null);
    askPrice.mutate({
      requestKey: requestKeyFor(declared),
      currentActiveBids: declared,
      fromVersion: bidCase.caseVersion,
    });
  }

  /**
   * 실패 얼굴의 「다시 시도」 — **보낸 그 진술을 그 이름으로** 다시 보낸다(codex r3 R3). 다른
   * 쓰기의 재시도와 같은 처방이고(`writeRetry`), 다른 점은 닿았는지 **묻지 않는다**는 것이다:
   * 같은 요청 키이므로 서버가 이미 적힌 요청이면 그 결과를 그대로 낸다.
   *
   * 재시도는 처음 보낸 건수와 키를 그대로 사용한다. 같은 키로 다른 인자를 보내면 서버가 거부한다.
   */
  function onPriceRetry(): void {
    const sent = askPrice.variables;
    if (sent === undefined) {
      return;
    }
    askPrice.mutate(sent);
  }

  function runPrimary(kind: NextActionKind, caseId: number, fromVersion: number): void {
    if (kind === 'REQUEST_PRICE') {
      sendPriceRequest();
      return;
    }
    if (kind === 'RESUME') {
      resume.mutate({ caseId, fromVersion });
      return;
    }
    const amount = amountOrBlock();
    if (amount === null) {
      return;
    }
    if (kind === 'DRAFT_BID') {
      // **초안 앞에만 확인이 선다**(§6.2 C 3). 「제출함」은 §6.2 C 5 가 「한 번으로 ④ 완료」로
      // 둔 자리라 같은 단계를 더하지 않는다 — 운영자는 이미 나라장터에서 제출을 끝내고 돌아온다.
      setConfirming({ amountWon: amount.amountWon, vat: amount.vat });
      return;
    }
    const drawNumbers = parseDrawNumbers(form.drawNumbers);
    if (drawNumbers === null) {
      setBlocked('추첨번호는 정수로 적어 주세요.');
      return;
    }
    makeRecord.mutate({
      caseId,
      ...amount,
      drawNumbers,
      memo: form.memo,
      at: readClock().toISOString(),
      fromVersion,
    });
  }

  /** 확인에 담긴 **그 진술**을 보낸다 — 보내는 순간 확인은 닫힌다. */
  function acceptConfirmed(caseId: number, fromVersion: number): void {
    if (confirming === null) {
      return;
    }
    setConfirming(null);
    makeDraft.mutate({
      caseId,
      amountWon: confirming.amountWon,
      vat: confirming.vat,
      at: readClock().toISOString(),
      fromVersion,
    });
  }

  // CR r2 L-6 — 마운트 시점의 `signedIn` 뿐 아니라 **읽기 401**(떠 있는 화면에서 세션이
  // 끝난 경우)도 같은 답이다. 그 재시도는 영원히 실패한다.
  // `??` 연쇄는 **첫 오류 하나**만 봤다(CR r3 L-2). 둘 가운데 하나라도 401 이면 그 답이다.
  if (
    signedIn === false ||
    // 둘째 읽기(뺀 건)의 401 도 같은 답이다(M18/18E 화면 걸음 D-35 · cr L-3) — 그 읽기만 만료되면
    // 앞 판은 **다시 시도 버튼이 달린 일시 장애 얼굴**을 냈고, 그 재시도는 영원히 실패한다.
    [notices.error, cases.error, restored.error, suggestion.error, removed.error].some(isUnauthorized)
  ) {
    return (
      <section data-testid="screen-worksheet" className="mx-auto max-w-3xl p-4">
        <SignedOutFace />
      </section>
    );
  }
  if (notices.isPending || cases.isPending) {
    return (
      <section data-testid="screen-worksheet" className="mx-auto max-w-3xl p-4">
        <Skeleton testId="worksheet-loading" />
      </section>
    );
  }
  if (notices.isError || cases.isError) {
    return (
      <section data-testid="screen-worksheet" className="mx-auto max-w-3xl p-4">
        <ErrorFace
          testId="worksheet-error"
          onRetry={() => {
            void notices.refetch();
            void cases.refetch();
          }}
        />
      </section>
    );
  }
  /**
   * 공고가 없을 때의 두 얼굴(담아 둔 것이 있다 · 찾지 못했다)은 **확정된 404 뒤**에만 선다
   * (codex r4 M3). 되살림 조회가 아직 도는 동안에는 「지워졌습니다」도 「찾지 못했습니다」도
   * 단정이고, 그 둘은 운영자가 할 일이 다르다. 건이 손에 있으면 기다릴 것이 없다 — 그 자체가
   * 담아 둔 것의 증거다.
   */
  if (notice === undefined && bidCase === undefined && price === null && restoredState.kind === 'reading') {
    return (
      <section data-testid="screen-worksheet" className="mx-auto max-w-3xl p-4">
        {/* 표지가 **앞 골격과 다르다** — 같은 표지면 짝 test 가 「공고·건 조회가 아직 도는 중」과
            이 자리를 가르지 못해, 가드를 걷는 변이가 초록이 된다(실측으로 확인했다). */}
        <Skeleton testId="worksheet-restore-loading" />
      </section>
    );
  }
  /**
   * **공고 행이 없어도 담아 둔 것은 남아 있다**(codex r1 H5).
   *
   * 실측 둘이 이 자리를 보증한다. ① `bid_case` 는 공고 키를 **사본**으로 들고 `notice` 로 가는
   * 외래키가 없다(V21) — 공고가 파기돼도 건은 목록에 남고 그 카드가 이 화면으로 온다.
   * ② 보존 기간은 표마다 다른 값이 아니라 **하나**이고(365일) `bid_case` 는 파기 제외(운영자
   * 장부)다 — 1년 넘은 건은 **모두** 이 자리를 지난다. 좁은 창이 아니다.
   *
   * 그런데도 앞 판은 「그 공고를 찾지 못했습니다」만 내고 멈췄다 — 서버에 남아 있는 평가와 초안을
   * 화면이 **없는 것처럼** 말한다. 얼린 평가는 공고 사실(상태·기초금액·하한)을 **자기 안에**
   * 들고 있으므로 공고 행 없이 그대로 선다.
   *
   * 공고를 쓰는 표면(머리·마감 카운트다운·나라장터 넘김·쓰기 걸음)은 **서지 않는다** — 없는
   * 사실을 지어내거나 할 수 없는 걸음을 약속하지 않는다.
   */
  if (notice === undefined && (bidCase !== undefined || price !== null || restoredState.kind !== 'absent')) {
    return (
      <section data-testid="screen-worksheet" className="mx-auto max-w-3xl p-4">
        <div className={`${cardClass()} flex flex-col gap-3`}>
          <div className="flex flex-wrap items-center gap-2">
            {/* 건이 없는 갈래에서는 배지가 **없다** — 상태를 지어내지 않는다(codex r2 R1). */}
            {bidCase === undefined ? null : <CaseStateBadge state={bidCase.state} testId="worksheet-case-state" />}
            <span data-testid="worksheet-number" className="text-xs text-ink-soft">
              공고번호 {noticeNumber} · 차수 {noticeRound}
            </span>
          </div>
          <p data-testid="worksheet-notice-gone" className="text-sm text-absent-ink">
            공고 정보가 없습니다 — 수집본에 이 번호·차수가 없습니다(보존 기간이 지나 지워졌거나
            수집된 적이 없습니다). 아래는 담아 둔 평가와 값입니다.
          </p>
          {/* 스냅샷을 **못 읽은 것**은 공고 행이 지워진 것과 다른 축이다(codex r3 신설 ①). */}
          {restoredState.kind === 'unreadable' ? <RestoreReadFailure onRetry={restoredState.retry} /> : null}
          <SavedBidView draft={draftState} record={recordState} />
        </div>
        {price === null ? null : (
          <>
            {/* **여정의 차례**(자격 → 투찰가)를 이 갈래에서도 지킨다. 앞 판은 자격 절을 아예
                내지 않아, 저장된 자격 근거가 **있는데** 화면이 그에 대해 아무 말도 하지 않았다
                (codex r2 R1 — 그 침묵이 「판정했고 통과」로 읽힌다). */}
            <div className="mt-4">
              <WorksheetQualification price={price} />
            </div>
            <div className={`${cardClass()} mt-4`}>
              <p data-testid="grounds-restored" className="mb-2 text-xs text-ink-soft">
                지난 평가를 다시 불러왔습니다 — 지금 값이 아닙니다.
              </p>
              <WorksheetGrounds price={price} />
            </div>
          </>
        )}
      </section>
    );
  }
  if (notice === undefined) {
    return (
      <section data-testid="screen-worksheet" className="mx-auto max-w-3xl p-4">
        <EmptyFace
          testId="worksheet-missing"
          display={{ label: '그 공고를 찾지 못했습니다', why: '수집된 공고 가운데 이 번호·차수가 없습니다', tone: 'absent' }}
          // 이유만 말하고 멈추지 않는다 — 여기서 할 수 있는 다음 걸음은 목록으로 돌아가는 것이다.
          action={
            <LinkButton to="/" testId="worksheet-missing-next">
              오늘의 공고로 가기
            </LinkButton>
          }
        />
      </section>
    );
  }

  /**
   * 쓰기 실패 얼굴 하나 — primary 버튼이 하나이므로 한 번에 하나의 쓰기만 돈다. 어느 전이가
   * 실패했는지는 **그 전이의 이름**으로 말한다(CR H-2).
   *
   * **얼굴은 그 행동이 사는 칸에 선다**(cr M-2). 배치를 두 칸으로 가르기 전에는 내려놓기와 그
   * 실패가 같은 카드 둘레에 붙어 있었다. 이제 내려놓기는 레일에 살고, 얼굴을 본문에 두면
   * 1280px 에서는 **반대쪽 칸**, 390px 에서는 몇 화면 위에 선다 — 그 얼굴 안의 「다시 시도」가
   * 내려놓기 가드를 지나는 **유일한 입구**라 값이 큰 자리다. 그래서 자리를 값으로 들고 다닌다.
   */
  const writeFailure = makeDraft.isError
    ? {
        where: 'body' as const,
        what: '투찰 예정 초안을 만들지',
        error: makeDraft.error,
        // **실제로 다시 보낸다**(CR r2 M-3) — 앞 판은 `reset()` 이라 얼굴만 사라졌고, 운영자는
        // 「다시 시도」를 누르고 메시지가 사라지는 것을 **성공으로 읽을 수 있었다**.
        retry: writeRetry(makeDraft),
      }
    : makeRecord.isError
      ? {
          where: 'body' as const,
          what: '투찰 기록을 기록하지',
          error: makeRecord.error,
          retry: writeRetry(makeRecord),
        }
      : resume.isError
        ? {
            where: 'body' as const,
            what: '다시 보기로 되돌리지',
            error: resume.error,
            retry: writeRetry(resume),
          }
        : addCase.isError
          ? {
              where: 'body' as const,
              what: '입찰함에 담지',
              error: addCase.error,
              // 담기는 **멱등**이라(서버가 이미 담긴 건을 돌려준다) 보낸 진술을 그대로 다시 보낸다.
              retry: () => addCase.mutate(),
            }
          : exit.isError
            ? {
                /* 어느 내려놓기였는지 **그 전이로** 말한다. 이 문면은 실패를 말하는 문장의
                   조각이라 표의 라벨(「나중에」·「건너뜀」)과 모양이 다르다 — 표를 여기 끼우면
                   「나중에를 하지 못했습니다」가 되어 한국어가 아니다. 다시 보내기는 다른 쓰기와
                   같은 버전 가드를 지난다: 그 사이 건이 움직였으면 보내지 않는다(내려놓기는
                   멱등이 아니다). */
                /* 내려놓기는 **레일에서 보낸다** — 그 결과도 레일에서 말한다(cr M-2). */
                where: 'rail' as const,
                what: `${exit.variables?.kind === 'SKIP' ? '건너뛰지' : '나중에 보기로 돌리지'}`,
                error: exit.error,
                /* 이 갈래의 다시 시도는 **가드를 지나는 입구**이고 그 입구가 가드 ref 를 읽는다.
                   그래서 이 객체에 담지 않고 **그리는 자리에서** 건다 — 담으면 이 객체 자체가
                   「render 중에 읽는 ref 값」이 되어 그 자리를 보는 lint 가 든다. */
                retry: null,
              }
            : null;

  const amount = amountDisplayOf(notice);
  /*
    마감은 **노드 둘이다** — 남은 시간(도장의 큰 글자)과 절대 시각(곁의 작은 글자). 둘 다
    `timeDisplay` 를 지난다(M9 D-1·D-2).

    앞 판의 주석은 「한 칸」·「같은 노드」라 적었고 리디자인이 그것을 둘로 가른 뒤에도 그 문장이
    남았다(M18/18R-2 · 사후 리뷰 M-31). 두 노드로 두는 것은 리디자인의 배치 결정이고 이 slice 가
    되돌리지 않는다 — 고치는 것은 **주석이 사실을 말하는 것**과, 절대 시각 노드가 제 라벨을 갖는
    것이다(묶음의 이름은 「투찰 마감까지」 하나라 보조기기가 「투찰 마감까지: 3시간 10분
    2099-01-03 09:00」으로 읽었다).
  */
  const deadline = instantDisplayOf(notice.deadlineAt);
  const remaining = remainingTimeDisplayOf(notice.deadlineAt, now);
  /**
   * 다음 확인 시점의 표기. **레일이 서는 전제는 「건이 있는가」다**(cr L-3) — 앞 판은 이 값의
   * null 여부로 레일을 가렸는데, 오늘 그 둘은 동치지만 뒤 라운드가 이 값을 「없으면 null」로
   * 바꾸는 순간 레일 **전체**(다음 확인 시점 · 타임라인 · 내려놓기 · 열린 폼)가 조용히 사라진다.
   */
  const checkpointDisplay = instantDisplayOf(bidCase?.nextCheckpointAt);
  const action = bidCase === undefined ? null : nextActionOf(bidCase.state, price !== null);
  /** 이 상태에서 열린 내려놓기 — **표에서 유도된다**(화면이 상태를 보고 고르지 않는다). */
  const exits = bidCase === undefined ? [] : exitsOf(bidCase.state);
  const enteredAmount = parseWon(form.amount);
  const amountWon = enteredAmount.kind === 'entered' ? enteredAmount.value : null;
  /**
   * **응답이 손에 없는 자리 셋이 드는 사유** — 한 표에서 온다(cr r1 HIGH). 응답이 손에 있으면
   * 셋 다 사유가 없다(그 자리에 **값**이 선다).
   */
  /**
   * **「없다」와 「모른다」가 갈린다**(cr r1 M-2). 복원 조회는 404 만 `null` 로 접고 그 밖은
   * 올린다 — 그 구별이 데이터에 있으므로 화면이 버리지 않는다. 버리면 복원 5xx 가 「아직
   * 확인하지 않았다」와 같은 얼굴이 되고, 운영자는 이미 있는 평가 위에 **쓰기**를 한 번 더 한다.
   */
  const priceView:
    | { readonly kind: 'present'; readonly price: BidPriceRequestResponse }
    | { readonly kind: 'absent'; readonly copy: PriceAbsenceCopy }
    | { readonly kind: 'unknown'; readonly copy: PriceAbsenceCopy } =
    price !== null
      ? { kind: 'present', price }
      : restored.isError
        ? { kind: 'unknown', copy: PRICE_RESTORE_FAILED }
        : // **답하기 전에는 부재가 아니다**(codex r4 M3) — 되살림 조회가 도는 동안의 사유는 따로다.
          restoredState.kind === 'reading'
          ? { kind: 'unknown', copy: PRICE_RESTORE_READING }
          : { kind: 'absent', copy: action === null ? PRICE_ABSENCE_SETTLED : PRICE_ABSENCE[action.kind] };
  const absence = priceView.kind === 'present' ? null : priceView.copy;
  const priceCardAbsence = absence === null ? null : absence.price;
  const marginAbsence = absence === null ? null : absence.floorMargin;
  /**
   * **초안을 되읽는다**(M17/17D ②) — 앞 판은 그 조회 표면이 없어 「초안 금액을 되읽지 못한다」를
   * 화면이 고지했고, 그 술어는 투찰가 응답의 부재(`price === null`)로 근사했다. 이제 초안 조회가
   * 실제로 서므로 **그 조회의 답**으로 센다: 다음 행동이 「제출함」인데 초안이 없다면 그것은
   * 되읽기 실패이거나 다른 경로로 담긴 건이고, 둘 다 운영자가 금액을 직접 적어야 한다.
   */
  /**
   * **되살림이 재평가 경로를 덮지 않는다**(codex r1 H6). 다음 행동 표는 `(상태, 값 보유)` 로
   * 읽고 이 slice 가 되살린 값도 「보유」로 접었다 — 그 접음의 대가로 되살아난 건에서 요청 걸음이
   * 사라졌다. 지난 평가는 **지난 시각의 건수·공고**로 계산된 것이라, 다시 묻는 길은 남아야 한다.
   *
   * 조건을 **표에서** 읽는다(상태 열거를 손으로 적지 않는다): 그 상태가 **값 없이는** 요청
   * 상태였는가. primary 는 그대로 표의 판단(초안)이고, 더하는 것은 명시적 재요청 하나다.
   */
  /**
   * **「평가한 판」과 「지금 판」이 다른가**(codex r1 H4). 공고는 같은 번호·차수에서 정정되고,
   * 얼린 평가는 그때의 공고 사실을 자기 안에 들고 있다. 그 둘이 어긋나면 운영자는 지난 판정을
   * **지금 공고에 대한 판정으로** 읽는다.
   *
   * 비교는 화면이 **이미 쥔 두 값**으로 한다 — 얼린 응답의 공고 상태·기초금액 ↔ 지금 공고의 같은
   * 두 칸(새 wire 칸을 만들지 않는다). 그래서 이 표지는 **그 두 축의 정정만** 본다: 마감·제목만
   * 바뀐 정정은 여기 걸리지 않는다(장부 쪽 식별은 행의 정책 version 짝이 든다).
   */
  const noticeChangedSinceEvaluation =
    price !== null &&
    groundsAreRestored &&
    notice !== undefined &&
    (price.noticeStatus !== notice.status || (price.baseAmountWon ?? null) !== (notice.baseAmountWon ?? null));
  const groundsCanBeReasked =
    bidCase !== undefined && groundsAreRestored && nextActionOf(bidCase.state, false)?.kind === 'REQUEST_PRICE';
  // **쓰기 전의 404 를 쓰기 뒤의 부재로 쓰지 않는다**(codex r2 R6) — 재조회가 떠 있는 동안은
  // `reading` 이라, 「초안을 만들었습니다」와 「담아 둔 초안이 없습니다」가 함께 설 수 없다.
  const draftAmountUnreadable = draftState.kind === 'absent' && action !== null && action.kind === 'RECORD_BID';
  const savedAmountRow = record.data ?? draft.data ?? null;
  // **이 화면이 그 수에 닿는가**로 센다(codex r3 R2). 계약에는 벽이 없고 벽은 브라우저의 안전
  // 정수다 — 그 밖의 값은 읽는 카드에서도 그리지 못하고(`savedAmountDisplayOf`) 폼에서도 고치지
  // 못한다. 두 자리가 **같은 술어**를 쓴다.
  const savedAmountInexact = savedAmountRow !== null && !isExactWon(savedAmountRow.amountWon);
  /**
   * 하한 대비 여유 — **투찰가 응답이 있어야** 하한율이 있다. 요청 전에는 자리 자체를 만들지
   * 않는다(없는 축을 「재지 못함」으로 그리면 화면이 묻지 않은 것에 답한다).
   */
  const margin: FloorMargin | null =
    price === null
      ? null
      : floorMarginOf({
          groundsState: price.floorRateGroundsState,
          rateFraction: price.publishedFloorRateFraction,
          baseAmountWon: price.baseAmountWon,
          baseAmountVatTreatment: price.baseAmountVatTreatment,
          baseAmountCurrency: price.baseAmountCurrency,
          bidAmountWon: amountWon,
          bidVatTreatment: form.vat,
        });


  /**
   * 기초금액의 **출처 꼴**(14A cr L-5). 앞 판은 `?? ''` 라 출처가 없을 때 `1,234,000 ()` 를
   * 그렸다 — 빈 괄호는 「괄호 안의 무언가를 못 읽었다」로 보이지만, 사실은 **적을 것이 없다**.
   */
  const amountText = !amount.present
    ? null
    : amount.provenance === null
      ? amount.amount
      : `${amount.amount} (${amount.provenance})`;
  /** 마감의 **절대 시각 쪽** — 남은 시간은 형제 노드가 든다(위 주석). */
  const deadlineText = deadline.kind === 'absent' ? null : deadline.text;
  /**
   * 발주기관 — **부재 판정을 글자 기준으로** 한다(cr M-1).
   *
   * `??` 만 두면 `''` 와 공백뿐인 값이 비켜 가 **조용한 빈칸**이 선다. 앞 판에서 이 값을 받던
   * `KeyValueRow` 는 그 꼴을 부재로 접었고(14A cr L-1 이 정확히 이 때문에 넣은 분기다), 머리를
   * 직접 그리면서 그 가드가 사라졌다 — 이 자리가 그것을 다시 세운다.
   *
   * **`PageHeader` 의 빈 자리 술어는 여기까지 보지 못한다**: 요약이 **요소**면 그 술어가 거짓을
   * 내고 빈 문단이 선다(그 컴포넌트가 자기 알려진 제한으로 적어 둔 구멍이고, 호출부가 닫는다).
   */
  const agency =
    [notice.demandAgencyName, notice.noticeAgencyName].find((one) => (one ?? '').trim() !== '') ?? null;
  /** 다음 행동 하나 — 자리는 아래 표가 정한다. */
  const primarySlot = action === null ? null : PRIMARY_SLOT[action.kind];
  const primaryNode =
    action === null || bidCase === undefined ? null : (
      <Button
        tone="emphasis"
        size="lg"
        testId="worksheet-primary"
        onClick={() => runPrimary(action.kind, bidCase.caseId, bidCase.caseVersion)}
        disabled={askPrice.isPending || makeDraft.isPending || makeRecord.isPending || resume.isPending}
      >
        {action.label}
      </Button>
    );

  /**
   * 머리 블록(와이어프레임 원천) — 상태 알약 · 공고번호 · 제목 · 발주기관, 그리고 오른쪽에
   * **마감 카운트다운**.
   *
   * 옛 「필드명 / 빈 칸」 격자를 걷었다. 남는 용어 줄은 **기초금액 하나**다 — 그 줄의 아래층
   * 문면이 보조기기와 손가락에 닿는 경로(13C r4 L-1 · 14A M13 잔여 ⓖ)가 거기 걸려 있고, 다른
   * 네 줄의 사실은 알약 · 제목 곁 · 카운트다운 카드 · 레일이 각자 더 가까운 자리에서 말한다.
   *
   * **「방식」 칸은 만들지 않는다**(팀장 판정 ②): `NoticeSummary` 에 낙찰 방식을 내는 칸이 없다.
   * 서버가 가진 적 없는 칸을 부재 값으로 그리면 「이번 답에 빠졌다」로 읽힌다 — 그 사실은
   * §12.3 의 **데이터로 막힘** 행이 말한다.
   */
  const head = (
    <header className={`${cardClass()} flex flex-col gap-3`}>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="flex min-w-0 flex-1 flex-col gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <StateBadge display={noticeStatusDisplayOf(notice.status)} testId="worksheet-notice-status" />
            {/* **뺀 건의 얼굴은 사유를 한 번만 말한다**(계약 D-24) — 그 얼굴이 같은 문장을 「다시
                담기」 곁에 보이게 세우므로 배지는 그 아래층을 들지 않는다. 그 밖의 상태에서는
                보이게 세우는 줄이 없어 배지가 그 사실을 말하는 **유일한** 자리다. */}
            {bidCase === undefined ? null : (
              <CaseStateBadge state={bidCase.state} testId="worksheet-case-state" whyShownElsewhere={wasRemoved} />
            )}
            <span data-testid="worksheet-number" className="text-xs text-ink-soft">
              공고번호 {notice.noticeNumber} · 차수 {notice.noticeRound}
            </span>
          </div>
          {/* 새 차수는 **담은 건이 있을 때만** 선다 — 그 값은 건 응답에 실린다(M19/19C). 취소
              배지는 이 화면이 공고에서 바로 읽어 이미 서 있다. */}
          {higherRound === null ? null : (
            <NoticeRoundSignal
              round={higherRound}
              noticeNumber={notice.noticeNumber}
              testIdPrefix="worksheet-higher-round"
            />
          )}
          <PageHeader
            testId="worksheet"
            title={notice.title ?? notice.noticeNumber}
            summary={
              <span data-testid="worksheet-agency">
                {agency === null ? <AbsentValue reason="notSent" /> : agency}
              </span>
            }
          />
          <dl className="flex flex-wrap items-start gap-x-8 gap-y-2">
            <KeyValueRow
              label="기초금액"
              testId="worksheet-amount"
              hint={BASE_AMOUNT_TERM_HINT}
              value={amountText}
            absence="notSent"
            />
          </dl>
        </div>
        {/* **마감 카운트다운은 두 단 밖이다** — 와이어프레임이 그것을 머리 행의 오른쪽에 둔다.
            좁은 화면에서는 머리 아래로 내려온다(줄바꿈 하나, 뒤집지 않는다). */}
        {/* 라벨과 값을 **프로그램적으로** 묶는다(cr L-2 · N-1). 앞 판은 `dt`/`dd` 였고 그 뒤
            판은 값 `<span>` 에 `aria-labelledby` 를 걸었는데, **역할 없는 일반 요소에는 그
            속성이 이름을 세우지 못한다**(이름 계산은 역할을 가진 자리에서만 선다). 카드를
            `group` 으로 두고 그 자리에 이름을 건다 — `dl` 로 되돌리면 머리의 용어 줄이 둘이
            되어 격자 하나 규율과 부딪힌다. */}
        <div
          role="group"
          aria-labelledby={deadlineLabelId}
          className="bv-count flex w-full items-center justify-between gap-4 md:w-auto md:shrink-0"
        >
          <div>
            {/* 글자색은 **그 면의 어조 짝**이다(M18/18R-1) — 앞 판은 옅은 경고 면 위의 강조색이라
                12px 에서 4.31:1 이었다. 수 쪽은 스타일시트가 같은 처분을 든다. */}
            <span id={deadlineLabelId} className="text-xs font-bold text-bad-ink">
              투찰 마감까지
            </span>
            {/* 문면은 **표시층이 고른다**(M18/18R-1) — 앞 판은 「보내지 않음」과 「읽지 못함」을
                한 `null` 로 받아 둘 다 「아직 입력 전」이라 적었고, 바로 옆 칸은 같은 입력에서
                「알 수 없음」을 내고 있었다(한 카드의 두 칸이 서로 다른 사실을 말했다). 공고
                마감은 운영자가 적는 값이 아니므로 그 부재 어휘가 애초에 이 자리의 것이 아니다. */}
            <span data-testid="worksheet-deadline" className="n mt-1 block font-numeric">
              {remaining.text}
            </span>
          </div>
          {/*
            **절대 시각에 제 라벨을 준다**(M18/18R-2 · 계약 D-8 · 사후 리뷰 M-31). 이 묶음의 이름은
            「투찰 마감까지」 하나이고 그 안에 남은 시간과 절대 시각이 함께 든다 — 라벨이 없으면
            보조기기가 둘을 이어 읽어 **절대 시각이 남은 시간의 일부**로 들린다.
          */}
          <span data-testid="worksheet-deadline-at" className="text-right text-11 text-ink-soft">
            <span className="sr-only">{DEADLINE_AT_LABEL} </span>
            {deadlineText === null ? <AbsentValue reason="notSent" /> : deadlineText}
          </span>
        </div>
      </div>
      {wasRemoved ? (
        /*
          **뺀 건의 자리**(M18/18E 화면 걸음 D-11). 앞 판은 이 건을 아예 보지 못해 「아직 입찰함에
          없습니다」라고 말했다 — 담은 적이 있으니 거짓이다. 사유는 **표시 사전의 그 문장**이고
          (상태 배지는 머리에 이미 선다) 조작은 **「다시 담기」 하나**다: 투찰로 가는 길을 세우지
          않는다(그 상태의 「다음 행동」과 「카드의 행동」이 둘 다 없음이고 내려놓기도 열리지 않는다).

          그 버튼이 부르는 것은 **담기의 그 문**이다(D-4 — 새 조작을 만들지 않는다). 위 담기와 같은
          mutation 이고, 답만 응답의 상태로 갈린다.
        */
        <div className="flex flex-col gap-2">
          <p data-testid="worksheet-removed-note" className="text-xs text-ink-soft">
            {BID_CASE_STATE_DISPLAY.REMOVED_FROM_BID_BOX.why}
          </p>
          <div>
            <Button
              tone="primary"
              size="lg"
              testId="worksheet-restore-case"
              onClick={() => addCase.mutate()}
              disabled={addCase.isPending}
            >
              {RESTORE_TO_BID_BOX_LABEL}
            </Button>
          </div>
        </div>
      ) : bidCase === undefined ? (
        /* **다음 걸음을 그 자리에 둔다**(계약 받는 항목 7) — 앞 판은 다른 화면으로 돌려보냈다.

           **「없다」고 단정하려면 둘째 읽기가 끝나야 한다**(D-11): 뺀 건은 기본 읽기에 없으므로,
           그 읽기가 실패한 채로 이 문장을 그리면 뺀 건에 「아직 없다」고 말하게 된다. 그래서 그
           자리에는 **읽지 못했다는 얼굴**을 세운다(이 화면이 이미 쓰는 그 얼굴이다). */
        removed.isError ? (
          <ErrorFace testId="worksheet-removed-error" onRetry={() => void removed.refetch()} />
        ) : removed.isFetching ? (
          /* **돌고 있는 동안에는 단정하지 않는다**(M18/18E 화면 걸음 D-35 · D-38). 그 읽기가 도는
             동안 「아직 없다」를 그리면 뺀 건에 거짓이 서고(워크시트에서 빼는 순간마다 생기는
             창이다) 그 자리에서 담으면 되살림인데 알림은 새로 담은 것처럼 말한다.

             술어는 **「돌고 있는가」 하나**다. 앞 판은 `isPending` 과 and 로 묶어 사실상 **첫
             적재**만 받았다 — 캐시에 앞서 받은 빈 결과가 있으면 `status` 가 `'success'` 로 남아
             재조회 중에는 거짓이고, 한 방문 안에서 담았다 빼면 바로 그 갈래다. 질의가 꺼져
             있으면 `'idle'` 이라 거짓이므로 「영원한 적재 얼굴」은 그 한 조건이 이미 막는다.

             **이미 읽힌 뺀 건을 덮지 않는다**: 그 건의 가지가 이 분기보다 앞이다. */
          <Skeleton testId="worksheet-removed-loading" />
        ) : (
          <div className="flex flex-col gap-2">
            <p className="text-xs text-ink-soft">
              이 공고는 아직 입찰함에 없습니다 — 담으면 {GROUNDS_CHECK_VERB_STEM}하고 투찰을 기록할 수 있습니다.
            </p>
            <div>
              <Button
                tone="primary"
                size="lg"
                testId="worksheet-add-case"
                onClick={() => addCase.mutate()}
                disabled={addCase.isPending}
              >
                입찰함에 담기
              </Button>
            </div>
          </div>
        )
      ) : action === null ? (
        /* **개발 어휘를 쓰지 않는다**(v L-3). 그리고 「끝났다」로도 적지 않는다 — 이 자리의
           상태 집합에는 개찰 대기처럼 **끝나지 않은** 건이 들어 있고, 그 건에 「끝났다」는
           거짓이다. 참인 것은 「이 화면에서 지금 할 걸음이 없다」까지다. */
        <p className="text-xs text-ink-soft">이 화면에서 지금 할 걸음이 없습니다.</p>
      ) : primarySlot === 'head' ? (
        <div>{primaryNode}</div>
      ) : null}
    </header>
  );

  /**
   * 본문 — **여정의 차례**다(계약 C 행): 참가 자격 → 투찰가 → 나라장터 넘김 → 투찰 기록.
   * 앞 판은 근거 다섯 절이 통째로 앞에 서고 금액 입력이 맨 아래였다.
   */
  const body = (
    <>
      {writeFailure === null || writeFailure.where !== 'body' ? null : (
        <WriteFailureFace what={writeFailure.what} error={writeFailure.error} onRetry={writeFailure.retry} />
      )}
      {/*
        **읽는 표면은 건을 전제하지 않는다**(codex r2 R1). 스냅샷은 **그때의 기록**이고 지금 건이
        입찰함에 있는지와 무관한 사실이다 — 앞 판은 이 가드가 자격·판정 카드까지 걷어, 평가만 하고
        건을 담지 않은 공고에서 저장된 근거가 **없는 것처럼** 보였다. 건이 필요한 것은 **쓰는
        걸음**(선언·초안·기록·넘김)이고 그 자리들은 `action`(건에서 유도된다)이 각자 가드한다.
      */}
      {bidCase === undefined && price === null && restoredState.kind === 'absent' ? null : (
        <>
          {/* **빈 자리는 사유를 든다**(v H-1 · cr D14) — 앞 판은 응답이 없으면 이 카드를
              통째로 걷어, 자격에 대해 **아무 말도 하지 않았다**. 그 침묵이 「판정했고 통과」로
              읽힌다(화면 자신의 「빈 자리 + 사유」 규율과도 어긋난다). */}
          {/* **사유를 표에서 받는다** — 「응답이 없다」와 「사유가 있다」가 한 값이라, 사유 없이
              이 자리를 그리는 길이 타입에 남아 있지 않다(앞 판은 둘이 따로였다). */}
          {priceView.kind === 'present' ? (
            <WorksheetQualification price={priceView.price} />
          ) : (
            <section data-testid="qualification-absent" className={cardClass()}>
              <h3 className="text-sm font-semibold">자격</h3>
              {/* 사유를 **자기 표지**로 집는다 — 카드 전체를 읽으면 제목 글자가 섞여, 문면을
                  축어로 못박는 단언이 제목까지 함께 잠근다. */}
              <p data-testid="qualification-absent-why" className="mt-1 text-xs text-absent-ink">
                {priceView.copy.qualification}
              </p>
            </section>
          )}
          <section data-testid="worksheet-price-card" className={cardClass()}>
            <h3 className="text-sm font-semibold">투찰가</h3>
            {/* **읽기 실패는 자기 자리에서 말하고 자기 재시도를 든다**(cr r1 M-2). 화면 전체를
                오류 얼굴로 바꾸지 않는다 — 공고와 건은 읽혔고 나머지 걸음은 그대로 선다. */}
            {restoredState.kind === 'unreadable' ? <RestoreReadFailure onRetry={restoredState.retry} /> : null}
            {/* 아직 답하지 않은 자리도 **말한다** — 침묵은 「없다」로 읽힌다(codex r3 신설 ①). */}
            {restoredState.kind === 'reading' && price === null ? (
              <p data-testid="restore-loading" className="mt-1 text-xs text-ink-soft">
                지난 평가를 불러오는 중입니다.
              </p>
            ) : null}
            {/* 서버 건수가 확인되기 전에는 평가를 요청하지 않는다. */}
            {(action !== null && action.kind === 'REQUEST_PRICE') || groundsCanBeReasked ? (
              <ActiveBidsDeclaration
                blocked={activeBidsBlocked}
                suggested={suggestion.data ?? null}
                failed={suggestion.isError}
                onRetry={() => void suggestion.refetch()}
              />
            ) : null}
            {/* 되살린 자리의 **명시적** 재요청 — 아무것도 자동으로 보내지 않는다(codex r1 H6). */}
            {groundsCanBeReasked ? (
              <div className="mt-2">
                <Button
                  tone="secondary"
                  testId="grounds-reask"
                  onClick={sendPriceRequest}
                  disabled={askPrice.isPending}
                >
                  지금 건수로 다시 확인
                </Button>
              </div>
            ) : null}
            {askPrice.isPending ? <Skeleton testId="price-loading" rows={2} /> : null}
            {priceFailure === null ? null : (
              <WriteFailureFace what={priceFailure.what} error={priceFailure.error} onRetry={priceFailure.retry} />
            )}
            {price === null ? null : (
              <div className="mt-3">
                {/* **저장되지 않은 평가는 그 사실을 말한다**(codex r1 H7). 적재 실패에도 이 응답은
                    200 이고(R-3 — 평가를 되돌리지 않는다) 사유는 응답의 두 칸에 실린다. 그 두
                    칸을 읽지 않으면 운영자는 정상 판정을 보고 초안까지 담은 뒤 다음 방문에서
                    이 평가가 사라진 것을 본다. 판정 자체는 **계속 보인다** — 평가는 일어났다. */}
                {price.snapshotRecordState === 'NOT_RECORDED' ? (
                  <p data-testid="snapshot-not-recorded" className="mb-2 text-xs text-absent-ink">
                    이번 평가는 저장되지 않았습니다 — 판정은 아래 그대로이고, 다시 들어오면 복원되지
                    않습니다.
                  </p>
                ) : null}
                {groundsAreRestored ? (
                  <p data-testid="grounds-restored" className="mb-2 text-xs text-ink-soft">
                    지난 평가를 다시 불러왔습니다 — 지금 값이 아닙니다.
                  </p>
                ) : null}
                {noticeChangedSinceEvaluation ? (
                  <p data-testid="grounds-notice-changed" className="mb-2 text-xs text-absent-ink">
                    그 뒤 공고의 상태나 기초금액이 바뀌었습니다 — 아래 근거는 바뀌기 전의 값입니다.
                  </p>
                ) : null}
                <WorksheetGrounds price={price} />
              </div>
            )}
            {/* 응답을 **다시 받을 수 없는** 자리의 사유(v H-1). 종단에서는 근거 절도 입력도
                없으므로, 이것이 없으면 이 카드에 제목만 남는다. */}
            {priceCardAbsence === null ? null : (
              <p data-testid="price-card-absent" className="mt-1 text-xs text-absent-ink">
                {priceCardAbsence}
              </p>
            )}
            {/*
              **입력 묶음과 그 한 문장은 다음 전이가 있을 때만 선다**(cr D6 · §12.3 (aa) ⓖ).
              머리가 「할 걸음이 없다」고 말하는 바로 아래에서 「초안과 기록이 같은 입력을
              씁니다」와 입력 넷이 서면 — 누를 자리가 하나도 없는데 — 운영자가 금액을 적고 보낼
              자리를 찾는다. **거짓 약속은 그 입력보다 거기 남은 문장이다**(cr N-4).

              조건은 **다음 전이의 표**에서 온다(넘김·기록 카드와 같은 가드다). 근거 절
              (3안 · 판정 · 고지)은 **읽는 표면**이라 이 가드 밖에 남는다.
            */}
            {/* **끝난 자리에서도 담긴 값은 보인다**(codex r1 H1) — 입력은 걷고 읽는 얼굴을 세운다. */}
            {action !== null ? null : <SavedBidView draft={draftState} record={recordState} />}
            {action === null ? null : (
              <>
                {/* v L-1 — 이 문장은 **API 상태에서만** 나온다. 앞 판은 요청 전에도 늘 떠 있어
                    「아직 산출 안 함」을 화면이 추론해 말하는 꼴이었다(D-7E-4). */}
                {price !== null && price.bidPriceMenuState === 'NOT_COMPUTED' ? (
                  <p data-testid="amount-self-entry-note" className="mt-3 text-xs text-ink-soft">
                    투찰가 3안이 아직 산출되지 않아 금액은 직접 적습니다(위 근거의 상태 그대로).
                  </p>
                ) : null}
                <p className="mt-1 text-xs text-ink-soft">초안과 기록이 같은 입력을 씁니다.</p>
                {/* 되읽었는데 초안이 없다 — 그 사실이 **빈 입력 곁**에서 말한다. */}
                {savedAmountInexact ? (
                  <p data-testid="saved-amount-inexact" className="mt-1 text-xs text-bad-ink">
                    {SAVED_AMOUNT_INEXACT}
                  </p>
                ) : null}
                {draftAmountUnreadable ? (
                  <p data-testid="draft-amount-not-readable" className="mt-1 text-xs text-absent-ink">
                    {DRAFT_AMOUNT_NOT_FOUND}
                  </p>
                ) : null}
                {/* 못 읽은 것은 **못 읽었다고** 말하고 자기 재시도를 든다(codex r1 H8). */}
                {savedFormUnreadable ? (
                  <p
                    data-testid="saved-form-unreadable"
                    className="mt-1 flex flex-wrap items-center gap-2 text-xs text-absent-ink"
                  >
                    담아 둔 값을 불러오지 못했습니다 — 아래 칸은 비어 있을 수 있습니다.
                    <Button
                      tone="secondary"
                      testId="saved-form-retry"
                      onClick={() => {
                        void draft.refetch();
                        void record.refetch();
                      }}
                    >
                      다시 불러오기
                    </Button>
                  </p>
                ) : null}
                <div className="mt-3">
                  <BidAmountFields form={form} onChange={changeForm} blocked={blocked} />
                </div>
              </>
            )}
            {/* **보내기 전 확인**(§6.2 C 3) — 보낼 금액을 숫자와 한글로 함께 보인다. 확인에 담긴
                값이 그대로 가고, 입력이 바뀌면 닫힌다. */}
            {/* **그 상태에서만 선다**(cr L-7). 확인을 열어 둔 사이 건이 움직이면 그 확인은 이미
                다른 상태의 것이고, 그대로 보내면 서버가 409 로 막는다 — 운영자에게는 「확인했는데
                실패했다」로 보인다. 다음 행동이 초안이 아니면 패널 자체를 그리지 않는다. */}
            {confirming === null || action?.kind !== 'DRAFT_BID' || bidCase === undefined ? null : (
              <div
                data-testid="bid-confirm"
                role="group"
                aria-labelledby={confirmTitleId}
                className="mt-3 rounded-md border border-line p-3"
              >
                <p id={confirmTitleId} className="text-sm font-medium">
                  이 금액으로 투찰하시겠습니까?
                </p>
                <p className="mt-2 font-numeric text-base">{confirming.amountWon.toLocaleString('ko-KR')}</p>
                {koreanAmountTextOf(confirming.amountWon) === null ? null : (
                  <p className="mt-1 text-xs text-ink-soft">{koreanAmountTextOf(confirming.amountWon)}</p>
                )}
                <p className="mt-2 text-xs text-ink-soft">
                  이 수로 투찰 예정 초안을 남깁니다. 나라장터 제출은 직접 해 주세요.
                </p>
                <div className="mt-3 flex flex-wrap gap-2">
                  <Button
                    tone="primary"
                    testId="bid-confirm-accept"
                    onClick={() => acceptConfirmed(bidCase.caseId, bidCase.caseVersion)}
                    disabled={makeDraft.isPending}
                  >
                    이 금액으로 초안 만들기
                  </Button>
                  <Button testId="bid-confirm-cancel" onClick={() => setConfirming(null)}>
                    취소
                  </Button>
                </div>
              </div>
            )}
            {/*
              근거 확인·「이 금액으로 진행」 — 와이어프레임이 그 버튼을 투찰가 카드의
              **마지막 줄**에 둔다.

              **두 종류가 같은 자리를 쓴다.** 종류마다 자리를 나누면 상태가 바뀔 때 React 가
              버튼을 떼었다 다시 붙이고, 그 사이에 잡아 둔 노드를 누르면 **아무 일도 일어나지
              않는다**(이 라운드의 실측 — 13C 의 확인 단계 test 여섯이 그렇게 붉었다). 자리를
              하나로 두면 노드가 살아 있으므로 그 함정이 없다.
            */}
            {primarySlot === 'price' ? <div className="mt-3">{primaryNode}</div> : null}
          </section>
          {/* **앞으로 갈 걸음은 종단에서 그리지 않는다**(cr L-1 · N-2). 이미 낙찰·유찰·
              건너뜀인 건에 「나라장터에서 투찰하기」와 「투찰했습니까?」는 둘 다 거짓 안내다 —
              하나만 걷으면 남은 하나가 같은 거짓말을 계속한다. 조건은 **다음 전이의 표에서
              유도한다**: 그 표가 종단에서 `null` 을 내므로 종단 집합을 화면이 한 벌 더 적지
              않고, 상태가 늘어도 이 자리가 따라온다. */}
          {action === null ? null : (
            <>
          <KonepsHandoff
            link={noticeLinkOf(notice)}
            entered={enteredAmount}
            margin={margin}
            marginAbsence={marginAbsence}
          />
          <section data-testid="worksheet-record-card" className={cardClass()}>
            <h3 className="text-sm font-semibold">투찰했습니까? 기록을 확인해 주세요</h3>
            <p className="mt-1 text-xs text-ink-soft">
              나라장터에서 제출한 뒤 이 자리에서 기록합니다 — 금액 · 과세 구분 · 추첨번호는 위에 적은 값을 그대로
              보냅니다.
            </p>
            {primarySlot === 'record' ? <div className="mt-3">{primaryNode}</div> : null}
          </section>
            </>
          )}
        </>
      )}
    </>
  );

  /**
   * 레일(와이어프레임의 300px 칸) — 다음 확인 시점 · 타임라인 · 내려놓기.
   *
   * **내려놓기가 레일의 맨 아래다**: 본문의 「다음 행동 하나」와 섞으면 이 상태에서 행동이
   * 셋이 되고 무엇이 다음 걸음인지 화면이 말하지 못한다(§6.5). 열린 집합은 표가 정하고, 폼은
   * 13D 의 것 하나다 — 입력 꼴 · 빈 값 가드 · 확인 한 단이 두 화면에서 같다.
   */
  const rail =
    bidCase === undefined ? null : (
      <>
        <section className={cardClass()}>
          <h3 className="text-sm font-semibold">다음 확인 시점</h3>
          <p data-testid="worksheet-checkpoint" className="mt-2 flex flex-wrap items-center gap-2 text-sm">
            <StateBadge display={displayOrUnknown(NEXT_CHECKPOINT_DISPLAY, bidCase.nextCheckpointKind)} />
            {/* 시점이 없으면 **자리도 없다** — 옆 배지가 「없음」을 말하므로 같은 사실을
                두 번 적지 않는다(M9 D-1 의 없음 표지는 배지가 없는 자리의 일이다). */}
            {checkpointDisplay.kind === 'absent' ? null : (
              <InstantText display={checkpointDisplay} className="text-xs" />
            )}
            {bidCase.overdue ? <span className="text-xs text-bad-ink">지난 일정</span> : null}
          </p>
        </section>
        {timeline.data === undefined ? null : <WorksheetTimeline entries={timeline.data} />}
        {/* **레일에서 보낸 것의 결과는 레일에서 말한다**(cr M-2) — 그 얼굴 안의 「다시 시도」가
            내려놓기 가드를 지나는 유일한 입구라, 버튼 바로 위가 그 자리다. */}
        {writeFailure === null || writeFailure.where !== 'rail' ? null : (
          <WriteFailureFace what={writeFailure.what} error={writeFailure.error} onRetry={retryExit} />
        )}
        {exits.length === 0 ? null : (
          /*
            **되돌림을 누르기 전에 말한다**(M18/18B D-3′). 앞 판에서 이 사실이 선 자리는 보내기
            전 확인뿐이었고, 그것은 「건너뜀」 폼을 열고 사유를 적고 보내기를 **한 번 누른 뒤**다.

            문면은 **열린 내려놓기에서 유도한다** — 투찰 예정에서는 「건너뜀」만 열리므로, 둘을
            견주는 한 줄을 두면 화면에 없는 버튼을 말한다. 화면이 상태를 보고 글자를 고르지
            않는다(표시층의 그 함수가 고른다).
          */
          <div className="flex flex-col gap-2">
            {/*
              **한 문장이 한 줄이다**(M18/18E 화면 걸음 D-13). 앞 판은 토막을 가운뎃점으로 이었고,
              종류가 셋이 되면서 좁은 폭에서 세 문장이 한 덩어리로 읽힌다. 표지는 그대로 한 자리에
              두고(그 id 로 집는 증인이 있다) 문장마다 제 줄로 그린다.
            */}
            <div data-testid="worksheet-exit-reversibility" className="flex flex-col gap-1 text-xs text-ink-soft">
              {exitReversibilityOf(bidCase.state).map((line) => (
                /* 줄마다 **제 조작의 id** 를 든다(M18/18E 화면 걸음 D-39) — 아래 버튼이 그것을
                   설명으로 가리킨다. 차례로 짝을 맞추지 않는다(표시층이 종류를 함께 낸다). */
                <p key={line.kind} id={exitWhyId(line.kind)}>
                  {line.text}
                </p>
              ))}
            </div>
            <div className="flex flex-wrap gap-2">
              {exits.map((one) => (
                <Button
                  key={one.kind}
                  testId={EXIT_TEST_ID[one.kind]}
                  /* **잃는 것을 그 조작의 설명으로**(D-39): 곁줄이 눈과 연속 낭독에는 차례로
                     들어오지만, 컨트롤 단위로 옮겨 다니면 버튼 이름만 들린다. */
                  describedBy={exitWhyId(one.kind)}
                  /*
                    **입력이 없는 내려놓기는 폼을 열지 않는다**(M18/18E 화면 걸음 D-14) — 카드의
                    같은 줄과 **같은 판정**을 쓴다. 앞 판의 둘은 둘 다 입력을 받아(시각 · 사유) 이
                    줄이 늘 폼을 열었고, 입력 없는 종류가 생기자 **눌러도 아무 일이 없었다**(여정이
                    그 자리를 잡았다 — 요청이 한 번도 나가지 않았다).
                  */
                  onClick={() =>
                    opensForm(one.kind)
                      ? setExiting(one)
                      : submitExit(bidCase.caseId, bidCase.caseVersion, { kind: one.kind, value: 'instant' })
                  }
                  disabled={exit.isPending || resume.isPending}
                >
                  {one.label}
                </Button>
              ))}
            </div>
          </div>
        )}
        {exiting === null ? null : (
          /* **폼의 정체를 행동에 묶는다**(13D cr HIGH): `key` 가 없으면 「닫지 않고 다른 것을
             연다」가 앞 폼의 값과 확인 상태를 그대로 물려받고, 그 입력이 되돌릴 수 없는 전이에
             실려 나간다. */
          <ActionForm
            key={exiting.kind}
            action={exiting}
            formId={exitFormId}
            pending={exit.isPending}
            onCancel={() => setExiting(null)}
            onSend={(payload) => submitExit(bidCase.caseId, bidCase.caseVersion, payload)}
          />
        )}
      </>
    );

  return (
    <section data-testid="screen-worksheet" className="mx-auto flex max-w-5xl flex-col gap-4 p-4">
      {head}
      {/* **공고 요약은 머리 바로 아래 · 판단 카드들 위**다(계약 D-12 ⓑ) — 판단 재료가 판단보다
          먼저 온다. 머리의 용어 격자에 끼우지 않는 까닭은 그 블록의 주석이 든다(격자 하나 규율). */}
      <WorksheetNoticeSummary notice={notice} />
      {/* **레일에 담을 것이 없으면 두 단을 쓰지 않는다**(`TwoColumn` 의 규율): 빈 레일은 배치
          게이트가 「표지는 있는데 잴 것이 없는」 자리로 보게 되는 입구다. */}
      {rail === null ? <div className="flex flex-col gap-4">{body}</div> : <TwoColumn body={body} rail={rail} />}

      <ToastHost toast={toast} onDismiss={dismiss} />
    </section>
  );
}
