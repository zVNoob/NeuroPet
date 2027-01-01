#!/bin/sh
# Run on Linux with JDK 25 and an X11/XWayland display (or xvfb-run).
# No real release files, audio, model downloads, or network calls.
set -eu
cd -- "$(dirname -- "$0")/.."
SOURCE=$(pwd)
J=${JAVA_HOME:+$JAVA_HOME/bin/}
sh build.sh
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
mkdir -p "$tmp/classes" "$tmp/conf" "$tmp/img" "$tmp/lib"
printf 'handlers=java.util.logging.ConsoleHandler\n.level=INFO\n' > "$tmp/conf/logging.properties"
cp package/Start.sh "$tmp/Start.sh"
# Verify the launcher works from another CWD and honours JAVA_HOME/arguments.
cp Neurolings.jar "$tmp/Neurolings.jar"
mkdir -p "$tmp/fake/bin"
cat > "$tmp/fake/bin/java" <<'FAKE'
#!/bin/sh
if [ "$1" = "-version" ]; then
    echo 'openjdk version "25.0.0_test"' >&2
    exit 0
fi
test -f Neurolings.jar
test "$1" = "-Xmx512m"
test "$2" = "-Dfile.encoding=UTF-8"
test "$3" = "-Dsun.java2d.opengl=false"
test "$4" = "-Dsun.java2d.xrender=true"
test "$5" = "-jar"
test "$6" = "Neurolings.jar"
test "$7" = "--choose"
FAKE
chmod +x "$tmp/fake/bin/java"
DISPLAY=:unused JAVA_HOME="$tmp/fake" sh "$tmp/Start.sh" --choose
if DISPLAY= sh "$tmp/Start.sh" >/dev/null 2>&1; then
    echo "Launcher accepted a missing X11 display" >&2
    exit 1
fi
CP="$SOURCE/Neurolings.jar:$SOURCE/target/lib/*"
"${J}javac" --release 25 -encoding UTF-8 -cp "$CP" -d "$tmp/classes" tests/LinuxSmoke.java tests/MonitorGeometryTest.java
"${J}java" --enable-native-access=ALL-UNNAMED -Djava.awt.headless=true -cp "$tmp/classes:$CP" com.group_finity.mascot.environment.MonitorGeometryTest
# Simulate the same Windows files being present in a reused extracted package.
cd "$tmp"
mkdir -p ai voice_engine/cpu_voice ear/app
touch ai/ollama.exe voice_engine/cpu_voice/bert.onnx ear/app/whisper-server.exe
if [ "${1:-}" = --headless ]; then
    "${J}java" --enable-native-access=ALL-UNNAMED -Djava.awt.headless=true -cp "$tmp/classes:$CP" com.group_finity.mascot.neuro.LinuxSmoke --headless
else
    "${J}java" --enable-native-access=ALL-UNNAMED -Dsun.java2d.opengl=false -Dsun.java2d.xrender=true -cp "$tmp/classes:$CP" com.group_finity.mascot.neuro.LinuxSmoke
fi
