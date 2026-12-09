# Exit 0 when target\sixdegrees.jar is newer than every source file and pom.xml,
# exit 1 when it is missing or stale. start.bat rebuilds on a non-zero exit so the
# served page always matches the code in this folder.
$root = Split-Path -Parent $PSScriptRoot
$jarPath = Join-Path $root "target\sixdegrees.jar"
if (-not (Test-Path $jarPath)) { exit 1 }

$jarTime = (Get-Item $jarPath).LastWriteTimeUtc
$inputs = @()
foreach ($path in @((Join-Path $root "src"), (Join-Path $root "pom.xml"))) {
    if (Test-Path $path) { $inputs += Get-Item $path }
}
$newer = Get-ChildItem -Recurse -File -Path $inputs -ErrorAction SilentlyContinue |
    Where-Object { $_.LastWriteTimeUtc -gt $jarTime } |
    Select-Object -First 1
if ($newer) { exit 1 }
exit 0
