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
 * 한 화면에서 **글자가 그려지는 자리 전수**.
 *
 * 「보이는 것」을 가르는 술어가 computed style 인 것이 요점이다(터치 게이트와 같은 판단):
 * 클래스 이름으로 빼면 그 글자 하나로 게이트가 열린다. 시각 은폐(1×1 상자 · `visibility` ·
 * `display` · 불투명도 0)를 쓴 자리만 빠지고, 그 예외로 집합이 줄면 **화면별 계수 하한**이 붉는다.
 *
 * **글자가 그려지는 자리는 글자 노드만이 아니다**(계약 D-15 · cr r1 H-2 의 탐침 열둘). 앞 판은
 * `body *` 의 **자기 글자 노드**만 모아 넷을 조용히 빼놓았다 — 리뷰어가 그 넷에 저대비 글자를
 * 심어 통과를 받았다. 지금 모으는 자리는 여섯이다:
 *
 *  · 요소의 자기 글자 노드 — `<body>` **직속**까지(앞 판은 `body *` 라 그 자리가 빠졌다).
 *    여러 줄 입력(`<textarea>`)의 값 글자도 이 갈래가 집는다(실측)
 *  · 가상 요소(`::before`·`::after`)의 `content` 글자
 *  · 자리표시자(`::placeholder`) — 값이 비어 그 글자가 보이는 동안
 *  · **값이 든 한 줄 입력**(`<input>`)의 값 글자 — 자리표시자 갈래가 값이 빌 때만 서므로 그
 *    반대쪽이 모집단 밖이었다(verifier M-3 · 계약 D-29′). 받지 않을 종류를 열거한다
 *  · 고르는 상자(`<select>`)가 그리는 **고른 선택지**의 글자(자기 글자 노드가 없다)
 *  · 전경은 `color` 가 아니라 **칠해지는 색**(`-webkit-text-fill-color`)이다 — 기본값이 `color`
 *    이므로 그것만 읽으면 둘을 함께 받는다
 *
 * **모르는 것을 통과로 세지 않는다**: 조상에 그림·그라디언트 배경 · 거르개 · 섞는 방식이 끼면
 * 한 색으로 풀 수 없으므로 **던진다**(앞 판은 그 겹을 지나쳐 **다른 면**으로 재서 통과시켰다 —
 * 설계 검토가 적어 둔 그 행이 구현되지 않았다).
 *
 * **닫지 못하는 자리 여섯**(전부 알려진 제한에 적혀 있다 · 뒤 넷은 오늘 트리 사용 0):
 *
 *  · 뒷면이 **DOM 조상이 아닌** 경우. 조상을 올라가는 이 측정은 그것을 볼 수 없다. 꼴 넷이
 *    같은 원인이다 — `position: fixed`·`sticky` 로 떠 있는 요소(반투명한 고정 띠가 그 자리이고
 *    첫째 층의 표도 같은 사실을 든다) · 조상의 `::before`/`::after` 가 깐 면 · 절대 위치 형제가
 *    깐 면 · 조상의 `box-shadow: inset` 이 칠한 면(verifier M-3 실측: 셋 다 조용히 통과).
 *  · `::first-letter` 의 글자 — 그 가상 요소의 색은 따로 묻지 않는다(요소의 `color` 로 잰다).
 *  · 목록 표지(`::marker`)의 글자 — 같은 사유다.
 *  · SVG 글자의 `fill` — 전경이 `color` 가 아니라 칠 속성에서 온다.
 *  · 가상 요소의 `counter()` 가 내는 글자는 계산값이 **함수 꼴로 남아** 모집단에 들지 않는다
 *    (`attr()` 는 인용 꼴로 풀려 들어온다 — 실측). 지금 트리에 `counter-*` 는 0 건이다.
 *  · **조상이 불투명도와 자기 면을 함께 가지면** 그 불투명도가 글자와 면을 함께 흐리는데 이
 *    측정은 글자 쪽에만 사슬을 곱한다. 어긋나는 방향은 **미달 쪽**이다(실측: 비 2.62 를 냈고
 *    참값은 1.0 — 「없는 미달」을 만들지만 「있는 미달」을 숨기지는 않는다). 사슬을 그 조상에서
 *    멈추는 쪽으로 고쳐 보았으나 그러면 **반대쪽으로**(비를 과대평가하는 쪽으로) 틀리므로
 *    되돌렸다 — 두 틀림 가운데 안전한 쪽을 고른다.
 */
export function measureContrastInPage(): ContrastMeasurement {
  const keyOf = (node: Element, pseudo: string | null): string => {
    const chain: string[] = [];
    for (let el: Element | null = node; el !== null && el !== document.documentElement; el = el.parentElement) {
      const id = el.getAttribute('data-testid');
      chain.unshift(id !== null ? `#${id}` : el.tagName.toLowerCase());
    }
    return chain.join('>') + (pseudo === null ? '' : pseudo);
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

  /**
   * **글자가 그려지는 자리를 모은다** — 요소 하나가 자리 여럿을 낼 수 있다(자기 글자 + 가상 요소).
   *
   * `pseudo` 는 계산값을 묻는 자리이고(`null` 이면 요소 자신), 키의 꼬리로도 쓴다.
   */
  const spots: { readonly node: Element; readonly pseudo: string | null; readonly text: string }[] = [];
  /** 값을 **글자로 그리지 않는** 한 줄 입력의 종류 — 이 밖은 전부 모집단에 든다(D-29′). */
  const VALUELESS_INPUT_TYPES = new Set(['checkbox', 'radio', 'file', 'color', 'range', 'image', 'hidden']);
  const quoted = (content: string): string =>
    [...content.matchAll(/"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)'/gu)]
      .map((one) => one[1] ?? one[2] ?? '')
      .join('')
      .trim();

  for (const node of [document.body, ...document.querySelectorAll('body *')]) {
    const own = [...node.childNodes]
      .filter((one) => one.nodeType === Node.TEXT_NODE)
      .map((one) => (one.textContent ?? '').trim())
      .join('');
    if (own !== '') {
      spots.push({ node, pseudo: null, text: own });
    }
    for (const pseudo of ['::before', '::after']) {
      /*
        **인용된 글자만 받는다.** `attr()` 로 낸 글자는 계산값이 인용 꼴로 풀려 들어오지만(실측:
        들어와 걸린다), `counter()` 는 계산값이 **함수 꼴로 남아** 들어오지 않는다(실측: 들어오지
        않는다). 지금 트리에 `counter-*` 는 0 건이라 잠재적이고, 알려진 제한에 그 사실을 적었다.
      */
      const shown = quoted(getComputedStyle(node, pseudo).content);
      if (shown !== '') {
        spots.push({ node, pseudo, text: shown });
      }
    }
    // 자리표시자는 값이 비어 있는 동안만 그려진다.
    if (
      (node instanceof HTMLInputElement || node instanceof HTMLTextAreaElement) &&
      node.placeholder.trim() !== '' &&
      node.value === ''
    ) {
      spots.push({ node, pseudo: '::placeholder', text: node.placeholder });
    }
    /*
      **값이 든 한 줄 입력 칸의 글자**(계약 D-29′ · verifier M-3). 자리표시자 갈래는 값이 **빌 때**만
      서므로, 값이 든 칸의 글자는 앞 판의 모집단 밖이었다(리뷰어가 그 자리에 저대비 값을 심어 통과를
      받았다 — 글 꼴과 값이 글자인 버튼 꼴 둘 다). 여러 줄 입력은 **자기 글자 노드 갈래가 이미** 그
      글자를 집으므로 여기서 또 세지 않는다(합성 페이지 측정: 센 자리 셋 가운데 그 칸이 걸렸다).

      받지 않을 꼴을 **열거**한다(받을 꼴이 아니라) — 새 종류가 생기면 모집단에 **드는** 쪽이 기본이
      되게. 그 열거는 값을 글자로 그리지 않는 종류다(고르기 · 파일 · 색 · 범위 · 그림 · 숨김).
    */
    if (node instanceof HTMLInputElement && node.value !== '' && !VALUELESS_INPUT_TYPES.has(node.type)) {
      spots.push({ node, pseudo: null, text: node.value });
    }
    // 고르는 상자는 **자기 글자 노드가 없다** — 고른 선택지를 그린다.
    if (node instanceof HTMLSelectElement) {
      const label = (node.selectedOptions[0]?.textContent ?? '').trim();
      if (label !== '') {
        spots.push({ node, pseudo: null, text: label });
      }
    }
  }

  for (const spot of spots) {
    const { node, pseudo, text: own } = spot;
    const box = node.getBoundingClientRect();
    if (box.width <= 1 || box.height <= 1) {
      continue;
    }
    const style = getComputedStyle(node, pseudo);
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

    /**
     * **불투명도는 조상까지 곱한다** — 한 겹이 아니라 사슬이 글자를 흐린다(H-6 의 축).
     *
     * 가상 요소의 불투명도는 **자기 것**이라 씨앗으로 둔다. 요소 자신일 때는 아래 사슬이 그
     * 요소에서 시작하므로 씨앗을 1 로 둔다 — 두 번 곱하면 흐림이 **제곱**이 되어 없는 미달을
     * 만든다(이 라운드가 모집단을 넓히며 한 번 그렇게 적었다).
     */
    let chain = pseudo === null ? 1 : Number.parseFloat(style.opacity);
    for (let el: Element | null = node; el !== null; el = el.parentElement) {
      chain *= Number.parseFloat(getComputedStyle(el).opacity);
    }
    if (chain <= 0.001) {
      continue;
    }

    /**
     * 전경은 `color` 가 아니라 **칠해지는 색**이다 — `-webkit-text-fill-color` 가 그것이고 기본값이
     * `color` 이므로 이 한 줄이 둘을 함께 받는다(cr r1 H-2 의 탐침: 그 속성으로 칠을 바꾸면 앞 판은
     * `color` 를 읽어 17.36 으로 통과시켰다).
     */
    /*
      **글자 윤곽선이 있으면 한 색으로 풀 수 없다**(cr r2 L-f). 흰 면 위 검은 글자에 흰 윤곽선을
      두르면 글자가 지워지는데 칠의 색만 읽으면 그대로 통과한다(리뷰어 실측: 17.36 통과). 칠과
      윤곽선이 함께 만드는 색을 이 측정은 모르므로 **던진다** — 모르는 것을 통과로 세지 않는다.
    */
    const strokeWidth = Number.parseFloat(style.getPropertyValue('-webkit-text-stroke-width'));
    if (Number.isFinite(strokeWidth) && strokeWidth > 0) {
      throw new Error(`${keyOf(node, pseudo)}: 글자에 윤곽선이 있다 — 칠과 윤곽선이 만드는 색을 한 색으로 풀 수 없다`);
    }

    const painted = style.getPropertyValue('-webkit-text-fill-color').trim();
    const foregroundValue = painted === '' ? style.color : painted;
    const foreground = parse(foregroundValue);
    if (foreground === null) {
      throw new Error(`${keyOf(node, pseudo)}: 전경을 한 색으로 읽지 못했다 — "${foregroundValue}"`);
    }

    /**
     * 배경은 **조상을 올라가며** 쌓는다. 반투명한 겹은 그대로 들고, 불투명한 겹을 만나면 멈춘다.
     * 바탕까지 올라가도 불투명한 면이 없으면 **던진다** — 모르는 것을 통과로 세지 않는다.
     *
     * 그리고 **한 색으로 풀 수 없는 겹**을 만나면 거기서 던진다(계약 D-15): 그림·그라디언트 배경 ·
     * 거르개 · 섞는 방식. 앞 판은 그 겹을 지나쳐 **더 위의 면**으로 재서 통과시켰다(실측: 실제
     * 뒷면이 `#1c1a17` 인데 `#faf7f2` 로 재서 13.25 통과 — 참값은 1.1 쯤이었다).
     */
    const layers: { readonly rgb: readonly number[]; readonly alpha: number }[] = [];
    let base: readonly number[] | null = null;
    const opaqueOf = (owner: CSSStyleDeclaration, which: string) => {
      if (owner.backgroundImage !== 'none') {
        throw new Error(`${keyOf(node, pseudo)}: ${which} 의 배경이 그림·그라디언트다 — 한 색으로 풀 수 없다`);
      }
      if (owner.filter !== 'none') {
        throw new Error(`${keyOf(node, pseudo)}: ${which} 에 거르개가 걸렸다 — 보이는 색을 한 색으로 풀 수 없다`);
      }
      if (owner.mixBlendMode !== 'normal') {
        throw new Error(`${keyOf(node, pseudo)}: ${which} 가 아래와 섞인다 — 보이는 색을 한 색으로 풀 수 없다`);
      }
    };
    // 가상 요소 자신의 면이 첫 겹이다.
    if (pseudo !== null) {
      opaqueOf(style, `${keyOf(node, pseudo)} 자신`);
      const ownLayer = parse(style.backgroundColor);
      if (ownLayer !== null && ownLayer.alpha > 0.001) {
        if (ownLayer.alpha >= 0.999) {
          base = ownLayer.rgb;
        } else {
          layers.push({ rgb: ownLayer.rgb, alpha: ownLayer.alpha });
        }
      }
    }
    for (let el: Element | null = node; base === null && el !== null; el = el.parentElement) {
      const owner = getComputedStyle(el);
      opaqueOf(owner, keyOf(el, null));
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
      throw new Error(`${keyOf(node, pseudo)}: 바탕까지 올라가도 불투명한 면이 없다`);
    }
    let background: readonly number[] = base;
    for (const layer of [...layers].reverse()) {
      background = over(layer, background);
    }
    const front = over({ rgb: foreground.rgb, alpha: foreground.alpha * chain }, background);

    const [high, low] = [luminance(front), luminance(background)].sort((a, b) => b - a);
    texts.push({
      where: keyOf(node, pseudo),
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
