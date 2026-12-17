# Beslissingen

Beslissingen in dit bestand gaan voor `docs/KETTEN_SDD.md`.

## Eigenaar (17-12-2026)

- **applicationId:** `nl.ketten.livewallpaper`. De app bestaat al in de Play Console; deze versie is daar een update van.
- **Versie:** `versionCode` begint bij 10 en `versionName` bij 2.0.0 (vorige versie: 9 / 1.7.0).
- **Signing:** de upload-sleutel van de vorige versie (alias `ketten-upload`), via `keystore.properties` (niet in git).
- **Distributie:** Google Play, persoonlijk ontwikkelaarsaccount.
- **Talen:** Engels (standaard) en Nederlands.
- **Weer:** MET Norway, standaard live na toestemming (SDD §3.4); weigeren geeft handmatig weer.
- **Website:** alleen in het blok "Over KETTEN" van het instellingenscherm (SDD §3.5), niet in de wallpaper.
- **Git:** de agent werkt op `rewrite-libgdx`. De vorige versie staat op tag `v1.7.0` (en op `main` tot de merge).
- **Store-teksten en privacyverklaring:** `docs/play-store/STORE_LISTING.md` en `docs/PRIVACY_POLICY.md`, beheerd door de eigenaar.

## Agent

(afwijkingen van het SDD en eigen keuzes, met reden)

**Fase 1 (17-12-2026)**
- **Assets in `assets/` in de projectroot**, niet in `android/assets/`: zo staat het in het gdx-liftoff-skelet, en Android en desktop delen die map (`android/build.gradle` → `assets.setSrcDirs(['../assets'])`).
- **Zichtbaarheid via de engines:** LibGDX roept `ApplicationListener.pause()` niet aan als een wallpaper onzichtbaar wordt. Daarom meldt elke engine (`KettenLiveWallpaperService.KettenEngine`) zijn eigen zichtbaarheid, en `AndroidPlatformBridge` meldt de receivers voor batterij en tijd af zodra geen enkele engine meer zichtbaar is.
- **Datum zonder voorloopnul:** `1 MEI 2026`, niet `01 MEI 2026`. Het SDD geeft alleen een tweecijferig voorbeeld.
- **Logregels (tag `KETTEN`) voor REQ-16:** bij zichtbaar worden staat in de log hoeveel frames er gerenderd zijn terwijl de wallpaper onzichtbaar was (moet 0 zijn), en bij elke minuut-tick hoeveel frames er sinds de vorige tick waren.
- **Desktop `--screenshot <bestand.png>`:** rendert één beeld en sluit af. Voorloper van `--export` (§11).
- **Android-build gecontroleerd (17-12-2026):** `android:assembleDebug` en `android:lintDebug` slagen zonder fouten of waarschuwingen. De samengevoegde manifest bevat ook `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (een interne signature-permissie), `androidx.startup.InitializationProvider` en `ProfileInstallReceiver`. Die komen van AndroidX-bibliotheken die LibGDX meeneemt. Het zijn geen permissies die de gebruiker ziet of die in de Data safety thuishoren.
- **D8-waarschuwing** "Unexpected error during rewriting of Kotlin metadata" bij `kotlin-stdlib` 2.5.0: alleen een waarschuwing, de build slaagt. Hij komt doordat Kotlin nieuwer is dan de D8 in AGP. Controleer in fase 11 of de R8-release er last van heeft (REQ-27).
