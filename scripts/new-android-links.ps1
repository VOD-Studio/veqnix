#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$ExpectedCertificate,
    [Parameter(Mandatory)][string]$Output,
    [string]$BuildTools = "$env:ANDROID_HOME\build-tools\35.0.0",
    [switch]$DebugPackage
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/android-artifact.ps1"
$info = Read-YunmenhuApk -Apk $Apk -ExpectedCertificate $ExpectedCertificate -BuildTools $BuildTools -DebugPackage:$DebugPackage
$path = [IO.Path]::GetFullPath($Output, $PWD.Path)
if ($DebugPackage -and (Split-Path -Leaf $path) -ne 'assetlinks.debug.json') {
    throw '测试关联文件只能生成到 assetlinks.debug.json，禁止作为正式域文件'
}
$entries = @()
if (Test-Path -LiteralPath $path) {
    $entries = Get-Content -Raw -LiteralPath $path | ConvertFrom-Json -NoEnumerate
    if ($entries -isnot [array]) { throw '既有关联文件必须是 JSON 数组' }
}
$found = $false
foreach ($entry in $entries) {
    if ($entry.target.package_name -in @('com.lxq.yunmenhu','com.lxq.yunmenhu.debug') -and
        $entry.target.package_name -ne $info.Package) { throw '测试域和正式域不能混用' }
    if ($entry.target.package_name -ceq $info.Package) {
        $certificates = $entry.target.sha256_cert_fingerprints
        if ($entry.target.namespace -cne 'android_app' -or $certificates -isnot [array] -or
            $certificates.Count -ne 1 -or $certificates[0] -ne $info.Certificate) {
            throw '已有同包名的其他证书或无效声明，需先核实轮换关系'
        }
        if ($entry.relation -contains 'delegate_permission/common.handle_all_urls') { $found = $true }
    }
}
if ($found) { return }
$entries += [ordered]@{
    relation = @('delegate_permission/common.handle_all_urls')
    target = [ordered]@{namespace='android_app'; package_name=$info.Package; sha256_cert_fingerprints=@($info.Certificate)}
}
$tmp = $path + '.' + [Guid]::NewGuid().ToString('N')
ConvertTo-Json -InputObject $entries -Depth 40 | Set-Content -LiteralPath $tmp -Encoding utf8NoBOM
[IO.File]::Move($tmp,$path,$true)
Write-Output $path
