import hmac
import json
import os
import re
import shlex
import subprocess
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


PORT = int(os.getenv("RUNNER_PORT", "9130"))
TOKEN = os.getenv("RUNNER_TOKEN", "")
TIMEOUT_SECONDS = int(os.getenv("RUNNER_EXECUTION_TIMEOUT_SECONDS", "8"))
MAX_REQUEST_BYTES = int(os.getenv("RUNNER_MAX_REQUEST_BYTES", "200000"))
MAX_OUTPUT_BYTES = int(os.getenv("RUNNER_MAX_OUTPUT_BYTES", "1000000"))
MAX_CONCURRENT = int(os.getenv("RUNNER_MAX_CONCURRENT", "2"))
EXECUTION_SLOTS = threading.BoundedSemaphore(MAX_CONCURRENT)

LANGUAGES = {
    "python": (os.getenv("RUNNER_PYTHON_IMAGE", "python:3.13-alpine"), ["python", "-"]),
    "javascript": (os.getenv("RUNNER_JAVASCRIPT_IMAGE", "node:22-alpine"), ["node", "-"]),
}


def java_spec(code: str) -> tuple[str, list[str]]:
    """Derive only identifiers from source; source itself is always supplied through stdin."""
    class_match = re.search(r"\bpublic\s+(?:final\s+)?class\s+([A-Za-z_$][\w$]*)", code)
    if not class_match:
        class_match = re.search(r"\bclass\s+([A-Za-z_$][\w$]*)", code)
    if not class_match:
        raise ValueError("Java 代码未找到可运行类")
    class_name = class_match.group(1)
    package_match = re.search(r"(?m)^\s*package\s+([A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*)\s*;", code)
    main_class = f"{package_match.group(1)}.{class_name}" if package_match else class_name
    source_file = shlex.quote(f"/tmp/{class_name}.java")
    trusted_main_class = shlex.quote(main_class)
    command = f"cat > {source_file} && javac -encoding UTF-8 -d /tmp {source_file} && java -cp /tmp {trusted_main_class}"
    return os.getenv("RUNNER_JAVA_IMAGE", "eclipse-temurin:21-jdk-alpine"), ["sh", "-c", command]


def docker_command(name: str, language: str, code: str) -> list[str]:
    if language == "java":
        image, command = java_spec(code)
    elif language in LANGUAGES:
        image, command = LANGUAGES[language]
    else:
        raise ValueError("不支持该代码语言")
    return [
        "docker", "run", "--rm", "-i", "--name", name,
        "--network", "none", "--ipc", "none", "--read-only",
        "--tmpfs", "/tmp:rw,nosuid,nodev,size=64m",
        "--cpus", "0.5", "--memory", "256m", "--memory-swap", "256m", "--pids-limit", "64",
        "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
        "--user", "65534:65534", image, *command,
    ]


def execute(language: str, code: str) -> dict:
    if not EXECUTION_SLOTS.acquire(blocking=False):
        raise RunnerBusyError()
    name = f"coding-assistant-{uuid.uuid4().hex}"
    try:
        return execute_container(name, language, code)
    finally:
        EXECUTION_SLOTS.release()


def execute_container(name: str, language: str, code: str) -> dict:
    command = docker_command(name, language, code)
    started = time.monotonic()
    process = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    output = {"stdout": bytearray(), "stderr": bytearray()}
    output_limited = threading.Event()
    lock = threading.Lock()

    def read_stream(stream, key: str) -> None:
        while chunk := stream.read(4096):
            with lock:
                used = len(output["stdout"]) + len(output["stderr"])
                remaining = max(0, MAX_OUTPUT_BYTES - used)
                output[key].extend(chunk[:remaining])
                if len(chunk) > remaining:
                    output_limited.set()
                    return

    readers = [
        threading.Thread(target=read_stream, args=(process.stdout, "stdout"), daemon=True),
        threading.Thread(target=read_stream, args=(process.stderr, "stderr"), daemon=True),
    ]
    for reader in readers:
        reader.start()
    try:
        process.stdin.write(code.encode("utf-8"))
        process.stdin.close()
    except BrokenPipeError:
        pass

    timed_out = False
    deadline = started + TIMEOUT_SECONDS
    while process.poll() is None:
        if output_limited.is_set() or time.monotonic() >= deadline:
            timed_out = not output_limited.is_set()
            try:
                subprocess.run(["docker", "rm", "-f", name], stdout=subprocess.DEVNULL,
                               stderr=subprocess.DEVNULL, timeout=3)
            except subprocess.TimeoutExpired:
                pass
            try:
                process.wait(timeout=2)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=1)
            break
        time.sleep(0.02)
    for reader in readers:
        reader.join(timeout=1)

    return {
        "stdout": output["stdout"].decode("utf-8", errors="replace"),
        "stderr": output["stderr"].decode("utf-8", errors="replace"),
        "exitCode": None if timed_out else process.returncode,
        "durationMs": round((time.monotonic() - started) * 1000),
        "timedOut": timed_out,
        "outputLimited": output_limited.is_set(),
    }


class RunnerBusyError(Exception):
    pass


def ensure_images() -> None:
    images = {image for image, _ in LANGUAGES.values()}
    images.add(os.getenv("RUNNER_JAVA_IMAGE", "eclipse-temurin:21-jdk-alpine"))
    for image in images:
        inspected = subprocess.run(["docker", "image", "inspect", image], stdout=subprocess.DEVNULL,
                                   stderr=subprocess.DEVNULL)
        if inspected.returncode != 0:
            subprocess.run(["docker", "pull", image], check=True)


class Handler(BaseHTTPRequestHandler):
    server_version = "CodingAssistantRunner/1.0"

    def do_GET(self) -> None:
        if self.path == "/health":
            self.respond(200, {"status": "UP"})
        else:
            self.respond(404, {"message": "Not found"})

    def do_POST(self) -> None:
        if self.path != "/run":
            self.respond(404, {"message": "Not found"})
            return
        if not TOKEN or not hmac.compare_digest(self.headers.get("X-Runner-Token", ""), TOKEN):
            self.respond(401, {"message": "Unauthorized"})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length <= 0 or length > MAX_REQUEST_BYTES:
                raise ValueError("请求内容超过限制")
            payload = json.loads(self.rfile.read(length))
            language, code = payload.get("language"), payload.get("code")
            if not isinstance(language, str) or not isinstance(code, str) or not code.strip():
                raise ValueError("无效的运行请求")
            self.respond(200, execute(language, code))
        except (ValueError, json.JSONDecodeError) as exception:
            self.respond(400, {"message": str(exception)})
        except RunnerBusyError:
            self.respond(429, {"message": "Runner is busy"})
        except Exception:
            self.respond(500, {"message": "Runner execution failed"})

    def log_message(self, format: str, *args) -> None:
        # 不记录请求体和 Token，仅保留 HTTP 路径与状态。
        print(f"{self.address_string()} - {format % args}")

    def respond(self, status: int, payload: dict) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    if not TOKEN:
        raise SystemExit("RUNNER_TOKEN is required")
    ensure_images()
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
