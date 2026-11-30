# Handwerker-App

Android-App für Handwerksbetriebe mit eigenem Server auf Unraid.

**Inhalt der App:** Kunden mit Ansprechpartner · Aufträge mit Status · Zeiterfassung mit Stoppuhr ·
Material & Lager · Fotodokumentation · Aufmaß · Termine · Benutzerverwaltung

**Sync:** Die App arbeitet offline. Beim Öffnen baut sie selbst einen WireGuard-Tunnel zum
Unraid-Server auf und gleicht alle Daten ab (danach alle 5 Minuten, und kurz nach jeder Änderung).
Der Tunnel gilt nur für diese App. Über das VPN ist **nur** der App-Server erreichbar, nicht das Heimnetz.

## Aufbau

| Ordner | Inhalt |
|---|---|
| `android/` | Android-App (Kotlin, Jetpack Compose, eingebautes WireGuard) |
| `server/` | Server (Python/FastAPI, SQLite, Fotos als Dateien) |
| `unraid/docker-compose.yml` | WireGuard (wg-easy) + Server für Unraid |

## Download

Neueste APK: https://github.com/chriis86/handwerker-app/releases/latest/download/Handwerker.apk

## Einrichtung auf Unraid

1. In Unraid unter **Apps** das Plugin **Compose Manager Plus** installieren (nicht die Beta).
   Falls nicht gefunden: **Plugins → Install Plugin** → `https://raw.githubusercontent.com/mstrhakr/compose_plugin/main/compose.manager.plg`
2. Im Compose-Bereich des Plugins einen neuen Stack `handwerker` anlegen.
3. Inhalt von `unraid/docker-compose.yml` einfügen und die drei Platzhalter ersetzen
   (`INIT_HOST` = MyFRITZ-Adresse, zwei Passwörter). **Compose Up**.
4. FritzBox: **Internet → Freigaben → Portfreigaben** → Unraid-Server → **UDP 51820** freigeben.
5. Im Browser `http://UNRAID-IP:51821` öffnen, mit `admin` anmelden, pro Handy einen **Client** anlegen.
6. App öffnen → **QR scannen** → QR-Code des Clients scannen → mit `chef` anmelden.
7. In der App unter **Mehr → Benutzer** die Mitarbeiter anlegen.

Daten liegen unter `/mnt/user/appdata/handwerker/` (wird vom Unraid-Backup mitgesichert).
