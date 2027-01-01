@echo off
setlocal EnableDelayedExpansion
title 3D Ski Resort - Android Emulator

cd /d "%~dp0"

set "SDK_DIR=%LOCALAPPDATA%\Android\Sdk"
if defined ANDROID_HOME set "SDK_DIR=%ANDROID_HOME%"

set "EMULATOR=%SDK_DIR%\emulator\emulator.exe"
set "ADB=%SDK_DIR%\platform-tools\adb.exe"
set "AVD_NAME=SkiResort_API35"
set "APP_ID=app.skiresort3d"
set "MAIN_ACTIVITY=app.skiresort3d/.MainActivity"
set "GPU_MODE=%~1"
if "%GPU_MODE%"=="" set "GPU_MODE=auto"

if not exist "%EMULATOR%" (
    echo [ERROR] Emulator not found at: %EMULATOR%
    pause
    exit /b 1
)

if not exist "%ADB%" (
    echo [ERROR] ADB not found at: %ADB%
    pause
    exit /b 1
)

"%ADB%" start-server >nul 2>&1

"%ADB%" devices | findstr /R "emulator-[0-9]*[ \t]*device" >nul
if %errorlevel%==0 (
    echo Emulator is already running.
    goto :INSTALL_AND_LAUNCH
)

echo Starting Android Emulator (%AVD_NAME%, gpu=%GPU_MODE%, cold boot)...
start "" "%EMULATOR%" -avd %AVD_NAME% -gpu %GPU_MODE% -no-snapshot-load

echo Waiting for device to come online...
"%ADB%" wait-for-device

echo Waiting for Android OS boot to complete...
:WAIT_BOOT
timeout /t 2 /nobreak >nul
for /f "delims=" %%A in ('"%ADB%" shell getprop sys.boot_completed 2^>nul') do set "BOOTED=%%A"
if not "%BOOTED%"=="1" goto :WAIT_BOOT

echo Emulator booted successfully!

:INSTALL_AND_LAUNCH
echo Building and installing %APP_ID%...
call gradlew.bat installDebug
if errorlevel 1 (
    echo [ERROR] Gradle installDebug failed.
    pause
    exit /b 1
)

echo Launching %MAIN_ACTIVITY%...
"%ADB%" shell am start -n %MAIN_ACTIVITY%
if errorlevel 1 (
    echo [ERROR] Failed to launch app.
    pause
    exit /b 1
)

echo Done!
timeout /t 3 /nobreak >nul
exit /b 0
