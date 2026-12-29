# Copies the Geist fonts into Kinora and switches the app to them.
# Run in the Kinora folder:  powershell -ExecutionPolicy Bypass -File add-geist.ps1 "C:\path\geist-font-v1_10_0.zip"
param([Parameter(Mandatory)][string]$Zip)
$ErrorActionPreference = "Stop"
$font = "$PSScriptRoot\native\shared\src\commonMain\composeResources\font"
$theme = "$PSScriptRoot\native\shared\src\commonMain\kotlin\ui\Theme.kt"
$tmp = Join-Path $env:TEMP "geist"
Expand-Archive -LiteralPath $Zip -DestinationPath $tmp -Force
$src = Join-Path $tmp "geist-font"
foreach ($w in "Regular", "Medium", "SemiBold", "Bold") {
    Copy-Item "$src\Geist\ttf\Geist-$w.ttf" "$font\geist_$($w.ToLower()).ttf" -Force
}
Copy-Item "$src\GeistMono\ttf\GeistMono-Regular.ttf" "$font\geist_mono.ttf" -Force
$code = [IO.File]::ReadAllText($theme).Replace("manrope_", "geist_")
$code = $code.Replace("= small(color) // mono", "= small(color).copy(fontFamily = FontFamily(ResFont(Res.font.geist_mono))) // mono")
$code = $code.Replace("import app.kinora.res.geist_medium", "import app.kinora.res.geist_medium`nimport app.kinora.res.geist_mono")
[IO.File]::WriteAllText($theme, $code)
Remove-Item "$font\manrope_*.ttf"
Write-Host "Done. Build, then commit the new font files."
