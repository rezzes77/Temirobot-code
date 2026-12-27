@echo off
setlocal
cd /d "%~dp0"
set "TEMI_MODE=open"
if not "%~2"=="" goto usage
if "%~1"=="" goto runtime
if "%~1"=="--open" goto runtime
if "%~1"=="--offline" goto examples
if "%~1"=="--no-open" set "TEMI_MODE=no-open"
if "%~1"=="--check" set "TEMI_MODE=check"
if "%TEMI_MODE%"=="open" goto usage
:runtime
if defined JAVA_HOME if not exist "%JAVA_HOME%\bin\java.exe" set "JAVA_HOME="
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
where java >nul 2>nul
if errorlevel 1 goto offline
if not exist "Temirobot-Simulator.jar" goto source
java -ea -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Xms24m -Xmx88m -jar Temirobot-Simulator.jar --%TEMI_MODE%
if errorlevel 1 goto failed
exit /b 0
:source
where javac >nul 2>nul
if errorlevel 1 goto offline
if not exist "..\tools\sim\build.py" goto offline
where py >nul 2>nul
if errorlevel 1 goto python
py -3 -B -c "import sys;sys.exit(sys.version_info < (3,11))" >nul 2>nul
if errorlevel 1 goto python
cd ..
py -3 -B tools\sim\build.py run --mode %TEMI_MODE%
if errorlevel 1 goto failed
exit /b 0
:python
where python >nul 2>nul
if errorlevel 1 goto offline
python -B -c "import sys;sys.exit(sys.version_info < (3,11))" >nul 2>nul
if errorlevel 1 goto offline
cd ..
python -B tools\sim\build.py run --mode %TEMI_MODE%
if errorlevel 1 goto failed
exit /b 0
:offline
echo Use Java 21 with the JAR. Building from source also needs Python 3.11.
if not "%TEMI_MODE%"=="open" exit /b 1
:examples
set "TEMI_PAGE=index.html"
if exist "sim\index.html" set "TEMI_PAGE=sim\index.html"
if not exist "%TEMI_PAGE%" goto failed
echo Opening offline examples. Live Duo requires Java.
start "" "%~dp0%TEMI_PAGE%"
if errorlevel 1 goto failed
exit /b 0
:failed
echo The simulator could not start. Open sim\index.html in the extracted kit for offline examples.
if "%TEMI_MODE%"=="open" pause
exit /b 1
:usage
echo Start.cmd [--open^|--no-open^|--check^|--offline]
exit /b 2
