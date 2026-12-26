@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
if exist "Temirobot-Simulator.jar" (
  java -ea -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Xms24m -Xmx88m -jar Temirobot-Simulator.jar --open
  if errorlevel 1 pause
  exit /b
)
where javac >nul 2>nul
if errorlevel 1 goto offline
where py >nul 2>nul
if errorlevel 1 goto offline
if not exist "..\tools\sim\build.py" goto offline
cd ..
py -3 -B tools\sim\build.py run
if errorlevel 1 pause
exit /b
:offline
start "" "%~dp0index.html"
