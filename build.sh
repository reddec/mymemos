#!/usr/bin/env bash
# Builds with the toolchain staged inside .build-env (no writes to $HOME required).
set -euo pipefail
cd "$(dirname "$0")"
ENV="$PWD/.build-env"
export JAVA_HOME="$ENV/jdk"
export ANDROID_HOME="$ENV/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="$ENV/gradle-home"
# ANDROID_USER_HOME only: setting ANDROID_PREFS_ROOT as well makes AGP refuse to start.
export ANDROID_USER_HOME="$ENV/home"
export TMPDIR="$ENV/tmp"
mkdir -p "$TMPDIR" "$GRADLE_USER_HOME"

# $HOME is read-only here, and the Android plugin insists on writing under user.home.
cat > "$GRADLE_USER_HOME/gradle.properties" <<EOF
org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8 -Duser.home=$ENV/home -Djava.io.tmpdir=$TMPDIR
EOF
export JAVA_OPTS="-Duser.home=$ENV/home -Djava.io.tmpdir=$TMPDIR"

exec "$ENV/gradle/bin/gradle" \
  -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8 -Duser.home=$ENV/home -Djava.io.tmpdir=$TMPDIR" \
  "$@"
