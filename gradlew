#!/usr/bin/env sh
set -eu

GRADLE_VERSION=9.7.1
GRADLE_SHA256=acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a
GRADLE_USER_HOME=${GRADLE_USER_HOME:-"$HOME/.gradle"}
INSTALL_DIR="$GRADLE_USER_HOME/bootstrap/gradle-$GRADLE_VERSION"
ARCHIVE="$GRADLE_USER_HOME/bootstrap/gradle-$GRADLE_VERSION-bin.zip"
URL="https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"

verify_archive() {
    if command -v sha256sum >/dev/null 2>&1; then
        printf '%s  %s\n' "$GRADLE_SHA256" "$ARCHIVE" | sha256sum -c - >/dev/null
    elif command -v shasum >/dev/null 2>&1; then
        actual=$(shasum -a 256 "$ARCHIVE" | awk '{print $1}')
        [ "$actual" = "$GRADLE_SHA256" ]
    else
        echo "A SHA-256 utility (sha256sum or shasum) is required." >&2
        return 1
    fi
}

if [ ! -x "$INSTALL_DIR/bin/gradle" ]; then
    mkdir -p "$GRADLE_USER_HOME/bootstrap"
    if [ ! -f "$ARCHIVE" ] || ! verify_archive; then
        rm -f "$ARCHIVE"
        echo "Downloading Gradle $GRADLE_VERSION..." >&2
        if command -v curl >/dev/null 2>&1; then
            curl --fail --location --retry 3 --output "$ARCHIVE" "$URL"
        elif command -v wget >/dev/null 2>&1; then
            wget --tries=3 --output-document="$ARCHIVE" "$URL"
        else
            echo "curl or wget is required to download Gradle." >&2
            exit 1
        fi
        verify_archive || { echo "Gradle archive checksum mismatch." >&2; rm -f "$ARCHIVE"; exit 1; }
    fi
    command -v unzip >/dev/null 2>&1 || { echo "unzip is required to install Gradle." >&2; exit 1; }
    TEMP_DIR="$GRADLE_USER_HOME/bootstrap/.gradle-$GRADLE_VERSION-$$"
    trap 'rm -rf "$TEMP_DIR"' EXIT HUP INT TERM
    rm -rf "$TEMP_DIR"
    mkdir -p "$TEMP_DIR"
    unzip -q "$ARCHIVE" -d "$TEMP_DIR"
    rm -rf "$INSTALL_DIR"
    mv "$TEMP_DIR/gradle-$GRADLE_VERSION" "$INSTALL_DIR"
    rm -rf "$TEMP_DIR"
    trap - EXIT HUP INT TERM
fi

exec "$INSTALL_DIR/bin/gradle" "$@"
