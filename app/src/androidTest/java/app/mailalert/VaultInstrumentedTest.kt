package app.mailalert

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultInstrumentedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        Store.erase(context)
        context.deleteDatabase("migration_test.db")
    }

    @Test
    fun encryptedStoreRoundTripAndIndexedQueries() = runBlocking {
        Store.erase(context)
        val dao = Store.records(context)
        val first = Entry(
            id = "m1",
            time = 1_700_000_000_000L,
            bank = "HDFC",
            debit = true,
            amount = 25_000L,
            account = "4521",
            method = "UPI",
            party = "Grocer",
            ref = "123456789012"
        )
        dao.save(first)

        val history = dao.historyFlow().first()
        assertEquals(1, history.size)
        assertEquals("m1", history.single().id)
        assertTrue(dao.duplicate("HDFC", "123456789012", true, 25_000L, "4521"))
        assertEquals(1, dao.previous("HDFC", "4521", 1_699_000_000_000L, 1_700_000_000_000L).size)

        Store.erase(context)
        assertFalse(context.config.contains("wrapped"))
    }

    @Test
    fun roomMigrationV1ToV3PreservesLegacyEntriesAndCreatesIndexes() {
        val dbName = "migration_test.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `Entry` (`id` TEXT NOT NULL, `time` INTEGER NOT NULL, " +
                                "`bank` TEXT NOT NULL, `debit` INTEGER NOT NULL, `amount` INTEGER NOT NULL, " +
                                "`account` TEXT NOT NULL, `method` TEXT NOT NULL, `party` TEXT NOT NULL, " +
                                "`ref` TEXT NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `Seen` (`id` TEXT NOT NULL, `time` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "INSERT INTO Entry VALUES ('old1', 1000, 'SBI', 1, 5000, '1234', 'UPI', 'Shop', 'REF123')"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()

        val migrated = Room.databaseBuilder(context, Vault::class.java, dbName)
            .addMigrations(Store.MIGRATION_1_2, Store.MIGRATION_2_3)
            .build()

        try {
            val row = migrated.records().get("old1")!!
            assertEquals("Legacy", row.event)
            assertEquals(5000L, row.amount)

            val cursor = migrated.openHelper.readableDatabase.query("PRAGMA index_list(`Entry`)")
            val indexNames = mutableSetOf<String>()
            cursor.use {
                while (it.moveToNext()) {
                    indexNames.add(it.getString(1))
                }
            }
            assertTrue(indexNames.contains("index_Entry_time"))
            assertTrue(indexNames.contains("index_Entry_debit_bank_account_time"))
            assertTrue(indexNames.contains("index_Entry_bank_ref_debit_amount_account"))
        } finally {
            migrated.close()
        }
    }
}
