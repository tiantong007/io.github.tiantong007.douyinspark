# prebuild-check.ps1 - thin wrapper kept for old muscle memory.
# The rules live in tools/verify.py --stage prebuild; this file must stay 100% ASCII
# (Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI/GBK).
# Usage: powershell -ExecutionPolicy Bypass -File tools\prebuild-check.ps1
param([switch]$Quiet)

$root = Split-Path -Parent $PSScriptRoot
$vargs = @("$root\tools\verify.py", "--stage", "prebuild")
if ($Quiet) { $vargs += "--quiet" }
& python @vargs
exit $LASTEXITCODE
