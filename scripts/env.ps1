# Point this PowerShell session at a JDK without touching the system-wide JAVA_HOME.
#   . scripts\env.ps1
#   $env:CORPUNK_JDK = 'C:\Program Files\Microsoft\jdk-17.0.13+11'; . scripts\env.ps1

$candidates = @()
if ($env:CORPUNK_JDK) { $candidates += $env:CORPUNK_JDK }
$candidates += @(
    'C:\Program Files\Microsoft\jdk-17.0.13+11',
    'C:\Program Files\Eclipse Adoptium\jdk-17',
    'C:\Program Files\Java\jdk-17'
)
if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
$candidates += (Get-ChildItem 'C:\Program Files\Microsoft' -Directory -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName)

$jdk = $candidates | Where-Object { $_ -and (Test-Path (Join-Path $_ 'bin\java.exe')) } | Select-Object -First 1
if (-not $jdk) {
    Write-Error "corpunk: no usable JDK found. Set `$env:CORPUNK_JDK to a JDK 17+ home."
    return
}

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"
Write-Host "corpunk: JAVA_HOME=$jdk"
& "$jdk\bin\java.exe" -version 2>&1 | Select-Object -First 1
Write-Host "Now run: .\gradlew.bat build test   (from the repository root)"
