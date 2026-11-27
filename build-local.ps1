<#
.SYNOPSIS
预检并构建 OAS Android，默认只构建通用轻量包。
.DESCRIPTION
检查本机 JDK、SDK、签名和容器条件，保存原文件备份并恢复临时 assets。
产物与 build-record.json 保存在 dist/local/<timestamp>/。不安装、不重启、不发布。
.EXAMPLE
.\build-local.ps1 -CheckOnly
.EXAMPLE
.\build-local.ps1 -Mode Slim -Abi universal -Variant release -Signing Debug
.EXAMPLE
.\build-local.ps1 -Mode Full -Abi arm64-v8a -Variant release -Signing Configured
.PARAMETER Signing
Debug 明确使用本地测试证书；Configured 要求四个 KEYSTORE 环境变量齐全。
.PARAMETER CheckOnly
仅预检，不改文件，不运行 Gradle，也不创建构建目录。
.PARAMETER InstallTo
旧参数仅用于报告迁移错误。安装需按 doc/release-channel.md 单独审批、备份和验证。
#>
[CmdletBinding()]
param(
    [ValidateSet('Full','Slim')][string]$Mode = 'Slim',
    [ValidateSet('debug','release')][string]$Variant = 'debug',
    [ValidateSet('universal','arm64-v8a','x86_64')][string]$Abi = 'universal',
    [ValidateSet('Debug','Configured')][string]$Signing = 'Debug',
    [switch]$CheckOnly,
    [switch]$SyncLocalOas,
    [string]$LocalOasDir = '',
    [string]$SeedApk = '',
    [string]$SdkRoot = '',
    [string]$Python = 'python',
    [string]$InstallTo = '',
    [ValidateSet('codex','deepseek','gmn')][string]$Agent = 'gmn'
)
$ErrorActionPreference = 'Stop'
if ($InstallTo) { throw '构建入口不再隐式安装。先按 doc/release-channel.md 审批并备份，再执行明确的安装步骤。' }
$arguments = @((Join-Path $PSScriptRoot 'tools/local_build.py'), '--mode', $Mode, '--variant', $Variant,
    '--abi', $Abi, '--signing', $Signing, '--agent', $Agent)
if ($CheckOnly) { $arguments += '--check-only' }
if ($SyncLocalOas) { $arguments += '--sync-local-oas' }
if ($LocalOasDir) { $arguments += @('--local-oas-dir', $LocalOasDir) }
if ($SeedApk) { $arguments += @('--seed-apk', $SeedApk) }
if ($SdkRoot) { $arguments += @('--sdk-root', $SdkRoot) }
& $Python @arguments
if ($LASTEXITCODE -ne 0) { throw "OAS build failed (exit=$LASTEXITCODE). See preflight output or the build record." }
