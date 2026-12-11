import { NOTICES_FILE_NAME } from '../../scripts/third-party-notices.mjs';

// 여정이 받아 줄 **같은 출처 자산**의 모양(v r4 M-2 · CR r4 L-5·L-10).
//
// 왜 모양을 못박는가: 허용 집합을 산출물 디렉터리에서 그냥 읽으면 자산이 늘 때 **양쪽이 함께
// 늘어** 아무것도 깨지지 않는다(앞 판이 그랬다). 이 화면 다발은 진입 js 하나와 그것이 가져온
// css 하나를 낸다 — 번들에 자산이 하나라도 더 들어오면 **여기서 먼저 멈춘다**. 상한을 올릴
// 일이 생기면 그것은 설계 변경이고, 이 파일을 고치는 diff 로 드러나야 한다.
//
// 모듈이 따로인 이유는 `container-marker.mjs` 와 같다: `journey-up.mjs` 는 적재되면 곧 `main()`
// 을 돌려 test 가 그 술어만 집어 올 수 없다.

/**
 * 이 빌드가 내야 하는 자산의 수 — 종류별로 **정확히** 이만큼이다.
 *
 * `woff2` 는 서체의 동적 부분집합이다(M18/18R-1 — 앞 판은 그 서체를 제3자 CDN 에서 받았고, 그래서
 * 번들 자산은 둘이었다). **여기서는 수를 글자로 적는다**: 번들 쪽 게이트가 같은 수를 패키지의
 * 선언과 등식으로 매고, 이 자리는 그 수가 바뀌는 일이 **diff 에 남게** 한다. 두 층이 갈리는 날
 * 번들 쪽이 먼저 붉는다.
 */
export const EXPECTED_ASSET_SHAPE = { js: 1, css: 1, woff2: 92 };

/** 기대 모양의 글자 — 사유 문면과 판정이 **같은 표**를 읽는다(사본을 두면 둘이 갈린다). */
function shapeText() {
  return Object.entries(EXPECTED_ASSET_SHAPE)
    .map(([kind, count]) => `${kind} ${count}`)
    .join(' · ');
}

/** 받은 이름에서 종류별 수 — 종류의 전수는 기대 표의 키다. */
function countedKinds(names) {
  return Object.fromEntries(
    Object.keys(EXPECTED_ASSET_SHAPE).map((kind) => [kind, names.filter((one) => one.endsWith(`.${kind}`)).length]),
  );
}

/**
 * `readdirSync(dist/assets, { withFileTypes: true })` 의 결과를 받아 여정의 허용 경로를 낸다.
 * 모양이 어긋나면 **사유를 적어** 던진다(디렉터리가 섞이면 이름이 경로처럼 들어가므로 먼저 가른다).
 */
export function bundleAssetPaths(entries) {
  const dirNames = entries.filter((one) => !one.isFile()).map((one) => one.name);
  if (dirNames.length > 0) {
    throw new Error(`번들 자산 자리에 디렉터리가 있다(${dirNames.join(', ')}) — 모양 단언이 흐려진다`);
  }

  const names = entries.map((one) => one.name).sort();
  const counted = countedKinds(names);
  const total = Object.values(EXPECTED_ASSET_SHAPE).reduce((sum, one) => sum + one, 0);
  const mismatched = Object.entries(EXPECTED_ASSET_SHAPE).filter(([kind, count]) => counted[kind] !== count);
  if (names.length !== total || mismatched.length > 0) {
    // 이름이 많으면 **앞쪽만** 적고 수를 함께 적는다 — 전문을 쏟으면 사유가 묻힌다.
    const shown = names.length === 0 ? '(없음)' : `${names.slice(0, 8).join(', ')}${names.length > 8 ? ` …(전체 ${names.length})` : ''}`;
    throw new Error(
      `번들 자산의 모양이 {${shapeText()}} 이 아니다 — 받은 것: ${shown}. 센 것: ` +
        `${Object.entries(counted)
          .map(([kind, count]) => `${kind} ${count}`)
          .join(' · ')}. 자산이 늘었다면 그것이 무엇이고 화면이 왜 읽는지 먼저 답해야 한다 ` +
        '(ADR 0011 D-2).',
    );
  }
  return names.map((one) => `/assets/${one}`);
}

/**
 * `dist` **루트**가 내야 하는 항목 — 진입 문서 하나와 자산 디렉터리 하나다(M7/7E-2, OPEN ②).
 *
 * 왜 루트까지 세는가: `publicDir` 가 켜지면 그 디렉터리의 파일이 **번들 그래프를 거치지 않고**
 * `dist` 루트로 그대로 복사된다. 자산 모양 단언은 `dist/assets` 만 보므로 그 복사물을 보지 못했다
 * (7E-1 checklist §4 ②). 설정 쪽 술어(Vite 해석)와 **독립된 층**이다 — 설정을 어떻게 비틀어도
 * 산출물에 파일이 생기면 여기서 센다.
 *
 * **셋째 항은 서드파티 고지다**(M18/18R-2 · 계약 D-12′). 실행 코드가 브라우저로 나가므로 고지도
 * 함께 나가야 한다 — 그래서 이것은 복사물이 아니라 **출하물의 일부**다. 받는 것은 **그 이름
 * 하나**이고 종류로 넓히지 않는다(글 파일이면 아무거나가 되지 않게). 그 파일이 무엇을 담아야
 * 하는지는 번들 경계 플러그인이 패키지 집합을 다시 유도해 검사한다.
 */
export const EXPECTED_DIST_ROOT = ['assets', 'index.html', NOTICES_FILE_NAME];

/** `readdirSync(dist, { withFileTypes: true })` 의 결과를 받아 루트 모양을 단언한다. */
export function assertDistRoot(entries) {
  const names = entries.map((one) => one.name).sort();
  const expected = [...EXPECTED_DIST_ROOT].sort();
  if (names.length !== expected.length || names.some((name, index) => name !== expected[index])) {
    throw new Error(
      `dist 루트 항목이 {${expected.join(', ')}} 이 아니다 — 받은 것: ${
        names.length === 0 ? '(없음)' : names.join(', ')
      }. 번들 그래프를 거치지 않고 복사된 파일이 있다면 그것이 무엇이고 화면이 왜 읽는지 먼저 ` +
        '답해야 한다(ADR 0011 D-2).',
    );
  }
  return names;
}
