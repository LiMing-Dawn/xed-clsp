@echo off
call gradlew.bat :app:buildExtensionDebug
exit /b %errorlevel%
