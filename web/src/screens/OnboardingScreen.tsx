import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router';

import {
  listSuggestions,
  readOnboardingChecklist,
  readProfile,
  readStrategy,
  type OnboardingChecklist,
  type Profile,
  type StrategyReadResponse,
  type SuggestedNotice,
} from '../api/queries';
import { PROFILE_QUERY_KEY, suggestionsQueryKey } from '../api/queryKeys';
import { EmptyFace, ErrorFace, Skeleton } from '../components/ScreenFaces';
import { controlClass, LinkButton } from '../components/Button';
import { cardClass } from '../components/Card';
import { PageHeader } from '../components/PageHeader';
import { StateBadge } from '../components/StateBadge';
import { StatusPill } from '../components/StatusPill';
import { TwoColumn } from '../components/TwoColumn';
import { isUnauthorized, SignedOutFace } from '../components/WriteFailure';
import type { StrategyField } from '../display/editSessionDisplay';
import { compactAmountTextOf } from '../display/moneyDisplay';
import { SUGGESTIONS_RESULT_STATE_DISPLAY, SUGGESTION_ORDER_DEFAULT } from '../display/noticeDisplay';
import {
  BUSINESS_REGISTRATION_NUMBER_STATE_DISPLAY,
  businessRegistrationNumberStateOf,
} from '../display/profileDisplay';
import { displayOrUnknown, type StateDisplay } from '../display/stateDisplay';
import { dayCountText, daysUntil, readClock } from '../display/timeDisplay';
import {
  nextStepWithPending,
  ITEM_STATE_DISPLAY,
  itemRowsOf,
  ONBOARDING_BANNER_LINK_SUFFIX,
  ONBOARDING_ITEM_PARAM,
  stepForItemParam,
  ONBOARDING_BANNER_PENDING_PREFIX,
  ONBOARDING_BANNER_PENDING_SUFFIX,
  ONBOARDING_BANNER_WHY,
  ONBOARDING_ITEM_DISPLAY,
  ONBOARDING_ITEM_STEP,
  ONBOARDING_STEPS,
  progressOf,
  type ItemRow,
  type ItemState,
  type OnboardingStepId,
} from '../display/onboardingDisplay';
import { useSessionCsrf } from '../session/useSessionCsrf';

import { worksheetPathOf } from './NoticeCard';
import { ProfileCapacityCard } from './ProfileCapacityCard';
import { ProfileDetailsCard } from './ProfileDetailsCard';
import { ProfileFactsCard } from './ProfileFactsCard';
import {
  STRATEGY_QUERY_KEY,
  StrategyEditPanel,
  StrategyFieldRow,
  StrategyWriteFailure,
  useStrategyEditSession,
} from './strategyEdit';

export const ONBOARDING_QUERY_KEY = ['onboarding-checklist'] as const;

/** 잠긴 단계 버튼이 가리키는 사유 문단의 id — 버튼과 문면이 같은 자리를 쓴다. */
const STEP_LOCK_REASON_ID = 'onboarding-step-lock-reason';

/** 단계 본문의 id — 단계 버튼의 `aria-controls` 가 가리키는 **한 자리**다. */
const STEP_BODY_ID = 'onboarding-step-body';

/**
 * 잠긴 단계의 **보이는 표지**(M18/18R-3 · 계약 D-7).
 *
 * 앞 판은 잠금을 **불투명도 절반**으로만 말했고, 그래서 그 글자가 두 판 모두 본문 대비 하한에 못
 * 미쳤다(18B 가 등식으로 기록했다 — 밝은 판 2.11·2.45 · 어두운 판 3.31·3.99). 불투명도를 걷고
 * 면·글자색을 **열린 단계와 같게** 두므로, 잠금을 말하는 것은 이 그림 하나다.
 *
 * **낱말을 쓰지 않는 까닭**: 이 잠금은 편집 중에 단계 **다섯이 함께** 잠기는 꼴이라 낱말을 달면
 * 같은 말이 다섯 번 되풀이된다. 까닭은 그 아래 사유 줄([STEP_LOCK_REASON_ID])이 이미 보이는
 * 글자로 말하고, 보조기기에는 `aria-disabled` 와 `aria-describedby` 가 그대로 닿는다.
 *
 * **색 이모지를 쓰지 않는 까닭**: 그것은 제 색으로 그려지는데 대비 게이트가 읽는 것은
 * `color`·`-webkit-text-fill-color` 다 — 눈에 보이는 색과 재는 색이 갈려 **거짓 통과**가 된다.
 * 선으로 그린 그림은 `currentColor` 를 물려받아 **글자와 같은 색**이고, 그 등식을 짝 단언이
 * 두 판에서 잰다(그래서 글자가 하한을 지나면 그림도 지난다).
 *
 * 보조기기에는 숨긴다 — 상태는 속성이 말하고 사유는 문단이 말하므로, 트리에 두면 같은 사실이
 * 세 번 읽힌다(이 저장소가 2층 라벨에서 한 번 밟은 자리다).
 *
 * **크기를 절대 단위로 박지 않는다**(M18/18R-3 · 계약 D-22 · cr r1 L-6). 18R-2 가 뿌리를 상대
 * 단위로 옮겨 운영자가 브라우저의 기본 글자 크기를 키우면 화면이 따라 커지게 했는데, 잠금의
 * **유일한 보이는 표지**가 고정 px 이면 글자를 크게 쓰는 운영자에게 상대적으로 작아진다. `1em` 은
 * 그 자리의 글자 크기이므로 표지가 이름과 **같은 비율로** 커진다 — 선 색이 글자색을 물려받는 것과
 * 같은 꼴이다(둘 다 그 요소의 값에서 온다). 「선 색 == 글자색」 등식은 그대로 선다.
 */
const STEP_LOCK_MARK_PATH = 'M8 10V7a4 4 0 0 1 8 0v3M6 10h12v10H6z';

function StepLockMark({ step }: { readonly step: OnboardingStepId }) {
  return (
    <svg
      data-testid={`onboarding-step-lock-mark-${step}`}
      aria-hidden="true"
      viewBox="0 0 24 24"
      width="1em"
      height="1em"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      className="shrink-0"
    >
      <path d={STEP_LOCK_MARK_PATH} />
    </svg>
  );
}

/**
 * 절 하나 — **와이어프레임 A 의 번호 절 다섯**(M14/14B · 팀장 판정 ①).
 *
 * 신원은 와이어프레임이 정하고 **쓰기 단위는 바뀌지 않는다**: 절이 담는 것은 기존 단계이고,
 * 자격·관심 조건은 와이어프레임이 「한 곳에서」라고 적은 그대로 네 단계를 한 절에 묶는다.
 *
 * `steps` 가 비면 **적을 칸이 없다** — 그 절은 상태 문면만 보인다(입력칸·버튼을 만들지 않는다,
 * D-7E2b-3). 「언젠가 된다」는 약속을 그리지 않는 것이 요점이고, `why` 가 지금의 사실을 말한다.
 */
interface OnboardingSection {
  readonly id: string;
  readonly label: string;
  /** 이 절이 담는 쓰기 단계. 비면 적을 칸이 없다. */
  readonly steps: readonly OnboardingStepId[];
  readonly why: string;
  /**
   * 그 절이 **값으로** 말하는 상태(M15/15C) — 쓰기 단계가 없는 절도 말할 것이 있을 수 있다.
   * 사업자번호 절이 그 실물이다: 적는 자리는 다른 절에 있지만 **적었는지 아닌지**는 여기서 말한다.
   * 프로필을 아직 읽지 못했으면 알약이 없다(없는 사실을 지어내지 않는다).
   */
  readonly status?: (profile: Profile) => StateDisplay;
  /**
   * **그 기능이 아직 없다**는 알약을 단다. 쓰기 칸이 없는 것과 **같은 사실이 아니다** —
   * 미리보기 절은 적을 칸이 없지만 미리보기 자체는 곁에서 **돌고 있다**. 거기에 「준비 중」을
   * 달면 화면이 **있는 기능을 없다고** 말한다(그 반대 방향의 거짓이라 더 눈에 띄지 않는다).
   */
  readonly notReady?: true;
}

const ONBOARDING_SECTIONS = [
  {
    id: 'nts',
    label: '사업자번호',
    steps: [],
    // **준비 중이 아니다**(M15/15C): 적을 자리가 생겼고, 그 자리는 다음 절의 사업 정보 폼이다.
    // 여기서 말하는 것은 「적었는가」뿐이고 **적은 값은 보이지 않는다**.
    status: (profile) =>
      BUSINESS_REGISTRATION_NUMBER_STATE_DISPLAY[businessRegistrationNumberStateOf(profile)],
    why: '선택입니다 — 비워 두어도 모든 화면을 쓸 수 있고, 적을 때는 사업 정보와 함께 저장합니다',
  },
  {
    id: 'nara',
    label: '나라장터 준비',
    steps: ['BUSINESS_DETAILS'],
    why: '앱이 대신할 수 없는 것입니다 — 상호 · 본사 소재지와 함께 한 번에 저장합니다',
  },
  {
    id: 'qualification',
    label: '자격과 관심 조건',
    steps: ['QUALIFICATION_FACTS', 'CONSTRUCTION_CAPACITY', 'BUDGET', 'WATCH'],
    why: '업종 · 면허 · 지역어와 감시 금액대 · 관심 업종을 한 곳에서 적습니다',
  },
  {
    id: 'channels',
    label: '알림 받는 곳',
    steps: [],
    notReady: true,
    why: '보내는 방법을 정한 뒤에 엽니다',
  },
  {
    id: 'preview',
    label: '지금 맞는 공고 미리보기',
    steps: [],
    // **준비 중이 아니다**: 미리보기는 곁에서 돌고 있고, 아직 없는 것은 「어느 입력이 좁혔는가」뿐이다.
    why: '조건을 채우면 미리보기에 뜹니다 — 어느 입력이 결과를 좁혔는지 알려 주는 기능은 아직 없습니다',
  },
] as const satisfies readonly OnboardingSection[];

/** 적을 칸이 있는 절인가 — `steps` 가 비어 있다는 **구조**가 그 사실이다(따로 선언하지 않는다). */
const hasSteps = (section: OnboardingSection): boolean => section.steps.length > 0;

/** 준비 중 알약 — 값이 없다는 뜻이 아니라 **그 기능이 아직 없다**는 뜻이다. */
const NOT_READY_PILL = { tone: 'unjudged', label: '준비 중' } as const;

/**
 * 절의 상태를 접는 **약함의 차례**. 하나라도 미완이면 그 절은 미완이고, 미완이 없어도 선행
 * 대기가 있으면 아직 정해지지 않았다. 전부 「해당 없음」이면 그 절은 이 계정에 걸리지 않는다.
 */
const SECTION_STATE_ORDER = [
  'PENDING',
  'AWAITING',
  'COMPLETED',
  'NOT_APPLICABLE',
] as const satisfies readonly ItemState[];

/**
 * 절의 상태 알약 — **그 절이 담은 항목들의 가장 약한 상태**다(새 어휘를 세우지 않는다).
 *
 * 판정은 전부 서버의 세 목록에서 오고(7C④-3), 이 함수가 하는 일은 **여럿을 하나로 접는 것**
 * 뿐이다. 항목이 **하나도 없으면** 접을 것이 없다(`null`) — 준비 중인 절이 그 꼴이고, 그때
 * 알약은 항목 상태가 아니라 [NOT_READY_PILL] 이다.
 */
function sectionStateOf(rows: readonly ItemRow[]): ItemState | null {
  const states = new Set(rows.map((row) => row.state));
  return SECTION_STATE_ORDER.find((state) => states.has(state)) ?? null;
}

/** 단계가 쓰는 전략 칸 — 체크리스트 항목 하나가 이 칸들 뒤에 선다. */
const STEP_STRATEGY_FIELDS: Readonly<Record<'BUDGET' | 'WATCH', readonly StrategyField[]>> = {
  BUDGET: ['MIN_BUDGET', 'MAX_BUDGET'],
  WATCH: ['FOCUS_CATEGORY'],
};

/**
 * 레일 미리보기가 보이는 줄 수 — **곁다리의 크기**이고 질의 인자가 아니다(제안 operation 에는
 * 쪽 인자가 없다 · 승인 경계). 더 있으면 그 사실을 말하고 오늘의 공고로 보낸다. **이 미리보기는
 * 차례를 고르지 않는다** — 기본 차례의 칸을 인자 없이 읽는다(M18/18C 화면 걸음).
 */
const PREVIEW_ROWS = 3;

/**
 * 곁다리에 **실제로 서는 줄 수** — 받은 행과 곁다리 크기 가운데 작은 쪽이다. 공시의 술어가
 * 이 수를 쓰므로 「보이는 것」과 「말하는 것」이 한 자리에서 나온다.
 */
const shownRows = (received: number): number => Math.min(received, PREVIEW_ROWS);

/**
 * 화면 A 시작하기 — **항목의 진행 상태는 서버가 판정한다**(7C④-3 · D-7E2b-1). 이 화면은 세
 * 목록을 그리고, 「해당 없음」은 그 여집합으로 안다. 프로필·전략 값에서 완료를 추론하는 코드가
 * 없다 — 폼이 그 값을 **출발값으로** 쓸 뿐이고, 쓰기 뒤에는 체크리스트를 **다시 읽는다**
 * (낙관적 완료 표시 0).
 */
export function OnboardingScreen() {
  const { signedIn } = useSessionCsrf();
  const checklist = useQuery({ queryKey: ONBOARDING_QUERY_KEY, queryFn: readOnboardingChecklist });

  if (signedIn === false || isUnauthorized(checklist.error)) {
    return <OnboardingFrame body={<SignedOutFace />} />;
  }
  if (checklist.isPending) {
    return <OnboardingFrame body={<Skeleton testId="onboarding-loading" />} />;
  }
  if (checklist.isError) {
    // **빈 체크리스트로 접지 않는다** — 그러면 미완 0 이 되어 「전부 끝났다」로 보인다.
    return (
      <OnboardingFrame body={<ErrorFace testId="onboarding-error" onRetry={() => void checklist.refetch()} />} />
    );
  }

  return <OnboardingWizard checklist={checklist.data} />;
}

/**
 * 화면의 **틀** — 머리와 두 단은 본문의 얼굴이 무엇이든 선다.
 *
 * 얼굴마다 틀을 따로 두던 앞 판은 **적재 중·오류·세션 없음에서 레일이 통째로 사라졌다**. 그것은
 * 배치 게이트의 눈에도 안 보이는 자리였고(그 레인은 백엔드가 없어 늘 오류 얼굴이다), 운영자에게는
 * 화면이 통째로 모양을 바꾸는 것으로 보였다. 레일의 미리보기는 **자기 질의**를 쓰므로 본문이
 * 실패해도 설 수 있다 — 두 사실을 한 실패로 접지 않는다.
 *
 * 요약은 **선택**이다: 체크리스트를 읽기 전에는 진행률이 없고, 없는 수를 그리지 않는다
 * (`PageHeader` 가 빈 자리를 그리지 않는다).
 */
function OnboardingFrame({ body, summary }: { readonly body: ReactNode; readonly summary?: ReactNode }) {
  return (
    <section data-testid="screen-onboarding" className="mx-auto flex max-w-5xl flex-col gap-6 p-4">
      <PageHeader testId="onboarding-header" title="시작하기" summary={summary} />
      <TwoColumn testId="onboarding-layout" body={body} rail={<SuggestionPreview />} />
    </section>
  );
}

function OnboardingWizard({ checklist }: { readonly checklist: OnboardingChecklist }) {
  const queryClient = useQueryClient();
  /**
   * 주소가 가리키는 항목의 단계(M18/18B D-8′ⓐ) — 워크시트의 「면허 입력하기」가 이 길로 온다.
   *
   * **어휘 밖의 값은 `null`** 이고 그때는 평소의 「첫 미완」 거동 그대로다(폴백으로 다른 단계를
   * 열지 않는다 — 모르는 값이 조용히 「첫 단계」로 읽히면 묻지도 않은 자리가 열린다).
   */
  const [params] = useSearchParams();
  const askedStep = stepForItemParam(params.get(ONBOARDING_ITEM_PARAM));
  /**
   * 운영자가 고른 단계. `null` 이면 **주소가 가리키는 단계**, 그것도 없으면 서버가 말하는 첫
   * 미완 단계를 따라간다.
   */
  const [picked, setPicked] = useState<OnboardingStepId | null>(null);
  /** 전략 단계에 **진행 중인 편집 세션**이 있는가 — 있으면 단계를 옮기지 않는다(아래 잠금의 사유). */
  const [sessionOpen, setSessionOpen] = useState(false);
  /** 마지막으로 저장한 단계 — 다음 걸음은 **그 뒤의** 첫 미완이다(CR r2 LOW). */
  const [advanceFrom, setAdvanceFrom] = useState<OnboardingStepId | null>(null);
  const profile = useQuery({ queryKey: PROFILE_QUERY_KEY, queryFn: readProfile });

  /**
   * **주소가 가리킨 단계로 초점을 옮긴다**(D-8′ⓐ) — 그 자리의 **단계 버튼**이다.
   *
   * 새 초점 자리를 만들지 않는 이유: 그 버튼이 이미 `aria-current="step"` 과 본문을 가리키는
   * 배선을 쥐므로, 거기 서면 보조기기가 「어느 단계가 열렸는가」를 그 자리에서 받는다.
   *
   * **한 번만** 옮긴다: 운영자가 다른 단계를 누른 뒤에도 주소는 남아 있으므로, 매 렌더에 옮기면
   * 손가락이 간 자리를 화면이 되돌린다. 표지로 찾는 것은 이 저장소의 관례다(폼이 첫 입력칸을
   * 찾는 그 자리).
   */
  const movedToAsked = useRef(false);
  useEffect(() => {
    if (askedStep === null || movedToAsked.current) {
      return;
    }
    movedToAsked.current = true;
    document.querySelector<HTMLElement>(`[data-testid="onboarding-step-${askedStep}"]`)?.focus();
  }, [askedStep]);

  const rows = itemRowsOf(checklist);
  const progress = progressOf(checklist);
  /*
    차례가 **고른 것 → 주소 → 첫 미완**이다. 주소가 `picked` 를 **덮지 않는** 것이 요점이다:
    운영자가 다른 단계를 누른 뒤에도 주소는 그대로 남아 있으므로, 주소를 먼저 보면 누른 자리가
    되돌려진다. 저장 뒤의 걸음(`advanceFrom`)도 같은 이유로 주소보다 뒤에 있지 않다 —
    `reread` 가 `picked` 를 비우고 그 다음 걸음은 **주소**가 아니라 첫 미완에서 와야 한다.
  */
  const current = picked ?? (advanceFrom === null ? askedStep : null) ?? nextStepWithPending(checklist, advanceFrom) ?? ONBOARDING_STEPS[0].id;
  /**
   * 쓰기가 끝나면 **서버에 다시 묻는다** — 쓰기의 200 을 완료로 세지 않는다.
   *
   * 고른 단계를 **놓고**(CR r1 LOW) 그 자리를 다음 걸음의 **기준**으로 적는다(CR r2 LOW).
   * 앞 판은 `picked` 가 한 번 세워지면 지워지지 않아 저장해도 그 자리에 머물렀고, 그 다음 판은
   * 늘 **첫 미완**으로 가서 뒷단계에서 저장하면 앞쪽으로 끌려갔다. 지금은 **현재 단계 뒤의 첫
   * 미완**으로 가고, 뒤에 없으면 앞의 첫 미완으로 돌아온다.
   */
  const reread = () => {
    setAdvanceFrom(current);
    setPicked(null);
    void queryClient.invalidateQueries({ queryKey: ONBOARDING_QUERY_KEY });
  };

  const stepBody = (
    <div id={STEP_BODY_ID} data-testid="onboarding-step-body" className="mt-3 flex flex-col gap-4">
      {profile.isPending ? <Skeleton testId="onboarding-profile-loading" /> : null}
      {/* 프로필만 401 이면 **말 없이 비지 않는다**(CR r1 LOW) — 체크리스트는 읽혔으므로
          목록·진행률은 그대로 두고 이 자리에만 로그인 길을 낸다. */}
      {profile.isError && isUnauthorized(profile.error) ? <SignedOutFace /> : null}
      {profile.isError && !isUnauthorized(profile.error) ? (
        <ErrorFace testId="onboarding-profile-error" onRetry={() => void profile.refetch()} />
      ) : null}
      {profile.isSuccess ? (
        <StepBody step={current} profile={profile.data} onSaved={reread} onSessionOpen={setSessionOpen} />
      ) : null}
    </div>
  );

  return (
    <OnboardingFrame
      // 저장 뒤 이 수가 바뀐다 — 보조기술이 그 변화를 읽게 한다(§6.5 · CR r1 LOW).
      summary={
        <span data-testid="onboarding-progress" aria-live="polite" className="flex min-w-56 items-center gap-3">
          <span className="shrink-0 font-numeric">
            {progress.done} / {progress.total} 완료
          </span>
          <span className="bv-track min-w-20 flex-1" aria-hidden="true">
            <span style={{ width: `${progress.total === 0 ? 0 : (progress.done / progress.total) * 100}%` }} />
          </span>
        </span>
      }
      body={
        <>
          {checklist.pending.length === 0 ? (
            /* **다음 행동 하나**(§6.5 · D-7E2b-4) — 미완이 0 이면 오늘의 공고로 간다. */
            <div data-testid="onboarding-complete" className="rounded-lg border border-accent/40 bg-card p-4">
              <p className="text-sm font-medium">걸리는 항목을 모두 채웠습니다.</p>
              <div className="mt-3">
                <LinkButton to="/" tone="primary">
                  오늘의 공고 보기
                </LinkButton>
              </div>
            </div>
          ) : null}

          {/*
            절은 **번호가 붙은 차례**다(와이어프레임 A). `ol` 이라 그 차례가 보조기기에도 서고,
            번호는 선언 순서에서 나온다 — 손으로 적으면 절을 끼울 때 둘이 갈린다.
          */}
          <ol data-testid="onboarding-items" className="flex flex-col gap-3">
            {ONBOARDING_SECTIONS.map((section, at) => (
              <SectionCard
                key={section.id}
                section={section}
                ordinal={at + 1}
                profile={profile.data}
                rows={rows.filter((row) =>
                  section.steps.some((step) => ONBOARDING_ITEM_STEP[row.item] === step),
                )}
                current={current}
                sessionOpen={sessionOpen}
                stepBody={stepBody}
                onPick={setPicked}
              />
            ))}
          </ol>

          {/*
            live region 은 **비어 있는 채 먼저 서 있어야** 변화가 확실히 읽힌다(CR r3 L-6) — 내용째
            삽입되는 노드의 낭독은 스크린리더마다 갈린다. 그래서 문단은 늘 그리고 **글만 바꾼다**.

            편집 세션이 **진행 중인 동안**에는 단계를 옮기지 않는다(v r1 L-1). 옮기면 전략 단계가
            언마운트되어 **보낸 값이 적용되지도 취소되지도 않은 세션**이 서버에 남는다. 술어가
            「열린」이 아니라 「진행 중」인 이유(CR·v r2 MEDIUM): 서버가 이미 끝낸 세션에서는 그 뒤
            모든 명령이 409 라 `open` 이 비워지지 않아 **마법사가 갇혔다**.
          */}
          <p
            id={STEP_LOCK_REASON_ID}
            data-testid="onboarding-step-lock"
            role="status"
            className="text-xs text-ink-soft"
          >
            {sessionOpen ? '편집을 마치거나 그만두면 단계를 옮길 수 있습니다.' : ''}
          </p>
        </>
      }
    />
  );
}

/**
 * 절 한 장 — 번호 · 제목 · 상태 알약 · 사유 · (쓰기 절이면) 항목과 단계 버튼.
 *
 * **적을 칸이 없는 절은 여기서 일찍 끝난다**: 상태 문면만 그리고 입력칸도 버튼도 만들지 않는다.
 * 그 사실은 `steps` 가 비었다는 **구조**에서 나온다.
 *
 * **「준비 중」은 거기서 나오지 않는다**(v L2 — 앞 판 주석이 그렇게 적어 두어 틀렸다): 적을 칸이
 * 없는 것과 **그 기능이 아직 없는 것**은 다른 사실이고, 미리보기 절이 그 차이의 실물이다.
 * 준비 중 알약은 절이 `notReady` 로 **선언**한다.
 */
function SectionCard({
  section,
  ordinal,
  profile,
  rows,
  current,
  sessionOpen,
  stepBody,
  onPick,
}: {
  readonly section: OnboardingSection;
  readonly ordinal: number;
  /** 아직 못 읽었으면 `undefined` — 그때 값에서 나오는 알약은 서지 않는다. */
  readonly profile: Profile | undefined;
  readonly rows: readonly ItemRow[];
  readonly current: OnboardingStepId;
  readonly sessionOpen: boolean;
  readonly stepBody: ReactNode;
  readonly onPick: (step: OnboardingStepId) => void;
}) {
  const state = sectionStateOf(rows);
  // 알약의 출처는 **셋 중 하나**다 — 항목 상태(쓰기 절) · 값에서 나온 상태 · 「준비 중」 선언.
  // 같은 자리를 세 사실이 다투지 않게 차례를 한 번만 적는다.
  const declared = section.status === undefined || profile === undefined ? null : section.status(profile);
  const holdsCurrent = section.steps.some((step) => step === current);
  return (
    <li data-testid={`onboarding-section-${section.id}`} className={cardClass('sm')}>
      <div className="flex flex-wrap items-center gap-2">
        {/*
          **절 제목은 제목이다**(cr L-6). 보조기기의 제목 목록으로 다섯 절을 건너뛸 수 있어야
          한다 — 절 3 은 폼이 통째로 들어가 길다. 시각 크기는 클래스가 그대로 든다.

          번호는 `aria-hidden` 이다: `ol` 이 이미 「목록 항목 1/5」를 읽으므로 그 글자를 트리에
          남기면 같은 수를 두 번 읽는다.
        */}
        <h3 className="flex flex-wrap items-center gap-2 text-sm font-medium">
          <span aria-hidden="true" className="font-numeric text-ink-soft">
            {ordinal}.
          </span>
          {section.label}
        </h3>
        {/*
          알약은 **말할 것이 있을 때만** 단다. 쓰기 절은 항목 상태를 접어 말하고, 준비 중 절은
          그 사실을 말한다. 둘 다 아닌 절(미리보기)은 **아무 상태도 아니므로** 알약이 없다 —
          빈 알약을 달면 그 자리가 거짓을 말한다.
        */}
        {state !== null ? (
          <StateBadge display={ITEM_STATE_DISPLAY[state]} testId={`onboarding-section-state-${section.id}`} />
        ) : declared !== null ? (
          <StateBadge display={declared} testId={`onboarding-section-state-${section.id}`} />
        ) : section.notReady === true ? (
          <StatusPill
            tone={NOT_READY_PILL.tone}
            label={NOT_READY_PILL.label}
            testId={`onboarding-section-state-${section.id}`}
          />
        ) : null}
      </div>
      <p className="mt-1 text-xs text-ink-soft">{section.why}</p>

      {hasSteps(section) ? (
        <>
          <ul className="mt-2 flex flex-col gap-2">
            {rows.map((row) => (
              /*
                **두 줄이다**(M18/18B D-1′). 첫 줄은 앞 판 그대로(이름 · 상태 · 선행)이고, 둘째 줄이
                「채우면 무엇이 달라지는가」다 — 그 문면은 사전에만 있었고 **그리는 자리가 없었다**.

                **접지 않는다**: 이 화면은 미완 계정의 첫 걸음이라 그 사실이 탭 한 번 뒤에 있으면
                읽히지 않는다. 절이 이미 자기 사유를 보이는 줄로 두므로 관례도 같다.

                상태 알약에 실어 보내지 않는 이유: 그 알약은 **자기 `why`** 를 쥔다(「선행 대기」가
                무엇을 기다리는지). 한 자리에 두 사실을 실으면 둘이 그 자리를 다툰다.
              */
              <li key={row.item} className="flex flex-col gap-0.5">
                <span className="flex flex-wrap items-center gap-2">
                  <span className="text-xs">{ONBOARDING_ITEM_DISPLAY[row.item].label}</span>
                  <StateBadge display={ITEM_STATE_DISPLAY[row.state]} testId={`onboarding-state-${row.item}`} />
                  {row.prerequisite === null ? null : (
                    <span data-testid={`onboarding-prerequisite-${row.item}`} className="text-xs text-ink-soft">
                      선행: {ONBOARDING_ITEM_DISPLAY[row.prerequisite].label}
                    </span>
                  )}
                </span>
                <span data-testid={`onboarding-why-${row.item}`} className="text-xs text-ink-soft">
                  {ONBOARDING_ITEM_DISPLAY[row.item].why}
                </span>
              </li>
            ))}
          </ul>
          <div className="mt-2 flex flex-wrap gap-2">
            {ONBOARDING_STEPS.filter((step) => section.steps.some((one) => one === step.id)).map((step) => (
              <button
                key={step.id}
                type="button"
                data-testid={`onboarding-step-${step.id}`}
                aria-current={step.id === current ? 'step' : undefined}
                aria-controls={STEP_BODY_ID}
                // **`disabled` 가 아니라 `aria-disabled`**(CR r3 L-6): `disabled` 버튼은 포커스를 받지
                // 않아 잠금 사유를 가리키는 `aria-describedby` 가 **낭독될 기회가 없다**. 포커스를
                // 남기고 누름만 무시하면 키보드·스크린리더 운영자가 그 사유를 듣는다.
                aria-disabled={sessionOpen || undefined}
                aria-describedby={sessionOpen ? STEP_LOCK_REASON_ID : undefined}
                onClick={() => {
                  if (sessionOpen) {
                    return;
                  }
                  onPick(step.id);
                }}
                /*
                  단계 버튼은 자기 ARIA 배선(현재 단계·잠금 사유)을 쥔다 — 하한만 공유한다.

                  **불투명도로 흐리지 않는다**(M18/18R-3 · 계약 D-7). 앞 판의
                  `aria-disabled:opacity-50` 은 글자와 자기 면을 **함께** 흐려 네 색 쌍 전부가
                  본문 대비 하한에 못 미쳤다(18B 의 등식). 면과 글자색은 **열린 단계와 같게** 두고
                  (가라앉힌 면을 새로 깔면 밝은 판에서 현재 단계의 면과 접힘 하한 바로 위에 서서
                  「지금 어느 단계인가」가 잠긴 동안 흐려진다) 잠금은 [StepLockMark] 가 말한다.

                  **잠긴 동안에는 누를 수 있다는 신호를 내지 않는다**: 올렸을 때의 면 변화를 그
                  동안만 떼어 둔다. 포인터 꼴은 더하지 않는다 — 버튼의 기본 꼴이 이미 손가락이
                  아니고, 그 사실은 짝 단언이 계산값으로 잰다(여기서 수를 적지 않는다).
                */
                className={`inline-flex min-h-11 items-center gap-1.5 rounded-md px-3 text-sm ${
                  step.id === current
                    ? 'bg-neutral-skin font-medium text-neutral-ink'
                    : `text-ink-soft${sessionOpen ? '' : ' hover:bg-neutral-skin'}`
                }`}
              >
                {sessionOpen ? <StepLockMark step={step.id} /> : null}
                {step.label}
              </button>
            ))}
          </div>
          {/* 단계 본문은 **그 단계를 담은 절 안**에 선다 — 멀리 두면 누른 자리와 열린 자리가
              갈린다. id 는 한 자리이므로 `aria-controls` 의 대상도 하나다. */}
          {holdsCurrent ? stepBody : null}
        </>
      ) : null}
    </li>
  );
}

/**
 * 레일의 **지금 맞는 공고 미리보기**(와이어프레임 A 의 오른쪽). 기존 제안 질의를 그대로
 * 쓴다 — 새 operation 도 새 인자도 없다(승인 경계).
 *
 * 비는 이유는 **서버가 주는 만큼만** 말한다(D-7E-9 의 상태 표). 화면이 「조건이 좁다」를
 * 추론하지 않는다 — 어느 입력이 좁혔는지는 아직 아무도 모르고, 그 사실이 절 5 의 사유다.
 */
function SuggestionPreview() {
  /*
    **이 미리보기는 차례를 고르지 않는다** — 기본 차례의 칸을 읽는다(M18/18C 화면 걸음). 키를 홈과
    같은 자리에서 받아 두 화면이 같은 칸을 쓰고, `queryFn` 은 **감싼다**(참조를 그대로 넘기면 질의
    라이브러리의 context 가 첫 인자로 들어온다).
  */
  const suggestions = useQuery({
    queryKey: suggestionsQueryKey(SUGGESTION_ORDER_DEFAULT),
    queryFn: () => listSuggestions(),
  });
  // **한 번 읽고 내린다**(M9 D-1) — 줄마다 다시 읽으면 같은 목록의 두 줄이 서로 다른 「지금」으로
  // 남은 날을 센다.
  const [now] = useState(readClock);

  return (
    <div data-testid="onboarding-preview" className={cardClass('sm')}>
      <h3 className="text-sm font-semibold">지금 맞는 공고 미리보기</h3>
      {suggestions.isPending ? <Skeleton testId="onboarding-preview-loading" rows={2} /> : null}
      {/*
        **세션이 없다는 답은 일시 장애가 아니다**(cr HIGH · 같은 파일의 프로필·전략 401 과 같은 꼴).
        레일이 본문의 얼굴과 무관하게 서게 된 뒤(계약 갱신 (3)), 세션이 끝난 운영자의 `/start` 는
        본문에 「로그인하십시오」를 띄우면서 **곁에서는 「다시 시도」 버튼**을 내밀었다. 그 재시도는
        401 이라 영원히 실패하고, 화면이 한 사실을 두 사실로 말한다.
      */}
      {suggestions.isError && isUnauthorized(suggestions.error) ? (
        <div data-testid="onboarding-preview-signed-out">
          <SignedOutFace />
        </div>
      ) : null}
      {suggestions.isError && !isUnauthorized(suggestions.error) ? (
        <ErrorFace testId="onboarding-preview-error" onRetry={() => void suggestions.refetch()} />
      ) : null}
      {suggestions.data === undefined ? null : suggestions.data.rows.length === 0 ? (
        <EmptyFace
          testId="onboarding-preview-empty"
          display={displayOrUnknown(SUGGESTIONS_RESULT_STATE_DISPLAY, suggestions.data.resultState)}
        />
      ) : (
        <>
          <ul className="mt-2 flex flex-col gap-2">
            {suggestions.data.rows.slice(0, shownRows(suggestions.data.rows.length)).map((row) => (
              <PreviewRow key={`${row.noticeNumber}/${row.noticeRound}`} suggestion={row} now={now} />
            ))}
          </ul>
          {/*
            곁다리가 **전부가 아니라는 사실**을 말한다 — 몇 장만 보이고 끝나면 운영자가 그것을
            전수로 읽는다. 전체는 오늘의 공고가 든다(그 화면이 상한 초과까지 공시한다).

            **견주는 것은 보이는 수와 `total` 이다**(cr M-1). 앞 판은 받은 행 수를 화면 상수와
            견주어 **분모가 비교에 없었다** — 운영자의 표시 상한이 3 이하이면(전략의 그 값은
            1 도 적법하다) 받은 행이 3 장뿐이라 공시가 서지 않았고, 통과 50 건이 조용히 사라졌다.
          */}
          {suggestions.data.total > shownRows(suggestions.data.rows.length) ? (
            <p data-testid="onboarding-preview-more" className="mt-2 text-xs text-ink-soft">
              통과 <span className="font-numeric">{suggestions.data.total}</span>건 가운데{' '}
              <span className="font-numeric">{shownRows(suggestions.data.rows.length)}</span>건입니다 —{' '}
              <Link to="/" className="underline">
                오늘의 공고
              </Link>
              에서 전부 봅니다.
            </p>
          ) : null}
        </>
      )}
    </div>
  );
}

/** 미리보기 한 줄 — 제목 · 압축 금액 · D-day. 카드의 축약이라 판정 배지를 싣지 않는다. */
function PreviewRow({ suggestion, now }: { readonly suggestion: SuggestedNotice; readonly now: Date }) {
  const won = suggestion.baseAmountWon;
  const compact = won === null || won === undefined ? null : compactAmountTextOf(won, suggestion.baseAmountCurrency);
  const days = dayCountText(daysUntil(suggestion.deadlineAt, now));
  return (
    <li className={cardClass('sm')}>
      <Link
        to={worksheetPathOf(suggestion)}
        data-testid={`onboarding-preview-${suggestion.noticeNumber}`}
        className="flex min-h-11 items-center rounded-md text-sm font-medium break-words hover:underline"
      >
        {suggestion.title ?? suggestion.noticeNumber}
      </Link>
      {/* **없는 축은 빠진다**(빈 자리를 만들지 않는다) — 곁다리에 부재 문면을 늘어놓으면 그
          자리가 본문보다 시끄러워진다. 값이 궁금하면 제목을 눌러 워크시트에서 본다. */}
      <p className="font-numeric text-xs text-ink-soft">
        {[compact, days].filter((one): one is string => one !== null).join(' · ')}
      </p>
    </li>
  );
}

/**
 * 단계 하나의 폼 — **설정 화면과 같은 컴포넌트**다(D-7E2b-8). 단계가 늘면 이 `switch` 가
 * 소진되지 않아 컴파일이 막는다.
 */
function StepBody({
  step,
  profile,
  onSaved,
  onSessionOpen,
}: {
  readonly step: OnboardingStepId;
  readonly profile: Profile;
  readonly onSaved: () => void;
  readonly onSessionOpen: (open: boolean) => void;
}) {
  switch (step) {
    case 'BUSINESS_DETAILS':
      return <ProfileDetailsCard profile={profile} onSaved={onSaved} />;
    case 'QUALIFICATION_FACTS':
      return <ProfileFactsCard profile={profile} onSaved={onSaved} />;
    case 'CONSTRUCTION_CAPACITY':
      return <ProfileCapacityCard onSaved={onSaved} />;
    case 'BUDGET':
    case 'WATCH':
      return (
        <OnboardingStrategyStep
          fields={STEP_STRATEGY_FIELDS[step]}
          onSaved={onSaved}
          onSessionOpen={onSessionOpen}
        />
      );
    default: {
      const unreachable: never = step;
      throw new Error(`모르는 단계: ${String(unreachable)}`);
    }
  }
}

/** 전략 단계 — 쓰기는 **편집 세션 하나**를 지난다(계약에 전략을 직접 쓰는 operation 이 없다). */
function OnboardingStrategyStep({
  fields,
  onSaved,
  onSessionOpen,
}: {
  readonly fields: readonly StrategyField[];
  readonly onSaved: () => void;
  readonly onSessionOpen: (open: boolean) => void;
}) {
  const strategy = useQuery({ queryKey: STRATEGY_QUERY_KEY, queryFn: readStrategy });

  if (strategy.isPending) {
    return <Skeleton testId="onboarding-strategy-loading" />;
  }
  if (strategy.isError) {
    return isUnauthorized(strategy.error) ? <SignedOutFace /> : (
      <ErrorFace testId="onboarding-strategy-error" onRetry={() => void strategy.refetch()} />
    );
  }

  return (
    <OnboardingStrategyFields
      strategy={strategy.data}
      fields={fields}
      onSaved={onSaved}
      onSessionOpen={onSessionOpen}
    />
  );
}

function OnboardingStrategyFields({
  strategy,
  fields,
  onSaved,
  onSessionOpen,
}: {
  readonly strategy: StrategyReadResponse;
  readonly fields: readonly StrategyField[];
  readonly onSaved: () => void;
  readonly onSessionOpen: (open: boolean) => void;
}) {
  const session = useStrategyEditSession(strategy, onSaved);

  /**
   * 열린 세션을 **위로 알린다** — 마법사가 그동안 단계 탐색을 닫는다(v r1 L-1). 언마운트에서
   * 반드시 `false` 를 보내 「세션이 열린 채 사라진 단계」가 탐색을 영원히 막지 않게 한다.
   */
  const { inProgress } = session;
  useEffect(() => {
    onSessionOpen(inProgress);
    return () => onSessionOpen(false);
  }, [inProgress, onSessionOpen]);

  return (
    <div className="flex flex-col gap-3">
      <StrategyWriteFailure session={session} />
      <StrategyEditPanel session={session} strategy={strategy} />
      <dl className="grid gap-3 sm:grid-cols-2">
        {fields.map((field) => (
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
  );
}

/**
 * 셸·홈에서 A 로 가는 **진입 하나**(D-7E2b-4) — 서버의 `pending` 이 비어 있지 않을 때만 뜬다.
 * 체크리스트를 읽지 못했거나 아직 못 읽었으면 **아무것도 그리지 않는다**(없는 사실을 지어내지
 * 않는다).
 */
export function OnboardingBanner() {
  const checklist = useQuery({ queryKey: ONBOARDING_QUERY_KEY, queryFn: readOnboardingChecklist });
  const pending = checklist.data?.pending.length ?? 0;

  if (checklist.data === undefined || pending === 0) {
    return null;
  }
  const progress = progressOf(checklist.data);
  const percent = progress.total === 0 ? 0 : Math.round((progress.done / progress.total) * 100);
  return (
    <div data-testid="onboarding-banner" className="bv-obanner flex items-center gap-3">
      <div className="min-w-0 flex-1">
        {/*
          **세는 것을 그대로 말한다**(M18/18A D-4). 앞 판은 「자격 판정에 필요한 정보 N개」였고,
          여덟 항목 가운데 면허 판정이 읽는 것은 **면허 하나**다 — 그 N 은 판정에 필요한 수가
          아니었다. 둘째 줄의 약속(「더 정확히 골라드려요」)도 걷고 **좁히는 값과 판정이 읽는 값**을
          항목 이름으로 댄다. 두 문면은 사전에서 온다(D-7).
        */}
        <p className="text-13p5 font-bold">
          {ONBOARDING_BANNER_PENDING_PREFIX} {pending}
          {ONBOARDING_BANNER_PENDING_SUFFIX}
        </p>
        <small className="mt-0.5 block text-11p5">{ONBOARDING_BANNER_WHY}</small>
        <div
          className="bv-track mt-2"
          role="progressbar"
          aria-label="시작하기 진행률"
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={percent}
        >
          <span style={{ width: `${percent}%` }} />
        </div>
      </div>
      <Link to="/start" className={`shrink-0 ${controlClass('emphasis', 'md')}`}>
        {pending}
        {ONBOARDING_BANNER_LINK_SUFFIX}
      </Link>
    </div>
  );
}
