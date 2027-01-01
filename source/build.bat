@echo off
rem Builds Neurolings.jar and target\lib using JDK 25 and Maven.
setlocal
cd /d "%~dp0"
if exist target\combined-src rmdir /s /q target\combined-src
call mvn -q clean package || goto bad
copy /y target\Neurolings.jar Neurolings.jar >nul || goto bad
echo Done: Neurolings.jar
exit /b 0
:bad
echo The build did not work.
exit /b 1
