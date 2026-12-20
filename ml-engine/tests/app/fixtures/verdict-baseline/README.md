# 앞 판 판정값의 고정본 (M16/16F-1 D-8)

이 디렉터리는 **스냅숏 여럿을 받기 전의 채점 코드**가 고정 fixture 스냅숏 하나로 낸 판정 JSON 과
그 판정을 만든 **정책 입력 두 벌**을 바이트로 고정한다. 16F-1 이 판정 JSON 의 형식을 바꾸므로
(형식 version 을 올리고 닻이 목록이 된다) 전문 바이트 등식은 성립하지 않는다 — 대신
**형식 version 과 닻 자리를 뺀 canonical 바이트**가 같은지를 test 가 잰다.

## 만든 자리

| 항목 | 값 |
| --- | --- |
| 코드 커밋 | `2c901299c2c5db4fa06bbdff9345e1a5bbbd7393` (16F-1 의 착수 base) |
| 돌린 곳 | 저장소 밖 버릴 clone 의 `ml-engine/` |
| 입력 스냅숏 | `tests/evaluation/fixtures/backtest-snapshot/`(이 저장소에 커밋된 합성 fixture) |
| 호출 | `run_backtest_job(snapshot_uri=<위 디렉터리의 file:// URI>, backtest_policy_path=backtest-policy.yaml, inference_policy_path=inference-policy.yaml)` |

## 입력과 산출의 sha256

| 파일 | sha256 |
| --- | --- |
| `verdict.json`(산출, 31,111 바이트) | `029ae37fe48b27cd8e759d40f32515fe8d6b63cf37397b955cfaf8bf53aeb62b` |
| `backtest-policy.yaml` | `c33dcefcada23968cd0efb98e63942ffda3b929a97ed59636f054311f2738e59` |
| `inference-policy.yaml` | `1d8a8cf6d5fbfa495e9503c003029dd29f05fd3b63f924ac5e58dfe35ada3b96` |
| 스냅숏 `manifest.json` | `ca8d9c9a88129bfa995d707d0596b5935af4795a9b0913b007dec9f190c7899e` |
| 스냅숏 `rows.jsonl` | `1c3817a4046c1585e638da1d2d28c938b8d2c1d96e23f649c164dc189a5661ad` |
| 스냅숏 `sample-list.tsv` | `21c27bbcf3930fc13a8f606e2dc4923f61df1b2f52047b88877c7d11cff88c8d` |

세 판(`MAIN` · `EXCLUDE_WIDE_RESERVE_RANGE` · `EXCLUDE_ESTIMATED_LOCAL_GOVERNMENT`)이
**전부 판정**이다(`stopped` 없음) — 멈춘 판만 담긴 고정본이면 판정값 등식이 공허하다.

## 정책을 **사본으로** 고정한 사유

판정 입력을 출하 파일(`ml-engine/policy/`)에서 매번 파생시키면, 출하 정책이 바뀌는 날
이 등식이 「판정의 뜻이 바뀌었다」가 아니라 「입력이 바뀌었다」로 붉는다 — 그 신호는
읽히지 않는다. 그래서 앞 판이 실제로 읽은 바이트를 그대로 여기 고정한다.

`backtest-policy.yaml` 은 출하 `strategy-backtest-v2.yaml` 에 **기존 job test 의 허용 완화
축**(표본 크기·계산량 축)을 적용한 파생 판이다 — 판정식 축은 출하값 그대로다. 그 파생을
test 가 돌 때마다 다시 짓지 않고 결과를 고정했다. 수는 적지 않는다: 완화 축의 수와 출하
파일에서 **실제로 달라진 줄**의 수는 같지 않고(완화 값이 출하값과 같은 축이 있다), 손으로
적은 수는 다음 사람이 그대로 믿는다.

**다른 게이트가 이 사본을 금지하는지 실측했다**: 출하 정책 파일을 읽는 자리는 운영 가드
검사 둘(`tools/prod-guards-check.sh` · `tools/prod-sample-gauge.sh`)이고, 둘 다 경로가
`ml-engine/policy/<version>.yaml` 로 고정이라 `tests/` 아래 사본을 보지 않는다. ml-engine 쪽
게이트 가운데 YAML 을 훑는 것은 없다(정책 로더 test 둘은 `tmp_path` 에 자기 입력을 짓는다).

## 갱신 규칙

이 고정본은 **그 입력(위 스냅숏과 위 정책 두 벌)에서의 판정값**이다. 갱신해야 하는 경우는 둘뿐이다.

1. **판정의 뜻이 바뀐다** — 산식·제외 규칙·창 규칙·직렬화되는 값이 달라지는 slice. 그때는
   견줄 「앞 판 코드」가 이미 없으므로, 새 코드의 산출을 그대로 고정본으로 올리고 **무엇이 왜
   달라졌는지**를 이 문서의 표 아래에 한 줄로 등재한다(바꾼 커밋 SHA 와 함께).
2. **정책 파일의 꼴이 바뀌어 로더가 이 사본을 거부한다** — 그때는 사본을 새 꼴로 옮기고,
   옮긴 사본으로 다시 낸 판정 JSON 을 같은 자리에 올린다. 같은 등재를 남긴다.

형식 version 을 올리는 변경(닻 자리의 꼴이 바뀌는 변경)은 **갱신 대상이 아니다** — 그 두 축은
비교에서 빠지고, 빼는 함수가 뺀 자리의 수를 스스로 단언한다.

### 갱신 이력

(없음 — 생기면 여기에 한 줄씩 등재한다)
