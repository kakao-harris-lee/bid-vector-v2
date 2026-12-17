#!/usr/bin/env python3
"""취약점 스캔 워크플로의 D-4·D-8·D-10·D-11 구조 계약과 자기 음성 대조를 판정한다.

종료 코드는 0 통과, 1 구조 위반, 2 판정 불가다. YAML 은 PyYAML 로 읽고,
스캔 호출과 이미지 빌드 조리법은 파서가 준 문자열을 다듬지 않고 비교한다.
"""

from __future__ import annotations

import pathlib
import shutil
import sys
import tempfile
from collections.abc import Callable
from itertools import zip_longest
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
TRIGGER_KEYS = frozenset({"schedule", "push", "workflow_dispatch", "pull_request"})
SCHEDULE_CRON = "13 */6 * * *"
SCAN_JOB_KEYS = frozenset({"runs-on", "timeout-minutes", "steps"})
SCAN_STEP_KEYS = frozenset({"name", "id", "run"})
USES_STEP_KEYS = frozenset({"name", "id", "uses", "with"})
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
SBOM_NAME = "SBOM 보관 — CycloneDX, 이미지 넷 (S-22f)"
SBOM_CONDITION = "${{ !cancelled() && steps.install_trivy.outcome == 'success' && (steps.scan_ml.outcome != 'skipped' || steps.scan_app.outcome != 'skipped' || steps.scan_web.outcome != 'skipped' || steps.scan_proxy.outcome != 'skipped') }}"
CHECKOUT_ACTION = "actions/checkout"
SETUP_JAVA_ACTION = "actions/setup-java"
SETUP_GRADLE_ACTION = "gradle/actions/setup-gradle"
UPLOAD_ARTIFACT_ACTION = "actions/upload-artifact"
INSTALL_TRIVY_NAME = "install trivy"
EXPECTED_STEP_MARKERS = (
    CHECKOUT_ACTION,
    SETUP_JAVA_ACTION,
    SETUP_GRADLE_ACTION,
    *BUILD_NAMES,
    INSTALL_TRIVY_NAME,
    *SCAN_NAMES.values(),
    UPLOAD_ARTIFACT_ACTION,
)
EXPECTED_STEP_IDS = {
    BUILD_NAMES[2]: "build_app",
    BUILD_NAMES[3]: "build_web_proxy",
    INSTALL_TRIVY_NAME: "install_trivy",
    SCAN_NAMES["ml"]: "scan_ml",
    SCAN_NAMES["app"]: "scan_app",
    SCAN_NAMES["web"]: "scan_web",
    SCAN_NAMES["proxy"]: "scan_proxy",
}
CHECKOUT_WITH = {"persist-credentials": False}
SBOM_WITH = {
    "name": "sbom-cyclonedx",
    "path": "build/vuln-scan/*-sbom.cdx.json",
    "retention-days": 90,
    "if-no-files-found": "error",
}
ALLOWED_CONDITIONS = {
    SCAN_NAMES["app"]: SCAN_CONDITIONS["app"],
    SCAN_NAMES["web"]: SCAN_CONDITIONS["web"],
    SCAN_NAMES["proxy"]: SCAN_CONDITIONS["proxy"],
    SBOM_NAME: SBOM_CONDITION,
}
EXPECTED_NEGATIVE_CONTROLS = 51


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
    if set(on) != TRIGGER_KEYS:
        fail(
            fails,
            "ⓐ",
            f"on 의 키 집합이 다르다 — 남는 키 {sorted(set(on) - TRIGGER_KEYS)} · "
            f"빠진 키 {sorted(TRIGGER_KEYS - set(on))}",
        )

    schedule = on.get("schedule")
    if not isinstance(schedule, list) or len(schedule) != 1:
        fail(fails, "ⓐ", "schedule 은 항목 하나인 목록이어야 한다")
    else:
        item = schedule[0]
        if not isinstance(item, dict) or set(item) != {"cron"}:
            fail(fails, "ⓐ", "schedule 항목의 키는 cron 하나여야 한다")
        elif item["cron"] != SCHEDULE_CRON:
            fail(fails, "ⓐ", f"schedule.cron 이 {SCHEDULE_CRON!r} 이 아니다")

    push = on.get("push")
    if not isinstance(push, dict):
        fail(fails, "ⓐ", "push 가 매핑이 아니다")
    else:
        if set(push) != {"branches"}:
            fail(fails, "ⓐ", "push 의 키는 branches 하나여야 한다")
        if push.get("branches") != ["main"]:
            fail(fails, "ⓐ", "push.branches 는 [main] 이어야 한다")

    workflow_dispatch = on.get("workflow_dispatch")
    if workflow_dispatch is not None and (
        not isinstance(workflow_dispatch, dict) or workflow_dispatch
    ):
        fail(fails, "ⓐ", "workflow_dispatch 는 값이 없거나 빈 매핑이어야 한다")

    pull_request = on.get("pull_request")
    if not isinstance(pull_request, dict):
        fail(fails, "ⓐ", "pull_request 가 매핑이 아니다")
        return
    if set(pull_request) != {"paths"}:
        fail(fails, "ⓐ", "pull_request 의 키는 paths 하나여야 한다")
    paths = pull_request.get("paths")
    if not isinstance(paths, list) or not paths or not all(
        isinstance(path, str) and path for path in paths
    ):
        fail(fails, "ⓐ", "pull_request.paths 는 비어 있지 않은 문자열 목록이어야 한다")


def check_step_keys(steps: list[dict[str, Any]], fails: list[str]) -> None:
    for index, step in enumerate(steps):
        label = f"scan job 의 step {index + 1}({step.get('name')!r})"
        has_run = "run" in step
        has_uses = "uses" in step
        if has_run == has_uses:
            fail(fails, "ⓑ", f"{label} 은 run 과 uses 중 정확히 하나를 가져야 한다")
            continue
        expected_keys = SCAN_STEP_KEYS if has_run else USES_STEP_KEYS
        expected_if = ALLOWED_CONDITIONS.get(step.get("name"))
        allowed_keys = expected_keys | ({"if"} if expected_if is not None else set())
        extra = set(step) - allowed_keys
        if extra:
            fail(fails, "ⓑ", f"{label} 에 받지 않는 키 {sorted(extra)} 가 있다")
        if expected_if is not None and step.get("if") != expected_if:
            fail(fails, "ⓑ", f"{label} 의 if 가 계약의 조건식과 글자 그대로 같지 않다")


def step_marker(step: dict[str, Any]) -> Any:
    if "run" in step:
        return step.get("name")
    uses = step.get("uses")
    if isinstance(uses, str):
        return uses.split("@", 1)[0]
    return None


def check_step_contract(steps: list[dict[str, Any]], fails: list[str]) -> None:
    markers = [step_marker(step) for step in steps]
    missing = object()
    for index, (expected, actual) in enumerate(
        zip_longest(EXPECTED_STEP_MARKERS, markers, fillvalue=missing), start=1
    ):
        if expected != actual:
            expected_text = "<없음>" if expected is missing else repr(expected)
            actual_text = "<없음>" if actual is missing else repr(actual)
            fail(
                fails,
                "ⓑ",
                f"step 열이 든 열과 처음 갈리는 자리 — 색인 {index}(1 기준) · "
                f"기대 {expected_text} · 실제 {actual_text}",
            )
            break

    for index, (marker, step) in enumerate(zip(markers, steps), start=1):
        expected_id = EXPECTED_STEP_IDS.get(marker) if isinstance(marker, str) else None
        if (expected_id is None and "id" in step) or (
            expected_id is not None and step.get("id") != expected_id
        ):
            expected_text = "<없음>" if expected_id is None else repr(expected_id)
            actual_text = "<없음>" if "id" not in step else repr(step["id"])
            fail(
                fails,
                "ⓑ",
                f"step {index}({marker!r}) 의 id 가 다르다 — "
                f"기대 {expected_text} · 실제 {actual_text}",
            )

    for marker, expected_with in (
        (CHECKOUT_ACTION, CHECKOUT_WITH),
        (UPLOAD_ARTIFACT_ACTION, SBOM_WITH),
    ):
        for step, actual_marker in zip(steps, markers):
            if actual_marker == marker and step.get("with") != expected_with:
                fail(
                    fails,
                    "ⓑ",
                    f"{marker!r} step 의 with 가 다르다 — 기대 {expected_with!r} · "
                    f"실제 {step.get('with')!r}",
                )


def check_scans(job: dict[str, Any], steps: list[dict[str, Any]], fails: list[str]) -> None:
    check_allowed_keys("스캔 job", job, SCAN_JOB_KEYS, fails)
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


def check_permissions(document: dict[str, Any], fails: list[str]) -> None:
    if document.get("permissions") != {"contents": "read"}:
        fail(fails, "ⓓ", "permissions 가 정확히 {contents: read} 가 아니다")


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
    check_step_keys(vuln_steps, fails)
    check_step_contract(vuln_steps, fails)
    check_scans(scan_job, vuln_steps, fails)
    check_build_recipes(vuln_steps, ci_steps, fails)
    check_permissions(vuln, fails)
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


def checkout_step(document: dict[str, Any]) -> dict[str, Any]:
    _job, steps = job_steps(document, "scan")
    return next(step for step in steps if step_marker(step) == CHECKOUT_ACTION)


def keep_checkout_credentials(document: dict[str, Any]) -> None:
    checkout_step(document)["with"]["persist-credentials"] = True


def edit_checkout_key(document: dict[str, Any], key: str, value: Any) -> None:
    checkout_step(document)[key] = value


def move_vuln_step(
    document: dict[str, Any], name: str, target_name: str, *, after: bool = False
) -> None:
    _job, steps = job_steps(document, "scan")
    step = named_step(steps, name)
    steps.remove(step)
    target = named_step(steps, target_name)
    steps.insert(steps.index(target) + int(after), step)


def insert_run_before(document: dict[str, Any], target_name: str) -> None:
    _job, steps = job_steps(document, "scan")
    target = named_step(steps, target_name)
    steps.insert(steps.index(target), {"name": "끼워 넣은 step", "run": "true"})


def swap_build_ids(document: dict[str, Any]) -> None:
    _job, steps = job_steps(document, "scan")
    app = named_step(steps, BUILD_NAMES[2])
    web_proxy = named_step(steps, BUILD_NAMES[3])
    app["id"], web_proxy["id"] = web_proxy["id"], app["id"]


def move_build_app_id(document: dict[str, Any]) -> None:
    _job, steps = job_steps(document, "scan")
    app = named_step(steps, BUILD_NAMES[2])
    boot_jar = named_step(steps, BUILD_NAMES[1])
    boot_jar["id"] = app.pop("id")


def edit_vuln_step_with(
    document: dict[str, Any], name: str, key: str, value: Any
) -> None:
    _job, steps = job_steps(document, "scan")
    named_step(steps, name)["with"][key] = value


def edit_checkout_with(document: dict[str, Any], key: str, value: Any) -> None:
    checkout_step(document)["with"][key] = value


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
    ("② 빌드 step 에 if 를 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, BUILD_NAMES[2], "if", "${{ false }}")),
    ("② 빌드 step 에 continue-on-error 를 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, BUILD_NAMES[2], "continue-on-error", True)),
    ("② trivy 설치 step 에 continue-on-error 를 단다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, "install trivy", "continue-on-error", True)),
    ("② checkout step 에 if 를 단다", 1, "ⓑ", "vuln", lambda d: edit_checkout_key(d, "if", "${{ false }}")),
    ("② SBOM step 의 if 를 always 로 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step(d, SBOM_NAME, "if", "${{ always() }}")),
    ("ⓐ push 에 paths 를 단다", 1, "ⓐ", "vuln", lambda d: d["on"]["push"].update({"paths": ["docs/**"]})),
    ("ⓐ push 의 가지를 다른 이름으로 바꾼다", 1, "ⓐ", "vuln", lambda d: d["on"]["push"].update({"branches": ["develop"]})),
    ("ⓐ cron 을 바꾼다", 1, "ⓐ", "vuln", lambda d: d["on"]["schedule"][0].update({"cron": "0 0 1 * *"})),
    ("ⓐ schedule 에 둘째 항목을 더한다", 1, "ⓐ", "vuln", lambda d: d["on"]["schedule"].append({"cron": "0 0 1 * *"})),
    ("ⓐ on 에 workflow_run 을 더한다", 1, "ⓐ", "vuln", lambda d: d["on"].update({"workflow_run": None})),
    ("ⓐ pull_request 에 paths-ignore 를 더한다", 1, "ⓐ", "vuln", lambda d: d["on"]["pull_request"].update({"paths-ignore": ["docs/**"]})),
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
    ("⑪ 앱 스캔 step 을 앱 이미지 빌드 앞으로 옮긴다", 1, "ⓑ", "vuln", lambda d: move_vuln_step(d, SCAN_NAMES["app"], BUILD_NAMES[2])),
    ("⑪ 앱 이미지 빌드를 스캔 넷 뒤로 옮긴다", 1, "ⓑ", "vuln", lambda d: move_vuln_step(d, BUILD_NAMES[2], SCAN_NAMES["proxy"], after=True)),
    ("⑪ SBOM 보관 step 을 지운다", 1, "ⓑ", "vuln", lambda d: delete_step(d, SBOM_NAME)),
    ("⑪ 빌드와 스캔 사이에 run step 하나를 끼운다", 1, "ⓑ", "vuln", lambda d: insert_run_before(d, SCAN_NAMES["ml"])),
    ("⑪ 두 빌드 step 의 id 를 맞바꾼다", 1, "ⓑ", "vuln", swap_build_ids),
    ("⑪ build_app id 를 bootJar step 으로 옮긴다", 1, "ⓑ", "vuln", move_build_app_id),
    ("⑪ checkout 의 with 에 ref 를 더한다", 1, "ⓑ", "vuln", lambda d: edit_checkout_with(d, "ref", "436f6a16d")),
    ("⑪ SBOM 의 if-no-files-found 를 ignore 로 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_vuln_step_with(d, SBOM_NAME, "if-no-files-found", "ignore")),
    ("⑧ 새 워크플로를 지운다", 2, "", "delete", lambda d: None),
    ("⑨ 스캔 실패를 || true 로 삼킨다", 1, "ⓑ", "vuln", lambda d: edit_scan_run(d, SCAN_NAMES["ml"], " || true")),
    ("⑨ 스캔 호출을 여러 줄로 바꾼다", 1, "ⓑ", "vuln", lambda d: edit_scan_run(d, SCAN_NAMES["ml"], "\n")),
    ("⑩ permissions 를 넓힌다", 1, "ⓓ", "vuln", widen_permissions),
    ("ⓓ checkout 자격을 보존한다", 1, "ⓑ", "vuln", keep_checkout_credentials),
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
            "vuln-scan-workflow-check: OK — 트리거 · 도는 때의 꼴 · 받는 키 집합 · 모든 step 의 키 · "
            "step 열과 id · checkout/SBOM with · 스캔 집합과 그 조건식 · 시간 상한 · "
            f"빌드 조리법 · 최소 권한 · CI 분리 · 음성 대조 {passed}건 전부 기대 코드"
        )
        return 0
    except Exception as exc:
        sys.stderr.write(f"vuln-scan-workflow-check: 판정 불가: {exc}\n")
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
