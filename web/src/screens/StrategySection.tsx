import { useQuery } from '@tanstack/react-query';

import { readStrategy, type StrategyReadResponse } from '../api/queries';
import { ErrorFace, Skeleton } from '../components/ScreenFaces';
import { StatusPill } from '../components/StatusPill';
import type { StateDisplay } from '../display/stateDisplay';
import { isUnauthorized } from '../components/WriteFailure';
import { DisclosureMarker, SECTION_SUMMARY_CLASS } from './WorksheetGrounds';

import {
  ADVANCED_STRATEGY_FIELDS,
  ADVANCED_STRATEGY_HEADING,
  ADVANCED_STRATEGY_LEAD,
  ADVANCED_STRATEGY_STATE_DISPLAY,
  advancedStrategyStateOf,
  STRATEGY_FIELD_ORDER,
} from '../display/editSessionDisplay';

import {
  STRATEGY_QUERY_KEY,
  StrategyEditPanel,
  StrategyFieldRow,
  StrategyWriteFailure,
  useStrategyEditSession,
} from './strategyEdit';

/**
 * 전략 설정 — 칸 열셋의 지금 값과 「고치기」. 쓰기의 상태 기계·값 패널·칸 행은 `strategyEdit` 이
 * 들고(M7/7E-2b, D-7E2b-8 — 마법사가 같은 자리를 쓴다) 이 화면은 **표를 조립한다**.
 *
 * 확인 화면이 보이는 것은 둘뿐이다: ⓐ `GET /api/strategy` 가 준 **지금 값** ⓑ 운영자가 방금
 * 적은 값. 세션 응답에 초안이 없으므로(계약) 그 밖의 값을 지어낼 자리가 없다.
 */
export function StrategySection() {
  const strategy = useQuery({ queryKey: STRATEGY_QUERY_KEY, queryFn: readStrategy });

  if (strategy.isPending) {
    return <Skeleton testId="strategy-loading" />;
  }
  if (strategy.isError) {
    return isUnauthorized(strategy.error) ? null : (
      <ErrorFace testId="strategy-error" onRetry={() => void strategy.refetch()} />
    );
  }

  return <StrategyFields strategy={strategy.data} />;
}

/**
 * 편집 세션 훅은 **전략을 읽은 뒤에** 선다 — 확인이 「운영자가 본 개정」을 실어야 하기 때문이다.
 * 그래서 읽기 얼굴과 표가 다른 컴포넌트로 갈린다(훅을 조건부로 부르지 않는다).
 */
function StrategyFields({ strategy }: { readonly strategy: StrategyReadResponse }) {
  const session = useStrategyEditSession(strategy);
  /**
   * 평평하게 서는 칸 — **차례에서 접히는 것을 뺀다**(M18/18B D-5′). 남은 목록을 손으로 적지
   * 않는 것이 요점이다: 두 목록을 각자 적으면 칸이 조용히 사라지거나 두 번 선다.
   */
  /**
   * 접힌 묶음의 상태 한 줄 — **한 번 조회한다**(M18/18B D-16). 세 자리에서 각자 조회하면
   * `satisfies` 표의 유니온이 가지마다 좁혀져 설명 칸이 타입에서 사라진다. `StateDisplay` 로
   * 받으면 그 칸이 **있을 수도 있는 것**으로 남는다(표의 두 행이 그 모양이다).
   */
  const advanced: StateDisplay = ADVANCED_STRATEGY_STATE_DISPLAY[advancedStrategyStateOf(strategy)];
  const plainFields = STRATEGY_FIELD_ORDER.filter(
    (field) => !(ADVANCED_STRATEGY_FIELDS as readonly string[]).includes(field),
  );

  return (
    <section data-testid="settings-strategy" className="flex flex-col gap-3">
      <h3 className="text-base font-semibold">감시 조건과 기준 점수</h3>
      {/*
        **개발 어휘를 쓰지 않는다**(v L-6). 「편집 세션」은 계약의 낱말이고 「개정 2」는 무엇의
        2 인지 말하지 않았다. 운영자가 알아야 하는 것은 **걸음 세 개**와 **지금 적용된 판이
        몇 번째인가**이고, 그 둘은 개발 낱말 없이 말할 수 있다.
      */}
      <p className="text-xs text-ink-soft">
        값은 고치기 → 값 → 확인 세 걸음으로 바뀝니다. 지금 적용된 판 {strategy.revision}
      </p>

      <StrategyWriteFailure session={session} />
      <StrategyEditPanel session={session} strategy={strategy} />

      <dl className="grid gap-3 sm:grid-cols-2">
        {plainFields.map((field) => (
          <StrategyFieldRow
            key={field}
            field={field}
            strategy={strategy}
            // 세션은 한 번에 하나다 — **진행 중이면** 다른 칸의 「고치기」가 닫힌다.
            // 끝난 세션(만료·취소·적용)은 막지 않는다 — 그 자리는 패널의 「닫기」로 치운다.
            disabled={session.inProgress}
            onBegin={() => session.begin(field)}
          />
        ))}
      </dl>

      {/*
        **기준 점수 둘을 접고 뜻을 말한다**(M18/18B D-5′).

        꼴은 워크시트의 점진적 공개와 **같은 관례**다(`details`/`summary` + 표지) — 그 자리의
        규율도 함께 온다: 「요약이 그 절의 핵심 상태를 든다. 접기가 사실을 숨기면 점진적 공개가
        아니라 은폐다」. 그래서 요약에 **상태 알약**이 서고, 비워 둔 계정은 접힌 채로도 「판정 전에
        멈춘다」를 읽는다.

        **열린 절을 기억하지 않는다**(같은 관례) — 기억하면 화면 밖의 숨은 설정이 되어 두 사람이
        같은 자리를 다르게 본다.
      */}
      <details data-testid="strategy-advanced" className="group rounded-lg border border-line p-3">
        <summary data-testid="strategy-advanced-summary" className={SECTION_SUMMARY_CLASS}>
          {/* **이미 있는 것을 쓴다**(M18/18B D-18) — 표지와 요약 class 를 베끼면 그 둘이 바뀌는
              날 세 자리를 각자 고쳐야 하고, 베낀 자리는 표지로 재는 단언의 모집단 밖이다. */}
          <DisclosureMarker />
          <span>{ADVANCED_STRATEGY_HEADING}</span>
          {/*
            **요약 안에는 누를 것을 두지 않는다**(M18/18B D-16 · cr r1 M-2). 앞 판은 2층 라벨을
            썼는데 그 사전 행이 `why` 를 들어 **`<button>`** 으로 그려졌다 — `<summary>` 는 보조
            기기에 펼침 버튼으로 노출되므로 버튼 안의 버튼이고, 키보드 차례에서 두 조작이 한 줄에
            겹친다(이 저장소의 다른 두 요약은 `span` 만 든다).

            그래서 알약은 **글자만** 든다. 그리고 비워 둔 계정이 읽어야 하는 문장은 그 2층 라벨의
            **숨은 층**에 있었다 — 접힌 채로는 `sr-only` 라, 눈으로 보려면 그 버튼을 눌러야 했다.
            D-5′ 의 「접힌 채로도 그 사실이 드러난다」를 문면 그대로 세우려면 그 문장이 요약 안의
            **보이는 글자**여야 한다(아래 둘째 줄).
          */}
          <StatusPill tone={advanced.tone} label={advanced.label} testId="strategy-advanced-state" />
          {/*
            **읽어야 하는 문장은 보이는 글자다.** 좁은 폭에서 넘치지 않게 요약의 **제 줄**로
            내린다(`basis-full` — 요약이 `flex-wrap` 이라 그 줄이 알약 아래로 떨어진다).
            말할 것이 없는 상태(입력함)에는 이 자리가 서지 않는다.
          */}
          {advanced.why === undefined ? null : (
            <span data-testid="strategy-advanced-why" className="basis-full text-xs font-normal text-ink-soft">
              {advanced.why}
            </span>
          )}
        </summary>

        <div className="mt-3 flex flex-col gap-3">
          {ADVANCED_STRATEGY_LEAD.map((line) => (
            <p key={line} className="text-xs text-ink-soft">
              {line}
            </p>
          ))}
          <dl className="grid gap-3 sm:grid-cols-2">
            {ADVANCED_STRATEGY_FIELDS.map((field) => (
              <StrategyFieldRow
                key={field}
                field={field}
                strategy={strategy}
                disabled={session.inProgress}
                onBegin={() => session.begin(field)}
              />
            ))}
          </dl>
        </div>
      </details>
    </section>
  );
}
