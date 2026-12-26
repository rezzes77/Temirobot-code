#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
export LC_ALL=C LANG=C
export PYTHONDONTWRITEBYTECODE=1
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
    JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
    if [ -z "$JAVA_HOME" ] && [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/java" ]; then
        JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    fi
    export JAVA_HOME
fi
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
if command -v python3.11 >/dev/null; then PY=python3.11; else PY=python3; fi
exec "$PY" -B tools/verify.py "$@"
