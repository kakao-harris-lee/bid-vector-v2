import { useQuery } from '@tanstack/react-query';

import { readStrategy, type StrategyReadResponse } from '../api/queries';
import { ErrorFace, Skeleton } from '../components/ScreenFaces';
import { StatusPill } from '../components/StatusPill';
import { pillTextOf, type StateDisplay } from '../display/stateDisplay';
import { isUnauthorized } from '../components/WriteFailure';
import { DisclosureMarker, SECTION_SUMMARY_CLASS } from './WorksheetGrounds';

import {
  ADVANCED_STRATEGY_FIELDS,
  ADVANCED_STRATEGY_HEADING,
  ADVANCED_STRATEGY_WHY_ID,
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
      {/*
        **미설정의 문장은 접힘 밖에 선다**(M18/18B D-20 · cr r2 M-1). 앞 판은 그것을 요약 안의
        보이는 글자로 뒀는데, `<summary>` 는 **그 내용에서 이름을 계산**하므로 펼침 버튼 하나의
        이름이 쉰 자가 되고 설명 문장 전체를 품었다. 더 나쁘게, 이름 계산은 보이는 간격(`gap-2`)을
        **넣지 않아** 「입력 전」과 「두 값이」가 붙어 **「전두」** 가 한 낱말로 읽혔다.

        그래서 문장을 접힘 **바로 위**로 올린다. D-5′ 의 「접힌 채로도 그 사실이 드러난다」는
        그대로다 — 이 자리는 접힘 밖이라 늘 보인다. 요약의 이름은 묶음의 이름과 상태만 남고,
        그 둘 사이에도 **글자 흐름의 공백**을 둔다(간격에 기대지 않는다). 요약과 이 문장은
        설명 관계로 잇는다.
      */}
      {advanced.why === undefined ? null : (
        <p
          id={ADVANCED_STRATEGY_WHY_ID}
          data-testid="strategy-advanced-why"
          className="mb-2 text-xs text-ink-soft"
        >
          {advanced.why}
        </p>
      )}
      <details data-testid="strategy-advanced" className="group rounded-lg border border-line p-3">
        <summary
          data-testid="strategy-advanced-summary"
          className={SECTION_SUMMARY_CLASS}
          aria-describedby={advanced.why === undefined ? undefined : ADVANCED_STRATEGY_WHY_ID}
        >
          {/* **이미 있는 것을 쓴다**(M18/18B D-18) — 표지와 요약 class 를 베끼면 그 둘이 바뀌는
              날 세 자리를 각자 고쳐야 하고, 베낀 자리는 표지로 재는 단언의 모집단 밖이다. */}
          <DisclosureMarker />
          {/*
            **요약 안에는 누를 것을 두지 않는다**(M18/18B D-16 · cr r1 M-2). 앞 판은 2층 라벨을
            썼는데 그 사전 행이 `why` 를 들어 **`<button>`** 으로 그려졌다 — `<summary>` 는 보조
            기기에 펼침 버튼으로 노출되므로 버튼 안의 버튼이고, 키보드 차례에서 두 조작이 한 줄에
            겹친다(이 저장소의 다른 두 요약은 `span` 만 든다).

            **이름에 실제 공백을 둔다**(D-20): 아래 두 `span` 사이의 공백은 글자 흐름의 일부라
            이름 계산에도 들어간다 — 보이는 간격(`gap-2`)은 들어가지 않는다.
          */}
          <span>{ADVANCED_STRATEGY_HEADING}</span>{' '}
          {/* 표지를 이어 붙이는 자리는 **하나**다(cr r2 L-1) — 그 표에 표지가 생기는 날 이 자리만
              빠지지 않게, 배지가 하는 그대로 `pillTextOf` 를 지나고 낭독 이름을 가른다. */}
          <StatusPill
            tone={advanced.tone}
            label={pillTextOf(advanced)}
            spokenLabel={advanced.glyph === undefined ? undefined : advanced.label}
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
