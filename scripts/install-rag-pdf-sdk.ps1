# 安装固定版本的本地 PDF 解析 SDK；不会修改现有模型和知识数据。
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$sdkDirectory = Join-Path $projectRoot 'backend\data\rag-sdk'
$sdkPath = Join-Path $sdkDirectory 'opendataloader-pdf-cli-2.6.0.jar'
$archiveDigest = '6A72567781C9841ADFDCF99818C1ABD2AF6A0AE5F26C3073DC83C9C269CE4EB5'
$sdkDigest = 'B0D2D47E25996462DA7EA442250618A2AC90EAF6A97ED908B16685CFBF5C2A04'
if (Test-Path -LiteralPath $sdkPath -PathType Leaf) {
    if ((Get-FileHash -LiteralPath $sdkPath -Algorithm SHA256).Hash -ne $sdkDigest) {
        throw '已有 PDF SDK 校验失败，未覆盖现有文件。'
    }
    Write-Output '本地 PDF SDK 已安装并通过校验。'
    exit 0
}
New-Item -ItemType Directory -Path $sdkDirectory -Force | Out-Null
$temporaryDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ('aic4j-rag-sdk-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $temporaryDirectory | Out-Null
$archivePath = Join-Path $temporaryDirectory 'sdk.zip'
$extractedPath = Join-Path $temporaryDirectory 'sdk.jar'
try {
    Invoke-WebRequest -Uri 'https://github.com/opendataloader-project/opendataloader-pdf/releases/download/v2.6.0/opendataloader-pdf-cli-2.6.0.zip' -OutFile $archivePath -TimeoutSec 120
    if ((Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash -ne $archiveDigest) {
        throw 'PDF SDK 发布包校验失败。'
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($archivePath)
    try {
        $entries = @($archive.Entries | Where-Object { $_.FullName -eq 'opendataloader-pdf-cli-2.6.0.jar' })
        if ($entries.Count -ne 1) { throw '发布包中没有唯一的预期 SDK 文件。' }
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entries[0], $extractedPath, $false)
    } finally {
        $archive.Dispose()
    }
    if ((Get-FileHash -LiteralPath $extractedPath -Algorithm SHA256).Hash -ne $sdkDigest) {
        throw 'PDF SDK 文件校验失败。'
    }
    # 不覆盖已有文件；如果另一个安装进程抢先写入，则终止并保留其结果。
    [System.IO.File]::Move($extractedPath, $sdkPath)
    Write-Output "本地 PDF SDK 已安装：$sdkPath"
} finally {
    # 仅删除本脚本创建的两个临时文件及其独立目录。
    if (Test-Path -LiteralPath $archivePath -PathType Leaf) { Remove-Item -LiteralPath $archivePath -Force }
    if (Test-Path -LiteralPath $extractedPath -PathType Leaf) { Remove-Item -LiteralPath $extractedPath -Force }
    if (Test-Path -LiteralPath $temporaryDirectory -PathType Container) { Remove-Item -LiteralPath $temporaryDirectory -Force }
}
