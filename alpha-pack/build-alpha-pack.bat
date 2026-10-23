@echo off
rem Double-click: builds "Alpha 1.1.2_01.zip" (an optional resource pack for Tekkit SMP / 1.12.2) from Mojang's own jars. Needs Java 11 or newer.
cd /d "%~dp0"
java BuildAlphaPack.java "Alpha 1.1.2_01.zip"
echo.
echo Put Alpha 1.1.2_01.zip in the pack's resourcepacks folder, then turn it on under Options, Resource Packs.
pause
