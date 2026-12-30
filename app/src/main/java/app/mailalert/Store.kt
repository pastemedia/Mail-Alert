package app.mailalert

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

val Context.config: SharedPreferences
    get() = getSharedPreferences("settings", Context.MODE_PRIVATE)

@Entity(
    indices = [
        Index(value = ["time"], name = "index_Entry_time"),
        Index(value = ["debit", "bank", "account", "time"], name = "index_Entry_debit_bank_account_time"),
        Index(value = ["bank", "ref", "debit", "amount", "account"], name = "index_Entry_bank_ref_debit_amount_account")
    ]
)
data class Entry(
    @PrimaryKey val id: String,
    val time: Long,
    val bank: String,
    val debit: Boolean,
    val amount: Long,
    val account: String,
    val method: String,
    val party: String,
    val ref: String,
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    @ColumnInfo(defaultValue = "0") val opened: Boolean = false,
    @ColumnInfo(defaultValue = "''") val event: String = "",
    @ColumnInfo(defaultValue = "''") val category: String = "",
    @ColumnInfo(defaultValue = "''") val source: String = "",
    @ColumnInfo(defaultValue = "''") val paymentId: String = ""
)

@Entity
data class Pending(
    @PrimaryKey val id: String,
    val source: String,
    val message: String,
    val until: Long
)

@Entity
data class Reminder(
    @PrimaryKey val name: String,
    val day: Int,
    val type: String,
    val amount: Long
)

@Entity
data class Seen(
    @PrimaryKey val id: String,
    val time: Long
)

@Dao
interface Records {
    @Query("SELECT EXISTS(SELECT 1 FROM Seen WHERE id = :id)")
    fun seen(id: String): Boolean

    @Update
    fun update(entry: Entry)

    @Delete
    fun delete(entry: Entry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun queue(value: Pending)

    @Query("SELECT * FROM Pending WHERE source = :source AND until > :now")
    fun pending(source: String, now: Long): List<Pending>

    @Query("DELETE FROM Pending WHERE id = :id")
    fun delivered(id: String)

    @Query("DELETE FROM Pending WHERE until <= :now")
    fun expire(now: Long)

    @Query("SELECT COUNT(*) FROM Pending")
    fun waiting(): Int

    @Query("DELETE FROM Entry WHERE time < :before")
    fun retain(before: Long)

    @Query("SELECT * FROM Entry WHERE id = :id")
    fun get(id: String): Entry?

    @Query("SELECT * FROM Reminder ORDER BY day")
    fun reminders(): List<Reminder>

    @Query("SELECT * FROM Reminder ORDER BY day")
    fun remindersFlow(): Flow<List<Reminder>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun remind(value: Reminder)

    @Delete
    fun remove(value: Reminder)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun save(entry: Entry): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun mark(seen: Seen): Long

    @Query("SELECT * FROM Entry ORDER BY time DESC")
    fun history(): List<Entry>

    @Query("SELECT * FROM Entry ORDER BY time DESC")
    fun historyFlow(): Flow<List<Entry>>

    @Query("SELECT * FROM Entry WHERE debit = 1 AND bank = :bank AND account = :account AND time BETWEEN :since AND :until")
    fun previous(bank: String, account: String, since: Long, until: Long): List<Entry>

    @Query("DELETE FROM Seen WHERE time < :before")
    fun prune(before: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM Entry WHERE bank = :bank AND ref = :ref AND debit = :debit AND amount = :amount AND account = :account)")
    fun duplicate(bank: String, ref: String, debit: Boolean, amount: Long, account: String): Boolean
}

@Database(
    entities = [Entry::class, Seen::class, Pending::class, Reminder::class],
    version = 3,
    exportSchema = false
)
abstract class Vault : RoomDatabase() {
    abstract fun records(): Records
}

object Store {
    internal val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            for (field in listOf("pinned", "archived", "opened")) {
                db.execSQL("ALTER TABLE Entry ADD COLUMN $field INTEGER NOT NULL DEFAULT 0")
            }
            for (field in listOf("event", "category", "source", "paymentId")) {
                db.execSQL("ALTER TABLE Entry ADD COLUMN $field TEXT NOT NULL DEFAULT ''")
            }
            db.execSQL("UPDATE Entry SET event='Legacy'")
            db.execSQL("CREATE TABLE Pending (id TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, message TEXT NOT NULL, until INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE Reminder (name TEXT NOT NULL PRIMARY KEY, day INTEGER NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL)")
        }
    }

    internal val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_Entry_time` ON `Entry` (`time`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_Entry_debit_bank_account_time` ON `Entry` (`debit`, `bank`, `account`, `time`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_Entry_bank_ref_debit_amount_account` ON `Entry` (`bank`, `ref`, `debit`, `amount`, `account`)")
        }
    }

    private var instance: Vault? = null
    private const val alias = "mailalert.v1"
    private const val file = "history.db"

    private fun keys(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @SuppressLint("ApplySharedPref")
    private fun passphrase(context: Context): ByteArray {
        val encoded = context.config.getString("wrapped", null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (encoded != null) {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val key = keys().getKey(alias, null) as? SecretKey
                ?: throw IllegalStateException("Keystore key missing. Erase local data to reset.")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            return cipher.doFinal(bytes, 12, bytes.size - 12)
        }

        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey())
        val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val blob = Base64.encodeToString(cipher.iv + cipher.doFinal(pass), Base64.NO_WRAP)
        check(context.config.edit().putString("wrapped", blob).commit())
        return pass
    }

    @Synchronized
    fun records(context: Context): Records {
        System.loadLibrary("sqlcipher")
        val db = instance ?: Room.databaseBuilder(context.applicationContext, Vault::class.java, file)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .openHelperFactory(SupportOpenHelperFactory(passphrase(context)))
            .build()
            .also { instance = it }
        return db.records()
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun erase(context: Context) {
        instance?.close()
        instance = null
        context.config.edit().clear().commit()
        context.deleteDatabase(file)
        runCatching {
            val ks = keys()
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
        }
    }
}
