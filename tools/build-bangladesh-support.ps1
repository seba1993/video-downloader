$ErrorActionPreference='Stop'
$repo=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$portable=[IO.Path]::GetFullPath((Join-Path $repo '..\nuevabranch'))
$jdk='C:\Program Files\Java\jdk-9.0.4\bin'
$target=Join-Path $repo 'bangladesh-support\target'
$classes=Join-Path $target 'classes'
$tests=Join-Path $target 'test-classes'
New-Item -ItemType Directory -Path $classes,$tests -Force | Out-Null
$base=Join-Path $portable 'Downloader.jar'
$sources=@(Get-ChildItem (Join-Path $repo 'bangladesh-support\src\main\java') -Filter '*.java' | ForEach-Object FullName)
& "$jdk\javac.exe" -encoding UTF-8 -cp $base -d $classes $sources
if($LASTEXITCODE -ne 0){throw 'Bangladesh compilation failed'}
$jar=Join-Path $target 'BangladeshSupport.jar'
& "$jdk\jar.exe" --create --file $jar -C $classes .
if($LASTEXITCODE -ne 0){throw 'Bangladesh JAR build failed'}
$testSources=@(Get-ChildItem (Join-Path $repo 'bangladesh-support\src\test\java') -Filter '*.java' | ForEach-Object FullName)
& "$jdk\javac.exe" -encoding UTF-8 -cp "$base;$jar" -d $tests $testSources
if($LASTEXITCODE -ne 0){throw 'Bangladesh tests compilation failed'}
& "$jdk\java.exe" "-Dlog4j.configurationFile=$(Join-Path $repo 'app\src\test\resources\reliability-log4j.properties')" -cp "$tests;$jar;$base" BangladeshSupportTest
if($LASTEXITCODE -ne 0){throw 'Bangladesh tests failed'}
$smoke=Join-Path $target 'plugin-smoke'
$supports=Join-Path $smoke 'supports'
New-Item -ItemType Directory -Path $supports -Force | Out-Null
Get-ChildItem (Join-Path $portable 'supports') -Filter '*.jar' -File | Copy-Item -Destination $supports -Force
Copy-Item -LiteralPath $jar -Destination (Join-Path $supports 'BangladeshSupport.jar') -Force
& "$jdk\java.exe" "-Dlog4j.configurationFile=$(Join-Path $repo 'app\src\test\resources\reliability-log4j.properties')" -cp "$tests;$base" BangladeshPluginSmokeTest $smoke
if($LASTEXITCODE -ne 0){throw 'Packaged plugin compatibility test failed'}
Write-Output "BUILT=$jar"
