import { useQuery } from '@tanstack/react-query';

import { readStrategy, type StrategyReadResponse } from '../api/queries';
import { ErrorFace, Skeleton } from '../components/ScreenFaces';
import { StateBadge } from '../components/StateBadge';
import { isUnauthorized } from '../components/WriteFailure';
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
        <summary
          data-testid="strategy-advanced-summary"
          className="flex min-h-12 cursor-pointer flex-wrap items-center gap-2 text-sm font-semibold"
        >
          {/* 표지는 **장식**이다 — 네이티브 역할·확장 상태는 UA 가 준다(워크시트와 같은 사유:
              요약의 display 를 덮으면 기본 마커가 그려지지 않고, 모바일에는 커서가 없다). */}
          <span aria-hidden="true" className="inline-block text-ink-soft transition-transform group-open:rotate-90">
            ▸
          </span>
          <span>{ADVANCED_STRATEGY_HEADING}</span>
          <StateBadge
            display={ADVANCED_STRATEGY_STATE_DISPLAY[advancedStrategyStateOf(strategy)]}
            testId="strategy-advanced-state"
          />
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
