#!/usr/bin/env python3
"""Kotlin 테스트 CPD와 Python·셸·Web 프로덕션 소스의 중복 증가를 막는다."""

from __future__ import annotations

import ast
import collections
import re
import subprocess
import sys
import tomllib
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONFIG = ROOT / "config/quality/duplication-ratchet.toml"


def tracked(*patterns: str) -> list[str]:
    output = subprocess.check_output(
        ["git", "ls-files", *patterns], cwd=ROOT, text=True
    )
    return output.splitlines()


def python_clone_groups() -> list[tuple[tuple[str, int, str], ...]]:
    groups: dict[str, list[tuple[str, int, str]]] = collections.defaultdict(list)
    for name in tracked("ml-engine/src/**/*.py"):
        text = (ROOT / name).read_text(encoding="utf-8")
        tree = ast.parse(text)
        for node in ast.walk(tree):
            if not isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
                continue
            body = node.body
            if (
                body
                and isinstance(body[0], ast.Expr)
                and isinstance(body[0].value, ast.Constant)
                and isinstance(body[0].value.value, str)
            ):
                body = body[1:]
            lines = (node.end_lineno or node.lineno) - node.lineno + 1
            if len(body) < 2 or lines < 6:
                continue
            key = ast.dump(
                ast.Module(body=body, type_ignores=[]), include_attributes=False
            )
            groups[key].append((name, node.lineno, node.name))
    return [tuple(entries) for entries in groups.values() if len(entries) > 1]


def shell_clone_groups() -> list[tuple[str, int, str, int, int]]:
    window = 8
    windows = collections.defaultdict(list)
    names = tracked(
        "tools/*.sh",
        "tools/**/*.sh",
        "contracts/tools/*.sh",
        "contracts/tools/**/*.sh",
        "fixtures/tools/*.sh",
        "fixtures/tools/**/*.sh",
        "docker/*.sh",
        "docker/**/*.sh",
    )
    streams = {}
    for name in names:
        lines = [
            (number, line.strip())
            for number, line in enumerate(
                (ROOT / name).read_text(encoding="utf-8").splitlines(), 1
            )
            if line.strip() and not line.lstrip().startswith("#")
        ]
        streams[name] = lines
        for index in range(len(lines) - window + 1):
            key = tuple(value for _, value in lines[index : index + window])
            windows[key].append((name, index))

    candidates: set[tuple[str, int, str, int]] = set()
    for locations in windows.values():
        if len(locations) < 2:
            continue
        for left in range(len(locations)):
            for right in range(left + 1, len(locations)):
                first, i = locations[left]
                second, j = locations[right]
                first_lines = streams[first]
                second_lines = streams[second]
                if first == second and abs(i - j) < window:
                    continue
                if i > 0 and j > 0 and first_lines[i - 1][1] == second_lines[j - 1][1]:
                    continue
                candidates.add((first, i, second, j))

    best: dict[tuple[str, str], tuple[int, str, int, str, int]] = {}
    for first, i, second, j in candidates:
        first_lines = streams[first]
        second_lines = streams[second]
        length = window
        while (
            i + length < len(first_lines)
            and j + length < len(second_lines)
            and first_lines[i + length][1] == second_lines[j + length][1]
        ):
            length += 1
        key = (first, second)
        row = (length, first, i, second, j)
        if key not in best or length > best[key][0]:
            best[key] = row
    return list(best.values())


TOKEN_RE = re.compile(
    r"[A-Za-z_$][\w$]*|(?:\d+(?:\.\d+)?)|"
    r"(?:`(?:\\.|[^`\\])*`|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\])*')|"
    r"===|!==|=>|==|!=|<=|>=|&&|\|\||\?\?|\+\+|--|\*\*|\.\.\.|[{}\[\]();,.?:+\-*/%<>=!&|]"
)


def web_tokens(text: str) -> list[tuple[str, int]]:
    result: list[tuple[str, int]] = []
    index = 0
    line = 1
    while index < len(text):
        char = text[index]
        if char.isspace():
            line += char == "\n"
            index += 1
            continue
        if text.startswith("//", index):
            end = text.find("\n", index)
            index = len(text) if end < 0 else end
            continue
        if text.startswith("/*", index):
            end = text.find("*/", index + 2)
            end = len(text) if end < 0 else end + 2
            line += text.count("\n", index, end)
            index = end
            continue
        match = TOKEN_RE.match(text, index)
        if match is None:
            index += 1
            continue
        value = match.group()
        result.append((value, line))
        line += value.count("\n")
        index = match.end()
    return result


def web_clone_groups() -> list[tuple[int, str, int, str, int]]:
    window = 70
    names = [
        name
        for name in tracked(
            "web/src/*.ts", "web/src/*.tsx", "web/src/**/*.ts", "web/src/**/*.tsx"
        )
        if "/generated/" not in name and ".test." not in name and "/e2e/" not in name
    ]
    streams = {
        name: web_tokens((ROOT / name).read_text(encoding="utf-8")) for name in names
    }
    windows: dict[tuple[str, ...], list[tuple[str, int]]] = collections.defaultdict(
        list
    )
    for name, tokens in streams.items():
        for index in range(len(tokens) - window + 1):
            key = tuple(value for value, _ in tokens[index : index + window])
            windows[key].append((name, index))

    best: dict[tuple[str, str], tuple[int, str, int, str, int]] = {}
    for locations in windows.values():
        if len(locations) < 2:
            continue
        for left in range(len(locations)):
            for right in range(left + 1, len(locations)):
                first, i = locations[left]
                second, j = locations[right]
                if first == second and abs(i - j) < window:
                    continue
                first_tokens = streams[first]
                second_tokens = streams[second]
                if (
                    i > 0
                    and j > 0
                    and first_tokens[i - 1][0] == second_tokens[j - 1][0]
                ):
                    continue
                length = window
                while (
                    i + length < len(first_tokens)
                    and j + length < len(second_tokens)
                    and first_tokens[i + length][0] == second_tokens[j + length][0]
                ):
                    length += 1
                key = (first, second)
                row = (length, first, i, second, j)
                if key not in best or length > best[key][0]:
                    best[key] = row
    return list(best.values())


class ReportError(Exception):
    """리포트를 측정할 수 없다 — 「중복 0」으로 접지 않는다."""


def cpd_counts() -> dict[str, int]:
    counts: dict[str, int] = {}
    for report in ROOT.glob("*/build/reports/cpd/*-observed.xml"):
        root = ET.parse(report).getroot()
        # 루트가 `pmd-cpd` 가 아닌 XML 은 `findall` 이 0 을 내 그 모듈이 **초록으로 지나간다**.
        # 측정 불가와 「중복 0」은 다른 것이다.
        if root.tag.rpartition("}")[2] != "pmd-cpd":
            raise ReportError(f"CPD 리포트 루트가 pmd-cpd 가 아니다: {report} (<{root.tag}>)")
        # 한 모듈이 `*-observed.xml` 을 둘 내는 날 **대입**은 glob(파일시스템) 순서에 따라
        # 남는 값을 바꾼다 — 적은 쪽이 남으면 중복이 줄어든 것으로 읽힌다. 누적한다.
        module = report.parts[-5]
        counts[module] = counts.get(module, 0) + len(root.findall("{*}duplication"))
    return counts


def check(label: str, actual: int, allowed: object, failures: list[str]) -> None:
    # 한도는 **0 이상 정수**다. float(`5.9`)는 비교만으로는 조용히 지나고(래칫이 소수만큼
    # 느슨해진다), 문자열·bool 은 `TypeError` 나 엉뚱한 참으로 끝난다 — 모양에서 먼저 끊는다.
    if not isinstance(allowed, int) or isinstance(allowed, bool) or allowed < 0:
        failures.append(f"{label} 의 한도가 0 이상 정수가 아니다: {allowed!r}")
        return
    print(f"{label}: {actual} / 허용 {allowed}")
    if actual > allowed:
        failures.append(f"{label} 중복이 {allowed}에서 {actual}로 늘었다")
    elif actual < allowed:
        print(f"  기준을 {actual}로 낮출 수 있다")


def main() -> int:
    with CONFIG.open("rb") as stream:
        limits = tomllib.load(stream)["limits"]

    try:
        reports = cpd_counts()
    except ReportError as error:
        print(error, file=sys.stderr)
        return 2
    configured_cpd = set(limits["cpd"])
    if set(reports) != configured_cpd:
        print(
            f"CPD 리포트 모듈이 설정과 다르다: reports={sorted(reports)}, config={sorted(configured_cpd)}",
            file=sys.stderr,
        )
        return 2

    failures: list[str] = []
    for module, allowed in sorted(limits["cpd"].items()):
        check(f"Kotlin test CPD {module}", reports[module], allowed, failures)
    check(
        "Python function bodies",
        len(python_clone_groups()),
        limits["python"]["function_bodies"],
        failures,
    )
    check(
        "Shell repeated blocks",
        len(shell_clone_groups()),
        limits["shell"]["repeated_blocks"],
        failures,
    )
    check(
        "Web repeated token sequences",
        len(web_clone_groups()),
        limits["web"]["repeated_tokens"],
        failures,
    )

    if failures:
        print("\n".join(failures), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
