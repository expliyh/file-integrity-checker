@echo off
setlocal
set "GRADLE_VERSION=9.7.1"
set "GRADLE_SHA256=acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a"
if not defined GRADLE_USER_HOME set "GRADLE_USER_HOME=%USERPROFILE%\.gradle"
set "BOOTSTRAP=%GRADLE_USER_HOME%\bootstrap"
set "INSTALL_DIR=%BOOTSTRAP%\gradle-%GRADLE_VERSION%"
set "ARCHIVE=%BOOTSTRAP%\gradle-%GRADLE_VERSION%-bin.zip"
set "URL=https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip"

if not exist "%INSTALL_DIR%\bin\gradle.bat" (
  if not exist "%BOOTSTRAP%" mkdir "%BOOTSTRAP%" || exit /b 1
  powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -Command ^
    "$ErrorActionPreference='Stop'; $archive=$env:ARCHIVE;" ^
    "if (Test-Path $archive) { $actual=(Get-FileHash $archive -Algorithm SHA256).Hash.ToLowerInvariant(); if ($actual -ne $env:GRADLE_SHA256) { Remove-Item $archive -Force } };" ^
    "if (-not (Test-Path $archive)) { Write-Host 'Downloading Gradle %GRADLE_VERSION%...'; Invoke-WebRequest -Uri $env:URL -OutFile $archive };" ^
    "$actual=(Get-FileHash $archive -Algorithm SHA256).Hash.ToLowerInvariant(); if ($actual -ne $env:GRADLE_SHA256) { Remove-Item $archive -Force; throw 'Gradle archive checksum mismatch.' };" ^
    "$temp=Join-Path $env:BOOTSTRAP ('.gradle-%GRADLE_VERSION%-' + [Guid]::NewGuid()); try { Expand-Archive $archive $temp; if (Test-Path $env:INSTALL_DIR) { Remove-Item $env:INSTALL_DIR -Recurse -Force }; Move-Item (Join-Path $temp 'gradle-%GRADLE_VERSION%') $env:INSTALL_DIR } finally { if (Test-Path $temp) { Remove-Item $temp -Recurse -Force } }"
  if errorlevel 1 exit /b 1
)
call "%INSTALL_DIR%\bin\gradle.bat" %*
exit /b %ERRORLEVEL%
