"""
Handwerker-Server
=================
Kleiner Sync-Server für die Handwerker-App.

- Speichert alle Daten in einer SQLite-Datenbank unter /data
- Fotos liegen als Dateien unter /data/files
- Login mit Benutzername + Passwort, danach Token
- Alle Nutzer haben die gleichen Rechte
- Sync: Die App schickt ihre Änderungen und bekommt alles Neue zurück
  (letzte Änderung gewinnt, gemessen an updatedAt)
"""

import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import threading
import time
import uuid
from pathlib import Path
from typing import List, Optional

from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.responses import FileResponse, HTMLResponse
from pydantic import BaseModel, Field

VERSION = "1.1.0"
DATA_DIR = Path(os.environ.get("DATA_DIR", "/data"))
FILES_DIR = DATA_DIR / "files"
DB_PATH = DATA_DIR / "handwerker.db"
MAX_FILE_BYTES = 25 * 1024 * 1024
PULL_LIMIT = 2000

# Datentypen, die die App synchronisieren darf
ALLOWED_TYPES = {
    "customer",     # Kunden + Ansprechpartner
    "job",          # Aufträge / Projekte
    "time",         # Zeiteinträge
    "item",         # Material-Artikel (Lager)
    "stock",        # Lagerbewegung (Zugang / Entnahme / Verbrauch auf Auftrag)
    "photo",        # Foto-Metadaten (Bild selbst über /api/files)
    "measure",      # Aufmaß-Position
    "appointment",  # Termin
    "message",      # Chat-Nachricht
}

DATA_DIR.mkdir(parents=True, exist_ok=True)
FILES_DIR.mkdir(parents=True, exist_ok=True)

_lock = threading.Lock()


def db() -> sqlite3.Connection:
    con = sqlite3.connect(DB_PATH, timeout=30, check_same_thread=False)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA journal_mode=WAL")
    con.execute("PRAGMA foreign_keys=ON")
    return con


def now_ms() -> int:
    return int(time.time() * 1000)


# ---------------------------------------------------------------- Passwörter
def hash_password(pw: str) -> str:
    salt = secrets.token_bytes(16)
    h = hashlib.scrypt(pw.encode(), salt=salt, n=2**14, r=8, p=1, dklen=32)
    return f"scrypt${salt.hex()}${h.hex()}"


def check_password(pw: str, stored: str) -> bool:
    try:
        _, salt_hex, h_hex = stored.split("$")
        h = hashlib.scrypt(pw.encode(), salt=bytes.fromhex(salt_hex), n=2**14, r=8, p=1, dklen=32)
        return hmac.compare_digest(h.hex(), h_hex)
    except Exception:
        return False


# ---------------------------------------------------------------- Datenbank
def init_db() -> None:
    con = db()
    with con:
        con.executescript(
            """
            CREATE TABLE IF NOT EXISTS users (
                id TEXT PRIMARY KEY,
                username TEXT UNIQUE NOT NULL COLLATE NOCASE,
                display_name TEXT NOT NULL,
                pw_hash TEXT NOT NULL,
                active INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS tokens (
                token TEXT PRIMARY KEY,
                user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                created_at INTEGER NOT NULL,
                last_used INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS records (
                type TEXT NOT NULL,
                id TEXT NOT NULL,
                data TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                updated_by TEXT,
                deleted INTEGER NOT NULL DEFAULT 0,
                seq INTEGER NOT NULL,
                PRIMARY KEY (type, id)
            );
            CREATE INDEX IF NOT EXISTS idx_records_seq ON records(seq);
            CREATE TABLE IF NOT EXISTS meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            """
        )
        # Ersten Benutzer anlegen, wenn noch keiner existiert
        count = con.execute("SELECT COUNT(*) FROM users").fetchone()[0]
        if count == 0:
            user = os.environ.get("ADMIN_USER", "admin")
            pw = os.environ.get("ADMIN_PASSWORD", "")
            if not pw:
                pw = secrets.token_urlsafe(9)
                print("=" * 60)
                print(f" Kein ADMIN_PASSWORD gesetzt. Erster Benutzer: {user}")
                print(f" Passwort: {pw}")
                print("=" * 60, flush=True)
            con.execute(
                "INSERT INTO users VALUES (?,?,?,?,1,?)",
                (str(uuid.uuid4()), user, user.capitalize(), hash_password(pw), now_ms()),
            )
    con.close()


def next_seq(con: sqlite3.Connection) -> int:
    row = con.execute("SELECT value FROM meta WHERE key='seq'").fetchone()
    val = int(row[0]) + 1 if row else 1
    con.execute("INSERT OR REPLACE INTO meta(key,value) VALUES('seq',?)", (str(val),))
    return val


def current_seq(con: sqlite3.Connection) -> int:
    row = con.execute("SELECT value FROM meta WHERE key='seq'").fetchone()
    return int(row[0]) if row else 0


init_db()

app = FastAPI(title="Handwerker-Server", version=VERSION)


# ---------------------------------------------------------------- Login
class LoginIn(BaseModel):
    username: str
    password: str


def user_out(row) -> dict:
    return {
        "id": row["id"],
        "username": row["username"],
        "displayName": row["display_name"],
        "active": bool(row["active"]),
    }


def current_user(authorization: Optional[str] = Header(None)) -> dict:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(401, "Nicht angemeldet")
    token = authorization[7:].strip()
    con = db()
    try:
        row = con.execute(
            "SELECT u.* FROM tokens t JOIN users u ON u.id=t.user_id WHERE t.token=?",
            (token,),
        ).fetchone()
        if not row or not row["active"]:
            raise HTTPException(401, "Anmeldung ungültig")
        with con:
            con.execute("UPDATE tokens SET last_used=? WHERE token=?", (now_ms(), token))
        u = user_out(row)
        u["token"] = token
        return u
    finally:
        con.close()


@app.get("/", response_class=HTMLResponse)
def index():
    return (
        "<html><head><meta charset='utf-8'><title>Handwerker-Server</title></head>"
        "<body style='font-family:sans-serif;background:#0f172a;color:#f8fafc;padding:2em'>"
        f"<h1>&#128295; Handwerker-Server läuft</h1><p>Version {VERSION}</p>"
        "<p>Diese Adresse in der App unter <b>Einstellungen &rarr; Server</b> eintragen.</p>"
        "</body></html>"
    )


@app.get("/api/health")
def health():
    return {"ok": True, "version": VERSION, "serverTime": now_ms()}


@app.post("/api/login")
def login(body: LoginIn):
    con = db()
    try:
        row = con.execute("SELECT * FROM users WHERE username=?", (body.username.strip(),)).fetchone()
        if not row or not row["active"] or not check_password(body.password, row["pw_hash"]):
            time.sleep(1)  # bremst Passwort-Raten
            raise HTTPException(401, "Benutzername oder Passwort falsch")
        token = secrets.token_urlsafe(32)
        with con:
            con.execute("INSERT INTO tokens VALUES (?,?,?,?)", (token, row["id"], now_ms(), now_ms()))
        return {"token": token, "user": user_out(row)}
    finally:
        con.close()


@app.post("/api/logout")
def logout(user=Depends(current_user)):
    con = db()
    with con:
        con.execute("DELETE FROM tokens WHERE token=?", (user["token"],))
    con.close()
    return {"ok": True}


@app.get("/api/me")
def me(user=Depends(current_user)):
    return {k: v for k, v in user.items() if k != "token"}


# ---------------------------------------------------------------- Benutzer
class UserIn(BaseModel):
    username: str = Field(min_length=2, max_length=40)
    displayName: str = Field(min_length=1, max_length=80)
    password: str = Field(min_length=6, max_length=200)


class UserPatch(BaseModel):
    displayName: Optional[str] = None
    password: Optional[str] = None
    active: Optional[bool] = None


@app.get("/api/users")
def list_users(user=Depends(current_user)):
    con = db()
    rows = con.execute("SELECT * FROM users ORDER BY display_name").fetchall()
    con.close()
    return [user_out(r) for r in rows]


@app.post("/api/users")
def create_user(body: UserIn, user=Depends(current_user)):
    if not re.fullmatch(r"[A-Za-z0-9._-]+", body.username):
        raise HTTPException(400, "Benutzername: nur Buchstaben, Zahlen, Punkt, Minus, Unterstrich")
    con = db()
    try:
        with con:
            uid = str(uuid.uuid4())
            con.execute(
                "INSERT INTO users VALUES (?,?,?,?,1,?)",
                (uid, body.username, body.displayName, hash_password(body.password), now_ms()),
            )
        return user_out(con.execute("SELECT * FROM users WHERE id=?", (uid,)).fetchone())
    except sqlite3.IntegrityError:
        raise HTTPException(409, "Benutzername gibt es schon")
    finally:
        con.close()


@app.patch("/api/users/{uid}")
def patch_user(uid: str, body: UserPatch, user=Depends(current_user)):
    con = db()
    try:
        row = con.execute("SELECT * FROM users WHERE id=?", (uid,)).fetchone()
        if not row:
            raise HTTPException(404, "Benutzer nicht gefunden")
        with con:
            if body.displayName is not None and body.displayName.strip():
                con.execute("UPDATE users SET display_name=? WHERE id=?", (body.displayName.strip(), uid))
            if body.password:
                if len(body.password) < 6:
                    raise HTTPException(400, "Passwort mindestens 6 Zeichen")
                con.execute("UPDATE users SET pw_hash=? WHERE id=?", (hash_password(body.password), uid))
                # alle anderen Anmeldungen dieses Nutzers beenden
                con.execute("DELETE FROM tokens WHERE user_id=? AND token<>?", (uid, user["token"]))
            if body.active is not None:
                if uid == user["id"] and not body.active:
                    raise HTTPException(400, "Du kannst dich nicht selbst sperren")
                con.execute("UPDATE users SET active=? WHERE id=?", (1 if body.active else 0, uid))
                if not body.active:
                    con.execute("DELETE FROM tokens WHERE user_id=?", (uid,))
        return user_out(con.execute("SELECT * FROM users WHERE id=?", (uid,)).fetchone())
    finally:
        con.close()


# ---------------------------------------------------------------- Sync
class Change(BaseModel):
    type: str
    id: str
    data: dict = {}
    updatedAt: int
    deleted: bool = False


class SyncIn(BaseModel):
    since: int = 0
    changes: List[Change] = []


@app.post("/api/sync")
def sync(body: SyncIn, user=Depends(current_user)):
    applied: List[str] = []
    with _lock:
        con = db()
        try:
            with con:
                for c in body.changes:
                    if c.type not in ALLOWED_TYPES or not c.id or len(c.id) > 64:
                        continue
                    row = con.execute(
                        "SELECT updated_at FROM records WHERE type=? AND id=?", (c.type, c.id)
                    ).fetchone()
                    # letzte Änderung gewinnt
                    if row is None or c.updatedAt >= row["updated_at"]:
                        con.execute(
                            "INSERT OR REPLACE INTO records(type,id,data,updated_at,updated_by,deleted,seq) "
                            "VALUES (?,?,?,?,?,?,?)",
                            (
                                c.type,
                                c.id,
                                json.dumps(c.data, ensure_ascii=False),
                                c.updatedAt,
                                user["id"],
                                1 if c.deleted else 0,
                                next_seq(con),
                            ),
                        )
                        if c.deleted and c.type == "photo":
                            f = FILES_DIR / safe_name(c.id)
                            if f.exists():
                                f.unlink()
                    applied.append(f"{c.type}:{c.id}")

            rows = con.execute(
                "SELECT * FROM records WHERE seq>? ORDER BY seq LIMIT ?", (body.since, PULL_LIMIT + 1)
            ).fetchall()
            has_more = len(rows) > PULL_LIMIT
            rows = rows[:PULL_LIMIT]
            out = [
                {
                    "type": r["type"],
                    "id": r["id"],
                    "data": json.loads(r["data"]),
                    "updatedAt": r["updated_at"],
                    "updatedBy": r["updated_by"],
                    "deleted": bool(r["deleted"]),
                    "seq": r["seq"],
                }
                for r in rows
            ]
            seq = rows[-1]["seq"] if rows else max(body.since, 0)
            if not has_more:
                seq = max(seq, current_seq(con))
            return {"applied": applied, "records": out, "seq": seq, "hasMore": has_more, "serverTime": now_ms()}
        finally:
            con.close()


# ---------------------------------------------------------------- Dateien (Fotos)
def safe_name(fid: str) -> str:
    if not re.fullmatch(r"[A-Za-z0-9-]{1,64}", fid):
        raise HTTPException(400, "Ungültige Datei-ID")
    return fid


@app.put("/api/files/{fid}")
async def upload_file(fid: str, request: Request, user=Depends(current_user)):
    name = safe_name(fid)
    data = bytearray()
    async for chunk in request.stream():
        data.extend(chunk)
        if len(data) > MAX_FILE_BYTES:
            raise HTTPException(413, "Datei zu groß (max. 25 MB)")
    tmp = FILES_DIR / (name + ".tmp")
    tmp.write_bytes(bytes(data))
    tmp.replace(FILES_DIR / name)
    return {"ok": True, "size": len(data)}


@app.head("/api/files/{fid}")
@app.get("/api/files/{fid}")
def get_file(fid: str, user=Depends(current_user)):
    f = FILES_DIR / safe_name(fid)
    if not f.exists():
        raise HTTPException(404, "Datei nicht gefunden")
    return FileResponse(f, media_type="image/jpeg")
