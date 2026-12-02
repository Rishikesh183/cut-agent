# Build and install CutAgent

The latest delivery is `dist/CutAgent-0.32.1.apk`, with faster preview seeking from the timeline and playback slider.
An API key is runtime configuration, not an Android build input.

## 1. Add keys privately

Create a Groq key in [Groq Console](https://console.groq.com/keys). A Gemini key
for optional backup comes from [Google AI Studio](https://aistudio.google.com/apikey).
Use eligible free accounts/models; provider account quotas and billing still apply.

The ignored file `caption-api.local.env` is prepared in the project root:

```dotenv
GROQ_API_KEY=your_groq_key
GEMINI_API_KEY=your_optional_gemini_key
GEMINI_MODEL=gemini-3.1-flash-lite
```

Edit it locally and leave an unused Gemini key blank. If missing, copy
`caption-api.local.env.example` first. This is for developer verification only;
Gradle and the APK never read/copy these values. After installing the new APK,
enter keys in Home → gear → Caption settings to store them encrypted on the phone.

## 2. Check credentials without uploading audio

In PowerShell (or Android Studio's PowerShell terminal):

```powershell
Set-Location 'C:\Users\RishiPreetham\Downloads\cut-agent'
python .\tools\check_caption_keys.py
```

This checks Groq authentication/model access and the optional Gemini key/model.
It prints no keys or provider response bodies, uploads no audio and runs no
inference. It does not prove remaining free quota or Telugu caption accuracy.
To validate local syntax without a network request:

```powershell
python .\tools\check_caption_keys.py --check-config-only
```

## 3. Generate an APK

After key setup, run tests, debug/release lint and build one optimized release APK:

```powershell
.\build-android.ps1
```

The script uses Android Studio's installed JBR and SDK configuration. Initial
dependency downloads need internet. Output is `dist/CutAgent-0.32.1.apk` (version
read from `app/build.gradle.kts`). The script verifies its SHA-256 against the build
output, then removes older delivery APKs. Failed checks/build/copy leave the previous
delivery intact. The default does not build a debug APK. Gradle still creates its
normal internal build outputs.

If checks already passed and only packaging is needed:

```powershell
.\build-android.ps1 -Tasks assembleRelease
```

Source checks without generating an APK:

```powershell
.\build-android.ps1 -Tasks testDebugUnitTest,lintDebug,lintRelease
```

Release builds currently use the existing development signing key so they can
update the installed prototype. Preserve that key. Public store distribution needs
a managed release-signing setup, separate from API credentials.

## 4. Install and configure

Copy the APK from `dist` to your Android 10+ phone and open it in Files. Allow
installation from that Files app if Android asks. Update without uninstalling to
retain local projects. Open Home → gear → Caption settings, enter Groq/Gemini keys,
choose Auto or Groq and save.

Auto chooses Groq, otherwise a configured hosted Whisper server, otherwise Gemini.
It never chooses paid OpenAI automatically. Only enabled/configured Gemini is used
as runtime backup. No local speech model is installed.

Open an edit → Captions → choose speech source → Generate English captions. Review,
choose a style and add the batch to Text. Test a short Telugu/mixed-language clip,
including timing, editing, Undo, reopening and export.
