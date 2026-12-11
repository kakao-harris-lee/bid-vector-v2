import type { OnboardingChecklist, Profile } from '../api/queries';

import { LICENSES_DECLARED_TOGGLE_NAME } from './profileDisplay';
import type { StateDisplay } from './stateDisplay';

/**
 * 미판정 축의 어휘 — **계약에서 읽는다**(사본을 두지 않는다). `profileDisplay` 가 같은 줄을 들지만
 * 그 모듈을 들여오지 않는 것은 모듈 그래프를 늘리지 않으려는 것이고, 두 선언이 **같은 계약 칸**에서
 * 나오므로 갈릴 자리가 없다.
 */
type UnjudgedAxis = Profile['unjudgedAxes'][number];

/**
 * 시작하기 체크리스트의 표시(M7/7E-2b) — **판정은 전부 서버의 세 목록에서 온다**(7C④-3).
 * 이 파일이 드는 것은 문면·순서·단계 배정뿐이고, 어느 것도 「걸리는가 · 끝났는가」를 정하지 않는다.
 */

/** 항목 어휘 — **계약 enum 전수**다(세 목록이 같은 어휘를 쓴다). */
export type OnboardingItem = OnboardingChecklist['completed'][number];

/**
 * 항목의 상태 — 서버의 **세 목록과 그 여집합**이다. 넷째 상태를 만들지 않는다: 「해당 없음」은
 * 어느 목록에도 이름이 없다는 사실이고, 그것을 미완으로 접으면 공사로 입찰하지 않는 운영자에게
 * 영원히 끝나지 않는 항목이 보인다.
 */
export type ItemState = 'COMPLETED' | 'PENDING' | 'AWAITING' | 'NOT_APPLICABLE';

export const ITEM_STATE_DISPLAY = {
  COMPLETED: { label: '완료', tone: 'good' },
  PENDING: { label: '아직', tone: 'absent' },
  AWAITING: {
    label: '선행 대기',
    why: '앞 항목의 답이 있어야 이 항목이 걸리는지 정해집니다 — 막지도 채우지도 않습니다',
    tone: 'unjudged',
  },
  NOT_APPLICABLE: { label: '해당 없음', why: '이 계정에는 걸리지 않습니다', tone: 'neutral' },
} as const satisfies Record<ItemState, StateDisplay>;

/** 마법사의 단계 — **쓰기 단위**다(D-7E2b-7). 항목 여덟이 저장 다섯 뒤에 선다. */
export type OnboardingStepId =
  | 'BUSINESS_DETAILS'
  | 'QUALIFICATION_FACTS'
  | 'CONSTRUCTION_CAPACITY'
  | 'BUDGET'
  | 'WATCH';

export interface OnboardingStep {
  readonly id: OnboardingStepId;
  readonly label: string;
  readonly why: string;
}

/**
 * 단계의 순서 — **항목 선언 순서가 아니다**(D-7E2b-7). 선언 순서로 걸으면 같은 절 단위 교체 폼
 * (사업 정보)이 1·2·5번째에 세 번 서고 같은 절을 세 번 덮어쓴다. 체크리스트 **목록**은
 * [ONBOARDING_ITEM_ORDER] 로 선언 순서를 지킨다.
 */
export const ONBOARDING_STEPS = [
  { id: 'BUSINESS_DETAILS', label: '사업 정보', why: '상호 · 본사 소재지 · 나라장터 준비를 한 번에 저장합니다' },
  { id: 'QUALIFICATION_FACTS', label: '자격 사실', why: '업종 · 면허 · 지역어를 한 번에 저장합니다' },
  { id: 'CONSTRUCTION_CAPACITY', label: '시공능력평가액', why: '공사로 입찰하는 계정에만 걸립니다' },
  { id: 'BUDGET', label: '감시 금액대', why: '고치기 → 값 → 확인 세 걸음으로 바뀝니다' },
  { id: 'WATCH', label: '감시 관심 업종', why: '고치기 → 값 → 확인 세 걸음으로 바뀝니다' },
] as const satisfies readonly OnboardingStep[];

/**
 * 시작하기 배너의 두 줄(M18/18A D-4) — **세는 것을 그대로 말한다**. 앞 판은 「자격 판정에 필요한
 * 정보 N개가 남았어요」였고, 여덟 항목 가운데 면허 판정이 읽는 것은 **면허 하나**다(커널의 면허
 * 판정은 운영자 쪽 입력으로 `OperatorLicenses` 만 받는다) — 그래서 그 N 은 「자격 판정에 필요한」
 * 수가 아니다.
 *
 * 둘째 줄은 **좁히는 값과 판정이 읽는 값을 이름으로** 댄다: 감시 금액대·감시 관심 업종은 전략의
 * 감시 규칙(`WatchRules.budget` · `focusCategories`)으로 가서 제안 목록을 좁히고, 면허는 면허
 * 판정의 입력이다. 프로필의 「업종」은 둘 **어느 쪽도 아니다**(그 값은 ML 텍스트 합성만 읽는다) —
 * 그래서 낱말을 항목 이름 그대로 적는다.
 */
export const ONBOARDING_BANNER_PENDING_PREFIX = '아직 마치지 않은 항목이';
export const ONBOARDING_BANNER_PENDING_SUFFIX = '개 있습니다';
export const ONBOARDING_BANNER_WHY = '감시 금액대와 감시 관심 업종은 제안 목록을 좁히고, 면허는 면허 판정에 쓰입니다';

/** 배너 곁 버튼 — 가는 곳에서 **할 일을 약속하지 않는다**(지침 §2 · 계약 갱신 ⑦ D-34). */
export const ONBOARDING_BANNER_LINK_SUFFIX = '개 보기';

/**
 * 항목 → 단계 — **표시용 배정이고 판정이 아니다**. `satisfies Record<OnboardingItem, …>` 라
 * 계약이 항목을 늘리면 이 자리가 컴파일에서 멈춘다(새 항목이 조용히 어느 단계에도 안 들어가는
 * 일이 없다).
 */
export const ONBOARDING_ITEM_STEP = {
  TRADE_NAME: 'BUSINESS_DETAILS',
  NARA_READINESS: 'BUSINESS_DETAILS',
  BUSINESS_TYPES: 'QUALIFICATION_FACTS',
  LICENSES: 'QUALIFICATION_FACTS',
  HEADQUARTERS_REGION: 'BUSINESS_DETAILS',
  CONSTRUCTION_CAPACITY: 'CONSTRUCTION_CAPACITY',
  BUDGET_RANGE: 'BUDGET',
  WATCH_CONDITIONS: 'WATCH',
} as const satisfies Record<OnboardingItem, OnboardingStepId>;

/**
 * 항목의 설명 — **「채우면 무엇이 달라지는가」다**(M18/18B D-1′). 앞 판은 완료 조건이나 값의 성질을
 * 적었고(「분류 코드 완전일치」 · 「자기 신고입니다」) 그 가운데 하나는 **거짓이었다**(「업종」이
 * 「자격 판정의 입력」이라 적혀 있었는데 커널의 면허 판정은 그 값을 읽지 않는다).
 *
 * 문면의 근거는 걸음 1 이 전수한 **항목 × 그 값을 읽는 자리** 표다:
 *
 *  · 제안 목록을 좁히는 것은 **감시 조건의 둘**(금액대 → `WatchRules.budget` · 관심 업종 →
 *    `focusCategories`)이고 **프로필이 아니다**. 그 둘의 집합은 [ONBOARDING_ITEMS_NARROWING_SUGGESTIONS].
 *  · 면허 판정이 읽는 것은 **면허 하나**(커널은 운영자 쪽 입력으로 `OperatorLicenses` 만 받는다).
 *  · 낙찰자 이름과의 대조가 읽는 것은 **상호 하나**.
 *  · 「업종」은 분석의 글 입력일 뿐이고 **자격 판정도 제안 목록도 아니다** — 그래서 그 일을 **하는
 *    항목을 가리킨다**.
 *  · 본사 소재지 · 시공능력평가액은 **커널이 아직 판정하지 않는 축**이다([ONBOARDING_ITEM_UNJUDGED_AXIS]).
 *
 * **약속의 꼴은 무조건 참일 때만 쓴다**(지침 §2). 상호가 「비워 두면 ~하지 못합니다」인 이유가
 * 그것이다 — 채워도 낙찰자 상호가 공개되지 않으면 그 대조는 서지 않지만(개찰 축의 사유), 비우면
 * **반드시** 서지 않는다.
 *
 * **「신고」를 쓰지 않는다**(지침 §4 — 「신고」 → 「입력」). 18A 가 그 치환을 했는데 이 사전의 두 줄이
 * 남아 있었다: 이 설명을 **그리는 자리가 없었기 때문이다**. 보이게 하는 것과 걷는 것이 한 커밋이다.
 */
export const ONBOARDING_ITEM_DISPLAY = {
  TRADE_NAME: {
    label: '상호',
    why: '비워 두면 결과 화면이 낙찰자 이름과 대조하지 못합니다',
    tone: 'neutral',
  },
  NARA_READINESS: {
    label: '나라장터 준비',
    // 첫 문장의 근거: 커널이 등록분야의 공사 여부로 그 항목의 **적용**을 가른다(세 갈래 —
    // 분야가 비면 선행 대기 · 공사가 있으면 걸림 · 그 밖은 해당 없음).
    // 둘째 문장의 「판정」은 **화면의 낱말**이다(자격·사다리의 판정) — 등록 여부와 인증서
    // 만료일을 읽는 자리는 이 체크리스트의 완료 표시뿐이고, 자격 판정은 그 값을 읽지 않는다.
    why: '등록분야에 따라 「시공능력평가액」 항목이 필요한지가 정해집니다. 그 밖의 값은 아직 판정에 쓰지 않습니다',
    tone: 'neutral',
  },
  BUSINESS_TYPES: {
    label: '업종',
    why: '자격 판정에는 쓰지 않습니다. 제안 목록을 좁히는 것은 「감시 관심 업종」입니다',
    tone: 'neutral',
  },
  LICENSES: {
    label: '면허',
    /*
      **그 답을 내는 길을 말한다**(M18/18B D-17). 앞 판은 「보유한 면허가 없다고 답한 것도
      답입니다」였다 — 판정의 틀에서는 참이지만, 그 답을 **내는 조작**을 어느 글자도 말하지
      않았고 가장 자연스러운 조작(체크상자를 끈다)은 판정이 **서지 않는** 상태를 만든다.

      실측으로 확인한 거동 둘(구현 보고에 자리 이름까지 적었다):
       · 켠 채 목록을 비워 보내면 서버가 「입력했고 면허가 없다」로 받고 **면허 판정이 선다**
         (판정이 미신고에서만 짧게 끝난다).
       · 끈 상태는 「미신고」로 가고 판정이 **보류**되며, 화면은 그 상태를 「면허 입력 전」이라 부른다.

      조작의 이름은 그 체크상자의 글자와 **한 자리**에서 온다 — 이름이 바뀌면 이 설명이 없는
      조작을 가리키게 되는 것을 막는다(짝 단언이 그 포함을 잰다).
    */
    why: `면허 판정이 읽는 항목입니다. 보유한 면허가 없으면 「${LICENSES_DECLARED_TOGGLE_NAME}」을 켠 채 목록을 비워 주세요`,
    tone: 'neutral',
  },
  HEADQUARTERS_REGION: {
    label: '본사 소재지',
    // 미판정 축의 설명 상수를 **그대로 쓰지 않는다**(팀장 확정): 그 문장은 주어가 없어 이 줄에서는
    // 「무엇을 지원하지 않는가」가 흐려진다(소재지를 적는 일로 읽힌다).
    why: '지역 조건 확인은 아직 지원하지 않습니다. 적어 두어도 판정에는 쓰지 않습니다',
    tone: 'neutral',
  },
  CONSTRUCTION_CAPACITY: {
    label: '시공능력평가액',
    why: '공사로 입찰하는 계정에만 걸립니다 — 시공능력평가액 확인은 아직 지원하지 않습니다',
    tone: 'neutral',
  },
  BUDGET_RANGE: {
    label: '감시 금액대',
    // **빠지는 것을 전부 말한다**(M18/18B D-12). 앞 판은 「이 금액대 밖의 공고가 빠집니다」였고
    // 그 문장은 참이지만 **비교가 서지 않는 경우를 말하지 않았다**: 감시 규칙의 예산 축은
    // 금액을 견줄 수 없으면 그 축을 **판정 불가**로 내고, 판정 불가도 감시 판정을 막아 그
    // 공고가 목록에서 빠진다. 그래서 「금액대 안의 공고는 다 남는다」로 읽히는 여지가 있었다.
    //
    // 견줄 수 없는 갈래를 **열거하지 않는다**(cr r1 L-2 — 앞 판의 주석은 둘만 적었고 커널은
    // 셋을 낸다: 기초금액 부재 · 출처 미선언 · 과세 처리 불일치). 화면 문장은 「금액을 견줄 수
    // 없는 공고」라 **비교가 서지 않는 모든 경우**를 덮으므로, 주석도 그 술어로 적는다 —
    // 커널이 갈래를 늘리는 날 이 주석이 뒤처지지 않는다.
    why: '적으면 이 금액대 밖의 공고와 금액을 견줄 수 없는 공고가 제안 목록에서 빠집니다',
    tone: 'neutral',
  },
  WATCH_CONDITIONS: {
    label: '감시 관심 업종',
    why: '고른 업종의 공고만 제안 목록에 올라옵니다 — 분류 코드가 똑같아야 맞습니다',
    tone: 'neutral',
  },
} as const satisfies Record<OnboardingItem, StateDisplay>;

/**
 * **제안 목록을 좁히는 항목** — 설명과 배너가 이 한 선언을 가리킨다(M18/18B D-1′).
 *
 * 왜 선언인가: 배너의 둘째 줄이 그 둘을 **이름으로** 대고(18A D-4) 항목별 설명도 같은 사실을
 * 말한다. 두 자리가 각자 적으면 한쪽만 고쳐지는 날이 오고, 그때 화면이 **서로 다른 두 집합**을
 * 가리킨다. 짝 단언이 두 자리를 이 선언과 맞댄다.
 *
 * 근거: `ListSuggestionsUseCase` 의 후보 prefilter·감시 게이트가 읽는 것은 전략의 `WatchRules`
 * 하나이고, 시작하기가 덮는 축은 그 일곱 가운데 **둘**이다(나머지 넷은 설정의 전략 편집에서 온다).
 */
export const ONBOARDING_ITEMS_NARROWING_SUGGESTIONS = [
  'BUDGET_RANGE',
  'WATCH_CONDITIONS',
] as const satisfies readonly OnboardingItem[];

/**
 * **아직 판정하지 않는 축에 매인 항목** — 그 항목의 설명이 「아직 지원하지 않습니다」를 말하는 근거다.
 *
 * 커널이 같은 사실을 적는다(`workflow/.../profile/OnboardingChecklist.kt` 의 열거 KDoc): 「이 둘의
 * 「완료」는 **입력이 있다**는 뜻일 뿐이다 — 그 값으로 자격을 판정하는 경로는 아직 없다」.
 *
 * `Partial<Record<…>>` 이고 값이 미판정 축 어휘라, **판정이 생기는 날** 그 slice 가 커널의 열거에서
 * 그 축을 지우면 이 자리가 `tsc` 에서 멈춘다 — 「판정이 생겼는데 아직 지원하지 않는다고 말하는」
 * 상태가 조용히 남지 않는다.
 */
/**
 * 시작하기의 **그 항목으로 가는 주소**(M18/18B D-8′ⓐ).
 *
 * 앞 판에서 워크시트의 「면허 입력하기」는 `/start` 로 갔다 — **화면 전체**다. 미완이 여럿이면
 * 마법사가 단계 차례에서 앞선 것을 고르므로 면허 절이 **닫힌 채** 섰고, 운영자는 그 자리를 다시
 * 찾아야 했다.
 *
 * 축이 **항목**인 이유: 그 어휘는 계약 enum 이고([ONBOARDING_ITEM_STEP] 이 전수를 컴파일로 든다)
 * 부르는 쪽이 아는 것도 「면허」라는 **항목**이다. 단계 축이면 호출부가 내부 단계 이름을 알아야
 * 하고, 계약이 항목을 옮기는 날 그 주소가 조용히 틀린다.
 *
 * 경로 글자는 라우트 표의 자리와 같아야 한다 — 그 표를 들여오면 화면 → 표 → 화면 고리가 생기므로
 * (`paths.ts` 의 KDoc 이 그 사유를 든다) 글자로 적고 짝 단언이 라우트 표와 맞댄다.
 */
export const ONBOARDING_PATH = '/start';

/** 주소의 질의 이름 — 화면과 부르는 쪽이 **같은 상수**를 쓴다(사본을 두지 않는다). */
export const ONBOARDING_ITEM_PARAM = 'item';

export function onboardingItemPath(item: OnboardingItem): string {
  return `${ONBOARDING_PATH}?${ONBOARDING_ITEM_PARAM}=${encodeURIComponent(item)}`;
}

/**
 * 주소의 질의 → 열 단계. **어휘 밖의 값은 무시한다**(`null`).
 *
 * 폴백으로 다른 단계를 열지 않는 것이 요점이다: 모르는 값에 첫 단계를 주면 그 값이 조용히
 * 「첫 단계」로 읽히고, 그때 화면은 **묻지도 않은 자리**를 연다. 무시하면 평소의 「첫 미완」
 * 거동 그대로다.
 *
 * `Object.hasOwn` 이다 — 맨 색인은 `constructor` 같은 프로토타입 이름에서 표 밖 값을 답으로
 * 낸다(이 저장소의 조회 관례 그대로).
 */
export function stepForItemParam(raw: string | null): OnboardingStepId | null {
  if (raw === null || !Object.hasOwn(ONBOARDING_ITEM_STEP, raw)) {
    return null;
  }
  return ONBOARDING_ITEM_STEP[raw as OnboardingItem];
}

export const ONBOARDING_ITEM_UNJUDGED_AXIS = {
  HEADQUARTERS_REGION: 'QUAL_08_REGION',
  CONSTRUCTION_CAPACITY: 'QUAL_11_CONSTRUCTION_CAPACITY',
} as const satisfies Partial<Record<OnboardingItem, UnjudgedAxis>>;

/**
 * 항목의 **선언 순서** — 서버가 목록마다 선언 순서를 지키지만 목록이 셋이라 전체 순서는 여기
 * 한 자리에 있다. 어휘의 완전성은 [ONBOARDING_ITEM_STEP] 이 컴파일로 들고, **순서 자체**는
 * 생성 타입에서 읽는 게이트(`scripts/onboarding-vocabulary.test.mjs`)가 맞댄다.
 */
export const ONBOARDING_ITEM_ORDER = [
  'TRADE_NAME',
  'NARA_READINESS',
  'BUSINESS_TYPES',
  'LICENSES',
  'HEADQUARTERS_REGION',
  'CONSTRUCTION_CAPACITY',
  'BUDGET_RANGE',
  'WATCH_CONDITIONS',
] as const satisfies readonly OnboardingItem[];

export interface ItemRow {
  readonly item: OnboardingItem;
  readonly state: ItemState;
  /** `AWAITING` 일 때 **서버가 준** 선행 항목 — 그 밖에는 `null` 이다(짝을 지어내지 않는다). */
  readonly prerequisite: OnboardingItem | null;
}

/** 항목 전수를 선언 순서로 — 상태는 **세 목록의 멤버십**이고 그 밖은 여집합이다. */
export function itemRowsOf(checklist: OnboardingChecklist): readonly ItemRow[] {
  const completed = new Set<string>(checklist.completed);
  const pending = new Set<string>(checklist.pending);
  const awaiting = new Map<string, OnboardingItem>(
    checklist.awaiting.map((pair) => [pair.item, pair.prerequisite]),
  );

  return ONBOARDING_ITEM_ORDER.map((item) => {
    const prerequisite = awaiting.get(item);
    if (prerequisite !== undefined) {
      return { item, state: 'AWAITING', prerequisite };
    }
    if (completed.has(item)) {
      return { item, state: 'COMPLETED', prerequisite: null };
    }
    return { item, state: pending.has(item) ? 'PENDING' : 'NOT_APPLICABLE', prerequisite: null };
  });
}

/**
 * 진행률 — 분모는 **걸리는 항목**(완료 + 미완)뿐이다. 어휘 크기로 나누면 「해당 없음」이 있는
 * 계정은 100% 가 되지 않고, `awaiting` 을 분모에 넣으면 선행이 풀리기 전까지 막힌 것처럼 보인다
 * (D-7C4-2 — 막지도 채우지도 않는다).
 */
export function progressOf(checklist: OnboardingChecklist): { readonly done: number; readonly total: number } {
  return { done: checklist.completed.length, total: checklist.completed.length + checklist.pending.length };
}

/**
 * [after] **뒤의** 첫 미완 단계 — 뒤에 없으면 앞으로 한 바퀴 돌아 찾는다. 미완이 어디에도 없으면
 * `null` 이다(선행 대기만 남은 단계는 걸을 자리가 아니다).
 *
 * [after] 가 `null` 이면 **처음부터** 찾는다 — 마법사가 아직 아무 데도 머물지 않았을 때의 자리다.
 *
 * 「뒤부터」인 이유(CR r2 LOW): 저장 뒤에 **늘 첫 미완**으로 가면 운영자가 일부러 뒷단계를 골라
 * 저장했을 때 앞쪽으로 끌려간다. 마법사의 걸음은 앞으로 가는 것이고, 뒤에 미완이 남지 않았을
 * 때에만 앞의 미완으로 되돌아온다.
 */
export function nextStepWithPending(
  checklist: OnboardingChecklist,
  after: OnboardingStepId | null,
): OnboardingStepId | null {
  const pendingSteps = new Set<OnboardingStepId>(
    checklist.pending.map((item) => ONBOARDING_ITEM_STEP[item]),
  );
  const order = ONBOARDING_STEPS.map((step) => step.id);
  const start = after === null ? 0 : order.indexOf(after) + 1;
  for (let step = 0; step < order.length; step += 1) {
    const id = order[(start + step) % order.length];
    if (id !== undefined && pendingSteps.has(id)) {
      return id;
    }
  }
  return null;
}
