# Installs the built launcher on a clean GitHub machine the way a player does, starts it and removes it again.
# Runs before the draft release is made, so an installer that does not install or does not open never becomes one.
#
#   pwsh launcher/scripts/smoke-installer.ps1 -Setup out/Phase.Core_X_x64-setup.exe -Version X -Previous <url>
#
# -Previous: the installer of the last release. It is installed and started first, then the new one goes over it.
# Without one the update is not checked, and that has to be said aloud: -NoPrevious.
param(
  [Parameter(Mandatory)][string]$Setup,
  [Parameter(Mandatory)][string]$Version,
  [string]$Previous,
  [switch]$NoPrevious
)
$ErrorActionPreference = 'Stop'
# It installs, starts and uninstalls Phase Core for the current user: never on a computer where somebody plays.
if ($env:GITHUB_ACTIONS -ne 'true') { throw 'This check is only for GitHub Actions.' }

if (-not $Previous -and -not $NoPrevious) { throw 'Give -Previous, or -NoPrevious to leave the update unchecked.' }

$dir = Join-Path $env:LOCALAPPDATA 'Phase Core'
$exe = Join-Path $dir 'phase-core-launcher.exe'
$data = Join-Path $env:APPDATA 'app.phasecore.launcher'
$port = 9333

function Install([string]$file) {
  $p = Start-Process $file -ArgumentList '/S' -PassThru
  if (-not $p.WaitForExit(120000)) { $p.Kill(); throw "$file did not finish in 2 minutes" }
  if ($p.ExitCode) { throw "$file ended with code $($p.ExitCode)" }
  if (-not (Test-Path $exe)) { throw "$exe is missing after the installation" }
}

# The page is looked at through the debug port. The GitHub machine runs everything as an administrator, and there
# WebView2 left the environment variable out (seen in its command line): the same argument goes in as a machine policy.
$policy = 'HKLM:\SOFTWARE\Policies\Microsoft\Edge\WebView2\AdditionalBrowserArguments'
New-Item $policy -Force | Out-Null
New-ItemProperty $policy -Name 'phase-core-launcher.exe' -Value "--remote-debugging-port=$port" -PropertyType String -Force | Out-Null

# What the machine shows when the window does not come: processes, the debug port and a picture of the screen.
function Show-State {
  Write-Host '--- state'
  Get-CimInstance Win32_Process | Where-Object { $_.Name -match 'phase-core|msedgewebview2|setup|WerFault' } | ForEach-Object { Write-Host "$($_.ProcessId) $($_.Name) $($_.CommandLine)" }
  try { Write-Host (Invoke-WebRequest "http://127.0.0.1:$port/json" -TimeoutSec 3).Content } catch { Write-Host "port ${port}: $_" }
  $wv = Get-ItemProperty 'HKLM:\SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}' -ErrorAction SilentlyContinue
  Write-Host "WebView2 $($wv.pv)"
  try {
    Add-Type -AssemblyName System.Windows.Forms, System.Drawing
    $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
    $bmp = [System.Drawing.Bitmap]::new($b.Width, $b.Height)
    [System.Drawing.Graphics]::FromImage($bmp).CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
    $bmp.Save((Join-Path $env:RUNNER_TEMP 'smoke.png'))
  } catch { Write-Host "no picture: $_" }
}

# Starts the launcher, waits for its page inside the window, closes it.
function Open-Launcher {
  $p = Start-Process $exe -PassThru
  try {
    $page = $null
    foreach ($i in 1..90) { # the first start of WebView2 on a fresh machine is slow
      Start-Sleep 1
      if ($p.HasExited) { throw "The launcher closed itself with code $($p.ExitCode)" }
      try { $page = (Invoke-RestMethod "http://127.0.0.1:$port/json" -TimeoutSec 2) | Where-Object { $_.type -eq 'page' -and $_.url -match 'tauri' } | Select-Object -First 1 } catch { }
      if ($page) { break }
    }
    if (-not $page) { Show-State; throw 'The launcher window did not load its page in 90 seconds' }
    Start-Sleep 5
    $p.Refresh()
    if ($p.HasExited) { throw "The launcher closed itself with code $($p.ExitCode)" }
    if (-not $p.MainWindowHandle -or -not $p.Responding) { throw 'The launcher has no window that answers' }
    Write-Host "  window open: $($page.title), $($page.url)"
  } finally {
    if (-not $p.HasExited) {
      [void]$p.CloseMainWindow()
      if (-not $p.WaitForExit(10000)) { $p.Kill(); $p.WaitForExit() }
    }
  }
}

if ($Previous) {
  Write-Host "Previous release: $Previous"
  $old = Join-Path $env:RUNNER_TEMP 'previous-setup.exe'
  Invoke-WebRequest $Previous -OutFile $old
  Install $old
  Open-Launcher
  # a file of the player: the update must leave the data folder alone
  New-Item -ItemType Directory -Force $data | Out-Null
  Set-Content (Join-Path $data 'smoke.txt') 'kept'
}

Write-Host "Installing $Setup"
Install (Resolve-Path $Setup).Path
$found = (Get-Item $exe).VersionInfo.ProductVersion
if ($found -notlike "$Version*") { throw "The installed launcher says $found, expected $Version" }
$jars = @(Get-ChildItem $dir -Filter 'phase-core-*.jar' | ForEach-Object Name)
if (-not $jars) { throw 'The mod is not next to the launcher' }
$versions = @($jars | ForEach-Object { if ($_ -match '^phase-core-(\d+\.\d+\.\d+)') { $Matches[1] } } | Select-Object -Unique)
if ($versions.Count -ne 1) { throw "Mods of different versions next to the launcher: $($jars -join ', ')" }
Write-Host "  installed $found with $($jars -join ', ')"
Open-Launcher
if ($Previous -and (Get-Content (Join-Path $data 'smoke.txt')) -ne 'kept') { throw 'The update touched the data of the player' }

Write-Host 'Removing'
$un = Start-Process (Join-Path $dir 'uninstall.exe') -ArgumentList '/S' -PassThru
[void]$un.WaitForExit(60000)
foreach ($i in 1..30) { if (-not (Test-Path $dir)) { break }; Start-Sleep 1 } # the uninstaller goes on from a copy of itself
$left = @(Get-ChildItem $dir -Recurse -File -ErrorAction SilentlyContinue | ForEach-Object Name)
if ($left) { throw "Left after the removal: $($left -join ', ')" }
Write-Host 'The installer works.'
