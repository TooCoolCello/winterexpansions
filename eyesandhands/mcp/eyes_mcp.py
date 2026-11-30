#!/usr/bin/env python3
"""Eyes & Hands: the MCP server (stdio) in front of the in-game bridge. Standard library only.

    python eyes_mcp.py                      serve MCP over stdio (what .mcp.json starts)
    python eyes_mcp.py call <tool> [json]   run one tool and print its JSON (scripts, debugging)
    python eyes_mcp.py selftest             pipe an MCP handshake through the stdio loop and check every tool's schema

The bridge (the eyesandhands mod) answers on 127.0.0.1 with a token; both are read from <game dir>/eyesandhands.json,
which the game writes when it starts. Everything specific to the host project is an environment variable:

    EYES_ROOT        the project folder (default: two folders above this file)
    EYES_GAME_DIR    the run's game directory, relative to the root (default run-eyes)
    EYES_LAUNCH      the command that starts the game and returns when it closes
    EYES_BUILD       the command game_restart builds with
    EYES_BUSY        text in a java command line that means "a game of this project is running" (the Gradle wrapper of
                     the root always counts)
    EYES_SYNC        src>dst pairs (';' between pairs) copied by reload_resources before the reload
    EYES_SYNC_SKIP   file patterns the copy leaves out (',' between patterns)
    EYES_CAM_DIR     the camera client's game directory in a shooting session (default run-trailer)
"""
import datetime
import filecmp
import fnmatch
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

NT = os.name == "nt"
GRADLEW = ".\\gradlew.bat" if NT else "./gradlew"   # cmd may not search the current folder by itself
ROOT = Path(os.environ.get("EYES_ROOT") or Path(__file__).resolve().parents[2])
GAME_DIR = ROOT / os.environ.get("EYES_GAME_DIR", "run-eyes")
LAUNCH = os.environ.get("EYES_LAUNCH", GRADLEW + " runClientEyes --console=plain")
BUILD = os.environ.get("EYES_BUILD", GRADLEW + " build --console=plain")
BUSY = os.environ.get("EYES_BUSY", "")
SYNC = os.environ.get("EYES_SYNC", "src/main/resources>build/resources/main")
SYNC_SKIP = [p for p in os.environ.get("EYES_SYNC_SKIP", "*.bbmodel").split(",") if p]

# A multiplayer session (D376): a dedicated server and up to four clients, each its own JVM, game directory and bridge.
SERVER_DIR = ROOT / os.environ.get("EYES_SERVER_DIR", "run")
SERVER_LAUNCH = os.environ.get("EYES_SERVER_LAUNCH", GRADLEW + " runServer --console=plain -PeyesServer")
JOIN = os.environ.get("EYES_JOIN", "localhost:25565")
CLIENTS = ["a", "b", "c", "d"]           # a is the singleplayer client's own run-eyes; player Eyes, then EyesB ...
CAM = "cam"                              # a shooting session's camera client (D382): player Camera, a spectator, 1920x1080
CAM_DIR = os.environ.get("EYES_CAM_DIR", "run-trailer")   # its game directory: the capture instance (Iris, shader packs)
CAM_WINDOW = "1920x1080"
COPY_MARK = "eyes_copy.txt"              # in a server world that game_launch copied from world_from: it may be replaced
MEMBERS = CLIENTS + [CAM, "server"]
SERVER_ROUTES = {"status", "command", "block_info", "stop"}   # what the server's bridge answers of the tools' routes
CLIENT_GB = 4                            # free memory a client needs to start (its game at -Xmx3G and its Gradle client)
SERVER_GB = 4

STATE_DIR = GAME_DIR / "eyes"            # screenshots (shots/), the launcher's logs and its last arguments
LAUNCH_LOG = STATE_DIR / "launch.log"
LAST_LAUNCH = STATE_DIR / "launch.json"  # the session: {world, background, clients (0: singleplayer), window}
FIXED_WORLD = "eyes_test"                # the one save game_launch may delete (ServerWork.FIXED in the mod)

_launchers = {}                          # member -> the Popen of its game, for the ones this process started
_http = urllib.request.build_opener(urllib.request.ProxyHandler({}))   # never through a proxy: it is 127.0.0.1


class ToolError(Exception):
    pass


# ---- members ------------------------------------------------------------------------------------------------------------

def member(client):
    m = (client or "a").lower()
    if m not in MEMBERS:
        raise ToolError("client: one of %s" % ", ".join(MEMBERS))
    return m


def session_clients(s):
    """The client members of the session s: its actors, then its camera."""
    return CLIENTS[:s["clients"]] + ([CAM] if s.get("camera") else [])


def game_dir(m):
    if m == CAM:
        return ROOT / CAM_DIR
    return SERVER_DIR if m == "server" else GAME_DIR if m == "a" else GAME_DIR.with_name("%s-%s" % (GAME_DIR.name, m))


def launch_log(m):
    return LAUNCH_LOG if m == "a" else STATE_DIR / ("launch_%s.log" % m)


def session():
    last = {"world": FIXED_WORLD, "background": True, "clients": 0, "window": None, "camera": False}
    try:
        last.update(json.loads(LAST_LAUNCH.read_text(encoding="utf-8")))
    except (OSError, ValueError):
        pass
    return last


def multiplayer():
    """The running multiplayer session's settings, or None (singleplayer, or nothing running)."""
    s = session()
    if s.get("clients"):
        t = token_file("server")
        if t and alive(t["pid"]):
            return s
    return None


# ---- the bridge ---------------------------------------------------------------------------------------------------------

def token_file(m="a"):
    try:
        return json.loads((game_dir(m) / "eyesandhands.json").read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None


def bridge(route, args=None, timeout=90, m="a"):
    if m == "server" and route not in SERVER_ROUTES:
        raise ToolError("the server has no screen, camera or hands: give a client (a, b, c, d)")
    t = token_file(m)
    if not t:
        raise ToolError("%s is not running (no %s): call game_launch" % ("the game" if m == "a" else "member " + m, game_dir(m).name + "/eyesandhands.json"))
    req = urllib.request.Request("http://127.0.0.1:%d/%s" % (t["port"], route), data=json.dumps(args or {}).encode("utf-8"),
                                 headers={"X-Eyes-Token": t["token"], "Content-Type": "application/json"}, method="POST")
    try:
        with _http.open(req, timeout=timeout) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        try:
            message = json.loads(e.read().decode("utf-8")).get("error")
        except ValueError:
            message = None
        raise ToolError(message or "the bridge answered HTTP %d" % e.code)
    except (urllib.error.URLError, OSError) as e:
        raise ToolError("the bridge does not answer (%s): the game may be starting, stopping or gone; see game_status" % getattr(e, "reason", e))


def passthrough(route, timeout=90):
    def call(client=None, **args):
        return bridge(route, args, timeout, member(client))
    return call


# ---- processes ----------------------------------------------------------------------------------------------------------

def java_processes():
    """[(pid, command line)] of every java process."""
    if NT:
        ps = 'Get-CimInstance Win32_Process | Where-Object Name -match "^javaw?\\.exe$" | ForEach-Object { "$($_.ProcessId)`t$($_.CommandLine)" }'
        out = subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps], capture_output=True, text=True, timeout=60).stdout
    else:
        out = subprocess.run(["ps", "-eo", "pid=,args="], capture_output=True, text=True, timeout=60).stdout
    found = []
    for line in out.splitlines():
        m = re.match(r"\s*(\d+)\s+(.*)", line)
        if m:
            found.append((int(m.group(1)), m.group(2)))
    return found


def busy_pids():
    """A Gradle client of this project, or a game of it: one run at a time."""
    wrapper = (ROOT / "gradle/wrapper/gradle-wrapper.jar").as_posix().lower()
    extra = BUSY.lower()
    return [pid for pid, cmd in java_processes()
            if wrapper in cmd.lower().replace("\\", "/") or (extra and extra in cmd.lower())]


def alive(pid):
    if NT:
        out = subprocess.run(["tasklist", "/FI", "PID eq %d" % pid, "/NH", "/FO", "CSV"], capture_output=True, text=True, timeout=30).stdout
        return '"%d"' % pid in out
    try:
        os.kill(pid, 0)
        return True
    except OSError:
        return False


def kill(pid):
    if NT:
        subprocess.run(["taskkill", "/PID", str(pid), "/F"], capture_output=True, timeout=30)
    else:
        try:
            os.kill(pid, 9)
        except OSError:
            pass


def free_gb():
    """Free physical memory in GB (None when it cannot be read)."""
    try:
        if NT:
            ps = "(Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory"
            out = subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps], capture_output=True, text=True, timeout=60).stdout
            return round(int(out.strip()) / 1024 / 1024, 1)
        with open("/proc/meminfo") as f:
            kb = next(int(line.split()[1]) for line in f if line.startswith("MemAvailable"))
        return round(kb / 1024 / 1024, 1)
    except (OSError, ValueError, StopIteration, subprocess.SubprocessError):
        return None


def memory_mb(pids):
    """{pid: its working set in MB} of these processes."""
    if not pids:
        return {}
    try:
        if NT:
            ps = "Get-Process -Id %s -ErrorAction SilentlyContinue | ForEach-Object { \"$($_.Id) $($_.WorkingSet64)\" }" % ",".join(map(str, pids))
            out = subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps], capture_output=True, text=True, timeout=60).stdout
            return {int(p): round(int(b) / 1048576) for p, b in (line.split() for line in out.splitlines() if line.strip())}
        out = subprocess.run(["ps", "-o", "pid=,rss=", "-p", ",".join(map(str, pids))], capture_output=True, text=True, timeout=60).stdout
        return {int(p): round(int(k) / 1024) for p, k in (line.split() for line in out.splitlines() if line.strip())}
    except (OSError, ValueError, subprocess.SubprocessError):
        return {}


def tail(path, lines=30, grep=None, width=300):
    try:
        with open(path, "rb") as f:
            f.seek(0, 2)
            f.seek(max(0, f.tell() - 512 * 1024))
            text = f.read().decode("utf-8", "replace")
    except OSError:
        return []
    rows = text.splitlines()
    if grep:
        try:
            pattern = re.compile(grep, re.IGNORECASE)
        except re.error as e:
            raise ToolError("grep is not a regular expression: %s" % e)
        rows = [r for r in rows if pattern.search(r)]
    return [r if len(r) <= width else r[:width] + "..." for r in rows[-lines:]]


# ---- the launcher ---------------------------------------------------------------------------------------------------------

def seed_game_dir(d=GAME_DIR):
    """A client run's own options: no pause when unfocused, no inactivity frame limit, no first-run screens, no sound."""
    (d / "config").mkdir(parents=True, exist_ok=True)
    options = d / "options.txt"
    fresh = not options.exists()
    rows = [] if fresh else options.read_text(encoding="utf-8").splitlines()
    wanted = {"pauseOnLostFocus": "false",
              "inactivityFpsLimit": '"minimized"'}   # 1.21.2 and later; 1.21.1 has no such limit and drops the line
    if fresh:
        # 3955 = 1.21.1's data version; a newer game upgrades the file
        rows = ["version:3955"]
        wanted.update({"onboardAccessibility": "false", "tutorialStep": "none", "skipMultiplayerWarning": "true",
                       "joinedFirstServer": "true", "narrator": "0", "soundCategory_master": "0.0"})
    rows = [r for r in rows if r.split(":", 1)[0] not in wanted] + ["%s:%s" % kv for kv in wanted.items()]
    options.write_text("\n".join(rows) + "\n", encoding="utf-8")
    # FML's early window would exist (focused) before the bridge's unfocused-window mixin can act
    fml = d / "config" / "fml.toml"
    if fml.exists():
        text = fml.read_text(encoding="utf-8")
        fixed = re.sub(r"(?m)^(\s*earlyWindowControl\s*=\s*)true", r"\1false", text)
        if fixed != text:
            fml.write_text(fixed, encoding="utf-8")
    else:
        fml.write_text("earlyWindowControl = false\n", encoding="utf-8")


def member_status(m):
    t = token_file(m)
    if not t or not alive(t["pid"]):
        state = {"running": False}
        p = _launchers.get(m)
        if p is not None and p.poll() is None:
            state["starting"] = True
        return state
    try:
        status = bridge("status", timeout=45, m=m)
    except ToolError as e:
        return {"running": True, "ready": False, "note": str(e)}
    status["running"] = True
    return status


def game_status(client=None):
    s = multiplayer()
    if s is None or client:
        return member_status(member(client))
    members = {m: member_status(m) for m in ["server"] + session_clients(s)}
    pids = {m: token_file(m)["pid"] for m in members if members[m].get("running") and token_file(m)}
    mem = memory_mb(list(pids.values()))
    for m, pid in pids.items():
        members[m]["memory_mb"] = mem.get(pid)
    return {"multiplayer": True, "clients": s["clients"], "camera": bool(s.get("camera")), "members": members, "free_gb": free_gb()}


def wait_ready(wait_s, m="a"):
    deadline = time.time() + wait_s
    while True:
        p = _launchers.get(m)
        if p is not None and p.poll() is not None and not token_file(m):
            raise ToolError("%s: the launch command ended (exit %s). Last lines of %s:\n%s" % (m, p.returncode, launch_log(m), "\n".join(tail(launch_log(m), 15))))
        if token_file(m):
            status = member_status(m)
            if status.get("ready"):
                return status
        if time.time() >= deadline:
            return {"running": bool(token_file(m)), "ready": False, "starting": True,
                    "note": "%s not ready after %d s: call game_status to keep waiting; the launcher's log is %s" % (m, wait_s, launch_log(m))}
        time.sleep(1)


def start(m, cmd):
    """The member's game, started in the background through Gradle; its stale token file goes first (a dead port)."""
    (game_dir(m) / "eyesandhands.json").unlink(missing_ok=True)
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    flags = (subprocess.CREATE_NEW_PROCESS_GROUP | subprocess.CREATE_NO_WINDOW) if NT else 0
    with open(launch_log(m), "wb") as log:
        _launchers[m] = subprocess.Popen(cmd, shell=True, cwd=ROOT, stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT,
                                         creationflags=flags, start_new_session=not NT)


def delete_fixed_save(saves):
    """The fixed test world in `saves`, deleted; never anything outside it. True when there was one."""
    save = (saves / FIXED_WORLD).resolve()
    if save.parent != saves.resolve():
        raise ToolError("refusing to delete %s: not inside %s" % (save, saves))
    if save.is_dir():
        shutil.rmtree(save)
        return True
    return False


def start_client(m, background, window, wait_s, names=None, camera_name=None):
    seed_game_dir(game_dir(m))
    if m == CAM:
        cam = " -PeyesDir=%s -PeyesName=%s" % (CAM_DIR, camera_name or "Camera")
    else:   # an actor's own name (D383); without one: Eyes, EyesB ... (build.gradle)
        cam = " -PeyesName=%s" % names[CLIENTS.index(m)] if names and CLIENTS.index(m) < len(names) else ""
    start(m, '%s -PeyesClient=%s "-PeyesJoin=%s" -PeyesWindow=%s%s%s' % (LAUNCH, m, JOIN, CAM_WINDOW if m == CAM else window,
                                                                      "" if background else " -PeyesForeground", cam))
    return wait_ready(wait_s, m)


def copy_world(world_from, world):
    """The save world_from, copied to the server's folder as its world: the session never changes the original.
    Only an earlier copy is replaced (COPY_MARK): run/world and any other folder there are refused."""
    src, dst = (ROOT / world_from).resolve(), SERVER_DIR / world
    if not (src / "level.dat").is_file():
        raise ToolError("world_from: no save at %s (no level.dat)" % src)
    if dst.exists():
        if not (dst / COPY_MARK).is_file():
            raise ToolError("%s is there and is not a copy made by game_launch: give another world name" % dst)
        shutil.rmtree(dst)
    shutil.copytree(src, dst, ignore=shutil.ignore_patterns("session.lock"))
    (dst / COPY_MARK).write_text("copied from %s by eyes_mcp.py game_launch (world_from); the next such launch replaces it\n" % src, encoding="utf-8")


def game_launch(world=FIXED_WORLD, fresh=True, background=True, wait_s=180, clients=0, client=None, window=None, camera=False, world_from=None,
                names=None, camera_name=None):
    if not re.fullmatch(r"[A-Za-z0-9_.-]+", world or ""):
        raise ToolError("world: letters, digits, _ . - only")
    if client:   # one more client in the running multiplayer session
        m = member(client)
        s = multiplayer()
        if s is None or m not in CLIENTS:
            raise ToolError("client adds a client (b, c, d) to a running multiplayer session: start one with clients first")
        if CLIENTS.index(m) != s["clients"]:
            raise ToolError("the next client of this session is %s" % (CLIENTS[s["clients"]] if s["clients"] < len(CLIENTS) else "none: four is the most"))
        gb = free_gb()
        if gb is not None and gb < CLIENT_GB:
            raise ToolError("%.1f GB of memory free: a client needs %d" % (gb, CLIENT_GB))
        status = start_client(m, s["background"], s["window"], wait_s, s.get("names"), s.get("camera_name"))
        s["clients"] += 1
        LAST_LAUNCH.write_text(json.dumps(s), encoding="utf-8")
        return status
    if not 0 <= clients <= len(CLIENTS):
        raise ToolError("clients: 1 to %d for a multiplayer session, 0 (default) for singleplayer" % len(CLIENTS))
    if (camera or world_from) and not clients:
        raise ToolError("camera and world_from belong to a multiplayer session: give clients (1-4)")
    if (names or camera_name) and not clients:
        raise ToolError("names and camera_name belong to a multiplayer session: give clients (1-4)")
    players = list(names or []) + ([camera_name] if camera_name else [])
    if any(not re.fullmatch(r"[A-Za-z0-9_]{3,16}", str(n)) for n in players) or len(set(players)) != len(players) or len(names or []) > len(CLIENTS):
        raise ToolError("names: up to four different player names (3-16 letters, digits or _), camera_name another")
    if camera and game_dir(CAM) == GAME_DIR:
        raise ToolError("EYES_GAME_DIR is the camera's own directory (%s): start the session with the actors' (run-eyes)" % CAM_DIR)
    window = window or ("854x480" if camera else "1280x720" if clients else "1920x1080")
    if not re.fullmatch(r"\d{3,4}x\d{3,4}", window):
        raise ToolError("window: WIDTHxHEIGHT, e.g. 1280x720")
    running = multiplayer() if clients else None
    t = token_file()
    if running or (not clients and t and alive(t["pid"])):
        status = game_status() if clients else wait_ready(wait_s)
        status["note"] = "the game was already running"
        return status
    pids = busy_pids()
    if pids:
        raise ToolError("a Gradle or game run of this project is still going (pid %s): one run at a time" % " ".join(map(str, pids)))
    if clients:
        gb = free_gb()
        need = SERVER_GB + CLIENT_GB * (clients + bool(camera))
        if gb is not None and gb < need:
            raise ToolError("%.1f GB of memory free: a server and %d clients need about %d" % (gb, clients + bool(camera), need))
    if world_from and (fresh or not (SERVER_DIR / world).exists()):
        copy_world(world_from, world)
    deleted = fresh and world == FIXED_WORLD and delete_fixed_save(SERVER_DIR if clients else GAME_DIR / "saves")
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    LAST_LAUNCH.write_text(json.dumps({"world": world, "background": background, "clients": clients, "window": window, "camera": bool(camera),
                                       "names": names, "camera_name": camera_name}), encoding="utf-8")
    if not clients:
        seed_game_dir()
        size = window.split("x")
        start("a", '%s "-PeyesWorld=%s"%s%s' % (LAUNCH, world, "" if background else " -PeyesForeground",
                                                 "" if window == "1920x1080" else " -PeyesWindow=%sx%s" % tuple(size)))
        status = wait_ready(wait_s)
        status["deleted_old_save"] = deleted
        return status
    # the server first (its bridge answers once it takes players), then each client in turn: Gradle clients of one
    # project are not configured at once, and each joins a server that is ready
    # the server's bridge knows the session's players by name: who is the camera (a spectator), who is deopped at the end
    start("server", '%s "-PeyesWorld=%s"%s%s' % (SERVER_LAUNCH, world, ' "-PeyesPlayers=%s"' % ",".join(names) if names else "",
                                                 " -PeyesCamera=%s" % camera_name if camera_name else ""))
    members = {"server": wait_ready(wait_s, "server")}
    for m in CLIENTS[:clients] + ([CAM] if camera else []):   # the camera last: the heaviest, and its actors are there
        if not members[list(members)[-1]].get("ready"):
            break
        members[m] = start_client(m, background, window, wait_s, names, camera_name)
    return {"multiplayer": True, "clients": clients, "camera": bool(camera), "members": members, "deleted_old_save": deleted, "free_gb": free_gb()}


def stop_member(m):
    t = token_file(m)
    result = {"stopped": True, "killed": False}
    if t and alive(t["pid"]):
        try:
            bridge("stop", timeout=20, m=m)
        except ToolError:
            pass
        deadline = time.time() + 30
        while alive(t["pid"]) and time.time() < deadline:
            time.sleep(0.5)
        if alive(t["pid"]):
            kill(t["pid"])
            result["killed"] = True
    else:
        result["note"] = "it was not running"
    (game_dir(m) / "eyesandhands.json").unlink(missing_ok=True)
    return result


def wait_not_busy(result):
    # the Gradle clients that started the games end a moment after them: the next build must not find them "busy"
    deadline = time.time() + 30
    while time.time() < deadline:
        pids = busy_pids()
        if not pids:
            break
        time.sleep(1)
    else:
        result["still_busy_pids"] = pids
    return result


def game_stop(client=None):
    s = multiplayer()
    if s is None:
        if client and member(client) != "a":
            raise ToolError("no multiplayer session is running")
        return wait_not_busy(stop_member("a"))
    if client and member(client) != "server":   # one client leaves; the session goes on
        m = member(client)
        result = stop_member(m)
        if m == CAM or CLIENTS.index(m) == s["clients"] - 1:
            s.update({"camera": False} if m == CAM else {"clients": s["clients"] - 1})
            LAST_LAUNCH.write_text(json.dumps(s), encoding="utf-8")
        else:
            result["note"] = "a client before the last stopped: game_launch adds clients after the last one only"
        return result
    # the whole session: the clients first (they would sit on a "lost connection" screen), then the server
    result = {m: stop_member(m) for m in CLIENTS + [CAM] if token_file(m)}
    result["server"] = stop_member("server")
    return wait_not_busy({"stopped": True, "members": result})


def game_restart(fresh=False, build=True, wait_s=180):
    last = session()
    running = multiplayer()
    stopped = game_stop()
    if stopped.get("still_busy_pids"):
        raise ToolError("the game stopped but a Gradle run is still going (pid %s)" % stopped["still_busy_pids"])
    built = None
    if build:
        start_s = time.time()
        p = subprocess.run(BUILD, shell=True, cwd=ROOT, stdin=subprocess.DEVNULL, capture_output=True, text=True, errors="replace")
        out = (p.stdout + p.stderr).strip().splitlines()
        if p.returncode != 0:
            raise ToolError("the build failed (exit %d), the game was not started again:\n%s" % (p.returncode, "\n".join(out[-40:])))
        built = {"seconds": round(time.time() - start_s), "last_line": out[-1][:300] if out else ""}
    status = game_launch(world=last["world"], fresh=fresh, background=last["background"], wait_s=wait_s,
                         clients=last["clients"] if running else 0, window=last["window"], camera=bool(running and last.get("camera")),
                         names=last.get("names") if running else None, camera_name=last.get("camera_name") if running else None)
    status["build"] = built
    return status


# ---- resources and logs -------------------------------------------------------------------------------------------------

def sync_resources():
    """Stands in for processResources (no Gradle task runs beside the game): files that differ go from src to dst."""
    copied = []
    for pair in filter(None, SYNC.split(";")):
        src, dst = (ROOT / p.strip() for p in pair.split(">", 1))
        if not src.is_dir() or not dst.is_dir():
            continue
        for folder, _, names in os.walk(src):
            for name in names:
                if any(fnmatch.fnmatch(name, p) for p in SYNC_SKIP):
                    continue
                a = Path(folder) / name
                b = dst / a.relative_to(src)
                sa = a.stat()
                if b.exists():
                    sb = b.stat()
                    # same size and not newer: the same file. Newer with the same size: only its bytes can tell
                    if sa.st_size == sb.st_size and (sa.st_mtime <= sb.st_mtime or filecmp.cmp(a, b, shallow=False)):
                        continue
                b.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(a, b)
                copied.append(a.relative_to(src).as_posix())
    return copied


def reload_resources(sync=True, client=None):
    m = member(client)
    copied = sync_resources() if sync else []
    result = bridge("reload_resources", timeout=330, m=m)
    result["synced"] = len(copied)
    if copied:
        result["synced_files"] = copied[:10]
    return result


def log_tail(lines=30, grep=None, client=None):
    log = game_dir(member(client)) / "logs" / "latest.log"
    return {"log": str(log), "lines": tail(log, int(lines), grep)}


# ---- the camera rig (D382) ------------------------------------------------------------------------------------------------

def cam_load(path, client=None):
    if isinstance(path, str):   # a file, relative to the project (trailer/paths/<shot>.json)
        try:
            path = json.loads((ROOT / path).read_text(encoding="utf-8"))
        except OSError as e:
            raise ToolError("cannot read the path file: %s" % e)
        except ValueError as e:
            raise ToolError("the path file is not JSON: %s" % e)
    return bridge("cam_load", {"path": path}, m=member(client))


def world_freeze(time=None, weather="clear", daylight_cycle=False, random_ticks=False, client=None):
    if not re.fullmatch(r"[a-z0-9]+", str(time if time is not None else 0)) or weather not in ("clear", "rain", "thunder"):
        raise ToolError("time: ticks or day, noon, night, midnight; weather: clear, rain or thunder")
    m = member(client)
    cmds = (["time set %s" % time] if time is not None else []) + [
        "gamerule doDaylightCycle %s" % ("true" if daylight_cycle else "false"), "gamerule doWeatherCycle false",
        "weather %s 1000000" % weather, "gamerule randomTickSpeed %d" % (3 if random_ticks else 0)]
    return {"ran": [{"cmd": c, "ok": bridge("command", {"cmd": c}, m=m).get("ok")} for c in cmds]}


def preload(path, settle_ticks=40, step_s=0.5, client=None):
    m = member(client)
    loaded = cam_load(path, client)
    start, length = loaded["start"], loaded["duration"]
    steps = max(1, min(200, int(length / max(0.05, step_s) + 0.999)))
    began = time.time()
    for i in range(steps + 1):   # the camera stands at each place until the sections in its view are built
        bridge("cam_goto", {"t": start + length * i / steps, "settle_frames": 1}, m=m)
    bridge("cam_goto", {"t": start}, m=m)
    bridge("wait_ticks", {"ticks": int(settle_ticks)}, m=m)
    return {"visited": steps + 1, "seconds": round(time.time() - began, 1), "settle_ticks": int(settle_ticks), "holding_at": start,
            "duration": length, "bounds": loaded["bounds"]}


# ---- the tools ------------------------------------------------------------------------------------------------------------

CLIENT = {"type": "string", "enum": MEMBERS,
          "description": "Which member of a multiplayer session (D376): a (default), b, c, d, cam (a shooting session's camera "
                         "client, D382), or server (command, block_info, log_tail, game_status, game_stop only). Singleplayer: leave it out."}


def schema(props=None, required=()):
    return {"type": "object", "properties": dict(props or {}, client=CLIENT), "required": list(required), "additionalProperties": False}


XYZ = {"type": "array", "items": {"type": "number"}, "minItems": 3, "maxItems": 3}
FACE = {"type": "string", "enum": ["down", "up", "north", "south", "west", "east"],
        "description": "The face to click (default: the one towards the player when in reach, else up)."}
CAMERA = {
    "orbit": {"type": "object", "description": "Look at a point from a distance: {block:[x,y,z] (its centre) or target:[x,y,z], distance (5), yaw (180), pitch (30)}. "
                                              "The eye sits `distance` behind the target along the view direction.",
              "properties": {"block": XYZ, "target": XYZ, "distance": {"type": "number"}, "yaw": {"type": "number"}, "pitch": {"type": "number"}}},
    "pos": dict(XYZ, description="Where the eye goes."),
    "look_at": dict(XYZ, description="Turn the eye to this point."),
    "yaw": {"type": "number", "description": "0 looks south (+z), 90 west, 180 north, -90 east. To see a block's south face, look north: 180."},
    "pitch": {"type": "number", "description": "0 level, 90 straight down, -90 straight up."},
}

TOOLS = [
    ("game_launch", "Start the game (runClientEyes) in its own game directory and wait until the player is in the test world. "
                    "With clients (1-4): a multiplayer session instead, runServer (world run/eyes_test) and that many clients joining it "
                    "(a = player Eyes, b = EyesB ...; 1280x720 each), started in turn; camera and world_from make it a shooting "
                    "session. With client: add the next client to a running "
                    "session. One Gradle or game run at a time: fails if another is alive. Returns game_status, or starting:true after wait_s.",
     schema({"world": {"type": "string", "description": "Save to open (default eyes_test: superflat, creative, noon, created when missing)."},
             "fresh": {"type": "boolean", "description": "Delete the eyes_test save first so the world starts empty (default true). Other saves are never deleted."},
             "background": {"type": "boolean", "description": "Unfocused window behind the others (default true)."},
             "wait_s": {"type": "integer", "description": "Seconds to wait for ready, per member (default 180)."},
             "clients": {"type": "integer", "description": "1-4: a multiplayer session against a dedicated server (about 4 GB free memory each). Default 0: singleplayer."},
             "window": {"type": "string", "description": "The clients' window, WIDTHxHEIGHT (default 1920x1080 in singleplayer, 1280x720 in multiplayer, "
                                                         "854x480 for the actors of a session with a camera)."},
             "camera": {"type": "boolean", "description": "With clients: also the camera client `cam` (D382), last: the capture instance (run-trailer: Iris, "
                                                          "shader packs), 1920x1080, player Camera, a spectator no other client sees."},
             "world_from": {"type": "string", "description": "With clients: a save folder, relative to the project (run-trailer/saves/trailer_set), copied to the "
                                                             "server as `world` before it starts (fresh:false keeps the copy from last time). The original is never changed."},
             "names": {"type": "array", "items": {"type": "string"}, "maxItems": 4,
                       "description": "With clients: the players' names, a to d (default Eyes, EyesB, EyesC, EyesD). The trailer's actors: "
                                      "[\"Ace\", \"Jinx\", \"Duke\", \"Stax\"] (trailer/hooks.md)."},
             "camera_name": {"type": "string", "description": "With camera: the camera client's player name (default Camera)."}}),
     game_launch),
    ("game_stop", "Stop the game cleanly (the world saves); kills it only if it has not exited after 30 s. A multiplayer session: every "
                  "client, then the server; with client: that client only (server: the whole session).", schema(), game_stop),
    ("game_status", "running, ready, world, pos (feet), eye, yaw, pitch, the open screen's class, GUI size and scale, focused, fps. "
                    "A multiplayer session without client: every member's status and memory, and the free memory.", schema(), game_status),
    ("game_restart", "For Java changes: stop, build, start again in the same world, wait until ready. A failed build is returned and the game stays stopped.",
     schema({"fresh": {"type": "boolean", "description": "Start from an empty eyes_test (default false: keep what was built)."},
             "build": {"type": "boolean", "description": "Run the build first (default true)."},
             "wait_s": {"type": "integer"}}), game_restart),
    ("screenshot", "Save a PNG of a fully rendered frame and return its path (read the file to see it). Default 960 px wide. "
                   "Camera arguments move the player first (this leaves a seat or screen: omit them while one is open).",
     schema(dict(CAMERA, name={"type": "string", "description": "File name without .png."},
                 hide_hud={"type": "boolean", "description": "Hide the HUD and hand for this picture."},
                 width={"type": "integer", "description": "Picture width in pixels (default 960; 0 = the window's own pixels)."},
                 crop={"type": "array", "items": {"type": "number"}, "minItems": 4, "maxItems": 4, "description": "[x, y, w, h] in GUI pixels (see game_status gui)."},
                 settle_frames={"type": "integer", "description": "Whole frames to wait before the picture (default 2, 5 after a camera move)."})),
     passthrough("screenshot")),
    ("screenshot_sequence", "Motion in ONE picture: N frames of the current view at a fixed interval on a contact sheet, each with its number and "
                            "time (\"3 +10t\"), plus how much moved as numbers (motion.per_step: mean pixel change 0-255 from each frame to the "
                            "next; changed_pct; box: where, in GUI pixels, fits `crop`). Read the numbers first; view the sheet only to judge "
                            "the look. Small by default (8 frames, 240 px each). No camera arguments: set the view first.",
     schema({"name": {"type": "string", "description": "File name without .png."},
             "frames": {"type": "integer", "description": "How many, 2 to 32 (default 8)."},
             "every_ticks": {"type": "integer", "description": "Client ticks between frames (default 5; 20 a second)."},
             "every_ms": {"type": "integer", "description": "Milliseconds between frames, instead of every_ticks (for motion faster than a tick)."},
             "width": {"type": "integer", "description": "Width of one frame in pixels (default 240)."},
             "crop": {"type": "array", "items": {"type": "number"}, "minItems": 4, "maxItems": 4, "description": "[x, y, w, h] in GUI pixels: only this part of each frame."},
             "columns": {"type": "integer", "description": "Frames in a row of the sheet (default 4)."},
             "heatmap": {"type": "boolean", "description": "Add a last cell that shows where it moved: black, red, yellow, white over the dimmed first frame (default false)."},
             "hide_hud": {"type": "boolean", "description": "Hide the HUD and hand for the sequence."}}),
     passthrough("screenshot_sequence", timeout=150)),
    ("camera_set", "Move the player's eye: orbit a point, or pos with look_at or yaw/pitch, or turn in place. The player flies, so it stays put.",
     schema(CAMERA), passthrough("camera_set")),
    ("command", "Run a command as the player with cheats (permission 4) on the server; returns ok, result and the output lines. "
                "client: server runs it as the server itself (no player).",
     schema({"cmd": {"type": "string", "description": "With or without the leading slash."}}, ["cmd"]), passthrough("command")),
    ("reload_resources", "F3+T. First copies changed files from the resource sources to where the dev game reads them, then reloads and "
                         "returns only when the reload has fully finished.",
     schema({"sync": {"type": "boolean", "description": "Copy changed source resources first (default true)."}}), reload_resources),
    ("block_info", "The block state at a position and, if it has one, its block entity's type and saved data (SNBT, cut at max_chars).",
     schema({"pos": XYZ, "max_chars": {"type": "integer", "description": "Default 1500."}}, ["pos"]), passthrough("block_info")),
    ("screen_inspect", "The open screen as text: class, title, size and every widget (type, label, rect [x,y,w,h] in GUI pixels; active, visible and "
                       "focused only when notable; a text box's value). A screen that draws its own buttons adds `state` and named `regions` "
                       "(eyesInspect). Cheaper than a screenshot: use it first.",
     schema({"filter": {"type": "string", "description": "Only widgets and regions whose type, label or name contains this."}}),
     passthrough("screen_inspect")),
    ("container_slots", "The open menu's item slots (the player's inventory when no container is open): slot, item, count, and `at` (the slot's "
                        "centre in GUI pixels) when a container screen is open.",
     schema({"all": {"type": "boolean", "description": "Empty slots too (default false)."}}), passthrough("container_slots")),
    ("use_block", "Right-click a block with the held item, as a player does (the block's own use code runs on the server). The player is moved "
                  "into reach and turned to it first. Returns the result, the block there afterwards and the screen that opened, if any.",
     schema({"pos": XYZ, "face": FACE, "sneak": {"type": "boolean", "description": "Hold sneak for the click."}}, ["pos"]), passthrough("use_block")),
    ("attack_block", "Left-click a block (its attack code runs; in creative it breaks at once). A survival break is not held down.",
     schema({"pos": XYZ, "face": FACE}, ["pos"]), passthrough("attack_block")),
    ("place_block", "Place a block or multi-block item as a player does: the item goes into the main hand and is used on the neighbour. "
                    "The block faces as the player's yaw says: set it with camera_set first when the direction matters.",
     schema({"item": {"type": "string", "description": "As /give writes it, e.g. minecraft:oak_stairs."},
             "pos": dict(XYZ, description="Where the block should be."),
             "face": dict(FACE, description="The neighbour's face to click (default up: the block below pos).")}, ["item", "pos"]),
     passthrough("place_block")),
    ("give_item", "Give the player an item (as /give writes it), optionally into a hotbar slot.",
     schema({"item": {"type": "string"}, "count": {"type": "integer"}, "slot": {"type": "integer", "description": "Hotbar slot 0-8."}}, ["item"]),
     passthrough("give_item")),
    ("select_hotbar", "Select hotbar slot 0-8.", schema({"slot": {"type": "integer"}}, ["slot"]), passthrough("select_hotbar")),
    ("screen_click", "Click on the open screen: by label (a widget or region from screen_inspect; exact, or the only one containing the text) "
                     "or at x, y in GUI pixels. Goes through the game's mouse handler, so the screen sees a real click. A region that "
                     "screen_inspect marks occluded:true is refused by label: something lies over it and would take the click.",
     schema({"label": {"type": "string"}, "x": {"type": "number"}, "y": {"type": "number"},
             "button": {"type": "integer", "description": "0 left (default), 1 right, 2 middle."},
             "force": {"type": "boolean", "description": "Click an occluded region's point anyway (default false)."}}), passthrough("screen_click")),
    ("bet_place", "One chip of a chosen value on a chosen bet as a single call (D396): the rack's chip, then the felt's point, "
                  "back to back (about four frames from the call), so a late bet lands when it is called. At a seated table's play "
                  "screen. Returns called_tick and placed_tick (game time).",
     schema({"bet": {"type": "string", "description": "A bet label as screen_inspect lists it without \"bet:\" (\"19\", \"Red\"), or \"straight 19\"."},
             "chip": {"type": "number", "description": "The chip's value in dollars, as the rack's chip:<dollars> labels (1000 = $1,000)."}},
            ["bet", "chip"]), passthrough("bet_place")),
    ("screen_type", "Type text into the open screen (its focused text box).",
     schema({"text": {"type": "string"}, "clear": {"type": "boolean", "description": "Select all first, so the text replaces the box's content."},
             "enter": {"type": "boolean", "description": "Press Enter afterwards."}}, ["text"]), passthrough("screen_type")),
    ("key_press", "Press and release a key through the game's keyboard handler: screens and key bindings both see it (\"e\" opens the inventory).",
     schema({"key": {"type": "string", "description": "e, escape, enter, tab, space, f3, up, left.shift ... (Minecraft's key.keyboard.<name>) or a GLFW code."},
             "mods": {"type": "array", "items": {"type": "string", "enum": ["shift", "ctrl", "alt"]}}}, ["key"]), passthrough("key_press")),
    ("close_screen", "Close the open screen as Escape would.", schema(), passthrough("close_screen")),
    ("wait_ticks", "Wait this many client ticks (20 a second, at most 1200), then return the open screen.",
     schema({"ticks": {"type": "integer"}}, ["ticks"]), passthrough("wait_ticks")),
    ("cam_load", "The camera rig: load a camera path (trailer/paths/<shot>.json; its format is in eyesandhands/README.md). Checks it and "
                 "returns start, duration, keyframes and bounds [minX,minY,minZ,maxX,maxY,maxZ]. The camera does not move yet.",
     schema({"path": {"type": ["string", "object"], "description": "A file, relative to the project, or the path's JSON itself ({keyframes: [...]})."}}, ["path"]),
     cam_load),
    ("cam_goto", "Stand the camera still at time t of the loaded path (the player stays where they are), for previews: screenshot "
                 "(no camera arguments) then takes that frame. Until cam_play or cam_stop.",
     schema({"t": {"type": "number", "description": "Seconds on the path."},
             "settle_frames": {"type": "integer", "description": "Frames to wait after the view is built (default 2)."}}, ["t"]), passthrough("cam_goto")),
    ("cam_play", "Play the loaded path: the camera flies it in game time (ticks plus the frame's partial tick), over any table camera. "
                 "Returns cam_status; with wait (default) when the play has ended, with its frame statistics.",
     schema({"start_t": {"type": "number", "description": "Default: the path's start."},
             "end_t": {"type": "number", "description": "Default: the path's end."},
             "wait": {"type": "boolean", "description": "Answer when the play has ended (default true). false: at once; poll cam_status."},
             "countdown_ticks": {"type": "integer", "description": "Ticks the camera waits at the start first (default 0)."},
             "hold_last": {"type": "boolean", "description": "Stay on the last frame (default false: back to the player)."}}),
     passthrough("cam_play", timeout=660)),
    ("cam_stop", "The camera back to the player; a play ends.", schema(), passthrough("cam_stop")),
    ("cam_status", "The rig: mode (off, hold, countdown, playing), t, pose [x,y,z,yaw,pitch,roll,fov], the loaded path, and the last play's frames: "
                   "frames, avg_ms, worst_ms, over_25ms, over_50ms, worst_step_blocks (the camera's largest move in one frame), wall_s.",
     schema({"wheel": dict(XYZ, description="A roulette table's block: adds ball {centre (an orbit's centre), pos, angle (as an orbit's angle), radius}.")}),
     passthrough("cam_status")),
    ("hud", "Hide or show everything that is not the world: HUD, hand, crosshair, chat, name tags, block outline (F1) and any open screen "
            "(a table's play HUD stays open, undrawn). The answer names what is still drawn.",
     schema({"hidden": {"type": "boolean"}}, ["hidden"]), passthrough("hud")),
    ("shoot_hide", "For a shot (dev only, D383): hide what the casino mod draws over its tables in the world, which hud leaves. status: who "
                   "sits and when it starts (\"2/6\", \"STARTING IN 15 s\"); tags: every hologram tag (those, hand totals, results, win pops); "
                   "cursors: the players' cursor squares on the felt; effects: the HUD layer's win effects (the jackpot's screen-edge "
                   "lights, the win effects' screen layer, a photo finish), hidden with the HUD by default, false keeps them while hud "
                   "hides the rest (D395); zones: the dashed zone line on the floor (D395). true hides, false shows, left out: as it is. "
                   "Set it on the client that films (client: cam). Returns them as they are now.",
     schema({"status": {"type": "boolean"}, "tags": {"type": "boolean"}, "cursors": {"type": "boolean"}, "effects": {"type": "boolean"},
             "zones": {"type": "boolean"}}), passthrough("shoot_hide")),
    ("fov", "A fixed field of view in degrees while no path plays (a path has its own); null: the game's option again.",
     schema({"value": {"type": ["number", "null"]}}), passthrough("fov")),
    ("fps_limit", "The frame rate limit (10 to 250 in tens, 260: unlimited). 60 for takes.",
     schema({"value": {"type": "integer"}}, ["value"]), passthrough("fps_limit")),
    ("world_freeze", "Hold the world still for a take: time set (when given), no daylight cycle, no weather cycle, the weather, no random ticks.",
     schema({"time": {"type": ["integer", "string"], "description": "Ticks, or day, noon, night, midnight. Left out: the time stays."},
             "weather": {"type": "string", "enum": ["clear", "rain", "thunder"], "description": "Default clear."},
             "daylight_cycle": {"type": "boolean", "description": "Default false."},
             "random_ticks": {"type": "boolean", "description": "Default false (randomTickSpeed 0); true: 3."}}), world_freeze),
    ("preload", "Before a take: load the path, stand the camera at places along it until each view's chunks are built (block entities "
                "and shader pipelines warm), then hold at its start for settle_ticks. Follow with cam_play.",
     schema({"path": {"type": ["string", "object"], "description": "As cam_load."},
             "settle_ticks": {"type": "integer", "description": "Default 40."},
             "step_s": {"type": "number", "description": "Seconds of path between places (default 0.5; 200 places at most)."}}, ["path"]), preload),
    ("walk_to", "An actor walks (D384): the client's own player turns towards each waypoint, a few degrees a tick, and walks there with its "
                "forward key held in-process (no OS input); it stops within 0.4 block of the last one. Answers at once: poll walk_status. "
                "A flying player comes down first; a seated one is refused.",
     schema({"pos": dict(XYZ, description="Where the feet should end up (y is not used)."),
             "path": {"type": "array", "items": XYZ, "minItems": 1, "description": "Waypoints in turn, instead of pos."},
             "sprint": {"type": "boolean", "description": "Default false: walking pace, 4.3 blocks a second."},
             "timeout_ticks": {"type": "integer", "description": "Gives up after this many ticks (default 200)."}}), passthrough("walk_to")),
    ("walk_status", "The walk: state (idle, walking, arrived, timeout, stopped), waypoint n of waypoints, distance to it, ticks walked, "
                    "look_ticks_left of a look_at, pos (feet), yaw, pitch.",
     schema({"stop": {"type": "boolean", "description": "End a walk that is going."}}), passthrough("walk_status")),
    ("look_at", "An actor turns its head (D384): the player's view eases to face a point, or to yaw and/or pitch, over `ticks`. In a seat "
                "the view turns across the seat's front as far as the seat lets it (the casino's: 105 degrees each side), but the casino "
                "mod draws a player on a table's stool with the head straight ahead (D87): the turn shows only standing or in a lounge "
                "chair. Answers at once. Refused during a walk.",
     schema({"pos": dict(XYZ, description="The point to face."), "yaw": CAMERA["yaw"], "pitch": CAMERA["pitch"],
             "ticks": {"type": "integer", "description": "How long the turn takes (default 10: half a second)."}}), passthrough("look_at")),
    ("log_tail", "The newest lines of the game's latest.log (chat lines included), optionally only those matching a regular expression.",
     schema({"lines": {"type": "integer", "description": "How many (default 30)."}, "grep": {"type": "string"}}), log_tail),
]
BY_NAME = {name: fn for name, _, _, fn in TOOLS}


def log_usage(name, args, error):
    """One line in the shared tool-usage log (carson-toolkit/usagelog/SCHEMA.md). A logging error never breaks a tool."""
    try:
        client = (args or {}).get("client")
        line = {"ts": datetime.datetime.now().astimezone().isoformat(timespec="seconds"), "tool": "eyes-and-hands",
                "project": os.environ.get("CLAUDE_PROJECT_DIR", str(ROOT)).replace("\\", "/"),
                "target": name + (" " + client if client else ""), "result": "fail" if error else "pass", "summary": str(error or "")[:300]}
        log = os.environ.get("TOOL_USAGE_LOG") or Path.home() / "ClaudeProjects" / "tool-usage.jsonl"
        with open(log, "a", encoding="utf-8") as f:
            f.write(json.dumps(line) + "\n")
    except Exception:
        pass


def call_tool(name, args):
    fn = BY_NAME.get(name)
    if fn is None:
        raise ToolError("no such tool: %s" % name)
    try:
        result = fn(**(args or {}))
    except TypeError as e:
        log_usage(name, args, e)
        raise ToolError("bad arguments for %s: %s" % (name, e))
    except Exception as e:
        log_usage(name, args, e)
        raise
    log_usage(name, args, None)
    return result


# ---- MCP over stdio: one JSON-RPC message a line ------------------------------------------------------------------------

def serve(stdin, stdout):
    def send(message):
        stdout.write((json.dumps(message, separators=(",", ":")) + "\n").encode("utf-8"))
        stdout.flush()

    for raw in stdin:
        raw = raw.strip()
        if not raw:
            continue
        msg = json.loads(raw.decode("utf-8"))
        rid, method, params = msg.get("id"), msg.get("method"), msg.get("params") or {}
        if method == "initialize":
            send({"jsonrpc": "2.0", "id": rid, "result": {"protocolVersion": params.get("protocolVersion", "2025-06-18"),
                                                          "capabilities": {"tools": {}},
                                                          "serverInfo": {"name": "eyes", "version": "0.1.0"}}})
        elif method == "ping":
            send({"jsonrpc": "2.0", "id": rid, "result": {}})
        elif method == "tools/list":
            send({"jsonrpc": "2.0", "id": rid, "result": {"tools": [{"name": n, "description": d, "inputSchema": s} for n, d, s, _ in TOOLS]}})
        elif method == "tools/call":
            try:
                text, failed = json.dumps(call_tool(params.get("name"), params.get("arguments")), separators=(",", ":")), False
            except ToolError as e:
                text, failed = str(e), True
            except Exception as e:   # a bug here must not take the server down
                text, failed = "%s: %s" % (type(e).__name__, e), True
            send({"jsonrpc": "2.0", "id": rid, "result": {"content": [{"type": "text", "text": text}], "isError": failed}})
        elif rid is not None:
            send({"jsonrpc": "2.0", "id": rid, "error": {"code": -32601, "message": "method not found: %s" % method}})


def selftest():
    os.environ["TOOL_USAGE_LOG"] = str(Path(os.environ.get("TEMP", ".")) / "eyes-selftest-usage.jsonl")   # its calls stay out of the real log
    for name, description, sch, fn in TOOLS:
        assert re.fullmatch(r"[a-z_]+", name) and description and callable(fn), name
        assert sch["type"] == "object" and set(sch["required"]) <= set(sch["properties"]), name
        for prop, spec in sch["properties"].items():
            assert "type" in spec, "%s.%s has no type" % (name, prop)
    requests = [{"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": "2025-06-18", "capabilities": {}}},
                {"jsonrpc": "2.0", "method": "notifications/initialized"},
                {"jsonrpc": "2.0", "id": 2, "method": "tools/list"},
                {"jsonrpc": "2.0", "id": 3, "method": "tools/call", "params": {"name": "log_tail", "arguments": {"lines": 1}}},
                {"jsonrpc": "2.0", "id": 4, "method": "tools/call", "params": {"name": "nothing", "arguments": {}}},
                {"jsonrpc": "2.0", "id": 5, "method": "no/such"}]
    p = subprocess.run([sys.executable, __file__], input="".join(json.dumps(r) + "\n" for r in requests).encode("utf-8"), capture_output=True, timeout=60)
    replies = {r["id"]: r for r in map(json.loads, p.stdout.decode("utf-8").splitlines())}
    assert sorted(replies) == [1, 2, 3, 4, 5], p.stdout
    assert replies[1]["result"]["capabilities"] == {"tools": {}}
    assert [t["name"] for t in replies[2]["result"]["tools"]] == [t[0] for t in TOOLS]
    assert replies[3]["result"]["isError"] is False and "lines" in json.loads(replies[3]["result"]["content"][0]["text"])
    assert replies[4]["result"]["isError"] is True
    assert replies[5]["error"]["code"] == -32601
    print("selftest ok: %d tools" % len(TOOLS))


def main(argv):
    if len(argv) >= 2 and argv[1] == "call":
        sys.stdout.reconfigure(encoding="utf-8")   # labels are not all in the console's code page
        try:
            print(json.dumps(call_tool(argv[2], json.loads(argv[3]) if len(argv) > 3 else {}), separators=(",", ":")))
        except (ToolError, ValueError) as e:   # ValueError: the arguments are not JSON
            print("ERROR: %s" % e)
            return 1
    elif len(argv) >= 2 and argv[1] == "selftest":
        selftest()
    else:
        serve(sys.stdin.buffer, sys.stdout.buffer)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
