#Requires -Version 7.2
function Read-YunmenhuApk {
    param(
        [Parameter(Mandatory)][string]$Apk,
        [Parameter(Mandatory)][string]$BuildTools,
        [Parameter(Mandatory)][string]$ExpectedCertificate,
        [switch]$DebugPackage,
        [switch]$IsolatedTest
    )
    $path = (Get-Item -LiteralPath $Apk -ErrorAction Stop).FullName
    $expected = $ExpectedCertificate.Replace(':','').ToUpperInvariant()
    if ($expected -notmatch '^[0-9A-F]{64}$') { throw '请提供已核实的签名证书 SHA-256 指纹' }
    $badging = & (Join-Path $BuildTools 'aapt2.exe') dump badging $path 2>&1
    if ($LASTEXITCODE) { throw '无法读取 APK 元数据' }
    $metadata = $badging -join [Environment]::NewLine
    if ($metadata -cnotmatch "(?m)^package: name='([^']+)' versionCode='(\d+)' versionName='(\d+\.\d+\.\d+)'") {
        throw '缺少包名或版本信息，版本名应采用 x.y.z'
    }
    $package, $code, $version = $Matches[1], [int]$Matches[2], $Matches[3]
    $required = if ($DebugPackage) { 'com.lxq.yunmenhu.debug' } else { 'com.lxq.yunmenhu' }
    if ($package -cne $required -or $code -lt 1) { throw '包名或 versionCode 不符合发布要求' }
    if (($metadata -match '(?m)^application-debuggable') -ne [bool]$DebugPackage) { throw '可调试标记与包类型不符' }
    if ($metadata -notmatch "(?m)^(?:minSdkVersion|sdkVersion):'(\d+)'") { throw '缺少 minSdk' }
    $minimum = [int]$Matches[1]
    $verify = & (Join-Path $BuildTools 'apksigner.bat') verify --verbose --print-certs $path 2>&1
    if ($LASTEXITCODE) { throw 'APK 未签名或签名验证失败' }
    $report = $verify -join [Environment]::NewLine
    if ($report -notmatch '(?m)^Number of signers: 1\s*$' -or $report -notmatch '(?m)^Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})\s*$') {
        throw '需要唯一有效的签名证书'
    }
    $cert = $Matches[1].ToUpperInvariant()
    if ($cert -cne $expected) { throw '签名证书与预期指纹不符' }
    if (!$DebugPackage -and !$IsolatedTest -and $report -match '(?im)^Signer #1 certificate DN: .*CN=Android Debug') {
        throw '禁止发布测试证书签署的安装包'
    }
    [pscustomobject]@{
        Path = $path; Package = $package; VersionName = $version; VersionCode = $code; MinSdk = $minimum
        Certificate = ($cert -replace '(.{2})(?!$)','$1:')
        Size = (Get-Item -LiteralPath $path).Length
        Sha256 = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    }
}
