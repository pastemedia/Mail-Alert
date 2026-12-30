package app.mailalert

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.*
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

val Context.config get() = getSharedPreferences("settings",Context.MODE_PRIVATE)

@Entity
data class Entry(@PrimaryKey val id:String, val time:Long, val bank:String, val debit:Boolean,
    val amount:Long, val account:String, val method:String, val party:String, val ref:String,
    @ColumnInfo(defaultValue="0") val pinned:Boolean=false,
    @ColumnInfo(defaultValue="0") val archived:Boolean=false,
    @ColumnInfo(defaultValue="0") val opened:Boolean=false,
    @ColumnInfo(defaultValue="''") val event:String="",
    @ColumnInfo(defaultValue="''") val category:String="",
    @ColumnInfo(defaultValue="''") val source:String="",
    @ColumnInfo(defaultValue="''") val paymentId:String="")

@Entity
data class Pending(@PrimaryKey val id:String,val source:String,val message:String,val until:Long)

@Entity
data class Reminder(@PrimaryKey val name:String,val day:Int,val type:String,val amount:Long)

@Entity
data class Seen(@PrimaryKey val id:String, val time:Long)

@Dao
interface Records {
    @Query("SELECT EXISTS(SELECT 1 FROM Seen WHERE id=:id)") fun seen(id:String):Boolean
    @Update fun update(entry:Entry)
    @Delete fun delete(entry:Entry)
    @Insert(onConflict=OnConflictStrategy.REPLACE) fun queue(value:Pending)
    @Query("SELECT * FROM Pending WHERE source=:source AND until>:now") fun pending(source:String,now:Long):List<Pending>
    @Query("DELETE FROM Pending WHERE id=:id") fun delivered(id:String)
    @Query("DELETE FROM Pending WHERE until<=:now") fun expire(now:Long)
    @Query("SELECT COUNT(*) FROM Pending") fun waiting():Int
    @Query("DELETE FROM Entry WHERE time<:before") fun retain(before:Long)
    @Query("SELECT * FROM Entry WHERE id=:id") fun get(id:String):Entry?
    @Query("SELECT * FROM Reminder ORDER BY day") fun reminders():List<Reminder>
    @Insert(onConflict=OnConflictStrategy.REPLACE) fun remind(value:Reminder)
    @Delete fun remove(value:Reminder)
    @Insert(onConflict=OnConflictStrategy.IGNORE) fun save(entry:Entry):Long
    @Insert(onConflict=OnConflictStrategy.IGNORE) fun mark(seen:Seen):Long
    @Query("SELECT * FROM Entry ORDER BY time DESC") fun history():List<Entry>
    @Query("SELECT * FROM Entry WHERE debit=1 AND bank=:bank AND account=:account AND time BETWEEN :since AND :until")
    fun previous(bank:String,account:String,since:Long,until:Long):List<Entry>
    @Query("DELETE FROM Seen WHERE time < :before") fun prune(before:Long)
    @Query("SELECT EXISTS(SELECT 1 FROM Entry WHERE bank=:bank AND ref=:ref AND debit=:debit AND amount=:amount AND account=:account)")
    fun duplicate(bank:String,ref:String,debit:Boolean,amount:Long,account:String):Boolean
}

@Database(entities=[Entry::class,Seen::class,Pending::class,Reminder::class],version=2,exportSchema=false)
abstract class Vault:RoomDatabase() {
    abstract fun records():Records
}

object Store {
    private val migrate=object:androidx.room.migration.Migration(1,2){
        override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase){
            for(field in listOf("pinned","archived","opened")) db.execSQL("ALTER TABLE Entry ADD COLUMN $field INTEGER NOT NULL DEFAULT 0")
            for(field in listOf("event","category","source","paymentId")) db.execSQL("ALTER TABLE Entry ADD COLUMN $field TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE Entry SET event='Legacy'")
            db.execSQL("CREATE TABLE Pending (id TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, message TEXT NOT NULL, until INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE Reminder (name TEXT NOT NULL PRIMARY KEY, day INTEGER NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL)")
        }
    }
    private var instance:Vault?=null
    private const val alias="mailalert.v1"
    private const val file="history.db"
    private fun keys()=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun passphrase(c:Context):ByteArray {
        val encoded=c.config.getString("wrapped",null)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        if(encoded!=null){
            val bytes=Base64.decode(encoded,Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE,keys().getKey(alias,null) as SecretKey,
                GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            return cipher.doFinal(bytes,12,bytes.size-12)
        }
        val generator=KeyGenerator.getInstance("AES","AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        cipher.init(Cipher.ENCRYPT_MODE,generator.generateKey())
        val pass=ByteArray(32).also { SecureRandom().nextBytes(it) }
        val blob=Base64.encodeToString(cipher.iv+cipher.doFinal(pass),Base64.NO_WRAP)
        check(c.config.edit().putString("wrapped",blob).commit())
        return pass
    }
    @Synchronized fun records(c:Context):Records {
        System.loadLibrary("sqlcipher")
        val db=instance ?: Room.databaseBuilder(c.applicationContext,Vault::class.java,file)
            .addMigrations(migrate).openHelperFactory(SupportOpenHelperFactory(passphrase(c))).build().also { instance=it }
        return db.records()
    }
    @Synchronized fun erase(c:Context){
        instance?.close()
        instance=null
        c.config.edit().clear().commit()
        c.deleteDatabase(file)
        keys().deleteEntry(alias)
    }
}
