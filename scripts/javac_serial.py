"""Run scripts/javac_check.sh for one worktree through a machine-wide FIFO queue.

Usage: <py> scripts/javac_serial.py <worktree-dir> [--full] [maxlines]
One compile at a time; two on weekdays 03:00-19:00 (the high-load window of docs/roles/lead.md, when the user is away).
Waiters take a ticket (`.local/tmp/javac-queue/<start-ns>-<pid>`) and are served oldest first, so nobody starves; a ticket not
refreshed for 90 s (its process died) is dropped, and a slot lock older than 15 minutes is treated as stale.
Slot 0 keeps the old lock name so a waiter started by the previous version still excludes correctly.
`javac_check.sh` re-runs itself through this queue unless it already runs inside it (MCY_JAVAC_QUEUED), so every worker
self-check and `pkg.py land` share the same slots.
"""
import os, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import headless_server
ROOT = str(headless_server.COMMON)
TMP = os.path.join(ROOT, ".local", "tmp")
QUEUE = os.path.join(TMP, "javac-queue")
LOCKS = [os.path.join(TMP, "javac-serial.lock"), os.path.join(TMP, "javac-serial.lock.1")]
BASH = r"C:\Program Files\Git\bin\bash.exe"
# The checkout that asked for the check supplies its own script; pkg.py lends this one the main checkout's copy.
CHECK = os.environ.get("MCY_JAVAC_SCRIPT") or os.path.join(ROOT, "scripts", "javac_check.sh")
TICKET = os.path.join(QUEUE, f"{time.time_ns()}-{os.getpid()}")


def slots():
    t = time.localtime()
    return 2 if t.tm_wday < 5 and 3 <= t.tm_hour < 19 else 1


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


def take(lock):
    try:
        os.mkdir(lock)
    except FileExistsError:
        try:
            if time.time() - os.path.getmtime(lock) > 900:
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
    while True:
        os.utime(TICKET)
        n = slots()
        if my_turn(n):
            for lock in LOCKS[:n]:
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
    for path in (os.path.join(lock, "owner"),):
        try:
            os.remove(path)
        except OSError:
            pass
    try:
        os.rmdir(lock)
    except OSError:
        pass


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    if os.path.exists(os.path.join(ROOT, ".local", "HOLD-NO-BUILD")):
        print("USER HOLD: the user has forbidden local compiling and smoke runs for now. Do not retry, do not compile another way "
              "(no javac, no Gradle, no smoke_museum.py). Report javac and smoke as 'not run (user hold)' and finish the rest.", flush=True)
        sys.exit(3)
    # Below normal, or idle priority on the quiet-mode CPUs (scripts/quiet_mode.py); the shell, javac and the test JVM inherit both.
    headless_server.below_normal_priority()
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
    sys.exit(rc)
