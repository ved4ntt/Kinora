# Run ONCE. Makes Kinora's permanent Android signing key and saves it as GitHub secrets.
# Needs Java (keytool) and GitHub CLI (run "gh auth login" first).
$ErrorActionPreference = "Stop"
$file = "$HOME\kinora-release.jks"
if (Test-Path $file) { throw "$file already exists. Keep using it; a second key breaks updates again." }
if (gh secret list --repo ved4ntt/Kinora | Select-String KINORA_KEYSTORE_B64) { throw "A key is already saved on GitHub. Keep it." }
$pass = [guid]::NewGuid().ToString("N")
keytool -genkeypair -keystore $file -storetype PKCS12 -alias kinora -keyalg RSA -keysize 2048 -validity 10000 -storepass $pass -keypass $pass -dname "CN=Kinora"
if (-not (Test-Path $file)) { throw "keytool did not create the key" }
Set-Content "$HOME\kinora-release-password.txt" $pass
$repo = "ved4ntt/Kinora"
gh secret set KINORA_KEYSTORE_B64 --repo $repo --body ([Convert]::ToBase64String([IO.File]::ReadAllBytes($file)))
gh secret set KINORA_KEYSTORE_PASSWORD --repo $repo --body $pass
gh secret set KINORA_KEY_PASSWORD --repo $repo --body $pass
gh secret set KINORA_KEY_ALIAS --repo $repo --body kinora
Write-Host "Done. Back up $file and kinora-release-password.txt somewhere safe."
