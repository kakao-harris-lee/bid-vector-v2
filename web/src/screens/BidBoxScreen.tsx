import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router';

import {
  addBidCase,
  awaitOpening,
  deferCase,
  enterQualificationReview,
  listBidCases,
  readMyBidResults,
  recordOpening,
  recordOutcome,
  removeCaseFromBidBox,
  resumeCase,
  skipCase,
  type BidCase,
} from '../api/queries';
import { AbsentValue } from '../components/AbsentValue';
import { Button, LinkButton } from '../components/Button';
import { Card } from '../components/Card';
import { PageHeader } from '../components/PageHeader';
import { EmptyFace, ErrorFace, Skeleton } from '../components/ScreenFaces';
import { StatusPill } from '../components/StatusPill';
import { ToastHost, useToast } from '../components/Toast';
import { TwoColumn } from '../components/TwoColumn';
import { isUnauthorized, SignedOutFace, WriteFailureFace } from '../components/WriteFailure';
import { bidCasesQueryKey, MY_BID_RESULTS_QUERY_KEY } from '../api/queryKeys';
import {
  ALL_SELECTION,
  BID_BOX_SELECTIONS,
  checkpointRowsOf,
  isBidBoxSelection,
  REMOVED_FROM_BID_BOX_TEXT,
  RESTORE_TO_BID_BOX_LABEL,
  addedNoticeTextOf,
  selectionShows,
  stateMeaningsOf,
  tabOf,
  type BidBoxSelection,
} from '../display/bidBoxDisplay';
import { submittedAmountTextById } from '../display/myBidResultDisplay';
import { instantDisplayOf, localInputToIso } from '../display/timeDisplay';
import { useSessionCsrf } from '../session/useSessionCsrf';

import { BidBoxCard, type ActionPayload } from './BidBoxCard';
import { FreshnessLine } from './FreshnessLine';
import { OnboardingBanner } from './OnboardingBanner';
import { InstantText } from './InstantText';

/**
 * 처음 보이는 종류는 **실투찰**이다. 페이퍼(가상)는 **따로 보기**이고 같은 목록에 섞이지
 * 않는다(§6.1 · SET-03) — 계약이 `kind` 를 필수로 받고 두 종류를 한 응답에 내지 않으므로
 * 그 「따로」가 서버 변경 0 으로 선다.
 */
const DEFAULT_BID_KIND: BidCase['bidKind'] = 'REAL';

/** 탭 ↔ 패널을 묶는 id 둘. 한 화면에 하나뿐이라 고정 문자열로 둔다. */
const PANEL_ID = 'bid-box-panel';

function tabId(id: BidBoxSelection): string {
  return `bid-box-tab-${id}`;
}

/**
 * 종류를 바꾸는 버튼의 문면 — **지금 무엇을 보는지**가 아니라 **누르면 어디로 가는지**를 적는다
 * (버튼은 행동이다). 표로 두는 까닭은 종류가 둘뿐이어도 분기 두 줄이 문면과 목적지를 따로
 * 들기 때문이다 — 표면 한 자리에서 둘이 같이 움직인다.
 */
const KIND_SWITCH = {
  REAL: { to: 'PAPER', label: '페이퍼(가상) 따로 보기' },
  PAPER: { to: 'REAL', label: '실투찰로 돌아가기' },
} as const satisfies Record<BidCase['bidKind'], { readonly to: BidCase['bidKind']; readonly label: string }>;

/**
 * 페이퍼를 보는 동안의 **공시** — 이것이 없으면 목록이 빌 때 「건이 없다」와 「다른 종류를 보고
 * 있다」가 같은 얼굴이 된다.
 */
const PAPER_NOTE = '페이퍼(가상) 건만 보고 있습니다 — 실측과 섞지 않습니다.';

/**
 * 「전체」의 수가 탐색의 배지와 **다른 까닭**을 한 줄로 말한다(팀장 판정 2026-11-20).
 * 배지는 지금 들여다볼 건을 세고 이 탭은 전부를 센다 — 두 수가 다른 것이 정상이다.
 *
 * **자리를 가리키지 않는다**(v L-4). 앞 판은 「왼쪽 배지」였고 이 문장이 서는 자리는
 * `md:hidden`, 곧 **390px 전용**이다 — 그 폭에서 배지는 왼쪽이 아니라 **하단 탭**에 있다.
 * 폭에 따라 참·거짓이 바뀌는 안내는 가장 좁은 폭에서 거짓이었다. 신원으로 부른다.
 */
const ALL_COUNT_NOTE = '「전체」는 종료한 건까지 셉니다. 탐색의 입찰함 배지는 지금 들여다볼 건만 셉니다.';

/** 탭이 비었을 때의 문면 — 「이 묶음에 건이 없다」는 **사실**이고 사유를 지어내지 않는다. */
const EMPTY_TAB_DISPLAY = {
  label: '이 묶음에 건이 없습니다.',
  why: '다른 탭을 보거나 오늘의 공고에서 담아 주세요',
  tone: 'absent',
} as const;

interface Sent {
  readonly caseId: number;
  readonly payload: ActionPayload;
}

/** `datetime-local` 값을 ISO로 변환하고, 읽을 수 없으면 전송을 거부한다. */
function instantOrRefuse(value: string): string {
  const iso = localInputToIso(value);
  if (iso === null) {
    throw new Error('시각을 읽지 못했습니다. 날짜와 시각을 다시 적어 주세요.');
  }
  return iso;
}

/** 행동 종류별 전이를 호출한다. 새 종류는 `never` 단언이 컴파일에서 잡는다. */
function send({ caseId, payload }: Sent): Promise<BidCase> {
  switch (payload.kind) {
    case 'DEFER':
      return deferCase(caseId, { remindAt: instantOrRefuse(payload.value) });
    case 'RESUME':
      return resumeCase(caseId);
    case 'REMOVE_FROM_BID_BOX':
      // 본문이 **없다**(사유를 묻지 않는다 — 계약에 `requestBody` 가 없다).
      return removeCaseFromBidBox(caseId);
    case 'SKIP':
      // 사유는 **적힌 그대로** 싣는다 — 다듬으면 기록에 남는 말이 운영자가 본 말과 달라진다.
      // 빈 값·상한 초과는 카드가 보내기 전에 거른다(표시 층의 판정).
      return skipCase(caseId, { reason: payload.value });
    case 'AWAIT_OPENING':
      return awaitOpening(caseId, { openingAt: instantOrRefuse(payload.value) });
    case 'RECORD_OPENING':
      return recordOpening(caseId, { provisionalFirst: payload.value === 'true' });
    case 'ENTER_QUALIFICATION_REVIEW':
      return enterQualificationReview(caseId, { documentDueAt: instantOrRefuse(payload.value) });
    case 'RECORD_OUTCOME':
      // 선택지의 값 타입이 **계약 enum 그대로**라 캐스팅이 없다(CR r1 L-8).
      return recordOutcome(caseId, { outcome: payload.outcome });
    case 'OPEN_WORKSHEET':
      // 화면 이동은 서버를 부르지 않는다 — 이 자리에 닿을 길이 없다(`ActionButton` 이 링크다).
      throw new Error('전이가 아닌 행동이 전송에 닿았습니다: OPEN_WORKSHEET');
    default: {
      // 종류가 늘면 **이 자리가 컴파일에서 멈춘다** — 기본 분기가 값을 지어내지 않는다.
      const unreachable: never = payload;
      throw new Error(`모르는 행동 종류: ${JSON.stringify(unreachable)}`);
    }
  }
}

/**
 * 화면 D — 내 입찰함(§6.2 D). 탭은 **API 가 준 상태의 묶음**이고, 다음 확인 시점·지난 일정
 * 경고도 서버가 판정해 보낸 값이다(D-7E-4 — 화면이 시각을 비교하지 않는다).
 *
 * 부르는 operation 은 목록 다섯뿐이다: 목록 읽기 하나와 「제출함」 뒤 생애주기 전이 넷(되돌림
 * 포함). 담기 뒤 네 상태의 다음 전이는 화면 C 가 가지므로 그 카드는 C 로 보낸다.
 */
export function BidBoxScreen() {
  const queryClient = useQueryClient();
  const { signedIn } = useSessionCsrf();
  const { toast, show, dismiss } = useToast();
  /**
   * 첫 탭은 **URL 이 정할 수 있다**(M7/7E-3a r1 M-2 — D-7E3a-8 의 「그 건의 D 카드(해당 상태
   * 탭)」). 화면 E 가 `?tab=<id>` 로 보내면 그 건이 **보이는 자리**에 착지한다 — 앞 판은 맨
   * `/bids` 라 첫 탭(관심)이 열렸고 결과 단계 건은 DOM 에 없었다.
   *
   * 칸이 없거나 **아는 고르기가 아니면** 「전체」다(M14/14D · 와이어프레임의 선 탭) — 바깥에서
   * 온 문자열에 탭을 지어내지 않는다. 앞 판의 기본은 첫 상태 탭(`watching`)이었고, 그래서 담은
   * 건 대부분이 첫 화면에 없었다.
   *
   * 초기값으로만 읽는다(`useState` 의 첫 인자). 그 뒤의 탭은 운영자의 클릭·화살표가 정하고,
   * URL 을 다시 읽어 덮으면 방금 고른 탭이 되돌려진다.
   */
  const [searchParams] = useSearchParams();
  const [tab, setTab] = useState<BidBoxSelection>(() => {
    const requested = searchParams.get('tab');
    return isBidBoxSelection(requested) ? requested : ALL_SELECTION.id;
  });
  /**
   * 보고 있는 종류. **따로 보기**이지 섞어 보기가 아니다 — 계약이 `kind` 를 필수로 받고 두
   * 종류를 한 응답에 내지 않으므로, 이 state 하나가 곧 「어느 목록인가」다.
   */
  const [bidKind, setBidKind] = useState<BidCase['bidKind']>(DEFAULT_BID_KIND);
  /**
   * 화살표로 옮긴 뒤 **그 탭에 포커스를 한 번 둔다**(클릭은 브라우저가 이미 둔다).
   *
   * **ref 에 두고 쓰는 즉시 비운다**(CR r2 M2R-1): 앞 판은 이것을 state 로 두고 인라인 `ref`
   * 콜백에서 `focus()` 를 했다. 그 콜백은 렌더마다 정체가 바뀌어 React 가 떼고 다시 붙이고,
   * 그때 값이 **여전히 남아 있어** `focus()` 가 다시 돌았다 — 운영자가 포커스를 옮긴 뒤에도
   * 부모가 재렌더되는 순간(전이 `isPending` 전환 · 무효화 refetch · 창 포커스 복귀) 포커스가
   * 탭으로 끌려갔다. 카드의 `datetime-local` 을 채우는 중 전이 응답이 오면 입력에서 빠진다.
   */
  const pendingFocus = useRef<BidBoxSelection | null>(null);
  /**
   * 지금 떠 있는 토스트가 **실행 취소를 들었는가** — 실패가 그것을 지우지 않게 하는 자리다
   * (`onError`). 토스트가 떠나면 함께 비운다: 남겨 두면 **다음 실패**가 그 묵은 참을 보고
   * 「보냈습니다」 토스트를 실패 얼굴 옆에 남긴다.
   */
  const undoable = useRef(false);
  /**
   * 쓰기가 날아가 있는가 — **동기 가드**다(cr MEDIUM).
   *
   * 버튼의 `disabled` 만으로는 모자란다: 같은 틱에 들어온 연타는 `isPending` 이 올린 재렌더보다
   * **빠르다**(실측 — 세 클릭이 요청 셋이 됐다). 손가락·더블클릭이 한 프레임 안에 두 번 닿는
   * 것은 평범하므로, 막는 자리는 상태가 아니라 **이 ref** 여야 한다. `disabled` 는 그 사실을
   * 눈과 보조기기에 **보이는** 몫이다.
   */
  const sending = useRef(false);

  useEffect(() => {
    const target = pendingFocus.current;
    if (target === null) {
      return;
    }
    // **먼저 비운다** — 이 뒤의 어떤 재렌더도 이 자리를 다시 쓰지 않는다.
    pendingFocus.current = null;
    document.getElementById(tabId(target))?.focus();
  }, [tab]);

  /** 보고 있는 종류의 질의 키 — 전이의 무효화도 **이 키**로 간다(섞인 키가 없다). */
  const queryKey = bidCasesQueryKey(bidKind);
  const cases = useQuery({ queryKey, queryFn: () => listBidCases(bidKind) });

  /**
   * 내 투찰 금액을 **읽기만** 한다(M14/14D) — 와이어프레임 카드의 둘째 줄이 그것을 든다.
   * `BidCase` 에 금액 칸이 없고, 이 operation 은 **이미 승인된 읽기**라 쌍 등식이 움직이지
   * 않는다. 실패·적재 중에는 그 자리가 **서지 않는다**(없다고 주장하지 않는다).
   */
  const myBids = useQuery({ queryKey: MY_BID_RESULTS_QUERY_KEY, queryFn: readMyBidResults });
  const submittedAmounts = submittedAmountTextById(myBids.data?.cases ?? []);

  const transition = useMutation({
    mutationFn: send,
    onSuccess: async (updated, sent) => {
      /*
       * **가드를 여기서 푼다 — `onSettled` 가 아니라.**
       *
       * 토스트는 바로 아래에서 뜨는데 이 함수는 재조회를 기다리며 **계속 돈다**. 가드를 끝에서
       * 풀면 그 창 안의 실행 취소 누름이 거절되고, 누르면 토스트는 닫히므로 **아무것도 가지
       * 않은 채 되돌릴 길만 사라진다**(실측: 되돌림 호출 0). 실행 취소가 살아나는 시점과 가드가
       * 풀리는 시점은 **같아야 한다**.
       *
       * 거절 경로는 `onSettled` 가 계속 든다(그 자리는 토스트를 띄우지 않는다).
       */
      sending.current = false;
      /*
       * 되돌리는 자리는 **되돌릴 길이 있는 곳에만** 둔다(D-7E-5) — 없는 자리에 두면 그 버튼이
       * 거짓말이 된다. 되돌릴 길이 있는 쌍은 **둘**이다(M18/18E 화면 걸음 D-14 — 앞 판의 이
       * 주석은 「하나」라 적었고 그것이 이 걸음에서 거짓이 됐다):
       *  · 「나중에」 ↔ 「다시 보기」 — 서로의 **역전이**다. 그래서 「실행 취소」다.
       *  · 「입찰함에서 빼기」 ↔ **다시 담기** — 역전이를 직접 부르는 조작이 아니라 **담기의 그
       *    문**이다(18E D-12 가 되살림에 자기 표면을 두지 않았다). 그래서 낱말도 「다시 담기」이고,
       *    돌아온 뒤의 상태를 미리 약속하지 않는다(응답이 정한다 — D-12 ⓑ).
       *
       * 「건너뜀」은 유일한 종단이라 되돌리는 자리가 **없고**, 그 대신 카드가 보내기 전에 한 번 더
       * 묻는다(입력 꼴 표의 `confirm`).
       *
       * 되돌릴 건의 식별자와 공고 키는 **서버가 준 응답**에서 온다 — 화면이 쥔 값이 아니다.
       */
      undoable.current = sent.payload.kind === 'DEFER' || sent.payload.kind === 'REMOVE_FROM_BID_BOX';
      show(toastFor(sent.payload.kind, updated));
      await queryClient.invalidateQueries({ queryKey });
      // 전이는 타임라인에도 사건을 남긴다 — C 의 쓰기와 **같은 관례**로 그 질의도 무효화한다
      // (CR r1 L-6: 두 화면의 관례가 갈리면 C 로 돌아갔을 때 낡은 목록을 볼 수 있다).
      await queryClient.invalidateQueries({ queryKey: ['timeline'] });
      /*
       * 상태가 바뀌었으면 그 건이 있는 탭으로 따라간다 — 보낸 뒤 빈 탭을 보지 않게 한다.
       *
       * **뺀 건은 예외다**(M18/18E 화면 걸음 D-14): 그 상태의 탭은 「종료」인데 기본 읽기가 뺀 건을
       * 내지 않으므로 **거기에 그 건이 없다**. 따라가면 운영자는 뺀 건도 없고 자기가 보던 묶음도
       * 아닌 자리에 선다. 그래서 **보던 묶음에 그대로** 둔다 — 사라진 것은 알림이 말한다.
       */
      if (sent.payload.kind !== 'REMOVE_FROM_BID_BOX') {
        setTab(tabOf(updated.state));
      }
    },
    // 실패는 **서버 상태를 다시 읽고** 얼굴을 낸다 — 카드가 옛 버튼을 계속 보이면 운영자가
    // 다시 누르고, 그 사이 실제로 전이됐는지는 아무도 모른다.
    // 거절 경로의 풀기 — 성공 경로는 `onSuccess` 맨 앞에서 이미 풀었다(그 자리의 사유 참조).
    onSettled: () => {
      sending.current = false;
    },
    onError: async () => {
      /*
       * 뒤이은 쓰기가 실패해도 **성공한 쓰기의 되돌릴 길**은 지우지 않는다(cr MEDIUM).
       * 되돌릴 수 있는데 되돌릴 길이 화면에서 사라지는 것이 가장 비싼 손해다 — 실패는 쓰기 실패
       * 얼굴이 따로 말한다. 실행 취소가 없는 토스트(「보냈습니다」)만 걷는다: 그것이 실패 얼굴
       * 옆에 남으면 무엇이 성공이고 무엇이 실패인지 흐려진다.
       */
      if (!undoable.current) {
        dismiss();
      }
      /*
       * **거절의 얼굴은 형제들과 같다**(M18/18E 화면 걸음 D-15). 그 표면의 409 는 전이 거절과
       * 경합을 가르지 않지만(응답에 사유 칸이 없다) 운영자가 할 일은 어느 쪽이든 같고, 이 화면의
       * **쓰기 실패 얼굴**이 이미 그 말을 한다(「지금 상태를 다시 읽었습니다 … 다시 시도해
       * 주세요」). 거기에 토스트를 더하면 같은 실패가 **두 자리**에서 말해져 무엇이 성공이고
       * 무엇이 실패인지 흐려진다 — 이 파일이 위에서 경계하는 바로 그 자리다.
       *
       * 그 문장이 말한 「다시 읽었다」를 **실제로** 하는 것이 아래 한 줄이다.
       */
      await queryClient.invalidateQueries({ queryKey });
    },
  });

  /**
   * **다시 담기** — 뺀 건을 되살리는 길이다(M18/18E 화면 걸음 D-4 · D-14).
   *
   * 부르는 것은 **담기의 그 문**이고 새 조작이 아니다: 같은 공고를 다시 담으면 서버가 그 건을
   * 되살린다(18E D-12 — 되살림에 자기 표면이 없다). 그래서 위의 전이 묶음과 **다른 mutation**
   * 이다(그쪽은 건의 전이를 부른다).
   *
   * 공고 키는 **뺀 응답**에서 온다 — 화면이 쥔 값이 아니다.
   */
  const restore = useMutation({
    mutationFn: (row: BidCase) =>
      addBidCase({ noticeNumber: row.noticeNumber, noticeRound: row.noticeRound, bidKind: row.bidKind }),
    onSuccess: async (updated) => {
      // **응답의 상태가 답을 정한다**(D-12 ⓑ) — 빼 둔 사이에 마감이 지났으면 「관심」이 아니다.
      show({ text: addedNoticeTextOf('restored', updated.state) });
      await queryClient.invalidateQueries({ queryKey });
      await queryClient.invalidateQueries({ queryKey: ['timeline'] });
    },
    onError: async () => {
      dismiss();
      await queryClient.invalidateQueries({ queryKey });
    },
    // 성공·실패 둘 다에서 가드를 푼다 — 형제(`transition`)와 같은 자리다.
    onSettled: () => {
      sending.current = false;
    },
  });

  /**
   * **다시 담기도 그 한 입구를 지난다**(M18/18E 화면 걸음 D-34 · cr L-5). 앞 판은 이 쓰기만
   * `mutate` 를 직접 불러 **입구가 둘**이었다 — 바로 위 `submit` 의 주석이 「입구가 둘이면 가드가
   * 하나여도 소용이 없다」를 적는데 그 말이 이 걸음에서 거짓이 됐다.
   */
  function submitRestore(row: BidCase): void {
    if (sending.current) {
      return;
    }
    sending.current = true;
    restore.mutate(row);
  }

  /**
   * 보낸 뒤의 알림 — **되돌릴 길이 있는 둘만** 그 자리를 든다(위 `undoable` 의 사유 참조).
   *
   * 한 표가 아니라 분기인 것은 되돌리는 **방법이 다르기 때문**이다: 「나중에」는 역전이를 부르고
   * (같은 입구를 지난다) 빼기는 담기를 부른다(다른 mutation). 표로 펼치면 그 둘을 한 모양으로
   * 접어야 하고, 접는 자리가 곧 「무엇을 부르는지」를 숨기는 자리가 된다.
   */
  function toastFor(kind: ActionPayload['kind'], updated: BidCase): Parameters<typeof show>[0] {
    if (kind === 'DEFER') {
      return {
        text: '나중에 보기로 했습니다.',
        undo: { label: '실행 취소', run: () => submit(updated.caseId, { kind: 'RESUME', value: 'instant' }) },
      };
    }
    if (kind === 'REMOVE_FROM_BID_BOX') {
      return {
        text: REMOVED_FROM_BID_BOX_TEXT,
        undo: { label: RESTORE_TO_BID_BOX_LABEL, run: () => submitRestore(updated) },
      };
    }
    return { text: '보냈습니다.' };
  }

  /**
   * 쓰기로 가는 **한 입구** — 카드의 버튼도, 토스트의 실행 취소도, 쓰기 실패 얼굴의 다시
   * 시도도 이 가드를 지난다. 입구가 둘이면 가드가 하나여도 소용이 없다(실측: 다시 시도 연타가
   * 가드 밖에서 요청 넷을 냈다).
   */
  function submit(caseId: number, payload: ActionPayload): void {
    if (sending.current) {
      return;
    }
    sending.current = true;
    transition.mutate({ caseId, payload });
  }

  // 세션이 없다는 **서버의 답**은 재시도로 풀리지 않는다 — 일시 장애와 같은 얼굴을 내지 않는다.
  if (signedIn === false || isUnauthorized(cases.error)) {
    return (
      <section data-testid="screen-bid-box" className="mx-auto max-w-3xl p-4">
        <SignedOutFace />
      </section>
    );
  }

  const rows = cases.data ?? [];
  const shown = rows.filter((row) => selectionShows(tab, row.state));
  /** 레일은 **묶음이 아니라 입찰함 전체**를 본다 — 탭을 옮겨도 일정은 같은 사실이다. */
  const schedule = checkpointRowsOf(rows);
  const meanings = stateMeaningsOf(rows.map((row) => row.state));

  return (
    <section data-testid="screen-bid-box" className="mx-auto flex max-w-5xl flex-col gap-4 p-4">
      <PageHeader
        title="내 입찰함"
        summary={bidKind === 'PAPER' ? PAPER_NOTE : '내가 담은 것만 여기 있습니다. 시스템이 밀어 넣지 않습니다.'}
        actions={
          <Button
            onClick={() => {
              setBidKind(KIND_SWITCH[bidKind].to);
              // 종류를 바꾸면 **고르기를 되돌린다** — 다른 목록의 빈 묶음에 떨어지지 않게 한다.
              setTab(ALL_SELECTION.id);
            }}
            testId="bid-kind-switch"
          >
            {KIND_SWITCH[bidKind].label}
          </Button>
        }
        testId="bid-box-header"
      />

      {/*
        **「개찰 결과가 어디까지 반영됐는가」**(M18/18B D-2′) — 머리 아래 · 두 단 **위**다.
        개찰 대기로 넘긴 건이 그대로 있는 날, 그 까닭이 수집인지 내 건인지를 이 줄이 가른다.
      */}
      <FreshnessLine testId="bid-box-freshness" />

      {/* 시작하기로 가는 **진입 하나**(M18/18R-4 · 계약 D-4) — 주 탭 화면마다 선다. 자리는
          머리와 첫 내용 사이이고, 서버의 미완이 0 이면 뜨지 않는다. */}
      <OnboardingBanner />

      <TwoColumn
        testId="bid-box-layout"
        body={
          <div className="flex flex-col gap-4">
            {/* 좁은 화면에서 가로로 스크롤되는 줄 — 셸의 탐색과 같은 모양이다(§6.5 모바일 우선).
                **WAI-ARIA 탭 패턴을 끝까지 배선한다**(CR r1 M-5): 앞 판은 `tablist`·`tab`·
                `aria-selected` 까지만 두어 보조기술이 「탭 1/n, 선택됨」이라 읽고도 **그 탭이
                무엇을 여는지 말할 수 없었다**. `aria-controls` ↔ `tabpanel` 로 묶고, 비선택
                탭은 tab 순서에서 빼고(roving tabindex) 좌우 화살표로 옮긴다. */}
            <div role="tablist" aria-label="상태" className="bv-chips flex gap-2 overflow-x-auto pb-1 text-sm">
              {BID_BOX_SELECTIONS.map((one, index) => {
                const count = rows.filter((row) => selectionShows(one.id, row.state)).length;
                const selected = tab === one.id;
                return (
                  <button
                    key={one.id}
                    type="button"
                    role="tab"
                    id={tabId(one.id)}
                    aria-selected={selected}
                    aria-controls={PANEL_ID}
                    tabIndex={selected ? 0 : -1}
                    onKeyDown={(event) => {
                      // `Home`·`End` 는 APG 의 선택 사항이고, 탭이 여덟으로 늘어 값이 생겼다.
                      const at =
                        event.key === 'Home'
                          ? 0
                          : event.key === 'End'
                            ? BID_BOX_SELECTIONS.length - 1
                            : undefined;
                      const step = event.key === 'ArrowRight' ? 1 : event.key === 'ArrowLeft' ? -1 : 0;
                      if (at === undefined && step === 0) {
                        return;
                      }
                      event.preventDefault();
                      // 줄 끝에서 감싼다 — 그것이 그 패턴이 요구하는 이동이다.
                      const next =
                        BID_BOX_SELECTIONS[
                          at ?? (index + step + BID_BOX_SELECTIONS.length) % BID_BOX_SELECTIONS.length
                        ]!;
                      pendingFocus.current = next.id;
                      setTab(next.id);
                    }}
                    onClick={() => setTab(one.id)}
                    // 낭독에 **단위**를 준다(cr LOW) — 보이는 글자는 와이어프레임대로 수만 든다.
                    aria-label={`${one.label} ${count}건`}
                    // 탭은 자기 ARIA 배선(선택·방향키·패널)을 쥐므로 공유 `Button` 이 아니다 —
                    // **터치 타깃 하한만** 같이 쓴다(M13/13B).
                    className={`inline-flex min-h-11 shrink-0 items-center rounded-full border px-3.5 text-13 ${
                      selected ? 'border-control-line bg-ink font-semibold text-card' : 'border-control-line bg-card text-ink-soft'
                    }`}
                  >
                    {/* 받은 행의 수다 — 계약에 총수 헤더가 없으므로 「전체 몇 건」이라 말하지 않는다. */}
                    {one.label} {count}
                  </button>
                );
              })}
            </div>

            {/* **좁은 폭에서는 이 문장이 탭 곁에 선다**(cr LOW): `TwoColumn` 이 레일을 본문
                뒤로 보내므로, 두 수가 가장 가까이 보이는 폭에서 설명이 가장 멀었다. 넓은
                폭에서는 레일의 「상태 뜻」이 그 자리를 들므로 여기서는 숨는다. */}
            <p className="text-xs text-ink-soft md:hidden" data-testid="bid-box-all-count-note">
              {ALL_COUNT_NOTE}
            </p>

            {transition.isError ? (
              <WriteFailureFace
                what="보내지"
                error={transition.error}
                onRetry={() => {
                  if (transition.variables !== undefined) {
                    submit(transition.variables.caseId, transition.variables.payload);
                  }
                }}
              />
            ) : null}

            {/* **다시 담기의 실패도 말한다**(M18/18E 화면 걸음 D-34). 알림은 누르는 순간 닫히므로
                여기에 얼굴이 없으면 **실패와 무응답이 같은 화면**이다. 낱말은 형제의 것 그대로다
                (담기를 부르는 다른 두 화면이 쓰는 그 글자 — 새 문장 0). */}
            {restore.isError ? (
              <WriteFailureFace
                what="입찰함에 담지"
                error={restore.error}
                onRetry={() => {
                  if (restore.variables !== undefined) {
                    submitRestore(restore.variables);
                  }
                }}
              />
            ) : null}

            {cases.isPending ? <Skeleton testId="bid-box-loading" /> : null}
            {cases.isError && !isUnauthorized(cases.error) ? (
              <ErrorFace testId="bid-box-error" onRetry={() => void cases.refetch()} />
            ) : null}
            {/* 패널 래퍼를 **항상** 그린다(CR r2 L2R-1): 앞 판은 `role="tabpanel"` 을 카드 `<ul>`
                자체에 붙였고, 빈 탭에서는 그 `<ul>` 이 아예 없어 **`aria-controls` 가 없는 id 를
                가리켰다**(실측: `getElementById` null · `tabpanel` 역할 수 0). 겹쳐서 `<li>` 들이
                목록 부모를 잃었다. 이제 `<div role="tabpanel">` 가 감싸고 그 안에 빈 얼굴 또는
                `<ul>` 이 온다. */}
            <div role="tabpanel" id={PANEL_ID} aria-labelledby={tabId(tab)}>
              {cases.isSuccess && shown.length === 0 ? (
                /* 빈 얼굴이 **다음 걸음을 준다**(항목 7). 사유는 이미 문면에 있고 없던 것은
                   「그래서 무엇을 하면 되는가」다 — 담을 건을 찾는 자리로 보낸다. */
                <EmptyFace
                  display={EMPTY_TAB_DISPLAY}
                  testId="bid-box-empty"
                  action={
                    <LinkButton to="/" tone="primary" testId="bid-box-empty-action">
                      오늘의 공고에서 담기
                    </LinkButton>
                  }
                />
              ) : null}
              {shown.length === 0 ? null : (
                <ul className="flex flex-col gap-3">
                  {shown.map((row) => (
                    <BidBoxCard
                      key={row.caseId}
                      bidCase={row}
                      submittedAmount={submittedAmounts.get(row.caseId)}
                      pending={transition.isPending}
                      onSend={submit}
                    />
                  ))}
                </ul>
              )}
            </div>
          </div>
        }
        rail={
          <div className="flex flex-col gap-3">
            {/* **「이번 주」라 말하지 않는다**(와이어프레임 이탈). 사유는 표시층의 그 함수에
                적었다 — 시계를 못 읽어서가 아니라 KST 주 경계 셈이 범위 밖이고, 그렇게 그은
                주가 서버의 `overdue` 판정과 다른 시점을 볼 수 있어서다. */}
            <Card as="section" testId="bid-box-schedule">
              <h3 className="text-sm font-semibold">다음 확인 시점</h3>
              {/* **아직 받지 못한 것을 「없다」고 말하지 않는다**(14A ④ 의 규율): 적재 중에는
                  줄도 부재 문면도 그리지 않는다. 「없다」는 목록을 **받은 뒤**의 사실이다. */}
              {cases.isSuccess && schedule.length === 0 ? (
                <p className="mt-2 text-xs text-absent-ink">확인 시점을 가진 건이 없습니다.</p>
              ) : null}
              {schedule.length === 0 ? null : (
                <ul className="mt-2 flex flex-col gap-2">
                  {schedule.map((row) => (
                    <li key={row.caseId} data-testid={`schedule-${row.caseId}`} className="flex flex-col gap-0.5">
                      {/*
                        **줄이 어느 건인지 말한다**(v M-1). 앞 판은 사건 낱말과 시각뿐이라 건이
                        둘 이상이면 같은 꼴의 줄이 나란히 서서 **서로 구별되지 않았다**. 레일은
                        보는 탭과 무관하게 입찰함 전체를 보므로, 「종료」 탭을 보는 중에 **관심
                        탭 건의** 마감 시각이 서기도 한다.

                        신원은 **표시층이 가른 세 사실**을 그대로 받는다 — 공고명 · 「공고 행이
                        없다」(그 문면은 한 자리에서 온다) · 제목 자리가 비었다(부재 어휘).
                      */}
                      <span data-testid={`schedule-title-${row.caseId}`} className="text-xs font-medium">
                        {row.title === null ? <AbsentValue reason="notSent" /> : row.title}
                      </span>
                      <span className="flex flex-wrap items-baseline gap-1 text-xs">
                        {/* 사건 낱말은 **열거의 표에서만** 온다 — 「참가신청」처럼 표에 없는
                            말을 지어내지 않는다. */}
                        <StatusPill tone="neutral" label={row.label} testId={`schedule-kind-${row.caseId}`} />
                        <InstantText display={instantDisplayOf(row.at)} testId={`schedule-at-${row.caseId}`} />
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </Card>

            {/* 「상태 뜻」 — 문면은 **상태 표의 `why`** 다(레일이 자기 글을 들지 않는다). */}
            <Card as="section" testId="bid-box-state-meanings">
              <h3 className="text-sm font-semibold">상태 뜻</h3>
              {/* 좁은 폭에서는 **탭 곁의 것 하나만** 선다(cr LOW): 레일이 본문 뒤로 내려와
                  같은 문장이 한 화면에 두 번 보였다. 넓은 폭에서는 여기만 선다. */}
              <p className="mt-1 hidden text-xs text-ink-soft md:block" data-testid="bid-box-rail-count-note">
                {ALL_COUNT_NOTE}
              </p>
              {meanings.length === 0 ? null : (
                <dl className="mt-2 flex flex-col gap-1.5">
                  {meanings.map((one) => (
                    <div key={one.state} data-testid={`state-meaning-${one.state}`} className="text-xs">
                      <dt className="inline font-medium">{one.label}</dt>
                      <dd className="ml-1 inline text-ink-soft">{one.why}</dd>
                    </div>
                  ))}
                </dl>
              )}
            </Card>
          </div>
        }
      />

      <ToastHost
        toast={toast}
        onDismiss={() => {
          // 토스트가 떠나면 그 기억도 함께 비운다 — 묵은 참이 다음 실패의 판단을 흐린다.
          undoable.current = false;
          dismiss();
        }}
      />
    </section>
  );
}
