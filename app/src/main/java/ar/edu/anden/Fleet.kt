package ar.edu.anden

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET

data class Robot(val id: String, val sector: String, val battery: Int)

/** Lo que llega de la API: entrada externa, todo puede faltar. */
data class RobotDto(val id: String?, val sector: String?, val battery: Int?)

class InvalidRoundException(reason: String) : Exception(reason)

interface FleetApi {
    @GET("fleet") suspend fun read(): List<RobotDto?>
}

/** Valida la ronda completa: si una fila es inválida se rechaza todo. Lista vacía es válida. */
fun validateRound(dtos: List<RobotDto?>): List<Robot> {
    val seen = HashSet<String>()
    return dtos.mapIndexed { index, dto ->
        val id = dto?.id ?: throw InvalidRoundException("Fila ${index + 1}: falta id")
        val sector = dto.sector ?: throw InvalidRoundException("$id: falta sector")
        val battery = dto.battery ?: throw InvalidRoundException("$id: falta battery")
        if (battery !in 0..100) throw InvalidRoundException("$id: batería $battery% fuera de 0..100")
        if (!seen.add(id)) throw InvalidRoundException("$id: id repetido")
        Robot(id, sector, battery)
    }
}

class FleetStore(context: Context) : SQLiteOpenHelper(context, "anden.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE fleet(id TEXT PRIMARY KEY, sector TEXT NOT NULL, battery INTEGER NOT NULL)")
        db.execSQL("INSERT INTO fleet VALUES ('DEMO-01','Taller (muestra)',68)")
        createReviewed(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 -> v2: se agrega reviewed sin tocar fleet (se conserva la última copia válida).
        if (oldVersion < 2) createReviewed(db)
    }

    /** Ids marcados como revisados. Independiente de fleet: replace() no la toca. */
    private fun createReviewed(db: SQLiteDatabase) =
        db.execSQL("CREATE TABLE IF NOT EXISTS reviewed(id TEXT PRIMARY KEY)")

    fun readReviewed(): Set<String> = readableDatabase.rawQuery("SELECT id FROM reviewed", null).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
    }

    /** Idempotente: marcar dos veces deja una sola fila. */
    fun markReviewed(id: String) {
        writableDatabase.insertWithOnConflict(
            "reviewed", null, ContentValues().apply { put("id", id) }, SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    fun read(): List<Robot> = readableDatabase.rawQuery(
        "SELECT id,sector,battery FROM fleet ORDER BY id", null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Robot(cursor.getString(0), cursor.getString(1), cursor.getInt(2)))
        }
    }

    fun replace(rows: List<Robot>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("fleet", null, null)
            rows.forEach { robot ->
                val values = ContentValues().apply {
                    put("id", robot.id)
                    put("sector", robot.sector)
                    put("battery", robot.battery)
                }
                db.insertOrThrow("fleet", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

class FleetRepository(context: Context) {
    private val store = FleetStore(context)
    private val api = Retrofit.Builder().baseUrl("http://localhost:8765/")
        .addConverterFactory(GsonConverterFactory.create()).build().create(FleetApi::class.java)

    fun local() = store.read()
    suspend fun refresh(): List<Robot> {
        store.replace(validateRound(api.read()))
        return local()
    }
    fun reviewed() = store.readReviewed()
    fun markReviewed(id: String) = store.markReviewed(id)
    fun close() = store.close()
}
