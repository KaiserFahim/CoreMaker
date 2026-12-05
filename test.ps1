param([Parameter(Mandatory=$true)][string]$PaperHome,[string]$RedisUrl,[string]$JavaHome=$env:JAVA_HOME,[switch]$BuildProbe,[switch]$BuildListOnlyProbe)
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
$classes=Join-Path $root 'build/tests'
New-Item -ItemType Directory -Force $classes | Out-Null
$javac=Join-Path $JavaHome 'bin/javac.exe'
$java=Join-Path $JavaHome 'bin/java.exe'
& $javac --release 25 -encoding UTF-8 -cp (Join-Path $root 'build/backend') -d $classes (Join-Path $root 'tests/SharedTest.java')
if($LASTEXITCODE -ne 0){throw 'Test compilation failed'}
$testCp=$classes+[IO.Path]::PathSeparator+(Join-Path $root 'build/backend')
if($RedisUrl){ & $java -cp $testCp SharedTest $RedisUrl } else { & $java -cp $testCp SharedTest }
if($LASTEXITCODE -ne 0){throw 'Tests failed'}
if($BuildProbe){
    $paperJars=@(Get-ChildItem -LiteralPath (Join-Path $PaperHome 'libraries'),(Join-Path $PaperHome 'versions') -Recurse -Filter '*.jar')
    $probe=Join-Path $root 'build/probe'
    New-Item -ItemType Directory -Force $probe | Out-Null
    & $javac --release 25 -encoding UTF-8 -proc:none -cp ($paperJars.FullName -join ';') -d $probe (Join-Path $root 'tests/probe/CoreMakerProbe.java')
    if($LASTEXITCODE -ne 0){throw 'Probe compilation failed'}
    Copy-Item -LiteralPath (Join-Path $root 'tests/probe/plugin.yml') -Destination $probe -Force
    & (Join-Path $JavaHome 'bin/jar.exe') --create --file (Join-Path $root 'build/CoreMakerProbe.jar') -C $probe .
    if($LASTEXITCODE -ne 0){throw 'Probe packaging failed'}
    Write-Output 'Probe built at build/CoreMakerProbe.jar; use ONLY on an isolated test server.'
}
if($BuildListOnlyProbe){
    $paperJars=@(Get-ChildItem -LiteralPath (Join-Path $PaperHome 'libraries'),(Join-Path $PaperHome 'versions') -Recurse -Filter '*.jar')
    $probe=Join-Path $root 'build/list-only-probe'
    New-Item -ItemType Directory -Force $probe | Out-Null
    $probeCp=($paperJars.FullName -join [IO.Path]::PathSeparator)+[IO.Path]::PathSeparator+(Join-Path $root 'build/compile-libs/annotations-26.0.2.jar')
    & $javac --release 25 -encoding UTF-8 -proc:none -cp $probeCp -d $probe (Join-Path $root 'tests/probe/ListOnlyProbe.java')
    if($LASTEXITCODE -ne 0){throw 'List-only probe compilation failed'}
    Copy-Item -LiteralPath (Join-Path $root 'tests/probe/list-only-plugin.yml') -Destination (Join-Path $probe 'plugin.yml') -Force
    & (Join-Path $JavaHome 'bin/jar.exe') --create --file (Join-Path $root 'build/CoreMakerListOnlyProbe.jar') -C $probe .
    if($LASTEXITCODE -ne 0){throw 'List-only probe packaging failed'}
    Write-Output 'Built build/CoreMakerListOnlyProbe.jar; use ONLY on an isolated test server with the five default names and ping range 50-90.'
}
