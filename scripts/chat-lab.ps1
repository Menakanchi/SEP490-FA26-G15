<#
Môi trường kiểm chat workspace cách ly: MySQL + Redis demo (loopback, tmpfs), hai backend dùng chung DB demo (:8201, :8202),
proxy giả lập lỗi mạng (:8301, điều khiển :8399). Không đọc .env, không chạm database/dữ liệu dev, không phục hồi run.

  .\scripts\chat-lab.ps1 up        dựng container, nạp schema, bật hai backend và proxy
  .\scripts\chat-lab.ps1 seed      tạo tài khoản/workspace demo (chỉ chạy trên schema còn trống)
  .\scripts\chat-lab.ps1 run       chạy kịch bản API rồi kịch bản trình duyệt (-Only api | browser để chọn một phần)
  .\scripts\chat-lab.ps1 down      dừng backend/proxy/frontend do lab bật, xoá container và dữ liệu tạm

Mất khoảng 8-10 phút cho `run` (nhiều bước chờ thời gian thật: heartbeat 25 s, giới hạn kênh, mất mạng ngầm).
Kịch bản đổi trạng thái tài khoản/workspace (khoá tài khoản, đổi mật khẩu, bớt thành viên): mỗi lần seed chỉ chạy `run` một lần; chạy lại thì down, up, seed.
Kết quả mỗi dòng là PASS hoặc GAP (khoảng trống đã biết, xem TD-55 và TD-70…TD-75); LAB_STRICT=1 làm GAP thành lỗi thoát.
#>
param(
    [Parameter(Mandatory)][ValidateSet('up', 'seed', 'run', 'down')][string]$Action,
    [ValidateSet('all', 'api', 'browser')][string]$Only = 'all'
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$state = Join-Path $repo 'target\chat-lab'
$mysql = 'vsos-chat-lab-mysql'; $redis = 'vsos-chat-lab-redis'
$mysqlPort = 33907; $redisPort = 63907; $backends = @{ A = 8201; B = 8202 }; $proxyPort = 8301; $controlPort = 8399
$pw = 'Chat-demo-only-2026!'
$java = (Get-Command java -ErrorAction SilentlyContinue).Source
if (-not $java) { $java = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin\java.exe' }

function Test-Port($port) { [bool](Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) }
function Invoke-Sql($query) {
    $out = docker exec -e MYSQL_PWD=chat-demo-only $mysql mysql -uroot -N vsos_chat_demo -e $query 2>&1
    $out | Where-Object { $_ -notmatch 'Using a password' }
}
function Wait-Health($ports, $seconds) {
    for ($i = 0; $i -lt $seconds / 3; $i++) {
        $up = @($ports | Where-Object { try { (Invoke-WebRequest "http://127.0.0.1:$_/health" -UseBasicParsing -TimeoutSec 2).StatusCode -eq 200 } catch { $false } })
        if ($up.Count -eq @($ports).Count) { return $true }
        Start-Sleep 3
    }
    return $false
}
function Stop-ByCommand($pattern, $port) {
    # Chỉ dừng tiến trình đang nghe đúng cổng lab VÀ có dấu hiệu của lab trong dòng lệnh.
    $c = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $c) { return }
    $cmd = (Get-CimInstance Win32_Process -Filter "ProcessId=$($c.OwningProcess)").CommandLine
    if ($cmd -match $pattern) { Stop-Process -Id $c.OwningProcess -Force; Write-Host "đã dừng tiến trình lab trên cổng $port" }
    else { Write-Warning "Cổng $port không thuộc lab, giữ nguyên." }
}

switch ($Action) {
    'up' {
        docker version --format '{{.Server.Version}}' | Out-Null
        foreach ($p in @($mysqlPort, $redisPort, 8201, 8202, $proxyPort, $controlPort)) {
            if (Test-Port $p) { throw "Cổng $p đang bận; chạy '.\scripts\chat-lab.ps1 down' hoặc giải phóng cổng." }
        }
        New-Item -ItemType Directory -Force $state | Out-Null
        docker run -d --name $mysql -p "127.0.0.1:${mysqlPort}:3306" --tmpfs /var/lib/mysql -e MYSQL_ROOT_PASSWORD=chat-demo-only `
            -e MYSQL_DATABASE=vsos_chat_demo mysql:8.4 --character-set-server=utf8mb4 | Out-Null
        docker run -d --name $redis -p "127.0.0.1:${redisPort}:6379" redis:7.4-alpine redis-server --save '""' --appendonly no | Out-Null
        for ($i = 0; $i -lt 40; $i++) {
            $alive = $false
            try { $alive = "$(docker exec -e MYSQL_PWD=chat-demo-only $mysql mysqladmin -uroot ping 2>&1)" -match 'alive' } catch { }
            if ($alive) { break }
            Start-Sleep 3
        }
        $ddl = (Get-Content (Join-Path $repo 'database\mysql\01_schema.sql') -Raw -Encoding UTF8).Replace('CREATE DATABASE IF NOT EXISTS vehicsim ', 'CREATE DATABASE IF NOT EXISTS vsos_chat_demo ').Replace('USE vehicsim;', 'USE vsos_chat_demo;')
        $ddlFile = Join-Path $state 'schema.sql'
        [IO.File]::WriteAllText($ddlFile, $ddl, (New-Object Text.UTF8Encoding($false)))
        Get-Content $ddlFile -Raw -Encoding UTF8 | docker exec -i -e MYSQL_PWD=chat-demo-only $mysql mysql -uroot --default-character-set=utf8mb4
        Push-Location $repo
        if (-not (Test-Path 'target\classes\com\vsos\backend\VsosApplication.class')) { & .\mvnw.cmd -q -B compile }
        & .\mvnw.cmd -q -B dependency:build-classpath "-Dmdep.outputFile=$state\cp.txt" | Out-Null
        Pop-Location
        $cp = (Get-Content (Join-Path $state 'cp.txt') -Raw).Trim()
        '' | Set-Content (Join-Path $repo 'target\chat-no-env.properties')
        foreach ($name in $backends.Keys) {
            $port = $backends[$name]; $data = Join-Path $state "data-$name"; New-Item -ItemType Directory -Force $data | Out-Null
            $arguments = @('-XX:TieredStopAtLevel=1', '-cp', "target\classes;$cp", "-Dserver.port=$port",
                '-Dspring.config.import=optional:file:./target/chat-no-env.properties',
                "-Dspring.datasource.url=jdbc:mysql://127.0.0.1:${mysqlPort}/vsos_chat_demo?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC",
                '-Dspring.datasource.username=root', '-Dspring.datasource.password=chat-demo-only',
                '-Dspring.data.redis.host=127.0.0.1', "-Dspring.data.redis.port=$redisPort",
                '-Dvehicsim.recover-on-startup=false', '-Dvehicsim.video-storage.bucket=', '-Dvehicsim.simulator=kinematic', '-Dapp.env=development',
                '-Dapp.auth.login-attempts-per-ip=1000', '-Dapp.auth.login-attempts-per-account=1000', "-Dvehicsim.data-root=$data",
                '-Dapp.cors.allowed-origins=http://localhost:3000,http://127.0.0.1:3000', 'com.vsos.backend.VsosApplication')
            Start-Process $java -ArgumentList $arguments -WorkingDirectory $repo -WindowStyle Hidden `
                -RedirectStandardOutput (Join-Path $state "backend-$name.log") -RedirectStandardError (Join-Path $state "backend-$name.err")
        }
        if (-not (Wait-Health @(8201, 8202) 120)) { throw 'Backend demo không lên trong 120 s; xem target\chat-lab\backend-*.log' }
        $proxy = Start-Process node -ArgumentList "tests\chat-lab\flakyproxy.mjs $proxyPort 8201 $controlPort" -WorkingDirectory (Join-Path $repo 'frontend') `
            -WindowStyle Hidden -PassThru -RedirectStandardError (Join-Path $state 'proxy.err')
        $proxy.Id | Set-Content (Join-Path $state 'proxy.pid')
        Write-Host 'Lab đã sẵn sàng: backend A :8201, B :8202, proxy :8301 (điều khiển :8399). Chạy tiếp: .\scripts\chat-lab.ps1 seed'
    }
    'seed' {
        if ([int](Invoke-Sql 'select count(*) from users') -ne 0) { throw 'Schema demo đã có người dùng; chạy down rồi up để seed lại.' }
        $accounts = @('manager', 'eng1', 'eng2', 'outsider', 'admin', 'eng3', 'eng4', 'eng5', 'eng6')   # id 1..9 theo thứ tự này
        foreach ($name in $accounts) {
            $body = @{ email = "chat-$name@example.invalid"; password = $pw; lastName = 'Demo'; firstName = $name } | ConvertTo-Json
            Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8201/api/v1/auth/register' -ContentType 'application/json' -Body $body | Out-Null
        }
        Invoke-Sql @"
update users set role_id=(select id from roles where code='MANAGER'), auth_version=auth_version+1 where email='chat-manager@example.invalid';
update users set role_id=(select id from roles where code='ADMIN'), auth_version=auth_version+1 where email='chat-admin@example.invalid';
update users set role_id=(select id from roles where code='ENGINEER'), auth_version=auth_version+1 where email in ('chat-eng1@example.invalid','chat-eng2@example.invalid','chat-eng4@example.invalid','chat-eng5@example.invalid','chat-eng6@example.invalid');
insert into workspaces(name,manager_id,created_by_user_id) select 'Chat lab WS1',id,id from users where email='chat-manager@example.invalid';
insert into workspaces(name,manager_id,created_by_user_id) select 'Chat lab WS2',id,id from users where email='chat-manager@example.invalid';
insert into workspace_members(workspace_id,user_id,added_by_user_id) select 1,id,1 from users where email in ('chat-eng1@example.invalid','chat-eng2@example.invalid','chat-eng4@example.invalid','chat-eng5@example.invalid','chat-eng6@example.invalid');
insert into workspace_members(workspace_id,user_id,added_by_user_id) select 2,id,1 from users where email in ('chat-eng1@example.invalid','chat-eng5@example.invalid');
"@ | Out-Null
        Invoke-Sql "select u.id,u.email,r.code from users u join roles r on r.id=u.role_id order by u.id"
    }
    'run' {
        $env:VSOS_CHAT_LAB_MYSQL = $mysql
        $frontend = Join-Path $repo 'frontend'
        Push-Location $frontend
        try {
            if ($Only -in @('all', 'api')) { & node tests\chat-lab\scenarios.mjs }
            if ($Only -in @('all', 'browser')) {
                if (-not (Test-Port 3000)) {
                    $dev = Start-Process cmd.exe -ArgumentList '/c', 'npx next dev -p 3000 -H 127.0.0.1' -WorkingDirectory $frontend -WindowStyle Hidden -PassThru `
                        -RedirectStandardOutput (Join-Path $state 'next.out.log') -RedirectStandardError (Join-Path $state 'next.err.log')
                    $dev.Id | Set-Content (Join-Path $state 'next.pid')
                    for ($i = 0; $i -lt 40; $i++) { try { if ((Invoke-WebRequest http://127.0.0.1:3000/login -UseBasicParsing -TimeoutSec 20).StatusCode -eq 200) { break } } catch { }; Start-Sleep 3 }
                }
                & node tests\chat-lab\browser.mjs
            }
        } finally { Pop-Location }
    }
    'down' {
        foreach ($name in $backends.Keys) { Stop-ByCommand 'vsos_chat_demo' $backends[$name] }
        $pidFile = Join-Path $state 'proxy.pid'
        if (Test-Path $pidFile) { Stop-Process -Id ([int](Get-Content $pidFile)) -Force -ErrorAction SilentlyContinue }
        $nextPid = Join-Path $state 'next.pid'
        if (Test-Path $nextPid) {
            $id = [int](Get-Content $nextPid)
            cmd /c "taskkill /PID $id /T /F >nul 2>&1"   # cả cây tiến trình: cmd -> npx -> next
        }
        docker rm -f $mysql $redis 2>&1 | Out-Null
        Start-Sleep 2; if (Test-Path $state) { Remove-Item $state -Recurse -Force -ErrorAction SilentlyContinue }
        Remove-Item (Join-Path $repo 'target\chat-no-env.properties') -ErrorAction SilentlyContinue
        Write-Host 'Đã dọn: container, backend, proxy, frontend tạm và thư mục target\chat-lab.'
    }
}
