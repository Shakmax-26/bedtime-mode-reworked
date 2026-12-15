# Releasing Bedtime RW+

New versions are built and published by GitHub Actions ("Release" workflow). The APK is signed
with **your own key**, stored in the repository's secrets. Phones only accept an update that is
signed with the **same key** as the installed app, so:

> **Create the key once, back it up, and use it for every release.** If the key is lost or
> changed, the in-app update fails, and everyone has to uninstall the app (losing its settings)
> and install the new version by hand.

The workflow checks this itself: it stops without publishing if the APK isn't signed with the
certificate saved in the repository variable `SIGNING_CERT_SHA256`.

## One-time setup

All commands are for Windows PowerShell. `keytool` comes with Java 17
(installed at `C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot\bin\keytool.exe`; if your
version number differs, adjust the path, or open "Microsoft OpenJDK" in the Start menu search).

### 1. Create the signing key

Pick a password first: at least 12 letters and digits (avoid spaces and `\`). Save it in your
password manager now. Then run:

```powershell
& "C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot\bin\keytool.exe" -genkeypair -v -keystore "$HOME\bedtime-rwplus-release.jks" -alias bedtimerwplus -keyalg RSA -keysize 4096 -validity 36500
```

It asks:
- **Enter keystore password** / **Re-enter new password**: type your password (nothing shows while
  you type; that's normal).
- **First and last name**, **organizational unit**, …: you can type your name or just press Enter
  for each. These end up in the certificate, which anyone can read from the APK.
- **Is CN=… correct?**: type `yes`.

This creates `bedtime-rwplus-release.jks` in your user folder (`C:\Users\<you>`). Keep it outside
the project folder. (The project's `.gitignore` also refuses `*.jks` files, as a safety net.)

The key's password and the keystore's password are the same (Java's default keystore type uses one
password for both).

### 2. Back it up

Copy `bedtime-rwplus-release.jks` somewhere safe that isn't this computer (for example as an
attachment in your password manager, or on a USB stick in a drawer), together with the password
and the alias `bedtimerwplus`.

### 3. Read the key's fingerprint

```powershell
& "C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot\bin\keytool.exe" -list -v -keystore "$HOME\bedtime-rwplus-release.jks" -alias bedtimerwplus
```

Type the password. In the output, find the line that starts with `SHA256:` under
"Certificate fingerprints" and copy the long value after it (pairs like `AB:12:…`). This is not
secret: it's the public fingerprint of your certificate.

### 4. Copy the key as text

GitHub secrets hold text, so the key file is turned into text (base64) and copied to the
clipboard:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\bedtime-rwplus-release.jks")) | Set-Clipboard
```

### 5. Add the secrets and the variable on GitHub

Open https://github.com/Shakmax-26/bedtime-mode-reworked/settings/secrets/actions
(repository → **Settings** → **Secrets and variables** → **Actions**).

On the **Secrets** tab, click **New repository secret** four times:

| Name | Value |
| --- | --- |
| `KEYSTORE_BASE64` | paste the clipboard from step 4 |
| `KEYSTORE_PASSWORD` | your password |
| `KEY_ALIAS` | `bedtimerwplus` |
| `KEY_PASSWORD` | your password again (same one) |

Then on the **Variables** tab, click **New repository variable**:

| Name | Value |
| --- | --- |
| `SIGNING_CERT_SHA256` | the fingerprint from step 3 |

Secrets can't be read back by anyone (not even you), only used by the workflow. If you ever need
to set them again, use the same key file and password.

## Publishing a version

1. In `app/build.gradle.kts`, raise `versionCode` by 1 and set `versionName` (for example
   `1.5.1`).
2. Add a `## 1.5.1` section at the top of `CHANGELOG.md`: it becomes the release notes shown in the
   app's update pop-up.
3. Get that change onto `main` (merge the pull request).
4. On GitHub: **Actions** → **Release** → **Run workflow** → branch `main` → **Run workflow**.

After a few minutes the release `v1.5.1` appears under **Releases** with
`BedtimeRWPlus-1.5.1.apk`. Installed copies of Bedtime RW+ find it within 12 hours (or right away
with Settings → About → Check for updates).

The workflow refuses to run if the version already exists, if the changelog section is missing,
or if any secret is missing or the APK's certificate doesn't match `SIGNING_CERT_SHA256`.

## Every push

The "CI" workflow runs the unit tests and builds a debug APK on every push and pull request. The
debug APK ("Bedtime RW+ Debug", a separate app with its own settings) can be downloaded from the
run's page under **Artifacts**. It's signed with a throwaway key, so it can't update a release
install and the other way round.
