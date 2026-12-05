#!/usr/bin/env python3
"""예약 감시 워크플로의 `permissions` 블록을 **전부** 뽑는다(M17/17M · Codex r1 ⑤).

`tools/pulse-workflow-check.sh` 가 쓴다. 왜 셸 밖에 두는가: 들여쓰기로 범위가 정해지는 YAML
블록을 `grep` 한 줄로 읽으면 **열 0 의 최상위 블록만** 보이고, `jobs.<id>` 아래에 들여쓴
job 수준 블록이 보이지 않는다 — job 수준은 최상위를 **덮으므로** 그 한 블록이 쓰기 토큰을
들 수 있다.

YAML 파서를 쓰지 않는 사유: 이 게이트는 CI 러너의 추가 설치 없이 돌아야 하고(`pyyaml` 은
표준 라이브러리가 아니다), 여기서 필요한 것은 **블록의 열거**뿐이다.

출력: 블록마다 `키=값` 을 쉼표로 묶은 한 토막, 블록 사이는 `|`. 호출자가 등식으로 본다.
"""

from __future__ import annotations

import re
import sys

HEAD = re.compile(r"^(\s*)-?\s*['\"]?permissions['\"]?\s*:\s*(\S.*)?$")
ITEM = re.compile(r"^(\s+)([A-Za-z-]+)\s*:\s*(\S+)\s*$")
COMMENT = re.compile(r"^\s*#")


def blocks_of(lines: list[str]) -> list[str]:
    blocks: list[str] = []
    i = 0
    while i < len(lines):
        head = HEAD.match(lines[i])
        if head is None:
            i += 1
            continue
        indent, inline = head.group(1), (head.group(2) or "").strip()
        i += 1
        if inline:
            # `permissions: read-all` 류의 한 줄 꼴도 **블록 하나**로 센다 — 그 꼴로 넓히는
            # 길을 남기지 않는다(키 집합이 아니라 문자열이지만 호출자가 등식으로 보므로 붉는다).
            blocks.append(inline)
            continue
        entries: list[str] = []
        while i < len(lines):
            if lines[i].strip() == "":
                i += 1
                continue
            item = ITEM.match(lines[i])
            if item is None or len(item.group(1)) <= len(indent):
                break
            entries.append(f"{item.group(2)}={item.group(3)}")
            i += 1
        blocks.append(",".join(sorted(entries)))
    return blocks


def main() -> int:
    if len(sys.argv) != 2:
        print("사용법: pulse-workflow-permissions.py <워크플로 경로>", file=sys.stderr)
        return 2
    with open(sys.argv[1], encoding="utf-8") as handle:
        lines = [line.rstrip("\n") for line in handle if not COMMENT.match(line)]
    print("|".join(blocks_of(lines)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
