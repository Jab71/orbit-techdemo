@echo off
setlocal
cd /d "%~dp0"
set "JAVA_HOME=%~dp0.toolchain\jdk"
set "ANDROID_HOME=%~dp0.toolchain\android-sdk"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%"
call gradlew.bat %*
exit /b %ERRORLEVEL%
