@echo off
rem Compila la release, crea il keystore se manca, firma e verifica l'APK.
rem La password viene chiesta da keytool e apksigner e non viene salvata.
setlocal
title NAO - APK firmato
cd /d "%~dp0"

for %%i in ("%~dp0..\keystore") do set "KSDIR=%%~fi"
set "KS=%KSDIR%\nao-release.jks"
set "UNSIGNED=%~dp0app\build\outputs\apk\release\app-release-unsigned.apk"
set "ALIGNED=%~dp0app\build\outputs\apk\release\app-release-aligned.apk"

set "JAVA_HOME="
set "D=%USERPROFILE%\.jdks"
for /f "delims=" %%d in ('dir /b /ad "%D%\jbr-21*" 2^>nul') do if exist "%D%\%%d\bin\keytool.exe" set "JAVA_HOME=%D%\%%d"
if not defined JAVA_HOME set "ERR=JDK 21 non trovato in %USERPROFILE%\.jdks" & goto errore

set "GRADLE="
set "D=%USERPROFILE%\.gradle\wrapper\dists\gradle-8.7-bin"
for /f "delims=" %%d in ('dir /b /ad "%D%" 2^>nul') do if exist "%D%\%%d\gradle-8.7\bin\gradle.bat" set "GRADLE=%D%\%%d\gradle-8.7\bin\gradle.bat"
if not defined GRADLE set "ERR=Gradle 8.7 non trovato: eseguire prima il sync in Android Studio" & goto errore

set "BT="
set "D=%LOCALAPPDATA%\Android\Sdk\build-tools"
for /f "delims=" %%d in ('dir /b /ad "%D%" 2^>nul') do if exist "%D%\%%d\lib\apksigner.jar" if exist "%D%\%%d\zipalign.exe" set "BT=%D%\%%d"
if not defined BT set "ERR=Android SDK Build-Tools non trovati" & goto errore

set "VER="
for /f "tokens=3" %%v in ('findstr /c:"versionName =" app\build.gradle.kts') do set "VER=%%~v"
if not defined VER set "ERR=versionName non trovato in app\build.gradle.kts" & goto errore
set "OUT=%~dp0NAO-%VER%.apk"

echo [1/4] Compilazione release %VER%
call "%GRADLE%" --console=plain :app:assembleRelease
if errorlevel 1 set "ERR=Compilazione fallita: copiare il testo sopra" & goto errore
if not exist "%UNSIGNED%" set "ERR=APK non trovato: %UNSIGNED%" & goto errore

echo.
echo [2/4] Keystore
if exist "%KS%" echo Esiste gia', non viene modificato: %KS%
if exist "%KS%" goto firma
if not exist "%KSDIR%" mkdir "%KSDIR%"
echo Scegliere la password: minimo 6 caratteri, solo lettere senza accenti e numeri.
echo Va inserita due volte. I caratteri digitati possono non essere mostrati.
"%JAVA_HOME%\bin\keytool.exe" -genkeypair -keystore "%KS%" -storetype PKCS12 -alias nao -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 10000 -dname "O=The Citadel"
if errorlevel 1 set "ERR=Keystore non creato" & goto errore

:firma
echo.
echo [3/4] Firma: inserire la password del keystore
"%BT%\zipalign.exe" -f -p 4 "%UNSIGNED%" "%ALIGNED%"
if errorlevel 1 set "ERR=zipalign fallito" & goto errore
"%JAVA_HOME%\bin\java.exe" -jar "%BT%\lib\apksigner.jar" sign --ks "%KS%" --ks-key-alias nao --v4-signing-enabled false --out "%OUT%" "%ALIGNED%"
if errorlevel 1 set "ERR=Firma fallita: password errata? Riavviare il file per riprovare" & goto errore

echo.
echo [4/4] Verifica
"%JAVA_HOME%\bin\java.exe" -jar "%BT%\lib\apksigner.jar" verify --print-certs "%OUT%"
if errorlevel 1 set "ERR=Verifica della firma fallita" & goto errore

echo.
echo COMPLETATO
echo APK:      %OUT%
echo Keystore: %KS%
echo Copiare il keystore sull'HDD esterno.
pause
exit /b 0

:errore
echo.
echo ERRORE: %ERR%
pause
exit /b 1
