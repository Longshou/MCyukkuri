"""Run scripts/javac_check.sh for one worktree through a machine-wide FIFO queue.

Usage: <py> scripts/javac_serial.py <worktree-dir> [--full] [maxlines]
Routes to Colab while the user is playing (`scripts/busy.py`); falls back locally on 4 threads, lowest priority, 1 slot.
When idle, runs up to 3 compiles at a time (if free memory allows), and always one per worktree because checks of the
same worktree share its class cache and two writing it at once can drop classes that tests then fail to load.
Waiters take a ticket (`.local/tmp/javac-queue/<start-ns>-<pid>`) and are served oldest first, so nobody starves; a ticket not
refreshed for 90 s (its process died) is dropped, and a slot or worktree lock older than 15 minutes, or whose owner process is gone, is treated as stale.
Slot 0 keeps the old lock name so a waiter started by the previous version still excludes correctly.
`javac_check.sh` re-runs itself through this queue unless it already runs inside it (MCY_JAVAC_QUEUED), so every worker
self-check and `pkg.py land` share the same slots.
"""
import os, shutil, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import busy
import headless_server
ROOT = str(headless_server.COMMON)
TMP = os.path.join(ROOT, ".local", "tmp")
QUEUE = os.path.join(TMP, "javac-queue")
LOCKS = [
    os.path.join(TMP, "javac-serial.lock"),
    os.path.join(TMP, "javac-serial.lock.1"),
    os.path.join(TMP, "javac-serial.lock.2"),
]
SLOTS = 3
BASH = r"C:\Program Files\Git\bin\bash.exe" if os.name == "nt" else (shutil.which("bash") or "bash")
# The checkout that asked for the check supplies its own script; pkg.py lends this one the main checkout's copy.
CHECK = os.environ.get("MCY_JAVAC_SCRIPT") or os.path.join(ROOT, "scripts", "javac_check.sh")
TICKET = os.path.join(QUEUE, f"{time.time_ns()}-{os.getpid()}")
WORKTREE = sys.argv[1] if len(sys.argv) > 1 else ROOT
WT_LOCK = os.path.join(TMP, f"javac-wt-{os.path.basename(os.path.abspath(WORKTREE))}.lock")


def my_turn(n):
    """True when this ticket is among the n oldest live tickets."""
    now = time.time()
    live = []
    for name in os.listdir(QUEUE):
        path = os.path.join(QUEUE, name)
        try:
            if now - os.path.getmtime(path) > 90:
                os.remove(path)
                continue
        except OSError:
            continue
        live.append(name)
    live.sort()
    return os.path.basename(TICKET) in live[:n]


def pid_alive(pid):
    """Process liveness (Windows uses OpenProcess because os.kill(pid, 0) terminates there)."""
    if os.name != "nt":
        try:
            os.kill(pid, 0)
        except ProcessLookupError:
            return False
        except PermissionError:
            return True
        try:
            with open(f"/proc/{pid}/stat", encoding="utf-8") as fh:
                _, _, rest = fh.read().rpartition(")")
                return bool(rest) and rest.split()[0] != "Z"
        except OSError:
            return True
    import ctypes
    handle = ctypes.windll.kernel32.OpenProcess(0x1000, False, pid)  # PROCESS_QUERY_LIMITED_INFORMATION
    if not handle:
        return ctypes.windll.kernel32.GetLastError() == 5  # access denied: alive; invalid parameter: gone
    code = ctypes.c_ulong()
    ok = ctypes.windll.kernel32.GetExitCodeProcess(handle, ctypes.byref(code))
    ctypes.windll.kernel32.CloseHandle(handle)
    return not ok or code.value == 259  # STILL_ACTIVE


def owner_dead(lock):
    """True when the lock's owner process is gone: a waiter holds the worktree lock before it holds a slot, and a killed
    waiter must not block that worktree's checks for the 15 minutes the age rule takes."""
    try:
        with open(os.path.join(lock, "owner")) as f:
            return not pid_alive(int(f.read().split()[0]))
    except (OSError, ValueError, IndexError):
        return False


def take(lock):
    try:
        os.mkdir(lock)
    except FileExistsError:
        try:
            if time.time() - os.path.getmtime(lock) > 900 or owner_dead(lock):
                for n in os.listdir(lock):
                    os.remove(os.path.join(lock, n))
                os.rmdir(lock)
        except OSError:
            pass
        return False
    with open(os.path.join(lock, "owner"), "w") as f:
        f.write(f"{os.getpid()} {sys.argv[1]}\n")
    return True


def acquire():
    os.makedirs(QUEUE, exist_ok=True)
    open(TICKET, "w").close()
    waited = 0
    worktree = None
    while True:
        os.utime(TICKET)
        if worktree is None and take(WT_LOCK):
            worktree = WT_LOCK
        if worktree and my_turn(SLOTS):
            for lock in LOCKS[:SLOTS]:
                if take(lock):
                    try:
                        os.remove(TICKET)
                    except OSError:
                        pass
                    return lock
        if waited % 60 == 0:
            print(f"waiting for another javac check ({waited}s)", flush=True)
        time.sleep(5)
        waited += 5


def release(lock):
    for held in (lock, WT_LOCK):
        try:
            os.remove(os.path.join(held, "owner"))
        except OSError:
            pass
        try:
            os.rmdir(held)
        except OSError:
            pass


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    if os.path.exists(os.path.join(ROOT, ".local", "HOLD-NO-BUILD")):
        print("USER HOLD: the user has forbidden local compiling and smoke runs for now. Do not retry, do not compile another way "
              "(no javac, no Gradle, no smoke_museum.py). Report javac and smoke as 'not run (user hold)' and finish the rest.", flush=True)
        sys.exit(3)
    playing = busy.is_playing()
    if busy.should_route_colab(playing=playing):
        reasons = ", ".join(busy.playing_reasons()) or "forced"
        print(f"busy: user is playing ({reasons}); routing javac to Colab", flush=True)
        ran, rc = busy.run_colab_command(WORKTREE, ["bash", "scripts/javac_check.sh", ".", *sys.argv[2:]],
                                         machine="highmem", label="javac", timeout=1800)
        if ran:
            if rc == 0 and os.path.isdir(WORKTREE):
                try:
                    import gates
                    gates.record_gate_pass(WORKTREE, "javac")
                except Exception:
                    pass
            sys.exit(rc)
    SLOTS = busy.compile_slots(playing=playing)
    busy.apply_low_limits(playing=playing)
    lock = None
    try:
        lock = acquire()
        rc = subprocess.call([BASH, CHECK, *sys.argv[1:]], env={**os.environ, "MCY_JAVAC_QUEUED": "1"})
    finally:
        if lock:
            release(lock)
        try:
            os.remove(TICKET)
        except OSError:
            pass
    if rc == 0 and os.path.isdir(WORKTREE):
        try:
            import gates
            gates.record_gate_pass(WORKTREE, "javac")
        except Exception:
            pass
    sys.exit(rc)
