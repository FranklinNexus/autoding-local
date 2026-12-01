#requires -Version 7.0
$ErrorActionPreference='Stop'
$research=Split-Path $PSScriptRoot
$checks=@('test/Test-NativeUnlock.ps1','test/Test-GpsCleanup.ps1',
 'standalone/test/Test-NativeRunPolicy.ps1','standalone/test/Test-NativeScheduler.ps1',
 'standalone/test/Test-SiteLocation.ps1','standalone/test/Test-AttendanceDisplay.ps1','standalone/test/Test-ReceiptParser.ps1',
 'standalone/test/Test-TrialStartGuard.ps1','standalone/test/Test-EarlyCheckoutParser.ps1',
 'standalone/test/Test-CheckoutSuccessParser.ps1')
foreach($check in $checks){
    & pwsh -NoProfile -File (Join-Path $research $check)
    if($LASTEXITCODE -ne 0){throw "Standalone check failed: $check"}
}
Write-Output 'Standalone checks passed. These are synthetic checks; device acceptance is separate.'
