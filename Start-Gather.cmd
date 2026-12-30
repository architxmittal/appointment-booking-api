@echo off
setlocal
cd /d "%~dp0"
for %%P in (8080 8081 8082 8083 8084) do (
  powershell.exe -NoProfile -Command "try { $page=Invoke-WebRequest -UseBasicParsing http://127.0.0.1:%%P/ -TimeoutSec 3; if ($page.Content -match '<title>Gather') { exit 0 } } catch {} exit 1"
  if not errorlevel 1 (
    start "" http://127.0.0.1:%%P/
    exit /b 0
  )
)
for %%P in (8081 8082 8083 8084) do (
  powershell.exe -NoProfile -Command "$listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,%%P); try { $listener.Start(); $listener.Stop(); exit 0 } catch { exit 1 }"
  if not errorlevel 1 (
    set "PORT=%%P"
    goto launch
  )
)
echo No free port found between 8081 and 8084.
pause
exit /b 1
:launch
echo Gather URL http://127.0.0.1:%PORT%/
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $db='appointment-booking-api-postgres-1'; $settings=docker inspect $db | ConvertFrom-Json; if (!$settings) { throw 'Open Docker Desktop and check the Gather database container.' }; $entry=$settings.Config.Env | Where-Object { $_.StartsWith('POSTGRES_PASSWORD=') }; if (!$entry) { throw 'Database settings unavailable.' }; $env:BOOKING_DB_PASSWORD=$entry.Substring(18); docker start $db; if ($LASTEXITCODE) { exit 1 }; foreach ($attempt in 1..45) { docker exec $db pg_isready -U booking -d booking -q; if ($LASTEXITCODE -eq 0) { Write-Host 'Open http://127.0.0.1:%PORT% after Started BookingApplication appears'; & .\mvnw.cmd spring-boot:run; exit $LASTEXITCODE }; Start-Sleep -Seconds 1 }; throw 'Database did not become ready.'"
if errorlevel 1 pause
