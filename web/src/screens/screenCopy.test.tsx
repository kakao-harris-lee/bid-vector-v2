// @vitest-environment jsdom
import { QueryClient, QueryClientProvider, useQuery, type UseQueryResult } from '@tanstack/react-query';
import { noticeLinkOf } from '../display/noticeDisplay';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it } from 'vitest';

import type {
  BidCase,
  BidDraftView,
  BidPriceRequestResponse,
  BidRecordView,
  BidTimelineEntry,
  NoticeSummary,
  OpeningResultView,
  StrategyReadResponse,
  SuggestedNotice,
} from '../api/queries';
import { Button } from '../components/Button';
import { StateBadge } from '../components/StateBadge';
import { RouteError } from '../RouteError';
import { notFoundSlot, screenSlots } from '../routes';
import { ScreenPlaceholder } from '../ScreenPlaceholder';

import * as absence from '../display/absence';
import * as bidBoxDisplay from '../display/bidBoxDisplay';
import * as caseDisplay from '../display/caseDisplay';
import * as editSessionDisplay from '../display/editSessionDisplay';
import * as featureNames from '../display/featureNames';
import * as floorMargin from '../display/floorMargin';
import * as freshnessDisplay from '../display/freshnessDisplay';
import * as moneyDisplay from '../display/moneyDisplay';
import * as myBidResultDisplay from '../display/myBidResultDisplay';
import * as noticeDisplay from '../display/noticeDisplay';
import * as notificationDisplay from '../display/notificationDisplay';
import * as onboardingDisplay from '../display/onboardingDisplay';
import * as openingResultDisplay from '../display/openingResultDisplay';
import * as profileDisplay from '../display/profileDisplay';
import * as resultDisplay from '../display/resultDisplay';
import * as stateDisplay from '../display/stateDisplay';
import * as timeDisplay from '../display/timeDisplay';
import * as worksheetDisplay from '../display/worksheetDisplay';

import { BidBoxCard } from './BidBoxCard';
import { NoticeCard, SuggestionCard } from './NoticeCard';
import { ResultCard } from './ResultCard';
import { StrategyEditPanel, StrategyFieldRow, type StrategyEditSession } from './strategyEdit';
import { cannotAskHere } from './WorksheetScreen';
import { WorksheetGrounds } from './WorksheetGrounds';
import { KonepsHandoff, SavedBidView } from './WorksheetRecord';
import { WorksheetNoticeSummary } from './WorksheetNoticeSummary';
import { WorksheetTimeline } from './WorksheetTimeline';

/**
 * **문면 게이트의 렌더 층**(M13/13A). 소스 층(`scripts/screen-copy-vocabulary.test.mjs`)은 `src/**`
 * 전수의 문자열을 보고, 이 층은 **그려진 결과**를 본다 — 중간 변수로 비켜 가도, 값을 런타임에
 * 조립해도, 그려진 글자에 개발 코드가 있으면 여기서 멈춘다.
 *
 * 읽는 방식이 이 층의 요점이고 **두 방향이 함께** 선다. 한 요소 **안**의 인접 텍스트 노드는
 * 합치고(`normalize` — `<p>SET-{n}</p>` 꼴의 보간이 그렇지 않으면 두 층을 모두 지나간다),
 * 요소 **사이**는 가른다(「…차이 금액 R」 다음 요소의 「-4,000원」이 붙으면 **가짜 요구표 행
 * ID** 가 선다). 「보간 대조」와 「결합 대조」가 그 두 방향을 같은 자리에서 잰다.
 * `title`·`aria-label` 은 따로 담는다 — 눈에 안 보이는 사유가 거기 산다.
 *
 * 금지 꼴의 **정본은 아래 `COPY_FORBIDDEN_SHAPES` 선언**이고 소스 층이 그것을 AST 로 읽는다.
 * 사본을 두지 않으려는 것이다 — 두 층이 한 모듈을 import 할 수 없고(`src` 밖 모듈은 TS 프로그램에
 * 들지 않아 그 import 가 `typecheck` 에서 멈춘다 · W-4 는 그 불변식을 단언한다) `src` 의 TS
 * 프로그램에는 node 타입이 없어 이 층이 데이터 파일도 읽을 수 없다.
 */
afterEach(cleanup);

/**
 * **금지 꼴의 정본이 이 배열이다.** 소스 층은 이 파일을 **AST 로 읽어** 같은 집합을 쓴다(저장소의
 * `GATE_MOUNTED_CARDS` 관례와 같은 꼴) — 사본을 두지 않으려는 것이고, 데이터 파일로 빼는 길은
 * 막혀 있다: `src` 의 TS 프로그램에는 node 타입이 없어 이 층이 파일을 읽을 수 없다(실측 — 그
 * 경계를 넓히는 것은 새 결정이다).
 *
 * 줄을 더하거나 고치면 **음성 대조**(두 층 모두에 있다)를 함께 본다. 좁히는 변이는 소스 층의
 * 포함 단언이 잡고, 넓히는 변이는 음성 대조가 잡는다.
 */
export const COPY_FORBIDDEN_SHAPES = [
  // capability ID 와 같은 꼴 **전수**. 접두사 목록에 기대지 않는다 — 두 글자 이상 접두 + 번호.
  // 음성: D-day `D-0`·`D-14`(한 글자 접두) · 합성 공고번호 `SYN-M9-0`(`M9` 뒤가 숫자가 아니다).
  { name: '대문자 접두 ID', source: String.raw`\b[A-Z]{2,}-\d+\b` },
  // OPEN ID. 끝을 열어 둔다(토막이 여럿이다).
  { name: 'OPEN ID', source: String.raw`OPEN-[A-Z0-9][A-Z0-9-]*` },
  // 마일스톤/slice 표기. **슬래시가 가른다** — 합성 공고번호가 음성 대조다.
  { name: '마일스톤 표기', source: String.raw`M\d+/` },
  // 결정 ID. **둘째 하이픈이 가른다** — D-day 가 음성 대조다.
  { name: '결정 ID', source: String.raw`\b[DR]-[0-9A-Za-z]+-[0-9A-Za-z]+\b` },
  // 요구표 행 ID. 음수 금액이 이어 붙으면 가짜로 서는 꼴이라 이 층은 노드 단위로 읽는다.
  { name: '요구표 행 ID', source: String.raw`R-\d\b` },
  /**
   * **등록부의 접두사에 묶인 꼴**(팀장 판정 2026-11-18 — 제한 3 을 등재가 아니라 닫는다).
   *
   * 위 「대문자 접두 ID」는 **번호가 붙은** ID 만 덮는다. 등록부에는 번호가 없는 ID 토막도 있고
   * (`OPEN-…` 의 토막들) 그것이 홀로 쓰이면 어느 꼴에도 걸리지 않았다. 번호 요구를 그냥 버리면
   * 합성 공고번호를 문다(실측) — 그래서 **접두사를 등록부의 것으로 못박는다**. 그 접두사 집합이
   * capability map §0.6 의 표와 같은지는 소스 층이 등식으로 잰다(이 줄이 정본이고 사본은 없다).
   *
   * 넓은 「대문자 접두 ID」 꼴을 **함께** 둔다 — 표에 없는 접두의 번호 ID 도 덮으려는 것이고,
   * 그래서 표가 줄어도 번호 ID 의 보호는 줄지 않는다.
   */
  {
    name: '등록부 접두 ID',
    source: String.raw`\b(?:COL|STR|QUAL|ML|DEC|NOTI|SET|OPS|BID)-[A-Z0-9][A-Z0-9-]*\b`,
  },
  /**
   * **맨 slice 토막**(cr MED-1). 「마일스톤 표기」는 슬래시를 요구하므로 `M7/7E` 는 잡고
   * **`7A`·`7E-2`·`6A3` 은 놓쳤다** — 이 slice 가 지운 문장의 뒷 절이 바로 그 꼴이었다.
   * 숫자 뒤 대문자 한 자로 시작하는 토막을 잡되 꼬리는 소문자·숫자까지만 받는다.
   *
   * **넓히지 않은 자리**: 대문자 꼬리를 받으면 `1GB` 꼴을 물고, `[A-Z]` 를 `[A-Z]+` 로 열면
   * 단위 표기와 부딪힌다. 지금 꼴은 음성 대조 스물(그 가운데 D-day 넷 · 금액 셋 · 합성
   * 공고번호 셋 · 한국어 수량 넷)과 소스 코퍼스 4208 조각에서 **위양성 0** 이다(실측).
   */
  { name: '맨 slice 토막', source: String.raw`\b\d{1,2}[A-H][0-9a-z]*\b` },
] as const;

const SHAPES: readonly { readonly name: string; readonly source: string }[] = COPY_FORBIDDEN_SHAPES;

/**
 * **문체 술어의 정본이 이 둘이다**(M18/18A D-8 · 지침 §1 끝). 금지 꼴과 **같은 관례**로 둔다 —
 * 소스 층(`scripts/screen-copy-vocabulary.test.mjs`)이 이 파일을 AST 로 읽어 같은 집합을 쓴다.
 *
 * 술어는 **문장 하나**에 걸린다. 문장을 끊는 자리에 **줄표가 든다**(D-14): 술어가 문장 끝만
 * 보므로, 줄표로 이어진 앞 절을 평서형으로 두면 마지막 절만 고쳐도 조용했다(걸음 1 실측 — 그
 * 꼴이 사전에 열세 줄 있었다).
 *
 * 「십시오」·「하세요」는 끝이 아니라 **어디든** 문다. 지침이 요청의 꼴을 「~해 주세요」 하나로
 * 정했으므로 그 둘은 문장 가운데 있어도 틀린 꼴이다.
 *
 * **끊는 자리는 쉼표·쌍점·쌍반점·여는 괄호까지다**(계약 갱신 ④ D-26 · cr r1 HIGH 2). D-14 가
 * 줄표로 닫은 틈의 형제다 — 쉼표로 이은 앞 절을 평서형으로 두면 술어가 보지 못했고, 그것은
 * 고의 회피가 아니라 **평범하게 쓰는 꼴**이라 조용히 들어온다.
 */
export const COPY_SENTENCE_BREAK = String.raw`[.!?\n·—,;:(]`;

/**
 * 문장 끝에서 **깎는 기호**. 꼴·끊는 자리와 **같은 관례로 한 선언**이다(D-27 · cr r1 MEDIUM 6) —
 * 앞 판은 두 층에 글자까지 같은 사본으로 있었고, 한 층에만 기호를 더하면 두 층이 서로 다른 문장
 * 집합을 재면서 **한 층이 조용해진다**(「한 층만 붉는다」가 아니다).
 *
 * **그 집합을 양성 대조가 잰다**(D-32 · cr r2 MEDIUM A). 「비면 던진다」·「길이가 0 이 아니다」는
 * **비공허이고 옳음이 아니다** — 이 선언을 공백만 깎는 꼴로 바꿔도 두 층 전건이 초록이었고,
 * 같은 모집단의 적중은 다섯 줄었다. 끝 기호를 **깎아야만** 붉는 문장을 두 층의 대조에 둔다:
 * 이 집합은 「여는 괄호로 끊은 **뒤** 절」과 「낫표·줄임표·물결로 끝나는 절」을 받는 자리다.
 *
 * **열거가 아니라 성질이다**(계약 갱신 ⑦ D-37 · vr L-1). 앞 판은 **기호를 세어 적었고**, 그래서
 * 적지 않은 기호마다 틈이 하나씩 났다 — 닫는 굽은 따옴표 · 별표 · 가운데 줄임표를 문장 끝에 붙이면
 * 「다」가 끝에서 밀려나 두 층이 **모두 초록**이었다(실측). 집합을 늘리는 길은 다음 기호에서 또
 * 열리므로, 세는 대신 **성질로 닫는다**: 문장 끝에서 **글자 · 결합 표지 · 숫자가 아닌 것**을 전부
 * 깎는다. 앞 판이 적던 열다섯은 전부 이 성질 안이고(공백 · 따옴표 · 묶음표 · 낫표 · 줄임표 · 물결 ·
 * 쉼표 · 쌍점 · 쌍반점), 세 틈도 같은 성질로 함께 닫힌다.
 *
 * **그래도 양성 대조가 선다**(D-32): 「비면 던진다」는 비공허이고 옳음이 아니다. 이 선언을 공백만
 * 깎는 꼴로 바꾸면 두 층의 끝 기호 대조가 붉어야 한다 — 그 대조는 「여는 괄호로 끊은 **뒤** 절」과
 * 「낫표 · 줄임표 · 물결 · 굽은 따옴표 · 별표 · 가운데 줄임표로 끝나는 절」을 함께 받는다.
 *
 * **경계**: 숫자를 남기는 까닭은 「…3안」처럼 숫자로 끝나는 절이 문장이기 때문이고, 결합 표지를
 * 남기는 까닭은 그것이 앞 글자의 일부이기 때문이다. 그 둘을 깎으면 멀쩡한 문장의 끝이 잘린다.
 */
export const COPY_SENTENCE_TRIM = String.raw`[^\p{L}\p{M}\p{N}]*$`;

/**
 * 평서형의 예외를 **받침으로** 가른다(D-25 · cr r1 HIGH 1).
 *
 * 앞 판의 술어는 `(?<!니)다$` 였고, 「~습니다」를 지나보내려 둔 그 lookbehind 가 **「~아니다」·
 * 「~지니다」도 함께** 지나보냈다 — 지침이 **본보기로 든 꼴**이 게이트를 지났고, 되돌림을 잡는
 * 축이 없었다(사전에 넷 살아 있었다).
 *
 * `exceptLike` 는 **표본 한 글자 + 꼬리**다: 꼬리로 끝나는 문장 가운데 그 **앞 글자의 종성이
 * 표본의 종성과 같은 것**만 서술로 받는다. 종성은 유니코드 한글 음절에서 센다
 * (`(코드 - 0xAC00) % 28`) — 받침을 가진 음절을 열거하면(사백 자) 그 목록이 곧 우회 축이고,
 * 낱말을 열거하면 다음 낱말이 조용히 지나간다.
 */
export const COPY_STYLE_SHAPES = [
  // 문장 끝의 「다」는 「ㅂ니다」 꼴이다 — 「습니다」·「입니다」·「합니다」만 받는다.
  { name: '평서형 서술', source: String.raw`다$`, exceptLike: '습니다' },
  // 문장 끝의 「요」 앞은 「주세」다 — 해요체 서술(「남았어요」·「골라드려요」)과 「~가요?」를 문다.
  { name: '해요체 서술', source: String.raw`(?<!주세)요$|죠$` },
  // 요청의 꼴은 하나다(지침 §1 셋째 줄).
  { name: '「십시오」·「하세요」', source: String.raw`십시오|하세요` },
] as const;

/**
 * **두 층이 같은 표본에 같은 판정을 낸다**(D-32 · cr r2 LOW B).
 *
 * 로직은 두 벌이고 **합칠 수 없다**: 렌더 층은 `src` 안이고 소스 층은 `web/scripts` 인데, `src`
 * 밖 모듈은 TS 프로그램에 들지 않아 그 import 가 **`typecheck` 에서 멈춘다**(TS7016 — W-4 는 그
 * 불변식을 단언하는 쪽이고, 그 .mjs 는 프로그램에 없으므로 게이트가 볼 것이 없다). 반대 방향은
 * test 파일을 import 해 describe 를 두 번 등록하는 길이라 쓰지 않는다.
 *
 * 그래서 **등식이 둘을 묶는다** — 표본마다 걸려야 하는 술어의 이름을 적고(빈 글자는 「걸리지
 * 않는다」), 두 층이 **각자** 그 표와 맞댄다. 출력을 서로 비교하는 것보다 센 자리다: 기대 판정이
 * 표에 박히므로 두 층이 **함께 틀리는** 꼴도 잡힌다.
 *
 * 다듬기 집합이 없으면 성립하지 않는 표본 둘이 이 표에 있다(낫표로 끝나는 절 · 괄호로 싼 절).
 */
export const COPY_STYLE_SAMPLES = [
  // 지침이 쓰라고 한 꼴 — 걸리지 않는다.
  { text: '아직 받지 못했습니다', shapes: '' },
  { text: '금액을 직접 입력해 주세요', shapes: '' },
  { text: '로그아웃하시겠습니까?', shapes: '' },
  { text: '판정 보류', shapes: '' },
  // 쓰지 않는 꼴 셋.
  { text: '아직 판정하지 않는다', shapes: '평서형 서술' },
  { text: '정보를 채우면 더 정확히 골라드려요', shapes: '해요체 서술' },
  { text: '금액을 직접 입력하십시오.', shapes: '「십시오」·「하세요」' },
  // 받침으로 가르는 자리(D-25) — 「니다」로 끝나도 ㅂ 받침이 없으면 평서형이다.
  { text: '낙찰자가 내가 아니다', shapes: '평서형 서술' },
  { text: '그 칸은 사유를 지니다', shapes: '평서형 서술' },
  { text: '투찰의 기준이 되는 금액입니다', shapes: '' },
  // 끊긴 앞 절(D-14 · D-26) — 마지막 절만 고친 줄.
  { text: '낙찰자가 없다 — 판정하지 못한 것과 다릅니다', shapes: '평서형 서술' },
  { text: '낙찰자가 없다, 판정하지 못한 것과 다릅니다', shapes: '평서형 서술' },
  { text: '낙찰자가 없다; 판정하지 못한 것과 다릅니다', shapes: '평서형 서술' },
  { text: '낙찰자가 없다: 판정하지 못한 것과 다릅니다', shapes: '평서형 서술' },
  /*
    **다듬기 집합이 없으면 이 둘이 조용하다**(D-32). 앞은 낫표를 깎아야 「다」가 문장 끝에 서고,
    뒤는 여는 괄호로 끊은 **뒤** 절의 닫는 괄호를 깎아야 선다.
  */
  { text: '값이 없다」', shapes: '평서형 서술' },
  { text: '(판정하지 않는다)', shapes: '평서형 서술' },
  // 열거를 성질로 바꾼 뒤 함께 닫히는 셋(D-37) — 앞 판의 집합에는 이 글자가 없어 조용했다.
  { text: '값이 없다”', shapes: '평서형 서술' },
  { text: '값이 없다*', shapes: '평서형 서술' },
  { text: '값이 없다⋯', shapes: '평서형 서술' },
  // 「죠」는 「지요」의 준말이고 같은 문체다(D-38) — 술어가 이름 붙인 부류의 빈칸이었다.
  { text: '아직 받지 못했죠', shapes: '해요체 서술' },
  { text: '담기 · 수동 · 맞춤법 교정 대조', shapes: '' },
  // 이름도 「다」·「요」로 끝내지 않는다(D-31) — 오탐이 아니라 양성이다.
  { text: '추가 입력 필요', shapes: '해요체 서술' },
  { text: '추가 입력이 필요함', shapes: '' },
] as const;

const STYLE_SHAPES: readonly {
  readonly name: string;
  readonly source: string;
  readonly exceptLike?: string;
}[] = COPY_STYLE_SHAPES;

/** 한글 음절의 **종성 색인** — 같은 받침인가를 두 층이 같은 산술로 센다. */
const HANGUL_SYLLABLE_BASE = 0xac00;
const HANGUL_JONGSEONG_COUNT = 28;

const jongseongOf = (syllable: string): number | null => {
  const code = syllable.codePointAt(0);
  if (code === undefined) {
    return null;
  }
  const offset = code - HANGUL_SYLLABLE_BASE;
  return offset < 0 || offset >= 11172 ? null : offset % HANGUL_JONGSEONG_COUNT;
};

/** 꼴의 예외에 걸리는가 — 꼬리가 같고 **그 앞 글자의 받침**이 표본과 같을 때만 참이다. */
function matchesExcept(sentence: string, exceptLike: string): boolean {
  const tail = exceptLike.slice(1);
  if (!sentence.endsWith(tail) || sentence.length <= tail.length) {
    return false;
  }
  const before = sentence.at(-(tail.length + 1));
  const sample = jongseongOf(exceptLike);
  const actual = before === undefined ? null : jongseongOf(before);
  return sample !== null && actual !== null && sample === actual;
}

/**
 * **데이터로 오는 글자** — 공고 제목 · 수요기관 이름 · 운영자가 적은 메모. 문체 게이트의 경계가
 * 이 셋을 읽는다(D-8). 메모를 **평서형으로** 둔 것이 그 경계를 지게 한다: 운영자가 적은 말은
 * 이 지침의 대상이 아니므로, 경계를 걷으면 그 메모 한 줄에서 게이트가 붉어야 한다(음성 대조).
 */
const NOTICE_TITLE = '합성 공고';
const DEMAND_AGENCY_NAME = '합성 수요기관';
const OPERATOR_MEMO = '현장 설명회에 참석했다';

/**
 * **데이터 자리** — 이 게이트의 대상은 **이 제품이 쓴 문장**이고 공고 제목·기관명·운영자가 적은
 * 메모는 대상이 아니다(D-8). 그 경계를 DOM 표지가 아니라 **fixture 가 준 값**으로 가른다:
 * 표지는 저자가 달 수 있으므로 「문장을 데이터 자리로 표시한다」가 우회로가 된다.
 *
 * 값을 **지운 뒤** 문장을 끊는다 — 통째로 빼면 같은 텍스트 노드에 붙은 제품 문장까지 함께
 * 빠진다(「<제목> 입찰함에 담기」의 뒷 절).
 */
const FIXTURE_DATA_TEXTS: readonly string[] = [NOTICE_TITLE, DEMAND_AGENCY_NAME, OPERATOR_MEMO];

const withoutFixtureData = (piece: string): string =>
  FIXTURE_DATA_TEXTS.reduce((text, data) => text.split(data).join(''), piece);

/** 한 조각의 문장들 — 데이터를 지우고 끊은 뒤 한글이 든 것만 남긴다. */
function sentencesOf(piece: string): readonly string[] {
  return withoutFixtureData(piece)
    .split(new RegExp(COPY_SENTENCE_BREAK, 'u'))
    .map((one) => one.replace(new RegExp(COPY_SENTENCE_TRIM, 'u'), '').trim())
    .filter((one) => /[\uac00-\ud7a3]/u.test(one));
}

/** 한 조각에서 걸린 문체 술어 전수 — 첫 적중에서 멈추지 않는다(진단이 흐려진다). */
export function styleHitsIn(piece: string): readonly string[] {
  return sentencesOf(piece).flatMap((sentence) =>
    STYLE_SHAPES.filter(
      (shape) =>
        new RegExp(shape.source, 'u').test(sentence) &&
        !(shape.exceptLike !== undefined && matchesExcept(sentence, shape.exceptLike)),
    ).map((shape) => `[${shape.name}] ${sentence}`),
  );
}

const styleSweep = (root: ParentNode): readonly string[] =>
  piecesOf(root).flatMap((piece) => styleHitsIn(piece).map((found) => `${found} :: ${piece.trim().slice(0, 70)}`));

/**
 * **걷어 낸 문구의 정본은 이 파일이 아니다**(M17/17A 리뷰 r1 cr ③) — `display/featureNames.ts`
 * 의 `RETIRED_COPY` 하나이고, 그것을 읽는 자리가 셋이다: 이 층 · 화면 C 의 test · 소스 층
 * 게이트. 앞 판은 선언이 여기 있었고 화면 C 가 같은 글자를 **다시 적어**, 사전을 만든 바로 그
 * 이유(「글자를 각자 적으면 한두 자리가 뒤에 남는다」)가 목록 쪽에서 재현됐다.
 *
 * 금지 **꼴**이 여기 남는 것과 다르지 않다 — 꼴은 `src` 의 TS 프로그램이 읽을 수 없는 데이터라
 * 선언이 이 층에 있고, 걷어 낸 문구는 **출하 모듈에 살 수 있으므로** 거기 있는 쪽이 맞다.
 */
const RETIRED_COPY: readonly string[] = featureNames.RETIRED_COPY;

/** 한 조각에서 걸린 꼴 전수. 조각 **하나씩** 본다 — 그것이 「텍스트 노드 단위」의 구현이다. */

/** 읽기 얼굴의 재시도 — 이 harness 는 누르지 않는다(문면만 잰다). */
const noopRetry = (): void => undefined;

/**
 * 담아 둔 값의 **계약 꼴** fixture — `SavedBidView` 가 계약 타입을 받으므로(cr r2 L-4) 이 자리도
 * 응답 전체를 든다. 앞 판은 그릴 칸만 든 구조 타입이라 계약에 없는 모양으로도 초록이었다.
 */
function savedDraftRow(amountWon: number, vat: 'INCLUSIVE' | 'EXCLUSIVE'): BidDraftView {
  return {
    amountWon,
    amountCurrency: 'KRW',
    amountVatTreatment: vat,
    amountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    presentedAt: '2026-12-01T00:00:00Z',
    snapshotNoticeRevision: 1,
    snapshotTakenAt: '2026-12-01T00:00:00Z',
  };
}

function savedRecordRow(amountWon: number): BidRecordView {
  return {
    amountWon,
    amountCurrency: 'KRW',
    amountVatTreatment: 'INCLUSIVE',
    amountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    submittedAt: '2026-12-01T01:00:00Z',
    confirmedAt: '2026-12-01T01:00:00Z',
    retroactive: false,
    drawNumbers: [2, 7],
    evidenceRef: null,
    evidenceRetainUntil: null,
    memo: OPERATOR_MEMO,
  };
}

function forbiddenIn(piece: string): readonly string[] {
  return SHAPES.flatMap((shape) => {
    const hits = piece.match(new RegExp(shape.source, 'gu'));
    return hits === null ? [] : [`[${shape.name}] ${[...new Set(hits)].join(' ')}`];
  });
}

/**
 * 눈에 보이는 글자와 **보이지 않는 사유**(`title`·`aria-label`)를 조각으로 모은다.
 *
 * **먼저 인접 텍스트 노드를 합친다**(`normalize`). React 는 `<p>SET-{n}</p>` 를 **한 요소 안의
 * 텍스트 노드 둘**로 그리므로, 노드마다 따로 보면 `SET-` 과 `03` 이 각각 아무 꼴에도 걸리지
 * 않는다(실측 — 그 꼴이 두 층을 모두 지나갔다). 계약이 말한 구분자는 **요소 경계**이지 노드
 * 경계가 아니다. 합치면 한 요소 안의 보간은 한 조각이 되고, 형제 요소(「…R」 + 「-4,000원」)는
 * 여전히 갈린다 — 그 둘을 같은 자리에서 잰다.
 */
function piecesOf(root: ParentNode): readonly string[] {
  // **사본에서 합친다**(cr L-r1-3) — `normalize()` 는 DOM 을 바꾸므로 살아 있는 트리에 걸면
  // 같은 렌더를 두 번 재는 test 가 서로 다른 트리를 본다. 사본은 `title`·`aria-label` 까지
  // 함께 복제되고, 이 층이 보는 것은 텍스트와 그 둘뿐이다.
  const copy = (root as Node).cloneNode(true);
  copy.normalize();
  const pieces: string[] = [];
  const walk = (node: Node): void => {
    if (node.nodeType === node.TEXT_NODE) {
      const text = node.nodeValue ?? '';
      if (text.trim() !== '') {
        pieces.push(text);
      }
      return;
    }
    if (node instanceof Element) {
      for (const name of ['title', 'aria-label'] as const) {
        const value = node.getAttribute(name);
        if (value !== null && value.trim() !== '') {
          pieces.push(value);
        }
      }
    }
    node.childNodes.forEach(walk);
  };
  walk(copy);
  return pieces;
}

const sweep = (root: ParentNode): readonly string[] =>
  piecesOf(root).flatMap((piece) => forbiddenIn(piece).map((found) => `${found} :: ${piece.trim().slice(0, 70)}`));

/* ── 표시층 표 전수 — 모듈 집합을 디렉터리에서 유도하고 소스 층이 등식을 건다 ───────── */

const DISPLAY_MODULES: Readonly<Record<string, Readonly<Record<string, unknown>>>> = {
  'absence.ts': absence,
  'bidBoxDisplay.ts': bidBoxDisplay,
  'caseDisplay.ts': caseDisplay,
  'editSessionDisplay.ts': editSessionDisplay,
  'featureNames.ts': featureNames,
  'floorMargin.ts': floorMargin,
  'freshnessDisplay.ts': freshnessDisplay,
  'moneyDisplay.ts': moneyDisplay,
  'myBidResultDisplay.ts': myBidResultDisplay,
  'noticeDisplay.ts': noticeDisplay,
  'notificationDisplay.ts': notificationDisplay,
  'onboardingDisplay.ts': onboardingDisplay,
  'openingResultDisplay.ts': openingResultDisplay,
  'profileDisplay.ts': profileDisplay,
  'resultDisplay.ts': resultDisplay,
  'stateDisplay.ts': stateDisplay,
  'timeDisplay.ts': timeDisplay,
  'worksheetDisplay.ts': worksheetDisplay,
};

interface CopyRow {
  readonly label: string;
  readonly why?: string;
  readonly tone?: unknown;
}

/**
 * 표의 행을 **구조로** 찾는다 — `label` 이 글자인 객체가 행이다. 중첩을 따라가므로 모듈에 표를
 * 더하거나 표에 행을 더하면 자동으로 든다(깊이 상한은 데이터가 자료 구조임을 전제한다).
 */
function copyRowsOf(value: unknown, depth = 0): readonly CopyRow[] {
  if (depth > 6 || value === null || typeof value !== 'object') {
    return [];
  }
  if (Array.isArray(value)) {
    return value.flatMap((one) => copyRowsOf(one, depth + 1));
  }
  const record = value as Record<string, unknown>;
  if (typeof record.label === 'string') {
    return [{ label: record.label, why: typeof record.why === 'string' ? record.why : undefined, tone: record.tone }];
  }
  return Object.values(record).flatMap((one) => copyRowsOf(one, depth + 1));
}

const ROWS_BY_MODULE = Object.entries(DISPLAY_MODULES).map(([file, module]) => ({
  file,
  rows: Object.values(module).flatMap((one) => copyRowsOf(one)),
}));
const ALL_ROWS = ROWS_BY_MODULE.flatMap((one) => one.rows);

/** `tone` 이 있는 행은 **실제 2층 라벨**로 그린다 — 라벨은 글자, 사유는 `title` 과 sr-only 다. */
function CopyRowView({ row }: { readonly row: CopyRow }) {
  if (typeof row.tone === 'string') {
    return <StateBadge display={{ label: row.label, why: row.why, tone: row.tone as never }} />;
  }
  return (
    <span>
      <span title={row.why}>{row.label}</span>
      {row.why === undefined ? null : <span>{row.why}</span>}
    </span>
  );
}

/* ── 카드 fixture — **최소**다. 어휘 전수는 기존 DOM 게이트가 들고, 이 층은 문면만 본다 ── */

const NOTICE_NUMBER = 'SYN-M9-0';
/**
 * **제목이 없는 공고** — 그 자리에서만 공고번호가 글자로 그려진다(카드는 `title ?? noticeNumber`
 * 를 쓴다). 계약이 지명한 「공고번호가 **문장 안에 끼어** 렌더되는」 자리가 이것이다: 담기
 * 버튼의 접근 이름이 `<제목 또는 번호> 입찰함에 담기` 라, 제목이 없으면 번호가 문장에 든다.
 * fixture 어휘 단언의 **비공허 짝**이 이 번호를 쓴다.
 */
const TITLELESS_NUMBER = 'SYN-M9-9';
const CASE_NUMBER = 'SYN-M9-CASE';
const SESSION_ID = 'SYN-M9-SESSION';
const COMMAND_ID = 'SYN-M9-COMMAND';
const ROUND = '000';
const NOW = new Date('2026-11-18T00:00:00Z');
const SENTINEL = '던진 값의 원문 조각';
/** 식별자 fixture 전수 — **금지 집합 밖**임을 스윕 **앞에** 단언한다(아래 「fixture 어휘」). */
const FIXTURE_IDENTIFIERS = [NOTICE_NUMBER, TITLELESS_NUMBER, CASE_NUMBER, SESSION_ID, COMMAND_ID, ROUND] as const;

/** D-day 네 값을 **실제 마감 배지**로 그린다 — 음성 대조가 합성 글자가 아니라 렌더 결과다. */
const DEADLINE_OFFSETS_IN_DAYS = [0, 1, 14, -3] as const;

const noop = () => undefined;

/**
 * 넘김 카드의 하한 여유 fixture — **근거가 선 쪽**을 준다. 빈 자리만 그리면 그 카드의 문면
 * 절반이 미측정으로 남으므로, 아래 비공허 단언이 이 값이 실제로 재어졌는지 본다.
 */
/**
 * 근거 카드 fixture — 이 카드는 **기초금액 한 줄에서 표시층 어휘를 쓴다**(codex r2 R2 ⓐ). 그래서
 * 카드 의무 집합에 들고, 렌더 층이 그려야 그 글자가 스윕에 든다. 계약의 required 전수를 주고
 * 카드가 읽는 선택 칸은 **근거가 선 쪽**으로 준다 — 빈 자리만 그리면 문면 절반이 미측정이다.
 */
function priceRow(): BidPriceRequestResponse {
  return {
    noticeNumber: NOTICE_NUMBER,
    noticeRound: ROUND,
    correlationId: COMMAND_ID,
    strategyRevision: 1,
    currentActiveBids: 0,
    maxActiveBids: 5,
    outcome: 'NOT_REACHED',
    verdict: null,
    verdictReasonCodes: [],
    dropStage: 'WATCH_GATE',
    dropReasonCode: 'WATCH_GATE_NOT_CONFIGURED',
    noticeStatus: 'Open',
    failedWatchRuleIds: [],
    wouldNotify: false,
    inboxRecordState: 'RECORDED_NEW',
    inboxRecordNotRecordedReason: null,
    snapshotRecordState: 'RECORDED',
    snapshotNotRecordedReason: null,
    licenseVerdict: 'UNCERTAIN',
    licenseUncertainReason: 'REQUIREMENT_DATA_ABSENT',
    licenseRequirementSourceFields: [],
    licenseGroupsSatisfied: [],
    licenseGroupsMissing: [],
    licenseMissingLicenses: [],
    licenseMissingDetailState: 'NOT_APPLICABLE',
    licenseUnparsableRowCount: 0,
    licenseValidity: 'NOT_VERIFIED',
    licensePolicySource: '합성 정책 출처',
    licensePolicyEffectiveFrom: '2026-09-06',
    unjudgedAxes: ['QUAL_08_REGION'],
    baseAmountWon: 1_200_000_000,
    baseAmountBasis: 'BASE_AMOUNT',
    baseAmountResolution: 'DIRECT',
    publishedFloorRateFraction: null,
    floorRateGroundsState: 'ABSENT',
    floorShortfallState: 'NOT_COMPUTED',
    floorShortfallNotComputedReason: 'SHORTFALL_POLICY_NOT_PUBLISHED',
    mlAnalysisState: 'NOT_REACHED',
    mlUnavailableReason: null,
    confidenceState: 'NOT_AVAILABLE',
    confidenceNotAvailableReason: 'EVALUATION_NOT_REACHED_ML_STAGE',
    bidPriceMenuState: 'NOT_COMPUTED',
    bidPriceMenuNotComputedReason: 'MENU_PATH_NOT_WIRED',
    disclosures: ['YEGA_DRAWN_PRIVATELY', 'NOT_AUTO_SUBMITTED'],
  };
}

const HANDOFF_MARGIN = floorMargin.floorMarginOf({
  groundsState: 'USABLE',
  rateFraction: '0.87745',
  baseAmountWon: 1_200_000_000,
  baseAmountVatTreatment: 'INCLUSIVE',
  baseAmountCurrency: 'KRW',
  bidAmountWon: 1_100_000_000,
  bidVatTreatment: 'INCLUSIVE',
});

function noticeRow(offsetDays: number): NoticeSummary {
  return {
    noticeNumber: `${NOTICE_NUMBER}-${offsetDays}`,
    noticeRound: ROUND,
    status: 'Open',
    title: NOTICE_TITLE,
    demandAgencyName: DEMAND_AGENCY_NAME,
    noticeAgencyName: null,
    baseAmountWon: 1_200_000_000,
    baseAmountCurrency: 'KRW',
    baseAmountBasis: 'BASE_AMOUNT',
    baseAmountVatTreatment: 'INCLUSIVE',
    baseAmountProvenance: 'PUBLISHED',
    deadlineAt: new Date(NOW.getTime() + offsetDays * 24 * 60 * 60 * 1000).toISOString(),
    noticeFactsState: 'NOT_OBSERVED',
  };
}

const titlelessNotice = (): NoticeSummary => ({ ...noticeRow(0), noticeNumber: TITLELESS_NUMBER, title: null });

const suggestionRow = (offsetDays: number): SuggestedNotice => ({
  ...noticeRow(offsetDays),
  licenseVerdict: 'ELIGIBLE',
  unjudgedAxes: [],
});

const bidCaseRow = (): BidCase => ({
  caseId: 11,
  noticeNumber: CASE_NUMBER,
  noticeRound: ROUND,
  bidKind: 'REAL',
  state: 'WATCHING',
  caseVersion: 3,
  nextCheckpointKind: 'DEADLINE',
  nextCheckpointAt: '2026-12-31T16:05:00Z',
  overdue: false,
  reconciliationCandidate: false,
  // M14/14E — 공고 읽기 투영. 이 고정물은 그 축을 모델링하지 않으므로
  // 「공고 행이 없다」를 둔다(새 문면을 들이지 않는다). 카드가 그 칸을
  // 쓰기 시작하면 그 slice 가 값을 세운다.
  noticeKnown: false,
  noticeTitle: null,
  demandAgencyName: null,
  noticeAgencyName: null,
  /*
    **두 갈래가 다 그려지게 둔다**(M19/19C 수정 라운드 1 · cr MEDIUM). `'Open'` · `null` 이면
    취소 배지도 새 차수 줄도 **노드가 서지 않아** 이 게이트가 그 글자를 하나도 보지 못한다 —
    고정물의 기본값이 곧 게이트의 모집단이다. 위 셋과 달리 이 둘은 값을 세운다.
  */
  noticeStatus: 'Cancelled',
  higherNoticeRound: '001',
});

const timelineRows = (): readonly BidTimelineEntry[] => [
  {
    caseVersion: 1,
    fromState: null,
    toState: 'WATCHING',
    command: 'ADD_TO_BID_BOX',
    actorKind: 'USER',
    retroactive: false,
    occurredAt: '2026-07-15T15:00:00Z',
  },
];

const strategyRow = (): StrategyReadResponse => ({
  revision: 7,
  focusCategories: ['토목'],
  focusRegionTerms: ['서울특별시'],
  excludeRegionTerms: [],
  requiredKeywordTerms: [],
  excludeKeywordTerms: [],
});

const editSession = (strategy: StrategyReadResponse): StrategyEditSession => ({
  open: {
    session: {
      sessionId: SESSION_ID,
      state: 'WAITING_FOR_CONFIRMATION',
      field: 'MIN_BUDGET',
      sessionVersion: 2,
      expiresAt: '2026-12-31T16:05:00Z',
      strategyRevision: strategy.revision,
    },
    field: 'MIN_BUDGET',
    sent: editSessionDisplay.sentValueView('MIN_BUDGET', {
      commandId: COMMAND_ID,
      field: 'MIN_BUDGET',
      amountWon: 2_500_000_000,
    }),
  },
  inProgress: true,
  busy: false,
  isError: false,
  error: null,
  conflictCode: null,
  raw: '',
  missing: false,
  begin: noop,
  retry: noop,
  onRaw: noop,
  onSendValue: noop,
  onConfirm: noop,
  onEdit: noop,
  onCancel: noop,
  dismiss: noop,
});

/** `ResultCard` 는 `UseQueryResult` 를 받는다 — 캐스팅하지 않고 실제 `useQuery` 를 fixture 로 푼다. */
function ResultCardHarness() {
  const opening: UseQueryResult<OpeningResultView> = useQuery({
    queryKey: ['copy-gate-opening'],
    queryFn: () => Promise.reject(new Error('합성 실패')),
    retry: false,
  });
  return (
    <ul>
      <ResultCard bidCase={bidCaseRow()} opening={opening} result={{ kind: 'MISSING' }} />
    </ul>
  );
}

/** 결합 대조 — 「…R」 로 끝나는 요소와 음수 금액 요소를 **형제**로 둔다(계약이 지명한 쌍). */
function AdjacentNegativeAmount() {
  return (
    <p>
      <span>차이 금액 R</span>
      <span>-4,000원</span>
    </p>
  );
}

function renderAll() {
  const strategy = strategyRow();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const tree = (
    <>
      <ul>
        {DEADLINE_OFFSETS_IN_DAYS.map((offset) => (
          <NoticeCard key={`n${offset}`} notice={noticeRow(offset)} now={NOW} action={null} />
        ))}
        {/* 담기 버튼의 접근 이름을 **실화면과 같은 꼴**로 둔다 — 공고번호가 문장 안에 든다. */}
        <NoticeCard
          notice={titlelessNotice()}
          now={NOW}
          action={
            <Button onClick={noop} ariaLabel={`${titlelessNotice().title ?? TITLELESS_NUMBER} 입찰함에 담기`}>
              담기
            </Button>
          }
        />
        {DEADLINE_OFFSETS_IN_DAYS.map((offset) => (
          <SuggestionCard commonUnjudgedAxes={[]} key={`s${offset}`} suggestion={suggestionRow(offset)} now={NOW} action={null} />
        ))}
        <BidBoxCard bidCase={bidCaseRow()} pending={false} onSend={noop} />
      </ul>
      <ResultCardHarness />
      {/*
        **근거 카드**(M17/17D) — 기초금액 한 줄이 표시층 함수를 지나므로 카드 의무 등식이 이 자리를
        요구한다. 한 모양으로 족하다: 그 줄이 그리는 세 값 가운데 「그릴 수 없다」 두 갈래는
        `SavedBidView` 의 네 상태가 이미 그린다.
      */}
      <WorksheetGrounds price={priceRow()} />
      <WorksheetTimeline entries={timelineRows()} />
      {/*
        **13C 가 세운 카드**(머지 차례에 들어왔다). 카드 의무 등식이 이 자리를 요구한다 — 새
        카드가 생기면 문면 게이트의 모집단에 자동으로 드는 것이 그 등식의 요점이다. fixture 는
        최소이고(이 층은 문면만 본다) 하한 여유는 **근거가 선 쪽**을 준다 — 빈 자리만 그리면
        그 카드의 문면 절반이 미측정으로 남는다.
      */}
      {/*
        M14/14F — 「다시 잴 수 없다」 쪽 사유도 **이 층이 보는 문면**이다(r1 cr LOW).
        앞 판은 `marginAbsence={null}` 하나만 두고 「소스 층이 전수에서 본다」로 사유를 적었는데,
        그 층이 보는 것은 **금지 꼴**(개발 코드 · ID 토막)이고 개발 **어휘** 계열은 그 집합에
        없다 — 이 slice 가 세운 문면이 자기 검사 밖이었다. 재어진 여유와 함께 그릴 수 없으므로
        (한 자리다) 같은 카드를 **사유 쪽으로 한 번 더** 마운트한다.

        testId 가 겹치는 것은 이 층에 문제가 되지 않는다 — 이 층은 testId 로 고르지 않고
        **그려진 조각 전수**를 훑는다.

        글자를 **손으로 적지 않는다**(r2 cr LOW): 사본을 두면 화면의 사유가 바뀌어도 이 층은 옛
        글자를 본다. 조립자를 화면에서 받아 같은 글자를 먹인다.
      */}
      {/*
        **M18/18D 화면 걸음 — 공고 요약 카드.** 받은 상태로 한 번, 아직 받지 못한 상태로 한 번
        마운트한다: 두 갈래가 **서로 다른 문장**을 그리므로 한쪽만 그리면 나머지 문면이 이 층의
        모집단 밖이다(같은 카드를 사유 쪽으로 한 번 더 마운트하는 위 선례와 같은 꼴).
      */}
      <WorksheetNoticeSummary
        notice={{
          ...noticeRow(0),
          noticeFactsState: 'OBSERVED',
          awardMethodName: '적격심사제-추정가격 2억원 미만인 용역',
          briefingAt: '2026-12-18T01:30:00Z',
          briefingPlace: '평창군청 별관 2층 소회의실',
          noticeDetailUrl: null,
        }}
      />
      <WorksheetNoticeSummary notice={{ ...noticeRow(0), noticeFactsState: 'NOT_OBSERVED' }} />
      <KonepsHandoff
        link={noticeLinkOf({
          noticeNumber: TITLELESS_NUMBER,
          noticeRound: '000',
          noticeFactsState: 'NOT_OBSERVED',
        })}
        entered={{ kind: 'entered', value: 1_100_000_000 }}
        margin={HANDOFF_MARGIN}
        marginAbsence={null}
      />
      <KonepsHandoff
        link={noticeLinkOf({
          noticeNumber: TITLELESS_NUMBER,
          noticeRound: '000',
          noticeFactsState: 'NOT_OBSERVED',
        })}
        entered={{ kind: 'not-a-number' }}
        margin={null}
        marginAbsence={cannotAskHere('하한 대비 여유를 잴 수 없습니다')}
      />
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(1_050_000_000, 'INCLUSIVE') }}
        record={{ kind: 'present', row: savedRecordRow(1_050_000_000) }}
      />
      {/* **네 상태가 모두 그려진다**(codex r2 R5·R6) — 한 상태만 그리면 나머지 문장이 미측정이다. */}
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(980_000_000, 'EXCLUSIVE') }}
        record={{ kind: 'absent' }}
      />
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(980_000_000, 'EXCLUSIVE') }}
        record={{ kind: 'reading' }}
      />
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(980_000_000, 'EXCLUSIVE') }}
        record={{ kind: 'unreadable', retry: noopRetry }}
      />
      {/*
        **초안 축도 네 값이다**(cr r3 M-1). 앞 판은 네 모양 모두 초안을 `present` 로 줘서, 「값은
        없고 말만 있는」 자리의 문면이 **미측정**이었다 — 그 자리가 바로 조기 반환이 삼킨 곳이다.
      */}
      <SavedBidView draft={{ kind: 'absent' }} record={{ kind: 'unreadable', retry: noopRetry }} />
      <SavedBidView
        draft={{ kind: 'unreadable', retry: noopRetry }}
        record={{ kind: 'unreadable', retry: noopRetry }}
      />
      <SavedBidView draft={{ kind: 'reading' }} record={{ kind: 'absent' }} />
      <StrategyFieldRow field="MIN_BUDGET" strategy={strategy} disabled={false} onBegin={noop} />
      <StrategyEditPanel session={editSession(strategy)} strategy={strategy} />
      {[...screenSlots, notFoundSlot].map((slot) => (
        <ScreenPlaceholder key={slot.id} slot={slot} />
      ))}
      {ALL_ROWS.map((row, index) => (
        <CopyRowView key={`r${index}`} row={row} />
      ))}
      <AdjacentNegativeAmount />
    </>
  );
  const router = createMemoryRouter([{ path: '/', element: tree }], { initialEntries: ['/'] });
  return render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

function Thrower(): never {
  throw new Error(SENTINEL);
}

/**
 * 던지기를 **바깥에서** 끈다 — 렌더 안에서 한 번만 던지는 꼴은 설 수 없다(실측: React 가 실패한
 * 렌더를 다시 돌려 경계가 서기 **전에** 회복했다). 플래그를 test 가 쥐면 경계가 먼저 서고,
 * 그 뒤 「다시 시도」가 정말로 자리를 다시 여는지 잴 수 있다.
 */
function makeFlakyRoute() {
  const state = { shouldThrow: true };
  const Flaky = () => {
    if (state.shouldThrow) {
      throw new Error(SENTINEL);
    }
    return <p data-testid="recovered">화면이 섰습니다</p>;
  };
  return { state, Flaky };
}

function renderRouteBoundary() {
  const router = createMemoryRouter([{ path: '/', element: <Thrower />, errorElement: <RouteError /> }], {
    initialEntries: ['/'],
  });
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

/* ── 단언 ─────────────────────────────────────────────────────────────────────── */

describe('문면 게이트 — 모집단이 비지 않았다', () => {
  /**
   * **모듈 표의 값이 서로 다른가**(머지 차례의 변이 T 가 찾았다). 소스 층의 등식은 이 파일의
   * **import 선언**을 세므로, 키를 그대로 두고 **값만** 다른 모듈로 바꿔치우면 그 모듈의 행이
   * 조용히 빠지는데도 초록이었다. 값 집합의 크기로 그 자리를 닫는다.
   */
  it('넘김 카드의 하한 여유 fixture 가 실제로 재어진다', () => {
    // 재지 못한 값이면 카드가 빈 자리만 그리고 그 문면이 스윕에 닿지 않는다.
    expect(HANDOFF_MARGIN.kind).not.toBe('unmeasurable');
  });

  it('표시층 모듈 표의 값이 서로 다른 모듈이다', () => {
    const entries = Object.entries(DISPLAY_MODULES);
    expect(new Set(entries.map(([, module]) => module)).size).toBe(entries.length);
  });

  it('금지 꼴 · 표 행 · 그린 조각의 하한', () => {
    expect(SHAPES.length).toBeGreaterThanOrEqual(7);
    expect(ALL_ROWS.length).toBeGreaterThanOrEqual(100);
    expect(ROWS_BY_MODULE.filter((one) => one.rows.length > 0).length).toBeGreaterThanOrEqual(8);
    const { container } = renderAll();
    expect(piecesOf(container).length).toBeGreaterThanOrEqual(300);
  });

  it('fixture 어휘가 금지 집합 밖이다 — 면제를 만들지 않으므로 이 단언이 진단이다', () => {
    expect(FIXTURE_IDENTIFIERS.filter((one) => forbiddenIn(one).length > 0)).toEqual([]);
    // 비공허 짝: 그 어휘가 **실제로 그려진다**(집합이 비면 위 단언이 공허하다).
    const { container } = renderAll();
    const drawn = piecesOf(container).join('\u0001');
    // 제목 없는 공고의 번호는 카드 제목과 담기 버튼의 접근 이름 **둘**로 그려진다.
    expect(drawn.split(TITLELESS_NUMBER).length - 1).toBeGreaterThanOrEqual(2);
  });
});

describe('문면 게이트 — 렌더한 DOM 에 개발 코드가 0 이다', () => {
  it('카드 · 표 전수 · 빈 자리 전수', () => {
    const { container } = renderAll();
    expect(sweep(container)).toEqual([]);
  });

  it('라우트 오류 경계', () => {
    const { container } = renderRouteBoundary();
    expect(sweep(container)).toEqual([]);
  });
});

describe('문체 게이트 — 렌더한 DOM 이 한 문체로 선다 (M18/18A D-8)', () => {
  it('카드 · 표 전수 · 빈 자리 전수', () => {
    const { container } = renderAll();
    expect(styleSweep(container)).toEqual([]);
  });

  it('라우트 오류 경계', () => {
    const { container } = renderRouteBoundary();
    expect(styleSweep(container)).toEqual([]);
  });

  /**
   * **술어와 모집단이 비지 않았다.** 하한은 오늘 실측의 바닥이고(늘어나는 쪽은 자유다) 그 수가
   * 0 이면 위 두 단언이 공허하다.
   */
  it('술어 셋 · 끊는 자리 · 다듬기 집합 · 끊어 낸 문장의 하한', () => {
    expect(STYLE_SHAPES.length).toBe(3);
    // 끊는 자리와 다듬기 집합이 **한 선언**이다(D-26 · D-27). 소스 층이 이 선언을 AST 로 읽는다.
    for (const mark of ['—', ',', ';', ':', '(']) {
      expect(COPY_SENTENCE_BREAK, `끊는 자리에 ${mark} 가 없다`).toContain(mark);
    }
    expect(COPY_SENTENCE_TRIM.length).toBeGreaterThan(0);
    const { container } = renderAll();
    const sentences = piecesOf(container).flatMap((piece) => sentencesOf(piece));
    expect(sentences.length).toBeGreaterThanOrEqual(200);
  });
});

describe('문체 게이트 — 양성·음성 대조 (렌더 층)', () => {
  /** 술어 셋이 각각 **제 꼴만** 문다. 심은 세 줄이 같은 조립 경로(`styleHitsIn`)를 지난다. */
  it.each([
    ['평서형 서술', '판정하지 않는다'],
    ['해요체 서술', '정보를 채우면 더 정확히 골라드려요'],
    ['「십시오」·「하세요」', '금액을 직접 입력하십시오.'],
  ])('심은 %s 한 줄이 붉는다', (name, planted) => {
    const hits = styleHitsIn(planted);
    expect(hits.length, `${planted} 가 어느 술어에도 걸리지 않았다`).toBeGreaterThan(0);
    expect(hits.some((one) => one.startsWith(`[${name}]`)), `${name} 이 아니라 ${hits.join(' / ')} 로 걸렸다`).toBe(true);
  });

  /**
   * **줄표 앞의 절도 같은 술어를 받는다**(D-14). 마지막 절을 지침의 꼴로 고치고 앞 절을 평서형으로
   * 두는 것이 이 게이트의 우회로였다 — 앞 판의 술어는 그 줄을 지나쳤다.
   */
  it.each([
    ['줄표', '낙찰자가 없다 — 판정하지 못한 것과 다릅니다'],
    ['쉼표', '낙찰자가 없다, 판정하지 못한 것과 다릅니다'],
    ['쌍점', '낙찰자가 없다: 판정하지 못한 것과 다릅니다'],
    ['쌍반점', '낙찰자가 없다; 판정하지 못한 것과 다릅니다'],
    ['여는 괄호', '낙찰자가 없다(판정하지 못한 것과 다릅니다)'],
  ])('마지막 절만 고친 줄이 붉는다 — %s 앞 절을 본다', (_mark, planted) => {
    const hits = styleHitsIn(planted);
    expect(hits).toHaveLength(1);
    expect(hits[0]).toContain('[평서형 서술]');
    expect(hits[0]).toContain('낙찰자가 없다');
  });

  /**
   * **표본 전수가 선언의 판정과 같다**(D-32 · cr r2 LOW B). 이 표가 두 층을 묶는 등식이고,
   * 소스 층이 **같은 선언을 AST 로 읽어** 같은 주장을 든다 — 로직이 두 벌인 동안 그 등식이
   * 「같은 표본에 같은 판정」을 지킨다.
   *
   * 표본에는 **다듬기 집합이 없으면 조용해지는 둘**이 있다(D-32 · 낫표로 끝나는 절 · 괄호로 싼
   * 절). 그 집합을 공백만 깎는 꼴로 바꿔치우면 이 단언이 붉는다.
   */
  it.each(COPY_STYLE_SAMPLES)('표본의 판정이 선언과 같다 — $text', ({ text, shapes }) => {
    const expected = shapes === '' ? [] : shapes.split(' · ');
    const names = styleHitsIn(text).map((one) => /^\[([^\]]+)\]/u.exec(one)?.[1] ?? '');
    expect([...new Set(names)].sort()).toEqual([...expected].sort());
  });

  /** 표본 집합이 **두 쪽을 다** 든다 — 한쪽만 있으면 위 전수가 반쪽이다. */
  it('표본에 걸리는 것과 걸리지 않는 것이 함께 있다', () => {
    const hit = COPY_STYLE_SAMPLES.filter((one) => one.shapes !== '');
    const kept = COPY_STYLE_SAMPLES.filter((one) => one.shapes === '');
    expect(hit.length).toBeGreaterThanOrEqual(10);
    expect(kept.length).toBeGreaterThanOrEqual(4);
    // 술어 셋이 **각각** 표본에 적어도 한 번 선다 — 축 하나가 비면 그 축의 등식이 공허하다.
    for (const shape of STYLE_SHAPES) {
      expect(hit.some((one) => one.shapes.includes(shape.name)), shape.name).toBe(true);
    }
  });

  /**
   * **다듬기 집합이 일을 한다**(D-32). 끝 기호를 깎아야만 서는 문장 둘이고, 그 집합을 공백만
   * 깎는 꼴로 바꿔치우면 **이 둘이 조용해진다**(변이로 실측). 「비면 던진다」가 재지 못하는 자리다.
   */
  it.each([
    '값이 없다」',
    '(판정하지 않는다)',
    '판정하지 않는다…',
    '값이 없다~',
    // 열거를 성질로 바꾼 뒤 함께 닫히는 셋(D-37 · vr L-1).
    '값이 없다”',
    '값이 없다*',
    '값이 없다⋯',
  ])(
    '끝 기호를 깎아야 서는 문장이 붉는다 — %s',
    (planted) => {
      const hits = styleHitsIn(planted);
      expect(hits.length).toBeGreaterThan(0);
      expect(hits[0]).toContain('[평서형 서술]');
    },
  );

  /** 지침이 쓰라고 한 꼴은 걸리지 않는다 — 넓어지는 변이는 이쪽이 잡는다. */
  it('지침의 꼴 넷이 걸리지 않는다', () => {
    const kept = [
      '아직 받지 못했습니다',
      '금액을 직접 입력해 주세요',
      '로그아웃하시겠습니까?',
      '담기 · 다시 불러오기 · 판정 보류',
      '이 금액은 그 추첨이 기초금액과 같게 뽑혀도 하한에 못 미칩니다. 공고문에서 직접 확인해 주세요',
    ];
    expect(kept.filter((one) => styleHitsIn(one).length > 0)).toEqual([]);
  });

  /**
   * **데이터 자리는 대상이 아니다**(D-8) — 그 경계가 fixture 가 준 값에서 온다. 운영자가 적은
   * 메모는 평서형이고, 경계가 그것을 지워야 이 단언이 선다.
   *
   * **경계가 공허하지 않다**: 같은 글자를 fixture 밖에서 주면 붉는다. 즉 면제는 「메모라고
   * 표시했으니까」가 아니라 「그 값이 fixture 가 준 데이터이니까」다.
   */
  it('운영자 메모는 걸리지 않고, 같은 글자가 데이터 밖에 서면 걸린다', () => {
    expect(OPERATOR_MEMO).toMatch(/[^니]다$/u);
    expect(styleHitsIn(OPERATOR_MEMO)).toEqual([]);
    expect(styleHitsIn(`메모: ${OPERATOR_MEMO}`)).toEqual([]);
    // 데이터 밖의 같은 꼴 — 한 글자만 다르게 해도 경계를 지나지 못한다.
    expect(styleHitsIn('현장 설명회에 참석했다고 적었다').length).toBeGreaterThan(0);
  });

  /** 데이터를 **지우고** 끊으므로 같은 노드에 붙은 제품 문장은 그대로 재어진다. */
  it('데이터 옆의 제품 문장은 경계를 지나지 않는다', () => {
    const hits = styleHitsIn(`${NOTICE_TITLE} 입찰함에 담았다`);
    expect(hits.length).toBeGreaterThan(0);
    expect(hits[0]).toContain('[평서형 서술]');
  });
});

describe('문면 게이트 — 라우트 경계가 던진 값의 원문을 보이지 않는다', () => {
  it('원문 조각이 그려지지 않고 다시 시도가 있다', () => {
    renderRouteBoundary();
    const boundary = screen.getByTestId('route-error');
    expect(boundary.textContent ?? '').not.toContain(SENTINEL);
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeDefined();
  });
});

describe('라우트 오류 — 「다시 시도」가 자리를 다시 연다', () => {
  it('던지기를 끈 뒤 누르면 화면이 선다', async () => {
    const { state, Flaky } = makeFlakyRoute();
    const router = createMemoryRouter([{ path: '/', element: <Flaky />, errorElement: <RouteError /> }], {
      initialEntries: ['/'],
    });
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );
    expect(screen.getByTestId('route-error')).toBeDefined();
    state.shouldThrow = false;
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByTestId('recovered')).toBeDefined();
  });

  /**
   * 음성 대조 — **다른 test 에** 둔다. 한 test 안에서 두 번 그리면 `render` 가 돌려주는 질의가
   * `document.body` 에 묶여 앞 렌더가 남긴 자리를 집는다(실측). 그 함정이 이 저장소의 공유
   * 하네스에서 이미 한 번 섰다.
   */
  it('던지기가 그대로면 눌러도 경계가 남는다', () => {
    const { Flaky } = makeFlakyRoute();
    const router = createMemoryRouter([{ path: '/', element: <Flaky />, errorElement: <RouteError /> }], {
      initialEntries: ['/'],
    });
    render(<RouterProvider router={router} />);
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));
    expect(screen.getByTestId('route-error')).toBeDefined();
    expect(screen.queryByTestId('recovered')).toBeNull();
  });
});

describe('문면 — 걷어 낸 내부 용어가 그 자리에 돌아오지 않는다', () => {
  /**
   * 금지 **꼴**은 개발 코드를 잡지만 내부 용어(「배선」·「커널」 같은 말)는 열거할 수 없다 — 그
   * 판단은 사람의 것이다. 그래서 이 slice 가 고친 자리만 **축어로** 잠근다. 일반 축은 열지 않는다.
   */
  /**
   * 탐색 라벨의 **머리 글자**는 금지 꼴이 아니다 — 「A 」는 개발 코드가 아니라 요구표의 화면
   * 구분을 화면에 흘린 것이다. 꼴로는 잡히지 않으므로 자리 표에 **직접** 거는 술어를 둔다.
   */
  it('자리 표 라벨이 요구표의 머리 글자로 시작하지 않는다', () => {
    const slots = [...screenSlots, notFoundSlot];
    // 비공허: 자리 표가 비면 아래 단언이 공허하다.
    expect(slots.length).toBeGreaterThanOrEqual(7);
    expect(slots.filter((slot) => /^[A-Z] /u.test(slot.label)).map((slot) => slot.id)).toEqual([]);
  });

  it('표시층의 고친 행들', () => {
    const fixed = [
      resultDisplay.RESULT_PENDING_SLOTS[0]?.why ?? '',
      resultDisplay.RESULT_PENDING_SLOTS[1]?.why ?? '',
      worksheetDisplay.BID_PRICE_MENU_REASON_DISPLAY.MENU_PATH_NOT_WIRED.label,
      worksheetDisplay.BID_PRICE_MENU_REASON_DISPLAY.MENU_PATH_NOT_WIRED.why ?? '',
      worksheetDisplay.ML_UNAVAILABLE_REASON_DISPLAY.UNSUPPORTED_SCHEMA.label,
      myBidResultDisplay.RECONCILIATION_BLOCKER_DISPLAY.OPERATOR_NAME_NORMALIZES_TO_EMPTY.why ?? '',
      myBidResultDisplay.RECONCILIATION_BLOCKER_DISPLAY.WINNER_NAME_NORMALIZES_TO_EMPTY.why ?? '',
    ];
    for (const term of ['배선', '커널', '스키마', '토큰']) {
      expect(fixed.filter((one) => one.includes(term))).toEqual([]);
    }
    /**
     * **영구 부재 단언도 돌아오면 안 된다**(cr MED-2 · 수정 라운드 1 의 변이 Q 가 찾았다).
     * 그 문장은 내부 용어가 아니라 **장부와 어긋나는 주장**이라 어느 꼴도 잡지 못한다 —
     * 되돌리는 변이가 조용히 초록이었다. 두 자리 모두 「나중에 오는 자리」이므로(하나는 채택
     * 뒤 구현 대기, 하나는 후속 분류) 그 주장만 축어로 막는다.
     */
    for (const claim of ['나중에 생기는 자리가 아닙니다', '영영', '다루지 않는 자리입니다']) {
      expect(fixed.filter((one) => one.includes(claim))).toEqual([]);
    }
    // 비공허: 고친 행이 비어 있지 않다(빈 글자는 어느 금지 어휘도 담지 않아 위 단언이 공허하다).
    expect(fixed.filter((one) => one.trim() === '')).toEqual([]);
  });
});

describe('문면 게이트 — 양성·음성 대조', () => {
  it('심은 문면 하나가 그려지면 붉는다', () => {
    const { container } = render(<p>{`사유는 ${'SET'}-03 이다`}</p>);
    expect(sweep(container).length).toBeGreaterThan(0);
  });

  /**
   * **맨 slice 토막의 양성·음성**(cr MED-1). 이 slice 가 지운 문장의 뒷 절(「7A 는 자리만 둔다」)이
   * 앞 판의 꼴 여섯을 모두 지나갔다 — 그 자리를 심은 문면으로 잠근다.
   */
  it('맨 slice 토막이 심어지면 붉는다', () => {
    const { container } = render(<p>이 화면은 7E 에서 섭니다. 7A 는 자리만 둡니다.</p>);
    expect(sweep(container).length).toBeGreaterThan(0);
  });

  it('맨 slice 토막 꼴이 수량·금액·D-day 를 물지 않는다', () => {
    const notTokens = ['3안', '4.2억', '12건', '1,200,000,000원', 'D-0', 'D+3', '44px', '1GB', '4 / 8 완료'];
    expect(notTokens.filter((one) => forbiddenIn(one).length > 0)).toEqual([]);
  });

  it('D-day 네 값이 실제 배지로 그려지고 걸리지 않는다', () => {
    const { container } = renderAll();
    const drawn = piecesOf(container);
    /*
      **기대 글자를 손으로 적지 않는다**(M18/18R-2 · 계약 D-7 · 사후 리뷰 L-5). 앞 판은 당일의
      글자(`'오늘'`)만 사본으로 들었고 — 표시 함수가 그 글자의 출처인데 그 한 칸만 손으로 적혀
      있었다. 도장의 큰 글자는 그 함수가 내는 값이므로 **거기서 뽑는다**: 함수를 고치면 이 단언이
      새 글자를 요구하고, 사본이 남아 옛 글자를 요구하는 일이 없다.
    */
    for (const offset of DEADLINE_OFFSETS_IN_DAYS) {
      // 입력은 **그려진 카드가 받은 그 값**이다 — 식을 다시 적지 않는다.
      const stamp = timeDisplay.deadlineStampOf(noticeRow(offset).deadlineAt, NOW);
      expect(stamp.shape, `${offset}일 뒤가 도장 꼴이 아니다`).toBe('stamp');
      const expected = stamp.shape === 'stamp' ? stamp.day : '';
      expect(expected).not.toBe('');
      expect(drawn.some((piece) => piece.includes(expected)), `${offset}일: ${expected}`).toBe(true);
    }
  });

  /**
   * **보간 대조**(v H-1). 한 요소 **안**의 보간은 React 가 텍스트 노드 둘로 그린다 — 노드마다
   * 따로 보면 어느 쪽도 꼴에 걸리지 않아 두 층이 모두 초록이었다(실측). 합치면 붉는다.
   *
   * 이 대조와 아래 결합 대조는 **반대 방향**이라 짝으로 둔다: 요소 **안**은 합쳐야 하고 요소
   * **사이**는 갈라야 한다. 한쪽만 재면 고치는 사람이 다른 쪽을 깨뜨린다.
   */
  it('보간 대조 — 한 요소 안의 보간은 합쳐져 붉는다', () => {
    const code = '03';
    const { container } = render(<p>이 주소는 SET-{code} 에 따라 화면이 없습니다.</p>);
    expect(sweep(container).length).toBeGreaterThan(0);
  });

  it('결합 대조 — 이어붙이면 붉고 노드 단위로는 초록이다', () => {
    const { container } = render(<AdjacentNegativeAmount />);
    const drawn = piecesOf(container);
    expect(forbiddenIn(drawn.join('')).length).toBeGreaterThan(0);
    expect(drawn.flatMap(forbiddenIn)).toEqual([]);
  });

  it('상류 하네스 공고번호는 양성이다 — 그려지면 붉는다', () => {
    const { container } = render(<p>담기: SYN-M9-OPEN-REBID 공고</p>);
    expect(sweep(container).length).toBeGreaterThan(0);
  });
});

describe('문면 게이트 — 이 slice 가 바꾼 문면이 스윕에 닿는다', () => {
  it('도달 단언 — 바꾼 자리의 글자가 그려진 조각에 있다', () => {
    const { container } = renderAll();
    const drawn = piecesOf(container).join('\u0001');
    const changed = [
      resultDisplay.RESULT_PENDING_SLOTS[0]?.why,
      resultDisplay.RESULT_PENDING_SLOTS[1]?.why,
      worksheetDisplay.BID_PRICE_MENU_REASON_DISPLAY.MENU_PATH_NOT_WIRED.label,
      worksheetDisplay.BID_PRICE_MENU_REASON_DISPLAY.MENU_PATH_NOT_WIRED.why,
      myBidResultDisplay.RECONCILIATION_BLOCKER_DISPLAY.OPERATOR_NAME_NORMALIZES_TO_EMPTY.why,
      myBidResultDisplay.RECONCILIATION_BLOCKER_DISPLAY.WINNER_NAME_NORMALIZES_TO_EMPTY.why,
      worksheetDisplay.ML_UNAVAILABLE_REASON_DISPLAY.UNSUPPORTED_SCHEMA.label,
      ...screenSlots.map((slot) => slot.label),
    ];
    expect(changed.filter((one) => one === undefined)).toEqual([]);
    expect(changed.filter((one) => one !== undefined && !drawn.includes(one))).toEqual([]);
  });
});

/* ── M17/17A — 기능 이름은 사전에서 나오고 옛 이름은 돌아오지 않는다 ─────────────── */

/**
 * 사전을 읽는 **여섯 자리**. 키를 손으로 적고 **없으면 던진다** — `표[k] ?? k` 꼴로 뽑으면 그
 * 자리가 사전을 읽지 않게 된 날에도 단언이 기대값을 스스로 만들어 초록이 된다.
 *
 * `kind` 는 자리가 **이름씨를 쓰는지 문장을 쓰는지**다 — 아래 두 단언이 그것으로 갈라 읽고,
 * 자리가 늘어도 분류를 손으로 다시 세지 않는다.
 */
function groundsCheckCopySites(): readonly {
  readonly where: string;
  readonly kind: 'name' | 'sentence';
  readonly expected: string;
  readonly text: string;
}[] {
  const nextAction = caseDisplay.nextActionOf('WATCHING');
  if (nextAction === null) {
    throw new Error('담긴 건의 다음 행동이 없다 — 버튼 이름을 잴 자리가 사라졌다');
  }
  const strategyWhy = editSessionDisplay.STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.why;
  if (strategyWhy === undefined) {
    throw new Error('여력 상한 칸에 사유가 없다 — 기능 이름을 잴 자리가 사라졌다');
  }
  const { GROUNDS_CHECK_NAME, GROUNDS_CHECK_VERB_STEM, GROUNDS_CHECKED_STATE_NAME, GROUNDS_CHECKED_COMMAND_NAME } =
    featureNames;
  return [
    { where: '다음 행동 버튼', kind: 'name', expected: GROUNDS_CHECK_NAME, text: nextAction.label },
    {
      where: '알림 종류',
      kind: 'name',
      expected: GROUNDS_CHECK_NAME,
      text: notificationDisplay.NOTIFICATION_KIND_DISPLAY.BID_PRICE_REQUEST_RECORDED.label,
    },
    // 계약 갱신 ① — 상태 라벨과 입찰함 탭이 **같은 글자**를 쓴다(둘이 갈리면 한 건이 화면마다
    // 다른 이름으로 불린다). 타임라인 명령은 같은 기능의 과거형이다.
    {
      where: '건 상태 라벨',
      kind: 'name',
      expected: GROUNDS_CHECKED_STATE_NAME,
      text: caseDisplay.BID_CASE_STATE_DISPLAY.PRICE_RECEIVED.label,
    },
    {
      where: '입찰함 상태 탭',
      kind: 'name',
      expected: GROUNDS_CHECKED_STATE_NAME,
      text: bidBoxTabLabelOf('price-received'),
    },
    {
      where: '타임라인 명령',
      kind: 'name',
      expected: GROUNDS_CHECKED_COMMAND_NAME,
      text: caseDisplay.BID_COMMAND_DISPLAY.RECEIVE_PRICE_MENU.label,
    },
    { where: '전략 칸의 사유', kind: 'sentence', expected: GROUNDS_CHECK_VERB_STEM, text: strategyWhy },
    {
      where: '워크시트의 빈 자리 사유',
      kind: 'sentence',
      expected: GROUNDS_CHECK_VERB_STEM,
      text: cannotAskHere('하한 대비 여유를 잴 수 없습니다'),
    },
  ];
}

/** 탭 표에서 한 줄을 **집어 꺼낸다** — 없으면 던진다(폴백으로 기대값을 짓지 않는다). */
function bidBoxTabLabelOf(id: string): string {
  const tab = bidBoxDisplay.BID_BOX_TABS.find((one) => one.id === id);
  if (tab === undefined) {
    throw new Error(`입찰함 탭 ${id} 가 없다 — 이름을 잴 자리가 사라졌다`);
  }
  return tab.label;
}

describe('문면 — 기능 이름이 사전 한 자리에서 나온다 (17A D-1·D-3 · 계약 갱신 ①)', () => {
  it('사전의 네 꼴과 금지 목록이 비어 있지 않다 — 비면 아래 단언이 공허하다', () => {
    for (const [name, value] of Object.entries({
      GROUNDS_CHECK_NAME: featureNames.GROUNDS_CHECK_NAME,
      GROUNDS_CHECK_VERB_STEM: featureNames.GROUNDS_CHECK_VERB_STEM,
      GROUNDS_CHECKED_STATE_NAME: featureNames.GROUNDS_CHECKED_STATE_NAME,
      GROUNDS_CHECKED_COMMAND_NAME: featureNames.GROUNDS_CHECKED_COMMAND_NAME,
    })) {
      expect(value.length, `${name} 이 비었다`).toBeGreaterThan(0);
    }
    expect(RETIRED_COPY.length).toBeGreaterThan(0);
  });

  /**
   * **글자를 잠근다**(cr ⑦). 아래 자리들은 사전을 읽으므로 「자리가 사전을 담는가」는 구성상
   * 참이다 — 사전 자신이 틀려도 초록이다. 그래서 이 층에 **리터럴 한 줄**을 둔다(journey 레인의
   * 리터럴은 가장 느린 레인이라 `npm run test` 만 도는 자리를 덮지 못한다).
   */
  it('사전의 글자가 이것이다', () => {
    expect(featureNames.GROUNDS_CHECK_NAME).toBe('자격·하한 근거 확인');
    expect(featureNames.GROUNDS_CHECK_VERB_STEM).toBe('자격·하한 근거를 확인');
    expect(featureNames.GROUNDS_CHECKED_STATE_NAME).toBe('근거 확인함');
    expect(featureNames.GROUNDS_CHECKED_COMMAND_NAME).toBe('자격·하한 근거 확인함');
  });

  /**
   * **사전의 이름들이 한 기능을 가리킨다**(cr ⑧ · r2 cr ⑤ — `featureNames.ts` 의 KDoc 이 주장하는
   * 그 단언). 한쪽만 바꾸면 화면이 한 기능을 두 이름으로 부르는데 앞 판은 unit 층 전부가
   * 초록이었다.
   *
   * **상태 이름만 약한 줄기를 받는다**: 「근거 확인함」은 탭 줄에 들어가야 해서 「자격·하한」을
   * **줄인 꼴**이다(탭 여덟이 한 줄에 선다). 앞 판은 test 이름이 「둘」인데 본문이 셋을 보고
   * 넷째는 말없이 빠져 있어, 그 줄임이 의도인지 빠뜨린 것인지 이 파일만 읽어서는 알 수 없었다.
   */
  it('사전의 이름들이 공통 줄기를 나눈다', () => {
    const core = '자격·하한 근거';
    expect(featureNames.GROUNDS_CHECK_NAME).toContain(core);
    expect(featureNames.GROUNDS_CHECK_VERB_STEM).toContain(core);
    expect(featureNames.GROUNDS_CHECKED_COMMAND_NAME).toContain(core);
    expect(featureNames.GROUNDS_CHECKED_STATE_NAME).toContain('근거');
  });

  /**
   * **명령과 상태가 한 사건을 한 말로 부른다**(r2 cr ⑧). 명령이 그 상태를 만드는데 앞 판은
   * 명령이 「받음」(피동)이고 상태가 「확인함」(능동)이었다 — 계약 갱신 ① 이 막으려던 바로 그
   * 꼴이고 크기만 작다. 타임라인의 다른 줄도 전부 운영자 쪽 능동태다.
   */
  it('타임라인 명령과 상태 이름의 태가 같다', () => {
    for (const name of [featureNames.GROUNDS_CHECKED_COMMAND_NAME, featureNames.GROUNDS_CHECKED_STATE_NAME]) {
      expect(name, `${name}: 능동태로 맺지 않는다`).toMatch(/확인함$/u);
    }
  });

  it.each(['name', 'sentence'] as const)('%s 쪽 자리가 사전의 그 꼴을 담는다', (kind) => {
    const sites = groundsCheckCopySites().filter((one) => one.kind === kind);
    expect(sites.length, `${kind} 자리가 0 이면 공허하다`).toBeGreaterThan(0);
    expect(sites.filter((one) => !one.text.includes(one.expected)).map((one) => one.where)).toEqual([]);
  });

  it('표시층 표 어디에도 걷어 낸 문구가 없다', () => {
    const hit = ALL_ROWS.flatMap((row) =>
      [row.label, row.why ?? ''].flatMap((text) =>
        RETIRED_COPY.filter((old) => text.includes(old)).map((old) => `${old} :: ${text}`),
      ),
    );
    expect(hit).toEqual([]);
  });

  /**
   * **그려진 조각**에서 잰다 — 표를 비켜 런타임에 조립한 글자도 여기서 걸린다. 비공허는 새
   * 이름이 같은 렌더에 실제로 그려졌음으로 든다(아무것도 안 그렸으면 부재는 거저 참이다).
   */
  it('그려진 화면 어디에도 걷어 낸 문구가 없다', () => {
    const { container } = renderAll();
    const drawn = piecesOf(container);
    for (const name of [featureNames.GROUNDS_CHECK_NAME, featureNames.GROUNDS_CHECKED_STATE_NAME]) {
      expect(
        drawn.some((piece) => piece.includes(name)),
        `${name} 이 한 조각도 그려지지 않았다 — 부재 단언이 공허하다`,
      ).toBe(true);
    }
    expect(
      drawn.flatMap((piece) => RETIRED_COPY.filter((old) => piece.includes(old)).map((old) => `${old} :: ${piece}`)),
    ).toEqual([]);
  });

  /**
   * **음성 대조** — 목록이 넓어져 남겨 두기로 한 어휘까지 물면 그것도 결함이다. 「투찰가 3안」은
   * 아직 산출하지 않는 값의 이름, 「투찰가」는 운영자가 자기 금액을 적는 카드의 주제어, 나머지
   * 둘은 **실제 금액 칸**이다.
   */
  it('금지 목록이 남겨 둔 어휘를 물지 않는다', () => {
    for (const kept of ['투찰가 3안', '투찰가', '잠정 1위 투찰가', '내 투찰가', '진행 중 투찰 건수']) {
      expect(RETIRED_COPY.filter((old) => kept.includes(old)), `${kept} 가 금지 목록에 걸렸다`).toEqual([]);
    }
  });
});
