# M17 / 17m-pulse-cadence — commands

착수 base `e5f569993caef3ee0c6f561049393515c9530d7f` · 마지막 산출물 커밋
`cdb6d7af03ca1fef88d9712793197fcc645b737d`. 그 뒤에 **main 을 한 번 병합했으므로**(verifier 직전 ·
#257 포함) 복원 원천과 rollback 실측 자리는 그 병합 커밋이다 — SHA 는 `rollback.md` 가 적는다.

## acceptance — 계약의 명령 그대로

| 명령 | exit |
| --- | --- |
| `./tools/pulse-workflow-check.sh` | 0 |
| `./tools/pulse-check-guard.sh` | 0 |
| `./tools/prod-guards-check.sh` (**전경** — 배경·`nohup` 은 HUP 가드를 뒤집어 거짓 BAD 를 낸다) | 0 |
| `python3 tools/duplication-ratchet.py` | 0 |
| `./tools/one-command-check.sh` (job `check` · 빌드 래퍼로) | 아래 |

**수를 여기 적지 않는다** — 변이 대조 건수·가드 경우 수·통과 수는 각 스크립트의 **끝 줄**이 센다.

**전건은 마지막 걸음 W-13(여정 e2e)에서 섰다.** 그 앞(Kotlin `check` · `qualityBaseline` · 중복 래칫 ·
Python S-1~S-12 · web W-1~W-12)은 전부 지났고 로그에 `BAD`·`FAIL` 줄 0 이다. 선 사유는 포트 점유
(`127.0.0.1:4174`)이고 **다른 레인의 여정 실행**이다 — 여정 하네스는 호스트에 하나이며 이 slice 의
변경 가운데 web 축을 읽는 것은 없다. W-13 만 같은 HEAD·같은 명령으로 따로 돌려 **exit 0** 이다
(통과·flaky·건너뜀·spec 수는 그 명령의 끝 줄이 센다). **재실행이 앞의 섬을 덮지 않는다.** 그 묶음
스크립트 자신의 종료 코드는 **잡지 못했다** — 배경으로 분리해 띄워 `$?` 를 받을 자리가 없었고, 걸음별
판정은 로그의 걸음 표지로 섰다. **head 의 정본은 CI 와 verifier** 다.

## 닿는 CI job — 열거가 아니라 **돌려서** 판정했다

계약의 acceptance 밖에서 더 돌린 셋이 **전부 exit 0** 이다: `workflow-step-refs-check.sh` ·
`workflow-action-pins-check.sh` · `workflow-action-pins-parity.py`(인자는 `.github/workflows`).

- `container` job 은 **붉다** — `S-22d`·`S-22e`(이미지 취약점)가 2026-12-09 에 공개된 **베이스 이미지
  CVE** 로 선다. 이 slice 의 in_scope 밖이고 별 slice 가 main 에서 닫는다. 그 job 안에 이 slice 의
  acceptance 하나(`prod-guards-check.sh`)가 살지만 그 걸음 자체는 초록이다.
- runbook 의 **등재된 줄 집합**(`config/quality/runbook-*-lines.txt`)은 움직이지 않았다 — 편집이 산문과
  표 한 행이고 운영 스크립트 줄을 더하지 않는다. `config/quality/` 는 in_scope 였지만 비었다.
- `milestone-17.md` 를 **입력으로 읽는 게이트는 없다**(`tools/`·`config/quality/`·`build-logic/src/`·
  Kotlin·web 전수 — 나오는 것은 산문 인용뿐이다). 그래서 보장의 수와 문면을 묶는 등식도 없다.

## 변이 음성 대조

상설 대조 둘을 더했다(시 칸 `*/6` · `*/2`). **계약의 우회 표 6 행이 요점**이다 — 상한의 수를 도로
올리면 그 둘이 초록이 되어 게이트가 「변이본이 초록이다」 둘로 붉는다. 리터럴 등식으로 두지 않은
까닭은 더 촘촘한 판은 받아야 하기 때문이다(받는 집합은 「간격 ≤ 상한」 하나로 닫힌다).

**셈의 입력도 잰다**: 나누는 수가 1 미만이거나 보장이 그 수로 나누어떨어지지 않으면 **판정 불가
(종료 2)** 로 선다. 그 둘은 「어긋남」이 아니라 「재지 못한 것」이고, `pulse-workflow-check.sh` 는
종료 2 를 `_die "구조 판정이 서지 않았다"` 로 **따로** 말한다(어긋남으로 뭉개지 않는다).

**변이가 실제로 들어갔는지** 보는 장치(치환이 아무것도 바꾸지 않으면 그 대조를 실패로 돌린다)는 변이
함수에 이미 있었다 — 세우지 않고 **양성 대조로 확인했다**(옛 리터럴을 찾는 `sed` 를 심으면 「앵커가
어긋났다」로 붉는다). 일회 실측은 버릴 clone 에서 돌렸다: `sed` → `git diff --numstat` 으로 줄이 실제로
바뀐 것을 본 뒤 → 게이트. **기대는 전부 「붉음」이고 전부 붉었다**(종료 코드 표는 구현 보고에 있다).

## 그 밖의 규율

- **clean-tree**: `git status --porcelain -- <in_scope 경로 개별 인자>` 빈 출력. 양성 대조 1 회 — 줄
  하나를 더하면 ` M` 이 서고 `truncate -s -1`(비파괴 절삭)로 다시 빈 출력. `git checkout --` 미사용.
- **누출 게이트**: 참조형 `grep -rniE -f config/quality/leak-patterns.txt` 로 evidence·`milestone-17.md`
  매치 **0**. 저장소 변수의 **값**은 어디서도 읽지 않았다.
- **크기 게이트를 넘었다** — evidence 합계가 산출물보다 크다. 부푼 자리는 **이 slice 의 계약**(게이트를
  고치는 slice 라 설계 검토가 든다)이고, 명령 장부와 rollback 은 핵심 결과 한 줄씩으로 줄였다.

## 알려진 제한

1. **고쳐졌는지는 머지 뒤에만 잴 수 있다** — 예약은 기본 브랜치의 파일에서만 선다(계약 D-5).
2. **게이트는 예약의 꼴만 본다.** 「실제로 떴는가」를 상시로 재는 겹은 `OPEN-17M-WATCHER-MUTUAL-PULSE`
   로 남는다(계약 D-6 ⓓ).
3. **분 칸은 고정된 수 하나**이고 통지는 하루 스물네 통까지 늘 수 있다 — 둘 다 받지 않은 것으로
   계약에 서 있다(D-5 · D-6 ⓐ).
4. **머지된 slice 의 evidence(`reports/evidence/m17/17m/`)는 고치지 않았다** — 그 판의 결정 기록이고
   계약이 out_of_scope 로 못 박았다. `milestone-17.md` 는 **이 slice 가 고쳤다**(계약 D-9).
5. **보장의 시간과 문서의 문면을 묶는 등식은 없다** — 앞 slice 가 열어 둔 자리다. 나누어떨어짐 단언이
   그 창을 좁혔을 뿐 닫지는 못한다(보장과 나누는 수를 같은 배로 키우는 판은 지난다).
