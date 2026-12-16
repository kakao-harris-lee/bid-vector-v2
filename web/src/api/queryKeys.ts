import type { components } from './generated/operator-api';
import type { SuggestionOrder } from './queries';

type BidKind = components['schemas']['BidCase']['bidKind'];

/**
 * 서버 상태 질의 키의 **한 자리**(CR r1 L-7).
 *
 * 앞 판은 `['bid-cases', 'REAL']` 을 화면 셋(B·C·D)에 **리터럴로 복제**했다. 한쪽을 고치면
 * 캐시가 조용히 갈리고 **무효화가 다른 화면에 닿지 않는다** — 담기·전이가 서로의 목록을 갱신하지
 * 못하는 꼴이다. 전략 키는 이미 내보내 공유했으므로 이 축만 남아 있던 복제였다.
 */
export function bidCasesQueryKey(kind: BidKind): readonly [string, BidKind] {
  return ['bid-cases', kind];
}

/**
 * 뺀 건만 모아 읽는 둘째 질의(M18/18E 화면 걸음 D-11) — **그 자리와 무효화가 같은 키를 쓴다**.
 *
 * 형제와 같은 사유로 여기 둔다: 리터럴을 두 자리에 두면 쓰기 뒤의 무효화가 읽는 자리에 닿지
 * 않는 꼴이 생긴다(D-35 · cr L-4 가 그 목록에서 이 키를 빠뜨린 자리를 잡았다).
 */
export function removedCasesQueryKey(kind: BidKind): readonly [string, BidKind] {
  return ['bid-cases-removed', kind];
}

/**
 * 공고 하나의 개찰 결과(M7/7E-3a). 키가 **번호와 차수 둘 다**인 이유는 공고의 신원이 그
 * 쌍이기 때문이다 — 번호만 키로 두면 차수가 다른 공고의 답이 서로를 덮는다.
 */
export function openingResultQueryKey(
  noticeNumber: string,
  noticeRound: string,
): readonly [string, string, string] {
  return ['opening-result', noticeNumber, noticeRound];
}

/**
 * 제안 목록 — **차례가 키의 한 칸**이다(M18/18C 화면 걸음 · 계약 D-3).
 *
 * 다른 차례의 응답이 같은 칸에 앉으면 화면이 옛 차례를 새 차례로 보인다. **처음 가는** 차례의
 * 칸에는 캐시된 장이 없어 읽는 중 얼굴이 서고, 그것이 **D-8 의 답**이기도 하다.
 *
 * **되돌아가는 길은 다르다**: 이미 읽은 차례로 돌아오면 그 칸에 장이 있어 **그것이 먼저 그려진다**
 * — 그리고 그것은 **그 차례의 것**이라 D-8 을 깨지 않는다(옛 차례를 새 차례로 보이는 일이 없다).
 */
export function suggestionsQueryKey(order: SuggestionOrder): readonly [string, SuggestionOrder] {
  return ['suggestions', order];
}

/** 알림함 한 페이지(M7/7E-3a) — 읽음 처리가 무효화하는 자리다. */
export const NOTIFICATIONS_QUERY_KEY: readonly [string] = ['notifications'];

/**
 * 셸 탐색의 **안 읽음 배지**(M13/13B) — 알림함 목록과 **다른 질의**다.
 *
 * 왜 나누는가: 배지가 읽는 값은 `X-Unread-Count`(계정의 안읽음 **전수**)이고 목록의 필터·쪽
 * 꼴과 무관하다. 목록 질의를 그대로 쓰면 알림함이 쪽 꼴을 바꾸는 날 배지가 함께 흔들린다 —
 * 배지는 셸에 있어 **어느 화면에서나** 서는 값이다.
 *
 * **그런데 키는 목록 키의 접두 아래에 둔다.** react-query 의 무효화가 접두로 번지므로, 읽음
 * 쓰기가 이미 거는 `invalidateQueries({ queryKey: NOTIFICATIONS_QUERY_KEY })` 가 배지까지
 * 닿는다 — 「성공하면 배지가 줄고 실패하면 그대로」가 배선이 아니라 **구조**로 선다. 그 접두
 * 관계는 짝 test 가 잠근다.
 */
export function notificationsUnreadQueryKey(): readonly [string, string] {
  return [...NOTIFICATIONS_QUERY_KEY, 'unread'];
}

/**
 * 프로필 한 벌(M7/7E-2b). 화면 둘(설정 · 시작하기 마법사)과 **셸의 사업자명**이 같은 자리를
 * 쓴다 — 쓰기의 무효화가 셸까지 닿는 것이 그래서 구조다.
 *
 * M14/14A 에 `screens/profileWrites` 에서 이 파일로 옮겼다. 질의 키의 한 자리가 여기라고
 * 적어 두고 한 축만 화면 쪽에 남겨 두면, 그 축을 쓰는 새 자리가 화면을 import 해야 한다.
 */
export const PROFILE_QUERY_KEY: readonly [string] = ['profile'];

/**
 * 내 입찰 결과(M7/7E-3b) — 건별과 집계가 **한 응답**이라 키도 하나다.
 *
 * **인자가 없다**: 계약에 질의 인자가 없고 주체는 세션 계정이 정한다. 계정을 키에 섞으면
 * 화면이 주체를 아는 척하게 되고, 그 값이 틀려도 캐시는 조용히 갈린다.
 */
export const MY_BID_RESULTS_QUERY_KEY: readonly [string] = ['my-bid-results'];

/**
 * 수집 신선도(M17/17C) — **화면 셋이 공유한다**(M18/18B D-2′).
 *
 * 앞 판은 오늘의 공고 하나가 리터럴로 들었다. 이 slice 가 결과와 입찰함에 같은 줄을 세우므로
 * 리터럴이 **셋**이 될 자리였고, 그것이 `bidCasesQueryKey` 가 닫은 바로 그 사고의 모양이다 —
 * 한쪽을 고치면 캐시가 조용히 갈리고 무효화가 다른 화면에 닿지 않는다.
 *
 * **인자가 없다**: 계약에 질의 인자가 없고 응답이 **계정마다 같다**(그 operation 의 설명이
 * 그렇게 적는다) — 계정을 키에 섞으면 세 화면이 서로의 답을 못 쓴다.
 */
export const DATA_FRESHNESS_QUERY_KEY: readonly [string] = ['data-freshness'];
