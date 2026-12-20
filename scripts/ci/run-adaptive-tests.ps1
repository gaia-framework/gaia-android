# Each job runs on one fresh emulator. Gradle treats failed assumptions as
# successful skips, so verify the individual results before accepting the job.
param(
    [Parameter(Mandatory)]
    [ValidateSet('standard', 'fixtures')]
    [string] $Suite
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

function Assert-DeviceTestsPassed([string[]] $Expected) {
    $results = 'app/build/outputs/androidTest-results/connected'
    $reports = Get-ChildItem -LiteralPath $results -File -Recurse -Filter 'TEST-*.xml'
    $cases = foreach ($report in $reports) {
        $xml = [xml](Get-Content -LiteralPath $report.FullName -Raw)
        $xml.SelectNodes('//testcase')
    }

    foreach ($test in $Expected) {
        $found = @($cases | Where-Object { "$($_.classname)#$($_.name)" -ceq "com.gaiaframework.gaia.$test" })
        if ($found.Count -ne 1) {
            throw "Expected one result for $test, found $($found.Count)."
        }
        $problem = $found[0].SelectSingleNode('skipped|failure|error')
        if ($problem) {
            throw "$test reported $($problem.LocalName)."
        }
        Write-Host "Verified PASS $test"
    }
}

$gradle = if ($IsWindows) { '.\gradlew.bat' } else { './gradlew' }
$options = @('--no-daemon', '--stacktrace', '--max-workers=2', '-Dorg.gradle.jvmargs=-Xmx1536m')

$fixtures = @(
    'AdaptiveIdentityPresentationTest#settingsLayoutReference'
    'InsightNotificationEntryTest#accessWithdrawnAfterPostingBlocksTap'
    'InsightNotificationEntryTest#assignmentsArePrivateIndependentAndBoundToTheRestoredSession'
    'InsightNotificationEntryTest#coldRestorationBackgroundAndRunningTapsOpenExactlyOnce'
    'InsightNotificationEntryTest#differentServerCannotReuseTheSameIds'
    'InsightNotificationEntryTest#externalIntentCannotImpersonateAPrivateTap'
    'InsightNotificationEntryTest#otherAccountCannotReuseTheSameIds'
    'InsightNotificationEntryTest#signedOutCannotOpenOrMarkRead'
    'LiveCameraAcceptanceTest#aNewApprovalKeepsTheCameraUntilReviewThenStopsItBeforeOpeningActivity'
    'LiveCameraAcceptanceTest#fullScreenSharingKeepsCallControlsAndBackStopsOnlyTheCamera'
    'LiveCameraAcceptanceTest#nativePreviewAndAvcStreamMoveIndependently'
    'LiveCameraAcceptanceTest#simulatedCameraStopsWhenPausedOrReconnected'
    'NativeStockImeSelectionTest#realWordSelectionSurvivesStockKeyboardDismissalRecreationAndCollapse'
)

# AndroidJUnitRunner accepts Class#method selectors for both class and notClass.
# Keep notification grants and synthetic camera access off the standard device.
$selection = ($fixtures | ForEach-Object { "com.gaiaframework.gaia.$_" }) -join ','
if ($Suite -eq 'fixtures') {
    & $gradle @options :app:connectedDevelopmentDebugAndroidTest `
        "-Pandroid.testInstrumentationRunnerArguments.class=$selection" `
        '-Pandroid.testInstrumentationRunnerArguments.gaiaNotificationFixture=true' `
        '-Pandroid.testInstrumentationRunnerArguments.liveCameraFixture=true' `
        '-Pandroid.testInstrumentationRunnerArguments.nativeStockImeSelection=true'
    Assert-DeviceTestsPassed $fixtures
} else {
    & $gradle @options connectedDevelopmentDebugAndroidTest `
        "-Pandroid.testInstrumentationRunnerArguments.notClass=$selection" `
        '-Pandroid.testInstrumentationRunnerArguments.expectNotificationsDisabled=true'
    Assert-DeviceTestsPassed @(
        'InsightPushDeliveryTest#projectNeedsConsentAndOnlyCurrentEpisodeRecordsReceipt'
        'InsightPushDeliveryTest#checksPermissionSessionAndTargetBeforePrivateDisplay'
    )
}
