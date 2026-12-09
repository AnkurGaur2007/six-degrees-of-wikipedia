#!/bin/sh
# Builds target/sixdegrees.jar if missing, then serves one graph.
#   scripts/run.sh [GRAPH]            e.g. scripts/run.sh data/mini.graph
#   SIXDEGREES_GRAPH=data/mini.graph scripts/run.sh
# Default graph: data/simplewiki.graph if it exists, else data/mini.graph.
# Extra JVM flags come from JAVA_OPTS (default -Xmx2g).
set -e
cd "$(dirname "$0")/.." || exit 1

GRAPH=${1:-${SIXDEGREES_GRAPH:-}}
if [ -z "$GRAPH" ]; then
  if [ -f data/simplewiki.graph ]; then GRAPH=data/simplewiki.graph; else GRAPH=data/mini.graph; fi
fi
if [ ! -f "$GRAPH" ]; then
  echo "graph not found: $GRAPH" >&2
  exit 1
fi

if [ ! -f target/sixdegrees.jar ]; then
  echo "building target/sixdegrees.jar ..."
  if [ -x ./mvnw ]; then sh ./mvnw -q -B package; else mvn -q -B package; fi
fi

echo "graph: $GRAPH"
echo "url  : http://127.0.0.1:8080/"
exec java ${JAVA_OPTS:--Xmx2g} -Dstdout.encoding=UTF-8 -jar target/sixdegrees.jar serve --graph "$GRAPH"
