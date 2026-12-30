# Run after :app:assembleRelease. No connection or Android device required.
param([Parameter(Mandatory=$true)][string]$JsonJar)
$ErrorActionPreference='Stop'
$project=Split-Path $PSScriptRoot
$app=Join-Path $project 'app/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes'
$stubs=Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
$bin=Join-Path $project 'build/standalone-tests'
$lib=(Resolve-Path -LiteralPath $JsonJar).Path
New-Item -Path $bin -ItemType Directory -Force | Out-Null
$src=(Get-ChildItem -LiteralPath $PSScriptRoot -Recurse -Filter '*.java' -File).FullName
& javac --release 8 -encoding UTF-8 -cp "$app;$lib;$stubs" -d $bin $src
if($LASTEXITCODE -ne 0){throw 'test compilation failed'}
foreach($name in 'LyricsTest','QueueOrderTest','CloudTest','MockLogin','QrLayoutTest','CloudFeatureTest','AudioTagsTest','AudioLogicTest','MixTest','BrowseTrailTest'){
    & java -cp "$bin;$app;$lib;$stubs" "io.github.netodia.$name"
    if($LASTEXITCODE -ne 0){throw "$name failed"}
}
