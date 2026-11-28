@echo off
call gradlew.bat :app:buildExtensionRelease
exit /b %errorlevel%
