@echo off
setlocal
set "ROOT=%~dp0"
for /d %%J in ("%ROOT%.tools\jdk17\*") do set "JAVA_HOME=%%~fJ"
if not exist "%JAVA_HOME%\bin\java.exe" (
    echo Set JAVA_HOME to JDK 17, or open the project in Android Studio.
    exit /b 2
)
pushd "%ROOT%"
if not exist ".tmp" mkdir ".tmp"
if not exist ".gradle-home" mkdir ".gradle-home"
if not exist ".android-home" mkdir ".android-home"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "GRADLE_USER_HOME=%ROOT%.gradle-home"
set "ANDROID_USER_HOME=%ROOT%.android-home"
set "ANDROID_PREFS_ROOT="
set "TEMP=%ROOT%.tmp"
set "TMP=%TEMP%"
set JAVA_TOOL_OPTIONS=-Djava.io.tmpdir="%TEMP%"
call "%ROOT%gradlew.bat" :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest %* --no-daemon -Pkotlin.compiler.execution.strategy=in-process --console=plain -Dorg.gradle.internal.http.socketTimeout=180000 -Dorg.gradle.internal.http.connectionTimeout=120000
set "BUILD_RESULT=%ERRORLEVEL%"
popd
exit /b %BUILD_RESULT%
