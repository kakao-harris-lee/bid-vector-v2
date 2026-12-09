# M18 / 18R-2 — 게이트·토큰·단언·주석이 사실을 말하게 한다 · commands

**출력 전문을 싣지 않는다** — 명령과 종료 코드, 그리고 그 명령이 낸 **핵심 결과 한 줄**이다.
`file:line` 좌표를 쓰지 않는다(이 slice 가 편집하는 파일이다 — 인용문과 절 제목으로 가리킨다).

실측은 **마지막 산출물 커밋**에서 돌았다. 그 SHA 는 `rollback.md` 가 명령 출력으로 든다.

## 라운드 둘이다 — 무엇을 다시 쟀는가

계약 갱신 ②(D-13 · acceptance 에 누출 게이트)를 받아 둘째 라운드를 돌았다. 그 사이 이 브랜치에
**18R-1 의 누출 게이트 수정이 병합**되었다(그 레인이 자기 evidence 한 줄을 고쳤다 — evidence 두
파일뿐) 그리고 **복원 원천(base)이 18R-1 의 새 head 로 갱신**되었다.

둘째 라운드가 바꾼 것은 `web/e2e/journey/` 의 세 파일뿐이다:

```
$ git diff --name-only <앞 라운드 실측 커밋> <새 마지막 산출물 커밋> -- web/
web/e2e/journey/contrast.spec.ts
web/e2e/journey/contrastMeasure.ts
web/e2e/journey/screens.ts
```

그래서 `web` job 의 명령을 **입력이 바뀐 것**과 **앞 라운드 결과를 가리는 것**으로 가른다.

| 다시 돌린 명령 | 사유(입력이 바뀌었다) |
| --- | --- |
| `npm run lint` | `.` 를 훑는다 — e2e 를 담는다 |
| `npm run typecheck` | e2e 프로그램이 그 셋을 담는다 |
| `npm run test` | 화면 표를 **AST 로 읽는** 짝 test 가 수집에 있다 |
| `npm run gate:tests` | 수집과 등록부를 다시 본다 |
| `./gradlew --no-daemon :app:bootJar` | 여정의 입력 — `app/**` 는 안 바뀌었지만 다시 돌렸다 |
| `npm run test:e2e:journey` | 바뀐 것이 이 레인의 spec 이다 |

| 가린 명령 | 그 명령의 입력이 바뀌지 않았다 |
| --- | --- |
| `npm ci` | `web/package.json` · `web/package-lock.json` 위 diff 밖 |
| `npm run api:types:check` | `openapi/**` · 생성 타입 위 diff 밖 |
| `npm run gate:src-tree` | `web/src/**` · tsconfig 위 diff 밖 |
| `npm run build` | `web/src/**` · `index.html` · `vite.config.ts` 위 diff 밖 |
| `npm run gate:boundary-canary` | 같음(그 빌드의 산출물을 읽는다) |
| `npm run test:e2e` | 스모크 설정이 `testIgnore: ['journey/**']` 로 여정을 **빼므로** 바뀐 셋이 그 수집에 없다 |

## 둘째 라운드의 결과

| 명령 | exit | 핵심 결과 |
| --- | --- | --- |
| `npm run lint` | 0 | 경고 0 |
| `npm run typecheck` | 0 | — |
| `npm run test` | 0 | 파일 **83** · test **2,475**(첫 라운드와 같은 수 — 바뀐 셋이 여정 레인의 spec 이고, 화면 표를 읽는 짝 test 의 수는 그대로다) |
| `npm run gate:tests` | 0 | 등록부 기준 전부 · skipped/todo 0 |
| `./gradlew --no-daemon :app:bootJar` | 0 | 래퍼 + 호스트 점검 셋 뒤 |
| `npm run test:e2e:journey` | 0 | **44 통과** · flaky 0 · 건너뜀 0 · 중단 0 · spec 13/13(등록부와 같다) |
| **`./gradlew --no-daemon leakPatternGate`** | **0** | **baseline 밖 새 매치 0 · 낡은 baseline 항목 0** — 물려받았던 빨강이 18R-1 의 수정 병합으로 닫혔다 |

## `web` job — 첫 라운드에 전부 돌았다

| 단계 | 명령 | exit | 핵심 결과 |
| --- | --- | --- | --- |
| W-1 | `npm ci` | 0 | 잠금 파일 밖 해석 0 |
| W-2 | `npm run lint` | 0 | 경고 0(`--max-warnings 0`) |
| W-3 | `npm run typecheck` | 0 | 두 프로그램(화면 · e2e) 모두 |
| W-4 | `npm run gate:src-tree` | 0 | 컴파일 경계 전제 성립 · 경계 플러그인이 두 자리에 등재됨 |
| W-5 | `npm run api:types:check` | 0 | 생성 타입이 OpenAPI 와 **바이트까지 같다**(250,700 B) |
| W-6 | `npm run test` | 0 | (아래 「최종 재실측」) |
| W-7 | `npm run gate:tests` | 0 | 등록부 기준 전부 통과 · skipped/todo 0 |
| W-8 | `npm run build` | 0 | 출하물 `{assets, index.html, third-party-notices.txt}` |
| W-9 | `npm run gate:boundary-canary` | 0 | 메인·워커 두 그래프에서 경계가 **활성** |
| W-10 | `npx playwright install chromium` | — | 이 장비에 이미 있다(CI 전용 단계) |
| W-11 | `npm run test:e2e` | 0 | **39 통과** · flaky 0 · 건너뜀 0 · spec 4/4(등록부와 같다) |
| W-12 | `./gradlew --no-daemon :app:bootJar` | 0 | 빌드 래퍼로 · 호스트 점검 셋을 **별도 호출로 먼저** |
| W-13 | `npm run test:e2e:journey` | 0 | **44 통과** · flaky 0 · 건너뜀 0 · 중단 0 · spec 13/13(등록부와 같다) |

호스트 점검(래퍼 앞, 별도 호출): Gradle 프로세스 0 · available 14.6GB(≥6) · Swap free 6.8GB(≥2) ·
RSS 상위에 다른 프로젝트의 상주 python 둘(빌드가 아니다).

## 회귀 단언 ↔ 고치기 전 붉음

| 결정 | 단언 | 고치기 전 |
| --- | --- | --- |
| D-4′ | 여정의 「뿌리 글자 크기를 키우면 글자가 함께 커진다」 | 착수 트리에서 **99 / 299** 가 뿌리를 따르지 않았다(고정된 크기별 계수가 px 리터럴 목록과 **정확히 일치**). 고친 뒤 **0 / 299** |
| D-3′ⓑ | 여정의 「보이는 글자 전수가 두 판에서 기준을 넘는다」 | **첫 실행이 진짜를 찾았다** — 설정 화면의 비활성 버튼이 3.31:1(`#8c8b88`/`#fdfbf9` · 14px). 기준 자신이 그 예외를 들므로 모집단에서 빼고 **빠진 수를 센다**(아래 변이 표) |
| D-1 | 터치 하한의 실패 문면 | 앞 판은 36 으로 재고 **44 라 보고**했다(인용: `터치 타깃의 변이 ${MIN_TOUCH_PX}px 에 못 미친다`) |
| D-2 | 타일 폭 | 앞 판 하한은 상수 `60` 이고 그 위의 주석은 **130px 의 근거**를 말했다 |
| D-6 | 사이드바 차례 | 앞 판 단언은 구현과 **같은 식**이었다(둘이 함께 틀린다) |
| D-7 | 읽기 전용 칸의 알림 배선 | 앞 판에는 그 배선을 재는 자리가 **없었다**(지워도 전건 초록) |
| D-12′ | 출하물의 고지 | 앞 판 출하물에 고지가 **없었다**(JS·CSS 의 고지 주석 0건) |

## 「같다」의 증인 (D-11) — 결정 묶음마다

기준은 **착수 커밋에서 새로 빌드한 사본**을 두 번 측정한 것이다(앞에서 관찰된 값 집합).
축 둘: 계산값 조인(자리 키로 `{크기·행간·색·배경·굵기·상자}`) · 화면 해시(두 판 × 여섯 화면).

| 묶음 | 해시 | 노드 조인 |
| --- | --- | --- |
| 양성 대조(같은 트리 두 번) | 12 / 12 같다 | 610 행 · 차이 0 |
| D-3(대비 게이트 · 그림자) | 12 / 12 | 610 · 0 |
| D-4′(글자 크기) | 12 / 12 | 610 · 0 |
| D-5′(어조 이름) | 12 / 12 | 610 · 0 |
| D-6(한 자리 불변식) | 12 / 12 | 610 · 0 |
| D-7 · D-8 | 12 / 12 | 610 · 0 |
| D-9(작은 결함) | 12 / 12 | 610 · 0 |
| D-12′(고지) | 12 / 12 | 610 · 0 |

**해시가 갈려 멈춘 자리 둘**(둘 다 사유를 찾아 고쳤다):

1. 그림자를 `color-mix(… 3%, transparent)` 로 옮기자 **열둘이 전부** 갈렸다. 출하되던 값은 축약기가
   접은 8비트 알파(`#1c1a1708` = 0.0314)였고 `3%` 는 정확히 0.03 이다. 출하되던 바이트를 들었다.
2. 그 토큰을 `@theme` 에 두자 생성기가 **쓰이지 않는 테마 변수로 보고 걷어** 계산값이 `none` 이
   됐다(그림자가 통째로 죽었다). 저작 CSS 의 `:root` 로 옮겼다.

**알려진 제한**: 워크시트 밝은 판 한 칸이 바뀌지 않은 트리에서도 두 값 사이를 오간다(서체 전수를
강제로 적재해도 남았다). 그 칸의 증인은 계산값 조인이고, 해시는 **앞에서 관찰된 값 집합**과 견준다.

## 게이트 변이 — 바꿔치우기

### 대비 게이트 첫째 층(스타일시트) — 통제군 81 통과

| 변이 | 결과 |
| --- | --- |
| ⓞ 변이 없음(통제군) | 81 통과 |
| ① 새 스타일시트를 만들어 색을 둔다 | **3 실패**(모집단 == 진입 모듈이 들이는 집합) |
| ② 표에 없는 색 규칙을 더한다 | **1 실패**(설명되지 않은 선언 0) |
| ③ 테두리의 축 선언을 지운다 | **1 실패**(분류 없는 테두리는 붉는다 — D-3a) |
| ④ 리터럴로 되돌린다 | **3 실패**(색이 토큰에서 온다) |
| ⑤ 토큰 하나를 지운다 | **7 실패**(유도가 던진다) |
| ⑥ 쌍을 **다른 토큰으로** 되돌린다 | **1 실패**(규칙이 그 색을 **쓰는가**를 본다) |
| ⑦ 반투명한 면의 뒷면 선언을 지운다 | **3 실패**(모르는 것을 통과로 세지 않는다) |
| ⑧ 눈금을 `@theme static` → `@theme` 로 | 빌드 exit 0 인데 **눈금 토큰이 출하되지 않고 그 규칙이 사라진다** — 게이트가 아니라 `static` 이 막는 자리다(알려진 제한 8) |

### 비활성 예외(D-13) — 변이 둘 + 죽은 변이 하나

통제군은 「변이 없음」의 대비 spec 단독 실행이다.

| 변이 | 결과 |
| --- | --- |
| ⓞ 변이 없음(통제군) | **5 통과** |
| ① 설정 화면의 **살아 있는** 컨트롤 하나를 비활성으로 바꿔치운다 | 그 화면의 **등식이 붉는다**(선언 1 ↔ 센 2) |
| ② 예외를 그 속성(`aria-disabled`)까지 **다시 넓힌다** | **붉는다** — 「그 속성만 단 컨트롤이 모집단에서 빠졌다 — 속성 하나로 게이트가 열린다」 |

**죽은 변이 하나를 기록으로 남긴다.** 첫 판의 ① 은 알림 화면의 버튼을 늘 비활성으로 바꿨는데
**조용히 초록**이었다. 결함이 아니라 **표적이 그려지지 않았다** — 대비 spec 을 단독으로 돌리면
앞선 여정이 세우는 알림 행이 없다(그 레인의 spec 들은 상태를 공유한다). 표적을 그 실행에서
반드시 그려지는 자리(설정 화면)로 옮겨 다시 쟀다. 변이가 초록이면 **먼저 표적이 있었는지**
의심한다.

### 대비 게이트 둘째 층(여정) — 같은 spec 안의 대조 셋

| 대조 | 결과 |
| --- | --- |
| 떨어뜨린 쌍을 심는다(살아 있는 자리) | 통과 — 심은 자리만 붉고 그 밖은 조용하다 |
| 불투명도 사슬을 심는다 | 통과 — 첫째 층이 볼 수 없는 축이다 |
| 비활성 컨트롤의 양성·음성 한 쌍 | 통과 — 같은 색·같은 글자가 비활성이면 **빠지고**(빠진 수가 는다) 살아 있으면 **걸린다** |

### 고지 게이트(D-12′)

| 변이 | 결과 |
| --- | --- |
| ① 고지 플러그인을 걷는다 | 빌드 실패 — 「출하물에 서드파티 고지가 없다」 |
| ② 파일 이름을 바꾼다 | 짝 test 실패(이름이 한 자리임을 그 단언이 든다) |
| ③ 절 하나를 뺀다 | 빌드 실패 — 「빠진 절이 있다(번들이 싣는 패키지 10)」 |
| ④ 원문을 비운다 | 빌드 실패 — 「라이선스 원문이 비어 있다」 |
| ⑤ 다른 이름의 글 파일을 낸다 | 빌드 실패 — 「받지 않는 자산」(허용이 **종류가 아니라 이름**이다) |

### 터치·배치 게이트(D-1 · D-2) — 여정 레인

통제군은 「변이 없음」의 전건 실행이다(통과 44 · flaky 0).

| 변이 | 결과 |
| --- | --- |
| D-1 ① 열거에서 「전체」 칩을 뺀다 | **붉는다** — 실패 문면이 적용된 하한을 말한다: 「전수 하한 44px · **열거된 6 자리는 36px** · 보이는 전수 12」 |
| D-1 ② 열거를 통째로 비운다 | **붉는다**(「열거된 **0** 자리는 36px」) — 열거를 비우면 게이트가 **엄해진다**. 열거는 느슨하게 하는 쪽으로만 작동하고, 그 자리가 실제로 맞았는가는 비공허 단언이 든다 |
| D-2 ① 칸 하나를 좁힌다 | **붉는다** — 「타일이 **제 몫(81px)** 보다 좁다」(상수 60 이 아니라 유도한 수) |
| D-2 ② 라벨을 쪼갠다 | **붉는다** — 「타일의 글자가 쪼개졌다」(둘째 축) |

D-1 의 비공허 단언은 **지금 트리에서 전수 단언에 가려 있다** — 칩이 하한을 넘게 커지는 날
열거가 낡았음을 그 단언이 말하고, 그 날까지는 전수가 먼저 붉는다.

## `container` job — 이 slice 가 **닿는 명령**을 돌았다

| 단계 | 명령 | exit | 핵심 결과 |
| --- | --- | --- | --- |
| S-20z | `./tools/workflow-step-refs-check.sh .github/workflows` | 0 | 매달린 `steps.<id>` 참조 0 |
| S-20z2 | `./tools/workflow-action-pins-check.sh .github/workflows` | 0 | `uses` 25 건 전부 핀 · 기대 파일과 집합 등식 |
| S-20z3 | `./tools/pulse-workflow-check.sh` | 0 | 구조·임계 등식 · 변이 음성 대조 28 전부 붉음 |
| S-20z4 | `./tools/pulse-check-guard.sh` | 0 | 경우 44 전부 (종료 코드, 사유) 등식 |
| S-21a | `./gradlew --no-daemon :app:bootJar` | 0 | `web` job 의 W-12 와 같은 명령(한 번) |
| S-21c | `./tools/local-tls-build.sh` | 0 | `bidvector/web:local` · `bidvector/proxy:local` 두 이미지 |
| S-22b2 | `./tools/image-hygiene-check.sh bidvector/web:local …-web.properties` | 0 | base-layer 접두 일치 · 76,424,114 B / 상한 90,000,000 B |
| S-22b3 | `./tools/image-hygiene-check.sh bidvector/proxy:local …-proxy.properties` | 0 | 같음 · 72,815,446 B / 상한 80,000,000 B |

**이미지 안의 고지 실측**: `docker run --rm --entrypoint sh bidvector/web:local -c 'ls -l
/usr/share/nginx/html/… || find / -name third-party-notices.txt …'` → `/srv/third-party-notices.txt`.
Dockerfile 에 줄을 더하지 않았다 — 이미 있는 `COPY --from=builder /src/web/dist /srv` 가 싣는다
(걷어낸 서체 라이선스 COPY 줄 자리에는 그 사실을 적은 주석이 있다).

### CI 에 넘겼다 — 이 slice 의 diff 가 닿지 않는 단계

| 단계 | 넘긴 사유 |
| --- | --- |
| S-21 · S-22a (ml-serving 이미지·위생) | `docker/ml-serving.Dockerfile` · `ml-engine/**` 변경 0. 이미지 빌드가 네트워크 pip 설치를 든다 |
| S-21b · S-22b (앱 이미지·위생) | `docker/app.Dockerfile` · `app/**` 변경 0 |
| S-22b4 (pip↔lock 등식) | 같은 사유(ml-serving 이미지가 입력) |
| S-22c (앱 이미지 거부 스모크) | 앱 이미지가 입력 · 운반 이름공간 거부는 `app/**` 의 명제 |
| trivy 설치·스캔 | 이미지 둘(ml-serving·앱)이 입력 |
| compose 스모크 | 이 job 의 뒷단 — 실제 DB·자격 값을 세우는 자리이고 이 slice 의 명제가 아니다 |

`check`(Kotlin) · `ml-engine` · `mutation` job 은 **이 slice 의 acceptance 가 아니다**
(`web/**` · `docker/web.Dockerfile` 밖을 만지지 않았다 — 「산출물 ↔ in_scope」 참조).

## 첫 라운드의 재실측 — 그 라운드의 마지막 산출물 커밋에서

`web` job 의 명령 아홉을 그 HEAD 에서 **한 번 더** 돌렸다. 둘째 라운드가 다시 돌린 것과 가린
것은 맨 앞의 두 표가 든다.

| 명령 | exit | 핵심 결과 |
| --- | --- | --- |
| `npm run lint` | 0 | 경고 0 |
| `npm run typecheck` | 0 | — |
| `npm run gate:src-tree` | 0 | — |
| `npm run api:types:check` | 0 | 바이트 등식 |
| `npm run test` | 0 | **파일 83 · test 2,475 전부 통과** |
| `npm run gate:tests` | 0 | 등록부 기준 전부 · skipped/todo 0 · failed 0 |
| `npm run build` | 0 | — |
| `npm run gate:boundary-canary` | 0 | — |
| `npm run test:e2e` | 0 | **39 통과** · spec 4/4 |

`npm run test:e2e:journey` 는 **그 커밋의 트리에서** 돌았다(통과 44 · flaky 0 · spec 13/13).

## clean-tree 게이트 — 양성 대조와 함께

```
$ git status --porcelain -- <in_scope 경로들 · 개별 인자>
(빈 출력)
$ printf '\n' >> web/index.html        # 양성 대조 — 1바이트
$ git status --porcelain -- <같은 경로들>
 M web/index.html
$ truncate -s 1029 web/index.html      # 비파괴 절삭(checkout -- 금지)
$ git status --porcelain -- <같은 경로들>
(빈 출력)
```

술어가 말을 할 수 있음을 한 번 보였고, 되돌림은 절삭이다(`git checkout --` 는 미커밋 산출물을
함께 지운다).

## 이 문서의 제목이 다른 job 의 게이트를 붉힐 수 있었다

evidence 의 제목 줄에 slice 의 kebab 이름을 적으면 그 이름이 **비밀값 스캔 어휘 하나를 담는다**
(그 어휘를 여기 축어로 적지 않는다 — 참조형으로 `config/quality/leak-patterns.txt`). 그 게이트는
`reports/evidence/` 를 훑고 **baseline 밖의 새 매치를 실패시키며**, `scope.md` 만 파일 이름으로
제외한다. 그러니 이 문서들의 제목에 그 이름을 적으면 Kotlin `check` job 이 붉어지고, 고치는
길은 **범위 밖 파일**(`config/quality/leak-pattern-baseline.txt`)을 편집하는 것이 된다.

범위를 넓히지 않고 **제목을 한국어 slice 제목으로** 적었다. 재스캔 매치 **0**:

```
$ grep -rniE -f config/quality/leak-patterns.txt reports/evidence/m18/18r2/{commands,checklist,rollback}.md
(매치 0)
```

## 사실 하나 — 커밋 제목의 수

`D-9` 커밋의 제목이 「LOW 아홉」이라 적혀 있는데, 그 본문이 처분한 것은 **여덟**이고 넘긴 것이
둘이다(본문의 열거가 정본). 이력을 되쓰지 않고 여기에 사실로 적는다.
