import type { components } from '../api/generated/operator-api';

import type { StateDisplay } from './stateDisplay';
import { UNJUDGED_AXIS_DISPLAY as WORKSHEET_UNJUDGED_AXIS_DISPLAY } from './worksheetDisplay';

type Profile = components['schemas']['Profile'];
type BusinessDetailsRequest = components['schemas']['BusinessDetailsRequest'];

/** 받아들이는 정수의 모양 — **문자열 전체**가 자리 구분 없는 정수다(쉼표·단위·소수는 거부). */
const INTEGER_SHAPE = /^\d+$/u;

export type NaraRegistration = Profile['naraRegistration'];
export type NaraField = Profile['naraRegisteredFields'][number];
export type HeadquartersRegion = NonNullable<Profile['headquartersRegion']>;
export type UnjudgedAxis = Profile['unjudgedAxes'][number];

/**
 * 프로필 표시의 표들(M7/7E-2, D-7E2-3).
 *
 * **「미응답」은 값이다**(계약) — null 이나 「미등록」으로 접지 않는다. 화면의 경고가 다르기
 * 때문이다: 묻지 않은 것과 아니라고 답한 것은 같은 사실이 아니다.
 */
export const NARA_REGISTRATION_DISPLAY = {
  UNANSWERED: { label: '답변 전', why: '아직 답하지 않았습니다 — 「미등록」과 다른 사실입니다', tone: 'absent' },
  REGISTERED: { label: '등록', tone: 'good' },
  NOT_REGISTERED: { label: '미등록', why: '등록하지 않았다고 답했습니다', tone: 'neutral' },
} as const satisfies Record<NaraRegistration, StateDisplay>;

export const NARA_FIELD_DISPLAY = {
  GOODS: { label: '물품', tone: 'neutral' },
  SERVICE: { label: '용역', tone: 'neutral' },
  CONSTRUCTION: { label: '공사', tone: 'neutral' },
} as const satisfies Record<NaraField, StateDisplay>;

/** 본사 소재지 — 계약 enum 전수 열일곱. 목록을 손으로 늘리지 않는다. */
export const REGION_DISPLAY = {
  SEOUL: { label: '서울', tone: 'neutral' },
  BUSAN: { label: '부산', tone: 'neutral' },
  DAEGU: { label: '대구', tone: 'neutral' },
  INCHEON: { label: '인천', tone: 'neutral' },
  GWANGJU: { label: '광주', tone: 'neutral' },
  DAEJEON: { label: '대전', tone: 'neutral' },
  ULSAN: { label: '울산', tone: 'neutral' },
  SEJONG: { label: '세종', tone: 'neutral' },
  GYEONGGI: { label: '경기', tone: 'neutral' },
  GANGWON: { label: '강원', tone: 'neutral' },
  CHUNGBUK: { label: '충북', tone: 'neutral' },
  CHUNGNAM: { label: '충남', tone: 'neutral' },
  JEONBUK: { label: '전북', tone: 'neutral' },
  JEONNAM: { label: '전남', tone: 'neutral' },
  GYEONGBUK: { label: '경북', tone: 'neutral' },
  GYEONGNAM: { label: '경남', tone: 'neutral' },
  JEJU: { label: '제주', tone: 'neutral' },
} as const satisfies Record<HeadquartersRegion, StateDisplay>;

/**
 * **아직 지원하지 않는 자격 조건**(M7 완료 조건 G2) — 입력이 있든 없든 V2 에 판정이 없다.
 * 화면은 **이 목록에서** 그 문면을 그린다(클라이언트가 어느 조건이 미판정인지 추론하지 않는다).
 *
 * **표는 워크시트 쪽 하나다**(M18/18A D-12). 여기서 하는 일은 그 표를 **제 키 타입으로 읽는**
 * 것뿐이다 — 프로필 응답과 워크시트 응답의 값 집합이 갈리면 이 줄이 컴파일에서 멈춘다.
 * 앞 판은 두 사전이 라벨도 설명도 다르게 들어, 같은 세 조건이 화면마다 다른 말을 했다.
 */
export const UNJUDGED_AXIS_DISPLAY: Readonly<Record<UnjudgedAxis, StateDisplay>> = WORKSHEET_UNJUDGED_AXIS_DISPLAY;

/**
 * 자격 사실의 **세 상태**(계약) — `qualificationDeclared` 와 `licensesDeclared` 짝이 가른다.
 *
 * 왜 셋인가: `qualificationDeclared` 가 거짓이면 그때의 빈 목록은 **신고된 빈 값이 아니다**.
 * 둘을 한 얼굴로 접으면 「면허가 없다고 신고함」과 「아직 아무것도 적지 않음」이 같아 보인다.
 */
export type QualificationState = 'UNSET' | 'LICENSES_NOT_DECLARED' | 'DECLARED';

/**
 * **면허 입력을 켜고 끄는 조작의 이름**(M18/18B D-17) — 그 체크상자의 글자와 그것을 가리키는
 * 설명이 **한 자리**에서 온다.
 *
 * 왜 한 자리인가: 시작하기의 「면허」 설명이 그 조작을 **이름으로** 가리킨다. 글자를 두 곳에
 * 적으면 조작의 이름을 다시 볼 때 설명이 **없는 조작**을 가리키게 된다(18A 의 어휘 치환에서
 * 실제로 그 꼴이 났다 — 앞 판의 설명이 가리키던 상태가 조용히 갈아타졌다).
 */
export const LICENSES_DECLARED_TOGGLE_NAME = '면허를 입력함';

export const QUALIFICATION_STATE_DISPLAY = {
  UNSET: { label: '프로필 입력 전', why: '아직 입력 전입니다', tone: 'absent' },
  LICENSES_NOT_DECLARED: {
    label: '면허 입력 전',
    why: '업종·지역어는 입력했고 면허는 아직 입력 전입니다',
    tone: 'absent',
  },
  DECLARED: { label: '입력함', tone: 'neutral' },
} as const satisfies Record<QualificationState, StateDisplay>;

/**
 * 면허를 **입력했는데 목록이 빈** 계정의 값(계약 갱신 ⑦ D-35). 그 빈 목록은 부재가 아니라
 * **답**이다 — 계약이 허락하는 답이고, 면허를 갖지 않은 계정이 그것이다. 부재 사유로 그리면
 * 같은 카드의 배지가 「입력함」인데 줄이 「아직 입력 전」이라 말한다.
 */
export const LICENSES_DECLARED_EMPTY_TEXT = '보유한 면허 없음';

/**
 * 그 조작을 **끄고 저장하면 무엇이 되는가**(D-21) — 체크상자 곁의 덧말이다.
 *
 * **그 덧말은 조건 없이 늘 그려진다.** 그래서 낱말은 **선행 상태 넷 모두에서** 참이어야 한다 —
 * 지침 §2 의 「약속의 꼴은 무조건 참일 때만 쓴다」가 이 자리에도 걸린다(같은 규율 때문에
 * 「상호」 항목이 「채우면 ~합니다」가 아니라 「비워 두면 ~하지 못합니다」로 적혔다).
 *
 * 앞 판 셋이 각자 반쪽이었다:
 *  · 「(끄면 면허 목록을 비워 보냅니다)」 — 손실은 말하지만 **요청의 모양**으로 말하고 운영자가
 *    얻는 상태를 말하지 않았다.
 *  · 「(끄면 면허 입력 전으로 남아 …)」 — 상태는 말하지만 **손실이 사라졌고**, 「남아」가 이미
 *    면허를 적은 계정에게 거짓이었다.
 *  · 「(끄고 저장하면 **적어 둔 면허가 지워지고** … **돌아가** …)」 — 손실이 **일어나는** 상태
 *    에서는 참인데, 그 상태에서**만** 참이다: 켠 채 목록을 비워 둔 계정(이 화면의 「면허」 설명이
 *    만들라고 **지시하는** 바로 그 상태)에는 지울 것이 없고, 미신고·미설정 계정은 「돌아가」지
 *    않는다(머물거나 나아간다).
 *
 * 그래서 **「비워지고」·「이 되어」**다. 넷 모두에서 참이고, 면허를 적은 계정에게 손실의 경고는
 * **그대로 선다**(목록이 비워진다 = 적은 것이 사라진다). 「저장」은 이 절의 보내는 버튼의
 * 글자(「자격 사실 저장」)가 쓰는 낱말이고, 상태의 이름은 [QUALIFICATION_STATE_DISPLAY] 의 그
 * 행에서 온다 — 그 표시가 바뀌면 이 덧말도 함께 움직인다.
 *
 * 비워지는 것은 **요청이 비운다**: 폼이 끈 상태에서 목록을 빈 채로 보내고, 서버는 그 절을
 * 병합하지 않고 갈아 끼운다. 그 거동을 재는 test 와 이 덧말을 맞대는 단언이 **같은 자리**에 있다.
 */
export const LICENSES_DECLARED_OFF_NOTE = `(끄고 저장하면 면허 목록이 비워지고 「${QUALIFICATION_STATE_DISPLAY.LICENSES_NOT_DECLARED.label}」이 되어 면허 판정을 하지 못합니다)`;

/** 판정은 **서버가 준 두 boolean** 에서만 나온다 — 목록의 길이로 추론하지 않는다. */
export function qualificationStateOf(profile: Profile): QualificationState {
  if (!profile.qualificationDeclared) {
    return 'UNSET';
  }
  return profile.licensesDeclared ? 'DECLARED' : 'LICENSES_NOT_DECLARED';
}

/**
 * 사업자번호의 **표시 서식** — 계약의 값은 숫자 10자리이고 `3-2-5` 는 보여 주는 꼴이다
 * (금액의 자리 구분과 같은 축). 정규화가 아니므로 이 함수가 만든 글자는 **그대로 서버로 돌아가도
 * 같은 값**이다(서버가 두 꼴을 다 받는다).
 *
 * 열 자리가 아니면 **그대로 낸다** — 그 값은 계약 위반이고, 화면이 자리 구분을 지어 붙이면
 * 운영자가 틀린 값을 옳은 꼴로 본다.
 */
export function businessRegistrationNumberText(digits: string): string {
  if (!BUSINESS_REGISTRATION_NUMBER_SHAPE.test(digits)) {
    return digits;
  }
  return `${digits.slice(0, 3)}-${digits.slice(3, 5)}-${digits.slice(5)}`;
}

/** 계약의 `Profile.businessRegistrationNumber` 와 같은 꼴 — 서식을 입힐지 가르는 술어다. */
const BUSINESS_REGISTRATION_NUMBER_SHAPE = /^[0-9]{10}$/u;

/** 계약의 `BusinessDetailsRequest` 가 **더** 받는 꼴 — 자리 구분을 넣어 적은 값이다. */
const BUSINESS_REGISTRATION_NUMBER_TYPED_SHAPE = /^[0-9]{3}-[0-9]{2}-[0-9]{5}$/u;

/**
 * 사업자번호 칸의 **안내**(M15/15C r1 cr M-1) — **판정이 아니다.** 보내는 본문은 이 함수와
 * 무관하게 적힌 값 그대로이고, 받을지 말지는 서버가 정한다. 여기서 하는 일은 **운영자에게
 * 고칠 자리를 말해 주는 것**뿐이다.
 *
 * 「적힌 값 그대로」는 **꼴을 두고 하는 말이다** — 보내는 본문은 앞뒤 공백만 털린다
 * ([businessDetailsBodyOf]). 이 함수도 같은 자리에서 털고 보므로 두 층의 답이 갈리지 않는다.
 *
 * 왜 필요한가: 서버의 거부는 `{"code":"INVALID_REQUEST","message":"요청 값이 유효하지 않다"}`
 * 하나이고 **어느 칸인지 말하지 않는다**(그 오류 계약은 이 slice 의 것이 아니다). 사업 정보 폼의
 * 다섯 칸 가운데 꼴 거부가 실제로 일어나는 칸은 여기뿐이라, 안내가 없으면 운영자의 복구 수단이
 * 추측이 된다.
 *
 * 왜 「사본을 들지 않는다」와 어긋나지 않는가: 사본이 금지된 이유는 **두 판정이 갈리면 「화면은
 * 받았는데 서버는 거부」가 나기 때문**이다. 이 함수는 판정하지 않으므로 갈릴 답이 없다 — 어긋나도
 * 안내가 한 번 빗나갈 뿐이고 **보내는 값도 서버의 답도 바뀌지 않는다**. 빈 값에는 아무 말도 하지
 * 않는다(선택 칸이다).
 */
export function businessRegistrationNumberHint(raw: string): string | null {
  const typed = raw.trim();
  if (typed === '') {
    return null;
  }
  if (BUSINESS_REGISTRATION_NUMBER_SHAPE.test(typed) || BUSINESS_REGISTRATION_NUMBER_TYPED_SHAPE.test(typed)) {
    return null;
  }
  return '숫자 열 자리이거나, 앞에서부터 3자리 · 2자리 · 5자리로 끊어 적어야 합니다.';
}

/**
 * 자기 계정 사업자번호 입력칸의 testId — **누출 게이트의 유일한 예외**이고, 그래서 화면과 여정
 * 하네스가 **같은 한 값**을 읽어야 한다(둘이 갈리면 예외가 조용히 빈다).
 *
 * **이 파일에 두는 이유**: 여정 하네스는 node 에서 돌고, 화면 컴포넌트를 import 하면 그 사슬이
 * `src/api/client.ts` 의 번들러 전용 설정 읽기까지 끌고 와 import 시점에 터진다. 이 모듈은
 * 타입 import 만 있어 어느 실행기에서도 안전하다.
 */
export const BUSINESS_REGISTRATION_NUMBER_TEST_ID = 'profile-business-registration-number';

/** 사업자번호 절이 말하는 **두 상태**(M15/15C). 「비워 둠」은 미완이 아니다 — 선택이기 때문이다. */
export type BusinessRegistrationNumberState = 'FILLED' | 'EMPTY';

export const BUSINESS_REGISTRATION_NUMBER_STATE_DISPLAY = {
  FILLED: { label: '입력함', tone: 'neutral' },
  EMPTY: { label: '비워 둠(선택)', why: '비워 두어도 다음으로 갑니다', tone: 'absent' },
} as const satisfies Record<BusinessRegistrationNumberState, StateDisplay>;

/**
 * **값의 유무만** 본다 — 적힌 번호를 **보이지 않는다**(그 값은 설정의 자기 입력칸 하나에만 선다).
 * 그래서 이 절의 알약은 누출 게이트의 예외가 아니다.
 */
export function businessRegistrationNumberStateOf(profile: Profile): BusinessRegistrationNumberState {
  return profile.businessRegistrationNumber == null ? 'EMPTY' : 'FILLED';
}

/** 사업 정보 폼이 쥔 값 — 전부 운영자 입력이고 기본값이 없다. */
export interface BusinessDetailsForm {
  readonly tradeName: string;
  readonly businessRegistrationNumber: string;
  readonly headquartersRegion: string;
  readonly naraRegistration: NaraRegistration;
  readonly naraRegisteredFields: readonly NaraField[];
  readonly businessCertificateExpiresOn: string;
}

/** 그 문자열이 계약의 소재지 어휘인가 — **표의 키**로 좁힌다(CR r1 L-9, 캐스팅 없이). */
export function isHeadquartersRegion(value: string): value is HeadquartersRegion {
  return Object.hasOwn(REGION_DISPLAY, value);
}

/**
 * 사업 정보 요청 본문 — **절 단위 교체**다(부분 갱신이 다른 칸을 지우는 모양이 계약에 없다).
 *
 * 계약의 두 제약을 **본문의 모양으로** 지킨다:
 *  · `naraRegistration` 이 `REGISTERED` 가 **아니면** `naraRegisteredFields` ·
 *    `businessCertificateExpiresOn` 을 **실을 수 없다**(400). 받아 두고 버리지 않는다.
 *  · `REGISTERED` 이면 `naraRegisteredFields` 는 **필수**다(빈 배열 가능).
 *  · 상호는 **공백뿐이면 400** 이다 — 「미설정」은 키를 빼거나 `null` 이다. 그래서 빈 입력은
 *    `null` 로 보낸다(공백이 조용히 「지우기」가 되지 않게).
 *  · 사업자번호도 같다 — 빈 입력은 `null`(「비워 둠」)이고, 적힌 값은 **꼴을 건드리지 않고**
 *    간다(앞뒤 공백만 턴다 — 상호와 달리 이 칸은 턴다, r1 cr L-9).
 *
 * 이 블록은 **15F 까지 [isHeadquartersRegion] 위에 있었다**(15F r1 cr L-6). TSDoc 은 뒤에 둘째
 * doc comment 가 오면 앞 블록을 그 심볼의 문서로 읽지 않으므로, 계약의 두 제약을 적은 이 문서가
 * IDE 에서 이 함수 위에 뜨지 않았다 — 거동 0 의 자리 옮김이다.
 */
export function businessDetailsBodyOf(form: BusinessDetailsForm): BusinessDetailsRequest {
  const trimmed = form.tradeName.trim();
  // 사업자번호는 **입력 위생으로 앞뒤 공백만 턴다**(r1 cr L-9 — 앞 판 주석은 「그대로 보낸다」와
  // 「턴다」를 함께 주장했다). **꼴 판정은 하지 않는다** — 그것은 서버 한 자리다. 화면이 같은
  // 정규식을 사본으로 들면 두 자리가 갈리고, 그때 운영자는 「화면은 받았는데 서버는 거부」를 본다.
  // 안내([businessRegistrationNumberHint])도 **턴 값**을 보므로 화면의 두 층이 같은 답을 낸다 —
  // 어긋나는 것은 서버뿐이고(서버는 공백을 거부한다) 화면이 그 값을 보내는 일이 없다.
  const registrationNumber = form.businessRegistrationNumber.trim();
  const base: BusinessDetailsRequest = {
    naraRegistration: form.naraRegistration,
    tradeName: trimmed === '' ? null : form.tradeName,
    businessRegistrationNumber: registrationNumber === '' ? null : registrationNumber,
    // 고르지 않았거나 표 밖의 값이면 `null` 이다 — 지어낸 소재지를 보내지 않는다.
    headquartersRegion: isHeadquartersRegion(form.headquartersRegion) ? form.headquartersRegion : null,
  };
  if (form.naraRegistration !== 'REGISTERED') {
    return base;
  }
  return {
    ...base,
    naraRegisteredFields: [...form.naraRegisteredFields],
    ...(form.businessCertificateExpiresOn === ''
      ? {}
      : { businessCertificateExpiresOn: form.businessCertificateExpiresOn }),
  };
}

/** 시평액 한 행의 입력 — 셋 다 계약이 필수로 둔 칸이다. */
export interface CapacityForm {
  readonly licenseName: string;
  readonly amountWon: string;
  readonly assessmentYear: string;
}

type ConstructionCapacityRequest = components['schemas']['ConstructionCapacityRequest'];

/**
 * 시평액 요청 본문 — **문자열 전체가 정수일 때만** 받는다(CR M-1 · v H-1 과 같은 처방).
 *
 * 왜 엄격해야 하는가: 앞 판은 `Number.parseInt` 로 앞자리만 읽었고 `'1,500,000,000'` → **1** 이
 * 서버로 갔다. 계약의 `minimum: 1` 이라 서버가 받고, 목록은 그 값을 `toLocaleString` 으로
 * 보이므로 **운영자가 보이는 꼴 그대로 되타이핑하는 것이 자연스러운 입력**이었다. 전략 쪽과 달리
 * 여기는 **확인 단계가 없어 더 조용하다**.
 *
 * `null` 은 「보내지 않는다」다 — 0 이나 올해를 지어내지 않는다.
 */
export function capacityBodyOf(form: CapacityForm): ConstructionCapacityRequest | null {
  const licenseName = form.licenseName.trim();
  const amount = form.amountWon.trim();
  const year = form.assessmentYear.trim();
  if (licenseName === '' || !INTEGER_SHAPE.test(amount) || !INTEGER_SHAPE.test(year)) {
    return null;
  }
  const amountWon = Number(amount);
  const assessmentYear = Number(year);
  // **안전 정수 범위를 넘으면 보내지 않는다**(v r2 L-1 · CR r2 L2R-3). 계약의 `maximum` 이
  // 1e15 라 서버도 소리를 내지만, 접힌 값을 보내고 서버가 거부하는 것과 **보내지 않는 것**은
  // 다르다 — 거부 사유를 운영자에게 말할 수 있는 쪽이 앞이다.
  if (!Number.isSafeInteger(amountWon) || !Number.isSafeInteger(assessmentYear)) {
    return null;
  }
  return { licenseName, amountWon, assessmentYear };
}
