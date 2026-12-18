# Ledenlijst (Android)

Kolommen: Voornaam, Naam, GSM, Telefoon, Email, Geboortedatum, Adres, Postcode, Gemeente, Vrijwilliger (ja/nee).

## APK maken
1. Installeer Android Studio (https://developer.android.com/studio).
2. File > Open > kies de map "Ledenlijst". Wacht tot "Gradle sync" klaar is.
3. Test: sluit je telefoon aan (USB-foutopsporing aan) en klik op de groene Run-knop.
4. APK maken: Build > Build Bundle(s) / APK(s) > Build APK(s).
   Je vindt hem in app/build/outputs/apk/debug/app-debug.apk. Die kun je op je telefoon installeren.

## Gebruik
- + : nieuw lid
- Tik op een lid: details; tik op GSM/telefoon om te bellen, op e-mail om te mailen
- Potlood: bewerken, prullenbak: verwijderen
- Zoeken en filteren op vrijwilliger bovenaan
- Download-icoon rechtsboven: exporteren naar CSV (opent in Excel, ; als scheidingsteken)
- Upload-icoon rechtsboven: importeren uit CSV
  - Eerste rij = kolomkoppen: Voornaam, Naam, GSM, Telefoon, Email, Geboortedatum, Adres, Postcode, Gemeente, Vrijwilliger
  - Scheidingsteken ; , of tab wordt automatisch herkend, ook Excel-bestanden (UTF-8 of ANSI)
  - Datums: 31/12/1990, 31-12-1990, 31.12.1990 of 1990-12-31. Vrijwilliger: ja/nee
  - Leden die al bestaan (zelfde voornaam, naam en geboortedatum) worden overgeslagen
- Gegevens staan lokaal op de telefoon (Room/SQLite database)

## APK bouwen zonder Android Studio (via GitHub)
1. Maak een gratis account op github.com en kies "New repository" (naam: ledenlijst, private is prima).
2. Kies "uploading an existing file" en sleep ALLE bestanden en mappen uit deze map erin (ook de map .github). Klik "Commit changes".
3. Open het tabblad "Actions". Het bouwen start vanzelf (duurt ca. 5 minuten). Start je het niet automatisch: kies "APK bouwen" > "Run workflow".
4. Klik op de afgeronde run, onderaan bij "Artifacts" staat "Ledenlijst-APK". Download, pak uit en zet app-debug.apk op je telefoon.
5. Open het bestand op je telefoon en sta "installeren uit onbekende bronnen" toe als Android daarom vraagt.

## Sorteren
Onder de zoekbalk staat een rij met kolomnamen (Voornaam, Naam, GSM, Telefoon, E-mail, Geboortedatum, Adres, Postcode, Gemeente, Vrijwilliger).
Tik op een kolom om erop te sorteren; tik nogmaals om de volgorde om te draaien (pijltje omhoog/omlaag). Lege waarden staan altijd onderaan.

## Excel-bestand in Google Drive synchroniseren
- Wolk-icoon rechtsboven > "Excel-bestand uit Drive koppelen" (bestaand .xlsx) of "Nieuw Excel-bestand in Drive maken".
- Het Excel-bestand is de hoofdlijst: wijzigingen in de app worden meteen naar het bestand geschreven;
  de app leest het bestand bij het opstarten, via het sync-icoon en vóór elke wijziging als het bestand nieuwer is.
- Kolommen: Voornaam, Naam, GSM, Telefoon, Email, Geboortedatum, Adres, Postcode, Gemeente, Vrijwilliger (Ja/Nee) en ID.
  De kolom ID is voor de app; laat hem staan. Nieuwe rijen die je in Excel toevoegt, mogen zonder ID.
- Het bestand moet een echt .xlsx-bestand zijn (geen Google Sheets-document).

## Google Sheet koppelen (vervangt de Excel-koppeling)
De app is gekoppeld aan een Google Sheet in Google Drive via een Apps Script (zie Code.gs).
1. Open je lijst als Google Sheet (een .xlsx in Drive: rechtsklik > Openen met > Google Spreadsheets > Bestand > Opslaan als Google Spreadsheets).
2. In de Sheet: Extensies > Apps Script. Plak de inhoud van Code.gs en kies een wachtwoord op de eerste regel.
3. Implementeren > Nieuwe implementatie > Type: Web-app > Uitvoeren als: Ik > Wie heeft toegang: Iedereen > Implementeren. Geef toestemming en kopieer de web-app-URL.
4. In de app: wolk-icoon > Google Sheet koppelen > plak URL en wachtwoord.
Elke wijziging in de app gaat meteen naar de Sheet; de app leest de Sheet bij het opstarten, via het sync-icoon en vóór elke wijziging.
