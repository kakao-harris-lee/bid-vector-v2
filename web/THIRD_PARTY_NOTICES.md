# 서드파티 고지 — web 출하물

출하 번들에 **자산으로 실리는** 서드파티 산출물의 고지다. 실행 코드 의존(React · react-router ·
TanStack Query · openapi-fetch)은 자기 라이선스가 설치본에 함께 오고 번들에 고지 의무를 지우지
않으므로 여기 적지 않는다 — 이 문서가 받는 것은 **우리가 바이트를 그대로 재배포하는 것**이다.

라이선스 **원문**은 web 이미지에도 함께 싣는다(`docker/web.Dockerfile` 의 복사 한 줄 —
`/usr/share/licenses/<패키지>/`). 번들러의 압축이 스타일시트 머리의 고지 주석을 걷으므로 출하
CSS 에는 원문이 남지 않는다.

## Pretendard

| | |
|---|---|
| 이름 | `pretendard` (npm) |
| 판 | 1.3.9 — 정확한 판으로 고정하고 자물쇠 파일의 무결성 해시가 핀이다 |
| 라이선스 | SIL Open Font License, Version 1.1 (OFL-1.1) |
| 저작자 | Kil Hyung-jin, with Reserved Font Name Pretendard |
| 출처 | https://github.com/orioncactus/pretendard |
| 원문 자리 | 설치본의 `dist/LICENSE.txt` · web 이미지의 `/usr/share/licenses/pretendard/LICENSE.txt` |
| 싣는 것 | 가변 서체의 동적 부분집합 — 스타일시트 하나와 그것이 선언한 `woff2` 파일들 |

OFL-1.1 이 요구하는 것 가운데 이 저장소가 지키는 자리:

- **라이선스를 함께 배포한다** — 위 「원문 자리」.
- **예약된 서체 이름을 바꾸지 않는다** — 부분집합을 **다시 굽지 않고** 배포본의 파일을 그대로
  싣는다(패키지가 주는 바이트와 CDN 이 주던 바이트가 같다는 것을 착수 실측이 확인했다).
- **판매하지 않는다** — 서체는 화면의 자산이고 그 자체를 상품으로 내지 않는다.
