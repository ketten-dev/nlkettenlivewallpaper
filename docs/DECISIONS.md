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
