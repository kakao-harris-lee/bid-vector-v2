# shellcheck shell=bash
# 정책 properties 한 키를 읽고 kind별 형태를 검증한다. 호출자가 POLICY_FILE을 정한다.
_policy_value() { # <키> [text|numeric|list|pathlist|enum-list|bool|sha256|version|ident] [enum 허용값]
  local key="$1"
  local kind="${2:-text}"
  local allowed="${3:-}"
  local matches raw
  matches="$(awk -v k="${key}=" 'index($0, k) == 1 { n++ } END { print n+0 }' "$POLICY_FILE")"
  if [ "$matches" -eq 0 ]; then
    echo "정책 키 ${key} 를 ${POLICY_FILE} 에서 읽지 못했다" >&2
    exit 2
  fi
  if [ "$matches" -gt 1 ]; then
    echo "정책 키 ${key} 가 ${POLICY_FILE} 에 ${matches}번 선언됐다(정책 오류 — 중복 키는 앞 값을 조용히 무효화한다)" >&2
    exit 2
  fi
  raw="$(awk -v k="${key}=" 'index($0, k) == 1 { print substr($0, length(k) + 1) }' "$POLICY_FILE" | tr -d '\r')"
  if [ -z "$raw" ]; then
    echo "정책 키 ${key} 의 값이 비어 있다(정책 오류 — 값 없는 키는 정책 오류다)" >&2
    exit 2
  fi

  case "$kind" in
    numeric)
      if ! [[ "$raw" =~ ^[0-9]+$ ]]; then
        echo "정책 키 ${key} 의 값이 숫자가 아니다: '${raw}'" >&2
        exit 2
      fi
      ;;
    bool)
      if [ "$raw" != "true" ] && [ "$raw" != "false" ]; then
        echo "정책 키 ${key} 의 값이 true/false 가 아니다: '${raw}'(참/거짓을 지어내지 않는다)" >&2
        exit 2
      fi
      ;;
    sha256)
      if ! [[ "$raw" =~ ^[0-9a-f]{64}$ ]]; then
        echo "정책 키 ${key} 의 값이 소문자 64자리 SHA-256 이 아니다: '${raw}'" >&2
        exit 2
      fi
      ;;
    version)
      if ! [[ "$raw" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
        echo "정책 키 ${key} 의 값이 x.y.z 형태가 아니다: '${raw}'" >&2
        exit 2
      fi
      ;;
    ident)
      case "$raw" in
        *[!A-Za-z0-9._+-]*)
          echo "정책 키 ${key} 의 값이 허용 문자([A-Za-z0-9._+-])만으로 돼 있지 않다: '${raw}'" >&2
          exit 2
          ;;
      esac
      ;;
    list | enum-list)
      if [ "$kind" = enum-list ] && [ -z "$allowed" ]; then
        echo "enum-list 검증에 허용 값 집합이 주어지지 않았다(스크립트 결함): ${key}" >&2
        exit 2
      fi
      local IFS=','
      local -a items
      read -r -a items <<< "$raw"
      if [ "${#items[@]}" -lt 1 ]; then
        echo "정책 키 ${key} 는 최소 1개 원소가 있어야 한다: '${raw}'" >&2
        exit 2
      fi
      local item
      for item in "${items[@]}"; do
        if [ "$kind" = enum-list ]; then
          if ! [[ ",$allowed," == *",$item,"* ]]; then
            echo "정책 키 ${key} 의 원소 '${item}' 가 도구의 허용 값(${allowed})에 없다 — 모양은 맞지만 어떤 finding 과도 맞지 않아 판정이 조용히 비게 된다" >&2
            exit 2
          fi
        else
          case "$item" in
            '' | *[!A-Za-z0-9._+-]*)
              echo "정책 키 ${key} 의 원소가 허용 문자([A-Za-z0-9._+-])만으로 돼 있지 않다 — 그 원소의 판정이 조용히 꺼진다: '${raw}'" >&2
              exit 2
              ;;
          esac
        fi
      done
      ;;
    pathlist)
      local IFS=','
      local -a path_items
      read -r -a path_items <<< "$raw"
      if [ "${#path_items[@]}" -lt 1 ]; then
        echo "정책 키 ${key} 는 최소 1개 원소가 있어야 한다: '${raw}'" >&2
        exit 2
      fi
      local path_item
      for path_item in "${path_items[@]}"; do
        case "$path_item" in
          '' | *[!A-Za-z0-9._+/-]*)
            echo "정책 키 ${key} 의 원소가 허용 문자([A-Za-z0-9._+/-])만으로 돼 있지 않다 — 그 원소의 판정이 조용히 꺼진다: '${raw}'" >&2
            exit 2
            ;;
        esac
        case "$path_item" in
          /*) ;;
          *)
            echo "정책 키 ${key} 의 원소가 절대 경로가 아니다 — 상대 경로는 컨테이너 작업 디렉터리에 따라 다른 곳을 가리킨다: '${path_item}'" >&2
            exit 2
            ;;
        esac
      done
      ;;
    text) ;;
    *)
      echo "알 수 없는 정책 값 종류 '${kind}'(스크립트 결함)" >&2
      exit 2
      ;;
  esac
  printf '%s' "$raw"
}
