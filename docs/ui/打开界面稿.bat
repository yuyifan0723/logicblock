@echo off
rem Open the LogicBlock UI mockup gallery (index file is the 00_*.html in this folder).
setlocal
chcp 65001 >nul
cd /d "%~dp0"
for %%f in ("%~dp000_*.html") do (
  start "" "%%~ff"
  goto :done
)
echo No 00_*.html found in %~dp0
:done
endlocal
