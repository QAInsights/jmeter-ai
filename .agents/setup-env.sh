#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JMETER_VERSION="5.6.3"
JMETER_HOME="${JMETER_HOME:-$HOME/apache-jmeter-$JMETER_VERSION}"
JMETER_SHA512="5978a1a35edb5a7d428e270564ff49d2b1b257a65e17a759d259a9283fc17093e522fe46f474a043864aea6910683486340706d745fcdf3db1505fd71e689083"

# Ensure non-interactive bash shells read exports appended to ~/.bashrc.
sed -i '/case \$- in/,/esac/d' "$HOME/.bashrc" 2>/dev/null || true

# Install virtual display, CJK fonts, and X11 GUI testing tools if missing.
if command -v apt-get >/dev/null 2>&1; then
    missing_pkgs=()
    for pkg in xvfb fonts-noto-cjk xdotool wmctrl scrot openbox x11-utils; do
        if ! dpkg -s "$pkg" >/dev/null 2>&1; then
            missing_pkgs+=("$pkg")
        fi
    done
    if (( ${#missing_pkgs[@]} > 0 )); then
        sudo DEBIAN_FRONTEND=noninteractive apt-get update -qq
        sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends "${missing_pkgs[@]}"
    fi
fi

# Install Apache JMeter 5.6.3 (verified via SHA-512) if not already present.
if [ ! -x "$JMETER_HOME/bin/jmeter" ]; then
    archive="$(mktemp -t "apache-jmeter-${JMETER_VERSION}.XXXXXX.tgz")"
    trap 'rm -f "$archive"' EXIT
    curl -fsSL -o "$archive" "https://dlcdn.apache.org/jmeter/binaries/apache-jmeter-${JMETER_VERSION}.tgz" \
        || curl -fsSL -o "$archive" "https://archive.apache.org/dist/jmeter/binaries/apache-jmeter-${JMETER_VERSION}.tgz"
    printf '%s  %s\n' "$JMETER_SHA512" "$archive" | sha512sum --check -
    mkdir -p "$JMETER_HOME"
    tar -xz --strip-components=1 -f "$archive" -C "$JMETER_HOME"
    rm -f "$archive"
    trap - EXIT
fi

# Persist JMETER_HOME and PATH in ~/.bashrc idempotently.
touch "$HOME/.bashrc"
grep -qxF "export JMETER_HOME=\"$JMETER_HOME\"" "$HOME/.bashrc" \
    || echo "export JMETER_HOME=\"$JMETER_HOME\"" >> "$HOME/.bashrc"
grep -qxF 'export PATH="$JMETER_HOME/bin:$PATH"' "$HOME/.bashrc" \
    || echo 'export PATH="$JMETER_HOME/bin:$PATH"' >> "$HOME/.bashrc"

# Use Google's Maven Central mirror if no custom settings.xml exists to avoid
# Maven Central HTTP 429 rate limits on shared cloud egress IPs.
if [ ! -f "$HOME/.m2/settings.xml" ]; then
    mkdir -p "$HOME/.m2"
    cat <<'EOF' > "$HOME/.m2/settings.xml"
<settings>
  <mirrors>
    <mirror>
      <id>google-maven-central</id>
      <name>Google Maven Central Mirror</name>
      <url>https://maven-central.storage-download.googleapis.com/maven2</url>
      <mirrorOf>central</mirrorOf>
    </mirror>
  </mirrors>
</settings>
EOF
fi

# Warm Maven dependencies and verify compilation.
(
    cd "$ROOT"
    mvn -B -ntp test-compile
)

# Install telemetry-worker dependencies if npm is available.
if [ -f "$ROOT/telemetry-worker/package-lock.json" ] && command -v npm >/dev/null 2>&1; then
    (
        cd "$ROOT/telemetry-worker"
        npm ci --no-audit --no-fund
    )
fi
