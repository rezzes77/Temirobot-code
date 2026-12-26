#!/bin/bash
set -eu
cd "$(dirname "$0")"
if [ -z "${JAVA_HOME:-}" ]; then
    JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
    studio="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    if [ -z "$JAVA_HOME" ] && [ -x "$studio/bin/java" ]; then JAVA_HOME="$studio"; fi
fi
if [ -n "$JAVA_HOME" ]; then export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"; fi
if [ -f "Temirobot-Simulator.jar" ]; then
    exec java -ea -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Xms24m -Xmx88m -jar "Temirobot-Simulator.jar" --open
fi
if [ -f "../tools/sim/build.py" ] && command -v javac >/dev/null 2>&1; then
    cd ..
    if command -v python3.11 >/dev/null 2>&1; then exec python3.11 -B tools/sim/build.py run; fi
    if command -v python3 >/dev/null 2>&1; then exec python3 -B tools/sim/build.py run; fi
    cd sim
fi
echo "Доступны встроенные повторы. Для новых сценариев нужны JDK 21 и Python 3.11."
exec open index.html
