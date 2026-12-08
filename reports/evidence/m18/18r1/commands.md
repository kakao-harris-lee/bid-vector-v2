# M18 / 18r1-redesign-regressions — commands

acceptance 는 계약 그대로 **CI 의 명령**이다(`.github/workflows/ci.yml`). 아래 수는 전부 명령의
출력에서 왔고, 손으로 옮긴 수는 없다. 출력 전문은 싣지 않는다(핵심 결과 한 줄).

## `web` job — 전부 돌았다

| # | 명령 | exit | 결과 한 줄 |
| --- | --- | --- | --- |
| W-1 | `npm ci` | 0 | 잠금 파일 그대로 설치 |
| W-2 | `npm run lint` | 0 | 출력 없음 |
| W-3 | `npm run typecheck` | 0 | 두 프로그램 모두 출력 없음 |
| W-4 | `npm run gate:src-tree` | 0 | 경계 전제 성립(한 줄 요약) |
| W-5 | `npm run api:types:check` | 0 | 생성 타입이 OpenAPI 와 바이트까지 같다 |
| W-6 | `npm run test` | 0 | 파일 82 · test 2402 통과 |
| W-7 | `npm run gate:tests` | 0 | 등록부 기준 skipped/todo/failed 0 |
| W-8 | `npm run build` | 0 | 산출물 94(js 1 · css 1 · woff2 92) |
| W-9 | `npm run gate:boundary-canary` | 0 | 메인·워커 두 그래프에서 거부 |
| W-10 | `npm run test:e2e` | 0 | 셸 스모크 39 통과 · 건너뜀 0 · spec 4/4 |
| W-11 | `./gradlew --no-daemon :app:bootJar` (빌드 래퍼) | 0 | BUILD SUCCESSFUL |
| W-12 | `npm run test:e2e:journey` | 0 | 여정 39 통과 · flaky 0 · 건너뜀 0 · spec 12/12 |

`npm run test` 의 수는 착수 때 2337 이었다 — 이 slice 가 더한 단언이 그 차이다.

## `container` job — 이 slice 가 **닿는 명령**을 돌았다

web 이미지는 번들을 자기 안에서 굽고 서체 라이선스 원문을 함께 싣는다. 그래서 그 이미지를 만드는
명령과 그것을 재는 게이트가 이 slice 의 대상이고, 아래가 그 전부다.

| 단계 | 명령 | exit | 결과 한 줄 |
| --- | --- | --- | --- |
| S-20z | `./tools/workflow-step-refs-check.sh .github/workflows` | 0 | 매달린 `steps.<id>` 0 |
| S-20z3 | `./tools/pulse-workflow-check.sh` | 0 | 구조·임계 등식 |
| S-20z4 | `./tools/pulse-check-guard.sh` | 0 | 경우 44/44 |
| S-20z2 | `./tools/workflow-action-pins-check.sh .github/workflows` | 0 | `uses` 25 건 전부 핀 |
| S-21a | `./gradlew --no-daemon :app:bootJar` (빌드 래퍼) | 0 | 위 W-11 과 같은 산출물 |
| S-21b | `docker build -f docker/app.Dockerfile -t bidvector/app:local .` | 0 | 이미지 생성 |
| S-21c | `./tools/local-tls-build.sh` | 0 | web·proxy 두 이미지 · caddy 바이너리 해시 일치 |
| S-22b2 | `./tools/image-hygiene-check.sh bidvector/web:local …-web.properties` | 0 | `/srv` 파일 95 · size 76,411,065 / cap 90,000,000 |
| S-22b3 | `./tools/image-hygiene-check.sh bidvector/proxy:local …-proxy.properties` | 0 | 통과 |
| S-22e2 | `./tools/vuln-scan-check.sh bidvector/web:local web …` | 0 | 차단 후보(HIGH·CRITICAL, only-fixed) **0** · 미등재 0 |
| S-26 | `./tools/local-tls-smoke.sh` | 0 | 로컬 패키징 스모크 통과 |
| S-27 | `./tools/prod-env-keys-check.sh` | 0 | 키 18개 등식 |
| S-27b | `./tools/prod-proxy-sites-check.sh --proxy-image bidvector/proxy:local` | 0 | 하위 라우트 4개 등식 |
| S-27c | `./tools/prod-nginx-check.sh --proxy-image bidvector/proxy:local` | 0 | 불변 3표지 · 새 거동 |
| S-27f | `./tools/census/readonly-role-check.sh` | 0 | ok=257 bad=0 |
| S-27d | `./tools/prod-guards-check.sh` | 0 | 통과 |
| S-27e | `./tools/prod-alert-check.sh` | 0 | 통과 |

### 돌리지 않은 `container` 단계와 사유

이 slice 의 in_scope 는 `web/**` 와 `docker/web.Dockerfile` 한 줄이고, 아래 단계가 보는 산출물은
그 집합 **밖**이다(ml-serving·app·proxy 이미지의 내용, compose 의 app·DB 거동, 어댑터 통합).

| 단계 | 무엇 | 왜 돌리지 않았나 |
| --- | --- | --- |
| S-21 · S-22a · S-22b4 · S-22d | ml-serving 이미지와 그 게이트 | 이 slice 가 ml-engine 을 만지지 않는다 |
| S-22b · S-22c · S-22e | app 이미지 위생·거부 스모크·취약점 | app 소스 변경 0(아래 알려진 제한의 등식) |
| S-22e3 | proxy 취약점 | proxy Dockerfile 변경 0(이미지는 S-21c 가 다시 구웠고 위생 게이트는 돌렸다) |
| S-22f | SBOM 보관 | 아티팩트 업로드 단계 — 판정이 아니다 |
| S-23 · S-23b · S-23c · S-25 | compose 기동·컨테이너 스모크·백업 리허설 | app·DB 축이고 web 번들에 닿지 않는다. 끝에서 끝까지의 web 축은 S-26 이 같은 compose 로 잰다 |
| S-24 | 어댑터 ↔ 실 Python 서버 | 이 slice 의 경로 밖 |

**첫 S-26 이 붉었다가 초록이 된 사유**(진단을 남긴다): 이 호스트의 `bidvector/app:local` 이
2026-12-03 자 묵은 이미지였고, 그 판에는 공개 신선도 투영이 없어 무인증 200 축이 401 이었다.
CI 는 같은 job 안에서 그 이미지를 굽는다(S-21b). 굽고 다시 돌려 통과했다 — 위 표의 exit 0 은 그
실행의 것이다.

## 회귀 단언 ↔ 고치기 전 붉음

각 결정의 단언이 **고치기 전 판에서 붉었다**는 것을 같은 자리에서 쟀다. 「변이」는 고친 뒤 그
자리를 앞 판으로 되돌려 다시 잰 것이고, 되돌린 뒤 `git status --porcelain` 이 빈 출력임을 확인했다.

| 결정 | 단언 | 고치기 전 |
| --- | --- | --- |
| D-1 | 원문 게이트: 스타일시트가 들이는 것 == 둘 · 우리 원문의 바깥 출처 == 하나 | **붉음**(들이는 것이 하나 + 바깥 출처 둘) |
| D-1 | 번들 게이트: 출하 CSS 의 바깥 출처 0 | **붉음**(CDN 한 줄이 첫 바이트에 남는다) |
| D-1 | 번들 게이트: 서체 자산 수 == 패키지 선언 수 | **붉음**(번들 0 · 선언 92) |
| D-12 | 출하 CSS 의 레이어 차례 `base < components` | **붉음**(`components` 가 맨 앞) |
| D-12 | 여정: 도장의 테두리 계산값 == 선언값 | **붉음**(계산 0px · 선언 2px) |
| D-15 | 정확한 판 + 자물쇠 무결성 | **붉음**(범위 표기로 바꾸면 사유를 적어 붉는다) |
| D-8 | 여정: 붙는 자리가 있다 · 그 자리에서 겹침 0 · 맨 위가 그 버튼 | **붉음**(붙는 자리 0 — 버튼이 뷰포트 밑에 주차) |
| D-4 | 여정: 펼친 칸이 스크롤 상자의 자손이 아니다 · 화면 가로 안 | **붉음**(자손 · 오른쪽 26~98px 밖) |
| D-6 | 당일 아침 마감을 저녁에: 도장 어조·카운트다운·다음 행동 | **붉음**(`urgent`·「마감됨」·붉은 CTA) |
| D-6 | 머리 요약이 같은 날 지난 마감을 세지 않는다 | **붉음**(달력일로 세어 2건) |
| D-16 | 카운트다운이 상태 라벨을 만들지 않는다(음성 대조) | **붉음**(「마감됨」) |
| D-2 | 취소 카드에 `opacity-*` 가 없다 · 판정 슬롯이 선다 · 상태 표에 부재 어조 0 | **붉음**(셋 다) |
| D-3 | 금액의 축 이름에 `sr-only` 가 없다 · 여정 상자 > 1×1 | **붉음**(상자 1×1px) |
| D-5 | 미판정 축 표제에 `sr-only` 가 없다 · 축이 알약이다 · 여정 상자 > 1×1 | **붉음**(상자 1×1px · 맨 글자) |
| D-10 | 기관 줄에 보조기기 라벨이 선다 | **붉음**(라벨 노드 없음) |
| D-7 | 네 칸의 합 == 표본 · 화면이 센 칸 부재 · 도장이 같은 축 | **붉음**(넷째 칸이 화면의 셈) |
| D-9 | 스타일시트가 **쓰는** 쌍이 두 판에서 기준을 넘는다 | **붉음**(밝은 판 `accent/bad-skin` 4.31 · 어두운 판 `accent/ink` 2.16) |
| D-9 | 현재 자리의 면이 중립·부재와 접히지 않는다 | **붉음**(두 쌍 모두 1.000) |

## 게이트 변이 — 설계 검토의 다섯 행

바꿔치우고 그 행을 막아야 하는 게이트를 돌렸다. 변이 크기는 `git diff --numstat` 이고 전부
**한 줄 교체**(1/1)이며, 한 행만 더하기(1/0)다. 되돌린 뒤 porcelain 빈 출력.

| 행 | 변이 | 잡은 자리 |
| --- | --- | --- |
| 1 ⓐ 다른 패키지의 CSS | 서체 스타일시트 → 다른 패키지의 CSS | 원문 게이트(들이는 집합 등식) · 번들 게이트(자산 0 ≠ 선언 92) |
| 1 ⓑ 서체를 하나 더 | 같은 패키지의 다른 스타일시트를 **더한다** | 원문 게이트(집합이 셋) |
| 2 자산의 종류 | 서체 종류 `woff2` → `woff` | 번들 게이트(받지 않는 자산 92건) |
| 2′ 자산의 원천 | 원천 디렉터리를 같은 패키지의 다른 디렉터리로 | 번들 게이트(원천 밖에서 왔다) |
| 3 ⓐ 수가 조용히 | 하네스의 기대 수 92 → 91 | 하네스 test(기대 모양 고정) |
| 3 ⓑ 선언 수의 출처 | 선언을 읽는 스타일시트를 같은 패키지의 다른 것으로 | 번들 게이트(번들 92 ≠ 선언 1) |
| 4 다시 원격에서 | 앞 판의 CDN 한 줄로 되돌린다 | 원문 게이트 둘 · 번들 게이트(바깥 출처 · 레이어 차례 · 수) |
| 5 판이 조용히 오름 | 정확한 판 → 범위 표기 | 원문 게이트(판 고정) |

D-9 의 단언도 같은 축으로 섰다: 전경·배경 토큰을 **스타일시트에서 읽으므로**, 앞 판의 토큰으로
되돌리는 변이가 그 자리에서 붉는다(위 표의 「고치기 전」이 그 측정이다).

## 캡처

`_workspace/m18-18r/captures/{before,after}/` — 같은 스텁·같은 뷰포트(390×844, DPR 2)·같은 차례로
두 판을 찍었다. `before` 는 이 slice 의 base 를 그대로 빌드한 트리다.

| 파일 | 달라지는 자리 |
| --- | --- |
| `01-home.png` | 마감 도장의 테두리·여백 · 금액의 축 이름 · 미판정 축의 표제와 알약 · 취소 카드(불투명도 → 면, 판정 슬롯) · 마감 없는 공고의 한 줄 · 머리 요약의 「오늘 마감」 |
| `02-start.png` | 시작하기 띠의 여백 · 진행률 채움의 색 |
| `03-worksheet.png` | 카운트다운 카드의 테두리·여백·글자색 · 고정 넘김 버튼의 자리 |
| `04-results.png` | 성적표 네 칸과 절 머리의 표본 · 낙찰 도장의 건수 |
