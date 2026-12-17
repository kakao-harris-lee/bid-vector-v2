#!/usr/bin/env python3
"""취약점 스캔 워크플로의 D-4·D-8 구조 계약과 자기 음성 대조를 판정한다.

종료 코드는 0 통과, 1 구조 위반, 2 판정 불가다. YAML 은 PyYAML 로 읽고,
스캔 호출과 이미지 빌드 조리법은 파서가 준 문자열을 다듬지 않고 비교한다.
"""

from __future__ import annotations

import pathlib
import shutil
import sys
import tempfile
from collections.abc import Callable
from typing import Any

try:
    import yaml
except ImportError as exc:
    sys.stderr.write(f"vuln-scan-workflow-check: PyYAML 이 없다(판정 불가): {exc}\n")
    raise SystemExit(2) from exc

SCAN_SCRIPT = "vuln-scan-check.sh"
POLICY = "config/quality/vuln-policy.properties"
SCAN_RUNS = {
    f"./tools/vuln-scan-check.sh bidvector/ml-serving:local ml-serving {POLICY}": (
        "bidvector/ml-serving:local",
        "ml-serving",
    ),
    f"./tools/vuln-scan-check.sh bidvector/app:local app {POLICY}": (
        "bidvector/app:local",
        "app",
    ),
    f"./tools/vuln-scan-check.sh bidvector/web:local web {POLICY}": (
        "bidvector/web:local",
        "web",
    ),
    f"./tools/vuln-scan-check.sh bidvector/proxy:local proxy {POLICY}": (
        "bidvector/proxy:local",
        "proxy",
    ),
}
EXPECTED_SCANS = set(SCAN_RUNS.values())
ROOT_KEYS = frozenset({"name", "on", "permissions", "jobs"})
SCAN_JOB_KEYS = frozenset({"runs-on", "timeout-minutes", "steps"})
SCAN_STEP_KEYS = frozenset({"name", "id", "run"})
BUILD_NAMES = (
    "이미지 빌드 (S-21)",
    "앱 배포물 빌드 (S-21a)",
    "앱 이미지 빌드 (S-21b)",
    "web·프록시 이미지 빌드 (S-21c)",
)
SCAN_NAMES = {
    "ml": "이미지 취약점 게이트 — ml-serving (S-22d)",
    "app": "이미지 취약점 게이트 — 앱 (S-22e)",
    "web": "이미지 취약점 게이트 — web (S-22e2)",
    "proxy": "이미지 취약점 게이트 — 프록시 (S-22e3)",
}
SCAN_CONDITIONS = {
    "ml-serving": None,
    "app": "${{ !cancelled() && steps.install_trivy.outcome == 'success' && steps.build_app.outcome == 'success' }}",
    "web": "${{ !cancelled() && steps.install_trivy.outcome == 'success' && steps.build_web_proxy.outcome == 'success' }}",
    "proxy": "${{ !cancelled() && steps.install_trivy.outcome == 'success' && steps.build_web_proxy.outcome == 'success' }}",
}
EXPECTED_NEGATIVE_CONTROLS = 32


class StrictLoader(yaml.SafeLoader):
    pass


def no_duplicate_keys(loader: StrictLoader, node: yaml.MappingNode, deep: bool = False) -> dict:
    seen: set[Any] = set()
    for key_node, _ in node.value:
        key = loader.construct_object(key_node, deep=deep)
        if key in seen:
            raise yaml.constructor.ConstructorError(
                None, None, f"중복 키 {key!r}", key_node.start_mark
            )
        seen.add(key)
    return yaml.SafeLoader.construct_mapping(loader, node, deep=deep)


StrictLoader.add_constructor(
    yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG,
    lambda loader, node: no_duplicate_keys(loader, node),
)


def load_workflow(path: pathlib.Path) -> dict[str, Any]:
    text = path.read_text(encoding="utf-8")
    root = yaml.compose(text, Loader=StrictLoader)
    if not isinstance(root, yaml.MappingNode):
        raise ValueError(f"{path}: 최상위가 매핑이 아니다")
    tokens = [key.value for key, _ in root.value]
    if tokens.count("on") != 1:
        raise ValueError(f"{path}: 최상위 `on` 키가 정확히 하나가 아니다")
    document = yaml.load(text, Loader=StrictLoader)
    if not isinstance(document, dict):
        raise ValueError(f"{path}: 워크플로가 매핑이 아니다")
    if True in document:
        document["on"] = document.pop(True)
    return document


def job_steps(document: dict[str, Any], job_name: str) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    jobs = document.get("jobs")
    if not isinstance(jobs, dict) or job_name not in jobs:
        raise ValueError(f"jobs.{job_name} 이 없다")
    job = jobs[job_name]
    if not isinstance(job, dict) or not isinstance(job.get("steps"), list):
        raise ValueError(f"jobs.{job_name}.steps 가 열이 아니다")
    steps = job["steps"]
    if not all(isinstance(step, dict) for step in steps):
        raise ValueError(f"jobs.{job_name}.steps 에 매핑이 아닌 항목이 있다")
    return job, steps


def named_step(steps: list[dict[str, Any]], name: str) -> dict[str, Any]:
    found = [step for step in steps if step.get("name") == name]
    if len(found) != 1:
        raise ValueError(f"이름이 {name!r} 인 step 이 {len(found)}개다")
    return found[0]


def fail(fails: list[str], assertion: str, message: str) -> None:
    fails.append(f"[{assertion}] {message}")


def check_allowed_keys(
    label: str, mapping: dict[str, Any], expected: frozenset[str], fails: list[str]
) -> None:
    actual = set(mapping)
    if actual != expected:
        fail(
            fails,
            "ⓑ",
            f"{label} 의 받는 키 집합이 다르다 — 남는 키 {sorted(actual - expected)} · "
            f"빠진 키 {sorted(expected - actual)}",
        )


def check_triggers(document: dict[str, Any], fails: list[str]) -> None:
    on = document.get("on")
    if not isinstance(on, dict):
        fail(fails, "ⓐ", "on 이 매핑이 아니다")
        return
    schedule = on.get("schedule")
    if not isinstance(schedule, list) or not schedule or not all(
        isinstance(item, dict) and isinstance(item.get("cron"), str) and item["cron"]
        for item in schedule
    ):
        fail(fails, "ⓐ", "schedule 에 cron 이 하나 이상 있어야 한다")
    push = on.get("push")
    branches = push.get("branches") if isinstance(push, dict) else None
    if "main" not in ([branches] if isinstance(branches, str) else branches or []):
        fail(fails, "ⓐ", "push.branches 에 main 이 없다")
    if "workflow_dispatch" not in on:
        fail(fails, "ⓐ", "workflow_dispatch 가 없다")
    pull_request = on.get("pull_request")
    paths = pull_request.get("paths") if isinstance(pull_request, dict) else None
    if not isinstance(paths, list) or not paths:
        fail(fails, "ⓐ", "pull_request.paths 가 비어 있다")


def check_scans(job: dict[str, Any], steps: list[dict[str, Any]], fails: list[str]) -> None:
    check_allowed_keys("스캔 job", job, SCAN_JOB_KEYS, fails)
    for key in ("if", "continue-on-error"):
        if key in job:
            fail(fails, "ⓑ", f"스캔 job 에 {key} 가 있다")
    timeout = job.get("timeout-minutes")
    if type(timeout) is not int or timeout <= 0:
        fail(fails, "ⓑ", "스캔 job 의 timeout-minutes 가 양의 정수가 아니다")
    actual: set[tuple[str, str]] = set()
    for step in steps:
        run = step.get("run")
        if not isinstance(run, str) or SCAN_SCRIPT not in run:
            continue
        if run not in SCAN_RUNS:
            fail(fails, "ⓑ", f"허용된 한 줄 전체 스캔 호출이 아니다: {run!r}")
            continue
        actual.add(SCAN_RUNS[run])
        kind = SCAN_RUNS[run][1]
        expected_if = SCAN_CONDITIONS[kind]
        expected_keys = SCAN_STEP_KEYS if expected_if is None else SCAN_STEP_KEYS | {"if"}
        check_allowed_keys(f"스캔 step {step.get('name')!r}", step, expected_keys, fails)
        if expected_if is None:
            if "if" in step:
                fail(fails, "ⓑ", f"스캔 step {step.get('name')!r} 에 if 가 있다")
        elif step.get("if") != expected_if:
            fail(fails, "ⓑ", f"스캔 step {step.get('name')!r} 의 if 가 kind {kind!r} 의 계약과 다르다")
        if "continue-on-error" in step:
            fail(fails, "ⓑ", f"스캔 step {step.get('name')!r} 에 continue-on-error 가 있다")
    if actual != EXPECTED_SCANS:
        fail(
            fails,
            "ⓑ",
            f"(이미지, kind) 집합이 다르다 — 빠진 것 {sorted(EXPECTED_SCANS - actual)} · "
            f"남는 것 {sorted(actual - EXPECTED_SCANS)}",
        )


def check_build_recipes(
    vuln_steps: list[dict[str, Any]], ci_steps: list[dict[str, Any]], fails: list[str]
) -> None:
    for name in BUILD_NAMES:
        try:
            vuln_step = named_step(vuln_steps, name)
            ci_step = named_step(ci_steps, name)
        except ValueError as exc:
            fail(fails, "ⓒ", str(exc))
            continue
        if not isinstance(vuln_step.get("run"), str) or vuln_step.get("run") != ci_step.get("run"):
            fail(fails, "ⓒ", f"{name} 의 run 값이 ci.yml container 와 글자 그대로 같지 않다")


def check_permissions(document: dict[str, Any], steps: list[dict[str, Any]], fails: list[str]) -> None:
    if document.get("permissions") != {"contents": "read"}:
        fail(fails, "ⓓ", "permissions 가 정확히 {contents: read} 가 아니다")
    checkouts = [
        step
        for step in steps
        if isinstance(step.get("uses"), str) and step["uses"].startswith("actions/checkout@")
    ]
    if not checkouts:
        fail(fails, "ⓓ", "checkout step 이 없다")
    for step in checkouts:
        with_values = step.get("with")
        if not isinstance(with_values, dict) or with_values.get("persist-credentials") is not False:
            fail(fails, "ⓓ", "checkout 에 persist-credentials: false 가 없다")


def check_ci_has_no_scan(document: dict[str, Any], fails: list[str]) -> None:
    jobs = document.get("jobs")
    if not isinstance(jobs, dict):
        raise ValueError("ci.yml 의 jobs 가 매핑이 아니다")
    for job_name, job in jobs.items():
        _job, steps = job_steps(document, str(job_name))
        for step in steps:
            run = step.get("run")
            if isinstance(run, str) and SCAN_SCRIPT in run:
                fail(fails, "ⓔ", f"ci.yml 의 {job_name} job 에 스캔 호출이 남아 있다")


def evaluate(vuln_path: pathlib.Path, ci_path: pathlib.Path) -> tuple[int, list[str]]:
    vuln = load_workflow(vuln_path)
    ci = load_workflow(ci_path)
    jobs = vuln.get("jobs")
    if not isinstance(jobs, dict) or len(jobs) != 1 or "scan" not in jobs:
        raise ValueError("vuln-scan.yml 은 scan job 하나여야 한다")
    scan_job, vuln_steps = job_steps(vuln, "scan")
    _container_job, ci_steps = job_steps(ci, "container")

    fails: list[str] = []
    check_allowed_keys("워크플로 뿌리", vuln, ROOT_KEYS, fails)
    check_triggers(vuln, fails)
    check_scans(scan_job, vuln_steps, fails)
    check_build_recipes(vuln_steps, ci_steps, fails)
    check_permissions(vuln, vuln_steps, fails)
    check_ci_has_no_scan(ci, fails)
    return (1 if fails else 0), fails


class Pair:
    def __init__(self, root: pathlib.Path):
        self.vuln = root / "vuln-scan.yml"
        self.ci = root / "ci.yml"

    def change(self, target: str, changer: Callable[[dict[str, Any]], None]) -> None:
        path = self.vuln if target == "vuln" else self.ci
        document = load_workflow(path)
        changer(document)
        path.write_text(
            yaml.safe_dump(document, allow_unicode=True, sort_keys=False), encoding="utf-8"
        )


def delete_step(document: dict[str, Any], name: str) -> None:
    _job, steps = job_steps(document, "scan")
    step = named_step(steps, name)
    steps.remove(step)


def edit_vuln_step(document: dict[str, Any], name: str, key: str, value: Any) -> None:
    _job, steps = job_steps(document, "scan")
    named_step(steps, name)[key] = value


def edit_scan_run(document: dict[str, Any], name: str, suffix: str) -> None:
    _job, steps = job_steps(document, "scan")
    step = named_step(steps, name)
    if not isinstance(step.get("run"), str):
        raise ValueError("스캔 run 이 문자열이 아니다")
    step["run"] += suffix


def delete_vuln_step_key(document: dict[str, Any], name: str, key: str) -> None:
    _job, steps = job_steps(document, "scan")
    named_step(steps, name).pop(key)


def edit_job(document: dict[str, Any], key: str) -> None:
    job, _steps = job_steps(document, "scan")
    job[key] = False if key == "if" else True


def edit_job_value(document: dict[str, Any], key: str, value: Any) -> None:
    job, _steps = job_steps(document, "scan")
    job[key] = value


def delete_job_key(document: dict[str, Any], key: str) -> None:
    job, _steps = job_steps(document, "scan")
    job.pop(key)


def edit_root_value(document: dict[str, Any], key: str, value: Any) -> None:
    document[key] = value


def edit_container_recipe(document: dict[str, Any]) -> None:
    _job, steps = job_steps(document, "container")
    step = named_step(steps, BUILD_NAMES[0])
    if not isinstance(step.get("run"), str):
        raise ValueError("빌드 run 이 문자열이 아니다")
    step["run"] += " "


def restore_ci_scan(document: dict[str, Any]) -> None:
    _job, steps = job_steps(document, "container")
    ml_run = next(run for run, pair in SCAN_RUNS.items() if pair[1] == "ml-serving")
    steps.append({"name": "되살린 스캔", "run": ml_run})


def widen_permissions(document: dict[str, Any]) -> None:
    document["permissions"]["issues"] = "write"


def keep_checkout_credentials(document: dict[str, Any]) -> None:
    _job, steps = job_steps(document, "scan")
    checkout = next(step for step in steps if "actions/checkout@" in str(step.get("uses", "")))
    checkout["with"]["persist-credentials"] = True


# 이름 · 심는 법 · 기대 코드 · 기대 단언 · 대상 · 변경 함수가 한 행이다.
MUTATIONS = [
    ("① 스캔 step 하나를 지운다", 1, "ⓑ", "vuln", lambda d: delete_step(d, SCAN_NAMES["app"])),
    ("② ml-serving 스캔 step 에 if 를 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["ml"], "if", False)),
    ("② 앱 스캔의 if 를 언제나 거짓으로 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["app"], "if", "${{ false }}")),
    ("② 앱 스캔의 if 를 web 의 식으로 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["app"], "if", SCAN_CONDITIONS["web"])),
    ("② 앱 스캔의 if 를 지운다", 1, "ⓑ", "vuln", lambda d: delete_vuln_step_key(d, SCAN_NAMES["app"], "if")),
    ("② 스캔 step 에 continue-on-error 를 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["ml"], "continue-on-error", True)),
    ("② 스캔 job 에 if 를 단다", 1, "ⓑ", "vuln", lambda d: edit_job(d, "if")),
    ("② 스캔 job 에 continue-on-error 를 단다", 1, "ⓑ", "vuln", lambda d: edit_job(d, "continue-on-error")),
    ("② 스캔 job 의 timeout-minutes 를 지운다", 1, "ⓑ", "vuln", lambda d: delete_job_key(d, "timeout-minutes")),
    ("② 스캔 job 의 timeout-minutes 를 0 으로 둔다", 1, "ⓑ", "vuln", lambda d: edit_job_value(d, "timeout-minutes", 0)),
    ("② 스캔 step 에 env 를 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["app"], "env", {"TRIVY_IGNORE_UNFIXED": "true"})),
    ("② 스캔 step 에 shell 을 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["app"], "shell", "sh")),
    ("② 스캔 step 에 working-directory 를 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["app"], "working-directory", ".")),
    ("② 스캔 job 에 env 를 단다", 1, "ⓑ", "vuln", lambda d: edit_job_value(d, "env", {"TRIVY_IGNORE_UNFIXED": "true"})),
    ("② 뿌리에 defaults 를 단다", 1, "ⓑ", "vuln", lambda d: edit_root_value(d, "defaults", {"run": {"shell": "sh"}})),
    ("② 뿌리에 env 를 단다", 1, "ⓑ", "vuln", lambda d: edit_root_value(d, "env", {"TRIVY_IGNORE_UNFIXED": "true"})),
    ("③ schedule 을 지운다", 1, "ⓐ", "vuln", lambda d: d["on"].pop("schedule")),
    ("③ main push 를 지운다", 1, "ⓐ", "vuln", lambda d: d["on"].pop("push")),
    ("ⓐ workflow_dispatch 를 지운다", 1, "ⓐ", "vuln", lambda d: d["on"].pop("workflow_dispatch")),
    ("ⓐ pull_request paths 를 지운다", 1, "ⓐ", "vuln", lambda d: d["on"]["pull_request"].pop("paths")),
    ("④ 스캔 이미지를 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["app"], "run", "./tools/vuln-scan-check.sh bidvector/app:changed app config/quality/vuln-policy.properties")),
    ("④ 스캔 kind 를 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["app"], "run", "./tools/vuln-scan-check.sh bidvector/app:local application config/quality/vuln-policy.properties")),
    ("⑤ container 의 이미지 빌드 run 을 바꾼다", 1, "ⓒ", "ci", edit_container_recipe),
    ("ⓒ 새 워크플로에서 이름으로 짝지을 빌드 step 을 지운다", 1, "ⓒ", "vuln", lambda d: delete_step(d, BUILD_NAMES[0])),
    ("⑥ ci.yml 에 스캔 호출을 되살린다", 1, "ⓔ", "ci", restore_ci_scan),
    ("⑦ 스캔 호출에 인자를 더한다", 1, "ⓑ", "vuln", lambda d: edit_scan_run(d, SCAN_NAMES["ml"], " --debug")),
    ("⑦ 스캔 정책 경로를 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SCAN_NAMES["ml"], "run", "./tools/vuln-scan-check.sh bidvector/ml-serving:local ml-serving config/quality/other.properties")),
    ("⑧ 새 워크플로를 지운다", 2, "", "delete", lambda d: None),
    ("⑨ 스캔 실패를 || true 로 삼킨다", 1, "ⓑ", "vuln", lambda d: edit_scan_run(d, SCAN_NAMES["ml"], " || true")),
    ("⑨ 스캔 호출을 여러 줄로 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_scan_run(d, SCAN_NAMES["ml"], "\n")),
    ("⑩ permissions 를 넓힌다", 1, "ⓓ", "vuln", widen_permissions),
    ("ⓓ checkout 자격을 보존한다", 1, "ⓓ", "vuln", keep_checkout_credentials),
]


def negative_controls(vuln_path: pathlib.Path, ci_path: pathlib.Path) -> int:
    if len(MUTATIONS) != EXPECTED_NEGATIVE_CONTROLS:
        raise ValueError("음성 대조 표의 행 수가 상수와 다르다")
    passed = 0
    with tempfile.TemporaryDirectory(prefix="vuln-scan-workflow-") as temporary:
        root = pathlib.Path(temporary)
        for index, (name, expected, marker, target, changer) in enumerate(MUTATIONS):
            case = root / str(index)
            case.mkdir()
            vuln_copy = case / "vuln-scan.yml"
            ci_copy = case / "ci.yml"
            shutil.copy2(vuln_path, vuln_copy)
            shutil.copy2(ci_path, ci_copy)
            pair = Pair(case)
            if target == "delete":
                vuln_copy.unlink()
            else:
                pair.change(target, changer)
            try:
                rc, lines = evaluate(vuln_copy, ci_copy)
            except Exception as exc:
                rc, lines = 2, [str(exc)]
            reason_ok = expected != 1 or any(line.startswith(f"[{marker}]") for line in lines)
            if rc == expected and reason_ok:
                passed += 1
                print(f"  ok  {name} → {rc}")
            else:
                print(
                    f"  FAIL: {name} — 기대 {expected}/{marker or '판정 불가'} · 실제 {rc} · {lines}",
                    file=sys.stderr,
                )
    if passed != EXPECTED_NEGATIVE_CONTROLS:
        raise ValueError(f"돈 음성 대조 {passed}건이 기대 {EXPECTED_NEGATIVE_CONTROLS}건과 다르다")
    return passed


def main() -> int:
    try:
        if len(sys.argv) != 3:
            raise ValueError(f"사용법: {sys.argv[0]} <vuln-scan.yml> <ci.yml>")
        vuln_path = pathlib.Path(sys.argv[1])
        ci_path = pathlib.Path(sys.argv[2])
        rc, lines = evaluate(vuln_path, ci_path)
        if rc:
            for line in lines:
                print(f"  FAIL: {line}", file=sys.stderr)
            return 1
        passed = negative_controls(vuln_path, ci_path)
        print(
            "vuln-scan-workflow-check: OK — 트리거 · 받는 키 집합 · 스캔 집합과 그 조건식 · 시간 상한 · "
            f"빌드 조리법 · 최소 권한 · CI 분리 · 음성 대조 {passed}건 전부 기대 코드"
        )
        return 0
    except Exception as exc:
        sys.stderr.write(f"vuln-scan-workflow-check: 판정 불가: {exc}\n")
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
