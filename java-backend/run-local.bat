@echo off
set "JAVA_HOME=%LOCALAPPDATA%\Programs\JavaTools\jdk-21"
set "MAVEN_HOME=%LOCALAPPDATA%\Programs\JavaTools\maven"
set "PATH=%JAVA_HOME%\bin;%MAVEN_HOME%\bin;%PATH%"
set "MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT"
cd /d "%~dp0"
call "%MAVEN_HOME%\bin\mvn.cmd" spring-boot:run "-Dspring-boot.run.profiles=local"
pause
