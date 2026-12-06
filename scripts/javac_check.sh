#!/bin/bash
# Usage: bash scripts/javac_check.sh [worktree-dir] [--full] [maxlines]   (default: the checkout this script is in)
# Compiles src/main/java with javac -proc:none (no Gradle), then compiles src/test/java and runs the pure-Java unit tests.
# Every run that is not already inside the machine-wide queue (scripts/javac_serial.py) re-runs itself through it.
# Default is incremental against the per-worktree class cache in .local/javac-cache/<worktree>/: it compiles the sources whose
# content changed since the last successful compile plus every source that names a changed, added or deleted top-level class,
# against the cached classes on the classpath. --full recompiles everything (`pkg.py land` always passes it). A failed
# incremental run is retried once as full, so a stale cache never reports a false error.
# Needs the local JDK under .local/tools/java, the JUnit console jar under .local/tools/junit, and the NeoForge merged jar
# plus dependency jars that an earlier Gradle sync left in build/moddev and .local/gradle-home of the main checkout.
# Runs below normal priority (javac and the tests inherit it) so the check yields to the desktop and the user's game; in quiet
# mode (scripts/quiet_mode.py) the JVMs are also sized to the pinned CPUs.
[ -z "$MCY_NICED" ] && command -v nice >/dev/null && MCY_NICED=1 exec nice -n 10 bash "$0" "$@"

FULL= MAXLINES= W=
for a in "$@"; do
  case "$a" in
    --full) FULL=1 ;;
    *) if [ -z "$W" ]; then W=$a; elif [ -z "$MAXLINES" ]; then MAXLINES=$a; fi ;;
  esac
done
S=$(cd "$(dirname "$0")" && pwd)
# Without a worktree argument, check the checkout this script lives in (a worktree checks itself, not the main checkout).
W=$(cd "${W:-$S/..}" && pwd)
if [ -z "$MCY_JAVAC_QUEUED" ]; then
  QARGS=("$W")
  [ -n "$FULL" ] && QARGS+=(--full)
  [ -n "$MAXLINES" ] && QARGS+=("$MAXLINES")
  export MCY_JAVAC_SCRIPT="$S/javac_check.sh"
  exec C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/python/python.exe "$S/javac_serial.py" "${QARGS[@]}"
fi
R=$(cd "$S/.." && git rev-parse --path-format=absolute --git-common-dir | sed 's#/\.git$##')
TAG=$(basename "$W")
# Per-run output names: two concurrent checks of one worktree must not delete each other's list and class files.
OUT=$R/.local/tmp/javac-$TAG-$$
mkdir -p "$R/.local/tmp"
# Per-worktree class cache: written only after a successful compile, and only its owner's worktree uses it.
CACHE=$R/.local/javac-cache/$TAG
CLASSES=$CACHE/classes
MANIFEST=$CACHE/manifest
# Quiet mode: javac and the test JVM size their thread pools to the CPUs quiet_mode.py pins the work to.
JOPTS= TOPTS=
if [ -f "$R/.local/quiet-mode.json" ] && grep -q '\[[0-9]' "$R/.local/quiet-mode.json"; then
  N=$(( $(grep -o '\[[0-9][0-9, ]*\]' "$R/.local/quiet-mode.json" | head -1 | tr -cd ',' | wc -c) + 1 ))
  JOPTS="-J-XX:ActiveProcessorCount=$N -J-XX:ParallelGCThreads=2 -J-XX:CICompilerCount=2"
  TOPTS="-XX:ActiveProcessorCount=$N -XX:ParallelGCThreads=2 -XX:CICompilerCount=2"
fi
JAVAC=$(find "$R/.local/tools/java" -name javac.exe -o -name javac -type f 2>/dev/null | head -1)
JAVA=$(dirname "$JAVAC")/java
JUNIT=$(find "$R/.local/tools/junit" -name 'junit-platform-console-standalone-*.jar' | head -1)
GSON=$(find "$R/.local/gradle-home" -name 'gson-2.10.1.jar' | head -1)
JOML=$(find "$R/.local/gradle-home" -name 'joml-1.10.5.jar' | head -1)
M=$(cygpath -m "$R" 2>/dev/null || echo "$R")
CP="$M/build/moddev/artifacts/neoforge-21.1.250-merged.jar"
# cygpath -f converts the whole jar list at once; one call per jar spent minutes on this machine.
JARS=$(find "$R/.local/gradle-home" -name '*.jar' 2>/dev/null | cygpath -m -f - | paste -sd ';')
[ -n "$JARS" ] && CP="$CP;$JARS"
winlist() { find "$1" -name '*.java' | while read -r f; do echo "\"$(cygpath -m "$f" 2>/dev/null || echo "$f")\""; done; }
# Quote a list of paths relative to src/main/java as javac arguments.
srclist() { while IFS= read -r f; do echo "\"$(mp "$W/src/main/java/$f")\""; done; }
mp() { cygpath -m "$1" 2>/dev/null || echo "$1"; }
compile() {  # $1 output dir, $2 source list, $3 classpath; prints javac's output, returns its exit code
  rm -rf "$1"; mkdir -p "$1"
  echo "-cp \"$3\"" > "$OUT.args"
  "$JAVAC" -J-Xmx3g $JOPTS -proc:none -nowarn -encoding UTF-8 -Xmaxerrs 300 -d "$(mp "$1")" @"$(mp "$OUT.args")" @"$(mp "$2")" 2>&1 | grep -av "^Note:" | head -"${MAXLINES:-80}"
  return "${PIPESTATUS[0]}"
}
manifest_write() {  # the source path -> content hash list of a successful compile, sorted by path
  { for f in "${!NOW[@]}"; do printf '%s %s\n' "${NOW[$f]}" "$f"; done; } | LC_ALL=C sort -k2 > "$MANIFEST.tmp" && mv "$MANIFEST.tmp" "$MANIFEST"
}
# Content hashes of every main source, relative to src/main/java (one sha256sum call, not one per file).
declare -A NOW
while read -r h f; do NOW[$f]=$h; done < <(cd "$W/src/main/java" && \
  find . -name '*.java' -print0 | xargs -0 sha256sum | sed -E 's|^([0-9a-f]+) [ *]\./|\1 |')
MODE=full
if [ -z "$FULL" ] && [ -r "$MANIFEST" ] && [ -d "$CLASSES" ]; then
  MODE=incremental
  declare -A OLD
  while read -r h f; do OLD[$f]=$h; done < "$MANIFEST"
  CHANGED=() DELETED=()
  for f in "${!NOW[@]}"; do [ "${OLD[$f]}" = "${NOW[$f]}" ] || CHANGED+=("$f"); done
  for f in "${!OLD[@]}"; do [ -n "${NOW[$f]}" ] || DELETED+=("$f"); done
fi
if [ "$MODE" = incremental ] && [ ${#CHANGED[@]} -eq 0 ] && [ ${#DELETED[@]} -eq 0 ]; then
  echo "javac: incremental, all ${#NOW[@]} sources unchanged"
  RC=0
elif [ "$MODE" = full ]; then
  (cd "$W/src/main/java" && find . -name '*.java' -print | sed 's#^\./##' | LC_ALL=C sort) | srclist > "$OUT.src"
  echo "javac: full compile of $(wc -l < "$OUT.src") files"
  compile "$OUT" "$OUT.src" "$CP"
  RC=$?
  if [ "$RC" = 0 ]; then
    mkdir -p "$CACHE"; rm -rf "$CLASSES"; mv "$OUT" "$CLASSES"; manifest_write
  fi
else
  # A changed, added or deleted top-level class changes the types its callers see, so recompile whoever names it.
  declare -A PICK
  for f in "${CHANGED[@]}"; do PICK[$f]=1; done
  for f in "${CHANGED[@]}" "${DELETED[@]}"; do
    n=${f##*/}; n=${n%.java}
    while IFS= read -r m; do PICK[$m]=1; done < <(cd "$W/src/main/java" && grep -rlwF --include='*.java' -- "$n" . | sed 's#^\./##')
  done
  # A deleted source leaves its stale class on the classpath, where it would hide the missing symbol: drop it first.
  for f in "${DELETED[@]}"; do rm -f "$CLASSES/${f%.java}.class" "$CLASSES/${f%.java}"\$*.class; done
  if [ ${#PICK[@]} -eq 0 ]; then
    echo "javac: incremental, ${#DELETED[@]} deleted source(s) and no caller names them"
    RC=0
    manifest_write
  else
    printf '%s\n' "${!PICK[@]}" | LC_ALL=C sort | srclist > "$OUT.src"
    echo "javac: incremental compile of $(wc -l < "$OUT.src") of ${#NOW[@]} files (${#CHANGED[@]} changed, ${#DELETED[@]} deleted)"
    compile "$OUT" "$OUT.src" "$(mp "$CLASSES");$CP"
    RC=$?
    if [ "$RC" != 0 ]; then
      echo "javac: incremental compile failed; recompiling every file to rule out a stale cache"
      # The failed attempt may have dropped classes of deleted sources; a manifest matching a partial cache would
      # hide them after the sources come back, so start from nothing next time.
      rm -rf "$CLASSES" "$MANIFEST"
      (cd "$W/src/main/java" && find . -name '*.java' -print | sed 's#^\./##' | LC_ALL=C sort) | srclist > "$OUT.src"
      compile "$OUT" "$OUT.src" "$CP"
      RC=$?
      MODE=full
    fi
    if [ "$RC" = 0 ]; then
      mkdir -p "$CACHE"
      if [ "$MODE" = full ]; then
        rm -rf "$CLASSES"; mv "$OUT" "$CLASSES"
      else
        cp -R "$OUT"/. "$CLASSES"/
      fi
      manifest_write
    fi
  fi
fi
if [ -d "$W/src/test/java" ] && [ "$RC" = 0 ]; then
  winlist "$W/src/test/java" > "$OUT.tsrc"
  "$JAVAC" -J-Xmx2g $JOPTS -proc:none -nowarn -encoding UTF-8 -cp "$(mp "$CLASSES");$(mp "$JUNIT");$(mp "$GSON");$(mp "$JOML")" -d "$(mp "$OUT-test")" @"$(mp "$OUT.tsrc")" 2>&1 | grep -av "^Note:" | head -40
  TRC=${PIPESTATUS[0]}
  echo "test javac exit=$TRC"
  # Tests run WITHOUT Minecraft on the classpath, like CI: a test that loads a Minecraft class fails here too.
  RC=$TRC
  if [ "$TRC" = 0 ]; then
  "$JAVA" -Xmx3g $TOPTS -jar "$(mp "$JUNIT")" execute -cp "$(mp "$CLASSES");$(mp "$OUT-test");$(mp "$GSON");$(mp "$JOML");$(mp "$W/src/main/resources");$(mp "$W/src/test/resources")" \
    --select-package io.github.longshou.mcyukkuri \
    --details=tree --disable-banner --disable-ansi-colors 2>&1 | grep -aE "tests (successful|failed|found)|✘|\[X\]|expected|Exception" | head -30
  RC=${PIPESTATUS[0]}
  fi
fi
rm -rf "$OUT" "$OUT-test" "$OUT.args" "$OUT.src" "$OUT.tsrc"
echo "javac exit=$RC"
exit "$RC"
