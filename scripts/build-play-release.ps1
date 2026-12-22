# Interactive helper to create the Google Play upload keystore (once) and build a signed release AAB.
# Keeps all secrets strictly local (ketten-upload.jks and keystore.properties are gitignored).
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Get-JavaMajorVersion {
    param([string]$JavaExe)
    if (-not (Test-Path $JavaExe)) { return 0 }
    $verOut = & cmd /c "`"$JavaExe`" -version 2>&1"
    $firstLine = ($verOut | Select-Object -First 1) -as [string]
    if ($firstLine -match '"(\d+)(?:\.(\d+))?') {
        $major = [int]$Matches[1]
        if ($major -eq 1 -and $Matches[2]) { return [int]$Matches[2] }
        return $major
    }
    return 0
}

function Find-GradleJavaHome {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    $candidates += @(
        "C:\Program Files\Android\Android Studio\jbr"
        "$env:LOCALAPPDATA\Programs\Android Studio\jbr"
    )
    foreach ($root in @("C:\Program Files\Microsoft", "C:\Program Files\Eclipse Adoptium", "C:\Program Files\Java")) {
        if (Test-Path $root) {
            $candidates += (Get-ChildItem -Path $root -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | ForEach-Object { $_.FullName })
        }
    }

    foreach ($dir in ($candidates | Where-Object { $_ } | Select-Object -Unique)) {
        $javaExe = Join-Path $dir "bin\java.exe"
        if ((Get-JavaMajorVersion $javaExe) -ge 17) {
            return $dir
        }
    }
    throw "No JDK 17+ found for Gradle (AGP 9 requires JDK 17+). Install Android Studio or set JAVA_HOME to a JDK 17+."
}

function Escape-JavaProperty {
    param([string]$Value)
    $escaped = $Value.Replace('\', '\\').Replace(':', '\:').Replace('=', '\=').Replace('#', '\#').Replace('!', '\!')
    if ($escaped.StartsWith(' ')) {
        $escaped = '\' + $escaped
    }
    return $escaped
}

$repoRoot = Split-Path -Parent $PSScriptRoot
$prevJavaHome = $env:JAVA_HOME
Push-Location $repoRoot
try {
    $keystoreFile = Join-Path $repoRoot "ketten-upload.jks"
    $propsFile = Join-Path $repoRoot "keystore.properties"

    $gradleJavaHome = Find-GradleJavaHome
    $env:JAVA_HOME = $gradleJavaHome
    Write-Host "==> Using JDK for Gradle & signing: $gradleJavaHome" -ForegroundColor Cyan

    $keytool = Join-Path $gradleJavaHome "bin\keytool.exe"
    if (-not (Test-Path $keytool)) {
        $keytool = (Get-Command keytool -ErrorAction SilentlyContinue).Source
    }
    if (-not $keytool -or -not (Test-Path $keytool)) {
        $jdkKeytool = "C:\Program Files\Microsoft\jdk-11.0.27.6-hotspot\bin\keytool.exe"
        if (Test-Path $jdkKeytool) { $keytool = $jdkKeytool }
    }
    if (-not $keytool) {
        throw "keytool.exe not found in JDK or PATH."
    }

    $jarsigner = Join-Path (Split-Path -Parent $keytool) "jarsigner.exe"

    if (-not (Test-Path $keystoreFile)) {
        Write-Host "==> Generating new Google Play upload keystore: ketten-upload.jks" -ForegroundColor Green
        Write-Host "    Keep this file and your chosen password backed up safely outside git!" -ForegroundColor Yellow

        $secPass = Read-Host -AsSecureString "Choose keystore & key password (min 6 chars)"
        $secPass2 = Read-Host -AsSecureString "Confirm password"
        $pass1 = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secPass))
        $pass2 = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secPass2))
        if ($pass1 -ne $pass2 -or $pass1.Length -lt 6) {
            throw "Passwords did not match or were shorter than 6 characters."
        }

        & $keytool -genkeypair -v `
            -keystore $keystoreFile `
            -keyalg RSA -keysize 2048 -validity 10000 `
            -alias "ketten-upload" `
            -storepass $pass1 -keypass $pass1 `
            -dname "CN=Ketten, O=Ketten, C=NL"
        if ($LASTEXITCODE -ne 0) { throw "keytool failed with exit code $LASTEXITCODE" }

        $escapedPass = Escape-JavaProperty $pass1
        @(
            "storeFile=ketten-upload.jks"
            "storePassword=$escapedPass"
            "keyAlias=ketten-upload"
            "keyPassword=$escapedPass"
        ) | Set-Content -Path $propsFile -Encoding ASCII
        Write-Host "==> Wrote keystore.properties (ignored by git)." -ForegroundColor Green
    } elseif (-not (Test-Path $propsFile)) {
        throw "ketten-upload.jks exists, but keystore.properties is missing. Copy keystore.properties.example to keystore.properties and fill in your credentials."
    } else {
        Write-Host "==> Using existing ketten-upload.jks and keystore.properties." -ForegroundColor Cyan
    }

    Write-Host "==> Running unit tests, release lint, and building signed AAB..." -ForegroundColor Green
    & .\gradlew :core:test :android:lintVitalRelease :android:bundleRelease
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }

    $aabPath = Join-Path $repoRoot "android\build\outputs\bundle\release\android-release.aab"
    if (-not (Test-Path $aabPath)) {
        throw "Expected AAB not found at $aabPath"
    }

    if (Test-Path $jarsigner) {
        Write-Host "==> Verifying AAB signature with jarsigner..." -ForegroundColor Green
        & $jarsigner -verify $aabPath
        if ($LASTEXITCODE -ne 0) { throw "AAB signature verification failed!" }
    }

    $sizeMb = [Math]::Round((Get-Item $aabPath).Length / 1MB, 2)
    Write-Host ""
    Write-Host "READY FOR GOOGLE PLAY!" -ForegroundColor Green
    Write-Host "Signed AAB: $aabPath ($sizeMb MB)" -ForegroundColor Cyan
} finally {
    $env:JAVA_HOME = $prevJavaHome
    Pop-Location
}
