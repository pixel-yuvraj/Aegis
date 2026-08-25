# ---------------------------------------------------------------------------
# PowerShell twin of tools/aegis-build.sh, for the Android Studio terminal.
# Keeps Gradle output OUT of the model context. See the .sh for full notes.
#
#   full output -> build\last-build.log   (gitignored + .claudeignored, UTF-8)
#   stdout      -> error lines only, in build order, capped at 40
#
#   .\tools\aegis-build.ps1 host | wire | meta | ios | apk | devcomp | device
#   .\tools\aegis-build.ps1 <raw gradle task...>
#
# 'device' needs $env:AEGIS_DEVICE = '1' and a physical phone attached.
# ---------------------------------------------------------------------------

$Root = Split-Path -Parent $PSScriptRoot
$Log  = Join-Path $Root 'build\last-build.log'
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $Log) | Out-Null

$tasks = switch ($args[0]) {
    'host'    { @(':shared:testAndroidHostTest') }
    'wire'    { @(':wire:jvmTest') }
    'meta'    { @(':shared:compileCommonMainKotlinMetadata') }
    'ios'     { @(':shared:compileKotlinIosSimulatorArm64', ':shared:compileKotlinIosArm64') }
    'apk'     { @(':androidApp:assembleDebug') }
    'devcomp' { @(':shared:compileAndroidDeviceTest') }
    'device'  {
        if ($env:AEGIS_DEVICE -ne '1') {
            Write-Error "REFUSED: 'device' needs a physical phone attached. Ask first, then set `$env:AEGIS_DEVICE='1'."
            exit 2
        }
        @(':shared:connectedAndroidDeviceTest')
    }
    default   { $args }
}

if (-not $tasks -or $tasks.Count -eq 0) {
    Write-Error "usage: .\tools\aegis-build.ps1 {host|wire|meta|ios|apk|devcomp|device|<gradle task...>}"
    exit 2
}

# Refuse tasks that link iOS test binaries (needs macOS). build/check only reach
# it through these, so the leaf tasks are named explicitly too.
$forbidden = '^(.*:)?(build|check|allTests|iosArm64Test|iosSimulatorArm64Test|' +
             'link(Debug|Release)TestIos(Arm64|SimulatorArm64))$'
$skip = $false
foreach ($t in $tasks) {
    if ($skip) { $skip = $false; continue }                 # -x operand EXCLUDES a task
    if ($t -in @('-x', '--exclude-task')) { $skip = $true; continue }
    if ($t -like '-*') { continue }
    if ($t -match $forbidden) {
        Write-Error "REFUSED: '$t' links iOS test binaries, which needs a macOS host. Use host/wire/meta/ios/apk or an explicit compile task."
        exit 2
    }
}

# Capture first, then write as UTF-8. Windows PowerShell 5.1's `*>` redirection
# writes UTF-16LE, which Git Bash `grep` cannot read — and build-fixer greps this
# log from bash.
$out = & (Join-Path $Root 'gradlew.bat') --console=plain @tasks 2>&1
$status = $LASTEXITCODE
$out | Out-File -FilePath $Log -Encoding utf8

# Keep the module segment when shortening absolute paths.
function Shorten($s) { $s -replace 'file:///.*?/(shared|wire|androidApp)/src/', '$1/src/' }

# Counts come from JUnit XML; Gradle prints no summary on success.
function Test-Counts {
    Get-ChildItem -Path $Root -Filter 'TEST-*.xml' -Recurse -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -match 'build[\\/]test-results' } |
        Group-Object { Split-Path -Leaf (Split-Path -Parent $_.FullName) } |
        ForEach-Object {
            $t = 0; $f = 0; $e = 0
            foreach ($x in $_.Group) {
                $m = Select-String -Path $x.FullName -Pattern 'tests="(\d+)".*?failures="(\d+)".*?errors="(\d+)"' |
                     Select-Object -First 1
                if ($m) {
                    $t += [int]$m.Matches[0].Groups[1].Value
                    $f += [int]$m.Matches[0].Groups[2].Value
                    $e += [int]$m.Matches[0].Groups[3].Value
                }
            }
            if ($t -gt 0) { "  $($_.Name): $t tests, $f failures, $e errors" }
        }
}

if ($status -eq 0) {
    Write-Output "BUILD OK  ($($tasks -join ' '))"
    Test-Counts
    Select-String -Path $Log -Pattern '^w: |Deprecated Gradle features|incompatible|will be removed' -CaseSensitive |
        ForEach-Object { (Shorten $_.Line).Trim() } | Select-Object -Unique -First 12
    exit 0
}

Write-Output "BUILD FAILED (exit $status) - full log: build\last-build.log"
Test-Counts
Write-Output '--- error lines (build order) ---'
$pattern = '^e: |^FAILURE|^\* What went wrong|^Caused by:|error:|Error:|Unresolved reference|' +
           'Could not (find|resolve|determine)|requires Gradle|Plugin \[id|Unsupported class file|' +
           'No matching variant|has no corresponding expected declaration|has no .*actual declaration|' +
           'FAILED$|tests? completed|There were failing tests|AssertionError|expected:.*but was:'
Select-String -Path $Log -Pattern $pattern |
    Where-Object { $_.Line -notmatch '^\s+at ' } |
    ForEach-Object { (Shorten $_.Line).Trim() } |
    Select-Object -Unique -First 40      # -Unique preserves first-seen order
Write-Output '--- end. Read more with: Select-String -Path build\last-build.log -Pattern ... ---'
exit $status
