import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// ADR 0011 D-3 — **번들 모듈 그래프**의 경계(verifier r1 H-1). tsc 의 프로그램과 Vite 의 그래프는
// 다른 집합이라, 이 플러그인이 없으면 `import.meta.glob`·`?raw`·`?worker`·`resolve.alias`·
// `index.html` 의 `<script src="../">` 로 web 밖 파일이 게이트 전부 초록인 채 번들에 들어간다.
// 이 import 와 아래 `plugins` 등재는 W-4(`scripts/check-src-tree.mjs`)가 AST 로 단언한다 —
// 조용히 떼어내면 그 게이트가 멈춘다.
import { moduleGraphBoundary } from './scripts/module-graph-boundary.mjs';

// M18/18R-2 — 출하물과 **함께 나가는** 서드파티 고지(계약 D-12′). 실행 코드가 브라우저로 나가므로
// 고지도 함께 나가야 한다. **만드는 자리와 재는 자리를 가른다**: 이 플러그인이 집합을 유도해 글
// 파일을 내고, 위 경계 플러그인이 **자기 눈으로** 집합을 다시 유도해 그 파일을 검사한다.
// 워커 하위 빌드에는 등재하지 않는다 — 그 빌드는 패키지를 하나도 싣지 않는다(고지할 것이 0 이고,
// 빈 고지는 「없다」와 「못 읽었다」를 같은 얼굴로 만든다).
import { thirdPartyNotices } from './scripts/third-party-notices.mjs';

// vitest 설정을 같은 파일에 둔다 — 단위 test 가 앱과 같은 해석 규칙(플러그인·별칭)을 쓰게
// 하려는 것이고, 설정 파일이 둘이면 그 둘이 어긋날 자리가 생긴다.
export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
    moduleGraphBoundary({ webRoot: import.meta.dirname }),
    thirdPartyNotices({ webRoot: import.meta.dirname }),
  ],
  // **워커는 별도 Rollup 빌드다**(verifier r2 H-3). Vite 는 워커를 하위 빌드로 묶고 그 빌드는
  // `worker.plugins` 만 쓴다(기본 빈 목록) — 메인 그래프에는 `src/w.ts?worker_file…` 하나만
  // 보이므로 메인 쪽 플러그인은 그것을 `src` 안으로 본다. 그래서 화면 코드 두 줄(Vite 문서의
  // 표준 워커 관용구)로 web 밖 파일이 워커 chunk 에 실렸다. 같은 경계를 여기에도 등재한다 —
  // W-4 가 **두 자리 모두**를 단언하고, 활성 자체는 카나리 빌드(W-8)가 잰다.
  worker: { plugins: () => [moduleGraphBoundary({ webRoot: import.meta.dirname })] },
  // **host 를 리터럴 IP 로 고정한다**(PR #75 CI RED). Vite 의 기본 host 는 `localhost` 이고, 그
  // 이름이 `::1` 로 먼저 해석되는 장비에서는 서버가 **IPv6 에만** 뜬다. Playwright 의 webServer 는
  // `http://127.0.0.1:4173` 을 기다리므로 그 조합에서 60s 뒤 「Timed out waiting」으로 죽는다
  // (CI 의 `web` W-10 과 `check` S-20 이 같은 사유로 함께 붉었다). 리터럴 IP 는 이름 해석을 타지
  // 않으므로 해석 순서와 무관하게 같은 주소에 뜬다 — `playwright.config.ts` 의 `url`·`baseURL` 과
  // 같은 값이다.
  server: { host: '127.0.0.1', port: 5173, strictPort: true },
  // M7/7E-1 — 여정 e2e 하네스만 쓰는 두 값. **번들에 들어가지 않는다**(preview 서버 설정이고
  // `VITE_` 접두가 아니다 — ADR 0011 D-6). 값이 없으면 7A 때와 **같은 preview** 다: 포트
  // 4173, 프록시 없음. 그래서 production 코드에 e2e 분기가 0 이고 이 파일에만 입구가 있다.
  preview: {
    host: '127.0.0.1',
    port: Number.parseInt(process.env.BIDVECTOR_E2E_PREVIEW_PORT ?? '4173', 10),
    strictPort: true,
    // 화면과 API 를 **같은 출처**로 둔다 — 세션 쿠키(SameSite=Strict)와 CSRF 가 운영 형태
    // (7F 의 리버스 프록시)와 같은 모양으로 돈다. 교차 출처로 쿠키를 보내는 설정을 쓰지 않는다.
    proxy:
      process.env.BIDVECTOR_E2E_API_ORIGIN === undefined
        ? undefined
        : { '/api': { target: process.env.BIDVECTOR_E2E_API_ORIGIN, changeOrigin: false } },
  },
  // `public/` 입구를 쓰지 않는다(CR r3 M-4) — 그 디렉터리의 파일은 번들 그래프를 거치지 않고
  // 같은 출처로 그대로 복사된다. 켜 두면 화면이 읽는 정적 데이터가 경계 밖으로 들어온다.
  publicDir: false,
  build: { outDir: 'dist', emptyOutDir: true },
  test: {
    // 기본 문턱 5s 는 **이 스위트 전체**에 좁다 — 파일 70 개를 `maxWorkers`(이 호스트 16 · CI
    // 러너 4)로 나눠 도는 부하에서 최악 칸이 11.9s 였고, 무거운 게이트 test 말고 화면 test
    // 여럿도 그 예산의 80% 를 쓰고 있었다(리뷰 실측). 30s 는 그 최악의 약 2.5 배다. 동기 블록
    // 안의 진짜 hang 은 타이머가 발화하지 못해 5s 로도 못 잡으므로 CI job 의 `timeout-minutes`
    // 가 그 자리를 든다 — 이 값이 지키는 것은 **부하 아래 느려진 칸**뿐이다.
    // 11E 의 규율은 그대로다(서명 A · PR #154): **측정이 아닌 예열**은 칸에도 hook 에도 싣지
    // 않고 모듈 적재 단계로 옮긴다 — 예산을 늘리는 것은 그 결함의 처방이 아니고, 그 보호는 이
    // 값이 아니라 **구조**가 든다(`display-gate-selectors` 의 `lintCallsDuringModuleEvaluation`
    // 단언 · top-level await · 모듈 스코프 프로그램). 이 값이 덮는 것은 부하 아래의 **옮길 수
    // 없는 측정 비용**뿐이다.
    testTimeout: 30_000,
    // M7/7D — **test 에서만** API 기준 주소를 절대 URL 로 둔다. 브라우저는 상대 주소(`/`)를
    // 문서 기준으로 풀지만 Node·jsdom 의 `Request` 는 **절대 URL 을 요구한다**(실측:
    // `ERR_INVALID_URL input: '/api/session'`). production 번들의 기본값은 그대로 상대 주소다
    // (`client.ts` 의 `VITE_API_BASE_URL ?? '/'`) — 이 값은 vitest 프로세스에만 실린다.
    env: { VITE_API_BASE_URL: 'http://localhost' },
    // 7A 의 단위 test 는 라우트 표처럼 DOM 이 필요 없는 것뿐이다 — jsdom 을 의존에 들이지
    // 않는다. 화면 렌더 test 는 7E 가 환경과 함께 들인다.
    environment: 'node',
    // M11/gates-web-read 의 **「여는 행위」 층**(⑤)은 M12/12C r2 에 이 자리에서 빠졌다. 층을
    // 세우는 자리가 `web/.npmrc` 의 `node-options` 한 줄이 되어 npm 이 띄우는 모든 프로세스와
    // 그 자식(파일 worker 포함)이 그것을 물려받기 때문이다 — 두 풀 모두에서 이 줄을 지워도
    // 층 test 가 초록이라(실측) **측정되지 않는 배선**으로 남기지 않았다.
    // 게이트 스크립트의 순수 판정 함수도 여기서 잠근다(`scripts/*.test.mjs`) — 그 판정이
    // 번들 경계의 실제 술어다.
    // 하네스의 **파괴적 경로 가드**도 단위 test 로 잠근다(CR r2 H-1) — 그 술어는 부수효과
    // 없는 모듈(`e2e/harness/container-marker.mjs`)에 있다.
    include: [
      'src/**/*.test.ts',
      'src/**/*.test.tsx',
      'scripts/**/*.test.mjs',
      'e2e/harness/**/*.test.mjs',
    ],
    // Playwright spec 을 vitest 가 수집하면 같은 test 가 두 레인에서 서로 다른 방식으로
    // 돌아간다. **spec 만** 제외한다 — 하네스의 단위 test 는 위 `include` 가 받는다.
    exclude: ['e2e/**/*.spec.ts', 'node_modules/**', 'dist/**'],
  },
});
