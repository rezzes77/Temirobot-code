#!/bin/bash
set -eu
cd "$(dirname "$0")"
mode=${1:---open}
case "$mode" in
    --open|--no-open|--check|--offline) ;;
    *) echo "Start.command [--open|--no-open|--check|--offline]" >&2; exit 2 ;;
esac
if [ "$#" -gt 1 ]; then echo "Use one mode only." >&2; exit 2; fi
jar=Temirobot-Simulator.jar
args=(-ea -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Xms24m -Xmx88m)
# Finder does not inherit the interactive shell. Use only an installed JDK.
select_temirobot_java() {
    local bin="$1" major=""
    [ -n "$bin" ] && [ -x "$bin/java" ] || return 1
    [ -f "$jar" ] || [ -x "$bin/javac" ] || return 1
    major=$("$bin/java" -XX:+UseSerialGC -Xmx32m -XX:ActiveProcessorCount=2 -version 2>&1 |
        sed -nE 's/.*version "([0-9]+).*/\1/p' | head -1)
    case "$major" in ''|*[!0-9]*) return 1 ;; esac
    [ "$major" -ge 11 ] || return 1
    export JAVA_HOME="${bin%/bin}" PATH="$bin:$PATH"
    return 0
}
find_temirobot_java() {
    local home="" current=""
    if [ -n "${JAVA_HOME:-}" ] && select_temirobot_java "$JAVA_HOME/bin"; then return 0; fi
    if [ -x /usr/libexec/java_home ]; then
        home=$(/usr/libexec/java_home -F -v 21 2>/dev/null || true)
        if [ -n "$home" ] && select_temirobot_java "$home/bin"; then return 0; fi
    fi
    for home in "/Applications/Android Studio.app" "$HOME/Applications/Android Studio.app"; do
        if select_temirobot_java "$home/Contents/jbr/Contents/Home/bin"; then return 0; fi
    done
    current=$(command -v java || true)
    if [ -n "$current" ] && [ "$current" != "/usr/bin/java" ]; then
        select_temirobot_java "$(dirname "$current")" && return 0
    fi
    # On macOS /usr/bin/java can show the installation dialog when no VM is available.
    if [ -x /usr/libexec/java_home ]; then
        home=$(/usr/libexec/java_home 2>/dev/null || true)
        if [ -n "$home" ]; then select_temirobot_java "$home/bin" && return 0; fi
    elif [ -n "$current" ]; then select_temirobot_java "$(dirname "$current")" && return 0
    fi
    return 1
}
if [ "$mode" != "--offline" ] && find_temirobot_java; then
    if [ -f "$jar" ]; then
        exec java "${args[@]}" -jar "$jar" "$mode"
    fi
    if [ -f ../tools/sim/build.py ]; then
        for interpreter in python3.11 python3; do
            if command -v "$interpreter" >/dev/null 2>&1 && "$interpreter" -B -c 'import sys; sys.exit(sys.version_info < (3, 11))'; then
                cd ..
                exec "$interpreter" -B tools/sim/build.py run --mode "${mode#--}"
            fi
        done
    fi
fi
if [ "$mode" != "--offline" ]; then
    echo "Для готового JAR нужна Java. Рекомендуется JDK 21 из Android Studio." >&2
    echo "Для пересборки из исходников нужны JDK 21 и Python 3.11." >&2
fi
if [ "$mode" = "--open" ] || [ "$mode" = "--offline" ]; then
    for page in sim/index.html index.html; do
        if [ -f "$page" ] && command -v open >/dev/null 2>&1; then
            echo "Открываю сохранённые матчи без Java. Живой режим Duo недоступен."
            exec open "$page"
        fi
    done
fi
echo "Для просмотра без Java откройте sim/index.html в распакованном комплекте." >&2
exit 1
