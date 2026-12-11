# Publie une version signée de Track sur GitHub Releases, sans passer par l'écran admin de l'app.
# Inspiré de tools\LetecPublisher.ps1 (LETEC+).
#
#   Publier-Track.cmd                                              fenêtre
#   tools\TrackPublisher.ps1 -Build -Notes "…"                     compile, teste, signe, sans publier
#   tools\TrackPublisher.ps1 -Build -Notes "…" -Publish            … et publie
#   tools\TrackPublisher.ps1 -Apk chemin.apk -Notes "…" -Publish   publie une APK de release existante
#
# La version publiée est celle d'app\src\main\assets\app_version.json. Chaque publication : lit la dernière version
# (release GitHub et annonce Firestore), refuse une version inférieure ou égale, compile avec la clé habituelle de
# Track (Documents\TrackApkKey.jks, alias key0) et vérifie le certificat, crée la release en brouillon, y joint l'APK,
# la rend publique (format lu par GitHubReleaseUpdates.kt), vérifie ce que voient les apps, met à jour l'annonce
# Firestore lue par les téléphones encore en 1.1, puis supprime les anciennes releases.
param(
    [string]$Apk,
    [switch]$Build,
    [string]$Notes = '',
    [switch]$Mandatory,
    [switch]$Publish,
    [switch]$KeepOld,
    [switch]$NoFirestore,
    [switch]$SkipTests,
    [string]$Repo,
    [string]$SigningProperties
)

$ErrorActionPreference = 'Stop'
# Gradle 8.11 tourne sur Java 21 : celui qu'Android Studio télécharge dans %USERPROFILE%\.jdks, sinon son jbr.
if (!$env:JAVA_HOME) {
    $candidates = @(Get-ChildItem -LiteralPath (Join-Path $env:USERPROFILE '.jdks') -Directory -Filter 'jbr-21*' -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | ForEach-Object FullName) + 'C:\Program Files\Android\Android Studio\jbr'
    $jdk = $candidates | Where-Object { Test-Path -LiteralPath (Join-Path $_ 'lib\jvm.cfg') } | Select-Object -First 1
    if ($jdk) { $env:JAVA_HOME = $jdk }
}
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$TrackHome = Join-Path $env:USERPROFILE '.track'
$SettingsFile = Join-Path $TrackHome 'publisher.json'
$DefaultSigning = if ($env:TRACK_RELEASE_PROPERTIES) { $env:TRACK_RELEASE_PROPERTIES } else { Join-Path $TrackHome 'release.properties' }
# Certificat de la clé de release de Track (TrackApkKey.jks) : une APK signée par une autre clé ne s'installerait pas
# par-dessus l'app des utilisateurs, elle n'est donc jamais publiée.
$ExpectedCertificate = 'fc3d365e90f30a2fc8e76e0cdb6c536b2aa3b78672801a597ad6d0fdcfc4c591'
$Package = 'com.example.gymtracker'
$FirestoreDoc = 'https://firestore.googleapis.com/v1/projects/track-44dc4/databases/(default)/documents/app_config/update'
$Root = Split-Path -Parent $PSScriptRoot
$Dist = Join-Path $Root 'dist'
$GradleFile = Join-Path $Root 'app\build.gradle.kts'
$RepoKeystoreProperties = Join-Path $Root 'keystore.properties'
$VersionFile = Join-Path $Root 'app\src\main\assets\app_version.json'
$Gui = -not ($Apk -or $Build)

class PublishError : System.Exception {
    [string]$Hint
    PublishError([string]$Message, [string]$Hint) : base($Message) { $this.Hint = $Hint }
}
function Stop-Publish([string]$Message, [string]$Hint = '') { throw [PublishError]::new($Message, $Hint) }

# ---------- Affichage (fenêtre ou console) ----------
$script:Ui = $null

function Write-Log([string]$Text) {
    if ($script:Ui) {
        $script:Ui.Log.AppendText($Text + [Environment]::NewLine)
        [System.Windows.Forms.Application]::DoEvents()
    } else { Write-Host $Text }
}

$script:LastConsolePercent = -1
function Set-Progress([string]$Step, [double]$Percent = -1, [string]$Detail = '') {
    if ($script:Ui) {
        $script:Ui.Step.Text = $Step
        $script:Ui.Detail.Text = $Detail
        if ($Percent -lt 0) {
            $script:Ui.Bar.Style = 'Marquee'
        } else {
            $script:Ui.Bar.Style = 'Continuous'
            $script:Ui.Bar.Value = [int][math]::Min(1000, [math]::Max(0, $Percent * 10))
        }
        [System.Windows.Forms.Application]::DoEvents()
    } elseif ($Percent -ge 0) {
        $tenth = [int][math]::Floor($Percent / 10)
        if ($tenth -ne $script:LastConsolePercent) {
            $script:LastConsolePercent = $tenth
            Write-Host ("  {0} : {1:0} %{2}" -f $Step, $Percent, $(if ($Detail) { " ($Detail)" } else { '' }))
        }
    }
}

# ---------- Réglages ----------
# Dépôt où l'app installée cherche ses mises à jour (UPDATE_GITHUB_REPO : gradle.properties, local.properties
# ou la valeur par défaut d'app\build.gradle.kts).
function Get-AppUpdateRepo {
    foreach ($file in (Join-Path $env:USERPROFILE '.gradle\gradle.properties'), (Join-Path $Root 'gradle.properties'), (Join-Path $Root 'local.properties')) {
        $text = Get-Content -LiteralPath $file -Raw -ErrorAction SilentlyContinue
        $value = [regex]::Match("$text", '(?m)^\s*UPDATE_GITHUB_REPO\s*=\s*(\S+)').Groups[1].Value
        if ($value) { return $value }
    }
    $gradle = Get-Content -LiteralPath $GradleFile -Raw -ErrorAction SilentlyContinue
    [regex]::Match("$gradle", 'getProperty\("UPDATE_GITHUB_REPO"\)\s*\?:\s*"([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)"').Groups[1].Value
}

$saved = if (Test-Path -LiteralPath $SettingsFile) { try { Get-Content -LiteralPath $SettingsFile -Raw | ConvertFrom-Json } catch { $null } }
if (!$Repo) { $Repo = if ($saved -and $saved.repo) { [string]$saved.repo } else { Get-AppUpdateRepo } }
if (!$Repo) { $Repo = 'vidgame/Track' }
# Clé : réglage mémorisé, sinon keystore.properties du projet (convention du README), sinon %USERPROFILE%\.track.
if (!$SigningProperties) {
    $SigningProperties = if ($saved -and $saved.signing) { [string]$saved.signing }
        elseif (Test-Path -LiteralPath $RepoKeystoreProperties) { $RepoKeystoreProperties }
        else { $DefaultSigning }
}

function Save-Settings {
    New-Item -ItemType Directory -Force $TrackHome | Out-Null
    $json = [ordered]@{ repo = $script:Repo; signing = $script:SigningProperties } | ConvertTo-Json
    [IO.File]::WriteAllText($SettingsFile, $json, (New-Object Text.UTF8Encoding $false))
}

# Premier lancement : crée release.properties avec la clé habituelle de Track (sans mot de passe).
function Initialize-SigningProperties {
    if ($SigningProperties -ne $DefaultSigning -or (Test-Path -LiteralPath $SigningProperties)) { return }
    $keystore = Join-Path $env:USERPROFILE 'Documents\TrackApkKey.jks'
    if (!(Test-Path -LiteralPath $keystore)) { return }
    New-Item -ItemType Directory -Force $TrackHome | Out-Null
    $text = @(
        '# Clé de release de Track, utilisée par tools\TrackPublisher.ps1.'
        '# Les mots de passe sont demandés à chaque publication. Pour ne plus les taper, ajoute :'
        '#   storePassword=…'
        '#   keyPassword=…'
        "storeFile=$($keystore -replace '\\', '/')"
        'keyAlias=key0'
    ) -join "`r`n"
    [IO.File]::WriteAllText($SigningProperties, $text + "`r`n", (New-Object Text.UTF8Encoding $false))
}
Initialize-SigningProperties

function Assert-RepoName([string]$Name) {
    if ($Name -notmatch '^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$') {
        Stop-Publish "« $Name » n'est pas un dépôt GitHub valide." 'Écris-le sous la forme propriétaire/nom, par exemple vidgame/Track.'
    }
}

function Assert-Repo {
    Assert-RepoName $Repo
    $check = Invoke-Tool 'gh' @('api', "repos/$Repo", '--jq', '[.permissions.push, .private, .default_branch] | @tsv')
    if ($check.Code -ne 0) {
        Stop-Publish "Le dépôt GitHub $Repo est introuvable ou inaccessible." 'Vérifie son nom dans « Destination » et que ton compte gh y a accès.'
    }
    $push, $private, $branch = (($check.Output -join '').Trim()) -split "`t"
    if ($push -ne 'true') { Stop-Publish "Ton compte GitHub n'a pas le droit de publier dans $Repo." 'Choisis un dépôt dont tu es propriétaire ou collaborateur.' }
    if ($private -eq 'true') {
        Stop-Publish "Le dépôt $Repo est privé : les téléphones ne pourraient pas télécharger l'APK." 'Publie dans un dépôt public (vidgame/Track).'
    }
    $script:RepoBranch = $branch
}

# ---------- Outils ----------
# Lit release.properties ; les mots de passe absents sont demandés (jamais enregistrés par l'outil).
function Get-SigningConfig([switch]$NeedPasswords) {
    $path = $SigningProperties
    if (!(Test-Path -LiteralPath $path)) {
        Stop-Publish "Le réglage de la clé de signature de Track est introuvable ($path)." `
            'Choisis un fichier release.properties dans « Clé de signature » (storeFile=…\TrackApkKey.jks, keyAlias=key0).'
    }
    $config = @{}
    $raw = @{}
    foreach ($line in Get-Content -LiteralPath $path) {
        if ($line -match '^\s*([A-Za-z]+)\s*=\s*(.*)$') {
            $raw[$Matches[1]] = $Matches[2].Trim()
            $config[$Matches[1]] = $raw[$Matches[1]] -replace '\\(.)', '$1'
        }
    }
    foreach ($key in 'storeFile', 'keyAlias') {
        if (!$config[$key]) { Stop-Publish "release.properties est incomplet : « $key » manque." 'Ajoute storeFile=C:/Users/…/TrackApkKey.jks et keyAlias=key0.' }
    }
    if (!(Test-Path -LiteralPath $config.storeFile)) {
        if ($raw.storeFile -and (Test-Path -LiteralPath $raw.storeFile)) {
            Stop-Publish "Chemin de clé illisible ($($raw.storeFile)) : dans release.properties, « \ » sert d'échappement." 'Utilise des « / » (C:/Users/…) ou double chaque « \ ».'
        }
        Stop-Publish "Le fichier de clé est introuvable : $($config.storeFile)." 'Restaure TrackApkKey.jks depuis ta sauvegarde.'
    }
    if ($NeedPasswords -and !$config.storePassword) {
        $secret = Read-KeyPasswords $config
        if (!$secret) { Stop-Publish 'Signature annulée : mot de passe non saisi.' }
        $config.storePassword = $secret.Store
        $config.keyPassword = $secret.Key
    }
    if ($config.storePassword -and !$config.keyPassword) { $config.keyPassword = $config.storePassword }
    $config
}

function Read-KeyPasswords($Config) {
    $file = Split-Path $Config.storeFile -Leaf
    if (!$script:Ui) {
        $store = Read-Host "Mot de passe du keystore $file" -AsSecureString
        $key = Read-Host "Mot de passe de la clé « $($Config.keyAlias) » (Entrée : le même)" -AsSecureString
        $plain = { param($s) [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)) }
        $storeText = & $plain $store
        $keyText = & $plain $key
        if (!$storeText) { return $null }
        return @{ Store = $storeText; Key = $(if ($keyText) { $keyText } else { $storeText }) }
    }
    $dialog = New-Object System.Windows.Forms.Form -Property @{
        Text = 'Clé de signature de Track'; ClientSize = '420,190'; StartPosition = 'CenterParent'; Font = (New-Font 10)
        FormBorderStyle = 'FixedDialog'; MaximizeBox = $false; MinimizeBox = $false; AutoScaleMode = 'Dpi'
    }
    $dialog.Controls.Add((New-Object System.Windows.Forms.Label -Property @{ Text = "Mot de passe du keystore ($file) :"; AutoSize = $true; Location = '14,14' }))
    $storeBox = New-Object System.Windows.Forms.TextBox -Property @{ UseSystemPasswordChar = $true; Location = '16,38'; Width = 388 }
    $dialog.Controls.Add((New-Object System.Windows.Forms.Label -Property @{ Text = "Mot de passe de la clé « $($Config.keyAlias) » (vide : le même) :"; AutoSize = $true; Location = '14,72' }))
    $keyBox = New-Object System.Windows.Forms.TextBox -Property @{ UseSystemPasswordChar = $true; Location = '16,96'; Width = 388 }
    $ok = New-Object System.Windows.Forms.Button -Property @{ Text = 'Signer'; DialogResult = 'OK'; Location = '228,140'; Width = 84 }
    $cancel = New-Object System.Windows.Forms.Button -Property @{ Text = 'Annuler'; DialogResult = 'Cancel'; Location = '320,140'; Width = 84 }
    $dialog.Controls.AddRange(@($storeBox, $keyBox, $ok, $cancel))
    $dialog.AcceptButton = $ok
    $dialog.CancelButton = $cancel
    try {
        if ($dialog.ShowDialog($script:Ui.Form) -ne 'OK' -or !$storeBox.Text) { return $null }
        @{ Store = $storeBox.Text; Key = $(if ($keyBox.Text) { $keyBox.Text } else { $storeBox.Text }) }
    } finally { $dialog.Dispose() }
}

function Get-BuildTools {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    $folder = Join-Path $sdk 'build-tools'
    $dir = if (Test-Path $folder) {
        Get-ChildItem $folder -Directory | Where-Object { Test-Path (Join-Path $_.FullName 'apksigner.bat') } |
            Sort-Object { [version]($_.Name -replace '[^0-9.].*$', '') } | Select-Object -Last 1
    }
    if (!$dir) { Stop-Publish "Les outils Android (build-tools) sont introuvables dans $sdk." 'Installe-les depuis Android Studio : SDK Manager > SDK Tools > Android SDK Build-Tools.' }
    @{
        Aapt2 = Join-Path $dir.FullName 'aapt2.exe'
        Apksigner = Join-Path $dir.FullName 'apksigner.bat'
        Zipalign = Join-Path $dir.FullName 'zipalign.exe'
    }
}

# Lance un programme sans figer la fenêtre ; $OnLine reçoit chaque nouvelle ligne de sortie.
function Invoke-Tool([string]$File, [string[]]$Arguments, [scriptblock]$OnLine = $null, [hashtable]$Environment = @{}) {
    $out = [IO.Path]::GetTempFileName()
    $err = [IO.Path]::GetTempFileName()
    $quoted = ($Arguments | ForEach-Object { if ($_ -match '[\s"]') { '"' + ($_ -replace '"', '\"') + '"' } else { $_ } }) -join ' '
    $previous = @{}
    foreach ($name in $Environment.Keys) { $previous[$name] = [Environment]::GetEnvironmentVariable($name); [Environment]::SetEnvironmentVariable($name, $Environment[$name]) }
    try {
        $process = Start-Process -FilePath $File -ArgumentList $quoted -NoNewWindow -PassThru -WorkingDirectory $Root `
            -RedirectStandardOutput $out -RedirectStandardError $err
        $null = $process.Handle
        $shown = 0
        $read = {
            if ($OnLine) {
                $lines = @(Get-Content $out -ErrorAction SilentlyContinue)
                for (; $shown -lt $lines.Count; $shown++) { & $OnLine $lines[$shown] }
            }
        }
        while (!$process.HasExited) {
            if ($script:Ui) { [System.Windows.Forms.Application]::DoEvents() }
            Start-Sleep -Milliseconds 120
            . $read
        }
        $process.WaitForExit()
        . $read
        @{
            Code = $process.ExitCode
            Output = @(Get-Content $out -ErrorAction SilentlyContinue)
            Errors = @(Get-Content $err -ErrorAction SilentlyContinue)
        }
    } finally {
        foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name, $previous[$name]) }
        Remove-Item $out, $err -ErrorAction SilentlyContinue
    }
}

function Get-ApkInfo([string]$Path, $Tools) {
    if (!(Test-Path -LiteralPath $Path)) { Stop-Publish "Le fichier n'existe pas : $Path." }
    $badging = Invoke-Tool $Tools.Aapt2 @('dump', 'badging', $Path)
    $text = ($badging.Output + $badging.Errors) -join "`n"
    if ($text -notmatch "package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'") {
        Stop-Publish "$(Split-Path $Path -Leaf) n'est pas une APK Android lisible." 'Choisis le fichier .apk produit par la compilation (app\build\outputs\apk\release).'
    }
    $info = @{ Package = $Matches[1]; Code = [int]$Matches[2]; Name = $Matches[3]; Debuggable = $text -match 'application-debuggable' }
    $certs = Invoke-Tool $Tools.Apksigner @('verify', '--print-certs', $Path)
    $info.Signer = ($certs.Output | Select-String 'certificate SHA-256 digest: ([0-9a-f]+)' | Select-Object -First 1 |
        ForEach-Object { $_.Matches[0].Groups[1].Value })
    $info
}

function Get-UrlJson([string]$Url) {
    $client = New-Object Net.WebClient
    $client.Headers.Add('User-Agent', 'Track-Publisher')
    $client.Encoding = [Text.Encoding]::UTF8
    try { $client.DownloadString($Url) | ConvertFrom-Json } finally { $client.Dispose() }
}

# ---------- Versions ----------
# Même calcul que app\build.gradle.kts : 1.2.3 → 10203.
function Get-VersionCode([string]$Name) {
    $parts = @(($Name -replace '^[vV]', '').Split('.') | ForEach-Object { [int]('0' + ($_ -replace '\D', '')) })
    while ($parts.Count -lt 3) { $parts += 0 }
    $parts[0] * 10000 + $parts[1] * 100 + $parts[2]
}

function ConvertTo-VersionName([string]$Raw) {
    $name = ([string]$Raw).Trim() -replace '^[vV]', ''
    if ($name -notmatch '^\d+(\.\d{1,2}){0,2}$') {
        Stop-Publish "« $Raw » n'est pas une version valide." 'Utilise un format comme 1.2 ou 1.2.1 (chaque partie après la première entre 0 et 99).'
    }
    $name
}

function Compare-VersionName([string]$A, [string]$B) {
    [math]::Sign((Get-VersionCode $A) - (Get-VersionCode $B))
}

function Assert-GitHub {
    $auth = Invoke-Tool 'gh' @('auth', 'status', '--hostname', 'github.com')
    if ($auth.Code -ne 0) { Stop-Publish "GitHub CLI n'est pas connecté à ton compte." 'Ouvre un terminal et lance : gh auth login' }
}

# Version proposée aux apps : la plus récente entre la dernière release GitHub (tag) et l'annonce Firestore.
function Get-PublishedVersion {
    $published = @{ Name = $null; Code = $null; Source = ''; Date = $null; FirestoreName = $null }
    $result = Invoke-Tool 'gh' @('api', "repos/$Repo/releases/latest")
    if ($result.Code -eq 0) {
        $release = ($result.Output -join "`n") | ConvertFrom-Json
        # Les releases de l'app PC (tag pc-…) partagent le dépôt : on prend alors la dernière release Android.
        if ([string]$release.tag_name -like 'pc-*') {
            $release = @(Invoke-GhApi @("repos/$Repo/releases?per_page=100") 'La lecture des releases' | ForEach-Object { $_ } |
                Where-Object { !$_.draft -and !$_.prerelease -and [string]$_.tag_name -notlike 'pc-*' }) | Select-Object -First 1
        }
        $tag = [string]$release.tag_name -replace '^[vV]', ''
        if ($tag -match '^\d+(\.\d+)*$') {
            $published.Name = $tag
            $published.Code = Get-VersionCode $tag
            $published.Source = "release GitHub $($release.tag_name)"
            $published.Date = [datetime]$release.published_at
        }
    } elseif (($result.Errors -join ' ') -notmatch '404|Not Found') {
        Stop-Publish 'Impossible de lire la dernière version sur GitHub.' "Vérifie ta connexion Internet et « gh auth status ». Détail : $(($result.Errors | Select-Object -First 2) -join ' ')"
    }
    try {
        $doc = Get-UrlJson $FirestoreDoc
        $name = [string]$doc.fields.targetVersion.stringValue
        if ($name) {
            $published.FirestoreName = $name -replace '^[vV]', ''
            if (!$published.Name -or (Compare-VersionName $published.FirestoreName $published.Name) -gt 0) {
                $published.Name = $published.FirestoreName
                $published.Code = Get-VersionCode $published.FirestoreName
                $published.Source = 'annonce Firestore'
                $published.Date = $null
            }
        }
    } catch {
        # 404 : aucune annonce Firestore.
        if ($_.Exception.Message -notmatch '404') { Write-Log "Annonce Firestore illisible : $($_.Exception.Message)" }
    }
    if ($published.Name) { $published } else { $null }
}

function Get-ProjectVersion {
    $raw = (Get-Content -LiteralPath $VersionFile -Raw | ConvertFrom-Json).version
    if (!$raw) { Stop-Publish 'Version introuvable dans app\src\main\assets\app_version.json.' }
    $name = ConvertTo-VersionName $raw
    @{ Name = $name; Code = Get-VersionCode $name }
}

function Assert-Newer($Info, $Published) {
    if (!$Published) { return }
    if ((Compare-VersionName $Info.Name $Published.Name) -le 0 -or $Info.Code -le $Published.Code) {
        Stop-Publish "Cette version est la $($Info.Name) (versionCode $($Info.Code)), qui n'est pas plus récente que celle publiée : $($Published.Name) ($($Published.Source))." `
            'Les apps n''installent qu''une version supérieure. Augmente « version » dans app\src\main\assets\app_version.json (par exemple v1.3), puis relance.'
    }
}

# ---------- Compilation ----------
# Gradle signe la release lui-même (keystore.properties ou variables TRACK_KEYSTORE_*) : la clé choisie ici lui est
# passée par variables d'environnement, mots de passe compris, sans rien écrire sur le disque.
function Invoke-BuildFromSource($Version, [bool]$RunTests, $Signing) {
    $gradle = Join-Path $Root 'gradlew.bat'
    $properties = @()
    $environment = @{
        TRACK_KEYSTORE_FILE = $Signing.storeFile; TRACK_KEY_ALIAS = $Signing.keyAlias
        TRACK_KEYSTORE_PASSWORD = $Signing.storePassword; TRACK_KEY_PASSWORD = $Signing.keyPassword
    }
    $tasks = @(if ($RunTests) { 'testDebugUnitTest' }) + 'assembleRelease'
    $outputs = Join-Path $Root 'app\build\outputs\apk\release'
    Remove-Item (Join-Path $outputs '*.apk') -ErrorAction SilentlyContinue
    Set-Progress "Compilation de Track $($Version.Name)" -1 'Préparation (calcul des étapes)…'
    $plan = Invoke-Tool 'cmd.exe' (@('/c', $gradle) + $tasks + $properties + @('--dry-run', '--console=plain')) -Environment $environment
    $total = @($plan.Output | Where-Object { $_ -match '^:\S+ SKIPPED$' }).Count
    if ($plan.Code -ne 0 -or $total -eq 0) { $total = 400 }
    $script:BuildDone = 0
    $onLine = {
        param($line)
        if ($line -match '^> Task (\S+)') {
            $script:BuildDone++
            Set-Progress "Compilation de Track $($Version.Name)" ([math]::Min(99, 100 * $script:BuildDone / $total)) $Matches[1]
        }
    }
    $result = Invoke-Tool 'cmd.exe' (@('/c', $gradle) + $tasks + $properties + @('--console=plain')) $onLine $environment
    if ($result.Code -ne 0) {
        $reasons = @($result.Errors + $result.Output | Where-Object { $_ -match '^e: |FAILED|What went wrong|error:|tests completed|Release non configur' } | Select-Object -First 8)
        $reasons | ForEach-Object { Write-Log "  $_" }
        $failedTests = ($result.Output + $result.Errors) -match 'tests completed'
        $unconfigured = ($result.Output + $result.Errors) -match 'Release non configur'
        $hint = if ($failedTests) { 'Des tests unitaires échouent : corrige-les avant de publier (rapport : app\build\reports\tests).' }
            elseif ($unconfigured) { 'Renseigne TRACK_WEBSITE_URL et GOOGLE_WEB_CLIENT_ID dans local.properties (voir README.md, Configuration).' }
            else { 'Ouvre le projet dans Android Studio pour voir l''erreur de compilation, corrige-la puis relance.' }
        Stop-Publish "La compilation a échoué. $(($reasons | Select-Object -First 2) -join ' ')" $hint
    }
    Set-Progress "Compilation de Track $($Version.Name)" 100 'Terminée'
    $apk = @('app-release.apk') | ForEach-Object { Join-Path $outputs $_ } |
        Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    if (!$apk) { Stop-Publish 'La compilation n''a pas produit d''APK de release.' }
    $apk
}

# ---------- Vérification et signature ----------
function Test-Candidate([string]$Path, $Published, $Tools) {
    $info = Get-ApkInfo $Path $Tools
    Write-Log "APK : $($info.Package) $($info.Name) (versionCode $($info.Code))"
    if ($info.Package -ne $Package) { Stop-Publish "Cette APK n'est pas Track (paquet $($info.Package))." "Choisis une APK de Track (paquet $Package)." }
    if ($info.Debuggable) { Stop-Publish "C'est une APK de debug : elle ne peut pas être publiée." 'Utilise « Compiler depuis le projet », ou la variante release.' }
    if ($info.Code -ne (Get-VersionCode $info.Name)) {
        Stop-Publish "versionCode $($info.Code) ne correspond pas à la version $($info.Name)." 'Compile avec app\build.gradle.kts (« Compiler depuis le projet »).'
    }
    Assert-Newer $info $Published
    $exists = Invoke-Tool 'gh' @('release', 'view', "v$($info.Name)", '--repo', $Repo)
    if ($exists.Code -eq 0) { Stop-Publish "La release v$($info.Name) existe déjà sur GitHub." 'Choisis une version plus haute.' }
    $info
}

# Une APK déjà signée par la clé de Track (compilée par Gradle) est seulement copiée ; sinon elle est (re)signée.
function Invoke-Sign([string]$Path, $Info, $Tools) {
    New-Item -ItemType Directory -Force $Dist | Out-Null
    $signed = Join-Path $Dist "Track-$($Info.Name).apk"
    Remove-Item $signed -ErrorAction SilentlyContinue
    if ($Info.Signer -eq $ExpectedCertificate) {
        Copy-Item -LiteralPath $Path $signed
        Write-Log "Signée avec la clé de Track : certificat SHA-256 $($Info.Signer)"
        return @{ Path = $signed; Signer = $Info.Signer }
    }
    $config = Get-SigningConfig -NeedPasswords
    $aligned = Join-Path $Dist 'aligned.apk'
    Set-Progress 'Signature avec la clé de Track' -1
    $align = Invoke-Tool $Tools.Zipalign @('-f', '-p', '4', $Path, $aligned)
    if ($align.Code -ne 0) { Stop-Publish "L'alignement de l'APK a échoué : $(($align.Errors + $align.Output) -join ' ')" }
    $sign = Invoke-Tool $Tools.Apksigner @('sign', '--ks', $config.storeFile, '--ks-key-alias', $config.keyAlias,
        '--ks-pass', 'env:TRACK_KS_PASS', '--key-pass', 'env:TRACK_KEY_PASS', '--out', $signed, $aligned) `
        -Environment @{ TRACK_KS_PASS = $config.storePassword; TRACK_KEY_PASS = $config.keyPassword }
    Remove-Item $aligned -ErrorAction SilentlyContinue
    if ($sign.Code -ne 0) {
        Stop-Publish "La signature a échoué : $(($sign.Errors | Select-Object -First 2) -join ' ')" 'Vérifie le mot de passe et l''alias (key0) de TrackApkKey.jks.'
    }
    Remove-Item "$signed.idsig" -ErrorAction SilentlyContinue
    $check = Get-ApkInfo $signed $Tools
    if (!$check.Signer -or $check.Package -ne $Info.Package -or $check.Code -ne $Info.Code) { Stop-Publish "L'APK signée ne passe pas la vérification." }
    if ($check.Signer -ne $ExpectedCertificate) {
        Remove-Item $signed -ErrorAction SilentlyContinue
        Stop-Publish "L'APK est signée par une autre clé que celle de Track (certificat $($check.Signer))." `
            'Les téléphones refuseraient cette mise à jour. Choisis TrackApkKey.jks (alias key0) dans « Clé de signature ».'
    }
    Write-Log "Signée avec la clé de Track : certificat SHA-256 $($check.Signer)"
    @{ Path = $signed; Signer = $check.Signer }
}

# Description de la release, au format lu par l'app (GitHubReleaseUpdates.kt, buildReleaseBody) :
# les nouveautés, puis les réglages dans un commentaire HTML invisible sur GitHub.
function New-ReleaseDescription($Signed, $Info, [string]$ReleaseNotes, [bool]$IsMandatory) {
    $hash = (Get-FileHash $Signed.Path -Algorithm SHA256).Hash.ToLowerInvariant()
    $size = (Get-Item $Signed.Path).Length
    $update = [ordered]@{
        versionName = $Info.Name
        url = "https://github.com/$Repo/releases/download/v$($Info.Name)/$(Split-Path $Signed.Path -Leaf)"
        notes = $ReleaseNotes
        title = "Track $($Info.Name)"
        message = 'Une nouvelle version est disponible.'
        updateType = $(if ($IsMandatory) { 'mandatory' } else { 'soft' })
        reminderDays = 3
    }
    $settings = [ordered]@{ mandatory = $IsMandatory; reminderDays = $update.reminderDays } | ConvertTo-Json -Compress
    # « -- » fermerait le commentaire HTML : même échappement que buildReleaseBody.
    $settings = $settings -replace '--', '--'
    $body = "$ReleaseNotes`n`n<!-- track-update $settings -->"
    Write-Log "Prêt : $(Split-Path $Signed.Path -Leaf) ($([math]::Round($size / 1MB, 1)) Mo), SHA-256 $hash"
    @{ Body = $body; Data = $update }
}

# ---------- GitHub ----------
function Invoke-GhApi([string[]]$Arguments, [string]$What) {
    $result = Invoke-Tool 'gh' (@('api') + $Arguments)
    if ($result.Code -ne 0) {
        Stop-Publish "$What a échoué : $(($result.Errors | Select-Object -First 2) -join ' ')" 'Vérifie ta connexion et tes droits sur le dépôt (gh auth status).'
    }
    if ($result.Output) { ($result.Output -join "`n") | ConvertFrom-Json }
}

function Send-Asset($Release, [string]$Path, [string]$ContentType, [string]$Token, [string]$Label) {
    $name = Split-Path $Path -Leaf
    $uri = ($Release.upload_url -replace '\{.*\}$', '') + '?name=' + [uri]::EscapeDataString($name)
    $size = (Get-Item $Path).Length
    $request = [System.Net.HttpWebRequest]::Create($uri)
    $request.Method = 'POST'
    $request.Headers.Add('Authorization', "Bearer $Token")
    $request.Accept = 'application/vnd.github+json'
    $request.UserAgent = 'Track-Publisher'
    $request.ContentType = $ContentType
    $request.ContentLength = $size
    $request.AllowWriteStreamBuffering = $false
    $request.Timeout = 600000
    $request.ReadWriteTimeout = 600000
    $buffer = New-Object byte[] (256KB)
    $sent = 0L
    $watch = [Diagnostics.Stopwatch]::StartNew()
    try {
        $file = [IO.File]::OpenRead($Path)
        $upload = $request.GetRequestStream()
        try {
            while (($count = $file.Read($buffer, 0, $buffer.Length)) -gt 0) {
                $upload.Write($buffer, 0, $count)
                $sent += $count
                $speed = if ($watch.Elapsed.TotalSeconds -gt 0.5) { ' — {0:0.0} Mo/s' -f ($sent / 1MB / $watch.Elapsed.TotalSeconds) } else { '' }
                Set-Progress $Label (100 * $sent / $size) ('{0:0.0} / {1:0.0} Mo{2}' -f ($sent / 1MB), ($size / 1MB), $speed)
            }
        } finally { $upload.Close(); $file.Close() }
        $response = $request.GetResponse()
        $response.Close()
    } catch {
        $exception = $_.Exception
        while ($exception.InnerException -and $exception -isnot [System.Net.WebException]) { $exception = $exception.InnerException }
        $detail = $exception.Message
        if ($exception -is [System.Net.WebException] -and $exception.Response) {
            $reader = New-Object IO.StreamReader($exception.Response.GetResponseStream())
            $detail = "$detail $($reader.ReadToEnd())"
        }
        Stop-Publish "L'envoi de $name sur GitHub a échoué : $detail" 'Vérifie ta connexion Internet puis relance : la release en brouillon a été supprimée.'
    }
}

function Publish-Release($Signed, $Update, $Info, [string]$ReleaseNotes) {
    $tag = "v$($Info.Name)"
    $token = ((Invoke-Tool 'gh' @('auth', 'token')).Output -join '').Trim()
    if (!$token) { Stop-Publish 'Impossible d''obtenir le jeton GitHub.' 'Lance « gh auth login » dans un terminal.' }
    $body = Join-Path $Dist 'notes.md'
    [IO.File]::WriteAllText($body, $Update.Body, (New-Object Text.UTF8Encoding $false))
    Set-Progress 'Création de la release (brouillon)' -1
    $branch = if ($script:RepoBranch) { $script:RepoBranch } else { 'main' }
    $release = Invoke-GhApi @('-X', 'POST', "repos/$Repo/releases", '-f', "tag_name=$tag", '-f', "target_commitish=$branch",
        '-f', "name=Track $($Info.Name)", '-F', "body=@$body", '-F', 'draft=true') 'La création de la release'
    try {
        Send-Asset $release $Signed.Path 'application/vnd.android.package-archive' $token "Envoi de l'APK sur GitHub"
        Set-Progress 'Publication de la release' -1
        Invoke-GhApi @('-X', 'PATCH', "repos/$Repo/releases/$($release.id)", '-F', 'draft=false', '-f', 'make_latest=true') 'La publication de la release' | Out-Null
    } catch {
        Write-Log 'Suppression du brouillon inachevé…'
        Invoke-Tool 'gh' @('api', '-X', 'DELETE', "repos/$Repo/releases/$($release.id)") | Out-Null
        throw
    }
    Set-Progress 'Vérification de ce que voient les apps' -1
    # Même lecture anonyme que l'app : dernière release, son tag et son APK.
    $seen = $null
    for ($try = 0; $try -lt 12 -and !$seen; $try++) {
        if ($try) { Start-Sleep -Seconds 5 }
        try {
            $latest = Get-UrlJson "https://api.github.com/repos/$Repo/releases/latest"
            if ($latest.tag_name -eq $tag -and ($latest.assets | Where-Object { $_.name -like '*.apk' })) { $seen = $latest }
        } catch { $seen = $null }
    }
    if (!$seen) {
        Stop-Publish 'La release est publiée, mais GitHub ne la montre pas encore comme la dernière version.' 'Attends quelques minutes puis vérifie la page des releases ; l''annonce Firestore et les anciennes releases n''ont pas été modifiées.'
    }
    Write-Log "Publiée : https://github.com/$Repo/releases/tag/$tag"
    $release
}

# Annonce Firestore (app_config/update) : seule source de mise à jour lue par Track 1.1 et antérieures ;
# Track 1.2 et suivantes lisent directement les releases GitHub.
function Publish-FirestoreAnnouncement($Update, $Published) {
    Set-Progress 'Annonce Firestore (téléphones encore en 1.1)' -1
    $announce = [ordered]@{
        targetVersion = "v$($Update.Data.versionName)"
        currentVersion = $(if ($Published) { "v$($Published.Name)" } else { '' })
        downloadUrl = $Update.Data.url
        title = $Update.Data.title
        message = $Update.Data.message
        whatsNew = $Update.Data.notes
        updateType = $Update.Data.updateType
        recommendedReminderDays = $Update.Data.reminderDays
    }
    $file = Join-Path $Dist 'announce.json'
    [IO.File]::WriteAllText($file, ($announce | ConvertTo-Json), (New-Object Text.UTF8Encoding $false))
    $result = Invoke-Tool 'node' @('--no-deprecation', (Join-Path $PSScriptRoot 'track-announce.mjs'), '--file', $file)
    $result.Output | Where-Object { $_ } | ForEach-Object { Write-Log $_ }
    if ($result.Code -ne 0) {
        $result.Errors | Where-Object { $_ } | Select-Object -First 3 | ForEach-Object { Write-Log $_ }
        Stop-Publish 'La release GitHub est publiée, mais l''annonce Firestore n''a pas été mise à jour : les téléphones en Track 1.1 ne la verront pas.' `
            'Lance « firebase login », puis : node tools\track-announce.mjs --file dist\announce.json'
    }
}

function Remove-OldReleases($Keep) {
    $all = @(Invoke-GhApi @("repos/$Repo/releases?per_page=100") 'La lecture des releases' | ForEach-Object { $_ })
    # Les releases de l'app PC (tag pc-…) ne sont jamais supprimées ici.
    $old = @($all | Where-Object { $_.id -ne $Keep.id -and [string]$_.tag_name -notlike 'pc-*' })
    $index = 0
    foreach ($release in $old) {
        $index++
        Set-Progress 'Suppression des anciennes versions' (100 * $index / $old.Count) $release.tag_name
        $result = Invoke-Tool 'gh' @('release', 'delete', $release.tag_name, '--repo', $Repo, '--yes', '--cleanup-tag')
        if ($result.Code -ne 0) { Write-Log "Impossible de supprimer $($release.tag_name) : $(($result.Errors | Select-Object -First 1) -join ' ')" }
        else { Write-Log "Ancienne version supprimée : $($release.tag_name)" }
    }
    if (!$old.Count) { Write-Log 'Aucune ancienne version à supprimer.' }
}

# ---------- Enchaînement ----------
function Invoke-Pipeline([string]$ApkPath, [bool]$FromSource, [string]$ReleaseNotes, [bool]$IsMandatory,
    [bool]$Send, [bool]$DeleteOld, [bool]$Announce, [bool]$RunTests) {
    $script:LastConsolePercent = -1
    Set-Progress 'Vérifications préalables' -1
    $tools = Get-BuildTools
    $signing = Get-SigningConfig
    Assert-GitHub
    Assert-Repo
    Write-Log "Destination : $Repo"
    $appRepo = Get-AppUpdateRepo
    if ($appRepo -and $appRepo -ne $Repo) { Write-Log "Attention : l'app cherche ses mises à jour dans $appRepo, pas dans $Repo." }
    $published = Get-PublishedVersion
    Write-Log $(if ($published) { "Publiée : $($published.Name) ($($published.Source))" } else { 'Aucune version publiée pour le moment.' })
    if ($FromSource) {
        $version = Get-ProjectVersion
        Assert-Newer $version $published
        # Gradle signe pendant la compilation : les mots de passe sont demandés avant.
        if (!$signing.storePassword) { $signing = Get-SigningConfig -NeedPasswords }
        $ApkPath = Invoke-BuildFromSource $version $RunTests $signing
    } elseif (!$ApkPath) { Stop-Publish 'Aucune APK choisie.' 'Glisse une APK dans la fenêtre ou clique sur « Compiler depuis le projet ».' }
    Set-Progress 'Vérification de l''APK' -1
    $info = Test-Candidate $ApkPath $published $tools
    $signed = Invoke-Sign $ApkPath $info $tools
    $notesText = if ($ReleaseNotes.Trim()) { $ReleaseNotes.Trim() } else { 'Améliorations et corrections.' }
    $update = New-ReleaseDescription $signed $info $notesText $IsMandatory
    if (!$Send) {
        Set-Progress 'Test terminé : rien n''a été publié' 100 $Dist
        return @{ Info = $info; Url = $null }
    }
    $release = Publish-Release $signed $update $info $notesText
    if ($Announce) { Publish-FirestoreAnnouncement $update $published }
    else { Write-Log 'Annonce Firestore non modifiée : seuls les téléphones en 1.2 ou plus verront cette version.' }
    if ($DeleteOld) { Remove-OldReleases $release }
    Set-Progress "Track $($info.Name) est publiée" 100
    @{ Info = $info; Url = "https://github.com/$Repo/releases/tag/v$($info.Name)" }
}

function Format-Error($ErrorRecord) {
    $exception = $ErrorRecord.Exception
    $hint = if ($exception -is [PublishError]) { $exception.Hint } else { '' }
    @{ Message = $exception.Message; Hint = $hint }
}

if (!$Gui) {
    try {
        $result = Invoke-Pipeline $Apk $Build.IsPresent $Notes $Mandatory.IsPresent $Publish.IsPresent (-not $KeepOld.IsPresent) (-not $NoFirestore.IsPresent) (-not $SkipTests.IsPresent)
        if ($result.Url) { Write-Host "Publiée : $($result.Url)" }
    } catch {
        $failure = Format-Error $_
        Write-Host "ERREUR : $($failure.Message)" -ForegroundColor Red
        if ($failure.Hint) { Write-Host "Que faire : $($failure.Hint)" -ForegroundColor Yellow }
        exit 1
    }
    return
}

# ---------- Fenêtre ----------
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()
$accent = [System.Drawing.Color]::FromArgb(255, 106, 0)
$ink = [System.Drawing.Color]::FromArgb(24, 28, 38)
$muted = [System.Drawing.Color]::FromArgb(96, 104, 120)
$paper = [System.Drawing.Color]::FromArgb(243, 245, 249)
$red = [System.Drawing.Color]::FromArgb(180, 35, 35)
$green = [System.Drawing.Color]::FromArgb(25, 125, 70)
function New-Font([float]$Size, [System.Drawing.FontStyle]$Style = 'Regular') { New-Object System.Drawing.Font('Segoe UI', $Size, $Style) }

$form = New-Object System.Windows.Forms.Form -Property @{
    Text = 'Publier Track'; ClientSize = '760,900'; StartPosition = 'CenterScreen'; Font = (New-Font 10)
    MinimumSize = '700,720'; AllowDrop = $true; BackColor = $paper; AutoScaleMode = 'Dpi'
}
$layout = New-Object System.Windows.Forms.TableLayoutPanel -Property @{ Dock = 'Fill'; ColumnCount = 1; Padding = '16,12,16,12'; AutoScroll = $true }
[void]$layout.ColumnStyles.Add((New-Object System.Windows.Forms.ColumnStyle('Percent', 100)))
$form.Controls.Add($layout)

function New-Card([string]$Title) {
    $card = New-Object System.Windows.Forms.TableLayoutPanel -Property @{
        Dock = 'Top'; AutoSize = $true; ColumnCount = 1; BackColor = [System.Drawing.Color]::White; Padding = '14,10,14,12'; Margin = '0,0,0,12'
    }
    [void]$card.ColumnStyles.Add((New-Object System.Windows.Forms.ColumnStyle('Percent', 100)))
    $card.Controls.Add((New-Object System.Windows.Forms.Label -Property @{ Text = $Title; AutoSize = $true; Font = (New-Font 11 'Bold'); ForeColor = $accent; Margin = '0,0,0,6' }))
    $layout.Controls.Add($card)
    $card
}
function New-Text([string]$Text, [float]$Size = 10, [System.Drawing.Color]$Color = $ink, [System.Drawing.FontStyle]$Style = 'Regular') {
    New-Object System.Windows.Forms.Label -Property @{ Text = $Text; AutoSize = $true; Font = (New-Font $Size $Style); ForeColor = $Color; MaximumSize = '680,0'; Margin = '0,2,0,2' }
}
function New-Button([string]$Text, [bool]$Primary = $false) {
    $button = New-Object System.Windows.Forms.Button -Property @{ Text = $Text; AutoSize = $true; Padding = '12,6,12,6'; Margin = '0,4,10,4'; FlatStyle = 'Flat' }
    if ($Primary) { $button.BackColor = $accent; $button.ForeColor = [System.Drawing.Color]::White; $button.Font = (New-Font 10 'Bold'); $button.FlatAppearance.BorderSize = 0 }
    else { $button.BackColor = [System.Drawing.Color]::White; $button.ForeColor = $accent; $button.FlatAppearance.BorderColor = $accent }
    $button
}
function New-Row { New-Object System.Windows.Forms.FlowLayoutPanel -Property @{ AutoSize = $true; AutoSizeMode = 'GrowAndShrink'; WrapContents = $false; Margin = '0,2,0,0' } }

$header = New-Object System.Windows.Forms.Panel -Property @{ Height = 64; Dock = 'Top'; BackColor = $ink; Margin = '0,0,0,12' }
$header.Controls.Add((New-Object System.Windows.Forms.Label -Property @{ Text = 'Publier Track'; AutoSize = $true; Location = '16,8'; Font = (New-Font 16 'Bold'); ForeColor = $accent }))
$header.Controls.Add((New-Object System.Windows.Forms.Label -Property @{ Text = 'Compile, signe avec ta clé Track et publie sur GitHub Releases : les apps proposent la mise à jour.'; AutoSize = $true; Location = '18,40'; ForeColor = [System.Drawing.Color]::FromArgb(220, 224, 232) }))
$form.Controls.Add($header)

$settings = New-Card 'Destination et clé de signature'
$repoRow = New-Row
$repoRow.Controls.Add((New-Text 'Dépôt GitHub :'))
$repoBox = New-Object System.Windows.Forms.TextBox -Property @{ Text = $Repo; Width = 260; Margin = '6,0,6,0' }
$repoSave = New-Button 'Appliquer'
$repoRow.Controls.AddRange(@($repoBox, $repoSave))
$repoWarning = New-Text '' 9 $red
$keyRow = New-Row
$keyRow.Controls.Add((New-Text 'Clé (release.properties) :'))
$keyBox = New-Object System.Windows.Forms.TextBox -Property @{ Text = $SigningProperties; Width = 330; ReadOnly = $true; Margin = '6,0,6,0' }
$keyBrowse = New-Button 'Choisir…'
$keyRow.Controls.AddRange(@($keyBox, $keyBrowse))
$keyStatus = New-Text '' 9 $muted
$settings.Controls.AddRange(@($repoRow, $repoWarning, $keyRow, $keyStatus))

$versions = New-Card 'Versions'
$githubLabel = New-Text 'Publiée : lecture…'
$projectLabel = New-Text 'Projet : lecture…'
$targetLabel = New-Text 'À publier : choisis une source ci-dessous.' 10 $ink 'Bold'
$refresh = New-Button 'Actualiser'
$versions.Controls.AddRange(@($githubLabel, $projectLabel, $targetLabel, $refresh))

$source = New-Card 'Source'
$sourceButtons = New-Object System.Windows.Forms.FlowLayoutPanel -Property @{ AutoSize = $true; AutoSizeMode = 'GrowAndShrink'; WrapContents = $true; Margin = '0,0,0,0' }
$buildButton = New-Button 'Compiler depuis le projet'
$choose = New-Button 'Choisir une APK…'
$sourceButtons.Controls.AddRange(@($buildButton, $choose))
$runTests = New-Object System.Windows.Forms.CheckBox -Property @{ Text = 'Lancer les tests unitaires avant la compilation'; AutoSize = $true; Checked = $true; Margin = '0,4,0,0' }
$selected = New-Text 'Ou glisse une APK de release dans cette fenêtre.' 9.5 $muted
$source.Controls.AddRange(@($sourceButtons, $runTests, $selected))

$notesCard = New-Card 'Nouveautés (affichées dans l''app après la mise à jour)'
$notesBox = New-Object System.Windows.Forms.TextBox -Property @{ Multiline = $true; ScrollBars = 'Vertical'; Height = 90; Dock = 'Top'; Text = $Notes; Margin = '0,0,0,0' }
$mandatoryBox = New-Object System.Windows.Forms.CheckBox -Property @{ Text = 'Mise à jour obligatoire (bloque l''app tant qu''elle n''est pas installée)'; AutoSize = $true; Checked = $Mandatory.IsPresent; Margin = '0,8,0,0' }
$announceBox = New-Object System.Windows.Forms.CheckBox -Property @{ Text = 'Annoncer aussi dans Firestore (nécessaire pour les téléphones en Track 1.1)'; AutoSize = $true; Checked = $true; Margin = '0,2,0,0' }
$deleteOld = New-Object System.Windows.Forms.CheckBox -Property @{ Text = 'Supprimer les anciennes releases GitHub après la publication'; AutoSize = $true; Checked = $true; Margin = '0,2,0,0' }
$testOnly = New-Object System.Windows.Forms.CheckBox -Property @{ Text = 'Test : tout préparer (compilation, signature) sans publier'; AutoSize = $true; Margin = '0,2,0,0' }
$notesCard.Controls.AddRange(@($notesBox, $mandatoryBox, $announceBox, $deleteOld, $testOnly))

$run = New-Card 'Publication'
$go = New-Button 'Signer et publier' $true
$go.Enabled = $false
$step = New-Text 'En attente.' 10.5 $ink 'Bold'
$bar = New-Object System.Windows.Forms.ProgressBar -Property @{ Height = 18; Dock = 'Top'; Maximum = 1000; Margin = '0,6,0,2'; MarqueeAnimationSpeed = 25 }
$detail = New-Text '' 9 $muted
$status = New-Text '' 10 $ink 'Bold'
$link = New-Object System.Windows.Forms.LinkLabel -Property @{ AutoSize = $true; Visible = $false; Margin = '0,4,0,0' }
$run.Controls.AddRange(@($go, $step, $bar, $detail, $status, $link))

$logCard = New-Card 'Journal'
$log = New-Object System.Windows.Forms.TextBox -Property @{
    Multiline = $true; ReadOnly = $true; ScrollBars = 'Vertical'; Height = 120; Dock = 'Top'
    Font = (New-Object System.Drawing.Font('Consolas', 9)); BackColor = [System.Drawing.Color]::White; BorderStyle = 'None'
}
$logCard.Controls.Add($log)
$header.SendToBack()

$script:Ui = @{ Log = $log; Step = $step; Bar = $bar; Detail = $detail; Form = $form }
$script:ChosenApk = $null
$script:FromSource = $false
$script:Published = $null
$script:Project = $null

function Show-Status([string]$Text, [System.Drawing.Color]$Color) { $status.Text = $Text; $status.ForeColor = $Color }

function Set-Busy([bool]$Busy) {
    foreach ($control in $choose, $buildButton, $go, $notesBox, $testOnly, $deleteOld, $announceBox, $mandatoryBox, $refresh, $repoBox, $repoSave, $keyBrowse, $runTests) { $control.Enabled = -not $Busy }
    if (-not $Busy) {
        $go.Enabled = [bool]($script:ChosenApk -or $script:FromSource)
        if ($bar.Style -eq 'Marquee') { $bar.Style = 'Continuous'; $bar.Value = 0 }
    }
    $form.Cursor = if ($Busy) { 'WaitCursor' } else { 'Default' }
    [System.Windows.Forms.Application]::DoEvents()
}

function Show-Error($ErrorRecord, [string]$Title) {
    $failure = Format-Error $ErrorRecord
    Write-Log "ERREUR : $($failure.Message)"
    if ($failure.Hint) { Write-Log "Que faire : $($failure.Hint)" }
    Show-Status "Échec : $($failure.Message)" $red
    $text = $failure.Message + $(if ($failure.Hint) { "`n`nQue faire : $($failure.Hint)" } else { '' })
    [System.Windows.Forms.MessageBox]::Show($form, $text, $Title, 'OK', 'Error') | Out-Null
}

function Show-KeyStatus {
    try {
        $config = Get-SigningConfig
        $passwords = if ($config.storePassword) { 'mot de passe enregistré' } else { 'mot de passe demandé à la signature' }
        $keyStatus.Text = "Clé : $(Split-Path $config.storeFile -Leaf), alias « $($config.keyAlias) », $passwords."
        $keyStatus.ForeColor = $muted
    } catch {
        $keyStatus.Text = "Clé inutilisable : $($_.Exception.Message)"
        $keyStatus.ForeColor = $red
    }
}

function Update-Target {
    if ($script:FromSource -and $script:Project) {
        $name = $script:Project.Name
        if ($script:Published -and (Compare-VersionName $name $script:Published.Name) -le 0) {
            $targetLabel.Text = "À publier : $name, impossible (pas plus récente que $($script:Published.Name)). Augmente la version dans app_version.json."
            $targetLabel.ForeColor = $red
        } else {
            $targetLabel.Text = "À publier : Track $name (versionCode $($script:Project.Code)), compilée depuis le projet"
            $targetLabel.ForeColor = $ink
        }
    }
}

function Update-Versions {
    Set-Busy $true
    try {
        Set-Progress 'Lecture des versions…' -1
        $script:Project = Get-ProjectVersion
        $projectLabel.Text = "Projet (app_version.json) : $($script:Project.Name) (versionCode $($script:Project.Code))"
        Assert-GitHub
        $appRepo = Get-AppUpdateRepo
        $repoWarning.Text = if ($appRepo -and $appRepo -ne $Repo) {
            "Attention : l'app cherche ses mises à jour dans $appRepo. Les versions publiées dans $Repo ne lui seront pas proposées."
        } else { '' }
        Show-KeyStatus
        Assert-Repo
        $script:Published = Get-PublishedVersion
        $githubLabel.Text = if ($script:Published) {
            $when = if ($script:Published.Date) { ", le $($script:Published.Date.ToLocalTime().ToString('d MMMM yyyy à HH:mm'))" } else { '' }
            "Publiée : $($script:Published.Name) ($($script:Published.Source)$when)"
        } else { 'Publiée : aucune version pour le moment.' }
        Update-Target
        Set-Progress 'En attente.' 0
    } catch {
        $githubLabel.Text = 'Publiée : lecture impossible.'
        Show-Error $_ 'Lecture des versions impossible'
    } finally { Set-Busy $false }
}

function Select-Apk([string]$Path) {
    $script:ChosenApk = $null
    $script:FromSource = $false
    Set-Busy $true
    try {
        $info = Get-ApkInfo $Path (Get-BuildTools)
        $selected.Text = "$(Split-Path $Path -Leaf) : $($info.Package), version $($info.Name) (versionCode $($info.Code))"
        $problem = if ($info.Package -ne $Package) { "ce n'est pas Track" }
            elseif ($info.Debuggable) { "c'est une APK de debug" }
            elseif ($script:Published -and (Compare-VersionName $info.Name $script:Published.Name) -le 0) {
                "la version $($info.Name) n'est pas plus récente que $($script:Published.Name)"
            } else { '' }
        if ($problem) {
            $targetLabel.Text = "À publier : impossible, $problem."
            $targetLabel.ForeColor = $red
        } else {
            $script:ChosenApk = $Path
            $targetLabel.Text = "À publier : Track $($info.Name) (versionCode $($info.Code)), depuis l'APK choisie"
            $targetLabel.ForeColor = $ink
        }
    } catch {
        $selected.Text = "$(Split-Path $Path -Leaf) : illisible"
        Show-Error $_ 'APK illisible'
    } finally { Set-Busy $false }
}

$refresh.Add_Click({ Update-Versions })
$repoSave.Add_Click({
    $name = $repoBox.Text.Trim()
    try { Assert-RepoName $name } catch { Show-Error $_ 'Dépôt invalide'; return }
    $script:Repo = $name
    Save-Settings
    Update-Versions
})
$keyBrowse.Add_Click({
    $dialog = New-Object System.Windows.Forms.OpenFileDialog -Property @{
        Filter = 'Réglages de signature (release.properties)|*.properties|Tous les fichiers|*.*'
        Title = 'Choisir le fichier release.properties de la clé de Track'
    }
    $folder = Split-Path $SigningProperties
    if (Test-Path $folder) { $dialog.InitialDirectory = $folder }
    if ($dialog.ShowDialog($form) -ne 'OK') { return }
    $previous = $script:SigningProperties
    $script:SigningProperties = $dialog.FileName
    try {
        Get-SigningConfig | Out-Null
        $keyBox.Text = $dialog.FileName
        Show-KeyStatus
        Save-Settings
    } catch {
        $script:SigningProperties = $previous
        Show-Error $_ 'Clé de signature inutilisable'
    }
})
$choose.Add_Click({
    $dialog = New-Object System.Windows.Forms.OpenFileDialog -Property @{ Filter = 'APK Android (*.apk)|*.apk'; Title = 'Choisir une APK de release de Track' }
    $release = Join-Path $Root 'app\build\outputs\apk\release'
    if (Test-Path $release) { $dialog.InitialDirectory = $release }
    if ($dialog.ShowDialog($form) -eq 'OK') { Select-Apk $dialog.FileName }
})
$form.Add_DragEnter({ if ($_.Data.GetDataPresent([Windows.Forms.DataFormats]::FileDrop)) { $_.Effect = 'Copy' } })
$form.Add_DragDrop({
    $apkFile = $_.Data.GetData([Windows.Forms.DataFormats]::FileDrop) | Where-Object { $_ -like '*.apk' } | Select-Object -First 1
    if ($apkFile) { Select-Apk $apkFile } else { Show-Status 'Dépose un fichier .apk.' $red }
})
$buildButton.Add_Click({
    $script:ChosenApk = $null
    $script:FromSource = $true
    $selected.Text = 'Compilation depuis le projet : tests unitaires (si cochés), puis APK de release.'
    Update-Target
    $go.Enabled = $true
})
$go.Add_Click({
    $send = -not $testOnly.Checked
    if ($send) {
        $what = @(
            if ($mandatoryBox.Checked) { 'Elle sera OBLIGATOIRE : l''app sera bloquée tant qu''elle n''est pas installée.' }
            if ($announceBox.Checked) { 'L''annonce Firestore sera remplacée.' }
            if ($deleteOld.Checked) { 'Les anciennes releases seront supprimées de GitHub.' }
        ) -join "`n"
        $answer = [System.Windows.Forms.MessageBox]::Show($form,
            "Publier cette version sur GitHub ? Elle sera proposée à toutes les apps installées.`n`n$what",
            'Publier Track', 'YesNo', 'Question')
        if ($answer -ne 'Yes') { return }
    }
    $link.Visible = $false
    Show-Status '' $ink
    $log.Clear()
    Set-Busy $true
    try {
        $result = Invoke-Pipeline $script:ChosenApk $script:FromSource $notesBox.Text $mandatoryBox.Checked $send $deleteOld.Checked $announceBox.Checked $runTests.Checked
        if ($result.Url) {
            $link.Text = $result.Url
            $link.Visible = $true
            Show-Status "Track $($result.Info.Name) est publiée." $green
        } else {
            Show-Status "Test réussi : Track $($result.Info.Name) est prête dans dist\, rien n'a été publié." $green
        }
    } catch {
        Show-Error $_ 'Publication impossible'
    } finally {
        Set-Busy $false
        if ($send) { Update-Versions }
    }
})
$link.Add_LinkClicked({ Start-Process $link.Text })
$form.Add_Shown({
    $form.ActiveControl = $buildButton
    $layout.AutoScrollPosition = New-Object System.Drawing.Point(0, 0)
    Update-Versions
    $layout.AutoScrollPosition = New-Object System.Drawing.Point(0, 0)
    if ($env:TRACK_PUBLISHER_SNAPSHOT) {
        $image = New-Object System.Drawing.Bitmap($form.Width, $form.Height)
        $form.DrawToBitmap($image, (New-Object System.Drawing.Rectangle(0, 0, $form.Width, $form.Height)))
        $image.Save($env:TRACK_PUBLISHER_SNAPSHOT)
        $form.Close()
    }
})
[void]$form.ShowDialog()
