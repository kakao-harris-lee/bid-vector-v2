/**
 * **시작하기 배너 — 제 모듈이다**(M18/18R-4 · 계약 E-1).
 *
 * 배너가 설 자리가 주 탭 화면 넷으로 늘면서 이 모듈이 생겼다. 자리는 「결과」다: 그 화면은 쓰기
 * 도달 게이트에 **읽기 전용**으로 선언돼 있는데, 배너를 시작하기 화면에서 수입하면 그 모듈이
 * 끌고 오는 프로필·전략 카드의 쓰기 아홉이 그 선언을 깬다(착수 실측에서 그 아홉을 실제로 봤다).
 * 그래서 배너는 **읽기 하나만 수입하는 자리**에 산다 — 이 파일에 쓰기를 들이면 그 게이트가
 * 「결과」에서 붉는다.
 *
 * 질의 키가 함께 사는 까닭은 **무효화하는 쪽과 읽는 쪽이 같은 값을 쓰기 때문**이다 — 마법사가
 * 저장 뒤 이 키를 지우면 배너의 수가 따라 바뀐다.
 */
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';

import { readOnboardingChecklist } from '../api/queries';
import { controlClass } from '../components/Button';
import {
  ONBOARDING_BANNER_LINK_SUFFIX,
  ONBOARDING_BANNER_PENDING_PREFIX,
  ONBOARDING_BANNER_PENDING_SUFFIX,
  ONBOARDING_BANNER_WHY,
  progressOf,
} from '../display/onboardingDisplay';

export const ONBOARDING_QUERY_KEY = ['onboarding-checklist'] as const;

/**
 * 주 탭 화면마다 A 로 가는 **진입 하나**(D-7E2b-4 · M18/18R-4 계약 D-4) — 서버의 `pending` 이
 * 비어 있지 않을 때만 뜬다.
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
