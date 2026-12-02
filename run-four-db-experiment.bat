@echo off
setlocal EnableExtensions DisableDelayedExpansion
cd /d "%~dp0"

if /I "%~1"=="--help" goto help
if /I "%~1"=="/?" goto help
if not "%~3"=="" goto usageError

set "EXPERIMENT_PROFILE=%~1"
if not defined EXPERIMENT_PROFILE set "EXPERIMENT_PROFILE=h2"
if "%EXPERIMENT_PROFILE%"=="h2" goto validProfile
if "%EXPERIMENT_PROFILE%"=="mssql" goto validProfile
if "%EXPERIMENT_PROFILE%"=="postgresql" goto validProfile
if "%EXPERIMENT_PROFILE%"=="oracle" goto validProfile
goto usageError

:validProfile
set "EXPERIMENT_OUTPUT=%~2"
if not defined EXPERIMENT_OUTPUT set "EXPERIMENT_OUTPUT=results/%EXPERIMENT_PROFILE%-%RANDOM%-%RANDOM%"
if "%EXPERIMENT_PROFILE%"=="h2" goto run
if "%EXPERIMENT_PROFILE%"=="oracle" goto oracleCredentials
if not defined LAB_USER goto missingCredentials
if not defined LAB_PASS goto missingCredentials
goto run

:oracleCredentials
if not defined LAB_ADMIN_PASS goto missingCredentials

:run
call scripts\set-java.bat
if errorlevel 1 exit /b 1
set "MAVEN_OPTS=-Xms32m -Xmx512m -XX:MaxMetaspaceSize=192m -XX:+UseSerialGC"
echo Running FourDbExperiment for %EXPERIMENT_PROFILE%.
echo Output prefix: "%EXPERIMENT_OUTPUT%"
call mvn -q -DskipTests compile
if errorlevel 1 exit /b 1
call mvn -q exec:java "-Dexec.mainClass=edu.diploma.deadlocklab.experiment.FourDbExperiment" "-Dexec.args=%EXPERIMENT_PROFILE% '%EXPERIMENT_OUTPUT%'"
set "EXPERIMENT_EXIT=%ERRORLEVEL%"
if not "%EXPERIMENT_EXIT%"=="0" goto failed
echo Experiment completed. Results: "%EXPERIMENT_OUTPUT%-work.csv"
exit /b 0

:failed
echo Experiment failed. Exit code: %EXPERIMENT_EXIT%
exit /b %EXPERIMENT_EXIT%

:missingCredentials
echo SQL Server and PostgreSQL require LAB_USER and LAB_PASS.
echo Oracle requires LAB_ADMIN_PASS for SYSTEM.
echo Start the database before running this script. See README.md.
exit /b 1

:usageError
echo Invalid arguments. Use --help for usage.
exit /b 1

:help
echo Usage: run-four-db-experiment.bat [h2^|mssql^|postgresql^|oracle] [output-prefix]
echo Default profile: h2. Default output: results/profile-random-random
echo Example: run-four-db-experiment.bat h2 results/h2-01
echo Example: run-four-db-experiment.bat postgresql results/postgresql-01
echo External databases must already be running. See README.md for credentials.
exit /b 0
