# 在自己電腦上跑爬蟲，結果寫進 Render 上的雲端資料庫。
# 為什麼不在 Render 上跑：artists.tw（The Wall 的資料來源）的 Cloudflare 會擋雲端機房 IP，家用網路則可以正常抓。
# 用法（在專案根目錄）：powershell -ExecutionPolicy Bypass -File scripts\crawl-cloud.ps1
# 請保持低頻率（每天一兩次），不要短時間重複執行。

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$envFile = Join-Path $root ".env.cloud"
if (-not (Test-Path $envFile)) {
    Write-Host "找不到 .env.cloud：請先把 .env.cloud.example 複製成 .env.cloud 並填入雲端資料庫連線資訊。" -ForegroundColor Red
    exit 1
}

foreach ($line in Get-Content $envFile -Encoding UTF8) {
    $t = $line.Trim()
    if ($t -eq "" -or $t.StartsWith("#")) { continue }
    $i = $t.IndexOf("=")
    if ($i -lt 1) { continue }
    [Environment]::SetEnvironmentVariable($t.Substring(0, $i).Trim(), $t.Substring($i + 1).Trim(), "Process")
}
if (-not $env:DB_PASSWORD) {
    Write-Host ".env.cloud 的 DB_PASSWORD 是空的，請先填入 Render 資料庫密碼。" -ForegroundColor Red
    exit 1
}

$logDir = Join-Path $root "logs"
New-Item -ItemType Directory -Force $logDir | Out-Null
$log = Join-Path $logDir ("crawl-cloud-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".log")

Write-Host "開始爬蟲，寫入雲端資料庫…（紀錄：$log）"
& "$root\mvnw.cmd" -q spring-boot:run "-Dspring-boot.run.arguments=crawl" 2>&1 | Tee-Object -FilePath $log
exit $LASTEXITCODE
