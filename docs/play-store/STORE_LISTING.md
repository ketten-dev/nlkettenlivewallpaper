# Google Play Store Listing & Release Checklist — Ketten Live Wallpaper

All ready-to-paste texts, graphic specs, and questionnaire answers for Google Play Console.

---

## 0. Play Developer Profile ("Play-ontwikkelaarsprofiel")

| Play Console Field | File / Value | Specs |
|---|---|---|
| **Developer icon (`Ontwikkelaarsicoon`)** | `app-icon-512.png` | `512 × 512` px PNG (80 KB, max 1 MB) |
| **Header image (`Afbeelding voor kop`)** | `developer-header-4096x2304.jpg` | `4096 × 2304` px JPEG (876 KB, max 1 MB) |
| **Website** | `https://ketten.nl` | — |

### Promotional text — English (`en-US` / default, max 140 chars — 121 chars)
```text
Ketten — Organic Hardware. Blending electronics, living plants, and minimalist AMOLED software with zero ads or tracking.
```

### Promotietekst — Nederlands (`nl-NL`, max 140 tekens — 130 tekens)
```text
Ketten — Organic Hardware. Wij combineren elektronica, planten en minimalistische AMOLED-software zonder advertenties of tracking.
```

---

## 1. App Store Listing Graphics Assets (in `docs/play-store/`)

| Play Console Field | File | Specs |
|---|---|---|
| **App icon** | `app-icon-512.png` | `512 × 512` px PNG (max 1 MB) |
| **Feature graphic** | `feature-graphic-1024x500.png` | `1024 × 500` px PNG (max 15 MB) |
| **Phone screenshots** *(min. 2, recommended 4)* | Capture directly on your Android phone (`Power + Vol Down`) | 9:16 / 9:20 portrait PNG/JPEG, min 320 px, max 3840 px |

### Recommended Phone Screenshots (pick 4–6)
1. **Climbing Vines (Evening / Dusk 660nm):** full canopy + glowing lights + PCB.
2. **Banana Plant (Full size):** twin half banana trees framing the 3D `KETTEN` logo.
3. **Bamboo / Fern / Biolum Fungi:** showcase the additional botanical styles (e.g. unfurling fern fiddleheads or glowing bioluminescent mushrooms).
4. **PCB Substrate Detail (20–24 components):** close look at ICs, inductors, glowing SMD LEDs, capacitors, resistors & copper-to-root grafts.
5. **Live Settings Panel open:** showing Plant selector (5 styles), Component count slider, Light count slider, Speed, and 24h Time simulation.

---

## 2. Store Listing — English (Default: `en-US` / `en-GB`)

### App name *(max 30 chars)*
```text
Ketten Live Wallpaper
```

### Short description *(max 80 chars — 73 chars)*
```text
3D ASCII live wallpaper on AMOLED black: living flora, PCB & grow lights.
```

### Full description *(max 4000 chars)*
```text
Ketten Live Wallpaper — Organic Hardware brings a living 3D ASCII ecosystem to your Android home screen, engineered for pure AMOLED black displays.

Watch organic flora sprout directly out of a precision-routed circuit board. Throughout the 24-hour day, plants grow smoothly from calm morning shoots into a lush evening canopy, illuminated by spectral grow lights and travelling energy pulses from the USB-C root nexus.

Key Features
• Five Plant Styles: Switch live between Climbing Vines with 3D cylindrical bark trunks, twin Half Banana Plants with broad tropical fronds, segmented Bamboo stalks, unfurling Fern fiddleheads, and glowing Bioluminescent Fungi — all framing the center logo cleanly.
• Interactive Vector PCB Substrate: The lower quarter is a crisp, wind-stable circuit board with 45-degree routed copper traces, plated vias, and up to 24 configurable electrotechnical components (SOIC & QFN ICs, shielded power inductors, glowing SMD LEDs, electrolytic & MLCC capacitors, resistors, Schottky diodes, SOT-23 transistors, crystal oscillator, tactile switch, trimmer pot, pin header, and test points).
• 3D Volumetric KETTEN Logo: Sub-pixel smooth extruded ASCII logo reacting to phone tilt (gyroscope/gravity sensor), home screen swipe, and touch ripples.
• 24-Hour Spectral Recipe & Daily Growth Cycle: Colors shift seamlessly between Dawn (480nm), Day (Full-Spec), Dusk (660nm), and Night (Biolum) — or pick a fixed spectrum and scrub the 24-hour time simulator.
• Battery & Charging Visualization: Plugging in your charger sends bioluminescent energy pulses from the USB-C nexus across the copper rails and up into the foliage.
• AMOLED & Battery Friendly: Pure #000000 background, vsync-aligned adaptive frame pacing (15–30 FPS), OLED burn-in pixel shift, and automatic pause when hidden or screen off.
• 100% Private & Offline: Zero internet permissions, zero ads, zero tracking, zero data collection.
```

### Release notes (`v1.7.0`)
```text
• 4 new plant styles: Banana Plant (twin half trees), Bamboo, unfurling Fern fiddleheads, and Biolum Fungi
• 24 configurable PCB components (ICs, inductors, glowing SMD LEDs, capacitors, resistors & more) with a live slider
• Automatic English & Dutch localization following your system language
• Expanded compatibility to Android 8.0+
```

---

## 3. Store Listing — Nederlands (`nl-NL`)

### App-naam *(max 30 tekens)*
```text
Ketten Live Wallpaper
```

### Korte beschrijving *(max 80 tekens — 72 tekens)*
```text
3D ASCII live wallpaper op AMOLED-zwart: groeiende flora, PCB & lampjes.
```

### Volledige beschrijving *(max 4000 tekens)*
```text
Ketten Live Wallpaper — Organic Hardware brengt een levend 3D ASCII-ecosysteem naar je Android-startscherm, speciaal ontworpen voor diep AMOLED-zwart.

Zie organische planten rechtstreeks uit een strak geroute printplaat groeien. Gedurende de 24-uurs cyclus ontwikkelt de begroeiing zich vloeiend van rustige ochtendscheuten tot een volle avondkruin, verlicht door spectrale groeilichtjes en energiepulsen vanuit de USB-C-nexus onderaan.

Belangrijkste functies
• Vijf plantstijlen: Wissel direct tussen klassieke Klimranken met 3D-cilindrische stammen, aan beide zijden een halve Bananenplant met brede bladeren, gesegmenteerde Bamboe, uitrollende Varens en bioluminescente Paddenstoelen — allemaal netjes rond het logo gegroeid.
• Interactief Vector-PCB-substraat: Het onderste kwart is een strakke printplaat met 45°-koperbanen, geboorde via's en tot 24 instelbare elektrotechnische componenten via een slider (SOIC- & QFN-IC's, spoelen, oplichtende SMD-LED's, elco's, MLCC-condensatoren, weerstanden, Schottky-diodes, SOT-23 transistors, kristal, drukknop, trimmer, pinheader en testpoints).
• 3D Volumetrisch KETTEN-logo: Vloeiend op sub-pixelniveau meebewegend op gyroscoop, homescreen-swipe en aanraking.
• 24-uurs Spectral Recipe & Groeidynamiek: Automatische kleurverschuiving tussen Ochtend (480nm), Dag (Full-Spec), Avond (660nm) en Nacht (Biolum), of kies handmatig een spectrum en test elk tijdstip met de tijd-simulatieslider.
• Oplaad- & Batterijvisualisatie: Aan de lader stromen bioluminescente energiepulsen over de koperbanen omhoog de planten in.
• AMOLED- & Batterijvriendelijk: Puur #000000 zwart, adaptieve vsync-framerate (15–30 FPS), anti-inbrand pixel-shift en automatisch pauzeren bij uitgeschakeld scherm.
• 100% Privé & Offline: Geen internettoegang, geen advertenties, geen trackers en geen dataverzameling.
```

### Release notes (`v1.7.0`)
```text
• 4 nieuwe plantstijlen: Bananenplant (halve bomen), Bamboe, uitrollende Varen en Paddenstoelen (Biolum Fungi)
• Tot 24 elektrotechnische PCB-componenten (IC's, spoelen, oplichtende SMD-LED's, condensatoren, weerstanden e.a.) met live slider
• Automatische Engels/Nederlands ondersteuning op basis van systeemtaal
• Ondersteuning uitgebreid naar Android 8.0+
```

---

## 4. Play Console Questionnaire Cheat Sheet

| Section | Recommended Setting |
|---|---|
| **App or game** | App |
| **Free or paid** | Free |
| **Category** | Personalization (`Personalisatie`) |
| **Tags** | Live wallpaper, AMOLED, Minimalist, Nature / Plants, Sci-Fi / Tech |
| **Privacy policy URL** | `https://github.com/ketten-dev/nlkettenlivewallpaper/blob/main/docs/PRIVACY_POLICY.md` *(after merging PR #3, or host on `ketten.nl`)* |
| **App access** | All functionality is available without special access (no login required) |
| **Ads** | No, my app does not contain ads |
| **Content rating (IARC)** | No violence, no user interaction, no location sharing, no purchases → **PEGI 3 / Everyone** |
| **Target audience** | `13–15`, `16–17`, `18 and over` *(selecting 13+ avoids Google's extra Families Policy review unless you specifically target young children)* |
| **News app / COVID-19 / Financial / Health / Government** | No to all |
| **Data safety** | **Does your app collect or share any of the required user data types?** → **No** |
| **Advertising ID** | No |

---

## 5. Create Upload Keystore & Build Signed `.aab`

The fastest way is the interactive helper script (generates `ketten-upload.jks` & `keystore.properties` once outside git, runs tests + lint, builds `app-release.aab`, and verifies the signature with `jarsigner`):

```powershell
.\scripts\build-play-release.ps1
```

Or run the commands manually from `C:\Users\Rien\Documents\Ketten\LiveWallpaper` (keep `ketten-upload.jks` and `keystore.properties` backed up safely **outside git**):

```powershell
# 1. Generate your upload keystore (choose a strong password when prompted)
& "C:\Program Files\Microsoft\jdk-11.0.27.6-hotspot\bin\keytool.exe" -genkey -v `
  -keystore ketten-upload.jks `
  -keyalg RSA -keysize 2048 -validity 10000 `
  -alias ketten-upload

# 2. Copy the template and fill in your chosen password
Copy-Item keystore.properties.example keystore.properties
notepad keystore.properties

# 3. Build the signed Android App Bundle for Google Play
.\gradlew :app:bundleRelease
```

Your uploadable bundle will be created at:
`app\build\outputs\bundle\release\app-release.aab`

---

## 6. Step-by-Step Google Play Go-Live Runbook (once ID verification completes)

1. **Create App (`App maken`):**
   - App name: `Ketten Live Wallpaper`
   - Default language: `English (United States)` *(or `en-GB`)*
   - App or game: `App` · Free or paid: `Free`
   - Confirm Developer Program Policies & US export laws → **Create app**.
2. **Complete Dashboard "Set up your app" tasks (`Je app instellen`):**
   - **Privacy policy:** `https://github.com/ketten-dev/nlkettenlivewallpaper/blob/main/docs/PRIVACY_POLICY.md`
   - **App access, Ads, Content rating, Target audience, Data safety:** use Section 4 above.
   - **Store settings (`Winkelinstellingen`):** Category `Personalization`, email `info@ketten.nl`, website `https://ketten.nl`.
3. **Main store listing (`Hoofd-winkelvermelding`):**
   - Paste English texts from Section 2.
   - Click **Manage translations → Add Dutch (`nl-NL`)** and paste Dutch texts from Section 3.
   - Upload `docs/play-store/app-icon-512.png`, `docs/play-store/feature-graphic-1024x500.png`, and your 2–4 phone screenshots.
4. **Upload signed bundle (`Interne test` → `Productie`):**
   - Go to **Testing → Internal testing → Create new release**.
   - Accept **Play App Signing** (recommended by Google).
   - Upload `app\build\outputs\bundle\release\app-release.aab`, paste the `v1.7.0` release notes, and roll out to internal testing to verify installation via Play Store.
   - **Personal account note:** If your account is a *personal* developer account (not an organization account with D-U-N-S), run a **Closed test** with at least 12 opted-in testers for 14 days before applying for Production access.
   - **Organization account:** Promote directly from Internal testing to **Production** and submit for review.
