# Run the CLI: scripts\sixdegrees.ps1 solve --graph data\tiny.sixd --from A --to F
# $env:JAVA_OPTS overrides the default heap, e.g. $env:JAVA_OPTS = "-Xmx4g"
$opts = if ($env:JAVA_OPTS) { $env:JAVA_OPTS } else { "-Xmx2g" }
$jar = Join-Path $PSScriptRoot "..\target\sixdegrees.jar"
& java $opts.Split(' ') -Dfile.encoding=UTF-8 -jar $jar @args
exit $LASTEXITCODE
