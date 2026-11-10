# From these files to an APK on your phone

## One time: a GitHub account and an empty repository
1. github.com, Sign up (free), verify your email.
2. Click + (top right), New repository. Name: `ultracast-android`. Choose **Private**. Do not tick any boxes. Create repository.

## Put the project in the repository
This project has more than 100 files, so drag-and-drop on the website will refuse it. Use Git instead:
1. Install **Git for Windows** from git-scm.com (accept the defaults).
2. Unzip `ultracast-android.zip`. Open the unzipped `ultracast-android` folder, click the address bar, type `cmd`, press Enter.
3. Type these, one at a time, pressing Enter after each (replace YOURNAME with your GitHub user name):
   - `git remote add origin https://github.com/YOURNAME/ultracast-android.git`
   - `git branch -M main`
   - `git push -u origin main`
4. A browser window asks you to sign in to GitHub. Do it. When it finishes, refresh the repository page: the files are there.

(If `git remote add` says "remote origin already exists", skip to the `git push` line.)

## Build
1. Repository page, **Actions** tab. If it asks to enable workflows, click the green button.
2. Open "Build APK" and click the newest run. Wait 5 to 10 minutes. Green tick = success; red cross = failed.
3. Success: scroll down to **Artifacts**, download **UltraCast-apk**, unzip it: `app-debug.apk`.
4. Failure: click the red step, copy the last 40 lines of red text, and send them to Claude.

## Install on the phone
1. Copy `app-debug.apk` to the phone (USB cable, or send it to yourself by WhatsApp or email).
2. Tap it. When Android says it blocks unknown apps, press Settings, allow it for that app once, go back, press Install.
3. Open UltraCast. On the laptop open UltraCast too, go to Devices, press Add new device, then tap the laptop on the phone and compare the numbers.
