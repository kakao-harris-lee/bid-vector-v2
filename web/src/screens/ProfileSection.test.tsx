// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import * as queries from '../api/queries';
import { ABSENCE_REASONS, absenceTextOf } from '../display/absence';
import { ONBOARDING_ITEM_DISPLAY } from '../display/onboardingDisplay';
import {
  LICENSES_DECLARED_EMPTY_TEXT,
  LICENSES_DECLARED_OFF_NOTE,
  NARA_REGISTRATION_DISPLAY,
  QUALIFICATION_STATE_DISPLAY,
} from '../display/profileDisplay';

import { UNJUDGED_AXES_EMPTY_TEXT } from '../display/worksheetDisplay';
import { ProfileSection } from './ProfileSection';

vi.mock('../api/queries');

type Profile = queries.Profile;

function profile(overrides: Partial<Profile> = {}): Profile {
  return {
    qualificationDeclared: false,
    businessTypes: [],
    licensesDeclared: false,
    licenseNames: [],
    regionTerms: [],
    naraRegistration: 'UNANSWERED',
    naraRegisteredFields: [],
    unjudgedAxes: [],
    ...overrides,
  };
}

/**
 * **라우터 안에서 띄운다**(M13/13B). 쓰기 실패 얼굴이 로그인으로 가는 길에 **지금 자리**를
 * 싣게 되면서(돌아올 자리), 그 얼굴이 라우터 맥락을 요구한다 — 출하 트리에서는 언제나 그
 * 안이고, 이 harness 만 밖이었다.
 */
function renderSection() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter([
    {
      path: '/',
      element: (
        <QueryClientProvider client={client}>
          <ProfileSection />
        </QueryClientProvider>
      ),
    },
  ]);
  return render(<RouterProvider router={router} />);
}

const mocked = vi.mocked(queries);

beforeEach(() => {
  vi.resetAllMocks();
  mocked.readProfile.mockResolvedValue(profile());
  mocked.listConstructionCapacities.mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
});

/**
 * 면허의 **선행 상태 넷** — 18A 의 배지↔줄 표(계약 갱신 ⑦ D-35)와 18B 의 덧말 단언(D-23)이
 * **같은 모집단**을 돈다. 손 목록을 둘로 두면 한쪽만 늘어 다른 쪽이 조용히 좁아진다.
 */
const LICENSE_FACES: readonly { 이름: string; patch: Partial<Profile>; badge: string; row: string }[] = [
  { 이름: '프로필 없음', patch: {}, badge: QUALIFICATION_STATE_DISPLAY.UNSET.label, row: absenceTextOf('notEntered') },
  {
    이름: '면허 입력 안 함',
    patch: { qualificationDeclared: true, licensesDeclared: false },
    badge: QUALIFICATION_STATE_DISPLAY.LICENSES_NOT_DECLARED.label,
    row: absenceTextOf('notEntered'),
  },
  {
    이름: '입력함 + 빈 목록',
    patch: { qualificationDeclared: true, licensesDeclared: true, licenseNames: [] },
    badge: QUALIFICATION_STATE_DISPLAY.DECLARED.label,
    row: LICENSES_DECLARED_EMPTY_TEXT,
  },
  {
    이름: '입력함 + 목록',
    patch: { qualificationDeclared: true, licensesDeclared: true, licenseNames: ['토목공사업'] },
    badge: QUALIFICATION_STATE_DISPLAY.DECLARED.label,
    row: '토목공사업',
  },
];

describe('프로필 — 보이는 값은 API 가 준 값이다', () => {
  it('미설정이면 그 얼굴이고 목록은 빈 자리다', async () => {
    renderSection();

    expect((await screen.findByTestId('qualification-state')).textContent).toContain(
      QUALIFICATION_STATE_DISPLAY.UNSET.label,
    );
    // **프로필 값은 운영자가 적는 칸이다**(H-4) — 빈 자리의 사유가 서버 축이 아니다.
    expect((await screen.findByTestId('profile-business-types')).textContent).toBe(absenceTextOf('notEntered'));
    expect((await screen.findByTestId('profile-business-types')).textContent).not.toBe(absenceTextOf('notSent'));
  });

  /**
   * **선행 상태 넷에서 배지와 줄을 함께 읽는다**(계약 갱신 ⑦ D-35). 둘을 따로 보면 셋째 상태
   * (입력했고 목록이 빈)에서 배지가 「입력함」인데 줄이 「아직 입력 전」이라 말하는 것을 아무도
   * 보지 못한다 — 그 어긋남이 이 표의 한 행이다. 기대값은 **사전에서** 온다(D-7).
   */
  it.each(LICENSE_FACES)('면허 줄이 배지와 같은 사실을 말한다 — $이름', async ({ patch, badge, row }) => {
    mocked.readProfile.mockResolvedValue(profile(patch));
    renderSection();

    expect((await screen.findByTestId('qualification-state')).textContent).toContain(badge);
    expect((await screen.findByTestId('profile-licenses')).textContent).toBe(row);
  });

  /**
   * **같은 카드의 문장 넷이 한 사실을 말한다**(M18/18B D-23). 위 표가 배지 ↔ 줄을 보고, 이
   * 자리가 **덧말**을 같은 선행 상태 넷에 걸어 본다.
   *
   * 덧말은 **조건 없이 늘 그려지므로**(그리는 자리에 분기가 없다) 네 상태에서 **같은 글자**여야
   * 하고 그 글자가 넷 모두에서 참이어야 한다(D-21). 「같은 글자인가」를 재는 것이 요점이다 —
   * 상태마다 다른 글자를 그리기 시작하면 그 순간부터 「늘 참」이라는 전제가 깨진다.
   */
  it.each(LICENSE_FACES)('덧말이 그 상태의 얼굴과 어긋나지 않는다 — $이름', async ({ patch }) => {
    mocked.readProfile.mockResolvedValue(profile(patch));
    renderSection();

    const note = await screen.findByTestId('licenses-declared-note');

    /*
      네 상태에서 **같은 글자**다 — 그리는 자리에 분기가 없다. 이 한 줄이 이 표가 재는 전부다.

      **문면 자체를 보는 단언을 여기 두지 않는다**(M18/18R-3 · 계약 D-29 ⓑ). 앞 판은 이 아래에
      셋을 더 두었다 — 상태 이름을 담는가 · 조건부로만 참인 낱말 둘이 없는가. 위 등식이 서면
      그 셋은 **상수만 보고 답이 정해진다**: 네 행에서 같은 값을 네 번 다시 재고, 화면이 무엇을
      그리든 붉을 수 없다(하나는 그 상수가 라벨을 끼워 넣어 만들어지므로 **항등**이었다).
      그 셋이 사는 자리는 상수 층(`onboardingDisplay.test.ts` 의 「끈 상태의 덧말」)이고 거기
      비공허 가드와 함께 있다.
    */
    expect(note.textContent).toBe(LICENSES_DECLARED_OFF_NOTE);
  });

  /**
   * **시작하기의 지시를 따른 계정이 모순을 보지 않는다**(D-23).
   *
   * 「면허」 항목 설명(D-17)은 「보유한 면허가 없으면 **켠 채 목록을 비워** 주세요」라 지시한다.
   * 그 지시를 따르면 선행 상태 셋째(입력함 + 빈 목록)가 되는데, 앞 판의 면허 줄은 **목록의
   * 길이**로 갈라 그 상태에서 부재 사유(「아직 입력 전」)를 그렸다 — 배지는 「입력함」인데
   * 줄은 「입력 전」이라, 지시를 따른 계정이 **어긋난 두 문장**을 함께 읽었다. 18A 가 그 가름을
   * 입력 여부로 바꿔 닫았고, 이 단언은 **그 둘이 함께 서 있는지**를 본다.
   */
  it('항목 설명이 만들라는 상태에서 면허 줄이 부재를 말하지 않는다', async () => {
    const why = ONBOARDING_ITEM_DISPLAY.LICENSES.why ?? '';
    expect(why, '그 설명이 「켠 채 비우라」고 지시하지 않는다').toContain('비워');

    mocked.readProfile.mockResolvedValue(
      profile({ qualificationDeclared: true, licensesDeclared: true, licenseNames: [] }),
    );
    renderSection();

    const row = (await screen.findByTestId('profile-licenses')).textContent ?? '';
    expect(row).toBe(LICENSES_DECLARED_EMPTY_TEXT);
    // 부재 사유 전수가 그 자리에 서지 않는다(한 꼴만 막으면 다른 꼴로 돌아온다).
    for (const reason of ABSENCE_REASONS) {
      expect(row, `면허 줄이 부재 사유(${reason})를 말한다`).not.toContain(absenceTextOf(reason));
    }
  });

  /** 빈 목록은 **신고된 빈 값이 아니다** — 두 얼굴이 달라야 한다. */
  it('면허 미신고와 미설정이 다른 얼굴이다', async () => {
    mocked.readProfile.mockResolvedValue(profile({ qualificationDeclared: true, licensesDeclared: false }));
    renderSection();

    expect((await screen.findByTestId('qualification-state')).textContent).toContain(
      QUALIFICATION_STATE_DISPLAY.LICENSES_NOT_DECLARED.label,
    );
  });

  it('나라장터 「미응답」을 미등록으로 접지 않는다', async () => {
    renderSection();

    const badge = await screen.findByTestId('nara-registration');
    expect(badge.textContent).toContain(NARA_REGISTRATION_DISPLAY.UNANSWERED.label);
    expect(badge.textContent).not.toContain(NARA_REGISTRATION_DISPLAY.NOT_REGISTERED.label);
  });

  it('상호·소재지·등록 분야를 API 가 준 그대로 보인다', async () => {
    mocked.readProfile.mockResolvedValue(
      profile({
        tradeName: '합성건설',
        headquartersRegion: 'JEJU',
        naraRegistration: 'REGISTERED',
        naraRegisteredFields: ['CONSTRUCTION', 'GOODS'],
      }),
    );
    renderSection();

    expect((await screen.findByTestId('profile-trade-name')).textContent).toBe('합성건설');
    expect((await screen.findByTestId('profile-region')).textContent).toBe('제주');
    expect((await screen.findByTestId('profile-nara-fields')).textContent).toBe('공사, 물품');
  });

  /** G2 — 「아직 판정하지 않는 축」은 **서버가 준 목록**에서 그린다. */
  it('미판정 축을 서버가 준 목록 그대로 그린다', async () => {
    mocked.readProfile.mockResolvedValue(
      profile({ unjudgedAxes: ['QUAL_08_REGION', 'QUAL_11_CONSTRUCTION_CAPACITY'] }),
    );
    renderSection();

    const box = await screen.findByTestId('unjudged-axes');
    expect(within(box).getByTestId('unjudged-QUAL_08_REGION')).toBeTruthy();
    expect(within(box).getByTestId('unjudged-QUAL_11_CONSTRUCTION_CAPACITY')).toBeTruthy();
    expect(within(box).queryByTestId('unjudged-QUAL_10_PERFORMANCE')).toBeNull();
  });

  it('서버가 미판정 축을 비워 보내면 그 사실을 말한다 — 셋을 지어내지 않는다', async () => {
    renderSection();

    const box = await screen.findByTestId('unjudged-axes');
    expect(box.textContent).toContain(UNJUDGED_AXES_EMPTY_TEXT);
    expect(within(box).queryByTestId('unjudged-QUAL_08_REGION')).toBeNull();
  });
});

describe('프로필 — 쓰기는 계약의 모양을 지킨다', () => {
  it('자격 사실을 절 단위로 교체한다', async () => {
    mocked.replaceQualificationFacts.mockResolvedValue(profile({ qualificationDeclared: true }));
    renderSection();

    fireEvent.change(await screen.findByLabelText('업종(쉼표)'), { target: { value: '건축, 토목' } });
    fireEvent.change(screen.getByLabelText('지역어(쉼표)'), { target: { value: '제주' } });
    fireEvent.click(screen.getByRole('button', { name: '자격 사실 저장' }));

    await waitFor(() => expect(mocked.replaceQualificationFacts).toHaveBeenCalled());
    expect(mocked.replaceQualificationFacts.mock.calls[0]![0]).toStrictEqual({
      businessTypes: ['건축', '토목'],
      licensesDeclared: false,
      licenseNames: [],
      regionTerms: ['제주'],
    });
  });

  /** 계약의 `uniqueItems: true` — 중복이 **본문에 실리지 않는다**(CR r2 L2R-5). */
  it('중복 업종을 적어도 본문에는 한 번만 실린다', async () => {
    mocked.replaceQualificationFacts.mockResolvedValue(profile({ qualificationDeclared: true }));
    renderSection();

    fireEvent.change(await screen.findByLabelText('업종(쉼표)'), { target: { value: '건축, 건축, 토목' } });
    fireEvent.click(screen.getByRole('button', { name: '자격 사실 저장' }));

    await waitFor(() => expect(mocked.replaceQualificationFacts).toHaveBeenCalled());
    expect(mocked.replaceQualificationFacts.mock.calls[0]![0].businessTypes).toStrictEqual(['건축', '토목']);
  });

  /** 신고하지 않으면 면허 목록은 **비어 있어야 한다**(계약 — 아니면 400). */
  it('면허 미신고면 적어 둔 면허를 보내지 않는다', async () => {
    mocked.readProfile.mockResolvedValue(
      profile({ qualificationDeclared: true, licensesDeclared: true, licenseNames: ['토목공사업'] }),
    );
    mocked.replaceQualificationFacts.mockResolvedValue(profile());
    renderSection();

    fireEvent.click(await screen.findByTestId('licenses-declared'));
    fireEvent.click(screen.getByRole('button', { name: '자격 사실 저장' }));

    await waitFor(() => expect(mocked.replaceQualificationFacts).toHaveBeenCalled());
    const body = mocked.replaceQualificationFacts.mock.calls[0]![0];
    expect(body.licensesDeclared).toBe(false);
    expect(body.licenseNames).toStrictEqual([]);
  });

  /**
   * **누르기 전에 그 결과를 말한다 — 선행 상태 넷 모두에서 참인 낱말로**(M18/18B D-21).
   *
   * 위 test 가 재는 것이 바로 그 결과다 — 그 체크상자를 끄고 저장하면 본문의 목록이 **빈 채로**
   * 나가고, 서버는 그 절을 병합하지 않고 갈아 끼운다. 그래서 이 단언을 **같은 자리**에 둔다:
   * 거동을 재는 test 와 그 거동을 말하는 글자가 함께 움직인다. 폼이 끈 상태에서 목록을
   * **보존해** 보내게 바꾸면 위 test 가 붉고, 그러면 이 글자도 거짓이 된다.
   *
   * 앞 판 둘의 낱말이 돌아오지 않는다 — 「남아」(이미 적은 계정에게 거짓)와
   * 「돌아가」(미신고·미설정 계정에게 거짓: 머물거나 나아간다).
   */
  it('끈 상태의 덧말이 목록이 비워지는 것과 되는 상태를 함께 말한다', async () => {
    mocked.readProfile.mockResolvedValue(
      profile({ qualificationDeclared: true, licensesDeclared: true, licenseNames: ['토목공사업'] }),
    );
    renderSection();

    await screen.findByTestId('licenses-declared');
    const note = screen.getByTestId('licenses-declared-note');

    // 무엇이 일어나는가 — 「비워진다」가 그 낱말이다(네 상태 모두에서 참이다).
    expect(note.textContent).toContain('비워지고');
    // 조건부로만 참인 앞 판의 낱말 둘이 돌아오지 않는다.
    expect(note.textContent, '이미 적은 계정에게 거짓인 낱말이 돌아왔다').not.toContain('남아');
    expect(note.textContent, '미신고·미설정 계정에게 거짓인 낱말이 돌아왔다').not.toContain('돌아가');
    // 되는 상태의 이름은 **그 상태의 표시**에서 온다(빈 라벨이면 아래가 공허하다).
    const label = QUALIFICATION_STATE_DISPLAY.LICENSES_NOT_DECLARED.label;
    expect(label.length, '상태 라벨이 비면 아래 포함이 공허하다').toBeGreaterThan(0);
    expect(note.textContent).toContain(label);
    // 「저장」은 이 절의 보내는 버튼이 쓰는 낱말이다 — 그 버튼의 글자와 맞댄다.
    const save = screen.getByRole('button', { name: '자격 사실 저장' }).textContent ?? '';
    const saveWord = '저장';
    expect(save, '보내는 버튼이 그 낱말을 쓰지 않는다').toContain(saveWord);
    expect(note.textContent, '덧말이 가리키는 조작이 그 버튼의 낱말과 다르다').toContain(saveWord);
  });

  /** 등록이 아니면 두 칸은 **열리지도 않고 가지도 않는다**. */
  it('미응답이면 등록 분야·인증서 칸이 없고 본문에도 없다', async () => {
    mocked.replaceBusinessDetails.mockResolvedValue(profile());
    renderSection();

    await screen.findByLabelText('상호');
    expect(screen.queryByTestId('nara-fields-choice')).toBeNull();
    expect(screen.queryByLabelText('인증서 만료일')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    await waitFor(() => expect(mocked.replaceBusinessDetails).toHaveBeenCalled());
    const body = mocked.replaceBusinessDetails.mock.calls[0]![0];
    expect('naraRegisteredFields' in body).toBe(false);
    expect('businessCertificateExpiresOn' in body).toBe(false);
  });

  it('등록을 고르면 분야 칸이 열리고 고른 것이 그대로 간다', async () => {
    mocked.replaceBusinessDetails.mockResolvedValue(profile());
    renderSection();

    fireEvent.change(await screen.findByLabelText('나라장터 준비'), { target: { value: 'REGISTERED' } });
    expect(await screen.findByTestId('nara-fields-choice')).toBeTruthy();
    fireEvent.click(screen.getByLabelText('공사'));
    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    await waitFor(() => expect(mocked.replaceBusinessDetails).toHaveBeenCalled());
    const body = mocked.replaceBusinessDetails.mock.calls[0]![0];
    expect(body.naraRegistration).toBe('REGISTERED');
    expect(body.naraRegisteredFields).toStrictEqual(['CONSTRUCTION']);
  });

  /**
   * **v r1 L-2 가 잡은 공백.** 폼 초기값을 `UNANSWERED → NOT_REGISTERED` 로 바꾸는 변이(지어낸
   * 기본 답)가 76/76 으로 통과했다. 출하 코드는 서버 값을 그대로 넘기므로 지금 결함은 아니지만,
   * 「미응답은 값이다」가 **쓰기 쪽에서도** 서야 한다.
   */
  it('미응답인 채 저장하면 본문이 UNANSWERED 다 — 답을 지어내지 않는다', async () => {
    mocked.readProfile.mockResolvedValue(profile({ naraRegistration: 'UNANSWERED' }));
    mocked.replaceBusinessDetails.mockResolvedValue(profile());
    renderSection();

    await screen.findByLabelText('상호');
    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    await waitFor(() => expect(mocked.replaceBusinessDetails).toHaveBeenCalled());
    expect(mocked.replaceBusinessDetails.mock.calls[0]![0].naraRegistration).toBe('UNANSWERED');
  });

  it('상호가 비면 null 로 보낸다 — 공백이 조용히 지우기가 되지 않게', async () => {
    mocked.replaceBusinessDetails.mockResolvedValue(profile());
    renderSection();

    fireEvent.change(await screen.findByLabelText('상호'), { target: { value: '   ' } });
    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    await waitFor(() => expect(mocked.replaceBusinessDetails).toHaveBeenCalled());
    expect(mocked.replaceBusinessDetails.mock.calls[0]![0].tradeName).toBeNull();
  });

  it('소재지를 고르기 전에는 빈 자리다 — 첫 지역이 기본값이 아니다', async () => {
    renderSection();

    const select = (await screen.findByLabelText('본사 소재지')) as HTMLSelectElement;
    expect(select.value).toBe('');
  });
});

describe('프로필 — 시공능력평가액은 행 단위다', () => {
  it('행이 없으면 그 사실을 말한다', async () => {
    renderSection();

    expect(await screen.findByTestId('capacity-empty')).toBeTruthy();
  });

  it('행을 API 가 준 그대로 보인다', async () => {
    mocked.listConstructionCapacities.mockResolvedValue([
      { licenseName: '토목공사업', amountWon: 1_500_000_000, assessmentYear: 2026 },
    ]);
    renderSection();

    const row = await screen.findByTestId('capacity-토목공사업');
    expect(row.textContent).toContain('1,500,000,000원');
    expect(row.textContent).toContain('2026년 평가');
  });

  /**
   * **보이는 라벨 셋**(M14/14F · cr D3 · v M-3). 앞 판은 이름이 `aria-label` 에만 있어서, 눈으로
   * 보는 운영자에게는 **똑같이 생긴 빈 상자 셋**이었다 — 어느 칸에 면허명·금액·연도를 적는지
   * 알 길이 없고, 틀리면 돌아오는 것은 어느 칸이 틀렸는지 말하지 않는 한 줄뿐이다.
   *
   * 형식 요건도 **적기 전에** 보인다(WCAG 3.3.2) — 앞 판은 틀린 뒤에야 경고로 나왔다.
   */
  it('시평액 입력 셋이 보이는 라벨을 든다', async () => {
    renderSection();

    await screen.findByText('시공능력평가액');
    for (const label of ['면허명', '평가 연도']) {
      // 그 글자가 **보이고**, 동시에 그 입력의 **이름**이다(곁에 둔 장식이 아니다).
      expect(screen.getByText(label).textContent, `${label} 이 보이는 글자가 아니다`).toBe(label);
      const control = screen.getByLabelText(label);
      expect(control.getAttribute('aria-label'), `${label} 에 이름 덮어쓰기가 남았다`).toBeNull();
    }
    // 금액 칸은 형식 요건을 라벨에 싣는다 — 「자리 구분」 없이 적으라는 말이 **적기 전에** 보인다.
    expect(screen.getByLabelText(/^금액/u).getAttribute('aria-label')).toBeNull();
    expect(screen.getByText(/^금액/u).textContent).toContain('자리 구분');
  });

  /** **CR M-1 의 화면 쪽 회귀 test** — 목록이 보이는 꼴 그대로 되타이핑한 입력이다. */
  it('자리 구분 쉼표가 있는 금액은 보내지 않는다 — 잘린 값이 조용히 저장되지 않게', async () => {
    renderSection();

    fireEvent.change(await screen.findByLabelText('면허명'), { target: { value: '토목공사업' } });
    fireEvent.change(screen.getByLabelText(/^금액/u), { target: { value: '1,500,000,000' } });
    fireEvent.change(screen.getByLabelText('평가 연도'), { target: { value: '2026' } });
    fireEvent.click(screen.getByRole('button', { name: '시평액 저장' }));

    expect(await screen.findByTestId('capacity-missing')).toBeTruthy();
    expect(mocked.upsertConstructionCapacity).not.toHaveBeenCalled();
  });

  /** 셋 다 필수다(계약) — **0 이나 올해를 기본값으로 지어내지 않는다**. */
  it('셋 가운데 하나라도 없으면 보내지 않는다', async () => {
    renderSection();

    fireEvent.change(await screen.findByLabelText('면허명'), { target: { value: '토목공사업' } });
    fireEvent.click(screen.getByRole('button', { name: '시평액 저장' }));

    expect(await screen.findByTestId('capacity-missing')).toBeTruthy();
    expect(mocked.upsertConstructionCapacity).not.toHaveBeenCalled();
  });

  it('셋 다 있으면 수로 바꿔 보낸다', async () => {
    mocked.upsertConstructionCapacity.mockResolvedValue([]);
    renderSection();

    fireEvent.change(await screen.findByLabelText('면허명'), { target: { value: '토목공사업' } });
    fireEvent.change(screen.getByLabelText(/^금액/u), { target: { value: '1500000000' } });
    fireEvent.change(screen.getByLabelText('평가 연도'), { target: { value: '2026' } });
    fireEvent.click(screen.getByRole('button', { name: '시평액 저장' }));

    await waitFor(() => expect(mocked.upsertConstructionCapacity).toHaveBeenCalled());
    expect(mocked.upsertConstructionCapacity.mock.calls[0]![0]).toStrictEqual({
      licenseName: '토목공사업',
      amountWon: 1_500_000_000,
      assessmentYear: 2026,
    });
  });

  it('지우기는 면허명으로 보낸다', async () => {
    mocked.listConstructionCapacities.mockResolvedValue([
      { licenseName: '토목공사업', amountWon: 1, assessmentYear: 2026 },
    ]);
    mocked.removeConstructionCapacity.mockResolvedValue([]);
    renderSection();

    const row = await screen.findByTestId('capacity-토목공사업');
    fireEvent.click(within(row).getByRole('button', { name: '지우기' }));

    await waitFor(() =>
      expect(mocked.removeConstructionCapacity).toHaveBeenCalledWith({ licenseName: '토목공사업' }),
    );
  });
});

describe('프로필 — 실패 얼굴', () => {
  it('읽기가 실패하면 오류 얼굴이다', async () => {
    mocked.readProfile.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderSection();

    expect(await screen.findByTestId('profile-error')).toBeTruthy();
  });

  it('쓰기가 실패하면 얼굴을 내고 프로필을 다시 읽는다', async () => {
    mocked.replaceBusinessDetails.mockRejectedValue(new ApiError(400, 'INVALID_REQUEST'));
    renderSection();

    await screen.findByLabelText('상호');
    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    expect(await screen.findByTestId('write-failure')).toBeTruthy();
    expect(mocked.readProfile.mock.calls.length).toBeGreaterThan(1);
  });
});
