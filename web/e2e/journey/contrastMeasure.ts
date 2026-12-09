// 대비 게이트의 **둘째 층** — 보이는 글자의 전경·배경을 **브라우저가 계산한 값**으로 잰다
// (M18/18R-2 · 계약 D-3′ⓑ).
//
// 이 함수는 브라우저 안에서 돈다(`page.evaluate` 가 원문을 직렬화한다) — 그래서 바깥 식별자를
// 하나도 쓰지 않고 자기 안에서 전부 세운다(`touchMeasure.ts` 와 같은 관례).
//
// **왜 브라우저에게 묻는가.** 첫째 층은 스타일시트를 읽으므로 유틸리티 클래스가 나르는 전경과
// 불투명도로 만든 색을 볼 수 없다 — 사후 리뷰의 H-6(불투명도 60% 가 글자를 2.5:1 로 떨어뜨렸다)과
// M-13(유틸리티가 나른 강조색이 다른 어조의 면 위에 섰다)이 그 구멍으로 CI 를 지나갔다. 같은
// 저장소가 이미 같은 판단을 한 자리가 있다: 터치 게이트의 허용 경계 색은 Node 에서 조립하지 않고
// **그 페이지에서 계산한다**(출하 CSS 의 `color-mix(in oklab, …)` 를 조립한 `rgba()` 와 맞출 수
// 없었다 — cr M-1 실측).
//
// **모르는 것을 통과로 세지 않는다**: 전경이 불투명한 한 색으로 풀리지 않거나 바탕 면까지 닿지
// 못하면 그 자리에서 **던진다**(설계 검토의 우회 둘).

/** 한 자리의 측정 — 전경·배경은 합성이 끝난 불투명 색이다. */
export interface MeasuredText {
  /** 자리 키 — `data-testid` 사슬 + 태그. 실패 문면이 어디인지 말한다. */
  readonly where: string;
  /** 보이는 글자 머리(진단용). */
  readonly text: string;
  readonly foreground: string;
  readonly background: string;
  readonly ratio: number;
  readonly fontSize: string;
}

export interface ContrastMeasurement {
  readonly texts: readonly MeasuredText[];
  /** 서로 다른 (전경, 배경) 쌍의 수 — 모집단이 한 쌍으로 접히지 않았는가. */
  readonly distinctPairs: number;
  /**
   * **비활성 컨트롤 안이라 빠진** 글자의 수 — 그 예외가 조용하지 않게 센다.
   *
   * 기준 자신이 그 예외를 든다(WCAG 1.4.3 — 「비활성 사용자 인터페이스 구성요소의 일부인 글자」).
   * 세지 않으면 「위반 0」이 「막았다」와 「전부 비활성이었다」를 가르지 못한다.
   */
  readonly inactive: number;
}

/**
 * 한 화면의 **보이는 글자 전수**.
 *
 * 「보이는 것」을 가르는 술어가 computed style 인 것이 요점이다(터치 게이트와 같은 판단):
 * 클래스 이름으로 빼면 그 글자 하나로 게이트가 열린다. 시각 은폐(1×1 상자 · `visibility` ·
 * `display` · 불투명도 0)를 쓴 자리만 빠지고, 그 예외로 집합이 줄면 **화면별 계수 하한**이 붉는다.
 */
export function measureContrastInPage(): ContrastMeasurement {
  const keyOf = (node: Element): string => {
    const chain: string[] = [];
    for (let el: Element | null = node; el !== null && el !== document.documentElement; el = el.parentElement) {
      const id = el.getAttribute('data-testid');
      chain.unshift(id !== null ? `#${id}` : el.tagName.toLowerCase());
    }
    return chain.join('>');
  };

  /**
   * 색 글자를 채널과 알파로 — **브라우저에게 묻는다**(직접 파싱하지 않는다).
   *
   * 숫자를 세는 파싱은 **조용히 틀린다**: Chromium 은 `color-mix(in oklab, …)` 를 `oklab(L a b / α)`
   * 로 돌려주고, 그 세 수를 r·g·b 로 읽으면 엉뚱한 비가 선다(이 저장소의 터치 게이트가 같은
   * 자리에서 조립한 `rgba()` 와 영영 맞지 않았다 — cr M-1 실측). 캔버스에 **한 점을 찍어** 읽으면
   * 색 공간이 무엇이든 sRGB 바이트로 돌아온다.
   *
   * 읽지 못한 값은 `null` 이고, 부르는 자리가 그것을 **던짐**으로 받는다.
   */
  const paint = document.createElement('canvas');
  paint.width = 1;
  paint.height = 1;
  const ctx = paint.getContext('2d', { willReadFrequently: true });
  if (ctx === null) {
    throw new Error('캔버스 2D 맥락을 얻지 못했다 — 색을 풀 수 없다');
  }
  const parse = (value: string): { readonly rgb: readonly number[]; readonly alpha: number } | null => {
    // 센티넬을 먼저 둔다 — 받아들이지 못한 값은 `fillStyle` 을 바꾸지 않으므로 그 자리에서 드러난다.
    ctx.fillStyle = '#010203';
    ctx.fillStyle = value;
    if (ctx.fillStyle === '#010203' && value.trim().toLowerCase() !== '#010203') {
      return null;
    }
    ctx.clearRect(0, 0, 1, 1);
    ctx.fillRect(0, 0, 1, 1);
    const data = ctx.getImageData(0, 0, 1, 1).data;
    return { rgb: [data[0]!, data[1]!, data[2]!], alpha: data[3]! / 255 };
  };

  const over = (front: { readonly rgb: readonly number[]; readonly alpha: number }, back: readonly number[]) =>
    front.rgb.map((one, at) => one * front.alpha + back[at]! * (1 - front.alpha));

  const luminance = (rgb: readonly number[]): number => {
    const channels = rgb
      .map((one) => Math.min(255, Math.max(0, one)) / 255)
      .map((one) => (one <= 0.04045 ? one / 12.92 : ((one + 0.055) / 1.055) ** 2.4));
    return 0.2126 * channels[0]! + 0.7152 * channels[1]! + 0.0722 * channels[2]!;
  };

  const hex = (rgb: readonly number[]) =>
    `#${rgb.map((one) => Math.round(Math.min(255, Math.max(0, one))).toString(16).padStart(2, '0')).join('')}`;

  const texts: MeasuredText[] = [];
  const pairs = new Set<string>();
  let inactive = 0;

  for (const node of document.querySelectorAll('body *')) {
    const own = [...node.childNodes]
      .filter((one) => one.nodeType === Node.TEXT_NODE)
      .map((one) => (one.textContent ?? '').trim())
      .join('');
    if (own === '') {
      continue;
    }
    const box = node.getBoundingClientRect();
    if (box.width <= 1 || box.height <= 1) {
      continue;
    }
    const style = getComputedStyle(node);
    if (style.visibility === 'hidden' || style.display === 'none') {
      continue;
    }

    /*
      **비활성 컨트롤의 글자는 모집단 밖이다** — 기준 자신이 그 예외를 든다(WCAG 1.4.3: 「비활성
      사용자 인터페이스 구성요소의 일부인 글자」). 이 저장소의 공유 버튼은 비활성일 때 글자를
      반투명하게 가라앉히고(그것이 「누를 수 없다」의 표지다) 그 상태의 비는 3.3:1 이다 — 그것을
      위반으로 세면 게이트가 기준이 요구하지 않는 것을 요구하고, 만족시키는 길은 **비활성의 표지를
      바꾸는 것**뿐이다.

      **브라우저가 아는 비활성 상태만 받는다**(D-13 ⓐ). `:disabled` 는 양식 컨트롤이 **실제로**
      비활성일 때만 참이고, `<fieldset disabled>` 가 덮은 자손 컨트롤도 그 상태가 된다 —
      그래서 `closest(':disabled')` 가 「비활성 요소와 그 안」을 가른다.

      **`aria-disabled` 만으로는 받지 않는다** — 그 예외 자신이 새 우회이기 때문이다. 클래스 글자로
      빼면 글자 하나로 모집단이 열리고, 임의로 달 수 있는 속성 하나로 빼면 **속성 하나로** 열린다.
      그 속성은 보조기기에게 비활성을 말하지만 브라우저의 상태를 바꾸지 않으므로, 그것만 단 노드는
      모집단에 **남는다**(짝 spec 의 양성 대조가 그 자리를 잰다).

      빠진 수를 **센다** — 그 예외가 조용하지 않게. 화면 훑기가 그 수를 **선언한 값과 등식으로**
      잠그므로(D-13 ⓑ), 새 예외는 그 선언을 고치는 일로 드러난다.
    */
    if (node.closest(':disabled') !== null) {
      inactive += 1;
      continue;
    }

    // **불투명도는 조상까지 곱한다** — 한 겹이 아니라 사슬이 글자를 흐린다(H-6 의 축).
    let chain = 1;
    for (let el: Element | null = node; el !== null; el = el.parentElement) {
      chain *= Number.parseFloat(getComputedStyle(el).opacity);
    }
    if (chain <= 0.001) {
      continue;
    }

    const foreground = parse(style.color);
    if (foreground === null) {
      throw new Error(`${keyOf(node)}: 전경을 한 색으로 읽지 못했다 — "${style.color}"`);
    }

    /**
     * 배경은 **조상을 올라가며** 쌓는다. 반투명한 겹은 그대로 들고, 불투명한 겹을 만나면 멈춘다.
     * 바탕까지 올라가도 불투명한 면이 없으면 **던진다** — 모르는 것을 통과로 세지 않는다.
     */
    const layers: { readonly rgb: readonly number[]; readonly alpha: number }[] = [];
    let base: readonly number[] | null = null;
    for (let el: Element | null = node; el !== null; el = el.parentElement) {
      const owner = getComputedStyle(el);
      const layer = parse(owner.backgroundColor);
      if (layer === null || layer.alpha <= 0.001) {
        continue;
      }
      const effective = layer.alpha * Number.parseFloat(owner.opacity);
      if (effective >= 0.999) {
        base = layer.rgb;
        break;
      }
      layers.push({ rgb: layer.rgb, alpha: effective });
    }
    if (base === null) {
      throw new Error(`${keyOf(node)}: 바탕까지 올라가도 불투명한 면이 없다`);
    }
    let background: readonly number[] = base;
    for (const layer of [...layers].reverse()) {
      background = over(layer, background);
    }
    const front = over({ rgb: foreground.rgb, alpha: foreground.alpha * chain }, background);

    const [high, low] = [luminance(front), luminance(background)].sort((a, b) => b - a);
    texts.push({
      where: keyOf(node),
      text: own.slice(0, 20),
      foreground: hex(front),
      background: hex(background),
      ratio: Math.round(((high! + 0.05) / (low! + 0.05)) * 100) / 100,
      fontSize: style.fontSize,
    });
    pairs.add(`${hex(front)}|${hex(background)}`);
  }

  return { texts, distinctPairs: pairs.size, inactive };
}
