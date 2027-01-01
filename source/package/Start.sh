#!/bin/sh
# Linux launcher for NeuroPet. Uses a Java 25+ desktop runtime.
set -eu
cd -- "$(dirname -- "$0")"

if [ -z "${DISPLAY:-}" ]; then
    echo "NeuroPet requires X11 or XWayland (DISPLAY is not set)." >&2
    exit 1
fi
if [ ! -f Neurolings.jar ] || [ ! -d conf ] || [ ! -d img ] || [ ! -d lib ]; then
    echo "Copy Start.sh and the rebuilt Neurolings.jar into the extracted NeuroPet folder." >&2
    exit 1
fi
JAVA=java
if [ -n "${JAVA_HOME:-}" ]; then JAVA="$JAVA_HOME/bin/java"; fi
if ! command -v "$JAVA" >/dev/null 2>&1; then
    echo "Install a Java 25+ desktop runtime or set JAVA_HOME to one." >&2
    exit 1
fi
JAVA_MAJOR=$("$JAVA" -version 2>&1 | sed -n 's/.*version "\([^."]*\).*/\1/p' | head -n 1)
if [ -z "$JAVA_MAJOR" ] || [ "$JAVA_MAJOR" -lt 25 ] 2>/dev/null; then
    echo "NeuroPet needs Java 25 or newer." >&2
    exit 1
fi
exec "$JAVA" -Xmx512m -Dfile.encoding=UTF-8 -Dsun.java2d.opengl=false -Dsun.java2d.xrender=true -jar Neurolings.jar "$@"
