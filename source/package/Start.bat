@echo off
rem Neuro desktop pet. Everything it needs is in this folder, nothing gets installed.
cd /d "%~dp0"
if not exist "jre\bin\javaw.exe" goto unzip
rem Java 25 only finds its files when Windows can write the name of the folder in the language of this PC, there is no ";" in it and no folder ends with "!"
for %%I in ("%~dp0.") do cd /d "%%~sI"
echo "%cd%\"| "%SystemRoot%\System32\findstr.exe" /L /C:"?" /C:";" /C:"!\\" >nul && goto name
rem the pet draws in the size Windows scales everything to
set "__COMPAT_LAYER=DPIUNAWARE"
start "" "jre\bin\javaw.exe" -Xmx512m -Dfile.encoding=UTF-8 -jar "Neurolings.jar" %*
exit /b

rem (in UTF-8 cmd loses its place after a line with Chinese in it: nothing may come after such a line)
:unzip
chcp 65001 >nul
echo.
echo   Please unzip the whole file into a folder first, then start Start.bat in that folder.
echo.
echo   請先把整個壓縮檔解壓縮到一個資料夾，再點兩下那個資料夾裡的 Start.bat。& echo.& pause & exit /b
:name
chcp 65001 >nul
echo.
echo   Java cannot read the name of this folder on this PC (special characters, or a name that ends with "!").
echo   Please move the folder NeuroPet somewhere else, for example to D:\NeuroPet, and start Start.bat there.
echo.
echo   這個資料夾的路徑裡有 Java 認不得的字（別國文字、表情符號、分號，或是用 ! 結尾）。請把 NeuroPet 資料夾搬到別的地方，例如 D:\NeuroPet，再點兩下裡面的 Start.bat。& echo.& pause & exit /b
