package de.handwerker.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.UUID

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

fun newId(): String = UUID.randomUUID().toString()

/**
 * Lokaler Speicher (offline zuerst).
 * Alle Datensätze liegen in einer SQLite-Tabelle und zusätzlich im Arbeitsspeicher.
 * "dirty" = lokal geändert, muss noch zum Server.
 */
class Store(private val context: Context, private val profileId: String = "main") {

    data class Rec(
        val type: String,
        val id: String,
        val data: JsonObject,
        val updatedAt: Long,
        val deleted: Boolean,
        val dirty: Boolean,
    )

    private class Helper(ctx: Context, name: String) : SQLiteOpenHelper(ctx, name, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE records (type TEXT NOT NULL, id TEXT NOT NULL, data TEXT NOT NULL, " +
                    "updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL, dirty INTEGER NOT NULL, " +
                    "PRIMARY KEY(type,id))"
            )
            db.execSQL("CREATE TABLE files (id TEXT PRIMARY KEY, uploaded INTEGER NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }

    private val helper = Helper(context, if (profileId == "main") "handwerker.db" else "handwerker_$profileId.db")
    private val mem = HashMap<String, HashMap<String, Rec>>()
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    /** Wird nach jeder lokalen Änderung aufgerufen (startet Sync verzögert) */
    var onLocalChange: (() -> Unit)? = null

    val photoDir: File = File(context.filesDir, if (profileId == "main") "photos" else "photos_$profileId").apply { mkdirs() }

    init {
        helper.readableDatabase.rawQuery("SELECT type,id,data,updated_at,deleted,dirty FROM records", null).use { c ->
            while (c.moveToNext()) {
                val rec = Rec(
                    c.getString(0), c.getString(1),
                    runCatching { json.parseToJsonElement(c.getString(2)).jsonObject }.getOrDefault(JsonObject(emptyMap())),
                    c.getLong(3), c.getInt(4) == 1, c.getInt(5) == 1,
                )
                mem.getOrPut(rec.type) { HashMap() }[rec.id] = rec
            }
        }
    }

    private fun bump() {
        _version.value = _version.value + 1
    }

    @Synchronized
    private fun write(rec: Rec) {
        mem.getOrPut(rec.type) { HashMap() }[rec.id] = rec
        val cv = ContentValues().apply {
            put("type", rec.type)
            put("id", rec.id)
            put("data", rec.data.toString())
            put("updated_at", rec.updatedAt)
            put("deleted", if (rec.deleted) 1 else 0)
            put("dirty", if (rec.dirty) 1 else 0)
        }
        helper.writableDatabase.insertWithOnConflict("records", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ------------------------------------------------------------ Lesen
    @Synchronized
    fun <V> list(type: String, ser: KSerializer<V>): List<V> =
        mem[type]?.values?.filter { !it.deleted }?.mapNotNull {
            runCatching { json.decodeFromJsonElement(ser, it.data) }.getOrNull()
        } ?: emptyList()

    @Synchronized
    fun <V> get(type: String, id: String?, ser: KSerializer<V>): V? {
        if (id == null) return null
        val r = mem[type]?.get(id) ?: return null
        if (r.deleted) return null
        return runCatching { json.decodeFromJsonElement(ser, r.data) }.getOrNull()
    }

    @Synchronized
    fun rec(type: String, id: String): Rec? = mem[type]?.get(id)

    // ------------------------------------------------------------ Schreiben (lokal)
    fun <V> put(type: String, id: String, value: V, ser: KSerializer<V>) {
        synchronized(this) {
            val old = mem[type]?.get(id)
            val ts = maxOf(System.currentTimeMillis(), (old?.updatedAt ?: 0) + 1)
            write(Rec(type, id, json.encodeToJsonElement(ser, value).jsonObject, ts, false, true))
        }
        bump()
        onLocalChange?.invoke()
    }

    fun delete(type: String, id: String) {
        synchronized(this) {
            val old = mem[type]?.get(id) ?: return
            val ts = maxOf(System.currentTimeMillis(), old.updatedAt + 1)
            write(old.copy(updatedAt = ts, deleted = true, dirty = true))
        }
        if (type == T.PHOTO) File(photoDir, "$id.jpg").delete()
        bump()
        onLocalChange?.invoke()
    }

    // ------------------------------------------------------------ Sync
    @Synchronized
    fun dirty(): List<Rec> = mem.values.flatMap { m -> m.values.filter { it.dirty } }

    @Synchronized
    fun markClean(type: String, id: String, updatedAt: Long) {
        val r = mem[type]?.get(id) ?: return
        if (r.updatedAt == updatedAt && r.dirty) write(r.copy(dirty = false))
    }

    /** Datensatz vom Server übernehmen (außer lokal gibt es eine neuere ungesendete Änderung) */
    fun applyRemote(list: List<Rec>) {
        if (list.isEmpty()) return
        synchronized(this) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                for (r in list) {
                    val local = mem[r.type]?.get(r.id)
                    if (local != null && local.dirty && local.updatedAt > r.updatedAt) continue
                    write(r.copy(dirty = false))
                    if (r.deleted && r.type == T.PHOTO) File(photoDir, "${r.id}.jpg").delete()
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        bump()
    }

    fun close() = helper.close()

    fun dirtyCount(): Int = dirty().size

    fun notifyChanged() = bump()

    // ------------------------------------------------------------ Fotos
    fun photoFile(id: String) = File(photoDir, "$id.jpg")

    @Synchronized
    fun setUploaded(id: String, uploaded: Boolean) {
        val cv = ContentValues().apply { put("id", id); put("uploaded", if (uploaded) 1 else 0) }
        helper.writableDatabase.insertWithOnConflict("files", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun isUploaded(id: String): Boolean =
        helper.readableDatabase.rawQuery("SELECT uploaded FROM files WHERE id=?", arrayOf(id)).use { c ->
            c.moveToFirst() && c.getInt(0) == 1
        }

    @Synchronized
    fun allPhotoIds(): List<String> = mem[T.PHOTO]?.values?.filter { !it.deleted }?.map { it.id } ?: emptyList()

    /** Alles löschen (z. B. bei Abmelden / anderem Server) */
    fun wipe() {
        synchronized(this) {
            mem.clear()
            helper.writableDatabase.execSQL("DELETE FROM records")
            helper.writableDatabase.execSQL("DELETE FROM files")
            photoDir.listFiles()?.forEach { it.delete() }
        }
        bump()
    }

    // ------------------------------------------------------------ bequeme Zugriffe
    fun customers() = list(T.CUSTOMER, Customer.serializer()).sortedBy { it.displayName.lowercase() }
    fun jobs() = list(T.JOB, Job.serializer())
    fun times() = list(T.TIME, TimeEntry.serializer())
    fun items() = list(T.ITEM, Item.serializer()).sortedBy { it.name.lowercase() }
    fun stock() = list(T.STOCK, StockMove.serializer())
    fun photos() = list(T.PHOTO, Photo.serializer())
    fun measures() = list(T.MEASURE, Measure.serializer())
    fun appointments() = list(T.APPOINTMENT, Appointment.serializer())
    fun messages() = list(T.MESSAGE, Message.serializer()).sortedBy { it.createdAt }

    fun customer(id: String?) = get(T.CUSTOMER, id, Customer.serializer())
    fun job(id: String?) = get(T.JOB, id, Job.serializer())
    fun item(id: String?) = get(T.ITEM, id, Item.serializer())

    fun save(v: Customer) = put(T.CUSTOMER, v.id, v, Customer.serializer())
    fun save(v: Job) = put(T.JOB, v.id, v, Job.serializer())
    fun save(v: TimeEntry) = put(T.TIME, v.id, v, TimeEntry.serializer())
    fun save(v: Item) = put(T.ITEM, v.id, v, Item.serializer())
    fun save(v: StockMove) = put(T.STOCK, v.id, v, StockMove.serializer())
    fun save(v: Photo) = put(T.PHOTO, v.id, v, Photo.serializer())
    fun save(v: Measure) = put(T.MEASURE, v.id, v, Measure.serializer())
    fun save(v: Appointment) = put(T.APPOINTMENT, v.id, v, Appointment.serializer())
    fun save(v: Message) = put(T.MESSAGE, v.id, v, Message.serializer())

    fun stockOf(itemId: String): Double = stock().filter { it.itemId == itemId }.sumOf { it.qty }
}
