@echo off
setlocal enabledelayedexpansion
chcp 65001 >nul

echo ============================================================
echo   Keycloak SSO / JWT Demo - First-time setup ^& run
echo ============================================================
echo.

rem ------------------------------------------------------------
rem 0) Kiem tra Docker
rem ------------------------------------------------------------
where docker >nul 2>nul
if errorlevel 1 (
    echo [LOI] Chua cai Docker Desktop. Vui long cai tai:
    echo        https://www.docker.com/products/docker-desktop/
    pause
    exit /b 1
)

echo [1/5] Kiem tra Docker daemon...
docker info >nul 2>nul
if errorlevel 1 (
    echo       Docker daemon chua chay, dang khoi dong Docker Desktop...
    start "" "C:\Program Files\Docker\Docker\Docker Desktop.exe"
    echo       Dang doi Docker khoi dong ^(toi da 90s^)...
    set /a _tries=0
    :wait_docker
    set /a _tries+=1
    ping -n 4 127.0.0.1 >nul
    docker info >nul 2>nul
    if not errorlevel 1 goto docker_ready
    if !_tries! GEQ 30 (
        echo [LOI] Docker Desktop khong khoi dong duoc sau 90s. Hay mo Docker Desktop bang tay roi chay lai script nay.
        pause
        exit /b 1
    )
    goto wait_docker
)
:docker_ready
echo       Docker daemon: OK
echo.

rem ------------------------------------------------------------
rem 2) Khoi dong Keycloak + Oracle qua docker-compose
rem ------------------------------------------------------------
echo [2/5] Dang khoi dong Keycloak + Oracle (docker compose up -d)...
echo       Lan dau se tai image Keycloak + Oracle Free, co the mat vai phut.
docker compose up -d
if errorlevel 1 (
    echo [LOI] Khong khoi dong duoc docker compose. Kiem tra lai Docker Desktop.
    pause
    exit /b 1
)
echo.

rem ------------------------------------------------------------
rem 3) Doi Oracle san sang
rem ------------------------------------------------------------
echo [3/5] Dang doi Oracle Database san sang (lan dau co the mat 1-3 phut)...
set /a _dbtries=0
:wait_db
set /a _dbtries+=1
docker logs oracle-free-sso-demo 2>&1 | findstr /c:"DATABASE IS READY TO USE" >nul
if not errorlevel 1 goto db_ready
if !_dbtries! GEQ 60 (
    echo [LOI] Oracle chua san sang. Xem log: docker logs oracle-free-sso-demo
    pause
    exit /b 1
)
ping -n 6 127.0.0.1 >nul
goto wait_db
:db_ready
echo       Oracle Database: READY
ping -n 4 127.0.0.1 >nul
echo.

rem ------------------------------------------------------------
rem 4) Doi Keycloak san sang (endpoint realm tra ve 200)
rem ------------------------------------------------------------
echo [4/5] Dang doi Keycloak san sang...
set /a _kctries=0
:wait_kc
set /a _kctries+=1
curl -s -o nul -w "%%{http_code}" http://localhost:8180/realms/demo-realm > "%TEMP%\kc_status.txt" 2>nul
set /p _kcstatus=<"%TEMP%\kc_status.txt"
if "!_kcstatus!"=="200" goto kc_ready
if !_kctries! GEQ 40 (
    echo [LOI] Keycloak chua san sang sau nhieu phut cho doi. Xem log: docker logs keycloak-sso-demo
    pause
    exit /b 1
)
ping -n 5 127.0.0.1 >nul
goto wait_kc
:kc_ready
echo       Keycloak (realm demo-realm): READY
echo.

rem ------------------------------------------------------------
rem 5) Build ^& chay ung dung Spring Boot (Flyway se tu migrate schema)
rem ------------------------------------------------------------
echo [5/5] Dang build ^& chay ung dung tren http://localhost:8081 ...
echo.
echo   Tai khoan demo (Keycloak realm "demo-realm"):
echo     - demo-user  / demo123   (role: user)
echo     - demo-admin / demo123   (role: user + admin)
echo   Keycloak admin console: http://localhost:8180  (admin / admin)
echo.
call mvnw.cmd spring-boot:run

endlocal
