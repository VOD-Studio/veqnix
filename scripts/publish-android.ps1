#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ExpectedCertificate,
    [string]$Apk,
    [string]$BuildTools = "$env:ANDROID_HOME\build-tools\35.0.0",
    [string]$ReleaseNotes = "$PSScriptRoot\..\release\android.json",
    [ValidateSet('Check','Stage','Publish','Recover','Pause','Restore')][string]$Action = 'Check',
    [string]$Destination,
    [int]$RestoreCode,
    [string]$SiteOrigin = 'https://example.com',
    [switch]$IsolatedTest
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/android-artifact.ps1"
$expected = $ExpectedCertificate.Replace(':','').ToUpperInvariant()
if ($expected -notmatch '^[0-9A-F]{64}$') { throw '需要预期证书 SHA-256' }
$trust = @{ BuildTools=$BuildTools; ExpectedCertificate=$expected; IsolatedTest=$IsolatedTest }
if ($IsolatedTest) {
    if ($Destination) { throw '隔离验收不允许选择公开目录' }
    $Destination = Join-Path ([IO.Path]::GetTempPath()) "yunmenhu-lab-$expected"
} elseif ($Action -eq 'Stage' -or (!$Destination -and $Action -eq 'Check')) {
    if ($Destination) { throw 'Stage 仅写入本机暂存区，指定目标目录请用 Publish' }
    $Destination = Join-Path ([IO.Path]::GetTempPath()) 'yunmenhu-stage'
} elseif (!$Destination) {
    throw '必须指定持久下载目录 -Destination'
}
$root = [IO.Path]::GetFullPath($Destination, $PWD.Path)
$stable = Join-Path $root 'yunmenhu-android-latest.apk'
$manifest = Join-Path $root 'latest.json'
$history = Join-Path $root '.history'
$pending = Join-Path $history 'pending.json'
$paused = Join-Path $history 'paused'
$origin = $SiteOrigin.TrimEnd('/') + '/downloads/'
function Write-ReleaseJson($Object, $Path) {
    $tmp = $Path + '.tmp'
    ConvertTo-Json -InputObject $Object -Depth 12 | Set-Content -LiteralPath $tmp -Encoding utf8NoBOM
    [IO.File]::Move($tmp,$Path,$true)
}
function Copy-ReleaseFile($Source, $Target, $Sha256) {
    $tmp = $Target + '.tmp'
    [IO.File]::Copy($Source,$tmp,$true)
    if ((Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash -ne $Sha256) { throw '复制后摘要不符' }
    [IO.File]::Move($tmp,$Target,$true)
}
function Confirm-Release($Record) {
    $name = "yunmenhu-android-v$($Record.versionName)-$($Record.versionCode).apk"
    if ($Record.versionName -notmatch '^\d+\.\d+\.\d+$' -or "$($Record.versionCode)" -notmatch '^[1-9]\d*$' -or
        $Record.apkUrl -cne "$origin$name" -or $Record.certificateSha256.Replace(':','') -ne $expected) { throw '历史清单无效或签名身份变化' }
    $path = Join-Path $root $name
    $check = Read-YunmenhuApk -Apk $path @trust
    if ($check.Sha256 -ne $Record.sha256 -or $check.Size -ne $Record.size -or
        $check.VersionCode -ne $Record.versionCode -or $check.VersionName -cne $Record.versionName -or
        $check.MinSdk -ne $Record.minSdk) { throw '版本文件与历史记录不一致' }
    return $path
}
function Restore-ReleaseFile($Record) {
    $name = "yunmenhu-android-v$($Record.versionName)-$($Record.versionCode).apk"
    if ($name -notmatch '^yunmenhu-android-v\d+\.\d+\.\d+-[1-9]\d*\.apk$' -or
        $Record.certificateSha256.Replace(':','') -ne $expected) { throw '待恢复记录异常' }
    $target = Join-Path $root $name
    if (Test-Path -LiteralPath $target) { return }
    $saved = Join-Path $history $name
    if (!(Test-Path -LiteralPath $saved)) {
        if (!$Apk) { throw '版本文件尚未写入，请用 -Apk 提供原安装包' }
        $saved = $Apk
    }
    $verified = Read-YunmenhuApk -Apk $saved @trust
    if ($verified.VersionCode -ne $Record.versionCode -or $verified.VersionName -cne $Record.versionName) { throw '恢复版本不匹配' }
    Copy-ReleaseFile $verified.Path $target $Record.sha256
}
function Set-ActiveRelease($Record, $Source) {
    Copy-ReleaseFile $Source $stable $Record.sha256
    Write-ReleaseJson $Record $manifest
    if (Test-Path -LiteralPath $paused) { Remove-Item -LiteralPath $paused }
    if (Test-Path -LiteralPath $pending) { Remove-Item -LiteralPath $pending }
    return $Record
}
if ($Action -in 'Check','Stage','Publish') {
    if (!$Apk) { throw '需要 -Apk' }
    $package = Read-YunmenhuApk -Apk $Apk @trust
    $code = $package.VersionCode
    $version = $package.VersionName
    $notes = (Get-Content -Raw -LiteralPath $ReleaseNotes | ConvertFrom-Json -AsHashtable)["$code"]
    if (!$notes -or $notes.versionName -cne $version -or $notes.minSdk -ne $package.MinSdk -or
        $notes.minAndroid -isnot [string] -or !$notes.minAndroid.Trim() -or
        $notes.minWebView -isnot [long] -or $notes.minWebView -ne 111 -or
        $notes.changelog -isnot [array] -or !$notes.changelog.Count -or $notes.changelog.Count -gt 50 -or
        @($notes.changelog | Where-Object { $_ -isnot [string] -or !$_.Trim() -or $_.Length -gt 500 }).Count) { throw '缺少与 APK 一致的 Android 版本记录' }
    $name = "yunmenhu-android-v$version-$code.apk"
    $record = [ordered]@{
        versionCode=$code; versionName=$version; apkUrl="$origin$name"; size=$package.Size
        sha256=$package.Sha256; publishedAt=[DateTime]::UtcNow.ToString('yyyy-MM-ddTHH:mm:ssZ')
        minSdk=$package.MinSdk; minAndroid=$notes.minAndroid; minWebView=$notes.minWebView
        changelog=$notes.changelog; certificateSha256=$package.Certificate
    }
}
if ($Action -ne 'Check') { [IO.Directory]::CreateDirectory($history) | Out-Null }
$lock = $null
try {
    if ($Action -ne 'Check') {
        $lock = [IO.File]::Open((Join-Path $history 'publish.lock'),'OpenOrCreate','ReadWrite','None')
    }
    # 暂停、回退后依然保留签名身份和 versionCode 高水位。
    $highest = 0
    if (Test-Path -LiteralPath $history) {
        foreach ($file in Get-ChildItem -LiteralPath $history -File -Filter '*.json') {
            if ($file.Name -notmatch '^(\d+)\.json$') { continue }
            $pastCode = [int]$Matches[1]
            $past = Get-Content -Raw -LiteralPath $file.FullName | ConvertFrom-Json -AsHashtable
            if ($past.certificateSha256.Replace(':','') -ne $expected -or $past.versionCode -ne $pastCode) {
                throw '历史证书或版本不匹配，请先核对原签名及备份'
            }
            $highest = [Math]::Max($highest, $pastCode)
        }
    }
    if ($Action -eq 'Pause') {
        if (Test-Path -LiteralPath $pending) { throw '有未完成事务，请先 Recover 或 Restore' }
        if (Test-Path -LiteralPath $manifest) {
            $active = Get-Content -Raw -LiteralPath $manifest | ConvertFrom-Json -AsHashtable
            if ($active.certificateSha256.Replace(':','') -ne $expected) { throw '证书不匹配' }
            $leaf = "yunmenhu-android-v$($active.versionName)-$($active.versionCode).apk"
            if ($leaf -notmatch '^yunmenhu-android-v\d+\.\d+\.\d+-\d+\.apk$') { throw '非法文件名' }
            $file = Join-Path $root $leaf
            if (Test-Path -LiteralPath $file) { [IO.File]::Move($file,(Join-Path $history $leaf),$true) }
        }
        [IO.File]::WriteAllText($paused,[DateTime]::UtcNow.ToString('o'))
        foreach ($item in $manifest,$stable) {
            if (Test-Path -LiteralPath $item) { [IO.File]::Move($item,(Join-Path $history ('paused-' + (Split-Path -Leaf $item))),$true) }
        }
        return
    }
    if ($Action -eq 'Restore') {
        if ($RestoreCode -lt 1) { throw '恢复分发必须给出历史版本 -RestoreCode' }
        $old = Get-Content -Raw -LiteralPath (Join-Path $history "$RestoreCode.json") | ConvertFrom-Json -AsHashtable
        if ($old.versionCode -ne $RestoreCode) { throw '恢复版本不匹配' }
        Restore-ReleaseFile $old
        $source = Confirm-Release $old
        Write-ReleaseJson $old $pending
        return Set-ActiveRelease $old $source
    }
    if (Test-Path -LiteralPath $pending) {
        if ($Action -ne 'Recover') { throw '上次发布中断，请先执行 Recover 或 Restore' }
        $last = Get-Content -Raw -LiteralPath $pending | ConvertFrom-Json -AsHashtable
        Restore-ReleaseFile $last
        $source = Confirm-Release $last
        Write-ReleaseJson $last (Join-Path $history "$($last.versionCode).json")
        return Set-ActiveRelease $last $source
    }
    if ($Action -eq 'Recover') { throw '没有待恢复的发布事务' }
    if ($code -le $highest) { throw 'versionCode 必须高于历史最高版本' }
    if (!$highest -and ((Test-Path -LiteralPath $stable) -or (Test-Path -LiteralPath $manifest))) {
        throw '已有制品但缺少发布历史，请先恢复备份'
    }
    if (Test-Path -LiteralPath $manifest) {
        $previous = Get-Content -Raw -LiteralPath $manifest | ConvertFrom-Json -AsHashtable
        $null = Confirm-Release $previous
        if ($code -le $previous.versionCode) { throw 'versionCode 必须递增' }
    }
    if (Test-Path -LiteralPath $root) {
        foreach ($file in Get-ChildItem -LiteralPath $root -File -Filter 'yunmenhu-android-v*.apk') {
            if ($file.Name -notmatch '-(\d+)\.apk$' -or !(Test-Path -LiteralPath (Join-Path $history "$($Matches[1]).json"))) {
                throw '存在没有发布记录的版本文件，请先核对历史'
            }
            if ([long]$Matches[1] -ge $code) {
                throw '已有相同或更高版本，禁止重复发布或退版'
            }
        }
    }
    if ($Action -eq 'Check') { return $record }
    $fixed = Join-Path $root $name
    Write-ReleaseJson $record $pending
    Copy-ReleaseFile $package.Path $fixed $package.Sha256
    $null = Confirm-Release $record
    Write-ReleaseJson $record (Join-Path $history "$code.json")
    Set-ActiveRelease $record $fixed
} finally {
    if ($lock) { $lock.Dispose() }
}
