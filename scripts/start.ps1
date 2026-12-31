$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$backendPath = Join-Path $projectRoot 'backend'
$frontendPath = Join-Path $projectRoot 'frontend'
$runtimePath = Join-Path $projectRoot '.run'
New-Item -ItemType Directory -Path $runtimePath -Force | Out-Null

# 首次使用时构建后端并安装前端依赖。
$jarPath = Join-Path $backendPath 'target\ai-center-langgraph4j-1.0.0.jar'
if (-not (Test-Path -LiteralPath $jarPath)) {
    Push-Location $backendPath
    try { & mvn -DskipTests package; if ($LASTEXITCODE -ne 0) { throw '后端构建失败' } }
    finally { Pop-Location }
}
if (-not (Test-Path -LiteralPath (Join-Path $frontendPath 'node_modules'))) {
    Push-Location $frontendPath
    try { & npm.cmd ci; if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败' } }
    finally { Pop-Location }
}

# 已监听的端口不会被强制停止或覆盖。
$backendPort = if ($env:SERVER_PORT) { [int]$env:SERVER_PORT } else { 28092 }
if (-not $env:VITE_API_TARGET) { $env:VITE_API_TARGET = "http://127.0.0.1:$backendPort" }
$listeners = Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue
if ($listeners.LocalPort -contains $backendPort) { throw "后端端口 $backendPort 已被占用" }
if ($listeners.LocalPort -contains 18112) { throw '前端端口 18112 已被占用' }

$javaExecutable = (Get-Command java.exe -ErrorAction Stop).Source
$npmExecutable = (Get-Command npm.cmd -ErrorAction Stop).Source
# 本地开发时额外读取未提交的配置，发布包不内嵌个人数据库口令。工作目录固定为 backend。
$backendArguments = @('-jar', $jarPath)
if (-not $env:SPRING_CONFIG_ADDITIONAL_LOCATION -and (Test-Path -LiteralPath (Join-Path $backendPath 'src\main\resources\application.yml'))) {
    $backendArguments += '--spring.config.additional-location=file:./src/main/resources/application.yml'
}
$backendOptions = @{FilePath=$javaExecutable; ArgumentList=$backendArguments; WorkingDirectory=$backendPath; WindowStyle='Hidden'; PassThru=$true; RedirectStandardOutput=(Join-Path $runtimePath 'backend.out.log'); RedirectStandardError=(Join-Path $runtimePath 'backend.err.log')}
$frontendOptions = @{FilePath=$npmExecutable; ArgumentList=@('run', 'dev'); WorkingDirectory=$frontendPath; WindowStyle='Hidden'; PassThru=$true; RedirectStandardOutput=(Join-Path $runtimePath 'frontend.out.log'); RedirectStandardError=(Join-Path $runtimePath 'frontend.err.log')}
$backend = Start-Process @backendOptions
$frontend = Start-Process @frontendOptions
Write-Output "后端进程：$($backend.Id)，前端进程：$($frontend.Id)"
Write-Output '控制台：http://127.0.0.1:18112'
Write-Output "日志目录：$runtimePath"
