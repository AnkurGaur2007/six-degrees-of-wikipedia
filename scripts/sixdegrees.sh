#!/bin/sh
# Run the CLI: scripts/sixdegrees.sh solve --graph data/tiny.sixd --from A --to F
# JAVA_OPTS overrides the default heap, e.g. JAVA_OPTS="-Xmx4g" scripts/sixdegrees.sh info --graph ...
exec java ${JAVA_OPTS:--Xmx2g} -Dfile.encoding=UTF-8 -jar "$(dirname "$0")/../target/sixdegrees.jar" "$@"
