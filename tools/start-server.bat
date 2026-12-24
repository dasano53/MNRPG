@echo off
rem Start the server from anywhere, even if this window does not have Java in PATH yet
for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-25*") do set "PATH=%%D\bin;%PATH%"
call "%~dp0..\server\run.bat"
