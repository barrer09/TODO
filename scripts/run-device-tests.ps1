param(
    [string]$Serial = "",
    [string]$TestClass = "",
    [switch]$SkipBuild,
    [string]$LogPath = "artifacts\instrumentation-latest.txt"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root

try {
    if (-not $SkipBuild) {
        Write-Host "Building app and androidTest APKs..."
        & "$Root\build.cmd"
        if ($LASTEXITCODE -ne 0) {
            Write-Error "Build failed with exit code $LASTEXITCODE"
            exit $LASTEXITCODE
        }
    }

    $sdkDirFromLocalProps = $null
    $localPropsPath = Join-Path $Root "local.properties"
    if (Test-Path $localPropsPath) {
        $sdkLine = Get-Content $localPropsPath | Where-Object { $_ -match "^\s*sdk\.dir\s*=" } | Select-Object -First 1
        if ($sdkLine) {
            $rawDir = ($sdkLine -split "=", 2)[1].Trim()
            $sdkDirFromLocalProps = $rawDir -replace "\\:", ":" -replace "\\\\", "\"
        }
    }

    $adbCandidates = New-Object System.Collections.Generic.List[string]
    if ($env:ANDROID_HOME) { $adbCandidates.Add((Join-Path $env:ANDROID_HOME "platform-tools\adb.exe")) }
    if ($env:ANDROID_SDK_ROOT) { $adbCandidates.Add((Join-Path $env:ANDROID_SDK_ROOT "platform-tools\adb.exe")) }
    if ($sdkDirFromLocalProps) { $adbCandidates.Add((Join-Path $sdkDirFromLocalProps "platform-tools\adb.exe")) }
    if ($env:LOCALAPPDATA) { $adbCandidates.Add((Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe")) }
    if ($env:USERPROFILE) { $adbCandidates.Add((Join-Path $env:USERPROFILE "AppData\Local\Android\Sdk\platform-tools\adb.exe")) }

    $adb = $null
    foreach ($candidate in $adbCandidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) {
            $adb = $candidate
            break
        }
    }
    if (-not $adb) {
        $adbCmd = Get-Command adb.exe -ErrorAction SilentlyContinue
        if ($adbCmd) { $adb = $adbCmd.Source }
    }
    if (-not $adb) {
        Write-Error "adb.exe not found. Set ANDROID_HOME or install Android SDK platform-tools."
        exit 2
    }

    if (-not $Serial) {
        $deviceLines = & $adb devices | Select-String "^\s*([^\s]+)\s+device\s*$"
        $devices = @($deviceLines | ForEach-Object { $_.Matches[0].Groups[1].Value })
        if ($devices.Count -eq 0) {
            Write-Error "No online Android device/emulator found."
            exit 3
        }
        if ($devices.Count -gt 1) {
            Write-Error "Multiple devices found ($($devices -join ', ')). Pass -Serial <id>."
            exit 3
        }
        $Serial = $devices[0]
    }

    $appApk = Join-Path $Root "app\build\outputs\apk\debug\app-debug.apk"
    $testApk = Join-Path $Root "app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk"
    if (-not (Test-Path $appApk) -or -not (Test-Path $testApk)) {
        Write-Error "APK files not found. Run without -SkipBuild."
        exit 4
    }

    Write-Host "Installing APKs on $Serial..."
    & $adb -s $Serial install -r $appApk
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & $adb -s $Serial install -r $testApk
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    $resolvedLog = if ([System.IO.Path]::IsPathRooted($LogPath)) { $LogPath } else { Join-Path $Root $LogPath }
    $logDir = Split-Path -Parent $resolvedLog
    if ($logDir -and -not (Test-Path $logDir)) {
        New-Item -ItemType Directory -Path $logDir -Force | Out-Null
    }

    $instrArgs = @("-s", $Serial, "shell", "am", "instrument", "-w", "-r")
    if ($TestClass) {
        $instrArgs += @("-e", "class", $TestClass)
    }
    $instrArgs += "com.drift.todo.test/androidx.test.runner.AndroidJUnitRunner"

    Write-Host "Running instrumentation tests on $Serial..."
    $output = & $adb @instrArgs 2>&1 | Out-String
    $adbExit = $LASTEXITCODE
    Set-Content -Path $resolvedLog -Value $output -Encoding UTF8
    Write-Host $output

    if ($adbExit -ne 0) {
        Write-Error "adb exited with code $adbExit"
        exit $adbExit
    }

    $hasFailureMarker = ($output -match "FAILURES!!!") -or
                        ($output -match "INSTRUMENTATION_FAILED") -or
                        ($output -match "Process crashed") -or
                        ($output -match "INSTRUMENTATION_STATUS_CODE:\s*-[12]\b")

    $okMatch = [regex]::Match($output, "OK \((\d+) tests?\)")
    if ($hasFailureMarker -or -not $okMatch.Success) {
        Write-Error "Instrumentation tests FAILED. See $resolvedLog"
        exit 1
    }

    $count = [int]$okMatch.Groups[1].Value
    if ($count -le 0) {
        Write-Error "Instrumentation reported 0 tests executed. See $resolvedLog"
        exit 1
    }

    Write-Host "PASS: $count instrumentation test(s) passed on $Serial. Log saved to $resolvedLog"
    exit 0
}
finally {
    Pop-Location
}
