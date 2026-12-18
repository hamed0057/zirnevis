<#
.SYNOPSIS
    Downloads the 574MB Persian Whisper Large-v3-Turbo (q5_0) GGML model and prepares
    a Cafe Bazaar OBB expansion file ready to upload in Pishkhan (Cafe Bazaar Developer Console).

.DESCRIPTION
    Cafe Bazaar allows an APK/AAB up to 150MB plus up to 2 OBB attachment files up to 2GB each.
    This script downloads:
        pejmans21/whisper-large-v3-turbo-persian-ggml / ggml-large-v3-turbo-persian-q5_0.bin (~574 MB)
    verifies its SHA-256 checksum, and packages it as:
        bazaar_dist/main.<VersionCode>.ir.zirnevis.app.obb

    Because the OBB file is raw-copied (or uncompressed ZIP/raw GGML detected automatically by ModelManager),
    Zirnevis opens it directly with zero extraction wait on the user's phone!

.PARAMETER VersionCode
    Android versionCode matching app/build.gradle.kts (default: 1).

.PARAMETER OutputDir
    Output directory for the OBB file (default: ./bazaar_dist).
#>
param(
    [int]$VersionCode = 1,
    [string]$OutputDir = "bazaar_dist"
)

$ErrorActionPreference = "Stop"

$modelUrl = "https://huggingface.co/pejmans21/whisper-large-v3-turbo-persian-ggml/resolve/main/ggml-large-v3-turbo-persian-q5_0.bin"
$expectedSha256 = "D832FE5CD81C756BC1962765CFF4A33CACDE00A7701809837875245870B6D5A8"
$obbName = "main.$VersionCode.ir.zirnevis.app.obb"

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null
$obbPath = Join-Path $OutputDir $obbName

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "  Zirnevis Cafe Bazaar OBB Packager (574MB Persian Turbo)" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "Target OBB: $obbPath"

if (Test-Path $obbPath) {
    Write-Host "Existing file found, verifying SHA-256..."
    $hash = (Get-FileHash -Path $obbPath -Algorithm SHA256).Hash
    if ($hash -eq $expectedSha256) {
        Write-Host "Checksum OK! OBB is already ready for Cafe Bazaar Pishkhan." -ForegroundColor Green
        exit 0
    } else {
        Write-Host "Checksum mismatch (got $hash). Re-downloading..." -ForegroundColor Yellow
    }
}

Write-Host "Downloading ggml-large-v3-turbo-persian-q5_0.bin (~574 MB)..."
curl.exe -fL --retry 3 --continue-at - $modelUrl -o $obbPath
if ($LASTEXITCODE -ne 0) {
    throw "Failed to download model from Hugging Face."
}

Write-Host "Verifying SHA-256 checksum..."
$actualHash = (Get-FileHash -Path $obbPath -Algorithm SHA256).Hash
if ($actualHash -ne $expectedSha256) {
    throw "SHA-256 verification failed! Expected $expectedSha256, got $actualHash"
}

$sizeMb = [math]::Round((Get-Item $obbPath).Length / 1MB, 1)
Write-Host ""
Write-Host "SUCCESS! Ready for Cafe Bazaar Pishkhan:" -ForegroundColor Green
Write-Host "  File: $obbPath ($sizeMb MB)"
Write-Host "  SHA-256: $actualHash"
Write-Host ""
Write-Host "Next steps:"
Write-Host "  1. Upload app-release.aab (or app-release.apk) to Cafe Bazaar Pishkhan."
Write-Host "  2. In Cafe Bazaar 'Add Expansion File (OBB)', upload: $obbName"
Write-Host "  3. For local ADB testing on a real phone:"
Write-Host "     adb shell mkdir -p /sdcard/Android/obb/ir.zirnevis.app"
Write-Host "     adb push `"$obbPath`" /sdcard/Android/obb/ir.zirnevis.app/$obbName"
