#requires -Version 7.0
$ErrorActionPreference='Stop'
$standalone=Split-Path $PSScriptRoot
$research=Split-Path $standalone
$classes=Join-Path $standalone 'build/attendance-display-tests'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$sources=@(
    (Join-Path $PSScriptRoot 'fixtures/schedule/org/json/JSONObject.java'),
    (Join-Path $PSScriptRoot 'fixtures/schedule/org/json/JSONArray.java'),
    (Join-Path $research 'android/src/org/autoding/research/AttendanceDisplay.java'),
    (Join-Path $PSScriptRoot 'AttendanceDisplayHarness.java')
)
& javac -encoding UTF-8 -d $classes @sources
if($LASTEXITCODE -ne 0){throw 'Attendance display compilation failed'}
& java -cp $classes org.autoding.research.AttendanceDisplayHarness
if($LASTEXITCODE -ne 0){throw 'Attendance display regression failed'}
