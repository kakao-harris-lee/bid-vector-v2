import { useState } from 'react';

import { replaceQualificationFacts, type Profile } from '../api/queries';
import { PROFILE_QUERY_KEY } from '../api/queryKeys';
import { Button } from '../components/Button';
import { StateBadge } from '../components/StateBadge';
import { KeyValueRow } from '../components/KeyValueRow';
import { termsOf } from '../display/editSessionDisplay';
import {
  LICENSES_DECLARED_EMPTY_TEXT,
  LICENSES_DECLARED_OFF_NOTE,
  LICENSES_DECLARED_TOGGLE_NAME,
  QUALIFICATION_STATE_DISPLAY,
  qualificationStateOf,
} from '../display/profileDisplay';
import { displayOrUnknown } from '../display/stateDisplay';

import { attemptOf, ProfileWriteFailure, useProfileWrite } from './profileWrites';

/** 자격 사실 폼 — 세 어휘 배열과 신고 여부. 기본값을 지어내지 않는다. */
interface FactsForm {
  readonly businessTypes: string;
  readonly licensesDeclared: boolean;
  readonly licenseNames: string;
  readonly regionTerms: string;
}

/** 서버가 준 프로필에서 폼의 출발값을 만든다 — **값을 더하지 않는다**(보이는 것이 그대로다). */
function factsFormOf(profile: Profile): FactsForm {
  return {
    businessTypes: profile.businessTypes.join(', '),
    licensesDeclared: profile.licensesDeclared,
    licenseNames: profile.licenseNames.join(', '),
    regionTerms: profile.regionTerms.join(', '),
  };
}

/**
 * 자격 사실(업종·면허·지역어) — **절 단위 교체**다. 세 상태(프로필 입력 전 / 면허 입력 전 /
 * 입력함)가 서버의 두 boolean 에서 나오고 화면이 그것을 추론하지 않는다.
 *
 * 체크리스트 항목 `BUSINESS_TYPES`·`LICENSES` 가 이 폼 하나에 묶인다(M7/7E-2b 착수 실측) —
 * 그래서 마법사의 한 단계가 이 카드다.
 */
export function ProfileFactsCard({
  profile,
  onSaved,
}: {
  readonly profile: Profile;
  readonly onSaved?: () => void;
}) {
  const [facts, setFacts] = useState<FactsForm | null>(null);
  const save = useProfileWrite(replaceQualificationFacts, PROFILE_QUERY_KEY, () => {
    setFacts(null);
    onSaved?.();
  });

  const qualification = qualificationStateOf(profile);
  const form = facts ?? factsFormOf(profile);

  return (
    <>
      <ProfileWriteFailure attempts={[attemptOf(save)]} />
      <div className="rounded-md border border-line p-3">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-sm font-medium">자격 사실</span>
          <StateBadge
            display={displayOrUnknown(QUALIFICATION_STATE_DISPLAY, qualification)}
            testId="qualification-state"
          />
        </div>
        <dl className="mt-3 grid gap-3 sm:grid-cols-3">
          <KeyValueRow
            label="업종"
            value={profile.businessTypes.length === 0 ? null : profile.businessTypes.join(', ')}
            testId="profile-business-types"
            absence="notEntered"
          />
          {/*
            **입력 여부가 가른다 — 목록의 길이가 아니다**(계약 갱신 ⑦ D-35). 입력했는데 목록이
            비었으면 그 빈 목록은 부재가 아니라 **답**이고(면허를 갖지 않은 계정), 그 값을 사전이
            든다. 길이로 부재 사유를 고르면 같은 카드의 배지가 「입력함」인데 이 줄이 「아직 입력
            전」이라 말한다 — `qualificationStateOf` 가 길이로 추론하지 않는 것과 같은 까닭이다.
          */}
          <KeyValueRow
            label="면허"
            value={
              profile.licensesDeclared
                ? (profile.licenseNames.join(', ') || LICENSES_DECLARED_EMPTY_TEXT)
                : null
            }
            testId="profile-licenses"
            absence="notEntered"
          />
          <KeyValueRow
            label="지역어"
            value={profile.regionTerms.length === 0 ? null : profile.regionTerms.join(', ')}
            testId="profile-region-terms"
            absence="notEntered"
          />
        </dl>
        <div className="mt-3 grid gap-2 sm:grid-cols-3">
          <label className="flex flex-col gap-1">
            <span className="text-xs text-ink-soft">업종(쉼표)</span>
            <input
              value={form.businessTypes}
              onChange={(event) => setFacts({ ...form, businessTypes: event.target.value })}
              className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm"
            />
          </label>
          <label className="flex flex-col gap-1">
            <span className="text-xs text-ink-soft">면허(쉼표)</span>
            <input
              disabled={!form.licensesDeclared}
              value={form.licenseNames}
              onChange={(event) => setFacts({ ...form, licenseNames: event.target.value })}
              className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm disabled:opacity-50"
            />
          </label>
          <label className="flex flex-col gap-1">
            <span className="text-xs text-ink-soft">지역어(쉼표)</span>
            <input
              value={form.regionTerms}
              onChange={(event) => setFacts({ ...form, regionTerms: event.target.value })}
              className="min-h-11 rounded-md border border-control-line bg-card px-3 text-sm"
            />
          </label>
        </div>
        {/*
          손가락이 닿는 상자는 **이 레이블**이다(M13/13B cr P-3) — 암묵 레이블이라 어디를 눌러도
          체크박스가 켜지므로 `min-h-11` 은 레이블이 들고 컨트롤은 기본 크기다. 값·동작·이름은
          라운드 2 에서도 바뀌지 않았다.
        */}
        <label className="mt-2 flex min-h-11 items-center gap-2 text-sm">
          {/*
            **문구에 묶인 locator 를 testId 로 옮긴다**(D-20). 이 라벨의 글자가 바뀌면
            (「신고」 → 「입력」 · D-28) 라벨로 잡던 세 자리가 함께 깨진다 — 여정 둘과 단위 하나가
            그것이었다. 암묵 레이블과 접근 이름은 그대로다(글자만 바뀐다).
          */}
          <input
            type="checkbox"
            data-testid="licenses-declared"
            checked={form.licensesDeclared}
            onChange={(event) => setFacts({ ...form, licensesDeclared: event.target.checked })}
          />
          {LICENSES_DECLARED_TOGGLE_NAME}
          {/* 덧말은 **선행 상태 넷 모두에서 참인 낱말**로 적는다(M18/18B D-21) — 이 자리에
              분기가 없어 **조건 없이 늘 그려지므로**, 조건부로만 참인 낱말(「적어 둔 면허가
              지워지고」·「돌아가」)은 설 수 없다. 이 절은 통째로 갈아 끼우므로 목록이 비워지고
              그 상태가 되며, 적은 계정에게 손실의 경고는 그대로 선다. 그 거동을 재는 단언은
              본문의 목록이 비는 것을 재는 test 와 **같은 자리**에 있다. */}
          <span data-testid="licenses-declared-note" className="text-xs text-ink-soft">
            {LICENSES_DECLARED_OFF_NOTE}
          </span>
        </label>
        <div className="mt-2">
          <Button
            tone="primary"
            disabled={save.isPending}
            onClick={() =>
            save.mutate({
              businessTypes: termsOf(form.businessTypes),
              licensesDeclared: form.licensesDeclared,
              // 신고하지 않으면 **비어 있어야 한다**(계약 — 아니면 400). 받아 두고 버리지 않는다.
              licenseNames: form.licensesDeclared ? termsOf(form.licenseNames) : [],
              regionTerms: termsOf(form.regionTerms),
              })
            }
          >
            자격 사실 저장
          </Button>
        </div>
      </div>
    </>
  );
}
