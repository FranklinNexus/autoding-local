#requires -Version 7.0
$ErrorActionPreference='Stop'
$research=Split-Path (Split-Path $PSScriptRoot)
$classes=Join-Path $research '../build/site-location-tests'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
& javac -encoding UTF-8 -d $classes (Join-Path $research 'android/src/org/autoding/research/SiteLocationPolicy.java') (Join-Path $PSScriptRoot 'SiteLocationPolicyHarness.java')
if($LASTEXITCODE -ne 0){throw 'Site location compilation failed'}
& java -cp $classes org.autoding.research.SiteLocationPolicyHarness
if($LASTEXITCODE -ne 0){throw 'Site location checks failed'}
$fixtures=@(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'fixtures/location-reader') -Filter '*.java' -Recurse | ForEach-Object FullName)
& javac -encoding UTF-8 -d $classes @fixtures (Join-Path $research 'android/src/org/autoding/research/SiteLocationReader.java')
if($LASTEXITCODE -ne 0){throw 'Site reader compilation failed'}
& java -cp $classes org.autoding.research.SiteReaderHarness
if($LASTEXITCODE -ne 0){throw 'Site reader checks failed'}
