#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "$0")" && pwd)
PAPER_HOME=${1:?Usage: ./build.sh /path/to/initialized-paper-26.2 [/path/to/velocity.jar]}
VELOCITY_JAR=${2:-}
JAVAC=${JAVA_HOME:+$JAVA_HOME/bin/}javac
JAR=${JAVA_HOME:+$JAVA_HOME/bin/}jar
mkdir -p "$ROOT/build/backend" "$ROOT/build/velocity" "$ROOT/dist"
mapfile -d '' LIBRARIES < <(find "$PAPER_HOME/libraries" "$PAPER_HOME/versions" -name '*.jar' -print0)
if (( ${#LIBRARIES[@]} == 0 )); then echo 'PaperHome must contain libraries/ and versions/ from Paper 26.2.' >&2; exit 1; fi
CLASSPATH=$(IFS=:; echo "${LIBRARIES[*]}")
ANNOTATIONS="$ROOT/build/annotations-26.0.2.jar"
if [[ ! -f "$ANNOTATIONS" ]]; then curl -fL https://repo.maven.apache.org/maven2/org/jetbrains/annotations/26.0.2/annotations-26.0.2.jar -o "$ANNOTATIONS"; fi
echo "2037be378980d3ba9333e97955f3b2cde392aa124d04ca73ce2eee6657199297  $ANNOTATIONS" | sha256sum -c -
CLASSPATH="$CLASSPATH:$ANNOTATIONS"
mapfile -d '' SOURCES < <(find "$ROOT/common/src" "$ROOT/backend/src" -name '*.java' -print0)
"$JAVAC" --release 25 -encoding UTF-8 -proc:none -cp "$CLASSPATH" -d "$ROOT/build/backend" "${SOURCES[@]}"
cp -R "$ROOT/backend/resources/." "$ROOT/build/backend/"
"$JAR" --create --file "$ROOT/dist/CoreMaker-1.2.0.jar" -C "$ROOT/build/backend" .
if [[ -n "$VELOCITY_JAR" ]]; then
  mapfile -d '' SOURCES < <(find "$ROOT/common/src" "$ROOT/velocity/src" -name '*.java' -print0)
  VELOCITY_CP="$VELOCITY_JAR:$ANNOTATIONS"
  if [[ -d "$(dirname "$VELOCITY_JAR")/libraries" ]]; then
    mapfile -d '' VELOCITY_LIBS < <(find "$(dirname "$VELOCITY_JAR")/libraries" -name '*.jar' -print0)
    VELOCITY_CP="$VELOCITY_CP:$(IFS=:; echo "${VELOCITY_LIBS[*]}")"
  fi
  "$JAVAC" --release 25 -encoding UTF-8 -proc:none -cp "$VELOCITY_CP" -d "$ROOT/build/velocity" "${SOURCES[@]}"
  cp -R "$ROOT/velocity/resources/." "$ROOT/build/velocity/"
  "$JAR" --create --file "$ROOT/dist/CoreMaker-Velocity-1.2.0.jar" -C "$ROOT/build/velocity" .
fi
echo "Built plugin jars in $ROOT/dist"
