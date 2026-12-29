# realme Buds T200x — App Control

Personal Android client for **realme Buds T200x** (model `065852`). Local Bluetooth SPP only — no cloud / realme Link account.

**Developer:** [AnishKMBtech](https://github.com/AnishKMBtech)  
**Package:** `com.headphones.t200x`  
**version:** 1.0.2  
**Release APK:** [`release/BudsT200x-release.apk`](release/BudsT200x-release.apk)

Based on the T200 personal client, retargeted with T200x product config / RUS from realme Link and a T200x hero render. Link does **not** ship a GLB in the APK — 3D is CDN-loaded at runtime — so the app uses a static product hero like the T200 build.

---

## Tech stack

| Layer | Choice |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose + Material 3, Manrope |
| Min / target SDK | 26 / 35 |
| Build | AGP 8.7.3, Gradle 8.11.1, JDK 17 |
| Transport | Classic Bluetooth SPP + Oppo/realme TL framing |

---

## Assets from Link APK

Under `app/src/main/assets/t200/`:

- `realme Buds T200x.json` — RUS / view config (`modelId` **065852**)
- `t200_product_config.json` — product list (T200x primary)
- `t200_device_rus_map.json` — device → RUS map
- `t200x_rus_blob.bin` — headsetRusConfig blob for T200x

Launcher icon: retained from the T200 app. In-app hero: interactive Filament 3D mesh (`assets/models/t200x_buds.glb`) — Link keeps official GLBs on CDN, not in the APK.

---

## Build

```bash
# set local.properties sdk.dir=...
gradlew.bat :app:assembleRelease
```

Install:

```bash
adb install -r release/BudsT200x-release.apk
adb shell am start -n com.headphones.t200x/com.headphones.app.ui.MainActivity
```

Force-stop **realme Link** if SPP connect fails.


