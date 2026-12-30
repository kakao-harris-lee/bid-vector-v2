// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';

import type { BidCase } from '../api/queries';
import { BUTTON_SIZES, BUTTON_TONES, controlClass, FILLED_TONE, type ButtonTone } from '../components/Button';
import { ACTION_INPUT, BID_BOX_ACTION, bidBoxActionOf, EXIT_FROM_STATES, exitsOf } from '../display/bidBoxDisplay';
import { BID_CASE_STATE_DISPLAY, type BidCaseState } from '../display/caseDisplay';

import { BidBoxCard, type ActionPayload } from './BidBoxCard';

/**
 * **카드가 내려놓기 표를 따르는가**(M13/13D 설계 검토 우회 ⑤).
 *
 * 등식 게이트(`scripts/bid-exit-transitions.test.mjs`)는 **표가 옳은지만** 재고 화면이 그 표를
 * 따르는지는 재지 않는다 — 카드가 표를 보지 않고 버튼을 직접 그리면 그 게이트는 초록이다.
 * 그 자리를 여기서 **상태 전수**로 닫는다. 표본 몇 개짜리 단언은 표를 무시한 카드를 통과시킨다.
 *
 * **앵커는 종류별 testId 다.** 카드 안 버튼을 전부 집는 술어로는 이 집합을 셀 수 없다 —
 * 상태 배지가 버튼이 되면 그 집합에 함께 들기 때문이다(13E). 버튼 **계수**를 쓰는 단언도 두지
 * 않는다(그 수는 남의 slice 가 머지되면 움직인다).
 *
 * 루프의 상태 집합은 **계약 어휘에서 유도한다**(손으로 적은 열넷이 아니다). 그 집합이 계약
 * 열거와 같은지는 위 게이트가 **독립으로** 센다 — 그래야 이 루프가 자기 출처를 자기 근거로
 * 삼지 않는다.
 */
const CONTRACT_STATES = Object.keys(BID_CASE_STATE_DISPLAY) as readonly BidCaseState[];

const CASE_ID = 11;

function bidCase(state: BidCaseState): BidCase {
  return {
    caseId: CASE_ID,
    noticeNumber: 'SYN-13D-CASE',
    noticeRound: '000',
    bidKind: 'REAL',
    state,
    caseVersion: 3,
    nextCheckpointKind: 'DEADLINE',
    nextCheckpointAt: '2099-01-03T00:00:00Z',
    overdue: false,
    reconciliationCandidate: false,
    // M14/14E — 공고 읽기 투영. 이 고정물은 그 축을 모델링하지 않으므로
    // 「공고 행이 없다」를 둔다(새 문면을 들이지 않는다). 카드가 그 칸을
    // 쓰기 시작하면 그 slice 가 값을 세운다.
    noticeKnown: false,
    noticeTitle: null,
    demandAgencyName: null,
    noticeAgencyName: null,
    noticeStatus: 'Open',
    higherNoticeRound: null,
  };
}

function renderCard(state: BidCaseState): { readonly sent: ReturnType<typeof vi.fn> } {
  const sent = vi.fn();
  const router = createMemoryRouter(
    [
      { path: '/bids', element: <BidBoxCard bidCase={bidCase(state)} pending={false} onSend={sent} /> },
      { path: '/notices/:noticeNumber/:noticeRound', element: <p>워크시트 자리</p> },
    ],
    { initialEntries: ['/bids'] },
  );
  render(<RouterProvider router={router} />);
  return { sent };
}

/** 그 카드에 실제로 그려진 내려놓기 종류 — testId 에서 뽑는다. */
function renderedExitKinds(): readonly string[] {
  return screen
    .queryAllByTestId(/^exit-/u)
    .map((element) => element.getAttribute('data-testid') ?? '')
    .map((testId) => testId.replace(/^exit-/u, '').replace(new RegExp(`-${CASE_ID}$`, 'u'), ''));
}

/** 「건너뜀」을 열고 사유를 적는다 — 확인 전까지. */
function openSkipWith(reason: string): void {
  fireEvent.click(screen.getByTestId(`exit-SKIP-${CASE_ID}`));
  fireEvent.change(screen.getByLabelText(ACTION_INPUT.SKIP.label!), { target: { value: reason } });
}

const send = (): void => {
  fireEvent.click(screen.getByTestId('action-send'));
};

afterEach(cleanup);

describe('카드가 내려놓기 표를 따른다 — 상태 전수', () => {
  it('상태마다 그려진 내려놓기가 표가 내는 것과 같다', () => {
    // **비공허 단언이 루프 앞에 선다**: 상태 집합이 비면 아래 루프가 조용히 통과한다.
    expect(CONTRACT_STATES.length, '계약 어휘가 비었다 — 루프가 공허해진다').toBeGreaterThan(0);
    // 내려놓기가 **어디에도** 서지 않는 판(표가 빈 판)도 루프만으로는 통과한다 — 그 꼴을 막는다.
    expect(
      CONTRACT_STATES.filter((state) => exitsOf(state).length > 0).length,
      '어느 상태에도 내려놓기가 없다 — 등식이 공허해진다',
    ).toBeGreaterThan(0);

    for (const state of CONTRACT_STATES) {
      cleanup();
      renderCard(state);

      expect(renderedExitKinds(), `${state}: 그려진 내려놓기가 표와 다르다`).toStrictEqual(
        exitsOf(state).map((one) => one.kind),
      );
    }
  });

  it('표가 든 상태에서만 그 버튼이 보인다 — 표의 멤버십을 그대로 되비춘다', () => {
    // **종류를 손으로 적지 않는다**(M18/18E 화면 걸음) — 표의 키에서 돈다. 앞 판은 둘을 적었고
    // 종류가 늘면 새 종류의 상태들이 이 루프 **밖**에 섰다.
    for (const kind of Object.keys(EXIT_FROM_STATES) as readonly (keyof typeof EXIT_FROM_STATES)[]) {
      for (const state of EXIT_FROM_STATES[kind]) {
        cleanup();
        renderCard(state);

        expect(renderedExitKinds(), `${state}: ${kind} 가 없다`).toContain(kind);
      }
    }
  });
});

describe('건너뜀 — 종단이라 확인을 묻는다', () => {
  it('첫 누름은 보내지 않고 확인을 띄운다', () => {
    const { sent } = renderCard('WATCHING');
    openSkipWith('예산이 맞지 않는다');

    send();

    expect(screen.getByTestId('action-confirm').textContent).toBe(ACTION_INPUT.SKIP.confirm);
    expect(sent, '확인 전에 보냈다 — 되돌릴 수 없는 전이다').not.toHaveBeenCalled();
  });

  it('두 번째 누름이 사유를 적힌 그대로 싣는다', () => {
    const { sent } = renderCard('WATCHING');
    const reason = '예산이 맞지 않는다';
    openSkipWith(reason);

    send();
    send();

    expect(sent).toHaveBeenCalledTimes(1);
    expect(sent).toHaveBeenCalledWith(CASE_ID, { kind: 'SKIP', value: reason } satisfies ActionPayload);
  });

  /** 확인한 뒤 글자를 고치면 **운영자가 본 문장과 보내는 값이 달라진다**. */
  it('값을 고치면 확인이 되돌아간다', () => {
    const { sent } = renderCard('WATCHING');
    openSkipWith('처음 사유');
    send();
    expect(screen.getByTestId('action-confirm')).toBeDefined();

    fireEvent.change(screen.getByLabelText(ACTION_INPUT.SKIP.label!), { target: { value: '고친 사유' } });

    expect(screen.queryByTestId('action-confirm')).toBeNull();
    send();
    expect(sent, '고친 뒤 첫 누름이 보냈다').not.toHaveBeenCalled();
  });
});

describe('건너뜀 사유 — 보내기 전에 거른다', () => {
  it('빈 사유와 공백뿐인 사유는 보내지 않는다', () => {
    for (const reason of ['', '   ']) {
      cleanup();
      const { sent } = renderCard('WATCHING');
      openSkipWith(reason);

      send();

      expect(screen.getByTestId('action-missing')).toBeDefined();
      expect(sent, `${JSON.stringify(reason)}: 빈 사유를 보냈다`).not.toHaveBeenCalled();
    }
  });

  /**
   * 경계 셋과 **대리쌍** 하나. 상한의 수를 손으로 적지 않고 표에서 가져온다 — 계약과의 등식은
   * 게이트가 들고, 여기서 재는 것은 「그 수를 경계로 실제로 거르는가」다.
   *
   * 대리쌍을 넣는 이유: 세는 단위가 UTF-16 코드 단위라는 것이 계약 쪽과 맞춘 전제다. 한 글자가
   * 두 칸을 쓰는 입력에서 그 전제가 깨지면 화면과 서버의 상한이 어긋난다.
   */
  it('상한 −1·상한은 보내고 상한 +1 은 보내지 않는다', () => {
    const limit = ACTION_INPUT.SKIP.maxChars!;
    const pair = String.fromCodePoint(0x1d400);

    expect(pair.length, '대리쌍 글자가 두 칸이 아니다 — 이 대조의 전제가 깨졌다').toBe(2);

    const atLimit = pair.repeat(Math.floor(limit / 2)) + 'x'.repeat(limit % 2);
    expect(atLimit.length, '경계 문자열의 길이가 상한이 아니다').toBe(limit);

    for (const [reason, accepted] of [
      [atLimit.slice(0, -1), true],
      [atLimit, true],
      [`${atLimit}x`, false],
    ] as const) {
      cleanup();
      const { sent } = renderCard('WATCHING');
      openSkipWith(reason);

      send();
      if (accepted) {
        send();
      }

      expect(sent.mock.calls.length > 0, `길이 ${reason.length}: 기대와 다르다`).toBe(accepted);
      expect(screen.queryByTestId('action-too-long') !== null, `길이 ${reason.length}: 안내가 기대와 다르다`).toBe(
        !accepted,
      );
    }
  });

  /** 세어 보이는 것이 거르기의 **근거**다 — 자르지 않으므로 운영자가 길이를 알아야 한다. */
  it('글자 수를 상한과 함께 보인다', () => {
    renderCard('WATCHING');
    openSkipWith('네 글자');

    expect(screen.getByTestId('action-length').textContent).toBe(`4 / ${ACTION_INPUT.SKIP.maxChars}`);
  });
});

describe('나중에 — 리마인드 시각을 받는다', () => {
  it('시각 없이 보내지 않고, 적으면 그 값을 싣는다', () => {
    const { sent } = renderCard('WATCHING');
    fireEvent.click(screen.getByTestId(`exit-DEFER-${CASE_ID}`));

    send();
    expect(sent, '시각 없이 보냈다').not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText(ACTION_INPUT.DEFER.label!), {
      target: { value: '2099-01-02T09:30' },
    });
    send();

    expect(sent).toHaveBeenCalledWith(CASE_ID, {
      kind: 'DEFER',
      value: '2099-01-02T09:30',
    } satisfies ActionPayload);
  });

  /** 되돌릴 수 있는 전이라 **확인을 묻지 않는다** — 실행 취소가 그 자리를 든다. */
  it('확인 단계를 두지 않는다', () => {
    renderCard('WATCHING');
    fireEvent.click(screen.getByTestId(`exit-DEFER-${CASE_ID}`));
    fireEvent.change(screen.getByLabelText(ACTION_INPUT.DEFER.label!), {
      target: { value: '2099-01-02T09:30' },
    });

    send();

    expect(screen.queryByTestId('action-confirm')).toBeNull();
  });
});

/**
 * 폼을 **닫지 않고 다른 내려놓기를 열 때**(cr HIGH). 내려놓기 버튼 줄은 폼이 열려 있어도 계속
 * 그려지므로 이 길은 평범한 조작이다. 폼의 정체가 행동에 묶이지 않으면 앞 입력과 확인 상태가
 * 그대로 넘어가고, 그러면 **빈 값 가드가 걸리지 않은 채** 되돌릴 수 없는 전이가 나간다.
 */
describe('폼을 닫지 않고 다른 내려놓기를 열면 앞 상태가 남지 않는다', () => {
  it('나중에 → 건너뜀: 앞의 시각 입력이 사유 칸에 남지 않는다', () => {
    const { sent } = renderCard('WATCHING');
    fireEvent.click(screen.getByTestId(`exit-DEFER-${CASE_ID}`));
    fireEvent.change(screen.getByLabelText(ACTION_INPUT.DEFER.label!), {
      target: { value: '2099-02-03T10:30' },
    });

    fireEvent.click(screen.getByTestId(`exit-SKIP-${CASE_ID}`));

    expect((screen.getByLabelText(ACTION_INPUT.SKIP.label!) as HTMLTextAreaElement).value).toBe('');
    expect(screen.getByTestId('action-length').textContent).toBe(`0 / ${ACTION_INPUT.SKIP.maxChars}`);
    // 빈 값 가드가 **걸려야** 한다 — 앞 값이 남으면 걸리지 않고 그대로 나간다.
    send();
    expect(screen.getByTestId('action-missing')).toBeDefined();
    expect(sent, '앞 폼의 값이 건너뜀 사유로 나갔다').not.toHaveBeenCalled();
  });

  it('건너뜀 → 나중에: 앞의 확인 상태가 남지 않는다', () => {
    const { sent } = renderCard('WATCHING');
    fireEvent.click(screen.getByTestId(`exit-SKIP-${CASE_ID}`));
    fireEvent.change(screen.getByLabelText(ACTION_INPUT.SKIP.label!), { target: { value: '예산이 맞지 않는다' } });
    send();
    expect(screen.getByTestId('action-confirm')).toBeDefined();

    fireEvent.click(screen.getByTestId(`exit-DEFER-${CASE_ID}`));

    // 빈 확인 문장과 「확인」 글자를 단 위험 어조 버튼이라는 자기모순 화면을 만들지 않는다.
    expect(screen.queryByTestId('action-confirm')).toBeNull();
    expect(screen.getByTestId('action-send').textContent).toBe('보내기');
    expect((screen.getByLabelText(ACTION_INPUT.DEFER.label!) as HTMLInputElement).value).toBe('');
    send();
    expect(sent, '앞 폼의 사유가 리마인드 시각으로 나갔다').not.toHaveBeenCalled();
  });
});

/** 새 폼·버튼의 보조기기 배선과 거절의 피드백(cr LOW 셋). */
describe('폼을 여는 버튼과 폼의 배선', () => {
  it('닫혀 있으면 펼침이 거짓이고 가리키는 자리가 없다', () => {
    renderCard('WATCHING');
    const open = screen.getByTestId(`exit-SKIP-${CASE_ID}`);

    expect(open.getAttribute('aria-expanded')).toBe('false');
    // 없는 id 를 가리키면 보조기기가 빈 자리를 듣는다.
    expect(open.getAttribute('aria-controls')).toBeNull();
  });

  it('열면 펼침이 참이고 **있는 자리**를 가리킨다', () => {
    renderCard('WATCHING');
    fireEvent.click(screen.getByTestId(`exit-SKIP-${CASE_ID}`));
    const open = screen.getByTestId(`exit-SKIP-${CASE_ID}`);
    const controls = open.getAttribute('aria-controls');

    expect(open.getAttribute('aria-expanded')).toBe('true');
    expect(controls).not.toBeNull();
    expect(document.getElementById(controls!), 'aria-controls 가 없는 id 를 가리킨다').not.toBeNull();
  });

  it('열면 포커스가 입력칸으로 간다 — Tab 으로 찾아 내려가지 않는다', () => {
    renderCard('WATCHING');
    fireEvent.click(screen.getByTestId(`exit-SKIP-${CASE_ID}`));

    expect(document.activeElement).toBe(screen.getByLabelText(ACTION_INPUT.SKIP.label!));
  });

  it('세는 칸은 낭독을 조르지 않는다', () => {
    renderCard('WATCHING');
    fireEvent.click(screen.getByTestId(`exit-SKIP-${CASE_ID}`));

    expect(screen.getByTestId('action-length').getAttribute('aria-live')).toBe('off');
  });

  /**
   * 경고는 글자를 넘긴 **순간부터** 떠 있다(그 사실을 먼저 적는다). 그래서 누름이 고칠 자리로
   * 데려가지 않으면 화면이 전혀 바뀌지 않는다.
   */
  it('상한을 넘긴 채 누르면 고칠 자리로 포커스가 간다', () => {
    const { sent } = renderCard('WATCHING');
    const limit = ACTION_INPUT.SKIP.maxChars!;
    openSkipWith('가'.repeat(limit + 1));
    expect(screen.getByTestId('action-too-long'), '경고는 누르기 전부터 떠 있다').toBeDefined();

    (document.activeElement as HTMLElement | null)?.blur();
    send();

    expect(document.activeElement).toBe(screen.getByLabelText(ACTION_INPUT.SKIP.label!));
    expect(sent).not.toHaveBeenCalled();
  });
});

/** 같은 폼을 여는 **primary 버튼**에도 같은 배선이 선다(cr r1 LOW). */
describe('다음 행동 버튼의 배선', () => {
  it('폼을 여는 primary 는 펼침을 말하고 열렸을 때만 그 자리를 가리킨다', () => {
    cleanup();
    renderCard('BID_RECORDED');
    const open = screen.getByRole('button', { name: '개찰 대기로' });

    expect(open.getAttribute('aria-expanded')).toBe('false');
    expect(open.getAttribute('aria-controls')).toBeNull();

    fireEvent.click(open);
    const controls = screen.getByRole('button', { name: '개찰 대기로' }).getAttribute('aria-controls');

    expect(screen.getByRole('button', { name: '개찰 대기로' }).getAttribute('aria-expanded')).toBe('true');
    expect(document.getElementById(controls!)).not.toBeNull();
  });

  /** 이동은 폼을 열지 않는다 — 펼침을 말하지 않는다(거짓말이 된다). */
  it('워크시트로 가는 이동에는 펼침이 없다', () => {
    cleanup();
    renderCard('WATCHING');

    expect(screen.getByRole('link', { name: '공고 워크시트' }).getAttribute('aria-expanded')).toBeNull();
  });
});

/**
 * M19/19C — 카드가 **공고의 두 사실**을 보인다. 설계 검토 「2」의 ①·③·⑦ 이 여기 선다
 * (①·③·④ 의 판정 축은 표시층 짝 test 가 전수로 들고, 여기서는 **그려지는가**를 잰다).
 */
describe('담은 건이 보이는 공고의 취소와 더 높은 차수', () => {
  function renderSignals(signals: Pick<BidCase, 'noticeStatus' | 'higherNoticeRound'>, noticeNumber?: string): void {
    cleanup();
    const row: BidCase = { ...bidCase('WATCHING'), ...signals, noticeKnown: true };
    const router = createMemoryRouter(
      [
        {
          path: '/bids',
          element: (
            <BidBoxCard
              bidCase={noticeNumber === undefined ? row : { ...row, noticeNumber }}
              pending={false}
              onSend={vi.fn()}
            />
          ),
        },
        { path: '/notices/:noticeNumber/:noticeRound', element: <p>워크시트 자리</p> },
      ],
      { initialEntries: ['/bids'] },
    );
    render(<RouterProvider router={router} />);
  }

  it('두 칸이 비면 두 표시가 모두 없다', () => {
    renderSignals({ noticeStatus: null, higherNoticeRound: null });

    expect(screen.queryByTestId(`notice-cancelled-${CASE_ID}`)).toBeNull();
    expect(screen.queryByTestId(`higher-round-${CASE_ID}-text`)).toBeNull();
  });

  it('취소는 배지로 서고 다른 종료 상태는 그 자리에 오지 않는다', () => {
    renderSignals({ noticeStatus: 'Cancelled', higherNoticeRound: null });
    expect(screen.getByTestId(`notice-cancelled-${CASE_ID}`).textContent).toContain('취소된 공고');

    renderSignals({ noticeStatus: 'Closed', higherNoticeRound: null });
    expect(screen.queryByTestId(`notice-cancelled-${CASE_ID}`)).toBeNull();
  });

  /** 링크는 **새** 차수로 간다 — 옛 차수로 가면 지금 보고 있는 그 공고를 다시 연다. */
  it('새 차수 줄의 링크가 번호와 새 차수를 싣는다', () => {
    renderSignals({ noticeStatus: 'Open', higherNoticeRound: '001' });

    expect(screen.getByTestId(`higher-round-${CASE_ID}-text`).textContent).toBe('이 공고의 새 차수가 있습니다.');
    const link = screen.getByTestId(`higher-round-${CASE_ID}-link`);
    /*
      **보이는 글자와 접근 이름을 같은 상수로 잰다**(M19 후속 r1 — cr N-2). 앞 판은 이름의 기대값
      뒷절을 피검체(`link.textContent`)에서 읽었다 — 바로 위 줄이 그 값을 못박아 공허하지는
      않았지만, 그 줄이 지워지면 이 단언이 조용히 「이름이 보이는 글자로 끝난다」만 재게 된다.
    */
    const visible = '차수 001 보기';
    expect(link.textContent).toBe(visible);
    expect(link.getAttribute('href')).toBe('/notices/SYN-13D-CASE/001');
    // 이 건의 차수(`000`)로 가는 길이 아니다.
    expect(link.getAttribute('href')).not.toContain('/000');
    /*
      **접근 이름은 공고번호를 앞세우고 보이는 글자를 그대로 담는다**(M19 후속 — W-6). 목록에
      이 링크가 여럿 서면 이름이 전부 「차수 001 보기」라, 링크만 훑는 사람에게는 어느 공고의
      차수인지가 없다(label-in-name — 보이는 글자가 이름 안에 축어로 든다).
    */
    expect(link.getAttribute('aria-label')).toBe(`SYN-13D-CASE ${visible}`);
  });

  it('주소의 공고번호가 인코딩된다', () => {
    renderSignals({ noticeStatus: 'Open', higherNoticeRound: '002' }, 'SYN-19C/ROUNDS');

    expect(screen.getByTestId(`higher-round-${CASE_ID}-link`).getAttribute('href')).toBe(
      '/notices/SYN-19C%2FROUNDS/002',
    );
  });
});

/**
 * **한 묶음에 채운 어조 하나**(M18/18R-4 · 계약 D-5 · E-5).
 *
 * 앞 판은 「잠정 1위」에서 두 행동이 **둘 다 채운 어조**로 섰다 — 무엇이 다음 걸음인지 카드가
 * 말하지 못하는 자리다. 그 자리를 **상태 전수의 등식**으로 닫는다.
 *
 * 세 가지를 조심한다.
 *
 *  ⓐ **어조를 클래스 글자로 가르지 않는다** — 네 어조가 모두 바탕색을 쥐어(`bg-card` 도 바탕색이다)
 *    포함으로는 갈리지 않는다. 컨트롤의 **클래스 토큰 집합**을 `controlClass` 가 내는 것과 등식으로
 *    맞대 어조를 읽고, **어느 어조와도 맞지 않으면 붉다**(모르는 것을 0 으로 세지 않는다).
 *  ⓑ **묶음은 표지로 집는다** — 자식 차례로 집으면 공고 차수 줄이 서는 건에서 한 칸 밀린다.
 *  ⓒ **하한이 아니라 등식이다** — 「하나 이하」로 두면 0 도 지나가고, 행동이 통째로 사라진 카드가
 *    초록이 된다.
 *
 * 상태 집합은 **행동 표의 키**에서 유도한다(손 목록이 아니다). 링크 꼴과 버튼 꼴이 같은 길로
 * 어조를 낸다는 것은 착수 실측이 확인했다 — 둘 다 이 등식의 모집단에 든다.
 */
describe('행동 줄의 어조 (M18/18R-4 · D-5)', () => {
  /** 어조·크기 한 쌍이 내는 토큰 집합 → 어조. `w-full` 은 폭이라 어조가 아니다. */
  const TONE_BY_TOKENS = new Map<string, ButtonTone>(
    BUTTON_TONES.flatMap((tone) =>
      BUTTON_SIZES.flatMap((size) =>
        [controlClass(tone, size), `${controlClass(tone, size)} w-full`].map(
          (className) => [[...new Set(className.split(/\s+/u))].sort().join(' '), tone] as const,
        ),
      ),
    ),
  );

  function toneOf(element: Element, where: string): ButtonTone {
    const key = [...new Set((element.getAttribute('class') ?? '').split(/\s+/u).filter((one) => one !== ''))]
      .sort()
      .join(' ');
    const tone = TONE_BY_TOKENS.get(key);
    // **모르는 꼴은 붉다**: 어조 표를 거치지 않고 그린 컨트롤이 0 으로 세어지면 이 등식이 공허해진다.
    expect(tone, `${where}: 어조 표의 어느 꼴과도 맞지 않는다 — class="${element.getAttribute('class') ?? ''}"`,
    ).toBeDefined();
    return tone!;
  }

  it('어조 표를 실제로 읽었다 — 빈 표는 아래 등식을 공허하게 만든다', () => {
    expect(BUTTON_TONES.length).toBeGreaterThan(1);
    expect(BUTTON_TONES.filter((tone) => FILLED_TONE[tone]).length).toBeGreaterThan(0);
    expect(BUTTON_TONES.filter((tone) => !FILLED_TONE[tone]).length).toBeGreaterThan(0);
    // 상태 전수가 비면 루프가 돌지 않는다.
    expect(Object.keys(BID_BOX_ACTION).length).toBeGreaterThan(5);
  });

  it('상태 전수 — 행동 줄의 유무와 채운 어조의 수가 표와 등식이다', () => {
    const rowPresence: string[] = [];
    const expectedPresence: string[] = [];
    const filledCount: string[] = [];
    const expectedFilled: string[] = [];

    for (const state of Object.keys(BID_BOX_ACTION) as readonly BidCaseState[]) {
      const row = bidBoxActionOf(state);
      renderCard(state);
      const actions = screen.queryByTestId(`case-actions-${CASE_ID}`);

      rowPresence.push(`${state}: ${actions === null ? '없음' : '있음'}`);
      expectedPresence.push(`${state}: ${row.primary === null && row.secondary === null ? '없음' : '있음'}`);

      const tones =
        actions === null
          ? []
          : [...actions.querySelectorAll('button, a')].map((one) => toneOf(one, `${state} 의 행동 줄`));
      filledCount.push(`${state}: ${tones.filter((tone) => FILLED_TONE[tone]).length}`);
      expectedFilled.push(`${state}: ${row.primary === null ? 0 : 1}`);
      cleanup();
    }

    expect(rowPresence, '행동 줄의 유무').toStrictEqual(expectedPresence);
    expect(filledCount, '행동 줄의 채운 어조 수').toStrictEqual(expectedFilled);
  });

  it('잠정 1위 — 두 행동이 각각 눌려 제 일을 한다', () => {
    renderCard('OPENED_PROVISIONAL_FIRST');
    const row = bidBoxActionOf('OPENED_PROVISIONAL_FIRST');
    const actions = screen.getByTestId(`case-actions-${CASE_ID}`);
    expect([...actions.querySelectorAll('button, a')].map((one) => one.textContent)).toStrictEqual([
      row.primary!.label,
      row.secondary!.label,
    ]);

    /*
      **어조가 바뀌어도 하는 일은 그대로다.** 이 상태의 두 행동은 둘 다 입력을 받으므로 제
      폼을 연다. 증인은 **열린 폼이 자기 물음을 묻는가**이다 — 폼의 머리가 그 행동의 글자를
      들고, 묻는 칸의 이름이 입력 표의 그 행동 것이다(둘째 버튼이 첫째의 폼을 열면 갈린다).
      칸의 꼴이 상태마다 다르므로(날짜 칸은 `label`, 고르기는 `fieldset`) 이름으로 집는다.
    */
    for (const action of [row.primary!, row.secondary!]) {
      const button = screen.getByRole('button', { name: action.label });
      fireEvent.click(button);
      const opened = document.getElementById(button.getAttribute('aria-controls') ?? '');
      expect(opened, `${action.kind}: 그 버튼이 가리키는 폼이 없다`).not.toBeNull();
      expect(opened!.querySelector('p')?.textContent, `${action.kind} 의 폼 머리`).toBe(action.label);
      /*
        라벨을 **먼저 단언하고** 쓴다. `!` 로 지우면 그 자리가 언젠가 `null` 이 되는 날
        `toContain(null)` 이 되어 「폼의 글자에 "null" 이 들어 있는가」라는 **다른 물음**으로
        조용히 바뀐다(문자열 `includes` 가 값을 글자로 접는다).
      */
      const asks = ACTION_INPUT[action.kind].label;
      expect(asks, `${action.kind} 의 입력 표에 라벨이 없다`).not.toBeNull();
      expect(opened!.textContent, `${action.kind} 의 폼이 묻는 것`).toContain(asks);
    }
  });
});
