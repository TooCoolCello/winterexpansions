"""Start a production NeoForge client on neoforge/versions/1.21.1/run-lod with Voxy, for the far LoD checks (D17).

    python -I tools/lodclient.py [-Plod=dh] [-PeyesWorld=<save>] [-PeyesWindow=<w>x<h>] [-PeyesForeground]

-Plod=dh runs Distant Horizons instead of Voxy (D21).

Eyes & Hands starts it (EYES_LAUNCH; see docs/DEVELOPMENT.md) and it returns when the game closes. It first fills
run-lod/mods (gb lodClientMods), then runs NeoForge 21.1.263 from ATLauncher's libraries with the arguments of the
user's ForeverCraft launch that the packperf rig keeps (read only), with its own game dir, memory, window and the
Eyes & Hands properties. Offline player "Eyes"; the window opens unfocused unless -PeyesForeground.
"""
import hashlib, re, shutil, subprocess, sys, uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GAME = ROOT / "neoforge" / "versions" / "1.21.1" / "run-lod"
ATL = Path(r"C:\Users\Carson\AppData\Roaming\ATLauncher")
# ponytail: borrows packperf's copy of a real ATLauncher launch line; write our own once that file moves
LAUNCH_LOG = Path(r"C:\Users\Carson\ClaudeProjects\Minecraft\Tools\packperf\launch-2026-11-30.log")
USER = "Eyes"
# the pack's JVM tuning, not wanted here: its heap and pre-touch would take 20 GB
DROP = re.compile(r"-Xm[sx]|-XX:\+AlwaysPreTouch|--width=|--height=")


def args(world, window, foreground):
    line = next(l for l in LAUNCH_LOG.read_text(encoding="utf-8", errors="replace").splitlines()
                if "Launching Minecraft with the following arguments" in l and "instances\\AIFIX," in l)
    a = [x.replace("USERSDIR", str(ATL)) for x in line[line.index("): [") + 4:line.rindex("]")].split(", ")]
    assert "21.1.263" in a, "the borrowed launch line is not NeoForge 21.1.263 any more"
    natives = GAME / ".natives"
    natives.mkdir(parents=True, exist_ok=True)
    w, h = window.split("x")
    out, i = [], 0
    while i < len(a):
        x = a[i]
        if i == 0:
            x = x.replace("javaw", "java")  # a console, so the log reaches Eyes & Hands' launch.log
        elif DROP.match(x):
            i += 1
            continue
        elif re.match(r"-D(java\.library\.path|jna\.tmpdir|org\.lwjgl\.system\.SharedLibraryExtractPath|"
                      r"io\.netty\.native\.workdir)=", x):
            x = x.split("=", 1)[0] + "=" + str(natives)
        elif x == "cpw.mods.bootstraplauncher.BootstrapLauncher":
            out += ["-Xmx6G", "-Deyesandhands.enabled=true", "-Deyesandhands.production=true", "-Deyesandhands.world=" + world]
            out += [] if foreground else ["-Deyesandhands.background=true"]
        elif x in ("--gameDir", "--username", "--uuid", "--accessToken", "--userType"):
            out += [x, {"--gameDir": str(GAME), "--username": USER, "--accessToken": "0", "--userType": "legacy",
                        "--uuid": str(uuid.UUID(bytes=hashlib.md5(("OfflinePlayer:" + USER).encode()).digest(), version=3))}[x]]
            i += 2
            continue
        out.append(x)
        i += 1
    return out + ["--width", w, "--height", h]


def main(argv):
    opts = dict(re.match(r"-P(\w+)=?(.*)", x).groups() for x in argv if x.startswith("-P"))
    # shutil.which: CreateProcess alone would find System32\bash.exe (WSL) before Git Bash
    gb = subprocess.run([shutil.which("bash"), ".claude/bin/gb", ":neoforge:1.21.1:lodClientMods",
                         "-Plod=" + opts.get("lod", "voxy")], cwd=ROOT)
    if gb.returncode:
        return gb.returncode
    cmd = args(opts.get("eyesWorld", "eyes_test"), opts.get("eyesWindow", "1920x1080"), "eyesForeground" in opts)
    return subprocess.run(cmd, cwd=GAME).returncode


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
