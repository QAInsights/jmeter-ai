#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JMETER_HOME="${JMETER_HOME:-$HOME/apache-jmeter-5.6.3}"

if [ ! -d "$JMETER_HOME/lib" ] || [ ! -d "$JMETER_HOME/lib/ext" ]; then
    echo "Set JMETER_HOME to an Apache JMeter 5.6.3+ installation (got: $JMETER_HOME)" >&2
    exit 1
fi

JAR=""
POM_VERSION="$(awk -F'[<>]' '/<version>/{print $3; exit}' "$ROOT/pom.xml" 2>/dev/null || true)"
if [ -n "$POM_VERSION" ] && [ -f "$ROOT/target/jmeter-agent-$POM_VERSION.jar" ]; then
    JAR="$ROOT/target/jmeter-agent-$POM_VERSION.jar"
fi

if [ -z "$JAR" ]; then
    for candidate in "$ROOT"/target/jmeter-agent-*.jar; do
        [ -f "$candidate" ] || continue
        case "$(basename "$candidate")" in
            *-sources.jar|*-javadoc.jar|original-*|*-original-*.jar) continue ;;
        esac
        if [ -z "$JAR" ] || [ "$candidate" -nt "$JAR" ]; then
            JAR="$candidate"
        fi
    done
fi

if [ -z "$JAR" ]; then
    for candidate in "$JMETER_HOME"/lib/ext/jmeter-agent-*.jar; do
        [ -f "$candidate" ] || continue
        case "$(basename "$candidate")" in
            *-sources.jar|*-javadoc.jar|original-*|*-original-*.jar) continue ;;
        esac
        if [ -z "$JAR" ] || [ "$candidate" -nt "$JAR" ]; then
            JAR="$candidate"
        fi
    done
fi

if [ -z "$JAR" ]; then
    echo "No jmeter-agent-*.jar found in target/ or $JMETER_HOME/lib/ext" >&2
    exit 1
fi

exec java -Djava.awt.headless=true \
    -cp "$JAR:$JMETER_HOME/lib/*:$JMETER_HOME/lib/ext/*" \
    org.qainsights.jmeter.ai.daemon.FeatherWandDaemonMain \
    --jmeter-home "$JMETER_HOME" \
    "$@"
