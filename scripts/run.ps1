# Builds target\sixdegrees.jar if missing, then serves one graph.
#   scripts\run.ps1                          (data\simplewiki.graph if present, else data\mini.graph)
#   scripts\run.ps1 data\mini.graph
#   $env:SIXDEGREES_GRAPH = "data\mini.graph"; scripts\run.ps1
# Extra JVM flags come from $env:JAVA_OPTS (default -Xmx2g).
$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$graph = if ($args.Count -ge 1) { $args[0] } elseif ($env:SIXDEGREES_GRAPH) { $env:SIXDEGREES_GRAPH } elseif (Test-Path "data\simplewiki.graph") { "data\simplewiki.graph" } else { "data\mini.graph" }
if (-not (Test-Path $graph)) {
    Write-Error "graph not found: $graph"
    exit 1
}

if (-not (Test-Path "target\sixdegrees.jar")) {
    Write-Host "building target\sixdegrees.jar ..."
    if (Test-Path ".\mvnw.cmd") { & .\mvnw.cmd -q -B package } else { & mvn -q -B package }
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

$jvm = if ($env:JAVA_OPTS) { $env:JAVA_OPTS } else { "-Xmx2g" }
Write-Host "graph: $graph"
Write-Host "url  : http://127.0.0.1:8080/"
& java $jvm.Split(' ') "-Dstdout.encoding=UTF-8" -jar target\sixdegrees.jar serve --graph $graph
exit $LASTEXITCODE
