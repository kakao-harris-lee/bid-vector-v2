import { useQuery } from '@tanstack/react-query';

import { readDataFreshness } from '../api/queries';
import { DATA_FRESHNESS_QUERY_KEY } from '../api/queryKeys';
import {
  branchFreshnessTextOf,
  OPENING_FRESHNESS_UNKNOWN_TEXT,
  openingBranchOf,
} from '../display/freshnessDisplay';

/**
 * **「개찰 결과가 어디까지 반영됐는가」 한 줄**(M18/18B D-2′ · 운영자의 UX·운영성 리뷰).
 *
 * 서버가 이미 주는 사실인데 **오늘의 공고에만** 서 있었다. 결과와 입찰함은 개찰 축의 데이터를
 * 보이는 화면이고, 그 수집이 뒤처진 날 두 화면은 **아무 말도 하지 않았다** — 운영자에게는
 * 「아직 안 들어왔다」와 「내 건이 그렇다」가 같은 얼굴이었다.
 *
 * **새 계산을 짓지 않는다**: 문면은 오늘의 공고가 이미 쓰는 표시 함수([branchFreshnessTextOf])가
 * 그대로 내고, 이 컴포넌트가 하는 일은 **자기 갈래를 고르는 것**과 못 읽었을 때 말하는 것뿐이다.
 *
 * **한 컴포넌트인 이유**: 두 화면에 같은 모양의 줄을 각자 적으면 중복 래칫의 8줄 창에 걸리고,
 * 그보다 먼저 한쪽만 고쳐지는 날이 온다. 질의도 한 자리에서 나간다(`DATA_FRESHNESS_QUERY_KEY`).
 *
 * `role="status"`(= `aria-live="polite"`)다 — 이 줄은 **조회로 늦게 도착하고 다시 바뀐다**.
 * 조용히 바뀌면 화면을 보지 않는 사람에게는 바뀌지 않은 것과 같다(오늘의 공고와 같은 관례).
 *
 * **두 갈래를 다 그리지 않는다**: 계약이 갈래 전수를 싣지만 이 두 화면이 답하는 물음은 개찰
 * 축이다. 공고 수집까지 그리면 결과 화면이 자기가 답하지 않는 물음에 답한다.
 */
export function FreshnessLine({ testId }: { readonly testId: string }) {
  const freshness = useQuery({ queryKey: DATA_FRESHNESS_QUERY_KEY, queryFn: readDataFreshness });
  const branch = openingBranchOf(freshness.data);

  /*
    **못 읽었으면 말한다** — 오늘의 공고가 침묵하는 것과 **다른 판단**이다(D-2′).

    그쪽은 목록 자체가 「언제 것인가」의 답을 들고 있어 모르는 것을 신선으로 보이는 쪽이 더
    나쁘다. 이 두 화면에서는 반대다: 결과가 비어 있는 까닭이 이 줄이라, 침묵이 곧 「반영이
    끝났다」로 읽힌다.

    **「읽는 중」은 「확인하지 못했다」가 아니다**(실측에서 걸렸다 — 첫 렌더가 실패 문면을
    내밀었다). 「서비스가 아직 받지 못했다」와 「아직 읽고 있다」는 지침 §3 이 가르는 다른
    사실이고, 한 자리에 접으면 평범한 적재마다 화면이 **없는 실패**를 말한다. 그래서
    가라앉은 동안에는 **아무 말도 하지 않는다**.

    그 자리의 노드는 **늘 그린다**: live region 은 비어 있는 채 먼저 서 있어야 변화가 확실히
    읽힌다(내용째 삽입되는 노드의 낭독은 스크린리더마다 갈린다 — 이 저장소가 시작하기의 잠금
    사유에서 같은 처방을 쓴다). 그래서 **노드는 늘 있고 글만 바뀐다**.

    가라앉은 뒤 갈래가 없는 경로는 둘이다 — 읽기가 실패했다 · 응답에 그 갈래가 없다(배포
    비틀림). 둘 다 「확인하지 못했다」이고, 그 둘을 가르는 것은 이 줄의 일이 아니다.
  */
  const text = freshness.isPending ? '' : branch === undefined ? OPENING_FRESHNESS_UNKNOWN_TEXT : branchFreshnessTextOf(branch);

  return (
    <p data-testid={testId} role="status" className="text-xs text-ink-soft">
      {text}
    </p>
  );
}
