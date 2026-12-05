param(
    [Parameter(Mandatory=$true)][string]$PaperHome,
    [string]$VelocityJar,
    [string]$JavaHome = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
if (!$JavaHome) { throw 'Set JAVA_HOME to a Java 25 JDK or pass -JavaHome.' }
$javac = Join-Path $JavaHome 'bin/javac.exe'
$jar = Join-Path $JavaHome 'bin/jar.exe'
$paperPath = (Resolve-Path -LiteralPath $PaperHome).Path
$root = $PSScriptRoot
$paperJars = @(Get-ChildItem -LiteralPath (Join-Path $paperPath 'libraries'),(Join-Path $paperPath 'versions') -Recurse -Filter '*.jar')
if (!$paperJars.Count) { throw 'PaperHome must be an initialized Paper 26.2 server directory containing libraries/ and versions/.' }
$classpath = $paperJars.FullName -join [IO.Path]::PathSeparator
$compileLibraries=Join-Path $root 'build/compile-libs'
New-Item -ItemType Directory -Force $compileLibraries | Out-Null
$annotations=Join-Path $compileLibraries 'annotations-26.0.2.jar'
if (!(Test-Path -LiteralPath $annotations)) { Invoke-WebRequest 'https://repo.maven.apache.org/maven2/org/jetbrains/annotations/26.0.2/annotations-26.0.2.jar' -OutFile $annotations }
if ((Get-FileHash -LiteralPath $annotations -Algorithm SHA256).Hash -ne '2037BE378980D3BA9333E97955F3B2CDE392AA124D04CA73CE2EEE6657199297') { throw 'Compile annotations checksum mismatch' }
$classpath += [IO.Path]::PathSeparator + $annotations
$backendDir = Join-Path $root 'build/backend'
$velocityDir = Join-Path $root 'build/velocity'
$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $backendDir,$velocityDir,$dist | Out-Null
Get-ChildItem -LiteralPath (Join-Path $root 'common/src'),(Join-Path $root 'backend/src') -Recurse -Filter '*.java' | ForEach-Object { '"' + $_.FullName.Replace('\','/') + '"' } | Set-Content -LiteralPath (Join-Path $root 'build/backend-sources.txt') -Encoding utf8
& $javac --release 25 -encoding UTF-8 -proc:none -cp $classpath -d $backendDir ('@' + (Join-Path $root 'build/backend-sources.txt'))
if ($LASTEXITCODE -ne 0) { throw 'Backend compilation failed.' }
Copy-Item -Path (Join-Path $root 'backend/resources/*') -Destination $backendDir -Recurse -Force
& $jar --create --file (Join-Path $dist 'CoreMaker-1.2.0.jar') -C $backendDir .
if ($LASTEXITCODE -ne 0) { throw 'Backend packaging failed.' }
if ($VelocityJar) {
    $velocityPath = (Resolve-Path -LiteralPath $VelocityJar).Path
    $velocityCp = $velocityPath
    $velocityLibraries = Join-Path (Split-Path -Parent $velocityPath) 'libraries'
    if (Test-Path -LiteralPath $velocityLibraries) { $velocityCp += [IO.Path]::PathSeparator + ((Get-ChildItem -LiteralPath $velocityLibraries -Recurse -Filter '*.jar').FullName -join [IO.Path]::PathSeparator) }
    Get-ChildItem -LiteralPath (Join-Path $root 'common/src'),(Join-Path $root 'velocity/src') -Recurse -Filter '*.java' | ForEach-Object { '"' + $_.FullName.Replace('\','/') + '"' } | Set-Content -LiteralPath (Join-Path $root 'build/velocity-sources.txt') -Encoding utf8
    & $javac --release 25 -encoding UTF-8 -proc:none -cp ($velocityCp + [IO.Path]::PathSeparator + $annotations) -d $velocityDir ('@' + (Join-Path $root 'build/velocity-sources.txt'))
    if ($LASTEXITCODE -ne 0) { throw 'Velocity compilation failed.' }
    Copy-Item -Path (Join-Path $root 'velocity/resources/*') -Destination $velocityDir -Recurse -Force
    & $jar --create --file (Join-Path $dist 'CoreMaker-Velocity-1.2.0.jar') -C $velocityDir .
    if ($LASTEXITCODE -ne 0) { throw 'Velocity packaging failed.' }
}
Get-ChildItem -LiteralPath $dist -Filter '*.jar' | Select-Object Name,Length
