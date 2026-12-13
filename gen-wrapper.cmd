@echo off
setlocal
cd /d "%~dp0"
set "JAVA_HOME=%~dp0.toolchain\jdk"
set "ANDROID_HOME=%~dp0.toolchain\android-sdk"
set "PATH=%JAVA_HOME%\bin;%PATH%"
call "%~dp0.toolchain\gradle-dist\gradle-8.9\bin\gradle.bat" wrapper --gradle-version 8.9 --distribution-type bin
exit /b %ERRORLEVEL%
