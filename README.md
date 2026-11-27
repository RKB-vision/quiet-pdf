# Quiet PDF

A standalone PDF reader for Android 6.0 and newer, built with the Android framework and no third-party runtime dependencies. It declares no permissions, including Internet or broad storage access. Android's file picker grants access only to the documents you choose. Android 15+ adds password entry and search/copy on pages that have embedded text. There is no OCR or PDF editing.

[Download the signed APK](https://github.com/RKB-vision/quiet-pdf/releases/latest/download/QuietPDF.apk) on your phone, open it, and follow Android’s install prompt. If prompted, temporarily allow your browser or file manager to install apps from this source. Then tap **Open a PDF** or **Try the sample PDF**. You can also select Quiet PDF from the Android file app’s Open with or Share menu. Printing and sharing use Android system services; printing is disabled for documents opened with a password.

Install the latest version over an older version to keep your library and settings. No cache or data reset is needed. GitHub APK installs may require Android’s per-source permission even though the APK is signed. Quiet PDF is not currently distributed through Google Play.

The app caches nearby pages in memory and remembers reading positions for PDFs opened through the Android file picker. Add frequently used PDFs to Favorites, jump with the page slider, switch to sepia or night mode, and optionally turn pages with vertical swipes or volume buttons. The reader menu also has document info and **Save a copy**. Bookmarks, favorites, reading positions, and settings stay on the device.

## Build

Use a JDK 17 or later, SDK platform 35, Build Tools 35.0.0, and standard `zip` and `shasum` commands. Set `ANDROID_HOME` or put the SDK in `.sdk`.

Use a private signing keystore with a key aliased `quietpdf`, and export `QUIETPDF_KEYSTORE` (its path) and `QUIETPDF_STOREPASS` (its password). Run `bash build.sh`. Don't share the keystore or password. Keep the same signing key to install future versions over this one.

The built-in sample can be regenerated with `python3 make-sample.py`.
